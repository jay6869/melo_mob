@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.melo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import app.melo.data.*
import kotlinx.coroutines.launch

internal data class QueueEntry(val key: String, val original: Int, val track: Track, val automatic: Boolean, val from: String, val origin: PlaybackOrigin? = null)

@Composable
fun QueueSheet(model: MeloViewModel, state: PlaybackState, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MeloColors.background, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        QueuePanel(state, model::moveQueue, model::removeQueue, { entry -> model.restoreQueue(entry.original, entry.track, entry.from.takeIf { entry.automatic }, entry.origin) },
            model::jumpQueue, model::sessionMode, Modifier.fillMaxWidth().fillMaxHeight(.9f))
    }
}

/** Pointer reordering commits one ordinary queue move; accessible actions offer the same operations. */
@Composable
internal fun QueuePanel(state: PlaybackState, onMove: (Int, Int) -> Unit, onRemove: (Int) -> Unit, onRestore: (QueueEntry) -> Unit,
    onJump: (Int) -> Unit, onMode: (SessionMode) -> Unit, modifier: Modifier = Modifier) {
    val entries = remember(state.queue, state.auto, state.autoContexts, state.origins) {
        state.queue.mapIndexed { index, track -> QueueEntry("q:$index:${track.id}", index, track, state.auto.getOrNull(index) == true, state.autoContexts.getOrNull(index).orEmpty(), state.origins.getOrNull(index)) }
    }
    val ordered = remember(entries) { mutableStateListOf<QueueEntry>().apply { addAll(entries) } }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val feedback = rememberMeloFeedback()
    val motion = LocalMeloMotion.current
    var dragging by remember(entries) { mutableStateOf<String?>(null) }
    var dragOffset by remember(entries) { mutableFloatStateOf(0f) }
    var edge by remember(entries) { mutableFloatStateOf(0f) }
    val edgeSize = with(LocalDensity.current) { MeloSpace.touch.toPx() }
    fun swapAtFinger() {
        val key = dragging ?: return
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        val center = item.offset + item.size / 2f + dragOffset
        val over = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != key && center >= it.offset && center < it.offset + it.size }
        val target = ordered.indexOfFirst { it.key == over?.key }
        val currentIndex = ordered.indexOfFirst { it.key == key }
        if (target >= 0 && currentIndex >= 0 && target != currentIndex) {
            ordered.add(target, ordered.removeAt(currentIndex)); dragOffset -= (over!!.offset - item.offset); feedback.tick()
        }
        edge = when { center < edgeSize -> -12f; center > list.layoutInfo.viewportEndOffset - edgeSize -> 12f; else -> 0f }
    }
    LaunchedEffect(dragging, edge) {
        while (dragging != null && edge != 0f) { withFrameNanos { }; dragOffset += list.scrollBy(edge); swapAtFinger() }
    }
    fun remove(entry: QueueEntry) {
        if (!ordered.remove(entry)) return
        onRemove(entry.original)
        scope.launch { if (snackbar.showSnackbar("Removed ${entry.track.title}", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onRestore(entry) }
    }
    Box(modifier) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = Gutter), contentPadding = PaddingValues(bottom = MeloSpace.grid(24))) {
            item(key = "heading") {
                LinerNote("${songCount(state.queue.size)} / your listening session")
                HeroTitle("Up next")
                SessionModePicker(state.sessionMode, onMode)
                if (ordered.isEmpty()) EmptyState(Icons.Rounded.QueueMusic, "Nothing queued", "Play a song, then add more from its options.")
            }
            itemsIndexed(ordered, key = { _, entry -> entry.key }) { index, entry ->
                val now = entry.original == state.index
                val currentPosition = ordered.indexOfFirst { it.original == state.index }
                val previous = ordered.getOrNull(index - 1)
                Column(Modifier.then(if (motion.reduced) Modifier else Modifier.animateItem()).zIndex(if (dragging == entry.key) 1f else 0f).graphicsLayer { translationY = if (dragging == entry.key) dragOffset else 0f }) {
                    when {
                        now -> SectionTitle("Now playing")
                        index == 0 && currentPosition > 0 -> SectionTitle("Earlier in this queue")
                        index > currentPosition && (index == currentPosition + 1 || previous?.automatic != entry.automatic) -> {
                            SectionTitle(if (entry.automatic) "Autoplay" else "Next from you",
                                if (entry.automatic) entry.from.takeIf(String::isNotBlank)?.let { "Songs like $it" } ?: "Tuned to your listening" else null)
                        }
                    }
                    val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
                        if (value == SwipeToDismissBoxValue.EndToStart) remove(entry)
                        true
                    })
                    SwipeToDismissBox(state = dismiss, enableDismissFromStartToEnd = false, enableDismissFromEndToStart = dragging == null,
                        backgroundContent = { Box(Modifier.fillMaxSize().pastelSurface(MeloColors.rose).padding(Gutter), contentAlignment = Alignment.CenterEnd) { Icon(Icons.Rounded.Close, "Remove from queue") } }) {
                        Row(Modifier.fillMaxWidth().background(if (dragging == entry.key) MeloColors.sage else MeloColors.background).clickable { onJump(entry.original) }
                            .padding(vertical = MeloSpace.grid(2)).semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction("Move up") { if (entry.original > 0) onMove(entry.original, entry.original - 1); true },
                                    CustomAccessibilityAction("Move down") { if (entry.original < state.queue.lastIndex) onMove(entry.original, entry.original + 1); true },
                                    CustomAccessibilityAction("Remove from queue") { remove(entry); true })
                            }, verticalAlignment = Alignment.CenterVertically) {
                            Artwork(entry.track, Modifier.size(MeloSpace.grid(14)))
                            Column(Modifier.weight(1f).padding(horizontal = MeloSpace.grid(3))) {
                                Text(entry.track.title, style = MaterialTheme.typography.titleSmall, color = if (now) MeloColors.accent else MeloColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(entry.track.artist, style = MaterialTheme.typography.bodySmall, color = MeloColors.muted)
                            }
                            if (now) NowPlayingBars(state.playing, MeloColors.accent, Modifier.size(MeloSpace.grid(5)))
                            Box(Modifier.size(MeloSpace.touch).semantics { contentDescription = "Drag to reorder ${entry.track.title}" }.pointerInput(entry.key, entries) {
                                detectVerticalDragGestures(onDragStart = { dragging = entry.key; dragOffset = 0f; feedback.tick() }, onDragCancel = {
                                    dragging = null; dragOffset = 0f; edge = 0f; ordered.clear(); ordered.addAll(entries)
                                }, onDragEnd = {
                                    val target = ordered.indexOfFirst { it.key == entry.key }
                                    if (target >= 0 && target != entry.original) onMove(entry.original, target)
                                    dragging = null; dragOffset = 0f; edge = 0f
                                }) { change, delta ->
                                    change.consume(); dragOffset += delta; swapAtFinger()
                                }
                            }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.DragHandle, null, tint = MeloColors.muted) }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Gutter))
    }
}
