package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.plural
import nl.haidonovan.haimedia.i18n.tr

import org.json.JSONArray
import org.json.JSONObject

/*
 * Aanvragen-tabblad als ontdekplek: rijen, genre-/studiotegels, titelpagina. Pure modellen en logica (JVM-tests in
 * SeerrExploreTest), geen Android. Netwerk zit in SeerrRepository. Getest tegen Jellyseerr 3.x.
 */

/** Een Jellyfin-titel met zijn TMDB-id: zaadje voor "Omdat je … keek", nieuwe seizoenen en collecties. */
data class TmdbRef(val title: String, val type: SeerrMediaType, val tmdbId: Int)

/** Wat de app uit de Jellyfin-geschiedenis haalt voor de persoonlijke rijen. */
data class ExploreSeeds(
    /** Laatst gekeken titels (film, of de serie van een aflevering), nieuwste eerst, zonder dubbelen. */
    val recent: List<TmdbRef> = emptyList(),
    /** Series die je kijkt (gezien, bezig, volgende aflevering). */
    val series: List<TmdbRef> = emptyList(),
    /** Films op de server (gezien + nieuw toegevoegd), om collecties te vinden. */
    val movies: List<TmdbRef> = emptyList(),
)

/** Eén pagina uit een discover-/aanbevelingslijst. */
data class SeerrPage(val results: List<SeerrResult>, val page: Int, val totalPages: Int) {
    val hasMore: Boolean get() = page < totalPages
}

data class SeerrGenre(val id: Int, val name: String, val backdrops: List<String> = emptyList())

/** Studio (films) of tv-zender (series) voor de tegels. Logo's: TMDB-pad, wit gemaakt met de duotone-filter. */
/**
 * Studio of zender. [accent]/[backdrop] = huiskleuren (ARGB) voor de eigen pagina ("je bent in hun kamer"); null = Diepte.
 */
data class SeerrCompany(val id: Int, val name: String, val logoPath: String?, val network: Boolean, val accent: Long? = null, val backdrop: Long? = null)

data class SeerrCast(val id: Int, val name: String, val character: String?, val profilePath: String?)

data class WatchProvider(val id: Int, val name: String, val logoPath: String?)

/** Waar te zien in één land (TMDB/JustWatch via Seerr). */
data class WatchProviders(
    val stream: List<WatchProvider> = emptyList(),
    val rent: List<WatchProvider> = emptyList(),
    val buy: List<WatchProvider> = emptyList(),
    val link: String? = null,
) {
    val isEmpty: Boolean get() = stream.isEmpty() && rent.isEmpty() && buy.isEmpty()
    /** Huur en koop samen (een aanbieder één keer). */
    val rentOrBuy: List<WatchProvider> get() = (rent + buy).distinctBy { it.id }
}

/** Rotten Tomatoes en IMDb (`/movie/{id}/ratingscombined`, `/tv/{id}/ratings`). */
data class SeerrRatings(
    val rtCritics: Int? = null,
    val rtAudience: Int? = null,
    /** "Certified Fresh", "Fresh", "Rotten". */
    val rtCriticsRating: String? = null,
    val imdb: Double? = null,
) {
    val isEmpty: Boolean get() = rtCritics == null && rtAudience == null && imdb == null
    val rotten: Boolean get() = rtCriticsRating.equals("Rotten", ignoreCase = true)
}

/** Een filmcollectie met wat de server ervan heeft. */
data class SeerrCollection(
    val id: Int,
    val name: String,
    val posterPath: String?,
    val backdropPath: String?,
    val parts: List<SeerrResult>,
    /** Delen die al uit zijn (datum bekend en niet in de toekomst), oplopend. */
    val released: List<SeerrResult>,
) {
    val have: Int get() = released.count { it.status == SeerrStatus.AVAILABLE }
    val total: Int get() = released.size
    /** "2 van 4": er is iets, maar niet alles. */
    val incomplete: Boolean get() = have in 1 until total
    val progressLabel: String get() = tr("$have van $total", "$have of $total")
}

