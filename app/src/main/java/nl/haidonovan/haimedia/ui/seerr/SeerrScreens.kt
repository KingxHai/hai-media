package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.Seerr
import nl.haidonovan.haimedia.data.RequestProgress
import nl.haidonovan.haimedia.data.RequestState
import nl.haidonovan.haimedia.data.RequestStatus
import nl.haidonovan.haimedia.data.SeerrDetails
import nl.haidonovan.haimedia.data.SeerrMediaType
import nl.haidonovan.haimedia.data.SeerrRepository
import nl.haidonovan.haimedia.data.SeerrRequest
import nl.haidonovan.haimedia.data.SeerrResult
import nl.haidonovan.haimedia.data.SeerrStatus
import nl.haidonovan.haimedia.data.SeerrUser
import nl.haidonovan.haimedia.ui.EmptyState
import nl.haidonovan.haimedia.ui.ErrorState
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PageTitle
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.PosterShape
import nl.haidonovan.haimedia.ui.SettingsCard
import nl.haidonovan.haimedia.ui.SettingsValueRow
import nl.haidonovan.haimedia.ui.SkeletonRow
import nl.haidonovan.haimedia.ui.focusRing

// --- Ik → Aanvragen (Jellyseerr) -----------------------------------------------------------

/** Instellingen: adres, koppelen/ontkoppelen, Mijn aanvragen. */
@Composable
fun SeerrSettingsSection(userName: String, onMyRequests: () -> Unit) {
    val seerr = rememberSeerr()
    val link by seerr.link.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var linkDialog by remember { mutableStateOf(false) }
    var urlDialog by remember { mutableStateOf(false) }
    val l = link ?: return
    SettingsCard {
        nl.haidonovan.haimedia.ui.SettingsSwitchRow(
            tr("Aanvragen-tabblad tonen", "Show Requests tab"),
            tr("Uit als je geen Jellyseerr of Overseerr gebruikt.", "Turn off if you don't use Jellyseerr or Overseerr."),
            l.showTab,
        ) { show -> scope.launch { seerr.setShowTab(show) } }
        SettingsValueRow(tr("Adres", "Address"), l.baseUrl?.let { Seerr.host(it) ?: it } ?: tr("Niet ingesteld", "Not set")) { urlDialog = true }
        if (!l.configured) {
            Text(tr("Gebruik je Jellyseerr of Overseerr? Vul het adres in en koppel met je Jellyfin-gegevens om nieuwe films en series aan te vragen.", "Do you use Jellyseerr or Overseerr? Enter its address and link with your Jellyfin details to request new movies and shows."),
                style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
            PillButton(tr("Koppel Jellyseerr", "Link Jellyseerr"), { linkDialog = true }, icon = Icons.Filled.Link, style = PillStyle.Accent)
        } else if (l.linked) {
            SettingsValueRow(tr("Gekoppeld als", "Linked as"), l.displayName ?: userName.ifBlank { "…" }) { }
            SettingsValueRow(tr("Mijn aanvragen", "My requests"), tr("Bekijk →", "View →"), onMyRequests)
            RequestNotifyRow()
            PillButton(tr("Ontkoppelen", "Unlink"), { scope.launch { seerr.unlink() } }, icon = Icons.Filled.LinkOff, style = PillStyle.Tonal)
        } else {
            Text(tr("Niet gekoppeld. Koppel één keer met je Jellyfin-wachtwoord om vanuit Zoek nieuwe films en series aan te vragen.", "Not linked. Link once with your Jellyfin password to request new movies and shows from the Requests tab."),
                style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
            PillButton(tr("Koppel Jellyseerr", "Link Jellyseerr"), { linkDialog = true }, icon = Icons.Filled.Link, style = PillStyle.Accent)
        }
    }
    if (linkDialog) LinkSeerrDialog(seerr, userName, l.baseUrl, onDismiss = { linkDialog = false })
    if (urlDialog) {
        var text by remember { mutableStateOf(l.baseUrl.orEmpty()) }
        AlertDialog(
            onDismissRequest = { urlDialog = false },
            title = { Text(tr("Adres van Jellyseerr", "Jellyseerr address")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    nl.haidonovan.haimedia.ui.HaiTextField(text, { text = it }, singleLine = true, label = { Text(tr("Adres", "Address")) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                    Text(tr("Een ander adres verbreekt de koppeling. Leeg = geen Jellyseerr.", "A different address removes the link. Empty = no Jellyseerr."), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                }
            },
            confirmButton = { TextButton(onClick = { scope.launch { seerr.setBaseUrl(text) }; urlDialog = false }) { Text(tr("Opslaan", "Save"), color = HaiColors.Biolicht) } },
            dismissButton = { TextButton(onClick = { urlDialog = false }) { Text(tr("Annuleren", "Cancel")) } },
            containerColor = HaiColors.Diep2, shape = RoundedCornerShape(28.dp),
        )
    }
}

// --- Mijn aanvragen ------------------------------------------------------------------------

data class MyRequest(val request: SeerrRequest, val details: SeerrDetails?, val progress: RequestProgress)

data class MyRequestsState(
    val loading: Boolean = true,
    val linked: Boolean = true,
    val user: SeerrUser? = null,
    val items: List<MyRequest> = emptyList(),
    val error: String? = null,
)

class MyRequestsViewModel(private val seerr: SeerrRepository, private val jellyfin: nl.haidonovan.haimedia.data.JellyfinRepository) : ViewModel() {
    val state = MutableStateFlow(MyRequestsState())

    init {
        viewModelScope.launch {
            seerr.link.map { it.linked }.distinctUntilChanged().collect { linked ->
                state.value = state.value.copy(linked = linked)
                if (linked) load() else state.value = MyRequestsState(loading = false, linked = false)
            }
        }
    }

    fun load() = viewModelScope.launch {
        state.value = state.value.copy(loading = state.value.items.isEmpty(), error = null)
        runCatching {
            val me = seerr.me()
            val reqs = seerr.myRequests(me.id)
            // Titels/posters per aanvraag (de lijst bevat alleen TMDB-id's); in groepjes om de server te sparen
            val details = reqs.chunked(6).flatMap { group ->
                group.map { r -> async { runCatching { seerr.details(r.type, r.tmdbId) }.getOrNull().let { d -> MyRequest(r, d, progress(r, d)) } } }.awaitAll()
            }
            me to details
        }.onSuccess { (me, items) -> state.value = MyRequestsState(loading = false, user = me, items = items) }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                state.value = state.value.copy(loading = false, error = seerrErrorText(it))
            }
    }

    /** Voor een serie die nog niet compleet is ook uitzenddatums en wat er al in Jellyfin staat. */
    private suspend fun progress(r: SeerrRequest, d: SeerrDetails?): RequestProgress {
        val today = java.time.LocalDate.now()
        val open = if (r.type == SeerrMediaType.TV && r.requestStatus != 1 && r.requestStatus != 3) RequestStatus.openSeasons(r, d) else emptyList()
        if (d == null || open.isEmpty() || open.size > 12) return RequestStatus.of(r, d, today)
        val dates = open.mapNotNull { n -> runCatching { n to seerr.airDates(r.tmdbId, n) }.getOrNull() }.toMap()
        val id = Seerr.parseJellyfinId(r.jellyfinId)
        val have = if (id == null) emptyMap() else runCatching { jellyfin.episodeCounts(id) }.getOrNull()
        return RequestStatus.of(r, d, today, dates, have)
    }
}

@Composable
fun MyRequestsScreen(nav: Nav, userName: String) {
    val seerr = rememberSeerr()
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as nl.haidonovan.haimedia.HaiMediaApp
    val vm = viewModel { MyRequestsViewModel(seerr, app.jellyfin) }
    val s by vm.state.collectAsState()
    val link by seerr.link.collectAsState(initial = null)
    var linkDialog by remember { mutableStateOf(false) }
    var issueFor by remember { mutableStateOf<Pair<SeerrRequest, SeerrDetails?>?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Mijn aanvragen", "My requests"))
        when {
            !s.linked -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Niet gekoppeld met Jellyseerr.", "Not linked to Jellyseerr."), color = HaiColors.Nevel)
                PillButton(tr("Koppel Jellyseerr", "Link Jellyseerr"), { linkDialog = true }, icon = Icons.Filled.Link, style = PillStyle.Accent)
            }
            s.loading -> SkeletonRow(wide = true, count = 3)
            s.error != null -> ErrorState(s.error!!, { vm.load() })
            s.items.isEmpty() -> EmptyState(Icons.Filled.Inbox, tr("Nog niets aangevraagd", "Nothing requested yet"), tr("Zoek een film of serie; staat hij er niet, dan vraag je hem aan onder \"Aanvragen\".", "Look for a movie or show in the \"Requests\" tab and request it there."))
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = if (LocalIsTv.current) 48.dp else 20.dp, end = 20.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(s.items.distinctBy { it.request.id }, key = { it.request.id }) { (r, d, p) -> RequestRow(r, d, p, onReport = { issueFor = r to d }) { d?.result?.let { nav.seerrTitle(it) } } }
            }
        }
    }
    if (linkDialog) LinkSeerrDialog(seerr, userName, link?.baseUrl, onDismiss = { linkDialog = false })
    issueFor?.let { (r, d) -> IssueDialog(seerr, r, d) { issueFor = null } }
}

/** Report an issue with an available title: season (shows), what's wrong, explanation → Jellyseerr issue. */
@Composable
private fun IssueDialog(seerr: nl.haidonovan.haimedia.data.SeerrRepository, r: SeerrRequest, d: SeerrDetails?, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val seasons = if (r.type == SeerrMediaType.TV) (d?.seasons?.map { it.number }?.filter { it > 0 }?.takeIf { it.isNotEmpty() } ?: r.seasons) else emptyList()
    var season by remember { mutableStateOf(0) }
    var type by remember { mutableStateOf<nl.haidonovan.haimedia.data.SeerrIssueType?>(null) }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, containerColor = HaiColors.Diep2,
        title = { Column { Text(tr("PROBLEEM MELDEN", "REPORT AN ISSUE"), style = MaterialTheme.typography.labelSmall, color = HaiColors.Biolicht); Text(d?.result?.title ?: "TMDB ${r.tmdbId}") } },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (seasons.isNotEmpty()) {
                    Text(tr("Welk seizoen?", "Which season?"), style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        androidx.compose.material3.FilterChip(season == 0, { season = 0 }, label = { Text(tr("Alle", "All")) })
                        seasons.forEach { n -> androidx.compose.material3.FilterChip(season == n, { season = n }, label = { Text(tr("Seizoen $n", "Season $n")) }) }
                    }
                }
                Text(tr("Wat is er mis?", "What's wrong?"), style = MaterialTheme.typography.titleSmall)
                nl.haidonovan.haimedia.data.SeerrIssueType.entries.forEach { t ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { type = t }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(type == t, { type = t })
                        Text(t.label)
                    }
                }
                nl.haidonovan.haimedia.ui.HaiTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 96.dp), label = { Text(tr("Uitleg", "Explanation")) },
                    placeholder = { Text(tr("Bijvoorbeeld: geen geluid vanaf aflevering 3", "For example: no sound from episode 3 on")) }, singleLine = false)
                error?.let { Text(it, color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = !busy, onClick = {
                when {
                    type == null -> error = tr("Kies wat er mis is", "Pick what's wrong")
                    text.trim().length < 3 -> error = tr("Schrijf kort wat er mis is", "Write briefly what's wrong")
                    else -> { busy = true; error = null
                        scope.launch {
                            runCatching { seerr.reportIssue(r.mediaId, type!!, text, season) }
                                .onSuccess { android.widget.Toast.makeText(context, tr("Gemeld, de beheerder kijkt ernaar", "Reported, the admin will look into it"), android.widget.Toast.LENGTH_LONG).show(); onDismiss() }
                                .onFailure { busy = false; error = it.message ?: it.javaClass.simpleName }
                        }
                    }
                }
            }) { Text(tr("Versturen", "Send")) }
        },
        dismissButton = { androidx.compose.material3.TextButton(enabled = !busy, onClick = onDismiss) { Text(tr("Annuleren", "Cancel")) } },
    )
}

