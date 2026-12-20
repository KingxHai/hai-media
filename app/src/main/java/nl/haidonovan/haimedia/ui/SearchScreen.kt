package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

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
import nl.haidonovan.haimedia.ui.seerr.LinkSeerrDialog
import nl.haidonovan.haimedia.ui.seerr.SeerrSearchState
import nl.haidonovan.haimedia.ui.seerr.rememberSeerr
import nl.haidonovan.haimedia.ui.seerr.seerrErrorText
import nl.haidonovan.haimedia.ui.seerr.seerrSection
import nl.haidonovan.haimedia.data.SeerrDiscover
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.combine

data class SearchState(
    val query: String = "", val busy: Boolean = false, val results: GroupedItems? = null, val error: String? = null,
)

@OptIn(FlowPreview::class)
class SearchViewModel(private val repo: LibraryRepository) : ViewModel() {
    val state = MutableStateFlow(SearchState())

    init {
        viewModelScope.launch {
            state.map { it.query.trim() }.distinctUntilChanged().debounce(300).collectLatest { q ->
                if (q.length < 2) { state.value = state.value.copy(busy = false, results = null, error = null); return@collectLatest }
                state.value = state.value.copy(busy = true)
                runCatching { repo.search(q) }
                    .onSuccess { r -> state.value = state.value.copy(busy = false, results = r, error = null) }
                    .onFailure { e ->
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        state.value = state.value.copy(busy = false, error = e.message ?: tr("Zoeken mislukt", "Search failed"))
                    }
            }
        }
    }

    fun setQuery(q: String) { state.value = state.value.copy(query = q) }
    fun retry() { val q = state.value.query; state.value = state.value.copy(query = ""); state.value = state.value.copy(query = q) }
}

/** Zoeken in wat er al op Hai Media staat (geopend via de zoekknop bij Bibliotheek). Aanvragen heeft een eigen tabblad. */
@Composable
fun SearchScreen(repo: LibraryRepository, nav: Nav) {
    val vm = viewModel { SearchViewModel(repo) }
    val s by vm.state.collectAsState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (s.query.isEmpty()) runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Zoek", "Search"))
        SearchField(s.query, vm::setQuery, tr("Films, series, mensen…", "Movies, shows, people…"), focus, onSearch = { keyboard?.hide() })
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            // Zoeken = een golfje dat loopt over de waterlijn
            if (s.busy) SearchingWave(Modifier.padding(horizontal = 28.dp))
        }
        val r = s.results
        val q = s.query.trim()
        when {
            s.error != null -> ErrorState(s.error!!, vm::retry)
            q.length < 2 -> EmptyState(Icons.Filled.Search, tr("Waar heb je zin in?", "What are you in the mood for?"), tr("Typ minstens twee letters. Je ziet meteen resultaten, ook mensen en collecties.", "Type at least two letters. Results appear right away, including people and collections."))
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                when {
                    r != null && !r.isEmpty -> groupedRows(r, nav)
                    r != null && !s.busy -> item(key = "leeg") {
                        EmptyState(Icons.Filled.SearchOff, nl.haidonovan.haimedia.data.ServerBrand.notOnLabel(q), tr("Staat het er niet? Vraag het aan in het tabblad Aanvragen.", "Not there? Request it in the Requests tab."))
                    }
                }
            }
        }
    }
}

/** Zoekveld in Diepte-stijl (gedeeld door Zoek en Aanvragen). */
@Composable
fun SearchField(query: String, onChange: (String) -> Unit, placeholder: String, focus: FocusRequester, onSearch: () -> Unit) {
    nl.haidonovan.haimedia.ui.HaiTextField(
        value = query, onValueChange = onChange, singleLine = true,
        placeholder = { Text(placeholder, color = HaiColors.Nevel) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Clear, tr("Wissen", "Clear")) } },
        shape = RoundedCornerShape(28.dp),
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = HaiColors.Diep2, unfocusedContainerColor = HaiColors.Diep,
            focusedBorderColor = HaiColors.Schuim, unfocusedBorderColor = HaiColors.Outline,
            cursorColor = HaiColors.Biolicht, focusedLeadingIconColor = HaiColors.Biolicht, unfocusedLeadingIconColor = HaiColors.Nevel,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (LocalIsTv.current) 48.dp else 20.dp).widthIn(max = 760.dp).focusRequester(focus),
    )
}

/** Laad-indicator: de waterlijn deint zolang er gezocht wordt. */
@Composable
internal fun SearchingWave(modifier: Modifier = Modifier) {
    if (nl.haidonovan.haimedia.ui.diepte.LocalReduceMotion.current) {
        nl.haidonovan.haimedia.ui.diepte.Waterline(0.5f, modifier, height = 10.dp, amplitude = 0.dp); return
    }
    val t = rememberInfiniteTransition(label = "zoekgolf")
    val phase by t.animateFloat(0f, 6.283f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "fase")
    nl.haidonovan.haimedia.ui.diepte.Waterline(1f, modifier, height = 10.dp, amplitude = 2.dp, phase = phase)
}
