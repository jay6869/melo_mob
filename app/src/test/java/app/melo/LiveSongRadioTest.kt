@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo

import android.app.Application
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import app.melo.data.*
import app.melo.playback.AudioEngine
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LiveSongRadioTest {
    @Test(timeout = 150_000) fun playsTheSeedAndAStationPickThroughAndroidsMediaDataSource() = runBlocking {
        assumeTrue(System.getProperty("melo.liveTests") == "true")
        val client = ExtractorDownloader()
        NewPipe.init(client, Localization("en", "GB"), ContentCountry("GB"))
        val context = RuntimeEnvironment.getApplication()
        val library = LibraryStore(context)
        var network = "first-network"
        val sources = SourceInfoStore { network }
        val music = MusicRepository(sources)
        val engine = AudioEngine(context, client.client, library, sources).apply { networkId = { network } }
        try {
            val seed = music.search("Sade Smooth Operator", SearchFilter.SONGS).items.first()
            val picks = SongRadio.tracks(seed, music.radio(seed), LibraryState(), emptyList(), true, .65f)
            assertTrue("Expected matching recordings", picks.isNotEmpty())
            for (track in listOf(seed, picks.first())) {
                val source = engine.dataSourceFactory.createDataSource()
                try {
                    val length = source.open(DataSpec(engine.mediaItem(track).localConfiguration!!.uri))
                    val input = DefaultExtractorInput(source, 0, length)
                    val readers = DefaultExtractorsFactory().createExtractors()
                    try {
                        assertTrue("Media3 must recognise the audio container", readers.any {
                            input.resetPeekPosition()
                            it.sniff(input)
                        })
                    } finally { readers.forEach { it.release() } }
                    val buffer = ByteArray(8192)
                    var bytes = 0
                    while (bytes < 65_536) {
                        val n = input.read(buffer, 0, buffer.size)
                        assertTrue("Audio ended before the first 64 KiB", n > 0)
                        bytes += n
                    }
                    println("STREAMED ${track.title}: $bytes bytes")
                } finally { source.close() }
            }
            assertTrue(engine.quality(seed.url).isNotBlank())
            network = "second-network"
            assertTrue("A handoff must discard the previous network's signed URL", engine.quality(seed.url).isEmpty())
            val resumed = engine.dataSourceFactory.createDataSource()
            try {
                resumed.open(DataSpec.Builder().setUri(engine.mediaItem(seed).localConfiguration!!.uri)
                    .setPosition(512L * 1024).setLength(8192).build())
                assertTrue(resumed.read(ByteArray(8192), 0, 8192) > 0)
                assertTrue(engine.quality(seed.url).isNotBlank())
            } finally { resumed.close() }
            println("RADIO ${picks.size} picks")
        } finally { engine.cache.release(); library.close() }
    }
}
