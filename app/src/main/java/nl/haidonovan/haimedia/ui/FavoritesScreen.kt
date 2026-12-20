package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.GroupedItems
import nl.haidonovan.haimedia.data.LibraryRepository

data class FavoritesState(val loading: Boolean = true, val data: GroupedItems? = null, val error: String? = null)

class FavoritesViewModel(private val repo: LibraryRepository) : ViewModel() {
    val state = MutableStateFlow(FavoritesState())
    init { load() }
    fun load() = viewModelScope.launch {
        if (state.value.data == null) state.value = FavoritesState(loading = true)
        runCatching { repo.favorites() }
            .onSuccess { state.value = FavoritesState(loading = false, data = it) }
            .onFailure { if (state.value.data == null) state.value = FavoritesState(loading = false, error = it.message ?: tr("Laden mislukt", "Loading failed")) }
    }
}

@Composable
fun FavoritesScreen(repo: LibraryRepository, nav: Nav) {
    val vm = viewModel { FavoritesViewModel(repo) }
    val s by vm.state.collectAsState()
    val first = remember { booleanArrayOf(true) }
    LifecycleResumeEffect(Unit) {
        if (first[0]) first[0] = false else vm.load()
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Mijn lijst", "My list"))
        val d = s.data
        when {
            s.loading -> { SkeletonRow(wide = false); SkeletonRow(wide = false) }
            s.error != null -> ErrorState(s.error!!, { vm.load() })
            d == null || d.isEmpty -> EmptyState(Icons.Filled.FavoriteBorder, tr("Je lijst is nog leeg", "Your list is still empty"),
                tr("Tik op + Lijst bij een film of serie (of ♡ bij een persoon) om hem hier te bewaren.", "Tap + List on a movie or show (or ♡ on a person) to keep it here."))
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) { groupedRows(d, nav) }
        }
    }
}
