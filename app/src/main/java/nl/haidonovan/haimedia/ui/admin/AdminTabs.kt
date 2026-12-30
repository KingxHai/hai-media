package nl.haidonovan.haimedia.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.Avatar
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalImages
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.SelectPill
import nl.haidonovan.haimedia.ui.shimmer
import org.jellyfin.sdk.model.api.ActivityLogEntry
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.DeviceInfoDto
import org.jellyfin.sdk.model.api.FolderStorageDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.LogLevel
import org.jellyfin.sdk.model.api.PluginStatus
import org.jellyfin.sdk.model.api.TaskCompletionStatus
import org.jellyfin.sdk.model.api.TaskState
import org.jellyfin.sdk.model.api.UserDto
import java.time.LocalDateTime
import java.util.UUID
import nl.haidonovan.haimedia.i18n.plural
import org.jellyfin.sdk.model.api.BaseItemDto

internal fun nowUtc(): LocalDateTime = LocalDateTime.now()

/** Bevestigingsdialoog voor acties die iets veranderen op de server. */
@Composable
internal fun Confirm(title: String, text: String, ok: String, onDismiss: () -> Unit, extra: (@Composable () -> Unit)? = null, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = HaiColors.Diep2,
        title = { Text(title) },
        text = { Column { Text(text, color = HaiColors.Nevel); extra?.invoke() } },
        confirmButton = { TextButton(onClick = { onOk(); onDismiss() }) { Text(ok) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuleren", "Cancel")) } },
    )
}

// --- Activiteit -------------------------------------------------------------------------

private enum class ActFilter(private val nl: String, private val en: String) {
    ALL("Alles", "All"), LOGIN("Inloggen", "Sign-ins"), WATCH("Kijken", "Watching"), PROBLEMS("Problemen", "Problems");
    val label get() = tr(nl, en)
}

private fun ActivityLogEntry.isLogin() = type.contains("Authentication", true) || type.startsWith("Session", true)
private fun ActivityLogEntry.isWatch() = type.contains("Playback", true)
private fun ActivityLogEntry.isProblem() = severity == LogLevel.WARNING || severity == LogLevel.ERROR || severity == LogLevel.CRITICAL ||
    type.contains("Failed", true)

@Composable
internal fun ActivityTab(s: AdminState, vm: AdminViewModel) {
    var filter by rememberSaveable { mutableStateOf(ActFilter.ALL) }
    val all = s.activity
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActFilter.entries.forEach { f ->
            val n = if (f == ActFilter.PROBLEMS) all?.count { it.isProblem() } ?: 0 else 0
            SelectPill(f.label + if (n > 0) " · $n" else "", filter == f, { filter = f })
        }
    }
    when {
        all == null && s.activityError != null -> Message(tr("Activiteit laden mislukt", "Couldn't load activity"), s.activityError)
        all == null -> repeat(4) { Box(Modifier.fillMaxWidth().height(58.dp).shimmer(RoundedCornerShape(14.dp))) }
        else -> {
            val list = all.filter {
                when (filter) { ActFilter.ALL -> true; ActFilter.LOGIN -> it.isLogin(); ActFilter.WATCH -> it.isWatch(); ActFilter.PROBLEMS -> it.isProblem() }
            }
            val failed = all.count { it.type.contains("AuthenticationFailed", true) && it.date.isAfter(nowUtc().minusDays(1)) }
            if (failed > 0) Notice(tr("$failed mislukte inlogpoging(en) in de afgelopen 24 uur", "$failed failed sign-in attempt(s) in the last 24 hours"))
            if (list.isEmpty()) Message(tr("Niets in deze categorie", "Nothing in this category"), null)
            Card {
                val images = LocalImages.current
                val now = nowUtc()
                list.take(120).forEach { e ->
                    Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
                        val (icon, color) = activityIcon(e)
                        Box(Modifier.size(34.dp).background(color.copy(alpha = .14f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            Icon(icon, null, Modifier.size(18.dp), tint = color)
                        }
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            (e.shortOverview ?: e.overview)?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (e.userId != UUID(0, 0) && e.userPrimaryImageTag != null) Avatar(images.user(e.userId.toString(), e.userPrimaryImageTag), "", 22.dp, Modifier.padding(start = 8.dp))
                        Text(Admin.ago(e.date, now), style = mono(10), color = HaiColors.Nevel, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
                    }
                }
            }
            PillButton(tr("Vernieuwen", "Refresh"), { vm.loadActivity() }, icon = Icons.Filled.Refresh, style = PillStyle.Tonal)
        }
    }
}

private fun activityIcon(e: ActivityLogEntry): Pair<ImageVector, Color> = when {
    e.type.contains("AuthenticationFailed", true) -> Icons.Filled.Block to HaiColors.Koraal
    e.isProblem() -> Icons.Filled.Warning to HaiColors.Koraal
    e.type.contains("Authentication", true) || e.type == "SessionStarted" -> Icons.AutoMirrored.Filled.Login to HaiColors.Biolicht
    e.type == "SessionEnded" -> Icons.AutoMirrored.Filled.Logout to HaiColors.Nevel
    e.type.contains("PlaybackStopped", true) -> Icons.Filled.Stop to HaiColors.Nevel
    e.isWatch() -> Icons.Filled.PlayArrow to HaiColors.Biolicht
    e.type.contains("User", true) -> Icons.Filled.PersonAdd to HaiColors.Schuim
    e.type.contains("Plugin", true) || e.type.contains("Package", true) -> Icons.Filled.Extension to HaiColors.Schuim
    else -> Icons.Filled.Info to HaiColors.Nevel
}

// --- Bibliotheek ------------------------------------------------------------------------

@Composable
internal fun LibraryTab(s: AdminState, vm: AdminViewModel, openItem: (UUID) -> Unit) {
    val played = s.played
    val images = LocalImages.current
    Label(tr("POPULAIR BIJ IEDEREEN", "POPULAR WITH EVERYONE"))
    if (played == null) Box(Modifier.fillMaxWidth().height(150.dp).shimmer(RoundedCornerShape(18.dp)))
    else {
        val titles = played.mapValues { (_, l) -> l.map { (e, i) -> Triple(if (e.isEpisode) (i.seriesId ?: i.id) else i.id, if (e.isEpisode) e.seriesName.orEmpty() else e.title, e.isEpisode) } }
        val pop = AdminLibrary.popular(titles)
        val itemOf = played.values.flatten().associate { (e, i) -> (if (e.isEpisode) (i.seriesId ?: i.id) else i.id) to i }
        if (pop.isEmpty()) Message(tr("Nog niets gekeken", "Nothing watched yet"), null)
        else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pop.forEachIndexed { i, p ->
                val it0 = itemOf[p.id]
                val url = it0?.let { x ->
                    if (p.isSeries && x.seriesPrimaryImageTag != null) images.item(p.id, ImageType.PRIMARY, x.seriesPrimaryImageTag, maxHeight = 300) else images.poster(x, 300)
                }
                Column(Modifier.width(104.dp).clickable { openItem(p.id) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(HaiColors.Diep2)) {
                        NetImage(url, Modifier.fillMaxSize())
                        Text("${i + 1}", style = mono(12), color = HaiColors.Abyss,
                            modifier = Modifier.padding(6.dp).background(HaiColors.Biolicht, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
                    }
                    Text(p.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(tr("${p.viewers} kijker${if (p.viewers == 1) "" else "s"}", "${p.viewers} viewer${if (p.viewers == 1) "" else "s"}"),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                }
            }
        }
    }

    Label(tr("NIEUW · NOG DOOR NIEMAND GEZIEN", "NEW · NOT WATCHED BY ANYONE"))
    val newest = s.newest
    if (newest == null || played == null) Box(Modifier.fillMaxWidth().height(150.dp).shimmer(RoundedCornerShape(18.dp)))
    else {
        val seen = played.values.flatten().flatMap { (_, i) -> listOfNotNull(i.id, i.seriesId) }.toSet()
        val unseen = newest.filter { it.id !in seen }.take(20)
        if (unseen.isEmpty()) Message(tr("Alles wat nieuw is, is al door iemand gekeken", "Everything new has been watched by someone"), null)
        else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            unseen.forEach { x ->
                Column(Modifier.width(104.dp).clickable { openItem(x.id) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(HaiColors.Diep2)) { NetImage(images.poster(x, 300), Modifier.fillMaxSize()) }
                    Text(x.name.orEmpty(), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(listOfNotNull(if (x.type == BaseItemKind.SERIES) tr("Serie", "Show") else tr("Film", "Movie"), x.dateCreated?.let { Admin.ago(it, nowUtc()) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1)
                }
            }
        }
    }

    CleanupSection(s, vm, openItem)

    Label(tr("MEDIAKWALITEIT", "MEDIA QUALITY"))
    val q = s.quality
    val prog = s.qualityProgress
    when {
        prog != null -> Card {
            Text(tr("Bibliotheek analyseren… ${prog.first}/${if (prog.second > 0) prog.second else "?"}", "Analysing library… ${prog.first}/${if (prog.second > 0) prog.second else "?"}"),
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Bar(if (prog.second > 0) prog.first.toFloat() / prog.second else 0f)
        }
        q == null -> Card {
            Text(tr("Resoluties, HDR, codecs en audio van al je films en afleveringen.", "Resolutions, HDR, codecs and audio of all your movies and episodes."),
                style = MaterialTheme.typography.bodyMedium)
            Text(tr("Kan bij een grote bibliotheek een minuut duren.", "Can take a minute on a large library."), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
            Spacer(Modifier.height(10.dp))
            PillButton(tr("Analyseren", "Analyse"), { vm.analyze() }, icon = Icons.Filled.PlayArrow, style = PillStyle.Accent)
        }
        else -> {
            Text(tr("${q.total} films en afleveringen", "${q.total} movies and episodes"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
            TallyCard(tr("Resolutie", "Resolution"), q.resolution, q.total)
            TallyCard(tr("Beeldbereik", "Dynamic range"), q.range, q.total)
            TallyCard(tr("Videocodec", "Video codec"), q.videoCodec, q.total)
            TallyCard(tr("Audio (standaardspoor)", "Audio (default track)"), q.audio, q.total, max = 8)
            TallyCard(tr("Bestandstype", "Container"), q.container, q.total, max = 6)
            PillButton(tr("Opnieuw analyseren", "Analyse again"), { vm.analyze() }, icon = Icons.Filled.Refresh, style = PillStyle.Tonal)
        }
    }
}

@Composable
private fun TallyCard(title: String, rows: List<Tally>, total: Int, max: Int = 6) {
    Card {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        rows.take(max).forEach { t ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(130.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.weight(1f)) { Bar(if (total > 0) t.count.toFloat() / total else 0f) }
                Text("${t.count}", style = mono(11), color = HaiColors.Nevel, modifier = Modifier.width(56.dp).padding(start = 8.dp))
            }
        }
    }
}

@Composable
internal fun Bar(fraction: Float, color: Color = HaiColors.Biolicht) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(HaiColors.Outline)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color))
    }
}

// --- Gebruikers & apparaten -------------------------------------------------------------

private val BITRATES = listOf(0 to null, 40_000_000 to "40", 20_000_000 to "20", 10_000_000 to "10", 8_000_000 to "8", 4_000_000 to "4")

@Composable
internal fun UsersTab(s: AdminState, vm: AdminViewModel, me: String, myDevice: String, onUser: (UUID) -> Unit) {
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirmText by remember { mutableStateOf("" to "") }
    val images = LocalImages.current
    val now = nowUtc()
    val devices = s.devices.orEmpty()
    var creating by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<UserDto?>(null) }
    AnnounceAdmin()
    AddUserButton { creating = true }
    if (creating) CreateUserDialog(vm.repo, onDismiss = { creating = false; vm.refreshUsers() }) { u -> creating = false; vm.refreshUsers(); managing = u }
    managing?.let { u -> UserManageDialog(u, vm.repo, onDismiss = { managing = null }) { msg -> managing = null; vm.refreshUsers(msg) } }
    Label(tr("GEBRUIKERS · ${s.users.size}", "USERS · ${s.users.size}"))
    s.users.sortedWith(compareByDescending<UserDto> { it.policy?.isAdministrator == true }.thenByDescending { it.lastActivityDate }).forEach { u ->
        val pol = u.policy
        val disabled = pol?.isDisabled == true
        val isMe = u.id.toString().replace("-", "") == me.replace("-", "")
        Card {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onUser(u.id) }, verticalAlignment = Alignment.CenterVertically) {
                Avatar(images.user(u.id.toString(), u.primaryImageTag), u.name.orEmpty(), 40.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(u.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                        if (pol?.isAdministrator == true) AdminBadge()
                        if (disabled) Chip(tr("uit", "disabled"))
                    }
                    val n = devices.count { it.lastUserId == u.id }
                    Text(tr("actief ${Admin.ago(u.lastActivityDate, now)} · $n apparaten", "active ${Admin.ago(u.lastActivityDate, now)} · $n devices"),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                }
            }
            if (pol != null) {
                Spacer(Modifier.height(10.dp))
                Text(tr("Max. bitrate buiten het thuisnetwerk", "Max bitrate outside the home network"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BITRATES.forEach { (bps, label) ->
                        SelectPill(label?.let { "$it Mbps" } ?: tr("Geen limiet", "No limit"), pol.remoteClientBitrateLimit == bps, {
                            if (pol.remoteClientBitrateLimit != bps) vm.setBitrate(u, bps)
                        })
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(tr("Beheren", "Manage"), { managing = u }, style = PillStyle.Tonal)
                if (!isMe && pol.isAdministrator != true) {
                    PillButton(if (disabled) tr("Weer aanzetten", "Enable") else tr("Tijdelijk uitzetten", "Disable"), {
                        confirmText = (if (disabled) tr("${u.name} weer aanzetten?", "Enable ${u.name}?") else tr("${u.name} uitzetten?", "Disable ${u.name}?")) to
                            (if (disabled) tr("Daarna kan ${u.name} weer inloggen en kijken.", "${u.name} can sign in and watch again.")
                            else tr("${u.name} wordt op al zijn apparaten uitgelogd en kan niet meer inloggen tot je het weer aanzet. Kijkgeschiedenis en instellingen blijven bewaard.", "${u.name} is signed out on all devices and can't sign in until you enable them again. Watch history and settings are kept."))
                        confirm = { vm.setDisabled(u, !disabled) }
                    }, icon = Icons.Filled.Block, style = PillStyle.Tonal)
                }
                }
            }
        }
    }

    Label(tr("APPARATEN · ${devices.size}", "DEVICES · ${devices.size}"))
    if (s.devices == null) Box(Modifier.fillMaxWidth().height(120.dp).shimmer(RoundedCornerShape(18.dp)))
    else Card {
        var allDevices by rememberSaveable { mutableStateOf(false) }
        (if (allDevices) devices else devices.take(8)).forEach { d ->
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Devices, null, Modifier.size(20.dp), tint = HaiColors.Nevel)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(d.customName?.takeIf { it.isNotBlank() } ?: d.name.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(d.lastUserName, listOfNotNull(d.appName, d.appVersion).joinToString(" ").takeIf { it.isNotBlank() }, Admin.ago(d.dateLastActivity, now)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Your own device: signing it out would sign you out of this app
                if (d.id == myDevice) Text(tr("dit apparaat", "this device"), style = mono(10), color = HaiColors.Biolicht, modifier = Modifier.padding(horizontal = 12.dp))
                else TextButton(onClick = {
                    confirmText = tr("${d.name} afmelden?", "Sign out ${d.name}?") to tr("Dit apparaat moet daarna opnieuw inloggen.", "This device will have to sign in again.")
                    confirm = { vm.deleteDevice(d) }
                }) { Text(tr("Afmelden", "Sign out"), color = HaiColors.Koraal) }
            }
        }
        if (devices.size > 8) TextButton(onClick = { allDevices = !allDevices }) {
            Text(if (allDevices) tr("Minder tonen", "Show less") else tr("Toon alle ${devices.size}", "Show all ${devices.size}"))
        }
    }
    confirm?.let { action -> Confirm(confirmText.first, confirmText.second, tr("Ja", "Yes"), onDismiss = { confirm = null }, onOk = action) }
}

/** Tasks an admin usually cares about (Jellyfin task keys). */
private val KEY_TASKS = setOf("RefreshLibrary", "RefreshChapterImages", "PluginUpdates", "RefreshGuide", "KeyframeExtraction")

// --- Server -----------------------------------------------------------------------------

@Composable
internal fun ServerTab(s: AdminState, vm: AdminViewModel) {
    var confirm by remember { mutableStateOf<String?>(null) }
    var managed by remember { mutableStateOf<UUID?>(null) }
    val sys = s.system
    if (sys == null && s.serverError != null) { Message(tr("Serverinfo laden mislukt", "Couldn't load server info"), s.serverError); return }
    Card {
        Text(sys?.serverName ?: "…", style = MaterialTheme.typography.titleLarge)
        Text(listOfNotNull(sys?.version?.let { "Jellyfin $it" }, (sys?.operatingSystemDisplayName?.takeIf { it.isNotBlank() } ?: sys?.operatingSystem?.takeIf { it.isNotBlank() }),
            sys?.systemArchitecture?.takeIf { it.isNotBlank() }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        if (sys?.hasPendingRestart == true) Notice(tr("Herstart nodig om wijzigingen toe te passen", "Restart needed to apply changes"))
        if (sys?.hasUpdateAvailable == true) Notice(tr("Er is een Jellyfin-update beschikbaar", "A Jellyfin update is available"))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(tr("Bibliotheken scannen", "Scan libraries"), { confirm = "scan" }, icon = Icons.Filled.Refresh, style = PillStyle.Accent)
            PillButton(tr("Server herstarten", "Restart server"), { confirm = "restart" }, icon = Icons.Filled.RestartAlt, style = PillStyle.Tonal)
        }
    }
    PluginUpdatesCard(s, vm) { confirm = "restart" }
    AlertSettings()
    s.counts?.let { c ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(c.movieCount.toString(), word(c.movieCount, "film", "films", "movie", "movies"), Modifier.weight(1f))
            Tile(c.seriesCount.toString(), word(c.seriesCount, "serie", "series", "show", "shows"), Modifier.weight(1f))
            Tile(c.episodeCount.toString(), word(c.episodeCount, "aflevering", "afleveringen", "episode", "episodes"), Modifier.weight(1f))
        }
    }

    s.storage?.let { st ->
        Label(tr("OPSLAG", "STORAGE"))
        Card {
            // Per schijf één keer (meerdere mappen staan vaak op dezelfde schijf)
            val libs = st.libraries.orEmpty().flatMap { l -> l.folders.orEmpty().map { (l.name ?: "") to it } }
            val sys = listOfNotNull(
                st.transcodingTempFolder?.let { tr("Omzetten (tijdelijk)", "Transcoding (temp)") to it },
                st.cacheFolder?.let { tr("Cache", "Cache") to it },
                st.internalMetadataFolder?.let { tr("Metadata", "Metadata") to it },
                st.programDataFolder?.let { tr("Programmagegevens", "Program data") to it },
            )
            (libs + sys).distinctBy { it.second.deviceId ?: it.second.path }.forEach { (name, f) -> StorageRow(name, f) }
        }
    }

    BackupCard(s, vm)

    if (s.tasks.isNotEmpty()) {
        Label(tr("GEPLANDE TAKEN", "SCHEDULED TASKS"))
        Card {
            val now = nowUtc()
            var allTasks by rememberSaveable { mutableStateOf(false) }
            // Running and failed first; the rest folded away
            val sorted = s.tasks.sortedWith(compareBy({ it.state != TaskState.RUNNING }, { it.lastExecutionResult?.status != TaskCompletionStatus.FAILED }))
            val important = sorted.filter { it.state == TaskState.RUNNING || it.lastExecutionResult?.status == TaskCompletionStatus.FAILED || it.key in KEY_TASKS }
            val shown = if (allTasks) sorted else important.ifEmpty { sorted.take(5) }
            shown.forEach { t ->
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val r = t.lastExecutionResult
                        val line = when {
                            t.state == TaskState.RUNNING -> tr("bezig · ${t.currentProgressPercentage?.toInt() ?: 0}%", "running · ${t.currentProgressPercentage?.toInt() ?: 0}%")
                            r == null -> tr("nog nooit gedraaid", "never ran")
                            r.status == TaskCompletionStatus.FAILED -> tr("mislukt ", "failed ") + Admin.ago(r.endTimeUtc, now)
                            else -> tr("laatst ", "last ") + Admin.ago(r.endTimeUtc, now)
                        }
                        Text(line, style = MaterialTheme.typography.bodySmall,
                            color = if (r?.status == TaskCompletionStatus.FAILED && t.state != TaskState.RUNNING) HaiColors.Koraal else HaiColors.Nevel)
                        if (t.state == TaskState.RUNNING) Box(Modifier.padding(top = 4.dp)) { Bar(((t.currentProgressPercentage ?: 0.0) / 100).toFloat()) }
                    }
                    if (t.state == TaskState.IDLE) TextButton(onClick = { vm.startTask(t.id.orEmpty(), t.name.orEmpty()) }) { Text(tr("Nu starten", "Run now")) }
                    if (t.state == TaskState.RUNNING) TextButton(onClick = { vm.stopTask(t.id.orEmpty(), t.name.orEmpty()) }) { Text(tr("Stoppen", "Stop"), color = HaiColors.Koraal) }
                }
            }
            if (shown.size < sorted.size || allTasks) TextButton(onClick = { allTasks = !allTasks }) {
                Text(if (allTasks) tr("Minder tonen", "Show less") else tr("Toon alle ${sorted.size} taken", "Show all ${sorted.size} tasks"))
            }
        }
    }

    val plugins = PluginUpdates.rows(s.plugins, s.packages)
    if (plugins.isNotEmpty()) {
        Label(tr("PLUGINS · ${plugins.size}", "PLUGINS · ${plugins.size}"))
        Card {
            plugins.forEach { p ->
                Row(Modifier.clickable { managed = p.id }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Extension, null, Modifier.size(20.dp), tint = HaiColors.Nevel)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleSmall)
                        Text(p.version + (p.pending?.takeIf { it != p.version }?.let { " → $it" } ?: ""), style = mono(11), color = HaiColors.Nevel)
                    }
                    val (label, color) = when {
                        p.status == PluginStatus.RESTART -> tr("Herstart nodig", "Restart needed") to HaiColors.Koraal
                        p.status == PluginStatus.DISABLED -> tr("Uit", "Disabled") to HaiColors.Nevel
                        p.status == PluginStatus.MALFUNCTIONED || p.status == PluginStatus.NOT_SUPPORTED -> tr("Werkt niet", "Broken") to HaiColors.Koraal
                        p.update != null -> tr("Update klaar", "Update ready") to HaiColors.Biolicht
                        p.status == PluginStatus.ACTIVE -> tr("Actief", "Active") to HaiColors.Biolicht
                        else -> p.status.name.lowercase() to HaiColors.Nevel
                    }
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color,
                        modifier = Modifier.border(1.dp, color.copy(alpha = .5f), RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 3.dp))
                }
            }
            if (s.packages.isNotEmpty()) TextButton(onClick = { confirm = "catalog" }) { Text(tr("Plugin toevoegen", "Add a plugin")) }
        }
    }

    LogsCard(s, vm)

    plugins.firstOrNull { it.id == managed }?.let { p ->
        PluginDialog(p, s.plugins.any { it.id == p.id && it.canUninstall }, vm) { managed = null }
    }
    when (confirm) {
        "scan" -> ScanDialog(s, vm) { confirm = null }
        "catalog" -> CatalogDialog(s, vm) { confirm = null }
        "restart" -> Confirm(tr("Server herstarten?", "Restart the server?"), tr("Dit gebeurt alleen als niemand iets kijkt. Kijkt er nog iemand, dan wacht de herstart tot die klaar is.", "This only happens when nobody is watching. If someone still is, the restart waits until they're done."),
            tr("Herstarten", "Restart"), { confirm = null }) { vm.restart() }
    }
}

