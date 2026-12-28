package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.plural
import nl.haidonovan.haimedia.i18n.tr
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Eén lopende download van Radarr/Sonarr, zoals Jellyseerr hem doorgeeft (`media.downloadStatus`). */
data class SeerrDownload(val size: Long, val left: Long, val timeLeft: String?, val season: Int?)

/** Waar een aanvraag nu staat, voor degene die hem deed. */
enum class RequestState { READY, REMOVED, DOWNLOADING, UP_TO_DATE, PARTLY, COMING, CINEMA, SEARCHING, NOT_FOUND, PENDING, DECLINED, FAILED }

data class RequestProgress(val state: RequestState, val label: String, val hint: String? = null, /** 0..1 tijdens het downloaden. */ val fraction: Float? = null)

/**
 * Jellyseerr geeft de status van de héle titel: een serie waarvan je alleen seizoen 2 vroeg blijft "deels beschikbaar",
 * en "wordt verwerkt" kan alles zijn. Hier rekenen we uit hoe het met de aanvraag zelf staat. Puur (getest).
 */
object RequestStatus {
    /** Zo lang mag het zoeken duren voordat we "nog niet gevonden" zeggen. */
    const val SEARCH_DAYS = 3L
    /** Zonder bekende datum voor thuis: zo lang na de bioscoop gaan we ervan uit dat hij alleen daar draait. */
    const val CINEMA_DAYS = 100L

    fun date(iso: String?): LocalDate? = iso?.take(10)?.takeIf { it.length == 10 }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /**
     * Gevraagde seizoenen zonder specials. Een seizoen dat TMDB niet (meer) kent telt niet mee: dat komt er nooit
     * (bij anime telt TVDB soms twee seizoenen waar TMDB er één heeft).
     */
    private fun seasons(r: SeerrRequest, d: SeerrDetails?): List<Int> {
        val asked = r.seasons.filter { it > 0 }
        val real = d?.seasons?.map { it.number }?.toSet().orEmpty()
        return asked.filter { it in real }.ifEmpty { asked }
    }

    /** Gevraagde seizoenen die nog niet compleet zijn. */
    fun openSeasons(r: SeerrRequest, d: SeerrDetails?): List<Int> =
        seasons(r, d).filter { d?.mediaSeasons?.get(it) != SeerrStatus.AVAILABLE && d?.mediaSeasons?.get(it) != SeerrStatus.DELETED }

    /**
     * Mediastatus van wat er gevraagd is: bij een serie alleen de gevraagde seizoenen. Voor de melding "staat klaar"
     * en voor "probleem melden". Zonder details: wat Jellyseerr over de hele titel zegt.
     */
    fun asked(r: SeerrRequest, d: SeerrDetails?): SeerrStatus {
        if (r.type == SeerrMediaType.MOVIE || d == null || d.mediaSeasons.isEmpty()) return r.mediaStatus
        val s = seasons(r, d).map { d.mediaSeasons[it] ?: SeerrStatus.UNKNOWN }
        return when {
            s.isEmpty() -> r.mediaStatus
            s.all { it == SeerrStatus.DELETED } -> SeerrStatus.DELETED
            s.all { it == SeerrStatus.AVAILABLE || it == SeerrStatus.DELETED } -> SeerrStatus.AVAILABLE
            s.any { it == SeerrStatus.AVAILABLE || it == SeerrStatus.PARTIAL } -> SeerrStatus.PARTIAL
            else -> SeerrStatus.PROCESSING
        }
    }

