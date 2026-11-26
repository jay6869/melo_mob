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
import app.melo.ui.MeloViewModel
import app.melo.ui.MeloSpace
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

    @Test fun latestPlayTapWhileConnectingStartsTheChosenSong() {
        val owner = object : androidx.lifecycle.ViewModelStoreOwner {
            override val viewModelStore = androidx.lifecycle.ViewModelStore()
        }
        val audio = localAudioFixture()
        val first = Track("first-tap", "First choice", "Artist", url = audio, local = true)
        val last = first.copy(id = "last-tap", title = "Last choice")
        try {
            val model = compose.runOnUiThread {
                val factory = androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(compose.activity.application)
                androidx.lifecycle.ViewModelProvider(owner, factory)[MeloViewModel::class.java].also {
                    org.junit.Assert.assertFalse(it.playback.value.connected)
                    it.playFrom(first, listOf(first), "Search")
                    it.playFrom(last, listOf(last), "Search")
                }
            }
            awaitPlayback { model.playback.value.current?.id == last.id && model.playback.value.playRequested }
        } finally { compose.runOnUiThread { owner.viewModelStore.clear() } }
    }

    @Test fun playerRadioShowsMatchesAndPlaysTheSelectedStation() {
        val library = (compose.activity.application as MeloApplication).library
        val audio = localAudioFixture()
        val seed = Track("radio-seed", "Night drive", "Station artist", url = audio, local = true)
        val match = Track("radio-match", "After dusk", "Station artist", url = audio, local = true)
        kotlinx.coroutines.runBlocking {
            library.awaitLoaded()
            library.setPreferences(library.preferences.value.copy(autoplay = false))
            library.addLocal(listOf(seed, match))
        }
        val model = androidx.lifecycle.ViewModelProvider(compose.activity)[MeloViewModel::class.java]
        awaitPlayback { model.playback.value.connected }
        compose.runOnUiThread { model.playFrom(seed, listOf(seed), "Your library") }
        awaitPlayback { model.playback.value.current?.id == seed.id }
        compose.runOnUiThread { model.togglePlay() }
        awaitPlayback { !model.playback.value.playRequested }
        tab("Search").performClick()
        compose.onNodeWithText(seed.title).performTouchInput { click() }
        compose.onNodeWithContentDescription("Song radio").performScrollTo().performClick()
        awaitPlayback { model.collection.value?.tracks?.contains(match) == true }
        compose.onNodeWithText("Night drive Radio").assertIsDisplayed()
        compose.onNodeWithText("Play radio").performScrollTo().performClick()
        awaitPlayback { model.playback.value.current?.id == match.id }
        assertEquals(seed.id, model.playback.value.origin?.radioSeed?.id)
    }

    @Test fun playerHeadingReturnsToTheSavedPlaylistAfterBrowsingElsewhere() {
        val app = RuntimeEnvironment.getApplication() as MeloApplication
        val audio = localAudioFixture()
        val songs = listOf(Track("origin-song", "Source song", "Test artist", url = audio, local = true),
            Track("origin-other", "Another song from the source", "Test artist", url = audio, local = true))
        kotlinx.coroutines.runBlocking { app.library.awaitLoaded(); app.library.createPlaylistWithTracks("The source playlist", songs) }
        val id = app.library.state.value.playlists.first { it.name == "The source playlist" }.id
        val model = androidx.lifecycle.ViewModelProvider(compose.activity)[MeloViewModel::class.java]
        awaitPlayback { model.playback.value.connected }
        compose.runOnUiThread { model.openSavedPlaylist(id); model.playFrom(songs.first(), songs, "The source playlist", model.collection.value!!.origin) }
        awaitPlayback { model.playback.value.origin?.playlistId == id }
        compose.runOnUiThread { model.togglePlay() }
        awaitPlayback { !model.playback.value.playRequested }
        val playing = model.playback.value.current!!
        tab("Search").performClick()
        compose.onNodeWithText(playing.title).performTouchInput { click() }
        compose.onNode(hasText("The source playlist") and hasClickAction()).assertHeightIsAtLeast(MeloSpace.touch).performClick()
        compose.onNodeWithContentDescription("Close player").assertDoesNotExist()
        compose.onAllNodesWithText("The source playlist").onLast().assertIsDisplayed()
        compose.onNodeWithText("Another song from the source").assertIsDisplayed()
        org.junit.Assert.assertEquals("Opening the collection preserves the current song", playing.id, model.playback.value.current?.id)
        screenshot("android-081-playlist-origin")
    }

    @Test fun playerHeadingReturnsToTheAlbumInsteadOfTheLastCollectionBrowsed() {
        val model = androidx.lifecycle.ViewModelProvider(compose.activity)[app.melo.ui.MeloViewModel::class.java]
        awaitPlayback { model.playback.value.connected }
        val cover = Track("source-album", "The source album", "Test artist", url = "https://example.test/album", kind = app.melo.data.ItemKind.ALBUM)
        val origin = app.melo.data.PlaybackOrigin(cover.title, collection = cover)
        val audio = localAudioFixture()
        val songs = listOf(Track("album-song", "Album source song", "Test artist", url = audio, local = true),
            Track("album-next", "Album's second song", "Test artist", url = audio, local = true))
        compose.runOnUiThread {
            model.restoreCollectionPage(app.melo.ui.CollectionState(cover.title, songs, origin = origin))
            model.playFrom(songs.first(), songs, cover.title, origin)
            model.restoreCollectionPage(app.melo.ui.CollectionState("A different album", emptyList()))
        }
        awaitPlayback { model.playback.value.origin == origin }
        compose.runOnUiThread { model.togglePlay() }
        awaitPlayback { !model.playback.value.playRequested }
        val playing = model.playback.value.current!!
        tab("Library").performClick()
        compose.onNodeWithText(playing.title).performTouchInput { click() }
        compose.onNode(hasText(cover.title) and hasClickAction()).performClick()
        compose.onAllNodesWithText(cover.title).onLast().assertIsDisplayed()
        assertEquals("Opening an album keeps its current song", playing.id, model.playback.value.current?.id)
        val other = songs.first { it.id != playing.id }
        compose.onNode(hasText(other.title) and hasClickAction()).performScrollTo().performClick()
        awaitPlayback { model.playback.value.current?.id == other.id }
        org.junit.Assert.assertEquals(origin, model.playback.value.origin)
        screenshot("android-081-album-origin")
    }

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

    /** Valid local PCM keeps source-navigation tests independent of the network and error-skipping path. */
    private fun localAudioFixture(): String {
        val samples = ByteArray(8_000 * 2 * 60)
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + samples.size).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(8_000).putInt(16_000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(samples.size).array()
        val file = File(compose.activity.cacheDir, "source-navigation.wav")
        file.outputStream().use { it.write(header); it.write(samples) }
        return file.toURI().toString()
    }

    private fun awaitPlayback(condition: () -> Boolean) = compose.waitUntil(5_000) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeByFrame()
        condition()
    }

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

