package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Build
import androidx.compose.ui.text.font.FontWeight
import nl.haidonovan.haimedia.i18n.plural
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.outlined.AutoDelete as AutoDeleteOutlined
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.ui.diepte.LocalLowEnd
import nl.haidonovan.haimedia.ui.diepte.LocalReduceMotion
import nl.haidonovan.haimedia.ui.diepte.Waterline
import nl.haidonovan.haimedia.ui.diepte.contentTint
import nl.haidonovan.haimedia.ui.diepte.DiveOrigin
import nl.haidonovan.haimedia.ui.diepte.diveImage
import nl.haidonovan.haimedia.ui.diepte.diveReveal
import nl.haidonovan.haimedia.ui.diepte.rememberAccent
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PersonKind
import java.util.UUID
import androidx.compose.runtime.rememberCoroutineScope
import nl.haidonovan.haimedia.player.SeriesTracks

data class DetailState(
    val item: BaseItemDto? = null,
    val error: String? = null,
    val seasons: List<BaseItemDto> = emptyList(),
    val season: BaseItemDto? = null,
    val episodes: List<BaseItemDto> = emptyList(),
    val episodesLoading: Boolean = false,
    val nextEpisode: BaseItemDto? = null,
    val nextLoaded: Boolean = false,
    val children: List<BaseItemDto> = emptyList(),
    val similar: List<BaseItemDto> = emptyList(),
    /** Serie: één aflevering met streams, om de talen voor de seriekeuze te tonen. */
    val trackSample: BaseItemDto? = null,
)

class DetailViewModel(private val repo: LibraryRepository, private val id: UUID) : ViewModel() {
    private fun initial() = PreviewCache.get(id).let { DetailState(item = it, nextLoaded = it != null && it.type != BaseItemKind.SERIES) }
    val state = MutableStateFlow(initial())

    init { load(first = true) }

    fun load(first: Boolean = false) = viewModelScope.launch {
        if (first && state.value.item == null) state.value = initial()
        runCatching {
            val item = repo.item(id)
            state.value = state.value.copy(item = item, error = null, nextLoaded = item.type != BaseItemKind.SERIES)
            coroutineScope {
                val similar = if (item.type in listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES) && first)
                    async { runCatching { repo.similar(id) }.getOrDefault(emptyList()) } else null
                when (item.type) {
                    BaseItemKind.SERIES -> {
                        val seasons = async { repo.seasons(id) }
                        val next = async { repo.nextEpisode(id) }
                        val ss = seasons.await(); val n = next.await()
                        val current = state.value.season?.let { c -> ss.firstOrNull { it.id == c.id } }
                            ?: ss.firstOrNull { it.id == n?.seasonId }
                            ?: ss.firstOrNull { (it.indexNumber ?: 0) > 0 } ?: ss.firstOrNull()
                        state.value = state.value.copy(seasons = ss, nextEpisode = n, season = current, nextLoaded = true)
                        current?.let { loadEpisodes(it, quiet = !first) }
                        (n ?: state.value.episodes.firstOrNull())?.let { ep ->
                            runCatching { repo.item(ep.id) }.getOrNull()?.let { state.value = state.value.copy(trackSample = it) }
                        }
                    }
                    BaseItemKind.SEASON -> item.seriesId?.let { sid ->
                        state.value = state.value.copy(episodes = repo.episodes(sid, item.id))
                    }
                    BaseItemKind.EPISODE -> item.seriesId?.let { sid ->
                        state.value = state.value.copy(episodes = runCatching { repo.episodes(sid, item.seasonId) }.getOrDefault(emptyList()))
                    }
                    BaseItemKind.MOVIE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO, BaseItemKind.TRAILER -> Unit
                    else -> state.value = state.value.copy(children = runCatching { repo.children(id) }.getOrDefault(emptyList()))
                }
                similar?.let { state.value = state.value.copy(similar = it.await()) }
            }
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            if (state.value.item == null) state.value = state.value.copy(error = it.message ?: tr("Laden mislukt", "Loading failed"))
            state.value = state.value.copy(nextLoaded = true)
        }
    }

    fun selectSeason(season: BaseItemDto) {
        state.value = state.value.copy(season = season)
        viewModelScope.launch { loadEpisodes(season) }
    }

    private suspend fun loadEpisodes(season: BaseItemDto, quiet: Boolean = false) {
        if (!quiet) state.value = state.value.copy(episodesLoading = true, episodes = emptyList())
        val eps = runCatching { repo.episodes(id, season.id) }.getOrDefault(emptyList())
        if (state.value.season?.id == season.id) state.value = state.value.copy(episodes = eps, episodesLoading = false)
    }

    fun toggleFavorite() {
        val item = state.value.item ?: return
        val fav = item.userData?.isFavorite != true
        viewModelScope.launch {
            runCatching { repo.setFavorite(item.id, fav) }.onSuccess { ud -> state.value = state.value.copy(item = state.value.item?.copy(userData = ud)) }
        }
    }

    fun togglePlayed() {
        val item = state.value.item ?: return
        val played = item.userData?.played != true
        viewModelScope.launch {
            runCatching { repo.setPlayed(item.id, played) }.onSuccess { ud ->
                state.value = state.value.copy(item = state.value.item?.copy(userData = ud))
                if (item.type == BaseItemKind.SERIES || item.type == BaseItemKind.SEASON) load()
            }
        }
    }
}

/** Wat de grote Play-knop doet (of null als er niets af te spelen valt). */
private data class PlayAction(val label: String, val sub: String?, val id: UUID, val startMs: Long)

