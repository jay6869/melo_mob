package app.melo

import android.app.Application
import app.melo.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LibraryPersistenceTest {
    @Test fun databaseUpgradeKeepsTheExistingLibrary() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val original = LibraryStore(context)
        val track = Track("legacy", "Saved song", "Artist")
        original.toggleLike(track); original.createPlaylist("Existing playlist", track)
        original.writableDatabase.execSQL("DROP TABLE listening")
        original.writableDatabase.execSQL("DROP TABLE feedback")
        original.writableDatabase.version = 1
        original.close()
        val upgraded = LibraryStore(context); upgraded.load()
        assertEquals(listOf(track), upgraded.state.value.liked)
        assertEquals(listOf(track), upgraded.state.value.playlists.single().tracks)
        upgraded.recordListening(track, 20_000, false, false)
        assertEquals(1, upgraded.state.value.listening[track.id]?.plays)
        upgraded.close()
    }
    @Test fun listeningFeedbackAndAudioSettingsSurviveReopening() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = LibraryStore(context)
        val track = Track("discovery", "Song", "Artist", durationSeconds = 180)
        store.recordListening(track, 100_000, false, true)
        store.recordListening(track, 10_000, true, false)
        store.dismiss(track)
        val audio = AudioSettings(true, listOf(1, 2, 3, 2, 1), 4, true, 1.2f, true, 5f)
        store.setPreferences(store.preferences.value.copy(audio = audio, discovery = .9f))
        store.close()
        val reopened = LibraryStore(context); reopened.load()
        val stats = reopened.state.value.listening.getValue(track.id)
        assertEquals(2, stats.plays); assertEquals(1, stats.replays); assertEquals(1, stats.skips)
        assertEquals(110_000L, stats.listenedMs); assertEquals(1, stats.completions)
        assertTrue(track.id in reopened.state.value.dismissed)
        assertEquals(audio, reopened.preferences.value.audio); assertEquals(.9f, reopened.preferences.value.discovery)
        reopened.resetFeedback(); assertTrue(reopened.state.value.dismissed.isEmpty())
        reopened.close()
    }

    @Test fun lyricsImportAndTimingPersistWithoutNetwork() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val repository = LyricsRepository(context, okhttp3.OkHttpClient())
        repository.import("lyric-song", "[00:01.000]First synthetic line\n[00:02.250]Second synthetic line")
        repository.offset("lyric-song", 500)
        val restored = LyricsRepository(context, okhttp3.OkHttpClient()).load(Track("lyric-song", "Song", "Artist"))
        assertEquals(500L, restored.offsetMs); assertEquals(2, restored.lines.size)
        assertEquals("Imported file", restored.source)
        assertEquals(1, restored.activeLine(1750))
    }

    @Test fun selectedThemeSurvivesReopeningAndPreservesPlaybackPreferences() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        ThemeMode.entries.forEach { mode ->
            val store = LibraryStore(context)
            store.setPreferences(store.preferences.value.copy(preload = false, highQuality = false, themeMode = mode))
            store.close()
            val reopened = LibraryStore(context)
            assertEquals(mode, reopened.preferences.value.themeMode)
            assertFalse(reopened.preferences.value.preload)
            assertFalse(reopened.preferences.value.highQuality)
            reopened.close()
        }
    }

    @Test fun likesPlaylistsAndLocalFilesSurviveReopening() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = LibraryStore(context)
        val track = Track("content://audio/1", "Morning", "Artist", durationSeconds = 180, local = true)
        store.addLocal(listOf(track)); store.toggleLike(track); store.recordPlay(track)
        store.createPlaylist("Slow mornings")
        val id = store.state.value.playlists.single().id
        store.addToPlaylist(id, track); store.addToPlaylist(id, track)
        store.close()
        val reopened = LibraryStore(context)
        reopened.load()
        assertEquals(track, reopened.state.value.liked.single())
        assertEquals(track, reopened.state.value.local.single())
        assertEquals(track, reopened.state.value.history.single())
        assertEquals(listOf(track), reopened.state.value.playlists.single().tracks)
        reopened.clearHistory()
        assertTrue(reopened.state.value.history.isEmpty())
        assertEquals(1, reopened.state.value.liked.size)
        assertEquals(1, reopened.state.value.playlists.single().tracks.size)
        reopened.close()
    }
    @Test fun playlistRemovalDoesNotRemoveLikedTrack() = runBlocking {
        val store = LibraryStore(RuntimeEnvironment.getApplication())
        val track = Track("song", "Song", "Artist")
        store.toggleLike(track); store.createPlaylist("Test")
        val id = store.state.value.playlists.single().id
        store.addToPlaylist(id, track); store.removeFromPlaylist(id, track); store.deletePlaylist(id)
        assertTrue(store.state.value.playlists.isEmpty())
        assertEquals(listOf(track), store.state.value.liked)
        store.close()
    }
    @Test fun queueRestoresTrackPositionAndModes() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val queue = SavedQueue(listOf(Track("a", "First", "Artist"), Track("b", "Second", "Artist")), 1, 42_000, true, 2)
        QueueStore(context).save(queue)
        assertEquals(queue, QueueStore(context).read())
    }
}
