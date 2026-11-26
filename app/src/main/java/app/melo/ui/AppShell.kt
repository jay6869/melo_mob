@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package app.melo.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.melo.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@Composable
fun MeloApp(model: MeloViewModel) {
    val nav = rememberMeloNavigator()
    val pageState = rememberSaveableStateHolder()
    val library by model.library.collectAsStateWithLifecycle()
    val playback by model.playback.collectAsStateWithLifecycle()
    val search by model.search.collectAsStateWithLifecycle()
    val discovery by model.personalDiscovery.collectAsStateWithLifecycle()
    val recommendations by model.recommendations.collectAsStateWithLifecycle()
    val downloads by model.downloads.collectAsStateWithLifecycle()
    val artist by model.artist.collectAsStateWithLifecycle()
    val collection by model.collection.collectAsStateWithLifecycle()
    val insights by model.insights.collectAsStateWithLifecycle()
    val week by model.weekSnapshot.collectAsStateWithLifecycle()
    val moodStart by model.moodStart.collectAsStateWithLifecycle()
    val network by model.network.collectAsStateWithLifecycle()
    var librarySection by rememberSaveable { mutableIntStateOf(0) }
    var pickedTrack by remember { mutableStateOf<Track?>(null) }
    var collectionCover by remember { mutableStateOf<Track?>(null) }
    var artistRequest by remember { mutableStateOf("") }
    var collectionRequest by remember { mutableStateOf("") }
    val artistPages = remember { mutableStateMapOf<String, ArtistState>() }
    val artistSources = remember { mutableStateMapOf<String, Track>() }
    val collectionPages = remember { mutableStateMapOf<String, Pair<CollectionState, Track?>>() }
    val savedPages = remember { mutableSetOf<String>() }
    LaunchedEffect(artist) { if (nav.entries.any { it.origin == artistRequest }) artist?.let { artistPages[artistRequest] = it } }
    LaunchedEffect(collection) { if (nav.entries.any { it.origin == collectionRequest }) collection?.let { collectionPages[collectionRequest] = it to collectionCover } }
    LaunchedEffect(nav.entries.toList()) {
        // Retain outgoing content through the transition, then release pages no longer reachable by Back.
        delay(MeloDuration.large.toLong())
        val routes = nav.entries.toList()
        val origins = routes.map { it.origin }.toSet()
        artistPages.keys.toList().filterNot(origins::contains).forEach { artistPages.remove(it); artistSources.remove(it) }
        collectionPages.keys.toList().filterNot(origins::contains).forEach(collectionPages::remove)
        val keys = routes.map { "${it.destination}:${it.origin}" }.toSet()
        savedPages.filter { it !in keys && !it.startsWith("LISTEN:") && !it.startsWith("SEARCH:") && !it.startsWith("LIBRARY:") }.toList().forEach { pageState.removeState(it); savedPages.remove(it) }
        if (routes.none { it.destination == MeloDestination.ARTIST }) model.closeArtist()
        if (routes.none { it.destination == MeloDestination.COLLECTION }) { model.closeCollection(); collectionCover = null }
    }
    LaunchedEffect(nav.pageRoute) {
        val route = nav.pageRoute
        if (route.destination == MeloDestination.ARTIST && artistRequest != route.origin) artistPages[route.origin]?.let { saved ->
            artistRequest = route.origin; model.restoreArtistPage(saved, artistSources[route.origin] ?: saved.profile.artist)
        }
        if (route.destination == MeloDestination.COLLECTION && collectionRequest != route.origin) collectionPages[route.origin]?.let { saved ->
            collectionRequest = route.origin; collectionCover = saved.second; model.restoreCollectionPage(saved.first)
        }
    }
    LaunchedEffect(Unit) {
        // After process death, return to a useful root when transient catalogue pages no longer exist.
        if (nav.page == MeloDestination.ARTIST && artist == null || nav.page == MeloDestination.COLLECTION && collection == null) nav.select(nav.tab)
    }
    var exportKey by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val liked = remember(library.liked) { library.liked.map(Track::id).toSet() }
    val available = remember(downloads, network.online) { TrackAvailability(network.online, downloads.filter { it.status == DownloadStatus.COMPLETE }.map { SongIdentity.videoKey(it.track.id) }.toSet()) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::importLocal)
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) downloads.firstOrNull { it.key == exportKey }?.let { model.exportDownload(it, uri) }; exportKey = null
    }
    val lyricImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) playback.current?.let { model.importLyrics(uri, it.id) }
    }
    val importLyrics = { lyricImporter.launch(arrayOf("text/*", "application/x-lrc", "application/octet-stream")) }
    LaunchedEffect(Unit) { model.notices.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(nav.page) { model.showInsights(nav.page == MeloDestination.INSIGHTS); if (nav.page == MeloDestination.DOWNLOADS) model.refreshDownloads() }
    LaunchedEffect(nav.current) { model.showLyrics(nav.current == MeloDestination.LYRICS) }
    LaunchedEffect(search.query) { if (MusicRepository.isTrackUrl(search.query)) nav.select(1) }
    LifecycleStartEffect(nav.page to nav.playerVisible) { model.discoveryVisible(nav.page == MeloDestination.LISTEN && !nav.playerVisible); onStopOrDispose { model.discoveryVisible(false) } }
    fun artistPage(track: Track) {
        artist?.let { artistPages[artistRequest] = it }
        artistRequest = "artist:${SearchRanking.normalize(ArtistIdentity.name(track))}"
        artistSources[artistRequest] = track
        model.openArtist(track); nav.push(MeloDestination.ARTIST, artistRequest)
    }
    fun savedPlaylist(id: Long) {
        collection?.let { collectionPages[collectionRequest] = it to collectionCover }
        collectionCover = null; collectionRequest = "playlist:$id"
        model.openSavedPlaylist(id); nav.push(MeloDestination.COLLECTION, collectionRequest)
    }
    val openPlayingCollection: () -> Unit = {
        model.openPlayingCollection()?.let { origin ->
            collection?.let { collectionPages[collectionRequest] = it to collectionCover }
            collectionRequest = origin.key; collectionCover = origin.collection ?: origin.radioSeed
            model.collection.value?.let { collectionPages[origin.key] = it to collectionCover }
            nav.closePlayer(); nav.push(MeloDestination.COLLECTION, origin.key)
        }
    }
    val play: (Track, List<Track>) -> Unit = { track, list -> when (track.kind) {
        ItemKind.ARTIST -> artistPage(track)
        ItemKind.ALBUM, ItemKind.PLAYLIST -> { collection?.let { collectionPages[collectionRequest] = it to collectionCover }; collectionCover = track; collectionRequest = "collection:${track.id}"; model.openCollection(track); nav.push(MeloDestination.COLLECTION, collectionRequest) }
        ItemKind.SONG -> model.playFrom(track, list, when (nav.page) {
            MeloDestination.COLLECTION -> collectionPages[nav.pageRoute.origin]?.first?.title ?: collection?.title ?: "Your collection"
            MeloDestination.ARTIST -> artistPages[nav.pageRoute.origin]?.profile?.artist?.title ?: track.artist
            MeloDestination.SEARCH -> "Search · ${search.query}"
            MeloDestination.DOWNLOADS -> "Downloads"
            MeloDestination.INSIGHTS -> "Listening insights"
            MeloDestination.LISTEN -> discovery.mixes.firstOrNull { it.tracks == list }?.title ?: if (list == library.history) "Jump back in" else "Your discoveries"
            MeloDestination.LIBRARY -> "Your library"
            else -> "Your discoveries"
        }, origin = when (nav.page) {
            MeloDestination.COLLECTION -> (collectionPages[nav.pageRoute.origin]?.first ?: collection)?.origin
            MeloDestination.LISTEN -> discovery.mixes.firstOrNull { it.tracks == list }?.let { PlaybackOrigin(it.title, mix = it.kind) }
            else -> null
        })
    } }
    val addToPlaylist: (Track) -> Unit = { pickedTrack = it; nav.push(MeloDestination.PLAYLISTS) }
    val songActions = SongActions(::artistPage, { track ->
        val entry = downloads.firstOrNull { it.key == SongIdentity.videoKey(track.id) }
        if (entry != null && entry.status != DownloadStatus.FAILED) nav.push(MeloDestination.DOWNLOADS) else model.download(track)
    }, { track -> when (downloads.firstOrNull { it.key == SongIdentity.videoKey(track.id) }?.status) {
        DownloadStatus.COMPLETE -> "Downloaded · Manage"; DownloadStatus.FAILED -> "Retry download"
        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED -> "Downloading · View progress"; else -> "Download"
    } }, radio = { seed ->
        collection?.let { collectionPages[collectionRequest] = it to collectionCover }
        nav.closePlayer()
        collectionRequest = "radio:${seed.id}"
        collectionCover = seed
        model.openRadio(seed)
        model.collection.value?.let { collectionPages[collectionRequest] = it to seed }
        nav.push(MeloDestination.COLLECTION, collectionRequest)
    })
    val onBack = { nav.pop() }
    val motion = LocalMeloMotion.current
    val preview = remember { Animatable(0f) }
    var predictiveCommit by remember { mutableStateOf(false) }
    PredictiveBackHandler(enabled = !nav.playerVisible && !nav.current.sheet && (nav.canPop || nav.tab != 0)) { events ->
        try { events.collect { if (!motion.reduced) preview.snapTo(it.progress) }; predictiveCommit = true; nav.pop(); preview.snapTo(0f); withFrameNanos { }; predictiveCommit = false }
        catch (cancelled: CancellationException) { withContext(NonCancellable) { preview.animateTo(0f, tween(motion.duration(MeloDuration.small))) }; predictiveCommit = false; throw cancelled }
    }
    val renderPage: @Composable (MeloRoute) -> Unit = { route -> when (route.destination) {
        MeloDestination.PLAYER, MeloDestination.LYRICS -> if (playback.current != null) PlayerSurface(model, playback, playback.current?.id in liked, onBack,
            { nav.push(MeloDestination.QUEUE) }, { nav.push(MeloDestination.TIMER) }, { playback.current?.let(addToPlaylist) },
            { nav.push(MeloDestination.LYRICS) }, { nav.push(MeloDestination.AUDIO) }, importLyrics, lyricsMode = route.destination == MeloDestination.LYRICS, onOpenOrigin = openPlayingCollection)
        MeloDestination.ARTIST -> (artistPages[route.origin] ?: artist)?.let { state -> ArtistScreen(state, library, downloads, playback.current?.id, onBack, play, model::like,
            { model.enqueue(it, true) }, { model.enqueue(it) }, addToPlaylist, model::moreArtist, model::retryArtist) }
        MeloDestination.COLLECTION -> (collectionPages[route.origin]?.first ?: collection)?.let { original ->
            val state = original.playlistId?.let { id -> library.playlists.firstOrNull { it.id == id }?.let { original.copy(tracks = it.tracks) } } ?: original
            CollectionPage(state, collectionPages[route.origin]?.second ?: collectionCover, liked, playback.current?.id, available, onBack, play, model::like,
            { model.enqueue(it, true) }, { model.enqueue(it) }, addToPlaylist, model::moreCollection, model::saveMix,
                onRetry = { if (state.origin?.radioSeed != null) model.openRadio(state.origin.radioSeed) else if (state.mix != null) model.openMix(state.mix) else if (state.playlistId != null) model.openSavedPlaylist(state.playlistId) else (collectionPages[route.origin]?.second ?: collectionCover)?.let(model::openCollection) }, onFind = { nav.select(1) },
                onRemove = state.playlistId?.let { id -> { track -> model.removeFromPlaylist(id, track) } }, onDelete = state.playlistId?.let { id -> { model.deletePlaylist(id); nav.pop() } }) }
        MeloDestination.DOWNLOADS -> DownloadsScreen(downloads, liked, playback.current?.id, onBack, play, model::like, { model.enqueue(it, true) }, { model.enqueue(it) }, addToPlaylist,
            model::download, model::removeDownload, { entry -> exportKey = entry.key; exporter.launch("${entry.track.title.replace('/', '_').take(100)}.${java.io.File(entry.path).extension}") })
        MeloDestination.INSIGHTS -> InsightsScreen(insights, onBack, model::insightPeriod, model::moveInsights, play, ::artistPage)
        MeloDestination.AUDIO -> AudioRoute(model, onBack)
        MeloDestination.SETTINGS -> SettingsRoute(model, onBack) { nav.push(MeloDestination.AUDIO) }
        MeloDestination.SEARCH -> SearchScreen(search, library.recentSearches, liked, playback.current?.id, { model.query(it) }, { model.query(search.query, true) }, model::filter,
            model::browse, model::loadMore, play, model::like, addToPlaylist, { model.enqueue(it, true) }, { model.enqueue(it) }, model::searchOptions, model::removeRecentSearch)
        MeloDestination.LIBRARY -> LibraryScreen(library, liked, playback.current?.id, librarySection, { librarySection = it }, null, { id -> if (id != null) savedPlaylist(id) },
            play, model::like, addToPlaylist, { model.enqueue(it, true) }, { model.enqueue(it) }, { pickedTrack = null; nav.push(MeloDestination.NEW_PLAYLIST) }, model::deletePlaylist, model::removeFromPlaylist,
            { importer.launch(arrayOf("audio/*")) }, { nav.select(1) }, { nav.push(MeloDestination.DOWNLOADS) }, { nav.push(MeloDestination.INSIGHTS) }, onSettings = { nav.push(MeloDestination.SETTINGS) }, downloads = downloads, week = week)
        else -> ListenScreen(library, recommendations, liked, playback.current?.id, { nav.select(1) }, { nav.push(MeloDestination.SETTINGS) }, play, model::like, addToPlaylist,
            { model.enqueue(it, true) }, { model.enqueue(it) }, model::lessLike,
            { section, playlist -> librarySection = section; nav.select(2); if (playlist != null) savedPlaylist(playlist) }, { pickedTrack = null; nav.push(MeloDestination.NEW_PLAYLIST) },
            discovery, network.online, { kind -> collection?.let { collectionPages[collectionRequest] = it to collectionCover }; collectionRequest = "mix:$kind"; model.openMix(kind); collectionCover = null; nav.push(MeloDestination.COLLECTION, collectionRequest) }, model::refreshDiscovery, model::playMood, { nav.push(MeloDestination.INSIGHTS) }, week, moodStart)
    } }
    CompositionLocalProvider(LocalSongActions provides songActions, LocalTrackAvailability provides available, LocalIsPlaying provides playback.playing) {
        MeloPlayerHost(model, playback, playback.current?.id in liked, nav, { nav.push(MeloDestination.QUEUE) }, { nav.push(MeloDestination.TIMER) },
            { playback.current?.let(addToPlaylist) }, { nav.push(MeloDestination.LYRICS) }, { nav.push(MeloDestination.AUDIO) }, importLyrics, openPlayingCollection) {
            BoxWithConstraints(Modifier.fillMaxSize().background(MeloColors.background)) {
                val wide = maxWidth >= MeloSpace.tablet
                Row(Modifier.widthIn(max = MeloSpace.contentMax).fillMaxSize().align(Alignment.TopCenter)) {
                    Scaffold(Modifier.weight(if (wide) 7f else 1f).fillMaxHeight(), containerColor = MeloColors.background,
                        snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
                            Column(Modifier.background(MeloColors.background).navigationBarsPadding()) {
                                if (playback.current != null && !wide) MiniPlayer(model, playback, { nav.push(MeloDestination.PLAYER) }, Modifier.padding(horizontal = MeloSpace.grid(3), vertical = MeloSpace.grid(2)))
                                MeloTabBar(nav.tab, downloads.count { it.active }) { nav.select(it) }
                            }
                        }) { insets ->
                        Column(Modifier.fillMaxSize().padding(insets)) {
                            if (!network.online) LinerNote("Offline · saved music stays close", Modifier.fillMaxWidth().pastelSurface(MeloColors.butter).padding(horizontal = Gutter, vertical = MeloSpace.grid(2)), color = ArtworkColor.readable(MeloColors.butter))
                            Box(Modifier.weight(1f)) {
                                if (preview.value > 0 && nav.entries.size > 1) CompositionLocalProvider(LocalSharedScene provides null) { renderPage(nav.entries.dropLast(1).last()) }
                                AnimatedContent(nav.pageRoute, Modifier.fillMaxSize().graphicsLayer { translationX = preview.value * size.width * .28f; scaleX = 1f - preview.value * .04f; scaleY = scaleX }, transitionSpec = {
                                    val ms = if (predictiveCommit) 0 else motion.duration(MeloDuration.medium)
                                    if (nav.popping) (slideInHorizontally(tween(ms)) { -it / 4 } + fadeIn(tween(ms))) togetherWith
                                        (slideOutHorizontally(tween(ms)) { it } + fadeOut(tween(ms)))
                                    else (slideInHorizontally(tween(ms)) { it } + fadeIn(tween(ms))) togetherWith
                                        (slideOutHorizontally(tween(ms)) { -it / 4 } + fadeOut(tween(ms)))
                                }, label = "route") { target ->
                                    DisposableEffect(target) { savedPages += "${target.destination}:${target.origin}"; onDispose {} }
                                    CompositionLocalProvider(LocalAnimatedScene provides this, LocalSharedOrigin provides nav.sharedKey) { pageState.SaveableStateProvider("${target.destination}:${target.origin}") { renderPage(target) } }
                                }
                            }
                        }
                    }
                    if (wide) Box(Modifier.weight(5f).fillMaxHeight().background(MeloColors.card)) {
                        if (playback.current != null) PlayerSurface(model, playback, playback.current?.id in liked, { nav.push(MeloDestination.PLAYER) }, { nav.push(MeloDestination.QUEUE) },
                            { nav.push(MeloDestination.TIMER) }, { playback.current?.let(addToPlaylist) }, { nav.push(MeloDestination.LYRICS) }, { nav.push(MeloDestination.AUDIO) }, importLyrics, embedded = true, onOpenOrigin = openPlayingCollection)
                        else Box(Modifier.padding(Gutter)) { EmptyState(Icons.Rounded.Album, "A sleeve for every song", "Play something from your library, or find a new favourite.", "Find music") { nav.select(1) } }
                    }
                }
            }
        }
        when (nav.current) {
            MeloDestination.QUEUE -> QueueSheet(model, playback, onBack)
            MeloDestination.TIMER -> MeloActionSheet("Sleep timer", onBack) {
                LinerNote("Playback pauses when the timer ends")
                listOf(15, 30, 45, 60).forEach { minutes -> DialogOption("$minutes minutes") { model.sleep(minutes); nav.pop() } }
                if (playback.sleepUntil != null) DialogOption("Turn off timer") { model.sleep(null); nav.pop() }
            }
            MeloDestination.NEW_PLAYLIST -> PlaylistNameDialog(onBack) { name -> model.createPlaylist(name, pickedTrack); pickedTrack = null; nav.pop() }
            MeloDestination.PLAYLISTS -> MeloActionSheet("Add to playlist", onBack) {
                pickedTrack?.let { Text(it.title, style = MaterialTheme.typography.headlineSmall) }
                library.playlists.forEach { list -> DialogOption(list.name) { pickedTrack?.let { model.addToPlaylist(list.id, it) }; nav.pop() } }
                InkButton("New playlist", Icons.Rounded.Add, { nav.pop(); nav.push(MeloDestination.NEW_PLAYLIST) })
            }
            else -> Unit
        }
    }
}

