@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package app.melo.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Stable
internal class PlayerMorph(val transition: SeekableTransitionState<Boolean>, private val scope: CoroutineScope,
                          private val nav: MeloNavigator, private val reduced: () -> Boolean) {
    var dragging by mutableStateOf(false); private set
    private var expanding = false
    private var distance = 0f
    private var start = 0f
    fun begin(opening: Boolean) {
        expanding = opening; dragging = true; distance = 0f
        start = if (transition.currentState == transition.targetState) { if (transition.currentState) 1f else 0f }
            else if (transition.currentState) 1f - transition.fraction else transition.fraction
        if (opening) nav.push(MeloDestination.PLAYER)
    }
    fun drag(delta: Float, height: Float) {
        distance = (distance + if (expanding) -delta else delta).coerceIn(0f, height)
        val change = distance / (height * .7f).coerceAtLeast(1f)
        val fraction = (start + if (expanding) change else -change).coerceIn(0f, 1f)
        scope.launch { if (!reduced()) transition.seekTo(if (transition.currentState) 1f - fraction else fraction, !transition.currentState) }
    }
    fun finish(velocity: Float) {
        val commit = distance > 96f || if (expanding) velocity < -800f else velocity > 800f
        val target = if (commit) expanding else !expanding
        scope.launch { settle(target) }
    }
    suspend fun settle(target: Boolean) {
        if (reduced()) transition.snapTo(target) else transition.animateTo(target)
        dragging = false
        if (!target) nav.closePlayer()
    }
    suspend fun back(progress: Float) {
        if (!dragging) begin(false)
        val expansion = start * (1f - progress)
        transition.seekTo(if (transition.currentState) 1f - expansion else expansion, !transition.currentState)
    }
}

/** Downward overscroll at the top belongs to the sleeve, upward movement belongs to its content. */
@Composable
internal fun Modifier.playerPull(scroll: ScrollState, embedded: Boolean): Modifier {
    val morph = LocalPlayerMorph.current ?: return this
    if (embedded) return this
    val height = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat() * density }
    val connection = remember(morph, scroll, height) { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || (available.y <= 0f && !morph.dragging) || scroll.value > 0) return Offset.Zero
            if (!morph.dragging) morph.begin(false)
            morph.drag(available.y, height)
            return Offset(0f, available.y)
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!morph.dragging) return Velocity.Zero
            morph.finish(available.y)
            return available
        }
    } }
    return nestedScroll(connection)
}
internal val LocalPlayerMorph = staticCompositionLocalOf<PlayerMorph?> { null }

@Composable
internal fun Modifier.playerDrag(opening: Boolean): Modifier {
    val morph = LocalPlayerMorph.current ?: return this
    return pointerInput(morph, opening) {
        val velocity = VelocityTracker()
        detectVerticalDragGestures(onDragStart = { velocity.resetTracking(); morph.begin(opening) },
            onDragEnd = { morph.finish(velocity.calculateVelocity().y) }, onDragCancel = { morph.finish(0f) }) { change, amount ->
            change.consume(); velocity.addPosition(change.uptimeMillis, change.position); morph.drag(amount, size.height.toFloat().coerceAtLeast(600f))
        }
    }
}

/** One seekable scene owns capsule, art and title, so opening can reverse while the finger is still moving. */
@Composable
internal fun MeloPlayerHost(model: MeloViewModel, state: PlaybackState, liked: Boolean, nav: MeloNavigator,
    onQueue: () -> Unit, onSleep: () -> Unit, onPlaylist: () -> Unit, onLyrics: () -> Unit, onAudio: () -> Unit, onImportLyrics: () -> Unit,
    onOpenOrigin: () -> Unit,
    content: @Composable () -> Unit) {
    MeloMorphScene(nav, state.current != null, player = {
        PlayerSurface(model, state, liked, nav::closePlayer, onQueue, onSleep, onPlaylist, onLyrics, onAudio, onImportLyrics,
            lyricsMode = nav.current == MeloDestination.LYRICS, onSleeve = { if (nav.current == MeloDestination.LYRICS) nav.pop() }, onOpenOrigin = onOpenOrigin)
    }, content = content)
}

@Composable
internal fun MeloMorphScene(nav: MeloNavigator, hasTrack: Boolean, player: @Composable () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val motion = LocalMeloMotion.current
    val latestMotion by rememberUpdatedState(motion.reduced)
    val seek = remember { SeekableTransitionState(false) }
    val morph = remember { PlayerMorph(seek, scope, nav) { latestMotion } }
    val open = nav.playerVisible && hasTrack
    LaunchedEffect(hasTrack) { if (!hasTrack) nav.removePlayerFromHistory() }
    LaunchedEffect(open) {
        if (!morph.dragging) { if (motion.reduced) seek.snapTo(open) else seek.animateTo(open) }
    }
    PredictiveBackHandler(enabled = open && !nav.current.sheet) { events ->
        try { events.collect { if (!motion.reduced) morph.back(it.progress) }; morph.settle(false) }
        catch (cancelled: CancellationException) { withContext(NonCancellable) { morph.settle(true) }; throw cancelled }
    }
    SharedTransitionLayout {
        val shared = this
        val transition = rememberTransition(seek, "player-morph")
        CompositionLocalProvider(LocalSharedScene provides shared, LocalPlayerMorph provides morph) {
            transition.AnimatedContent(Modifier.fillMaxSize(), transitionSpec = {
                fadeIn(tween(motion.duration(MeloDuration.medium))) togetherWith fadeOut(tween(motion.duration(MeloDuration.small)))
            }) { expanded ->
                CompositionLocalProvider(LocalAnimatedScene provides this) {
                    if (expanded && hasTrack) player()
                    else content()
                }
            }
        }
    }
}
