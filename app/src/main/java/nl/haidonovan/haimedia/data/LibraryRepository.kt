package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import nl.haidonovan.haimedia.i18n.dec

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.displayPreferenceApi
import org.jellyfin.sdk.api.client.extensions.genreApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.movieApi
import org.jellyfin.sdk.api.client.extensions.personApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.api.client.extensions.userViewApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.RecommendationType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.request.GetEpisodesRequest
import org.jellyfin.sdk.model.api.request.GetGenresRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetLatestMediaRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetPersonsRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest
import org.jellyfin.sdk.model.api.request.GetSeasonsRequest
import org.jellyfin.sdk.model.api.request.GetSimilarItemsRequest
import java.util.UUID

/** Servernaam + versie, voor de lade en Instellingen. */
data class ServerInfo(val name: String, val version: String)

/** Eén pagina uit een bibliotheek. */
data class ItemsPage(val items: List<BaseItemDto>, val total: Int)

/** Resultaten gegroepeerd per soort (Zoeken, Favorieten). */
data class GroupedItems(
    val movies: List<BaseItemDto> = emptyList(),
    val series: List<BaseItemDto> = emptyList(),
    val episodes: List<BaseItemDto> = emptyList(),
    val people: List<BaseItemDto> = emptyList(),
    val other: List<BaseItemDto> = emptyList(),
) {
    val isEmpty get() = movies.isEmpty() && series.isEmpty() && episodes.isEmpty() && people.isEmpty() && other.isEmpty()
}

enum class SortOption(private val nl: String, private val en: String, val sortBy: List<ItemSortBy>, val defaultDescending: Boolean) {
    NAME("Naam", "Name", listOf(ItemSortBy.SORT_NAME), false),
    DATE_ADDED("Datum toegevoegd", "Date added", listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME), true),
    RELEASE("Releasedatum", "Release date", listOf(ItemSortBy.PREMIERE_DATE, ItemSortBy.PRODUCTION_YEAR, ItemSortBy.SORT_NAME), true),
    RATING("Beoordeling", "Rating", listOf(ItemSortBy.COMMUNITY_RATING, ItemSortBy.SORT_NAME), true),
    RUNTIME("Speelduur", "Runtime", listOf(ItemSortBy.RUNTIME, ItemSortBy.SORT_NAME), false),
    DATE_PLAYED("Laatst gekeken", "Last watched", listOf(ItemSortBy.DATE_PLAYED, ItemSortBy.SORT_NAME), true),
    RANDOM("Willekeurig", "Random", listOf(ItemSortBy.RANDOM), false);

    val label: String get() = tr(nl, en)
}

/** Afbakening van de home-filter: één bibliotheek ([parentId]) en/of soorten ([types]); leeg = alles. */
data class HomeScope(val parentId: UUID? = null, val types: List<BaseItemKind>? = null)

/** Alles wat een bibliotheek-grid bepaalt. [parentId] null = over alle bibliotheken heen (home "alles →"). */
data class LibraryQuery(
    val parentId: UUID?,
    val types: List<BaseItemKind>?,
    val recursive: Boolean,
    val sort: SortOption = SortOption.NAME,
    val descending: Boolean = false,
    val played: Boolean? = null,
    val favorite: Boolean = false,
    val genres: List<String> = emptyList(),
)

/** Welke items een bibliotheek toont, op basis van collectionType. */
fun defaultTypes(collectionType: CollectionType?, episodes: Boolean = false): Pair<List<BaseItemKind>?, Boolean> = when (collectionType) {
    CollectionType.MOVIES -> listOf(BaseItemKind.MOVIE) to true
    CollectionType.TVSHOWS -> listOf(if (episodes) BaseItemKind.EPISODE else BaseItemKind.SERIES) to true
    CollectionType.BOXSETS -> listOf(BaseItemKind.BOX_SET) to true
    CollectionType.MUSIC -> listOf(BaseItemKind.MUSIC_ALBUM) to true
    CollectionType.MUSICVIDEOS -> listOf(BaseItemKind.MUSIC_VIDEO) to true
    else -> null to false // mappen/thuisvideo's/afspeellijsten: gewoon de inhoud van de map
}

/** Browse-functies (home, bibliotheek, detail, zoeken, favorieten) bovenop [JellyfinRepository.api]. */
class LibraryRepository(private val jf: JellyfinRepository, private val store: SessionStore) {

    private suspend fun api(): ApiClient = jf.api() ?: error(tr("Niet ingelogd", "Not signed in"))
    private suspend fun userId(): UUID? = store.current()?.userId?.let { runCatching { UUID.fromString(it) }.getOrNull() }

