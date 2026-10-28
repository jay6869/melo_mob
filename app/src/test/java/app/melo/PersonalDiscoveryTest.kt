package app.melo

import app.melo.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class PersonalDiscoveryTest {
    private val time = LocalDateTime.of(2026, 10, 28, 8, 0)
    private fun song(id: String, artist: String = "Artist $id") = Track(id, "Song $id", artist, durationSeconds = 210)
    private val known = (1..12).map { song("known$it") }
    private val fresh = (1..60).map { song("fresh$it") }
    private val library = LibraryState(liked = known, history = known,
        listening = known.associate { it.id to ListeningStats(plays = 4, completions = 3, listenedMs = 600_000) })

    @Test fun dailyMixIsDeterministicAndHonoursDiscoveryChoice() {
        val familiar = PersonalDiscoveryEngine.build(DiscoveryKind.DAILY, fresh, library, 0f, time, 12)
        val discovery = PersonalDiscoveryEngine.build(DiscoveryKind.DAILY, fresh, library, 1f, time, 12)
        assertTrue(familiar.tracks.all { it in known })
        assertTrue(discovery.tracks.all { it in fresh })
        assertEquals(discovery, PersonalDiscoveryEngine.build(DiscoveryKind.DAILY, fresh, library, 1f, time, 12))
        assertEquals(12, discovery.tracks.size)
    }
    @Test fun weeklyFindsExcludeOtherUploadsOfHeardSongsAndRejectedRecordings() {
        val duplicate = known.first().copy(id = "another-upload", title = known.first().title + " (Official Audio)")
        val rejected = fresh.first(); val skipped = fresh[1]
        val state = library.copy(dismissed = setOf(rejected.id), listening = library.listening + (skipped.id to ListeningStats(skips = 3)))
        val result = PersonalDiscoveryEngine.build(DiscoveryKind.WEEKLY, listOf(duplicate) + fresh, state, .6f, time)
        assertTrue(result.tracks.isNotEmpty())
        assertFalse(result.tracks.any { it.id in setOf(duplicate.id, rejected.id, skipped.id) || it in known })
        assertEquals(result.tracks.size, result.tracks.distinctBy(SongIdentity::titleKey).size)
    }
    @Test fun actualMorningHabitsChangeTheMomentMix() {
        val morning = known.last(); val evening = known.first()
        val state = library.copy(moments = mapOf(ListeningMoment.MORNING to mapOf(morning.id to 30_000_000L),
            ListeningMoment.EVENING to mapOf(evening.id to 30_000_000L)))
        assertEquals(morning.id, PersonalDiscoveryEngine.build(DiscoveryKind.MOMENT, emptyList(), state, .5f, time).tracks.first().id)
        assertEquals(evening.id, PersonalDiscoveryEngine.build(DiscoveryKind.MOMENT, emptyList(), state, .5f, time.withHour(19)).tracks.first().id)
    }
    @Test fun onRepeatNeedsPositiveRealListeningRatherThanJustStartingATrack() {
        val short = song("short"); val favourite = song("favourite"); val skipped = song("skipped")
        val state = LibraryState(history = listOf(short, favourite, skipped), listening = mapOf(
            short.id to ListeningStats(plays = 1, listenedMs = 5_000), favourite.id to ListeningStats(plays = 3, completions = 2, listenedMs = 400_000),
            skipped.id to ListeningStats(plays = 3, skips = 3, listenedMs = 70_000)))
        assertEquals(listOf(favourite), PersonalDiscoveryEngine.build(DiscoveryKind.REPEAT, fresh, state, .5f, time).tracks)
    }
    @Test fun weeklyPeriodUsesLocalMondayAndMomentUsesTheCurrentDayPart() {
        assertEquals("2026-10-26", PersonalDiscoveryEngine.period(DiscoveryKind.WEEKLY, time))
        assertEquals("2026-10-26", PersonalDiscoveryEngine.period(DiscoveryKind.WEEKLY, time.plusDays(4)))
        assertEquals("2026-11-02", PersonalDiscoveryEngine.period(DiscoveryKind.WEEKLY, time.plusDays(5)))
        assertNotEquals(PersonalDiscoveryEngine.period(DiscoveryKind.MOMENT, time), PersonalDiscoveryEngine.period(DiscoveryKind.MOMENT, time.withHour(18)))
        assertEquals(ListeningMoment.NIGHT, ListeningMoment.at(2))
    }
    @Test fun seedsSpreadAcrossArtistsAndRespectFeedback() {
        val seed = known.first()
        val state = library.copy(liked = List(8) { seed.copy(id = "same$it") } + known.drop(1), dismissed = setOf(known[1].id))
        val seeds = PersonalDiscoveryEngine.seeds(state, LocalDate.of(2026, 10, 28))
        assertEquals(4, seeds.size)
        assertEquals(4, seeds.distinctBy(SongIdentity::artistKey).size)
        assertFalse(seeds.any { it.id == known[1].id })
    }
    @Test fun noListeningProducesAnHonestEmptyStateAndInvalidSliderCannotCrashRanking() {
        assertTrue(PersonalDiscoveryEngine.build(DiscoveryKind.WEEKLY, emptyList(), LibraryState(), .5f, time).tracks.isEmpty())
        assertTrue(PersonalDiscoveryEngine.build(DiscoveryKind.DAILY, fresh, library, Float.NaN, time).tracks.isNotEmpty())
    }
}
