package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.i18n.dec
import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.BrowseSource
import nl.haidonovan.haimedia.data.Seerr
import nl.haidonovan.haimedia.data.SeerrAuthException
import nl.haidonovan.haimedia.data.SeerrCast
import nl.haidonovan.haimedia.data.SeerrDetails
import nl.haidonovan.haimedia.data.SeerrExplore
import nl.haidonovan.haimedia.data.SeerrMediaType
import nl.haidonovan.haimedia.data.SeerrRatings
import nl.haidonovan.haimedia.data.SeerrRepository
import nl.haidonovan.haimedia.data.SeerrResult
import nl.haidonovan.haimedia.data.SeerrStatus
import nl.haidonovan.haimedia.data.SeerrUser
import nl.haidonovan.haimedia.data.WatchProvider
import nl.haidonovan.haimedia.data.WatchProviders
import nl.haidonovan.haimedia.ui.FullScreenError
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiFonts
import nl.haidonovan.haimedia.ui.InfoChip
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.tvAutoFocus
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.PosterShape
import nl.haidonovan.haimedia.ui.formatMinutes
import nl.haidonovan.haimedia.ui.shimmer

/** Laatst getikte kaarten, zodat de titelpagina meteen titel en poster kan tonen terwijl de details laden. */
object SeerrPreview {
    private val map = java.util.concurrent.ConcurrentHashMap<String, SeerrResult>()
    fun put(r: SeerrResult) { if (map.size > 200) map.clear(); map[r.key] = r }
    fun get(type: SeerrMediaType, id: Int): SeerrResult? = map["${type.api}-$id"]
}

data class TitleState(
    val details: SeerrDetails? = null,
    val ratings: SeerrRatings = SeerrRatings(),
    val more: List<SeerrResult> = emptyList(),
    val user: SeerrUser? = null,
    val error: String? = null,
    val needLink: Boolean = false,
)

class SeerrTitleViewModel(private val seerr: SeerrRepository, val type: SeerrMediaType, val id: Int) : ViewModel() {
    val state = MutableStateFlow(TitleState())

    init { load() }

    fun load(fresh: Boolean = false) {
        viewModelScope.launch {
            runCatching { seerr.title(type, id, fresh) }
                .onSuccess { d -> state.value = state.value.copy(details = d, error = null) }
                .onFailure {
                    if (it is CancellationException) throw it
                    state.value = state.value.copy(error = seerrErrorText(it), needLink = it is SeerrAuthException)
                }
        }
        if (fresh) return
        viewModelScope.launch { runCatching { seerr.ratings(type, id) }.onSuccess { r -> state.value = state.value.copy(ratings = r) } }
        viewModelScope.launch { runCatching { seerr.moreLike(type, id) }.onSuccess { m -> state.value = state.value.copy(more = m.filter { it.tmdbId != id }.take(20)) } }
        viewModelScope.launch { runCatching { seerr.meCached() }.onSuccess { u -> state.value = state.value.copy(user = u) } }
    }

    suspend fun reload() {
        runCatching { seerr.title(type, id, fresh = true) }.onSuccess { d -> state.value = state.value.copy(details = d) }
    }
}