/** Een serie met seizoenen die nog niet op de server staan en nog niet zijn aangevraagd. */
data class NewSeasons(val result: SeerrResult, val open: List<Int>, val lastAir: String?) {
    val label: String get() = if (open.size == 1) tr("NIEUW S${open[0]}", "NEW S${open[0]}")
        else plural(open.size, "seizoen", "seizoenen", "season", "seasons").let { "+$it" }.uppercase()
}

/** Sortering van een genre-, studio- of zenderlijst. */
enum class BrowseSort(private val nl: String, private val en: String) {
    POPULAR("Populair", "Popular"),
    POPULAR_NOW("Nu populair", "Popular now"),
    NEW("Nieuw", "New"),
    SOON("Binnenkort", "Coming soon"),
    TOP_RATED("Best beoordeeld", "Top rated");

    val label: String get() = tr(nl, en)

    /** Query-parameters voor `/discover/movies` of `/discover/tv` op [today]. */
    fun params(movie: Boolean, today: java.time.LocalDate): String {
        val date = if (movie) "primary_release_date" else "first_air_date"
        val gte = if (movie) "primaryReleaseDateGte" else "firstAirDateGte"
        val lte = if (movie) "primaryReleaseDateLte" else "firstAirDateLte"
        return when (this) {
            POPULAR -> "sortBy=popularity.desc"
            POPULAR_NOW -> "sortBy=popularity.desc&$gte=${today.minusYears(1)}&$lte=$today"
            NEW -> "sortBy=$date.desc&$lte=$today"
            SOON -> "sortBy=$date.asc&$gte=${today.plusDays(1)}"
            TOP_RATED -> "sortBy=vote_average.desc&voteCountGte=250"
        }
    }
}

/** Waar een grid ("alles →", tegel) zijn titels vandaan haalt. Gecodeerd als korte string voor de route. */
sealed interface BrowseSource {
    /** Seerr-pad voor pagina [page] in taal [lang]; null = geen pagina's (collectie: één antwoord). */
    fun path(page: Int, lang: String, today: java.time.LocalDate = java.time.LocalDate.now()): String
    val paged: Boolean get() = true
    fun encode(): String
    /** Filter op een pagina (bv. alleen series uit trending). */
    fun keep(r: SeerrResult): Boolean = true
    /** Kan deze lijst gesorteerd worden (genre/studio/zender)? */
    val sort: BrowseSort? get() = null
    fun withSort(s: BrowseSort): BrowseSource = this

