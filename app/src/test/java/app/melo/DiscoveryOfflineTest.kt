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
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DiscoveryOfflineTest {
    private fun folder() = File(RuntimeEnvironment.getApplication().cacheDir, "discovery-${java.util.UUID.randomUUID()}")
    private val seed = Track("seed", "Seed song", "Favourite artist", durationSeconds = 200)
    private val candidates = (1..30).map { Track("new$it", "Find $it", "Artist $it", durationSeconds = 210) }
    private val library = LibraryState(liked = listOf(seed), history = listOf(seed))
    private val time = LocalDateTime.of(2026, 10, 28, 8, 0)

    @Test fun catalogueSurvivesRestartAndOldOrCorruptSnapshotsAreIgnored() = runBlocking {
        val folder = folder(); var clock = 1_000_000L
        CatalogueCache(folder) { clock }.write("search:test", candidates, "corrected")
        val restored = CatalogueCache(folder) { clock }.read("search:test")!!
        assertEquals(candidates, restored.tracks); assertEquals("corrected", restored.suggestion)
        clock += CatalogueCache.MAX_AGE_MS + 1
        assertNull(CatalogueCache(folder) { clock }.read("search:test"))
        folder.listFiles()!!.first().writeText("{broken")
        assertNull(CatalogueCache(folder) { clock }.read("search:test"))
    }
    @Test fun savedSearchAndRadioAreServedWithoutAnyNetworkLookup() = runBlocking {
        val cache = CatalogueCache(folder())
        cache.write("search:music_songs:yellow", candidates)
        cache.write("radio:seed", candidates)
        val music = MusicRepository(SourceInfoStore(), cache) { false }
        val search = music.search("Yellow", SearchFilter.SONGS)
        assertTrue(search.saved); assertNull(search.cursor); assertEquals(candidates, search.items)
        assertEquals(candidates, music.radio(seed))
        assertTrue(music.suggestions("yellow").isEmpty())
        try { music.search("never cached", SearchFilter.SONGS); fail("Expected immediate offline failure") }
        catch (_: java.net.UnknownHostException) { }
    }
    @Test fun completeMixesSurviveOfflineRestartAndFeedbackRemovesASavedFind() = runBlocking {
        val cache = CatalogueCache(folder()); var calls = 0
        val online = PersonalDiscoveryRepository(cache, { calls++; candidates }, { true }, { time })
        online.refresh(library, .65f)
        assertEquals(1, calls)
        val original = online.state.value.mixes.first { it.kind == DiscoveryKind.WEEKLY }.tracks
        assertTrue(original.isNotEmpty())
        val offline = PersonalDiscoveryRepository(cache, { error("Network must not be called offline") }, { false }, { time })
        offline.refresh(library, .65f)
        assertTrue(offline.state.value.saved)
        assertEquals(original, offline.state.value.mixes.first { it.kind == DiscoveryKind.WEEKLY }.tracks)
        assertTrue(offline.state.value.mixes.first { it.kind == DiscoveryKind.DAILY }.tracks.any { it in candidates })
        offline.refresh(library.copy(dismissed = setOf(original.first().id)), .65f)
        assertFalse(offline.state.value.mixes.any { mix -> mix.tracks.any { it.id == original.first().id } })
    }
    @Test fun weeklyMixStaysStableAndRepeatedLibraryUpdatesReuseCandidatePools() = runBlocking {
        val cache = CatalogueCache(folder()); var calls = 0
        val repository = PersonalDiscoveryRepository(cache, { calls++; candidates }, { true }, { time })
        repository.refresh(library, .65f)
        val first = repository.state.value.mixes.first { it.kind == DiscoveryKind.WEEKLY }.tracks
        repository.refresh(library.copy(listening = mapOf(seed.id to ListeningStats(plays = 4, completions = 3))), .8f)
        assertEquals(1, calls)
        assertEquals(first, repository.state.value.mixes.first { it.kind == DiscoveryKind.WEEKLY }.tracks)
    }
    @Test fun providerFailureKeepsSavedMixesAndCannotCrashStartup() = runBlocking {
        val cache = CatalogueCache(folder())
        PersonalDiscoveryRepository(cache, { candidates }, { true }, { time }).refresh(library, .65f)
        val failed = PersonalDiscoveryRepository(cache, { throw IOException("temporary disconnect") }, { true }, { time })
        failed.refresh(library, .65f)
        assertTrue(failed.state.value.saved); assertFalse(failed.state.value.refreshing)
        assertTrue(failed.state.value.mixes.first { it.kind == DiscoveryKind.WEEKLY }.tracks.isNotEmpty())
        assertTrue(failed.state.value.mixes.first { it.kind == DiscoveryKind.DAILY }.tracks.any { it in candidates })
        failed.clear()
        val restored = PersonalDiscoveryRepository(cache, { error("offline") }, { false }, { time })
        restored.refresh(LibraryState(), .65f)
        assertTrue(restored.state.value.mixes.all { it.tracks.isEmpty() })
    }
    @Test fun dayPartLearningPersistsAndClearingHistoryRemovesIt() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = LibraryStore(context)
        store.recordInsight(seed, 90_000, LocalDate.of(2026, 10, 28), ListeningMoment.MORNING)
        store.createPlaylistWithTracks("Saved mix", candidates)
        store.close()
        val reopened = LibraryStore(context); reopened.load()
        assertEquals(90_000L, reopened.state.value.moments[ListeningMoment.MORNING]?.get(seed.id))
        assertEquals(candidates, reopened.state.value.playlists.single().tracks)
        reopened.clearHistory(); assertTrue(reopened.state.value.moments.isEmpty())
        assertEquals(candidates, reopened.state.value.playlists.single().tracks)
        reopened.close()
    }
    @Test fun metadataCacheStaysBounded() = runBlocking {
        val folder = folder(); val cache = CatalogueCache(folder)
        repeat(90) { cache.write("key$it", listOf(seed)) }
        assertTrue(folder.listFiles()!!.count { it.extension == "json" } <= 80)
    }
}
