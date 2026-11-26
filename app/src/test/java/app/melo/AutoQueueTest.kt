@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo

import android.app.Application
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.*
import app.melo.data.*
import app.melo.playback.AutoQueue
import app.melo.playback.playbackOrigin
import app.melo.playback.withPlaybackOrigin
import app.melo.playback.isAuto
import app.melo.playback.toTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutoQueueTest {
    @Test fun stationRefillsFromTheOriginalSongAfterMovingToAnotherArtist() {
        val seed = song("original", "First artist")
        val current = song("next", "Next artist")
        val origin = PlaybackOrigin("Original Radio", radioSeed = seed)
        val player = QueuePlayer()
        val auto = AutoQueue(player, scope, radio, { LibraryState() }, { preferences }, ::item)
        player.setMediaItem(item(current).withPlaybackOrigin(origin))
        player.prepare(); player.play()
        auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED); idle()
        assertEquals(seed.title, fetched.first())
        assertTrue(player.mediaItemCount > 1)
        assertTrue(player.items().drop(1).all { it.playbackOrigin == origin && it.isAuto })
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var preferences = Preferences()
    private val fetched = mutableListOf<String>()
    @After fun tearDown() = scope.cancel()

    private fun song(id: String, artist: String) = Track("https://music.youtube.com/watch?v=${id.padEnd(11, '0')}", id, artist, durationSeconds = 200)
    private fun item(track: Track, from: String? = null) = MediaItem.Builder().setMediaId(track.id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).setExtras(Bundle().apply {
            putString("source", track.url); putLong("durationSeconds", track.durationSeconds)
            if (from != null) { putBoolean("auto", true); putString("autoFrom", from) }
        }).build()).build()

    /** Each seed's radio: twelve songs from six artists, so batches can stay varied. */
    private val radio: suspend (Track) -> List<Track> = { seed ->
        fetched += seed.title
        (1..12).map { song("${seed.title}r$it", "${seed.title} artist ${it % 6}") }
    }

    private fun setUp(queue: List<Track>): Pair<QueuePlayer, AutoQueue> {
        val player = QueuePlayer()
        val auto = AutoQueue(player, scope, radio, { LibraryState() }, { preferences }, { track, from -> item(track, from) })
        player.setMediaItems(queue.map { item(it) }, 0, 0); player.prepare(); player.play()
        auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        idle()
        return player to auto
    }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun QueuePlayer.items() = (0 until mediaItemCount).map(::getMediaItemAt)

    @Test fun pickingOneSongStartsARadioAfterIt() {
        val (player, _) = setUp(listOf(song("seed", "Seed band")))
        val items = player.items()
        assertEquals("seed", items.first().mediaMetadata.title)
        assertEquals(1 + AutoQueue.BATCH, items.size)
        assertTrue(items.drop(1).all { it.isAuto })
        val artists = items.map { SongIdentity.artistKey(it.toTrack()) }
        assertTrue("No back-to-back artists: $artists", artists.zipWithNext().none { (a, b) -> a == b })
    }

    @Test fun aLongPlaylistIsLeftAloneUntilItRunsLow() {
        val playlist = (1..8).map { song("p$it", "Band $it") }
        val (player, auto) = setUp(playlist)
        assertEquals(8, player.mediaItemCount)
        assertTrue(fetched.isEmpty())
        player.seekTo(4, 0); auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK); idle()
        assertEquals(8 + AutoQueue.BATCH, player.mediaItemCount)
        assertEquals(playlist.map(Track::title), player.items().take(8).map { it.mediaMetadata.title.toString() })
        assertEquals(listOf("p5"), fetched)
    }

    @Test fun earlySkipDropsThatArtistButKeepsTheListenersOwnSongs() {
        val (player, auto) = setUp(listOf(song("seed", "Seed band")))
        val mine = song("mine", "Seed artist 1")
        player.addMediaItem(1, item(mine))
        val skipped = player.getMediaItemAt(2).toTrack()
        val artist = SongIdentity.artistKey(skipped)
        player.seekTo(2, 0)
        auto.onFinished(skipped, 3_000, skipped = true, completed = false); auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK); idle()
        val upcoming = player.items().drop(3)
        assertTrue(upcoming.none { it.isAuto && SongIdentity.artistKey(it.toTrack()) == artist })
        assertTrue(player.items().any { it.mediaId == mine.id && !it.isAuto })
    }

    @Test fun twoSkipsInARowRebuildAroundTheSongsTheListenerKept() {
        val (player, auto) = setUp(listOf(song("seed", "Seed band")))
        val kept = player.getMediaItemAt(1).toTrack()
        player.seekTo(1, 0); auto.onFinished(player.getMediaItemAt(0).toTrack(), 150_000, false, true); idle()
        auto.onFinished(kept, 190_000, skipped = false, completed = true)
        player.seekTo(2, 0); auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO); idle()
        fetched.clear()
        val first = player.getMediaItemAt(2).toTrack(); player.seekTo(3, 0)
        auto.onFinished(first, 2_000, skipped = true, completed = false); auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK); idle()
        val second = player.getMediaItemAt(3).toTrack(); player.seekTo(4, 0); fetched.clear()
        auto.onFinished(second, 2_000, skipped = true, completed = false); auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK); idle()
        // The rebuild follows the kept song first, not the one being tried now.
        assertEquals(kept.title, fetched.first())
        assertTrue(player.items().drop(player.currentMediaItemIndex + 1).all { it.isAuto })
    }

    @Test fun repeatAndTheSettingTurnAutoplayOff() {
        preferences = Preferences(autoplay = false)
        val (player, auto) = setUp(listOf(song("seed", "Seed band")))
        assertEquals(1, player.mediaItemCount)
        preferences = Preferences()
        player.repeatMode = Player.REPEAT_MODE_ALL; auto.onChanged(); idle()
        assertEquals(1, player.mediaItemCount)
        player.repeatMode = Player.REPEAT_MODE_OFF; auto.onChanged(); idle()
        assertEquals(1 + AutoQueue.BATCH, player.mediaItemCount)
    }
    @Test fun offlineAutoplayUsesOnlyAvailableDownloadsAndLocalImports() {
        val player = QueuePlayer()
        val seed = song("seed", "Seed artist")
        val download = song("download", "Downloaded artist")
        val local = Track("content://audio/local", "Imported song", "Local artist", url = "content://audio/local", durationSeconds = 210, local = true)
        val auto = AutoQueue(player, scope, { error("Offline autoplay must not fetch the catalogue") }, { LibraryState() },
            { Preferences() }, { track, from -> item(track, from) }, online = { false }, offline = { listOf(download, local) })
        player.setMediaItems(listOf(item(seed)), 0, 0); player.play()
        auto.onTransition(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED); idle()
        assertEquals(setOf(seed.id, download.id, local.id), player.items().map { it.mediaId }.toSet())
    }
    @Test fun sessionChangesKeepCurrentAndManualQueueEntriesAndMoodUsesTheInitialSeed() {
        val (player, auto) = setUp(listOf(song("seed", "Seed band")))
        val current = player.getMediaItemAt(1).toTrack()
        player.seekTo(1, 0)
        val manual = song("manual", "My artist")
        player.addMediaItem(2, item(manual)); fetched.clear()
        auto.setMode(SessionMode.KEEP_MOOD); idle()
        assertEquals(current.id, player.currentMediaItem?.mediaId)
        assertEquals(manual.id, player.getMediaItemAt(2).mediaId)
        assertFalse(player.getMediaItemAt(2).isAuto)
        assertEquals("seed", fetched.first()); assertEquals(SessionMode.KEEP_MOOD, auto.mode)
    }

    /** Just enough of a player to hold, add, remove and move through a queue. */
    private class QueuePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var items = listOf<MediaItem>()
        private var uid = 0
        private var state = State.Builder().setAvailableCommands(Player.Commands.Builder().addAllCommands().build()).build()
        override fun getState() = state
        private fun update(block: State.Builder.() -> Unit): ListenableFuture<*> {
            state = state.buildUpon().apply(block).build(); invalidateState(); return Futures.immediateVoidFuture()
        }
        private fun State.Builder.playlist(list: List<MediaItem>) { items = list; setPlaylist(list.map { MediaItemData.Builder("${it.mediaId}#${uid++}").setMediaItem(it).build() }) }
        override fun handleSetMediaItems(list: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) = update {
            playlist(list.toList()); setCurrentMediaItemIndex(startIndex.coerceAtLeast(0))
        }
        override fun handleAddMediaItems(index: Int, list: MutableList<MediaItem>) = update {
            playlist(items.toMutableList().apply { addAll(index.coerceAtMost(size), list) })
        }
        override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int) = update {
            val current = state.currentMediaItemIndex
            playlist(items.filterIndexed { index, _ -> index !in fromIndex until toIndex })
            if (current >= toIndex) setCurrentMediaItemIndex(current - (toIndex - fromIndex))
        }
        override fun handlePrepare() = update { setPlaybackState(Player.STATE_READY) }
        override fun handleSetPlayWhenReady(playWhenReady: Boolean) = update { setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) }
        override fun handleSetRepeatMode(mode: Int) = update { setRepeatMode(mode) }
        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = update { setCurrentMediaItemIndex(mediaItemIndex) }
    }
}
