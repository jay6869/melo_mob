// Generated from design/tokens.json. Run node design/generate-tokens.cjs.
package app.melo.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object MeloSpace {
    val unit = 4.dp
    val gutter = 20.dp
    val touch = 48.dp
    val artRadius = 12.dp
    val tablet = 840.dp
    val contentMax = 1440.dp
    val hairline = 1.dp
    fun grid(units: Float) = unit * units
    fun grid(units: Int) = unit * units
}

object MeloDuration {
    const val micro = 120
    const val small = 200
    const val medium = 320
    const val large = 450
    const val drift = 24000
    const val stagger = 30
    const val staggerLimit = 6
    const val barsSlow = 560
    const val barsMedium = 460
    const val barsFast = 340
}

object MeloEasing {
    val enter = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val exit = CubicBezierEasing(0.3f, 0f, 1f, 1f)
}

internal object GeneratedDesign {
    fun palette(mode: app.melo.data.ThemeMode): MeloPalette = when (mode) {
        app.melo.data.ThemeMode.LIGHT -> MeloPalette(
            background = Color(0xFFF3F2EA),
            text = Color(0xFF1C2A23),
            muted = Color(0xFF5C665D),
            card = Color(0xFFFCFBF7),
            lilac = Color(0xFFDDD8EC),
            accent = Color(0xFF365D49),
            sage = Color(0xFFD3DFCC),
            peach = Color(0xFFE9CCB7),
            butter = Color(0xFFEBDFAC),
            rose = Color(0xFFE6C7CD),
            dark = false, amoled = false, line = Color(0xFFCDD3C6), focus = Color(0xFF365D49))
        app.melo.data.ThemeMode.DARK -> MeloPalette(
            background = Color(0xFF171C19),
            text = Color(0xFFEEF0E6),
            muted = Color(0xFFB3BEAF),
            card = Color(0xFF232B24),
            lilac = Color(0xFF393345),
            accent = Color(0xFFC9E5AD),
            sage = Color(0xFF2D4032),
            peach = Color(0xFF48372B),
            butter = Color(0xFF41422B),
            rose = Color(0xFF482B38),
            dark = true, amoled = false, line = Color(0xFF465147), focus = Color(0xFFD3EDBB))
        app.melo.data.ThemeMode.AMOLED -> MeloPalette(
            background = Color(0xFF000000),
            text = Color(0xFFEEF3E9),
            muted = Color(0xFFB5C3AF),
            card = Color(0xFF000000),
            lilac = Color(0xFF23172F),
            accent = Color(0xFFD6EDB5),
            sage = Color(0xFF0B2517),
            peach = Color(0xFF2D170C),
            butter = Color(0xFF292607),
            rose = Color(0xFF300F23),
            dark = true, amoled = true, line = Color(0xFF354430), focus = Color(0xFFE0F6C4))
    }
    val type = mapOf(
        "hero" to floatArrayOf(96f, 94f, -2.4f),
        "displayLarge" to floatArrayOf(76f, 76f, -1.9f),
        "displayMedium" to floatArrayOf(60f, 62f, -1.4f),
        "displaySmall" to floatArrayOf(48f, 50f, -1f),
        "headlineLarge" to floatArrayOf(38f, 42f, -0.6f),
        "headlineMedium" to floatArrayOf(30f, 36f, -0.3f),
        "headlineSmall" to floatArrayOf(24f, 30f, -0.2f),
        "titleLarge" to floatArrayOf(24f, 30f, -0.3f),
        "titleMedium" to floatArrayOf(19f, 25f, -0.2f),
        "titleSmall" to floatArrayOf(15f, 21f, 0f),
        "bodyLarge" to floatArrayOf(16f, 24f, 0f),
        "bodyMedium" to floatArrayOf(14f, 21f, 0f),
        "bodySmall" to floatArrayOf(12f, 18f, 0f),
        "labelLarge" to floatArrayOf(14f, 20f, 0f),
        "labelMedium" to floatArrayOf(12f, 18f, 0.2f),
        "labelSmall" to floatArrayOf(10f, 16f, 1.2f)
    )
    val weights = mapOf("titleLarge" to 600, "titleMedium" to 500, "titleSmall" to 500, "labelLarge" to 500, "labelMedium" to 500)
}
