package nl.haidonovan.haimedia.ui.downloads

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.download.DownloadEntry
import nl.haidonovan.haimedia.download.DownloadPlanner
import nl.haidonovan.haimedia.download.DownloadProblem
import nl.haidonovan.haimedia.download.DownloadQuality
import nl.haidonovan.haimedia.download.DownloadStatus
import nl.haidonovan.haimedia.download.Downloads
import nl.haidonovan.haimedia.i18n.I18n
import nl.haidonovan.haimedia.i18n.plural
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.player.ui.Choice
import nl.haidonovan.haimedia.player.ui.ChoiceDialog
import nl.haidonovan.haimedia.ui.ActionIcon
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.SettingsCard
import nl.haidonovan.haimedia.ui.SettingsSwitchRow
import nl.haidonovan.haimedia.ui.SettingsValueRow
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

internal fun bytes(b: Long) = DownloadPlanner.formatBytes(b, I18n.locale)

/** Grootte voor in de kwaliteitskeuze: exact ("1,2 GB") of geschat ("≈ 400 MB"). */
private fun sizeLabel(size: Pair<Long, Boolean>): String? =
    size.first.takeIf { it > 0 }?.let { if (size.second) "≈ ${bytes(it)}" else bytes(it) }

/** Kwaliteitskeuze (tik = starten). [sizeOf] geeft per kwaliteit de (geschatte) totale grootte. */
@Composable
fun QualityDialog(title: String, sizeOf: (DownloadQuality) -> Pair<Long, Boolean>, onPick: (DownloadQuality) -> Unit, onDismiss: () -> Unit) {
    val free = remember { Downloads.freeBytes() }
    val original = sizeOf(DownloadQuality.entries.first { it.isOriginal }).first.takeIf { it > 0 }
    ChoiceDialog(
        title = title,
        // Omzettingen die niet duidelijk kleiner zijn dan het origineel weglaten (zelfde grootte, slechter beeld)
        choices = DownloadQuality.entries.filter { it.isOriginal || DownloadPlanner.worthConverting(sizeOf(it).first, original) }.map { q ->
            val size = sizeOf(q)
            val detail = listOfNotNull(
                if (q.isOriginal) tr("het bestand zoals het is", "the file as it is") else tr("kleiner, omgezet door de server", "smaller, converted by the server"),
                sizeLabel(size),
                if (!DownloadPlanner.fits(size.first, free)) tr("past niet", "won't fit") else null,
            ).joinToString(" · ")
            Choice(q, q.label, detail)
        },
        selected = Downloads.prefs.quality,
        onPick = { q -> Downloads.prefs.quality = q; onPick(q) },
        onDismiss = onDismiss,
    )
}

/** Eerst de rechten controleren (meteen een duidelijke melding), dan pas de kwaliteitskeuze tonen. */
internal fun CoroutineScope.askQuality(ctx: android.content.Context, show: () -> Unit) = launch {
    if (Downloads.mayDownload()) show()
    else Toast.makeText(ctx, nl.haidonovan.haimedia.download.DownloadError.FORBIDDEN.message, Toast.LENGTH_LONG).show()
}

/** Start downloads en meldt problemen (geen rechten, geen ruimte) als toast. */
internal fun CoroutineScope.startDownload(ctx: android.content.Context, ids: List<UUID>, quality: DownloadQuality, audioIndex: Int? = null) = launch {
    try {
        val n = Downloads.enqueue(ids, quality, audioIndex)
        if (n > 1) Toast.makeText(ctx, plural(n, "download gestart", "downloads gestart", "download started", "downloads started"), Toast.LENGTH_SHORT).show()
        else if (n == 0) Toast.makeText(ctx, tr("Al gedownload", "Already downloaded"), Toast.LENGTH_SHORT).show()
    } catch (e: DownloadProblem) {
        Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        Toast.makeText(ctx, tr("Downloaden mislukt: ${e.message}", "Download failed: ${e.message}"), Toast.LENGTH_LONG).show()
    }
}

