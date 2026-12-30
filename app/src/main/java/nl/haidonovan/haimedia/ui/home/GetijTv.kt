package nl.haidonovan.haimedia.ui.home

import nl.haidonovan.haimedia.i18n.tr

import android.view.KeyEvent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.ui.Spoilers
import nl.haidonovan.haimedia.data.ShelfKind
import nl.haidonovan.haimedia.ui.hidesSpoilers
import nl.haidonovan.haimedia.ui.spoilerBlur
import nl.haidonovan.haimedia.ui.DropPlayButton
import nl.haidonovan.haimedia.ui.EmptyState
import nl.haidonovan.haimedia.ui.ErrorState
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalImages
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PreviewCache
import nl.haidonovan.haimedia.ui.cardDescription
import nl.haidonovan.haimedia.ui.cardTitle
import nl.haidonovan.haimedia.ui.episodeCode
import nl.haidonovan.haimedia.ui.diepte.HaiMotion
import nl.haidonovan.haimedia.ui.diepte.LocalLowEnd
import nl.haidonovan.haimedia.ui.diepte.LocalReduceMotion
import nl.haidonovan.haimedia.ui.diepte.Waterline
import nl.haidonovan.haimedia.ui.diepte.diveImage
import nl.haidonovan.haimedia.ui.diepte.rememberAccent
import nl.haidonovan.haimedia.ui.shimmer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

private val TvSide = 40.dp

/**
 * TV: filterchips bovenaan, dan de Nu-kaart groot links met de info ernaast (reden, titel, meta, druppel-Play,
 * "Vanaf begin", "Afleveringen") en de volgende keuzes klein eronder; daaronder de rijen uit Ik → Startpagina (ook eigen rijen).
 * Links/rechts op de Nu-kaart = volgende/vorige keuze, omlaag = de knoppen, dan de rijen.
 * OK = duik naar detail, lang OK = duik + afspelen. De achtergrond kleurt mee met wat focus heeft.
 */
