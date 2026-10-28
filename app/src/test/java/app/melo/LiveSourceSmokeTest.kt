package app.melo

import app.melo.data.ExtractorDownloader
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Opt-in real network checks. They never run as part of the offline test suite. */
class LiveSourceSmokeTest {
    private val downloader = ExtractorDownloader()
    @Before fun setUp() {
        assumeTrue(System.getProperty("melo.liveTests") == "true")
        NewPipe.init(downloader, Localization("en", "GB"), ContentCountry("GB"))
    }
    @Test(timeout = 120_000) fun searchResolveAndReadAudio() {
        val start = System.nanoTime()
        val search = ServiceList.YouTube.getSearchExtractor("Coldplay Yellow", listOf("music_songs"), "")
        search.fetchPage()
        val first = search.initialPage.items.filterIsInstance<StreamInfoItem>().first()
        val searched = System.nanoTime()
        val info = StreamInfo.getInfo(ServiceList.YouTube, first.url)
        val stream = info.audioStreams.filter { it.isUrl && it.deliveryMethod.name == "PROGRESSIVE_HTTP" }.maxByOrNull { it.averageBitrate }
        assertNotNull("At least one progressive audio source is needed", stream)
        val resolved = System.nanoTime()
        downloader.client.newCall(Request.Builder().url(stream!!.content).header("Range", "bytes=0-1023").header("User-Agent", ExtractorDownloader.USER_AGENT).build()).execute().use { response ->
            assertTrue("Audio request should succeed; HTTP ${response.code}", response.isSuccessful)
            assertTrue("Source should contain audio bytes", response.body!!.byteStream().read(ByteArray(1024)) > 0)
        }
        val read = System.nanoTime()
        println("LIVE_SOURCE song=${first.name}; searchMs=${(searched-start)/1_000_000}; resolveMs=${(resolved-searched)/1_000_000}; firstReadMs=${(read-resolved)/1_000_000}; bitrateKbps=${stream.averageBitrate}")
    }
    @Test(timeout = 120_000) fun catalogueFiltersAndPagination() {
        listOf("music_albums", "music_playlists", "music_artists").forEach { filter ->
            val extractor = ServiceList.YouTube.getSearchExtractor("Coldplay", listOf(filter), "")
            extractor.fetchPage()
            val page = extractor.initialPage
            assertTrue("$filter should return catalogue items", page.items.isNotEmpty())
            println("LIVE_CATALOG filter=$filter; count=${page.items.size}; firstType=${page.items.first().infoType}")
        }
        val extractor = ServiceList.YouTube.getSearchExtractor("jazz", listOf("music_songs"), "")
        extractor.fetchPage()
        val page = extractor.initialPage
        if (org.schabi.newpipe.extractor.Page.isValid(page.nextPage)) {
            assertTrue(extractor.getPage(page.nextPage).items.isNotEmpty())
            println("LIVE_PAGINATION passed")
        }
    }
}
