@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.melo.ui

import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import app.melo.data.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlin.math.abs

/** The capsule and full sleeve share real layout bounds rather than jumping between separate windows. */
@Composable
fun MiniPlayer(model: MeloViewModel, state: PlaybackState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val track = state.current ?: return
    val tones = rememberArtworkTones(track)
    val ink = if (MeloColors.dark) MeloColors.background else tones?.strong ?: MeloColors.text
    val paper = ArtworkColor.readable(ink)
    val feedback = rememberMeloFeedback()
    val interaction = remember { MutableInteractionSource() }
    Surface(onClick = onOpen, color = ink, contentColor = paper, shape = RoundedCornerShape(MeloSpace.artRadius), interactionSource = interaction,
        modifier = modifier.fillMaxWidth().linerShared("player-container", true).playerDrag(true).pressScale(interaction, .985f)
            .border(MeloSpace.hairline, (tones?.strong ?: MeloColors.accent).copy(alpha = .55f), RoundedCornerShape(MeloSpace.artRadius))) {
        Column {
            Row(Modifier.fillMaxWidth().padding(MeloSpace.grid(2)), verticalAlignment = Alignment.CenterVertically) {
                Artwork(track, Modifier.size(MeloSpace.grid(12)).linerShared("player-art:${track.id}", true))
                Column(Modifier.weight(1f).padding(horizontal = MeloSpace.grid(3))) {
                    Text(track.title, Modifier.linerShared("player-title:${track.id}", true), style = MaterialTheme.typography.titleSmall, color = paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (state.loading) "Preparing audio" else track.artist, style = MaterialTheme.typography.bodySmall, color = paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { feedback.tick(); if (state.error != null) model.retryPlayback() else model.togglePlay() }) {
                    PlayPauseIcon(state.playing, state.error != null, MeloSpace.grid(7), paper)
                }
                IconButton(onClick = { feedback.tick(); model.next() }, enabled = state.queue.size > 1) { Icon(Icons.Rounded.SkipNext, "Next song", tint = paper) }
            }
            MiniProgress(model, paper)
        }
    }
}

@Composable
private fun MiniProgress(model: MeloViewModel, color: Color) {
    val progress = model.progress.collectAsStateWithLifecycle()
    Canvas(Modifier.fillMaxWidth().height(MeloSpace.hairline)) {
        val current = progress.value
        val fraction = if (current.duration > 0) (current.position.toFloat() / current.duration).coerceIn(0f, 1f) else 0f
        drawRect(color.copy(alpha = .2f)); drawRect(color, size = androidx.compose.ui.geometry.Size(size.width * fraction, size.height))
    }
}

/** All movement is a layer transform over a fixed mesh; grain is a single cached texture. */
@Composable
internal fun LivingSleeve(tones: ArtworkTones?, playing: Boolean, modifier: Modifier = Modifier) {
    val palette = MeloColors; val reduced = LocalMeloMotion.current.reduced
    val active = rememberUiActive()
    val drift = remember { Animatable(0f) }
    LaunchedEffect(playing, reduced, active) {
        if (reduced || !active) drift.snapTo(0f)
        else if (!playing) drift.animateTo(0f, tween(MeloDuration.large, easing = MeloEasing.enter))
        else { var target = 1f; while (isActive) { drift.animateTo(target, tween(MeloDuration.drift, easing = LinearEasing)); target = -target } }
    }
    val light = tones?.strong ?: palette.accent
    val wash = tones?.wash ?: palette.background
    val blur = remember(reduced) { if (Build.VERSION.SDK_INT >= 31 && !reduced) BlurEffect(8f, 8f, TileMode.Clamp) else null }
    val noise = remember {
        val bitmap = createBitmap(64, 64)
        val random = java.util.Random(47)
        bitmap.setPixels(IntArray(64 * 64) { (random.nextInt(10) shl 24) or 0x00ffffff }, 0, 64, 0, 0, 64, 64)
        ImageShader(bitmap.asImageBitmap(), TileMode.Repeated, TileMode.Repeated)
    }
    Box(modifier.background(wash)) {
        Canvas(Modifier.size(MeloSpace.grid(48)).align(Alignment.Center).graphicsLayer {
            // Blur a small mesh and enlarge the layer, keeping the offscreen render target bounded.
            translationX = drift.value * size.width * .035f; translationY = drift.value * size.height * .02f; scaleX = 6f; scaleY = 6f
            renderEffect = blur
        }) {
            drawRect(Brush.radialGradient(listOf(light.copy(alpha = if (palette.amoled) .16f else .2f), Color.Transparent), Offset(size.width * .12f, size.height * .15f), size.width * .9f))
            drawRect(Brush.radialGradient(listOf(palette.rose.copy(alpha = .4f), Color.Transparent), Offset(size.width * .9f, size.height * .62f), size.width * .8f))
        }
        Canvas(Modifier.matchParentSize()) { drawRect(ShaderBrush(noise), alpha = .35f) }
    }
}

@Composable
fun PlayerSurface(model: MeloViewModel, state: PlaybackState, liked: Boolean, onDismiss: () -> Unit, onQueue: () -> Unit,
    onSleep: () -> Unit, onPlaylist: () -> Unit, onLyrics: () -> Unit, onAudio: () -> Unit, onImportLyrics: () -> Unit,
    embedded: Boolean = false, lyricsMode: Boolean = false, onSleeve: () -> Unit = {}, onOpenOrigin: () -> Unit = {}) {
    val context by model.playContext.collectAsStateWithLifecycle()
    val lyrics by model.lyrics.collectAsStateWithLifecycle()
    val settings by model.preferences.collectAsStateWithLifecycle()
    val library by model.library.collectAsStateWithLifecycle()
    val track = state.current ?: return
    val feedback = rememberMeloFeedback()
    val tones = rememberArtworkTones(track)
    val title = state.origin?.let { origin -> origin.playlistId?.let { id -> library.playlists.firstOrNull { it.id == id }?.name } ?: origin.title }
        ?: if (state.origins.any { it != null }) "Your queue" else context
    SleevePanel(state, title,
        liked, tones, onDismiss, onQueue, onSleep, onPlaylist, onLyrics, onAudio,
        onLike = { feedback.confirm(); model.like(track) }, onPrevious = model::previous, onNext = model::next,
        onToggle = { feedback.tick(); if (state.error != null) model.retryPlayback() else model.togglePlay() }, onShuffle = model::shuffle, onRepeat = model::repeat,
        onMode = model::sessionMode, embedded = embedded, lyricsMode = lyricsMode, onSleeve = onSleeve, eqActive = settings.audio.equalizer, onOpenOrigin = onOpenOrigin,
        scrubber = { SleeveScrubber(model, state, tones?.strong ?: MeloColors.accent) }, lyrics = {
            LyricsPlayerScreen(model, lyrics, track, onSleeve, onImportLyrics, embedded = true)
        })
}

@Composable
internal fun SleevePanel(state: PlaybackState, context: String, liked: Boolean, tones: ArtworkTones?, onDismiss: () -> Unit, onQueue: () -> Unit,
    onSleep: () -> Unit, onPlaylist: () -> Unit, onLyrics: () -> Unit, onAudio: () -> Unit, onLike: () -> Unit, onPrevious: () -> Unit,
    onNext: () -> Unit, onToggle: () -> Unit, onShuffle: () -> Unit, onRepeat: () -> Unit, onMode: (SessionMode) -> Unit,
    embedded: Boolean = false, lyricsMode: Boolean = false, onSleeve: () -> Unit = {}, eqActive: Boolean = false,
    onOpenOrigin: () -> Unit = {},
    scrubber: @Composable () -> Unit, lyrics: @Composable () -> Unit) {
    val track = state.current ?: return
    val strong = tones?.strong ?: MeloColors.accent
    val onStrong = tones?.onStrong ?: ArtworkColor.readable(strong)
    val motion = LocalMeloMotion.current
    val scroll = rememberScrollState()
    val base = MeloColors
    val palette = remember(tones, base) { ArtworkColor.playerPalette(tones, base) }
    CompositionLocalProvider(LocalMeloPalette provides palette, LocalContentColor provides palette.text) {
    MaterialTheme(colorScheme = remember(palette) { colorSchemeFor(palette) }) {
    Box(Modifier.fillMaxSize().then(if (embedded) Modifier else Modifier.linerShared("player-container", true)).semantics { isTraversalGroup = true }) {
        LivingSleeve(tones, state.playing, Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().then(if (embedded) Modifier else Modifier.playerDrag(false)).padding(horizontal = Gutter, vertical = MeloSpace.grid(2)), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(if (embedded) Icons.Rounded.OpenInFull else Icons.Rounded.KeyboardArrowDown, if (embedded) "Open full player" else "Close player") }
                val origin = state.origin
                Column(Modifier.weight(1f).sizeIn(minHeight = MeloSpace.touch)
                    .then(if (origin != null) Modifier.clickable(onClickLabel = "Open $context", role = Role.Button, onClick = onOpenOrigin) else Modifier)
                    .padding(horizontal = MeloSpace.grid(2)), verticalArrangement = Arrangement.Center) {
                    LinerNote("From")
                    val seed = state.autoContexts.getOrNull(state.index).orEmpty().ifBlank { state.autoFrom }
                    Text(if (origin == null && state.auto.getOrNull(state.index) == true && seed.isNotBlank()) "Songs like $seed" else context,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (origin != null) TextDecoration.Underline else null)
                }
                IconButton(onClick = onPlaylist) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist") }
            }
            if (!LocalTrackAvailability.current.online) LinerNote("Offline / saved music is ready", Modifier.padding(horizontal = Gutter))
            AnimatedContent(lyricsMode, Modifier.weight(1f), transitionSpec = {
                (fadeIn(tween(motion.duration(MeloDuration.medium))) + slideInVertically(tween(motion.duration(MeloDuration.medium))) { it / 12 }) togetherWith fadeOut(tween(motion.duration(MeloDuration.small)))
            }, label = "sleeve-mode") { poem ->
            if (poem) Column(Modifier.fillMaxSize()) {
                Row(Modifier.padding(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                    Choice("Sleeve", false, onSleeve); Choice("Lyrics", true, {})
                }
                Box(Modifier.weight(1f)) { lyrics() }
            } else Column(Modifier.fillMaxSize().playerPull(scroll, embedded).verticalScroll(scroll).padding(horizontal = Gutter)) {
                SleeveArtwork(track, state, embedded, onPrevious, onNext) { if (!liked) onLike() }
                Row(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(6)), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, Modifier.then(if (embedded) Modifier else Modifier.linerShared("player-title:${track.id}", true)), style = MaterialTheme.typography.headlineLarge,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val actions = LocalSongActions.current
                        val artistPress = remember { MutableInteractionSource() }
                        val pressed by artistPress.collectIsPressedAsState()
                        TextButton(onClick = { actions?.artist?.invoke(track) }, interactionSource = artistPress, contentPadding = PaddingValues(vertical = MeloSpace.grid(1))) {
                            Text(track.artist, Modifier.linerShared("artist:${SearchRanking.normalize(ArtistIdentity.name(track))}"), color = MeloColors.muted, style = MaterialTheme.typography.bodyLarge,
                                textDecoration = if (pressed) TextDecoration.Underline else TextDecoration.None)
                        }
                    }
                    IconButton(onClick = onLike) { LikeIcon(liked, if (liked) "Unlike song" else "Like song", strong, MeloSpace.grid(7)) }
                }
                LinerNote(listOf(if (track.local) "On this device" else "YouTube Music", state.quality).filter(String::isNotBlank).joinToString(" / "))
                Box(Modifier.padding(top = MeloSpace.grid(3))) { scrubber() }
                Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(4)), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onShuffle) { Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (state.shuffle) strong else MeloColors.muted) }
                    IconButton(onClick = onPrevious) { Icon(Icons.Rounded.SkipPrevious, "Previous song", Modifier.size(MeloSpace.grid(8))) }
                    val interaction = remember { MutableInteractionSource() }
                    Surface(onClick = onToggle, interactionSource = interaction, color = strong, contentColor = onStrong, shape = CircleShape,
                        modifier = Modifier.size(MeloSpace.grid(20)).pressScale(interaction, .93f)) {
                        Box(contentAlignment = Alignment.Center) { PlayPauseIcon(state.playing, state.error != null, MeloSpace.grid(10), onStrong) }
                    }
                    IconButton(onClick = onNext, enabled = state.queue.size > 1) { Icon(Icons.Rounded.SkipNext, "Next song", Modifier.size(MeloSpace.grid(8))) }
                    IconButton(onClick = onRepeat) { Icon(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        "Repeat: ${when (state.repeat) { Player.REPEAT_MODE_ALL -> "all"; Player.REPEAT_MODE_ONE -> "one"; else -> "off" }}", tint = if (state.repeat != Player.REPEAT_MODE_OFF) strong else MeloColors.muted) }
                }
                state.error?.let { ErrorCard(it, onToggle) }
                val songActions = LocalSongActions.current
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    LabeledAction(Icons.Rounded.Lyrics, "Lyrics", onLyrics, Modifier.weight(1f))
                    LabeledAction(Icons.Rounded.Equalizer, "Sound", onAudio, Modifier.weight(1f), eqActive)
                    LabeledAction(Icons.Rounded.Bedtime, if (state.sleepUntil != null) "Timer on" else "Timer", onSleep, Modifier.weight(1f), state.sleepUntil != null)
                    // Songs like this one, one tap from the player rather than buried under Up next.
                    songActions?.let { actions -> LabeledAction(Icons.Rounded.Radio, "Radio", { actions.radio(track) },
                        Modifier.weight(1f).semantics { contentDescription = "Song radio" }) }
                    LabeledAction(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", onQueue, Modifier.weight(1f))
                }
                SectionTitle("Up next", action = "Queue", onAction = onQueue)
                SessionChips(state.sessionMode, onMode)
                state.queue.getOrNull(state.index + 1)?.let { next ->
                    Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(4)).clickable(onClick = onQueue), verticalAlignment = Alignment.CenterVertically) {
                        Artwork(next, Modifier.size(MeloSpace.grid(14)))
                        Column(Modifier.weight(1f).padding(start = MeloSpace.grid(3))) { Text(next.title, style = MaterialTheme.typography.titleSmall); Text(next.artist, color = MeloColors.muted) }
                    }
                }
                TextButton(onClick = onLyrics) { Text("Read along", style = MaterialTheme.typography.headlineMedium, fontStyle = FontStyle.Italic) }
                val actions = LocalSongActions.current
                TextButton(onClick = { actions?.artist?.invoke(track) }) { Text("Meet ${track.artist}", style = MaterialTheme.typography.headlineSmall) }
                Spacer(Modifier.height(MeloSpace.grid(8)))
            }
            }
        }
    }
    }
    }
}

