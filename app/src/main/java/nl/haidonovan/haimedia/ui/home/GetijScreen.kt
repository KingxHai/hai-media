package nl.haidonovan.haimedia.ui.home

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.haidonovan.haimedia.data.HomeConfigStore
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.Shelf
import nl.haidonovan.haimedia.data.ShelfKind
import nl.haidonovan.haimedia.ui.Spoilers
import nl.haidonovan.haimedia.ui.SpoilerRevealButton
import nl.haidonovan.haimedia.ui.hidesSpoilers
import nl.haidonovan.haimedia.ui.spoilerBlur
import nl.haidonovan.haimedia.ui.withoutSpoilers
import nl.haidonovan.haimedia.ui.DropPlayButton
import nl.haidonovan.haimedia.ui.EmptyState
import nl.haidonovan.haimedia.ui.ErrorState
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalImages
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PreviewCache
import nl.haidonovan.haimedia.ui.ProfileChip
import nl.haidonovan.haimedia.ui.ShellData
import nl.haidonovan.haimedia.ui.cardDescription
import nl.haidonovan.haimedia.ui.cardTitle
import nl.haidonovan.haimedia.ui.diepte.HaiMotion
import nl.haidonovan.haimedia.ui.diepte.LocalLowEnd
import nl.haidonovan.haimedia.ui.diepte.LocalReduceMotion
import nl.haidonovan.haimedia.ui.diepte.Waterline
import nl.haidonovan.haimedia.ui.diepte.diveImage
import nl.haidonovan.haimedia.ui.diepte.rememberAccent
import nl.haidonovan.haimedia.ui.shimmer