/**
 * Actie-icoon op de detailpagina: Download → voortgang % → Gedownload ✓ (tik = menu met Offline afspelen /
 * Verwijderen). Mislukt → menu met Opnieuw / Verwijderen.
 */
@Composable
fun DownloadActionIcon(item: BaseItemDto, audioIndex: Int?, onPlayOffline: (UUID, Long) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by Downloads.entries.collectAsState()
    val key = Downloads.key(item.id)
    val entry = all.firstOrNull { it.itemId == key }
    var pick by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Box {
        when {
            entry == null -> ActionIcon(Icons.Filled.Download, tr("Download", "Download")) { scope.askQuality(ctx) { pick = true } }
            entry.status == DownloadStatus.DONE -> ActionIcon(Icons.Filled.DownloadDone, tr("Offline", "Offline"), active = true) { menu = true }
            entry.status == DownloadStatus.FAILED -> ActionIcon(Icons.Filled.ErrorOutline, tr("Mislukt", "Failed")) { menu = true }
            else -> ActionIcon(Icons.Filled.Downloading, progressLabel(entry), active = true) { menu = true }
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = HaiColors.Diep2) {
            when (entry?.status) {
                DownloadStatus.DONE -> {
                    DropdownMenuItem(text = { Text(tr("Offline afspelen", "Play offline")) }, leadingIcon = { Icon(Icons.Filled.PlayArrow, null) },
                        onClick = { menu = false; onPlayOffline(item.id, Downloads.resumeMs(entry)) })
                    DropdownMenuItem(text = { Text(tr("Download verwijderen", "Delete download")) }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { menu = false; Downloads.delete(key) })
                }
                DownloadStatus.FAILED -> {
                    entry.error?.let { DropdownMenuItem(text = { Text(it.message, color = HaiColors.Koraal) }, onClick = {}, enabled = false) }
                    DropdownMenuItem(text = { Text(tr("Opnieuw proberen", "Try again")) }, leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                        onClick = { menu = false; scope.launch { runCatching { Downloads.retry(key) }.onFailure { Toast.makeText(ctx, it.message, Toast.LENGTH_LONG).show() } } })
                    DropdownMenuItem(text = { Text(tr("Verwijderen", "Delete")) }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { menu = false; Downloads.delete(key) })
                }
                null -> Unit
                else -> DropdownMenuItem(text = { Text(tr("Download annuleren", "Cancel download")) }, leadingIcon = { Icon(Icons.Filled.Close, null) },
                    onClick = { menu = false; Downloads.delete(key) })
            }
        }
    }
    if (pick) QualityDialog(
        title = tr("Downloaden in", "Download in"),
        sizeOf = { q -> Downloads.estimate(item, q) },
        onPick = { q -> scope.startDownload(ctx, listOf(item.id), q, audioIndex) },
        onDismiss = { pick = false },
    )
}

internal fun progressLabel(e: DownloadEntry): String = when {
    e.status == DownloadStatus.QUEUED && e.doneBytes == 0L -> tr("Wacht", "Queued")
    e.totalBytes > 0 -> "${(e.progress * 100).toInt()} %"
    else -> bytes(e.doneBytes)
}

/**
 * Serie: "Download seizoen" en "Download ongezien" bij de seizoenkeuze. Toont "Seizoen gedownload" als alles
 * er al is en de voortgang zolang er nog iets loopt.
 */
