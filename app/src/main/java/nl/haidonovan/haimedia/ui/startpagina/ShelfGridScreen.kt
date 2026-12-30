package nl.haidonovan.haimedia.ui.startpagina

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.HomeConfigStore
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.ShelfFilter
import nl.haidonovan.haimedia.ui.EmptyState
import nl.haidonovan.haimedia.ui.FullScreenError
import nl.haidonovan.haimedia.ui.MediaCard
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.PageTitle
import nl.haidonovan.haimedia.ui.PreviewCache
import nl.haidonovan.haimedia.ui.shimmer
import org.jellyfin.sdk.model.api.BaseItemDto

/** Inhoud van "alles →" bij een eigen rij. [scanned] = hoeveel de server al gaf (vóór het app-filter). */
data class ShelfGridState(
    val loading: Boolean = true,
    val error: String? = null,
    val items: List<BaseItemDto> = emptyList(),
    val scanned: Int = 0,
    val total: Int = Int.MAX_VALUE,
) {
    val hasMore get() = scanned < total
}

class ShelfGridViewModel(private val repo: LibraryRepository, private val filter: ShelfFilter) : ViewModel() {
    val state = MutableStateFlow(ShelfGridState())
    private var busy = false

    init { loadMore() }

    fun loadMore() {
        val s = state.value
        if (busy || !s.hasMore || (s.error != null && s.items.isNotEmpty())) return
        busy = true
        viewModelScope.launch {
            runCatching { repo.shelfPage(filter, s.scanned, PAGE) }
                .onSuccess { p ->
                    state.update {
                        it.copy(loading = false, error = null, items = (it.items + p.items.filter(filter::matches)).distinctBy { i -> i.id },
                            scanned = it.scanned + p.items.size, total = if (p.items.isEmpty()) it.scanned else p.total)
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    state.update { it.copy(loading = false, error = e.message ?: tr("Laden mislukt", "Loading failed")) }
                }
            busy = false
        }
    }

    fun retry() { state.update { it.copy(error = null, loading = it.items.isEmpty()) }; loadMore() }

    private companion object { const val PAGE = 100 }
}

/** "alles →" van een eigen rij: dezelfde filter als op de home, als grid met bijladen. */
@Composable
fun ShelfGridScreen(repo: LibraryRepository, shelfId: String, nav: Nav) {
    val context = LocalContext.current
    val store = remember { HomeConfigStore.get(context, repo) }
    val config by store.config.collectAsState()
    val shelf = config.shelf(shelfId)
    Column(Modifier.fillMaxSize()) {
        PageTitle(shelf?.listTitle ?: tr("Rij", "Row"))
        if (shelf == null) {
            EmptyState(Icons.Filled.SearchOff, tr("Deze rij bestaat niet meer", "This row no longer exists"))
            return
        }
        // Gewijzigde filter (bv. net bewerkt) = nieuw ViewModel
        val vm = viewModel(key = "rij-$shelfId-${shelf.filter.hashCode()}") { ShelfGridViewModel(repo, shelf.filter) }
        val s by vm.state.collectAsState()
        val grid = rememberLazyGridState()
        LaunchedEffect(grid, s.items.size, s.scanned) {
            snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .distinctUntilChanged()
                .collect { last -> if (last >= s.items.size - 30 && s.hasMore) vm.loadMore() }
        }
        // Weinig treffers na het app-filter: meteen verder zoeken tot het scherm vol is of alles bekeken
        LaunchedEffect(s.items.size, s.scanned) { if (!s.loading && s.items.size < 30 && s.hasMore && s.error == null) vm.loadMore() }
        when {
            s.error != null && s.items.isEmpty() -> FullScreenError(s.error!!) { vm.retry() }
            !s.loading && s.items.isEmpty() && !s.hasMore -> EmptyState(Icons.Filled.SearchOff, tr("Niets gevonden", "Nothing found"),
                tr("Pas de filter van deze rij aan in Ik → Startpagina.", "Change this row's filter in Me → Home page."))
            else -> LazyVerticalGrid(
                GridCells.Adaptive(96.dp), state = grid, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(s.items.distinctBy { it.id }, key = { it.id }) { item ->
                    MediaCard(item, false, onOpen = { PreviewCache.put(it); nav.open(it.id) }, width = Dp.Unspecified, onPlay = { nav.dive(it.id) })
                }
                if (s.hasMore || s.loading) items(if (s.items.isEmpty()) 18 else 6) {
                    Column {
                        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).shimmer())
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth(0.7f).height(12.dp).shimmer(RoundedCornerShape(4.dp)))
                    }
                }
            }
        }
    }
}
