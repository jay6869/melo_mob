@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo

import android.app.Application
import android.net.Uri
import androidx.media3.datasource.DataSpec
import app.melo.data.*
import app.melo.playback.AudioEngine
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DownloadsTest {
    private val scopes = mutableListOf<CoroutineScope>()
    private val track = Track("https://music.youtube.com/watch?v=aaaaaaaaaaa", "Synthetic test song", "Test artist", durationSeconds = 180)
    private val context get() = RuntimeEnvironment.getApplication()
    private val folder get() = File(context.filesDir, "test-downloads")
    private val journal get() = File(context.filesDir, "test-downloads.json")
    private class Gateway : DownloadGateway {
        val transfers = ConcurrentHashMap<Long, Transfer>()
        val destinations = ConcurrentHashMap<Long, File>()
        val sources = ConcurrentHashMap<Long, DownloadSource>()
        val count = AtomicInteger()
        var broken = false
        override fun enqueue(source: DownloadSource, destination: File, title: String): Long {
            val id = count.incrementAndGet().toLong()
            sources[id] = source; destinations[id] = destination; transfers[id] = Transfer(DownloadStatus.DOWNLOADING, 2, 10)
            return id
        }
        override fun query(ids: List<Long>): Map<Long, Transfer> {
            if (broken) error("System download service temporarily unavailable")
            return transfers.filterKeys { it in ids }
        }
        override fun remove(id: Long) { transfers.remove(id); destinations.remove(id)?.delete() }
        fun complete(id: Long, bytes: ByteArray) {
            destinations.getValue(id).writeBytes(bytes)
            transfers[id] = Transfer(DownloadStatus.COMPLETE, bytes.size.toLong(), bytes.size.toLong())
        }
    }
    private suspend fun repository(gateway: Gateway, resolve: suspend (Track) -> DownloadSource = {
        DownloadSource("https://example.org/audio.m4a", "m4a", "audio/mp4")
    }): DownloadRepository {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return DownloadRepository(folder, journal, gateway, resolve, scope).also { it.awaitLoaded() }
    }
    @After fun close() = runBlocking { scopes.forEach { it.coroutineContext.job.cancelAndJoin() } }

    @Test fun onlyCompletedNonemptyFilesCanPlayAndAliasesDoNotDownloadTwice() = runBlocking {
        val gateway = Gateway(); val repo = repository(gateway)
        repo.enqueue(track); repo.refresh()
        assertEquals(DownloadStatus.DOWNLOADING, repo.state.value.single().status)
        assertNull(repo.localUri(track.url))
        repo.enqueue(track.copy(id = "https://www.youtube.com/watch?v=aaaaaaaaaaa"))
        assertEquals(1, gateway.count.get())
        gateway.complete(1, "synthetic audio bytes".toByteArray()); repo.refresh()
        assertEquals(Uri.fromFile(gateway.destinations.getValue(1)), repo.localUri(track.url))
        assertNotNull(repo.localUri("https://www.youtube.com/watch?v=aaaaaaaaaaa"))
        scopes.last().coroutineContext.job.cancelAndJoin()
        val reopened = repository(gateway)
        assertEquals(DownloadStatus.COMPLETE, reopened.state.value.single().status)
        assertNotNull(reopened.localUri(track.url))
    }
    @Test fun unfinishedSystemTransfersAreRecoveredAfterRestartAndRemovedCleanly() = runBlocking {
        val gateway = Gateway(); val repo = repository(gateway); repo.enqueue(track)
        scopes.last().coroutineContext.job.cancelAndJoin()
        gateway.complete(1, byteArrayOf(1, 2, 3))
        val reopened = repository(gateway)
        assertNotNull(reopened.localUri(track.url))
        val file = gateway.destinations.getValue(1)
        reopened.remove(reopened.state.value.single())
        assertTrue(reopened.state.value.isEmpty()); assertFalse(file.exists()); assertTrue(gateway.transfers.isEmpty())
    }
    @Test fun failedDownloadsRetryWithAFreshSourceAndMissingFilesBecomeRetryable() = runBlocking {
        val gateway = Gateway(); val resolves = AtomicInteger()
        val repo = repository(gateway) { DownloadSource("https://example.org/${resolves.incrementAndGet()}", "webm", "audio/webm") }
        repo.enqueue(track)
        gateway.transfers[1] = Transfer(DownloadStatus.FAILED, message = "Expired link"); repo.refresh()
        assertEquals("Expired link", repo.state.value.single().message)
        repo.enqueue(track)
        assertEquals("https://example.org/2", gateway.sources[2]?.url)
        gateway.complete(2, byteArrayOf(1, 2)); repo.refresh()
        gateway.destinations.getValue(2).delete(); repo.refresh()
        assertEquals(DownloadStatus.FAILED, repo.state.value.single().status)
        assertNull(repo.localUri(track.url))
    }
    @Test fun cancellingDuringResolutionCannotCreateAnOrphanOrOverwriteARetry() = runBlocking {
        val gateway = Gateway(); val started = CompletableDeferred<Unit>(); val resume = CompletableDeferred<Unit>(); val calls = AtomicInteger()
        val repo = repository(gateway) {
            val number = calls.incrementAndGet()
            if (number == 1) { started.complete(Unit); resume.await() }
            DownloadSource("https://example.org/$number", "m4a", "audio/mp4")
        }
        val first = launch(Dispatchers.IO) { repo.enqueue(track) }
        started.await(); repo.remove(repo.state.value.single()); repo.enqueue(track)
        resume.complete(Unit); first.join()
        assertEquals(1, gateway.count.get()); assertEquals("https://example.org/2", gateway.sources[1]?.url)
        assertEquals(1L, repo.state.value.single().managerId)
    }
    @Test fun aBrokenSystemQueryDoesNotCrashLoadingAndJournalPathsCannotEscapeStorage() = runBlocking {
        val outside = File(context.filesDir, "keep-this-file").apply { writeText("keep") }
        journal.writeText(JSONArray().put(JSONObject().put("id", track.id).put("title", track.title).put("artist", track.artist)
            .put("url", track.url).put("path", outside.absolutePath).put("token", "unsafe").put("status", "COMPLETE")).toString())
        val repo = repository(Gateway().apply { broken = true })
        assertTrue(repo.state.value.isEmpty()); assertEquals("keep", outside.readText())
    }
    @Test fun playbackReadsTheSavedBytesWithoutResolvingAnOnlineSource() = runBlocking {
        val gateway = Gateway(); val repo = repository(gateway); repo.enqueue(track)
        val bytes = "synthetic local bytes".toByteArray(); gateway.complete(1, bytes); repo.refresh()
        val library = LibraryStore(context)
        val engine = AudioEngine(context, OkHttpClient(), library, SourceInfoStore()).apply { downloaded = repo::localUri }
        val source = engine.dataSourceFactory.createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(engine.mediaItem(track).localConfiguration!!.uri).build())
            val result = ByteArray(bytes.size)
            assertEquals(bytes.size, source.read(result, 0, result.size)); assertArrayEquals(bytes, result)
        } finally { source.close(); engine.cache.release(); library.close() }
    }
    @Test fun queueCapsTransfersAndDefersSourceResolutionUntilASlotOpens() = runBlocking {
        val gateway = Gateway(); val calls = AtomicInteger()
        val repo = repository(gateway) { calls.incrementAndGet(); DownloadSource("https://example.org/audio", "m4a", "audio/mp4") }
        val second = track.copy(id = "b", url = "https://music.youtube.com/watch?v=bbbbbbbbbbb")
        val third = track.copy(id = "c", url = "https://music.youtube.com/watch?v=ccccccccccc")
        repo.enqueue(track); repo.enqueue(second); repo.enqueue(third)
        assertEquals(DownloadRepository.MAX_CONCURRENT, gateway.count.get()); assertEquals(2, calls.get())
        assertEquals(-1L, repo.find(third)?.managerId)
        gateway.complete(1, byteArrayOf(1, 2)); repo.refresh()
        assertEquals(3, gateway.count.get()); assertEquals(3, calls.get()); assertEquals(3L, repo.find(third)?.managerId)
    }
    @Test fun expiredLinksBackOffAndRetryOnlyTwiceWithFreshSources() = runBlocking {
        val gateway = Gateway(); val invalidations = AtomicInteger(); val clock = java.util.concurrent.atomic.AtomicLong(100_000)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        val repo = DownloadRepository(folder, journal, gateway, { DownloadSource("https://example.org/audio", "m4a", "audio/mp4") },
            scope, { invalidations.incrementAndGet() }, clock::get)
        repo.awaitLoaded(); repo.enqueue(track)
        gateway.transfers[1] = Transfer(DownloadStatus.FAILED, message = "Expired", retryable = true); repo.refresh()
        assertEquals(DownloadStatus.QUEUED, repo.state.value.single().status); assertEquals(1, gateway.count.get())
        clock.addAndGet(4_999); repo.refresh(); assertEquals(1, gateway.count.get())
        clock.incrementAndGet(); repo.refresh(); assertEquals(2, gateway.count.get()); assertEquals(1, invalidations.get())
        gateway.transfers[2] = Transfer(DownloadStatus.FAILED, retryable = true); repo.refresh(); clock.addAndGet(10_000); repo.refresh()
        assertEquals(3, gateway.count.get()); assertEquals(2, invalidations.get())
        gateway.transfers[3] = Transfer(DownloadStatus.FAILED, retryable = true); repo.refresh(); clock.addAndGet(60_000); repo.refresh()
        assertEquals(DownloadStatus.FAILED, repo.state.value.single().status); assertEquals(3, gateway.count.get())
    }
    @Test fun progressPollingDoesNotRecheckEveryCompletedFile() = runBlocking {
        val gateway = Gateway(); val repo = repository(gateway); repo.enqueue(track)
        gateway.complete(1, byteArrayOf(1, 2)); repo.refresh()
        gateway.destinations.getValue(1).delete(); repo.refresh(verifyFiles = false)
        assertEquals(DownloadStatus.COMPLETE, repo.state.value.single().status)
        assertNull(repo.localUri(track.url))
        repo.refresh(); assertEquals(DownloadStatus.FAILED, repo.state.value.single().status)
    }
    @Test fun aFailedPreparationImmediatelyFreesItsSlotForTheNextSong() = runBlocking {
        val gateway = Gateway(); val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val repo = repository(gateway) { song ->
            if (song.id == track.id) { started.complete(Unit); release.await(); throw java.io.IOException("Unavailable") }
            DownloadSource("https://example.org/audio", "m4a", "audio/mp4")
        }
        val preparing = launch(Dispatchers.IO) { repo.enqueue(track) }; started.await()
        repo.enqueue(track.copy(id = "b", url = "b")); val third = track.copy(id = "c", url = "c")
        repo.enqueue(third); assertEquals(-1L, repo.find(third)?.managerId)
        release.complete(Unit); preparing.join()
        withTimeout(1_000) { while ((repo.find(third)?.managerId ?: -1) < 0) delay(10) }
        assertEquals(2, gateway.count.get())
    }
}
