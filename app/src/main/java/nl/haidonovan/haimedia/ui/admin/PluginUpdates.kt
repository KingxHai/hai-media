package nl.haidonovan.haimedia.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import org.jellyfin.sdk.model.api.PackageInfo
import org.jellyfin.sdk.model.api.PluginInfo
import org.jellyfin.sdk.model.api.PluginStatus
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.jellyfin.sdk.model.api.VersionInfo
import java.util.UUID

/** Een plugin zoals de beheerder hem ziet: één regel, ook als Jellyfin tijdens een update oud én nieuw meldt. */
data class PluginRow(
    val id: UUID, val name: String, val version: String, val status: PluginStatus,
    /** Wacht op een herstart: bijgewerkt (andere versie), nieuw, of net aan-/uitgezet (zelfde versie). */
    val pending: String? = null,
    val update: PluginUpdate? = null,
)

data class PluginUpdate(val pkg: PackageInfo, val target: VersionInfo, /** Wat er nieuw is, nieuwste versie eerst. */ val notes: List<Pair<String, String>>)

object PluginUpdates {
    private val byVersion = Comparator<String> { a, b -> if (AdminLibrary.newer(a, b)) 1 else if (AdminLibrary.newer(b, a)) -1 else 0 }

    fun latest(p: PackageInfo): VersionInfo? = p.versions.maxWithOrNull(compareBy(byVersion) { it.version })

    /** De server geeft in [packages] alleen versies die bij zijn Jellyfin-versie passen. */
    fun rows(plugins: List<PluginInfo>, packages: List<PackageInfo>): List<PluginRow> =
        plugins.filter { it.status != PluginStatus.DELETED }.groupBy { it.id }.map { (id, all) ->
            val waiting = all.filter { it.status == PluginStatus.RESTART }.maxWithOrNull(compareBy(byVersion) { it.version })
            val current = all.filter { it.status != PluginStatus.RESTART }.maxWithOrNull(compareBy(byVersion) { it.version }) ?: all.first()
            val highest = all.map { it.version }.maxWith(byVersion)
            val pkg = packages.firstOrNull { it.guid == id }
            val newer = pkg?.versions.orEmpty().filter { AdminLibrary.newer(it.version, highest) }.sortedWith(compareByDescending(byVersion) { it.version })
            PluginRow(
                id, current.name, current.version, if (waiting != null) PluginStatus.RESTART else current.status, waiting?.version,
                if (pkg != null && newer.isNotEmpty()) PluginUpdate(pkg, newer.first(), newer.mapNotNull { v -> v.changelog?.trim()?.takeIf { it.isNotEmpty() }?.let { v.version to it } }.take(4)) else null,
            )
        }.sortedBy { it.name.lowercase() }
}

object RestartGuard {
    /** Zoveel keer achter elkaar (elke 10 s) moet het stil zijn als er net nog iemand keek. */
    const val QUIET_CHECKS = 4

    /** Wie er nu iets kijkt of op pauze heeft staan. */
    fun watching(sessions: List<SessionInfoDto>): List<String> =
        sessions.filter { it.nowPlayingItem != null }.map { it.userName ?: "?" }.distinct()
}

/** Bovenaan Beheer → Server: wat er bij te werken is, en daarna herstarten. Niets te doen = niets te zien. */
@Composable
internal fun PluginUpdatesCard(s: AdminState, vm: AdminViewModel, askRestart: () -> Unit) {
    val rows = PluginUpdates.rows(s.plugins, s.packages)
    val updates = rows.filter { it.update != null }
    val waiting = rows.filter { it.pending != null }
    if (s.restarting) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = HaiColors.Biolicht)
                Text(tr("Server herstart… dit scherm gaat vanzelf verder.", "Server is restarting… this screen continues by itself."), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    s.restartWaiting?.let { names ->
        Card {
            Text(tr("Herstart wacht", "Restart is waiting"), style = MaterialTheme.typography.titleSmall)
            Text((if (names.isEmpty()) "" else tr("Nu aan het kijken: ", "Watching now: ") + names.joinToString(", ") + ". ") +
                tr("De server herstart zodra niemand meer kijkt. Laat Beheer zolang open.", "The server restarts once nobody is watching. Keep Admin open until then."),
                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
            TextButton(onClick = vm::cancelRestart) { Text(tr("Niet herstarten", "Don't restart")) }
        }
    }
    if (updates.isEmpty() && waiting.isEmpty()) return
    val busy = s.installing.isNotEmpty()
    Label(if (updates.isEmpty()) tr("PLUGIN-UPDATES", "PLUGIN UPDATES") else tr("PLUGIN-UPDATES · ${updates.size}", "PLUGIN UPDATES · ${updates.size}"))
    Card {
        updates.forEach { r -> UpdateRow(r, r.update!!, r.id in s.installing, busy) { vm.installUpdates(listOf(r)) } }
        if (waiting.isNotEmpty()) {
            Text(tr("Klaar na een herstart: ", "Done after a restart: ") + waiting.joinToString(", ") { if (it.pending == it.version) it.name else "${it.name} ${it.pending}" },
                Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Een uitgeschakelde plugin alleen bijwerken als je daar zelf om vraagt
            val all = updates.filter { it.status != PluginStatus.DISABLED }
            if (all.size > 1) PillButton(tr("Alles bijwerken", "Update all"), { if (!busy) vm.installUpdates(all) }, icon = Icons.Filled.SystemUpdateAlt, style = PillStyle.Accent)
            if (waiting.isNotEmpty() && !busy && s.restartWaiting == null) PillButton(tr("Herstarten", "Restart"), askRestart, icon = Icons.Filled.RestartAlt, style = if (all.size > 1) PillStyle.Tonal else PillStyle.Accent)
        }
    }
}

@Composable
private fun UpdateRow(r: PluginRow, u: PluginUpdate, installing: Boolean, busy: Boolean, onUpdate: () -> Unit) {
    var open by rememberSaveable(r.id.toString()) { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.name, style = MaterialTheme.typography.titleSmall)
                Text("${r.version} → ${u.target.version}", style = mono(11), color = HaiColors.Biolicht)
            }
            if (u.notes.isNotEmpty()) TextButton(onClick = { open = !open }) { Text(if (open) tr("Inklappen", "Hide") else tr("Wat is nieuw", "What's new")) }
            if (installing) CircularProgressIndicator(Modifier.padding(horizontal = 16.dp).size(20.dp), strokeWidth = 2.dp, color = HaiColors.Biolicht)
            else TextButton(onClick = onUpdate, enabled = !busy) { Text(tr("Bijwerken", "Update")) }
        }
        if (open) u.notes.forEach { (v, text) ->
            Text(v, Modifier.padding(top = 6.dp), style = mono(11), color = HaiColors.Nevel)
            Text(text.take(1200), style = MaterialTheme.typography.bodySmall)
        }
    }
}