    data class Discover(val kind: SeerrDiscover) : BrowseSource {
        // Let op: op /discover/movies en /discover/tv filtert Seerr `language` op de ORIGINELE taal → daar weglaten
        override fun path(page: Int, lang: String, today: java.time.LocalDate) =
            if (SeerrExplore.filtersByLanguage(kind.path)) "${kind.path}?page=$page" else "${kind.path}?page=$page&language=$lang"
        override fun encode() = "list:${kind.name}"
    }
    /** Trending, eventueel alleen films of alleen series (Seerr mengt ze; filteren gebeurt per pagina). */
    data class Trending(val type: SeerrMediaType?) : BrowseSource {
        override fun path(page: Int, lang: String, today: java.time.LocalDate) = "/api/v1/discover/trending?page=$page&language=$lang"
        override fun keep(r: SeerrResult) = type == null || r.type == type
        override fun encode() = "trending:${type?.api ?: "all"}"
    }
    data class Genre(val type: SeerrMediaType, val id: Int, override val sort: BrowseSort = BrowseSort.POPULAR) : BrowseSource {
        override fun path(page: Int, lang: String, today: java.time.LocalDate) =
            "/api/v1/discover/${if (type == SeerrMediaType.MOVIE) "movies" else "tv"}?page=$page&genre=$id&${sort.params(type == SeerrMediaType.MOVIE, today)}"
        override fun withSort(s: BrowseSort) = copy(sort = s)
        override fun encode() = "genre:${type.api}:$id:${sort.name}"
    }
    data class Studio(val id: Int, override val sort: BrowseSort = BrowseSort.POPULAR) : BrowseSource {
        override fun path(page: Int, lang: String, today: java.time.LocalDate) =
            "/api/v1/discover/movies?page=$page&studio=$id&${sort.params(true, today)}"
        override fun withSort(s: BrowseSort) = copy(sort = s)
        override fun encode() = "studio:$id:${sort.name}"
    }
    data class Network(val id: Int, override val sort: BrowseSort = BrowseSort.POPULAR) : BrowseSource {
        override fun path(page: Int, lang: String, today: java.time.LocalDate) =
            "/api/v1/discover/tv?page=$page&network=$id&${sort.params(false, today)}"
        override fun withSort(s: BrowseSort) = copy(sort = s)
        override fun encode() = "network:$id:${sort.name}"
    }
    data class Recommendations(val type: SeerrMediaType, val id: Int) : BrowseSource {
        override fun path(page: Int, lang: String, today: java.time.LocalDate) = "/api/v1/${type.api}/$id/recommendations?page=$page&language=$lang"
        override fun encode() = "rec:${type.api}:$id"
    }
    /**
     * "Omdat je … keek": titels met dezelfde kerngenres (EN) en minstens één gedeeld trefwoord (OF), populairste eerst.
     * Veel beter dan TMDB-aanbevelingen (die volgen wat kijkers samen beoordelen: bij Bob's Burgers willekeurige sitcoms).
     */
    data class Similar(val type: SeerrMediaType, val id: Int, val genres: List<Int>, val keywords: List<Int>) : BrowseSource {
        override fun path(page: Int, lang: String, today: java.time.LocalDate): String {
            val q = StringBuilder("/api/v1/discover/${if (type == SeerrMediaType.MOVIE) "movies" else "tv"}?page=$page&sortBy=popularity.desc")
            if (genres.isNotEmpty()) q.append("&genre=").append(genres.joinToString("%2C"))
            if (keywords.isNotEmpty()) q.append("&keywords=").append(keywords.joinToString("%7C"))
            return q.toString()
        }
        override fun keep(r: SeerrResult) = r.tmdbId != id
        override fun encode() = "sim:${type.api}:$id:${genres.joinToString(".")}:${keywords.joinToString(".")}"
    }
    data class Collection(val id: Int) : BrowseSource {
        override fun path(page: Int, lang: String, today: java.time.LocalDate) = "/api/v1/collection/$id?language=$lang"
        override val paged: Boolean get() = false
        override fun encode() = "collection:$id"
    }

    companion object {
        fun decode(s: String): BrowseSource? {
            val p = s.split(':')
            fun type(t: String) = when (t) { "movie" -> SeerrMediaType.MOVIE; "tv" -> SeerrMediaType.TV; else -> null }
            fun sort(i: Int) = p.getOrNull(i)?.let { n -> BrowseSort.entries.firstOrNull { it.name == n } } ?: BrowseSort.POPULAR
            fun ints(i: Int) = p.getOrNull(i).orEmpty().split('.').mapNotNull { it.toIntOrNull() }
            return runCatching {
                when (p[0]) {
                    "list" -> Discover(SeerrDiscover.valueOf(p[1]))
                    "trending" -> Trending(type(p[1]))
                    "genre" -> Genre(type(p[1])!!, p[2].toInt(), sort(3))
                    "studio" -> Studio(p[1].toInt(), sort(2))
                    "network" -> Network(p[1].toInt(), sort(2))
                    "rec" -> Recommendations(type(p[1])!!, p[2].toInt())
                    "sim" -> Similar(type(p[1])!!, p[2].toInt(), ints(3), ints(4))
                    "collection" -> Collection(p[1].toInt())
                    else -> null
                }
            }.getOrNull()
        }
    }
}

object SeerrExplore {
    /** Seerr gebruikt `language` op /discover/movies en /discover/tv als filter op de originele taal (niet als vertaling). */
    fun filtersByLanguage(path: String): Boolean = path.endsWith("/discover/movies") || path.endsWith("/discover/tv")

    /** Genres die een titel echt bepalen: een animatieserie hoort alleen bij animatie, een docu bij docu's. */
    private val DEFINING_GENRES = setOf(16, 99, 10762, 10763, 10764, 10767, 10766)

