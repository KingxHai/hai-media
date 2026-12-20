package nl.haidonovan.haimedia.ui.logboek

import nl.haidonovan.haimedia.i18n.tr

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID

/*
 * Logboek — pure logica (geen Android), getest in LogboekModelTest.
 *
 * Bron: Jellyfin onthoudt per item alleen de LAATSTE keer dat je het speelde (UserData.LastPlayedDate) en hoe vaak
 * (PlayCount). Een herkijk telt dus mee in de uren, maar alleen op de laatste datum.
 */

private const val TICKS_PER_MINUTE = 600_000_000L

/** Eén regel in het logboek: een film of aflevering die je (deels) keek. */
data class LogEntry(
    val id: UUID,
    val isEpisode: Boolean,
    val title: String,
    val seriesName: String? = null,
    val seriesId: UUID? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val runtimeTicks: Long = 0L,
    val playCount: Int = 1,
    /** Helemaal gezien (Jellyfin "Played"); false = deels gekeken (hervatpunt). */
    val played: Boolean = true,
    val positionTicks: Long = 0L,
    val lastPlayed: LocalDateTime,
    val genres: List<String> = emptyList(),
) {
    /**
     * Kijkminuten: uitgekeken = één keer de speelduur; deels gekeken = tot het hervatpunt.
     * PlayCount gebruiken we niet: Jellyfin verhoogt die bij elke start (ook hervatten), dus in drie keer
     * uitgekeken telde anders drie keer. Herkijken telt daardoor niet extra mee (Jellyfin bewaart geen historie).
     */
    val minutes: Double get() = when {
        played -> runtimeTicks.toDouble() / TICKS_PER_MINUTE
        else -> positionTicks.toDouble() / TICKS_PER_MINUTE
    }
}

/** BaseItemDto → [LogEntry]; null als er geen "laatst gespeeld" is of het geen film/aflevering is. */
fun BaseItemDto.toLogEntry(): LogEntry? {
    val ud = userData ?: return null
    val last = ud.lastPlayedDate ?: return null
    val ep = type == BaseItemKind.EPISODE
    if (!ep && type != BaseItemKind.MOVIE) return null
    return LogEntry(
        id = id, isEpisode = ep, title = name.orEmpty(),
        seriesName = seriesName, seriesId = seriesId,
        season = parentIndexNumber, episode = indexNumber,
        runtimeTicks = runTimeTicks ?: 0L, playCount = ud.playCount,
        played = ud.played, positionTicks = ud.playbackPositionTicks,
        lastPlayed = last, genres = genres.orEmpty(),
    )
}

enum class LogPeriod(private val nl: String, private val en: String) {
    WEEK("Deze week", "This week"), MONTH("Deze maand", "This month"), YEAR("Dit jaar", "This year"), ALL("Altijd", "All time");
    val label: String get() = tr(nl, en)
}

/** Een staaf in de grafiek. */
data class Bar(val label: String, val hours: Double)

data class TopSeries(val name: String, val seriesId: UUID?, val episodes: Int, val hours: Double)
data class TopGenre(val name: String, val count: Int, val hours: Double)

data class LogStats(
    val hours: Double,
    val films: Int,
    val episodes: Int,
    val series: Int,
    val topSeries: List<TopSeries>,
    val topGenres: List<TopGenre>,
    val bars: List<Bar>,
    /** Uitleg bij de grafiek: "per dag", "per maand" … */
    val barsUnit: String,
)

/** Een dag in de tijdlijn. */
data class LogDay(val date: LocalDate, val label: String, val entries: List<LogEntry>)

object Logboek {
    private val NL: Locale get() = nl.haidonovan.haimedia.i18n.I18n.locale

    /** Eerste dag van de periode (inclusief); null = altijd. Week begint op maandag. */
    fun periodStart(period: LogPeriod, today: LocalDate): LocalDate? = when (period) {
        LogPeriod.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        LogPeriod.MONTH -> today.withDayOfMonth(1)
        LogPeriod.YEAR -> today.withDayOfYear(1)
        LogPeriod.ALL -> null
    }

    fun inPeriod(entries: List<LogEntry>, period: LogPeriod, today: LocalDate): List<LogEntry> {
        val start = periodStart(period, today) ?: return entries
        return entries.filter { val d = it.lastPlayed.toLocalDate(); !d.isBefore(start) && !d.isAfter(today) }
    }

    /** Uren afgerond op hele uren (onder de 10 op een half uur), als tekst: "84", "3,5", "0". */
    fun hoursText(hours: Double): String {
        if (hours >= 10) return Math.round(hours).toString()
        val half = Math.round(hours * 2) / 2.0
        return if (half % 1.0 == 0.0) half.toLong().toString() else "%.1f".format(NL, half)
    }