/**
 * "Getij": de home. Bovenaan één grote Nu-kaart (max. 5 keuzes met een reden, swipen), daaronder
 * compacte rijen (max. 10) en de bibliotheken. De pagina is ongeveer twee schermen lang en eindigt altijd.
 * De filterchips (Alles · Films · Series · eigen bibliotheken) gelden voor de Nu-kaart én alle rijen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GetijScreen(repo: LibraryRepository, nav: Nav, shell: ShellData, onProfile: () -> Unit) {
    val vm = viewModel { GetijViewModel(repo) }
    val s by vm.state.collectAsState()
    // Startpagina (Ik → Startpagina): welke rijen in welke volgorde; lokaal gecachet, gesynchroniseerd met het account
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { HomeConfigStore.get(context, repo) }
    val config by store.config.collectAsState()
    LaunchedEffect(Unit) { store.sync() }
    // Eigen rijen laden tegelijk met de rest (alleen wat nieuw of gewijzigd is)
    LaunchedEffect(config) { vm.loadShelves(config.shelves) }
    val currentConfig by rememberUpdatedState(config)
    val tv = LocalIsTv.current
    val filters = remember(shell.views) { homeFilters(shell.views) }
    // Keuze blijft staan zolang de sessie loopt (ook na draaien of terug van detail)
    var filterKey by rememberSaveable { mutableStateOf(HomeFilter.ALLES.key) }
    // De home zelf is altijd "Alles"; het filter hoort alleen bij het blok "Nieuw op Hai Media"
    val filter = HomeFilter.ALLES
    val nieuwFilter = filters.firstOrNull { it.key == filterKey } ?: HomeFilter.ALLES

    LaunchedEffect(Unit) { vm.select(filter) }
    LaunchedEffect(nieuwFilter.key) { vm.selectNieuw(nieuwFilter) }
    // Alle filters van het Nieuw-blok alvast laden zodra de home er staat, dan is wisselen meteen
    val homeLoaded = s.content[HomeFilter.ALLES.key]?.data != null
    LaunchedEffect(homeLoaded, filters) { if (homeLoaded) filters.forEach { vm.selectNieuw(it) } }

    // Terug van speler/detail: stil verversen zodat "Verder" klopt
    val first = remember { booleanArrayOf(true) }
    val currentFilter by rememberUpdatedState(filter)
    LifecycleResumeEffect(Unit) {
        if (first[0]) first[0] = false else {
            vm.refresh(currentFilter, quiet = true)
            vm.loadShelves(currentConfig.shelves, reload = true, quiet = true)
            store.sync()
        }
        onPauseOrDispose { }
    }

    val content = s.content[filter.key] ?: FilterContent()
    val onSelect: (HomeFilter) -> Unit = { filterKey = it.key }
    // Nieuw-rij: bij Alles de gewone home-data, anders de eigen lijst per filter (null = laden)
    val fresh: List<RowEntry>? = if (nieuwFilter.kind == FilterKind.ALLES) content.data?.nieuw else s.nieuw[nieuwFilter.key]
    // Tijdens laden de vorige posters laten staan (gedimd): de rij houdt zijn hoogte, niets springt
    var lastShown by remember { mutableStateOf<List<RowEntry>?>(null) }
    if (fresh != null) lastShown = fresh
    val nieuwLoading = fresh == null
    val nieuwEntries: List<RowEntry>? = fresh ?: lastShown
    if (tv) {
        GetijTv(content, listOf(HomeFilter.ALLES), filter, onSelect, nav, onRetry = { vm.refresh(filter) }, shelves = config.visible, shelfContent = s.shelves)
    } else {
        PullToRefreshBox(
            isRefreshing = s.refreshing,
            onRefresh = {
                vm.refresh(filter, pull = true); vm.selectNieuw(nieuwFilter, force = true)
                vm.loadShelves(config.shelves, reload = true); store.sync(force = true)
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            GetijPhone(content, filters, nieuwFilter, nieuwEntries, nieuwLoading, onSelect, config.visible, s.shelves, nav, shell, onProfile, onRetry = { vm.refresh(filter) })
        }
    }
}

@Composable
private fun GetijPhone(
    content: FilterContent, filters: List<HomeFilter>, nieuwFilter: HomeFilter, nieuwEntries: List<RowEntry>?, nieuwLoading: Boolean, onSelect: (HomeFilter) -> Unit,
    shelves: List<Shelf>, shelfContent: Map<String, ShelfContent>,
    nav: Nav, shell: ShellData, onProfile: () -> Unit, onRetry: () -> Unit,
) {
    val data = content.data
    val picks = remember(data?.picks) { data?.picks.orEmpty().distinctBy { it.item.id } }
    val lowEnd = LocalLowEnd.current
    val reduce = LocalReduceMotion.current
    val picksRef = rememberUpdatedState(picks)
    val pager = rememberPagerState { picksRef.value.size }
    // Voor jou draait vanzelf door (elke 4,5 s). Na zelf swipen begint de tijd opnieuw; tijdens slepen en
    // als de app niet op het scherm staat wacht hij.
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pager, picks.size, pager.settledPage, dragging) {
        if (picks.size < 2 || dragging) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            kotlinx.coroutines.delay(NU_AUTO_MS)
            val next = (pager.settledPage + 1) % picks.size
            if (reduce) pager.scrollToPage(next) else pager.animateScrollToPage(next, animationSpec = androidx.compose.animation.core.tween(650))
        }
    }
    val showNu = shelves.any { it.kind == ShelfKind.VOOR_JOU }
    val current = if (!showNu) null else picks.getOrNull(pager.currentPage.coerceIn(0, (picks.size - 1).coerceAtLeast(0)))
    val accent = rememberAccent(current?.item)
    val bg by animateColorAsState(if (lowEnd) HaiColors.Biolicht else accent, HaiMotion.colorFade(reduce), label = "getijkleur")

    Box(Modifier.fillMaxSize()) {
        // Achtergrond kleurt mee met de Nu-kaart (vooraf berekende kleur, geen blur)
        Box(Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to bg.copy(alpha = if (lowEnd) 0.10f else 0.26f), 0.5f to HaiColors.Abyss, 1f to HaiColors.BgBottom)
        ))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
            item(key = "kop") {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Wordmark(Modifier.weight(1f))
                    // Admins: who is watching right now (quick list; Me → Admin → Now playing stays the full view)
                    if (shell.isAdmin) nl.haidonovan.haimedia.ui.admin.NowPlayingBadge(onOpenAdmin = { nav.admin() }, modifier = Modifier.padding(end = 8.dp))
                    ProfileChip(shell.avatarUrl, shell.userName, onProfile)
                }
            }
            item(key = "mededeling") { nl.haidonovan.haimedia.ui.announce.AnnounceBanner(16.dp) }
            when {
                content.loading && data == null -> item(key = "laden") { PhoneSkeleton() }
                content.error != null && data == null -> item(key = "fout") { ErrorState(content.error, onRetry) }
                data == null || data.isEmpty -> item(key = "leeg") {
                    EmptyState(Icons.Filled.Waves, tr("Het is nog stil", "It's quiet here"), tr("Zodra er iets in je bibliotheken staat, verschijnt het hier.", "As soon as there's something in your libraries, it shows up here."))
                }
                else -> {
                    // Rijen in de volgorde van Ik → Startpagina (vaste sleutels voor de vaste rijen: niets verspringt)
                    shelves.forEach { shelf ->
                        when (shelf.kind) {
                            ShelfKind.VOOR_JOU -> if (picks.isNotEmpty()) item(key = "nu") {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    NuPager(picks, pager, nav)
                                    PageDots(picks.size, pager.currentPage, Modifier.padding(top = 8.dp))
                                }
                            }
                            ShelfKind.VERDER -> item(key = "verder") { HomeRowStrip(HomeRow.VERDER.title, data.verder, wide = true, nav, "verder", { nav.seeAll(HomeFilter.ALLES, HomeRow.VERDER) }) }
                            ShelfKind.VOLGENDE -> item(key = "volgende") { HomeRowStrip(HomeRow.VOLGENDE.title, data.volgende, wide = true, nav, "volgende", { nav.seeAll(HomeFilter.ALLES, HomeRow.VOLGENDE) }) }
                            ShelfKind.NIEUW -> item(key = "nieuw") {
                                val dim by androidx.compose.animation.core.animateFloatAsState(if (nieuwLoading) 0.45f else 1f, label = "nieuw-dim")
                                HomeRowStrip(HomeRow.NIEUW.title, nieuwEntries.orEmpty(), wide = false, nav, "nieuw", { nav.seeAll(nieuwFilter, HomeRow.NIEUW) },
                                    chips = { FilterRow(filters, nieuwFilter.key, onSelect) },
                                    empty = if (nieuwEntries == null) tr("Laden…", "Loading…") else tr("Nog niets nieuws in ${nieuwFilter.label}", "Nothing new in ${nieuwFilter.label} yet"),
                                    rowModifier = Modifier.graphicsLayer { alpha = dim })
                            }
                            else -> item(key = "rij-${shelf.id}") { CustomShelfRow(shelf, shelfContent[shelf.id], nav) }
                        }
                    }
                }
            }
            // Bibliotheken staan in hun eigen tabblad; niet nog eens op de startpagina
        }
    }
}

private const val NU_AUTO_MS = 4_500L

/**
 * Eigen rij of aanbevelingsrij. Tijdens het eerste laden een rustige placeholder met dezelfde hoogte als een
 * posterrij (de pagina springt niet); leeg na laden = de rij verdwijnt.
 */
