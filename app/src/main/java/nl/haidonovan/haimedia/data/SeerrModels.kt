package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import org.json.JSONArray
import org.json.JSONObject

/*
 * Jellyseerr (Seerr) — pure modellen en helpers, zonder Android, zodat ze met JVM-tests te testen zijn.
 * API: https://github.com/fallenbagel/jellyseerr (overseerr-api.yml). Getest tegen Jellyseerr 3.5.2.
 */

/** Media-status in Seerr (`mediaInfo.status`, ook per seizoen). */
enum class SeerrStatus(val code: Int, private val nl: String?, private val en: String?) {
    UNKNOWN(1, null, null),
    PENDING(2, tr("Aangevraagd", "Requested"), "Requested"),
    PROCESSING(3, tr("Wordt verwerkt", "Processing"), "Processing"),
    PARTIAL(4, tr("Deels beschikbaar", "Partly available"), "Partly available"),
    AVAILABLE(5, tr("Beschikbaar", "Available"), "Available"),
    BLOCKED(6, "Geblokkeerd", "Blocked"),   // Jellyseerr "blacklisted": aanvragen kan niet
    DELETED(7, null, null);             // was er ooit, nu weg: gewoon opnieuw aan te vragen

    val label: String? get() = nl?.let { tr(it, en!!) }

    /** Kan (nog iets van) deze titel aangevraagd worden? */
    val requestable: Boolean get() = this == UNKNOWN || this == DELETED || this == PARTIAL