    fun stats(all: List<LogEntry>, period: LogPeriod, today: LocalDate, top: Int = 5): LogStats {
        val e = inPeriod(all, period, today)
        val done = e.filter { it.played }
        val eps = e.filter { it.isEpisode }
        val topSeries = eps.filter { it.seriesName != null }
            .groupBy { it.seriesId?.toString() ?: it.seriesName!! }
            .map { (_, list) -> TopSeries(list.first().seriesName!!, list.first().seriesId, list.size, list.sumOf { it.minutes } / 60.0) }
            .sortedWith(compareByDescending<TopSeries> { it.episodes }.thenByDescending { it.hours }.thenBy { it.name })
            .take(top)
        // Genres: per titel één keer (een serie telt per aflevering, zoals je hem keek), op uren gesorteerd
        val genreMap = LinkedHashMap<String, Pair<Int, Double>>()
        for (x in e) for (g in x.genres.distinct()) {
            val (c, h) = genreMap[g] ?: (0 to 0.0)
            genreMap[g] = (c + 1) to (h + x.minutes / 60.0)
        }
        val topGenres = genreMap.map { (g, v) -> TopGenre(g, v.first, v.second) }
            .sortedWith(compareByDescending<TopGenre> { it.hours }.thenByDescending { it.count }.thenBy { it.name })
            .take(top)
        val (bars, unit) = bars(e, period, today, all)
        return LogStats(
            hours = e.sumOf { it.minutes } / 60.0,
            films = done.count { !it.isEpisode },
            episodes = done.count { it.isEpisode },
            series = eps.mapNotNull { it.seriesId?.toString() ?: it.seriesName }.distinct().size,
            topSeries = topSeries, topGenres = topGenres, bars = bars, barsUnit = unit,
        )
    }

    private val DAY_LETTERS: List<String> get() = if (nl.haidonovan.haimedia.i18n.I18n.isNl) listOf("ma", "di", "wo", "do", "vr", "za", "zo")
        else listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")

    /** Staven: week = per dag, maand = per dag, jaar = per maand, altijd = per maand (≤ 2 jaar) of per jaar. */
    fun bars(e: List<LogEntry>, period: LogPeriod, today: LocalDate, all: List<LogEntry> = e): Pair<List<Bar>, String> {
        fun hoursOn(pred: (LocalDate) -> Boolean) = e.filter { pred(it.lastPlayed.toLocalDate()) }.sumOf { it.minutes } / 60.0
        return when (period) {
            LogPeriod.WEEK -> {
                val mon = periodStart(period, today)!!
                (0 until 7).map { i -> val d = mon.plusDays(i.toLong()); Bar(DAY_LETTERS[i], hoursOn { it == d }) } to tr("per dag", "per day")
            }
            LogPeriod.MONTH -> {
                val first = today.withDayOfMonth(1)
                (1..today.lengthOfMonth()).map { n ->
                    val d = first.withDayOfMonth(n)
                    Bar(if (n == 1 || n % 5 == 0) n.toString() else "", hoursOn { it == d })
                } to tr("per dag", "per day")
            }
            LogPeriod.YEAR -> (1..12).map { m -> Bar(monthShort(m), hoursOn { it.year == today.year && it.monthValue == m }) } to tr("per maand", "per month")
            LogPeriod.ALL -> {
                val oldest = all.minOfOrNull { it.lastPlayed.toLocalDate() } ?: today
                val months = (today.year - oldest.year) * 12 + (today.monthValue - oldest.monthValue) + 1
                if (months <= 24) {
                    val start = today.withDayOfMonth(1).minusMonths((months.coerceAtLeast(6) - 1).toLong())
                    (0 until months.coerceAtLeast(6)).map { i ->
                        val m = start.plusMonths(i.toLong())
                        Bar(monthShort(m.monthValue), hoursOn { it.year == m.year && it.monthValue == m.monthValue })
                    } to tr("per maand", "per month")
                } else {
                    (oldest.year..today.year).map { y -> Bar("'" + (y % 100).toString().padStart(2, '0'), hoursOn { it.year == y }) } to tr("per jaar", "per year")
                }
            }
        }
    }

    private fun monthShort(m: Int): String = java.time.Month.of(m).getDisplayName(TextStyle.SHORT, NL).trimEnd('.').take(3)

    /** Kop van een dag: "Vandaag", "Gisteren", "Maandag 23 november" (jaartal erbij als het niet dit jaar is). */
    fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
        today -> tr("Vandaag", "Today")
        today.minusDays(1) -> tr("Gisteren", "Yesterday")
        else -> {
            val dow = date.dayOfWeek.getDisplayName(TextStyle.FULL, NL).replaceFirstChar { it.titlecase(NL) }
            val month = date.month.getDisplayName(TextStyle.FULL, NL)
            // NL: "Maandag 23 november"; EN: "Monday 23 November" (beide: dag maand)
            "$dow ${date.dayOfMonth} ${if (nl.haidonovan.haimedia.i18n.I18n.isNl) month else month.replaceFirstChar { it.titlecase(NL) }}" + if (date.year != today.year) " ${date.year}" else ""
        }
    }

    /** Tijdlijn: nieuwste eerst, per dag gegroepeerd. */
    fun days(entries: List<LogEntry>, today: LocalDate): List<LogDay> =
        entries.sortedByDescending { it.lastPlayed }
            .groupBy { it.lastPlayed.toLocalDate() }
            .map { (d, list) -> LogDay(d, dayLabel(d, today), list) }

    /** Ondertitel van een regel: "Breaking Bad · S2 E3" voor afleveringen, "Film" voor films. */
    fun subtitle(e: LogEntry): String = if (e.isEpisode) {
        listOfNotNull(e.seriesName, episodeCode(e)).joinToString(" · ")
    } else tr("Film", "Movie")

    fun episodeCode(e: LogEntry): String? = when {
        e.season != null && e.episode != null -> "S${e.season} E${e.episode}"
        e.episode != null -> "E${e.episode}"
        else -> null
    }

    /** Lijsten samenvoegen (helemaal gezien + deels gekeken) zonder dubbelen. */
    fun merge(played: List<LogEntry>, resumable: List<LogEntry>): List<LogEntry> =
        (played + resumable).distinctBy { it.id }.sortedByDescending { it.lastPlayed }
}
