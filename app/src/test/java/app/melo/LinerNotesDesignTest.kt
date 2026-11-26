package app.melo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import app.melo.data.ThemeMode
import app.melo.data.Track
import app.melo.data.PlaybackOrigin
import app.melo.data.DiscoveryKind
import app.melo.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import app.melo.ui.PlaybackState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinerNotesDesignTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun componentSheetsAndLargeTypeRemainUsableAcrossThreeThemes() {
        val mode = mutableStateOf(ThemeMode.LIGHT); val scale = mutableFloatStateOf(1f)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale.floatValue)) {
                MeloTheme(mode.value) {
                    Column(Modifier.fillMaxSize().background(MeloColors.background).verticalScroll(rememberScrollState()).padding(Gutter)) {
                        LinerNote("Melo / Liner Notes / component specimen")
                        HeroTitle("A little\ncloser.")
                        Text("Type, tone & touch", style = MaterialTheme.typography.headlineMedium)
                        Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(4)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                            listOf(MeloColors.butter, MeloColors.lilac, MeloColors.rose, MeloColors.sage, MeloColors.peach).forEach { color -> Box(Modifier.weight(1f).height(MeloSpace.touch).background(color)) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                            InkButton("Play", Icons.Rounded.PlayArrow, {})
                            Choice("Original", true, {})
                        }
                        TrackRow(Track("specimen", "Component specimen", "Local rendering fixture", durationSeconds = 203), false, false, {}, {}, {}, {}, {})
                        LinerCover("for tonight", "A typographic cover", MeloColors.rose, Modifier.fillMaxWidth().height(MeloSpace.grid(36)))
                        SectionTitle("A section with purpose", "Metadata is quiet, never faint")
                        SkeletonRows(count = 1)
                    }
                }
            }
        }
        ThemeMode.entries.forEach { theme ->
            compose.runOnIdle { mode.value = theme }; compose.waitForIdle(); capture("liner-components-${theme.name.lowercase()}")
        }
        compose.runOnIdle { scale.floatValue = 2f }; compose.waitForIdle()
        compose.onNodeWithText("Play").performScrollTo().assertIsDisplayed()
        capture("liner-components-font-200")
    }
    @Test fun dynamicRampsGuaranteeTextContrastAcrossHueAndBrightness() {
        ThemeMode.entries.forEach { mode ->
            for (hue in 0 until 360 step 10) for (lightness in listOf(.1f, .35f, .5f, .8f, .95f)) {
                val seed = androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hue.toFloat(), .8f, lightness))
                val ramp = ArtworkColor.tones(seed, mode != ThemeMode.LIGHT, mode == ThemeMode.AMOLED)
                assertTrue(ArtworkColor.contrast(ramp.ink, ramp.wash) >= 4.5)
                assertTrue(ArtworkColor.contrast(ramp.ink, ramp.surface) >= 4.5)
                assertTrue(ArtworkColor.contrast(ramp.onStrong, ramp.strong) >= 4.5)
                assertTrue(ArtworkColor.contrast(ramp.strong, ramp.wash) >= 3.0)
                val player = ArtworkColor.playerPalette(ramp, paletteFor(mode))
                assertTrue(ArtworkColor.contrast(player.muted, ramp.wash) >= 4.5)
            }
        }
    }
    @Test fun sleevePlayerKeepsTransportAndSessionControlsInEveryTheme() {
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val track = Track("sleeve-specimen", "Soft focus", "Local rendering specimen", durationSeconds = 214, local = true)
        val state = PlaybackState(current = track, queue = listOf(track, track.copy(id = "next", title = "Next specimen")),
            origins = listOf(PlaybackOrigin("Daily mix", mix = DiscoveryKind.DAILY), PlaybackOrigin("Daily mix", mix = DiscoveryKind.DAILY)))
        var next = 0
        var opened = 0
        compose.setContent { MeloTheme(mode.value) {
            CompositionLocalProvider(LocalMeloMotion provides MeloMotionPolicy(true)) {
                SleevePanel(state, "Daily mix", false, null, {}, {}, {}, {}, {}, {}, {}, {}, { next++ }, {}, {}, {}, {},
                    onOpenOrigin = { opened++ },
                    scrubber = { Text("0:00 — 3:34", style = MaterialTheme.typography.labelSmall) }, lyrics = {})
            }
        } }
        ThemeMode.entries.forEach { theme ->
            compose.runOnIdle { mode.value = theme }; compose.waitForIdle(); capture("liner-player-${theme.name.lowercase()}")
            compose.onNode(hasText("Daily mix") and hasClickAction()).assertHeightIsAtLeast(MeloSpace.touch).performClick()
        }
        assertEquals(3, opened)
        compose.onNodeWithContentDescription("Next song").performScrollTo().performClick()
        assertEquals(1, next)
        compose.onNodeWithText("Keep this mood").performScrollTo().assertIsDisplayed()
    }
    private fun capture(name: String) {
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File(System.getProperty("melo.screenshotDir")!!, "$name.png")
            file.parentFile?.mkdirs(); file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        }
    }
}
