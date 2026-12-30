package nl.haidonovan.haimedia.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.download.Connectivity
import nl.haidonovan.haimedia.download.DownloadEntry
import nl.haidonovan.haimedia.download.DownloadStatus
import nl.haidonovan.haimedia.download.Downloads
import nl.haidonovan.haimedia.download.OfflinePlayback
import nl.haidonovan.haimedia.i18n.plural
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.EmptyState
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PageTitle
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.formatRuntime
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/** Een groep op het scherm: films los, series met hun afleveringen. */
private data class Group(val key: String, val title: String, val poster: String?, val rows: List<Pair<DownloadEntry, BaseItemDto?>>)

private fun groups(entries: List<DownloadEntry>): Pair<List<Pair<DownloadEntry, BaseItemDto?>>, List<Group>> {
    val withItems = entries.map { it to Downloads.item(it) }
    val (episodes, movies) = withItems.partition { it.second?.type == BaseItemKind.EPISODE && it.second?.seriesId != null }
    val series = episodes.groupBy { it.second!!.seriesId!! }.map { (sid, rows) ->
        val sorted = rows.sortedWith(compareBy({ it.second?.parentIndexNumber ?: 0 }, { it.second?.indexNumber ?: 0 }))
        Group(sid.toString(), sorted.first().second?.seriesName.orEmpty(), sorted.firstNotNullOfOrNull { Downloads.posterFile(it.first)?.absolutePath }, sorted)
    }.sortedBy { it.title.lowercase() }
    return movies.sortedBy { it.second?.name?.lowercase() } to series
}

/**
 * Ik → Downloads (en automatisch als je offline start): films en series → afleveringen, voortgang tijdens
 * downloaden, grootte, verwijderen (één, een serie of alles) en de totale opslag.
 */
@Composable
fun DownloadsScreen(nav: Nav) {
    val all by Downloads.entries.collectAsState()
    val offline by Connectivity.offline.collectAsState()
    val side = if (LocalIsTv.current) 48.dp else 20.dp
    var confirm by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    LaunchedEffect(Unit) { Downloads.startPolling() }
    val (movies, series) = remember(all) { groups(all) }
    val play = { e: DownloadEntry ->
        OfflinePlayback.uuid(e.itemId)?.let { nav.play(it, Downloads.resumeMs(e)) }
        Unit
    }

    Column(Modifier.fillMaxSize()) {
        PageTitle(tr("Downloads", "Downloads"))
        if (all.isEmpty()) {
            EmptyState(Icons.Filled.DownloadForOffline, tr("Nog niets gedownload", "Nothing downloaded yet"),
                tr("Tik op Download bij een film of aflevering om hem zonder internet te kijken, bijvoorbeeld in het vliegtuig of de trein.",
                    "Tap Download on a movie or episode to watch it without internet, for example on a plane or train."))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "opslag") {
                val used = Downloads.usedBytes(all)
                Column(Modifier.padding(horizontal = side).widthIn(max = 720.dp)) {
                    Text(
                        tr("${plural(all.size, "titel", "titels", "title", "titles")} · ${bytes(used)} gebruikt · ${bytes(Downloads.freeBytes())} vrij",
                            "${plural(all.size, "titel", "titels", "title", "titles")} · ${bytes(used)} used · ${bytes(Downloads.freeBytes())} free"),
                        style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel,
                    )
                    if (offline) Text(tr("Offline: voortgang wordt bewaard en later naar de server gestuurd.", "Offline: progress is kept and sent to the server later."),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (movies.isNotEmpty()) {
                item(key = "films") { Header(tr("Films", "Movies"), side, null) }
                items(movies.distinctBy { "m-" + it.first.itemId }, key = { "m-" + it.first.itemId }) { (e, item) -> DownloadRow(e, item, side, wide = false, onPlay = { play(e) }, onDelete = { confirm = (item?.name.orEmpty()) to listOf(e.itemId) }) }
            }
            series.forEach { g ->
                item(key = "s-" + g.key) {
                    Header(g.title, side, onDelete = { confirm = g.title to g.rows.map { it.first.itemId } },
                        sub = "${plural(g.rows.size, "aflevering", "afleveringen", "episode", "episodes")} · ${bytes(Downloads.usedBytes(g.rows.map { it.first }))}")
                }
                items(g.rows.distinctBy { "e-" + it.first.itemId }, key = { "e-" + it.first.itemId }) { (e, item) -> DownloadRow(e, item, side, wide = true, onPlay = { play(e) }, onDelete = { confirm = (item?.name.orEmpty()) to listOf(e.itemId) }) }
            }
            item(key = "alles") {
                PillButton(tr("Alles verwijderen", "Delete everything"), { confirm = tr("alle downloads", "all downloads") to all.map { it.itemId } },
                    icon = Icons.Filled.DeleteOutline, style = PillStyle.Tonal, modifier = Modifier.padding(horizontal = side, vertical = 24.dp))
            }
        }
    }

    confirm?.let { (name, ids) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(tr("Verwijderen?", "Delete?")) },
            text = { Text(tr("$name wordt van dit apparaat verwijderd (${plural(ids.size, "bestand", "bestanden", "file", "files")}). Op de server blijft alles staan.",
                "$name will be removed from this device (${plural(ids.size, "bestand", "bestanden", "file", "files")}). Everything stays on the server.")) },
            confirmButton = { TextButton(onClick = { Downloads.deleteAll(ids); confirm = null }) { Text(tr("Verwijderen", "Delete"), color = HaiColors.Koraal) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(tr("Annuleren", "Cancel")) } },
            containerColor = HaiColors.Diep2,
            shape = RoundedCornerShape(28.dp),
        )
    }
}