private fun playAction(item: BaseItemDto, s: DetailState): PlayAction? {
    fun of(ep: BaseItemDto, prefix: String? = null): PlayAction {
        val r = ep.resumeMs()
        val code = prefix ?: episodeCode(ep)
        return if (r > 0) PlayAction(tr("Verder", "Resume"), listOfNotNull(code, tr("vanaf ${formatMs(r)}", "from ${formatMs(r)}")).joinToString(" · "), ep.id, r)
        else PlayAction(tr("Afspelen", "Play"), code ?: ep.runTimeTicks?.takeIf { it > 0 }?.let { formatRuntime(it) }, ep.id, 0)
    }
    return when {
        item.isPlayable() -> of(item, if (item.type == BaseItemKind.EPISODE) null else "")
            .let { if (it.sub.isNullOrEmpty()) it.copy(sub = item.runTimeTicks?.takeIf { t -> t > 0 }?.let { t -> formatRuntime(t) }) else it }
        item.type == BaseItemKind.SERIES && s.nextEpisode != null -> of(s.nextEpisode)
        // Geen "volgende" van de server (alles gezien of niets begonnen): eerste ongeziene in het seizoen, anders de eerste
        item.type == BaseItemKind.SERIES && s.nextLoaded && s.episodes.isNotEmpty() ->
            s.episodes.firstOrNull { it.userData?.played != true }?.let { of(it) } ?: of(s.episodes.first(), episodeCode(s.episodes.first()))
        item.type == BaseItemKind.SEASON && s.episodes.isNotEmpty() -> of(s.episodes.firstOrNull { it.userData?.played != true } ?: s.episodes.first())
        else -> null
    }
}

/**
 * Detailpagina: de laag onder de stroom. Backdrop vult ~65% en vloeit over in de inhoudskleur,
 * titel in Bricolage, druppel-Play in Biolicht, Samen / + Lijst, synopsis, kwaliteit, signaalpad,
 * seizoenen als eilandjes, afleveringen met waterlijn, cast en "Meer zoals dit".
 * [autoPlay] = lang-druk-duik: na het groeien van het beeld meteen afspelen.
 */
@Composable
fun DetailScreen(repo: LibraryRepository, id: UUID, nav: Nav, autoPlay: Boolean = false) {
    val vm = viewModel(key = "detail-$id") { DetailViewModel(repo, id) }
    val s by vm.state.collectAsState()
    val first = remember { booleanArrayOf(true) }
    LifecycleResumeEffect(Unit) {
        if (first[0]) first[0] = false else vm.load()
        onPauseOrDispose { }
    }

    // Duik door: één keer, nadat het beeld is uitgegroeid
    var autoDone by rememberSaveable(id) { mutableStateOf(!autoPlay) }
    val reduce = LocalReduceMotion.current
    val item = s.item
    if (!autoDone && item != null && s.nextLoaded) LaunchedEffect(item.id) {
        delay(if (reduce) 0 else 480)
        autoDone = true
        val a = playAction(item, s)
        if (a != null) nav.play(a.id, a.startMs)
    }

    when {
        item == null && s.error != null -> Box(Modifier.fillMaxSize()) {
            FullScreenError(s.error!!) { vm.load(first = true) }
            BackButton(nav)
        }
        item == null -> DetailSkeleton(id)
        else -> DetailContent(item, s, vm, nav)
    }
}

@Composable
private fun BackButton(nav: Nav) {
    if (LocalIsTv.current) return
    IconButton(
        onClick = { nav.back() },
        modifier = Modifier.statusBarsPadding().padding(8.dp).background(HaiColors.Abyss.copy(alpha = 0.5f), CircleShape),
    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Terug, naar boven", "Back, surface"), tint = HaiColors.Schuim) }
}

@Composable
private fun heroHeight(): androidx.compose.ui.unit.Dp {
    val h = LocalConfiguration.current.screenHeightDp
    return (h * if (LocalIsTv.current) 0.70f else 0.64f).dp
}

/** Telefoon: het beeld in zijn eigen 16:9-verhouding over de volle breedte (niets afgesneden). TV: vaste hoogte. */
@Composable
private fun heroBoxModifier(wide: Boolean = false): Modifier =
    if (LocalIsTv.current) Modifier.fillMaxWidth().height(heroHeight())
    else Modifier.fillMaxWidth().aspectRatio(if (wide) 2.2f else 16f / 9f)

@Composable
private fun DetailSkeleton(id: UUID) {
    Column(Modifier.fillMaxSize()) {
        // Ook tijdens laden het duik-doel klaarzetten, zodat het beeld toch kan groeien
        Box(heroBoxModifier().diveImage(id, origin = DiveOrigin.of(id)).shimmer(RoundedCornerShape(0.dp)))
        Spacer(Modifier.height(20.dp))
        Box(Modifier.padding(horizontal = 20.dp).width(220.dp).height(30.dp).shimmer(RoundedCornerShape(8.dp)))
        Spacer(Modifier.height(14.dp))
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(14.dp).shimmer(RoundedCornerShape(6.dp)))
    }
}