    /**
     * [airDates]: per open seizoen de uitzenddatums van de afleveringen (null = datum onbekend); ontbreekt een seizoen,
     * dan is het niet opgehaald. [have]: per seizoen hoeveel afleveringen er in Jellyfin staan (null = onbekend).
     */
    fun of(r: SeerrRequest, d: SeerrDetails?, today: LocalDate, airDates: Map<Int, List<LocalDate?>> = emptyMap(), have: Map<Int, Int>? = null): RequestProgress {
        val asked = asked(r, d)
        when {
            r.requestStatus == 3 -> return RequestProgress(RequestState.DECLINED, tr("Afgewezen", "Declined"))
            asked == SeerrStatus.DELETED -> return RequestProgress(RequestState.REMOVED, tr("Verwijderd", "Removed"), tr("Stond erop, maar is weer weggehaald. Je kunt hem opnieuw aanvragen.", "It was here but has been removed. You can request it again."))
            asked == SeerrStatus.AVAILABLE -> {
                val gone = r.seasons.filter { d?.mediaSeasons?.get(it) == SeerrStatus.DELETED && it > 0 }
                return RequestProgress(RequestState.READY, tr("Klaar om te kijken", "Ready to watch"),
                    gone.takeIf { it.isNotEmpty() }?.let { tr("Weer weggehaald: seizoen ${it.joinToString(", ")}", "Removed again: season ${it.joinToString(", ")}") })
            }
            r.requestStatus == 1 -> return RequestProgress(RequestState.PENDING, tr("Wacht op goedkeuring", "Awaiting approval"))
            r.requestStatus == 4 -> return RequestProgress(RequestState.FAILED, tr("Mislukt", "Failed"), tr("Doorsturen naar de server lukte niet. Vraag de beheerder om hulp.", "Passing it on to the server failed. Ask the admin for help."))
        }
        downloading(r)?.let { return it }
        return if (r.type == SeerrMediaType.MOVIE) movie(r, d, today) else show(r, d, today, airDates, have, asked)
    }

    private fun downloading(r: SeerrRequest): RequestProgress? {
        val l = r.downloads.filter { it.season == null || r.seasons.isEmpty() || it.season in r.seasons }
        if (l.isEmpty()) return null
        val size = l.sumOf { it.size }
        val f = if (size > 0) ((size - l.sumOf { it.left }).toFloat() / size).coerceIn(0f, 1f) else null
        val left = l.singleOrNull()?.timeLeft?.let(::timeLeft)
        return RequestProgress(RequestState.DOWNLOADING, tr("Downloadt", "Downloading") + (f?.let { " · ${(it * 100).toInt()}%" } ?: ""),
            left ?: l.size.takeIf { it > 1 }?.let { tr("$it afleveringen onderweg", "$it episodes on the way") }, f)
    }

    /** Sonarr/Radarr: "[d.]uu:mm:ss" → "nog 1 uur 20 min". */
    fun timeLeft(s: String): String? {
        val m = Regex("""^(?:(\d+)\.)?(\d+):(\d+):(\d+)""").find(s) ?: return null
        val (d, h, min, _) = m.destructured
        val total = (d.toLongOrNull() ?: 0) * 1440 + h.toLong() * 60 + min.toLong()
        return when {
            total <= 0L -> tr("bijna klaar", "almost done")
            total < 60 -> tr("nog $total min", "$total min left")
            total < 1440 -> tr("nog ${total / 60} uur ${total % 60} min", "${total / 60} h ${total % 60} min left")
            else -> tr("nog ${plural((total / 1440).toInt(), "dag", "dagen", "day", "days")}", "${plural((total / 1440).toInt(), "dag", "dagen", "day", "days")} left")
        }
    }

    private fun movie(r: SeerrRequest, d: SeerrDetails?, today: LocalDate): RequestProgress {
        val out = date(d?.date); val home = date(d?.homeDate)
        return when {
            home != null && home <= today -> searching(r, home, today)
            out != null && out > today -> coming(out, today)
            home != null -> RequestProgress(RequestState.CINEMA, tr("Nog niet thuis te zien", "Not out at home yet"), tr("Verwacht ${day(home, today)}", "Expected ${day(home, today)}"))
            out == null -> if (d == null) searching(r, null, today) else coming(null, today)
            out.plusDays(CINEMA_DAYS) > today -> RequestProgress(RequestState.CINEMA, tr("Nog niet thuis te zien", "Not out at home yet"), tr("Draait waarschijnlijk nog alleen in de bioscoop", "Probably still in cinemas only"))
            else -> searching(r, out, today)
        }
    }

