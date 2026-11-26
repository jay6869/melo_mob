@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.melo.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import app.melo.BuildConfig
import app.melo.data.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun DialogOption(text: String, color: Color = MeloColors.text, onClick: () -> Unit) {
    Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(MeloSpace.artRadius)).clickable(onClick = onClick).padding(vertical = MeloSpace.grid(3.5f), horizontal = MeloSpace.grid(1)),
        color = color, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun ListenScreen(library: LibraryState, recommendations: List<Track>, liked: Set<String>, current: String?,
    onSearch: () -> Unit, onSettings: () -> Unit, onPlay: (Track, List<Track>) -> Unit,
    onLike: (Track) -> Unit, onPlaylist: (Track) -> Unit, onNext: (Track) -> Unit, onQueue: (Track) -> Unit, onLessLike: (Track) -> Unit,
    onOpenLibrary: (section: Int, playlist: Long?) -> Unit, onCreate: () -> Unit,
    discovery: PersonalDiscoveryState, online: Boolean, onOpenMix: (DiscoveryKind) -> Unit, onRefreshMixes: () -> Unit,
    onMood: (String) -> Unit = {}, onInsights: () -> Unit = {}, week: ListeningInsights = ListeningInsights(), moodStart: MoodStartState = MoodStartState()) {
    val moment = ListeningMoment.at(LocalTime.now().hour)
    val mix = discovery.mixes.firstOrNull { it.kind == DiscoveryKind.MOMENT && it.tracks.isNotEmpty() }
        ?: discovery.mixes.firstOrNull { it.kind == DiscoveryKind.DAILY && it.tracks.isNotEmpty() }
    val available = LocalTrackAvailability.current
    val best = mix?.tracks?.firstOrNull(available::ready) ?: library.history.firstOrNull(available::ready) ?: library.liked.firstOrNull(available::ready)
    val firstRun = library.history.isEmpty() && library.liked.isEmpty()
    LazyColumn(Modifier.fillMaxSize().testTag("screen-listen"), contentPadding = PaddingValues(start = Gutter, end = Gutter, top = MeloSpace.grid(1), bottom = MeloSpace.grid(8))) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("melo", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontStyle = FontStyle.Italic)
                IconButton(onClick = onSearch, modifier = Modifier.linerShared("search-field", true)) { Icon(Icons.Rounded.Search, "Search music") }
                IconButton(onClick = onSettings) { Icon(Icons.Rounded.Tune, "Settings") }
            }
            LinerNote(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())), Modifier.padding(top = MeloSpace.grid(4)))
            HeroTitle(moment.label)
            Text(when (moment) { ListeningMoment.MORNING -> "a fresh side."; ListeningMoment.AFTERNOON -> "find your rhythm."; ListeningMoment.EVENING -> "slow and warm."; ListeningMoment.NIGHT -> "a little closer." },
                style = MaterialTheme.typography.headlineMedium, fontStyle = FontStyle.Italic, color = MeloColors.accent)
        }
        if (best != null) item { HeroPlayCard(best, mix?.subtitle ?: "A familiar place to begin", MeloColors.mix(DiscoveryKind.MOMENT, moment), Modifier.padding(top = MeloSpace.grid(6))) {
            onPlay(best, mix?.tracks ?: listOf(best))
        } }
        if (firstRun || moodStart.picked.size in 1..2) item { FirstListenPicker(onMood, onSearch, moodStart) }
        if (discovery.mixes.any { it.tracks.isNotEmpty() } || !firstRun) item { PersonalMixShelf(discovery, online, onOpenMix, onRefreshMixes) }
        if (library.history.isNotEmpty()) {
            item { SectionTitle("Jump back in") }
            items(library.history.take(4).chunked(2)) { pair ->
                Row(Modifier.fillMaxWidth().padding(vertical = MeloSpace.grid(2)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
                    pair.forEach { track ->
                        Row(Modifier.weight(1f).heightIn(min = MeloSpace.grid(20)).clip(RoundedCornerShape(MeloSpace.artRadius)).background(MeloColors.card)
                            .clickable { onPlay(track, library.history) }.padding(MeloSpace.grid(2)), verticalAlignment = Alignment.CenterVertically) {
                            Artwork(track, Modifier.size(MeloSpace.grid(12)))
                            Text(track.title, Modifier.weight(1f).padding(start = MeloSpace.grid(2)), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (week.listenedMs > 0) item {
            Row(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(6)).clip(RoundedCornerShape(MeloSpace.artRadius)).pastelSurface(MeloColors.lilac)
                .clickable(onClick = onInsights).padding(Gutter), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { LinerNote("Your week", color = MeloColors.text); Text(listeningTime(week.listenedMs), style = MaterialTheme.typography.displaySmall) }
                Icon(Icons.Rounded.NorthEast, "Open listening insights")
            }
        }
        if (!firstRun) {
            item { SectionTitle("Your library", action = "See all") { onOpenLibrary(1, null) } }
            item { LibraryShelf(library, onOpenLibrary, onPlay, onCreate) }
        }
        if (recommendations.isNotEmpty()) {
            item { SectionTitle("A little further", "From your likes, listens and skips") }
            items(recommendations.take(8), key = Track::id) { track -> TrackRow(track, track.id in liked, current == track.id,
                { onPlay(track, recommendations) }, { onLike(track) }, { onNext(track) }, { onQueue(track) }, { onPlaylist(track) }, onLessLike = { onLessLike(track) }) }
        }
    }
}

@Composable
internal fun HeroPlayCard(track: Track, basis: String, tone: Color, modifier: Modifier = Modifier, onPlay: () -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(MeloSpace.artRadius)).background(tone).clickable(onClick = onPlay).padding(Gutter), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = MeloSpace.grid(3))) {
            LinerNote(basis, color = MeloColors.text)
            Text(track.title, Modifier.padding(top = MeloSpace.grid(3)), style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(track.artist, Modifier.padding(top = MeloSpace.grid(2)), style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Rounded.PlayArrow, "Play ${track.title}", Modifier.padding(top = MeloSpace.grid(4)).size(MeloSpace.grid(8)))
        }
        Artwork(track, Modifier.width(MeloSpace.grid(24)).aspectRatio(.82f))
    }
}

@Composable
internal fun FirstListenPicker(onMood: (String) -> Unit, onSearch: () -> Unit, state: MoodStartState = MoodStartState()) {
    var artists by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(6))) {
        Text("Start somewhere good.", style = MaterialTheme.typography.headlineLarge)
        Text("Pick up to three. The first tap starts the music.", Modifier.padding(top = MeloSpace.grid(2)), color = MeloColors.muted, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.padding(vertical = MeloSpace.grid(3)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
            Choice("Moods", !artists) { artists = false }; Choice("Artists", artists) { artists = true }
        }
        val choices = if (artists) listOf("A. R. Rahman", "Sade", "Nujabes", "Radiohead", "Yohani", "Billie Eilish")
            else listOf("Slow & warm", "A little energy", "After hours", "Deep focus", "Indie favourites", "Sinhala favourites")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(2)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2))) {
            choices.forEachIndexed { index, choice ->
                val query = if (artists) choice else when (choice) {
                    "Slow & warm" -> "mellow soul music"; "A little energy" -> "upbeat pop music"; "After hours" -> "late night jazz music"
                    "Deep focus" -> "instrumental focus music"; "Indie favourites" -> "indie music"; else -> "Sinhala songs"
                }
                val chosen = query in state.picked
                val tone = listOf(MeloColors.butter, MeloColors.peach, MeloColors.rose, MeloColors.lilac, MeloColors.sage)[index % 5]
                Box(Modifier.heightIn(min = MeloSpace.touch).clip(CircleShape).background(if (chosen) MeloColors.text else tone)
                    .selectable(chosen, enabled = state.loadingQuery.isEmpty() && (chosen || state.picked.size < 3), role = Role.Checkbox, onClick = { if (!chosen) onMood(query) })
                    .padding(horizontal = MeloSpace.grid(4), vertical = MeloSpace.grid(3))) {
                    Text(choice, color = if (chosen) MeloColors.background else ArtworkColor.readable(tone), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (state.loadingQuery.isNotEmpty()) LinerNote("Finding your starting point", Modifier.padding(top = MeloSpace.grid(3)))
        state.error?.let { ErrorCard(it) { onMood(state.errorQuery) } }
        TextButton(onClick = onSearch) { Text("Find your own starting point") }
        LinerNote("Your taste stays on this phone", Modifier.padding(top = MeloSpace.grid(2)))
    }
}

@Composable
internal fun PersonalMixShelf(state: PersonalDiscoveryState, online: Boolean,
                             onOpen: (DiscoveryKind) -> Unit, onRefresh: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("personal-discovery")) {
        Row(Modifier.fillMaxWidth().padding(top = MeloSpace.grid(5), bottom = MeloSpace.grid(2)), verticalAlignment = Alignment.CenterVertically) {
            Text("Made for you", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = onRefresh, enabled = online && !state.refreshing) {
                if (state.refreshing) Icon(Icons.Rounded.MoreHoriz, "Refreshing mixes")
                else Icon(Icons.Rounded.Refresh, "Refresh mixes", Modifier.size(MeloSpace.grid(5)), tint = MeloColors.muted)
            }
        }
        val ready = state.mixes.filter { it.tracks.isNotEmpty() }
        if (ready.isEmpty()) Text("Your first mixes begin with a few songs you like. Keep listening and new discoveries will join them.",
            color = MeloColors.muted, style = MaterialTheme.typography.bodyMedium)
        else LazyRow(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3.5f)), contentPadding = PaddingValues(bottom = MeloSpace.grid(1.5f))) {
            items(ready, key = { it.kind }) { mix ->
                Column(Modifier.width(MeloSpace.grid(43)).clip(RoundedCornerShape(MeloSpace.artRadius)).clickable { onOpen(mix.kind) }
                    .semantics { contentDescription = "Open ${mix.title}" }) {
                    val moment = ListeningMoment.at(LocalTime.now().hour)
                    LinerCover(mix.title, songCount(mix.tracks.size), MeloColors.mix(mix.kind, moment),
                        Modifier.size(MeloSpace.grid(43)).linerShared("mix:${mix.kind}"))
                    Text(mix.title, Modifier.padding(top = MeloSpace.grid(2.25f)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(mix.subtitle, style = MaterialTheme.typography.bodySmall, color = MeloColors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!online || state.saved) Text(state.message ?: if (!online) "Saved mixes · download songs to listen offline" else "Showing your saved mixes",
            Modifier.padding(top = MeloSpace.grid(2)), color = MeloColors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

/** The listener's own collection as covers: liked songs, each playlist as a mosaic, files on the device, and a way to start a new one. */
@Composable
internal fun LibraryShelf(library: LibraryState, onOpen: (section: Int, playlist: Long?) -> Unit, onPlay: (Track, List<Track>) -> Unit, onCreate: () -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3.5f)), contentPadding = PaddingValues(top = MeloSpace.grid(1.5f))) {
        item(key = "liked") {
            ShelfCard("Liked songs", songCount(library.liked.size), library.liked, { onOpen(0, null) }, onPlay) {
                LinerCover("Liked songs", songCount(library.liked.size), MeloColors.rose, Modifier.fillMaxSize())
            }
        }
        items(library.playlists, key = { "playlist:${it.id}" }) { list ->
            ShelfCard(list.name, songCount(list.tracks.size), list.tracks, { onOpen(1, list.id) }, onPlay) { Mosaic(list) }
        }
        if (library.local.isNotEmpty()) item(key = "local") {
            ShelfCard("On this device", songCount(library.local.size), library.local, { onOpen(2, null) }, onPlay) {
                CountCover(library.local.size, Icons.Rounded.PhoneAndroid, MeloColors.sage, MeloColors.text)
            }
        }
        item(key = "new") {
            ShelfCard("New playlist", "Start a collection", emptyList(), onCreate, onPlay) {
                Box(Modifier.fillMaxSize().border(MeloSpace.hairline, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(MeloSpace.artRadius)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(MeloSpace.grid(7)), tint = MeloColors.text)
                }
            }
        }
    }
}

internal fun songCount(count: Int) = if (count == 1) "1 song" else "$count songs"
/** "1 playlist", "3 playlists": counts read as written English rather than "1 playlists". */
internal fun counted(count: Int, one: String, many: String = "${one}s") = "$count ${if (count == 1) one else many}"

@Composable
internal fun ShelfCard(title: String, subtitle: String, tracks: List<Track>, onOpen: () -> Unit, onPlay: (Track, List<Track>) -> Unit, cover: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.width(MeloSpace.grid(37)).pressScale(interaction).clip(RoundedCornerShape(MeloSpace.artRadius)).clickable(interaction, LocalIndication.current, onClick = onOpen)) {
        Box(Modifier.size(MeloSpace.grid(37)).clip(RoundedCornerShape(MeloSpace.artRadius))) {
            cover()
            if (tracks.isNotEmpty()) Box(Modifier.align(Alignment.BottomEnd).padding(MeloSpace.grid(1.5f)).size(MeloSpace.grid(10)).clip(CircleShape).background(MeloColors.background)
                .clickable { onPlay(tracks.first(), tracks) }.semantics { contentDescription = "Play $title" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(MeloSpace.grid(6)), tint = MeloColors.text)
            }
        }
        Text(title, Modifier.padding(top = MeloSpace.grid(2.5f)), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(subtitle, color = MeloColors.muted, maxLines = 1, style = MaterialTheme.typography.bodyMedium.merge(Figures))
    }
}

/** A big serif count on a flat colour: the collection's size is its cover. */
@Composable
internal fun CountCover(count: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, background: Color, content: Color) {
    Column(Modifier.fillMaxSize().background(background).padding(MeloSpace.grid(3.5f))) {
        Icon(icon, null, Modifier.size(MeloSpace.grid(5.5f)), tint = content)
        Spacer(Modifier.weight(1f))
        Text("$count", style = MaterialTheme.typography.displayMedium, color = content, maxLines = 1)
    }
}

/** Four covers from the playlist in a grid, or its first cover (or monogram) until it has four. */
@Composable
internal fun Mosaic(list: MeloPlaylist) {
    val covers = list.tracks.filter { it.artwork.isNotBlank() }.distinctBy(Track::artwork).take(4)
    if (covers.size < 4) Artwork(list.tracks.firstOrNull() ?: Track(list.name, list.name, ""), Modifier.fillMaxSize(), corner = 0)
    else Column(Modifier.fillMaxSize()) {
        covers.chunked(2).forEach { row ->
            Row(Modifier.weight(1f)) { row.forEach { track -> Artwork(track, Modifier.weight(1f).fillMaxHeight(), corner = 0) } }
        }
    }
}

@Composable
internal fun PlaylistNameDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    MeloActionSheet("New playlist", onDismiss) {
        LinerNote("A name for this little collection")
        OutlinedTextField(value = name, onValueChange = { name = it.take(80) }, label = { Text("Name") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(MeloSpace.artRadius),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onCreate(name.trim()) }))
        Button(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank(), shape = CircleShape, modifier = Modifier.heightIn(min = MeloSpace.touch)) { Text("Create playlist") }
        TextButton(onClick = onDismiss) { Text("Cancel") }
    }
}

@Composable
internal fun SettingsScreen(preferences: Preferences, model: MeloViewModel, onBack: () -> Unit, onAudio: () -> Unit) {
    var confirmHistory by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Gutter), contentPadding = PaddingValues(bottom = MeloSpace.grid(8))) {
        item {
            Column(Modifier.padding(top = MeloSpace.grid(1))) {
                IconButton(onClick = onBack, modifier = Modifier.offset(x = MeloSpace.grid(-3))) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                PageTitle("Settings", Modifier.padding(top = MeloSpace.grid(1)))
            }
        }
        item { SectionTitle("Appearance") }
        item { ThemeModePicker(preferences.themeMode) { model.settings(preferences.copy(themeMode = it)) } }
        item { SectionTitle("Playback") }
        item { SettingLink("Audio & transitions", "Equalizer, speed, normalization, crossfade", Icons.Rounded.Equalizer, onAudio) }
        item { FeatureSwitch("Autoplay similar songs", "When your queue runs low, keep going with songs like the one playing. Off while repeat is on.", preferences.autoplay) { model.settings(preferences.copy(autoplay = it)) } }
        item { FeatureSwitch("Prepare the next song", "Resolve the next track before it's needed.", preferences.preload) { model.settings(preferences.copy(preload = it)) } }
        item { FeatureSwitch("Preload on Wi-Fi only", "Skip optional preloading on metered connections.", preferences.wifiOnlyPreload) { model.settings(preferences.copy(wifiOnlyPreload = it)) } }
        item { FeatureSwitch("Cache audio", "Reuse up to 256 MB. The oldest audio clears first.", preferences.cacheAudio) { model.settings(preferences.copy(cacheAudio = it)) } }
        item { FeatureSwitch("Highest quality", "Turn off to prefer smaller streams. Applies to newly queued songs.", preferences.highQuality) { model.settings(preferences.copy(highQuality = it)) } }
        item { SectionTitle("Recommendations") }
        item { ValueSlider("Familiar ↔ New", preferences.discovery, 0f..1f, formatted = "${(preferences.discovery * 100).toInt()}% new", onCommit = model::discovery) }
        item { SettingLink("Reset “Less like this”", "Forget songs you've asked to see less of", Icons.Rounded.RestartAlt, model::resetFeedback) }
        item { SectionTitle("Storage") }
        item { SettingLink("Clear audio cache", "Free space used by cached songs", Icons.Rounded.CleaningServices, model::clearCache) }
        item { SettingLink("Clear history", "Listening history, recent searches and suggestions", Icons.Rounded.History) { confirmHistory = true } }
        item { SectionTitle("About") }
        item {
            Column(Modifier.padding(top = MeloSpace.grid(1)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2.5f))) {
                Text("melo ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("An independent player that uses NewPipeExtractor for YouTube Music search and streams. No account needed. Availability depends on the source and your network.",
                    style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted)
                Text("Audio is cached without re-encoding and effects apply during playback. Listening feedback stays on this device. Opening lyrics sends the title, artist and duration to LRCLIB; imported lyric files stay here.",
                    style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted)
                Text("GPL-3.0-or-later · NewPipeExtractor, Media3, Jetpack Compose, Coil, OkHttp", style = MaterialTheme.typography.bodySmall, color = MeloColors.muted)
            }
        }
    }
    if (confirmHistory) MeloActionSheet("Clear your history?", { confirmHistory = false }) {
        Text("This clears listening history, recent searches and suggestions. Likes and playlists stay.", color = MeloColors.muted)
        InkButton("Clear", Icons.Rounded.History, { model.clearHistory(); confirmHistory = false })
        TextButton(onClick = { confirmHistory = false }) { Text("Cancel") }
    }
}