    /** Bron voor "Omdat je … keek" uit de details van [seed]: kerngenres (max 2, EN) + max 10 trefwoorden (OF). */
    fun similarSource(type: SeerrMediaType, tmdbId: Int, genreIds: List<Int>, keywordIds: List<Int>): BrowseSource.Similar {
        val defining = genreIds.filter { it in DEFINING_GENRES }
        val genres = (defining + genreIds.filterNot { it in DEFINING_GENRES }).distinct().take(2)
        return BrowseSource.Similar(type, tmdbId, genres, keywordIds.distinct().take(10))
    }

    private const val TMDB_IMG = "https://image.tmdb.org/t/p"

    /**
     * Vaste set studio's en zenders (TMDB-ids, gecontroleerd via /api/v1/studio en /network op 2026-11-25).
     * De logopaden komen van TMDB; ontbreekt er een, dan wordt het een teksttegel.
     */
    val studios = listOf(
        SeerrCompany(41077, "A24", "/1ZXsGaFPgrgS6ZZGS37AqD5uU12.png", false),
        SeerrCompany(10342, "Studio Ghibli", "/uFuxPEZRUcBTEiYIxjHJq62Vr77.png", false),
        SeerrCompany(3, "Pixar", "/1TjvGVDMYsj6JBxOAkUHpPEwLf7.png", false),
        SeerrCompany(420, "Marvel Studios", "/mIkZDuulwMPzESbzF9lg3rD8CcO.png", false),
        SeerrCompany(2, "Walt Disney Pictures", "/wdrCwmRnLFJhEoH8GSfymY85KHT.png", false),
        SeerrCompany(521, "DreamWorks Animation", "/3BPX5VGBov8SDqTV7wC1L1xShAS.png", false),
    )
    /** Netflix (TMDB-zender 213): heeft een eigen Top 10-weergave. */
    const val NETFLIX = 213

    fun company(source: BrowseSource?): SeerrCompany? = when (source) {
        is BrowseSource.Network -> networks.firstOrNull { it.id == source.id }
        is BrowseSource.Studio -> studios.firstOrNull { it.id == source.id }
        else -> null
    }

    val networks = listOf(
        SeerrCompany(213, "Netflix", "/wwemzKWzjKYJFfCeiB57q3r4Bcm.png", true, accent = 0xFFE50914, backdrop = 0xFF141414),
        SeerrCompany(49, "HBO", "/tuomPhY2UtuPTqqFnKMVHvSb724.png", true, accent = 0xFF8A5CF6, backdrop = 0xFF0D0820),
        SeerrCompany(2552, "Apple TV+", "/bngHRFi794mnMq34gfVcm9nDxN1.png", true, accent = 0xFFF5F5F7, backdrop = 0xFF000000),
        SeerrCompany(2739, "Disney+", "/1edZOYAfoyZyZ3rklNSiUpXX30Q.png", true, accent = 0xFF1F80E0, backdrop = 0xFF0A1446),
        SeerrCompany(1024, "Prime Video", "/w7HfLNm9CWwRmAMU58udl2L7We7.png", true, accent = 0xFF1A98FF, backdrop = 0xFF0F171E),
        SeerrCompany(1112, "Crunchyroll", "/qqyXcZlJQKlRmAD1TCKV7mGLQlt.png", true, accent = 0xFFF47521, backdrop = 0xFF1C0F06),
        SeerrCompany(4, "BBC One", "/uJjcCg3O4DMEjM0xtno9OWFciRP.png", true, accent = 0xFFFFFFFF, backdrop = 0xFF161616),
    )

    /** Logo wit op transparant (TMDB duotone-filter), zodat het op de donkere achtergrond leesbaar is. */
    fun whiteLogo(path: String?, size: String = "w300"): String? =
        path?.takeIf { it.isNotBlank() }?.let { "$TMDB_IMG/${size}_filter(duotone,ffffff,bababa)$it" }

    fun logo(path: String?, size: String = "w92"): String? = path?.takeIf { it.isNotBlank() }?.let { "$TMDB_IMG/$size$it" }

    fun profile(path: String?): String? = path?.takeIf { it.isNotBlank() }?.let { "$TMDB_IMG/w185$it" }

    fun youtubeUrl(key: String) = "https://www.youtube.com/watch?v=$key"
    fun youtubeThumb(key: String) = "https://img.youtube.com/vi/$key/hqdefault.jpg"

