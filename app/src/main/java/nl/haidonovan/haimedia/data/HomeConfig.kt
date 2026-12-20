package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.VideoRangeType
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/*
 * Startpagina: welke rijen de home toont en in welke volgorde (Ik → Startpagina).
 * Pure logica (geen Android): model, JSON, filter → GetItemsRequest, volgorde, suggesties en de
 * keuze tussen lokale en server-kopie. Opslag in data/HomeConfigStore.kt.
 */

/** Soort rij. Vaste rijen bestaan altijd precies één keer (aan/uit); eigen rijen zo vaak als je wilt. */
enum class ShelfKind(val key: String, val fixed: Boolean) {
    VOOR_JOU("voor_jou", true),
    VERDER("verder", true),
    VOLGENDE("volgende", true),
    NIEUW("nieuw", true),
    /** Eigen rij: naam + filter. */
    CUSTOM("eigen", false),
    /** "Meer zoals <laatst gekeken film>" (getSimilarItems). */
    MORE_LIKE("meer_zoals", false),
    /** "Met <acteur die je vaak ziet>". */
    WITH_ACTOR("met_acteur", false);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
    }
}

enum class ShelfType(val key: String, private val nl: String, private val en: String) {
    ALL("all", "Films en series", "Movies and shows"), MOVIES("movies", "Films", "Movies"), SERIES("series", "Series", "Shows");
    val label: String get() = tr(nl, en)
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: ALL }
}

enum class WatchedChoice(val key: String, private val nl: String, private val en: String) {
    ALL("all", "Alles", "All"), UNWATCHED("unwatched", "Onbekeken", "Unwatched"), WATCHED("watched", "Gezien", "Watched");
    val label: String get() = tr(nl, en)
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: ALL }
}

enum class ShelfSort(val key: String, private val nl: String, private val en: String, val sortBy: List<ItemSortBy>, val order: SortOrder) {
    ADDED("added", "Nieuwste", "Newest", listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME), SortOrder.DESCENDING),
    RATING("rating", "Hoogst gewaardeerd", "Highest rated", listOf(ItemSortBy.COMMUNITY_RATING, ItemSortBy.SORT_NAME), SortOrder.DESCENDING),
    NAME("name", "A–Z", "A–Z", listOf(ItemSortBy.SORT_NAME), SortOrder.ASCENDING),
    RANDOM("random", "Willekeurig", "Random", listOf(ItemSortBy.RANDOM), SortOrder.ASCENDING),
    RELEASE("release", "Releasedatum", "Release date", listOf(ItemSortBy.PREMIERE_DATE, ItemSortBy.PRODUCTION_YEAR, ItemSortBy.SORT_NAME), SortOrder.DESCENDING),
    /** Langst geleden gezien eerst (alleen gekeken titels). */
    LONG_AGO("long_ago", "Lang niet gezien", "Not seen in ages", listOf(ItemSortBy.DATE_PLAYED, ItemSortBy.SORT_NAME), SortOrder.ASCENDING);

    val label: String get() = tr(nl, en)
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: ADDED }
}

/**
 * Filter van een eigen rij. Leeg = alles. [decades] = beginjaren (1990 = 1990–1999).
 * [hdr] en [maxMinutes] kan Jellyfin niet filteren: die gaan op de app ([matches]); daarom haalt een rij
 * met die filters meer op en houdt hij het beste deel over.
 */
