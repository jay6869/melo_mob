package app.melo

import android.app.Application
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import app.melo.data.*
import app.melo.playback.*
import app.melo.ui.PlaybackQueueSnapshot
import app.melo.ui.PlaybackState
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlaybackOriginTest {
    @Test fun collectionIdentitySurvivesQueuePersistenceAndMediaSessionMetadata() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = LibraryStore(context)
        val engine = AudioEngine(context, okhttp3.OkHttpClient(), store, SourceInfoStore())
        val origins = listOf(
            PlaybackOrigin("An album", collection = Track("album-id", "An album", "Artist", "https://example.test/cover", url = "https://example.test/album", kind = ItemKind.ALBUM)),
            PlaybackOrigin("Remote playlist", collection = Track("remote-id", "Remote playlist", "Curator", url = "https://example.test/playlist", kind = ItemKind.PLAYLIST)),
            PlaybackOrigin("Saved playlist", playlistId = 42), PlaybackOrigin("Daily mix", mix = DiscoveryKind.DAILY), null)
        val tracks = origins.indices.map { Track("song-$it", "Song $it", "Artist") }
        val queue = SavedQueue(tracks, 2, 42_000, true, 2, origins)
        QueueStore(context).save(queue)
        val restored = QueueStore(context).read()!!
        assertEquals(queue, restored)
        restored.tracks.forEachIndexed { index, track -> assertEquals(origins[index], engine.mediaItem(track, origin = restored.origins[index]).playbackOrigin) }
        store.close()
    }

    @Test fun oldQueuesAndMalformedOriginsRemainPlayableWithoutAnInventedLink() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val old = SavedQueue(listOf(Track("old-song", "An existing queue", "Artist")), 0, 1_000, false, 0)
        QueueStore(context).save(old)
        assertEquals(old, QueueStore(context).read())
        assertNull(PlaybackOrigin.fromJson(JSONObject().put("title", "A label without an identity")))
        val bad = MediaItem.Builder().setMediaId("bad").setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply { putString("playbackOrigin", "broken") }).build()).build()
        assertNull(bad.playbackOrigin)
        val origin = PlaybackOrigin("The original playlist", playlistId = 8)
        assertNull(PlaybackState(index = 0, auto = listOf(true), origins = listOf(origin)).origin)
    }

    @Test fun queueSnapshotReadsEachEntryOnceAndSharesDecodedCollectionIdentity() {
        val origin = PlaybackOrigin("One collection", playlistId = 6)
        val items = (0..99).map { index -> MediaItem.Builder().setMediaId("song-$index").setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply {
            putString("playbackOrigin", origin.toJson().toString()); putString("source", "song-$index")
        }).build()).build() }
        var reads = 0
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args -> when (method.name) {
            "getMediaItemCount" -> items.size
            "getMediaItemAt" -> items[args!![0] as Int].also { reads++ }
            else -> error("Unexpected player read: ${method.name}")
        } } as Player
        val snapshot = PlaybackQueueSnapshot.read(player)
        assertEquals(100, reads); assertEquals(100, snapshot.tracks.size)
        assertEquals(origin, snapshot.origins.first())
        assertSame(snapshot.origins.first(), snapshot.origins.last())
    }
}