@Composable
private fun DetailContent(item: BaseItemDto, s: DetailState, vm: DetailViewModel, nav: Nav) {
    val tv = LocalIsTv.current
    val accent = rememberAccent(item)
    val lowEnd = LocalLowEnd.current
    val content = if (lowEnd) HaiColors.Abyss else contentTint(accent)
    val side = if (tv) 48.dp else 20.dp
    Box(Modifier.fillMaxSize().background(content)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "hero") { Hero(item, s, vm, nav, content) }
            item(key = "about") { Overview(item, Modifier.padding(horizontal = side)) }

            if (item.type == BaseItemKind.SERIES && s.seasons.isNotEmpty()) {
                item(key = "seasons") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = side, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                    ) {
                        items(s.seasons.distinctBy { it.id }, key = { it.id }) { season ->
                            SeasonCard(season, season.id == s.season?.id, { vm.selectSeason(season) })
                        }
                    }
                }
            }
            if (!tv && (item.type == BaseItemKind.SERIES || item.type == BaseItemKind.SEASON) && !s.episodesLoading && s.episodes.isNotEmpty()) item(key = "season-download") {
                val name = (if (item.type == BaseItemKind.SEASON) item.name else s.season?.name) ?: tr("Seizoen", "Season")
                nl.haidonovan.haimedia.ui.downloads.SeasonDownloadRow(name, s.episodes, Modifier.padding(horizontal = side).padding(top = 4.dp, bottom = 6.dp))
            }
            if (item.type == BaseItemKind.SERIES || item.type == BaseItemKind.SEASON) {
                if (s.episodesLoading) items(3) { EpisodeSkeleton() }
                else items(s.episodes.distinctBy { it.id }, key = { it.id }) { ep ->
                    EpisodeCard(ep, highlight = ep.id == s.nextEpisode?.id, onOpen = { nav.open(ep.id) },
                        onPlay = { nav.play(ep.id, ep.resumeMs()) }, onDive = { nav.dive(ep.id) })
                }
            }
            // Aflevering: de afleveringen van het seizoen als zijwaartse rij (titel + beschrijving), huidige gemarkeerd
            if (item.type == BaseItemKind.EPISODE && s.episodes.size > 1) item(key = "season-eps") {
                Column(Modifier.padding(top = 14.dp)) {
                    SectionHeader(item.seasonName ?: tr("Afleveringen", "Episodes"))
                    val current = s.episodes.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                    val rowState = rememberLazyListState(initialFirstVisibleItemIndex = current)
                    LazyRow(state = rowState, contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(s.episodes.distinctBy { "ep-" + it.id }, key = { "ep-" + it.id }) { ep ->
                            EpisodeTile(ep, current = ep.id == item.id, onOpen = { if (ep.id != item.id) nav.open(ep.id) },
                                onPlay = { nav.play(ep.id, ep.resumeMs()) }, onDive = { nav.dive(ep.id) })
                        }
                    }
                }
            }
            item(key = "details") { Details(item, Modifier.padding(horizontal = side).padding(top = 16.dp)) }
            if (s.children.isNotEmpty()) item(key = "children") {
                MediaRow(tr("Inhoud", "Contents"), s.children, wide = false, onOpen = { nav.open(it.id) }, onPlay = { nav.dive(it.id) },
                    modifier = Modifier.padding(top = 16.dp))
            }
            val people = castCards(item.people.orEmpty())
            if (people.isNotEmpty()) item(key = "cast") {
                val images = LocalImages.current
                Column(Modifier.padding(top = 22.dp)) {
                    SectionHeader(tr("Rolverdeling", "Cast"))
                    LazyRow(contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(people.take(40), key = { it.key }) { c ->
                            PersonCard(c.person.name.orEmpty(), c.role ?: c.kinds.mapNotNull { personKindLabel(it) }.distinct().joinToString(", ").ifEmpty { null },
                                images.person(c.person.id, c.person.primaryImageTag), onClick = { nav.openPerson(c.person.id) })
                        }
                    }
                }
            }
            if (s.similar.isNotEmpty()) item(key = "similar") {
                MediaRow(tr("Meer zoals dit", "More like this"), s.similar, wide = false, onOpen = { nav.open(it.id) }, onPlay = { nav.dive(it.id) },
                    modifier = Modifier.padding(top = 14.dp))
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
        // Donkere strook achter de statusbalk, zodat tekst er bij scrollen niet onder doorloopt
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars)
            .background(Brush.verticalGradient(listOf(content.copy(alpha = 0.92f), content.copy(alpha = 0.6f)))))
        BackButton(nav)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Hero(item: BaseItemDto, s: DetailState, vm: DetailViewModel, nav: Nav, content: Color) {
    val tv = LocalIsTv.current
    val images = LocalImages.current
    val ctx = LocalContext.current
    val url = remember(item.id) { images.hero(item, tv) }
    val playFocus = remember { FocusRequester() }
    val side = if (tv) 48.dp else 20.dp
    val action = playAction(item, s)
    Column {
        if (tv) {
            Box(heroBoxModifier()) {
                NetImage(url, Modifier.fillMaxSize().diveImage(item.id, origin = DiveOrigin.of(item.id)), contentDescription = null, alignment = Alignment.TopCenter)
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to HaiColors.Abyss.copy(alpha = 0.35f), 0.22f to Color.Transparent, 0.62f to content.copy(alpha = 0.55f), 1f to content)
                ))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to content, 0.5f to content.copy(alpha = 0.35f), 0.8f to Color.Transparent)))
                HeroTitle(item, nav, Modifier.align(Alignment.BottomStart).padding(horizontal = side, vertical = 8.dp).widthIn(max = 760.dp))
            }
        } else {
            // Beeld in eigen verhouding; alleen onderaan een zacht verloop naar de inhoudskleur.
            // De titel staat eronder (niet erover), zodat het groeiende duik-beeld hem nooit afdekt.
            Box(heroBoxModifier(wide = item.type == BaseItemKind.EPISODE)) {
                // Kaartbeeld als placeholder (uit het geheugen, meteen zichtbaar) zodat de duik nooit in een leeg vlak eindigt
                val under = remember(item.id) { DiveOrigin.image(item.id)?.takeIf { it != url } }
                Box(Modifier.fillMaxSize().diveImage(item.id, origin = DiveOrigin.of(item.id))) {
                    if (under != null) NetImage(under, Modifier.fillMaxSize(), contentDescription = null)
                    NetImage(url, Modifier.fillMaxSize(), contentDescription = null, placeholderUrl = under)
                }
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0f to HaiColors.Abyss.copy(alpha = 0.45f), 0.25f to Color.Transparent, 0.72f to Color.Transparent, 1f to content)
                ))
            }
            HeroTitle(item, nav, Modifier.padding(horizontal = side).padding(top = 6.dp).fillMaxWidth().diveReveal(120))
        }
        // Actierij: druppel-Play met label, rechts compacte iconen (vanaf begin, lijst, gezien)
        // Spoorkeuze: per serie bewaard (als taal), dus ook voor de volgende afleveringen
        val seriesKey = when (item.type) { BaseItemKind.EPISODE -> item.seriesId?.toString(); BaseItemKind.SERIES -> item.id.toString(); else -> null }
        val playbackPrefs = remember { nl.haidonovan.haimedia.player.PlaybackPrefs(ctx) }
        val seriesTracks by remember(seriesKey) { seriesKey?.let { playbackPrefs.seriesTracksFlow(it) } ?: kotlinx.coroutines.flow.flowOf(SeriesTracks()) }
            .collectAsState(SeriesTracks())
        // Seriekeuze van de server (ook gezet op de webpagina); de flow hierboven volgt vanzelf
        if (seriesKey != null) LaunchedEffect(seriesKey) { nl.haidonovan.haimedia.data.SeriesTracksSync.refresh(timeoutMs = 5000, maxAgeMs = 10_000) }
        val scope = rememberCoroutineScope()
        var pickedAudio by rememberSaveable(item.id) { mutableStateOf<Int?>(null) }
        var pickedSubtitle by rememberSaveable(item.id) { mutableStateOf<Int?>(null) }
        val streams = item.mediaSources?.firstOrNull()?.mediaStreams ?: item.mediaStreams.orEmpty()
        val audio = pickedAudio ?: streamFor(streams, org.jellyfin.sdk.model.api.MediaStreamType.AUDIO, seriesTracks.audio)
        val subtitle = pickedSubtitle ?: when (seriesTracks.subtitle) {
            null -> null; SeriesTracks.OFF -> -1
            else -> streamFor(streams, org.jellyfin.sdk.model.api.MediaStreamType.SUBTITLE, seriesTracks.subtitle)
        }
        Row(
            Modifier.padding(horizontal = side).padding(top = 12.dp, bottom = 4.dp).then(if (tv) Modifier.widthIn(max = 900.dp) else Modifier.fillMaxWidth())
                .diveReveal(190),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (action != null) {
                DropPlayButton({ nav.playTracks(action.id, action.startMs, audio, subtitle) }, "${action.label} ${action.sub.orEmpty()}",
                    Modifier.focusRequester(playFocus), size = if (tv) 76.dp else 54.dp)
                Column(Modifier.padding(start = 10.dp, end = 4.dp).weight(1f)) {
                    Text(action.label, style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, maxLines = 1)
                    action.sub?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (action.startMs > 0) ActionIcon(Icons.Filled.Replay, tr("Begin", "Restart")) { nav.playTracks(action.id, 0, audio, subtitle) }
            } else Spacer(Modifier.weight(1f))
            val fav = item.userData?.isFavorite == true
            ActionIcon(if (fav) Icons.Filled.Favorite else Icons.Filled.Add, if (fav) tr("In lijst", "In list") else tr("Lijst", "List"), active = fav, onClick = vm::toggleFavorite)
            // "Klaar mee": the viewer tells the admin this title may go (only with the server plugin's feature on)
            if (item.type == BaseItemKind.MOVIE || item.type == BaseItemKind.SERIES) DoneActionIcon(item.id)
            // Downloaden voor offline kijken (film/aflevering); serie/seizoen: knoppen bij de seizoenen
            // (not on TV: a TV is always at home on the network)
            if (item.isPlayable() && !tv) nl.haidonovan.haimedia.ui.downloads.DownloadActionIcon(item, audio) { id, start -> nav.playTracks(id, start, audio, subtitle) }
            // Beheerders: metadata, identificeren, beelden, verwijderen
            if (LocalIsAdmin.current && !tv && item.type in listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.SEASON, BaseItemKind.EPISODE)) {
                var adminOpen by remember { mutableStateOf(false) }
                ActionIcon(Icons.Filled.Build, tr("Beheer", "Admin")) { adminOpen = true }
                if (adminOpen) {
                    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as nl.haidonovan.haimedia.HaiMediaApp
                    val adminRepo = remember { nl.haidonovan.haimedia.data.AdminRepository(app.jellyfin) }
                    nl.haidonovan.haimedia.ui.admin.AdminItemDialog(item, adminRepo, onDismiss = { adminOpen = false },
                        onChanged = { vm.load() }, onDeleted = { adminOpen = false; nav.back() })
                }
            }
            // Geen spoilers aan: de hele serie tonen of weer verbergen (deze sessie). Op TV de enige manier, want het
            // oogje op een kaart is daar niet te bereiken.
            val spoilerSeries = when (item.type) { BaseItemKind.SERIES -> item.id; BaseItemKind.SEASON, BaseItemKind.EPISODE -> item.seriesId; else -> null }
            if (Spoilers.enabled && spoilerSeries != null) {
                val shown = Spoilers.isSeriesRevealed(spoilerSeries)
                ActionIcon(if (shown) Icons.Outlined.Visibility else Icons.Filled.VisibilityOff,
                    if (shown) tr("Verbergen", "Hide") else tr("Tonen", "Show"), active = shown) { Spoilers.revealSeries(spoilerSeries, !shown) }
            }
            if (item.isPlayable() || item.type == BaseItemKind.SERIES || item.type == BaseItemKind.SEASON) {
                val played = item.userData?.played == true
                ActionIcon(if (played) Icons.Filled.Check else Icons.Outlined.Visibility, if (played) tr("Gezien", "Seen") else tr("Gezien?", "Seen?"),
                    active = played, onClick = vm::togglePlayed)
            }
        }
        // Audio en ondertitels vooraf kiezen (alleen bij iets dat direct speelt)
        if (item.isPlayable()) TrackPickers(item, audio, subtitle,
            onAudio = { idx ->
                pickedAudio = idx
                seriesKey?.let { k -> scope.launch { playbackPrefs.setSeriesAudio(k, idx?.let { i -> streams.firstOrNull { it.index == i }?.language }) } }
            },
            onSubtitle = { idx ->
                pickedSubtitle = idx
                seriesKey?.let { k -> scope.launch {
                    playbackPrefs.setSeriesSubtitle(k, when (idx) { null -> null; -1 -> SeriesTracks.OFF; else -> streams.firstOrNull { it.index == idx }?.language })
                } }
            },
            modifier = Modifier.padding(horizontal = side).padding(top = 6.dp).diveReveal(220))
        // Serie: taalkeuze voor alle afleveringen
        if (item.type == BaseItemKind.SERIES && seriesKey != null) SeriesTrackPickers(s.trackSample, seriesTracks,
            onAudio = { l -> scope.launch { playbackPrefs.setSeriesAudio(seriesKey, l) } },
            onSubtitle = { v -> scope.launch { playbackPrefs.setSeriesSubtitle(seriesKey, v) } },
            modifier = Modifier.padding(horizontal = side).padding(top = 6.dp).diveReveal(220))
        // Waterlijn als scheiding; bij een half bekeken titel toont hij meteen de voortgang
        val pct = item.userData?.playedPercentage?.takeIf { (item.userData?.playbackPositionTicks ?: 0L) > 0L }?.let { (it / 100).toFloat() } ?: 0f
        Waterline(pct, Modifier.padding(horizontal = side, vertical = 6.dp).then(if (tv) Modifier.widthIn(max = 900.dp) else Modifier).diveReveal(240),
            height = 14.dp, showFin = pct > 0f, rest = HaiColors.Outline)
    }
    var focused by rememberSaveable(item.id) { mutableStateOf(false) }
    if (tv && !focused && action != null) LaunchedEffect(item.id) { runCatching { playFocus.requestFocus() }; focused = true }
}

