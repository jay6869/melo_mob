package app.melo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.melo.data.*
import app.melo.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @Test fun timedLyricsRenderInAllThemesAndSeekByLine() {
        val mode = mutableStateOf(ThemeMode.LIGHT)
        val document = LrcParser.parse("[00:10.000]First synthetic line\n[00:20.000]Second synthetic line\n[00:30.000]Third synthetic line")
        var sought = -1L; var offset = 0L
        compose.setContent {
            MeloTheme(mode.value) {
                Surface(Modifier.fillMaxSize(), color = MeloColors.background) {
                    LyricsScreen(LyricsState("preview", document = document), Track("preview", "Lyrics preview", "Synthetic test lyrics"), 15_000,
                        onSeek = { sought = it }, onBack = {}, onImport = {}, onRetry = {}, onOffset = { offset = it })
                }
            }
        }
        compose.onNodeWithText("First synthetic line").assertIsDisplayed()
        compose.onNodeWithText("Second synthetic line").performClick()
        assertEquals(20_000L, sought)
        compose.onNodeWithText("Earlier").performClick(); assertEquals(250L, offset)
        ThemeMode.entries.forEach { theme ->
            compose.runOnIdle { mode.value = theme }
            compose.waitForIdle()
            compose.runOnUiThread {
                val view = compose.activity.window.decorView
                val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(image))
                val target = File(requireNotNull(System.getProperty("melo.screenshotDir")), "melo-lyrics-${theme.name.lowercase()}.png")
                target.parentFile?.mkdirs()
                target.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                image.recycle()
            }
        }
    }
}
