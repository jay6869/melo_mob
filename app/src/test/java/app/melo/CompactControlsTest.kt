package app.melo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.melo.data.Track
import app.melo.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Narrow screen and enlarged text catch crowded controls without relying on an emulator. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompactControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun songActionsRemainReachableAtLargeTextSize() {
        val title = "A long track title with an alternate recording description"
        val track = Track("compact-preview", title, "An artist name that also needs room", durationSeconds = 245)
        val liked = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                MeloTheme {
                    Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
                        Column(Modifier.fillMaxSize().padding(16.dp).testTag("compact-controls")) {
                            Text("Tracks")
                            Spacer(Modifier.height(24.dp))
                            TrackRow(track, liked.value, false, onPlay = {}, onLike = { liked.value = !liked.value },
                                onNext = {}, onQueue = {}, onPlaylist = {})
                        }
                    }
                }
            }
        }
        val like = compose.onNodeWithContentDescription("Like $title")
        val options = compose.onNodeWithContentDescription("Options for $title")
        like.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        options.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val parent = compose.onNodeWithTag("compact-controls").fetchSemanticsNode().boundsInRoot
        for (node in listOf(like, options)) {
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("Actions fit the narrow content width", bounds.left >= parent.left && bounds.right <= parent.right + 1)
        }
        like.performClick()
        compose.onNodeWithContentDescription("Unlike $title").assertIsDisplayed()
        screenshot("melo-compact-track")
    }

    @Test fun soundControlsRemainLabelledAndInteractiveAtLargeTextSize() {
        val normalization = mutableStateOf(false)
        var committedSpeed = 1f
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                MeloTheme {
                    Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
                        Column(Modifier.fillMaxSize().padding(16.dp)) {
                            Text("Sound")
                            Spacer(Modifier.height(24.dp))
                            FeatureSwitch("Volume normalization", "Keep changes in loudness controlled between recordings.",
                                normalization.value) { normalization.value = it }
                            Spacer(Modifier.height(24.dp))
                            ValueSlider("Playback speed", 1f, .5f..2f, 14, formatted = "1.0×") { committedSpeed = it }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Volume normalization").assertIsDisplayed().performClick().assertIsOn()
        compose.onNodeWithContentDescription("Playback speed").assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.4f) }
        assertEquals(1.4f, committedSpeed, .001f)
        screenshot("melo-compact-sound")
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val file = File(requireNotNull(System.getProperty("melo.screenshotDir")), "$name.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }
}
