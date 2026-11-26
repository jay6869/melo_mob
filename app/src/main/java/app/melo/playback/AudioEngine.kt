@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package app.melo.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.database.StandaloneDatabaseProvider
import app.melo.data.ExtractorDownloader
import app.melo.data.LibraryStore
import app.melo.data.Track
import app.melo.data.SourceInfoStore
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicLong

/** The provider couldn't supply an audio link. Unlike an interrupted read, repeating the lookup rarely helps. */
class SourceLookupException(message: String, cause: Throwable?) : IOException(message, cause)

data class ResolvedAudio(val url: String, val expiresAt: Long, val quality: String, val formatKey: String,
    val extension: String = "m4a", val mimeType: String = "audio/mp4")

class AudioEngine(private val context: Context, client: OkHttpClient, private val library: LibraryStore, private val sources: SourceInfoStore) {
    var downloaded: (String) -> Uri? = { null }
    var online: () -> Boolean = { true }
    var networkId: () -> String = { "" }
    private val streams = ConcurrentHashMap<String, ResolvedAudio>()
    private val inFlight = ConcurrentHashMap<String, FutureTask<ResolvedAudio>>()
    private val hits = AtomicLong()
    private val misses = AtomicLong()
    val cache: SimpleCache by lazy {
        SimpleCache(File(context.cacheDir, "audio"), LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024), StandaloneDatabaseProvider(context))
    }
    private val http = OkHttpDataSource.Factory(client.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).retryOnConnectionFailure(true).build()).setUserAgent(ExtractorDownloader.USER_AGENT)

    private val resolver = ResolvingDataSource.Resolver { spec ->
        if (spec.uri.scheme != "melo") spec else {
            val source = spec.uri.getQueryParameter("url") ?: throw IOException("Missing source track")
            downloaded(source)?.let { return@Resolver spec.buildUpon().setUri(it).build() }
            val high = spec.uri.getQueryParameter("quality") != "balanced"
            val connected = online()
            if (library.preferences.value.cacheAudio) completeCachedKey(source, high, preferredOnly = connected)?.let { key ->
                return@Resolver spec.buildUpon().setUri("https://cache.melo.invalid/audio").setKey(key).build()
            }
            if (!connected) {
                throw java.net.UnknownHostException("Offline; this song hasn't been downloaded")
            }
            val audio = try { resolve(source, high) } catch (error: IOException) {
                // A working network doesn't imply a working catalogue; an already complete recording still plays.
                if (library.preferences.value.cacheAudio) completeCachedKey(source, high)?.let { key ->
                    return@Resolver spec.buildUpon().setUri("https://cache.melo.invalid/audio").setKey(key).build()
                }
                throw error
            }
            spec.buildUpon().setUri(audio.url).setKey("${cacheKey(source, high)}|${audio.formatKey}").build()
        }
    }
    private fun cacheFactory() = CacheDataSource.Factory().setCache(cache)
        .setUpstreamDataSourceFactory(http).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    val dataSourceFactory = DataSource.Factory {
        val upstream = if (library.preferences.value.cacheAudio) cacheFactory() else http
        ResolvingDataSource(DefaultDataSource.Factory(context, upstream).createDataSource(), resolver)
    }

    /** [autoFrom] names the song an autoplay pick came from; songs the listener queued leave it null. */
    fun mediaItem(track: Track, autoFrom: String? = null, origin: app.melo.data.PlaybackOrigin? = null): MediaItem {
        val high = library.preferences.value.highQuality
        val uri = if (track.local) Uri.parse(track.url) else Uri.Builder().scheme("melo").authority("track")
            .appendQueryParameter("url", track.url).appendQueryParameter("quality", if (high) "high" else "balanced").build()
        return MediaItem.Builder().setMediaId(track.id).setUri(uri)
            .apply { if (!track.local) setCustomCacheKey(cacheKey(track.url, high)) }
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist)
                .setArtworkUri(track.artwork.takeIf(String::isNotBlank)?.let { Uri.parse(app.melo.data.ArtworkUrl.sized(it, 544)) })
                .setExtras(android.os.Bundle().apply {
                    putString("source", track.url); putBoolean("local", track.local)
                    putLong("durationSeconds", track.durationSeconds)
                    origin?.let { putString("playbackOrigin", it.toJson().toString()) }
                    if (autoFrom != null) { putBoolean("auto", true); putString("autoFrom", autoFrom) }
                }).build()).build()
    }

    fun resolve(source: String, high: Boolean): ResolvedAudio {
        val key = resolutionKey(source, high)
        streams[key]?.takeIf { it.expiresAt > System.currentTimeMillis() + 60_000 }?.let { hits.incrementAndGet(); return it }
        val task = FutureTask {
            misses.incrementAndGet()
            val info = sources.get(source)
            val available = info.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            val original = available.filter { it.audioTrackType?.name !in setOf("DUBBED", "DESCRIPTIVE") }.ifEmpty { available }
            val stream = if (high) original.maxByOrNull { it.averageBitrate }
                else original.filter { it.averageBitrate in 48..160 }.maxByOrNull { it.averageBitrate } ?: original.minByOrNull { it.averageBitrate }
            if (stream == null) throw IOException("No playable audio stream is available for this recording")
            val url = stream.content
            val expiry = Uri.parse(url).getQueryParameter("expire")?.toLongOrNull()?.times(1000)
                ?: (System.currentTimeMillis() + 30 * 60_000)
            ResolvedAudio(url, expiry, "${stream.format?.name.orEmpty()} · ${stream.averageBitrate} kbps", "${stream.id}:${stream.formatId}:${stream.audioTrackId.orEmpty()}",
                stream.format?.suffix ?: "audio", stream.format?.mimeType ?: "application/octet-stream").also {
                if (streams.size > 80) streams.entries.removeIf { entry -> entry.value.expiresAt < System.currentTimeMillis() + 60_000 }
                if (streams.size > 120) streams.clear()
                streams[key] = it
            }
        }
        val existing = inFlight.putIfAbsent(key, task)
        val active = existing ?: task.also(FutureTask<ResolvedAudio>::run)
        try { return active.get() } catch (error: ExecutionException) {
            throw SourceLookupException(error.cause?.message ?: "Couldn't prepare audio", error.cause)
        } finally { if (existing == null) inFlight.remove(key, active) }
    }

    // Provider URLs may be bound to the old IP after a Wi-Fi/mobile handoff. Cached audio bytes stay portable.
    private fun resolutionKey(source: String, high: Boolean) = "${cacheKey(source, high)}|${networkId()}"
    fun invalidate(source: String) { streams.remove(resolutionKey(source, true)); streams.remove(resolutionKey(source, false)); sources.invalidate(source) }
    fun quality(source: String): String = streams[resolutionKey(source, library.preferences.value.highQuality)]?.quality.orEmpty()
    fun stats(): String = "${hits.get()} URL reuses · ${misses.get()} source lookups"
    fun canPreload(): Boolean {
        val settings = library.preferences.value
        if (!settings.preload || !online()) return false
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return !settings.wifiOnlyPreload || !connectivity.isActiveNetworkMetered
    }
    suspend fun prefetch(track: Track) {
        if (track.local || downloaded(track.url) != null || !canPreload()) return
        val high = library.preferences.value.highQuality
        val audio = resolve(track.url, high)
        currentCoroutineContext().ensureActive()
        if (!library.preferences.value.cacheAudio) return
        val spec = DataSpec.Builder().setUri(audio.url)
            .setKey("${cacheKey(track.url, high)}|${audio.formatKey}").setLength(512L * 1024).build()
        val coroutine = currentCoroutineContext()
        CacheWriter(cacheFactory().createDataSource(), spec, null) { _, _, _ -> coroutine.ensureActive() }.cache()
    }
    fun clearCache() { cache.keys.toList().forEach(cache::removeResource) }
    /** Only complete, length-verified cache entries are playable offline; a prefix isn't a download. Loading thread only. */
    internal fun completeCachedKey(source: String, high: Boolean, preferredOnly: Boolean = false): String? {
        val preferred = "${cacheKey(source, high)}|"
        val alternate = "${cacheKey(source, !high)}|"
        return cache.keys.filter { it.startsWith(preferred) || !preferredOnly && it.startsWith(alternate) }.sortedBy { !it.startsWith(preferred) }.firstOrNull { key ->
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
            length > 0 && cache.isCached(key, 0, length)
        }
    }
    companion object { fun cacheKey(url: String, high: Boolean) = "$url|${if (high) "high" else "balanced"}" }
}