@Composable
fun GetijTv(
    content: FilterContent, filters: List<HomeFilter>, filter: HomeFilter, onSelect: (HomeFilter) -> Unit,
    nav: Nav, onRetry: () -> Unit,
    /** Startpagina-instelling (Ik → Startpagina): zichtbare rijen in volgorde, incl. eigen rijen. Leeg = standaard. */
    shelves: List<nl.haidonovan.haimedia.data.Shelf> = emptyList(),
    shelfContent: Map<String, ShelfContent> = emptyMap(),
) {
    val data = content.data
    val picks = data?.picks.orEmpty()
    val lowEnd = LocalLowEnd.current
    val reduce = LocalReduceMotion.current
    var position by key(filter.key) { rememberSaveable { mutableIntStateOf(0) } }
    val pos = position.coerceIn(0, (picks.size - 1).coerceAtLeast(0))
    val pick = picks.getOrNull(pos)
    // Wat de achtergrond kleurt: de Nu-keuze, of de kaart in een rij die focus heeft
    var tintItem by remember { mutableStateOf<BaseItemDto?>(null) }
    val accent = rememberAccent(tintItem ?: pick?.item)
    // Zwak apparaat: vast verloop
    val bg by animateColorAsState(if (lowEnd) HaiColors.Biolicht else accent, HaiMotion.colorFade(reduce), label = "tvgetij")
    // Begin-focus één keer op de Nu-kaart, niet opnieuw als je met de chips van filter wisselt
    val focusedOnce = remember { booleanArrayOf(false) }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(bg.copy(alpha = if (lowEnd) 0.10f else 0.28f), HaiColors.Abyss, HaiColors.BgBottom))
        ))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 32.dp)) {
            // Beheerders: ▶ N kijkers rechtsboven (verborgen als niemand kijkt), net als op de telefoon
            if (nl.haidonovan.haimedia.ui.LocalIsAdmin.current) Row(Modifier.fillMaxWidth().padding(horizontal = TvSide)) {
                Spacer(Modifier.weight(1f))
                nl.haidonovan.haimedia.ui.admin.NowPlayingBadge(onOpenAdmin = { nav.admin() })
            }
            nl.haidonovan.haimedia.ui.announce.AnnounceBanner(TvSide)
            FilterRow(filters, filter.key, onSelect, side = TvSide)
            Spacer(Modifier.height(14.dp))
            when {
                content.loading && data == null -> TvSkeleton()
                content.error != null && data == null -> ErrorState(content.error, onRetry)
                data == null || data.isEmpty -> EmptyState(Icons.Filled.Waves,
                    if (filter.kind == FilterKind.ALLES) tr("Het is nog stil", "It's quiet here") else tr("Niets in ${filter.label}", "Nothing in ${filter.label}"),
                    if (filter.kind == FilterKind.ALLES) tr("Zodra er iets in je bibliotheken staat, verschijnt het hier.", "As soon as there's something in your libraries, it shows up here.") else tr("Kies een ander filter.", "Pick a different filter."))
                else -> {
                    val onFocus: (BaseItemDto) -> Unit = { tintItem = it }
                    fun fixed(row: HomeRow, entries: List<RowEntry>, wide: Boolean): @Composable () -> Unit = {
                        HomeRowStrip(row.title, entries, wide, nav, row.name.lowercase(), { nav.seeAll(filter, row) }, side = TvSide, onFocus = onFocus)
                    }
                    if (shelves.isEmpty()) {
                        // Geen instelling (nog niet geladen): Nu-kaart + de vaste rijen
                        if (pick != null) TvNu(picks, pos, onMove = { position = it; tintItem = null }, nav, focusedOnce, onFocusNu = { tintItem = null })
                        listOf(Triple(HomeRow.VERDER, data.verder, true), Triple(HomeRow.VOLGENDE, data.volgende, true), Triple(HomeRow.NIEUW, data.nieuw, false))
                            .filter { it.second.isNotEmpty() }.forEach { (row, entries, wide) -> fixed(row, entries, wide)() }
                    } else {
                        // Zelfde rijen en volgorde als op de telefoon (Ik → Startpagina), ook de eigen rijen.
                        // De Nu-kaart ("Voor jou") staat op TV altijd bovenaan als hij aan staat: hij draagt de begin-focus.
                        if (pick != null && shelves.any { it.kind == ShelfKind.VOOR_JOU }) TvNu(picks, pos, onMove = { position = it; tintItem = null }, nav, focusedOnce, onFocusNu = { tintItem = null })
                        shelves.forEach { shelf ->
                            androidx.compose.runtime.key(shelf.id) {
                                when (shelf.kind) {
                                    ShelfKind.VOOR_JOU -> Unit
                                    ShelfKind.VERDER -> if (data.verder.isNotEmpty()) fixed(HomeRow.VERDER, data.verder, true)()
                                    ShelfKind.VOLGENDE -> if (data.volgende.isNotEmpty()) fixed(HomeRow.VOLGENDE, data.volgende, true)()
                                    ShelfKind.NIEUW -> if (data.nieuw.isNotEmpty()) fixed(HomeRow.NIEUW, data.nieuw, false)()
                                    else -> CustomShelfRow(shelf, shelfContent[shelf.id], nav, side = TvSide, onFocus = onFocus)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvNu(picks: List<Pick>, pos: Int, onMove: (Int) -> Unit, nav: Nav, focusedOnce: BooleanArray, onFocusNu: () -> Unit) {
    val p = picks[pos]
    val stage = remember { FocusRequester() }
    val playBtn = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    val clock by rememberMinuteClock()
    val accent = rememberAccent(p.item)
    // Eerste keer: focus op de Nu-kaart
    LaunchedEffect(Unit) { if (!focusedOnce[0]) { focusedOnce[0] = true; runCatching { stage.requestFocus() } } }

    val kicker = p.kickerText(pos, picks.size)
    val hide = p.item.hidesSpoilers()
    val fullMeta = remember(p, clock) {
        // Op TV is er ruimte voor de afleveringstitel: "S2 E4 · Woe's Hollow · nog 24 min · eindigt om 22:07"
        val base = p.metaWithEnd(clock)
        val code = episodeCode(p.item)
        val epName = p.item.name?.takeIf { p.item.type == BaseItemKind.EPISODE && p.kind == PickKind.VERDER }
        if (code != null && epName != null && base.startsWith(code)) base.replaceFirst(code, "$code · $epName") else base
    }
    val meta = Spoilers.scrub(fullMeta, p.item.name, hide).orEmpty()

    Row(Modifier.fillMaxWidth().padding(horizontal = TvSide), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        // De Nu-kaart: één focusdoel; links/rechts bladert door de keuzes
        Box(
            Modifier.weight(1.15f).aspectRatio(16f / 9f)
                .focusRequester(stage)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocusNu() }
                .focusProperties { down = playBtn }
                .onPreviewKeyEvent { ev ->
                    val k = ev.nativeKeyEvent
                    val down = k.action == KeyEvent.ACTION_DOWN
                    when (k.keyCode) {
                        // Bij de eerste keuze gaat links door naar de rail
                        KeyEvent.KEYCODE_DPAD_LEFT -> if (pos > 0) { if (down) onMove(pos - 1); true } else false
                        KeyEvent.KEYCODE_DPAD_RIGHT -> if (pos < picks.lastIndex) { if (down) onMove(pos + 1); true } else false
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (down && k.repeatCount > 0 && !longFired) { longFired = true; PreviewCache.put(p.item); nav.dive(p.item.id, "nu") }
                            if (k.action == KeyEvent.ACTION_UP) { if (!longFired) { PreviewCache.put(p.item); nav.open(p.item.id, "nu") }; longFired = false }
                            true
                        }
                        else -> false
                    }
                }
                .semantics { contentDescription = tr("$kicker. ${cardDescription(p.item)}. $meta. Links en rechts voor andere keuzes.", "$kicker. ${cardDescription(p.item)}. $meta. Left and right for other picks.") }
                .focusable(),
        ) { NuStage(p, focused, accent) }

        Column(Modifier.weight(1f).align(Alignment.Bottom)) {
            Text(kicker, style = KickerStyle.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize), color = HaiColors.Biolicht, maxLines = 1)
            Text(cardTitle(p.item), style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp))
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyLarge, color = HaiColors.Nevel, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            if (p.progress != null) Waterline(p.progress, Modifier.padding(top = 8.dp).fillMaxWidth(0.7f), height = 14.dp, amplitude = 1.dp, showFin = true)
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                DropPlayButton(
                    onClick = { nav.playNow(p.item) }, contentDescription = tr("Speel ${cardTitle(p.item)} af", "Play ${cardTitle(p.item)}"), size = 56.dp,
                    modifier = Modifier.focusRequester(playBtn).focusProperties { up = stage },
                )
                if (p.progress != null && p.item.directlyPlayable()) {
                    PillButton(tr("Vanaf begin", "From start"), { PreviewCache.put(p.item); nav.play(p.item.id, 0L) }, icon = Icons.Filled.Replay,
                        modifier = Modifier.focusProperties { up = stage })
                }
                val seriesId = when (p.item.type) {
                    BaseItemKind.EPISODE -> p.item.seriesId
                    BaseItemKind.SERIES -> p.item.id
                    else -> null
                }
                if (seriesId != null) PillButton(tr("Afleveringen", "Episodes"), { nav.open(seriesId) }, icon = Icons.AutoMirrored.Filled.List,
                    modifier = Modifier.focusProperties { up = stage })
            }
            // De volgende keuzes, klein en gedimd (geen focusdoel: links/rechts op de kaart bladert erheen)
            val next = (picks.drop(pos + 1) + picks.take(pos)).take(4)
            if (next.isNotEmpty()) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                next.forEach { n -> NextThumb(n, Modifier.weight(1f)) }
                repeat(4 - next.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun NuStage(p: Pick, focused: Boolean, accent: Color) {
    val images = LocalImages.current
    val reduce = LocalReduceMotion.current
    val lowEnd = LocalLowEnd.current
    val shape = RoundedCornerShape(24.dp)
    val scale by animateFloatAsState(if (focused) 1f else 0.97f, HaiMotion.spatial(reduce), label = "nu")
    val glow by animateDpAsState(if (focused && !lowEnd) 26.dp else 0.dp, HaiMotion.effect(reduce), label = "nugloed")
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            // Focus: Schuim-rand + Biolicht-gloed (altijd zichtbaar, niet alleen kleur)
            .then(if (glow > 0.dp) Modifier.shadow(glow, shape, clip = false, ambientColor = HaiColors.Biolicht, spotColor = HaiColors.Biolicht) else Modifier)
            .border(if (focused) 3.dp else 1.dp, if (focused) HaiColors.Schuim else accent.copy(alpha = 0.25f), shape)
            .clip(shape).background(HaiColors.Diep),
    ) {
        Crossfade(p.item, animationSpec = tween(if (reduce) 120 else 300), label = "nubeeld") { item ->
            val url = remember(item.id) { images.hero(item, true) }
            val blurImage = Spoilers.hidesImage(item.hidesSpoilers(), url, item.id)
            NetImage(if (blurImage) Spoilers.lowRes(url) else url, Modifier.fillMaxSize().diveImage(item.id, 24.dp, "nu").spoilerBlur(blurImage))
        }
    }
}

@Composable
private fun NextThumb(p: Pick, modifier: Modifier) {
    val images = LocalImages.current
    val url = remember(p.item.id) { images.wide(p.item, 320) }
    val blurImage = Spoilers.hidesImage(p.item.hidesSpoilers(), url, p.item.id)
    Box(modifier.aspectRatio(16f / 9f).graphicsLayer { alpha = 0.55f }.clip(RoundedCornerShape(12.dp)).background(HaiColors.Diep)) {
        NetImage(if (blurImage) Spoilers.lowRes(url) else url, Modifier.fillMaxSize().spoilerBlur(blurImage))
    }
}

@Composable
private fun TvSkeleton() {
    Column(Modifier.padding(horizontal = TvSide)) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Box(Modifier.weight(1.15f).aspectRatio(16f / 9f).shimmer(RoundedCornerShape(24.dp)))
            Column(Modifier.weight(1f).align(Alignment.Bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(120.dp).height(12.dp).shimmer(RoundedCornerShape(4.dp)))
                Box(Modifier.fillMaxWidth(0.8f).height(36.dp).shimmer(RoundedCornerShape(8.dp)))
                Box(Modifier.fillMaxWidth(0.6f).height(16.dp).shimmer(RoundedCornerShape(6.dp)))
            }
        }
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(4) { Box(Modifier.width(250.dp).aspectRatio(16f / 9f).shimmer(RoundedCornerShape(16.dp))) }
        }
    }
}
