package app.melo.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class LyricLine(val timeMs: Long, val text: String)
data class LyricsDocument(val lines: List<LyricLine> = emptyList(), val plain: String = "", val source: String = "", val instrumental: Boolean = false, val offsetMs: Long = 0) {
    val synced get() = lines.isNotEmpty()
    fun activeLine(positionMs: Long): Int {
        val time = positionMs + offsetMs
        var low = 0; var high = lines.lastIndex; var answer = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= time) { answer = mid; low = mid + 1 } else high = mid - 1
        }
        return answer
    }
}

object LrcParser {
    private val timestamp = "\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]".toRegex()
    private val metadata = "^\\[[a-zA-Z]+:.*]$".toRegex()
    fun parse(text: String, source: String = "Imported file"): LyricsDocument {
        val clean = text.removePrefix("\uFEFF").replace("\r\n", "\n").take(512 * 1024)
        val offset = "\\[offset:([+-]?\\d+)]".toRegex(RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-60_000, 60_000) ?: 0
        val timed = clean.lineSequence().flatMap { line ->
            val stamps = timestamp.findAll(line).toList()
            val lyric = timestamp.replace(line, "").trim()
            stamps.mapNotNull { stamp ->
                val seconds = stamp.groupValues[2].toInt()
                if (seconds >= 60) return@mapNotNull null
                val fraction = stamp.groupValues[3].padEnd(3, '0').take(3).toIntOrNull() ?: 0
                LyricLine((stamp.groupValues[1].toLong() * 60_000 + seconds * 1000 + fraction - offset).coerceAtLeast(0), lyric)
            }.asSequence()
        }.sortedBy(LyricLine::timeMs).distinct().toList()
        val plain = if (timed.isNotEmpty()) timed.map(LyricLine::text).joinToString("\n")
            else clean.lineSequence().filterNot { metadata.matches(it.trim()) }.joinToString("\n").trim()
        return LyricsDocument(timed, plain, source)
    }
}

class LyricsRepository(context: Context, private val client: OkHttpClient) {
    private val directory = File(context.filesDir, "lyrics")
    private val lock = Mutex()
    private var retryAfter = 0L
    private var lastRequest = 0L

    suspend fun load(track: Track, refresh: Boolean = false): LyricsDocument = withContext(Dispatchers.IO) { lock.withLock {
        val existing = read(track.id)
        if (existing != null && (!refresh || existing.source == "Imported file")) return@withLock existing
        if (System.currentTimeMillis() < retryAfter) throw IOException("Lyrics service is busy. Please try again later or import an LRC file.")
        val title = cleanTitle(track.title, track.artist)
        val artist = track.artist.replace(" - Topic", "", true).removeSuffix("VEVO").trim()
        val url = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title).addQueryParameter("artist_name", artist)
            .apply { if (track.durationSeconds in 1..3600) addQueryParameter("duration", track.durationSeconds.toString()) }.build()
        delay((300 - (System.currentTimeMillis() - lastRequest)).coerceAtLeast(0))
        lastRequest = System.currentTimeMillis()
        val request = Request.Builder().url(url).header("User-Agent", "Melo/0.3.0 (android-app://app.melo)").build()
        val document = client.newCall(request).execute().use { response ->
            if (response.code == 429 || response.code == 503) {
                retryAfter = System.currentTimeMillis() + ((response.header("Retry-After")?.toLongOrNull() ?: 60).coerceIn(1, 86400) * 1000)
                throw IOException("Lyrics service is busy. Please try again later or import an LRC file.")
            }
            if (response.code == 404) throw IOException("No matching lyrics found. You can import an LRC or text file for this song.")
            if (!response.isSuccessful) throw IOException("Couldn't load lyrics. Try again or import a lyric file.")
            val json = JSONObject(response.body?.string() ?: throw IOException("Empty lyric response"))
            val synced = json.optString("syncedLyrics").takeUnless { it == "null" }.orEmpty()
            val plain = json.optString("plainLyrics").takeUnless { it == "null" }.orEmpty()
            LrcParser.parse(synced.ifBlank { plain }, "LRCLIB").copy(instrumental = json.optBoolean("instrumental"), offsetMs = existing?.offsetMs ?: 0)
        }
        save(track.id, document)
        document
    } }

    suspend fun import(id: String, text: String): LyricsDocument = withContext(Dispatchers.IO) { lock.withLock {
        require(text.toByteArray().size <= 512 * 1024) { "Choose a lyric file smaller than 512 KB." }
        val document = LrcParser.parse(text)
        require(document.lines.isNotEmpty() || document.plain.isNotBlank()) { "This file doesn't contain lyric lines." }
        save(id, document); document
    } }
    suspend fun offset(id: String, value: Long): LyricsDocument? = withContext(Dispatchers.IO) { lock.withLock {
        read(id)?.copy(offsetMs = value.coerceIn(-10_000, 10_000))?.also { save(id, it) }
    } }
    private fun file(id: String): AtomicFile {
        directory.mkdirs()
        val name = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
        return AtomicFile(File(directory, "$name.json"))
    }
    private fun read(id: String): LyricsDocument? = runCatching {
        val json = JSONObject(file(id).openRead().bufferedReader().use { it.readText() })
        val parsed = LrcParser.parse(json.getString("text"), json.getString("source"))
        parsed.copy(instrumental = json.optBoolean("instrumental"), offsetMs = json.optLong("offset"))
    }.getOrNull()
    private fun save(id: String, document: LyricsDocument) {
        val text = if (document.synced) document.lines.joinToString("\n") {
            "[%02d:%02d.%03d]%s".format(java.util.Locale.ROOT, it.timeMs / 60_000, it.timeMs / 1000 % 60, it.timeMs % 1000, it.text)
        } else document.plain
        val json = JSONObject().put("text", text).put("source", document.source).put("instrumental", document.instrumental).put("offset", document.offsetMs)
        val target = file(id); val output = target.startWrite()
        try { output.write(json.toString().toByteArray()); target.finishWrite(output) } catch (error: Exception) { target.failWrite(output); throw error }
    }
    companion object {
        fun cleanTitle(title: String, artist: String): String {
            val clean = title.replace("[\\[(](?:official[^)\\]]*|lyrics?[^)\\]]*|audio|video|visuali[sz]er)[\\])]".toRegex(RegexOption.IGNORE_CASE), "").trim()
            return if (clean.contains(" - ") && SearchRanking.normalize(clean.substringBefore(" - ")) == SearchRanking.normalize(artist.replace(" - Topic", "", true))) clean.substringAfter(" - ").trim() else clean
        }
    }
}
