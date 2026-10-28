package app.melo

import android.app.Application
import app.melo.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class InsightsTest {
    private val monday = LocalDate.of(2026, 10, 19)
    private val a = Track("https://music.youtube.com/watch?v=aaaaaaaaaaa", "Paradise", "Coldplay")
    private val b = Track("b", "Somewhere Only We Know", "Keane")

    @Test fun weeksStartOnMondayAndExcludeNeighbouringPeriods() {
        val rows = listOf(DailyListening(a, monday.minusDays(1), 999_000, 3), DailyListening(a, monday, 60_000, 1),
            DailyListening(b, monday.plusDays(6), 120_000, 2), DailyListening(a, monday.plusDays(7), 999_000, 3))
        val report = ListeningInsights.summarize(rows, InsightPeriod.WEEK, monday.plusDays(6))
        assertEquals(monday, report.start); assertEquals(180_000L, report.listenedMs); assertEquals(3, report.plays)
        assertEquals(2, report.activeDays); assertEquals(7, report.days.size); assertEquals(0L, report.days[monday.plusDays(1)])
        assertEquals(b, report.tracks.first().track); assertEquals("Keane", report.artists.first().name)
    }
    @Test fun calendarMonthsHandleLeapYearsAndMergeVideoUrlAliases() {
        val leap = LocalDate.of(2024, 2, 1)
        val alias = a.copy(id = "https://www.youtube.com/watch?v=aaaaaaaaaaa")
        val rows = listOf(DailyListening(a, leap, 60_000, 1), DailyListening(alias, leap.plusDays(28), 90_000, 1),
            DailyListening(b, leap.plusMonths(1), 999_000, 2))
        val report = ListeningInsights.summarize(rows, InsightPeriod.MONTH, leap.plusDays(14))
        assertEquals(29, report.days.size); assertEquals(150_000L, report.listenedMs)
        assertEquals(1, report.tracks.size); assertEquals(2, report.tracks.single().plays)
    }
    @Test fun datedListeningPersistsWithoutInventingDatesForOldTotals() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = LibraryStore(context)
        store.recordListening(a, 180_000, false, true)
        assertEquals(0L, store.insights(InsightPeriod.WEEK, monday).listenedMs)
        store.recordInsight(a, 30_000, monday); store.recordInsight(a, 45_000, monday)
        store.recordInsight(b, 120_000, monday.plusDays(1)); store.close()
        val reopened = LibraryStore(context)
        assertEquals(195_000L, reopened.insights(InsightPeriod.WEEK, monday).listenedMs)
        reopened.clearHistory()
        assertEquals(0L, reopened.insights(InsightPeriod.WEEK, monday).listenedMs)
        reopened.close()
    }
    @Test fun versionThreeUpgradePreservesTasteAndCreatesInsightStorage() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        LibraryStore(context).apply {
            toggleLike(a); recordListening(a, 180_000, false, true); recordTransition("coldplay", "keane", false)
            writableDatabase.execSQL("DROP TABLE listening_days"); writableDatabase.version = 3; close()
        }
        val upgraded = LibraryStore(context); upgraded.load()
        assertEquals(listOf(a), upgraded.state.value.liked)
        assertEquals(1, upgraded.state.value.listening[a.id]?.plays)
        assertEquals(TransitionStats(1, 0), upgraded.state.value.transitions["coldplay"]?.get("keane"))
        upgraded.recordInsight(a, 30_000, monday)
        assertEquals(30_000L, upgraded.insights(InsightPeriod.WEEK, monday).listenedMs); upgraded.close()
    }
    @Test fun artistMatchingDoesNotMixUnrelatedArtistsAndHandlesUploadCredits() {
        assertTrue(ArtistIdentity.matches(a.copy(title = "Coldplay - Paradise [Official Video]", artist = "Upload channel"), "Coldplay"))
        assertTrue(ArtistIdentity.matches(a.copy(artist = "Coldplay - Topic"), "Coldplay"))
        assertFalse(ArtistIdentity.matches(b, "Coldplay"))
        assertEquals("Coldplay", ArtistIdentity.name(a.copy(artist = "Coldplay - Topic")))
    }
}
