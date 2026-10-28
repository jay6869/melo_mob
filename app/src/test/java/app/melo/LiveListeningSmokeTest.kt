package app.melo

import app.melo.data.*
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class LiveListeningSmokeTest {
    @Test(timeout = 120_000) fun autocompleteAndOnlineLyricFormatAreAvailable() = runBlocking {
        assumeTrue(System.getProperty("melo.liveTests") == "true")
        val downloader = ExtractorDownloader()
        NewPipe.init(downloader, Localization("en", "GB"), ContentCountry("GB"))
        val suggestions = MusicRepository(SourceInfoStore()).suggestions("coldpaly")
        assertTrue(suggestions.isNotEmpty())
        val request = Request.Builder().url("https://lrclib.net/api/get?track_name=I%20Want%20to%20Live&artist_name=Borislav%20Slavov&duration=233")
            .header("User-Agent", "Melo/0.3.0 (android-app://app.melo)").build()
        downloader.client.newCall(request).execute().use { response ->
            assertTrue("Lyrics endpoint HTTP ${response.code}", response.isSuccessful)
            val json = JSONObject(response.body!!.string())
            val lyrics = LrcParser.parse(json.optString("syncedLyrics"))
            assertTrue(lyrics.synced)
            println("LIVE_LISTENING autocompleteCount=${suggestions.size}; syncedLyricLines=${lyrics.lines.size}")
        }
    }
}