@Composable
internal fun SettingLink(title: String, description: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = MeloSpace.grid(16)).clickable(onClick = onClick).padding(vertical = MeloSpace.grid(3)), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = MeloSpace.grid(4))) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MeloColors.muted, modifier = Modifier.padding(top = MeloSpace.grid(1)))
        }
        Icon(icon, null, Modifier.size(MeloSpace.grid(5)), tint = MeloColors.muted)
    }
}

/** Each option previews its own palette, so the choice is visual rather than a list of words. */
@Composable
fun ThemeModePicker(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup().padding(top = MeloSpace.grid(2)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
        ThemeMode.entries.forEach { mode ->
            val active = selected == mode
            val sample = remember(mode) { paletteFor(mode) }
            Column(Modifier.weight(1f).selectable(selected = active, role = Role.RadioButton, onClick = { onSelect(mode) }),
                verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(2.5f))) {
                Column(Modifier.fillMaxWidth().aspectRatio(.82f).clip(RoundedCornerShape(MeloSpace.artRadius)).background(sample.background)
                    .border(if (active) MeloSpace.grid(0.5f) else MeloSpace.hairline, if (active) MeloColors.text else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(MeloSpace.artRadius))
                    .padding(MeloSpace.grid(3)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(1.5f))) {
                    Box(Modifier.fillMaxWidth(.7f).height(MeloSpace.grid(2)).background(sample.text, CircleShape))
                    Box(Modifier.fillMaxWidth(.45f).height(MeloSpace.grid(1.25f)).background(sample.muted.copy(alpha = .6f), CircleShape))
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.fillMaxWidth().height(MeloSpace.grid(4.5f)).background(sample.text, RoundedCornerShape(MeloSpace.artRadius)), contentAlignment = Alignment.CenterStart) {
                        Box(Modifier.padding(start = MeloSpace.grid(1)).size(MeloSpace.grid(2.5f)).background(sample.sage, RoundedCornerShape(MeloSpace.artRadius)))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(mode.label, style = MaterialTheme.typography.labelLarge, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) MeloColors.text else MeloColors.muted)
                    if (active) Icon(Icons.Rounded.Check, null, Modifier.padding(start = MeloSpace.grid(1)).size(MeloSpace.grid(4)), tint = MeloColors.text)
                }
            }
        }
    }
}