/**
 * Titelpagina voor een Jellyseerr-titel (Aanvragen): backdrop, poster, gegevens, beoordelingen, aanvragen (of openen
 * als hij er al is), trailer, waar te zien in Nederland, cast en "Meer zoals dit".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeerrTitleScreen(nav: Nav, type: SeerrMediaType, tmdbId: Int, userName: String) {
    val seerr = rememberSeerr()
    val vm = viewModel(key = "seerr-${type.api}-$tmdbId") { SeerrTitleViewModel(seerr, type, tmdbId) }
    val s by vm.state.collectAsState()
    val overrides by seerr.statusOverrides.collectAsState()
    val link by seerr.link.collectAsState(initial = null)
    var linkDialog by remember { mutableStateOf(false) }
    val preview = remember(type, tmdbId) { SeerrPreview.get(type, tmdbId) }
    val d = s.details
    val r: SeerrResult? = d?.result ?: preview
    val tv = LocalIsTv.current
    val side = if (tv) 48.dp else 20.dp

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        when {
            r == null && s.error != null -> FullScreenError(s.error!!) { if (s.needLink) linkDialog = true else vm.load() }
            r == null -> TitleSkeleton()
            else -> {
                val status = overrides[r.key]?.takeIf { d == null || it.code > d.result.status.code } ?: r.status
                Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().padding(bottom = 32.dp)) {
                    Hero(r)
                    // Poster + kop
                    Row(Modifier.padding(horizontal = side).offset(y = (-48).dp), verticalAlignment = Alignment.Bottom) {
                        Box(Modifier.width(if (tv) 150.dp else 108.dp).aspectRatio(2f / 3f).clip(PosterShape).background(HaiColors.Diep2)) {
                            NetImage(Seerr.poster(r.posterPath), Modifier.fillMaxSize(), placeholderUrl = Seerr.poster(r.posterPath))
                        }
                        Column(Modifier.padding(start = 16.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(r.title, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = HaiFonts.Display), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(metaLine(r, d), style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel, maxLines = 2)
                            if (status.label != null) StatusBadge(status)
                        }
                    }
                    Column(Modifier.offset(y = (-32).dp).padding(horizontal = side).widthIn(max = 760.dp).tvAutoFocus(d != null), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Ratings(s.ratings, r.rating)
                        // Staat hij al (deels) in Jellyfin: openen in de app
                        val jf = if (status == SeerrStatus.AVAILABLE || status == SeerrStatus.PARTIAL) Seerr.parseJellyfinId(r.jellyfinId) else null
                        if (jf != null) PillButton(tr("Openen in Hai Media", "Open in Hai Media"), { nav.open(jf, origin = "seerr") },
                            icon = Icons.Filled.PlayArrow, style = PillStyle.Accent, modifier = Modifier.fillMaxWidth())
                        RequestControls(
                            seerr, r, d, s.user,
                            onStatus = { st -> seerr.setStatus(r.key, st) },
                            onNeedLink = { linkDialog = true },
                            onReload = { vm.reload() },
                            initialStatus = status,
                        )
                        d?.tagline?.let { Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic), color = HaiColors.Nevel) }
                        r.overview?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Schuim.copy(alpha = 0.9f)) }
                        if (d?.collectionId != null) PillButton(
                            tr("Collectie: ${d.collectionName ?: ""}", "Collection: ${d.collectionName ?: ""}"),
                            { nav.seerrBrowse(BrowseSource.Collection(d.collectionId), d.collectionName ?: "") },
                            icon = Icons.Filled.Collections, style = PillStyle.Tonal,
                        )
                    }
                    if (d?.trailerKey != null) {
                        ExploreRowHeader(tr("KIJK ALVAST", "SNEAK PEEK"), tr("Trailer", "Trailer"), onSeeAll = null)
                        TrailerSection(d.trailerKey, r.title, Modifier.padding(horizontal = side).widthIn(max = 760.dp))
                    }
                    if (d != null) {
                        ExploreRowHeader(tr("WAAR TE ZIEN", "WHERE TO WATCH"), tr("In ${SeerrExplore.countryName()}", "In ${SeerrExplore.countryName()}"), onSeeAll = null)
                        Providers(d.providersNl, Modifier.padding(horizontal = side))
                    }
                    if (!d?.cast.isNullOrEmpty()) ExploreRow(tr("CAST", "CAST"), tr("Met", "Starring"), onSeeAll = null) {
                        items(d.cast.distinctBy { "cast-${it.id}-${it.character}" }, key = { "cast-${it.id}-${it.character}" }) { CastCard(it) }
                    }
                    if (s.more.isNotEmpty()) ExploreRow(tr("MEER ZOALS DIT", "MORE LIKE THIS"), tr("Ook interessant", "You might also like"),
                        onSeeAll = { nav.seerrBrowse(BrowseSource.Recommendations(type, tmdbId), tr("Meer zoals ${r.title}", "More like ${r.title}")) }) {
                        items(s.more.distinctBy { it.key }, key = { it.key }) { m ->
                            SeerrCard(m, overrides[m.key] ?: m.status) {
                                val mjf = m.jellyfinUuid
                                if (mjf != null) nav.open(mjf, origin = "seerr") else nav.seerrTitle(m)
                            }
                        }
                    }
                    s.error?.let { Text(it, color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(side)) }
                }
            }
        }
        // Rustige strook achter de statusbalk, zodat tekst er bij het scrollen niet onder doorloopt
        // (verschijnt pas na het scrollen; bovenaan staat de backdrop vrij)
        if (!tv) Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars)
            .graphicsLayer { alpha = (scroll.value / 400f).coerceIn(0f, 1f) }
            .background(HaiColors.Abyss.copy(alpha = 0.92f)))
        if (!tv) IconButton(
            onClick = { nav.back() },
            modifier = Modifier.statusBarsPadding().padding(8.dp).background(HaiColors.Abyss.copy(alpha = 0.5f), CircleShape),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Terug", "Back"), tint = HaiColors.Schuim) }
    }
    if (linkDialog) LinkSeerrDialog(seerr, userName, link?.baseUrl, onDismiss = { linkDialog = false }, onLinked = { vm.load(fresh = true) })
}

private fun metaLine(r: SeerrResult, d: SeerrDetails?): String = listOfNotNull(
    if (r.type == SeerrMediaType.MOVIE) tr("FILM", "MOVIE") else tr("SERIE", "SHOW"),
    r.year,
    d?.runtimeMin?.let { if (r.type == SeerrMediaType.TV) tr("$it min/afl.", "$it min/ep.") else formatMinutes(it) },
    d?.genres?.take(3)?.joinToString(", ")?.takeIf { it.isNotBlank() },
    d?.networks?.firstOrNull(),
).joinToString(" · ")

@Composable
private fun Hero(r: SeerrResult) {
    // TV: a lower backdrop, so the title and buttons are on screen without scrolling
    val shape = if (LocalIsTv.current) Modifier.fillMaxWidth().height(380.dp) else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
    Box(shape.background(HaiColors.Diep)) {
        NetImage(Seerr.backdrop(r.backdropPath, "w1280"), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, HaiColors.Abyss))))
    }
}

@Composable
private fun TitleSkeleton() {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).shimmer(RoundedCornerShape(0.dp)))
        Spacer(Modifier.height(20.dp))
        Box(Modifier.padding(horizontal = 20.dp).width(220.dp).height(30.dp).shimmer(RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(14.dp))
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(14.dp).shimmer(RoundedCornerShape(6.dp)))
    }
}

/** RT (critici + publiek), IMDb en TMDB als Mono-chips; niets als er niets is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Ratings(r: SeerrRatings, tmdb: Double?) {
    val chips = listOfNotNull(
        r.rtCritics?.let { (if (r.rotten) tr("RT rot ", "RT rotten ") else "RT ") + "$it%" },
        r.rtAudience?.let { tr("Publiek $it%", "Audience $it%") },
        r.imdb?.let { "IMDb ${dec(it)}" },
        tmdb?.takeIf { r.imdb == null }?.let { "TMDB ${dec(Math.round(it * 10) / 10.0)}" },
    )
    if (chips.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { chips.forEach { InfoChip(it) } }
}

/** Streamingdiensten met logo en naam; leeg = "Niet te streamen in Nederland", plus huren/kopen als regel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Providers(p: WatchProviders, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (p.stream.isEmpty()) Text(tr("Niet te streamen in ${SeerrExplore.countryName()}.", "Not streaming in ${SeerrExplore.countryName()}."), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { p.stream.forEach { ProviderChip(it) } }
        val other = p.rentOrBuy
        if (other.isNotEmpty()) Text(tr("Huren of kopen: ", "Rent or buy: ") + other.take(5).joinToString(", ") { it.name },
            style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        Text(tr("Bron: JustWatch via TMDB", "Source: JustWatch via TMDB"), style = MaterialTheme.typography.labelSmall, color = HaiColors.TextMuted)
    }
}

@Composable
private fun ProviderChip(p: WatchProvider) {
    Row(Modifier.background(HaiColors.Diep2, RoundedCornerShape(14.dp)).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(HaiColors.Diep)) {
            NetImage(SeerrExplore.logo(p.logoPath), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(p.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 10.dp), maxLines = 1)
    }
}

@Composable
private fun CastCard(c: SeerrCast) {
    Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(HaiColors.Diep2), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Person, null, tint = HaiColors.Outline)
            NetImage(SeerrExplore.profile(c.profilePath), Modifier.fillMaxSize())
        }
        Text(c.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        c.character?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}