    // --- Logica -----------------------------------------------------------------------------

    /** Voor de rijen: wat al op de server staat (beschikbaar) en dubbelen weg; [exclude] = sleutels die al ergens staan. */
    fun hideAvailable(list: List<SeerrResult>, exclude: Set<String> = emptySet()): List<SeerrResult> =
        list.filter { it.status != SeerrStatus.AVAILABLE && it.key !in exclude }.distinctBy { it.key }

    /**
     * Zaadjes voor "Omdat je … keek": de eerste [n] verschillende titels uit de geschiedenis (films en series door elkaar,
     * zoals je ze keek). Een serie waarvan je drie afleveringen keek telt één keer.
     */
    fun pickSeeds(recent: List<TmdbRef>, n: Int = 2): List<TmdbRef> =
        recent.distinctBy { "${it.type.api}-${it.tmdbId}" }.take(n)

    /**
     * Seizoenen die "nieuw" zijn voor deze kijker: niet beschikbaar en niet aangevraagd (de bestaande statusregels,
     * zie [Seerr.parseSeasons]), met afleveringen, en al uitgezonden (datum leeg = onbekend = telt mee; toekomst = nee).
     * [today] als "jjjj-mm-dd".
     */
    fun openSeasons(seasons: List<SeerrSeason>, today: String): List<Int> =
        seasons.filter { it.requestable && it.episodes > 0 && (it.airDate.isNullOrBlank() || it.airDate <= today) }.map { it.number }

    /** Rij "Nieuwe seizoenen": alleen series met open seizoenen én minstens één seizoen dat er al is of onderweg is. Nieuwste eerst. */
    fun newSeasons(details: List<SeerrDetails>, today: String): List<NewSeasons> = details.mapNotNull { d ->
        if (d.result.type != SeerrMediaType.TV) return@mapNotNull null
        // Je kijkt de serie in Jellyfin, maar als Seerr van geen enkel seizoen weet, is het niet "nieuw" maar onbekend
        if (d.seasons.none { !it.requestable }) return@mapNotNull null
        val open = openSeasons(d.seasons, today)
        if (open.isEmpty()) null else NewSeasons(d.result, open, d.lastAirDate)
    }.sortedByDescending { it.lastAir.orEmpty() }

    /** Collecties waar de server iets maar niet alles van heeft, de meest complete eerst. */
    fun incompleteCollections(cols: List<SeerrCollection>): List<SeerrCollection> =
        cols.filter { it.incomplete }.distinctBy { it.id }.sortedWith(compareByDescending<SeerrCollection> { it.have.toDouble() / it.total }.thenBy { it.name })

    /** Trailer: eerst type Trailer op YouTube (de officiële/grootste), anders een Teaser. */
    fun trailerKey(videos: JSONArray?): String? {
        if (videos == null) return null
        val yt = (0 until videos.length()).mapNotNull { videos.optJSONObject(it) }
            .filter { it.optString("site").equals("YouTube", true) && it.optString("key").isNotBlank() }
        val pick = yt.firstOrNull { it.optString("type") == "Trailer" } ?: yt.firstOrNull { it.optString("type") == "Teaser" }
        return pick?.optString("key")
    }

    /** Aanbieders voor één land uit `watchProviders` (lijst per land). Volgorde van TMDB (displayPriority). */
    /** Land voor "Waar te zien": de regio van de telefoon, anders Nederland. */
    fun watchCountry(): String = java.util.Locale.getDefault().country.takeIf { it.length == 2 }?.uppercase() ?: "NL"

    /** Landnaam in de app-taal ("Nederland", "Germany"). */
    fun countryName(code: String = watchCountry()): String =
        java.util.Locale.Builder().setRegion(code).build().getDisplayCountry(nl.haidonovan.haimedia.i18n.I18n.locale).ifBlank { code }

