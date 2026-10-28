package app.melo

import android.app.Application
import app.melo.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LivePersonalDiscoveryTest {
    @Test(timeout = 150_000) fun realCatalogueBuildsDiscoveryMixesThatSurviveAnOfflineRestart() = runBlocking {
        assumeTrue(System.getProperty("melo.liveTests") == "true")
        NewPipe.init(ExtractorDownloader(), Localization("en", "GB"), ContentCountry("GB"))
        val cache = CatalogueCache(File(RuntimeEnvironment.getApplication().cacheDir, "live-discovery-${java.util.UUID.randomUUID()}"))
        val music = MusicRepository(SourceInfoStore(), cache)
        val searched = music.search("Coldplay Yellow", SearchFilter.SONGS)
        val seed = searched.items.first { ArtistIdentity.matches(it, "Coldplay") }
        val library = LibraryState(liked = listOf(seed), history = listOf(seed),
            listening = mapOf(seed.id to ListeningStats(plays = 4, completions = 3, listenedMs = 500_000)))
        val discovery = PersonalDiscoveryRepository(cache, music::radio, { true })
        discovery.refresh(library, .7f)
        val weekly = discovery.state.value.mixes.first { it.kind == DiscoveryKind.WEEKLY }.tracks
        assertTrue("The provider should return actual unseen recommendations", weekly.isNotEmpty())
        assertFalse(weekly.any { SongIdentity.titleKey(it) == SongIdentity.titleKey(seed) })
        val offlineMusic = MusicRepository(SourceInfoStore(), cache) { false }
        val restored = PersonalDiscoveryRepository(cache, { error("Offline restart must not access the provider") }, { false })
        restored.refresh(library, .7f)
        assertEquals(weekly, restored.state.value.mixes.first { it.kind == DiscoveryKind.WEEKLY }.tracks)
        assertEquals(searched.items, offlineMusic.search("Coldplay Yellow", SearchFilter.SONGS).items)
        println("LIVE_DISCOVERY searchCount=${searched.items.size}; weeklyCount=${weekly.size}; savedRestart=passed")
    }
}
