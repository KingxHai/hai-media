package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.haidonovan.haimedia.data.LibraryQuery
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.SortOption
import nl.haidonovan.haimedia.data.defaultTypes
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID

private const val PAGE = 100

data class LibraryState(
    val query: LibraryQuery,
    val episodes: Boolean = false,
    val items: List<BaseItemDto> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val genres: List<String> = emptyList(),
)

/** Zonder bibliotheek (home "alles →" over alle bibliotheken) en zonder soort: films + series. */
private fun typesFor(libraryId: UUID?, collectionType: CollectionType?, episodes: Boolean = false) =
    if (libraryId == null && collectionType == null) listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES) to true
    else defaultTypes(collectionType, episodes)

class LibraryViewModel(
    private val repo: LibraryRepository,
    private val libraryId: UUID?,
    private val collectionType: CollectionType?,
    initialSort: SortOption?,
    initialUnplayed: Boolean = false,
) : ViewModel() {
    private val mutex = Mutex()
    private var generation = 0

    val state = MutableStateFlow(
        typesFor(libraryId, collectionType).let { (types, recursive) ->
            val sort = initialSort ?: SortOption.NAME
            LibraryState(LibraryQuery(libraryId, types, recursive, sort, descending = sort.defaultDescending,
                played = if (initialUnplayed) false else null))
        }
    )

    init { reload(); loadGenres() }

    private fun loadGenres() = viewModelScope.launch {
        runCatching { repo.genres(libraryId, state.value.query.types) }.onSuccess { g -> state.value = state.value.copy(genres = g) }
    }

    fun update(transform: (LibraryQuery) -> LibraryQuery) {
        state.value = state.value.copy(query = transform(state.value.query))
        reload()
    }

    fun setEpisodes(on: Boolean) {
        val (types, recursive) = typesFor(libraryId, collectionType, on)
        state.value = state.value.copy(episodes = on, query = state.value.query.copy(types = types, recursive = recursive))
        reload()
    }

    fun reload() {
        val gen = ++generation
        state.value = state.value.copy(loading = true, error = null, items = emptyList(), total = 0)
        viewModelScope.launch {
            runCatching { repo.page(state.value.query, 0, PAGE) }
                .onSuccess { p -> if (gen == generation) state.value = state.value.copy(items = p.items, total = p.total, loading = false) }
                .onFailure { if (gen == generation) state.value = state.value.copy(loading = false, error = it.message ?: tr("Laden mislukt", "Loading failed")) }
        }
    }

    /** Volgende batch van ~100; [upTo] laadt door tot dat index (voor de A–Z-balk). */
    fun loadMore(upTo: Int? = null) = viewModelScope.launch { ensureLoaded(upTo ?: state.value.items.size) }

    private suspend fun ensureLoaded(index: Int) = mutex.withLock {
        val gen = generation
        val s = state.value
        if (s.loading || s.items.size >= s.total || index < s.items.size - 40) return@withLock
        state.value = s.copy(loadingMore = true)
        val need = maxOf(PAGE, index - s.items.size + PAGE)
        runCatching { repo.page(s.query, s.items.size, need) }
            .onSuccess { p ->
                if (gen != generation) return@onSuccess
                // Bij willekeurig sorteren kunnen dubbele items terugkomen
                val seen = state.value.items.mapTo(HashSet()) { it.id }
                state.value = state.value.copy(items = state.value.items + p.items.filter { seen.add(it.id) }, total = p.total, loadingMore = false)
            }
            .onFailure { state.value = state.value.copy(loadingMore = false) }
    }

    /** Index waar [letter] begint; laadt zo nodig door. */
    suspend fun indexOf(letter: Char): Int {
        val idx = runCatching { repo.indexOfLetter(state.value.query, letter) }.getOrDefault(-1)
        if (idx < 0) return -1
        ensureLoaded(idx)
        return idx.coerceAtMost(state.value.items.lastIndex)
    }
}