    companion object {
        fun of(code: Int?): SeerrStatus = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

enum class SeerrMediaType(val api: String) { MOVIE("movie"), TV("tv") }

/** Eén zoekresultaat (film of serie; personen laten we weg). */
data class SeerrResult(
    val tmdbId: Int,
    val type: SeerrMediaType,
    val title: String,
    val year: String?,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val rating: Double?,
    val status: SeerrStatus,
    /** Jellyfin-item-id (zonder streepjes) als Seerr weet dat de titel in Jellyfin staat (`mediaInfo.jellyfinMediaId`). */
    val jellyfinId: String? = null,
) {
    val key: String get() = "${type.api}-$tmdbId"

    /** Jellyfin-id als UUID, alleen bij beschikbare titels (dan kan de kaart naar de detailpagina). */
    val jellyfinUuid: java.util.UUID? get() = if (status != SeerrStatus.AVAILABLE) null else Seerr.parseJellyfinId(jellyfinId)
}

/** Rijen van "Ontdekken" in Zoek (lege zoekbalk). */
enum class SeerrDiscover(private val nl: String, private val en: String, val path: String) {
    TRENDING("Trending", "Trending", "/api/v1/discover/trending"),
    MOVIES("Populaire films", "Popular movies", "/api/v1/discover/movies"),
    TV("Populaire series", "Popular shows", "/api/v1/discover/tv"),
    UPCOMING("Binnenkort in de bioscoop", "Upcoming movies", "/api/v1/discover/movies/upcoming"),
    UPCOMING_TV("Nieuwe series op komst", "Upcoming shows", "/api/v1/discover/tv/upcoming");

    val title: String get() = tr(nl, en)

    /** Mono-kicker boven de rij. */
    val kicker: String get() = when (this) {
        TRENDING -> tr("DEZE WEEK", "THIS WEEK")
        MOVIES, TV -> tr("POPULAIR", "POPULAR")
        UPCOMING, UPCOMING_TV -> tr("BINNENKORT", "COMING SOON")
    }
}

/** Seizoen van een serie, met wat er al is of al is aangevraagd. */
data class SeerrSeason(val number: Int, val name: String?, val episodes: Int, val status: SeerrStatus, val airDate: String? = null) {
    val requestable: Boolean get() = status == SeerrStatus.UNKNOWN || status == SeerrStatus.DELETED
}

/** Details voor het aanvraagblad (GET /movie/{id} of /tv/{id}). */
data class SeerrDetails(
    val result: SeerrResult,
    /** Alleen bij series: seizoenen zonder specials (0), oplopend. */
    val seasons: List<SeerrSeason> = emptyList(),
    val runtimeMin: Int? = null,
    val genres: List<String> = emptyList(),
    /** TMDB-genre-id's en trefwoord-id's (voor "Omdat je … keek"). */
    val genreIds: List<Int> = emptyList(),
    val keywordIds: List<Int> = emptyList(),
    // Titelpagina (Aanvragen → titel); leeg/null als Seerr het niet geeft
    val tagline: String? = null,
    /** Film: releaseDate; serie: firstAirDate ("jjjj-mm-dd"). */
    val date: String? = null,
    /** Serie: laatste uitzenddatum (voor "Nieuwe seizoenen", nieuwste eerst). */
    val lastAirDate: String? = null,
    val cast: List<SeerrCast> = emptyList(),
    /** YouTube-sleutel van de trailer ([SeerrExplore.trailerKey]). */
    val trailerKey: String? = null,
    /** Waar te zien in het land van de telefoon (zie [SeerrExplore.watchCountry]). */
    val providersNl: WatchProviders = WatchProviders(),
    /** Film: id van de collectie waar hij in zit. */
    val collectionId: Int? = null,
    val collectionName: String? = null,
    /** Serie: zenders (naam). */
    val networks: List<String> = emptyList(),
    /** Serie: status per seizoen zoals Jellyseerr hem kent, zonder de lopende aanvragen erbij ([seasons] mengt die wel). */
    val mediaSeasons: Map<Int, SeerrStatus> = emptyMap(),
    /** Film: vanaf wanneer thuis te zien ([RequestStatus.homeDate]). */
    val homeDate: String? = null,
)

data class SeerrUser(val id: Int, val displayName: String, val permissions: Long, val requestCount: Int)

/** Eigen aanvraag (GET /request). Titel/poster komen apart (via [SeerrDetails]). */
data class SeerrRequest(
    val id: Int,
    val type: SeerrMediaType,
    val tmdbId: Int,
    /** MediaRequestStatus: 1 wacht op goedkeuring, 2 goedgekeurd, 3 afgewezen, 4 mislukt, 5 klaar. */
    val requestStatus: Int,
    val mediaStatus: SeerrStatus,
    val seasons: List<Int>,
    val createdAt: String?,
    /** Jellyseerr's own media record id (needed to report an issue); 0 = unknown. */
    val mediaId: Int = 0,
    /** Jellyfin item id once it's in the library (media.jellyfinMediaId), else null. */
    val jellyfinId: String? = null,
    val updatedAt: String? = null,
    val downloads: List<SeerrDownload> = emptyList(),
) {
    /** A problem can be reported for what is (partly) available. */
    val canReportIssue: Boolean get() = mediaId > 0 && (mediaStatus == SeerrStatus.AVAILABLE || mediaStatus == SeerrStatus.PARTIAL)
}

/** Jellyseerr issue types (POST /issue). */
enum class SeerrIssueType(val code: Int, private val nl: String, private val en: String) {
    VIDEO(1, "Beeld", "Video"), AUDIO(2, "Geluid", "Audio"), SUBTITLES(3, "Ondertitels", "Subtitles"), OTHER(4, "Iets anders", "Other");
    val label: String get() = tr(nl, en)
}

/** Keuze bij een serie: alle seizoenen, of een lijst. */
sealed interface SeasonChoice {
    data object All : SeasonChoice
    data class Some(val seasons: List<Int>) : SeasonChoice
}

/** Er is (nog) geen Jellyseerr-adres ingesteld. */
class SeerrNotConfiguredException : Exception(tr("Geen Jellyseerr-adres ingesteld", "No Jellyseerr address set"))

class SeerrAuthException : Exception(tr("Koppeling met Jellyseerr verlopen", "Jellyseerr link expired"))
class SeerrHttpException(val status: Int, val serverMessage: String?) : Exception(serverMessage ?: "HTTP $status")

object Seerr {
    private const val TMDB_IMG = "https://image.tmdb.org/t/p"

    fun poster(path: String?, size: String = "w342"): String? = path?.takeIf { it.isNotBlank() }?.let { "$TMDB_IMG/$size$it" }
    fun backdrop(path: String?, size: String = "w780"): String? = poster(path, size)

    /**
     * Strikte URL-codering voor `?query=`: Seerr weigert (400) alles behalve RFC 3986 "unreserved" ongecodeerd,
     * en ook `+` voor een spatie. Dus: alleen A–Z a–z 0–9 - . _ ~ blijven staan, de rest wordt %XX (UTF-8).
     */
    fun encodeQuery(q: String): String {
        val sb = StringBuilder()
        for (b in q.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '.' || ch == '_' || ch == '~') sb.append(ch)
            else sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xF])
        }
        return sb.toString()
    }

    /** Adres opschonen: spaties en / aan het eind weg, https:// als er geen schema staat. Leeg = null (geen Seerr). */
    fun normalizeUrl(input: String?): String? {
        val t = input.orEmpty().trim().trimEnd('/')
        if (t.isEmpty()) return null
        return if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
    }

    /**
     * Gangbare plekken voor Jellyseerr naast een Jellyfin-server, om automatisch te zoeken: bij
     * `stream.voorbeeld.nl` → `requests.voorbeeld.nl`, `jellyseerr.…`, `seerr.…`, `overseerr.…`; bij een IP of
     * een naam zonder domein → zelfde host op poort 5055. Een kandidaat telt alleen als Seerr zelf bevestigt dat
     * hij bij deze Jellyfin hoort ([belongsTo]), dus raden is veilig.
     */
    fun guessUrls(jellyfinUrl: String): List<String> {
        val h = host(jellyfinUrl) ?: return emptyList()
        val out = mutableListOf<String>()
        val isIp = h.all { it.isDigit() || it == '.' } || h.contains(':')
        val labels = h.split('.')
        if (!isIp && labels.size >= 2) {
            val base = if (labels.size >= 3) labels.drop(1).joinToString(".") else h
            for (sub in listOf("requests", "jellyseerr", "seerr", "overseerr", "request")) {
                val cand = "https://$sub.$base"
                if (host(cand) != h) out += cand
            }
        }
        val scheme = if (jellyfinUrl.trim().startsWith("https://")) "https" else "http"
        out += "$scheme://$h:5055"
        if (scheme == "https") out += "http://$h:5055"
        return out.distinct()
    }

    /** Is dit antwoord van `/api/v1/settings/public` van een Jellyseerr/Overseerr? */
    fun isSeerr(publicSettings: JSONObject): Boolean =
        publicSettings.has("initialized") && publicSettings.has("mediaServerType") && publicSettings.has("applicationTitle")

    /** Hoort deze Seerr bij de Jellyfin-server waar je op bent ingelogd (zelfde host in `jellyfinExternalHost`)? */
    fun belongsTo(publicSettings: JSONObject, jellyfinServerUrl: String): Boolean {
        if (!isSeerr(publicSettings) || publicSettings.optInt("mediaServerType", -1) != 2) return false
        val seerrJf = host(publicSettings.optString("jellyfinExternalHost", ""))
        return seerrJf != null && seerrJf == host(jellyfinServerUrl)
    }

    /** Hostnaam (kleine letters, zonder schema/poort/pad), voor "is dit dezelfde Jellyfin?". */
    fun host(url: String?): String? {
        val u = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val noScheme = u.substringAfter("://", u)
        return noScheme.substringBefore('/').substringBefore('?').substringBefore(':').lowercase().ifEmpty { null }
    }

    /**
     * Mag de app het Jellyfin-wachtwoord stil naar Seerr sturen? Alleen als Seerr zegt dat hij met Jellyfin-accounts
     * inlogt én zijn Jellyfin-adres dezelfde host heeft als de server waar net op is ingelogd.
     */
    fun mayLinkSilently(publicSettings: JSONObject, jellyfinServerUrl: String): Boolean {
        if (publicSettings.optInt("mediaServerType", -1) != 2) return false
        if (!publicSettings.optBoolean("mediaServerLogin", false)) return false
        val seerrJf = host(publicSettings.optString("jellyfinExternalHost", ""))
        return seerrJf != null && seerrJf == host(jellyfinServerUrl)
    }

    /** JSON voor POST /api/v1/request. */
    fun requestPayload(type: SeerrMediaType, tmdbId: Int, seasons: SeasonChoice = SeasonChoice.All): String {
        val o = JSONObject().put("mediaType", type.api).put("mediaId", tmdbId)
        if (type == SeerrMediaType.TV) when (seasons) {
            SeasonChoice.All -> o.put("seasons", "all")
            is SeasonChoice.Some -> o.put("seasons", JSONArray(seasons.seasons.distinct().sorted()))
        }
        return o.toString()
    }

    /**
     * Seizoenkeuze in het aanvraagblad → wat er verstuurd wordt; null = niets aan te vragen.
     * "Alle seizoenen" stuurt `"all"` (Seerr vraagt dan alles aan wat nog niet is aangevraagd of beschikbaar).
     * Gekozen seizoenen die niet (meer) aan te vragen zijn vallen weg.
     */
    fun seasonChoice(all: Boolean, selected: Set<Int>, seasons: List<SeerrSeason>): SeasonChoice? {
        val open = seasons.filter { it.requestable }.map { it.number }.toSet()
        if (open.isEmpty()) return null
        if (all) return SeasonChoice.All
        val pick = selected.filter { it in open }.sorted()
        return if (pick.isEmpty()) null else SeasonChoice.Some(pick)
    }

    // --- Rechten (Jellyseerr Permission-bits) -------------------------------------------------
    private const val ADMIN = 2L
    private const val REQUEST = 32L
    private const val REQUEST_MOVIE = 262_144L
    private const val REQUEST_TV = 524_288L

    fun canRequest(permissions: Long, type: SeerrMediaType): Boolean {
        if (permissions and ADMIN != 0L || permissions and REQUEST != 0L) return true
        return permissions and (if (type == SeerrMediaType.MOVIE) REQUEST_MOVIE else REQUEST_TV) != 0L
    }

    // --- Parsen ---------------------------------------------------------------------------

    /** POST /issue body; [season] 0 = all seasons (or a movie). */
    fun issuePayload(mediaId: Int, type: SeerrIssueType, message: String, season: Int): String =
        JSONObject().put("issueType", type.code).put("message", message.trim()).put("mediaId", mediaId)
            .put("problemSeason", season).put("problemEpisode", 0).toString()

    /** Jellyseerr's own media record id (mediaInfo.id) in a /movie or /tv answer; null = Jellyseerr doesn't track it. */
    fun mediaRecordId(body: String): Int? = runCatching {
        JSONObject(body).optJSONObject("mediaInfo")?.optInt("id", 0)?.takeIf { it > 0 }
    }.getOrNull()

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name, "").takeIf { it.isNotBlank() }

    /** Eén zoekresultaat; null voor personen of onbekende soorten. */
    fun parseResult(o: JSONObject): SeerrResult? {
        val type = when (o.optString("mediaType")) {
            "movie" -> SeerrMediaType.MOVIE
            "tv" -> SeerrMediaType.TV
            else -> return null
        }
        val id = o.optInt("id", -1).takeIf { it > 0 } ?: return null
        val title = (if (type == SeerrMediaType.MOVIE) o.str("title") ?: o.str("originalTitle") else o.str("name") ?: o.str("originalName"))
            ?: return null
        val date = if (type == SeerrMediaType.MOVIE) o.str("releaseDate") else o.str("firstAirDate")
        val info = o.optJSONObject("mediaInfo")
        return SeerrResult(
            tmdbId = id, type = type, title = title,
            year = date?.take(4)?.takeIf { it.length == 4 },
            overview = o.str("overview"),
            posterPath = o.str("posterPath"), backdropPath = o.str("backdropPath"),
            rating = o.optDouble("voteAverage", 0.0).takeIf { it > 0.0 },
            status = SeerrStatus.of(info?.optInt("status")),
            jellyfinId = info?.str("jellyfinMediaId"),
        )
    }

    /** "0763b3ac79b5f636d03a5eee807aa37f" (of met streepjes) → UUID; null als het geen geldige id is. */
    fun parseJellyfinId(id: String?): java.util.UUID? {
        val hex = id?.trim()?.replace("-", "")?.lowercase() ?: return null
        if (hex.length != 32 || hex.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
        return runCatching {
            java.util.UUID.fromString("${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}")
        }.getOrNull()
    }

    /** Discover-antwoord: zelfde vorm als zoeken; personen weg, geen dubbelen. */
    fun parseDiscover(json: String): List<SeerrResult> = parseSearch(json).distinctBy { it.key }

    fun parseSearch(json: String): List<SeerrResult> {
        val arr = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseResult) }
    }

    /**
     * Wat in "Aanvragen" komt: films en series die nog niet helemaal beschikbaar zijn.
     * Beschikbare titels (status 5) laten we weg: die staan al bij de Jellyfin-resultaten erboven (met afspeelknop),
     * dubbel tonen voegt niets toe en er valt niets aan te vragen. Aangevraagd/verwerken/deels beschikbaar blijven
     * staan met een badge, zodat je ziet dat het al onderweg is (en bij deels beschikbaar ontbrekende seizoenen kunt vragen).
     */
    fun forRequestList(results: List<SeerrResult>): List<SeerrResult> =
        results.filter { it.status != SeerrStatus.AVAILABLE }.distinctBy { it.key }

    fun parseDetails(json: String, type: SeerrMediaType): SeerrDetails {
        val o = JSONObject(json)
        o.put("mediaType", type.api)
        val result = parseResult(o) ?: error(tr("Onbekende titel", "Unknown title"))
        val genres = o.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.str("name") } }.orEmpty()
        val base = SeerrDetails(
            result, genres = genres, tagline = o.str("tagline"),
            genreIds = o.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("id")?.takeIf { id -> id > 0 } } }.orEmpty(),
            keywordIds = o.optJSONArray("keywords")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("id")?.takeIf { id -> id > 0 } } }.orEmpty(),
            cast = SeerrExplore.parseCast(o.optJSONObject("credits")),
            trailerKey = SeerrExplore.trailerKey(o.optJSONArray("relatedVideos")),
            providersNl = SeerrExplore.providers(o.optJSONArray("watchProviders"), SeerrExplore.watchCountry()),
        )
        if (type == SeerrMediaType.MOVIE) {
            val col = o.optJSONObject("collection")
            return base.copy(runtimeMin = o.optInt("runtime", 0).takeIf { it > 0 }, date = o.str("releaseDate"), homeDate = RequestStatus.homeDate(o),
                collectionId = col?.optInt("id", -1)?.takeIf { it > 0 }, collectionName = col?.str("name"))
        }
        val ms = o.optJSONObject("mediaInfo")?.optJSONArray("seasons")
        return base.copy(mediaSeasons = (0 until (ms?.length() ?: 0)).mapNotNull { ms!!.optJSONObject(it) }.associate { it.optInt("seasonNumber") to SeerrStatus.of(it.optInt("status")) },
            seasons = parseSeasons(o), date = o.str("firstAirDate"), lastAirDate = o.str("lastAirDate"),
            runtimeMin = o.optJSONArray("episodeRunTime")?.optInt(0, 0)?.takeIf { it > 0 },
            networks = o.optJSONArray("networks")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.str("name") } }.orEmpty())
    }

    /**
     * Seizoenen met hun status: de hoogste van wat Seerr over de media weet (`mediaInfo.seasons`) en van lopende
     * aanvragen (`mediaInfo.requests[].seasons`; afgewezen/mislukt telt niet).
     */
    fun parseSeasons(tv: JSONObject): List<SeerrSeason> {
        val info = tv.optJSONObject("mediaInfo")
        val known = HashMap<Int, SeerrStatus>()
        info?.optJSONArray("seasons")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { s -> known[s.optInt("seasonNumber")] = SeerrStatus.of(s.optInt("status")) }
        }
        info?.optJSONArray("requests")?.let { reqs ->
            for (i in 0 until reqs.length()) {
                val r = reqs.optJSONObject(i) ?: continue
                if (r.optInt("status") == 3 || r.optInt("status") == 4) continue
                val ss = r.optJSONArray("seasons") ?: continue
                for (j in 0 until ss.length()) {
                    val n = ss.optJSONObject(j)?.optInt("seasonNumber") ?: continue
                    val cur = known[n] ?: SeerrStatus.UNKNOWN
                    if (cur == SeerrStatus.UNKNOWN || cur == SeerrStatus.DELETED) known[n] = SeerrStatus.PENDING
                }
            }
        }
        val arr = tv.optJSONArray("seasons") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { s -> s.optInt("seasonNumber") to s }
            .filter { (n, _) -> n > 0 }
            .sortedBy { it.first }
            .map { (n, s) -> SeerrSeason(n, s.str("name"), s.optInt("episodeCount", 0), known[n] ?: SeerrStatus.UNKNOWN, s.str("airDate")) }
    }

    fun parseUser(json: String): SeerrUser {
        val o = JSONObject(json)
        return SeerrUser(
            id = o.optInt("id"),
            displayName = o.str("displayName") ?: o.str("jellyfinUsername") ?: o.str("username") ?: "",
            permissions = o.optLong("permissions", 0L),
            requestCount = o.optInt("requestCount", 0),
        )
    }

    fun parseRequests(json: String): List<SeerrRequest> {
        val arr = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { r ->
            val media = r.optJSONObject("media") ?: return@mapNotNull null
            val type = if ((r.str("type") ?: media.str("mediaType")) == "tv") SeerrMediaType.TV else SeerrMediaType.MOVIE
            val tmdb = media.optInt("tmdbId", -1).takeIf { it > 0 } ?: return@mapNotNull null
            val seasons = r.optJSONArray("seasons")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optInt("seasonNumber") } }.orEmpty()
            SeerrRequest(r.optInt("id"), type, tmdb, r.optInt("status"), SeerrStatus.of(media.optInt("status")), seasons.sorted(), r.str("createdAt"), media.optInt("id", 0),
                media.str("jellyfinMediaId")?.takeIf { it.isNotBlank() }, r.str("updatedAt"), RequestStatus.parseDownloads(media))
        }
    }

    /** Status na een geslaagde aanvraag (antwoord van POST /request): goedgekeurd = wordt verwerkt, anders aangevraagd. */
    fun statusAfterRequest(responseJson: String?): SeerrStatus {
        val o = runCatching { JSONObject(responseJson ?: "") }.getOrNull() ?: return SeerrStatus.PENDING
        val media = SeerrStatus.of(o.optJSONObject("media")?.optInt("status"))
        if (media.code > SeerrStatus.PENDING.code && media != SeerrStatus.DELETED && media != SeerrStatus.BLOCKED) return media
        return if (o.optInt("status") == 2) SeerrStatus.PROCESSING else SeerrStatus.PENDING
    }

    /** Leesbare foutmelding voor een mislukte aanvraag. */
    fun requestErrorText(status: Int, serverMessage: String?): String {
        val m = serverMessage.orEmpty().lowercase()
        return when {
            status == 401 -> tr("Koppeling met Jellyseerr verlopen. Koppel opnieuw.", "Jellyseerr link expired. Link again.")
            m.contains("quota") -> tr("Je aanvraaglimiet is bereikt. Probeer het later opnieuw.", "You've reached your request limit. Try again later.")
            m.contains("blacklist") || m.contains("blocklist") -> tr("Deze titel staat op de blokkeerlijst van Jellyseerr.", "This title is on Jellyseerr's blocklist.")
            status == 409 || m.contains("already") || m.contains("exists") -> tr("Deze titel is al aangevraagd.", "This title has already been requested.")
            status == 202 || m.contains("no seasons") -> tr("Er zijn geen seizoenen meer om aan te vragen.", "There are no seasons left to request.")
            status == 403 -> tr("Je account mag dit niet aanvragen in Jellyseerr.", "Your account isn't allowed to request this in Jellyseerr.")
            status >= 500 -> tr("Jellyseerr gaf een fout ($status). Probeer het later opnieuw.", "Jellyseerr returned an error ($status). Try again later.")
            else -> serverMessage?.takeIf { it.isNotBlank() } ?: tr("Aanvragen mislukt (HTTP $status)", "Request failed (HTTP $status)")
        }
    }

    /** `message` uit een Seerr-foutantwoord, als dat er is. */
    fun errorMessage(body: String?): String? =
        runCatching { JSONObject(body ?: "").optString("message", "").takeIf { it.isNotBlank() } }.getOrNull()
}
