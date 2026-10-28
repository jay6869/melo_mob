package app.melo

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.melo.data.ThemeMode
import app.melo.ui.colorSchemeFor
import app.melo.ui.paletteFor
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class ThemePaletteTest {
    @Test fun amoledUsesPureBlackInMaterialAndCustomSurfaces() {
        val palette = paletteFor(ThemeMode.AMOLED)
        val material = colorSchemeFor(palette)
        assertEquals(Color.Black, palette.background)
        assertEquals(Color.Black, material.background)
        assertEquals(Color.Black, material.surface)
        assertEquals(Color.Black, material.surfaceContainerLowest)
        assertEquals(Color.Transparent, material.surfaceTint)
    }

    @Test fun pastelDarkIsDistinctFromAmoledAndLight() {
        val dark = paletteFor(ThemeMode.DARK)
        assertTrue(dark.dark)
        assertNotEquals(Color.Black, dark.background)
        assertTrue(dark.background.luminance() < 0.02)
        assertNotEquals(dark.background, paletteFor(ThemeMode.LIGHT).background)
        assertNotEquals(dark.card, paletteFor(ThemeMode.AMOLED).card)
    }

    @Test fun primaryTextAndControlsRemainReadableAcrossModes() {
        ThemeMode.entries.forEach { mode ->
            val palette = paletteFor(mode)
            listOf(palette.background, palette.card, palette.lilac, palette.sage, palette.peach, palette.butter, palette.rose).forEach { surface ->
                assertTrue("Text contrast in $mode", contrast(palette.text, surface) >= 4.5)
            }
            assertTrue("Accent contrast in $mode", contrast(palette.accent, palette.lilac) >= 4.5)
        }
    }

    @Test fun savedModesHaveSafeFallbackForExistingInstalls() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStored(null))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStored("unknown"))
        ThemeMode.entries.forEach { assertEquals(it, ThemeMode.fromStored(it.name)) }
    }

    private fun contrast(a: Color, b: Color): Double {
        val x = a.luminance().toDouble()
        val y = b.luminance().toDouble()
        return (max(x, y) + .05) / (min(x, y) + .05)
    }
}
