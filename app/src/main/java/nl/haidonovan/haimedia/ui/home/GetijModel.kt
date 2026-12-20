package nl.haidonovan.haimedia.ui.home

import nl.haidonovan.haimedia.i18n.tr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.HomeScope
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.Shelf
import nl.haidonovan.haimedia.data.ShelfKind
import nl.haidonovan.haimedia.data.ShelfSort
import nl.haidonovan.haimedia.ui.episodeCode
import nl.haidonovan.haimedia.ui.formatMinutes
import nl.haidonovan.haimedia.ui.formatRuntime
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

// --- Filter ---------------------------------------------------------------------------------

enum class FilterKind { ALLES, FILMS, SERIES, BIBLIOTHEEK }

/** Eén chip in de filterrij van "Nieuw op Hai Media" (Alles · Films · Series · eigen bibliotheken). */
data class HomeFilter(val key: String, val label: String, val kind: FilterKind, val library: BaseItemDto? = null) {
    val scope: HomeScope
        get() = when (kind) {
            FilterKind.ALLES -> HomeScope()
            FilterKind.FILMS -> HomeScope(types = listOf(BaseItemKind.MOVIE))
            FilterKind.SERIES -> HomeScope(types = listOf(BaseItemKind.SERIES))
            FilterKind.BIBLIOTHEEK -> HomeScope(parentId = library?.id)
        }

    companion object {
        val ALLES: HomeFilter get() = HomeFilter("alles", tr("Alles", "All"), FilterKind.ALLES)
    }
}

/** Bibliotheeksoorten die op de home thuishoren (geen muziek, boeken, foto's, afspeellijsten, live-tv of collecties). */
private val videoTypes = setOf(null, CollectionType.UNKNOWN, CollectionType.FOLDERS, CollectionType.MOVIES, CollectionType.TVSHOWS,
    CollectionType.HOMEVIDEOS, CollectionType.MUSICVIDEOS)

private val plainNames = mapOf(
    CollectionType.MOVIES to setOf("films", "film", "movies", "movie"),
    CollectionType.TVSHOWS to setOf("series", "serie", "tv", "tv shows", "tv-shows", "shows", "tv-series", "televisie"),
)

/** Bibliotheken met een eigen tegel/chip: alles wat video bevat. */
fun homeLibraries(views: List<BaseItemDto>): List<BaseItemDto> = views.filter { it.collectionType in videoTypes }

/**
 * Alles · Films · Series + eigen bibliotheken die niet "gewoon films/series" zijn (Anime, Animatie …).
 * Een film/series-bibliotheek is "gewoon" als hij de enige van zijn soort is of een algemene naam heeft.
 */
fun homeFilters(views: List<BaseItemDto>): List<HomeFilter> = buildList {
    add(HomeFilter.ALLES)
    val libs = homeLibraries(views)
    if (libs.any { it.collectionType == CollectionType.MOVIES }) add(HomeFilter("films", tr("Films", "Movies"), FilterKind.FILMS))
    if (libs.any { it.collectionType == CollectionType.TVSHOWS }) add(HomeFilter("series", tr("Series", "Shows"), FilterKind.SERIES))
    libs.forEach { lib ->
        val type = lib.collectionType
        val plain = (type == CollectionType.MOVIES || type == CollectionType.TVSHOWS) &&
            (libs.count { it.collectionType == type } == 1 || lib.name?.trim()?.lowercase() in plainNames[type].orEmpty())
        if (!plain) add(HomeFilter("lib-${lib.id}", lib.name.orEmpty(), FilterKind.BIBLIOTHEEK, lib))
    }
}

// --- Inhoud ---------------------------------------------------------------------------------

/** Waarom een titel op de Nu-kaart staat. */
enum class PickKind { VERDER, VOLGENDE, NIEUW, NOOIT, OPNIEUW, AANBEVOLEN, ONTDEK }

/**
 * Eén keuze op de Nu-kaart.
 * [kicker] = reden in Mono ("NIEUW", "OPNIEUW · 3 JAAR GELEDEN"); bij Verder/Volgende zet de UI er "· 1 VAN 5" achter.
 * [meta] = "S2 E4 · nog 24 min"; [remainingMin] = voor "eindigt om …" (null als het niet direct speelbaar is).
 */
data class Pick(
    val item: BaseItemDto, val kind: PickKind, val kicker: String, val meta: String,
    val progress: Float?, val remainingMin: Int?,
) {
    val showsPosition get() = kind == PickKind.VERDER || kind == PickKind.VOLGENDE
}

