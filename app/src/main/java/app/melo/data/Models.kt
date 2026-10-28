package app.melo.data

import java.text.Normalizer
import java.util.Locale

enum class ItemKind { SONG, ALBUM, PLAYLIST, ARTIST }
enum class SearchFilter(val label: String, val key: String) {
    SONGS("Songs", "music_songs"), VIDEOS("Videos", "music_videos"),
    ALBUMS("Albums", "music_albums"), PLAYLISTS("Playlists", "music_playlists"),
    ARTISTS("Artists", "music_artists")
}

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artwork: String = "",
    val durationSeconds: Long = 0,
    val url: String = id,
    val kind: ItemKind = ItemKind.SONG,
    val local: Boolean = false
)

data class MeloPlaylist(val id: Long, val name: String, val tracks: List<Track>)
data class LibraryState(
    val liked: List<Track> = emptyList(),
    val history: List<Track> = emptyList(),
    val local: List<Track> = emptyList(),
    val playlists: List<MeloPlaylist> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val listening: Map<String, ListeningStats> = emptyMap(),
    val dismissed: Set<String> = emptySet(),
    /** Lead artist → next lead artist, from songs that followed each other within a listening session. */
    val transitions: Map<String, Map<String, TransitionStats>> = emptyMap(),
    val moments: Map<ListeningMoment, Map<String, Long>> = emptyMap()
)
enum class ThemeMode(val label: String, val description: String) {
    LIGHT("Light", "Soft cream and pastel colours"),
    DARK("Dark", "Pastel black and muted colours"),
    AMOLED("AMOLED", "Pure black and gentle accents");

    companion object {
        fun fromStored(value: String?): ThemeMode = entries.firstOrNull { it.name == value } ?: LIGHT
    }
}

data class Preferences(
    val preload: Boolean = true,
    val cacheAudio: Boolean = true,
    val wifiOnlyPreload: Boolean = true,
    val highQuality: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val discovery: Float = .65f,
    val audio: AudioSettings = AudioSettings(),
    val autoplay: Boolean = true
)

/** Small, deterministic ranking pass; the provider still supplies the candidate catalogue. */
object SearchRanking {
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace("(?<=\\p{IsLatin})\\p{M}+".toRegex(), "").lowercase(Locale.ROOT)
        .replace("[^\\p{L}\\p{M}\\p{N}]+".toRegex(), " ").trim().let { Normalizer.normalize(it, Normalizer.Form.NFC) }

    fun rank(query: String, tracks: List<Track>): List<Track> {
        val normalized = normalize(query)
        val tokens = normalized.split(' ').filter(String::isNotBlank)
        if (tokens.isEmpty()) return tracks.distinctBy(Track::id)
        return tracks.distinctBy(Track::id).withIndex().sortedByDescending { indexed ->
            val track = indexed.value
            val title = normalize(track.title)
            val artist = normalize(track.artist)
            val words = "$title $artist".split(' ').toSet()
            val exact = if (title == normalized) 70 else 0
            val coverage = tokens.sumOf { token -> words.maxOfOrNull { FuzzyMatch.tokenScore(token, it) } ?: 0 }
            val prefix = if (title.startsWith(normalized)) 12 else 0
            val variant = listOf("cover", "karaoke", "remix", "live", "sped", "slowed")
                .count { it in words && it !in tokens } * 12
            exact + coverage + prefix - variant - indexed.index * 0.5
        }.map { it.value }
    }
}

fun formatTime(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    return if (safe >= 3600) "%d:%02d:%02d".format(Locale.ROOT, safe / 3600, safe / 60 % 60, safe % 60)
    else "%d:%02d".format(Locale.ROOT, safe / 60, safe % 60)
}