@Composable
private fun RequestRow(r: SeerrRequest, d: SeerrDetails?, p: RequestProgress, onReport: () -> Unit, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    Surface(onClick = onClick, shape = shape, color = HaiColors.Diep, interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().widthIn(max = 760.dp).focusRing(interaction, shape, 1.02f)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(56.dp).aspectRatio(2f / 3f).clip(PosterShape).background(HaiColors.Diep2)) {
                NetImage(Seerr.poster(d?.result?.posterPath, "w185"), Modifier.fillMaxSize())
            }
            Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val meta = listOfNotNull(
                    if (r.type == SeerrMediaType.MOVIE) tr("FILM", "MOVIE") else tr("SERIE", "SHOW"),
                    d?.result?.year,
                    r.seasons.takeIf { it.isNotEmpty() }?.let { s -> if (s.size == 1) "S${s[0]}" else tr("${s.size} seizoenen", "${s.size} seasons") },
                    r.createdAt?.take(10)?.let { formatDate(it) },
                ).joinToString(" · ")
                TitleMeta(d?.result?.title ?: "TMDB ${r.tmdbId}", meta)
                RequestStatusBadge(p)
                p.fraction?.let { androidx.compose.material3.LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = HaiColors.Biolicht, trackColor = HaiColors.Diep2) }
                p.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel) }
                if (r.copy(mediaStatus = RequestStatus.asked(r, d)).canReportIssue) androidx.compose.material3.TextButton(onClick = onReport, contentPadding = PaddingValues(0.dp)) {
                    androidx.compose.material3.Icon(Icons.Filled.ReportProblem, null, Modifier.size(16.dp), tint = androidx.compose.ui.graphics.Color(0xFFF5B94A))
                    Text(tr(" Probleem melden", " Report an issue"), style = MaterialTheme.typography.labelMedium, color = HaiColors.Schuim)
                }
            }
        }
    }
}

@Composable
private fun RequestStatusBadge(p: RequestProgress) {
    val color = when (p.state) {
        RequestState.READY, RequestState.UP_TO_DATE, RequestState.PARTLY -> HaiColors.Biolicht
        RequestState.DECLINED, RequestState.FAILED, RequestState.NOT_FOUND, RequestState.REMOVED -> HaiColors.Koraal
        else -> HaiColors.Getij
    }
    Text(p.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = HaiColors.Abyss,
        modifier = Modifier.background(color, androidx.compose.foundation.shape.CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** "2026-11-24" → "24-11-2026". */
private fun formatDate(iso: String): String {
    val p = iso.split('-')
    return if (p.size == 3) "${p[2]}-${p[1]}-${p[0]}" else iso
}
