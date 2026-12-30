package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.ui.diepte.Waterline
import nl.haidonovan.haimedia.ui.diepte.diveImage
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/** Kaartbreedte; op TV iets groter (bankafstand). */
fun cardWidth(wide: Boolean, tv: Boolean): Dp = when {
    wide && tv -> 300.dp
    wide -> 250.dp
    tv -> 150.dp
    else -> 124.dp
}

/** Posters 16 dp, brede kaarten 20 dp (Diepte). */
val PosterShape = RoundedCornerShape(16.dp)
val WideShape = RoundedCornerShape(20.dp)

/** Horizontale rij kaarten met kop en optioneel "Alles →". */
@Composable
fun MediaRow(
    title: String,
    items: List<BaseItemDto>,
    wide: Boolean,
    onOpen: (BaseItemDto) -> Unit,
    modifier: Modifier = Modifier,
    onPlay: ((BaseItemDto) -> Unit)? = null,
    onSeeAll: (() -> Unit)? = null,
    emptyText: String? = null,
) {
    if (items.isEmpty() && emptyText == null) return
    val tv = LocalIsTv.current
    Column(modifier.padding(vertical = 10.dp)) {
        SectionHeader(title, onSeeAll = onSeeAll?.takeIf { items.isNotEmpty() })
        if (items.isEmpty()) { EmptyRowHint(emptyText!!); return@Column }
        TvRowPivot { LazyRow(
            modifier = if (tv) Modifier.padding(start = 48.dp - TvRowInset).clipStart() else Modifier,
            contentPadding = if (tv) PaddingValues(start = TvRowInset, end = 48.dp, top = 14.dp, bottom = 14.dp) else PaddingValues(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(items.distinctBy { it.id }, key = { it.id }) { item -> MediaCard(item, wide, onOpen, onPlay = onPlay) }
            if (tv && onSeeAll != null) item(key = "see-all") { SeeAllTile(onSeeAll, cardWidth(wide, tv), if (wide) 16f / 9f else 2f / 3f, title) }
        } }
    }
}

/** TalkBack-tekst van een kaart: "Dune, 2021, 2 u 35, niet gezien". Zonder afleveringstitel bij "Geen spoilers". */
fun cardDescription(item: BaseItemDto): String = listOfNotNull(
    cardTitle(item),
    cardSubtitle(item, Spoilers.hides(item)),
    item.runTimeTicks?.takeIf { it > 0 }?.let { formatRuntime(it) },
    when {
        item.userData?.played == true -> tr("gezien", "watched")
        (item.userData?.playedPercentage ?: 0.0) > 0 -> tr("${item.userData?.playedPercentage?.toInt()} procent gezien", "${item.userData?.playedPercentage?.toInt()} percent watched")
        item.isPlayable() -> tr("niet gezien", "not watched")
        else -> null
    },
).joinToString(", ")

/**
 * Poster (2:3, 16 dp) of brede kaart (16:9, 20 dp). Tik = detail (duik), lang drukken / lang OK = duik + afspelen.
 * Focus = omhoog + Biolicht-gloed + 2 dp Schuim-rand. Voortgang als waterlijn.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard(
    item: BaseItemDto,
    wide: Boolean,
    onOpen: (BaseItemDto) -> Unit,
    modifier: Modifier = Modifier,
    onPlay: ((BaseItemDto) -> Unit)? = null,
    width: Dp? = null,
    showText: Boolean = true,
) {
    val images = LocalImages.current
    val tv = LocalIsTv.current
    val haptic = LocalHapticFeedback.current
    val hide = item.hidesSpoilers()
    val baseUrl = remember(item.id, wide) { if (wide) images.wide(item) else images.poster(item) }
    val blurImage = Spoilers.hidesImage(hide, baseUrl, item.id)
    val url = if (blurImage) Spoilers.lowRes(baseUrl) else baseUrl
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val w = width ?: cardWidth(wide, tv)
    val shape = if (wide) WideShape else PosterShape
    val canDive = onPlay != null && (item.isPlayable() || item.type == BaseItemKind.SERIES)
    val desc = cardDescription(item)
    Column(modifier.then(if (width == null) Modifier.width(w) else Modifier.fillMaxWidth())) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                .focusRing(interaction, shape)
                .clip(shape)
                .background(HaiColors.Diep)
                .combinedClickable(
                    interactionSource = interaction, indication = null,
                    onLongClickLabel = if (canDive) tr("Duik erin en speel af", "Dive in and play") else null,
                    onLongClick = if (canDive) ({ haptic.performHapticFeedback(HapticFeedbackType.LongPress); PreviewCache.put(item); onPlay!!(item) }) else null,
                    onClick = { PreviewCache.put(item); onOpen(item) },
                )
                .semantics { contentDescription = desc },
        ) {
            Icon(Icons.Filled.Movie, null, Modifier.align(Alignment.Center).size(32.dp), tint = HaiColors.Outline)
            NetImage(url, Modifier.fillMaxSize().diveImage(item.id, if (wide) 20.dp else 16.dp).spoilerBlur(blurImage))
            CardBadges(item)
            SpoilerRevealButton(hide, item.id)
            val pct = item.userData?.playedPercentage
            if (pct != null && pct > 0 && item.userData?.played != true) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(BottomScrim).padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Waterline(pct.toFloat() / 100f, height = 8.dp, amplitude = 1.dp, wavelength = 36.dp)
                }
            }
        }
        if (showText) {
            Spacer(Modifier.height(8.dp))
            Text(
                cardTitle(item), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall, color = HaiColors.Schuim,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            )
            cardSubtitle(item, hide)?.let {
                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = HaiColors.Nevel, modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp))
            }
        }
    }
}

@Composable
private fun BoxScope.CardBadges(item: BaseItemDto) {
    val ud = item.userData ?: return
    val unplayed = ud.unplayedItemCount ?: 0
    when {
        item.isFolder == true && unplayed > 0 -> Text(
            if (unplayed > 99) "99+" else unplayed.toString(),
            style = MaterialTheme.typography.labelSmall, color = HaiColors.Abyss,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                .background(HaiColors.Biolicht, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        ud.played -> Box(
            Modifier.align(Alignment.TopEnd).padding(8.dp).size(22.dp).background(HaiColors.Abyss.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Check, tr("Gezien", "Watched"), Modifier.size(14.dp), tint = HaiColors.Biolicht) }
    }
}

/** Brede bibliotheek-tegel. */
@Composable
fun LibraryTile(lib: BaseItemDto, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val images = LocalImages.current
    val url = remember(lib.id) { images.wide(lib, 640) }
    val interaction = remember { MutableInteractionSource() }
    val hasOwnImage = lib.imageTags?.containsKey(org.jellyfin.sdk.model.api.ImageType.PRIMARY) == true
    Column(modifier) {
        Surface(
            onClick = onClick, shape = WideShape, color = HaiColors.Diep, interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusRing(interaction, WideShape),
        ) {
            Box(contentAlignment = Alignment.BottomStart) {
                if (hasOwnImage) NetImage(url, Modifier.fillMaxSize(), contentDescription = lib.name)
                else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(HaiColors.Diep2, HaiColors.Abyss))))
                Icon(libraryIcon(lib.collectionType), null, Modifier.align(Alignment.TopStart).padding(12.dp).size(22.dp), tint = HaiColors.Schuim.copy(alpha = 0.85f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(lib.name.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp))
    }
}

/** Rond portret voor cast en personen. */
@Composable
fun PersonCard(name: String, role: String?, imageUrl: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val size = if (LocalIsTv.current) 110.dp else 88.dp
    Column(modifier.width(size + 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick, shape = CircleShape, color = HaiColors.Diep, interactionSource = interaction,
            modifier = Modifier.padding(top = 6.dp).size(size).focusRing(interaction, CircleShape, 1.08f)
                .semantics { contentDescription = listOfNotNull(name, role).joinToString(", ") },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Person, null, Modifier.size(size * 0.45f), tint = HaiColors.Nevel)
                NetImage(imageUrl, Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(name, style = MaterialTheme.typography.bodySmall, fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold, maxLines = 2,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, color = HaiColors.Schuim)
        role?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1,
                textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Verloop onder tekst op beelden: naar Abyss, niet naar zwart. */
val BottomScrim = Brush.verticalGradient(listOf(Color.Transparent, HaiColors.Abyss.copy(alpha = 0.85f)))

fun BaseItemDto.isPlayable(): Boolean =
    type in listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO, BaseItemKind.TRAILER)

fun cardTitle(item: BaseItemDto): String =
    if (item.type == BaseItemKind.EPISODE) item.seriesName ?: item.name.orEmpty() else item.name.orEmpty()

/** "S2 E4 · Titel" voor afleveringen (zonder titel als [hideSpoiler]), anders het jaartal. */
fun cardSubtitle(item: BaseItemDto, hideSpoiler: Boolean = false): String? = when (item.type) {
    BaseItemKind.EPISODE -> if (hideSpoiler) episodeCode(item) ?: Spoilers.episodeTitle(item.indexNumber) else buildString {
        episodeCode(item)?.let { append(it).append(" · ") }
        append(item.name.orEmpty())
    }
    BaseItemKind.SERIES -> item.productionYear?.let { y ->
        val end = item.endDate?.year
        when {
            item.status == "Continuing" -> tr("$y – nu", "$y – now")
            end != null && end != y -> "$y – $end"
            else -> "$y"
        }
    }
    else -> item.productionYear?.toString()
}

fun episodeCode(item: BaseItemDto): String? =
    if (item.parentIndexNumber != null && item.indexNumber != null) "S${item.parentIndexNumber} E${item.indexNumber}" else null

/**
 * Wat de kaart al weet, zodat de detailpagina meteen met hetzelfde beeld en dezelfde titel staat
 * terwijl de volledige gegevens nog laden (de duik verspringt dan niet).
 */
object PreviewCache {
    private val map = object : LinkedHashMap<java.util.UUID, BaseItemDto>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<java.util.UUID, BaseItemDto>?) = size > 64
    }
    @Synchronized fun put(item: BaseItemDto) { map[item.id] = item }
    @Synchronized fun get(id: java.util.UUID): BaseItemDto? = map[id]
}

/** Startpositie in ms: hervat als er een positie is. */
fun BaseItemDto.resumeMs(): Long = (userData?.playbackPositionTicks ?: 0L) / 10_000
