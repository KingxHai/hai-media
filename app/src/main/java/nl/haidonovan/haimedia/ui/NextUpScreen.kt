package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.data.LibraryRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

/** Alle "Volgende afleveringen" (Jellyfin Next Up), eventueel binnen één bibliotheek. Tik = aflevering, lang = afspelen. */
@Composable
fun NextUpScreen(repo: LibraryRepository, nav: Nav, libraryId: UUID?) {
    var items by remember { mutableStateOf<List<BaseItemDto>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        runCatching { repo.nextUp(limit = 100, parentId = libraryId) }
            .onSuccess { items = it.distinctBy { e -> e.seriesId ?: e.id }; error = null }
            .onFailure { error = it.message ?: tr("Laden mislukt", "Loading failed") }
    }
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Volgende afleveringen", "Next up"))
        val list = items
        when {
            error != null && list == null -> ErrorState(error!!, { reload++ })
            list == null -> { SkeletonRow(wide = true); SkeletonRow(wide = true) }
            list.isEmpty() -> EmptyState(Icons.Filled.Tv, tr("Geen volgende afleveringen", "Nothing up next"),
                tr("Zodra je een aflevering van een serie hebt gekeken, staat hier de volgende klaar.", "Once you've watched an episode of a show, the next one will be waiting here."))
            else -> LazyVerticalGrid(
                GridCells.Adaptive(170.dp), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(list.distinctBy { it.id }, key = { it.id }) { ep ->
                    MediaCard(ep, wide = true, onOpen = { PreviewCache.put(it); nav.open(it.id) }, onPlay = { nav.dive(it.id) })
                }
            }
        }
    }
}
