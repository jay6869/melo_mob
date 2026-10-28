@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.melo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.melo.data.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun LyricsPlayerScreen(model: MeloViewModel, state: LyricsState, track: Track?, onBack: () -> Unit, onImport: () -> Unit, embedded: Boolean = false) {
    val progress by model.progress.collectAsStateWithLifecycle()
    val tones = rememberArtworkTones(track)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to (tones?.wash ?: MeloColors.background), .45f to MeloColors.background))) {
        LyricsScreen(state, track, progress.position, model::seek, onBack, onImport, { model.loadLyrics(true) }, model::lyricOffset,
            highlight = tones?.strong ?: MeloColors.accent, embedded = embedded)
    }
}

@Composable
fun AudioControlsScreen(settings: AudioSettings, onChange: (AudioSettings) -> Unit, onBack: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Gutter, end = Gutter, top = MeloSpace.grid(1), bottom = MeloSpace.grid(8))
    ) {
        item {
            Column(Modifier.fillMaxWidth().padding(bottom = MeloSpace.grid(3))) {
                IconButton(onClick = onBack, modifier = Modifier.offset(x = MeloSpace.grid(-3))) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back from audio controls")
                }
                Text("Sound", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = MeloSpace.grid(1)).semantics { heading() })
            }
        }
        item {
            FeatureSwitch("Equalizer", "Adjust five frequency bands.", settings.equalizer) { onChange(settings.copy(equalizer = it)) }
        }
        item {
            FlowRow(
                Modifier.fillMaxWidth().selectableGroup().padding(top = MeloSpace.grid(1), bottom = MeloSpace.grid(3.5f)),
                horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))
            ) {
                listOf(
                    "Flat" to listOf(0, 0, 0, 0, 0),
                    "Warm" to listOf(3, 2, 0, -1, -2),
                    "Vocal" to listOf(-2, 0, 3, 2, 0),
                    "Bright" to listOf(-2, -1, 0, 2, 4)
                ).forEach { (name, bands) ->
                    val selected = settings.equalizer && settings.bands == bands
                    Choice(name, selected) { onChange(settings.copy(equalizer = true, bands = bands)) }
                }
            }
        }
        if (settings.equalizer) {
            item { EqualizerCurve(settings.bands) { band, gain -> onChange(settings.copy(bands = settings.bands.mapIndexed { index, old -> if (index == band) gain else old })) } }
            item {
                Column(Modifier.fillMaxWidth().padding(bottom = MeloSpace.grid(2.5f))) {
                    settings.bands.forEachIndexed { index, value ->
                        val frequency = AudioSettings.FREQUENCIES[index]
                        val label = if (frequency >= 1000) String.format(Locale.ROOT, "%.1f kHz", frequency / 1000f) else "$frequency Hz"
                        BandControl(label, value) { gain ->
                            onChange(settings.copy(bands = settings.bands.mapIndexed { band, old -> if (band == index) gain else old }))
                        }
                    }
                }
            }
        }
        item {
            ValueSlider("Bass boost", settings.bassDb.toFloat(), 0f..12f, 11, formatted = "+${settings.bassDb} dB") {
                onChange(settings.copy(bassDb = it.roundToInt()))
            }
        }
        item { SoundSection("Playback") }
        item {
            FeatureSwitch("Volume normalization", "Match track levels gradually, with peak protection.", settings.normalize) {
                onChange(settings.copy(normalize = it))
            }
        }
        item {
            ValueSlider("Playback speed", settings.speed, .5f..2f, 14, formatted = String.format(Locale.ROOT, "%.1f×", settings.speed)) {
                onChange(settings.copy(speed = it))
            }
            Text("Pitch stays unchanged.", style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted,
                modifier = Modifier.padding(bottom = MeloSpace.grid(1)))
        }
        item { SoundSection("Transitions") }
        item {
            FeatureSwitch("Gapless playback", "Keep adjacent tracks together when crossfade is off.", settings.gapless) {
                onChange(settings.copy(gapless = it))
            }
        }
        item {
            ValueSlider("Crossfade", settings.crossfadeSeconds, 0f..12f, 11,
                formatted = if (settings.crossfadeSeconds < .5f) "Off" else "${settings.crossfadeSeconds.roundToInt()} s") {
                onChange(settings.copy(crossfadeSeconds = it))
            }
            Text("Overlaps tracks when the next one is ready. Use 0 s for gapless playback. Repeat-one keeps the current track intact.",
                style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted)
        }
        item {
            HorizontalDivider(Modifier.padding(top = MeloSpace.grid(6), bottom = MeloSpace.grid(2.5f)), color = MaterialTheme.colorScheme.outlineVariant)
            TextButton(onClick = { onChange(AudioSettings()) }, contentPadding = PaddingValues(horizontal = MeloSpace.grid(0), vertical = MeloSpace.grid(3))) {
                Icon(Icons.Rounded.RestartAlt, null, Modifier.size(MeloSpace.grid(4.5f)))
                Text("Reset audio settings", Modifier.padding(start = MeloSpace.grid(2)))
            }
            Text("Changes apply while you listen.", style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted,
                modifier = Modifier.padding(top = MeloSpace.grid(1)))
        }
    }
}

