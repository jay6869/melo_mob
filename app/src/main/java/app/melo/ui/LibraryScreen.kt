package app.melo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import app.melo.data.*

@Composable
internal fun LibraryScreen(library: LibraryState, liked: Set<String>, current: String?, section: Int, onSection: (Int) -> Unit,
    selected: Long?, onSelect: (Long?) -> Unit, onPlay: (Track, List<Track>) -> Unit, onLike: (Track) -> Unit,
    onPlaylist: (Track) -> Unit, onNext: (Track) -> Unit, onQueue: (Track) -> Unit, onCreate: () -> Unit, onDelete: (Long) -> Unit,
    onRemove: (Long, Track) -> Unit, onImport: () -> Unit, onSearch: () -> Unit, onDownloads: () -> Unit, onInsights: () -> Unit,
    onSettings: () -> Unit = {}, downloads: List<DownloadEntry> = emptyList(), week: ListeningInsights = ListeningInsights()) {
    var grid by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf("Added") }
    var sortOpen by remember { mutableStateOf(false) }
    val tracks = remember(library, section, selected, sort) {
        val raw = selected?.let { id -> library.playlists.firstOrNull { it.id == id }?.tracks } ?: when (section) {
            2 -> library.local; 3 -> library.history; else -> library.liked
        }
        when (sort) { "Title" -> raw.sortedBy { SearchRanking.normalize(it.title) }; "Artist" -> raw.sortedBy { SearchRanking.normalize(it.artist) }; "Duration" -> raw.sortedBy(Track::durationSeconds); else -> raw }
    }
    val savedCount = remember(library.liked, library.local, library.playlists) { (library.liked + library.local + library.playlists.flatMap { it.tracks }).distinctBy(Track::id).size }
    val offline = downloads.count { it.status == DownloadStatus.COMPLETE }
    LazyVerticalGrid(columns = if (grid || section == 1) GridCells.Adaptive(MeloSpace.grid(38)) else GridCells.Fixed(1),
        modifier = Modifier.fillMaxSize().testTag("screen-library"), contentPadding = PaddingValues(start = Gutter, end = Gutter, bottom = MeloSpace.grid(8)),
        horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(3)), verticalAlignment = Alignment.CenterVertically) {
                    Text("Library", Modifier.weight(1f), style = MaterialTheme.typography.displaySmall)
                    IconButton(onClick = onImport) { Icon(Icons.Rounded.FileOpen, "Import music") }
                    IconButton(onClick = onCreate) { Icon(Icons.Rounded.Add, "Create playlist") }
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                }
                LinerNote("${songCount(savedCount)} / ${counted(library.playlists.size, "playlist")} / $offline offline", Modifier.padding(vertical = MeloSpace.grid(3)))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val sectionRow = androidx.compose.foundation.lazy.rememberLazyListState()
                    androidx.compose.foundation.lazy.LazyRow(Modifier.weight(1f).fadingEdges(sectionRow), sectionRow, horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                        items(5) { index ->
                            val labels = listOf("Liked", "Playlists", "Downloaded", "On device", "Recent")
                            val active = when (index) { 0 -> section == 0; 1 -> section == 1; 3 -> section == 2; 4 -> section == 3; else -> false }
                            Choice(labels[index], active) { when (index) { 2 -> onDownloads(); 3 -> onSection(2); 4 -> onSection(3); else -> onSection(index) } }
                        }
                    }
                    IconButton(onClick = { sortOpen = true }) { Icon(Icons.Rounded.Sort, "Sort library") }
                    IconButton(onClick = { grid = !grid }) { Icon(if (grid) Icons.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "Show list" else "Show grid") }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(4)).clip(RoundedCornerShape(MeloSpace.artRadius)).pastelSurface(MeloColors.lilac)
                    .clickable(onClick = onInsights).padding(MeloSpace.grid(4)), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        LinerNote("Insights", color = MeloColors.text)
                        Text(if (week.listenedMs > 0) "Your week: ${listeningTime(week.listenedMs)}" else "A private little history.", style = MaterialTheme.typography.headlineSmall)
                    }
                    Icon(Icons.Rounded.NorthEast, "Open insights")
                }
                if (section == 0 && tracks.isNotEmpty()) LinerCover("Loved,\nkept close.", counted(tracks.size, "favourite"), MeloColors.rose, Modifier.fillMaxWidth().height(MeloSpace.grid(35)))
                if (tracks.isNotEmpty() && section != 1) Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(2)), verticalAlignment = Alignment.CenterVertically) {
                    LinerNote("${songCount(tracks.size)} / ${sort.lowercase()}", Modifier.weight(1f))
                    InkButton("Play", Icons.Rounded.PlayArrow, { onPlay(tracks.first(), tracks) })
                }
            }
        }
        if (section == 1) {
            if (library.playlists.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(Icons.Rounded.Album, "No playlists", "Make a side A. Keep a little collection for a time or a place.", "New playlist", onCreate)
            }
            items(library.playlists, key = { "playlist:${it.id}" }) { playlist ->
                Column(Modifier.clip(RoundedCornerShape(MeloSpace.artRadius)).clickable { onSelect(playlist.id) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).linerShared("playlist:${playlist.id}")) { Mosaic(playlist) }
                    Text(playlist.name, Modifier.padding(top = MeloSpace.grid(2)), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    LinerNote(songCount(playlist.tracks.size))
                }
            }
        } else {
            if (tracks.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(if (section == 2) Icons.Rounded.AudioFile else Icons.Rounded.FavoriteBorder,
                    when (section) { 2 -> "No files on this device"; 3 -> "Nothing played yet"; else -> "No liked songs" },
                    when (section) { 2 -> "Bring your own music. It stays ready without a connection."; 3 -> "Your next listen begins the story."; else -> "The ones worth keeping. Tap a song's heart to start." },
                    if (section == 2) "Choose files" else "Find a song", if (section == 2) onImport else onSearch)
            }
            items(tracks, key = Track::id) { track ->
                if (grid) Column(Modifier.clip(RoundedCornerShape(MeloSpace.artRadius)).clickable { onPlay(track, tracks) }) {
                    Artwork(track, Modifier.fillMaxWidth().aspectRatio(1f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(track.title, Modifier.weight(1f).padding(top = MeloSpace.grid(2)), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TrackOverflow(track, { onNext(track) }, { onQueue(track) }, { onPlaylist(track) })
                    }
                    Text(track.artist, color = MeloColors.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    IconButton(onClick = { onLike(track) }) { LikeIcon(track.id in liked, "Like ${track.title}", MeloColors.accent, MeloSpace.grid(5)) }
                } else TrackRow(track, track.id in liked, current == track.id, { onPlay(track, tracks) }, { onLike(track) }, { onNext(track) }, { onQueue(track) }, { onPlaylist(track) },
                    onRemove = selected?.let { id -> { onRemove(id, track) } })
            }
        }
    }
    if (sortOpen) MeloActionSheet("Sort your library", { sortOpen = false }) {
        listOf("Added", "Title", "Artist", "Duration").forEach { label -> DialogOption(label) { sort = label; sortOpen = false } }
    }
}
