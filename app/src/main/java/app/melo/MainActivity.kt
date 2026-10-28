package app.melo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.melo.data.ThemeMode
import app.melo.ui.MeloApp
import app.melo.ui.MeloTheme
import app.melo.ui.MeloViewModel

class MainActivity : ComponentActivity() {
    private val model: MeloViewModel by viewModels { androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory(application) }
    override fun onCreate(savedInstanceState: Bundle?) {
        val initialMode = (application as MeloApplication).library.preferences.value.themeMode
        setTheme(when (initialMode) {
            ThemeMode.LIGHT -> R.style.Theme_Melo
            ThemeMode.DARK -> R.style.Theme_Melo_Dark
            ThemeMode.AMOLED -> R.style.Theme_Melo_Amoled
        })
        super.onCreate(savedInstanceState)
        updateSystemBars(initialMode)
        setContent {
            val preferences by model.preferences.collectAsStateWithLifecycle()
            LaunchedEffect(preferences.themeMode) { updateSystemBars(preferences.themeMode) }
            MeloTheme(preferences.themeMode) { MeloApp(model) }
        }
        openLink(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); openLink(intent) }
    private fun updateSystemBars(mode: ThemeMode) {
        val dark = mode != ThemeMode.LIGHT
        val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, 0xFF1C2A23.toInt())
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        window.decorView.setBackgroundColor(app.melo.ui.paletteFor(mode).background.toArgb())
    }
    private fun openLink(intent: Intent?) {
        val text = intent?.data?.toString() ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
        val link = text?.let { "https://[^\\s]+".toRegex().find(it)?.value }
        link?.takeIf(app.melo.data.MusicRepository::isTrackUrl)?.let { model.query(it, true) }
    }
}
