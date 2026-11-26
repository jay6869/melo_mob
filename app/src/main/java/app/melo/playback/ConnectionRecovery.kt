@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo.playback

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.melo.data.NetworkStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ConnectionErrors {
    fun transient(error: Throwable): Boolean = generateSequence(error) { it.cause }.any {
        it is UnknownHostException || it is SocketException || it is SocketTimeoutException ||
            it is HttpDataSource.HttpDataSourceException && it !is HttpDataSource.InvalidResponseCodeException ||
            it is HttpDataSource.InvalidResponseCodeException && it.responseCode in 500..599 ||
            it is PlaybackException && it.errorCode in setOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
    }
    fun delayMs(attempt: Int): Long = listOf(1_000L, 4_000L, 12_000L).getOrElse(attempt - 1) { 12_000L }
}

/** Bounded retries for interrupted byte reads; expired links return promptly to the fresh-URL recovery. */
class MeloLoadErrorPolicy : DefaultLoadErrorHandlingPolicy(5) {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val response = info.exception as? HttpDataSource.InvalidResponseCodeException
        if (response != null && response.responseCode in setOf(400, 401, 403, 404, 410, 429)) return C.TIME_UNSET
        if (info.errorCount > 5) return C.TIME_UNSET
        val transient = ConnectionErrors.transient(info.exception)
        // A song YouTube won't serve (removed, blocked, bot check) gets one fresh lookup, then fails fast so it can be skipped.
        if (!transient && generateSequence(info.exception as Throwable) { it.cause }.any { it is SourceLookupException })
            return if (info.errorCount > 1) C.TIME_UNSET else 1_500L
        return if (transient) minOf(8_000L, 1_000L shl (info.errorCount - 1).coerceIn(0, 3))
            else super.getRetryDelayMsFor(info)
    }
}

/** Retains the current item and position. A user pause cancels recovery and never resumes itself. */
class ConnectionRecovery(private val player: Player, private val network: StateFlow<NetworkStatus>, private val scope: CoroutineScope) {
    private var job: Job? = null
    private var attempts = 0
    private var waiting = false
    private var generation = 0
    init {
        scope.launch {
            network.map { it.online to it.network }.distinctUntilChanged().collect { (online, _) ->
                if (online && waiting && player.playWhenReady) { attempts = 0; job?.cancel(); schedule(750) }
            }
        }
    }
    fun onError(error: PlaybackException): Boolean {
        if (!ConnectionErrors.transient(error) || player.currentMediaItem?.toTrack()?.local == true) return false
        waiting = true
        if (player.playWhenReady && job?.isActive != true && attempts < 3 && network.value.online)
            schedule(ConnectionErrors.delayMs(attempts + 1))
        return true
    }
    fun reset() { generation++; job?.cancel(); job = null; attempts = 0; waiting = false }
    fun paused() { generation++; job?.cancel(); job = null; waiting = false }
    private fun schedule(waitMs: Long) {
        val token = generation; val id = player.currentMediaItem?.mediaId ?: return
        job = scope.launch {
            delay(waitMs)
            if (token != generation || !waiting || !network.value.online || !player.playWhenReady || player.currentMediaItem?.mediaId != id) return@launch
            attempts++; waiting = false
            // prepare() on an idle/error player preserves its seek position and playWhenReady.
            player.prepare()
        }
    }
}
