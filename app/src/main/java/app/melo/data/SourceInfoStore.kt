package app.melo.data

import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/** Share source lookups between direct links, playback, and discovery. Never persist signed URLs. */
class SourceInfoStore(private val networkId: () -> String = { "" }) {
    private data class Entry(val info: StreamInfo, val time: Long)
    private val cache = ConcurrentHashMap<Pair<String, String>, Entry>()
    private val pending = ConcurrentHashMap<Pair<String, String>, FutureTask<StreamInfo>>()
    fun get(url: String): StreamInfo {
        val key = url to networkId()
        cache[key]?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000 }?.let { return it.info }
        val task = FutureTask {
            StreamInfo.getInfo(ServiceList.YouTube, url).also { info ->
                if (cache.size >= 40) cache.entries.minByOrNull { it.value.time }?.let { cache.remove(it.key, it.value) }
                cache[key] = Entry(info, System.currentTimeMillis())
            }
        }
        val existing = pending.putIfAbsent(key, task)
        val active = existing ?: task.also { it.run() }
        return try { active.get() } catch (error: ExecutionException) { throw IOException(error.cause?.message ?: "Source lookup failed", error.cause) }
        finally { if (existing == null) pending.remove(key, task) }
    }
    fun invalidate(url: String) { cache.remove(url to networkId()) }
}
