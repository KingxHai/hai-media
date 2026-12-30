package nl.haidonovan.haimedia.ui.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.SelectPill
import org.jellyfin.sdk.model.api.LogFile
import org.jellyfin.sdk.model.api.PackageInfo
import org.jellyfin.sdk.model.api.PluginStatus
import java.util.UUID

/** Eén melding uit het serverlogboek; [count] = hoe vaak dezelfde melding voorkwam. */
data class LogLine(val time: String, val level: String, val source: String, val text: String, val detail: String = "", val count: Int = 1) {
    val problem get() = level == "ERR" || level == "FTL" || level == "WRN"
}

object ServerLog {
    // [2026-12-22 22:40:00.123 +01:00] [ERR] [12] Emby.Server.Foo: tekst
    private val HEAD = Regex("""^\[\d{4}-\d\d-\d\d (\d\d:\d\d:\d\d)[^\]]*] \[(\w{3})] \[[^\]]*] ([^:]*): ?(.*)$""")
    private const val DETAIL_LINES = 12

    /** Nieuwste eerst. Regels zonder kop (stacktrace) horen bij de melding erboven. */
    fun parse(raw: String): List<LogLine> {
        val out = ArrayList<LogLine>()
        val extra = ArrayList<String>()
        fun flush() {
            if (out.isNotEmpty() && extra.isNotEmpty()) out[out.lastIndex] = out.last().copy(detail = extra.joinToString("\n"))
            extra.clear()
        }
        raw.lineSequence().forEach { l ->
            val m = HEAD.find(l)
            if (m != null) { flush(); val (t, lvl, src, msg) = m.destructured; out += LogLine(t, lvl, src.substringAfterLast('.'), msg) }
            else if (l.isNotBlank() && extra.size < DETAIL_LINES) extra += l.trim()
        }
        flush()
        return out.asReversed()
    }

    /** Alleen waarschuwingen en fouten, dezelfde melding één keer (de nieuwste, met een teller). */
    fun problems(lines: List<LogLine>): List<LogLine> =
        lines.filter { it.problem }.groupBy { Triple(it.level, it.source, it.text) }.values.map { it.first().copy(count = it.size) }
}

// --- Logboeken --------------------------------------------------------------------------

@Composable
internal fun LogsCard(s: AdminState, vm: AdminViewModel) {
    var open by remember { mutableStateOf<LogFile?>(null) }
    var all by remember { mutableStateOf(false) }
    if (s.logs.isEmpty()) return
    val now = nowUtc()
    Label(tr("LOGBOEKEN", "LOGS"))
    Card {
        (if (all) s.logs else s.logs.take(3)).forEach { f ->
            Row(Modifier.fillMaxWidth().clickable { vm.openLog(f); open = f }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Admin.ago(f.dateModified, now) + " · " + kb(f.size), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                }
                Text(tr("Bekijken", "View"), style = MaterialTheme.typography.labelLarge, color = HaiColors.Biolicht)
            }
        }
        if (s.logs.size > 3) TextButton(onClick = { all = !all }) { Text(if (all) tr("Minder tonen", "Show less") else tr("Toon alle ${s.logs.size}", "Show all ${s.logs.size}")) }
    }
    open?.let { f -> LogDialog(f, s) { open = null; vm.closeLog() } }
}

private fun kb(b: Long) = if (b >= 1_000_000) "%.1f MB".format(b / 1e6) else "${(b + 999) / 1000} kB"

@Composable
private fun LogDialog(f: LogFile, s: AdminState, onClose: () -> Unit) {
    val lines = s.logLines
    val problems = remember(lines) { lines?.let(ServerLog::problems) }
    var onlyProblems by remember { mutableStateOf(true) }
    AlertDialog(onDismissRequest = onClose, containerColor = HaiColors.Diep2, title = { Text(f.name, style = MaterialTheme.typography.titleMedium) },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Sluiten", "Close")) } },
        text = {
            when {
                s.logError != null -> Text(s.logError, color = HaiColors.Koraal)
                lines == null || problems == null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = HaiColors.Biolicht)
                else -> Column {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectPill(tr("Problemen · ${problems.size}", "Problems · ${problems.size}"), onlyProblems, { onlyProblems = true })
                        SelectPill(tr("Alles", "All"), !onlyProblems, { onlyProblems = false })
                    }
                    val shown = if (onlyProblems) problems else lines
                    if (shown.isEmpty()) Text(tr("Geen problemen in dit logboek", "No problems in this log"), Modifier.padding(top = 12.dp), color = HaiColors.Nevel)
                    SelectionContainer {
                        LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 460.dp)) { items(shown.take(1000)) { LogRow(it) } }
                    }
                }
            }
        })
}

@Composable
private fun LogRow(l: LogLine) {
    var open by remember(l) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 6.dp)) {
        Text(l.time + "  " + l.level + "  " + l.source + if (l.count > 1) "  ×${l.count}" else "", style = mono(10), color = if (l.level == "WRN" || !l.problem) HaiColors.Nevel else HaiColors.Koraal)
        Text(l.text, style = MaterialTheme.typography.bodySmall, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        if (open && l.detail.isNotEmpty()) Text(l.detail, style = mono(10), color = HaiColors.Nevel)
    }
}

// --- Back-ups ---------------------------------------------------------------------------

