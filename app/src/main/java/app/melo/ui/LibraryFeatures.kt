@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.melo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melo.data.*
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
private fun FeatureHeading(title: String, onBack: () -> Unit) {
    Column(Modifier.padding(top = MeloSpace.grid(1), bottom = MeloSpace.grid(3))) {
        IconButton(onClick = onBack, modifier = Modifier.offset(x = MeloSpace.grid(-3))) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        PageTitle(title)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ArtistScreen(state: ArtistState, library: LibraryState, downloads: List<DownloadEntry>, current: String?,
    onBack: () -> Unit, onPlay: (Track, List<Track>) -> Unit, onLike: (Track) -> Unit,
    onNext: (Track) -> Unit, onQueue: (Track) -> Unit, onPlaylist: (Track) -> Unit,
    onMore: (Boolean) -> Unit, onRetry: () -> Unit) {
    var tab by rememberSaveable(state.profile.artist.id) { mutableIntStateOf(0) }
    var biography by remember { mutableStateOf(false) }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val collapsed by remember { derivedStateOf { scroll.firstVisibleItemIndex > 0 } }
    val name = state.profile.artist.title
    val favourites = remember(library.liked, name) { library.liked.filter { ArtistIdentity.matches(it, name) } }
    val history = remember(library.history, name) { library.history.filter { ArtistIdentity.matches(it, name) } }
    val songs = remember(state.songs, favourites, history, library.local, downloads, name) {
        (state.songs + favourites + history + library.local + downloads.filter { it.status == DownloadStatus.COMPLETE }.map { it.track })
            .filter { ArtistIdentity.matches(it, name) }.distinctBy(Track::id)
    }
    val tracks = when (tab) { 1 -> state.albums; 2 -> favourites; 3 -> history; else -> songs }
    val liked = remember(library.liked) { library.liked.map(Track::id).toSet() }
    val shared = "artist:${SearchRanking.normalize(name)}"
    val hasPortrait = state.profile.artist.artwork.isNotBlank() && !state.profile.artist.id.startsWith("artist:")
    LazyColumn(state = scroll, modifier = Modifier.fillMaxSize().testTag("screen-artist"), contentPadding = PaddingValues(bottom = MeloSpace.grid(8))) {
        item {
            if (hasPortrait) Box(Modifier.fillMaxWidth().height(MeloSpace.grid(70))) {
                Artwork(state.profile.artist, Modifier.fillMaxSize(), corner = 0, shared = false)
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(Gutter).background(MeloColors.background, androidx.compose.foundation.shape.CircleShape)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                }
            }
            Column(Modifier.fillMaxWidth().then(if (hasPortrait) Modifier else Modifier.pastelSurface(MeloColors.sage)).padding(Gutter)) {
                if (!hasPortrait) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                LinerNote("Artist / ${songCount(history.size)} in your history", color = if (hasPortrait) MeloColors.muted else MeloColors.text)
                HeroTitle(name, if (!collapsed) Modifier.linerShared(shared) else Modifier)
                Row(Modifier.padding(top = MeloSpace.grid(4)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
                    if (songs.isNotEmpty()) {
                        InkButton("Play", Icons.Rounded.PlayArrow, { onPlay(songs.first(), songs) })
                        InkButton("Shuffle", Icons.Rounded.Shuffle, { val shuffled = songs.shuffled(); onPlay(shuffled.first(), shuffled) })
                    }
                }
                if (state.profile.description.isNotBlank()) Text(state.profile.description, Modifier.clickable { biography = !biography }.padding(top = MeloSpace.grid(4)),
                    maxLines = if (biography) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, color = if (hasPortrait) MeloColors.muted else MeloColors.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(MeloColors.background).padding(horizontal = Gutter)) {
                if (collapsed) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Text(name, Modifier.weight(1f).linerShared(shared), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextTabs(listOf("Songs", "Albums", "Favourites", "History"), tab, { tab = it })
            }
        }
        if (state.loading && tracks.isEmpty()) item { SkeletonRows(modifier = Modifier.padding(Gutter)) }
        state.error?.let { error -> item { Box(Modifier.padding(Gutter)) { ErrorCard(error, onRetry) } } }
        if (!state.loading && tracks.isEmpty()) item { Box(Modifier.padding(horizontal = Gutter)) {
            EmptyState(if (tab == 1) Icons.Rounded.Album else Icons.Rounded.MusicNote,
                when (tab) { 1 -> "No albums available"; 2 -> "No favourites yet"; 3 -> "No listening history yet"; else -> "No songs available" },
                when (tab) { 2 -> "Like this artist's songs to keep them here."; 3 -> "Their songs will join your history when you listen."; else -> "This artist's catalogue is limited here." }, "Retry", onRetry)
        } }
        if (tab == 0 && tracks.isNotEmpty()) item { Box(Modifier.padding(horizontal = Gutter)) { SectionTitle("Top songs") } }
        items(tracks, key = Track::id) { track -> Box(Modifier.padding(horizontal = Gutter)) {
            TrackRow(track, track.id in liked, track.id == current, { onPlay(track, tracks) }, { onLike(track) }, { onNext(track) }, { onQueue(track) }, { onPlaylist(track) })
        } }
        if (tab == 0 && favourites.isNotEmpty()) item { Column(Modifier.padding(horizontal = Gutter)) {
            SectionTitle("Your favourites", "${favourites.size} kept close")
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
                items(favourites.take(8), key = Track::id) { track -> Column(Modifier.width(MeloSpace.grid(32)).clickable { onPlay(track, favourites) }) {
                    Artwork(track, Modifier.fillMaxWidth().aspectRatio(1f)); Text(track.title, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                } }
            }
        } }
        if (tab == 0 && state.albums.isNotEmpty()) item { Column(Modifier.padding(horizontal = Gutter)) {
            SectionTitle("Albums")
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(4))) {
                items(state.albums, key = Track::id) { album -> Column(Modifier.width(MeloSpace.grid(42)).clickable { onPlay(album, listOf(album)) }) {
                    Artwork(album, Modifier.fillMaxWidth().aspectRatio(1f)); Text(album.title, Modifier.padding(top = MeloSpace.grid(2)), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                } }
            }
        } }
        val more = if (tab == 1) state.albumsCursor != null else tab == 0 && state.songsCursor != null
        if (more && !state.loading) item { TextButton(onClick = { onMore(tab == 1) }, enabled = !state.loadingMore, modifier = Modifier.padding(horizontal = Gutter)) { Text(if (state.loadingMore) "Loading more" else "Load more") } }
    }
}

@Composable
fun InsightsScreen(state: ListeningInsights, onBack: () -> Unit, onPeriod: (InsightPeriod) -> Unit,
    onMove: (Int) -> Unit, onPlay: (Track, List<Track>) -> Unit, onArtist: (Track) -> Unit) {
    val dateFormat = remember { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    val end = state.period.next(state.start).minusDays(1)
    val range = "${state.start.format(dateFormat)} — ${end.format(dateFormat)}"
    var swipe by remember { mutableFloatStateOf(0f) }
    LazyColumn(Modifier.fillMaxSize().testTag("screen-insights").padding(horizontal = Gutter), contentPadding = PaddingValues(bottom = MeloSpace.grid(8))) {
        item {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            LinerNote("Melo / Listening issue / ${state.start.year}")
            Text("Your ${state.period.label.lowercase()}, in sound.", Modifier.padding(top = MeloSpace.grid(3)), style = MaterialTheme.typography.headlineLarge)
            TextTabs(InsightPeriod.entries.map { it.label }, state.period.ordinal, { onPeriod(InsightPeriod.entries[it]) })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onMove(-1) }) { Icon(Icons.Rounded.ChevronLeft, "Previous period") }
                LinerNote(range, Modifier.weight(1f))
                IconButton(onClick = { onMove(1) }, enabled = state.start < state.period.start(LocalDate.now())) { Icon(Icons.Rounded.ChevronRight, "Next period") }
            }
            Column(Modifier.fillMaxWidth().pastelSurface(MeloColors.butter).padding(Gutter).pointerInput(state.start) {
                detectHorizontalDragGestures(onDragStart = { swipe = 0f }, onDragEnd = { if (kotlin.math.abs(swipe) > size.width * .2f) onMove(if (swipe > 0) -1 else 1) }) { change, amount -> change.consume(); swipe += amount }
            }) {
                HeroTitle(listeningTime(state.listenedMs))
                LinerNote("Time listening", color = MeloColors.text)
                Row(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(4)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(8))) {
                    InsightFigure(state.plays.toString(), "Plays"); InsightFigure(state.activeDays.toString(), "Active days")
                }
            }
            val ink = MeloColors.accent; val trackColor = MeloColors.line
            val description = state.days.entries.joinToString { "${it.key}: ${it.value / 60_000} minutes" }
            Canvas(Modifier.fillMaxWidth().height(MeloSpace.grid(24)).padding(top = MeloSpace.grid(4)).semantics { contentDescription = "Daily listening. $description" }) {
                val values = state.days.values.toList(); val maximum = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                if (values.isNotEmpty()) {
                    val step = size.width / values.size
                    values.forEachIndexed { index, value ->
                        val height = if (value == 0L) MeloSpace.hairline.toPx() else (size.height * value.toDouble() / maximum).toFloat().coerceAtLeast(MeloSpace.grid(1).toPx())
                        drawRoundRect(if (value > 0) ink else trackColor, Offset(index * step + MeloSpace.grid(1).toPx(), size.height - height),
                            Size((step - MeloSpace.grid(2).toPx()).coerceAtLeast(1f), height), CornerRadius(MeloSpace.grid(1).toPx()))
                    }
                }
            }
            LinerNote("Stored only on this device", Modifier.padding(vertical = MeloSpace.grid(4)))
        }
        state.artists.firstOrNull()?.let { artist -> item {
            val poster = Track("artist:${artist.name}", artist.name, artist.name, artist.artwork, kind = ItemKind.ARTIST)
            Row(Modifier.fillMaxWidth().pastelSurface(MeloColors.rose).clickable { onArtist(poster) }.padding(Gutter), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { LinerNote("Your top artist", color = MeloColors.text); Text(artist.name, style = MaterialTheme.typography.headlineLarge); Text(listeningTime(artist.listenedMs)) }
                Artwork(poster, Modifier.size(MeloSpace.grid(24)), shared = false)
            }
        } }
        if (state.tracks.isEmpty()) item { EmptyState(Icons.Rounded.GraphicEq, "Your listening starts here", "Actual listening time builds this issue. Earlier totals aren't assigned invented dates.", "Back to music", onBack) }
        else {
            item { SectionTitle("Top songs") }
            items(state.tracks, key = { it.track.id }) { insight -> InsightRow(insight.track.title, "${listeningTime(insight.listenedMs)} / ${insight.plays} plays", insight.track) { onPlay(insight.track, state.tracks.map { it.track }) } }
            item { SectionTitle("Top artists") }
            items(state.artists, key = { it.name }) { insight ->
                val artist = Track("artist:${insight.name}", insight.name, insight.name, insight.artwork, kind = ItemKind.ARTIST)
                InsightRow(insight.name, listeningTime(insight.listenedMs), artist) { onArtist(artist) }
            }
        }
    }
}

