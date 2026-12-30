package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.ui.home.GetijViewModel
import nl.haidonovan.haimedia.ui.home.HomeRowStrip
import nl.haidonovan.haimedia.ui.home.RowEntry
import nl.haidonovan.haimedia.ui.home.countLabel
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

/** Per bibliotheek: nieuwste titels + totaal (null = nog aan het laden). */
data class LibraryPreview(val items: List<BaseItemDto>, val total: Int)

class LibrariesViewModel(private val repo: LibraryRepository) : ViewModel() {
    val previews = MutableStateFlow<Map<UUID, LibraryPreview?>>(emptyMap())

    fun load(libs: List<BaseItemDto>, force: Boolean = false) {
        libs.forEach { lib ->
            if (!force && previews.value.containsKey(lib.id)) return@forEach
            previews.update { it + (lib.id to null) }
            viewModelScope.launch {
                val p = runCatching { repo.libraryPreview(lib) }.getOrNull()
                previews.update { it + (lib.id to (p?.let { (items, total) -> LibraryPreview(items, total) } ?: LibraryPreview(emptyList(), 0))) }
            }
        }
    }
}

/**
 * Tabblad "Bibliotheek": per bibliotheek een rij posters (nieuwste eerst) met het aantal titels
 * en "alles →" naar het volledige grid (sorteren, filters, A–Z).
 */
@Composable
fun LibrariesScreen(repo: LibraryRepository, shell: ShellData, nav: Nav) {
    val vm = viewModel { LibrariesViewModel(repo) }
    val previews by vm.previews.collectAsState()
    LaunchedEffect(shell.views) { vm.load(shell.views) }
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Bibliotheek", "Library"), trailing = {
            androidx.compose.material3.IconButton(onClick = { nav.search() },
                modifier = Modifier.background(HaiColors.Diep2, androidx.compose.foundation.shape.CircleShape)) {
                androidx.compose.material3.Icon(Icons.Filled.Search, tr("Zoeken in je bibliotheek", "Search your library"), tint = HaiColors.Schuim)
            }
        })
        if (shell.views.isEmpty()) {
            EmptyState(Icons.Filled.VideoLibrary, tr("Nog geen bibliotheken", "No libraries yet"), tr("Je server deelt (nog) geen bibliotheken met dit account.", "Your server doesn't share any libraries with this account (yet)."))
            return
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            items(shell.views.distinctBy { it.id }, key = { it.id }) { lib ->
                val p = previews[lib.id]
                val title = listOfNotNull(lib.name, countLabel(lib, p?.total)).joinToString("  ·  ")
                if (p == null) Column { SkeletonRow(wide = false, count = 4) }
                else HomeRowStrip(
                    title, p.items.map { RowEntry(it, meta(it), badge = GetijViewModel.qualityBadge(it)) }, wide = false, nav,
                    origin = "bib-${lib.id}", onSeeAll = { nav.library(lib) },
                    chips = {}, empty = tr("Nog leeg", "Still empty"),
                )
            }
        }
    }
}

private fun meta(item: BaseItemDto): String? = when (item.type) {
    BaseItemKind.SERIES -> item.childCount?.let { if (it == 1) tr("1 seizoen", "1 season") else tr("$it seizoenen", "$it seasons") } ?: item.productionYear?.toString()
    else -> item.productionYear?.toString()
}