/** Titel + metaregel van de detailpagina (serie-naam en afleveringscode bij afleveringen). */
@Composable
private fun HeroTitle(item: BaseItemDto, nav: Nav, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (item.type == BaseItemKind.EPISODE && item.seriesName != null) {
            Text(item.seriesName!!, style = MaterialTheme.typography.titleMedium, color = HaiColors.Schuim.copy(alpha = 0.85f),
                modifier = Modifier.clickable(enabled = item.seriesId != null) { item.seriesId?.let { nav.open(it) } })
            Text(listOfNotNull(episodeCode(item), item.name).joinToString(" · "), style = if (tv) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        } else {
            Text(item.name.orEmpty(), style = if (tv) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineLarge,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        MetaLine(item, color = HaiColors.Schuim.copy(alpha = 0.8f))
    }
}

/** Tagline + samenvatting (3 regels, tik = alles). */
@Composable
private fun Overview(item: BaseItemDto, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    var expanded by remember { mutableStateOf(false) }
    Column(modifier.padding(top = 6.dp).then(if (tv) Modifier.widthIn(max = 900.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item.taglines?.firstOrNull()?.let {
            Text(it, style = MaterialTheme.typography.titleSmall, fontStyle = FontStyle.Italic, color = HaiColors.Nevel)
        }
        item.spoilerSafeOverview()?.let {
            Text(
                it, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Schuim,
                maxLines = if (expanded || tv) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.animateContentSize()
                    .then(if (!tv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { expanded = !expanded } else Modifier),
            )
        }
    }
}

/** Beoordelingen, kwaliteit, signaalpad, makers en links (onder de afleveringen). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Details(item: BaseItemDto, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    Column(modifier.then(if (tv) Modifier.widthIn(max = 900.dp) else Modifier), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RatingBadges(item)
        val chips = qualityChips(item)
        if (chips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach { InfoChip(it) }
        }
        if (item.isPlayable()) SignalPathPreview(item)
        val people = item.people.orEmpty()
        CreditLine(tr("Regie", "Director"), people.filter { it.type == PersonKind.DIRECTOR }.mapNotNull { it.name })
        CreditLine(tr("Scenario", "Writer"), people.filter { it.type == PersonKind.WRITER }.mapNotNull { it.name }.distinct())
        CreditLine(tr("Studio", "Studio"), item.studios.orEmpty().mapNotNull { it.name })
        ExternalLinks(item, Modifier.padding(top = 4.dp))
    }
}

/** Compacte rond icoonknop met bijschrift (detailpagina-acties). */
@Composable
internal fun ActionIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(start = 2.dp).width(50.dp)
            .focusRing(interaction, RoundedCornerShape(14.dp), 1.04f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(interactionSource = interaction, indication = null, onClickLabel = label, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(vertical = 4.dp)) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(if (active) HaiColors.Biolicht.copy(alpha = 0.18f) else HaiColors.Diep2),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (active) HaiColors.Biolicht else HaiColors.Schuim, modifier = Modifier.size(22.dp))
        }
        Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = if (active) HaiColors.Biolicht else HaiColors.Nevel,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}

/**
 * "Klaar mee / mag weg" voor een film of serie. Alleen zichtbaar als de serverplugin de functie aanbiedt; de eigen
 * markeringen komen uit de sessiecache van [nl.haidonovan.haimedia.data.DoneRepository].
 */
@Composable
private fun DoneActionIcon(id: UUID) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val app = ctx.applicationContext as nl.haidonovan.haimedia.HaiMediaApp
    val repo = remember { nl.haidonovan.haimedia.data.DoneRepository(app.jellyfin) }
    var available by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { available = repo.mine() != null }
    val marks by repo.marks.collectAsState()
    if (!available || marks == null) return
    val done = id in marks.orEmpty()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    ActionIcon(if (done) Icons.Filled.AutoDelete else Icons.Outlined.AutoDeleteOutlined, tr("Klaar mee", "Done"), active = done) {
        if (busy) return@ActionIcon
        busy = true
        scope.launch {
            val ok = repo.set(id, !done)
            busy = false
            Toast.makeText(ctx, when {
                !ok -> tr("Lukte niet, probeer het later opnieuw", "Didn't work, try again later")
                !done -> tr("Gemarkeerd: de beheerder ziet dat dit weg mag", "Marked: the admin can see this may be deleted")
                else -> tr("Markering weggehaald", "Mark removed")
            }, Toast.LENGTH_SHORT).show()
        }
    }
}

/** Audio- en ondertitelkeuze vóór het afspelen. null = automatisch (taalvoorkeuren), ondertitel -1 = uit. */
@Composable
private fun TrackPickers(item: BaseItemDto, audio: Int?, subtitle: Int?, onAudio: (Int?) -> Unit, onSubtitle: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val streams = item.mediaSources?.firstOrNull()?.mediaStreams ?: item.mediaStreams ?: return
    val audios = streams.filter { it.type == org.jellyfin.sdk.model.api.MediaStreamType.AUDIO }
    val subs = streams.filter { it.type == org.jellyfin.sdk.model.api.MediaStreamType.SUBTITLE }
    if (audios.size <= 1 && subs.isEmpty()) return
    fun name(st: org.jellyfin.sdk.model.api.MediaStream) = st.displayTitle ?: st.title ?: st.language ?: "#${st.index}"
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (audios.size > 1) {
            val cur = audios.firstOrNull { it.index == audio } ?: audios.firstOrNull { it.isDefault } ?: audios.first()
            TrackMenu(Icons.Filled.Audiotrack, tr("Audio", "Audio"), name(cur), Modifier.weight(1f),
                listOf<Pair<Int?, String>>(null to tr("Automatisch", "Automatic")) + audios.map { it.index to name(it) }, onAudio)
        }
        if (subs.isNotEmpty()) {
            val label = when (subtitle) { null -> tr("Automatisch", "Automatic"); -1 -> tr("Uit", "Off"); else -> subs.firstOrNull { it.index == subtitle }?.let { name(it) } ?: "?" }
            TrackMenu(Icons.Filled.Subtitles, tr("Ondertitels", "Subtitles"), label, Modifier.weight(1f),
                listOf<Pair<Int?, String>>(null to tr("Automatisch", "Automatic"), -1 to tr("Uit", "Off")) + subs.map { it.index to name(it) }, onSubtitle)
        }
    }
}

/** Streamindex van het eerste spoor in [language] (of null). */
private fun streamFor(streams: List<org.jellyfin.sdk.model.api.MediaStream>, type: org.jellyfin.sdk.model.api.MediaStreamType, language: String?): Int? {
    val want = nl.haidonovan.haimedia.player.TrackChooser.normalizeLanguage(language ?: return null) ?: return null
    val pool = streams.filter { it.type == type && nl.haidonovan.haimedia.player.TrackChooser.normalizeLanguage(it.language) == want }
    return (pool.firstOrNull { it.isForced != true && it.isDefault } ?: pool.firstOrNull { it.isForced != true } ?: pool.firstOrNull())?.index
}

/** "nld" → "Nederlands" / "Dutch". */
internal fun languageName(code: String): String {
    val n = nl.haidonovan.haimedia.player.TrackChooser.normalizeLanguage(code) ?: return code
    val name = runCatching { java.util.Locale.forLanguageTag(n).getDisplayLanguage(nl.haidonovan.haimedia.i18n.I18n.locale) }.getOrNull()
    return if (name.isNullOrBlank() || name.equals(n, true)) code else name.replaceFirstChar { it.titlecase(nl.haidonovan.haimedia.i18n.I18n.locale) }
}

/** Serie: audio- en ondertiteltaal voor alle afleveringen (talen uit een voorbeeld-aflevering). */
@Composable
private fun SeriesTrackPickers(sample: BaseItemDto?, tracks: SeriesTracks, onAudio: (String?) -> Unit, onSubtitle: (String?) -> Unit, modifier: Modifier = Modifier) {
    val streams = sample?.mediaSources?.firstOrNull()?.mediaStreams ?: sample?.mediaStreams.orEmpty()
    fun langs(type: org.jellyfin.sdk.model.api.MediaStreamType) = streams.filter { it.type == type }
        .mapNotNull { nl.haidonovan.haimedia.player.TrackChooser.normalizeLanguage(it.language) }.distinct()
    val audioLangs = (langs(org.jellyfin.sdk.model.api.MediaStreamType.AUDIO) + listOfNotNull(tracks.audio)).distinctBy { nl.haidonovan.haimedia.player.TrackChooser.normalizeLanguage(it) }
    val subLangs = (langs(org.jellyfin.sdk.model.api.MediaStreamType.SUBTITLE) + listOfNotNull(tracks.subtitle?.takeIf { it != SeriesTracks.OFF }))
        .distinctBy { nl.haidonovan.haimedia.player.TrackChooser.normalizeLanguage(it) }
    val auto = tr("Automatisch", "Automatic")
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tr("Voor alle afleveringen", "For all episodes"), style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrackMenu(Icons.Filled.Audiotrack, tr("Audio", "Audio"), tracks.audio?.let { languageName(it) } ?: auto, Modifier.weight(1f),
                listOf<Pair<Int?, String>>(null to auto) + audioLangs.mapIndexed { i, l -> i to languageName(l) }) { i -> onAudio(i?.let { audioLangs[it] }) }
            val subLabel = when (tracks.subtitle) { null -> auto; SeriesTracks.OFF -> tr("Uit", "Off"); else -> languageName(tracks.subtitle) }
            TrackMenu(Icons.Filled.Subtitles, tr("Ondertitels", "Subtitles"), subLabel, Modifier.weight(1f),
                listOf<Pair<Int?, String>>(null to auto, -1 to tr("Uit", "Off")) + subLangs.mapIndexed { i, l -> i to languageName(l) }) { i ->
                onSubtitle(when (i) { null -> null; -1 -> SeriesTracks.OFF; else -> subLangs[i] })
            }
        }
    }
}