data class ShelfFilter(
    val libraryId: String? = null,
    val type: ShelfType = ShelfType.ALL,
    val genres: List<String> = emptyList(),
    val decades: List<Int> = emptyList(),
    val minRating: Double? = null,
    val watched: WatchedChoice = WatchedChoice.ALL,
    val uhd: Boolean = false,
    val hdr: Boolean = false,
    val maxMinutes: Int? = null,
    val sort: ShelfSort = ShelfSort.ADDED,
) {
    val parentId: UUID? get() = libraryId?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    val types: List<BaseItemKind>
        get() = when (type) {
            ShelfType.MOVIES -> listOf(BaseItemKind.MOVIE)
            ShelfType.SERIES -> listOf(BaseItemKind.SERIES)
            ShelfType.ALL -> listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
        }

    val years: List<Int> get() = decades.distinct().sorted().flatMap { d -> (d until d + 10) }

    /** Filters die de app zelf toepast (de server kent ze niet). */
    val needsClientFilter: Boolean get() = hdr || maxMinutes != null

    /** Gekeken-filter voor de server; "lang niet gezien" heeft alleen zin bij titels die je zag. */
    val playedFilter: ItemFilter?
        get() = when {
            watched == WatchedChoice.WATCHED -> ItemFilter.IS_PLAYED
            watched == WatchedChoice.UNWATCHED -> ItemFilter.IS_UNPLAYED
            sort == ShelfSort.LONG_AGO -> ItemFilter.IS_PLAYED
            else -> null
        }

    /** Wat de app zelf controleert (HDR, maximale lengte). */
    fun matches(item: BaseItemDto): Boolean {
        if (maxMinutes != null) {
            val min = (item.runTimeTicks ?: 0L) / TICKS_PER_MINUTE
            if (min <= 0 || min > maxMinutes) return false
        }
        if (hdr && !isHdr(item)) return false
        return true
    }

    /** Hoeveel er opgehaald wordt om er na het app-filter [want] over te houden. */
    fun fetchSize(want: Int): Int = if (needsClientFilter) (want * 6).coerceIn(want, 120) else want

    fun toRequest(userId: UUID?, start: Int, limit: Int, fields: List<ItemFields> = emptyList()): GetItemsRequest = GetItemsRequest(
        userId = userId,
        parentId = parentId,
        recursive = true,
        includeItemTypes = types,
        genres = genres.ifEmpty { null },
        years = years.ifEmpty { null },
        minCommunityRating = minRating,
        filters = playedFilter?.let { listOf(it) },
        is4k = if (uhd) true else null,
        sortBy = sort.sortBy,
        sortOrder = listOf(sort.order),
        startIndex = start,
        limit = limit,
        fields = (fields + if (hdr || uhd) listOf(ItemFields.MEDIA_STREAMS) else emptyList()).distinct().ifEmpty { null },
        enableTotalRecordCount = true,
    )

    companion object {
        const val TICKS_PER_MINUTE = 600_000_000L
        val DECADES = listOf(1950, 1960, 1970, 1980, 1990, 2000, 2010, 2020)
        val RATINGS = listOf(6.0, 7.0, 8.0)
        val LENGTHS = listOf(90, 120, 150)

        fun isHdr(item: BaseItemDto): Boolean {
            val v = item.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO } ?: return false
            val r = v.videoRangeType
            return r == VideoRangeType.HDR10 || r == VideoRangeType.HDR10_PLUS || r == VideoRangeType.HLG ||
                (r.name.startsWith("DOVI") && r != VideoRangeType.DOVI_INVALID)
        }
    }
}

/** Eén rij op de startpagina. [name] alleen bij eigen rijen (vaste en aanbevelingsrijen hebben een eigen titel). */
data class Shelf(
    val id: String,
    val kind: ShelfKind,
    val enabled: Boolean = true,
    val name: String = "",
    val filter: ShelfFilter = ShelfFilter(),
) {
    /** Titel in de lijst van Ik → Startpagina (voor de aanbevelingsrijen zonder de naam van de film/acteur). */
    val listTitle: String
        get() = when (kind) {
            ShelfKind.VOOR_JOU -> tr("Voor jou", "For you")
            ShelfKind.VERDER -> tr("Verder kijken", "Continue watching")
            ShelfKind.VOLGENDE -> tr("Volgende afleveringen", "Next up")
            ShelfKind.NIEUW -> ServerBrand.newLabel
            ShelfKind.MORE_LIKE -> tr("Meer zoals je laatste film", "More like your last film")
            ShelfKind.WITH_ACTOR -> tr("Met een acteur die je vaak ziet", "With an actor you often watch")
            ShelfKind.CUSTOM -> name.ifBlank { tr("Eigen rij", "Custom row") }
        }
}

/** De hele startpagina. [updated] = epoch-ms van de laatste wijziging (de nieuwste kopie wint). */
data class HomeConfig(val shelves: List<Shelf>, val updated: Long = 0L) {

    val visible: List<Shelf> get() = shelves.filter { it.enabled }