/** Kaart in een compacte rij: titel komt van het item, [meta] in Mono eronder. */
data class RowEntry(val item: BaseItemDto, val meta: String?, val progress: Float? = null, val badge: String? = null)

/** "Voor jou": aanbevolen op basis van kijkgedrag + ontdekken. */
data class ForYou(
    val recommended: List<LibraryRepository.Suggestion> = emptyList(),
    val explore: List<LibraryRepository.Suggestion> = emptyList(),
)

data class HomeData(
    val picks: List<Pick> = emptyList(),
    val verder: List<RowEntry> = emptyList(),
    val nieuw: List<RowEntry> = emptyList(),
    /** Volgende afleveringen (Jellyfin Next Up). */
    val volgende: List<RowEntry> = emptyList(),
    /** Ruwe lijsten die bij een stille verversing blijven staan (willekeurige volgorde mag niet verspringen). */
    internal val neverRaw: List<BaseItemDto> = emptyList(),
    internal val forYouRaw: ForYou? = null,
    internal val againRaw: List<BaseItemDto> = emptyList(),
) {
    val isEmpty get() = picks.isEmpty() && verder.isEmpty() && volgende.isEmpty() && nieuw.isEmpty()
}

data class FilterContent(val loading: Boolean = true, val error: String? = null, val data: HomeData? = null)

/**
 * Inhoud van een eigen rij of aanbevelingsrij op de home. [title] = kop ("Meer zoals Dune");
 * "alles →" gaat naar het grid van de rij ([CUSTOM][ShelfKind.CUSTOM]), de film ([baseItem]) of de acteur ([personId]).
 */
data class ShelfContent(
    val loading: Boolean = true,
    val title: String = "",
    val entries: List<RowEntry> = emptyList(),
    val baseItem: BaseItemDto? = null,
    val personId: UUID? = null,
    /** Waarmee geladen (filter/soort): verandert de rij, dan opnieuw laden. */
    internal val signature: Shelf? = null,
)

data class GetijState(
    val content: Map<String, FilterContent> = emptyMap(),
    val refreshing: Boolean = false,
    /** Aantal titels per bibliotheek (tegels bij "Alles"). */
    val counts: Map<UUID, Int> = emptyMap(),
    /** Achtergrondtitel per bibliotheek (backdrop van een titel erin; het bibliotheekbeeld zelf heeft de naam erin gebakken). */
    val art: Map<UUID, BaseItemDto> = emptyMap(),
    /** "Nieuw op Hai Media" per filter (Alles komt uit de gewone home-data); null = aan het laden. */
    val nieuw: Map<String, List<RowEntry>?> = emptyMap(),
    /** Eigen rijen en aanbevelingsrijen (Ik → Startpagina), per rij-id. */
    val shelves: Map<String, ShelfContent> = emptyMap(),
)

const val MAX_PICKS = 5
const val MAX_ROW = 10

class GetijViewModel(private val repo: LibraryRepository) : ViewModel() {
    val state = MutableStateFlow(GetijState())
    private val jobs = HashMap<String, Job>()
    private var countsFor: List<UUID>? = null

    /** Filter gekozen: laden als er nog niets is (eerder geladen filters staan meteen klaar). */
    fun select(filter: HomeFilter) {
        val c = state.value.content[filter.key]
        if (c == null || (c.data == null && !c.loading)) load(filter)
    }

    /**
     * Opnieuw laden. [pull] = pull-to-refresh (spinner), [quiet] = terug van speler/detail (geen foutmelding als
     * er al iets staat). Andere filters vergeten hun inhoud, zodat ze bij kiezen vers laden.
     */
    fun refresh(filter: HomeFilter, pull: Boolean = false, quiet: Boolean = false) {
        state.update { s ->
            s.copy(content = s.content.filterKeys { it == filter.key }, refreshing = pull || s.refreshing, nieuw = emptyMap())
        }
        jobs.keys.filter { it != filter.key }.forEach { jobs.remove(it)?.cancel() }
        load(filter, quiet = quiet)
    }