    private val cardFields = listOf(
        ItemFields.PRIMARY_IMAGE_ASPECT_RATIO, ItemFields.OVERVIEW, ItemFields.GENRES, ItemFields.CHILD_COUNT,
    )

    @Volatile private var serverInfoCache: ServerInfo? = null
    @Volatile private var viewsCache: List<BaseItemDto>? = null

    suspend fun serverInfo(): ServerInfo = serverInfoCache ?: withContext(Dispatchers.IO) {
        val i = api().systemApi.getPublicSystemInfo().content
        ServerInfo(i.serverName ?: "Jellyfin", i.version.orEmpty()).also { serverInfoCache = it }
    }

    suspend fun currentUser(): UserDto = withContext(Dispatchers.IO) { api().userApi.getCurrentUser().content }

    /** Bibliotheken van de gebruiker (gecachet; [refresh] haalt opnieuw op). */
    suspend fun views(refresh: Boolean = false): List<BaseItemDto> {
        if (!refresh) viewsCache?.let { return it }
        return withContext(Dispatchers.IO) {
            api().userViewApi.getUserViews(userId = userId()).content.items.also { viewsCache = it }
        }
    }

    fun clearCache() { serverInfoCache = null; viewsCache = null }

    // --- Home ("Getij") ------------------------------------------------------------------

