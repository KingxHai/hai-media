package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.BrowseSource
import nl.haidonovan.haimedia.data.SeerrRepository
import nl.haidonovan.haimedia.data.SeerrResult
import nl.haidonovan.haimedia.ui.EmptyState
import nl.haidonovan.haimedia.ui.ErrorState
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.HaiFonts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.style.TextOverflow
import nl.haidonovan.haimedia.ui.SkeletonRow

data class BrowseState(
    val items: List<SeerrResult> = emptyList(),
    val page: Int = 0,
    val hasMore: Boolean = true,
    val loading: Boolean = false,
    val error: String? = null,
)

class SeerrBrowseViewModel(private val seerr: SeerrRepository, private val source: BrowseSource?) : ViewModel() {
    val state = MutableStateFlow(BrowseState(hasMore = source != null))

    init { more() }

    /** Volgende pagina (TMDB geeft 20 per pagina). Een gefilterde pagina kan leeg zijn (trending-series): dan door. */
    fun more() {
        val s = state.value
        if (source == null || s.loading || !s.hasMore) return
        state.value = s.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching {
                var p = seerr.page(source, s.page + 1)
                var tries = 0
                while (p.results.isEmpty() && p.hasMore && tries++ < 4) p = seerr.page(source, p.page + 1)
                p
            }
                .onSuccess { p ->
                    val cur = state.value
                    state.value = cur.copy(items = (cur.items + p.results).distinctBy { it.key }, page = p.page, hasMore = p.hasMore, loading = false)
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    state.value = state.value.copy(loading = false, error = seerrErrorText(it))
                }
        }
    }
}

/** Grid met paginering: "alles →" van een rij, een genre-/studio-/zendertegel of een collectie. */
@Composable
fun SeerrBrowseScreen(nav: Nav, src: String, title: String) {
    val seerr = rememberSeerr()
    val base = remember(src) { BrowseSource.decode(src) }
    // Genre/studio/zender: sorteerbaar (populair, nu populair, nieuw, binnenkort, best beoordeeld)
    var sort by androidx.compose.runtime.saveable.rememberSaveable(src) { androidx.compose.runtime.mutableStateOf(base?.sort) }
    val source = remember(base, sort) { sort?.let { base?.withSort(it) } ?: base }
    val vm = viewModel(key = "seerr-lijst-${source?.encode() ?: src}") { SeerrBrowseViewModel(seerr, source) }
    // Zender/studio: hun eigen kamer (huiskleur, logo); Netflix opent met de Top 10
    val company = remember(base) { nl.haidonovan.haimedia.data.SeerrExplore.company(base) }
    val roomBg = company?.backdrop?.let { androidx.compose.ui.graphics.Color(it) }
    val accent = company?.accent?.let { androidx.compose.ui.graphics.Color(it) } ?: nl.haidonovan.haimedia.ui.HaiColors.Biolicht
    var top10 by androidx.compose.runtime.saveable.rememberSaveable(src) { androidx.compose.runtime.mutableStateOf(company?.id == nl.haidonovan.haimedia.data.SeerrExplore.NETFLIX) }
    val s by vm.state.collectAsState()
    val overrides by seerr.statusOverrides.collectAsState()
    val grid = rememberLazyGridState()
    val tv = LocalIsTv.current
    val nearEnd by remember { derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= grid.layoutInfo.totalItemsCount - 8 } == true } }
    LaunchedEffect(nearEnd, s.items.size) { if (nearEnd) vm.more() }

    Column(Modifier.fillMaxSize().then(if (roomBg != null) Modifier.background(
        androidx.compose.ui.graphics.Brush.verticalGradient(0f to roomBg, 0.55f to roomBg, 1f to androidx.compose.ui.graphics.lerp(roomBg, nl.haidonovan.haimedia.ui.HaiColors.Abyss, 0.6f))) else Modifier)) {
        Row(Modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.statusBarsPadding()).padding(start = if (tv) 40.dp else 8.dp, top = if (tv) 28.dp else 8.dp, bottom = 8.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!tv) IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Terug", "Back")) }
            val logo = nl.haidonovan.haimedia.data.SeerrExplore.whiteLogo(company?.logoPath)
            if (logo != null) nl.haidonovan.haimedia.ui.NetImage(logo, Modifier.padding(start = if (tv) 8.dp else 6.dp).height(34.dp).widthIn(max = 180.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit, contentDescription = title)
            else Text(title.ifBlank { tr("Ontdekken", "Discover") }, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = HaiFonts.Display),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (tv) 8.dp else 4.dp))
        }
        if (base?.sort != null) androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(horizontal = if (tv) 48.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp),
        ) {
            if (company?.id == nl.haidonovan.haimedia.data.SeerrExplore.NETFLIX) item { RoomPill("Top 10", top10, accent, roomBg != null) { top10 = true } }
            items(nl.haidonovan.haimedia.data.BrowseSort.entries.size) { i ->
                val o = nl.haidonovan.haimedia.data.BrowseSort.entries[i]
                RoomPill(o.label, !top10 && sort == o, accent, roomBg != null) { top10 = false; sort = o }
            }
        }
        if (top10) { NetflixTop10Grid(nav, seerr, overrides, accent); return@Column }
        when {
            s.items.isEmpty() && s.error != null -> ErrorState(s.error!!, { vm.more() })
            s.items.isEmpty() && (s.loading || s.hasMore) -> SkeletonRow(wide = false, count = 3)
            s.items.isEmpty() -> EmptyState(Icons.Filled.SearchOff, tr("Niets gevonden", "Nothing found"))
            else -> LazyVerticalGrid(
                GridCells.Adaptive(if (tv) 150.dp else 104.dp), state = grid,
                contentPadding = PaddingValues(start = if (tv) 48.dp else 16.dp, end = if (tv) 48.dp else 16.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(s.items.distinctBy { it.key }, key = { it.key }) { r ->
                    SeerrCard(r, overrides[r.key] ?: r.status, width = null, fill = true) {
                        val jf = r.jellyfinUuid
                        if (jf != null) nav.open(jf, origin = "seerr") else nav.seerrTitle(r)
                    }
                }
                if (s.loading || s.error != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        if (s.error != null) Text(s.error!!) else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}


/** Keuzechip in de huisstijl van de zender (geselecteerd = accentkleur); zonder kamer de gewone SelectPill. */
@Composable
private fun RoomPill(text: String, selected: Boolean, accent: androidx.compose.ui.graphics.Color, room: Boolean, onClick: () -> Unit) {
    if (!room) { nl.haidonovan.haimedia.ui.SelectPill(text, selected, onClick); return }
    val light = accent.luminance() > 0.6f
    androidx.compose.material3.Surface(
        onClick = onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        color = if (selected) accent else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.08f),
        contentColor = if (selected) (if (light) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White) else androidx.compose.ui.graphics.Color.White,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.22f)),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
    }
}

