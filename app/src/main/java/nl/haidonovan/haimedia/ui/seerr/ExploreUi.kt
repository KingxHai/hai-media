package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.haidonovan.haimedia.ui.clipStart
import nl.haidonovan.haimedia.data.BrowseSource
import nl.haidonovan.haimedia.data.Seerr
import nl.haidonovan.haimedia.data.SeerrCollection
import nl.haidonovan.haimedia.data.SeerrCompany
import nl.haidonovan.haimedia.data.SeerrDiscover
import nl.haidonovan.haimedia.data.SeerrExplore
import nl.haidonovan.haimedia.data.SeerrGenre
import nl.haidonovan.haimedia.data.SeerrMediaType
import nl.haidonovan.haimedia.data.SeerrResult
import nl.haidonovan.haimedia.data.SeerrStatus
import nl.haidonovan.haimedia.ui.home.CardMetaStyle
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiFonts
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.PosterShape
import nl.haidonovan.haimedia.ui.SkeletonRow
import nl.haidonovan.haimedia.ui.focusRing

/** Hoeveel persoonlijke rijen er maximaal staan (rustig houden: samen met de vaste rijen ~8). */
private const val MAX_PERSONAL = 3

@Composable private fun side(): Dp = if (LocalIsTv.current) 48.dp else 20.dp

/**
 * Lege zoekbalk: persoonlijke rijen (omdat je keek, nieuwe seizoenen, collecties), dan trending/populair/binnenkort,
 * onderaan genre- en studio-/zendertegels. Lege rijen verdwijnen.
 */