@Composable
private fun StorageRow(name: String, f: FolderStorageDto) {
    val total = f.usedSpace + f.freeSpace
    val used = if (total > 0) f.usedSpace.toFloat() / total else 0f
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tr("${AdminLibrary.bytes(f.freeSpace)} vrij", "${AdminLibrary.bytes(f.freeSpace)} free"), style = mono(11),
                color = if (used > .9f) HaiColors.Koraal else HaiColors.Nevel)
        }
        Box(Modifier.padding(top = 5.dp)) { Bar(used, if (used > .9f) HaiColors.Koraal else HaiColors.Biolicht) }
        Text("${AdminLibrary.bytes(f.usedSpace)} / ${AdminLibrary.bytes(total)} · ${f.path.orEmpty()}", style = MaterialTheme.typography.bodySmall,
            color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}


/** Opruimen: wat niemand (meer) kijkt, met bestandsgrootte, om te weten wat weg kan. */
@Composable
private fun CleanupSection(s: AdminState, vm: AdminViewModel, openItem: (UUID) -> Unit) {
    val images = LocalImages.current
    var stale by rememberSaveable { mutableStateOf(false) }
    var shown by rememberSaveable { mutableStateOf(25) }
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    var confirmSeason by remember { mutableStateOf<Pair<CleanupRow, SeasonUsage>?>(null) }
    confirmSeason?.let { (r, se) ->
        Confirm(
            tr("Seizoen ${se.number} van ${r.title.name} verwijderen?", "Delete season ${se.number} of ${r.title.name}?"),
            tr("De bestanden van dit seizoen worden van de server verwijderd. Dit kan niet ongedaan worden gemaakt.", "This season's files are deleted from the server. This can't be undone.") + "\n\n" +
                if (s.sonarr) tr("Sonarr volgt dit seizoen daarna niet meer, zodat het niet opnieuw gedownload wordt.", "Sonarr then stops following this season, so it isn't downloaded again.")
                else tr("Let op: Sonarr is niet gekoppeld in de Hai Media-plugin. Zet het seizoen daar zelf op niet volgen, anders downloadt Sonarr het opnieuw.", "Note: Sonarr isn't linked in the Hai Media plugin. Unmonitor the season there yourself, or Sonarr downloads it again."),
            tr("Verwijderen", "Delete"), onDismiss = { confirmSeason = null },
        ) { se.id?.let { vm.deleteSeason(r.title.id, it, se.number) } }
    }
    DoneBlock(s, vm, openItem)
    FreedCard(vm)
    Label(tr("OPRUIMEN · WAT NIEMAND KIJKT", "CLEAN UP · WHAT NOBODY WATCHES"))
    val c = s.cleanup
    when {
        c == null && s.cleanupError != null -> Message(tr("Laden mislukt", "Couldn't load"), s.cleanupError)
        c == null -> Box(Modifier.fillMaxWidth().height(150.dp).shimmer(RoundedCornerShape(18.dp)))
        else -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(tr("Nooit gekeken · ${c.never.size}", "Never watched · ${c.never.size}"), { stale = false; shown = 25 },
                    style = if (!stale) PillStyle.Accent else PillStyle.Tonal)
                PillButton(tr("Lang niet gekeken", "Not watched in ages"), { stale = true; shown = 25 },
                    style = if (stale) PillStyle.Accent else PillStyle.Tonal)
            }
            Text(
                if (stale) tr("Langst geleden door iemand gekeken eerst. Ook half gekeken telt als gekeken.", "Longest since anyone watched first. Half watched counts as watched.")
                else tr("Door niemand gestart, langst in de bibliotheek eerst (net toegevoegd staat er niet tussen).", "Started by nobody, longest in the library first (just added is left out)."),
                style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
            Text(
                if (c.withHistory) tr("Met de kijkgeschiedenis van Playback Reporting (echte afspeelsessies van minstens een minuut).", "With Playback Reporting's watch history (real play sessions of at least a minute).")
                else tr("Zonder Playback Reporting: alleen de laatste speeldatum die Jellyfin onthoudt.", "Without Playback Reporting: only the last-played date Jellyfin keeps."),
                style = MaterialTheme.typography.bodySmall, color = if (c.withHistory) HaiColors.Biolicht else HaiColors.Nevel, modifier = Modifier.padding(bottom = 4.dp),
            )
            val rows = (if (stale) c.stale else c.never).take(shown)
            LaunchedEffect(rows.map { it.title.id }) { vm.loadSizes(rows.map { it.title.id }) }
            val known = rows.mapNotNull { s.sizes[it.title.id]?.takeIf { b -> b > 0 } }
            if (known.isNotEmpty()) Text(tr("Samen ${AdminLibrary.bytes(known.sum())} (van de ${known.size} getoond)", "Together ${AdminLibrary.bytes(known.sum())} (of the ${known.size} shown)"),
                style = mono(11), color = HaiColors.Biolicht)
            if (rows.isEmpty()) Message(if (stale) tr("Nog niets gekeken", "Nothing watched yet") else tr("Alles is door iemand gestart", "Everything was started by someone"), null)
            else Card {
                val now = java.time.LocalDateTime.now()
                rows.forEach { r ->
                    val item = s.cleanupItems[r.title.id]
                    val open = r.title.id.toString() in expanded
                    Row(Modifier.fillMaxWidth().clickable { openItem(r.title.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(HaiColors.Diep2)) {
                            item?.let { NetImage(images.poster(it, 160), Modifier.fillMaxSize()) }
                        }
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(r.title.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(if (r.title.isSeries) tr("Serie", "Show") else tr("Film", "Movie"), r.title.year?.toString(),
                                r.plays.takeIf { it > 0 }?.let { tr("$it× bekeken", "watched $it×") }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1)
                            Text(
                                if (r.lastWatched != null) tr("laatst gekeken ${Admin.ago(r.lastWatched, now)}", "last watched ${Admin.ago(r.lastWatched, now)}") + (r.lastBy?.takeIf { it.isNotBlank() }?.let { tr(" · door $it", " · by $it") } ?: "")
                                else tr("toegevoegd ${r.title.added?.let { Admin.ago(it, now) } ?: "?"}", "added ${r.title.added?.let { Admin.ago(it, now) } ?: "?"}"),
                                style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val b = s.sizes[r.title.id]
                        Text(when { b == null -> "…"; b <= 0 -> "—"; else -> AdminLibrary.bytes(b) }, style = mono(11), color = HaiColors.Schuim, modifier = Modifier.padding(start = 8.dp))
                        if (r.seasons.size > 1) SmallIcon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, tr("Seizoenen", "Seasons")) {
                            expanded = if (open) expanded - r.title.id.toString() else expanded + r.title.id.toString()
                        }
                    }
                    if (open) {
                        LaunchedEffect(r.title.id) { vm.loadSizes(r.seasons.mapNotNull { it.id }) }
                        Column(Modifier.padding(start = 52.dp, bottom = 6.dp)) {
                            r.seasons.forEach { se ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(tr("Seizoen ${se.number}", "Season ${se.number}"), style = MaterialTheme.typography.labelLarge)
                                        Text(se.lastWatched?.let { tr("laatst gekeken ${Admin.ago(it, now)}", "last watched ${Admin.ago(it, now)}") + (se.lastBy?.takeIf { b -> b.isNotBlank() }?.let { b -> tr(" · door $b", " · by $b") } ?: "") }
                                            ?: tr("nooit gekeken", "never watched"),
                                            style = MaterialTheme.typography.bodySmall, color = if (se.lastWatched == null) HaiColors.Koraal else HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    val sb = se.id?.let { s.sizes[it] }
                                    Text(when { se.id == null -> ""; sb == null -> "…"; sb <= 0 -> "—"; else -> AdminLibrary.bytes(sb) }, style = mono(11), color = HaiColors.Schuim)
                                    if (se.id != null) SmallIcon(Icons.Filled.DeleteOutline, tr("Seizoen ${se.number} verwijderen", "Delete season ${se.number}")) { confirmSeason = r to se }
                                }
                            }
                        }
                    }
                }
            }
            val total = if (stale) c.stale.size else c.never.size
            if (shown < total) PillButton(tr("Meer tonen (${total - shown})", "Show more (${total - shown})"), { shown += 25 }, style = PillStyle.Tonal)
        }
    }
}

/** Wat het opruimen tot nu toe opleverde; tikken toont de laatste titels. Nog niets verwijderd = niets tonen. */
@Composable
private fun FreedCard(vm: AdminViewModel) {
    val t by vm.freed.total.collectAsState(initial = null)
    val total = t?.takeIf { it.count > 0 } ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    Label(tr("VRIJGEMAAKT", "FREED UP"))
    Card {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (total.bytes > 0) AdminLibrary.bytes(total.bytes) else tr("Grootte onbekend", "Size unknown"), style = MaterialTheme.typography.titleLarge, color = HaiColors.Biolicht)
                Text(plural(total.count, "verwijdering met deze app", "verwijderingen met deze app", "deletion with this app", "deletions with this app"),
                    style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
            }
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) tr("Inklappen", "Collapse") else tr("Wat er weg is", "What was deleted"), tint = HaiColors.Nevel)
        }
        if (open) {
            val now = java.time.LocalDateTime.now()
            total.items.take(20).forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Admin.ago(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(f.at), java.time.ZoneId.systemDefault()), now), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                    }
                    Text(if (f.bytes > 0) AdminLibrary.bytes(f.bytes) else "—", style = mono(11), color = HaiColors.Schuim)
                }
            }
        }
    }
}