/** The active route observes its own settings, independent of shared-transition scene retention. */
@Composable
private fun SettingsRoute(model: MeloViewModel, onBack: () -> Unit, onAudio: () -> Unit) {
    val preferences = model.preferences.collectAsStateWithLifecycle().value
    SettingsScreen(preferences, model, onBack, onAudio)
}

@Composable
private fun AudioRoute(model: MeloViewModel, onBack: () -> Unit) {
    val preferences = model.preferences.collectAsStateWithLifecycle().value
    AudioControlsScreen(preferences.audio, model::audioSettings, onBack)
}

@Composable
internal fun MeloActionSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, containerColor = MeloColors.background, shape = RoundedCornerShape(topStart = MeloSpace.artRadius, topEnd = MeloSpace.artRadius),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = MeloSpace.grid(160)).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = Gutter).padding(bottom = MeloSpace.grid(8)), verticalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
            Text(title, style = MaterialTheme.typography.headlineLarge); content()
        }
    }
}

@Composable
private fun CollectionPage(state: CollectionState, cover: Track?, liked: Set<String>, current: String?, available: TrackAvailability, onBack: () -> Unit,
    onPlay: (Track, List<Track>) -> Unit, onLike: (Track) -> Unit, onNext: (Track) -> Unit, onQueue: (Track) -> Unit, onPlaylist: (Track) -> Unit,
    onMore: () -> Unit, onSave: () -> Unit, onRetry: () -> Unit, onFind: () -> Unit, onRemove: ((Track) -> Unit)? = null, onDelete: (() -> Unit)? = null) {
    var delete by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = Gutter), contentPadding = PaddingValues(bottom = MeloSpace.grid(8))) {
        item {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            if (state.mix != null) LinerCover(state.title, "Made for you", MeloColors.mix(state.mix), Modifier.fillMaxWidth().height(MeloSpace.grid(50)).linerShared("mix:${state.mix}"))
            else if (state.playlistId != null) LinerCover(state.title, "Your playlist", MeloColors.sage, Modifier.fillMaxWidth().height(MeloSpace.grid(50)).linerShared("playlist:${state.playlistId}"))
            else cover?.let { Artwork(it, Modifier.fillMaxWidth(.72f).aspectRatio(1f)) }
            LinerNote("${state.source} / ${counted(state.tracks.size, "track")}", Modifier.padding(top = MeloSpace.grid(5)))
            HeroTitle(state.title)
            Row(Modifier.padding(vertical = MeloSpace.grid(4)), horizontalArrangement = Arrangement.spacedBy(MeloSpace.grid(3))) {
                val playable = state.tracks.filter(available::ready)
                if (playable.isNotEmpty()) InkButton(if (state.origin?.radioSeed != null) "Play radio" else if (available.online) "Play" else "Play offline", Icons.Rounded.PlayArrow, { onPlay(playable.first(), playable) })
                if (state.mix != null) TextButton(onClick = onSave, enabled = state.tracks.isNotEmpty()) { Text("Save mix") }
                if (onDelete != null) IconButton(onClick = { delete = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete playlist") }
            }
            if (state.saved) LinerNote("Saved track list")
        }
        if (state.loading && state.tracks.isEmpty()) item { SkeletonRows() }
        if (state.loading && state.tracks.isNotEmpty()) item { LinerNote("Refreshing collection") }
        state.error?.let { item { ErrorCard(it, onRetry) } }
        if (!state.loading && state.tracks.isEmpty() && state.error == null) item {
            if (state.playlistId != null) EmptyState(Icons.Rounded.Album, "No tracks yet", "Give this collection its first song.", "Find a song", onFind)
            else EmptyState(Icons.Rounded.Album, "No tracks available", "This collection may be private or unavailable.", "Find music", onFind)
        }
        items(state.tracks, key = Track::id) { track -> TrackRow(track, track.id in liked, current == track.id, { onPlay(track, state.tracks) }, { onLike(track) }, { onNext(track) }, { onQueue(track) }, { onPlaylist(track) }, onRemove = onRemove?.let { { it(track) } }) }
        if (state.cursor != null) item { TextButton(onClick = onMore) { Text("More tracks") } }
    }
    if (delete) MeloActionSheet("Delete this playlist?", { delete = false }) {
        Text("Its songs stay in your likes and history.")
        InkButton("Delete", Icons.Rounded.DeleteOutline, { delete = false; onDelete?.invoke() })
        TextButton(onClick = { delete = false }) { Text("Keep") }
    }
}
