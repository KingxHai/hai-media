package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.data.Seerr
import nl.haidonovan.haimedia.data.SeerrAuthException
import nl.haidonovan.haimedia.data.SeerrDetails
import nl.haidonovan.haimedia.data.SeerrHttpException
import nl.haidonovan.haimedia.data.SeerrMediaType
import nl.haidonovan.haimedia.data.SeerrRepository
import nl.haidonovan.haimedia.data.SeerrResult
import nl.haidonovan.haimedia.data.SeerrStatus
import nl.haidonovan.haimedia.data.SeerrUser
import nl.haidonovan.haimedia.ui.EmptyRowHint
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiFonts
import nl.haidonovan.haimedia.ui.InfoChip
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.PosterShape
import nl.haidonovan.haimedia.ui.SectionHeader
import nl.haidonovan.haimedia.ui.SelectPill
import nl.haidonovan.haimedia.ui.SkeletonRow
import nl.haidonovan.haimedia.ui.cardWidth
import nl.haidonovan.haimedia.ui.focusRing

/** De gedeelde [SeerrRepository] (leeft in [HaiMediaApp]). */
@Composable
fun rememberSeerr(): SeerrRepository {
    val ctx = LocalContext.current
    return remember { (ctx.applicationContext as HaiMediaApp).seerr }
}

/** Seerr-deel van de zoekstatus. */
data class SeerrSearchState(
    val linked: Boolean = false,
    val busy: Boolean = false,
    val results: List<SeerrResult>? = null,
    val error: String? = null,
    val user: SeerrUser? = null,
)

/** Leesbare tekst bij een fout uit [SeerrRepository]. */
fun seerrErrorText(t: Throwable): String = when (t) {
    is SeerrAuthException -> tr("Koppeling met Jellyseerr verlopen. Koppel opnieuw.", "Jellyseerr link expired. Link again.")
    is nl.haidonovan.haimedia.data.SeerrNotConfiguredException -> tr("Vul eerst het adres van je Jellyseerr in.", "Enter your Jellyseerr address first.")
    is SeerrHttpException -> t.serverMessage ?: tr("Jellyseerr gaf HTTP ${t.status}", "Jellyseerr returned HTTP ${t.status}")
    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> tr("Jellyseerr is niet bereikbaar", "Can't reach Jellyseerr")
    else -> t.message ?: tr("Er ging iets mis met Jellyseerr", "Something went wrong with Jellyseerr")
}

private fun SeerrResult.metaLine(): String = listOfNotNull(
    if (type == SeerrMediaType.MOVIE) tr("FILM", "MOVIE") else tr("SERIE", "SHOW"),
    year,
    rating?.let { "★ " + "%.1f".format(java.util.Locale.forLanguageTag("nl"), it) },
).joinToString(" · ")

// --- Zoeken: sectie "Aanvragen" ------------------------------------------------------------

/**
 * Onder de Jellyfin-resultaten: titels uit Jellyseerr die je kunt aanvragen.
 * Niet gekoppeld → een kaartje "Koppel Jellyseerr".
 */
fun LazyListScope.seerrSection(
    s: SeerrSearchState,
    query: String,
    statusOverride: Map<String, SeerrStatus>,
    onLink: () -> Unit,
    onOpen: (SeerrResult) -> Unit,
    onRetry: () -> Unit,
) {
    item(key = "seerr") {
        Column(Modifier.padding(top = 14.dp, bottom = 10.dp)) {
            SectionHeader(tr("Aanvragen", "Request"))
            when {
                !s.linked -> LinkPromptCard(onLink)
                s.busy && s.results == null -> SkeletonRow(wide = false, count = 4)
                s.error != null -> Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.error, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Koraal)
                    PillButton(tr("Opnieuw proberen", "Try again"), onRetry, style = PillStyle.Tonal)
                }
                s.results.isNullOrEmpty() -> EmptyRowHint(tr("Niets nieuws om aan te vragen voor \"$query\". Wat al in je bibliotheek staat, zie je hierboven.", "Nothing new to request for \"$query\"."))
                else -> LazyRow(
                    contentPadding = PaddingValues(horizontal = if (LocalIsTv.current) 48.dp else 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(s.results.distinctBy { it.key }, key = { it.key }) { r -> SeerrCard(r, statusOverride[r.key] ?: r.status) { onOpen(r) } }
                }
            }
        }
    }
}

