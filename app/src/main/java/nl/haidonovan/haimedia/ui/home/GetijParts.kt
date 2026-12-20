package nl.haidonovan.haimedia.ui.home

import nl.haidonovan.haimedia.ui.SeeAllTile
import nl.haidonovan.haimedia.ui.clipStart
import nl.haidonovan.haimedia.data.ServerBrand
import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import nl.haidonovan.haimedia.data.SortOption
import nl.haidonovan.haimedia.ui.Spoilers
import nl.haidonovan.haimedia.ui.SpoilerRevealButton
import nl.haidonovan.haimedia.ui.hidesSpoilers
import nl.haidonovan.haimedia.ui.spoilerBlur
import nl.haidonovan.haimedia.ui.withoutSpoilers
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiFonts
import nl.haidonovan.haimedia.ui.LocalImages
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PreviewCache
import nl.haidonovan.haimedia.ui.cardDescription
import nl.haidonovan.haimedia.ui.cardTitle
import nl.haidonovan.haimedia.ui.diepte.Waterline
import nl.haidonovan.haimedia.ui.diepte.diveImage
import nl.haidonovan.haimedia.ui.focusRing
import nl.haidonovan.haimedia.ui.resumeMs
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

// --- Kleine bouwstenen van Getij (telefoon + TV) ------------------------------------------

/** App-icoon (vin) + "Hai Media" in Bricolage; "Hai" in Biolicht. */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(modifier, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(nl.haidonovan.haimedia.R.drawable.ic_logo), contentDescription = null,
            modifier = Modifier.padding(end = 8.dp).size(30.dp),
        )
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = HaiColors.Biolicht)) { append("Hai") }
                withStyle(SpanStyle(color = HaiColors.Schuim)) { append(" Media") }
            },
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

/** Reden-label in Mono, Biolicht, ruim gespatieerd ("VERDER · 1 VAN 5"). */
val KickerStyle = TextStyle(fontFamily = HaiFonts.Mono, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.2.sp)

/** Kleine metaregel onder kaarten in Mono ("S1 E7 · nog 41 min"). */
val CardMetaStyle = TextStyle(fontFamily = HaiFonts.Mono, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp)

fun Pick.kickerText(page: Int, count: Int): String =
    if (showsPosition && count > 1) tr("$kicker · ${page + 1} VAN $count", "$kicker · ${page + 1} OF $count") else kicker

/** Huidige tijd, per minuut bijgewerkt (voor "eindigt om …"). */
@Composable
fun rememberMinuteClock(): State<LocalTime> = produceState(LocalTime.now()) {
    while (true) {
        val now = LocalTime.now()
        delay((60 - now.second) * 1000L + 50)
        value = LocalTime.now()
    }
}

private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

/** "S2 E4 · nog 24 min · eindigt om 22:07". */
fun Pick.metaWithEnd(now: LocalTime): String =
    listOfNotNull(meta.ifEmpty { null }, remainingMin?.let { tr("eindigt om ${now.plusMinutes(it.toLong()).format(hhmm)}", "ends at ${now.plusMinutes(it.toLong()).format(hhmm)}") }).joinToString(" · ")

fun BaseItemDto.directlyPlayable() = type == BaseItemKind.MOVIE || type == BaseItemKind.EPISODE ||
    type == BaseItemKind.VIDEO || type == BaseItemKind.MUSIC_VIDEO

/** Play-knop: films/afleveringen meteen afspelen; een serie duikt naar detail en speelt daar de volgende aflevering. */
fun Nav.playNow(item: BaseItemDto) {
    PreviewCache.put(item)
    if (item.directlyPlayable()) play(item.id, item.resumeMs()) else dive(item.id)
}

/** Welke rij "alles →" opent. */
enum class HomeRow(private val nl: String, private val en: String) {
    VERDER("Verder kijken", "Continue watching"), VOLGENDE("Volgende afleveringen", "Next up"), NIEUW("Nieuw", "New");
    val title: String get() = if (this == NIEUW) ServerBrand.newLabel else tr(nl, en)
}

