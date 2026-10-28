package app.melo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import app.melo.data.*
import app.melo.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinerStatesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun capture(name: String) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            File(requireNotNull(System.getProperty("melo.screenshotDir")), "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }

    @Test fun firstRunRetryAndLoadingDoNotPretendThatMusicHasStarted() {
        val state = mutableStateOf(MoodStartState())
        var requested = ""
        compose.setContent { MeloTheme { Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
            Column(Modifier.padding(Gutter)) { FirstListenPicker({ requested = it }, {}, state.value) }
        } } }
        compose.onNodeWithText("Slow & warm").performClick()
        assertEquals("mellow soul music", requested)
        compose.runOnIdle { state.value = MoodStartState(loadingQuery = requested) }
        compose.onNodeWithText("After hours").assertIsNotEnabled()
        compose.runOnIdle { state.value = MoodStartState(errorQuery = requested, error = "No connection. Try again when you are online.") }
        requested = ""
        compose.onNodeWithText("Try again").performClick()
        assertEquals("mellow soul music", requested)
        capture("liner-first-run-error")
    }

    @Test fun primaryScreensRenderAtTwoHundredPercentAndKeepTheirActionsReachable() {
        val page = mutableStateOf("listen")
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val scale = mutableFloatStateOf(1f)
        val search = mutableStateOf(SearchState())
        val song = Track("state-fixture", "Rendering specimen", "Local test fixture", durationSeconds = 210, local = true)
        val library = LibraryState(liked = listOf(song), history = listOf(song))
        val lyrics = LrcParser.parse("[00:00.000]A local rendering fixture\n[00:10.000]Typeset to follow your song\n[00:20.000]No lyrics are fetched in this test")
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale.floatValue)) {
                MeloTheme(mode.value) { CompositionLocalProvider(LocalMeloMotion provides MeloMotionPolicy(true), LocalTrackAvailability provides TrackAvailability(false)) {
                    Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
                        when (page.value) {
                            "listen" -> ListenScreen(LibraryState(), emptyList(), emptySet(), null, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, { _, _ -> }, {}, PersonalDiscoveryState(), false, {}, {})
                            "search" -> SearchScreen(search.value, listOf("A recent search"), emptySet(), null, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {})
                            "library" -> LibraryScreen(library, setOf(song.id), null, 0, {}, null, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {})
                            "queue" -> QueuePanel(PlaybackState(current = song, queue = listOf(song)), { _, _ -> }, {}, {}, {}, {}, Modifier.fillMaxSize())
                            "sound" -> AudioControlsScreen(AudioSettings(equalizer = true), {}, {})
                            "artist" -> ArtistScreen(ArtistState(ArtistProfile(Track("artist:fixture", song.artist, "Artist", kind = ItemKind.ARTIST)), false, listOf(song)), library, emptyList(), null, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})
                            "lyrics" -> SleevePanel(PlaybackState(current = song, queue = listOf(song)), "Your library", false, null, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, lyricsMode = true,
                                scrubber = {}, lyrics = { LyricsScreen(LyricsState(song.id, document = lyrics), song, 12_000, {}, {}, {}, {}, {}, embedded = true) })
                        }
                    }
                } }
            }
        }
        for (screen in listOf("listen", "search", "library", "queue", "sound", "lyrics", "artist")) {
            compose.runOnIdle { page.value = screen; scale.floatValue = 1f }
            for (theme in ThemeMode.entries) {
                compose.runOnIdle { mode.value = theme }
                capture("liner-$screen-state-${theme.name.lowercase()}")
            }
            compose.runOnIdle { scale.floatValue = 2f }
            when (screen) {
                "listen" -> compose.onNodeWithText("Find your own starting point").performScrollTo().assertIsDisplayed()
                "search" -> compose.onNodeWithContentDescription("Search music").assertIsDisplayed()
                "library" -> compose.onNodeWithText("Play").performScrollTo().assertIsDisplayed()
                "queue" -> compose.onNodeWithContentDescription("Drag to reorder ${song.title}").performScrollTo().assertIsDisplayed()
                "sound" -> { compose.onNode(hasScrollAction()).performScrollToNode(hasText("Volume normalization")); compose.onNodeWithText("Volume normalization").assertIsDisplayed() }
                "lyrics" -> compose.onNodeWithText("Import lyric file").assertIsDisplayed()
                "artist" -> compose.onNodeWithText("Play").performScrollTo().assertIsDisplayed()
            }
            capture("liner-$screen-font-200-reduced")
        }
        compose.runOnIdle { page.value = "search"; scale.floatValue = 1f; search.value = SearchState(query = "loading", loading = true) }
        capture("liner-search-loading")
        compose.runOnIdle { search.value = SearchState(query = "error", error = "Couldn't reach the catalogue. Try again.") }
        compose.onNodeWithText("Try again").assertIsDisplayed()
        capture("liner-search-error")
    }
}
