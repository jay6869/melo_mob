package app.melo.data

import kotlin.math.min

/**
 * Song radio: YouTube Music's own radio for a song supplies candidates that already share its sound;
 * [RadioRanker] re-orders them on the device using the listener's taste, this session's reactions,
 * and which artists they tend to carry on to.
 */

/** Uploads of one song carry noise ("(Official Video)", "Artist - ", "- Topic"); these keys see past it. */
object SongIdentity {
    // Android's ICU regex engine requires literal closing braces to be escaped.
    private val brackets = "\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}".toRegex()
    private val featuring = "\\s(feat|ft|featuring)\\.?\\s.*$".toRegex(RegexOption.IGNORE_CASE)
    private val credits = "\\s(and \\d+ more)$".toRegex(RegexOption.IGNORE_CASE)
    private val filler = setOf("official", "video", "audio", "lyrics", "lyric", "visualizer", "visualiser", "hd", "hq", "mv", "music", "4k")
    private val channelNoise = setOf("topic", "vevo", "official", "music")
    /** Recording versions a radio shouldn't drift into unless the listener started from one. */
    val variants = setOf("slowed", "sped", "speed", "reverb", "nightcore", "8d", "karaoke", "instrumental", "cover", "remix", "live", "boosted", "mashup")

    /** "Yellow - Remastered 2011" is a version label, not "Artist - Title". */
    private val versionSuffix = setOf("remaster", "remastered", "version", "edit", "mix", "live", "acoustic", "radio", "mono", "stereo",
        "demo", "bonus", "from", "single", "extended", "original", "recorded")

    private fun words(text: String) = SearchRanking.normalize(text).split(' ').filter(String::isNotBlank)

    private val separator = " (-|–|—|~|\\|) ".toRegex()

    /** Splits "Artist - Title" (or –, —, ~, |) uploads into (artist, title); other titles have no artist part. */
    private fun split(title: String): Pair<String?, String> {
        val match = separator.find(title) ?: return null to title
        val at = match.range.first
        val after = title.substring(match.range.last + 1)
        return if (words(after).firstOrNull() in versionSuffix) null to title.substring(0, at) else title.substring(0, at) to after
    }

    /** The song's own name, without the artist prefix, credits, or upload labels. */
    fun titleKey(track: Track): String {
        val title = split(track.title).second.replace(brackets, " ").replace(featuring, " ")
        return words(title).filterNot { it in filler }.joinToString(" ").ifBlank { SearchRanking.normalize(track.title) }
    }

    /** The lead artist: from an "Artist - Title" upload when present, otherwise the channel without its labels. */
    fun artistKey(track: Track): String {
        val source = split(track.title).first ?: track.artist.replace(credits, "")
        val lead = source.split(",", " & ", " x ", " X ", " feat", " ft.", " with ").first()
        return words(lead).filterNot { it in channelNoise }.joinToString(" ").ifBlank { SearchRanking.normalize(track.artist) }
    }

    fun variantWords(track: Track): Set<String> = words(track.title).filter { it in variants }.toSet()

    /** Someone else's channel posting "Artist - Song (Lyrics)"; the artist's own upload is preferred when both turn up. */
    fun isReupload(track: Track): Boolean {
        val credited = split(track.title).first ?: return false
        val channel = words(track.artist.replace(credits, "")).filterNot { it in channelNoise }.joinToString(" ")
        return words(credited).none { it in channel.split(' ') }
    }

    private val videoId = "(?:[?&]v=|youtu\\.be/)([A-Za-z0-9_-]{11})".toRegex()
    /** The same video reached from music.youtube.com and www.youtube.com is one song. */
    fun videoKey(id: String): String = videoId.find(id)?.groupValues?.get(1) ?: id
    fun videoKey(track: Track): String = videoKey(track.id)
}

data class TransitionStats(val plays: Int = 0, val skips: Int = 0) {
    /** Smoothed chance the listener stays with this move; 0.5 when nothing is known. */
    fun keepRate(): Double = (plays + 1.0) / (plays + skips + 2.0)
}

/**
 * What the listener did in this sitting. Skips cool an artist down for the rest of the session; songs played
 * through become the "vibe" the radio follows, until the listener picks something new.
 */