@Composable
private fun LinkPromptCard(onLink: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = HaiColors.Diep.copy(alpha = 0.8f), modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Staat het er niet tussen? Vraag het aan via Jellyseerr.", "Not listed? Request it via Jellyseerr."), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
            PillButton(tr("Koppel Jellyseerr", "Link Jellyseerr"), onLink, icon = Icons.Filled.Link, style = PillStyle.Accent)
        }
    }
}

/** Poster 2:3 (16 dp) met statusbadge, Bricolage-titel en Mono-meta; zelfde focus als de andere kaarten. */
@Composable
fun SeerrCard(r: SeerrResult, status: SeerrStatus, width: Dp? = null, badge: String? = null, fill: Boolean = false,
              badgeColor: androidx.compose.ui.graphics.Color = HaiColors.Biolicht, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val w = width ?: cardWidth(false, LocalIsTv.current)
    Column(if (fill) Modifier.fillMaxWidth() else Modifier.width(w)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .focusRing(interaction, PosterShape)
                .clip(PosterShape)
                .background(HaiColors.Diep)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics { contentDescription = listOfNotNull(r.title, r.year, status.label, if (status.requestable) tr("aanvragen", "request") else null).joinToString(", ") },
        ) {
            Icon(Icons.Filled.Movie, null, Modifier.align(Alignment.Center).size(32.dp), tint = HaiColors.Outline)
            NetImage(Seerr.poster(r.posterPath), Modifier.fillMaxSize())
            if (badge != null) Text(badge, style = MaterialTheme.typography.labelSmall,
                color = if (badgeColor.luminance() > 0.5f) HaiColors.Abyss else androidx.compose.ui.graphics.Color.White, maxLines = 1,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(badgeColor, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
            else StatusBadge(status, Modifier.align(Alignment.TopStart).padding(8.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = HaiFonts.Display), color = HaiColors.Schuim,
            modifier = Modifier.padding(horizontal = 2.dp))
        Text(r.metaLine(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

/** Kleine Mono-badge: Biolicht = (deels) beschikbaar, Getij = aangevraagd/onderweg, Koraal = geblokkeerd. */
@Composable
fun StatusBadge(status: SeerrStatus, modifier: Modifier = Modifier) {
    // Korte tekst op kaarten (lange labels vallen weg op een poster)
    val label = when (status) { SeerrStatus.PROCESSING -> tr("Onderweg", "On its way"); SeerrStatus.PARTIAL -> tr("Deels", "Partly"); else -> status.label } ?: return
    val color = when (status) {
        SeerrStatus.AVAILABLE, SeerrStatus.PARTIAL -> HaiColors.Biolicht
        SeerrStatus.BLOCKED -> HaiColors.Koraal
        else -> HaiColors.Getij
    }
    Text(
        label.uppercase(), style = MaterialTheme.typography.labelSmall, color = HaiColors.Abyss, maxLines = 1, softWrap = false,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = modifier.background(color, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

// --- Koppelen ------------------------------------------------------------------------------

/**
 * Korte dialoog: adres van Jellyseerr/Overseerr + Jellyfin-gegevens → Seerr-login. Alleen de cookie wordt bewaard.
 * Zonder bewaard adres zoekt de dialoog eerst zelf naast de Jellyfin-server ([SeerrRepository.detect]) en vult
 * het gevonden adres in. Het adres wordt gecontroleerd (draait daar echt een Seerr?) voordat er een wachtwoord heen gaat.
 */
@Composable
fun LinkSeerrDialog(seerr: SeerrRepository, defaultUser: String, baseUrl: String?, onDismiss: () -> Unit, onLinked: () -> Unit = {}) {
    val ctx = LocalContext.current
    var address by remember { mutableStateOf(baseUrl.orEmpty()) }
    var user by remember { mutableStateOf(defaultUser) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var detecting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        if (baseUrl != null) return@LaunchedEffect
        val jf = (ctx.applicationContext as HaiMediaApp).session.current()?.serverUrl ?: return@LaunchedEffect
        detecting = true
        val found = runCatching { seerr.detect(jf) }.getOrNull()
        detecting = false
        if (found != null && address.isBlank()) address = found
    }
    fun go() {
        if (busy || user.isBlank()) return
        if (address.isBlank()) { error = tr("Vul het adres van je Jellyseerr in.", "Enter your Jellyseerr address."); return }
        busy = true; error = null
        scope.launch {
            runCatching {
                val url = seerr.checkServer(address)
                seerr.setBaseUrl(url)
                seerr.login(user.trim(), pass)
            }
                .onSuccess { pass = ""; onLinked(); onDismiss() }
                .onFailure { if (it is CancellationException) throw it; error = seerrErrorText(it) }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(tr("Koppel Jellyseerr", "Link Jellyseerr")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Adres van je Jellyseerr (of Overseerr) en je Jellyfin-gegevens. Hai Media bewaart alleen de sessie, niet je wachtwoord.", "Your Jellyseerr (or Overseerr) address and your Jellyfin details. Hai Media only keeps the session, not your password."),
                    style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
                nl.haidonovan.haimedia.ui.HaiTextField(address, { address = it }, label = { Text(tr("Adres", "Address")) }, singleLine = true,
                    placeholder = { Text(tr("aanvragen.voorbeeld.nl", "requests.example.com")) },
                    supportingText = if (detecting) ({ Text(tr("Zoeken naast je Jellyfin-server…", "Looking next to your Jellyfin server…")) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next))
                nl.haidonovan.haimedia.ui.HaiTextField(user, { user = it }, label = { Text(tr("Gebruikersnaam", "Username")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next))
                nl.haidonovan.haimedia.ui.HaiTextField(pass, { pass = it }, label = { Text(tr("Wachtwoord", "Password")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() }))
                error?.let { Text(it, color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { go() }, enabled = !busy && user.isNotBlank() && address.isNotBlank()) {
                if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                Text(tr("Koppelen", "Link"), color = HaiColors.Biolicht)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(tr("Annuleren", "Cancel")) } },
        containerColor = HaiColors.Diep2,
        shape = RoundedCornerShape(28.dp),
    )
}

// --- Aanvragen (titelpagina) ----------------------------------------------------------------

/**
 * Aanvraagdeel van de titelpagina: statusbadge, voor series de seizoenkeuze (alle of losse seizoenen) en de
 * Biolicht-knop "Aanvragen" (rechten zoals Seerr ze geeft). [details] null = nog aan het laden.
 * [onStatus] krijgt de nieuwe status na een geslaagde aanvraag; [onReload] haalt de details vers op.
 * Let op: de knop doet een echte POST /api/v1/request (met auto-approve start dat meteen een download).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RequestControls(
    seerr: SeerrRepository,
    result: SeerrResult,
    details: SeerrDetails?,
    user: SeerrUser?,
    onStatus: (SeerrStatus) -> Unit,
    onNeedLink: () -> Unit,
    onReload: suspend () -> Unit,
    modifier: Modifier = Modifier,
    initialStatus: SeerrStatus = result.status,
) {
    val scope = rememberCoroutineScope()
    var status by remember(result.key, initialStatus) { mutableStateOf(initialStatus) }
    var allSeasons by remember(result.key) { mutableStateOf(true) }
    var picked by remember(result.key) { mutableStateOf(setOf<Int>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember(result.key) { mutableStateOf(false) }
    LaunchedEffect(details) { if (!done && details != null) status = details.result.status.takeIf { it != SeerrStatus.UNKNOWN } ?: initialStatus }

    val seasons = details?.seasons.orEmpty()
    val isTv = result.type == SeerrMediaType.TV
    val canRequest = user == null || Seerr.canRequest(user.permissions, result.type)
    val choice = if (isTv) Seerr.seasonChoice(allSeasons, picked, seasons) else null
    // Series: wat telt is of er nog seizoenen open zijn (de totaalstatus kan 'Aangevraagd' zijn terwijl S3 nog open is)
    val requestable = if (isTv) details != null && choice != null else status.requestable

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isTv) {
            Text(tr("Seizoenen", "Seasons"), style = MaterialTheme.typography.titleMedium)
            when {
                details == null -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                seasons.isEmpty() -> Text(tr("Geen seizoeninformatie.", "No season information."), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    val open = seasons.filter { it.requestable }
                    if (open.isNotEmpty() && canRequest && !done) SelectPill(tr("Alle seizoenen", "All seasons"), allSeasons, { allSeasons = true; picked = emptySet() })
                    seasons.forEach { s ->
                        if (s.requestable && canRequest && !done) {
                            val sel = !allSeasons && s.number in picked
                            SelectPill("S${s.number}", sel || allSeasons, {
                                if (allSeasons) { allSeasons = false; picked = setOf(s.number) }
                                else picked = if (s.number in picked) picked - s.number else picked + s.number
                            }, leading = if (sel) Icons.Filled.Check else null)
                        } else {
                            InfoChip("S${s.number} · ${s.status.label ?: tr("open", "open")}")
                        }
                    }
                }
            }
        }

        error?.let { Text(it, color = HaiColors.Koraal, style = MaterialTheme.typography.bodyMedium) }
        val askNotify = rememberAskRequestNotifications()
        when {
            done -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Check, null, tint = HaiColors.Biolicht)
                Text(tr("Aangevraagd. Je krijgt een melding zodra het in je bibliotheek staat.", "Requested. You'll get a notification once it's in your library."), Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = HaiColors.Biolicht)
            }
            !canRequest -> Text(tr("Je Jellyseerr-account mag geen ${if (isTv) "series" else "films"} aanvragen.", "Your Jellyseerr account isn't allowed to request ${if (isTv) "shows" else "movies"}."),
                style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
            status == SeerrStatus.AVAILABLE -> Unit // de pagina toont dan "Openen in Hai Media"
            isTv && details != null && seasons.isNotEmpty() && seasons.none { it.requestable } -> Text(
                tr("Alle seizoenen zijn al aangevraagd of beschikbaar.", "All seasons are already requested or available."), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
            !status.requestable && !isTv -> Text(
                if (status == SeerrStatus.BLOCKED) tr("Deze titel kan niet aangevraagd worden.", "This title can't be requested.") else tr("Al aangevraagd.", "Already requested."),
                style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
            else -> PillButton(
                if (busy) tr("Bezig…", "Working…") else tr("Aanvragen", "Request"),
                onClick = {
                    if (busy || !requestable) return@PillButton
                    busy = true; error = null
                    scope.launch {
                        runCatching { seerr.request(result.type, result.tmdbId, choice ?: nl.haidonovan.haimedia.data.SeasonChoice.All) }
                            .onSuccess { st -> status = st; done = true; onStatus(st); runCatching { onReload() }; runCatching { askNotify() } }
                            .onFailure {
                                if (it is CancellationException) throw it
                                if (it is SeerrAuthException) onNeedLink()
                                error = seerrErrorText(it)
                            }
                        busy = false
                    }
                },
                icon = Icons.Filled.AddCircleOutline, style = PillStyle.Accent, enabled = requestable && !busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (isTv && !done && canRequest && details != null && choice == null && seasons.any { it.requestable })
            Text(tr("Kies minstens één seizoen.", "Pick at least one season."), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
    }
}


/** Kleine helper voor rijen in instellingen/lijsten: Mono-meta onder een titel. */
@Composable
internal fun TitleMeta(title: String, meta: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
        Text(meta, style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel, maxLines = 1, modifier = Modifier.offset(y = 2.dp))
    }
}
