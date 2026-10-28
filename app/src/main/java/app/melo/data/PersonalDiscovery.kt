package app.melo.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek
import kotlin.math.ln
import kotlin.math.roundToInt

enum class ListeningMoment(val label: String) {
    MORNING("Morning"), AFTERNOON("Afternoon"), EVENING("Evening"), NIGHT("Late night");
    companion object {
        fun at(hour: Int): ListeningMoment = when (hour) { in 5..11 -> MORNING; in 12..16 -> AFTERNOON; in 17..21 -> EVENING; else -> NIGHT }
    }
}
enum class DiscoveryKind { DAILY, WEEKLY, MOMENT, REPEAT }
data class DiscoveryMix(val kind: DiscoveryKind, val title: String, val subtitle: String, val period: String,
    val tracks: List<Track>, val updated: Long = 0)
data class PersonalDiscoveryState(val mixes: List<DiscoveryMix> = emptyList(), val refreshing: Boolean = false,
    val saved: Boolean = false, val message: String? = null)

/** Deterministic, explainable ranking over real provider candidates and the listener's own music. */
object PersonalDiscoveryEngine {
    fun period(kind: DiscoveryKind, time: LocalDateTime): String = when (kind) {
        DiscoveryKind.WEEKLY -> time.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        DiscoveryKind.MOMENT -> "${time.toLocalDate()}:${ListeningMoment.at(time.hour)}"
        else -> time.toLocalDate().toString()
    }
    private fun id(track: Track) = SongIdentity.videoKey(track.id)
    private fun jitter(track: Track, salt: String) = (("$salt:${id(track)}".hashCode().toLong() and 0x7fffffff) % 1009) / 1009.0
    private fun eligibility(library: LibraryState): (Track) -> Boolean {
        val rejected = library.dismissed.map(SongIdentity::videoKey).toSet()
        val stats = library.listening.mapKeys { SongIdentity.videoKey(it.key) }
        val liked = library.liked.map(::id).toSet()
        return { track -> track.kind == ItemKind.SONG && id(track) !in rejected && (stats[id(track)]?.skips ?: 0) < 3 &&
            (id(track) in liked || (SongIdentity.variantWords(track).isEmpty() && (track.durationSeconds == 0L || track.durationSeconds in 60..600))) }
    }
    fun allowed(track: Track, library: LibraryState): Boolean = eligibility(library)(track)
    fun seeds(library: LibraryState, date: LocalDate): List<Track> {
        val liked = library.liked.map(::id).toSet()
        val accepts = eligibility(library)
        val pool = (library.liked + library.history).distinctBy(::id).filter { !it.local && accepts(it) }
            .sortedByDescending { (if (id(it) in liked) 5.0 else 0.0) + (library.listening[it.id]?.affinity() ?: 0.0) }
        val byArtist = pool.distinctBy(SongIdentity::artistKey)
        val rotating = byArtist.drop(2).sortedByDescending { jitter(it, date.toString()) }
        return (byArtist.take(2) + rotating + pool).distinctBy(::id).take(4)
    }
    fun build(kind: DiscoveryKind, candidates: List<Track>, library: LibraryState, discovery: Float,
              time: LocalDateTime, limit: Int = 24): DiscoveryMix {
        val period = period(kind, time)
        val known = (library.liked + library.history + library.local).distinctBy(::id)
        val liked = library.liked.map(::id).toSet()
        val heardIds = library.history.map(::id).toSet() + library.listening.filterValues { it.plays > 0 }.keys.map(SongIdentity::videoKey)
        val heardTitles = known.filter { id(it) in heardIds }.map(SongIdentity::titleKey).toSet()
        val moment = ListeningMoment.at(time.hour)
        val momentPlays = library.moments[moment].orEmpty()
        val artistAffinity = known.groupBy(SongIdentity::artistKey).mapValues { (_, tracks) ->
            tracks.sumOf { (if (id(it) in liked) 2.0 else 0.0) + (library.listening[it.id]?.affinity() ?: 0.0).coerceIn(-4.0, 6.0) }.coerceIn(-4.0, 12.0)
        }
        val momentArtists = known.groupBy(SongIdentity::artistKey).mapValues { (_, tracks) -> tracks.sumOf { momentPlays[it.id] ?: 0L } }
        val providerPrior = candidates.withIndex().groupBy { id(it.value) }.mapValues { (_, occurrences) ->
            occurrences.sumOf { 1.0 / (1 + it.index % 30 / 5.0) }.coerceAtMost(3.0)
        }
        val pool = (candidates + known).distinctBy(::id).distinctBy(SongIdentity::titleKey).filter(eligibility(library))
        fun fresh(track: Track) = !track.local && id(track) !in heardIds && SongIdentity.titleKey(track) !in heardTitles && id(track) !in liked
        fun score(track: Track): Double {
            val stats = library.listening[track.id] ?: ListeningStats()
            val artist = SongIdentity.artistKey(track)
            val affinity = stats.affinity().coerceIn(-6.0, 10.0)
            val prior = providerPrior[id(track)] ?: 0.0
            return when (kind) {
                DiscoveryKind.REPEAT -> affinity + ln(1.0 + stats.listenedMs / 60_000.0) + (if (id(track) in liked) 2 else 0)
                DiscoveryKind.MOMENT -> prior + (artistAffinity[artist] ?: 0.0) * .15 + affinity * .15 +
                    ln(1.0 + (momentPlays[track.id] ?: 0) / 60_000.0) * 2 + ln(1.0 + (momentArtists[artist] ?: 0) / 60_000.0) + jitter(track, period) * 1.5
                DiscoveryKind.WEEKLY -> prior + (artistAffinity[artist] ?: 0.0) * .12 + jitter(track, period) * 2.0
                DiscoveryKind.DAILY -> prior + affinity * .3 + (artistAffinity[artist] ?: 0.0) * .15 + jitter(track, period) * 2.0
            }
        }
        val ranked = pool.sortedByDescending(::score)
        val eligible = when (kind) {
            DiscoveryKind.WEEKLY -> ranked.filter(::fresh)
            DiscoveryKind.REPEAT -> ranked.filter { val stats = library.listening[it.id]; stats != null && (stats.completions > 0 || stats.listenedMs >= 60_000) && stats.affinity() > 0 }
            else -> ranked
        }
        val ordered = if (kind == DiscoveryKind.DAILY) {
            val ratio = (discovery.takeIf(Float::isFinite) ?: .65f).coerceIn(0f, 1f)
            val freshTarget = (limit * ratio).roundToInt()
            val selected = diverse(eligible.filter(::fresh), freshTarget) + diverse(eligible.filterNot(::fresh), limit - freshTarget)
            (selected + eligible).distinctBy(::id)
        } else eligible
        val tracks = if (kind == DiscoveryKind.DAILY) interleaveArtists(ordered.take(limit)) else diverse(ordered, limit)
        val artists = seeds(library, time.toLocalDate()).take(2).map(ArtistIdentity::name).distinct()
        val because = if (artists.isEmpty()) "Shaped by your listening" else "Inspired by ${artists.joinToString(" & ")}"
        return DiscoveryMix(kind, when (kind) {
            DiscoveryKind.DAILY -> "Daily mix"; DiscoveryKind.WEEKLY -> "Weekly discoveries"
            DiscoveryKind.MOMENT -> "${moment.label} mix"; DiscoveryKind.REPEAT -> "On repeat"
        }, when (kind) {
            DiscoveryKind.DAILY -> because
            DiscoveryKind.WEEKLY -> "Unheard finds · refreshed on Mondays"
            DiscoveryKind.MOMENT -> if (momentPlays.isEmpty()) "A mix for now, learning as you listen" else "From your ${moment.label.lowercase()} listening"
            DiscoveryKind.REPEAT -> "The songs you keep coming back to"
        }, period, tracks)
    }
    private fun diverse(pool: List<Track>, limit: Int): List<Track> {
        if (limit <= 0) return emptyList()
        val counts = mutableMapOf<String, Int>()
        val first = pool.filter { track ->
            val key = SongIdentity.artistKey(track); val count = counts[key] ?: 0
            if (count < 3) { counts[key] = count + 1; true } else false
        }.take(limit)
        return interleaveArtists((first + pool).distinctBy(::id).take(limit))
    }
    private fun interleaveArtists(pool: List<Track>): List<Track> {
        val remaining = pool.toMutableList(); val result = mutableListOf<Track>()
        while (remaining.isNotEmpty()) {
            val previous = result.lastOrNull()?.let(SongIdentity::artistKey)
            val next = remaining.firstOrNull { SongIdentity.artistKey(it) != previous } ?: remaining.first()
            result += next; remaining.remove(next)
        }
        return result
    }
}

