package app.melo.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class InsightPeriod(val label: String) { WEEK("Week"), MONTH("Month");
    fun start(date: LocalDate): LocalDate = when (this) {
        WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        MONTH -> date.withDayOfMonth(1)
    }
    fun next(start: LocalDate): LocalDate = if (this == WEEK) start.plusWeeks(1) else start.plusMonths(1)
    fun previous(start: LocalDate): LocalDate = if (this == WEEK) start.minusWeeks(1) else start.minusMonths(1)
}

data class DailyListening(val track: Track, val date: LocalDate, val listenedMs: Long, val plays: Int)
data class TrackInsight(val track: Track, val listenedMs: Long, val plays: Int)
data class ArtistInsight(val name: String, val artwork: String, val listenedMs: Long, val plays: Int)
data class ListeningInsights(
    val period: InsightPeriod = InsightPeriod.WEEK,
    val start: LocalDate = InsightPeriod.WEEK.start(LocalDate.now()),
    val listenedMs: Long = 0,
    val plays: Int = 0,
    val activeDays: Int = 0,
    val days: Map<LocalDate, Long> = emptyMap(),
    val tracks: List<TrackInsight> = emptyList(),
    val artists: List<ArtistInsight> = emptyList()
) {
    companion object {
        fun summarize(rows: List<DailyListening>, period: InsightPeriod, date: LocalDate): ListeningInsights {
            val start = period.start(date)
            val end = period.next(start)
            val eligible = rows.filter { it.date >= start && it.date < end }
            val tracks = eligible.groupBy { SongIdentity.videoKey(it.track.id) }.values.map { entries ->
                TrackInsight(entries.first().track, entries.sumOf { it.listenedMs.coerceAtLeast(0) }, entries.sumOf { it.plays.coerceAtLeast(0) })
            }.sortedWith(compareByDescending<TrackInsight> { it.listenedMs }.thenByDescending { it.plays }.thenBy { it.track.title })
            val artists = tracks.groupBy { SongIdentity.artistKey(it.track) }.values.map { entries ->
                val track = entries.first().track
                ArtistInsight(ArtistIdentity.name(track), track.artwork, entries.sumOf { it.listenedMs }, entries.sumOf { it.plays })
            }.sortedWith(compareByDescending<ArtistInsight> { it.listenedMs }.thenBy { it.name })
            val daily = eligible.groupBy { it.date }.mapValues { (_, entries) -> entries.sumOf { it.listenedMs.coerceAtLeast(0) } }
            val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it < end }.associateWith { daily[it] ?: 0L }
            return ListeningInsights(period, start, tracks.sumOf { it.listenedMs }, tracks.sumOf { it.plays },
                daily.values.count { it > 0 }, days, tracks.take(20), artists.take(20))
        }
    }
}

object ArtistIdentity {
    fun name(track: Track): String = if (track.kind == ItemKind.ARTIST) track.title else {
        if (SongIdentity.isReupload(track)) SongIdentity.artistKey(track).replaceFirstChar(Char::titlecase)
        else track.artist.removeSuffix(" - Topic").removeSuffix("VEVO").trim().ifBlank { "Unknown artist" }
    }
    fun matches(track: Track, name: String): Boolean = SongIdentity.artistKey(track) ==
        SongIdentity.artistKey(Track("", "", name))
}