@Composable
private fun TrackMenu(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: String, modifier: Modifier,
                      options: List<Pair<Int?, String>>, onPick: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(modifier) {
        Surface(onClick = { open = true }, shape = RoundedCornerShape(14.dp), color = HaiColors.Diep.copy(alpha = 0.7f),
            border = androidx.compose.foundation.BorderStroke(1.dp, HaiColors.Outline), interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().focusRing(interaction, RoundedCornerShape(14.dp), 1.02f)) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = HaiColors.Biolicht, modifier = Modifier.size(18.dp))
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Text(title, style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel)
                    Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Filled.ArrowDropDown, null, tint = HaiColors.Nevel)
            }
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = HaiColors.Diep2) {
            options.forEach { (idx, label) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label, maxLines = 2) }, onClick = { onPick(idx); open = false })
            }
        }
    }
}

@Composable
private fun CreditLine(label: String, names: List<String>) {
    if (names.isEmpty()) return
    Row {
        Text("$label  ", style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
        Text(names.take(4).joinToString(", "), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Aflevering als kaart met waterlijn; tik = detail, lang = duik + afspelen, ▶ op het beeld = meteen afspelen (touch). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeCard(ep: BaseItemDto, highlight: Boolean, onOpen: () -> Unit, onPlay: () -> Unit, onDive: () -> Unit) {
    val tv = LocalIsTv.current
    val images = LocalImages.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    val hide = ep.hidesSpoilers()
    val title = ep.spoilerSafeTitle()
    Box(
        Modifier.fillMaxWidth().padding(horizontal = if (tv) 40.dp else 12.dp, vertical = 4.dp)
            .focusRing(interaction, shape, 1.02f)
            .clip(shape)
            .background(if (highlight) HaiColors.Diep2.copy(alpha = 0.9f) else HaiColors.Diep.copy(alpha = 0.55f))
            .combinedClickable(
                interactionSource = interaction, indication = null,
                onLongClickLabel = tr("Duik erin en speel af", "Dive in and play"),
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); PreviewCache.put(ep); onDive() },
                onClick = { PreviewCache.put(ep); onOpen() },
            )
            .semantics { contentDescription = listOfNotNull(episodeCode(ep), title, if (highlight) tr("volgende", "next") else null).joinToString(", ") },
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.width(if (tv) 260.dp else 148.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(HaiColors.Diep2)) {
                val epUrl = remember(ep.id) { images.wide(ep, 480) }
                val blurImage = Spoilers.hidesImage(hide, epUrl, ep.id)
                NetImage(if (blurImage) Spoilers.lowRes(epUrl) else epUrl,
                    Modifier.fillMaxSize().diveImage(ep.id, 14.dp).spoilerBlur(blurImage))
                SpoilerRevealButton(hide, ep.id)
                if (ep.userData?.played == true) Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).background(HaiColors.Abyss.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Check, tr("Gezien", "Watched"), Modifier.size(13.dp), tint = HaiColors.Biolicht) }
                if (!tv) Box(
                    Modifier.align(Alignment.Center).size(38.dp).clip(dropShape(30)).background(HaiColors.Abyss.copy(alpha = 0.55f))
                        .focusProperties { canFocus = false }.clickable(onClickLabel = tr("Afspelen", "Play"), onClick = onPlay),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.PlayArrow, tr("Afspelen", "Play"), tint = HaiColors.Schuim) }
            }
            Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (hide) title else "${ep.indexNumber?.let { "$it. " } ?: ""}$title", style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(
                    if (highlight) tr("Volgende", "Next") else null,
                    ep.runTimeTicks?.takeIf { it > 0 }?.let { formatRuntime(it) },
                    ep.premiereDate?.let { "%d-%d-%d".format(it.dayOfMonth, it.monthValue, it.year) },
                ).joinToString("  ·  ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelMedium, color = if (highlight) HaiColors.Biolicht else HaiColors.Nevel)
                ep.spoilerSafeOverview()?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = if (tv) 3 else 2, overflow = TextOverflow.Ellipsis)
                }
                val pct = ep.userData?.playedPercentage
                if (pct != null && pct > 0 && (ep.userData?.playbackPositionTicks ?: 0L) > 0L)
                    Waterline(pct.toFloat() / 100f, Modifier.padding(top = 4.dp), height = 8.dp, amplitude = 1.dp, wavelength = 36.dp)
            }
        }
    }
}

