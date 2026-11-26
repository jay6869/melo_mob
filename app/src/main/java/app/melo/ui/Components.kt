package app.melo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melo.data.ItemKind
import app.melo.data.Track
import app.melo.data.formatTime
import app.melo.data.ArtworkUrl
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** Page gutter shared by every screen so edges line up when switching tabs. */
val Gutter = MeloSpace.gutter

/** Tabular figures keep times and counts from jittering while they update. */
val Figures = TextStyle(fontFeatureSettings = "tnum")

/** Keep the visual button and its accessibility bounds on the same 48dp target. */
@Composable
internal fun IconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    androidx.compose.material3.IconButton(onClick, modifier.sizeIn(minWidth = MeloSpace.touch, minHeight = MeloSpace.touch), enabled, content = content)
}

/**
 * Cover art, or a typographic monogram while it loads or when a source has none.
 * The monogram tint is stable per title so the same song always looks the same.
 */
@Composable
fun Artwork(track: Track?, modifier: Modifier = Modifier, round: Boolean = false, corner: Int = 12, shared: Boolean = true) {
    val tint = when ((track?.title?.hashCode() ?: 0).ushr(1) % 5) {
        0 -> MeloColors.sage; 1 -> MeloColors.lilac; 2 -> MeloColors.peach; 3 -> MeloColors.butter; else -> MeloColors.rose
    }
    val heroKey = if (track?.kind == ItemKind.ARTIST) "artist:${app.melo.data.SearchRanking.normalize(track.title)}" else "collection:${track?.id}"
    BoxWithConstraints(modifier.then(if (shared) Modifier.linerShared(heroKey) else Modifier).clip(if (round) CircleShape else RoundedCornerShape(if (corner == 0) MeloSpace.grid(0) else MeloSpace.artRadius)).background(tint), contentAlignment = Alignment.Center) {
        val initial = track?.title?.firstOrNull(Char::isLetterOrDigit)?.uppercaseChar()
        if (initial != null) {
            val size = with(LocalDensity.current) { (maxWidth * .46f).toSp() }
            Text(initial.toString(), fontFamily = MeloFont, fontWeight = FontWeight.Medium, fontSize = size, lineHeight = size,
                color = MeloColors.text.copy(alpha = .55f))
        } else Icon(Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(.36f), tint = MeloColors.muted)
        val art = track?.artwork.orEmpty()
        if (art.isNotBlank()) {
            val px = ArtworkUrl.bucket(if (constraints.hasBoundedWidth) constraints.maxWidth else 544)
            AsyncImage(model = ArtworkUrl.sized(art, px), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onSuccess = { result -> (result.result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { ArtworkColor.record(art, it) } })
            // Large video covers fade in over the standard one, which stays visible if the large size doesn't exist.
            if (px > 226) ArtworkUrl.largeVideoThumbnail(art)?.let { large ->
                val context = LocalContext.current
                val request = remember(context, large) { ImageRequest.Builder(context).data(large).crossfade(true).build() }
                AsyncImage(model = request, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) = HorizontalDivider(modifier, thickness = MeloSpace.hairline, color = MaterialTheme.colorScheme.outlineVariant)

/** A rule, a title, and an optional count or action — the only section device in the app. */
@Composable
fun SectionTitle(title: String, subtitle: String? = null, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(7), bottom = MeloSpace.grid(1.5f))) {
        Row(Modifier.fillMaxWidth().heightIn(min = MeloSpace.grid(12)).padding(top = MeloSpace.grid(1.5f)), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (action != null) TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = MeloSpace.grid(2))) {
                Text(action, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(start = MeloSpace.grid(1)).size(MeloSpace.grid(4)))
            }
        }
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted)
    }
}

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Text tabs with a short ink underline; used for search types and library sections. */
@Composable
fun TextTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(5))) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Column(Modifier.heightIn(min = MeloSpace.grid(12)).selectable(active, role = Role.Tab, onClick = { onSelect(index) }),
                verticalArrangement = Arrangement.Center) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = if (active) MeloColors.text else MeloColors.muted,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
                Box(Modifier.padding(top = MeloSpace.grid(1.5f)).width(MeloSpace.grid(4.5f)).height(MeloSpace.grid(0.5f)).background(if (active) MeloColors.text else Color.Transparent, CircleShape))
            }
        }
    }
}

