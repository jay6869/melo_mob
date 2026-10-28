package app.melo

import android.app.Application
import app.melo.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LiveArtistTest {
    @Test(timeout = 120_000) fun artistProfileSongsAndAlbumsLoadFromTheRealCatalogue() = runBlocking {
        assumeTrue(System.getProperty("melo.liveTests") == "true")
        NewPipe.init(ExtractorDownloader(), Localization("en", "GB"), ContentCountry("GB"))
        val music = MusicRepository(SourceInfoStore())
        val artist = music.artist(Track("seed", "Yellow", "Coldplay"))
        assertTrue(artist.artist.title.contains("Coldplay", true)); assertTrue(artist.artist.artwork.isNotBlank())
        val songs = music.artistCatalogue(artist.artist.title, false)
        val albums = music.artistCatalogue(artist.artist.title, true)
        assertTrue("Artist page needs actual songs", songs.items.isNotEmpty())
        assertTrue("Artist page needs actual albums", albums.items.isNotEmpty())
        assertTrue(songs.items.all { ArtistIdentity.matches(it, artist.artist.title) })
        assertTrue(albums.items.all { it.kind == ItemKind.ALBUM })
        println("LIVE_ARTIST name=${artist.artist.title}; songs=${songs.items.size}; albums=${albums.items.size}")
    }
}
