package app.melo

import app.melo.data.*
import app.melo.playback.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class ListeningFeaturesTest {
    @Test fun typoRankingAndAutocompleteFindLikelyWords() {
        val yellow = Track("y", "Yellow", "Coldplay")
        assertEquals("y", SearchRanking.rank("yelow", listOf(Track("x", "Other", "Band"), yellow)).first().id)
        assertEquals("Coldplay", FuzzyMatch.suggestions("coldpaly", listOf("Radiohead", "Coldplay")).first())
        assertEquals(listOf("Yellow"), FuzzyMatch.suggestions("yel", listOf("Yellow", "Other")))
    }
    @Test fun versionAndDurationFiltersRespectBoundaries() {
        val original = Track("o", "Yellow (Official Audio)", "Coldplay", durationSeconds = 180)
        val live = original.copy(id = "l", title = "Yellow live", durationSeconds = 301)
        val cover = original.copy(id = "c", title = "Yellow cover", durationSeconds = 179)
        assertEquals(listOf(original), SearchOptions(SongVersion.ORIGINAL).apply(listOf(original, live, cover)))
        assertEquals(listOf(live), SearchOptions(SongVersion.LIVE, SongDuration.LONG).apply(listOf(original, live)))
        assertEquals(listOf(cover), SearchOptions(duration = SongDuration.SHORT).apply(listOf(original, cover)))
        assertTrue(SearchOptions(duration = SongDuration.SHORT).apply(listOf(original.copy(durationSeconds = 0))).isEmpty())
        assertEquals("Yellow live", SearchOptions(SongVersion.LIVE).effectiveQuery("Yellow"))
        assertEquals("Yellow live", SearchOptions(SongVersion.LIVE).effectiveQuery("Yellow live"))
    }
    @Test fun recommendationMixRespondsToDiscoveryAndRejectsFeedback() {
        val known = (1..6).map { Track("k$it", "Known $it", "Artist $it") }
        val fresh = (1..6).map { Track("n$it", "New $it", "New artist $it") }
        val state = LibraryState(liked = known, history = known, dismissed = setOf("n1"), listening = mapOf("n2" to ListeningStats(skips = 3)))
        val familiar = RecommendationEngine.rank(fresh, state, 0f, 4)
        val discovery = RecommendationEngine.rank(fresh, state, 1f, 4)
        assertTrue(familiar.all { it.id.startsWith("k") })
        assertTrue(discovery.all { it.id.startsWith("n") })
        assertFalse(discovery.any { it.id in setOf("n1", "n2") })
    }
    @Test fun replayAndLikesImproveRecommendationSeeds() {
        val a = Track("a", "A", "A"); val b = Track("b", "B", "B")
        val state = LibraryState(history = listOf(a, b), listening = mapOf("b" to ListeningStats(plays = 5, replays = 4, completions = 4)))
        assertEquals(b, RecommendationEngine.seeds(state).first())
        assertTrue(ListeningStats(skips = 3).affinity() < ListeningStats().affinity())
    }
    @Test fun familiarityChoiceTakesPriorityOverArtistDiversity() {
        val known = (1..6).map { Track("k$it", "Known $it", "One favourite artist") }
        val fresh = (1..6).map { Track("n$it", "New $it", "New artist $it") }
        val mix = RecommendationEngine.rank(fresh, LibraryState(liked = known), 0f, 6)
        assertEquals(6, mix.size)
        assertTrue(mix.all { it.id.startsWith("k") })
    }
    @Test fun lrcHandlesFractionsMultipleTimesOffsetsAndPlainFiles() {
        val lyrics = LrcParser.parse("\uFEFF[ar:Test]\n[offset:500]\n[00:01.20][00:03.250]First line\n[00:02.005]Second line\n[00:99]Invalid")
        assertEquals(listOf(700L, 1505L, 2750L), lyrics.lines.map { it.timeMs })
        assertEquals(-1, lyrics.activeLine(699))
        assertEquals(0, lyrics.activeLine(700))
        assertEquals(2, lyrics.activeLine(9999))
        assertEquals(1, lyrics.copy(offsetMs = 500).activeLine(1005))
        val plain = LrcParser.parse("[ar:Test]\nA plain line\nAnother line")
        assertFalse(plain.synced); assertEquals("A plain line\nAnother line", plain.plain)
    }
    @Test fun lyricsMetadataCleaningDoesNotRemoveVersionNames() {
        assertEquals("Yellow", LyricsRepository.cleanTitle("Coldplay - Yellow (Official Video)", "Coldplay"))
        assertEquals("Yellow (Live)", LyricsRepository.cleanTitle("Yellow (Live)", "Coldplay"))
    }
    @Test fun settingsRoundTripAndClampUntrustedValues() {
        val value = AudioSettings(true, listOf(-2, 0, 3, 2, 0), 4, true, 1.2f, true, 5f)
        assertEquals(value, AudioSettings.fromJson(value.toJson()))
        val bad = AudioSettings(bands = listOf(99), bassDb = 40, speed = Float.NaN, crossfadeSeconds = -4f).safe()
        assertEquals(listOf(12, 0, 0, 0, 0), bad.bands); assertEquals(12, bad.bassDb)
        assertEquals(1f, bad.speed); assertEquals(0f, bad.crossfadeSeconds)
        assertEquals(AudioSettings(), AudioSettings.fromJson("corrupt"))
    }
    @Test fun flatDspIsBitExactAndChannelsDoNotBleed() {
        val samples = shortArrayOf(-32768, -1234, 0, 5000, 32767, 123)
        assertArrayEquals(samples, process(PcmDsp(48_000, 2), samples, AudioSettings()))
        val stereo = ShortArray(4096) { if (it % 2 == 0) (sin(it * .03) * 10000).toInt().toShort() else 0 }
        val output = process(PcmDsp(48_000, 2), stereo, AudioSettings(true, listOf(6, 0, 0, 0, 0), 6))
        assertTrue(output.indices.filter { it % 2 == 1 }.all { output[it] == 0.toShort() })
        assertTrue(output.any { it != 0.toShort() })
    }
    @Test fun normalizationReducesLoudRecordingWithoutOverflow() {
        val dsp = PcmDsp(48_000, 1)
        val loud = ShortArray(4800) { (sin(2 * PI * 440 * it / 48_000) * 28000).roundToInt().toShort() }
        var output = loud
        repeat(50) { output = process(dsp, loud, AudioSettings(normalize = true)) }
        assertTrue(output.maxOf { abs(it.toInt()) } < 15000)
        val boosted = process(PcmDsp(48_000, 1), loud, AudioSettings(true, List(5) { 12 }, 12, true))
        assertTrue(boosted.maxOf { abs(it.toInt()) } < 32767)
        assertTrue(boosted.any { abs(it.toInt()) > 100 })
    }
    @Test fun bassAndEqualizerShapeTheirIntendedFrequencies() {
        fun tone(frequency: Int) = ShortArray(48_000) { (sin(2 * PI * frequency * it / 48_000) * 3000).roundToInt().toShort() }
        fun rms(values: ShortArray) = sqrt(values.drop(2048).sumOf { it.toDouble() * it } / (values.size - 2048))
        fun level(frequency: Int, audio: AudioSettings) = rms(process(PcmDsp(48_000, 1), tone(frequency), audio))
        val bass = AudioSettings(bassDb = 6)
        assertTrue(level(50, bass) > level(5000, bass) * 1.5)
        val vocal = AudioSettings(equalizer = true, bands = listOf(0, 0, 6, 0, 0))
        assertTrue(level(910, vocal) > level(5000, vocal) * 1.5)
    }
    @Test fun listeningClockExcludesPauseAndSeeking() {
        val clock = ListeningClock()
        clock.sample(0, 0, true, 1f); clock.sample(1000, 1000, true, 1f)
        clock.sample(2000, 90_000, true, 1f)
        clock.sample(3000, 90_000, false, 1f); clock.sample(4000, 90_000, false, 1f)
        assertEquals(1000L, clock.listenedMs)
        assertEquals(1000L, clock.consumedMediaMs)
        clock.reset(); assertEquals(0L, clock.listenedMs)
        clock.sample(0, 0, true, 2f); clock.sample(1000, 2000, true, 2f)
        assertEquals(1000L, clock.listenedMs); assertEquals(2000L, clock.consumedMediaMs)
    }
    @Test fun fadeGainsAreComplementaryAndBounded() {
        assertEquals(1f to 0f, FadeEnvelope.gains(-1f))
        assertEquals(0f to 1f, FadeEnvelope.gains(2f))
        repeat(101) { val gains = FadeEnvelope.gains(it / 100f); assertEquals(1f, gains.first + gains.second, .0001f) }
    }
    private fun process(dsp: PcmDsp, samples: ShortArray, settings: AudioSettings): ShortArray {
        val input = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach(input::putShort); input.flip()
        val output = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        dsp.process(input, output, settings); output.flip()
        return ShortArray(samples.size) { output.short }
    }
}
