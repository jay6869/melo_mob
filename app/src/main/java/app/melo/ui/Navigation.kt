@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package app.melo.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier

enum class MeloDestination {
    LISTEN, SEARCH, LIBRARY, ARTIST, COLLECTION, DOWNLOADS, INSIGHTS, SETTINGS, AUDIO, PLAYER, LYRICS, QUEUE, TIMER, PLAYLISTS, NEW_PLAYLIST;
    val playerMode get() = this in setOf(PLAYER, LYRICS)
    val sheet get() = this in setOf(QUEUE, TIMER, PLAYLISTS, NEW_PLAYLIST)
}
data class MeloRoute(val destination: MeloDestination, val origin: String = "")

/** A small typed back stack retains existing screen data; visual navigation never fetches a catalogue page. */
@Stable
class MeloNavigator(restored: List<MeloRoute> = listOf(MeloRoute(MeloDestination.LISTEN))) {
    val entries = mutableStateListOf<MeloRoute>().apply { addAll(restored.ifEmpty { listOf(MeloRoute(MeloDestination.LISTEN)) }) }
    val current get() = entries.last().destination
    val pageRoute get() = entries.lastOrNull { !it.destination.playerMode && !it.destination.sheet } ?: MeloRoute(MeloDestination.LISTEN)
    val page get() = pageRoute.destination
    val tab get() = entries.first().destination.ordinal.coerceIn(0, 2)
    val canPop get() = entries.size > 1
    val playerVisible get() = current.playerMode || current.sheet && entries.any { it.destination.playerMode }
    var sharedKey by mutableStateOf(""); private set
    var popping by mutableStateOf(false); private set
    fun select(index: Int) { popping = false; entries.clear(); entries += MeloRoute(MeloDestination.entries[index.coerceIn(0, 2)]) }
    fun push(destination: MeloDestination, origin: String = "") {
        if (entries.last() == MeloRoute(destination, origin)) return
        popping = false; sharedKey = origin; entries += MeloRoute(destination, origin)
    }
    fun pop() {
        if (!canPop) { if (tab != 0) select(0); return }
        popping = true; sharedKey = entries.last().origin; entries.removeAt(entries.lastIndex)
    }
    fun removePlayerFromHistory() { entries.removeAll { it.destination.playerMode } }
    fun closePlayer() { while (entries.any { it.destination.playerMode }) pop() }
    companion object {
        val Saver = listSaver<MeloNavigator, String>(save = { nav -> nav.entries.map { "${it.destination.name}|${it.origin}" } }, restore = { values ->
            MeloNavigator(values.mapNotNull { value -> MeloDestination.entries.firstOrNull { it.name == value.substringBefore('|') }?.let { MeloRoute(it, value.substringAfter('|', "")) } })
        })
    }
}
@Composable fun rememberMeloNavigator() = rememberSaveable(saver = MeloNavigator.Saver) { MeloNavigator() }

internal val LocalSharedScene = staticCompositionLocalOf<SharedTransitionScope?> { null }
internal val LocalAnimatedScene = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
internal val LocalSharedOrigin = staticCompositionLocalOf { "" }

/** Attach only the selected origin, keeping off-screen list items free of shared-layout observers. */
@Composable
internal fun Modifier.linerShared(key: String, always: Boolean = false): Modifier {
    val shared = LocalSharedScene.current; val animated = LocalAnimatedScene.current
    if (shared == null || animated == null || LocalMeloMotion.current.reduced || (!always && LocalSharedOrigin.current != key)) return this
    return with(shared) { this@linerShared.sharedBounds(rememberSharedContentState(key), animatedVisibilityScope = animated) }
}