    fun providers(arr: JSONArray?, country: String = "NL"): WatchProviders {
        val c = arr?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("iso_3166_1").equals(country, true) } }
            ?: return WatchProviders()
        fun list(name: String) = c.optJSONArray(name)?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                .sortedBy { it.optInt("displayPriority", 999) }
                .mapNotNull { p -> p.optString("name").takeIf { it.isNotBlank() }?.let { WatchProvider(p.optInt("id"), it, p.optString("logoPath").takeIf { l -> l.isNotBlank() }) } }
                .distinctBy { it.id }
        }.orEmpty()
        return WatchProviders(list("flatrate"), list("rent"), list("buy"), c.optString("link").takeIf { it.isNotBlank() })
    }

    // --- Parsen -----------------------------------------------------------------------------

    private fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name, "").takeIf { it.isNotBlank() }

    fun parsePage(json: String): SeerrPage {
        val o = JSONObject(json)
        return SeerrPage(Seerr.parseDiscover(json), o.optInt("page", 1), o.optInt("totalPages", 1))
    }

    /** `/api/v1/discover/genreslider/{movie|tv}` (met achtergronden) of `/api/v1/genres/{movie|tv}` (alleen namen). */
    fun parseGenres(json: String): List<SeerrGenre> {
        val a = JSONArray(json)
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { g ->
            val id = g.optInt("id", -1).takeIf { it > 0 } ?: return@mapNotNull null
            val name = g.str("name") ?: return@mapNotNull null
            val bd = g.optJSONArray("backdrops")?.let { b -> (0 until b.length()).mapNotNull { b.optString(it).takeIf { s -> s.isNotBlank() } } }.orEmpty()
            SeerrGenre(id, name, bd)
        }
    }

    /** Elke genretegel een eigen achtergrond: de eerste die nog niet door een eerdere tegel is gebruikt. */
    fun distinctBackdrops(genres: List<SeerrGenre>): List<SeerrGenre> {
        val used = HashSet<String>()
        return genres.map { g ->
            val pick = g.backdrops.firstOrNull { it !in used } ?: g.backdrops.firstOrNull()
            pick?.let { used += it }
            g.copy(backdrops = listOfNotNull(pick) + g.backdrops.filter { it != pick })
        }
    }

    fun parseCast(credits: JSONObject?, max: Int = 20): List<SeerrCast> {
        val a = credits?.optJSONArray("cast") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .sortedBy { it.optInt("order", 999) }
            .mapNotNull { c -> c.str("name")?.let { SeerrCast(c.optInt("id"), it, c.str("character"), c.str("profilePath")) } }
            .take(max)
    }

    /** `/movie/{id}/ratingscombined` ({rt, imdb}) of `/movie|tv/{id}/ratings` (alleen RT). */
    fun parseRatings(json: String): SeerrRatings {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return SeerrRatings()
        val rt = if (o.has("rt") || o.has("imdb")) o.optJSONObject("rt") else o
        val imdb = o.optJSONObject("imdb")
        fun JSONObject.score(n: String) = if (has(n) && !isNull(n)) optInt(n, -1).takeIf { it >= 0 } else null
        return SeerrRatings(
            rtCritics = rt?.score("criticsScore"), rtAudience = rt?.score("audienceScore"),
            rtCriticsRating = rt?.str("criticsRating"),
            imdb = imdb?.let { if (it.has("criticsScore") && !it.isNull("criticsScore")) it.optDouble("criticsScore").takeIf { s -> s > 0 } else null },
        )
    }

    /** `/api/v1/collection/{id}`; [today] als "jjjj-mm-dd". */
    fun parseCollection(json: String, today: String): SeerrCollection {
        val o = JSONObject(json)
        val parts = o.optJSONArray("parts")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { p ->
                if (!p.has("mediaType")) p.put("mediaType", "movie")
                val date = p.str("releaseDate")
                Seerr.parseResult(p)?.let { it to date }
            }
        }.orEmpty().sortedBy { it.second ?: "9999" }
        val released = parts.filter { (_, d) -> d != null && d <= today }.map { it.first }
        return SeerrCollection(o.optInt("id"), o.str("name") ?: "", o.str("posterPath"), o.str("backdropPath"), parts.map { it.first }, released)
    }

    /** Collectie-verwijzing uit `/movie/{id}`; null als de film in geen collectie zit. */
    fun collectionId(movieJson: String): Int? =
        runCatching { JSONObject(movieJson).optJSONObject("collection")?.optInt("id", -1)?.takeIf { it > 0 } }.getOrNull()
}