/** "alles →": de volledige lijst in het bibliotheekscherm, met de juiste sortering en filter. */
fun Nav.seeAll(filter: HomeFilter, row: HomeRow) {
    if (row == HomeRow.VOLGENDE) { nextUp(filter.library?.id); return }
    val sort = when (row) {
        HomeRow.VERDER -> SortOption.DATE_PLAYED
        HomeRow.NIEUW -> SortOption.DATE_ADDED
        HomeRow.VOLGENDE -> SortOption.DATE_PLAYED
    }
    val unplayed = false
    val name = when (row) {
        HomeRow.VERDER -> tr("Laatst gekeken", "Last watched")
        HomeRow.NIEUW -> tr("Nieuw", "New")
        HomeRow.VOLGENDE -> tr("Volgende afleveringen", "Next up")
    }
    when (filter.kind) {
        FilterKind.BIBLIOTHEEK -> filter.library?.let { library(it, sort, unplayed) }
        FilterKind.FILMS -> allLibraries(tr("$name · Films", "$name · Movies"), CollectionType.MOVIES, sort, unplayed)
        FilterKind.SERIES -> allLibraries(tr("$name · Series", "$name · Shows"), CollectionType.TVSHOWS, sort, unplayed)
        FilterKind.ALLES -> allLibraries(name, null, sort, unplayed)
    }
}

// --- Filterrij ------------------------------------------------------------------------------

/** Filterchip zoals de mockup: gekozen = Schuim gevuld met Abyss-tekst en vet (niet alleen kleur). */
@Composable
fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val tv = LocalIsTv.current
    Surface(
        onClick = onClick, shape = CircleShape, interactionSource = interaction,
        color = if (selected) HaiColors.Schuim else Color.Transparent,
        contentColor = if (selected) HaiColors.Abyss else HaiColors.Nevel,
        border = if (selected) null else BorderStroke(1.dp, HaiColors.Nevel.copy(alpha = 0.35f)),
        modifier = modifier.focusRing(interaction, CircleShape, 1.06f)
            .semantics { contentDescription = if (selected) tr("Filter $text, gekozen", "Filter $text, selected") else tr("Filter $text", "Filter $text") },
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge, maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = if (tv) 18.dp else 14.dp, vertical = if (tv) 9.dp else 7.dp),
        )
    }
}

@Composable
fun FilterRow(filters: List<HomeFilter>, selected: String, onSelect: (HomeFilter) -> Unit, modifier: Modifier = Modifier, side: Dp = 16.dp) {
    if (filters.size < 2) return
    // Compact: de chips zijn zelf de ruimte tussen kop en posters (tikvlak 40 dp i.p.v. de standaard 48 dp marge)
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 40.dp,
    ) {
        LazyRow(
            modifier, contentPadding = PaddingValues(start = side, end = side, top = 0.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            items(filters, key = { it.key }) { f -> FilterChip(f.label, f.key == selected, { onSelect(f) }) }
        }
    }
}

// --- Rijen ----------------------------------------------------------------------------------