@Composable
internal fun CustomShelfRow(shelf: Shelf, c: ShelfContent?, nav: Nav, side: androidx.compose.ui.unit.Dp = 16.dp, onFocus: ((org.jellyfin.sdk.model.api.BaseItemDto) -> Unit)? = null) {
    if (c == null || (c.loading && c.entries.isEmpty())) {
        val tv = LocalIsTv.current
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.padding(start = side, top = 20.dp, bottom = 8.dp).width(140.dp).height(16.dp).shimmer(RoundedCornerShape(6.dp)))
            Row(Modifier.padding(horizontal = side, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 10.dp)) {
                repeat(if (tv) 6 else 4) { Box(Modifier.width(if (tv) 140.dp else 96.dp).aspectRatio(2f / 3f).shimmer(RoundedCornerShape(14.dp))) }
            }
        }
        return
    }
    val origin = "rij-${shelf.id}"
    HomeRowStrip(c.title, c.entries, wide = false, nav, origin, side = side, onFocus = onFocus, onSeeAll = {
        when (shelf.kind) {
            ShelfKind.MORE_LIKE -> c.baseItem?.let { PreviewCache.put(it); nav.open(it.id) }
            ShelfKind.WITH_ACTOR -> c.personId?.let { nav.openPerson(it) }
            else -> nav.shelf(shelf.id)
        }
    })
}

