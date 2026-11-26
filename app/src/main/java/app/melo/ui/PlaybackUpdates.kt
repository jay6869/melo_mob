package app.melo.ui

import androidx.media3.common.Player
import app.melo.data.PlaybackOrigin
import app.melo.data.Track
import app.melo.playback.autoFrom
import app.melo.playback.isAuto
import app.melo.playback.toTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformLatest
import org.json.JSONObject

/** Only a moving, visible playhead needs a ticker; seeks and duration changes still publish immediately. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun playbackProgress(playing: Flow<Boolean>, changes: Flow<Long>, read: () -> Progress): Flow<Progress> =
    combine(playing, changes) { moving, _ -> moving }.transformLatest { moving ->
        emit(read())
        if (moving) while (true) { delay(250); emit(read()) }
    }

/** Read queue metadata once per timeline change, never once per unrelated volume or transport event. */
internal data class PlaybackQueueSnapshot(val tracks: List<Track> = emptyList(), val automatic: List<Boolean> = emptyList(),
    val contexts: List<String> = emptyList(), val origins: List<PlaybackOrigin?> = emptyList()) {
    companion object {
        fun read(player: Player): PlaybackQueueSnapshot {
            val tracks = ArrayList<Track>(player.mediaItemCount)
            val automatic = ArrayList<Boolean>(player.mediaItemCount)
            val contexts = ArrayList<String>(player.mediaItemCount)
            val origins = ArrayList<PlaybackOrigin?>(player.mediaItemCount)
            val decoded = HashMap<String, PlaybackOrigin?>()
            repeat(player.mediaItemCount) { index ->
                val item = player.getMediaItemAt(index)
                tracks += item.toTrack(); automatic += item.isAuto; contexts += item.autoFrom
                val raw = item.mediaMetadata.extras?.getString("playbackOrigin")
                origins += raw?.let { key -> decoded.getOrPut(key) { runCatching { PlaybackOrigin.fromJson(JSONObject(key)) }.getOrNull() } }
            }
            return PlaybackQueueSnapshot(tracks, automatic, contexts, origins)
        }
    }
}