@Composable
private fun SleeveArtwork(track: Track, state: PlaybackState, embedded: Boolean, onPrevious: () -> Unit, onNext: () -> Unit, onLike: () -> Unit) {
    val offset = remember(track.id) { Animatable(0f) }; val scope = rememberCoroutineScope(); val feedback = rememberMeloFeedback()
    val burst = remember(track.id) { Animatable(0f) }
    val reduced = LocalMeloMotion.current.reduced
    var accumulated by remember(track.id) { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(3))) {
        val artWidth = minOf(maxWidth, MeloSpace.grid(if (embedded) 86 else 104))
        Box(Modifier.width(artWidth).aspectRatio(1f).align(Alignment.Center).pointerInput(track.id) {
            detectHorizontalDragGestures(onDragStart = { accumulated = 0f }, onDragEnd = {
                if (abs(accumulated) > size.width * .2f) { feedback.tick(); if (accumulated < 0) onNext() else onPrevious() }
                scope.launch { if (reduced) offset.snapTo(0f) else offset.animateTo(0f, spring()) }
            }, onDragCancel = { scope.launch { if (reduced) offset.snapTo(0f) else offset.animateTo(0f, spring()) } }) { change, delta -> change.consume(); accumulated += delta; if (!reduced) scope.launch { offset.snapTo(accumulated) } }
        }.pointerInput(track.id, onLike, reduced) { detectTapGestures(onDoubleTap = { onLike(); feedback.confirm(); if (!reduced) scope.launch { burst.snapTo(1f); burst.animateTo(0f, tween(MeloDuration.large)) } }) }) {
            state.queue.getOrNull(if (accumulated < 0) state.index + 1 else state.index - 1)?.let { next ->
                Artwork(next, Modifier.fillMaxSize().graphicsLayer { scaleX = .92f; scaleY = .92f; alpha = (abs(offset.value) / size.width).coerceIn(0f, .5f) })
            }
            Artwork(track, Modifier.fillMaxSize().then(if (embedded) Modifier else Modifier.linerShared("player-art:${track.id}", true))
                .graphicsLayer { translationX = offset.value * .6f; rotationZ = offset.value / 150f }
                .shadow(MeloSpace.grid(6), RoundedCornerShape(MeloSpace.artRadius)), corner = 12)
            Icon(Icons.Rounded.Favorite, null, Modifier.align(Alignment.Center).size(MeloSpace.grid(24)).graphicsLayer {
                alpha = burst.value; scaleX = 1.4f - burst.value * .4f; scaleY = scaleX
            }, tint = Color.White)
        }
    }
}