@Composable
fun LibraryScreen(
    repo: LibraryRepository, nav: Nav, libraryId: UUID?, name: String,
    collectionType: CollectionType?, initialSort: SortOption?, initialUnplayed: Boolean = false,
) {
    if (collectionType == CollectionType.LIVETV) {
        Column(Modifier.fillMaxSize()) {
            PageTitle(name)
            EmptyState(Icons.Filled.LiveTv, tr("Live TV komt later", "Live TV is coming later"), tr("Live TV en de gids staan op de planning voor een volgende versie.", "Live TV and the guide are planned for a later version."))
        }
        return
    }
    val vm = viewModel(key = "lib-${libraryId ?: "alles-$collectionType"}-$initialSort-$initialUnplayed") {
        LibraryViewModel(repo, libraryId, collectionType, initialSort, initialUnplayed)
    }
    val s by vm.state.collectAsState()
    val tv = LocalIsTv.current
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val wide = s.episodes
    var bubble by remember { mutableStateOf<Char?>(null) }

    // Bijladen als je in de buurt van het einde komt
    LaunchedEffect(grid, s.items.size, s.total) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last -> if (last >= s.items.size - 40 && s.items.size < s.total) vm.loadMore() }
    }
    // Andere sortering/filter → terug naar boven
    LaunchedEffect(s.query, s.episodes) { if (grid.firstVisibleItemIndex > 0) grid.scrollToItem(0) }

    val showAlpha = s.query.sort == SortOption.NAME && !s.query.descending && !s.episodes && s.total > 40

    Column(Modifier.fillMaxSize()) {
        PageTitle(name, trailing = {
            if (!s.loading) Text(tr("${s.total} titels", "${s.total} titles"), style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel)
        })
        LibraryToolbar(s, collectionType, vm)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val minCell: Dp = when { wide && tv -> 260.dp; wide -> 170.dp; tv -> 150.dp; else -> 96.dp }   // telefoon: 3 posters naast elkaar
            when {
                s.error != null -> FullScreenError(s.error!!) { vm.reload() }
                !s.loading && s.items.isEmpty() -> EmptyState(Icons.Filled.SearchOff, tr("Niets gevonden", "Nothing found"),
                    if (s.query.played != null || s.query.favorite || s.query.genres.isNotEmpty()) tr("Probeer een ander filter.", "Try a different filter.") else null)
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(minCell), state = grid,
                    contentPadding = PaddingValues(start = if (tv) 48.dp else 20.dp, end = if (showAlpha) 40.dp else if (tv) 48.dp else 20.dp, top = 8.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(if (tv) 26.dp else 16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (s.loading) items(24) { SkeletonCell(wide) }
                    else {
                        items(s.items.distinctBy { it.id }, key = { it.id }) { item ->
                            MediaCard(item, wide, onOpen = { nav.open(it.id) }, width = Dp.Unspecified,
                                onPlay = { nav.dive(it.id) })
                        }
                        if (s.items.size < s.total) items(minOf(12, s.total - s.items.size)) { SkeletonCell(wide) }
                    }
                }
            }
            if (showAlpha && !s.loading) AlphaBar(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 8.dp, horizontal = 4.dp),
                onActive = { bubble = it },
            ) { letter ->
                scope.launch {
                    val idx = vm.indexOf(letter)
                    if (idx >= 0) grid.scrollToItem(idx)
                }
            }
            bubble?.let { LetterBubble(it, Modifier.align(Alignment.Center)) }
        }
    }
}

@Composable
private fun SkeletonCell(wide: Boolean) {
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f).shimmer())
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(0.7f).height(12.dp).shimmer(RoundedCornerShape(4.dp)))
    }
}

