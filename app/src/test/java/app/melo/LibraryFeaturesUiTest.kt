package app.melo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryFeaturesUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val song = Track("a", "Morning light", "The Paper Kites", durationSeconds = 210)
    private val album = Track("album", "Twelvefour", "The Paper Kites", kind = ItemKind.ALBUM)
    private val mode = mutableStateOf(ThemeMode.LIGHT)
    private fun capture(name: String) {
        ThemeMode.entries.forEach { theme ->
            compose.runOnIdle { mode.value = theme }; compose.waitForIdle()
            compose.runOnUiThread {
                val view = compose.activity.window.decorView
                val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(image))
                val target = File(requireNotNull(System.getProperty("melo.screenshotDir")), "$name-${theme.name.lowercase()}.png")
                target.parentFile?.mkdirs(); target.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; image.recycle()
            }
        }
    }
    @Test fun personalisedMixesOpenCorrectCollectionsAndKeepAllThreeThemes() {
        var opened: DiscoveryKind? = null; var refreshed = false
        val mixes = DiscoveryKind.entries.map { kind -> DiscoveryMix(kind, when (kind) {
            DiscoveryKind.DAILY -> "Daily mix"; DiscoveryKind.WEEKLY -> "Weekly discoveries"
            DiscoveryKind.MOMENT -> "Morning mix"; DiscoveryKind.REPEAT -> "On repeat"
        }, "Inspired by your listening", "2026-10-28", listOf(song)) }
        val state = mutableStateOf(PersonalDiscoveryState(mixes))
        val online = mutableStateOf(true)
        compose.setContent { MeloTheme(mode.value) { Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
            PersonalMixShelf(state.value, online.value, { opened = it }, { refreshed = true })
        } } }
        compose.onNodeWithContentDescription("Open Daily mix").performClick(); assertEquals(DiscoveryKind.DAILY, opened)
        compose.onNodeWithContentDescription("Refresh mixes").performClick(); assertTrue(refreshed)
        capture("melo-personal-discovery")
        compose.runOnIdle { online.value = false; state.value = state.value.copy(saved = true) }
        compose.onNodeWithContentDescription("Refresh mixes").assertIsNotEnabled()
        compose.onNodeWithText("Saved mixes · download songs to listen offline").assertIsDisplayed()
    }
    @Test fun artistTabsShowCatalogueFavouritesAndHistory() {
        var played: Track? = null
        compose.setContent { MeloTheme(mode.value) { Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
            ArtistScreen(ArtistState(ArtistProfile(Track("artist", "The Paper Kites", "Artist", kind = ItemKind.ARTIST)), false, listOf(song), listOf(album)),
                LibraryState(liked = listOf(song), history = listOf(song)), emptyList(), null, {}, { track, _ -> played = track }, {}, {}, {}, {}, {}, {})
        } } }
        compose.onAllNodesWithText(song.title).onFirst().performScrollTo().performClick(); assertEquals(song, played)
        capture("melo-artist")
        compose.onNode(hasText("Albums") and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).performClick(); compose.onNodeWithText(album.title).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Favourites") and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).performClick(); compose.onNodeWithText(song.title).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("History") and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).performClick(); compose.onNodeWithText(song.title).performScrollTo().assertIsDisplayed()
    }
    @Test fun insightsExposePeriodControlsAndListeningTotalsInAllThemes() {
        val date = LocalDate.of(2026, 10, 19)
        val report = ListeningInsights.summarize(listOf(DailyListening(song, date, 5_400_000, 12)), InsightPeriod.WEEK, date)
        var period: InsightPeriod? = null; var moved = 0
        compose.setContent { MeloTheme(mode.value) { Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
            InsightsScreen(report, {}, { period = it }, { moved = it }, { _, _ -> }, {})
        } } }
        compose.onAllNodesWithText("1 h 30 min").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Month").performClick(); assertEquals(InsightPeriod.MONTH, period)
        compose.onNodeWithContentDescription("Previous period").performClick(); assertEquals(-1, moved)
        capture("melo-insights")
    }
    @Test fun downloadsOfferOfflinePlaybackExportAndRetry() {
        val complete = DownloadEntry(song, path = "/test/audio.m4a", status = DownloadStatus.COMPLETE)
        val failed = DownloadEntry(song.copy(id = "b", title = "Another day"), status = DownloadStatus.FAILED, message = "Check your connection and retry.")
        var played: Track? = null; var exported = false; var retried = false
        compose.setContent { MeloTheme(mode.value) { Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
            DownloadsScreen(listOf(complete, failed), emptySet(), null, {}, { track, _ -> played = track }, {}, {}, {}, {}, { retried = true }, {}, { exported = true })
        } } }
        compose.onNodeWithText(song.title).performClick(); assertEquals(song, played)
        compose.onNodeWithText("Save a copy").performClick(); assertTrue(exported)
        compose.onNodeWithContentDescription("Retry download of Another day").performClick(); assertTrue(retried)
        capture("melo-downloads")
    }
    @Test fun sessionChoicesAreSelectableAndAccessible() {
        val selected = mutableStateOf(SessionMode.AUTOMATIC)
        compose.setContent { MeloTheme(mode.value) { Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
            SessionModePicker(selected.value) { selected.value = it }
        } } }
        listOf(SessionMode.KEEP_MOOD, SessionMode.EXPLORE, SessionMode.AVOID_REPEATS).forEach { choice ->
            compose.onNode(hasText(choice.label) and isSelectable()).performClick()
            assertEquals(choice, selected.value)
        }
        capture("melo-session")
    }
}