@Composable
private fun SleeveScrubber(model: MeloViewModel, state: PlaybackState, color: Color) {
    val progress by model.progress.collectAsStateWithLifecycle()
    var dragging by remember(state.current?.id) { mutableStateOf<Float?>(null) }
    val duration = progress.duration.takeIf { it > 0 } ?: (state.current?.durationSeconds ?: 0) * 1000
    Column {
        if (dragging != null) LinerNote(formatTime(dragging!!.toLong() / 1000), Modifier.align(Alignment.CenterHorizontally))
        RefinedSlider(dragging ?: progress.position.toFloat().coerceIn(0f, duration.toFloat().coerceAtLeast(1f)), { dragging = it },
            0f..duration.toFloat().coerceAtLeast(1f), 0, duration > 0, "Song position", { dragging?.let { model.seek(it.toLong()) }; dragging = null }, Modifier.fillMaxWidth(), color = color)
        val context = androidx.compose.ui.platform.LocalContext.current
        val prefs = remember { context.getSharedPreferences("melo_ui", android.content.Context.MODE_PRIVATE) }
        var remaining by remember { mutableStateOf(prefs.getBoolean("remainingTime", false)) }
        val position = dragging?.toLong() ?: progress.position
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            LinerNote(formatTime(position / 1000))
            // Tap the length to count down instead; the choice sticks for every song.
            Box(Modifier.clip(RoundedCornerShape(MeloSpace.grid(2))).clickable(onClickLabel = if (remaining) "Show song length" else "Show time remaining", role = Role.Button) {
                remaining = !remaining; prefs.edit().putBoolean("remainingTime", remaining).apply()
            }.padding(horizontal = MeloSpace.grid(1), vertical = MeloSpace.grid(1))) {
                LinerNote(if (remaining && duration > 0) "−" + formatTime(((duration - position).coerceAtLeast(0) + 999) / 1000) else formatTime(duration / 1000))
            }
        }
    }
}

@Composable
internal fun SessionChips(selected: SessionMode, onSelect: (SessionMode) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
        SessionMode.entries.forEach { mode -> Choice(mode.label, mode == selected) { onSelect(mode) } }
    }
}
