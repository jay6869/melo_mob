@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionError
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import app.melo.MainActivity
import app.melo.MeloApplication
import app.melo.data.SavedQueue
import app.melo.data.SessionSignals
import app.melo.data.SessionMode
import app.melo.data.SongIdentity
import app.melo.data.Track
import app.melo.data.ListeningMoment
import app.melo.data.DownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var preload: Job? = null
    private var preloadId: String? = null
    private var retriedId: String? = null
    private var connectionRecovery: ConnectionRecovery? = null
    private var skipsInRow = 0
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var autoQueue: AutoQueue? = null
    private var lastKept: Track? = null
    private var lastKeptAt = 0L
    private var sleepJob: Job? = null
    private var gapJob: Job? = null
    private var tracked: Track? = null
    private var historyLogged = false
    private val listeningClock = ListeningClock()
    private var insightFlushed = 0L
    private var insightDay = java.time.LocalDate.now()
    private var insightMoment = ListeningMoment.at(java.time.LocalTime.now().hour)
    private val app get() = application as MeloApplication

    override fun onCreate() {
        super.onCreate()
        val player = CrossfadePlayer(this, createDecoder(), ::createDecoder) { app.library.preferences.value.audio }
        connectionRecovery = ConnectionRecovery(player, app.network.state, main)
        autoQueue = AutoQueue(player, main, app.music::radio, { app.library.state.value }, { app.library.preferences.value },
            { track, from -> app.audio.mediaItem(track, from) }, online = { app.network.state.value.online }, offline = {
                app.downloads.awaitLoaded()
                app.downloads.state.value.filter { it.status == DownloadStatus.COMPLETE }.map { it.track } + app.library.state.value.local
            })
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                preload?.cancel(); preloadId = null; retriedId = null
                connectionRecovery?.reset()
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) skipsInRow = 0
                finishListening(reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && !player.automaticTransition)
                tracked = mediaItem?.toTrack(); historyLogged = false
                autoQueue?.onTransition(reason)
            }
            override fun onRepeatModeChanged(repeatMode: Int) { autoQueue?.onChanged() }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) skipsInRow = 0
                if (isPlaying && !historyLogged) player.currentMediaItem?.let { item ->
                    historyLogged = true; scope.launch { runCatching { app.library.recordPlay(item.toTrack()) } }
                }
            }
            override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) {
                gapJob?.cancel()
                if (!ready) connectionRecovery?.paused()
                if (ready) autoQueue?.onChanged()
                if (!ready && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    !app.library.preferences.value.audio.gapless && app.library.preferences.value.audio.crossfadeSeconds == 0f && player.hasNextMediaItem()) {
                    gapJob = scope.launch {
                        delay(250)
                        withContext(Dispatchers.Main) { player.seekToNextMediaItem(); player.prepare(); player.play() }
                    }
                }
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (player.playbackState == Player.STATE_READY && player.playWhenReady) prepareNext(player)
                if (!player.playWhenReady) { preload?.cancel(); preloadId = null }
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED)) saveQueue(player)
            }
            override fun onPlayerError(error: PlaybackException) {
                val item = player.currentMediaItem ?: return
                val source = item.toTrack()
                if (connectionRecovery?.onError(error) == true) return
                val expired = generateSequence<Throwable>(error) { it.cause }.any {
                    it is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException && it.responseCode in setOf(403, 410)
                }
                if (expired && !source.local && retriedId != source.id) {
                    retriedId = source.id
                    app.audio.invalidate(source.url)
                    // Media3 reports the error before entering idle. Retry after that transition completes.
                    main.launch {
                        if (player.currentMediaItem == item && player.playerError != null && player.playWhenReady) player.prepare()
                    }
                } else if (skippable(error) && skipsInRow < 3 && player.hasNextMediaItem()) {
                    skipsInRow++
                    val reason = if (source.local) "the file can't be opened" else "it isn't available"
                    session?.broadcastCustomCommand(SessionCommand(SKIPPED, Bundle.EMPTY),
                        Bundle().apply { putString("message", "Skipped “${source.title}”: $reason.") })
                    main.launch {
                        if (player.currentMediaItem == item && player.playerError != null && player.playWhenReady && player.hasNextMediaItem()) {
                            player.seekToNextMediaItem(); player.prepare()
                        }
                    }
                }
            }
        })
        val intent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(intent).setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SessionCommand(SLEEP_TIMER, Bundle.EMPTY)).add(SessionCommand(SESSION_MODE, Bundle.EMPTY)).build()).build()
            }
            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                if (customCommand.customAction == SESSION_MODE) {
                    val mode = SessionMode.entries.firstOrNull { it.name == args.getString("mode") }
                        ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                    autoQueue?.setMode(mode)
                    session.setSessionExtras(Bundle(session.sessionExtras).apply { putString("sessionMode", mode.name) })
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                if (customCommand.customAction != SLEEP_TIMER) return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                sleepJob?.cancel()
                val minutes = args.getInt("minutes", 0).coerceIn(0, 120)
                val expires = if (minutes == 0) 0L else System.currentTimeMillis() + minutes * 60_000
                session.setSessionExtras(Bundle(session.sessionExtras).apply { putLong("sleepUntil", expires) })
                if (minutes > 0) sleepJob = scope.launch {
                    delay(minutes * 60_000L)
                    withContext(Dispatchers.Main) {
                        player.pause()
                        session.setSessionExtras(Bundle(session.sessionExtras).apply { putLong("sleepUntil", 0) })
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }).build()
        scope.launch {
            app.library.preferences.map { it.audio }.distinctUntilChanged().collect { withContext(Dispatchers.Main) { player.updateSettings() } }
        }
        main.launch { app.library.preferences.map { it.autoplay }.distinctUntilChanged().collect { autoQueue?.onChanged() } }
        main.launch { app.network.state.map { it.online }.distinctUntilChanged().collect { if (it) autoQueue?.onChanged() } }
        scope.launch {
            while (true) {
                withContext(Dispatchers.Main) {
                    listeningClock.sample(SystemClock.elapsedRealtime(), player.currentPosition, player.isPlaying, player.playbackParameters.speed)
                    if (player.isPlaying && player.bufferedPosition - player.currentPosition >= 20_000) prepareNext(player)
                    val today = java.time.LocalDate.now()
                    val moment = ListeningMoment.at(java.time.LocalTime.now().hour)
                    if (today != insightDay || moment != insightMoment || listeningClock.listenedMs - insightFlushed >= 30_000) flushInsights()
                    insightDay = today
                    insightMoment = moment
                }
                delay(500)
            }
        }
        scope.launch {
            val saved = app.queue.read()
            withContext(Dispatchers.Main) {
                if (saved != null && player.mediaItemCount == 0) {
                    player.setMediaItems(saved.tracks.mapIndexed { index, track -> app.audio.mediaItem(track, origin = saved.origins.getOrNull(index)) }, saved.index, saved.position)
                    player.shuffleModeEnabled = saved.shuffle; player.repeatMode = saved.repeat
                }
            }
            while (true) {
                delay(30_000)
                withContext(Dispatchers.Main) { if (player.isPlaying) saveQueue(player) }
            }
        }
    }

    private fun prepareNext(player: Player) {
        val next = player.nextMediaItemIndex
        if (next == C.INDEX_UNSET || !app.audio.canPreload() || player.bufferedPosition - player.currentPosition < 20_000) return
        val track = player.getMediaItemAt(next).toTrack()
        if (preloadId == track.id) return
        preload?.cancel(); preloadId = track.id
        preload = scope.launch {
            try { app.audio.prefetch(track) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { /* Optional work must never interrupt the active track. */ }
        }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player != null) saveQueue(player)
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }
    override fun onDestroy() {
        autoQueue = null
        connectionRecovery?.reset(); connectionRecovery = null
        finishListening(false)
        session?.player?.let(::saveQueue)
        preload?.cancel(); scope.cancel(); main.cancel()
        session?.run { player.release(); release() }; session = null
        super.onDestroy()
    }
    private fun saveQueue(player: Player) {
        val snapshot = SavedQueue((0 until player.mediaItemCount).map { player.getMediaItemAt(it).toTrack() },
            player.currentMediaItemIndex.coerceAtLeast(0), player.currentPosition.coerceAtLeast(0), player.shuffleModeEnabled, player.repeatMode,
            (0 until player.mediaItemCount).map { player.getMediaItemAt(it).playbackOrigin })
        app.scope.launch { runCatching { app.queue.save(snapshot) } }
    }
    private fun finishListening(manualSkip: Boolean) {
        val track = tracked
        val listened = listeningClock.listenedMs
        val consumed = listeningClock.consumedMediaMs
        flushInsights()
        listeningClock.reset(); insightFlushed = 0L; insightDay = java.time.LocalDate.now()
        insightMoment = ListeningMoment.at(java.time.LocalTime.now().hour)
        if (track != null && listened > 0) {
            val duration = track.durationSeconds * 1000
            val skipped = manualSkip && listened < minOf(30_000, if (duration > 0) duration / 4 else 30_000)
            val completed = duration > 0 && consumed >= duration * .7
            app.scope.launch { runCatching { app.library.recordListening(track, listened, skipped, completed) } }
            autoQueue?.onFinished(track, listened, skipped, completed)
            // Which artist the listener carries on to after another; measured from the last song they stayed with.
            val now = System.currentTimeMillis()
            val previous = lastKept
            if (previous != null && previous.id != track.id && now - lastKeptAt < SessionSignals.IDLE_MS) {
                val from = SongIdentity.artistKey(previous); val to = SongIdentity.artistKey(track)
                app.scope.launch { runCatching { app.library.recordTransition(from, to, skipped) } }
            }
            if (!skipped) { lastKept = track; lastKeptAt = now }
        }
    }
    private fun flushInsights() {
        val track = tracked ?: return
        val delta = listeningClock.listenedMs - insightFlushed
        if (delta <= 0) return
        insightFlushed = listeningClock.listenedMs
        val day = insightDay
        val moment = insightMoment
        app.scope.launch { runCatching { app.library.recordInsight(track, delta, day, moment) } }
    }
    private fun createDecoder(): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).setEnableFloatOutput(false)
                    .setAudioProcessors(arrayOf(MeloAudioProcessor { app.library.preferences.value.audio })).build()
        }
        return ExoPlayer.Builder(this, renderers).setUsePlatformDiagnostics(false)
            .setMediaSourceFactory(DefaultMediaSourceFactory(app.audio.dataSourceFactory).setLoadErrorHandlingPolicy(MeloLoadErrorPolicy()))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 90_000, 800, 3_000)
                .setTargetBufferBytes(8 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(true).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
    }
    companion object {
        const val SLEEP_TIMER = "app.melo.SLEEP_TIMER"
        const val SKIPPED = "app.melo.SKIPPED"
        const val SESSION_MODE = "app.melo.SESSION_MODE"

        /** Only song-specific failures are worth skipping; offline or rate-limited, every song would fail the same way. */
        fun skippable(error: PlaybackException): Boolean {
            if (ConnectionErrors.transient(error)) return false
            if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT) return false
            return generateSequence<Throwable>(error) { it.cause }.none {
                it is java.net.UnknownHostException || it is java.net.SocketException || it is java.net.SocketTimeoutException ||
                    it is org.schabi.newpipe.extractor.exceptions.ReCaptchaException ||
                    (it is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException && it.responseCode == 429) ||
                    it.message?.contains("429") == true
            }
        }
    }
}