/** A single-choice option drawn as an outlined pill; it fills with ink when selected. */
@Composable
fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    val feedback = rememberMeloFeedback()
    Box(Modifier.heightIn(min = MeloSpace.touch).clip(CircleShape)
        .then(if (selected) Modifier.background(MeloColors.text) else Modifier.border(MeloSpace.hairline, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        .selectable(selected, role = Role.RadioButton, onClick = { feedback.tick(); onClick() }).padding(horizontal = MeloSpace.grid(4)), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) MeloColors.background else MeloColors.text)
    }
}

/** The one filled button style: ink on paper. */
@Composable
fun InkButton(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Surface(onClick = onClick, modifier = modifier.pressScale(interaction).heightIn(min = MeloSpace.touch), shape = CircleShape, color = MeloColors.text,
        contentColor = MeloColors.background, interactionSource = interaction) {
        Row(Modifier.padding(start = if (icon != null) MeloSpace.grid(3.5f) else MeloSpace.grid(5), end = MeloSpace.grid(5)), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, null, Modifier.padding(end = MeloSpace.grid(1.5f)).size(MeloSpace.grid(5)))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun TrackRow(track: Track, liked: Boolean, current: Boolean, onPlay: () -> Unit, onLike: () -> Unit,
             onNext: () -> Unit, onQueue: () -> Unit, onPlaylist: () -> Unit, onRemove: (() -> Unit)? = null, onLessLike: (() -> Unit)? = null) {
    val available = LocalTrackAvailability.current.ready(track)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(MeloSpace.artRadius)).clickable(onClick = onPlay).padding(vertical = MeloSpace.grid(2)),
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            Artwork(track, Modifier.size(MeloSpace.grid(13)).graphicsLayer { alpha = if (available) 1f else .45f }, track.kind == ItemKind.ARTIST)
            if (current) Box(Modifier.matchParentSize().clip(RoundedCornerShape(MeloSpace.artRadius)).background(Color.Black.copy(alpha = .45f))
                .semantics { contentDescription = "Now playing" }, contentAlignment = Alignment.Center) {
                NowPlayingBars(LocalIsPlaying.current, Color.White, Modifier.size(MeloSpace.grid(5)))
            }
        }
        Column(Modifier.weight(1f).padding(start = MeloSpace.grid(3.5f), end = MeloSpace.grid(1))) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = if (!available) MeloColors.muted else if (current) MeloColors.accent else MeloColors.text)
            Text(buildString {
                if (track.kind != ItemKind.SONG) append(track.kind.name.lowercase().replaceFirstChar(Char::uppercase)).append(" · ")
                append(track.artist.ifBlank { "YouTube Music" })
                if (track.kind == ItemKind.SONG && track.durationSeconds > 0) append(" · ${formatTime(track.durationSeconds)}")
                if (track.local) append(" · On device")
                else if (!available) append(" · Not downloaded")
            }, style = MaterialTheme.typography.bodyMedium.merge(Figures), color = MeloColors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (track.kind == ItemKind.SONG) {
            val haptics = LocalHapticFeedback.current
            IconButton(onClick = { haptics.performHapticFeedback(if (liked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn); onLike() },
                modifier = Modifier.size(MeloSpace.grid(12))) {
                LikeIcon(liked, if (liked) "Unlike ${track.title}" else "Like ${track.title}", if (liked) MeloColors.accent else MeloColors.muted, MeloSpace.grid(5))
            }
            TrackOverflow(track, onNext, onQueue, onPlaylist, onRemove, onLessLike)
        } else Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(MeloSpace.grid(3)).size(MeloSpace.grid(5)), tint = MeloColors.muted)
    }
}

