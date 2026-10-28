package app.melo.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

enum class DownloadStatus { QUEUED, DOWNLOADING, PAUSED, COMPLETE, FAILED }
data class DownloadSource(val url: String, val extension: String, val mimeType: String)
data class Transfer(val status: DownloadStatus, val bytes: Long = 0, val total: Long = -1, val message: String = "", val retryable: Boolean = false)
data class DownloadEntry(
    val track: Track, val token: String = UUID.randomUUID().toString(), val managerId: Long = -1,
    val path: String = "", val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytes: Long = 0, val total: Long = -1, val message: String = "",
    val attempts: Int = 0, val retryAt: Long = 0, val freshSource: Boolean = false
) {
    val key: String get() = SongIdentity.videoKey(track.id)
    val active: Boolean get() = status in setOf(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED)
}

interface DownloadGateway {
    fun enqueue(source: DownloadSource, destination: File, title: String): Long
    fun query(ids: List<Long>): Map<Long, Transfer>
    fun remove(id: Long)
}

/** Android owns active transfers, including notifications, network waits and process restarts. */
class AndroidDownloadGateway(private val context: Context) : DownloadGateway {
    private val manager = context.getSystemService(DownloadManager::class.java)
    override fun enqueue(source: DownloadSource, destination: File, title: String): Long {
        val request = DownloadManager.Request(Uri.parse(source.url)).setTitle(title).setDescription("Saving audio for offline listening")
            .setMimeType(source.mimeType).addRequestHeader("User-Agent", ExtractorDownloader.USER_AGENT)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        if (Build.VERSION.SDK_INT >= 29) request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Melo/${destination.name}")
        else request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MUSIC, "offline/${destination.name}")
        return manager.enqueue(request)
    }
    override fun query(ids: List<Long>): Map<Long, Transfer> {
        if (ids.isEmpty()) return emptyMap()
        return manager.query(DownloadManager.Query().setFilterById(*ids.toLongArray())).use { cursor -> buildMap {
            while (cursor.moveToNext()) {
                val status = when (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                    DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.COMPLETE
                    DownloadManager.STATUS_FAILED -> DownloadStatus.FAILED
                    DownloadManager.STATUS_PAUSED -> DownloadStatus.PAUSED
                    DownloadManager.STATUS_RUNNING -> DownloadStatus.DOWNLOADING
                    else -> DownloadStatus.QUEUED
                }
                val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                val message = when {
                    status == DownloadStatus.PAUSED -> "Waiting for a connection"
                    status != DownloadStatus.FAILED -> ""
                    reason == DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Not enough storage. Free some space and retry."
                    reason in setOf(403, 410) -> "The audio link expired. Retry to get a fresh one."
                    else -> "Download couldn't finish. Check your connection and retry."
                }
                put(cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)), Transfer(status,
                    cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)), message,
                    reason in setOf(403, 410, DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_CANNOT_RESUME) || reason in 500..599))
            }
        } }
    }
    override fun remove(id: Long) { manager.remove(id) }
}

