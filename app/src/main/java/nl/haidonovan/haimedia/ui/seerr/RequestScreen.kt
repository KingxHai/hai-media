package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.material.icons.automirrored.filled.List

import nl.haidonovan.haimedia.ui.*

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.GroupedItems
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.Seerr
import nl.haidonovan.haimedia.data.SeerrAuthException
import nl.haidonovan.haimedia.data.SeerrRepository
import nl.haidonovan.haimedia.data.SeerrResult
import nl.haidonovan.haimedia.data.SeerrStatus

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.combine

data class RequestState(
    val query: String = "", val busy: Boolean = false, val results: GroupedItems? = null, val error: String? = null,
    val seerr: SeerrSearchState = SeerrSearchState(),
)

@OptIn(FlowPreview::class)
class RequestViewModel(private val seerr: SeerrRepository) : ViewModel() {
    val state = MutableStateFlow(RequestState())
    private val seerrRetry = MutableStateFlow(0)

    init {
        // Zoeken in Jellyseerr (TMDB): wat je kunt aanvragen
        viewModelScope.launch {
            combine(
                state.map { it.query.trim() }.distinctUntilChanged().debounce(300),
                seerr.link.map { it.linked }.distinctUntilChanged(),
                seerrRetry,
            ) { q, linked, _ -> q to linked }.collectLatest { (q, linked) ->
                fun set(f: (SeerrSearchState) -> SeerrSearchState) { state.value = state.value.copy(seerr = f(state.value.seerr)) }
                set { it.copy(linked = linked) }
                if (!linked) { set { it.copy(busy = false, results = null, error = null, user = null) }; return@collectLatest }
                if (state.value.seerr.user == null) viewModelScope.launch { runCatching { seerr.me() }.onSuccess { u -> set { it.copy(user = u) } } }
                if (q.length < 2) { set { it.copy(busy = false, results = null, error = null) }; return@collectLatest }
                set { it.copy(busy = true, error = null) }
                runCatching { Seerr.forRequestList(seerr.search(q)) }
                    .onSuccess { r -> set { it.copy(busy = false, results = r, error = null) } }
                    .onFailure { e ->
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        // 401 wist de cookie; dan wordt linked false en toont de sectie weer "Koppel Jellyseerr"
                        set { it.copy(busy = false, results = null, error = if (e is SeerrAuthException) null else seerrErrorText(e)) }
                    }
            }
        }
    }

    fun setQuery(q: String) { state.value = state.value.copy(query = q) }
    fun retrySeerr() { seerrRetry.value++ }
}

/** Tabblad "Aanvragen": Jellyseerr. Lege zoekbalk = Ontdekken (trending, populair, binnenkort); typen = zoeken in TMDB. */
@Composable
fun RequestScreen(nav: Nav, library: LibraryRepository, userName: String = "") {
    val seerr = rememberSeerr()
    val vm = viewModel { RequestViewModel(seerr) }
    val explore = viewModel { ExploreViewModel(seerr, library) }
    val ex by explore.state.collectAsState()
    val overrides by seerr.statusOverrides.collectAsState()
    val link by seerr.link.collectAsState(initial = null)
    var linkDialog by remember { mutableStateOf(false) }
    val s by vm.state.collectAsState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val linked = link?.linked == true
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Aanvragen", "Requests"), trailing = if (linked) ({
            nl.haidonovan.haimedia.ui.PillButton(tr("Mijn aanvragen", "My requests"), { nav.myRequests() }, icon = androidx.compose.material.icons.Icons.AutoMirrored.Filled.List,
                style = nl.haidonovan.haimedia.ui.PillStyle.Tonal)
        }) else null)
        when {
            link == null -> Box(Modifier.fillMaxSize())
            link?.configured != true -> {
                // Geen Seerr ingesteld: uitleggen, adres laten invullen of het tabblad verbergen
                EmptyState(Icons.Filled.Search, tr("Films en series aanvragen", "Request movies and shows"),
                    tr("Gebruik je Jellyseerr of Overseerr? Vul het adres in en koppel met je Jellyfin-gegevens; dan vraag je hier aan wat nog niet op je server staat.",
                        "Do you use Jellyseerr or Overseerr? Enter its address and link with your Jellyfin details; then you can request here what isn't on your server yet."))
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    nl.haidonovan.haimedia.ui.PillButton(tr("Adres invullen", "Enter address"), { linkDialog = true }, style = nl.haidonovan.haimedia.ui.PillStyle.Accent)
                    nl.haidonovan.haimedia.ui.PillButton(tr("Tabblad verbergen", "Hide this tab"), {
                        scope.launch { seerr.setShowTab(false) }
                        nav.top(Routes.HOME)
                    }, style = nl.haidonovan.haimedia.ui.PillStyle.Tonal)
                    Text(tr("Terugzetten kan via Ik → Aanvragen.", "You can bring it back via Me → Requests."),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
                }
            }
            !linked -> EmptyState(Icons.Filled.Search, tr("Koppel Jellyseerr", "Link Jellyseerr"),
                tr("Vraag films en series aan die nog niet op je server staan. Koppel eenmalig met je Jellyfin-wachtwoord.", "Request movies and shows that aren't on your server yet. Link once with your Jellyfin password.")).also {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                    nl.haidonovan.haimedia.ui.PillButton(tr("Koppel Jellyseerr", "Link Jellyseerr"), { linkDialog = true }, style = nl.haidonovan.haimedia.ui.PillStyle.Accent)
                }
            }
            else -> {
                SearchField(s.query, vm::setQuery, tr("Film of serie aanvragen…", "Request a movie or show…"), focus, onSearch = { keyboard?.hide() })
                Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { if (s.seerr.busy) SearchingWave(Modifier.padding(horizontal = 28.dp)) }
                val q = s.query.trim()
                // Persoonlijke rijen komen later binnen en worden bóven de rest ingevoegd; zit je nog bovenaan,
                // dan blijft de lijst bovenaan (anders houdt de LazyColumn de oude eerste rij in beeld en lijken ze weg).
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                androidx.compose.runtime.LaunchedEffect(ex.because?.size, ex.newSeasons?.size, ex.collections?.size) {
                    if (listState.firstVisibleItemIndex <= 3) listState.scrollToItem(0)
                }
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 32.dp)) {
                    if (q.length < 2) exploreSection(
                        ex, overrides,
                        onOpen = { r ->
                            val jf = r.jellyfinUuid
                            if (jf != null && (overrides[r.key] ?: r.status) == SeerrStatus.AVAILABLE) nav.open(jf, origin = "ontdek") else nav.seerrTitle(r)
                        },
                        onBrowse = { src, title -> nav.seerrBrowse(src, title) },
                        onRetry = explore::retry,
                        onTrendingType = explore::trending,
                    ) else seerrSection(
                        s.seerr, q, overrides,
                        onLink = { linkDialog = true },
                        onOpen = { nav.seerrTitle(it) },
                        onRetry = vm::retrySeerr,
                    )
                }
            }
        }
    }

    if (linkDialog) LinkSeerrDialog(seerr, userName, link?.baseUrl, onDismiss = { linkDialog = false })
}
