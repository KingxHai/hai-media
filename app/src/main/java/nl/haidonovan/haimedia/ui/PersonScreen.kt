package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.LibraryRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

data class PersonState(val person: BaseItemDto? = null, val items: List<BaseItemDto> = emptyList(), val loading: Boolean = true, val error: String? = null)

class PersonViewModel(private val repo: LibraryRepository, private val id: UUID) : ViewModel() {
    val state = MutableStateFlow(PersonState())
    init { load() }
    fun load() = viewModelScope.launch {
        state.value = PersonState()
        runCatching {
            val items = async { repo.personItems(id) }
            PersonState(repo.item(id), items.await(), loading = false)
        }.onSuccess { state.value = it }.onFailure { state.value = PersonState(loading = false, error = it.message ?: tr("Laden mislukt", "Loading failed")) }
    }
    fun toggleFavorite() {
        val p = state.value.person ?: return
        val fav = p.userData?.isFavorite != true
        viewModelScope.launch {
            runCatching { repo.setFavorite(p.id, fav) }.onSuccess { ud -> state.value = state.value.copy(person = p.copy(userData = ud)) }
        }
    }
}

@Composable
fun PersonScreen(repo: LibraryRepository, id: UUID, nav: Nav) {
    val vm = viewModel(key = "person-$id") { PersonViewModel(repo, id) }
    val s by vm.state.collectAsState()
    val tv = LocalIsTv.current
    val images = LocalImages.current
    Box(Modifier.fillMaxSize()) {
        val p = s.person
        when {
            s.error != null -> FullScreenError(s.error!!) { vm.load() }
            p == null -> Column(Modifier.statusBarsPadding().padding(top = 64.dp)) { SkeletonRow(wide = false); SkeletonRow(wide = false) }
            else -> LazyVerticalGrid(
                GridCells.Adaptive(if (tv) 150.dp else 96.dp),
                contentPadding = PaddingValues(start = if (tv) 48.dp else 20.dp, end = if (tv) 48.dp else 20.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    var expanded by remember { mutableStateOf(false) }
                    Column(Modifier.statusBarsPadding().padding(top = if (tv) 32.dp else 60.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(if (tv) 150.dp else 116.dp).clip(dropShape(18)).background(HaiColors.Diep).border(2.dp, HaiColors.Biolicht.copy(alpha = 0.6f), dropShape(18)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Person, null, Modifier.size(48.dp), tint = HaiColors.Nevel)
                                NetImage(images.person(p.id, p.imageTags?.get(ImageType.PRIMARY), 400), Modifier.matchParentSize())
                            }
                            Column(Modifier.padding(start = 18.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(p.name.orEmpty(), style = MaterialTheme.typography.displaySmall)
                                p.premiereDate?.let { b ->
                                    val age: Int? = if (p.endDate != null) null else java.time.Period.between(b.toLocalDate(), java.time.LocalDate.now()).years
                                    Text(tr("Geboren %02d-%02d-%d", "Born %02d-%02d-%d").format(b.dayOfMonth, b.monthValue, b.year) + (age?.let { " ($it)" } ?: ""),
                                        style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
                                }
                                p.productionLocations?.firstOrNull()?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel) }
                                val fav = p.userData?.isFavorite == true
                                RoundIconButton(if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (fav) tr("Uit favorieten", "Remove from favourites") else tr("Favoriet", "Favourite"),
                                    vm::toggleFavorite, active = fav, activeColor = HaiColors.Koraal, size = 44.dp)
                            }
                        }
                        p.overview?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded || tv) Int.MAX_VALUE else 5,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { expanded = !expanded })
                        }
                        if (s.items.isNotEmpty()) Text(tr("Te zien in", "Appears in"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp))
                    }
                }
                items(s.items.distinctBy { it.id }, key = { it.id }) { item ->
                    MediaCard(item, wide = false, onOpen = { nav.open(it.id) }, width = Dp.Unspecified, onPlay = { nav.dive(it.id) })
                }
            }
        }
        if (!tv) IconButton(
            onClick = { nav.back() },
            modifier = Modifier.statusBarsPadding().padding(8.dp).background(HaiColors.Abyss.copy(alpha = 0.5f), CircleShape),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Terug, naar boven", "Back, surface"), tint = HaiColors.Schuim) }
    }
}