/** Kop van een compacte rij: titel in Bricolage, "alles →" in Biolicht. */
@Composable
fun RowHeader(title: String, onSeeAll: (() -> Unit)?, modifier: Modifier = Modifier, side: Dp = 16.dp) {
    val tv = LocalIsTv.current
    Row(modifier.fillMaxWidth().padding(start = side, end = side - 6.dp, top = if (tv) 18.dp else 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onSeeAll != null && !tv) { // TV: SeeAllTile at the end of the row
            val interaction = remember { MutableInteractionSource() }
            Surface(onClick = onSeeAll, shape = CircleShape, color = Color.Transparent, contentColor = HaiColors.Biolicht,
                interactionSource = interaction, modifier = Modifier.focusRing(interaction, CircleShape, 1.05f)
                    .semantics { contentDescription = tr("Alles van $title", "All of $title") }) {
                Text(tr("alles →", "all →"), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
            }
        }
    }
}

/**
 * Compacte kaart: breed (16:9, Verder kijken) of poster (2:3). Tik = detail (duik), lang = duik + afspelen.
 * [dive] uit als hetzelfde item ook op de Nu-kaart staat (één duik-element per id op het scherm).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeCard(
    e: RowEntry, wide: Boolean, width: Dp, nav: Nav, origin: String,
    modifier: Modifier = Modifier, onFocus: ((BaseItemDto) -> Unit)? = null,
) {
    val images = LocalImages.current
    val haptic = LocalHapticFeedback.current
    val tv = LocalIsTv.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(if (tv) 16.dp else 14.dp)
    val hide = e.item.hidesSpoilers()
    val url = remember(e.item.id, wide) { if (wide) images.wide(e.item, if (tv) 560 else 400) else images.poster(e.item, if (tv) 420 else 300) }
    val blurImage = Spoilers.hidesImage(hide, url, e.item.id)
    val shownUrl = if (blurImage) Spoilers.lowRes(url) else url
    val meta = e.meta.withoutSpoilers(e.item)
    val desc = listOfNotNull(cardDescription(e.item), meta, e.badge).joinToString(". ")
    Column(modifier.width(width)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                .onFocusChanged { if (it.isFocused) onFocus?.invoke(e.item) }
                .focusRing(interaction, shape)
                .clip(shape).background(HaiColors.Diep)
                .combinedClickable(
                    interactionSource = interaction, indication = null,
                    onLongClickLabel = tr("Duik erin en speel af", "Dive in and play"),
                    onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); PreviewCache.put(e.item); nav.dive(e.item.id, origin, url) },
                    onClick = { PreviewCache.put(e.item); nav.open(e.item.id, origin, url) },
                )
                .semantics { contentDescription = desc },
        ) {
            NetImage(shownUrl, Modifier.fillMaxSize().diveImage(e.item.id, if (tv) 16.dp else 14.dp, origin).spoilerBlur(blurImage))
            // Oogje alleen als er op deze kaart echt iets verborgen is (het beeld); de titel is hier de serie
            SpoilerRevealButton(blurImage, e.item.id)
            e.badge?.let {
                Text(it, style = CardMetaStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold), color = HaiColors.Biolicht,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(HaiColors.Abyss.copy(alpha = 0.78f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 3.dp))
            }
        }
        Text(cardTitle(e.item), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (wide) MaterialTheme.typography.titleSmall.copy(fontFamily = HaiFonts.Display, fontWeight = FontWeight.Bold, fontSize = if (tv) 15.sp else 13.sp)
            else MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontSize = if (tv) 14.sp else 12.sp),
            modifier = Modifier.padding(top = 6.dp))
        meta?.let { Text(it, style = CardMetaStyle.copy(fontSize = if (tv) 12.sp else 10.sp), color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        // Kleine, rechte waterlijn (geen golf op zo'n klein formaat)
        if (e.progress != null) Waterline(e.progress, Modifier.padding(top = 4.dp), height = 6.dp, amplitude = 0.dp, strokeWidth = 2.dp)
    }
}

/** Horizontale rij; verdwijnt als hij leeg is. */
@Composable
fun HomeRowStrip(
    title: String, entries: List<RowEntry>, wide: Boolean, nav: Nav, origin: String,
    onSeeAll: () -> Unit, side: Dp = 16.dp, onFocus: ((BaseItemDto) -> Unit)? = null,
    /** Extra regel onder de kop (bv. de filterchips van Nieuw); dan blijft het blok ook zichtbaar als de rij leeg is. */
    chips: (@Composable () -> Unit)? = null, empty: String? = null,
    /** Extra modifier op alleen de kaartenrij (bv. dimmen tijdens laden). */
    rowModifier: Modifier = Modifier,
) {
    if (entries.isEmpty() && chips == null) return
    val tv = LocalIsTv.current
    val width = when { wide && tv -> 250.dp; wide -> 150.dp; tv -> 140.dp; else -> 96.dp }
    Column {
        RowHeader(title, onSeeAll, side = side)
        chips?.invoke()
        if (entries.isEmpty()) {
            if (empty != null) Text(empty, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel,
                modifier = Modifier.padding(horizontal = side, vertical = 12.dp))
            return@Column
        }
        // Gewone Row (max. 10 kaarten): eenvoudiger en alle kaarten zijn meteen duik-bron
        nl.haidonovan.haimedia.ui.TvRowPivot { Row(
            rowModifier.then(if (tv) Modifier.padding(start = side - nl.haidonovan.haimedia.ui.TvRowInset).clipStart() else Modifier)
                .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(start = if (tv) nl.haidonovan.haimedia.ui.TvRowInset else side, end = side, top = if (tv) 12.dp else 4.dp, bottom = if (tv) 12.dp else 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 10.dp),
        ) {
            entries.forEach { e -> androidx.compose.runtime.key(e.item.id) { HomeCard(e, wide, width, nav, origin = origin, onFocus = onFocus) } }
            if (tv) SeeAllTile(onSeeAll, width, if (wide) 16f / 9f else 2f / 3f, title)
        } }
    }
}

// --- Bibliotheken -----------------------------------------------------------------------------

fun countLabel(lib: BaseItemDto, n: Int?): String? = n?.let {
    when (lib.collectionType) {
        CollectionType.TVSHOWS -> if (it == 1) tr("1 serie", "1 show") else tr("$it series", "$it shows")
        else -> if (it == 1) tr("1 titel", "1 title") else tr("$it titels", "$it titles")
    }
}

/** Compacte bibliotheektegel (~54 dp): naam + aantal, artwork op de achtergrond met verloop. */
@Composable
fun LibraryChipTile(lib: BaseItemDto, count: Int?, art: BaseItemDto?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val images = LocalImages.current
    val tv = LocalIsTv.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    // Backdrop van een titel uit de bibliotheek; zonder die (nog niet geladen/geen) alleen de kleurvlak-tegel
    val url = remember(art?.id) { art?.let { images.backdrop(it, 640) } }
    val label = countLabel(lib, count)
    Surface(
        onClick = onClick, shape = shape, color = HaiColors.Diep2, interactionSource = interaction,
        modifier = modifier.height(if (tv) 72.dp else 54.dp).focusRing(interaction, shape, 1.04f)
            .semantics { contentDescription = listOfNotNull(lib.name, label).joinToString(", ") },
    ) {
        Box(contentAlignment = Alignment.BottomStart) {
            if (url != null) NetImage(url, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(HaiColors.Abyss.copy(alpha = 0.86f), HaiColors.Abyss.copy(alpha = 0.25f)))))
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(lib.name.orEmpty(), style = MaterialTheme.typography.titleSmall.copy(fontFamily = HaiFonts.Display, fontWeight = FontWeight.Bold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(label ?: " ", style = CardMetaStyle.copy(fontSize = 10.sp), color = HaiColors.Nevel, maxLines = 1)
            }
        }
    }
}

