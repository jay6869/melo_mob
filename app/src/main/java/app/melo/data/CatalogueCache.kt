package app.melo.data

import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class CachedCatalogue(val tracks: List<Track>, val created: Long, val suggestion: String = "")

internal object TrackJson {
    fun encode(track: Track) = JSONObject().put("id", track.id).put("title", track.title).put("artist", track.artist)
        .put("artwork", track.artwork).put("duration", track.durationSeconds).put("url", track.url)
        .put("kind", track.kind.name).put("local", track.local)
    fun decode(value: JSONObject) = Track(value.getString("id").take(2048), value.getString("title").take(500),
        value.optString("artist").take(500), value.optString("artwork").take(2048), value.optLong("duration").coerceAtLeast(0),
        value.getString("url").take(2048), ItemKind.entries.firstOrNull { it.name == value.optString("kind") } ?: ItemKind.SONG,
        value.optBoolean("local"))
    fun list(array: JSONArray): List<Track> = (0 until minOf(array.length(), 150)).mapNotNull { i ->
        runCatching { decode(array.getJSONObject(i)) }.getOrNull()
    }.distinctBy(Track::id)
}

/** Bounded metadata snapshots. Audio URLs and provider page tokens are deliberately never saved here. */
class CatalogueCache(private val folder: File, private val now: () -> Long = System::currentTimeMillis) {
    private val mutex = Mutex()
    private fun file(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(folder, "$digest.json")
    }
    suspend fun read(key: String): CachedCatalogue? = withContext(Dispatchers.IO) { mutex.withLock {
        runCatching {
            val target = file(key)
            if (!target.exists() || target.length() > MAX_FILE_BYTES) return@runCatching null
            val json = JSONObject(AtomicFile(target).readFully().toString(Charsets.UTF_8))
            val created = json.getLong("created")
            if (now() - created !in 0..MAX_AGE_MS) return@runCatching null
            CachedCatalogue(TrackJson.list(json.getJSONArray("tracks")), created, json.optString("suggestion"))
        }.getOrNull()
    } }
    suspend fun write(key: String, tracks: List<Track>, suggestion: String = "") = withContext(Dispatchers.IO) { mutex.withLock {
        // A full disk must not turn a successful search into an application error.
        runCatching {
            folder.mkdirs()
            val json = JSONObject().put("created", now()).put("suggestion", suggestion.take(2_000))
                .put("tracks", JSONArray(tracks.take(150).map(TrackJson::encode)))
            val bytes = json.toString().toByteArray()
            if (bytes.size > MAX_FILE_BYTES) return@runCatching
            val atomic = AtomicFile(file(key)); val stream = atomic.startWrite()
            try { stream.write(bytes); atomic.finishWrite(stream) } catch (error: Exception) { atomic.failWrite(stream); throw error }
            val files = folder.listFiles { item -> item.extension == "json" }.orEmpty().sortedByDescending(File::lastModified)
            var bytesKept = 0L
            files.forEachIndexed { index, item ->
                bytesKept += item.length()
                if (index >= 80 || bytesKept > 8L * 1024 * 1024) item.delete()
            }
        }
        Unit
    } }
    companion object {
        const val MAX_AGE_MS = 14L * 24 * 60 * 60_000
        private const val MAX_FILE_BYTES = 512 * 1024L
    }
}