/** Aflevering in de zijwaartse rij op een afleveringspagina: beeld, "3. Titel", duur en een stukje beschrijving. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeTile(ep: BaseItemDto, current: Boolean, onOpen: () -> Unit, onPlay: () -> Unit, onDive: () -> Unit) {
    val tv = LocalIsTv.current
    val images = LocalImages.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val hide = ep.hidesSpoilers()
    val title = ep.spoilerSafeTitle()
    Column(
        Modifier.width(if (tv) 320.dp else 236.dp)
            .focusRing(interaction, shape, 1.03f)
            .clip(shape)
            .background(if (current) HaiColors.Diep2.copy(alpha = 0.9f) else HaiColors.Diep.copy(alpha = 0.55f))
            .combinedClickable(
                interactionSource = interaction, indication = null,
                onLongClickLabel = tr("Duik erin en speel af", "Dive in and play"),
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); PreviewCache.put(ep); onDive() },
                onClick = { PreviewCache.put(ep); onOpen() },
            )
            .semantics { contentDescription = listOfNotNull(episodeCode(ep), title, if (current) tr("nu geopend", "current") else null).joinToString(", ") },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(HaiColors.Diep2)) {
            val epUrl = remember(ep.id) { images.wide(ep, 480) }
            val blurImage = Spoilers.hidesImage(hide, epUrl, ep.id)
            NetImage(if (blurImage) Spoilers.lowRes(epUrl) else epUrl, Modifier.fillMaxSize().diveImage(ep.id, 0.dp, "ep").spoilerBlur(blurImage))
            SpoilerRevealButton(hide, ep.id)
            if (ep.userData?.played == true) Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).background(HaiColors.Abyss.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Check, tr("Gezien", "Watched"), Modifier.size(13.dp), tint = HaiColors.Biolicht) }
            if (!tv) Box(
                Modifier.align(Alignment.Center).size(38.dp).clip(dropShape(30)).background(HaiColors.Abyss.copy(alpha = 0.55f))
                    .focusProperties { canFocus = false }.clickable(onClickLabel = tr("Afspelen", "Play"), onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, tr("Afspelen", "Play"), tint = HaiColors.Schuim) }
            val pct = ep.userData?.playedPercentage
            if (pct != null && pct > 0 && (ep.userData?.playbackPositionTicks ?: 0L) > 0L)
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((pct / 100).toFloat()).height(3.dp).background(HaiColors.Biolicht))
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(if (hide) title else "${ep.indexNumber?.let { "$it. " } ?: ""}$title", style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) HaiColors.Biolicht else HaiColors.Schuim)
            val meta = listOfNotNull(
                if (current) tr("Nu", "Now") else null,
                ep.runTimeTicks?.takeIf { it > 0 }?.let { formatRuntime(it) },
            ).joinToString("  ·  ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall, color = if (current) HaiColors.Biolicht else HaiColors.Nevel)
            Text(ep.spoilerSafeOverview().orEmpty(), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel,
                minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EpisodeSkeleton() {
    Row(Modifier.padding(horizontal = 22.dp, vertical = 10.dp)) {
        Box(Modifier.width(148.dp).aspectRatio(16f / 9f).shimmer(RoundedCornerShape(14.dp)))
        Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.7f).height(14.dp).shimmer(RoundedCornerShape(6.dp)))
            Box(Modifier.fillMaxWidth().height(10.dp).shimmer(RoundedCornerShape(6.dp)))
        }
    }
}

fun personKindLabel(kind: PersonKind?): String? = when (kind) {
    PersonKind.ACTOR -> tr("Acteur", "Actor")
    PersonKind.GUEST_STAR -> tr("Gastrol", "Guest star")
    PersonKind.DIRECTOR -> tr("Regie", "Director")
    PersonKind.WRITER -> tr("Scenario", "Writer")
    PersonKind.PRODUCER -> tr("Producent", "Producer")
    PersonKind.COMPOSER -> tr("Muziek", "Music")
    else -> null
}

/** Kwaliteits-chips in mensentaal: "4K", "Dolby Vision", "HDR10", "Atmos 7.1", "12 ondertitels". */
private fun qualityChips(item: BaseItemDto): List<String> {
    val streams = item.mediaSources?.firstOrNull()?.mediaStreams ?: item.mediaStreams ?: return emptyList()
    val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
    val audio = streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.isDefault } ?: streams.firstOrNull { it.type == MediaStreamType.AUDIO }
    val subs = streams.count { it.type == MediaStreamType.SUBTITLE }
    val range = video?.videoRangeType?.serialName
    return listOfNotNull(
        video?.let { v -> v.width?.let { w -> when { w >= 3200 -> "4K"; w >= 1800 -> "1080p"; w >= 1200 -> "720p"; else -> "SD" } } },
        when {
            range == null || range == "SDR" || range == "Unknown" -> null
            range.startsWith("DOVI") -> "Dolby Vision"
            else -> range.replace("HDR10Plus", "HDR10+")
        },
        audio?.let { a ->
            val name = when {
                a.displayTitle?.contains("Atmos", true) == true || a.profile?.contains("Atmos", true) == true -> "Atmos"
                a.codec.equals("truehd", true) -> "TrueHD"
                a.codec?.startsWith("dts", true) == true -> "DTS"
                a.codec.equals("eac3", true) -> "Dolby Digital+"
                a.codec.equals("ac3", true) -> "Dolby Digital"
                else -> a.codec?.uppercase()
            }
            listOfNotNull(name, a.channelLayout?.replace("stereo", "stereo")).joinToString(" ")
        },
        if (subs > 0) tr("$subs ondertitels", "$subs subtitles") else null,
    )
}