@Composable
private fun SoundSection(title: String) {
    Column(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(5.5f), bottom = MeloSpace.grid(1.5f))) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = MeloSpace.grid(5.5f)).semantics { heading() })
    }
}

@Composable
private fun BandControl(title: String, value: Int, onCommit: (Int) -> Unit) {
    var dragging by remember(value) { mutableStateOf<Float?>(null) }
    val display = dragging?.roundToInt() ?: value
    Row(Modifier.fillMaxWidth().heightIn(min = MeloSpace.grid(12)), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(MeloSpace.grid(15.5f)), style = MaterialTheme.typography.labelMedium.merge(Figures), color = MeloColors.muted)
        RefinedSlider(dragging ?: value.toFloat(), { dragging = it }, -12f..12f, 23, true, title,
            { dragging?.roundToInt()?.let(onCommit); dragging = null }, Modifier.weight(1f))
        Text(if (display > 0) "+$display" else display.toString(), Modifier.width(MeloSpace.grid(9.5f)), textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelMedium.merge(Figures), color = MeloColors.text)
    }
}

@Composable
fun FeatureSwitch(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = MeloSpace.grid(16))
            .toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = MeloSpace.grid(3)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = MeloSpace.grid(4.5f))) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted, modifier = Modifier.padding(top = MeloSpace.grid(1)))
        }
        val motion = LocalMeloMotion.current
        val offset by androidx.compose.animation.core.animateDpAsState(if (checked) MeloSpace.grid(6) else MeloSpace.grid(0), androidx.compose.animation.core.tween(motion.duration(MeloDuration.micro)), label = "switch-thumb")
        Box(Modifier.size(MeloSpace.grid(14), MeloSpace.grid(8)).clip(CircleShape).background(if (checked) MeloColors.accent else MeloColors.card)
            .border(MeloSpace.hairline, if (checked) MeloColors.accent else MeloColors.muted, CircleShape).padding(MeloSpace.grid(1))) {
            Box(Modifier.offset { IntOffset(offset.roundToPx(), 0) }.size(MeloSpace.grid(6)).background(if (checked) ArtworkColor.readable(MeloColors.accent) else MeloColors.muted, CircleShape))
        }
    }
}