@Composable
internal fun TrackOverflow(track: Track, onNext: () -> Unit, onQueue: () -> Unit, onPlaylist: () -> Unit,
    onRemove: (() -> Unit)? = null, onLessLike: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    val actions = LocalSongActions.current
    val feedback = rememberMeloFeedback()
    IconButton(onClick = { feedback.menu(); open = true }, modifier = Modifier.size(MeloSpace.touch)) { Icon(Icons.Rounded.MoreVert, "Options for ${track.title}", tint = MeloColors.muted) }
    if (open) MeloActionSheet(track.title, { open = false }) {
        DialogOption("Play next") { open = false; onNext() }
        DialogOption("Add to queue") { open = false; onQueue() }
        DialogOption("Add to playlist") { open = false; onPlaylist() }
        actions?.let {
            if (track.kind == ItemKind.SONG) DialogOption("Song radio") { open = false; it.radio(track) }
            DialogOption("View artist") { open = false; it.artist(track) }
            if (!track.local) DialogOption(it.downloadLabel(track)) { open = false; it.download(track) }
        }
        onRemove?.let { DialogOption("Remove from playlist") { open = false; it() } }
        onLessLike?.let { DialogOption("Less like this") { open = false; it() } }
    }
}

/** Whether audio is actually moving, so "now playing" marks can rest while paused. */
val LocalIsPlaying = compositionLocalOf { false }
data class SongActions(val artist: (Track) -> Unit, val download: (Track) -> Unit, val downloadLabel: (Track) -> String, val radio: (Track) -> Unit)
val LocalSongActions = compositionLocalOf<SongActions?> { null }

/** Three bars that bounce while playing and settle into a still chord when paused. */
@Composable
fun NowPlayingBars(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val rest = listOf(.45f, .8f, .6f)
    val active = rememberUiActive()
    val heights = if (playing && active && !LocalMeloMotion.current.reduced) {
        val transition = rememberInfiniteTransition(label = "bars")
        listOf(MeloDuration.barsMedium, MeloDuration.barsFast, MeloDuration.barsSlow).mapIndexed { index, period ->
            transition.animateFloat(.25f, 1f, infiniteRepeatable(tween(period, easing = MeloEasing.enter), RepeatMode.Reverse), label = "bar$index")
        }
    } else null
    Canvas(modifier) {
        val bar = size.width / 5f
        rest.forEachIndexed { index, resting ->
            val fraction = heights?.get(index)?.value ?: resting
            val height = size.height * fraction
            drawRoundRect(color, Offset(bar * (index * 2), size.height - height), Size(bar, height), CornerRadius(bar / 2))
        }
    }
}

/** Heart that pops when it becomes liked; the first composition never animates. */
@Composable
fun LikeIcon(liked: Boolean, description: String, tint: Color, size: Dp) {
    val scale = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(liked) }
    val reduced = LocalMeloMotion.current.reduced
    LaunchedEffect(liked) {
        if (liked && !previous && !reduced) {
            scale.animateTo(1.35f, tween(MeloDuration.micro, easing = MeloEasing.enter))
            scale.animateTo(1f, spring(dampingRatio = .38f, stiffness = Spring.StiffnessMedium))
        }
        previous = liked
    }
    Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, description, Modifier.size(size).graphicsLayer { scaleX = scale.value; scaleY = scale.value }, tint = tint)
}

