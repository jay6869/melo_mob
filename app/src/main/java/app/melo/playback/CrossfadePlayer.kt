@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo.playback

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.melo.data.AudioSettings
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*

/** A stable session-facing Player, with at most two live decoders during a transition. */
class CrossfadePlayer(context: Context, initial: Player, private val createDecoder: () -> Player,
                      private val settings: () -> AudioSettings) : ForwardingSimpleBasePlayer(initial) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var active = initial
    private var prepared: Player? = null
    private var outgoing: Player? = null
    private var preparedFor: String? = null
    private var failedFor: String? = null
    private var fadeLength = 1L
    private var fadeStart = 0L
    private var master = 1f
    private var duck = 1f
    private var resumeOnFocus = false
    private var focusHeld = false
    var automaticTransition = false; private set
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> { focusHeld = true; duck = 1f; if (resumeOnFocus) { active.play(); resumeOnFocus = false } }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { duck = .2f }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { resumeOnFocus = active.playWhenReady; active.pause(); cancelOverlap() }
                AudioManager.AUDIOFOCUS_LOSS -> { focusHeld = false; resumeOnFocus = false; active.pause(); cancelOverlap() }
            }
            applyVolumes()
        }, Handler(Looper.getMainLooper())).build()

    init {
        scope.launch { while (isActive) { tick(); delay(if (prepared != null || outgoing != null) 50 else 500) } }
    }
    fun updateSettings() {
        cancelOverlap()
        val audio = settings()
        active.playbackParameters = PlaybackParameters(audio.speed)
        (active as? ExoPlayer)?.pauseAtEndOfMediaItems = !audio.gapless && audio.crossfadeSeconds == 0f
    }
    private fun tick() {
        val audio = settings()
        if (outgoing != null) {
            if (!active.playWhenReady || active.playerError != null) { cancelOverlap(); return }
            val tail = outgoing ?: return
            if (!active.isPlaying) tail.pause() else if (tail.playbackState != Player.STATE_ENDED && !tail.playWhenReady) tail.play()
            applyVolumes()
            if (active.currentPosition - fadeStart >= fadeLength || tail.playbackState == Player.STATE_ENDED) cancelOverlap()
            return
        }
        if (audio.crossfadeSeconds <= 0 || !active.playWhenReady || active.repeatMode == Player.REPEAT_MODE_ONE || active.isCurrentMediaItemLive) {
            if (prepared != null) cancelOverlap()
            return
        }
        val duration = active.duration
        val next = active.nextMediaItemIndex
        val currentKey = "${active.currentMediaItemIndex}:${active.currentMediaItem?.mediaId}"
        if (preparedFor != null && preparedFor != currentKey) cancelOverlap()
        if (duration == C.TIME_UNSET || duration < 2_000 || next == C.INDEX_UNSET || next == active.currentMediaItemIndex) {
            if (prepared != null) cancelOverlap()
            return
        }
        if (failedFor == currentKey) return
        val fadeMs = (audio.crossfadeSeconds * 1000 * active.playbackParameters.speed).toLong().coerceAtMost(duration / 2)
        val remaining = duration - active.currentPosition
        if (remaining <= fadeMs + 8_000 && prepared == null && active.isPlaying) {
            val decoder = createDecoder()
            decoder.volume = 0f
            decoder.playbackParameters = active.playbackParameters
            decoder.repeatMode = active.repeatMode
            decoder.shuffleModeEnabled = active.shuffleModeEnabled
            decoder.setMediaItems((0 until active.mediaItemCount).map(active::getMediaItemAt), next, 0)
            preparedFor = currentKey; prepared = decoder
            decoder.prepare()
        }
        val decoder = prepared ?: return
        if (decoder.playerError != null) { failedFor = currentKey; cancelOverlap(); return }
        if (remaining in 150..fadeMs && active.isPlaying && decoder.playbackState == Player.STATE_READY) {
            outgoing = active
            (outgoing as? ExoPlayer)?.pauseAtEndOfMediaItems = true
            active = decoder; prepared = null; preparedFor = null
            fadeLength = remaining.coerceAtLeast(1); fadeStart = active.currentPosition
            active.play()
            automaticTransition = true
            try { setPlayer(active) } finally { automaticTransition = false }
            applyVolumes()
        }
    }
    private fun applyVolumes() {
        val progress = if (outgoing == null) 1f else (active.currentPosition - fadeStart).toFloat() / fadeLength
        val (old, fresh) = FadeEnvelope.gains(progress)
        active.volume = master * duck * fresh
        outgoing?.volume = master * duck * old
    }
    private fun cancelOverlap() {
        prepared?.release(); prepared = null; preparedFor = null
        outgoing?.release(); outgoing = null
        active.volume = master * duck
    }
    override fun getState(): State = super.getState().buildUpon().setVolume(master).build()
    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady && !focusHeld) {
            focusHeld = audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!focusHeld) return Futures.immediateVoidFuture()
        }
        if (!playWhenReady) {
            resumeOnFocus = false; cancelOverlap()
            if (focusHeld) { audioManager.abandonAudioFocusRequest(focusRequest); focusHeld = false }
        }
        return super.handleSetPlayWhenReady(playWhenReady)
    }
    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        cancelOverlap(); failedFor = null
        return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
    }
    override fun handleSetMediaItems(items: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        cancelOverlap(); failedFor = null
        return super.handleSetMediaItems(items, startIndex, startPositionMs)
    }
    override fun handleAddMediaItems(index: Int, items: MutableList<MediaItem>): ListenableFuture<*> { cancelOverlap(); return super.handleAddMediaItems(index, items) }
    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> { cancelOverlap(); return super.handleMoveMediaItems(fromIndex, toIndex, newIndex) }
    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> { cancelOverlap(); return super.handleRemoveMediaItems(fromIndex, toIndex) }
    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, items: MutableList<MediaItem>): ListenableFuture<*> { cancelOverlap(); return super.handleReplaceMediaItems(fromIndex, toIndex, items) }
    override fun handleSetShuffleModeEnabled(enabled: Boolean): ListenableFuture<*> { cancelOverlap(); return super.handleSetShuffleModeEnabled(enabled) }
    override fun handleSetRepeatMode(mode: Int): ListenableFuture<*> { cancelOverlap(); return super.handleSetRepeatMode(mode) }
    override fun handleSetPlaybackParameters(parameters: PlaybackParameters): ListenableFuture<*> { cancelOverlap(); return super.handleSetPlaybackParameters(parameters) }
    override fun handleSetVolume(volume: Float, flags: Int): ListenableFuture<*> {
        master = volume.coerceIn(0f, 1f); applyVolumes(); invalidateState()
        return Futures.immediateVoidFuture()
    }
    override fun handleStop(): ListenableFuture<*> {
        cancelOverlap(); resumeOnFocus = false
        if (focusHeld) { audioManager.abandonAudioFocusRequest(focusRequest); focusHeld = false }
        return super.handleStop()
    }
    override fun handleRelease(): ListenableFuture<*> {
        scope.cancel(); cancelOverlap(); audioManager.abandonAudioFocusRequest(focusRequest)
        return super.handleRelease()
    }
}