    /** Filter in het Nieuw-blok gekozen: nieuwste titels binnen die keuze (Alles = de gewone home-rij). */
    fun selectNieuw(filter: HomeFilter, force: Boolean = false) {
        if (filter.kind == FilterKind.ALLES) return
        if (!force && state.value.nieuw.containsKey(filter.key)) return
        state.update { it.copy(nieuw = it.nieuw + (filter.key to null)) }
        viewModelScope.launch {
            val list = runCatching { repo.recentlyAdded(filter.scope, limit = MAX_ROW) }.getOrDefault(emptyList())
                .map { RowEntry(it, nieuwMeta(it), badge = qualityBadge(it)) }
            state.update { it.copy(nieuw = it.nieuw + (filter.key to list)) }
        }
    }

    private val shelfJobs = HashMap<String, Job>()

    /**
     * Eigen rijen en aanbevelingsrijen laden. Alleen wat nieuw of gewijzigd is, tenzij [reload] (verversen).
     * [quiet] = terug van speler/detail: willekeurig gesorteerde rijen houden hun volgorde (niets verspringt).
     */
    fun loadShelves(shelves: List<Shelf>, reload: Boolean = false, quiet: Boolean = false) {
        val wanted = shelves.filter { it.enabled && !it.kind.fixed }
        val ids = wanted.mapTo(HashSet()) { it.id }
        // Weggehaalde rijen vergeten
        shelfJobs.keys.filter { it !in ids }.forEach { shelfJobs.remove(it)?.cancel() }
        state.update { s -> s.copy(shelves = s.shelves.filterKeys { it in ids }) }
        wanted.forEach { shelf ->
            val prev = state.value.shelves[shelf.id]
            val changed = prev?.signature != shelf
            if (!changed && !reload) return@forEach
            if (!changed && quiet && prev != null && keepOnQuiet(shelf)) return@forEach
            if (changed) state.update { s -> s.copy(shelves = s.shelves + (shelf.id to ShelfContent(loading = true, title = shelfTitle(shelf, null), signature = shelf))) }
            shelfJobs[shelf.id]?.cancel()
            shelfJobs[shelf.id] = viewModelScope.launch {
                val c = runCatching { fetchShelf(shelf) }.getOrElse { e ->
                    if (e is CancellationException) throw e
                    android.util.Log.w("HaiMedia", "Rij laden mislukt (${shelf.id})", e)
                    // Bij een fout de vorige inhoud laten staan
                    prev?.takeIf { !changed }?.copy(loading = false) ?: ShelfContent(loading = false, title = shelfTitle(shelf, null), signature = shelf)
                }
                state.update { s -> s.copy(shelves = s.shelves + (shelf.id to c)) }
            }
        }
    }

    private fun keepOnQuiet(shelf: Shelf) = shelf.kind == ShelfKind.WITH_ACTOR ||
        (shelf.kind == ShelfKind.CUSTOM && shelf.filter.sort == ShelfSort.RANDOM)

    private suspend fun fetchShelf(shelf: Shelf): ShelfContent = when (shelf.kind) {
        ShelfKind.MORE_LIKE -> {
            val base = repo.lastWatchedMovie()
            val items = base?.let { repo.moreLike(it, MAX_ROW) }.orEmpty()
            ShelfContent(false, shelfTitle(shelf, base?.name), items.map { shelfEntry(it) }, baseItem = base, signature = shelf)
        }
        ShelfKind.WITH_ACTOR -> {
            val actor = repo.favoriteActor()
            val items = actor?.let { repo.withPerson(it.first, MAX_ROW) }.orEmpty()
            ShelfContent(false, shelfTitle(shelf, actor?.second), items.map { shelfEntry(it) }, personId = actor?.first, signature = shelf)
        }
        else -> ShelfContent(false, shelfTitle(shelf, null), repo.shelfItems(shelf.filter, MAX_ROW).items.map { shelfEntry(it) }, signature = shelf)
    }

    private fun load(filter: HomeFilter, quiet: Boolean = false) {
        jobs[filter.key]?.cancel()
        val previous = state.value.content[filter.key]?.data
        setContent(filter.key) { (it ?: FilterContent()).copy(loading = it?.data == null, error = null) }
        jobs[filter.key] = viewModelScope.launch {
            runCatching { fetch(filter.scope, previous.takeIf { quiet }) }
                .onSuccess { d ->
                    setContent(filter.key) { FilterContent(loading = false, data = d) }
                    state.update { it.copy(refreshing = false) }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    android.util.Log.w("HaiMedia", "Home laden mislukt (${filter.key})", e)
                    setContent(filter.key) { c ->
                        val had = c?.data != null
                        (c ?: FilterContent()).copy(loading = false, error = if (had) null else (e.message ?: tr("Kan de server niet bereiken", "Can't reach the server")))
                    }
                    state.update { it.copy(refreshing = false) }
                }
        }
    }