    suspend fun resume(scope: HomeScope = HomeScope()): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getResumeItems(
            GetResumeItemsRequest(
                userId = userId(), limit = 24, mediaTypes = listOf(MediaType.VIDEO), fields = cardFields,
                parentId = scope.parentId,
                // Series-filter: hervatten gaat over afleveringen
                includeItemTypes = scope.types?.map { if (it == BaseItemKind.SERIES) BaseItemKind.EPISODE else it },
            )
        ).content.items
    }

    /**
     * "Volgende afleveringen" (Jellyfin Next Up): per serie die je keek de eerstvolgende ongeziene aflevering
     * na de verste die je zag. Half bekeken afleveringen niet (die staan in Verder kijken); alleen series
     * die je het afgelopen jaar keek (zoals Jellyfin web, standaard 365 dagen); geen herkijk-modus.
     */
    suspend fun nextUp(seriesId: UUID? = null, limit: Int = 24, parentId: UUID? = null): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().showApi.getNextUp(
            GetNextUpRequest(
                userId = userId(), seriesId = seriesId, parentId = parentId, limit = limit, fields = cardFields,
                // Home-rij: half gekeken staat al in Verder kijken. Eén serie: wél, anders geen Play-knop bij een begonnen aflevering.
                enableResumable = seriesId != null, enableRewatching = false,
                nextUpDateCutoff = if (seriesId == null) java.time.LocalDateTime.now().minusDays(365) else null,
            )
        ).content.items
    }

    /** Volgende afleveringen binnen een afbakening; bij alleen films is er niets. */
    suspend fun nextUp(scope: HomeScope, limit: Int = 12): List<BaseItemDto> =
        if (scope.types == listOf(BaseItemKind.MOVIE)) emptyList() else nextUp(limit = limit, parentId = scope.parentId)

    private fun latestTypes(scope: HomeScope): List<BaseItemKind>? = when {
        scope.types != null -> scope.types.flatMap { if (it == BaseItemKind.SERIES) listOf(BaseItemKind.EPISODE, BaseItemKind.SERIES) else listOf(it) }
        scope.parentId != null -> null // eigen bibliotheek: alles wat erin staat
        else -> listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.SERIES)
    }

    private fun browseTypes(scope: HomeScope): List<BaseItemKind> = scope.types
        ?: if (scope.parentId != null) listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.VIDEO)
        else listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)

    /** Nieuw toegevoegd (afleveringen gegroepeerd per serie door de server); met videostreams voor 4K/HDR/DV-badges. */
    suspend fun recentlyAdded(scope: HomeScope = HomeScope(), limit: Int = 10): List<BaseItemDto> = withContext(Dispatchers.IO) {
        // Jellyfin-eigenaardigheid: /Items/Latest met alleen "Movie" en geen bibliotheek geeft niets terug.
        // Dan gewoon de films op datum toegevoegd (nieuwste eerst).
        if (scope.types == listOf(BaseItemKind.MOVIE) && scope.parentId == null) {
            return@withContext api().libraryApi.getItems(
                GetItemsRequest(
                    userId = userId(), recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE),
                    sortBy = listOf(ItemSortBy.DATE_CREATED), sortOrder = listOf(SortOrder.DESCENDING),
                    limit = limit, fields = cardFields + ItemFields.MEDIA_STREAMS,
                )
            ).content.items
        }
        api().libraryApi.getLatestMedia(
            GetLatestMediaRequest(
                userId = userId(), parentId = scope.parentId, limit = limit,
                fields = cardFields + ItemFields.MEDIA_STREAMS, includeItemTypes = latestTypes(scope),
            )
        ).content
    }

    private suspend fun scoped(
        scope: HomeScope, sort: List<ItemSortBy>, order: SortOrder, filter: ItemFilter, limit: Int,
    ) = api().libraryApi.getItems(
        GetItemsRequest(
            userId = userId(), parentId = scope.parentId, recursive = true, includeItemTypes = browseTypes(scope),
            sortBy = sort, sortOrder = listOf(order), filters = listOf(filter),
            imageTypes = listOf(ImageType.BACKDROP), limit = limit, fields = cardFields,
        )
    ).content.items

    /** Nooit gezien: willekeurige ongeziene titels met een backdrop. */
    suspend fun neverWatched(scope: HomeScope = HomeScope(), limit: Int = 10): List<BaseItemDto> = withContext(Dispatchers.IO) {
        scoped(scope, listOf(ItemSortBy.RANDOM), SortOrder.ASCENDING, ItemFilter.IS_UNPLAYED, limit)
    }

    /** Lang geleden gezien (oudste "laatst gespeeld" eerst): voor "Opnieuw · 3 jaar geleden". */
    suspend fun watchedLongAgo(scope: HomeScope = HomeScope(), limit: Int = 6): List<BaseItemDto> = withContext(Dispatchers.IO) {
        scoped(scope, listOf(ItemSortBy.DATE_PLAYED), SortOrder.ASCENDING, ItemFilter.IS_PLAYED, limit)
    }

    // --- Logboek ----------------------------------------------------------------------------

    /** Kijkgeschiedenis voor het logboek; [capped] = er was meer dan [cap] (oudste vallen weg). */
    data class WatchHistory(val played: List<BaseItemDto>, val resumable: List<BaseItemDto>, val capped: Boolean)

    /**
     * Alles wat je helemaal zag (films + afleveringen, laatst gespeeld eerst), in pagina's van [batch],
     * plus wat je deels keek (hervatpunt). Jellyfin kent per item alleen de laatste speeldatum.
     */
    suspend fun watchHistory(batch: Int = 500, cap: Int = 5000): WatchHistory = withContext(Dispatchers.IO) {
        val fields = listOf(ItemFields.GENRES)
        fun req(filter: ItemFilter, start: Int, limit: Int, user: UUID?) = GetItemsRequest(
            userId = user, recursive = true,
            includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
            sortBy = listOf(ItemSortBy.DATE_PLAYED), sortOrder = listOf(SortOrder.DESCENDING),
            filters = listOf(filter), startIndex = start, limit = limit, fields = fields,
            enableUserData = true, enableTotalRecordCount = true,
            imageTypeLimit = 1, enableImageTypes = listOf(ImageType.PRIMARY, ImageType.THUMB, ImageType.BACKDROP),
        )
        val user = userId()
        coroutineScope {
            val resumable = async {
                runCatching { api().libraryApi.getItems(req(ItemFilter.IS_RESUMABLE, 0, 200, user)).content.items }.getOrDefault(emptyList())
            }
            val played = ArrayList<BaseItemDto>()
            var total = Int.MAX_VALUE
            while (played.size < total && played.size < cap) {
                val page = api().libraryApi.getItems(req(ItemFilter.IS_PLAYED, played.size, minOf(batch, cap - played.size), user)).content
                total = page.totalRecordCount
                if (page.items.isEmpty()) break
                played += page.items
            }
            WatchHistory(played, resumable.await(), capped = total > played.size)
        }
    }

    // --- "Voor jou": aanbevolen + ontdekken ------------------------------------------------

    /** Een titel met de reden waarom hij op de Nu-kaart staat ("OMDAT JE KING LEAR KEEK"). */
    data class Suggestion(val item: BaseItemDto, val reason: String)

    /** Recent gekeken films en afleveringen (nieuwste eerst), voor aanbevelingen en "iets anders". */
    suspend fun recentlyWatched(scope: HomeScope = HomeScope(), limit: Int = 30): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getItems(
            GetItemsRequest(
                userId = userId(), parentId = scope.parentId, recursive = true,
                includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
                sortBy = listOf(ItemSortBy.DATE_PLAYED), sortOrder = listOf(SortOrder.DESCENDING),
                filters = listOf(ItemFilter.IS_PLAYED), limit = limit, fields = cardFields,
            )
        ).content.items
    }

    /**
     * Aanbevolen op basis van wat je keek: Jellyfin-filmaanbevelingen (lijkt op / zelfde regisseur / zelfde acteur)
     * en "lijkt op" de series die je laatst keek. Alleen titels die je nog niet (helemaal) zag.
     */
    suspend fun recommended(scope: HomeScope, recent: List<BaseItemDto>): List<Suggestion> = coroutineScope {
        val wantMovies = scope.types == null || BaseItemKind.MOVIE in scope.types
        val wantSeries = scope.types == null || BaseItemKind.SERIES in scope.types
        val movies = async {
            if (!wantMovies) emptyList() else runCatching {
                api().movieApi.getMovieRecommendations(userId = userId(), parentId = scope.parentId, fields = cardFields,
                    categoryLimit = 6, itemLimit = 6).content
            }.getOrDefault(emptyList()).flatMap { rec ->
                val base = rec.baselineItemName?.uppercase().orEmpty()
                val reason = when (rec.recommendationType) {
                    RecommendationType.SIMILAR_TO_RECENTLY_PLAYED, RecommendationType.SIMILAR_TO_LIKED_ITEM -> tr("OMDAT JE $base KEEK", "BECAUSE YOU WATCHED $base")
                    RecommendationType.HAS_DIRECTOR_FROM_RECENTLY_PLAYED, RecommendationType.HAS_LIKED_DIRECTOR -> tr("REGIE: $base", "DIRECTED BY $base")
                    RecommendationType.HAS_ACTOR_FROM_RECENTLY_PLAYED, RecommendationType.HAS_LIKED_ACTOR -> tr("MET $base", "STARRING $base")
                }
                rec.items.orEmpty().map { Suggestion(it, reason) }
            }
        }
        val series = async {
            if (!wantSeries) emptyList() else recent.filter { it.type == BaseItemKind.EPISODE && it.seriesId != null }
                .distinctBy { it.seriesId }.take(2).flatMap { ep ->
                    runCatching {
                        api().libraryApi.getSimilarItems(GetSimilarItemsRequest(itemId = ep.seriesId!!, userId = userId(), limit = 6, fields = cardFields)).content.items
                    }.getOrDefault(emptyList()).filter { it.type == BaseItemKind.SERIES }
                        .map { Suggestion(it, tr("OMDAT JE ${ep.seriesName.orEmpty().uppercase()} KEEK", "BECAUSE YOU WATCHED ${ep.seriesName.orEmpty().uppercase()}")) }
                }
        }
        // Om en om films en series, zodat het niet één soort wordt
        val m = movies.await(); val sr = series.await()
        val mixed = ArrayList<Suggestion>()
        for (i in 0 until maxOf(m.size, sr.size)) { m.getOrNull(i)?.let(mixed::add); sr.getOrNull(i)?.let(mixed::add) }
        mixed.filter { it.item.userData?.played != true }.distinctBy { it.item.id }
    }

    /**
     * Ontdekken: iets wat je zelf niet snel kiest. (1) hoog gewaardeerd en nooit gezien,
     * (2) een genre dat je zelden kijkt. Willekeurig gekozen, zodat het elke keer iets anders is.
     */
    suspend fun explore(scope: HomeScope, recent: List<BaseItemDto>): List<Suggestion> = coroutineScope {
        val rated = async {
            runCatching {
                api().libraryApi.getItems(GetItemsRequest(
                    userId = userId(), parentId = scope.parentId, recursive = true, includeItemTypes = browseTypes(scope),
                    filters = listOf(ItemFilter.IS_UNPLAYED), minCommunityRating = 7.0,
                    sortBy = listOf(ItemSortBy.COMMUNITY_RATING), sortOrder = listOf(SortOrder.DESCENDING),
                    imageTypes = listOf(ImageType.BACKDROP), limit = 30, fields = cardFields,
                )).content.items
            }.getOrDefault(emptyList()).shuffled().take(3)
                .map { Suggestion(it, tr("ONTDEK", "DISCOVER") + " · ★ ${dec((it.communityRating ?: 0f).toDouble())}") }
        }
        val other = async {
            val watched = recent.flatMap { it.genres.orEmpty() }.toSet()
            val genres = runCatching {
                api().genreApi.getGenres(GetGenresRequest(userId = userId(), parentId = scope.parentId, includeItemTypes = browseTypes(scope))).content.items
            }.getOrDefault(emptyList()).mapNotNull { it.name }.filter { it !in watched }.shuffled()
            val g = genres.firstOrNull() ?: return@async emptyList()
            runCatching {
                api().libraryApi.getItems(GetItemsRequest(
                    userId = userId(), parentId = scope.parentId, recursive = true, includeItemTypes = browseTypes(scope),
                    genres = listOf(g), filters = listOf(ItemFilter.IS_UNPLAYED), sortBy = listOf(ItemSortBy.RANDOM),
                    imageTypes = listOf(ImageType.BACKDROP), limit = 2, fields = cardFields,
                )).content.items
            }.getOrDefault(emptyList()).map { Suggestion(it, tr("ONTDEK · IETS ANDERS: ${g.uppercase()}", "DISCOVER · SOMETHING DIFFERENT: ${g.uppercase()}")) }
        }
        // Eerst "iets anders" (verrassender), dan hoog gewaardeerd
        (other.await() + rated.await()).distinctBy { it.item.id }
    }

    /** Aantal titels in een bibliotheek (zelfde soorten als het bibliotheek-grid toont). */
    suspend fun libraryCount(lib: BaseItemDto): Int = withContext(Dispatchers.IO) {
        val (types, recursive) = defaultTypes(lib.collectionType)
        api().libraryApi.getItems(
            GetItemsRequest(userId = userId(), parentId = lib.id, recursive = recursive, includeItemTypes = types, limit = 0, enableTotalRecordCount = true)
        ).content.totalRecordCount
    }

    /** Voorproef van een bibliotheek voor het Bibliotheek-tabblad: nieuwste [limit] titels + het totaal. */
    suspend fun libraryPreview(lib: BaseItemDto, limit: Int = 20): Pair<List<BaseItemDto>, Int> = withContext(Dispatchers.IO) {
        val (types, recursive) = defaultTypes(lib.collectionType)
        val r = api().libraryApi.getItems(
            GetItemsRequest(
                userId = userId(), parentId = lib.id, recursive = recursive, includeItemTypes = types,
                sortBy = listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME), sortOrder = listOf(SortOrder.DESCENDING),
                limit = limit, fields = cardFields + ItemFields.MEDIA_STREAMS, enableTotalRecordCount = true,
            )
        ).content
        r.items to r.totalRecordCount
    }

    /** Een willekeurige titel mét backdrop uit de bibliotheek, als achtergrond voor de tegel. */
    suspend fun libraryArt(lib: BaseItemDto): BaseItemDto? = withContext(Dispatchers.IO) {
        val (types, recursive) = defaultTypes(lib.collectionType)
        api().libraryApi.getItems(
            GetItemsRequest(userId = userId(), parentId = lib.id, recursive = recursive, includeItemTypes = types, limit = 1,
                sortBy = listOf(ItemSortBy.RANDOM), imageTypes = listOf(ImageType.BACKDROP), enableTotalRecordCount = false)
        ).content.items.firstOrNull()
    }

    // --- Bibliotheek ----------------------------------------------------------------------

    private suspend fun request(q: LibraryQuery, start: Int, limit: Int, nameLessThan: String? = null) = GetItemsRequest(
        userId = userId(),
        parentId = q.parentId,
        recursive = q.recursive,
        includeItemTypes = q.types,
        sortBy = if (q.sort == SortOption.NAME && q.types == listOf(BaseItemKind.EPISODE))
            listOf(ItemSortBy.SERIES_SORT_NAME, ItemSortBy.PARENT_INDEX_NUMBER, ItemSortBy.INDEX_NUMBER)
        else q.sort.sortBy,
        sortOrder = listOf(if (q.descending) SortOrder.DESCENDING else SortOrder.ASCENDING),
        filters = buildList {
            if (q.played == true) add(ItemFilter.IS_PLAYED)
            if (q.played == false) add(ItemFilter.IS_UNPLAYED)
            if (q.favorite) add(ItemFilter.IS_FAVORITE)
        }.ifEmpty { null },
        genres = q.genres.ifEmpty { null },
        nameLessThan = nameLessThan,
        startIndex = start,
        limit = limit,
        fields = cardFields,
        enableTotalRecordCount = true,
    )

    suspend fun page(q: LibraryQuery, start: Int, limit: Int = 100): ItemsPage = withContext(Dispatchers.IO) {
        val r = api().libraryApi.getItems(request(q, start, limit)).content
        ItemsPage(r.items, r.totalRecordCount)
    }

    /** Index van het eerste item dat met [letter] begint (alleen zinvol bij sorteren op naam, oplopend). */
    suspend fun indexOfLetter(q: LibraryQuery, letter: Char): Int = withContext(Dispatchers.IO) {
        if (letter == '#') return@withContext 0
        api().libraryApi.getItems(request(q, 0, 0, nameLessThan = letter.toString())).content.totalRecordCount
    }

    suspend fun genres(parentId: UUID?, types: List<BaseItemKind>?): List<String> = withContext(Dispatchers.IO) {
        api().genreApi.getGenres(
            GetGenresRequest(userId = userId(), parentId = parentId, includeItemTypes = types, sortBy = listOf(ItemSortBy.SORT_NAME))
        ).content.items.mapNotNull { it.name }
    }

    // --- Startpagina (eigen rijen, data/HomeConfig.kt) --------------------------------------

    /** Sleutel voor de lokale cache: server + gebruiker (een ander account heeft een eigen startpagina). */
    suspend fun accountKey(): String? = store.current()?.let { "${it.serverUrl}|${it.userId}" }

    /** Startpagina-config uit het Jellyfin-account (DisplayPreferences "home", client "HaiMedia"); null = nog niets. */
    suspend fun loadHomePrefs(): String? = withContext(Dispatchers.IO) {
        api().displayPreferenceApi.getDisplayPreferences(HOME_PREFS_ID, userId(), HOME_PREFS_CLIENT).content
            .customPrefs[HOME_PREFS_KEY]?.takeIf { it.isNotBlank() }
    }

    /** Zet de config in het account; de overige DisplayPreferences blijven zoals ze waren. */
    suspend fun saveHomePrefs(json: String) = withContext(Dispatchers.IO) {
        val api = api()
        val user = userId()
        val cur = api.displayPreferenceApi.getDisplayPreferences(HOME_PREFS_ID, user, HOME_PREFS_CLIENT).content
        api.displayPreferenceApi.updateDisplayPreferences(
            HOME_PREFS_ID, user, HOME_PREFS_CLIENT,
            cur.copy(customPrefs = cur.customPrefs + (HOME_PREFS_KEY to json), client = HOME_PREFS_CLIENT),
        )
        Unit
    }

    /**
     * Titels van een eigen rij. HDR/maximale lengte filtert de app zelf (zie [ShelfFilter.matches]); daarvoor wordt
     * er meer opgehaald. [total] = aantal volgens de server (zonder app-filter), voor "alles →".
     */
    suspend fun shelfItems(filter: ShelfFilter, limit: Int = 10, start: Int = 0): ItemsPage = withContext(Dispatchers.IO) {
        val r = api().libraryApi.getItems(filter.toRequest(userId(), start, filter.fetchSize(limit), cardFields)).content
        ItemsPage(r.items.filter(filter::matches).take(limit), r.totalRecordCount)
    }

    /** Ruwe pagina voor het "alles →"-grid van een eigen rij (app-filter doet het scherm). */
    suspend fun shelfPage(filter: ShelfFilter, start: Int, limit: Int = 100): ItemsPage = withContext(Dispatchers.IO) {
        val r = api().libraryApi.getItems(filter.toRequest(userId(), start, limit, cardFields)).content
        ItemsPage(r.items, r.totalRecordCount)
    }

    /**
     * Zaadjes voor het Aanvragen-tabblad (Jellyseerr): recent gekeken titels met TMDB-id (een aflevering telt als zijn
     * serie), de series die je kijkt (gezien/bezig/volgende) en een greep films (gezien + nieuw) om collecties te vinden.
     * Alles uit Jellyfin, niets wordt gewijzigd.
     */
    suspend fun exploreSeeds(): ExploreSeeds = withContext(Dispatchers.IO) {
        val user = userId()
        val ids = listOf(ItemFields.PROVIDER_IDS)
        coroutineScope {
            val played = async {
                runCatching {
                    api().libraryApi.getItems(GetItemsRequest(
                        userId = user, recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
                        sortBy = listOf(ItemSortBy.DATE_PLAYED), sortOrder = listOf(SortOrder.DESCENDING),
                        filters = listOf(ItemFilter.IS_PLAYED), limit = 80, fields = ids, enableImages = false,
                    )).content.items
                }.getOrDefault(emptyList())
            }
            val resumable = async {
                runCatching {
                    api().libraryApi.getResumeItems(GetResumeItemsRequest(userId = user, limit = 20, mediaTypes = listOf(MediaType.VIDEO), fields = ids, enableImages = false)).content.items
                }.getOrDefault(emptyList())
            }
            val next = async { runCatching { nextUp(limit = 20) }.getOrDefault(emptyList()) }
            val added = async {
                runCatching {
                    api().libraryApi.getItems(GetItemsRequest(
                        userId = user, recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE),
                        sortBy = listOf(ItemSortBy.DATE_CREATED), sortOrder = listOf(SortOrder.DESCENDING),
                        limit = 10, fields = ids, enableImages = false,
                    )).content.items
                }.getOrDefault(emptyList())
            }
            // Willekeurige greep uit de hele bibliotheek: nieuwe films zitten zelden al in een collectie
            val sample = async {
                runCatching {
                    api().libraryApi.getItems(GetItemsRequest(
                        userId = user, recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE),
                        sortBy = listOf(ItemSortBy.RANDOM), limit = 25, fields = ids, enableImages = false,
                    )).content.items
                }.getOrDefault(emptyList())
            }
            val p = played.await()
            val watchedSeriesOrder = (p + resumable.await() + next.await()).mapNotNull { it.seriesId }.distinct().take(20)
            val series = if (watchedSeriesOrder.isEmpty()) emptyMap() else runCatching {
                api().libraryApi.getItems(GetItemsRequest(userId = user, ids = watchedSeriesOrder, fields = ids, enableImages = false)).content.items
            }.getOrDefault(emptyList()).associateBy { it.id }

            fun BaseItemDto.tmdb(): Int? = providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", true) }?.value?.toIntOrNull()?.takeIf { it > 0 }
            fun BaseItemDto.ref(): TmdbRef? = when (type) {
                BaseItemKind.MOVIE -> tmdb()?.let { TmdbRef(name.orEmpty(), SeerrMediaType.MOVIE, it) }
                BaseItemKind.SERIES -> tmdb()?.let { TmdbRef(name.orEmpty(), SeerrMediaType.TV, it) }
                BaseItemKind.EPISODE -> seriesId?.let { series[it] }?.ref()
                else -> null
            }
            val recent = p.mapNotNull { it.ref() }.distinct()
            val seriesRefs = watchedSeriesOrder.mapNotNull { series[it]?.ref() }.distinct()
            val movies = (p.filter { it.type == BaseItemKind.MOVIE }.take(15) + added.await() + sample.await()).mapNotNull { it.ref() }.distinct().take(40)
            ExploreSeeds(recent, seriesRefs, movies)
        }
    }

    /** Laatst (helemaal) gekeken film, voor "Meer zoals …". */
    suspend fun lastWatchedMovie(): BaseItemDto? = withContext(Dispatchers.IO) {
        api().libraryApi.getItems(
            GetItemsRequest(
                userId = userId(), recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE),
                sortBy = listOf(ItemSortBy.DATE_PLAYED), sortOrder = listOf(SortOrder.DESCENDING),
                filters = listOf(ItemFilter.IS_PLAYED), limit = 1, fields = cardFields,
            )
        ).content.items.firstOrNull()
    }

    /** "Meer zoals [base]": vergelijkbare titels die je nog niet zag. */
    suspend fun moreLike(base: BaseItemDto, limit: Int = 10): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getSimilarItems(GetSimilarItemsRequest(itemId = base.id, userId = userId(), limit = limit * 2, fields = cardFields))
            .content.items.filter { it.userData?.played != true }.take(limit)
    }

    /**
     * Acteur die het vaakst terugkomt in wat je de laatste tijd keek (films + series, een serie telt één keer).
     * Pas vanaf 2 titels; null als er niemand uitspringt.
     */
    suspend fun favoriteActor(): Pair<UUID, String>? = withContext(Dispatchers.IO) {
        val items = api().libraryApi.getItems(
            GetItemsRequest(
                userId = userId(), recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                sortBy = listOf(ItemSortBy.DATE_PLAYED), sortOrder = listOf(SortOrder.DESCENDING),
                filters = listOf(ItemFilter.IS_PLAYED), limit = 60, fields = listOf(ItemFields.PEOPLE),
            )
        ).content.items
        val counts = HashMap<UUID, Pair<String, Int>>()
        items.forEach { item ->
            // Alleen de hoofdrollen (eerste 8): gastrollen maken het willekeurig
            item.people.orEmpty().filter { it.type == org.jellyfin.sdk.model.api.PersonKind.ACTOR }.take(8).distinctBy { it.id }.forEach { p ->
                val (n, c) = counts[p.id] ?: (p.name.orEmpty() to 0)
                counts[p.id] = n to c + 1
            }
        }
        counts.entries.filter { it.value.second >= 2 && it.value.first.isNotBlank() }
            .maxByOrNull { it.value.second }?.let { it.key to it.value.first }
    }

    /** Titels met [personId] die je nog niet zag (willekeurig). */
    suspend fun withPerson(personId: UUID, limit: Int = 10): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getItems(
            GetItemsRequest(
                userId = userId(), personIds = listOf(personId), recursive = true,
                includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), filters = listOf(ItemFilter.IS_UNPLAYED),
                sortBy = listOf(ItemSortBy.RANDOM), limit = limit, fields = cardFields,
            )
        ).content.items
    }

    // --- Detail ---------------------------------------------------------------------------

    suspend fun item(id: UUID): BaseItemDto = jf.item(id)

    /** Inhoud van een map/collectie/afspeellijst. */
    suspend fun children(parentId: UUID): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getItems(
            GetItemsRequest(userId = userId(), parentId = parentId, fields = cardFields, sortBy = listOf(ItemSortBy.SORT_NAME), limit = 300)
        ).content.items
    }

    suspend fun seasons(seriesId: UUID): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().showApi.getSeasons(GetSeasonsRequest(seriesId = seriesId, userId = userId(), fields = cardFields)).content.items
    }

    suspend fun episodes(seriesId: UUID, seasonId: UUID?): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().showApi.getEpisodes(
            GetEpisodesRequest(seriesId = seriesId, seasonId = seasonId, userId = userId(), fields = cardFields + ItemFields.MEDIA_SOURCES)
        ).content.items
    }

    /** Eerstvolgende aflevering van een serie (Next Up), of null. */
    suspend fun nextEpisode(seriesId: UUID): BaseItemDto? =
        runCatching { nextUp(seriesId, limit = 1).firstOrNull() }.getOrNull()

    suspend fun similar(id: UUID): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getSimilarItems(GetSimilarItemsRequest(itemId = id, userId = userId(), limit = 16, fields = cardFields))
            .content.items
    }

    /** Films/series waarin een persoon speelt. */
    suspend fun personItems(personId: UUID): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getItems(
            GetItemsRequest(
                userId = userId(), personIds = listOf(personId), recursive = true,
                includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                sortBy = listOf(ItemSortBy.PREMIERE_DATE, ItemSortBy.SORT_NAME), sortOrder = listOf(SortOrder.DESCENDING),
                fields = cardFields, limit = 200,
            )
        ).content.items
    }

    suspend fun setFavorite(id: UUID, favorite: Boolean): UserItemDataDto = withContext(Dispatchers.IO) {
        val api = api()
        if (favorite) api.userDataApi.markFavoriteItem(itemId = id, userId = userId()).content
        else api.userDataApi.unmarkFavoriteItem(itemId = id, userId = userId()).content
    }

    suspend fun setPlayed(id: UUID, played: Boolean): UserItemDataDto = withContext(Dispatchers.IO) {
        val api = api()
        if (played) api.userDataApi.markPlayedItem(itemId = id, userId = userId()).content
        else api.userDataApi.markUnplayedItem(itemId = id, userId = userId()).content
    }

    // --- Zoeken & favorieten --------------------------------------------------------------

    private fun group(items: List<BaseItemDto>, people: List<BaseItemDto>) = GroupedItems(
        movies = items.filter { it.type == BaseItemKind.MOVIE },
        series = items.filter { it.type == BaseItemKind.SERIES },
        episodes = items.filter { it.type == BaseItemKind.EPISODE },
        people = people,
        other = items.filter { it.type !in listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE) },
    )

    suspend fun search(term: String): GroupedItems = withContext(Dispatchers.IO) {
        coroutineScope {
            val items = async {
                api().libraryApi.getItems(
                    GetItemsRequest(
                        userId = userId(), searchTerm = term, recursive = true, limit = 80,
                        includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE, BaseItemKind.BOX_SET),
                        fields = cardFields,
                    )
                ).content.items
            }
            val people = async {
                runCatching {
                    api().personApi.getPersons(GetPersonsRequest(searchTerm = term, limit = 24, userId = userId())).content.items
                }.getOrDefault(emptyList())
            }
            group(items.await(), people.await())
        }
    }

    suspend fun favorites(): GroupedItems = withContext(Dispatchers.IO) {
        coroutineScope {
            val items = async {
                api().libraryApi.getItems(
                    GetItemsRequest(
                        userId = userId(), isFavorite = true, recursive = true, limit = 300,
                        includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE, BaseItemKind.BOX_SET, BaseItemKind.VIDEO),
                        sortBy = listOf(ItemSortBy.SORT_NAME), fields = cardFields,
                    )
                ).content.items
            }
            val people = async {
                runCatching {
                    api().personApi.getPersons(GetPersonsRequest(isFavorite = true, limit = 50, userId = userId())).content.items
                }.getOrDefault(emptyList())
            }
            group(items.await(), people.await())
        }
    }

    companion object {
        const val HOME_PREFS_ID = "home"
        const val HOME_PREFS_CLIENT = "HaiMedia"
        const val HOME_PREFS_KEY = "config"
    }
}
