package nl.haidonovan.haimedia.ui.seerr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import nl.haidonovan.haimedia.data.BrowseSource
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.NewSeasons
import nl.haidonovan.haimedia.data.SeerrAuthException
import nl.haidonovan.haimedia.data.SeerrCollection
import nl.haidonovan.haimedia.data.SeerrDiscover
import nl.haidonovan.haimedia.data.SeerrExplore
import nl.haidonovan.haimedia.data.SeerrGenre
import nl.haidonovan.haimedia.data.SeerrMediaType
import nl.haidonovan.haimedia.data.SeerrRepository
import nl.haidonovan.haimedia.data.SeerrResult
import nl.haidonovan.haimedia.data.TmdbRef

/** "Omdat je X keek": aanbevelingen bij één titel uit je geschiedenis. */
data class BecauseRow(val seed: TmdbRef, val items: List<SeerrResult>, val source: BrowseSource)


/**
 * Alles van het Aanvragen-tabblad met lege zoekbalk. Per rij: null = nog aan het laden, leeg = verbergen.
 * [error] alleen als niets laadde (bv. Seerr onbereikbaar).
 */
data class ExploreState(
    val because: List<BecauseRow>? = null,
    val newSeasons: List<NewSeasons>? = null,
    val collections: List<SeerrCollection>? = null,
    val discover: Map<SeerrDiscover, List<SeerrResult>> = emptyMap(),
    val discoverLoading: Boolean = true,
    /** Trending gefilterd op films/series (null = alles); [trendingFiltered] null = aan het laden. */
    val trendingType: SeerrMediaType? = null,
    val trendingFiltered: List<SeerrResult>? = null,
    val movieGenres: List<SeerrGenre> = emptyList(),
    val tvGenres: List<SeerrGenre> = emptyList(),
    val error: String? = null,
)

/**
 * Laadt de rijen parallel zodra Jellyseerr gekoppeld is. Gecachet in [SeerrRepository] (geheugen), dus een tabwissel
 * of terugkomen laadt niet alles opnieuw over het netwerk.
 */
class ExploreViewModel(private val seerr: SeerrRepository, private val library: LibraryRepository) : ViewModel() {
    val state = MutableStateFlow(ExploreState())
    private var job: Job? = null

    init {
        viewModelScope.launch {
            seerr.link.map { it.linked }.distinctUntilChanged().collectLatest { linked ->
                if (linked) load() else { job?.cancel(); state.value = ExploreState() }
            }
        }
    }

    fun retry() { seerr.clearCache(); load() }

    /** Trending alleen films of alleen series: Seerr mengt ze (vooral films), dus een paar pagina's ophalen en filteren. */
    fun trending(type: SeerrMediaType?) {
        set { it.copy(trendingType = type, trendingFiltered = if (type == null) null else it.trendingFiltered?.takeIf { _ -> it.trendingType == type }) }
        if (type == null) return
        viewModelScope.launch {
            val src = BrowseSource.Trending(type)
            val items = (1..3).map { p -> async { runCatching { seerr.page(src, p).results }.getOrDefault(emptyList()) } }.awaitAll().flatten().distinctBy { it.key }
            if (state.value.trendingType == type) set { it.copy(trendingFiltered = items) }
        }
    }

    private fun set(f: (ExploreState) -> ExploreState) { state.value = f(state.value) }

    private fun load() {
        job?.cancel()
        state.value = ExploreState()
        job = viewModelScope.launch {
            // Vaste rijen: trending, populair, binnenkort
            launch {
                val rows = coroutineScope {
                    SeerrDiscover.entries.map { k -> async { k to runCatching { seerr.page(BrowseSource.Discover(k)).results } } }.awaitAll()
                }
                val firstError = rows.firstNotNullOfOrNull { it.second.exceptionOrNull() }
                if (firstError is CancellationException) throw firstError
                val ok = rows.mapNotNull { (k, r) -> r.getOrNull()?.let { k to it } }.toMap()
                set {
                    it.copy(discover = ok, discoverLoading = false,
                        error = if (ok.isEmpty() && firstError != null && firstError !is SeerrAuthException) seerrErrorText(firstError) else null)
                }
            }
            launch { runCatching { seerr.genres(SeerrMediaType.MOVIE) }.onSuccess { g -> set { it.copy(movieGenres = g) } } }
            launch { runCatching { seerr.genres(SeerrMediaType.TV) }.onSuccess { g -> set { it.copy(tvGenres = g) } } }
            // Persoonlijk: uit de Jellyfin-geschiedenis
            launch {
                val seeds = runCatching { library.exploreSeeds() }.getOrNull()
                if (seeds == null) { set { it.copy(because = emptyList(), newSeasons = emptyList(), collections = emptyList()) }; return@launch }
                val gate = Semaphore(5)
                launch {
                    val rows = SeerrExplore.pickSeeds(seeds.recent).map { seed ->
                        async {
                            gate.withPermit {
                                // Zelfde kerngenres + gedeelde trefwoorden; valt terug op TMDB-aanbevelingen
                                val d = runCatching { seerr.details(seed.type, seed.tmdbId) }.getOrNull()
                                val sim = d?.let { SeerrExplore.similarSource(seed.type, seed.tmdbId, it.genreIds, it.keywordIds) }
                                val viaSimilar = sim?.let { src -> runCatching { seerr.page(src).results }.getOrDefault(emptyList()) }.orEmpty()
                                val shown = SeerrExplore.hideAvailable(viaSimilar)
                                if (sim != null && shown.size >= 6) BecauseRow(seed, shown.take(20), sim)
                                else {
                                    val rec = BrowseSource.Recommendations(seed.type, seed.tmdbId)
                                    val viaRec = runCatching { seerr.page(rec).results }.getOrDefault(emptyList())
                                    BecauseRow(seed, (shown + SeerrExplore.hideAvailable(viaRec)).distinctBy { it.key }.take(20), sim ?: rec)
                                }
                            }
                        }
                    }.awaitAll().filter { it.items.isNotEmpty() }
                    set { it.copy(because = rows) }
                }
                launch {
                    val today = java.time.LocalDate.now().toString()
                    val details = seeds.series.take(15).map { ref ->
                        async { gate.withPermit { runCatching { seerr.title(SeerrMediaType.TV, ref.tmdbId) }.getOrNull() } }
                    }.awaitAll().filterNotNull()
                    set { it.copy(newSeasons = SeerrExplore.newSeasons(details, today)) }
                }
                launch {
                    val ids = seeds.movies.map { ref ->
                        async { gate.withPermit { runCatching { seerr.movieCollectionId(ref.tmdbId) }.getOrNull() } }
                    }.awaitAll().filterNotNull().distinct().take(12)
                    val cols = ids.map { id -> async { gate.withPermit { runCatching { seerr.collection(id) }.getOrNull() } } }.awaitAll().filterNotNull()
                    set { it.copy(collections = SeerrExplore.incompleteCollections(cols)) }
                }
            }
        }
    }
}