    private fun show(r: SeerrRequest, d: SeerrDetails?, today: LocalDate, airDates: Map<Int, List<LocalDate?>>, have: Map<Int, Int>?, asked: SeerrStatus): RequestProgress {
        val open = openSeasons(r, d)
        val some = asked == SeerrStatus.PARTIAL
        val known = open.isNotEmpty() && open.all { it in airDates }
        if (!known) return if (some) partly(null) else searching(r, null, today)
        val eps = open.flatMap { airDates.getValue(it) }
        val aired = eps.filterNotNull().filter { it <= today }
        val next = eps.filterNotNull().filter { it > today }.minOrNull()
        val got = have?.let { h -> open.sumOf { h[it] ?: 0 } }
        return when {
            aired.isEmpty() -> if (some) RequestProgress(RequestState.UP_TO_DATE, tr("Je kunt alvast kijken", "You can start watching"), comingHint(open, next, today)) else coming(next, today)
            // alles wat al is uitgezonden staat erop; de rest moet nog komen
            got != null && got >= aired.size && aired.size < eps.size -> RequestProgress(RequestState.UP_TO_DATE, tr("Bij: $got van ${eps.size} afleveringen", "Up to date: $got of ${eps.size} episodes"),
                next?.let { tr("Volgende aflevering ${day(it, today)}", "Next episode ${day(it, today)}") })
            some -> partly(got?.takeIf { it > 0 }?.let { it to eps.size })
            else -> searching(r, aired.min(), today)
        }
    }

    private fun comingHint(open: List<Int>, next: LocalDate?, today: LocalDate): String {
        val s = open.joinToString(", ")
        return if (next != null) tr("Seizoen $s komt ${day(next, today)}", "Season $s arrives ${day(next, today)}") else tr("Seizoen $s is nog niet uit", "Season $s isn't out yet")
    }

    private fun partly(n: Pair<Int, Int>?) = RequestProgress(RequestState.PARTLY, tr("Deels klaar", "Partly ready"),
        n?.let { (a, b) -> tr("$a van $b afleveringen staan erop, de rest wordt gezocht", "$a of $b episodes are here, still looking for the rest") }
            ?: tr("Je kunt al beginnen, de rest wordt gezocht", "You can start, still looking for the rest"))

    private fun coming(on: LocalDate?, today: LocalDate) = RequestProgress(RequestState.COMING, tr("Nog niet uit", "Not released yet"),
        if (on != null) tr("Komt uit ${day(on, today)}", "Released ${day(on, today)}") else tr("Datum nog niet bekend", "Date not known yet"))

    /** [out] = sinds wanneer hij te vinden zou moeten zijn; de aanvraag (of goedkeuring) telt als die later was. */
    private fun searching(r: SeerrRequest, out: LocalDate?, today: LocalDate): RequestProgress {
        val since = listOfNotNull(date(r.createdAt), date(r.updatedAt), out).maxOrNull()
        return if (since != null && since.plusDays(SEARCH_DAYS) <= today)
            RequestProgress(RequestState.NOT_FOUND, tr("Nog niet gevonden", "Not found yet"), tr("Nog geen download te vinden. We blijven vanzelf zoeken.", "There's no download for it yet. We keep looking automatically."))
        else RequestProgress(RequestState.SEARCHING, tr("Wordt gezocht", "Searching"))
    }

    private fun day(d: LocalDate, today: LocalDate): String = when {
        d == today -> tr("vandaag", "today")
        d == today.plusDays(1) -> tr("morgen", "tomorrow")
        else -> tr("op ", "on ") + d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "d MMMM" else "d MMMM yyyy", nl.haidonovan.haimedia.i18n.I18n.locale))
    }

    /** Vroegste datum waarop een film thuis te zien is (digitaal 4, schijf 5, tv 6), over alle landen: Radarr zoekt wereldwijd. */
    fun homeDate(movie: JSONObject): String? {
        val res = movie.optJSONObject("releases")?.optJSONArray("results") ?: return null
        return (0 until res.length()).mapNotNull { res.optJSONObject(it)?.optJSONArray("release_dates") }
            .flatMap { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
            .filter { it.optInt("type") in 4..6 }.mapNotNull { date(it.optString("release_date")) }.minOrNull()?.toString()
    }

    fun parseAirDates(seasonJson: String): List<LocalDate?> {
        val a = JSONObject(seasonJson).optJSONArray("episodes") ?: return emptyList()
        return (0 until a.length()).map { date(a.optJSONObject(it)?.optString("airDate")) }
    }

    fun parseDownloads(media: JSONObject): List<SeerrDownload> = listOf("downloadStatus", "downloadStatus4k").flatMap { k ->
        val a = media.optJSONArray(k)
        (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.map { o ->
            SeerrDownload(o.optLong("size"), o.optLong("sizeLeft"), o.optString("timeLeft").takeIf { it.isNotBlank() && it != "null" },
                o.optJSONObject("episode")?.takeIf { it.has("seasonNumber") }?.optInt("seasonNumber"))
        }
    }
}
