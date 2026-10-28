package app.melo.data

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

enum class SongVersion(val label: String, val queryTerm: String = "") {
    ANY("Any version"), ORIGINAL("Original"), LIVE("Live", "live"), REMIX("Remix", "remix"), COVER("Cover", "cover")
}
enum class SongDuration(val label: String) {
    ANY("Any length"), SHORT("Under 3 min"), MEDIUM("3–5 min"), LONG("Over 5 min");
    fun accepts(seconds: Long): Boolean = when (this) {
        ANY -> true; SHORT -> seconds in 1..179; MEDIUM -> seconds in 180..300; LONG -> seconds > 300
    }
}
data class SearchOptions(val version: SongVersion = SongVersion.ANY, val duration: SongDuration = SongDuration.ANY) {
    fun effectiveQuery(query: String): String = if (version.queryTerm.isBlank() || version.queryTerm in SearchRanking.normalize(query).split(' ')) query
        else "$query ${version.queryTerm}"
    fun apply(tracks: List<Track>): List<Track> = tracks.filter { track ->
        val words = SearchRanking.normalize(track.title).split(' ').toSet()
        duration.accepts(track.durationSeconds) && when (version) {
            SongVersion.ANY -> true
            SongVersion.ORIGINAL -> words.intersect(setOf("live", "remix", "cover", "karaoke", "slowed", "sped")).isEmpty()
            SongVersion.LIVE -> "live" in words || "concert" in words
            SongVersion.REMIX -> "remix" in words || "mix" in words
            SongVersion.COVER -> "cover" in words || "tribute" in words
        }
    }
}

object FuzzyMatch {
    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        val x = a.take(80); val y = b.take(80)
        var previous = IntArray(y.length + 1) { it }
        for (i in x.indices) {
            val current = IntArray(y.length + 1); current[0] = i + 1
            for (j in y.indices) current[j + 1] = minOf(current[j] + 1, previous[j + 1] + 1, previous[j] + if (x[i] == y[j]) 0 else 1)
            previous = current
        }
        return previous[y.length]
    }
    fun tokenScore(query: String, candidate: String): Int = when {
        query == candidate -> 12
        candidate.startsWith(query) && query.length >= 2 -> 8
        query.length >= 4 && abs(query.length - candidate.length) <= 1 && distance(query, candidate) <= 1 -> 6
        query.length >= 7 && abs(query.length - candidate.length) <= 2 && distance(query, candidate) <= 2 -> 3
        else -> 0
    }
    fun suggestions(query: String, candidates: List<String>): List<String> {
        val normalized = SearchRanking.normalize(query)
        if (normalized.length < 2) return emptyList()
        return candidates.distinct().map { text ->
            val name = SearchRanking.normalize(text)
            val score = if (name.startsWith(normalized)) 100 else name.split(' ').maxOfOrNull { tokenScore(normalized, it) } ?: 0
            text to score
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(6).map { it.first }
    }
}

data class ListeningStats(val plays: Int = 0, val skips: Int = 0, val replays: Int = 0, val completions: Int = 0, val listenedMs: Long = 0) {
    fun affinity(): Double = ln(1.0 + plays) * 2 + replays * 1.5 + completions - skips * 2.5
}

object RecommendationEngine {
    fun seeds(library: LibraryState): List<Track> = (library.liked + library.history).distinctBy(Track::id)
        .filter { !it.local && it.id !in library.dismissed }
        .sortedByDescending { (if (it in library.liked) 5.0 else 0.0) + (library.listening[it.id]?.affinity() ?: 0.0) }
        .take(3)

    fun rank(candidates: List<Track>, library: LibraryState, discovery: Float, limit: Int = 12): List<Track> {
        val familiar = (library.history + library.liked).map(Track::id).toSet() + library.listening.filterValues { it.plays > 0 }.keys
        val liked = library.liked.map(Track::id).toSet()
        val positiveArtists = library.liked.map { SearchRanking.normalize(it.artist) }.toSet()
        val rejectedArtists = candidates.filter { it.id in library.dismissed }.map { SearchRanking.normalize(it.artist) }.toSet()
        // One entry per song however many uploads it has, and no sped-up, karaoke, or hour-long compilations unless liked.
        val ordered = (candidates + library.liked + library.history).distinctBy(SongIdentity::videoKey).distinctBy(SongIdentity::titleKey)
            .filter { it.kind == ItemKind.SONG && it.id !in library.dismissed && (library.listening[it.id]?.skips ?: 0) < 3 }
            .filter { it.id in liked || ((it.durationSeconds == 0L || it.durationSeconds in 60..600) && SongIdentity.variantWords(it).isEmpty()) }
            .withIndex().sortedByDescending { (index, track) ->
                val artist = SearchRanking.normalize(track.artist)
                (if (track.id in liked) 4.0 else 0.0) + (if (artist in positiveArtists) 2.0 else 0.0) +
                    (library.listening[track.id]?.affinity() ?: 0.0) - (if (artist in rejectedArtists) 3.0 else 0.0) - index * .03
            }.map { it.value }
        val fresh = ordered.filter { it.id !in familiar }
        val known = ordered.filter { it.id in familiar }
        val freshTarget = (limit * discovery.coerceIn(0f, 1f)).roundToInt()
        fun diverse(pool: List<Track>, count: Int): List<Track> {
            val artists = mutableMapOf<String, Int>()
            val selected = pool.filter { track ->
                val key = SearchRanking.normalize(track.artist); val used = artists[key] ?: 0
                if (used < 2) { artists[key] = used + 1; true } else false
            }.take(count).toMutableList()
            // The familiarity choice takes priority when a library has few artists.
            pool.forEach { if (selected.size < count && it !in selected) selected += it }
            return selected
        }
        val selected = (diverse(fresh, freshTarget) + diverse(known, limit - freshTarget)).toMutableList()
        diverse(ordered.filterNot { it in selected }, limit - selected.size).forEach { selected += it }
        return selected.take(limit)
    }
}