@Composable
fun ValueSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, enabled: Boolean = true,
                formatted: String, onCommit: (Float) -> Unit) {
    var dragging by remember(value) { mutableStateOf<Float?>(null) }
    val display = dragging?.let { current ->
        when {
            formatted.endsWith("dB") -> "+${current.roundToInt()} dB"
            formatted.endsWith("×") -> String.format(Locale.ROOT, "%.1f×", current)
            title == "Crossfade" -> if (current < .5f) "Off" else "${current.roundToInt()} s"
            range.start == 0f && range.endInclusive == 1f -> "${(current * 100).roundToInt()}% new"
            else -> String.format(Locale.ROOT, "%.1f", current)
        }
    } ?: formatted
    Column(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(3), bottom = MeloSpace.grid(2))) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(title, Modifier.weight(1f).padding(end = MeloSpace.grid(3)), style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MeloColors.text else MeloColors.muted)
            Text(display, style = MaterialTheme.typography.labelLarge.merge(Figures), color = MeloColors.accent)
        }
        RefinedSlider(dragging ?: value, { dragging = it }, range, steps, enabled, title, {
            dragging?.let { if (abs(it - value) > .0001f) onCommit(it) }
            dragging = null
        }, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun RefinedSlider(value: Float, onValue: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, steps: Int,
                          enabled: Boolean, description: String, onFinish: () -> Unit, modifier: Modifier, color: Color = MeloColors.accent) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val thickness by androidx.compose.animation.core.animateDpAsState(if (dragged) MeloSpace.grid(2) else MeloSpace.grid(1), androidx.compose.animation.core.tween(LocalMeloMotion.current.duration(MeloDuration.micro)), label = "scrubber-thickness")
    val colors = SliderDefaults.colors(activeTrackColor = color,
        inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant, thumbColor = color,
        activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent, disabledActiveTickColor = Color.Transparent, disabledInactiveTickColor = Color.Transparent)
    Slider(
        value = value.coerceIn(range), onValueChange = onValue, valueRange = range, steps = steps, enabled = enabled,
        onValueChangeFinished = onFinish,
        modifier = modifier.heightIn(min = MeloSpace.grid(12)).semantics { contentDescription = description },
        colors = colors, interactionSource = interaction,
        thumb = {
            Box(Modifier.size(MeloSpace.grid(4)).background(if (enabled) color else MeloColors.muted, CircleShape)
                .border(MeloSpace.grid(0.5f), MeloColors.background, CircleShape))
        },
        track = { slider -> SliderDefaults.Track(sliderState = slider, modifier = Modifier.height(thickness), colors = colors, enabled = enabled) }
    )
}

