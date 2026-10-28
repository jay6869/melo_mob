package app.melo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import app.melo.playback.PlaybackService
import app.melo.data.ThemeMode
import app.melo.data.Track
import app.melo.data.DiscoveryKind
import app.melo.ui.paletteFor
import org.junit.Assert.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MeloUiTest {
    private var service: ServiceController<PlaybackService>? = null
    @get:Rule(order = 0) val binding = object : ExternalResource() {
        override fun before() {
            Dispatchers.setMain(android.os.Handler(android.os.Looper.getMainLooper()).asCoroutineDispatcher())
            val controller = Robolectric.buildService(PlaybackService::class.java).create()
            service = controller
            val component = ComponentName(RuntimeEnvironment.getApplication(), PlaybackService::class.java)
            shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(component,
                controller.get().onBind(Intent("androidx.media3.session.MediaSessionService")))
        }
        override fun after() { service?.destroy(); Dispatchers.resetMain() }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test fun dailyMixOpensFromHomeAndCanBeSavedAsAPlaylist() {
        val app = RuntimeEnvironment.getApplication() as MeloApplication
        val song = Track("saved-discovery-song", "A familiar song", "Favourite artist", durationSeconds = 210)
        kotlinx.coroutines.runBlocking {
            app.library.awaitLoaded()
            app.library.toggleLike(song)
            app.discovery.refresh(app.library.state.value, .65f)
        }
        compose.waitUntil(5_000) { app.discovery.state.value.mixes.any { it.kind == DiscoveryKind.DAILY && it.tracks.isNotEmpty() } }
        compose.onNodeWithTag("screen-listen").performScrollToNode(hasTestTag("personal-discovery"))
        compose.onNodeWithContentDescription("Open Daily mix").performClick()
        compose.onNodeWithText("Save mix").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { app.library.state.value.playlists.any { it.name.startsWith("Daily mix") && it.tracks == listOf(song) } }
        screenshot("melo-discovery-collection")
        kotlinx.coroutines.runBlocking {
            app.library.state.value.playlists.filter { it.name.startsWith("Daily mix") && it.tracks == listOf(song) }.forEach { app.library.deletePlaylist(it.id) }
            app.library.toggleLike(song)
            app.discovery.clear()
        }
    }

    @Test fun homeSearchAndLibraryAreReachable() {
        compose.onNodeWithTag("screen-listen").assertIsDisplayed()
        screenshot("melo-listen")
        tab("Search").performClick()
        compose.onNodeWithTag("screen-search").assertIsDisplayed()
        compose.onNodeWithText("Albums").performClick()
        compose.onNodeWithContentDescription("Search music").assertIsDisplayed()
        screenshot("melo-search")
        tab("Library").performClick()
        compose.onNodeWithTag("screen-library").assertIsDisplayed()
        compose.onNodeWithText("No liked songs").performScrollTo().assertIsDisplayed()
        screenshot("melo-library")
        // Native dialog windows do not measure reliably in this host renderer.
        // Creation and deletion interactions live in the on-device PlaylistFlowTest.
        compose.onNodeWithText("Playlists").performClick()
        compose.onNodeWithText("No playlists").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w960dp-h720dp-xhdpi")
    fun tabletUsesSeparateBrowsingAndListeningPanes() {
        compose.onNodeWithTag("screen-listen").assertIsDisplayed()
        compose.onNodeWithText("A sleeve for every song").assertIsDisplayed()
        val store = (compose.activity.application as MeloApplication).library
        ThemeMode.entries.forEach { mode ->
            kotlinx.coroutines.runBlocking { store.setPreferences(store.preferences.value.copy(themeMode = mode)) }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.waitForIdle()
            screenshot("liner-tablet-${mode.name.lowercase()}")
        }
    }
    @Test fun downloadsAndInsightsAreReachableFromLibrary() {
        tab("Library").performClick()
        compose.onNodeWithText("Downloaded").performScrollTo().performClick()
        compose.onNodeWithTag("screen-downloads").assertIsDisplayed()
        compose.onNodeWithText("Take your music with you").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Open insights").performScrollTo().performClick()
        compose.onNodeWithTag("screen-insights").assertIsDisplayed()
        compose.onNodeWithText("Week").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("screen-library").assertIsDisplayed()
    }

    @Test fun allThreeThemesSwitchFromSettingsAndApplyAcrossScreens() {
        listOf(ThemeMode.DARK, ThemeMode.AMOLED, ThemeMode.LIGHT).forEach { mode ->
            val background = paletteFor(mode).background.toArgb()
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithText("Appearance").assertIsDisplayed()
            compose.waitForIdle()
            compose.onNode(hasText(mode.label) and isSelectable()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
            compose.waitForIdle()
            compose.waitUntil(5_000) { shadowOf(android.os.Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeByFrame(); androidx.lifecycle.ViewModelProvider(compose.activity)[app.melo.ui.MeloViewModel::class.java].preferences.value.themeMode == mode }
            awaitControls {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                compose.mainClock.advanceTimeByFrame()
                compose.onAllNodes(hasText(mode.label) and isSelectable() and isSelected()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasText(mode.label) and isSelectable()).assertIsSelected()
            screenshot("melo-settings-${mode.name.lowercase()}", background)
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithTag("screen-listen").assertIsDisplayed()
            screenshot("melo-listen-${mode.name.lowercase()}", background)
            tab("Search").performClick()
            compose.onNodeWithTag("screen-search").assertIsDisplayed()
            screenshot("melo-search-${mode.name.lowercase()}", background)
            tab("Library").performClick()
            compose.onNodeWithTag("screen-library").assertIsDisplayed()
            screenshot("melo-library-${mode.name.lowercase()}", background)
            tab("Listen").performClick()
        }
    }

    @Test fun advancedSearchAndAudioControlsAreReachable() {
        tab("Search").performClick()
        compose.onNodeWithContentDescription("Search filters").performClick()
        filterChoice("Live").performClick()
        filterChoice("Under 3 min").performClick()
        filterChoice("Live").assertIsSelected()
        filterChoice("Under 3 min").assertIsSelected()
        screenshot("melo-search-advanced")
        compose.onNodeWithText("Apply filters").performClick()
        tab("Listen").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Audio & transitions").performScrollTo().performClick()
        compose.onNodeWithText("Sound").assertIsDisplayed()
        compose.onNodeWithText("Warm").performClick()
        awaitControls {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(hasText("Warm") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("melo-audio-controls")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Volume normalization"))
        compose.onNodeWithText("Volume normalization").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.waitUntil(5_000) { shadowOf(android.os.Looper.getMainLooper()).idle(); (compose.activity.application as MeloApplication).library.preferences.value.audio.normalize }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Volume normalization"))
        compose.onNodeWithText("Volume normalization").assertIsOn()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Crossfade"))
        compose.onNodeWithText("Crossfade").assertIsDisplayed()
        screenshot("melo-transitions")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Reset audio settings"))
        compose.onNodeWithText("Reset audio settings").performClick()
    }

    private fun tab(label: String) = compose.onNode(
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    )

    private fun awaitControls(condition: () -> Boolean) = compose.waitUntil(5_000, condition)

    private fun filterChoice(label: String) = compose.onNode(
        hasText(label) and hasAnyAncestor(hasTestTag("search-filter-panel")) and isSelectable()
    )

    private fun screenshot(name: String, background: Int? = null) {
        val directory = File(requireNotNull(System.getProperty("melo.screenshotDir")))
        directory.mkdirs()
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            if (background != null) assertEquals("Background for $name", background, image.getPixel(1, image.height - 1))
            File(directory, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }
}

