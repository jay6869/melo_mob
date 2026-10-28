package app.melo.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import app.melo.data.*

@Composable
fun LinerNote(text: String, modifier: Modifier = Modifier, color: Color = MeloColors.muted) {
    Text(text.uppercase(java.util.Locale.getDefault()), modifier, style = MaterialTheme.typography.labelSmall.merge(Figures), color = color)
}

@Composable
fun HeroTitle(text: String, modifier: Modifier = Modifier, italic: Boolean = false) {
    val scale = LocalDensity.current.fontScale
    Text(text, modifier, style = tokenStyle(if (scale > 1.4f) "displaySmall" else if (text.length <= 8) "hero" else "displayLarge", true),
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal)
}

fun MeloPalette.mix(kind: DiscoveryKind, moment: ListeningMoment = ListeningMoment.MORNING): Color = when (kind) {
    DiscoveryKind.DAILY -> butter; DiscoveryKind.WEEKLY -> lilac; DiscoveryKind.REPEAT -> sage
    DiscoveryKind.MOMENT -> when (moment) { ListeningMoment.MORNING -> peach; ListeningMoment.AFTERNOON -> sage; else -> rose }
}

/** Typeset covers use their real title, never a fabricated album or listening count. */
@Composable
fun LinerCover(title: String, note: String, color: Color, modifier: Modifier = Modifier) {
    val ink = ArtworkColor.readable(color)
    Box(modifier.clip(RoundedCornerShape(MeloSpace.artRadius)).background(color)) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension * .53f
            repeat(5) { index -> drawCircle(ink.copy(alpha = .09f), radius * (1f - index * .14f), Offset(size.width * .89f, size.height * .34f), style = Stroke(MeloSpace.hairline.toPx())) }
        }
        Column(Modifier.fillMaxSize().padding(MeloSpace.grid(4)), verticalArrangement = Arrangement.SpaceBetween) {
            LinerNote(note, color = ink)
            Text(title, style = MaterialTheme.typography.headlineLarge, fontStyle = FontStyle.Italic, color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun SkeletonRows(modifier: Modifier = Modifier, count: Int = 3) {
    val tone = MeloColors.text.copy(alpha = .07f)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(4))) {
        repeat(count) {
            Row(Modifier.fillMaxWidth().height(MeloSpace.grid(16)), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(MeloSpace.grid(14)).clip(RoundedCornerShape(MeloSpace.artRadius)).background(tone))
                Column(Modifier.weight(1f).padding(start = MeloSpace.grid(4)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                    Box(Modifier.fillMaxWidth(.72f).height(MeloSpace.grid(3)).background(tone, CircleShape))
                    Box(Modifier.fillMaxWidth(.45f).height(MeloSpace.grid(2)).background(tone, CircleShape))
                }
            }
        }
    }
}

@Composable
fun MeloTabBar(selected: Int, downloads: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("Listen", "Search", "Library")
    val icons = listOf(Icons.Rounded.GraphicEq, Icons.Rounded.Search, Icons.Rounded.LibraryMusic)
    val motion = LocalMeloMotion.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Gutter).selectableGroup()) {
        val slot = maxWidth / 3
        val left by animateDpAsState(slot * selected, tween(motion.duration(MeloDuration.medium), easing = MeloEasing.enter), label = "tab-indicator")
        Box(Modifier.offset { IntOffset(left.roundToPx(), 0) }.width(slot).height(MeloSpace.grid(1)).padding(horizontal = MeloSpace.grid(8)).background(MeloColors.accent, CircleShape))
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                Column(Modifier.weight(1f).heightIn(min = MeloSpace.grid(18)).clip(RoundedCornerShape(MeloSpace.artRadius))
                    .selectable(selected == index, role = Role.Tab, onClick = { onSelect(index) }).padding(vertical = MeloSpace.grid(3)),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(1))) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icons[index], null, Modifier.size(MeloSpace.grid(5)), tint = if (selected == index) MeloColors.accent else MeloColors.muted)
                        if (index == 2 && downloads > 0) Text(downloads.toString(), Modifier.padding(start = MeloSpace.grid(1)), style = MaterialTheme.typography.labelSmall, color = MeloColors.accent)
                    }
                    Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected == index) MeloColors.text else MeloColors.muted)
                }
            }
        }
    }
}

@Immutable
data class TrackAvailability(val online: Boolean = true, val downloaded: Set<String> = emptySet()) {
    fun ready(track: Track) = online || track.local || SongIdentity.videoKey(track.id) in downloaded
}
val LocalTrackAvailability = staticCompositionLocalOf { TrackAvailability() }

/** AMOLED uses colour as light at an edge, keeping the main surface truly black. */
@Composable
internal fun Modifier.pastelSurface(tone: Color): Modifier = if (!MeloColors.amoled) background(tone) else
    background(Brush.radialGradient(listOf(tone.copy(alpha = .55f), MeloColors.background)))
        .border(MeloSpace.hairline, MeloColors.line, RoundedCornerShape(MeloSpace.artRadius))
