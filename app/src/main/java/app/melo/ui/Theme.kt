package app.melo.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.unit.sp
import app.melo.data.ThemeMode
import app.melo.R

@OptIn(ExperimentalTextApi::class)
val MeloFont = FontFamily(listOf(400, 500, 600, 700).map { weight ->
    Font(R.font.outfit, weight = FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
})

/** Headline serif. It ships in one weight, so hierarchy comes from size and italics, never synthetic bold. */
val DisplayFont = FontFamily(
    Font(R.font.instrument_serif, FontWeight.Normal),
    Font(R.font.instrument_serif_italic, FontWeight.Normal, androidx.compose.ui.text.font.FontStyle.Italic)
)

@Immutable
data class MeloPalette(
    val background: Color, val text: Color, val muted: Color, val card: Color,
    val lilac: Color, val accent: Color, val sage: Color, val peach: Color,
    val butter: Color, val rose: Color, val dark: Boolean,
    val amoled: Boolean = false, val line: Color = Color.Transparent, val focus: Color = Color.Transparent
)

fun paletteFor(mode: ThemeMode): MeloPalette = GeneratedDesign.palette(mode)

internal val LocalMeloPalette = staticCompositionLocalOf { paletteFor(ThemeMode.LIGHT) }
val MeloColors: MeloPalette
    @Composable @ReadOnlyComposable get() = LocalMeloPalette.current

fun colorSchemeFor(palette: MeloPalette): ColorScheme {
    val base = if (palette.dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = palette.accent, onPrimary = ArtworkColor.readable(palette.accent),
        primaryContainer = palette.sage, onPrimaryContainer = palette.text,
        secondary = palette.accent,
        secondaryContainer = palette.sage, onSecondaryContainer = palette.text,
        tertiary = palette.accent,
        tertiaryContainer = palette.peach, onTertiaryContainer = palette.text,
        background = palette.background, onBackground = palette.text,
        surface = palette.background, onSurface = palette.text,
        surfaceVariant = palette.card, onSurfaceVariant = palette.muted,
        surfaceContainerLowest = palette.background, surfaceContainerLow = palette.card,
        surfaceContainer = palette.card, surfaceContainerHigh = palette.card, surfaceContainerHighest = palette.card,
        surfaceBright = palette.card, surfaceDim = palette.background, surfaceTint = Color.Transparent,
        inverseSurface = palette.text, inverseOnSurface = palette.background,
        outline = palette.muted,
        outlineVariant = palette.line
    )
}

@Composable
fun MeloTheme(mode: ThemeMode = ThemeMode.LIGHT, content: @Composable () -> Unit) {
    val palette = remember(mode) { paletteFor(mode) }
    val scheme = remember(palette) { colorSchemeFor(palette) }
    val motion = rememberMotionPolicy()
    CompositionLocalProvider(LocalMeloPalette provides palette, LocalMeloMotion provides motion, LocalContentColor provides palette.text) {
        MaterialTheme(
        colorScheme = scheme,
        shapes = Shapes(extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(MeloSpace.artRadius),
            small = androidx.compose.foundation.shape.RoundedCornerShape(MeloSpace.artRadius), medium = androidx.compose.foundation.shape.RoundedCornerShape(MeloSpace.artRadius),
            large = androidx.compose.foundation.shape.RoundedCornerShape(MeloSpace.artRadius), extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(MeloSpace.artRadius)),
        typography = Typography(
            displayLarge = tokenStyle("displayLarge", true), displayMedium = tokenStyle("displayMedium", true),
            displaySmall = tokenStyle("displaySmall", true), headlineLarge = tokenStyle("headlineLarge", true),
            headlineMedium = tokenStyle("headlineMedium", true), headlineSmall = tokenStyle("headlineSmall", true),
            titleLarge = tokenStyle("titleLarge"), titleMedium = tokenStyle("titleMedium"), titleSmall = tokenStyle("titleSmall"),
            bodyLarge = tokenStyle("bodyLarge"), bodyMedium = tokenStyle("bodyMedium"), bodySmall = tokenStyle("bodySmall"),
            labelLarge = tokenStyle("labelLarge"), labelMedium = tokenStyle("labelMedium"),
            labelSmall = tokenStyle("labelSmall").copy(fontFamily = FontFamily.Monospace)
        ), content = content
    )
    }
}

internal fun tokenStyle(name: String, display: Boolean = false): TextStyle {
    val value = GeneratedDesign.type.getValue(name)
    return TextStyle(fontFamily = if (display) DisplayFont else MeloFont,
        fontWeight = if (display) FontWeight.Normal else FontWeight(GeneratedDesign.weights[name] ?: 400),
        fontSynthesis = androidx.compose.ui.text.font.FontSynthesis.None,
        fontSize = value[0].sp, lineHeight = value[1].sp, letterSpacing = value[2].sp)
}
