package app.melo.data

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.net.URI
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SearchCursor(val query: String, val filter: SearchFilter, val page: Page)
data class SearchPage(val items: List<Track>, val cursor: SearchCursor? = null, val suggestion: String = "", val saved: Boolean = false)
data class PlaylistCursor(val url: String, val page: Page)
data class PlaylistPage(val tracks: List<Track>, val cursor: PlaylistCursor?, val saved: Boolean = false)
data class ArtistProfile(val artist: Track, val description: String = "")

class MusicRepository(private val sources: SourceInfoStore, private val disk: CatalogueCache? = null,
                      private val online: () -> Boolean = { true }) {
    private data class Cached(val page: SearchPage, val created: Long)
    private val searchCache = LruCache<String, Cached>(40)
    private val suggestionCache = LruCache<String, Pair<Long, List<String>>>(30)
    private val service get() = ServiceList.YouTube
    private val io = Dispatchers.IO.limitedParallelism(2)

    suspend fun suggestions(query: String): List<String> = withContext(io) {
        if (query.length < 2 || isTrackUrl(query)) return@withContext emptyList()
        suggestionCache.get(query)?.takeIf { System.currentTimeMillis() - it.first < 300_000 }?.let { return@withContext it.second }
        if (!online()) return@withContext suggestionCache.get(query)?.second.orEmpty()
        service.suggestionExtractor.suggestionList(query).take(6).also { suggestionCache.put(query, System.currentTimeMillis() to it) }
    }

    suspend fun search(query: String, filter: SearchFilter, cursor: SearchCursor? = null): SearchPage = withContext(io) {
        val key = "${filter.key}:${query.trim().lowercase()}"
        if (cursor == null) searchCache.get(key)?.takeIf { System.currentTimeMillis() - it.created < 5 * 60_000 }?.let { return@withContext it.page.copy(saved = !online()) }
        if (!online()) return@withContext cachedSearch(query, filter) ?: throw java.net.UnknownHostException("Offline")
        try {
        if (cursor == null && isTrackUrl(query)) {
            val info = sources.get(query.trim())
            return@withContext SearchPage(listOf(Track(info.url, info.name, info.uploaderName, info.thumbnails.largestUrl(), info.duration, info.url)))
        }
        val extractor = service.getSearchExtractor(query.trim(), listOf(filter.key), "")
        val page = if (cursor == null) { extractor.fetchPage(); extractor.initialPage } else extractor.getPage(cursor.page)
        val tracks = page.items.mapNotNull(::toTrack)
        val result = SearchPage(
            if (filter in listOf(SearchFilter.SONGS, SearchFilter.VIDEOS)) SearchRanking.rank(query, tracks) else tracks.distinctBy(Track::id),
            page.nextPage?.takeIf(Page::isValid)?.let { SearchCursor(query, filter, it) },
            if (cursor == null) runCatching { extractor.searchSuggestion }.getOrDefault("") else ""
        )
        if (cursor == null) {
            searchCache.put(key, Cached(result, System.currentTimeMillis()))
            disk?.write("search:$key", result.items, result.suggestion)
        }
        result
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { if (cursor == null) cachedSearch(query, filter) ?: throw error else throw error }
    }

    suspend fun cachedSearch(query: String, filter: SearchFilter): SearchPage? {
        val key = "${filter.key}:${query.trim().lowercase()}"
        return disk?.read("search:$key")?.let { SearchPage(it.tracks, suggestion = it.suggestion, saved = true) }
            ?: searchCache.get(key)?.page?.copy(cursor = null, saved = true)
    }
    suspend fun cachedPlaylist(url: String) = disk?.read("playlist:$url")?.let { PlaylistPage(it.tracks, null, saved = true) }

    suspend fun playlist(url: String, cursor: PlaylistCursor? = null): PlaylistPage = withContext(io) {
        if (!online()) return@withContext cachedPlaylist(url) ?: throw java.net.UnknownHostException("Offline")
        try {
        if (cursor == null) {
            val info = PlaylistInfo.getInfo(service, url)
            PlaylistPage(info.relatedItems.mapNotNull(::toTrack), info.nextPage?.takeIf(Page::isValid)?.let { PlaylistCursor(url, it) }).also {
                disk?.write("playlist:$url", it.tracks)
            }
        } else {
            val page = PlaylistInfo.getMoreItems(service, url, cursor.page)
            PlaylistPage(page.items.mapNotNull(::toTrack), page.nextPage?.takeIf(Page::isValid)?.let { PlaylistCursor(url, it) })
        }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { if (cursor == null) cachedPlaylist(url) ?: throw error else throw error }
    }
    suspend fun artist(track: Track): ArtistProfile = withContext(io) {
        val name = ArtistIdentity.name(track)
        val key = "artist:${SearchRanking.normalize(name)}"
        val saved = disk?.read(key)?.let { snapshot -> snapshot.tracks.firstOrNull()?.let { ArtistProfile(it, snapshot.suggestion) } }
        val fallback = saved ?: ArtistProfile(Track(key, name, "Artist", track.artwork, kind = ItemKind.ARTIST))
        if (!online()) return@withContext fallback
        try {
        val artist = if (track.kind == ItemKind.ARTIST && track.url.startsWith("https://")) track else {
            search(name, SearchFilter.ARTISTS).items.firstOrNull { ArtistIdentity.matches(Track("", "", it.title), name) }
                ?: return@withContext fallback
        }
        val info = ChannelInfo.getInfo(service, artist.url)
        ArtistProfile(artist.copy(title = info.name.removeSuffix(" - Topic"), artwork = info.avatars.largestUrl().ifBlank { artist.artwork }), info.description.orEmpty().take(2_000)).also {
            disk?.write(key, listOf(it.artist), it.description)
        }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { saved ?: throw error }
    }

    suspend fun artistCatalogue(name: String, albums: Boolean, cursor: SearchCursor? = null): SearchPage {
        val result = search(name, if (albums) SearchFilter.ALBUMS else SearchFilter.SONGS, cursor)
        return result.copy(items = result.items.filter { ArtistIdentity.matches(it.copy(title = if (albums) "" else it.title), name) }
            .map { if (albums) it.copy(kind = ItemKind.ALBUM) else it })
    }
    suspend fun related(track: Track): List<Track> = withContext(io) {
        if (track.local) return@withContext emptyList()
        sources.get(track.url).relatedItems.orEmpty().mapNotNull(::toTrack).filter { it.kind == ItemKind.SONG && it.durationSeconds in 60..900 }
    }

    private val radioCache = LruCache<String, Pair<Long, List<Track>>>(24)
    private val radioLocks = Array(8) { Mutex() }

    /**
     * YouTube Music's own radio for a song (the "RDAMVM" mix behind its Start radio), which already follows
     * the song's sound. Falls back to related videos when a mix isn't offered. Kept for 30 minutes.
     */
    suspend fun radio(track: Track): List<Track> = withContext(io) {
        // A fixed number of locks coalesces discovery/autoplay lookups without an unbounded lock map.
        radioLocks[(SongIdentity.videoKey(track.id).hashCode() and Int.MAX_VALUE) % radioLocks.size].withLock {
        if (track.local) return@withContext emptyList()
        radioCache.get(track.id)?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000 }?.let { return@withContext it.second }
        val saved = disk?.read("radio:${SongIdentity.videoKey(track.id)}")
        if (!online() || saved != null && System.currentTimeMillis() - saved.created < 30 * 60_000)
            return@withContext saved?.tracks.orEmpty()
        try {
        val videoId = runCatching { service.streamLHFactory.getId(track.url) }.getOrNull()
        val mix = videoId?.let { id ->
            runCatching { PlaylistInfo.getInfo(service, "https://music.youtube.com/watch?v=$id&list=RDAMVM$id").relatedItems.mapNotNull(::toTrack) }.getOrNull()
        }.orEmpty().filter { it.kind == ItemKind.SONG && it.id != track.id }
        val result = mix.ifEmpty { related(track) }
        if (result.isNotEmpty()) {
            radioCache.put(track.id, System.currentTimeMillis() to result)
            disk?.write("radio:${SongIdentity.videoKey(track.id)}", result)
        }
        result
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { saved?.tracks ?: throw error }
        }
    }

    private fun toTrack(item: InfoItem): Track? = when (item) {
        is StreamInfoItem -> Track(item.url, item.name, item.uploaderName.orEmpty(), item.thumbnails.largestUrl(), item.duration, item.url)
        is PlaylistInfoItem -> Track(item.url, item.name, item.uploaderName.orEmpty(), item.thumbnails.largestUrl(), url = item.url, kind = if (item.playlistType.name.contains("ALBUM")) ItemKind.ALBUM else ItemKind.PLAYLIST)
        is ChannelInfoItem -> Track(item.url, item.name, "Artist", item.thumbnails.largestUrl(), url = item.url, kind = ItemKind.ARTIST)
        else -> null
    }
    companion object {
        fun isTrackUrl(value: String): Boolean = runCatching {
            val uri = URI(value.trim())
            uri.scheme == "https" && (uri.host == "youtu.be" || (uri.host in setOf("youtube.com", "www.youtube.com", "music.youtube.com", "m.youtube.com") && uri.path == "/watch"))
        }.getOrDefault(false)
        fun friendlyError(error: Throwable): String {
            val messages = generateSequence(error) { it.cause }.mapNotNull { it.message }.joinToString(" ")
            return when {
                messages.contains("429") || messages.contains("limiting") || messages.contains("captcha", true) -> "YouTube is limiting requests on this network. Please try again later."
                messages.contains("UnknownHost") || generateSequence(error) { it.cause }.any { it is java.net.UnknownHostException } -> "You're offline. Downloads and imported music are ready to play."
                error is java.net.SocketTimeoutException || messages.contains("timeout", true) -> "The connection took too long. Please try again."
                messages.contains("not a bot", true) || generateSequence(error) { it.cause }.any { it is org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException } ->
                    "YouTube is asking this network to confirm it isn't a bot. Try again later, or switch between Wi-Fi and mobile data."
                messages.contains("age-restricted", true) || messages.contains("age restricted", true) || messages.contains("confirm your age", true) || messages.contains("sign in", true) -> "This track needs a YouTube sign-in or age check. Try another version."
                messages.contains("403") || messages.contains("410") -> "YouTube refused this audio link. Tap Retry to request a fresh one."
                else -> "Couldn't load from YouTube Music. Try again, or try a different search."
            }
        }
    }
}

/** Thumbnail lists aren't guaranteed to be ordered; unknown sizes keep the provider's order. */
private fun List<org.schabi.newpipe.extractor.Image>.largestUrl(): String =
    sortedBy { if (it.width > 0 && it.height > 0) it.width.toLong() * it.height else 0L }.lastOrNull()?.url.orEmpty()
