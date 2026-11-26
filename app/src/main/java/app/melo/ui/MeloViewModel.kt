package app.melo.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import android.os.Bundle
import app.melo.MeloApplication
import app.melo.data.*
import app.melo.playback.PlaybackService
import app.melo.playback.autoFrom
import app.melo.playback.isAuto
import app.melo.playback.toTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate

data class SearchState(
    val query: String = "", val filter: SearchFilter = SearchFilter.SONGS,
    val loading: Boolean = false, val loadingMore: Boolean = false,
    val items: List<Track> = emptyList(), val cursor: SearchCursor? = null,
    val suggestion: String = "", val error: String? = null,
    val rawItems: List<Track> = emptyList(), val options: SearchOptions = SearchOptions(),
    val completions: List<String> = emptyList(), val correctedQuery: String = "", val saved: Boolean = false, val categoryItems: List<Track> = emptyList()
)
data class PlaybackState(
    val connected: Boolean = false, val current: Track? = null, val playing: Boolean = false,
    val loading: Boolean = false, val queue: List<Track> = emptyList(), val index: Int = 0,
    val shuffle: Boolean = false, val repeat: Int = Player.REPEAT_MODE_OFF,
    val error: String? = null, val quality: String = "", val sleepUntil: Long? = null, val playRequested: Boolean = false,
    /** Per queue entry: added by autoplay, and the song autoplay is following. */
    val auto: List<Boolean> = emptyList(), val autoContexts: List<String> = emptyList(), val autoFrom: String = "", val sessionMode: SessionMode = SessionMode.AUTOMATIC,
    val origins: List<PlaybackOrigin?> = emptyList()
) {
    val origin get() = origins.getOrNull(index)?.takeIf { it.radioSeed != null || auto.getOrNull(index) != true }
}
data class Progress(val position: Long = 0, val duration: Long = 0)
data class MoodStartState(val picked: List<String> = emptyList(), val loadingQuery: String = "", val errorQuery: String = "", val error: String? = null)
data class CollectionState(val title: String = "", val tracks: List<Track> = emptyList(), val loading: Boolean = false, val error: String? = null, val cursor: PlaylistCursor? = null,
                           val source: String = "YouTube Music", val saved: Boolean = false, val mix: DiscoveryKind? = null, val playlistId: Long? = null,
                           val origin: PlaybackOrigin? = null)
data class LyricsState(val trackId: String = "", val loading: Boolean = false, val document: LyricsDocument? = null, val error: String? = null)
data class ArtistState(val profile: ArtistProfile, val loading: Boolean = true, val songs: List<Track> = emptyList(),
    val albums: List<Track> = emptyList(), val songsCursor: SearchCursor? = null, val albumsCursor: SearchCursor? = null,
    val loadingMore: Boolean = false, val error: String? = null)

class MeloViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MeloApplication
    val library = app.library.state
    val preferences = app.library.preferences
    private val mutableSearch = MutableStateFlow(SearchState())
    val search = mutableSearch.asStateFlow()
    private val mutablePlayback = MutableStateFlow(PlaybackState())
    val playback = mutablePlayback.asStateFlow()
    private val mutableCollection = MutableStateFlow<CollectionState?>(null)
    val collection = mutableCollection.asStateFlow()
    private val mutableRecommendations = MutableStateFlow<List<Track>>(emptyList())
    val recommendations = mutableRecommendations.asStateFlow()
    val personalDiscovery = app.discovery.state
    val network = app.network.state
    private var refreshDiscoveryJob: Job? = null
    private var lastDiscoveryRefresh = -30_000L
    private val discoveryVisible = MutableStateFlow(false)
    fun discoveryVisible(value: Boolean) { discoveryVisible.value = value; if (!value) refreshDiscoveryJob?.cancel() }
    private val mutableLyrics = MutableStateFlow(LyricsState())
    val lyrics = mutableLyrics.asStateFlow()
    val downloads = app.downloads.state
    private val mutableArtist = MutableStateFlow<ArtistState?>(null)
    val artist = mutableArtist.asStateFlow()
    private var artistJob: Job? = null
    private var artistSource: Track? = null
    private val mutableInsights = MutableStateFlow(ListeningInsights())
    val insights = mutableInsights.asStateFlow()
    private var insightsOpen = false
    private var insightJob: Job? = null
    private var lyricsOpen = false
    private var lyricsJob: Job? = null
    private var suggestionJob: Job? = null
    private val mutableNotice = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices = mutableNotice.asSharedFlow()
    private var searchJob: Job? = null
    private var moreJob: Job? = null
    private var collectionJob: Job? = null
    private var searchGeneration = 0
    private var controller: MediaController? = null
    private var queueSnapshot = PlaybackQueueSnapshot()
    private val progressChanges = MutableStateFlow(0L)
    private var playingCollection: Pair<PlaybackOrigin, CollectionState>? = null
    private var pendingPlay: (() -> Unit)? = null
    private val connectionResult = CompletableDeferred<Boolean>()
    private val controllerFuture = MediaController.Builder(application, SessionToken(application, ComponentName(application, PlaybackService::class.java)))
        .setListener(object : MediaController.Listener {
            override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                mutablePlayback.update { it.copy(sleepUntil = extras.getLong("sleepUntil").takeIf { time -> time > 0 }, sessionMode = SessionMode.fromStored(extras.getString("sessionMode"))) }
            }
            override fun onCustomCommand(controller: MediaController, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                if (command.customAction != PlaybackService.SKIPPED) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                args.getString("message")?.let(mutableNotice::tryEmit)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }).buildAsync()
    private val mutablePlayContext = MutableStateFlow("Your queue")
    val playContext = mutablePlayContext.asStateFlow()
    private val mutableWeek = MutableStateFlow(ListeningInsights())
    val weekSnapshot = mutableWeek.asStateFlow()
    private val mutableMoodStart = MutableStateFlow(MoodStartState())
    val moodStart = mutableMoodStart.asStateFlow()
    fun playFrom(track: Track, list: List<Track>, context: String, origin: PlaybackOrigin? = null) {
        val player = controller
        if (player == null) {
            if (connectionResult.isCompleted) mutableNotice.tryEmit("Couldn't connect to the player. Reopen Melo to try again.")
            else pendingPlay = { playFrom(track, list, context, origin) }
            return
        }
        mutablePlayContext.value = context
        playingCollection = origin?.let { it to (collection.value?.takeIf { page -> page.origin == it } ?: CollectionState(it.title, list, origin = it, mix = it.mix, playlistId = it.playlistId)) }
        play(player, track, list, origin)
    }

    /** Reuse the full loaded collection even after navigating elsewhere; disk cache covers process restarts. */
    fun openPlayingCollection(): PlaybackOrigin? {
        val state = playback.value
        val origin = state.origin ?: return null
        val queued = state.queue.filterIndexed { index, _ -> state.origins.getOrNull(index) == origin }
        when {
            origin.playlistId != null -> {
                if (library.value.playlists.none { it.id == origin.playlistId }) { mutableNotice.tryEmit("This playlist was deleted. Your queue is still here."); return null }
                openSavedPlaylist(origin.playlistId)
            }
            playingCollection?.first == origin -> restoreCollectionPage(playingCollection!!.second)
            origin.mix != null -> {
                if (personalDiscovery.value.mixes.any { it.kind == origin.mix }) openMix(origin.mix)
                else restoreCollectionPage(CollectionState(origin.title, queued, source = "Made for you", saved = true, mix = origin.mix, origin = origin))
            }
            origin.radioSeed != null -> openRadio(origin.radioSeed)
            origin.collection != null -> openCollection(origin.collection, queued)
        }
        return origin
    }
    fun playMood(query: String) {
        val before = mutableMoodStart.value
        if (before.loadingQuery.isNotEmpty() || query in before.picked || before.picked.size >= 3) return
        mutableMoodStart.value = before.copy(loadingQuery = query, error = null)
        viewModelScope.launch {
            try {
                val result = app.music.search(query, SearchFilter.SONGS).items.filter { it.kind == ItemKind.SONG }
                check(result.isNotEmpty()) { "No songs came back. Try another starting point." }
                // A quick first tap can finish its search before the media-session connection.
                if (!connectionResult.await()) {
                    mutableMoodStart.value = before.copy(errorQuery = query, error = "Couldn't connect to the player. Reopen Melo to try again.")
                    return@launch
                }
                if (playback.value.current == null) playFrom(result.first(), result, query) else enqueue(result.first())
                mutableMoodStart.value = before.copy(picked = before.picked + query)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutableMoodStart.value = before.copy(errorQuery = query, error = MusicRepository.friendlyError(error)) }
            finally { mutableMoodStart.update { it.copy(loadingQuery = "") } }
        }
    }
    val progress: StateFlow<Progress> = playbackProgress(playback.map { it.playing }.distinctUntilChanged(), progressChanges) {
        val player = controller
        Progress(player?.currentPosition?.coerceAtLeast(0) ?: 0, player?.duration?.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), Progress())
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncPlayback(events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED))
            if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) progressChanges.update { it + 1 }
        }
    }

    init {
        controllerFuture.addListener({
            val connected = try { controllerFuture.get() } catch (_: Exception) {
                pendingPlay = null
                connectionResult.complete(false)
                mutableNotice.tryEmit("Couldn't connect to the player. Reopen Melo to try again.")
                return@addListener
            }
            controller = connected
            connected.addListener(listener)
            syncPlayback()
            val selected = pendingPlay
            pendingPlay = null
            selected?.invoke()
            connectionResult.complete(true)
        }, ContextCompat.getMainExecutor(application))
        viewModelScope.launch {
            app.library.awaitLoaded()
            val clock = flow {
                while (true) {
                    val time = java.time.LocalDateTime.now()
                    emit(time.toLocalDate() to ListeningMoment.at(time.hour)); delay(60_000)
                }
            }.distinctUntilChanged()
            combine(library.map { it.copy(playlists = emptyList(), recentSearches = emptyList()) }.distinctUntilChanged(),
                preferences.map { it.discovery }.distinctUntilChanged(), network.map { it.online }.distinctUntilChanged(), clock, discoveryVisible) {
                    state, discovery, _, _, visible -> Triple(state, discovery, visible)
                }.collectLatest { (state, discovery, visible) ->
                if (!visible) return@collectLatest
                delay(500)
                try { app.discovery.refresh(state, discovery) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Keep the last usable mix if optional discovery fails. */ }
            }
        }
        viewModelScope.launch { personalDiscovery.collect { state ->
            mutableRecommendations.value = state.mixes.firstOrNull { it.kind == DiscoveryKind.DAILY }?.tracks.orEmpty().take(10)
            collection.value?.mix?.let { kind -> state.mixes.firstOrNull { it.kind == kind }?.let { mix ->
                mutableCollection.update { it?.copy(tracks = mix.tracks, saved = state.saved) }
            } }
        } }
        viewModelScope.launch { network.map { it.online }.distinctUntilChanged().drop(1).collect { online ->
            if (online && search.value.query.length >= 2 && (search.value.saved || search.value.error != null)) query(search.value.query, true)
        } }
        viewModelScope.launch {
            app.library.awaitLoaded()
            combine(discoveryVisible, app.library.insightRevision) { visible, revision -> visible to revision }.collectLatest { (visible, _) ->
                if (visible) { delay(500); try { mutableWeek.value = app.library.insights(InsightPeriod.WEEK, LocalDate.now()) }
                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { } }
            }
        }
        viewModelScope.launch { playback.map { it.current?.id }.distinctUntilChanged().collect { if (lyricsOpen) loadLyrics() } }
        viewModelScope.launch { app.library.insightRevision.collect { if (insightsOpen) loadInsights() } }
    }

    fun query(value: String, immediate: Boolean = false) {
        val clean = value.take(250)
        searchJob?.cancel(); moreJob?.cancel(); suggestionJob?.cancel()
        val generation = ++searchGeneration
        val localSuggestions = FuzzyMatch.suggestions(clean, library.value.recentSearches + (library.value.liked + library.value.history).flatMap { listOf(it.title, it.artist) })
        mutableSearch.update { it.copy(query = clean, loading = clean.trim().length >= 2, loadingMore = false, error = null, items = emptyList(), rawItems = emptyList(), cursor = null, suggestion = "", completions = localSuggestions, correctedQuery = "", saved = false, categoryItems = emptyList()) }
        if (clean.trim().length < 2) return
        val filter = search.value.filter
        val options = search.value.options
        suggestionJob = viewModelScope.launch {
            delay(250)
            try {
                val suggestions = app.music.suggestions(clean)
                if (generation == searchGeneration) mutableSearch.update { it.copy(completions = (localSuggestions + suggestions).distinct().filterNot { text -> text.equals(clean, true) }.take(6)) }
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* Local autocomplete still works offline. */ }
        }
        searchJob = viewModelScope.launch {
            if (!immediate) delay(350)
            try {
                val songSearch = filter in listOf(SearchFilter.SONGS, SearchFilter.VIDEOS)
                val effectiveQuery = if (songSearch) options.effectiveQuery(clean) else clean
                app.music.cachedSearch(effectiveQuery, filter)?.let { cached ->
                    if (generation == searchGeneration) mutableSearch.update { it.copy(rawItems = cached.items,
                        items = if (songSearch) it.options.apply(cached.items) else cached.items, saved = true) }
                }
                val cachedGroups = SearchFilter.entries.filterNot { it == filter || it == SearchFilter.VIDEOS }.flatMap { type ->
                    app.music.cachedSearch(if (type == SearchFilter.SONGS) options.effectiveQuery(clean) else clean, type)?.items.orEmpty()
                }
                if (generation == searchGeneration) mutableSearch.update { it.copy(categoryItems = cachedGroups) }
                var result = app.music.search(effectiveQuery, filter)
                var corrected = ""
                if (result.items.isEmpty() && result.suggestion.isNotBlank() && !result.suggestion.equals(clean, true)) {
                    corrected = result.suggestion
                    result = app.music.search(if (songSearch) options.effectiveQuery(corrected) else corrected, filter)
                }
                if (generation == searchGeneration) mutableSearch.update {
                    it.copy(loading = false, rawItems = result.items, items = if (songSearch) it.options.apply(result.items) else result.items,
                        cursor = result.cursor, suggestion = result.suggestion, correctedQuery = corrected, saved = result.saved, categoryItems = (cachedGroups + result.items).distinctBy(Track::id))
                }
                if (immediate) app.library.rememberSearch(clean)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (generation == searchGeneration) {
                    val tokens = SearchRanking.normalize(clean).split(' ').filter(String::isNotBlank)
                    val local = if (filter == SearchFilter.SONGS) SearchRanking.rank(clean,
                        (library.value.liked + library.value.history + library.value.local).distinctBy(Track::id)).filter { track ->
                        val words = SearchRanking.normalize("${track.title} ${track.artist}").split(' ')
                        tokens.all { token -> words.any { FuzzyMatch.tokenScore(token, it) > 0 } }
                    } else emptyList()
                    mutableSearch.update { it.copy(loading = false, rawItems = it.rawItems.ifEmpty { local },
                        items = it.items.ifEmpty { it.options.apply(local) }, saved = it.saved || local.isNotEmpty(),
                        error = if (it.items.isEmpty() && local.isEmpty()) MusicRepository.friendlyError(error) else null) }
                }
            }
        }
    }
    fun browse(value: String) { mutableSearch.update { it.copy(filter = SearchFilter.SONGS) }; query(value, true) }
    fun removeRecentSearch(value: String) = action { app.library.forgetSearch(value) }
    fun filter(value: SearchFilter) { mutableSearch.update { it.copy(filter = value) }; query(search.value.query, true) }
    fun searchOptions(value: SearchOptions) {
        val changedVersion = value.version != search.value.options.version
        mutableSearch.update { it.copy(options = value, items = if (it.filter in listOf(SearchFilter.SONGS, SearchFilter.VIDEOS)) value.apply(it.rawItems) else it.rawItems) }
        if (changedVersion) query(search.value.query, true)
    }
    fun loadMore() {
        val state = search.value
        val cursor = state.cursor ?: return
        if (state.loading || state.loadingMore) return
        val generation = searchGeneration
        mutableSearch.update { it.copy(loadingMore = true) }
        moreJob = viewModelScope.launch {
            try {
                val result = app.music.search(cursor.query, state.filter, cursor)
                if (generation == searchGeneration) mutableSearch.update {
                    val raw = (it.rawItems + result.items).distinctBy(Track::id)
                    it.copy(rawItems = raw, items = if (it.filter in listOf(SearchFilter.SONGS, SearchFilter.VIDEOS)) it.options.apply(raw) else raw, cursor = result.cursor, loadingMore = false)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (generation == searchGeneration) { mutableSearch.update { it.copy(loadingMore = false) }; mutableNotice.emit(MusicRepository.friendlyError(error)) }
            }
        }
    }
    fun openRadio(seed: Track) {
        collectionJob?.cancel()
        val origin = PlaybackOrigin("${seed.title} Radio", radioSeed = seed)
        val station = CollectionState(origin.title, loading = true, source = seed.artist, origin = origin)
        mutableCollection.value = station
        collectionJob = viewModelScope.launch {
            try {
                val related = if (seed.local) emptyList() else try { app.music.radio(seed) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { emptyList() }
                app.library.awaitLoaded()
                app.downloads.awaitLoaded()
                val downloaded = downloads.value.filter { it.status == DownloadStatus.COMPLETE }.map { it.track }
                val picks = withContext(Dispatchers.Default) {
                    SongRadio.tracks(seed, related, library.value, downloaded, network.value.online, preferences.value.discovery)
                }
                mutableCollection.value = station.copy(loading = false, tracks = picks,
                    error = if (picks.isEmpty()) "No matching songs are available for this station right now." else null)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutableCollection.value = station.copy(loading = false, error = MusicRepository.friendlyError(error)) }
        }
    }

    fun openCollection(track: Track, queued: List<Track> = emptyList()) {
        collectionJob?.cancel()
        val origin = PlaybackOrigin(track.title, collection = track)
        mutableCollection.value = CollectionState(track.title, queued, loading = true, saved = queued.isNotEmpty(), origin = origin)
        collectionJob = viewModelScope.launch {
            try {
                app.music.cachedPlaylist(track.url)?.let { page -> mutableCollection.value = CollectionState(track.title,
                    if (queued.size > page.tracks.size) queued else page.tracks, loading = true, saved = true, origin = origin) }
                val page = app.music.playlist(track.url); mutableCollection.value = CollectionState(track.title, page.tracks, cursor = page.cursor, saved = page.saved, origin = origin)
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutableCollection.update { it?.copy(loading = false, error = MusicRepository.friendlyError(error)) } }
        }
    }
    fun closeCollection() { collectionJob?.cancel(); mutableCollection.value = null }
    fun restoreCollectionPage(state: CollectionState) {
        collectionJob?.cancel(); mutableCollection.value = state.copy(loading = false,
            error = if (state.loading && state.tracks.isEmpty()) "This collection hasn't finished loading." else state.error)
    }
    fun openSavedPlaylist(id: Long) {
        collectionJob?.cancel()
        library.value.playlists.firstOrNull { it.id == id }?.let { list ->
            mutableCollection.value = CollectionState(list.name, list.tracks, source = "Your library", playlistId = id, origin = PlaybackOrigin(list.name, playlistId = id))
        }
    }
    fun openMix(kind: DiscoveryKind) {
        collectionJob?.cancel()
        val mix = personalDiscovery.value.mixes.firstOrNull { it.kind == kind } ?: return
        mutableCollection.value = CollectionState(mix.title, mix.tracks, source = "Made for you", saved = personalDiscovery.value.saved, mix = kind, origin = PlaybackOrigin(mix.title, mix = kind))
    }
    fun saveMix() = action {
        val state = collection.value?.takeIf { it.mix != null && it.tracks.isNotEmpty() } ?: return@action
        app.library.createPlaylistWithTracks("${state.title} · ${LocalDate.now()}", state.tracks)
        mutableNotice.emit("Mix saved to your playlists")
    }
    fun refreshDiscovery() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (refreshDiscoveryJob?.isActive == true || now - lastDiscoveryRefresh < 30_000) return
        lastDiscoveryRefresh = now
        refreshDiscoveryJob = viewModelScope.launch {
            try { app.discovery.refresh(library.value, preferences.value.discovery, force = true) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableNotice.emit("Your saved mixes are still here. Try refreshing later.") }
        }
    }
    fun moreCollection() {
        val state = collection.value ?: return
        val cursor = state.cursor ?: return
        if (state.loading) return
        mutableCollection.value = state.copy(loading = true)
        collectionJob = viewModelScope.launch {
            try {
                val page = app.music.playlist(cursor.url, cursor)
                mutableCollection.value = state.copy(tracks = (state.tracks + page.tracks).distinctBy(Track::id), loading = false, cursor = page.cursor)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutableCollection.value = state.copy(loading = false); mutableNotice.emit(MusicRepository.friendlyError(error)) }
        }
    }

    private fun play(player: MediaController, track: Track, list: List<Track>, origin: PlaybackOrigin?) {
        val songs = list.filter { it.kind == ItemKind.SONG }.distinctBy(Track::id)
        val all = if (songs.any { it.id == track.id }) songs else listOf(track)
        player.setMediaItems(all.map { app.audio.mediaItem(it, origin = origin) }, all.indexOfFirst { it.id == track.id }.coerceAtLeast(0), 0)
        player.prepare(); player.play()
        // Only a song picked from the current results makes its query worth remembering.
        val query = search.value.query
        if (query.isNotBlank() && search.value.items.any { it.id == track.id }) action { app.library.rememberSearch(query) }
    }
    fun togglePlay() { controller?.let { player ->
        when {
            player.playbackState == Player.STATE_ENDED -> { player.seekToDefaultPosition(); player.play() }
            player.playWhenReady -> player.pause()
            else -> { if (player.playbackState == Player.STATE_IDLE) player.prepare(); player.play() }
        }
    } }
    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPrevious() }
    fun seek(position: Long) { controller?.seekTo(position) }
    fun shuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun repeat() { controller?.let { it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } } }
    fun enqueue(track: Track, next: Boolean = false) {
        controller?.let { player ->
            if (player.mediaItemCount == 0) { playFrom(track, listOf(track), "Your queue"); return }
            // Like "Next in queue" elsewhere: songs the listener adds play before autoplay's picks.
            val firstAuto = (player.currentMediaItemIndex + 1 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).isAuto }
            player.addMediaItem(if (next) player.currentMediaItemIndex + 1 else firstAuto ?: player.mediaItemCount, app.audio.mediaItem(track))
            mutableNotice.tryEmit(if (next) "Playing next" else "Added to queue")
        }
    }
    fun removeQueue(index: Int) { controller?.let { if (index in 0 until it.mediaItemCount) it.removeMediaItem(index) } }
    fun restoreQueue(index: Int, track: Track, autoFrom: String? = null, origin: PlaybackOrigin? = null) {
        controller?.let { it.addMediaItem(index.coerceIn(0, it.mediaItemCount), app.audio.mediaItem(track, autoFrom, origin)) }
    }
    fun moveQueue(index: Int, destination: Int) { controller?.let { if (index in 0 until it.mediaItemCount && destination in 0 until it.mediaItemCount) it.moveMediaItem(index, destination) } }
    fun jumpQueue(index: Int) { controller?.let { if (index in 0 until it.mediaItemCount) { it.seekToDefaultPosition(index); it.prepare(); it.play() } } }
    fun retryPlayback() { controller?.let { it.currentMediaItem?.toTrack()?.let { track -> app.audio.invalidate(track.url) }; it.prepare(); it.play() } }
    fun like(track: Track) = action { app.library.toggleLike(track) }
    fun createPlaylist(name: String, firstTrack: Track? = null) = action { app.library.createPlaylist(name, firstTrack) }
    fun deletePlaylist(id: Long) = action { app.library.deletePlaylist(id) }
    fun addToPlaylist(id: Long, track: Track) = action {
        mutableNotice.emit(if (app.library.addToPlaylist(id, track)) "Added to playlist" else "Already in this playlist")
    }
    fun removeFromPlaylist(id: Long, track: Track) = action { app.library.removeFromPlaylist(id, track) }
    fun settings(value: Preferences) = action { app.library.setPreferences(value) }
    fun audioSettings(value: AudioSettings) = settings(preferences.value.copy(audio = value.safe()))
    fun discovery(value: Float) = settings(preferences.value.copy(discovery = value))
    fun lessLike(track: Track) = action {
        app.library.dismiss(track)
        mutableRecommendations.update { it.filterNot { candidate -> candidate.id == track.id } }
        mutableNotice.emit("We'll suggest less like this")
    }
    fun resetFeedback() = action { app.library.resetFeedback(); mutableNotice.emit("Recommendation feedback reset") }
    fun clearHistory() = action { app.discovery.clear(); app.library.clearHistory(); mutableRecommendations.value = emptyList() }
    fun clearCache() = action {
        if (playback.value.playing || playback.value.loading) { mutableNotice.emit("Pause playback before clearing the cache."); return@action }
        withContext(Dispatchers.IO) { app.audio.clearCache() }
        mutableNotice.emit("Audio cache cleared")
    }
    fun sleep(minutes: Int?) {
        controller?.sendCustomCommand(SessionCommand(PlaybackService.SLEEP_TIMER, Bundle.EMPTY), Bundle().apply { putInt("minutes", minutes ?: 0) })
    }
    fun importLocal(uris: List<Uri>) = action {
        val tracks = withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                try {
                    app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    val filename = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(app, uri)
                        Track(uri.toString(), retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: filename ?: "Imported audio",
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "On your device",
                            durationSeconds = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000,
                            url = uri.toString(), local = true)
                    } finally { retriever.release() }
                } catch (_: Exception) { null }
            }
        }
        app.library.addLocal(tracks)
        mutableNotice.emit("Imported ${tracks.size} of ${uris.size} audio files")
    }
    fun stats() = app.audio.stats()

    fun sessionMode(value: SessionMode) {
        controller?.sendCustomCommand(SessionCommand(PlaybackService.SESSION_MODE, Bundle.EMPTY), Bundle().apply { putString("mode", value.name) })
    }
    fun download(track: Track) {
        mutableNotice.tryEmit("Preparing download of “${track.title}”")
        app.scope.launch {
            try {
                app.downloads.enqueue(track)
                app.downloads.find(track)?.takeIf { it.status == DownloadStatus.FAILED }?.let { mutableNotice.tryEmit(it.message) }
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutableNotice.tryEmit(error.message ?: "Couldn't start the download.") }
        }
    }
    fun removeDownload(entry: DownloadEntry) = action { app.downloads.remove(entry) }
    fun refreshDownloads() = action { app.downloads.awaitLoaded(); app.downloads.refresh() }
    fun exportDownload(entry: DownloadEntry, uri: Uri) = action {
        withContext(Dispatchers.IO) {
            val file = app.downloads.playable(entry) ?: error("The saved file is missing. Download this song again.")
            app.contentResolver.openOutputStream(uri, "wt")?.use { output -> file.inputStream().use { it.copyTo(output) } }
                ?: error("Couldn't save to that location.")
        }
        mutableNotice.emit("Audio file saved")
    }
    fun openArtist(track: Track) {
        artistSource = track; artistJob?.cancel()
        val fallback = ArtistProfile(Track("artist:${SearchRanking.normalize(ArtistIdentity.name(track))}", ArtistIdentity.name(track), "Artist", track.artwork, kind = ItemKind.ARTIST))
        mutableArtist.value = ArtistState(fallback)
        artistJob = viewModelScope.launch {
            var failed = false
            val profile = try { app.music.artist(track) } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true; fallback }
            mutableArtist.value = ArtistState(profile)
            coroutineScope {
                suspend fun catalogue(albums: Boolean): SearchPage = try { app.music.artistCatalogue(profile.artist.title, albums) }
                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { failed = true; SearchPage(emptyList()) }
                val songs = async { catalogue(false) }; val albums = async { catalogue(true) }
                val songPage = songs.await(); val albumPage = albums.await()
                mutableArtist.value = ArtistState(profile, false, songPage.items, albumPage.items, songPage.cursor, albumPage.cursor,
                    error = if (failed) "Some artist details couldn't load. Your favourites and history are still available." else null)
            }
        }
    }
    fun retryArtist() { artistSource?.let(::openArtist) }
    fun restoreArtistPage(state: ArtistState, source: Track) {
        artistJob?.cancel(); artistSource = source; mutableArtist.value = state.copy(loading = false, loadingMore = false,
            error = if (state.loading && state.songs.isEmpty()) "Artist details haven't finished loading." else state.error)
    }
    fun closeArtist() { artistJob?.cancel(); mutableArtist.value = null; artistSource = null }
    fun moreArtist(albums: Boolean) {
        val state = artist.value ?: return
        val cursor = (if (albums) state.albumsCursor else state.songsCursor) ?: return
        if (state.loading || state.loadingMore) return
        mutableArtist.value = state.copy(loadingMore = true)
        artistJob = viewModelScope.launch {
            try {
                val page = app.music.artistCatalogue(state.profile.artist.title, albums, cursor)
                mutableArtist.value = if (albums) state.copy(albums = (state.albums + page.items).distinctBy(Track::id), albumsCursor = page.cursor)
                    else state.copy(songs = (state.songs + page.items).distinctBy(Track::id), songsCursor = page.cursor)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableArtist.value = state.copy(error = "Couldn't load more. Try again.") }
        }
    }
    fun showInsights(open: Boolean) { insightsOpen = open; if (open) loadInsights() else insightJob?.cancel() }
    fun insightPeriod(period: InsightPeriod) {
        mutableInsights.value = ListeningInsights(period, period.start(LocalDate.now())); loadInsights()
    }
    fun moveInsights(direction: Int) {
        val state = insights.value
        val start = if (direction < 0) state.period.previous(state.start) else state.period.next(state.start)
        if (start > state.period.start(LocalDate.now())) return
        mutableInsights.value = ListeningInsights(state.period, start); loadInsights()
    }
    private fun loadInsights() {
        insightJob?.cancel()
        val state = insights.value
        insightJob = viewModelScope.launch {
            try { mutableInsights.value = app.library.insights(state.period, state.start) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableNotice.emit("Couldn't load listening insights. Try again.") }
        }
    }

    fun showLyrics(open: Boolean) { lyricsOpen = open; if (open) loadLyrics() else lyricsJob?.cancel() }
    fun loadLyrics(refresh: Boolean = false) {
        val track = playback.value.current ?: run { lyricsJob?.cancel(); mutableLyrics.value = LyricsState(); return }
        lyricsJob?.cancel()
        val previous = mutableLyrics.value.document.takeIf { mutableLyrics.value.trackId == track.id }
        mutableLyrics.value = LyricsState(track.id, loading = true, document = previous)
        lyricsJob = viewModelScope.launch {
            try {
                val document = app.lyrics.load(track, refresh)
                if (playback.value.current?.id == track.id) mutableLyrics.value = LyricsState(track.id, document = document)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (playback.value.current?.id == track.id) mutableLyrics.value = LyricsState(track.id, document = previous, error = if (previous == null) error.message ?: "Couldn't load lyrics." else null) }
        }
    }
    fun importLyrics(uri: Uri, trackId: String) = action {
        val text = withContext(Dispatchers.IO) {
            app.contentResolver.openInputStream(uri)?.use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= 512 * 1024) { "Choose a lyric file smaller than 512 KB." }
                    output.write(buffer, 0, count)
                }
                val bytes = output.toByteArray()
                require(bytes.size <= 512 * 1024) { "Choose a lyric file smaller than 512 KB." }
                when {
                    bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> bytes.toString(Charsets.UTF_16LE).removePrefix("\uFEFF")
                    bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> bytes.toString(Charsets.UTF_16BE).removePrefix("\uFEFF")
                    else -> bytes.toString(Charsets.UTF_8)
                }
            } ?: error("Couldn't open that lyric file.")
        }
        val document = app.lyrics.import(trackId, text)
        if (playback.value.current?.id == trackId) mutableLyrics.value = LyricsState(trackId, document = document)
        mutableNotice.emit("Lyric file imported")
    }
    fun lyricOffset(value: Long) = action {
        val id = playback.value.current?.id ?: return@action
        val document = app.lyrics.offset(id, value)
        if (playback.value.current?.id == id) mutableLyrics.value = LyricsState(id, document = document)
    }

    private fun syncPlayback(refreshQueue: Boolean = true) {
        val player = controller ?: return
        if (refreshQueue) queueSnapshot = PlaybackQueueSnapshot.read(player)
        val track = queueSnapshot.tracks.getOrNull(player.currentMediaItemIndex) ?: player.currentMediaItem?.toTrack()
        mutablePlayback.update { previous ->
            previous.copy(connected = true, current = track, playing = player.isPlaying, playRequested = player.playWhenReady,
                loading = player.playbackState == Player.STATE_BUFFERING,
                queue = queueSnapshot.tracks, auto = queueSnapshot.automatic, autoContexts = queueSnapshot.contexts, origins = queueSnapshot.origins,
                autoFrom = (player.currentMediaItemIndex + 1 until queueSnapshot.tracks.size).firstOrNull { queueSnapshot.automatic[it] }?.let { queueSnapshot.contexts[it] }.orEmpty(),
                index = player.currentMediaItemIndex.coerceAtLeast(0), shuffle = player.shuffleModeEnabled,
                repeat = player.repeatMode, error = player.playerError?.let {
                    if (track?.local == true) "Couldn't open this file. Import it again if it was moved or deleted."
                    else MusicRepository.friendlyError(it)
                }, quality = track?.let { app.audio.quality(it.url) }.orEmpty(), sleepUntil = player.sessionExtras.getLong("sleepUntil").takeIf { it > 0 },
                sessionMode = SessionMode.fromStored(player.sessionExtras.getString("sessionMode")))
        }
    }
    private fun action(block: suspend () -> Unit) { viewModelScope.launch {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { mutableNotice.emit(error.message ?: "Couldn't save this change. Please try again.") }
    } }
    override fun onCleared() {
        refreshDiscoveryJob?.cancel()
        controller?.removeListener(listener)
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
