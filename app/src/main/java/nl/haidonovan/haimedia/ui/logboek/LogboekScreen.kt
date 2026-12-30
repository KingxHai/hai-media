package nl.haidonovan.haimedia.ui.logboek

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.ui.EmptyState
import nl.haidonovan.haimedia.ui.ErrorState
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiFonts
import nl.haidonovan.haimedia.ui.LocalImages
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.spoilerBlur
import nl.haidonovan.haimedia.ui.PageTitle
import nl.haidonovan.haimedia.ui.SelectPill
import nl.haidonovan.haimedia.ui.focusRing
import nl.haidonovan.haimedia.ui.shimmer
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

data class LogboekState(
    val loading: Boolean = true,
    val error: String? = null,
    val entries: List<LogEntry> = emptyList(),
    /** Ruwe items voor de plaatjes (id → item). */
    val items: Map<UUID, BaseItemDto> = emptyMap(),
    val capped: Boolean = false,
    val period: LogPeriod = LogPeriod.YEAR,
)

class LogboekViewModel(private val repo: LibraryRepository) : ViewModel() {
    val state = MutableStateFlow(LogboekState())

    init { load() }

    fun load() = viewModelScope.launch {
        state.value = state.value.copy(loading = state.value.entries.isEmpty(), error = null)
        runCatching { repo.watchHistory() }
            .onSuccess { h ->
                val played = h.played.mapNotNull { it.toLogEntry() }
                // Deels gekeken: alleen als er echt een hervatpunt is (en niet al in "gezien")
                val partial = h.resumable.mapNotNull { it.toLogEntry() }.filter { !it.played && it.positionTicks > 0 }
                state.value = state.value.copy(
                    loading = false, error = null,
                    entries = Logboek.merge(played, partial),
                    items = (h.played + h.resumable).associateBy { it.id },
                    capped = h.capped,
                )
            }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                state.value = state.value.copy(loading = false, error = it.message ?: tr("Logboek laden mislukt", "Couldn't load the logbook"))
            }
    }

    fun setPeriod(p: LogPeriod) { state.value = state.value.copy(period = p) }
}