/**
 * Season as a small poster instead of a pill. The chosen one gets a Biolicht border and full colour, the others are
 * dimmed. A season without its own art shows the series poster with the season number on it.
 */
@Composable
private fun SeasonCard(season: BaseItemDto, selected: Boolean, onClick: () -> Unit) {
    val images = LocalImages.current
    val tv = LocalIsTv.current
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ownArt = season.imageTags?.containsKey(org.jellyfin.sdk.model.api.ImageType.PRIMARY) == true
    val url = remember(season.id) { images.poster(season) }
    val name = season.name ?: tr("Seizoen ${season.indexNumber}", "Season ${season.indexNumber}")
    val w = if (tv) 116.dp else 92.dp
    val dim by androidx.compose.animation.core.animateFloatAsState(if (selected || focused) 1f else 0.55f, label = "season-dim")
    Column(Modifier.width(w)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .focusRing(interaction, PosterShape)
                .clip(PosterShape)
                .background(HaiColors.Diep)
                .border(if (selected) 2.dp else 1.dp, if (selected) HaiColors.Biolicht else HaiColors.Outline.copy(alpha = 0.6f), PosterShape)
                .semantics { contentDescription = name; this.selected = selected }
                .clickable(interactionSource = interaction, indication = null, role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick),
        ) {
            NetImage(url, Modifier.fillMaxSize().graphicsLayer { alpha = dim })
            if (!ownArt) {
                Box(Modifier.fillMaxSize().background(HaiColors.Abyss.copy(alpha = 0.45f)))
                Text(
                    season.indexNumber?.toString() ?: name.take(2),
                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = HaiFonts.Display, fontWeight = FontWeight.Bold),
                    color = if (selected) HaiColors.Biolicht else HaiColors.Schuim,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            if (season.userData?.played == true) Icon(
                Icons.Filled.CheckCircle, tr("Gezien", "Watched"),
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp), tint = HaiColors.Biolicht,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) HaiColors.Schuim else HaiColors.Nevel, modifier = Modifier.padding(horizontal = 2.dp),
        )
        season.childCount?.takeIf { it > 0 }?.let {
            Text(plural(it, "aflevering", "afleveringen", "episode", "episodes"), maxLines = 1, style = MaterialTheme.typography.bodySmall,
                color = HaiColors.Nevel, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}
