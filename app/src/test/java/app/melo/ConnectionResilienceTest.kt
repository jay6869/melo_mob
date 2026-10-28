@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo

import android.app.Application
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.*
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.ContentMetadataMutations
import app.melo.data.*
import app.melo.playback.*
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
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
class ConnectionResilienceTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val network = MutableStateFlow(NetworkStatus(false))
    private val failure = PlaybackException("temporary network failure", java.net.UnknownHostException("offline"), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
    @After fun close() { scope.cancel() }
    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun reconnectRetriesTheSameTrackAtTheSamePosition() {
        val player = RecoveryPlayer(); player.play()
        val recovery = ConnectionRecovery(player, network, scope); idle()
        assertTrue(recovery.onError(failure)); idle(10_000); assertEquals(0, player.preparations)
        network.value = NetworkStatus(true, false, "wifi"); idle(800)
        assertEquals(1, player.preparations)
        assertEquals("song", player.currentMediaItem?.mediaId); assertEquals(42_000L, player.currentPosition)
        assertTrue(player.playWhenReady)
    }
    @Test fun aUserPauseOrChangedTrackCancelsAutomaticRecovery() {
        network.value = NetworkStatus(true, false, "wifi")
        val player = RecoveryPlayer(); player.play()
        val recovery = ConnectionRecovery(player, network, scope); idle()
        recovery.onError(failure); player.pause(); recovery.paused(); idle(20_000)
        assertEquals(0, player.preparations); assertFalse(player.playWhenReady)
        player.play(); recovery.onError(failure); recovery.reset(); idle(20_000)
        assertEquals(0, player.preparations)
    }
    @Test fun unstableOnlineConnectionsHaveABoundedRetryBudgetAndReconnectCanRecover() {
        network.value = NetworkStatus(true, false, "wifi")
        val player = RecoveryPlayer(); player.play()
        val recovery = ConnectionRecovery(player, network, scope); idle()
        repeat(5) { player.fail(); recovery.onError(failure); idle(20_000) }
        assertEquals(3, player.preparations)
        network.value = NetworkStatus(false); idle()
        network.value = NetworkStatus(true, true, "mobile"); idle(800)
        assertEquals(4, player.preparations)
    }
    @Test fun permanentFailuresAreNotTreatedAsConnectionDrops() {
        assertFalse(ConnectionErrors.transient(PlaybackException("bad file", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)))
        assertTrue(ConnectionErrors.transient(java.net.SocketTimeoutException("slow network")))
        assertFalse(PlaybackService.skippable(failure))
    }
    @Test fun completeAudioCachePlaysOfflineWithoutResolvingASignedUrl() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = LibraryStore(context)
        val engine = AudioEngine(context, okhttp3.OkHttpClient(), store, SourceInfoStore())
        engine.online = { false }
        val track = Track("cached", "Cached recording", "Artist", url = "https://music.youtube.com/watch?v=abcdefghijk")
        val key = "${AudioEngine.cacheKey(track.url, true)}|test-format"
        val bytes = ByteArray(8192) { (it % 251).toByte() }
        val cache = engine.cache
        val hole = cache.startReadWrite(key, 0, bytes.size.toLong())
        val file = cache.startFile(key, 0, bytes.size.toLong()); file.writeBytes(bytes)
        cache.commitFile(file, bytes.size.toLong()); cache.releaseHoleSpan(hole)
        val metadata = ContentMetadataMutations(); ContentMetadataMutations.setContentLength(metadata, bytes.size.toLong())
        cache.applyContentMetadataMutations(key, metadata)
        assertEquals(key, engine.completeCachedKey(track.url, true))
        val source = engine.dataSourceFactory.createDataSource()
        try {
            source.open(DataSpec(engine.mediaItem(track).localConfiguration!!.uri))
            val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(2048)
            while (true) { val count = source.read(buffer, 0, buffer.size); if (count == C.RESULT_END_OF_INPUT) break; output.write(buffer, 0, count) }
            assertArrayEquals(bytes, output.toByteArray())
            source.close()
            engine.online = { true }
            val onlineSource = engine.dataSourceFactory.createDataSource()
            try {
                onlineSource.open(DataSpec(engine.mediaItem(track).localConfiguration!!.uri))
                assertTrue(onlineSource.read(buffer, 0, buffer.size) > 0)
                assertTrue("A complete cache should bypass source extraction even online", engine.stats().endsWith("0 source lookups"))
            } finally { onlineSource.close() }
            ContentMetadataMutations.setContentLength(metadata, bytes.size * 2L); cache.applyContentMetadataMutations(key, metadata)
            assertNull("A partial cache entry must not be advertised as offline-ready", engine.completeCachedKey(track.url, true))
        } finally { source.close(); cache.release(); store.close() }
    }
    private class RecoveryPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        var preparations = 0
        private var state = State.Builder().setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(MediaItemData.Builder("song").setMediaItem(MediaItem.Builder().setMediaId("song")
                .setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply { putString("source", "https://music.youtube.com/watch?v=abcdefghijk") }).build()).build())
                .setDurationUs(180_000_000).setIsSeekable(true).build()))
            .setCurrentMediaItemIndex(0).setContentPositionMs(42_000).build()
        override fun getState() = state
        fun fail() { state = state.buildUpon().setPlaybackState(Player.STATE_IDLE).build(); invalidateState() }
        override fun handlePrepare(): ListenableFuture<*> {
            preparations++; state = state.buildUpon().setPlaybackState(Player.STATE_BUFFERING).build(); invalidateState()
            return Futures.immediateVoidFuture()
        }
        override fun handleSetPlayWhenReady(ready: Boolean): ListenableFuture<*> {
            state = state.buildUpon().setPlayWhenReady(ready, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).build(); invalidateState()
            return Futures.immediateVoidFuture()
        }
    }
}
