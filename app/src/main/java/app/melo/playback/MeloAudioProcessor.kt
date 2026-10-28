@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import app.melo.data.AudioSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Software processing is per decoder; cached source bytes remain unchanged. */
class MeloAudioProcessor(private val settings: () -> AudioSettings) : BaseAudioProcessor() {
    private var dsp: PcmDsp? = null
    override fun onConfigure(input: AudioFormat): AudioFormat = if (input.encoding == C.ENCODING_PCM_16BIT) input else AudioFormat.NOT_SET
    override fun onFlush() { dsp = PcmDsp(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) }
    override fun onReset() { dsp = null }
    override fun queueInput(input: ByteBuffer) {
        val output = replaceOutputBuffer(input.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        dsp?.process(input.order(ByteOrder.LITTLE_ENDIAN), output, settings()) ?: output.put(input)
        output.flip()
    }
}

class PcmDsp(private val sampleRate: Int, private val channels: Int) {
    private var previous: AudioSettings? = null
    private var filters: List<Biquad> = emptyList()
    private var headroom = 1.0
    private var normalizationGain = 1.0

    fun process(input: ByteBuffer, output: ByteBuffer, settings: AudioSettings) {
        val count = input.remaining() / 2
        if (count == 0) return
        if (settings != previous) {
            val gains = if (settings.equalizer) settings.bands else List(5) { 0 }
            filters = gains.mapIndexedNotNull { index, db -> if (db == 0) null else Biquad.peaking(sampleRate, channels, AudioSettings.FREQUENCIES[index].toDouble(), db.toDouble()) } +
                if (settings.bassDb > 0) listOf(Biquad.lowShelf(sampleRate, channels, 130.0, settings.bassDb.toDouble())) else emptyList()
            headroom = 10.0.pow(-(gains.maxOrNull()?.coerceAtLeast(0) ?: 0).plus(settings.bassDb) / 20.0)
            previous = settings
        }
        if (filters.isEmpty() && !settings.normalize) { output.put(input); return }
        var energy = 0.0; var peak = 0.0
        if (settings.normalize) {
            for (i in 0 until count) {
                val value = input.getShort(input.position() + i * 2) / 32768.0
                energy += value * value; peak = max(peak, abs(value))
            }
            val rms = sqrt(energy / count)
            val target = if (rms > .001) (.125 / rms).coerceIn(.25, 2.0) else normalizationGain
            val smoothing = 1 - exp(-count.toDouble() / max(1, channels) / max(1, sampleRate) / 1.5)
            normalizationGain += (target - normalizationGain) * smoothing
        } else normalizationGain = 1.0
        val gain = if (settings.normalize) min(normalizationGain, if (peak > 0) .98 / peak else 1.0) else 1.0
        for (i in 0 until count) {
            var value = input.short / 32768.0
            for (filterIndex in filters.indices) value = filters[filterIndex].process(value, i % max(1, channels))
            value *= headroom * gain
            val magnitude = abs(value)
            if (magnitude > .9) value = sign(value) * (.9 + .1 * tanh((magnitude - .9) / .1))
            output.putShort((value.coerceIn(-1.0, .999969) * 32768).roundToInt().coerceIn(-32768, 32767).toShort())
        }
    }
}

private class Biquad(private val b0: Double, private val b1: Double, private val b2: Double,
                     private val a1: Double, private val a2: Double, channels: Int) {
    private val z1 = DoubleArray(max(1, channels)); private val z2 = DoubleArray(max(1, channels))
    fun process(input: Double, channel: Int): Double {
        val output = b0 * input + z1[channel]
        z1[channel] = b1 * input - a1 * output + z2[channel]
        z2[channel] = b2 * input - a2 * output
        return output
    }
    companion object {
        fun peaking(rate: Int, channels: Int, frequency: Double, db: Double): Biquad {
            val a = 10.0.pow(db / 40); val w = 2 * PI * min(frequency, rate * .45) / rate
            val alpha = sin(w) / 2; val c = cos(w); val a0 = 1 + alpha / a
            return Biquad((1 + alpha * a) / a0, -2 * c / a0, (1 - alpha * a) / a0, -2 * c / a0, (1 - alpha / a) / a0, channels)
        }
        fun lowShelf(rate: Int, channels: Int, frequency: Double, db: Double): Biquad {
            val a = 10.0.pow(db / 40); val w = 2 * PI * min(frequency, rate * .45) / rate
            val c = cos(w); val beta = 2 * sqrt(a) * sin(w) / sqrt(2.0)
            val a0 = (a + 1) + (a - 1) * c + beta
            return Biquad(a * ((a + 1) - (a - 1) * c + beta) / a0,
                2 * a * ((a - 1) - (a + 1) * c) / a0, a * ((a + 1) - (a - 1) * c - beta) / a0,
                -2 * ((a - 1) + (a + 1) * c) / a0, ((a + 1) + (a - 1) * c - beta) / a0, channels)
        }
    }
}

object FadeEnvelope {
    /** Linear complementary gains keep the combined peak ceiling at the master level. */
    fun gains(progress: Float): Pair<Float, Float> = progress.coerceIn(0f, 1f).let { (1f - it) to it }
}