/** 2 kolommen tegels, als gewone rijen (de home is één lijst die eindigt). */
@Composable
fun LibraryGrid(libs: List<BaseItemDto>, counts: Map<UUID, Int>, nav: Nav, modifier: Modifier = Modifier, side: Dp = 16.dp, columns: Int = 2, art: Map<UUID, BaseItemDto> = emptyMap()) {
    if (libs.isEmpty()) return
    Column(modifier) {
        RowHeader(tr("Bibliotheken", "Libraries"), null, side = side)
        Column(Modifier.padding(horizontal = side, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            libs.chunked(columns).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { lib -> LibraryChipTile(lib, counts[lib.id], art[lib.id], { nav.library(lib) }, Modifier.weight(1f)) }
                    repeat(columns - pair.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Pagina-stipjes onder de Nu-kaart; de actieve is langer (niet alleen kleur). */
@Composable
fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    if (count < 2) return
    Row(modifier.semantics { contentDescription = tr("Kaart ${current + 1} van $count", "Card ${current + 1} of $count") }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(count) { i ->
            Box(Modifier.width(if (i == current) 18.dp else 6.dp).height(6.dp)
                .background(if (i == current) HaiColors.Biolicht else HaiColors.Nevel.copy(alpha = 0.4f), CircleShape))
        }
    }
}