@Composable
private fun LibraryToolbar(s: LibraryState, collectionType: CollectionType?, vm: LibraryViewModel) {
    var sortOpen by remember { mutableStateOf(false) }
    var genresOpen by remember { mutableStateOf(false) }
    val q = s.query
    LazyRow(
        contentPadding = PaddingValues(horizontal = if (LocalIsTv.current) 48.dp else 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 8.dp),
    ) {
        if (collectionType == CollectionType.TVSHOWS) {
            item { SelectPill(tr("Series", "Shows"), !s.episodes, { vm.setEpisodes(false) }) }
            item { SelectPill(tr("Afleveringen", "Episodes"), s.episodes, { vm.setEpisodes(true) }) }
            item { Box(Modifier.width(1.dp).height(24.dp).background(HaiColors.Outline)) }
        }
        item {
            Box {
                SelectPill(
                    q.sort.label + if (q.sort != SortOption.RANDOM) (if (q.descending) " ↓" else " ↑") else "",
                    false, { sortOpen = true }, leading = Icons.AutoMirrored.Filled.Sort,
                )
                DropdownMenu(sortOpen, { sortOpen = false }, containerColor = HaiColors.Diep2, shape = RoundedCornerShape(20.dp)) {
                    SortOption.entries.forEach { opt ->
                        DropdownMenuItem(
                            text = { Text(opt.label) },
                            leadingIcon = { if (opt == q.sort) Icon(Icons.Filled.Check, null, tint = HaiColors.Biolicht) else Spacer(Modifier.size(24.dp)) },
                            onClick = { sortOpen = false; vm.update { it.copy(sort = opt, descending = opt.defaultDescending) } },
                        )
                    }
                    if (q.sort != SortOption.RANDOM) {
                        HorizontalDivider(color = HaiColors.Outline)
                        DropdownMenuItem(
                            text = { Text(if (q.descending) tr("Oplopend sorteren", "Sort ascending") else tr("Aflopend sorteren", "Sort descending")) },
                            leadingIcon = { Icon(if (q.descending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward, null) },
                            onClick = { sortOpen = false; vm.update { it.copy(descending = !it.descending) } },
                        )
                    }
                }
            }
        }
        item { SelectPill(tr("Niet gezien", "Not watched"), q.played == false, { vm.update { it.copy(played = if (it.played == false) null else false) } }) }
        item { SelectPill(tr("Gezien", "Watched"), q.played == true, { vm.update { it.copy(played = if (it.played == true) null else true) } }) }
        item { SelectPill(tr("Favorieten", "Favourites"), q.favorite, { vm.update { it.copy(favorite = !it.favorite) } }) }
        if (s.genres.isNotEmpty()) item {
            SelectPill(if (q.genres.isEmpty()) "Genres" else "Genres (${q.genres.size})", q.genres.isNotEmpty(),
                { genresOpen = true }, leading = Icons.Filled.FilterList)
        }
    }
    if (genresOpen) GenreDialog(s.genres, q.genres, onDismiss = { genresOpen = false }) { picked ->
        genresOpen = false
        vm.update { it.copy(genres = picked) }
    }
}

@Composable
private fun GenreDialog(all: List<String>, selected: List<String>, onDismiss: () -> Unit, onApply: (List<String>) -> Unit) {
    var picked by remember { mutableStateOf(selected.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HaiColors.Diep2,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Genres") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(all) { g ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { picked = if (g in picked) picked - g else picked + g }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(g in picked, null, colors = CheckboxDefaults.colors(checkedColor = HaiColors.Biolicht, checkmarkColor = HaiColors.Abyss))
                        Text(g, Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(picked.toList()) }) { Text(tr("Toepassen", "Apply")) } },
        dismissButton = { TextButton(onClick = { onApply(emptyList()) }) { Text(tr("Wissen", "Clear")) } },
    )
}

private const val LETTERS = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"

/** A–Z-springbalk: tik of sleep (telefoon), of focus + OK (TV). [onActive] toont de grote letter. */
@Composable
private fun AlphaBar(modifier: Modifier, onActive: (Char?) -> Unit, onLetter: (Char) -> Unit) {
    val tv = LocalIsTv.current
    var active by remember { mutableStateOf<Char?>(null) }
    var heightPx by remember { mutableStateOf(1) }
    fun set(c: Char?) { active = c; onActive(c) }
    fun pick(y: Float) {
        val i = (y / heightPx * LETTERS.length).toInt().coerceIn(0, LETTERS.lastIndex)
        val c = LETTERS[i]
        if (c != active) { set(c); onLetter(c) }
    }
    Column(
        modifier.width(24.dp)
            .background(HaiColors.Diep.copy(alpha = 0.7f), CircleShape)
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .then(if (tv) Modifier else Modifier
                .pointerInput(Unit) { detectTapGestures(onPress = { pick(it.y); tryAwaitRelease(); set(null) }) }
                .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { set(null) }, onDragCancel = { set(null) }) { ch, _ -> pick(ch.position.y) } }),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        LETTERS.forEach { c ->
            Text(
                c.toString(), style = MaterialTheme.typography.labelSmall,
                fontWeight = if (c == active) FontWeight.Bold else FontWeight.Medium,
                color = if (c == active) HaiColors.Biolicht else HaiColors.Nevel,
                modifier = if (tv) Modifier.clickable { onLetter(c) }.padding(horizontal = 4.dp) else Modifier,
            )
        }
    }
}

@Composable
private fun LetterBubble(c: Char, modifier: Modifier) {
    Box(modifier.size(80.dp).background(HaiColors.Diep2, dropShape(18)).border(2.dp, HaiColors.Biolicht, dropShape(18)), contentAlignment = Alignment.Center) {
        Text(c.toString(), style = MaterialTheme.typography.displaySmall, color = HaiColors.Schuim)
    }
}
