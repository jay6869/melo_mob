package app.melo.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedQueue(val tracks: List<Track>, val index: Int, val position: Long, val shuffle: Boolean, val repeat: Int,
                      val origins: List<PlaybackOrigin?> = emptyList())

class QueueStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "queue.json"))
    private val lock = Mutex()
    suspend fun read(): SavedQueue? = withContext(Dispatchers.IO) { lock.withLock {
        runCatching {
            val json = JSONObject(file.openRead().bufferedReader().use { it.readText() })
            val array = json.getJSONArray("tracks")
            val tracks = (0 until array.length()).map { i -> array.getJSONObject(i).let {
                Track(it.getString("id"), it.getString("title"), it.getString("artist"), it.optString("artwork"), it.optLong("duration"), it.getString("url"), local = it.optBoolean("local"))
            } }
            val origins = json.optJSONArray("origins")?.let { saved -> tracks.indices.map { PlaybackOrigin.fromJson(saved.optJSONObject(it)) } }.orEmpty()
            if (tracks.isEmpty()) null else SavedQueue(tracks, json.optInt("index").coerceIn(tracks.indices), json.optLong("position").coerceAtLeast(0), json.optBoolean("shuffle"), json.optInt("repeat").coerceIn(0, 2), origins)
        }.getOrNull()
    } }
    suspend fun save(queue: SavedQueue) = withContext(Dispatchers.IO) { lock.withLock {
        val json = JSONObject().put("tracks", JSONArray().apply { queue.tracks.forEach { track -> put(JSONObject()
            .put("id", track.id).put("title", track.title).put("artist", track.artist).put("artwork", track.artwork)
            .put("duration", track.durationSeconds).put("url", track.url).put("local", track.local)) } })
            .put("index", queue.index).put("position", queue.position).put("shuffle", queue.shuffle).put("repeat", queue.repeat)
        if (queue.origins.isNotEmpty()) json.put("origins", JSONArray().apply { queue.tracks.indices.forEach { put(queue.origins.getOrNull(it)?.toJson() ?: JSONObject.NULL) } })
        val stream = file.startWrite()
        try { stream.write(json.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
        catch (error: Exception) { file.failWrite(stream); throw error }
    } }
}
