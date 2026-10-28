package app.melo

import app.melo.data.*
import app.melo.playback.AudioEngine
import org.junit.Assert.*
import org.junit.Test

class SearchRankingTest {
    @Test fun accentsAndPunctuationNormalize() { assertEquals("beyonce deja vu", SearchRanking.normalize("Beyoncé — Déjà Vu")) }
    @Test fun nativeScriptsArePreserved() { assertEquals("සිංහල தமிழ்", SearchRanking.normalize("සිංහල தமிழ்")) }
    @Test fun exactSongBeatsAnUnrequestedCover() {
        val cover = Track("cover", "Yellow (cover)", "Acoustic sessions")
        val original = Track("original", "Yellow", "Coldplay")
        assertEquals("original", SearchRanking.rank("yellow", listOf(cover, original)).first().id)
    }
    @Test fun deliberateVariantIsRespected() {
        val original = Track("original", "Yellow", "Coldplay")
        val cover = Track("cover", "Yellow cover", "Acoustic sessions")
        assertEquals("cover", SearchRanking.rank("yellow cover", listOf(original, cover)).first().id)
    }
    @Test fun deduplicationUsesSourceIdRatherThanTitle() {
        val a = Track("a", "One", "Artist")
        val b = a.copy(id = "b")
        assertEquals(listOf(a, b), SearchRanking.rank("One", listOf(a, a, b)))
    }
    @Test fun urlsAreRestrictedToSupportedTrackHosts() {
        assertTrue(MusicRepository.isTrackUrl("https://music.youtube.com/watch?v=abc"))
        assertTrue(MusicRepository.isTrackUrl("https://youtu.be/abc"))
        assertFalse(MusicRepository.isTrackUrl("https://youtube.com.evil.test/watch?v=abc"))
        assertFalse(MusicRepository.isTrackUrl("file:///etc/passwd"))
        assertFalse(MusicRepository.isTrackUrl("https://www.youtube.com/playlist?list=abc"))
    }
    @Test fun cacheKeysSeparateQualityWithoutTemporaryUrl() {
        assertNotEquals(AudioEngine.cacheKey("track", true), AudioEngine.cacheKey("track", false))
        assertEquals(AudioEngine.cacheKey("track", true), AudioEngine.cacheKey("track", true))
    }
    @Test fun durationsFormatLongTracks() { assertEquals("0:00", formatTime(-1)); assertEquals("3:09", formatTime(189)); assertEquals("1:01:01", formatTime(3661)) }
}