fun LazyListScope.exploreSection(
    s: ExploreState,
    overrides: Map<String, SeerrStatus>,
    onOpen: (SeerrResult) -> Unit,
    onBrowse: (BrowseSource, String) -> Unit,
    onRetry: () -> Unit,
    onTrendingType: (SeerrMediaType?) -> Unit = {},
) {
    if (s.error != null && s.discover.isEmpty()) {
        item(key = "ontdek-fout") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(s.error, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Koraal)
                PillButton(tr("Opnieuw proberen", "Try again"), onRetry, style = PillStyle.Tonal)
            }
        }
        return
    }

    // Zenders bovenaan: compacte logotegels in hun eigen kleur (Netflix opent met de Top 10)
    item(key = "zenders-boven") {
        LazyRow(contentPadding = PaddingValues(start = side(), end = side(), top = 4.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(SeerrExplore.networks, key = { "nwb-${it.id}" }) { c -> NetworkChip(c) { onBrowse(BrowseSource.Network(c.id), c.name) } }
        }
    }

    // Persoonlijk: eerste "omdat je keek", nieuwe seizoenen, collecties, tweede "omdat je keek"
    val personal = buildList<Pair<String, @Composable () -> Unit>> {
        val because = s.because.orEmpty()
        fun addBecause(i: Int) = because.getOrNull(i)?.let { row ->
            add("omdat-${row.seed.type.api}-${row.seed.tmdbId}" to @Composable {
                ExploreRow(tr("OMDAT JE KEEK", "BECAUSE YOU WATCHED"), row.seed.title,
                    onSeeAll = { onBrowse(row.source, tr("Omdat je ${row.seed.title} keek", "Because you watched ${row.seed.title}")) }) {
                    items(row.items.distinctBy { it.key }, key = { it.key }) { r -> SeerrCard(r, overrides[r.key] ?: r.status) { onOpen(r) } }
                }
            })
        }
        addBecause(0)
        s.newSeasons?.takeIf { it.isNotEmpty() }?.let { list ->
            add("nieuwe-seizoenen" to @Composable {
                ExploreRow(tr("VAN JE SERIES", "FROM YOUR SHOWS"), tr("Nieuwe seizoenen", "New seasons"), onSeeAll = null) {
                    items(list.distinctBy { it.result.key }, key = { it.result.key }) { n -> SeerrCard(n.result, overrides[n.result.key] ?: n.result.status, badge = n.label) { onOpen(n.result) } }
                }
            })
        }
        s.collections?.takeIf { it.isNotEmpty() }?.let { list ->
            add("collecties" to @Composable {
                ExploreRow(tr("COLLECTIES", "COLLECTIONS"), tr("Maak de collectie compleet", "Complete the collection"), onSeeAll = null) {
                    items(list.distinctBy { "col-${it.id}" }, key = { "col-${it.id}" }) { c -> CollectionCard(c) { onBrowse(BrowseSource.Collection(c.id), c.name) } }
                }
            })
        }
        addBecause(1)
    }.take(MAX_PERSONAL)
    personal.forEach { (key, content) -> item(key = key) { content() } }
    val personalLoading = s.because == null || s.newSeasons == null || s.collections == null
    if (personalLoading && personal.isEmpty()) item(key = "persoonlijk-laden") { SkeletonRow(wide = false, count = 4) }

    // Vaste rijen
    if (s.discoverLoading) items(2, key = { "ontdek-laden-$it" }) { SkeletonRow(wide = false, count = 4) }
    else SeerrDiscover.entries.forEach { kind ->
        val list = s.discover[kind].orEmpty()
        if (list.isEmpty()) return@forEach
        item(key = "ontdek-${kind.name}") {
            if (kind == SeerrDiscover.TRENDING) {
                // Trending met filter: alles · films · series
                val type = s.trendingType
                val shown = if (type == null) list else s.trendingFiltered
                Column(Modifier.padding(bottom = 4.dp)) {
                    ExploreRowHeader(kind.kicker, kind.title, onSeeAll = { onBrowse(if (type == null) BrowseSource.Discover(kind) else BrowseSource.Trending(type), kind.title) })
                    LazyRow(contentPadding = PaddingValues(horizontal = side(), vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { nl.haidonovan.haimedia.ui.SelectPill(tr("Alles", "All"), type == null, { onTrendingType(null) }) }
                        item { nl.haidonovan.haimedia.ui.SelectPill(tr("Films", "Movies"), type == SeerrMediaType.MOVIE, { onTrendingType(SeerrMediaType.MOVIE) }) }
                        item { nl.haidonovan.haimedia.ui.SelectPill(tr("Series", "Shows"), type == SeerrMediaType.TV, { onTrendingType(SeerrMediaType.TV) }) }
                    }
                    val tvRow = LocalIsTv.current
                    if (shown == null) SkeletonRow(wide = false, count = 4)
                    else LazyRow(contentPadding = PaddingValues(horizontal = side(), vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (tvRow) 18.dp else 12.dp)) {
                        items(shown.distinctBy { it.key }, key = { it.key }) { r -> SeerrCard(r, overrides[r.key] ?: r.status) { onOpen(r) } }
                        if (tvRow) item(key = "see-all") {
                            nl.haidonovan.haimedia.ui.SeeAllTile({ onBrowse(if (type == null) BrowseSource.Discover(kind) else BrowseSource.Trending(type), kind.title) }, nl.haidonovan.haimedia.ui.cardWidth(false, true), 2f / 3f, kind.title)
                        }
                    }
                }
            } else ExploreRow(kind.kicker, kind.title, onSeeAll = { onBrowse(BrowseSource.Discover(kind), kind.title) }) {
                items(list.distinctBy { it.key }, key = { it.key }) { r -> SeerrCard(r, overrides[r.key] ?: r.status) { onOpen(r) } }
            }
        }
    }

    // Tegels
    if (s.movieGenres.isNotEmpty()) item(key = "genres-film") {
        TileRow(tr("GENRES", "GENRES"), tr("Films per genre", "Movies by genre")) {
            items(s.movieGenres.distinctBy { "gm-${it.id}" }, key = { "gm-${it.id}" }) { g -> GenreTile(g) { onBrowse(BrowseSource.Genre(SeerrMediaType.MOVIE, g.id), g.name) } }
        }
    }
    if (s.tvGenres.isNotEmpty()) item(key = "genres-tv") {
        TileRow(tr("GENRES", "GENRES"), tr("Series per genre", "Shows by genre")) {
            items(s.tvGenres.distinctBy { "gt-${it.id}" }, key = { "gt-${it.id}" }) { g -> GenreTile(g) { onBrowse(BrowseSource.Genre(SeerrMediaType.TV, g.id), g.name) } }
        }
    }
    if (!s.discoverLoading) {
        item(key = "studios") {
            TileRow(tr("STUDIO'S", "STUDIOS"), tr("Films van", "Movies from")) {
                items(SeerrExplore.studios, key = { "st-${it.id}" }) { c -> CompanyTile(c) { onBrowse(BrowseSource.Studio(c.id), c.name) } }
            }
        }
    }
}

/** Kicker in Mono boven de rijtitel, met "alles →" zoals op Home. */
@Composable
fun ExploreRowHeader(kicker: String?, title: String, onSeeAll: (() -> Unit)?) {
    val tv = LocalIsTv.current
    Row(Modifier.fillMaxWidth().padding(start = side(), end = side() - 6.dp, top = if (tv) 18.dp else 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            kicker?.let { Text(it, style = CardMetaStyle.copy(fontSize = 10.sp, letterSpacing = 1.2.sp), color = HaiColors.Biolicht, maxLines = 1) }
            Text(title, style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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

@Composable
fun ExploreRow(kicker: String?, title: String, onSeeAll: (() -> Unit)?, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(bottom = 4.dp)) {
        ExploreRowHeader(kicker, title, onSeeAll)
        val tv = LocalIsTv.current
        val sidePad = side()
        nl.haidonovan.haimedia.ui.TvRowPivot { LazyRow(
            modifier = if (tv) Modifier.padding(start = sidePad - nl.haidonovan.haimedia.ui.TvRowInset).clipStart() else Modifier,
            contentPadding = if (tv) PaddingValues(start = nl.haidonovan.haimedia.ui.TvRowInset, end = sidePad, top = 4.dp, bottom = 4.dp) else PaddingValues(horizontal = sidePad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp),
        ) {
            content()
            // TV: "All" as the last poster-sized tile (the header link is hidden there)
            if (tv && onSeeAll != null) item(key = "see-all") { nl.haidonovan.haimedia.ui.SeeAllTile(onSeeAll, nl.haidonovan.haimedia.ui.cardWidth(false, true), 2f / 3f, title) }
        } }
    }
}

@Composable
private fun TileRow(kicker: String, title: String, content: LazyListScope.() -> Unit) = ExploreRow(kicker, title, onSeeAll = null, content)

/** Collectieposter met "2 VAN 4". Tik = de delen in een grid. */
@Composable
fun CollectionCard(c: SeerrCollection, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val w = nl.haidonovan.haimedia.ui.cardWidth(false, LocalIsTv.current)
    Column(Modifier.width(w)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).focusRing(interaction, PosterShape).clip(PosterShape).background(HaiColors.Diep)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics { contentDescription = "${c.name}, ${c.progressLabel}" },
        ) {
            Icon(Icons.Filled.Movie, null, Modifier.align(Alignment.Center).size(32.dp), tint = HaiColors.Outline)
            NetImage(Seerr.poster(c.posterPath), Modifier.fillMaxSize())
            Text(c.progressLabel.uppercase(), style = MaterialTheme.typography.labelSmall, color = HaiColors.Abyss, maxLines = 1,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(HaiColors.Biolicht, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = HaiFonts.Display), color = HaiColors.Schuim, modifier = Modifier.padding(horizontal = 2.dp))
        Text(tr("COLLECTIE", "COLLECTION"), style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

private val TileShape = RoundedCornerShape(16.dp)

@Composable
private fun tileWidth(): Dp = if (LocalIsTv.current) 240.dp else 168.dp

/** Genretegel: een achtergrond uit het genre, donker verloop, naam in Bricolage. */
@Composable
fun GenreTile(g: SeerrGenre, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.width(tileWidth()).aspectRatio(16f / 9f).focusRing(interaction, TileShape).clip(TileShape).background(HaiColors.Diep2)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = g.name },
    ) {
        g.backdrops.firstOrNull()?.let { NetImage(Seerr.backdrop(it, "w300"), Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(HaiColors.Abyss.copy(alpha = 0.15f), HaiColors.Abyss.copy(alpha = 0.85f)))))
        Text(g.name, style = MaterialTheme.typography.titleSmall.copy(fontFamily = HaiFonts.Display, fontWeight = FontWeight.Bold), color = HaiColors.Schuim,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
    }
}

/** Studio-/zendertegel: wit logo op Diep2, of de naam als er geen logo is. */
/** Kleine logotegel voor een zender (boven op Aanvragen), in de huiskleur met een accentstreep. */
@Composable
fun NetworkChip(c: SeerrCompany, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    val bg = c.backdrop?.let { Color(it) } ?: HaiColors.Diep2
    val accent = c.accent?.let { Color(it) } ?: HaiColors.Biolicht
    Box(
        Modifier.width(if (LocalIsTv.current) 150.dp else 104.dp).height(if (LocalIsTv.current) 64.dp else 48.dp)
            .focusRing(interaction, shape).clip(shape).background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = c.name },
        contentAlignment = Alignment.Center,
    ) {
        val logo = SeerrExplore.whiteLogo(c.logoPath)
        if (logo == null) Text(c.name, style = MaterialTheme.typography.labelLarge, color = HaiColors.Schuim)
        else NetImage(logo, Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 11.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(accent))
    }
}

@Composable
fun CompanyTile(c: SeerrCompany, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.width(tileWidth()).aspectRatio(16f / 9f).focusRing(interaction, TileShape).clip(TileShape)
            .background(Brush.linearGradient(listOf(HaiColors.Diep2, HaiColors.Diep)))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = c.name },
        contentAlignment = Alignment.Center,
    ) {
        val logo = SeerrExplore.whiteLogo(c.logoPath)
        if (logo == null) Text(c.name, style = MaterialTheme.typography.titleMedium.copy(fontFamily = HaiFonts.Display, fontWeight = FontWeight.Bold),
            color = HaiColors.Schuim, textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp))
        else NetImage(logo, Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 22.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
    }
}