/** Play and pause swap with a quick scale-and-fade rather than a hard cut. */
@Composable
fun PlayPauseIcon(playing: Boolean, error: Boolean, size: Dp, tint: Color) {
    if (error) { Icon(Icons.Rounded.Refresh, "Retry playback", Modifier.size(size), tint = tint); return }
    val motion = LocalMeloMotion.current
    val morph by animateFloatAsState(if (playing) 1f else 0f, tween(motion.duration(MeloDuration.small), easing = MeloEasing.enter), label = "transport-glyph")
    Canvas(Modifier.size(size).semantics { contentDescription = if (playing) "Pause" else "Play" }) {
        val play = listOf(listOf(.25f to .15f, .5f to .31f, .5f to .69f, .25f to .85f), listOf(.5f to .31f, .83f to .5f, .83f to .5f, .5f to .69f))
        val pause = listOf(listOf(.25f to .2f, .4f to .2f, .4f to .8f, .25f to .8f), listOf(.6f to .2f, .75f to .2f, .75f to .8f, .6f to .8f))
        play.forEachIndexed { index, polygon ->
            val path = androidx.compose.ui.graphics.Path()
            polygon.forEachIndexed { point, start ->
                val end = pause[index][point]
                val x = (start.first + (end.first - start.first) * morph) * this.size.width
                val y = (start.second + (end.second - start.second) * morph) * this.size.height
                if (point == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close(); drawPath(path, tint)
        }
    }
}

/** Gentle press-in for cards and primary buttons; pair it with the same interaction source as the click. */
fun Modifier.pressScale(interaction: InteractionSource, pressed: Float = .96f): Modifier = composed {
    val isPressed by interaction.collectIsPressedAsState()
    val reduced = LocalMeloMotion.current.reduced
    val scale by animateFloatAsState(if (isPressed && !reduced) pressed else 1f, spring(dampingRatio = .6f, stiffness = Spring.StiffnessMediumLow), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Plain, left-aligned empty state: say what's missing and how to fill it. */
@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, action: String? = null, onAction: () -> Unit = {}) {
    val tint = when (title.hashCode().ushr(1) % 3) { 0 -> MeloColors.butter; 1 -> MeloColors.lilac; else -> MeloColors.sage }
    Column(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(6)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
        Box(Modifier.fillMaxWidth().height(MeloSpace.grid(28)).clip(RoundedCornerShape(MeloSpace.artRadius)).background(tint)) {
            val ink = ArtworkColor.readable(tint)
            Canvas(Modifier.fillMaxSize()) {
                repeat(4) { i -> drawCircle(ink.copy(alpha = .12f), size.height * (.6f - i * .1f), Offset(size.width * .78f, size.height * .5f), style = androidx.compose.ui.graphics.drawscope.Stroke(MeloSpace.hairline.toPx())) }
            }
            Icon(icon, null, Modifier.align(Alignment.CenterStart).padding(Gutter).size(MeloSpace.grid(10)), tint = ink)
        }
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(message, color = MeloColors.muted, style = MaterialTheme.typography.bodyMedium)
        if (action != null) InkButton(action, null, onAction)
    }
}

@Composable
fun ErrorCard(message: String, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(MeloSpace.artRadius)).pastelSurface(MeloColors.peach).padding(start = MeloSpace.grid(4), top = MeloSpace.grid(3.5f), bottom = MeloSpace.grid(1.5f), end = MeloSpace.grid(1.5f)),
        verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(MeloSpace.grid(5)), tint = MeloColors.text)
        Column(Modifier.weight(1f).padding(start = MeloSpace.grid(3))) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MeloColors.text)
            TextButton(onClick = retry, contentPadding = PaddingValues(horizontal = MeloSpace.grid(0))) { Text("Try again", color = MeloColors.text, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** Icon over a short label; the secondary action style inside the full player. */
@Composable
fun LabeledAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    Column(modifier.clip(RoundedCornerShape(MeloSpace.artRadius)).clickable(onClick = onClick).padding(vertical = MeloSpace.grid(2.5f)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(1.5f))) {
        Icon(icon, null, Modifier.size(MeloSpace.grid(5.5f)), tint = if (active) MeloColors.accent else MeloColors.text)
        Text(label, style = MaterialTheme.typography.labelMedium.merge(Figures), color = if (active) MeloColors.accent else MeloColors.muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Fades a horizontal list into the background only on the side where more items are hidden, instead of a hard cut. */
fun Modifier.fadingEdges(state: androidx.compose.foundation.lazy.LazyListState, width: Dp = MeloSpace.grid(8)): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val edge = width.toPx().coerceAtMost(size.width / 3)
            if (state.canScrollBackward) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(
                listOf(Color.Transparent, Color.Black), startX = 0f, endX = edge), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            if (state.canScrollForward) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(
                listOf(Color.Black, Color.Transparent), startX = size.width - edge, endX = size.width), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
