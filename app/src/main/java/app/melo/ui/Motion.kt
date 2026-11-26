package app.melo.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Decoration rests when the activity is hidden; the background audio service keeps playing. */
@Composable
internal fun rememberUiActive(): Boolean {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return state.isAtLeast(Lifecycle.State.STARTED)
}

@Immutable
data class MeloMotionPolicy(val reduced: Boolean = false) {
    fun duration(milliseconds: Int) = if (reduced) 0 else milliseconds
}
val LocalMeloMotion = staticCompositionLocalOf { MeloMotionPolicy() }

/** Observe Android's Remove animations setting, including changes made while Melo is open. */
@Composable
internal fun rememberMotionPolicy(): MeloMotionPolicy {
    val resolver = LocalContext.current.contentResolver
    fun reduced() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var disabled by remember { mutableStateOf(reduced()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { disabled = reduced() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return remember(disabled) { MeloMotionPolicy(disabled) }
}

class MeloFeedback(private val perform: (HapticFeedbackType) -> Unit) {
    fun tick() = perform(HapticFeedbackType.SegmentTick)
    fun confirm() = perform(HapticFeedbackType.ToggleOn)
    fun menu() = perform(HapticFeedbackType.LongPress)
}
@Composable
fun rememberMeloFeedback(): MeloFeedback {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) { MeloFeedback(haptics::performHapticFeedback) }
}