@Composable
internal fun BackupCard(s: AdminState, vm: AdminViewModel) {
    val list = s.backups ?: return
    var ask by remember { mutableStateOf(false) }
    val now = nowUtc()
    Label(tr("BACK-UP VAN JELLYFIN", "JELLYFIN BACKUP"))
    Card {
        Text(if (list.isEmpty()) tr("Nog geen back-up gemaakt", "No backup yet") else tr("Laatste: ", "Latest: ") + Admin.ago(list.first().dateCreated, now) + " · Jellyfin " + list.first().serverVersion,
            style = MaterialTheme.typography.titleSmall)
        Text(tr("Gebruikers, kijkstatus en instellingen. Handig vlak voor een update. Terugzetten doe je in het dashboard.", "Users, watch state and settings. Useful right before an update. Restoring is done in the dashboard."),
            Modifier.padding(top = 2.dp, bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        if (s.backingUp) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = HaiColors.Biolicht)
            Text(tr("Back-up wordt gemaakt…", "Making the backup…"), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
        } else PillButton(tr("Back-up maken", "Make a backup"), { ask = true }, icon = Icons.Filled.Backup, style = PillStyle.Tonal)
    }
    if (ask) Confirm(tr("Back-up maken?", "Make a backup?"), tr("Jellyfin kan even traag zijn. Kijkt er iemand, dan gebeurt er niets.", "Jellyfin may be slow for a moment. If someone is watching, nothing happens."),
        tr("Maken", "Make it"), { ask = false }) { vm.backup() }
}

// --- Plugins beheren --------------------------------------------------------------------

@Composable
internal fun PluginDialog(p: PluginRow, canUninstall: Boolean, vm: AdminViewModel, onClose: () -> Unit) {
    var remove by remember { mutableStateOf(false) }
    if (remove) {
        Confirm(tr("${p.name} verwijderen?", "Remove ${p.name}?"), tr("De plugin is weg na een herstart van de server.", "The plugin is gone after a server restart."),
            tr("Verwijderen", "Remove"), onClose) { vm.uninstallPlugin(p) }
        return
    }
    AlertDialog(onDismissRequest = onClose, containerColor = HaiColors.Diep2, title = { Text(p.name) },
        text = {
            Column {
                Text(p.version, style = mono(12), color = HaiColors.Nevel)
                if (p.pending != null) Text(tr("Wacht op een herstart van de server.", "Waiting for a server restart."), Modifier.padding(top = 8.dp), color = HaiColors.Nevel)
                else {
                    val off = p.status == PluginStatus.DISABLED
                    TextButton(onClick = { vm.setPlugin(p, off); onClose() }) { Text(if (off) tr("Aanzetten", "Enable") else tr("Uitzetten", "Disable")) }
                    if (canUninstall) TextButton(onClick = { remove = true }) { Text(tr("Verwijderen", "Remove"), color = HaiColors.Koraal) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Sluiten", "Close")) } })
}

/** Nieuwe plugins uit de repositories die op de server zijn ingesteld. */
@Composable
internal fun CatalogDialog(s: AdminState, vm: AdminViewModel, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf<PackageInfo?>(null) }
    val have = s.plugins.map { it.id }.toSet()
    pick?.let { p ->
        val v = PluginUpdates.latest(p)
        if (v != null) Confirm(tr("${p.name} installeren?", "Install ${p.name}?"),
            tr("Versie ${v.version} van ${v.repositoryName}. Een plugin kan alles op je server; installeer alleen wat je vertrouwt. Actief na een herstart.", "Version ${v.version} from ${v.repositoryName}. A plugin can do anything on your server; only install what you trust. Active after a restart."),
            tr("Installeren", "Install"), { pick = null; onClose() }) { vm.installUpdates(listOf(PluginRow(p.guid, p.name, "", PluginStatus.ACTIVE, update = PluginUpdate(p, v, emptyList())))) }
        return
    }
    val list = s.packages.filter { it.guid !in have && it.versions.isNotEmpty() && (q.isBlank() || it.name.contains(q.trim(), true) || it.overview.contains(q.trim(), true)) }.sortedBy { it.name.lowercase() }
    AlertDialog(onDismissRequest = onClose, containerColor = HaiColors.Diep2, title = { Text(tr("Plugin toevoegen", "Add a plugin")) },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Sluiten", "Close")) } },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Zoeken", "Search")) })
                if (list.isEmpty()) Text(tr("Niets gevonden", "Nothing found"), Modifier.padding(top = 12.dp), color = HaiColors.Nevel)
                LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 420.dp)) {
                    items(list.distinctBy { it.guid.toString() + it.name }, key = { it.guid.toString() + it.name }) { p ->
                        Column(Modifier.fillMaxWidth().clickable { pick = p }.padding(vertical = 8.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            Text(p.overview.ifBlank { p.description }, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        })
}

/** Alles scannen of één bibliotheek. */
@Composable
internal fun ScanDialog(s: AdminState, vm: AdminViewModel, onClose: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadLibraries() }
    AlertDialog(onDismissRequest = onClose, containerColor = HaiColors.Diep2, title = { Text(tr("Wat scannen?", "What to scan?")) },
        confirmButton = { TextButton(onClick = onClose) { Text(tr("Annuleren", "Cancel")) } },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { TextButton(onClick = { vm.scan(); onClose() }) { Text(tr("Alle bibliotheken", "All libraries")) } }
                items(s.scanLibraries) { (id: UUID, name: String) -> TextButton(onClick = { vm.scanLibrary(id, name); onClose() }) { Text(name) } }
            }
        })
}