/** Ik → Logboek: wat je keek, met cijfers per periode en een tijdlijn per dag. */
@Composable
fun LogboekScreen(repo: LibraryRepository, nav: Nav) {
    val vm = viewModel { LogboekViewModel(repo) }
    val s by vm.state.collectAsState()
    val today = remember { LocalDate.now() }
    val side = if (LocalIsTv.current) 48.dp else 20.dp

    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Logboek", "Logbook"))
        when {
            s.loading -> LoadingSkeleton(side)
            s.error != null -> ErrorState(s.error!!, { vm.load() })
            s.entries.isEmpty() -> EmptyState(
                Icons.Filled.History, tr("Nog niets gekeken", "Nothing watched yet"),
                tr("Zodra je films of afleveringen kijkt, houdt Hai Media hier bij wat je zag, met je uren, favoriete series en genres.", "Once you watch movies or episodes, Hai Media keeps track here of what you saw, with your hours, favourite shows and genres."),
            )
            else -> {
                val stats = remember(s.entries, s.period, today) { Logboek.stats(s.entries, s.period, today) }
                val days = remember(s.entries, s.period, today) { Logboek.days(Logboek.inPeriod(s.entries, s.period, today), today) }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                    item(key = "periode") { PeriodChips(s.period, vm::setPeriod, side) }
                    item(key = "cijfers") { Numbers(stats, s.period, side) }
                    if (stats.hours > 0) item(key = "grafiek") { BarChart(stats, side) }
                    if (stats.topSeries.isNotEmpty()) item(key = tr("series", "shows")) {
                        TopList(tr("Top series", "Top shows"), stats.topSeries.map { Triple(it.name, tr("${it.episodes} afl. · ${Logboek.hoursText(it.hours)} u", "${it.episodes} ep. · ${Logboek.hoursText(it.hours)} h"), it.hours) }, side)
                    }
                    if (stats.topGenres.isNotEmpty()) item(key = "genres") {
                        TopList(tr("Top genres", "Top genres"), stats.topGenres.map { Triple(it.name, tr("${Logboek.hoursText(it.hours)} u · ${it.count}×", "${Logboek.hoursText(it.hours)} h · ${it.count}×"), it.hours) }, side)
                    }
                    item(key = "noot") {
                        Text(
                            tr("Gebaseerd op wanneer je iets het laatst keek. Herkijken telt mee in de uren, op de laatste datum.", "Based on when you last watched something. Rewatches don't add extra hours; they count on the latest date.") +
                                if (s.capped) tr(" Alleen de laatste 5000 titels zijn meegeteld.", " Only the last 5000 titles were counted.") else "",
                            style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel,
                            modifier = Modifier.padding(horizontal = side, vertical = 12.dp).widthIn(max = 640.dp),
                        )
                    }
                    if (days.isEmpty()) item(key = "leeg") {
                        Text(tr("Niets gekeken in deze periode.", "Nothing watched in this period."), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel,
                            modifier = Modifier.padding(horizontal = side, vertical = 16.dp))
                    }
                    days.forEach { day ->
                        item(key = "dag-${day.date}") {
                            Text(day.label, style = MaterialTheme.typography.titleMedium, color = HaiColors.Schuim,
                                modifier = Modifier.padding(start = side, end = side, top = 22.dp, bottom = 8.dp))
                        }
                        items(day.entries.distinctBy { "e-${it.id}" }, key = { "e-${it.id}" }) { e ->
                            EntryRow(e, s.items[e.id], side) { nav.open(e.id, origin = "logboek") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeriodChips(selected: LogPeriod, onPick: (LogPeriod) -> Unit, side: androidx.compose.ui.unit.Dp) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = side, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LogPeriod.entries.forEach { p -> SelectPill(p.label, p == selected, { onPick(p) }) }
    }
}

@Composable
private fun Numbers(st: LogStats, period: LogPeriod, side: androidx.compose.ui.unit.Dp) {
    Column(Modifier.padding(horizontal = side, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Logboek.hoursText(st.hours), style = MaterialTheme.typography.displayLarge, color = HaiColors.Biolicht)
            Text(tr(" uur", " hours"), style = MaterialTheme.typography.titleLarge, color = HaiColors.Schuim,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
        }
        Text(
            when (period) {
                LogPeriod.WEEK -> tr("gekeken deze week", "watched this week")
                LogPeriod.MONTH -> tr("gekeken deze maand", "watched this month")
                LogPeriod.YEAR -> tr("gekeken dit jaar", "watched this year")
                LogPeriod.ALL -> tr("gekeken in totaal", "watched in total")
            },
            style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 560.dp)) {
            StatTile(st.films, if (st.films == 1) tr("film", "movie") else tr("films", "movies"), Modifier.weight(1f))
            StatTile(st.episodes, if (st.episodes == 1) tr("aflevering", "episode") else tr("afleveringen", "episodes"), Modifier.weight(1f))
            StatTile(st.series, if (st.series == 1) tr("serie", "show") else tr("series", "shows"), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatTile(value: Int, label: String, modifier: Modifier) {
    Column(
        modifier.background(HaiColors.Diep, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Text(value.toString(), style = MaterialTheme.typography.headlineMedium, color = HaiColors.Schuim)
        Text(label, style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Uren per dag/maand als rustige Biolicht-staafjes met Mono-labels eronder. */
@Composable
private fun BarChart(st: LogStats, side: androidx.compose.ui.unit.Dp) {
    val max = st.bars.maxOfOrNull { it.hours }?.takeIf { it > 0 } ?: 1.0
    val desc = st.bars.filter { it.hours > 0 }.joinToString(", ") { tr("${it.label.ifBlank { "·" }}: ${Logboek.hoursText(it.hours)} uur", "${it.label.ifBlank { "·" }}: ${Logboek.hoursText(it.hours)} hours") }
    val mono = TextStyle(fontFamily = HaiFonts.Mono, fontSize = 10.sp, color = HaiColors.Nevel, textAlign = TextAlign.Center)
    Column(
        Modifier.padding(horizontal = side, vertical = 8.dp).widthIn(max = 640.dp).fillMaxWidth()
            .background(HaiColors.Diep, RoundedCornerShape(20.dp)).padding(16.dp)
            .semantics { contentDescription = tr("Uren ${st.barsUnit}: $desc", "Hours ${st.barsUnit}: $desc") },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Uren ${st.barsUnit}", "Hours ${st.barsUnit}"), style = MaterialTheme.typography.labelLarge, color = HaiColors.Schuim, modifier = Modifier.weight(1f))
            Text(tr("max ${Logboek.hoursText(max)} u", "max ${Logboek.hoursText(max)} h"), style = mono)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(if (st.bars.size > 14) 2.dp else 6.dp)) {
            st.bars.forEach { b ->
                Canvas(Modifier.weight(1f).fillMaxHeight()) {
                    val r = CornerRadius(minOf(size.width / 2f, 4.dp.toPx()))
                    // Lege staaf: een dun lijntje op de bodem, zodat de tijdas leesbaar blijft
                    val h = if (b.hours <= 0) 2.dp.toPx() else maxOf(4.dp.toPx(), (b.hours / max).toFloat() * size.height)
                    drawRoundRect(
                        color = if (b.hours <= 0) HaiColors.Outline else HaiColors.Biolicht,
                        topLeft = Offset(0f, size.height - h), size = Size(size.width, h), cornerRadius = r,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (st.bars.size > 14) 2.dp else 6.dp)) {
            st.bars.forEach { b -> Text(b.label, style = mono, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun TopList(title: String, rows: List<Triple<String, String, Double>>, side: androidx.compose.ui.unit.Dp) {
    val max = rows.maxOfOrNull { it.third }?.takeIf { it > 0 } ?: 1.0
    Column(Modifier.padding(horizontal = side, vertical = 10.dp).widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = HaiColors.Schuim)
        rows.forEachIndexed { i, (name, meta, hours) ->
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", style = TextStyle(fontFamily = HaiFonts.Mono, fontSize = 12.sp, color = HaiColors.Nevel), modifier = Modifier.width(22.dp))
                    Text(name, style = MaterialTheme.typography.titleSmall, color = HaiColors.Schuim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(meta, style = TextStyle(fontFamily = HaiFonts.Mono, fontSize = 12.sp, color = HaiColors.Nevel))
                }
                Spacer(Modifier.height(5.dp))
                Box(Modifier.padding(start = 22.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(HaiColors.Diep2)) {
                    Box(Modifier.fillMaxWidth((hours / max).toFloat().coerceIn(0.03f, 1f)).fillMaxHeight().background(HaiColors.Biolicht.copy(alpha = 0.85f), CircleShape))
                }
            }
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

@Composable
private fun EntryRow(e: LogEntry, item: BaseItemDto?, side: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val images = LocalImages.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val hide = e.isEpisode && nl.haidonovan.haimedia.ui.Spoilers.hidesEpisode(e.id, e.played)
    val rawUrl = item?.let { images.wide(it, 320) }
    val blurImage = nl.haidonovan.haimedia.ui.Spoilers.hidesImage(hide, rawUrl, e.id)
    val url = if (blurImage) nl.haidonovan.haimedia.ui.Spoilers.lowRes(rawUrl) else rawUrl
    // Geen "3× gezien": PlayCount telt ook hervatten mee, dus dat getal zou misleiden
    val status = if (e.played) tr("Gezien", "Watched") else tr("Deels gekeken", "Partly watched")
    Surface(
        onClick = onClick, shape = shape, color = HaiColors.Abyss.copy(alpha = 0f), interactionSource = interaction,
        modifier = Modifier.padding(horizontal = side - 8.dp).widthIn(max = 760.dp).fillMaxWidth().focusRing(interaction, shape, 1.02f),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(104.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(HaiColors.Diep)) {
                Icon(Icons.Filled.Movie, null, Modifier.align(Alignment.Center).size(22.dp), tint = HaiColors.Outline)
                NetImage(url, Modifier.fillMaxSize().spoilerBlur(blurImage))
                if (!e.played && e.runtimeTicks > 0) {
                    val f = (e.positionTicks.toFloat() / e.runtimeTicks).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(HaiColors.Abyss.copy(alpha = 0.6f))) {
                        Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(HaiColors.Biolicht))
                    }
                }
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(
                    if (e.isEpisode) e.seriesName ?: e.title else e.title,
                    style = MaterialTheme.typography.titleSmall, color = HaiColors.Schuim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val sub = if (e.isEpisode) listOfNotNull(Logboek.episodeCode(e), e.title.takeIf { it.isNotBlank() && !hide }).joinToString(" · ") else tr("Film", "Movie")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.lastPlayed.format(TIME), style = TextStyle(fontFamily = HaiFonts.Mono, fontSize = 11.sp, color = HaiColors.Nevel))
                    Box(Modifier.padding(horizontal = 6.dp).size(3.dp).background(HaiColors.Outline, CircleShape))
                    Text(status, style = TextStyle(fontFamily = HaiFonts.Mono, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                        color = if (e.played) HaiColors.Biolicht else HaiColors.Getij))
                }
            }
        }
    }
}

@Composable
private fun LoadingSkeleton(side: androidx.compose.ui.unit.Dp) {
    Column(Modifier.padding(horizontal = side, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.width(220.dp).height(34.dp).shimmer(RoundedCornerShape(17.dp)))
        Box(Modifier.width(140.dp).height(56.dp).shimmer(RoundedCornerShape(12.dp)))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { repeat(3) { Box(Modifier.weight(1f).height(64.dp).shimmer(RoundedCornerShape(18.dp))) } }
        Box(Modifier.fillMaxWidth().height(150.dp).shimmer(RoundedCornerShape(20.dp)))
    }
}