/** A durable journal separate from the evictable playback cache. Only completed files are playable. */
class DownloadRepository(
    private val folder: File,
    journal: File,
    private val gateway: DownloadGateway,
    private val resolve: suspend (Track) -> DownloadSource,
    private val scope: CoroutineScope,
    private val invalidate: (Track) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis
) {
    private val journal = AtomicFile(journal)
    private val lock = Mutex()
    private val mutableState = MutableStateFlow<List<DownloadEntry>>(emptyList())
    val state = mutableState.asStateFlow()
    private val resolving = mutableSetOf<String>()
    @Volatile private var lookup: Map<String, DownloadEntry> = emptyMap()
    private val ready = scope.launch(Dispatchers.IO) {
        lock.withLock {
            mutableState.value = read().map { entry ->
                if (entry.active && entry.managerId < 0) entry.copy(retryAt = entry.retryAt.coerceAtMost(now() + 60_000)) else entry
            }
            index(mutableState.value)
        }
        try { refresh(startPending = false) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* A system query must not prevent startup. */ }
        if (mutableState.value.any { it.active && it.managerId < 0 }) scheduleQueued()
        scope.launch(Dispatchers.IO) {
            combine(state.map { entries -> entries.any { it.active } }.distinctUntilChanged(),
                mutableState.subscriptionCount.map { it > 1 }.distinctUntilChanged()) { active, visible -> active to visible }
                .collectLatest { (active, visible) ->
                if (active) while (isActive) {
                    delay(if (visible) 1_500 else 8_000)
                    try { refresh(verifyFiles = false) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* Retry the system query on the next tick. */ }
                }
            }
        }
    }

    suspend fun awaitLoaded() { ready.join() }
    suspend fun enqueue(track: Track) {
        require(track.kind == ItemKind.SONG && !track.local) { "This song is already on your device." }
        ready.join()
        withContext(Dispatchers.IO) {
            var entry = DownloadEntry(track)
            val accepted = lock.withLock {
                val existing = mutableState.value.find { it.key == entry.key }
                if (existing?.active == true || existing?.let { playable(it) != null } == true) false else {
                    existing?.let(::removeFile)
                    entry = entry.copy(freshSource = existing != null)
                    publish(mutableState.value.filterNot { it.key == entry.key } + entry); true
                }
            }
            if (!accepted) return@withContext
            startQueued()
        }
    }

    private suspend fun startQueued() = coroutineScope {
        val claimed = lock.withLock {
            val assigned = mutableState.value.filter { it.active && it.managerId >= 0 }.map { it.token }.toSet()
            val slots = (MAX_CONCURRENT - assigned.size - resolving.count { it !in assigned }).coerceAtLeast(0)
            mutableState.value.filter { it.active && it.managerId < 0 && it.token !in resolving && it.retryAt <= now() }
                .take(slots).also { entries -> resolving.addAll(entries.map { it.token }) }
        }
        claimed.map { entry -> async(Dispatchers.IO) { start(entry) } }.awaitAll()
        Unit
    }
    private fun scheduleQueued() {
        scope.launch(Dispatchers.IO) {
            try { startQueued() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: java.io.IOException) { /* The visible failure can be retried when storage is writable again. */ }
        }
    }

    private suspend fun start(entry: DownloadEntry) {
            val track = entry.track
            try {
                if (entry.freshSource) invalidate(track)
                val source = resolve(track)
                require(Uri.parse(source.url).scheme == "https") { "This audio source doesn't support downloading." }
                val extension = source.extension.takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) } ?: "audio"
                // DownloadManager can create its public destination through the system provider.
                if (!folder.isDirectory) folder.mkdirs()
                val name = MessageDigest.getInstance("SHA-256").digest(entry.key.toByteArray()).joinToString("") { "%02x".format(it) }
                val title = track.title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().trim('.').take(70).ifBlank { "Audio" }
                val destination = File(folder, "$title-$name.$extension")
                lock.withLock {
                    if (mutableState.value.none { it.token == entry.token }) return@withLock
                    if (destination.exists()) check(destination.delete()) { "Couldn't replace the old download." }
                    val id = gateway.enqueue(source, destination, track.title)
                    try { publish(mutableState.value.map { if (it.token == entry.token) entry.copy(managerId = id, path = destination.absolutePath) else it }) }
                    catch (error: Exception) { gateway.remove(id); throw error }
                }
            } catch (cancelled: CancellationException) {
                fail(entry, "Download interrupted. Tap retry."); throw cancelled
            } catch (error: Exception) {
                fail(entry, error.message ?: "Couldn't download this song. Try again.")
            } finally {
                val freedSlot = withContext(NonCancellable) { lock.withLock {
                    resolving.remove(entry.token)
                    mutableState.value.firstOrNull { it.token == entry.token }?.let { !it.active } ?: true
                } }
                if (freedSlot && scope.isActive) scheduleQueued()
            }
    }

    private suspend fun fail(entry: DownloadEntry, message: String) = withContext(NonCancellable) { lock.withLock {
        val failed = mutableState.value.map { if (it.token == entry.token) it.copy(status = DownloadStatus.FAILED, message = message) else it }
        try { publish(failed) } catch (_: java.io.IOException) { index(failed); mutableState.value = failed }
    } }

    suspend fun remove(entry: DownloadEntry) {
        ready.join()
        withContext(Dispatchers.IO) { lock.withLock {
            val current = mutableState.value.find { it.token == entry.token } ?: return@withLock
            removeFile(current)
            publish(mutableState.value.filterNot { it.token == current.token })
        } }
        startQueued()
    }

    suspend fun refresh(verifyFiles: Boolean = true, startPending: Boolean = true) {
        withContext(Dispatchers.IO) { lock.withLock {
        val entries = mutableState.value
        val transfers = gateway.query(entries.filter { it.active && it.managerId >= 0 }.map { it.managerId })
        val updated = entries.map { entry ->
            when {
                verifyFiles && entry.status == DownloadStatus.COMPLETE && playable(entry) == null -> entry.copy(status = DownloadStatus.FAILED, message = "The saved file is missing. Tap retry.")
                !entry.active || entry.managerId < 0 -> entry
                else -> {
                    val transfer = transfers[entry.managerId] ?: Transfer(DownloadStatus.FAILED, message = "Download was removed. Tap retry.")
                    if (transfer.status == DownloadStatus.FAILED && transfer.retryable && entry.attempts < 2) {
                        removeFile(entry)
                        return@map entry.copy(managerId = -1, path = "", status = DownloadStatus.QUEUED, bytes = 0, total = -1,
                            attempts = entry.attempts + 1, retryAt = now() + (5_000L shl entry.attempts), freshSource = true, message = "Retrying with a fresh connection…")
                    }
                    val next = entry.copy(status = transfer.status, bytes = transfer.bytes, total = transfer.total, message = transfer.message)
                    if (next.status == DownloadStatus.COMPLETE && playable(next) == null)
                        next.copy(status = DownloadStatus.FAILED, message = "The saved file is incomplete. Tap retry.") else next
                }
            }
        }
        if (updated != entries) publish(updated)
        } }
        if (startPending) startQueued()
    }

    fun find(track: Track): DownloadEntry? = lookup[SongIdentity.videoKey(track.id)]
    fun localUri(source: String): Uri? = (lookup[source] ?: lookup[SongIdentity.videoKey(source)])?.let(::playable)?.let(Uri::fromFile)
    private fun index(entries: List<DownloadEntry>) {
        lookup = buildMap { entries.forEach { put(it.key, it); put(it.track.url, it) } }
    }
    fun playable(entry: DownloadEntry): File? = if (entry.status != DownloadStatus.COMPLETE || entry.path.isBlank()) null
        else File(entry.path).takeIf { owned(it) && it.isFile && it.length() > 0 }

    private fun owned(file: File): Boolean = file.canonicalFile.parentFile == folder.canonicalFile
    private fun removeFile(entry: DownloadEntry) {
        if (entry.managerId >= 0) gateway.remove(entry.managerId)
        if (entry.path.isNotBlank()) File(entry.path).takeIf(::owned)?.let { if (it.exists()) check(it.delete()) { "Couldn't remove this download." } }
    }
    private fun publish(entries: List<DownloadEntry>) {
        // Progress lives in memory; journal status changes only, to avoid a disk write every second.
        val previous = mutableState.value
        if (entries.size != previous.size || entries.indices.any { i -> !sameRecord(entries[i], previous[i]) }) {
            val data = JSONArray().apply { entries.forEach { entry -> put(JSONObject()
                .put("id", entry.track.id).put("title", entry.track.title).put("artist", entry.track.artist).put("artwork", entry.track.artwork)
                .put("url", entry.track.url).put("duration", entry.track.durationSeconds).put("token", entry.token)
                .put("managerId", entry.managerId).put("path", entry.path).put("status", entry.status.name)
                .put("bytes", entry.bytes).put("total", entry.total).put("message", entry.message)
                .put("attempts", entry.attempts).put("retryAt", entry.retryAt).put("freshSource", entry.freshSource)) } }.toString().toByteArray()
            val stream = journal.startWrite()
            try { stream.write(data); journal.finishWrite(stream) } catch (error: Exception) { journal.failWrite(stream); throw error }
        }
        index(entries); mutableState.value = entries
    }
    private fun sameRecord(a: DownloadEntry, b: DownloadEntry) = a.track == b.track && a.token == b.token && a.managerId == b.managerId &&
        a.path == b.path && a.status == b.status && a.message == b.message && a.attempts == b.attempts && a.retryAt == b.retryAt && a.freshSource == b.freshSource
    private fun read(): List<DownloadEntry> = try {
        val array = JSONArray(journal.openRead().bufferedReader().use { it.readText() })
        (0 until array.length()).mapNotNull { index -> runCatching {
            val json = array.getJSONObject(index)
            val path = json.optString("path")
            if (path.isNotBlank() && !owned(File(path))) return@runCatching null
            DownloadEntry(Track(json.getString("id"), json.getString("title"), json.getString("artist"), json.optString("artwork"),
                json.optLong("duration"), json.getString("url")), json.getString("token"), json.optLong("managerId", -1), path,
                DownloadStatus.valueOf(json.getString("status")), json.optLong("bytes"), json.optLong("total", -1), json.optString("message"),
                json.optInt("attempts"), json.optLong("retryAt"), json.optBoolean("freshSource"))
        }.getOrNull() }
    } catch (_: Exception) { emptyList() }

    companion object {
        const val MAX_CONCURRENT = 2
        @Suppress("DEPRECATION")
        fun folder(context: Context): File = if (Build.VERSION.SDK_INT >= 29)
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Melo")
            else File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir, "offline")
    }
}