    private fun setContent(key: String, f: (FilterContent?) -> FilterContent) =
        state.update { s -> s.copy(content = s.content + (key to f(s.content[key]))) }

    /** Tellingen voor de bibliotheektegels (één keer per set bibliotheken, of opnieuw bij verversen). */
    fun loadCounts(libs: List<BaseItemDto>, force: Boolean = false) {
        val ids = libs.map { it.id }
        if (!force && ids == countsFor) return
        countsFor = ids
        libs.forEach { lib ->
            viewModelScope.launch {
                runCatching { repo.libraryCount(lib) }.onSuccess { n -> state.update { it.copy(counts = it.counts + (lib.id to n)) } }
            }
            if (lib.id !in state.value.art) viewModelScope.launch {
                runCatching { repo.libraryArt(lib) }.getOrNull()?.let { a -> state.update { it.copy(art = it.art + (lib.id to a)) } }
            }
        }
    }

    private suspend fun fetch(scope: HomeScope, keep: HomeData?): HomeData = coroutineScope {
        val resume = async { repo.resume(scope) }
        val next = async { runCatching { repo.nextUp(scope) }.getOrDefault(emptyList()) }
        val added = async { runCatching { repo.recentlyAdded(scope) }.getOrDefault(emptyList()) }
        val never = async { keep?.neverRaw ?: runCatching { repo.neverWatched(scope) }.getOrDefault(emptyList()) }
        val again = async { keep?.againRaw ?: runCatching { repo.watchedLongAgo(scope) }.getOrDefault(emptyList()) }
        val foryou = async {
            keep?.forYouRaw ?: runCatching {
                val recent = repo.recentlyWatched(scope)
                coroutineScope {
                    val rec = async { runCatching { repo.recommended(scope, recent) }.getOrDefault(emptyList()) }
                    val exp = async { runCatching { repo.explore(scope, recent) }.getOrDefault(emptyList()) }
                    ForYou(rec.await(), exp.await())
                }
            }.getOrDefault(ForYou())
        }
        build(resume.await(), next.await(), added.await(), never.await(), again.await(), foryou.await())
    }