class SessionSignals(private val now: () -> Long = System::currentTimeMillis) {
    private val skipped = mutableMapOf<String, Int>()
    private val finished = mutableMapOf<String, Int>()
    private val played = LinkedHashSet<String>()
    private val playedTitles = LinkedHashSet<String>()
    private val vibe = ArrayDeque<Track>()
    private var lastActivity: Long? = null
    var skipStreak = 0; private set

    fun record(track: Track, listenedMs: Long, skipped: Boolean, completed: Boolean) {
        expireIfIdle()
        lastActivity = now()
        val artist = SongIdentity.artistKey(track)
        played += track.id; playedTitles += SongIdentity.titleKey(track)
        if (skipped) {
            this.skipped[artist] = (this.skipped[artist] ?: 0) + 1
            skipStreak++
        } else {
            skipStreak = 0
            val duration = track.durationSeconds * 1000
            if (completed || listenedMs >= 90_000 || (duration > 0 && listenedMs >= duration * .6)) {
                finished[artist] = (finished[artist] ?: 0) + 1
                vibe.remove(track); vibe.addFirst(track)
                while (vibe.size > 4) vibe.removeLast()
            }
        }
    }

    /** A new song picked by hand starts a new chain; dislikes from earlier in the sitting still count. */
    fun startChain() { expireIfIdle(); vibe.clear(); skipStreak = 0 }

    fun vibeSeeds(): List<Track> { expireIfIdle(); return vibe.toList() }
    fun snapshot(): SessionSnapshot { expireIfIdle(); return SessionSnapshot(skipped.toMap(), finished.toMap(), played.toSet(), playedTitles.toSet()) }

    private fun expireIfIdle() {
        val last = lastActivity
        if (last != null && now() - last > IDLE_MS) {
            skipped.clear(); finished.clear(); played.clear(); playedTitles.clear(); vibe.clear(); skipStreak = 0
        }
    }
    companion object { const val IDLE_MS = 30 * 60_000L }
}

data class SessionSnapshot(
    val skippedArtists: Map<String, Int> = emptyMap(), val finishedArtists: Map<String, Int> = emptyMap(),
    val playedIds: Set<String> = emptySet(), val playedTitles: Set<String> = emptySet()
)

enum class SessionMode(val label: String, val description: String) {
    AUTOMATIC("Automatic", "Follow what you play and skip"),
    KEEP_MOOD("Keep this mood", "Stay close to the song that started this session"),
    EXPLORE("Explore further", "Prefer unfamiliar songs and different artists"),
    AVOID_REPEATS("Avoid repeats", "Leave previously heard songs out of autoplay");

    companion object { fun fromStored(value: String?): SessionMode = entries.firstOrNull { it.name == value } ?: AUTOMATIC }
}

data class RadioRequest(
    /** Radios in priority order: the song now playing first, then songs the listener stayed with. */
    val pools: List<List<Track>>,
    val seed: Track,
    val library: LibraryState,
    val discovery: Float,
    val session: SessionSnapshot = SessionSnapshot(),
    /** Songs already queued, which shouldn't appear twice. */
    val queued: List<Track> = emptyList(),
    val count: Int = 10,
    val mode: SessionMode = SessionMode.AUTOMATIC,
    val allowLocal: Boolean = false
)

object RadioRanker {
    private const val PER_ARTIST = 2