@Composable
fun LyricsScreen(state: LyricsState, track: Track?, positionMs: Long, onSeek: (Long) -> Unit, onBack: () -> Unit,
                 onImport: () -> Unit, onRetry: () -> Unit, onOffset: (Long) -> Unit, highlight: Color = MeloColors.accent, embedded: Boolean = false) {
    val document = state.document
    val current = document?.activeLine(positionMs) ?: -1
    val motion = LocalMeloMotion.current
    var follow by remember(track?.id) { mutableStateOf(true) }
    val scroll = rememberLazyListState()
    val dragging by scroll.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) { if (dragging) follow = false }
    LaunchedEffect(current, follow) {
        if (follow && current >= 0) { if (motion.reduced) scroll.scrollToItem((current - 1).coerceAtLeast(0)) else scroll.animateScrollToItem((current - 1).coerceAtLeast(0)) }
    }
    Column(Modifier.fillMaxSize()) {
        if (!embedded) {
        Row(Modifier.fillMaxWidth().padding(start = MeloSpace.grid(3), end = MeloSpace.grid(4), top = MeloSpace.grid(3), bottom = MeloSpace.grid(4)), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close lyrics", Modifier.size(MeloSpace.grid(5.5f))) }
            Column(Modifier.weight(1f).padding(start = MeloSpace.grid(1), end = MeloSpace.grid(3))) {
                Text("Lyrics", style = MaterialTheme.typography.labelMedium, color = MeloColors.muted)
                Text(track?.title ?: "No track selected", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = MeloSpace.grid(1)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!track?.artist.isNullOrBlank()) Text(track!!.artist, style = MaterialTheme.typography.bodyMedium,
                    color = MeloColors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onImport, enabled = track != null) { Icon(Icons.Rounded.FileOpen, "Import lyric file", Modifier.size(MeloSpace.grid(5.5f))) }
        }
        HorizontalDivider(Modifier.padding(horizontal = MeloSpace.grid(6)), color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (state.loading) {
            if (document == null) SkeletonRows(Modifier.padding(horizontal = Gutter), count = 3)
            else LinerNote("Refreshing lyrics", Modifier.padding(Gutter))
        }
        if (document != null) {
            Row(Modifier.fillMaxWidth().padding(start = MeloSpace.grid(6), end = MeloSpace.grid(6), top = MeloSpace.grid(3), bottom = MeloSpace.grid(1)), verticalAlignment = Alignment.CenterVertically) {
                Text("${document.source} · ${if (document.synced) "Synced" else "Plain text"}", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, color = MeloColors.muted)
                if (document.synced) FilterChip(selected = follow, onClick = { follow = !follow }, label = { Text("Follow") },
                    shape = RoundedCornerShape(MeloSpace.artRadius),
                    colors = FilterChipDefaults.filterChipColors(containerColor = Color.Transparent, selectedContainerColor = MeloColors.sage, selectedLabelColor = MeloColors.text))
            }
        }
        when {
            state.error != null -> Column(Modifier.weight(1f).fillMaxWidth().padding(MeloSpace.grid(6))) {
                ErrorCard(state.error, onRetry)
                TextButton(onClick = onImport, modifier = Modifier.padding(top = MeloSpace.grid(3))) {
                    Icon(Icons.Rounded.FileOpen, null, Modifier.size(MeloSpace.grid(4.5f)))
                    Text("Import LRC or text file", Modifier.padding(start = MeloSpace.grid(2)))
                }
            }
            document?.instrumental == true -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(Icons.Rounded.MusicNote, "Instrumental", "This recording has no lyrics.")
            }
            document?.synced == true -> LazyColumn(
                state = scroll, modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = MeloSpace.grid(6), end = MeloSpace.grid(6), top = MeloSpace.grid(8), bottom = MeloSpace.grid(30)),
                verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(3.5f))
            ) {
                itemsIndexed(document.lines) { index, line ->
                    val active = index == current
                    val color by animateColorAsState(if (active) highlight else ArtworkColor.quiet(MeloColors.text, MeloColors.background, if (index < current) .58f else .78f), androidx.compose.animation.core.tween(motion.duration(MeloDuration.small)), label = "lyric-line")
                    // The serif has one weight, so the sung line grows instead of turning bold.
                    val scale by animateFloatAsState(if (active) 1f else .92f, if (motion.reduced) androidx.compose.animation.core.tween(0) else spring(dampingRatio = .8f, stiffness = Spring.StiffnessLow), label = "lyric-scale")
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(MeloSpace.artRadius))
                        .clickable { onSeek((line.timeMs - document.offsetMs).coerceAtLeast(0)) }
                        .padding(vertical = MeloSpace.grid(2.5f)), verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = MeloSpace.grid(2.5f)).width(MeloSpace.grid(0.5f)).height(MeloSpace.grid(7))
                            .background(if (active) highlight else Color.Transparent, RoundedCornerShape(MeloSpace.hairline)))
                        Text(line.text.ifBlank { "—" }, Modifier.weight(1f).padding(start = MeloSpace.grid(4))
                            .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, .5f) },
                            style = if (active) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineLarge, color = color)
                    }
                }
            }
            document != null -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = MeloSpace.grid(6), vertical = MeloSpace.grid(8))) {
                item {
                    Text(document.plain.ifBlank { "No lyric text is available for this recording." },
                        style = MaterialTheme.typography.headlineMedium, color = MeloColors.text)
                }
            }
            else -> Spacer(Modifier.weight(1f))
        }
        if (embedded) Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onImport) { Icon(Icons.Rounded.FileOpen, null); Text("Import lyric file") }
            if (state.error != null) TextButton(onClick = onRetry) { Text("Try again") }
        }
        if (document?.synced == true && state.error == null) {
            HorizontalDivider(Modifier.padding(horizontal = MeloSpace.grid(6)), color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = MeloSpace.grid(5), vertical = MeloSpace.grid(2)), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onOffset(document.offsetMs + 250) }, modifier = Modifier.heightIn(min = MeloSpace.grid(12))) { Text("Earlier") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Timing", style = MaterialTheme.typography.labelSmall, color = MeloColors.muted)
                    TextButton(onClick = { onOffset(0) }, contentPadding = PaddingValues(horizontal = MeloSpace.grid(2.5f), vertical = MeloSpace.grid(0))) {
                        Text(String.format(Locale.ROOT, "%+.2f s", document.offsetMs / 1000f),
                            style = MaterialTheme.typography.labelLarge.merge(Figures))
                    }
                }
                TextButton(onClick = { onOffset(document.offsetMs - 250) }, modifier = Modifier.heightIn(min = MeloSpace.grid(12))) { Text("Later") }
            }
        }
    }
}