/** Added by autoplay rather than by the listener. */
val MediaItem.isAuto get() = mediaMetadata.extras?.getBoolean("auto") == true
val MediaItem.autoFrom: String get() = mediaMetadata.extras?.getString("autoFrom").orEmpty()

internal fun MediaItem.withPlaybackOrigin(origin: app.melo.data.PlaybackOrigin): MediaItem {
    val extras = android.os.Bundle(mediaMetadata.extras ?: android.os.Bundle.EMPTY)
    extras.putString("playbackOrigin", origin.toJson().toString())
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

val MediaItem.playbackOrigin: app.melo.data.PlaybackOrigin? get() = mediaMetadata.extras?.getString("playbackOrigin")?.let {
    runCatching { app.melo.data.PlaybackOrigin.fromJson(org.json.JSONObject(it)) }.getOrNull()
}

fun MediaItem.toTrack() = Track(mediaId, mediaMetadata.title?.toString() ?: "Untitled",
    mediaMetadata.artist?.toString() ?: "Unknown artist", mediaMetadata.artworkUri?.toString().orEmpty(),
    mediaMetadata.extras?.getLong("durationSeconds") ?: 0,
    mediaMetadata.extras?.getString("source") ?: mediaId,
    local = mediaMetadata.extras?.getBoolean("local") == true)
