package app.melo.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.melo.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Autoplay: keeps a handful of songs waiting after the current one, picked from the radio of what's playing
 * and re-ranked by [RadioRanker]. Only songs it added itself are ever removed; the listener's own queue is left alone.
 *
 * Everything here runs on the player's thread through [scope].
 */
class AutoQueue(
    private val player: Player,
    private val scope: CoroutineScope,
    private val radio: suspend (Track) -> List<Track>,
    private val library: () -> LibraryState,
    private val preferences: () -> Preferences,
    private val mediaItem: (Track, String) -> MediaItem,
    private val session: SessionSignals = SessionSignals(),
    private val online: () -> Boolean = { true },
    private val offline: suspend () -> List<Track> = { emptyList() }
) {
    private var job: Job? = null
    private var generation = 0
    private var anchor: Track? = null
    var mode = SessionMode.AUTOMATIC; private set

    fun setMode(value: SessionMode) {
        if (mode == value) return
        mode = value
        generation++; job?.cancel(); job = null
        // Apply immediately to autoplay picks; keep the current song and every manual queue entry.
        scope.launch {
            upcoming().filter { player.getMediaItemAt(it).isAuto }.sortedDescending().forEach(player::removeMediaItem)
            topUp(settleMs())
        }
    }

    /** A new song picked by hand replaces the old radio; a natural or skipped transition may need a top-up. */
    fun onTransition(reason: Int) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
            generation++; job?.cancel(); session.startChain()
            anchor = player.currentMediaItem?.toTrack()
            topUp(0)
        } else topUp(settleMs())
    }

    /** Reactions to the song that just ended. An early skip clears that artist from autoplay; two in a row rebuild it. */
    fun onFinished(track: Track, listenedMs: Long, skipped: Boolean, completed: Boolean) {
        session.record(track, listenedMs, skipped, completed)
        if (!skipped) return
        val artist = SongIdentity.artistKey(track)
        val rebuild = session.skipStreak >= 2
        scope.launch {
            val stale = upcoming().filter { index ->
                val item = player.getMediaItemAt(index)
                item.isAuto && (rebuild || SongIdentity.artistKey(item.toTrack()) == artist)
            }
            if (stale.isEmpty()) return@launch
            job?.cancel()
            stale.sortedDescending().forEach(player::removeMediaItem)
            topUp(0)
        }
    }

    /** Playback started, autoplay was switched on, or repeat was turned off. */
    fun onChanged() = topUp(0)

    private fun topUp(delayMs: Long) {
        if (job?.isActive == true) return
        val generation = generation
        job = scope.launch {
            if (delayMs > 0) delay(delayMs)
            val settings = preferences()
            // Repeat means "this, again"; autoplay waits until repeat is off. Nothing is fetched until audio is wanted.
            if (!settings.autoplay || player.repeatMode != Player.REPEAT_MODE_OFF || !player.playWhenReady) return@launch
            val current = player.currentMediaItem?.toTrack() ?: return@launch
            if (upcoming().size >= MIN_UPCOMING) return@launch
            val station = player.currentMediaItem?.playbackOrigin
            val radioSeed = station?.radioSeed
            val vibe = session.vibeSeeds().filterNot { it.id == current.id }.take(2)
            // After repeated skips, follow the songs the listener stayed with rather than the one they're testing.
            val seeds = if (radioSeed != null) listOf(radioSeed, current).distinctBy(Track::id)
                else if (mode == SessionMode.KEEP_MOOD) (listOfNotNull(anchor) + vibe + current).distinctBy(Track::id).take(3)
                else if (session.skipStreak >= 2 && vibe.isNotEmpty()) vibe + current else listOf(current) + vibe
            val connected = online()
            val pools = if (!connected) listOf(offline()) else seeds.map { seed ->
                try { radio(seed) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyList() }
            }
            if (generation != this@AutoQueue.generation || upcoming().size >= MIN_UPCOMING ||
                !preferences().autoplay || player.repeatMode != Player.REPEAT_MODE_OFF || !player.playWhenReady) return@launch
            if (player.currentMediaItem?.mediaId != current.id) {
                job = null
                topUp(settleMs())
                return@launch
            }
            val queued = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toTrack() }
            val picks = if (radioSeed != null) {
                // Offline candidates need a known link to the station, even after the initial list runs low.
                SongRadio.tracks(radioSeed, if (connected) pools.flatten() else emptyList(), library(),
                    if (connected) emptyList() else pools.flatten(), connected, settings.discovery, queued, BATCH, session.snapshot(), mode)
            } else RadioRanker.pick(RadioRequest(pools, seeds.first(), library(), settings.discovery, session.snapshot(), queued, BATCH, mode, allowLocal = !connected))
            if (picks.isNotEmpty()) player.addMediaItems(picks.map { pick ->
                val item = mediaItem(pick, seeds.first().title)
                if (radioSeed == null) item else item.withPlaybackOrigin(station)
            })
        }
    }

    /** Indices that will play after the current one, in play order (shuffle included). */
    private fun upcoming(): List<Int> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val result = mutableListOf<Int>()
        var index = player.currentMediaItemIndex
        while (true) {
            index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            if (index == C.INDEX_UNSET) return result
            result += index
        }
    }

    /** Appending items cancels an in-progress crossfade, so wait for the fade to finish first. */
    private fun settleMs(): Long {
        val fade = preferences().audio.crossfadeSeconds
        return if (fade > 0f) (fade * 1000).toLong() + 800 else 0
    }

    companion object {
        const val MIN_UPCOMING = 5
        const val BATCH = 10
    }
}
