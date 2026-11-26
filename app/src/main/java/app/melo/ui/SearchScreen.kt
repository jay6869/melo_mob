@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.melo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.melo.data.*

@Composable
internal fun SearchScreen(state: SearchState, recent: List<String>, liked: Set<String>, current: String?, onQuery: (String) -> Unit,
    onSubmit: () -> Unit, onFilter: (SearchFilter) -> Unit, onBrowse: (String) -> Unit, onMore: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit, onLike: (Track) -> Unit, onPlaylist: (Track) -> Unit, onNext: (Track) -> Unit, onQueue: (Track) -> Unit,
    onOptions: (SearchOptions) -> Unit, onRemoveRecent: (String) -> Unit = {}) {
    var filters by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(true) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; focus.requestFocus() }
    val pool = if (all) (state.items + state.categoryItems).distinctBy(Track::id) else state.items
    val base = pool.filter { it.kind != ItemKind.SONG || state.options.apply(listOf(it)).isNotEmpty() }
    val songs = base.filter { it.kind == ItemKind.SONG }
    val derivedArtists = if (all) songs.map { song -> val name = ArtistIdentity.name(song); Track("artist:${SearchRanking.normalize(name)}", name, "Artist", kind = ItemKind.ARTIST) }.distinctBy(Track::id).take(4) else emptyList()
    val results = (base + derivedArtists).distinctBy(Track::id)
    LazyColumn(Modifier.fillMaxSize().testTag("screen-search").padding(horizontal = Gutter), contentPadding = PaddingValues(bottom = MeloSpace.grid(8))) {
        item {
            LinerNote("Find your next favourite", Modifier.padding(top = MeloSpace.grid(6), bottom = MeloSpace.grid(3)))
            Row(Modifier.fillMaxWidth().linerShared("search-field", true).clip(RoundedCornerShape(MeloSpace.artRadius)).pastelSurface(MeloColors.sage)
                .heightIn(min = MeloSpace.grid(20)).padding(horizontal = MeloSpace.grid(4)), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(MeloSpace.grid(6)))
                BasicTextField(state.query, onQuery, Modifier.weight(1f).padding(horizontal = MeloSpace.grid(3)).focusRequester(focus).semantics { contentDescription = "Search music" },
                    singleLine = true, textStyle = MaterialTheme.typography.titleLarge.copy(color = MeloColors.text), cursorBrush = SolidColor(MeloColors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSubmit() }),
                    decorationBox = { field -> Box { if (state.query.isBlank()) Text("What are you after?", style = MaterialTheme.typography.headlineMedium); field() } })
                if (state.query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, "Clear search") }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(3)), verticalAlignment = Alignment.CenterVertically) {
                val filterRow = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyRow(Modifier.weight(1f).fadingEdges(filterRow), filterRow, horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                    item { Choice("All", all) { all = true } }
                    items(SearchFilter.entries) { filter -> Choice(filter.label, !all && filter == state.filter) { all = false; onFilter(filter) } }
                }
                IconButton(onClick = { filters = true }) { Icon(Icons.Rounded.Tune, "Search filters", tint = if (state.options != SearchOptions()) MeloColors.accent else MeloColors.text) }
            }
            if (state.options != SearchOptions()) FlowRow(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                if (state.options.version != SongVersion.ANY) Choice(state.options.version.label, true) { onOptions(state.options.copy(version = SongVersion.ANY)) }
                if (state.options.duration != SongDuration.ANY) Choice(state.options.duration.label, true) { onOptions(state.options.copy(duration = SongDuration.ANY)) }
            }
        }
        if (state.query.length < 2) {
            if (recent.isNotEmpty()) item {
                SectionTitle("Recent")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                    recent.forEach { query -> Row(Modifier.clip(CircleShape).border(MeloSpace.hairline, MeloColors.line, CircleShape), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onQuery(query) }) { Text(query) }
                        IconButton(onClick = { onRemoveRecent(query) }) { Icon(Icons.Rounded.Close, "Remove recent search $query", Modifier.size(MeloSpace.grid(4))) }
                    } }
                }
            }
            item { SectionTitle("Follow a feeling") }
            items(listOf("After hours" to "late night jazz", "Dream pop" to "dream pop", "Sinhala favourites" to "Sinhala songs", "Tamil indie" to "Tamil indie", "A quiet focus" to "instrumental focus music", "Soul & warmth" to "soul music").chunked(2)) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(2)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
                    row.forEachIndexed { index, (title, query) ->
                        Box(Modifier.weight(1f).height(MeloSpace.grid(36)).clickable { onBrowse(query) }) {
                            LinerCover(title, "Browse", if ((query.hashCode() and 1) == 0) MeloColors.lilac else MeloColors.peach, Modifier.fillMaxSize())
                        }
                    }
                }
            }
        } else {
            if (state.saved) item { LinerNote(if (state.loading) "Saved results / refreshing" else "Saved results", Modifier.padding(vertical = MeloSpace.grid(2))) }
            if (state.completions.isNotEmpty()) item { LazyRow(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) { items(state.completions) { suggestion -> Choice(suggestion, false) { onQuery(suggestion) } } } }
            if (MusicRepository.isTrackUrl(state.query)) item { LinerNote("Play this link", Modifier.padding(vertical = MeloSpace.grid(3))) }
            if (state.loading && results.isEmpty()) item { SkeletonRows(count = 4) }
            state.error?.let { error -> item { ErrorCard(error, onSubmit) } }
            if (state.suggestion.isNotBlank() && !state.suggestion.equals(state.query, true)) item { TextButton(onClick = { onQuery(state.suggestion) }) { Text("Try ${state.suggestion}") } }
            val top = results.firstOrNull()
            if (top != null) item {
                SectionTitle("Top result")
                if (top.kind == ItemKind.SONG) HeroPlayCard(top, if (top.durationSeconds > 0) "${formatTime(top.durationSeconds)} / Song" else "Song", MeloColors.butter) { keyboard?.hide(); onPlay(top, songs) }
                else TrackRow(top, top.id in liked, top.id == current, { onPlay(top, listOf(top)) }, { onLike(top) }, { onNext(top) }, { onQueue(top) }, { onPlaylist(top) })
            }
            listOf(ItemKind.SONG to "Songs", ItemKind.ALBUM to "Albums", ItemKind.ARTIST to "Artists", ItemKind.PLAYLIST to "Playlists").forEach { (kind, label) ->
                val group = results.filter { it.kind == kind && it.id != top?.id }
                if (group.isNotEmpty()) {
                    item { SectionTitle(label) }
                    items(group, key = { "$kind:${it.id}" }) { track -> TrackRow(track, track.id in liked, track.id == current, { keyboard?.hide(); onPlay(track, songs) },
                        { onLike(track) }, { onNext(track) }, { onQueue(track) }, { onPlaylist(track) }) }
                }
            }
            if (!state.loading && state.error == null && results.isEmpty()) item { EmptyState(Icons.Rounded.SearchOff, "No results", "Try fewer words, another spelling or another version.", "Try again", onSubmit) }
            if (state.cursor != null) item { TextButton(onClick = onMore, enabled = !state.loadingMore) { Text(if (state.loadingMore) "Loading more" else "More results") } }
        }
    }
    if (filters) MeloActionSheet("Find the right recording", { filters = false }) {
        Column(Modifier.fillMaxWidth().testTag("search-filter-panel"), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
            LinerNote("Version")
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                SongVersion.entries.forEach { version -> Choice(version.label, state.options.version == version) { onOptions(state.options.copy(version = version)) } }
            }
            LinerNote("Length")
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
                SongDuration.entries.forEach { duration -> Choice(duration.label, state.options.duration == duration) { onOptions(state.options.copy(duration = duration)) } }
            }
            InkButton("Apply filters", Icons.Rounded.Check, { filters = false })
        }
    }
}