/** Opruimen: titels die kijkers als "klaar mee" markeerden (Hai Media-plugin). Leeg of niet beschikbaar = niets tonen. */
@Composable
private fun DoneBlock(s: AdminState, vm: AdminViewModel, openItem: (UUID) -> Unit) {
    val d = s.done ?: return
    if (d.items.isEmpty()) return
    val images = LocalImages.current
    var deleting by remember { mutableStateOf<BaseItemDto?>(null) }
    deleting?.let { item ->
        DeleteTitleFlow(item, vm.repo, onClose = { deleting = null }, onDeleted = { vm.clearDone(item.id, deleted = true) })
    }
    Label(tr("MAG WEG VOLGENS KIJKERS", "VIEWERS SAY IT CAN GO"))
    LaunchedEffect(d.items.map { it.itemId }) { vm.loadSizes(d.items.map { it.itemId }) }
    Card {
        val now = java.time.LocalDateTime.now()
        d.items.forEach { e ->
            val item = s.doneItems[e.itemId]
            Row(Modifier.fillMaxWidth().clickable { openItem(e.itemId) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(HaiColors.Diep2)) {
                    item?.let { NetImage(images.poster(it, 160), Modifier.fillMaxSize()) }
                }
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(if (e.isSeries) tr("Serie", "Show") else tr("Film", "Movie"), e.year?.toString(),
                        if (d.users > 0) tr("${e.marks.size} van ", "${e.marks.size} of ") + plural(d.users, "kijker", "kijkers", "viewer", "viewers") else null,
                    ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1)
                    Text(listOfNotNull(e.names.joinToString(", ").takeIf { it.isNotBlank() }, e.newest?.let { Admin.ago(it, now) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.Biolicht, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val b = s.sizes[e.itemId]
                Text(when { b == null -> "…"; b <= 0 -> "—"; else -> AdminLibrary.bytes(b) }, style = mono(11), color = HaiColors.Schuim, modifier = Modifier.padding(start = 8.dp))
            }
            Row(Modifier.padding(start = 52.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(tr("Verwijderen", "Delete"), { item?.let { deleting = it } }, icon = Icons.Filled.DeleteOutline, enabled = item != null)
                PillButton(tr("Houden", "Keep"), { vm.clearDone(e.itemId, deleted = false) })
            }
        }
    }
}