    fun shelf(id: String): Shelf? = shelves.firstOrNull { it.id == id }

    /** Vaste rijen precies één keer (ontbrekende achteraan erbij), geen dubbele ids, max. één per aanbevelingssoort. */
    fun normalized(): HomeConfig {
        val seen = HashSet<String>()
        val kinds = HashSet<ShelfKind>()
        val out = shelves.filter { s ->
            val singleton = s.kind != ShelfKind.CUSTOM
            seen.add(s.id) && (!singleton || kinds.add(s.kind)) && (!s.kind.fixed || s.id == s.kind.key)
        }.toMutableList()
        ShelfKind.entries.filter { it.fixed && it !in kinds }.forEach { out += Shelf(it.key, it) }
        return copy(shelves = out)
    }

    fun move(from: Int, to: Int): HomeConfig {
        if (from !in shelves.indices || to !in shelves.indices || from == to) return this
        val l = shelves.toMutableList()
        l.add(to, l.removeAt(from))
        return copy(shelves = l)
    }

    fun moveUp(id: String): HomeConfig = shelves.indexOfFirst { it.id == id }.let { move(it, it - 1) }
    fun moveDown(id: String): HomeConfig = shelves.indexOfFirst { it.id == id }.let { move(it, it + 1) }

    fun toggle(id: String, on: Boolean): HomeConfig = copy(shelves = shelves.map { if (it.id == id) it.copy(enabled = on) else it })

    /** Alleen eigen rijen en aanbevelingsrijen kunnen weg; vaste rijen zet je uit. */
    fun remove(id: String): HomeConfig = copy(shelves = shelves.filterNot { it.id == id && !it.kind.fixed })

    /** Bestaande rij (zelfde id) vervangen, anders achteraan toevoegen. */
    fun upsert(shelf: Shelf): HomeConfig =
        if (shelves.any { it.id == shelf.id }) copy(shelves = shelves.map { if (it.id == shelf.id) shelf else it })
        else copy(shelves = shelves + shelf).normalized()

    fun toJson(): String = JSONObject().apply {
        put("v", VERSION)
        put("updated", updated)
        put("shelves", JSONArray().apply { shelves.forEach { put(it.toJson()) } })
    }.toString()

    companion object {
        const val VERSION = 1

        val DEFAULT: HomeConfig
            get() = HomeConfig(listOf(ShelfKind.VOOR_JOU, ShelfKind.VERDER, ShelfKind.VOLGENDE, ShelfKind.NIEUW).map { Shelf(it.key, it) })

        /** Leest JSON; onbekende soorten/velden worden overgeslagen. null bij onleesbare JSON. */
        fun fromJson(json: String?): HomeConfig? {
            if (json.isNullOrBlank()) return null
            return runCatching {
                val o = JSONObject(json)
                val arr = o.optJSONArray("shelves") ?: JSONArray()
                val list = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::shelfFromJson) }
                HomeConfig(list, o.optLong("updated", 0L)).normalized()
            }.getOrNull()
        }

        private fun Shelf.toJson() = JSONObject().apply {
            put("id", id)
            put("kind", kind.key)
            put("on", enabled)
            if (kind == ShelfKind.CUSTOM) {
                put("name", name)
                put("filter", filter.toJson())
            }
        }

        private fun ShelfFilter.toJson() = JSONObject().apply {
            libraryId?.let { put("lib", it) }
            put("type", type.key)
            if (genres.isNotEmpty()) put("genres", JSONArray(genres))
            if (decades.isNotEmpty()) put("decades", JSONArray(decades))
            minRating?.let { put("minRating", it) }
            put("watched", watched.key)
            if (uhd) put("uhd", true)
            if (hdr) put("hdr", true)
            maxMinutes?.let { put("maxMin", it) }
            put("sort", sort.key)
        }

        private fun shelfFromJson(o: JSONObject): Shelf? {
            val kind = ShelfKind.of(o.optString("kind")) ?: return null
            val id = o.optString("id").ifBlank { if (kind == ShelfKind.CUSTOM) return null else kind.key }
            val f = o.optJSONObject("filter")
            return Shelf(
                id = id, kind = kind, enabled = o.optBoolean("on", true),
                name = if (kind == ShelfKind.CUSTOM) o.optString("name") else "",
                filter = if (kind == ShelfKind.CUSTOM && f != null) filterFromJson(f) else ShelfFilter(),
            )
        }

        private fun filterFromJson(o: JSONObject): ShelfFilter {
            fun strings(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } } }.orEmpty()
            fun ints(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { i -> a.optInt(i, -1).takeIf { it > 0 } } }.orEmpty()
            return ShelfFilter(
                libraryId = o.optString("lib").ifBlank { null },
                type = ShelfType.of(o.optString("type")),
                genres = strings("genres"),
                decades = ints("decades"),
                minRating = if (o.has("minRating")) o.optDouble("minRating").takeIf { !it.isNaN() } else null,
                watched = WatchedChoice.of(o.optString("watched")),
                uhd = o.optBoolean("uhd", false),
                hdr = o.optBoolean("hdr", false),
                maxMinutes = if (o.has("maxMin")) o.optInt("maxMin").takeIf { it > 0 } else null,
                sort = ShelfSort.of(o.optString("sort")),
            )
        }

        fun newId(): String = "eigen-" + UUID.randomUUID().toString().take(8)
    }
}