/** Netflix Top 10 van deze week voor jouw land: series en films, met rang. */
@Composable
private fun NetflixTop10Grid(nav: Nav, seerr: SeerrRepository, overrides: Map<String, nl.haidonovan.haimedia.data.SeerrStatus>, accent: androidx.compose.ui.graphics.Color) {
    val tv = LocalIsTv.current
    val top by androidx.compose.runtime.produceState<Result<SeerrRepository.ResolvedTop10?>?>(null) { value = runCatching { seerr.netflixTop10() } }
    val t = top
    when {
        t == null -> SkeletonRow(wide = false, count = 3)
        t.getOrNull() == null -> EmptyState(Icons.Filled.SearchOff, tr("De Top 10 is nu niet beschikbaar", "The Top 10 isn't available right now"))
        else -> {
            val r = t.getOrThrow()!!
            fun open(x: SeerrResult) { val jf = x.jellyfinUuid; if (jf != null) nav.open(jf, origin = "seerr") else nav.seerrTitle(x) }
            LazyVerticalGrid(
                GridCells.Adaptive(if (tv) 150.dp else 104.dp),
                contentPadding = PaddingValues(start = if (tv) 48.dp else 16.dp, end = if (tv) 48.dp else 16.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                fun section(title: String, list: List<Pair<List<Int>, SeerrResult>>) {
                    if (list.isEmpty()) return
                    item(span = { GridItemSpan(maxLineSpan) }, key = "kop-$title") {
                        Column(Modifier.padding(top = 6.dp)) {
                            Text(tr("TOP 10 · ${r.countryName.uppercase()}", "TOP 10 · ${r.countryName.uppercase()}"),
                                style = nl.haidonovan.haimedia.ui.home.KickerStyle, color = accent)
                            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontFamily = HaiFonts.Display))
                        }
                    }
                    items(list.distinctBy { "t10-${it.second.key}" }, key = { "t10-${it.second.key}" }) { (ranks, x) ->
                        SeerrCard(x, overrides[x.key] ?: x.status, width = null, badge = ranks.joinToString(" ") { "#$it" }, fill = true, badgeColor = accent) { open(x) }
                    }
                }
                section(tr("Series deze week", "Shows this week"), r.tv)
                section(tr("Films deze week", "Movies this week"), r.films)
                item(span = { GridItemSpan(maxLineSpan) }, key = "bron") {
                    Text(tr("Bron: Netflix Top 10, week t/m ${r.week}. Wordt elke dinsdag bijgewerkt.", "Source: Netflix Top 10, week ending ${r.week}. Updated every Tuesday."),
                        style = MaterialTheme.typography.bodySmall, color = nl.haidonovan.haimedia.ui.HaiColors.Nevel)
                }
            }
        }
    }
}