    companion object {
        fun build(
            resume: List<BaseItemDto>, next: List<BaseItemDto>, added: List<BaseItemDto>,
            never: List<BaseItemDto>, again: List<BaseItemDto>, forYou: ForYou = ForYou(), now: LocalDateTime = LocalDateTime.now(),
        ): HomeData {
            // Verder kijken: alleen half bekeken (films en afleveringen), één kaart per serie
            val resumeSeries = HashSet<String>()
            val verderPool = resume.filter { it.seriesId?.let { s -> resumeSeries.add(s.toString()) } ?: true }
                .distinctBy { it.id }.take(MAX_ROW).map { it to PickKind.VERDER }
            val verderIds = verderPool.mapTo(HashSet()) { it.first.id }
            // Volgende afleveringen (Next Up): niet voor series die al een half bekeken aflevering in Verder hebben
            val volgendePool = next.filter { it.id !in verderIds && it.seriesId?.toString() !in resumeSeries }
                .distinctBy { it.seriesId ?: it.id }.take(MAX_ROW)
            val volgendeIds = volgendePool.mapTo(HashSet()) { it.id }
            // Dubbelen met Verder/Volgende weglaten, maar nooit tot een lege rij (kleine of bijna helemaal bekeken bibliotheek)
            val nieuwPool = added.filter { it.id !in verderIds && it.id !in volgendeIds }.ifEmpty { added }.take(MAX_ROW)
            val nieuwIds = nieuwPool.mapTo(HashSet()) { it.id }
            // Nooit gezien heeft geen eigen rij meer; alleen nog als aanvulling op de Nu-kaart
            val nooitPool = never.filter { it.id !in verderIds && it.id !in nieuwIds && it.id !in volgendeIds }.take(MAX_ROW)
            val opnieuwPool = again.filter { it.userData?.lastPlayedDate?.isBefore(now.minusMonths(6)) != false }

            // Nu = "Voor jou": geen verder-kijken (dat heeft een eigen rij). 3× aanbevolen, 2× ontdekken;
            // zonder kijkgeschiedenis aanvullen met nieuw, nooit gezien en opnieuw.
            val picks = ArrayList<Pick>()
            val used = HashSet<UUID>(verderIds + volgendeIds)
            fun take(item: BaseItemDto?, kind: PickKind, reason: String? = null) {
                if (item == null || picks.size >= MAX_PICKS || !used.add(item.id)) return
                picks += pick(item, kind, now, reason)
            }
            val rec = forYou.recommended.filter { it.item.id !in used }
            val exp = forYou.explore.filter { it.item.id !in used }
            rec.take(3).forEach { take(it.item, PickKind.AANBEVOLEN, it.reason) }
            exp.take(2).forEach { take(it.item, PickKind.ONTDEK, it.reason) }
            rec.drop(3).forEach { take(it.item, PickKind.AANBEVOLEN, it.reason) }
            exp.drop(2).forEach { take(it.item, PickKind.ONTDEK, it.reason) }
            take(nieuwPool.firstOrNull { it.id !in used }, PickKind.NIEUW)
            take(nooitPool.firstOrNull { it.id !in used }, PickKind.NOOIT)
            take(opnieuwPool.firstOrNull { it.id !in used }, PickKind.OPNIEUW)
            nieuwPool.forEach { take(it, PickKind.NIEUW) }
            nooitPool.forEach { take(it, PickKind.NOOIT) }
            // Kleine of bijna helemaal bekeken bibliotheek: liever een paar keer "opnieuw" dan een lege Nu-kaart
            if (picks.size < 3) again.forEach { take(it, PickKind.OPNIEUW) }

            return HomeData(
                picks = picks,
                verder = verderPool.map { (it, k) -> verderEntry(it, k) },
                nieuw = nieuwPool.map { RowEntry(it, nieuwMeta(it), badge = qualityBadge(it)) },
                volgende = volgendePool.map { RowEntry(it, volgendeMeta(it)) },
                neverRaw = never, againRaw = again, forYouRaw = forYou,
            )
        }

        private fun remaining(item: BaseItemDto): Int? {
            val rt = item.runTimeTicks?.takeIf { it > 0 } ?: return null
            val left = ((rt - (item.userData?.playbackPositionTicks ?: 0L)) / 600_000_000L).toInt()
            return left.takeIf { it > 0 }
        }

        private fun progress(item: BaseItemDto): Float? {
            val ud = item.userData ?: return null
            return ud.playedPercentage?.takeIf { it > 0 && ud.playbackPositionTicks > 0L }?.let { (it / 100.0).toFloat() }
        }

        private fun playable(item: BaseItemDto) = item.type == BaseItemKind.MOVIE || item.type == BaseItemKind.EPISODE ||
            item.type == BaseItemKind.VIDEO || item.type == BaseItemKind.MUSIC_VIDEO

        private fun pick(item: BaseItemDto, kind: PickKind, now: LocalDateTime, reason: String? = null): Pick {
            val ep = episodeCode(item)
            val left = remaining(item)
            val meta = when (kind) {
                PickKind.VERDER -> listOfNotNull(ep, left?.let { tr("nog ${formatMinutes(it)}", "${formatMinutes(it)} left") })
                PickKind.VOLGENDE -> listOfNotNull(ep, item.name?.takeIf { ep != null }, item.runTimeTicks?.takeIf { it > 0 }?.let { formatRuntime(it) })
                PickKind.NIEUW -> listOfNotNull(ep ?: seasons(item) ?: item.productionYear?.toString(),
                    item.runTimeTicks?.takeIf { it > 0 && item.type != BaseItemKind.SERIES }?.let { formatRuntime(it) })
                PickKind.NOOIT, PickKind.OPNIEUW, PickKind.AANBEVOLEN, PickKind.ONTDEK ->
                    (if (item.type == BaseItemKind.SERIES) listOfNotNull(seasons(item) ?: item.productionYear?.toString()) else yearAndLengthParts(item))
            }.joinToString(" · ")
            val kicker = when (kind) {
                PickKind.VERDER -> tr("VERDER", "CONTINUE")
                PickKind.VOLGENDE -> tr("VOLGENDE", "UP NEXT")
                PickKind.NIEUW -> tr("NIEUW", "NEW")
                PickKind.NOOIT -> tr("NOOIT GEZIEN", "NEVER WATCHED")
                PickKind.OPNIEUW -> listOfNotNull(tr("OPNIEUW", "AGAIN"), item.userData?.lastPlayedDate?.let { ago(it, now).uppercase() }).joinToString(" · ")
                PickKind.AANBEVOLEN -> reason ?: tr("VOOR JOU", "FOR YOU")
                PickKind.ONTDEK -> reason ?: tr("ONTDEK", "DISCOVER")
            }
            return Pick(item, kind, kicker, meta, progress(item), left.takeIf { playable(item) })
        }

        /** "S2:E5 · Titel van de aflevering" (Volgende afleveringen). */
        private fun volgendeMeta(item: BaseItemDto): String =
            listOfNotNull(episodeCode(item), item.name).joinToString(" · ")

        private fun verderEntry(item: BaseItemDto, kind: PickKind): RowEntry {
            val ep = episodeCode(item)
            val meta = when (kind) {
                PickKind.VERDER -> listOfNotNull(ep, remaining(item)?.let { tr("nog ${formatMinutes(it)}", "${formatMinutes(it)} left") })
                else -> listOfNotNull(ep, tr("volgende", "next"))
            }.joinToString(" · ")
            return RowEntry(item, meta, progress(item))
        }

        /** Kop van een eigen/aanbevelingsrij; [subject] = film- of acteursnaam. */
        fun shelfTitle(shelf: Shelf, subject: String?): String = when (shelf.kind) {
            ShelfKind.MORE_LIKE -> subject?.let { tr("Meer zoals $it", "More like $it") } ?: shelf.listTitle
            ShelfKind.WITH_ACTOR -> subject?.let { tr("Met $it", "Starring $it") } ?: shelf.listTitle
            else -> shelf.listTitle
        }

        /** Kaart in een eigen rij: jaar · lengte (of seizoenen), met 4K/HDR-badge als de server streams meegaf. */
        fun shelfEntry(item: BaseItemDto): RowEntry =
            RowEntry(item, yearAndLength(item), progress(item), badge = qualityBadge(item))

        fun nieuwMeta(item: BaseItemDto): String? = when (item.type) {
            BaseItemKind.EPISODE -> episodeCode(item)
            BaseItemKind.SERIES -> listOfNotNull(seasons(item), tr("nieuw", "new")).joinToString(" · ")
            else -> item.productionYear?.toString()
        }

        private fun yearAndLengthParts(item: BaseItemDto) = listOfNotNull(
            item.productionYear?.toString(),
            if (item.type == BaseItemKind.SERIES) seasons(item) else item.runTimeTicks?.takeIf { it > 0 }?.let { formatRuntime(it) },
        )

        private fun yearAndLength(item: BaseItemDto): String? = yearAndLengthParts(item).joinToString(" · ").ifEmpty { null }

        private fun seasons(item: BaseItemDto): String? =
            if (item.type == BaseItemKind.SERIES) item.childCount?.takeIf { it > 0 }?.let { if (it == 1) tr("1 seizoen", "1 season") else tr("$it seizoenen", "$it seasons") } else null

        /** "4K", "HDR", "DV" of "4K DV", als de server videostreams meegaf. */
        fun qualityBadge(item: BaseItemDto): String? {
            val v = item.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO } ?: return null
            val uhd = (v.width ?: 0) >= 3200 || (v.height ?: 0) >= 2000
            val range = v.videoRangeType
            val dr = when {
                range.name.startsWith("DOVI") && range != VideoRangeType.DOVI_INVALID -> "DV"
                range == VideoRangeType.HDR10 || range == VideoRangeType.HDR10_PLUS || range == VideoRangeType.HLG -> "HDR"
                else -> null
            }
            return listOfNotNull(if (uhd) "4K" else null, dr).joinToString(" ").ifEmpty { null }
        }

        /** "3 jaar geleden", "2 maanden geleden", "gisteren". */
        fun ago(date: LocalDateTime, now: LocalDateTime = LocalDateTime.now()): String {
            val days = ChronoUnit.DAYS.between(date, now)
            val months = ChronoUnit.MONTHS.between(date, now)
            val years = ChronoUnit.YEARS.between(date, now)
            return when {
                years >= 1 -> if (years == 1L) tr("1 jaar geleden", "1 year ago") else tr("$years jaar geleden", "$years years ago")
                months >= 1 -> if (months == 1L) tr("1 maand geleden", "1 month ago") else tr("$months maanden geleden", "$months months ago")
                days >= 14 -> tr("${days / 7} weken geleden", "${days / 7} weeks ago")
                days >= 2 -> tr("$days dagen geleden", "$days days ago")
                days == 1L -> tr("gisteren", "yesterday")
                else -> tr("vandaag", "today")
            }
        }
    }
}