/** Welke kopie geldt: de lokale (cache) of die in het Jellyfin-account. */
object HomeConfigSync {
    /** [push] = de lokale kopie moet nog naar de server. */
    data class Decision(val config: HomeConfig, val push: Boolean)

    /**
     * [local] = cache op dit toestel, [localDirty] = lokaal gewijzigd en nog niet op de server gezet.
     * Een niet-gepushte lokale wijziging wint, tenzij de server-kopie nieuwer is (ander toestel later gewijzigd).
     */
    fun choose(local: HomeConfig?, localDirty: Boolean, server: HomeConfig?): Decision = when {
        local == null && server == null -> Decision(HomeConfig.DEFAULT, false)
        server == null -> Decision(local!!, localDirty)
        local == null -> Decision(server, false)
        localDirty && local.updated >= server.updated -> Decision(local, true)
        server.updated >= local.updated -> Decision(server, false)
        else -> Decision(local, true)
    }
}

/** Kant-en-klare rijen voor "Suggesties" (één tik om toe te voegen). */
object ShelfSuggestions {
    fun ready(): List<Shelf> = listOf(
        custom(tr("Onbekeken 4K", "Unwatched 4K"), ShelfFilter(type = ShelfType.MOVIES, uhd = true, watched = WatchedChoice.UNWATCHED, sort = ShelfSort.ADDED)),
        custom(tr("Korter dan 90 minuten", "Under 90 minutes"), ShelfFilter(type = ShelfType.MOVIES, maxMinutes = 90, watched = WatchedChoice.UNWATCHED, sort = ShelfSort.RANDOM)),
        custom(tr("Hoogst gewaardeerd", "Highest rated"), ShelfFilter(minRating = 7.5, sort = ShelfSort.RATING)),
        custom(tr("Jaren 90", "The 90s"), ShelfFilter(decades = listOf(1990), sort = ShelfSort.RANDOM)),
        custom(tr("Lang niet gekeken", "Not watched in ages"), ShelfFilter(watched = WatchedChoice.WATCHED, sort = ShelfSort.LONG_AGO)),
    )

    fun genre(name: String): Shelf = custom(name, ShelfFilter(genres = listOf(name), watched = WatchedChoice.UNWATCHED, sort = ShelfSort.RANDOM))

    val recommendations: List<Shelf>
        get() = listOf(Shelf(ShelfKind.MORE_LIKE.key, ShelfKind.MORE_LIKE), Shelf(ShelfKind.WITH_ACTOR.key, ShelfKind.WITH_ACTOR))

    /** Suggesties die er nog niet staan (zelfde filter of zelfde aanbevelingssoort). */
    fun notIn(config: HomeConfig, candidates: List<Shelf>): List<Shelf> = candidates.filter { c ->
        config.shelves.none { s -> if (c.kind == ShelfKind.CUSTOM) s.kind == ShelfKind.CUSTOM && s.filter == c.filter else s.kind == c.kind }
    }

    private fun custom(name: String, filter: ShelfFilter) = Shelf(HomeConfig.newId(), ShelfKind.CUSTOM, true, name, filter)
}
