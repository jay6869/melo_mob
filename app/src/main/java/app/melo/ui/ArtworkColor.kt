package app.melo.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.launch
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import app.melo.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.min

/**
 * Colours taken from the cover's dominant hue, re-toned so text contrast holds whatever the artwork is:
 * [wash] tints large backgrounds, [strong] marks progress and the play button, [ink] fills the mini player.
 */
@Immutable
data class ArtworkTones(val wash: Color, val strong: Color, val ink: Color, val surface: Color = wash, val onStrong: Color = Color.White)

object ArtworkColor {
    private val seeds = LruCache<String, Int>(96)
    private const val NONE = 0

    /** Dominant chromatic colour of a small bitmap, or null for greyscale covers. */
    fun dominant(bitmap: Bitmap): Int? {
        val buckets = 24
        val weight = FloatArray(buckets); val sat = FloatArray(buckets); val light = FloatArray(buckets); val hue = FloatArray(buckets)
        val hsl = FloatArray(3)
        val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        for (pixel in pixels) {
            ColorUtils.colorToHSL(pixel, hsl)
            if (hsl[1] < .18f || hsl[2] < .1f || hsl[2] > .92f) continue
            val w = hsl[1] * (1f - abs(hsl[2] - .5f) * 1.4f)
            val b = (hsl[0] / 360f * buckets).toInt().coerceIn(0, buckets - 1)
            weight[b] += w; hue[b] += hsl[0] * w; sat[b] += hsl[1] * w; light[b] += hsl[2] * w
        }
        val best = weight.indices.maxBy { weight[it] }
        // Under ~4% of the image carrying colour reads as a black-and-white cover; keep the app's own palette.
        if (weight[best] < pixels.size * .04f) return null
        return ColorUtils.HSLToColor(floatArrayOf(hue[best] / weight[best], sat[best] / weight[best], light[best] / weight[best]))
    }

    fun contrast(a: Color, b: Color): Double {
        val foreground = if (a.alpha < 1f) a.compositeOver(b) else a
        val first = foreground.luminance().toDouble(); val second = b.luminance().toDouble()
        return (maxOf(first, second) + .05) / (minOf(first, second) + .05)
    }
    fun readable(background: Color): Color = if (contrast(Color.Black, background) >= contrast(Color.White, background)) Color.Black else Color.White
    fun quiet(foreground: Color, background: Color, amount: Float): Color {
        var alpha = amount.coerceIn(0f, 1f)
        while (alpha < 1f) {
            val candidate = Color(ColorUtils.blendARGB(background.toArgb(), foreground.toArgb(), alpha))
            if (contrast(candidate, background) >= 4.5) return candidate
            alpha = (alpha + .04f).coerceAtMost(1f)
        }
        return foreground
    }
    fun tones(seed: Int, dark: Boolean, amoled: Boolean = false): ArtworkTones {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(seed, it) }
        fun tone(saturation: Float, lightness: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], min(hsl[1], saturation), lightness)))
        val wash = if (amoled) Color.Black else tone(.28f, if (dark) .11f else .91f)
        val surface = tone(.3f, if (amoled) .04f else if (dark) .16f else .96f)
        val strong = tone(.5f, if (dark) .78f else .27f)
        val ink = listOf(Color.Black, Color.White).maxBy { minOf(contrast(it, wash), contrast(it, surface)) }
        return ArtworkTones(wash, strong, ink, surface, readable(strong))
    }

    /** Measure metadata against the wash and both extreme mesh overlaps, not only a flat swatch. */
    fun playerPalette(tones: ArtworkTones?, base: MeloPalette): MeloPalette {
        val ramp = tones ?: ArtworkTones(base.background, base.accent, base.text, base.card, readable(base.accent))
        val first = ramp.strong.copy(alpha = if (base.amoled) .16f else .2f).compositeOver(ramp.wash)
        val backgrounds = listOf(ramp.wash, first, base.rose.copy(alpha = .4f).compositeOver(first))
        val ink = if (backgrounds.all { contrast(base.text, it) >= 7 }) base.text else
            listOf(Color.Black, Color.White).maxBy { candidate -> backgrounds.minOf { contrast(candidate, it) } }
        var amount = .64f
        var metadata = quiet(ink, ramp.wash, amount)
        while (backgrounds.any { contrast(metadata, it) < 4.5 } && amount < 1f) {
            amount = (amount + .04f).coerceAtMost(1f); metadata = quiet(ink, ramp.wash, amount)
        }
        return base.copy(background = ramp.wash, text = ink, muted = metadata, accent = ramp.strong, card = if (base.amoled) base.card else ramp.surface)
    }

    private val work = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    private val pending = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val mutableRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val revision: kotlinx.coroutines.flow.StateFlow<Long> = mutableRevision
    fun cached(url: String): Int? = seeds.get(url)?.takeIf { it != NONE }

    /** Reuse the image that Artwork already loaded. Colour extraction never issues an image request. */
    fun record(url: String, bitmap: Bitmap) {
        if (seeds.get(url) != null || !pending.add(url)) return
        work.launch {
            try {
                val copy = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
                val small = copy.scale(48, 48, true)
                val value = dominant(small)
                if (small !== copy) small.recycle()
                if (copy !== bitmap) copy.recycle()
                seeds.put(url, value ?: NONE)
                mutableRevision.update { it + 1 }
            } catch (_: Exception) { /* Keep the neutral palette when a drawable cannot be sampled. */ }
            finally { pending.remove(url) }
        }
    }
}

@Composable
fun rememberArtworkTones(track: Track?): ArtworkTones? {
    val url = track?.artwork
    val seed by remember(url) { ArtworkColor.revision.map { url?.let(ArtworkColor::cached) }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = url?.let(ArtworkColor::cached))
    val palette = MeloColors
    val target = remember(seed, palette.dark, palette.amoled) {
        seed?.let { ArtworkColor.tones(it, palette.dark, palette.amoled) }
    } ?: return null
    val motion = LocalMeloMotion.current
    val wash by animateColorAsState(target.wash, tween(motion.duration(MeloDuration.large)), label = "wash")
    val strong by animateColorAsState(target.strong, tween(motion.duration(MeloDuration.large)), label = "strong")
    val surface by animateColorAsState(target.surface, tween(motion.duration(MeloDuration.large)), label = "surface")
    return target.copy(wash = wash, strong = strong, surface = surface, onStrong = ArtworkColor.readable(strong))
}
