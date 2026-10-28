@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo

import android.app.Application
import android.os.Looper
import androidx.media3.common.*
import app.melo.data.AudioSettings
import app.melo.playback.CrossfadePlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CrossfadePlayerTest {
    @Test fun overlapsPreparedTracksAndKeepsLogicalQueue() {
        val first = Deck(); val decks = mutableListOf<Deck>()
        val player = CrossfadePlayer(RuntimeEnvironment.getApplication(), first, { Deck().also(decks::add) }) { AudioSettings(crossfadeSeconds = 5f) }
        player.setMediaItems(listOf(song("a"), song("b")), 0, 0); player.prepare(); player.play()
        first.position(26_000); advance(500)
        assertEquals("b", player.currentMediaItem?.mediaId)
        assertEquals(2, player.mediaItemCount); assertEquals(1, player.currentMediaItemIndex)
        assertFalse(first.released)
        val second = decks.single()
        val remaining = first.duration - first.currentPosition
        val start = second.currentPosition
        second.position(start + remaining / 2); advance(50)
        assertEquals(.5f, first.volume, .05f); assertEquals(.5f, second.volume, .05f)
        second.position(start + remaining + 100); advance(50)
        assertTrue(first.released); assertEquals(1f, second.volume, .001f)
        player.release(); assertTrue(second.released)
    }
    @Test fun pauseDuringFadeReleasesTailAndRestoresVolume() {
        val first = Deck(); val decks = mutableListOf<Deck>()
        val player = CrossfadePlayer(RuntimeEnvironment.getApplication(), first, { Deck().also(decks::add) }) { AudioSettings(crossfadeSeconds = 5f) }
        player.setMediaItems(listOf(song("a"), song("b")), 0, 0); player.prepare(); player.play()
        first.position(26_000); advance(500)
        player.pause()
        assertTrue(first.released); assertFalse(player.playWhenReady)
        assertEquals(1f, decks.single().volume, .001f)
        player.release()
    }
    @Test fun unreadyNextTrackNeverInterruptsCurrentSongAndSeekCancelsPreparation() {
        val first = Deck(); val decks = mutableListOf<Deck>()
        val player = CrossfadePlayer(RuntimeEnvironment.getApplication(), first, { Deck(false).also(decks::add) }) { AudioSettings(crossfadeSeconds = 5f) }
        player.setMediaItems(listOf(song("a"), song("b")), 0, 0); player.prepare(); player.play()
        first.position(26_000); advance(500)
        assertEquals("a", player.currentMediaItem?.mediaId)
        assertEquals(1f, first.volume, .001f)
        player.seekTo(1_000)
        assertTrue(decks.single().released); assertEquals(1_000L, player.currentPosition)
        player.release()
    }
    @Test fun repeatOneAndDisabledCrossfadeDoNotAllocateSecondDecoder() {
        val first = Deck(); var allocations = 0
        var audio = AudioSettings(crossfadeSeconds = 5f)
        val player = CrossfadePlayer(RuntimeEnvironment.getApplication(), first, { allocations++; Deck() }) { audio }
        player.setMediaItems(listOf(song("a"), song("b")), 0, 0); player.prepare(); player.repeatMode = Player.REPEAT_MODE_ONE; player.play()
        first.position(28_000); advance(500); assertEquals(0, allocations)
        player.repeatMode = Player.REPEAT_MODE_OFF; audio = audio.copy(crossfadeSeconds = 0f)
        advance(500); assertEquals(0, allocations)
        player.release()
    }
    @Test fun nativeTransitionToLastItemReleasesUnusedPreparedDecoder() {
        val first = Deck(); val decks = mutableListOf<Deck>()
        val player = CrossfadePlayer(RuntimeEnvironment.getApplication(), first, { Deck(false).also(decks::add) }) { AudioSettings(crossfadeSeconds = 5f) }
        player.setMediaItems(listOf(song("a"), song("b")), 0, 0); player.prepare(); player.play()
        first.position(26_000); advance(500)
        first.index(1); advance(100)
        assertTrue(decks.single().released)
        assertEquals("b", player.currentMediaItem?.mediaId)
        player.release()
    }
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun song(id: String) = MediaItem.Builder().setMediaId(id).setUri("https://example.test/$id").build()

    private class Deck(private val readyOnPrepare: Boolean = true) : SimpleBasePlayer(Looper.getMainLooper()) {
        var released = false
        private var state = State.Builder().setAvailableCommands(Player.Commands.Builder().addAllCommands().build()).build()
        override fun getState() = state
        fun position(ms: Long) { state = state.buildUpon().setContentPositionMs(ms).build(); invalidateState() }
        fun index(index: Int) { state = state.buildUpon().setCurrentMediaItemIndex(index).setContentPositionMs(0).build(); invalidateState() }
        private fun update(block: State.Builder.() -> Unit): ListenableFuture<*> {
            state = state.buildUpon().apply(block).build(); invalidateState(); return Futures.immediateVoidFuture()
        }
        override fun handleSetMediaItems(items: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> = update {
            setPlaylist(items.map { MediaItemData.Builder(it.mediaId).setMediaItem(it).setDurationUs(30_000_000).setIsSeekable(true).build() })
            setCurrentMediaItemIndex(startIndex.coerceAtLeast(0)); setContentPositionMs(startPositionMs.coerceAtLeast(0))
        }
        override fun handlePrepare() = update { setPlaybackState(if (readyOnPrepare) Player.STATE_READY else Player.STATE_BUFFERING) }
        override fun handleSetPlayWhenReady(playWhenReady: Boolean) = update { setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) }
        override fun handleSetVolume(volume: Float, flags: Int) = update { setVolume(volume) }
        override fun handleSetRepeatMode(mode: Int) = update { setRepeatMode(mode) }
        override fun handleSetShuffleModeEnabled(enabled: Boolean) = update { setShuffleModeEnabled(enabled) }
        override fun handleSetPlaybackParameters(parameters: PlaybackParameters) = update { setPlaybackParameters(parameters) }
        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int) = update {
            setCurrentMediaItemIndex(mediaItemIndex); setContentPositionMs(positionMs.coerceAtLeast(0)); setPositionDiscontinuity(Player.DISCONTINUITY_REASON_SEEK, positionMs.coerceAtLeast(0))
        }
        override fun handleRelease(): ListenableFuture<*> { released = true; return Futures.immediateVoidFuture() }
    }
}