@Composable
private fun Header(title: String, side: androidx.compose.ui.unit.Dp, onDelete: (() -> Unit)?, sub: String? = null) {
    Row(Modifier.fillMaxWidth().padding(start = side, end = side - 8.dp, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel) }
        }
        if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Filled.DeleteOutline, tr("Serie verwijderen", "Delete series"), tint = HaiColors.Nevel) }
    }
}

@Composable
private fun DownloadRow(e: DownloadEntry, item: BaseItemDto?, side: androidx.compose.ui.unit.Dp, wide: Boolean, onPlay: () -> Unit, onDelete: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val done = e.status == DownloadStatus.DONE
    val title = when {
        item == null -> e.itemId
        item.type == BaseItemKind.EPISODE -> listOfNotNull(item.indexNumber?.let { n -> item.parentIndexNumber?.let { "S$it E$n" } ?: "E$n" }, item.name).joinToString(" · ")
        else -> item.name.orEmpty()
    }
    val image = (Downloads.imageFile(e) ?: Downloads.posterFile(e))?.absolutePath
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = done, onClick = onPlay)
            .padding(horizontal = side, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(if (wide) 128.dp else 72.dp).aspectRatio(if (wide) 16f / 9f else 2f / 3f).clip(RoundedCornerShape(12.dp)).background(HaiColors.Diep2),
            contentAlignment = Alignment.Center) {
            if (image != null) NetImage(image, Modifier.fillMaxSize())
            if (done) Icon(Icons.Filled.PlayArrow, null, Modifier.size(30.dp).background(HaiColors.Abyss.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(4.dp), tint = HaiColors.Schuim)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val runtime = item?.runTimeTicks?.takeIf { it > 0 }?.let { formatRuntime(it) }
            val status = when (e.status) {
                DownloadStatus.DONE -> listOfNotNull(runtime, e.quality.label, bytes(e.totalBytes)).joinToString(" · ")
                DownloadStatus.FAILED -> e.error?.message ?: tr("Mislukt", "Failed")
                DownloadStatus.QUEUED -> if (e.doneBytes > 0) tr("Gepauzeerd · ${bytes(e.doneBytes)}", "Paused · ${bytes(e.doneBytes)}")
                    else if (Downloads.prefs.wifiOnly) tr("Wacht (alleen via wifi)", "Waiting (Wi-Fi only)") else tr("Wacht…", "Waiting…")
                DownloadStatus.DOWNLOADING -> "${progressLabel(e)} · ${bytes(e.doneBytes)} / ${if (e.estimated) "≈ " else ""}${bytes(e.totalBytes)}"
            }
            Text(status, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                color = if (e.status == DownloadStatus.FAILED) HaiColors.Koraal else HaiColors.Nevel)
            if (e.isActive) LinearProgressIndicator(
                progress = { e.progress }, color = HaiColors.Biolicht, trackColor = HaiColors.Outline,
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
            )
        }
        if (e.status == DownloadStatus.FAILED) IconButton(onClick = {
            scope.launch { runCatching { Downloads.retry(e.itemId) }.onFailure { android.widget.Toast.makeText(ctx, it.message, android.widget.Toast.LENGTH_LONG).show() } }
        }) { Icon(Icons.Filled.Refresh, tr("Opnieuw proberen", "Try again"), tint = HaiColors.Schuim) }
        IconButton(onClick = onDelete) {
            Icon(if (e.isActive) Icons.Filled.Close else Icons.Filled.DeleteOutline,
                if (e.isActive) tr("Annuleren", "Cancel") else tr("Verwijderen", "Delete"), tint = HaiColors.Nevel)
        }
    }
}
