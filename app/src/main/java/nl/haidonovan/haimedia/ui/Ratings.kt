package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.dec

import nl.haidonovan.haimedia.i18n.tr

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/**
 * Beoordelingen zoals de server ze heeft:
 * - CommunityRating (★, meestal TMDb; met een IMDb/MDBList-plugin op de server de IMDb-score)
 * - CriticRating = Rotten Tomatoes Tomatometer (%), door de OMDb/MDBList-metadata op de server
 * Plus links naar IMDb / TMDb / Rotten Tomatoes / Letterboxd op basis van de ProviderIds.
 */
object Ratings {
    /** Rotten Tomatoes noemt ≥ 60% "fresh". */
    fun isFresh(critic: Float) = critic >= 60f
    fun freshColor(critic: Float) = if (isFresh(critic)) Color(0xFFFF6B4A) else Color(0xFF9DB36A)

    fun communityText(r: Float) = "★ " + dec(r.toDouble())
    fun criticText(r: Float) = "RT ${r.toInt()}%"

    data class Link(val label: String, val url: String)

    fun links(item: BaseItemDto): List<Link> {
        // Afleveringen: link naar de serie zelf heeft weinig zin zonder serie-ids; we gebruiken wat het item heeft
        val ids = item.providerIds.orEmpty().mapKeys { it.key.lowercase() }
        val imdb = ids["imdb"]?.takeIf { it.isNotBlank() }
        val tmdb = ids["tmdb"]?.takeIf { it.isNotBlank() }
        val isMovie = item.type == BaseItemKind.MOVIE
        val isShow = item.type == BaseItemKind.SERIES
        val title = item.name.orEmpty()
        return buildList {
            imdb?.let { add(Link("IMDb", "https://www.imdb.com/title/$it/")) }
            tmdb?.let { if (isMovie) add(Link("TMDb", "https://www.themoviedb.org/movie/$it")) else if (isShow) add(Link("TMDb", "https://www.themoviedb.org/tv/$it")) }
            if ((isMovie || isShow) && title.isNotBlank())
                add(Link("Rotten Tomatoes", "https://www.rottentomatoes.com/search?search=" + Uri.encode(title)))
            if (isMovie) when {
                tmdb != null -> add(Link("Letterboxd", "https://letterboxd.com/tmdb/$tmdb/"))
                imdb != null -> add(Link("Letterboxd", "https://letterboxd.com/imdb/$imdb/"))
            }
        }
    }
}

/** Score-badges (★ en Rotten Tomatoes) voor de detailpagina; niets als de server geen scores heeft. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RatingBadges(item: BaseItemDto, modifier: Modifier = Modifier) {
    val community = item.communityRating
    val critic = item.criticRating
    if (community == null && critic == null) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        community?.let { ScoreBadge(Ratings.communityText(it), tr("publiek", "audience"), HaiColors.Star) }
        critic?.let { ScoreBadge("${it.toInt()}%", "Rotten Tomatoes", Ratings.freshColor(it), dot = true) }
    }
}

@Composable
private fun ScoreBadge(value: String, label: String, color: Color, dot: Boolean = false) {
    Row(
        Modifier.background(HaiColors.Diep2, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot) Box(Modifier.size(9.dp).background(color, CircleShape))
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = if (dot) HaiColors.Schuim else color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel)
    }
}

/** "Bekijk op" — links naar IMDb, TMDb, Rotten Tomatoes en Letterboxd (opent in de browser of de app). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExternalLinks(item: BaseItemDto, modifier: Modifier = Modifier) {
    // TV: often no browser, and Google TV review rejects dead links
    if (LocalIsTv.current) return
    val links = Ratings.links(item)
    if (links.isEmpty()) return
    val ctx = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Bekijk op", "View on"), style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            links.forEach { l ->
                Surface(
                    onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                    shape = RoundedCornerShape(999.dp), color = Color.Transparent,
                    border = androidx.compose.foundation.BorderStroke(1.dp, HaiColors.Outline),
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(l.label, style = MaterialTheme.typography.labelLarge, color = HaiColors.Schuim)
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(14.dp), tint = HaiColors.Nevel)
                    }
                }
            }
        }
    }
}