/** De Nu-kaart ("Voor jou"): max. 5 keuzes; draait vanzelf door en is ook te swipen. */
@Composable
private fun NuPager(picks: List<Pick>, pager: PagerState, nav: Nav) {
    val clock by rememberMinuteClock()
    HorizontalPager(
        state = pager, contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 10.dp,
        key = { picks.getOrNull(it)?.item?.id ?: it }, modifier = Modifier.fillMaxWidth(),
    ) { page ->
        picks.getOrNull(page)?.let { NuCard(it, page, picks.size, it.metaWithEnd(clock), nav) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NuCard(p: Pick, page: Int, count: Int, meta: String, nav: Nav) {
    val images = LocalImages.current
    val haptic = LocalHapticFeedback.current
    val lowEnd = LocalLowEnd.current
    val accent = rememberAccent(p.item)
    val shape = RoundedCornerShape(24.dp)
    val hide = p.item.hidesSpoilers()
    val url = remember(p.item.id) { images.hero(p.item, false) }
    val kicker = p.kickerText(page, count)
    @Suppress("NAME_SHADOWING") val meta = meta.withoutSpoilers(p.item).orEmpty()
    val desc = "$kicker. ${cardDescription(p.item)}. $meta"
    Box(
        Modifier.fillMaxWidth().height(190.dp)
            .then(if (lowEnd) Modifier else Modifier.shadow(16.dp, shape, clip = false, ambientColor = accent, spotColor = accent))
            .border(1.dp, HaiColors.Biolicht.copy(alpha = 0.22f), shape)
            .clip(shape).background(HaiColors.Diep)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onLongClickLabel = tr("Duik erin en speel af", "Dive in and play"),
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); PreviewCache.put(p.item); nav.dive(p.item.id, "nu") },
                onClick = { PreviewCache.put(p.item); nav.open(p.item.id, "nu") },
            )
            .semantics { contentDescription = desc },
    ) {
        val blurImage = Spoilers.hidesImage(hide, url, p.item.id)
        NetImage(if (blurImage) Spoilers.lowRes(url) else url, Modifier.fillMaxSize().diveImage(p.item.id, 24.dp, "nu").spoilerBlur(blurImage))
        SpoilerRevealButton(hide, p.item.id)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to HaiColors.Abyss.copy(alpha = 0.9f))))
        DropPlayButton(
            onClick = { nav.playNow(p.item) }, contentDescription = tr("Speel ${cardTitle(p.item)} af", "Play ${cardTitle(p.item)}"),
            size = 44.dp, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
            Text(kicker, style = KickerStyle, color = HaiColors.Biolicht, maxLines = 1)
            Text(cardTitle(p.item), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = HaiColors.Schuim.copy(alpha = 0.85f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (p.progress != null) Waterline(p.progress, Modifier.padding(top = 4.dp), height = 12.dp, amplitude = 1.dp, showFin = true)
        }
    }
}

@Composable
private fun PhoneSkeleton() {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(190.dp).shimmer(RoundedCornerShape(24.dp)))
        Spacer(Modifier.height(24.dp))
        Box(Modifier.padding(horizontal = 16.dp).width(140.dp).height(16.dp).shimmer(RoundedCornerShape(6.dp)))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(3) { Box(Modifier.width(150.dp).aspectRatio(16f / 9f).shimmer(RoundedCornerShape(14.dp))) }
        }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(4) { Box(Modifier.width(96.dp).aspectRatio(2f / 3f).shimmer(RoundedCornerShape(14.dp))) }
        }
    }
}