@Composable
fun SeasonDownloadRow(seasonName: String, episodes: List<BaseItemDto>, modifier: Modifier = Modifier) {
    if (episodes.isEmpty()) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by Downloads.entries.collectAsState()
    val keys = episodes.map { Downloads.key(it.id) }.toSet()
    val mine = all.filter { it.itemId in keys }
    val done = mine.count { it.status == DownloadStatus.DONE }
    val active = mine.filter { it.isActive }
    val missing = episodes.filter { e -> mine.none { it.itemId == Downloads.key(e.id) && it.status != DownloadStatus.FAILED } }
    val unwatched = missing.filter { it.userData?.played != true }
    var pick by remember { mutableStateOf<List<BaseItemDto>?>(null) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            missing.isEmpty() && active.isEmpty() ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.DownloadDone, null, Modifier.size(18.dp), tint = HaiColors.Biolicht)
                    Text(tr("$seasonName gedownload", "$seasonName downloaded"), style = MaterialTheme.typography.labelLarge,
                        color = HaiColors.Biolicht, modifier = Modifier.padding(start = 6.dp))
                }
            else -> {
                if (missing.isNotEmpty()) PillButton(tr("Download seizoen", "Download season"), { scope.askQuality(ctx) { pick = missing } }, icon = Icons.Filled.Download, style = PillStyle.Tonal)
                if (unwatched.isNotEmpty() && unwatched.size < missing.size)
                    PillButton(tr("Ongezien (${unwatched.size})", "Unwatched (${unwatched.size})"), { scope.askQuality(ctx) { pick = unwatched } }, style = PillStyle.Tonal)
                if (active.isNotEmpty()) {
                    val pct = (active.map { it.progress }.average() * 100).toInt()
                    Text(tr("${active.size} bezig · $pct %", "${active.size} downloading · $pct %"), style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel)
                } else if (done > 0) Text("$done/${episodes.size} ✓", style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel)
            }
        }
    }
    pick?.let { eps ->
        QualityDialog(
            title = plural(eps.size, "aflevering", "afleveringen", "episode", "episodes").let { tr("$it downloaden in", "Download $it in") },
            sizeOf = { q ->
                val sizes = eps.map { Downloads.estimate(it, q) }
                sizes.sumOf { it.first } to sizes.any { it.second }
            },
            onPick = { q -> scope.startDownload(ctx, eps.map { it.id }, q) },
            onDismiss = { pick = null },
        )
    }
}

/** Instellingen → Downloads: alleen via wifi, standaardkwaliteit, ruimte. */
@Composable
fun DownloadSettingsSection(onOpen: () -> Unit) {
    val prefs = Downloads.prefs
    val all by Downloads.entries.collectAsState()
    var pick by remember { mutableStateOf(false) }
    SettingsCard {
        SettingsSwitchRow(tr("Alleen via wifi", "Wi-Fi only"), tr("Niet downloaden via mobiele data", "Don't download over mobile data"), prefs.wifiOnly) { prefs.wifiOnly = it }
        SettingsValueRow(tr("Standaardkwaliteit", "Default quality"), prefs.quality.label) { pick = true }
        SettingsValueRow(tr("Mijn downloads", "My downloads"), tr("${bytes(Downloads.usedBytes(all))} →", "${bytes(Downloads.usedBytes(all))} →"), onOpen)
        Text(tr("Vrij op dit apparaat: ${bytes(Downloads.freeBytes())}", "Free on this device: ${bytes(Downloads.freeBytes())}"),
            style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
    }
    if (pick) ChoiceDialog(
        title = tr("Standaardkwaliteit downloads", "Default download quality"),
        choices = DownloadQuality.entries.map { q ->
            Choice(q, q.label, q.quality.maxBitrate?.let { tr("≈ ${nl.haidonovan.haimedia.player.Quality.gbPerHour(it)} per uur", "≈ ${nl.haidonovan.haimedia.player.Quality.gbPerHour(it)} per hour") }
                ?: tr("het bestand zoals het is", "the file as it is"))
        },
        selected = prefs.quality,
        onPick = { prefs.quality = it },
        onDismiss = { pick = false },
    )
}

/** Rustige banner als de server niet bereikbaar is, met een directe route naar Downloads. */
@Composable
fun OfflineBanner(onDownloads: () -> Unit, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    Surface(color = HaiColors.Diep2, shape = RoundedCornerShape(20.dp), modifier = modifier.fillMaxWidth().padding(horizontal = if (tv) 48.dp else 12.dp, vertical = 6.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CloudOff, null, Modifier.size(20.dp), tint = HaiColors.Nevel)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Offline", "Offline"), style = MaterialTheme.typography.titleSmall)
                Text(tr("Je downloads zijn beschikbaar", "Your downloads are available"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
            }
            PillButton(tr("Downloads", "Downloads"), onDownloads, icon = Icons.Filled.DownloadDone, style = PillStyle.Accent)
        }
    }
}