    fun pick(request: RadioRequest): List<Track> {
        val library = request.library
        val seedArtist = SongIdentity.artistKey(request.seed)
        val seedVariants = SongIdentity.variantWords(request.seed)
        val key: (String) -> String = SongIdentity::videoKey
        val blockedIds = (request.session.playedIds + request.queued.map(Track::id) + request.seed.id + library.dismissed).map { key(it) }.toSet()
        val blockedTitles = request.session.playedTitles + request.queued.map(SongIdentity::titleKey) + SongIdentity.titleKey(request.seed)
        val liked = library.liked.map { key(it.id) }.toSet()
        val likedArtists = library.liked.map(SongIdentity::artistKey).toSet()
        val listening = library.listening.mapKeys { key(it.key) }
        val familiar = (library.history + library.liked).map { key(it.id) }.toSet() + listening.filterValues { it.plays > 0 }.keys
        val heard = library.history.map { key(it.id) }.toSet() + listening.filterValues { it.plays > 0 }.keys
        val fromSeed = library.transitions[seedArtist].orEmpty()
        val discovery = when (request.mode) {
            SessionMode.EXPLORE -> 1.0
            SessionMode.KEEP_MOOD -> .25
            else -> (request.discovery.takeIf(Float::isFinite) ?: .65f).coerceIn(0f, 1f).toDouble()
        }
        val heardTitles = if (request.mode == SessionMode.AVOID_REPEATS)
            library.history.map(SongIdentity::titleKey).toSet() + library.liked.filter { (listening[key(it.id)]?.plays ?: 0) > 0 }.map(SongIdentity::titleKey)
            else emptySet()

        // Earlier in a radio means closer to the seed; showing up in several radios means closer to the session.
        val prior = mutableMapOf<String, Double>()
        val byKey = mutableMapOf<String, Track>()
        request.pools.forEachIndexed { pool, tracks ->
            val weight = if (pool == 0) 1.0 else .6
            tracks.distinctBy { key(it.id) }.forEachIndexed { index, track ->
                prior[key(track.id)] = (prior[key(track.id)] ?: 0.0) + weight / (1.0 + index / 6.0)
                byKey.putIfAbsent(key(track.id), track)
            }
        }

        val scored = byKey.values.filter { track ->
            track.kind == ItemKind.SONG && (!track.local || request.allowLocal) && key(track.id) !in blockedIds &&
                (track.durationSeconds == 0L || track.durationSeconds in 60..600) &&
                (listening[key(track.id)]?.skips ?: 0) < 3 &&
                (request.mode != SessionMode.AVOID_REPEATS || (key(track.id) !in heard && SongIdentity.titleKey(track) !in heardTitles)) &&
                (SongIdentity.variantWords(track) - seedVariants).isEmpty()
        }.map { track ->
            val artist = SongIdentity.artistKey(track)
            val id = key(track.id)
            var score = prior.getValue(id)
            if (request.mode == SessionMode.KEEP_MOOD) score *= 2.0
            if (id in liked) score += .8
            if (artist in likedArtists) score += .35
            score += (listening[id]?.affinity() ?: 0.0).coerceIn(-3.0, 5.0) * .12
            score += if (id in familiar) (1 - discovery) * .6 else discovery * .6
            if (request.mode == SessionMode.EXPLORE) {
                score += if (id in familiar) -1.2 else 1.2
                if (artist !in likedArtists && artist != seedArtist) score += .7
            }
            if (SongIdentity.isReupload(track)) score -= .3
            score -= min(2.5, .9 * (request.session.skippedArtists[artist] ?: 0))
            score += .2 * min(2, request.session.finishedArtists[artist] ?: 0)
            fromSeed[artist]?.let { move ->
                val confidence = min(1.0, (move.plays + move.skips) / 6.0)
                score += (move.keepRate() - .5) * .9 * confidence
            }
            track to score
        }.sortedByDescending { it.second }.map { it.first }

        // Never the same artist twice in a row, and at most two each per batch while there's an alternative.
        val picked = mutableListOf<Track>()
        val titles = blockedTitles.toMutableSet()
        val perArtist = mutableMapOf<String, Int>()
        var previous = seedArtist
        val pool = scored.toMutableList()
        while (picked.size < request.count && pool.isNotEmpty()) {
            val next = pool.firstOrNull { it.fits(previous, perArtist, titles) } ?: pool.firstOrNull { SongIdentity.titleKey(it) !in titles } ?: break
            pool.remove(next)
            val artist = SongIdentity.artistKey(next)
            picked += next; titles += SongIdentity.titleKey(next)
            perArtist[artist] = (perArtist[artist] ?: 0) + 1
            previous = artist
        }
        return picked
    }

    private fun Track.fits(previous: String, perArtist: Map<String, Int>, titles: Set<String>): Boolean {
        val artist = SongIdentity.artistKey(this)
        return artist != previous && (perArtist[artist] ?: 0) < PER_ARTIST && SongIdentity.titleKey(this) !in titles
    }
}