@Composable
private fun InsightFigure(value: String, label: String) { Column {
    Text(value, style = MaterialTheme.typography.headlineMedium.merge(Figures))
    Text(label, color = MeloColors.muted, style = MaterialTheme.typography.bodyMedium)
} }

@Composable
private fun InsightRow(title: String, subtitle: String, track: Track, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(MeloSpace.artRadius)).clickable(onClick = onClick).padding(vertical = MeloSpace.grid(2)), verticalAlignment = Alignment.CenterVertically) {
        Artwork(track, Modifier.size(MeloSpace.grid(12)), round = track.kind == ItemKind.ARTIST)
        Column(Modifier.weight(1f).padding(start = MeloSpace.grid(3.5f))) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted)
        }
    }
}

fun listeningTime(ms: Long): String {
    val minutes = ms.coerceAtLeast(0) / 60_000
    return when { minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"; ms in 1..59_999 -> "<1 min"; else -> "$minutes min" }
}

@Composable
fun DownloadsScreen(entries: List<DownloadEntry>, liked: Set<String>, current: String?, onBack: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit, onLike: (Track) -> Unit, onNext: (Track) -> Unit, onQueue: (Track) -> Unit,
    onPlaylist: (Track) -> Unit, onRetry: (Track) -> Unit, onRemove: (DownloadEntry) -> Unit, onExport: (DownloadEntry) -> Unit) {
    val ready = remember(entries) { entries.filter { it.status == DownloadStatus.COMPLETE }.map { it.track } }
    LazyColumn(Modifier.fillMaxSize().testTag("screen-downloads").padding(horizontal = Gutter), contentPadding = PaddingValues(bottom = MeloSpace.grid(8))) {
        item {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            LinerNote("Your offline collection")
            Text("Downloads", style = MaterialTheme.typography.displaySmall)
            if (ready.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(5)), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { HeroTitle(ready.size.toString()); LinerNote("Songs kept close") }
                InkButton("Play", Icons.Rounded.PlayArrow, { onPlay(ready.first(), ready) })
            }
        }
        if (entries.isEmpty()) item { EmptyState(Icons.Rounded.Download, "Take your music with you", "Choose Download from a song's options. Saved songs are ready when your connection isn't.") }
        items(entries, key = { it.token }) { entry ->
            if (entry.status == DownloadStatus.COMPLETE) {
                TrackRow(entry.track, entry.track.id in liked, entry.track.id == current, { onPlay(entry.track, ready) }, { onLike(entry.track) },
                    { onNext(entry.track) }, { onQueue(entry.track) }, { onPlaylist(entry.track) })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onExport(entry) }) { Text("Save a copy") }
                    TextButton(onClick = { onRemove(entry) }) { Text("Remove") }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(4)), verticalAlignment = Alignment.CenterVertically) {
                    DownloadRing(entry)
                    Column(Modifier.weight(1f).padding(horizontal = MeloSpace.grid(4))) {
                        Text(entry.track.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(entry.message.ifBlank { when {
                            entry.status == DownloadStatus.PAUSED -> "Waiting for Android to resume"
                            entry.total > 0 -> "${(entry.bytes * 100 / entry.total).coerceIn(0, 100)}% downloaded"
                            entry.status == DownloadStatus.DOWNLOADING -> "Downloading"
                            else -> "Preparing your song"
                        } }, style = MaterialTheme.typography.bodySmall, color = MeloColors.muted)
                    }
                    if (entry.status == DownloadStatus.FAILED) IconButton(onClick = { onRetry(entry.track) }) { Icon(Icons.Rounded.Refresh, "Retry download of ${entry.track.title}") }
                    IconButton(onClick = { onRemove(entry) }) { Icon(Icons.Rounded.Close, "Cancel or remove download of ${entry.track.title}") }
                }
            }
        }
    }
}

@Composable
private fun DownloadRing(entry: DownloadEntry) {
    val ink = MeloColors.accent; val line = MeloColors.line
    val fraction = if (entry.total > 0) (entry.bytes.toFloat() / entry.total).coerceIn(0f, 1f) else 0f
    Box(Modifier.size(MeloSpace.grid(15)).semantics { contentDescription = if (entry.total > 0) "${(fraction * 100).toInt()} percent downloaded" else "Preparing download" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(MeloSpace.grid(1))) {
            drawCircle(line, style = Stroke(MeloSpace.grid(1).toPx()))
            if (entry.total > 0) drawArc(ink, -90f, fraction * 360f, false, style = Stroke(MeloSpace.grid(1).toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        Icon(if (entry.status == DownloadStatus.PAUSED) Icons.Rounded.HourglassEmpty else Icons.Rounded.South, null, tint = ink)
    }
}

@Composable
fun SessionModePicker(selected: SessionMode, onSelect: (SessionMode) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(4)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
        Text("This listening session", style = MaterialTheme.typography.titleSmall)
        SessionChips(selected, onSelect)
        Text(selected.description, color = MeloColors.muted, style = MaterialTheme.typography.bodyMedium)
    }
}