class PersonalDiscoveryRepository(private val cache: CatalogueCache, private val radio: suspend (Track) -> List<Track>,
    private val online: () -> Boolean, private val now: () -> LocalDateTime = LocalDateTime::now) {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(PersonalDiscoveryState())
    val state = mutableState.asStateFlow()
    private val pools = linkedMapOf<String, Pair<Long, List<Track>>>()
    private var loaded = false
    suspend fun refresh(library: LibraryState, discovery: Float, force: Boolean = false) = withContext(Dispatchers.IO) { mutex.withLock {
        val time = now()
        if (!loaded) {
            val saved = DiscoveryKind.entries.mapNotNull { kind -> cache.read("mix:$kind")?.let {
                PersonalDiscoveryEngine.build(kind, emptyList(), library, discovery, time).copy(tracks = it.tracks, period = it.suggestion, updated = it.created)
            } }
            mutableState.value = PersonalDiscoveryState(saved, saved = saved.isNotEmpty())
            loaded = true
        }
        val current = mutableState.value.mixes
        fun assemble(candidates: List<Track>): List<DiscoveryMix> = DiscoveryKind.entries.map { kind ->
            val generated = PersonalDiscoveryEngine.build(kind, candidates, library, discovery, time)
            val previous = current.firstOrNull { it.kind == kind }
            val previousTracks = previous?.tracks.orEmpty().filter { PersonalDiscoveryEngine.allowed(it, library) }
            // Weekly discoveries stay recognisable all week; feedback removes songs immediately.
            if (kind == DiscoveryKind.WEEKLY && previous?.period == generated.period && previousTracks.isNotEmpty())
                generated.copy(tracks = (previousTracks + generated.tracks).distinctBy(SongIdentity::titleKey).take(24), updated = previous.updated)
            else if (candidates.isEmpty() && previousTracks.isNotEmpty() && kind != DiscoveryKind.REPEAT)
                generated.copy(tracks = (previousTracks + generated.tracks).distinctBy(SongIdentity::titleKey).take(24), period = previous!!.period, updated = previous.updated)
            else generated.copy(updated = System.currentTimeMillis())
        }
        val cachedCandidates = pools.values.flatMap { it.second }
        mutableState.value = PersonalDiscoveryState(assemble(cachedCandidates), refreshing = online(), saved = !online())
        if (!online()) return@withLock
        try {
            val seeds = PersonalDiscoveryEngine.seeds(library, time.toLocalDate())
            var failed = false
            for (seed in seeds) {
                val previous = pools[seed.id]
                val ttl = if (previous?.second?.isEmpty() == true) 2 * 60_000 else 30 * 60_000
                if (!force && previous != null && System.currentTimeMillis() - previous.first < ttl) continue
                try {
                    val tracks = radio(seed).take(35)
                    pools[seed.id] = System.currentTimeMillis() to tracks
                    mutableState.value = mutableState.value.copy(mixes = assemble(seeds.flatMap { pools[it.id]?.second.orEmpty() }))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true; if (previous == null) pools[seed.id] = System.currentTimeMillis() to emptyList(); break }
                if (!online()) break
            }
            while (pools.size > 16) pools.remove(pools.keys.first())
            val candidates = seeds.flatMap { pools[it.id]?.second.orEmpty() }
            val mixes = assemble(candidates)
            mixes.forEach { mix ->
                if (mix.tracks != current.firstOrNull { it.kind == mix.kind }?.tracks || mix.period != current.firstOrNull { it.kind == mix.kind }?.period)
                    cache.write("mix:${mix.kind}", mix.tracks, mix.period)
            }
            mutableState.value = PersonalDiscoveryState(mixes, saved = failed || !online(),
                message = if (failed) "Showing your saved mixes. We'll try again when the connection improves." else null)
        } finally { mutableState.value = mutableState.value.copy(refreshing = false) }
    } }
    suspend fun clear() = withContext(Dispatchers.IO) { mutex.withLock {
        pools.clear(); loaded = true
        DiscoveryKind.entries.forEach { cache.write("mix:$it", emptyList()) }
        mutableState.value = PersonalDiscoveryState()
    } }
}
