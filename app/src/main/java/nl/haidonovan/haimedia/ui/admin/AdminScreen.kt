package nl.haidonovan.haimedia.ui.admin

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.AdminRepository
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.Avatar
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiFonts
import nl.haidonovan.haimedia.ui.HaiTextField
import nl.haidonovan.haimedia.ui.LocalImages
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PageTitle
import nl.haidonovan.haimedia.ui.SelectPill
import nl.haidonovan.haimedia.ui.diepte.Waterline
import nl.haidonovan.haimedia.ui.logboek.LogEntry
import nl.haidonovan.haimedia.ui.logboek.toLogEntry
import nl.haidonovan.haimedia.ui.shimmer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemCounts
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PluginInfo
import org.jellyfin.sdk.model.api.PluginStatus
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.jellyfin.sdk.model.api.SystemInfo
import org.jellyfin.sdk.model.api.UserDto
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

enum class AdminTab(private val nl: String, private val en: String) {
    NOW("Nu bezig", "Now playing"), STATS("Statistieken", "Statistics"), ACTIVITY("Activiteit", "Activity"),
    LIBRARY("Bibliotheek", "Library"), USERS("Gebruikers", "Users"), SERVER("Server", "Server");
    val label: String get() = tr(nl, en)
}

data class AdminState(
    val sessions: List<SessionInfoDto>? = null,
    val sessionsError: String? = null,
    val users: List<UserDto> = emptyList(),
    /** Per gebruiker wat hij zag (null = nog aan het laden). */
    val played: Map<UUID, List<Pair<LogEntry, BaseItemDto>>>? = null,
    val statsError: String? = null,
    val counts: ItemCounts? = null,
    val system: SystemInfo? = null,
    val plugins: List<PluginInfo> = emptyList(),
    val serverError: String? = null,
    val activity: List<org.jellyfin.sdk.model.api.ActivityLogEntry>? = null,
    val activityError: String? = null,
    val storage: org.jellyfin.sdk.model.api.SystemStorageDto? = null,
    val tasks: List<org.jellyfin.sdk.model.api.TaskInfo> = emptyList(),
    val packages: List<org.jellyfin.sdk.model.api.PackageInfo> = emptyList(),
    /** Plugins die nu worden bijgewerkt. */
    val installing: Set<UUID> = emptySet(),
    /** Herstart gevraagd; wachten tot de server weer antwoordt. */
    val restarting: Boolean = false,
    /** Herstart uitgesteld: wie er nog kijkt. Null = we wachten nergens op. */
    val restartWaiting: List<String>? = null,
    val logs: List<org.jellyfin.sdk.model.api.LogFile> = emptyList(),
    val logLines: List<LogLine>? = null,
    val logError: String? = null,
    /** Null = deze server kent geen back-ups (Jellyfin ouder dan 10.11). */
    val backups: List<org.jellyfin.sdk.model.api.BackupManifestDto>? = null,
    val backingUp: Boolean = false,
    val scanLibraries: List<Pair<UUID, String>> = emptyList(),
    val devices: List<org.jellyfin.sdk.model.api.DeviceInfoDto>? = null,
    val newest: List<BaseItemDto>? = null,
    val quality: Quality? = null,
    /** Kwaliteitsanalyse bezig: (gedaan, totaal). */
    val qualityProgress: Pair<Int, Int>? = null,
    /** Korte melding na een actie ("Scan gestart"). */
    val notice: String? = null,
    /** Opruimen: nooit / lang niet gekeken (null = nog niet geladen). */
    val cleanup: Cleanup? = null,
    val cleanupItems: Map<UUID, BaseItemDto> = emptyMap(),
    val cleanupError: String? = null,
    /** Bestandsgrootte per titel (bytes; -1 = onbekend), lui geladen voor wat in beeld staat. */
    val sizes: Map<UUID, Long> = emptyMap(),
    /** Sonarr is gekoppeld in de Hai Media-plugin (seizoen verwijderen = daar ook niet meer volgen). */
    val sonarr: Boolean = false,
    /** "Mag weg volgens kijkers" (null = niet geladen of niet beschikbaar; zie [doneLoaded]). */
    val done: nl.haidonovan.haimedia.data.Done.Overview? = null,
    val doneLoaded: Boolean = false,
    val doneItems: Map<UUID, BaseItemDto> = emptyMap(),
)

class AdminViewModel(internal val repo: AdminRepository, internal val freed: nl.haidonovan.haimedia.data.FreedLog) : ViewModel() {
    val state = MutableStateFlow(AdminState())

    init { refreshSessions(); loadStats(); loadServer(); loadMaintenance() }

    private fun note(text: String) { state.value = state.value.copy(notice = text) }
    fun clearNotice() { state.value = state.value.copy(notice = null) }
    private fun failText(e: Throwable) = tr("Mislukt: ", "Failed: ") + (e.message ?: e.javaClass.simpleName)

    fun loadActivity() = viewModelScope.launch {
        runCatching { repo.activity() }.onSuccess { state.value = state.value.copy(activity = it, activityError = null) }
            .onFailure { state.value = state.value.copy(activityError = it.message ?: it.javaClass.simpleName) }
    }

    fun loadMaintenance() = viewModelScope.launch {
        runCatching { repo.storage() }.onSuccess { state.value = state.value.copy(storage = it) }
        runCatching { repo.tasks() }.onSuccess { t -> state.value = state.value.copy(tasks = t.sortedWith(compareBy({ it.category }, { it.name }))) }
        runCatching { repo.packages() }.onSuccess { state.value = state.value.copy(packages = it) }
        runCatching { repo.system() }.onSuccess { state.value = state.value.copy(system = it) }
        runCatching { repo.plugins() }.onSuccess { p -> state.value = state.value.copy(plugins = p.sortedBy { it.name.lowercase() }) }
        runCatching { repo.logs() }.onSuccess { l -> state.value = state.value.copy(logs = l.sortedByDescending { it.dateModified }) }
        loadBackups()
    }

    private suspend fun loadBackups() {
        runCatching { repo.backups() }.onSuccess { l -> state.value = state.value.copy(backups = l.sortedByDescending { it.dateCreated }) }
    }

    private var logJob: kotlinx.coroutines.Job? = null
    fun openLog(f: org.jellyfin.sdk.model.api.LogFile) {
        logJob?.cancel()
        state.value = state.value.copy(logLines = null, logError = null)
        if (f.size > 30_000_000) { state.value = state.value.copy(logError = tr("Dit logboek is te groot om hier te openen", "This log is too large to open here")); return }
        logJob = viewModelScope.launch {
            runCatching { val raw = repo.log(f.name); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ServerLog.parse(raw) } }
                .onSuccess { state.value = state.value.copy(logLines = it) }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException) state.value = state.value.copy(logError = failText(it)) }
        }
    }
    fun closeLog() { logJob?.cancel(); state.value = state.value.copy(logLines = null, logError = null) }

    /** Alleen als niemand kijkt. De aanvraag zelf kan verlopen terwijl Jellyfin doorwerkt, dus daarna kijken of hij er staat. */
    fun backup() = viewModelScope.launch {
        if (state.value.backingUp) return@launch
        val names = runCatching { repo.sessions() }.getOrElse { note(failText(it)); return@launch }.let { RestartGuard.watching(it) }
        if (names.isNotEmpty()) { note(tr("Geen back-up gemaakt: ${names.joinToString(", ")} kijkt nu", "No backup made: ${names.joinToString(", ")} is watching")); return@launch }
        state.value = state.value.copy(backingUp = true)
        try {
            val before = repo.backups().map { it.path }.toSet()
            val call: Result<Any> = runCatching { repo.createBackup() }
            val refused = call.exceptionOrNull() as? org.jellyfin.sdk.api.client.exception.InvalidStatusException
            val ok = refused == null && kotlinx.coroutines.withTimeoutOrNull(600_000) {
                while (runCatching { repo.backups() }.getOrNull()?.any { it.path !in before } != true) delay(3000)
                true
            } == true
            loadBackups()
            note(if (ok) tr("Back-up gemaakt", "Backup made") else tr("Back-up mislukt; kijk in het logboek", "Backup failed; check the log"))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { note(failText(e)) }
        finally { state.value = state.value.copy(backingUp = false) }
    }

    fun stopTask(id: String, name: String) = viewModelScope.launch {
        runCatching { repo.stopTask(id) }.onSuccess { note(tr("$name gestopt", "$name stopped")); delay(1200); loadMaintenance() }.onFailure { note(failText(it)) }
    }
    fun setPlugin(p: PluginRow, on: Boolean) = viewModelScope.launch {
        runCatching { repo.setPlugin(p.id, p.version, on) }.onSuccess {
            note(if (on) tr("${p.name} gaat aan na een herstart", "${p.name} turns on after a restart") else tr("${p.name} gaat uit na een herstart", "${p.name} turns off after a restart")); loadMaintenance()
        }.onFailure { note(failText(it)) }
    }
    fun uninstallPlugin(p: PluginRow) = viewModelScope.launch {
        runCatching { repo.uninstallPlugin(p.id, p.version) }.onSuccess { note(tr("${p.name} is weg na een herstart", "${p.name} is gone after a restart")); loadMaintenance() }.onFailure { note(failText(it)) }
    }
    fun loadLibraries() = viewModelScope.launch {
        runCatching { repo.libraries() }.onSuccess { l ->
            state.value = state.value.copy(scanLibraries = l.mapNotNull { v -> runCatching { java.util.UUID.fromString(v.itemId?.let { if ('-' in it) it else it.replace(Regex("(.{8})(.{4})(.{4})(.{4})(.{12})"), "$1-$2-$3-$4-$5") }) }.getOrNull()?.let { it to v.name.orEmpty() } })
        }.onFailure { note(failText(it)) }
    }
    fun scanLibrary(id: UUID, name: String) = viewModelScope.launch {
        runCatching { repo.scanLibrary(id) }.onSuccess { note(tr("$name wordt gescand", "Scanning $name")) }.onFailure { note(failText(it)) }
    }

    fun loadDevices() = viewModelScope.launch { runCatching { repo.devices() }.onSuccess { d -> state.value = state.value.copy(devices = d.sortedByDescending { it.dateLastActivity }) } }
    fun loadNewest() = viewModelScope.launch { runCatching { repo.newest() }.onSuccess { state.value = state.value.copy(newest = it) } }

    /**
     * Opruimen: alle titels + wat iedereen ooit startte (Jellyfins laatste speeldatum) + de echte kijkgeschiedenis uit
     * Playback Reporting als die er is → nooit / lang niet gekeken, met per serie de seizoenen.
     */
    fun loadCleanup() = viewModelScope.launch {
        runCatching {
            coroutineScope {
                val usersD = async { state.value.users.ifEmpty { repo.users() } }
                val titlesD = async { repo.titles() }
                val episodesD = async { runCatching { repo.episodes() }.getOrDefault(emptyList()) }
                val historyD = async { repo.playbackHistory() }
                launch { val linked = repo.sonarrLinked(); state.value = state.value.copy(sonarr = linked) }
                val watched = repo.lastPlayedByUser(usersD.await())
                val titles = titlesD.await(); val episodes = episodesD.await(); val history = historyD.await()
                val ep = episodes.associateBy { it.id }
                val titleIds = titles.associateBy { it.id }
                val watches = ArrayList<CleanupWatch>()
                for ((u, items) in watched) for (i in items) {
                    val at = i.userData?.lastPlayedDate ?: continue
                    val isEp = i.type == BaseItemKind.EPISODE
                    watches += CleanupWatch(if (isEp) (i.seriesId ?: i.id) else i.id, u.name.orEmpty(), at, season = if (isEp) i.parentIndexNumber else null)
                }
                history?.forEach { (id, user, rest) ->
                    val e = ep[id]
                    when {
                        e?.seriesId != null -> watches += CleanupWatch(e.seriesId!!, user, rest.first, e.parentIndexNumber, rest.second, fromHistory = true)
                        id in titleIds -> watches += CleanupWatch(id, user, rest.first, plays = rest.second, fromHistory = true)
                    }   // (gone from the library: skipped)
                }
                val seasons = episodes.filter { it.seriesId != null && it.parentIndexNumber != null && it.seasonId != null }
                    .groupBy { it.seriesId!! }.mapValues { (_, l) -> l.map { it.parentIndexNumber!! to it.seasonId!! }.distinctBy { it.first } }
                val rows = titles.map { CleanupTitle(it.id, it.name.orEmpty(), it.type == BaseItemKind.SERIES, it.productionYear, it.dateCreated) }
                AdminCleanup.build(rows, watches, java.time.LocalDateTime.now(), seasons, withHistory = history != null) to titleIds
            }
        }.onSuccess { (c, items) -> state.value = state.value.copy(cleanup = c, cleanupItems = items, cleanupError = null) }
            .onFailure { state.value = state.value.copy(cleanupError = it.message ?: it.javaClass.simpleName) }
    }

    /**
     * Opruimen: één seizoen weg. Jellyfin verwijdert de bestanden; als Sonarr gekoppeld is, volgt die het seizoen
     * daarna niet meer (anders downloadt hij het opnieuw).
     */
    fun deleteSeason(seriesId: UUID, seasonId: UUID, number: Int) = viewModelScope.launch {
        val tvdb = state.value.cleanupItems[seriesId]?.providerIds?.entries?.firstOrNull { it.key.equals("Tvdb", true) }?.value?.toIntOrNull()
        val show = state.value.cleanupItems[seriesId]?.name.orEmpty()
        val size = kotlinx.coroutines.withTimeoutOrNull(10_000) { runCatching { repo.parentSize(seasonId) }.getOrNull() } ?: 0L
        val del = runCatching { repo.deleteItem(seasonId) }
        if (del.isFailure) { note(failText(del.exceptionOrNull()!!)); return@launch }
        runCatching { freed.add(tr("$show · seizoen $number", "$show · season $number"), size) }
        val text = when {
            !state.value.sonarr -> tr("Seizoen $number verwijderd. Sonarr is niet gekoppeld: zet het daar zelf op niet volgen.", "Season $number deleted. Sonarr isn't linked: unmonitor it there yourself.")
            tvdb == null -> tr("Seizoen $number verwijderd. Geen TVDB-nummer bekend: zet het in Sonarr zelf op niet volgen.", "Season $number deleted. No TVDB id known: unmonitor it in Sonarr yourself.")
            else -> repo.unmonitorSeason(tvdb, number).let { (ok, msg) ->
                if (ok) tr("Seizoen $number verwijderd en Sonarr volgt het niet meer.", "Season $number deleted and Sonarr no longer follows it.")
                else tr("Seizoen $number verwijderd, maar Sonarr: $msg", "Season $number deleted, but Sonarr: $msg")
            }
        }
        note(text + if (size > 0) tr(" ${AdminLibrary.bytes(size)} vrijgemaakt.", " ${AdminLibrary.bytes(size)} freed.") else "")
        sizeAsked.remove(seasonId); sizeAsked.remove(seriesId)
        state.value = state.value.copy(sizes = state.value.sizes - seasonId - seriesId)
        loadCleanup().join()
        loadSizes(listOf(seriesId))   // the show's total changed (the list's own size request keys on the same ids)
    }

    /** Titels die kijkers als "klaar mee" markeerden (alleen met de Hai Media-plugin). */
    fun loadDone() = viewModelScope.launch {
        val o = repo.done.list()
        val items = o?.items?.map { it.itemId }?.let { ids -> runCatching { repo.itemsByIds(ids) }.getOrDefault(emptyList()) }.orEmpty()
        state.value = state.value.copy(done = o, doneLoaded = true, doneItems = items.associateBy { it.id })
    }

    /** Markeringen van een titel weghalen (na verwijderen, of "Houden"). */
    fun clearDone(id: UUID, deleted: Boolean) = viewModelScope.launch {
        val name = state.value.done?.items?.firstOrNull { it.itemId == id }?.name.orEmpty()
        val ok = repo.done.clear(id)
        if (ok || deleted) state.value = state.value.copy(done = state.value.done?.let { d -> d.copy(items = d.items.filter { it.itemId != id }) })
        note(when {
            deleted -> tr("$name verwijderd", "$name deleted")
            ok -> tr("$name blijft staan", "$name stays")
            else -> tr("Markering weghalen lukte niet", "Couldn't clear the mark")
        })
        if (deleted) loadCleanup()
    }

    /** Groottes voor de titels in beeld (3 tegelijk; elke titel één keer). */
    private val sizeAsked = HashSet<UUID>()
    fun loadSizes(ids: List<UUID>) {
        val todo = ids.filter { sizeAsked.add(it) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            val gate = kotlinx.coroutines.sync.Semaphore(3)
            todo.map { id ->
                launch {
                    val item = state.value.cleanupItems[id] ?: state.value.doneItems[id]
                    // a title (movie: its file; show: all episodes) or a season id (its episodes)
                    val size = gate.withPermit { runCatching { if (item != null) repo.titleSize(item) else repo.parentSize(id) }.getOrNull() } ?: -1L
                    state.value = state.value.copy(sizes = state.value.sizes + (id to size))
                }
            }
        }
    }

    fun analyze() = viewModelScope.launch {
        state.value = state.value.copy(qualityProgress = 0 to 0)
        runCatching {
            repo.mediaStreams { done, total -> state.value = state.value.copy(qualityProgress = done to total) }
        }.onSuccess { items ->
            val facts = items.map { i ->
                val v = i.mediaStreams?.firstOrNull { it.type == org.jellyfin.sdk.model.api.MediaStreamType.VIDEO }
                val a = i.mediaStreams?.filter { it.type == org.jellyfin.sdk.model.api.MediaStreamType.AUDIO }?.let { l -> l.firstOrNull { it.isDefault } ?: l.firstOrNull() }
                StreamFacts(v?.width, v?.height, v?.codec, v?.videoRangeType?.serialName, a?.codec, a?.profile, a?.channels, i.container)
            }
            state.value = state.value.copy(quality = AdminLibrary.quality(facts), qualityProgress = null)
        }.onFailure { state.value = state.value.copy(qualityProgress = null); note(failText(it)) }
    }

    fun scan() = viewModelScope.launch {
        runCatching { repo.scanLibraries() }.onSuccess { note(tr("Bibliotheekscan gestart", "Library scan started")); delay(1500); loadMaintenance() }.onFailure { note(failText(it)) }
    }
    fun startTask(id: String, name: String) = viewModelScope.launch {
        runCatching { repo.startTask(id) }.onSuccess { note(tr("$name gestart", "$name started")); delay(1200); loadMaintenance() }.onFailure { note(failText(it)) }
    }
    private var restartJob: kotlinx.coroutines.Job? = null

    /**
     * Herstart alleen als niemand iets kijkt (ook gepauzeerd telt). Kijkt er iemand, dan wacht hij zolang Beheer open is.
     * Kunnen we niet zien wie er kijkt, dan herstart hij niet.
     */
    fun restart() {
        if (restartJob?.isActive == true) return
        restartJob = viewModelScope.launch {
            try {
                var idle = 0
                var waited = false
                while (true) {
                    val sessions = runCatching { repo.sessions() }.getOrElse {
                        if (!waited) { note(tr("Niet herstart: kan niet zien of er iemand kijkt", "Not restarted: can't tell whether anyone is watching")); return@launch }
                        null
                    }
                    val names = sessions?.let { RestartGuard.watching(it) }
                    // Na wachten pas herstarten als het even stil blijft: tussen twee afleveringen speelt er ook kort niets
                    idle = if (names?.isEmpty() == true) idle + 1 else 0
                    if (idle >= (if (waited) RestartGuard.QUIET_CHECKS else 1)) break
                    waited = true
                    state.value = state.value.copy(restartWaiting = names?.takeIf { it.isNotEmpty() } ?: state.value.restartWaiting.orEmpty())
                    delay(10_000)
                }
                state.value = state.value.copy(restartWaiting = null, restarting = true)
                doRestart()
            } finally { state.value = state.value.copy(restartWaiting = null, restarting = false) }
            loadMaintenance(); refreshSessions()
        }
    }

    fun cancelRestart() { if (state.value.restartWaiting != null) restartJob?.cancel() }

    private suspend fun doRestart() {
        runCatching { repo.restartServer() }.exceptionOrNull()?.let { note(failText(it)); return }
        val start = System.currentTimeMillis()
        val back = kotlinx.coroutines.withTimeoutOrNull(240_000) {
            var gone = false
            var ok = 0
            while (ok < 2) {
                delay(2000)
                val up = runCatching { repo.system() }.isSuccess
                if (!up) gone = true
                // Een heel snelle herstart kunnen we missen; na 30 s telt antwoord ook als terug
                ok = if (up && (gone || System.currentTimeMillis() - start > 30_000)) ok + 1 else 0
            }
            true
        } == true
        note(if (back) tr("De server is weer terug", "The server is back") else tr("De server reageert nog niet; kijk zo nog eens", "The server isn't responding yet; check again in a moment"))
    }

    /** Eén voor één installeren en controleren of Jellyfin de nieuwe versie echt heeft klaargezet. */
    fun installUpdates(rows: List<PluginRow>) = viewModelScope.launch {
        if (state.value.installing.isNotEmpty()) return@launch
        val failed = ArrayList<String>()
        state.value = state.value.copy(installing = rows.map { it.id }.toSet())
        try {
            for (r in rows) {
                val u = r.update ?: continue
                val ok = runCatching { repo.installPackage(u.pkg.name, u.pkg.guid, u.target.version, u.target.repositoryUrl) }.isSuccess &&
                    kotlinx.coroutines.withTimeoutOrNull(90_000) {
                        while (true) {
                            val p = runCatching { repo.plugins() }.getOrNull()
                            if (p != null) {
                                state.value = state.value.copy(plugins = p)
                                if (p.any { it.id == r.id && it.version == u.target.version }) break
                            }
                            delay(1500)
                        }
                        true
                    } == true
                if (!ok) failed += r.name
                state.value = state.value.copy(installing = state.value.installing - r.id)
            }
        } finally { state.value = state.value.copy(installing = emptySet()) }
        note(if (failed.isEmpty()) tr("Geïnstalleerd; herstart de server om het te gebruiken", "Installed; restart the server to use it")
            else tr("Bijwerken mislukt: ", "Update failed: ") + failed.joinToString(", "))
        loadMaintenance()
    }
    fun setDisabled(u: UserDto, disabled: Boolean) = viewModelScope.launch {
        val pol = u.policy ?: return@launch
        runCatching { repo.updatePolicy(u.id, pol.copy(isDisabled = disabled)) }
            .onSuccess { note(if (disabled) tr("${u.name} uitgeschakeld", "${u.name} disabled") else tr("${u.name} weer aan", "${u.name} enabled")); reloadUsers() }
            .onFailure { note(failText(it)) }
    }
    fun setBitrate(u: UserDto, bps: Int) = viewModelScope.launch {
        val pol = u.policy ?: return@launch
        runCatching { repo.updatePolicy(u.id, pol.copy(remoteClientBitrateLimit = bps)) }
            .onSuccess { note(tr("Limiet voor ${u.name} aangepast", "Limit for ${u.name} updated")); reloadUsers() }
            .onFailure { note(failText(it)) }
    }
    fun deleteDevice(d: org.jellyfin.sdk.model.api.DeviceInfoDto) = viewModelScope.launch {
        runCatching { repo.deleteDevice(d.id.orEmpty()) }.onSuccess { note(tr("${d.name} afgemeld", "${d.name} signed out")); loadDevices() }.onFailure { note(failText(it)) }
    }
    fun refreshUsers(message: String? = null) = viewModelScope.launch { reloadUsers(); message?.let { note(it) } }
    private suspend fun reloadUsers() { runCatching { repo.users() }.onSuccess { state.value = state.value.copy(users = it) } }

    fun refreshSessions() = viewModelScope.launch {
        runCatching { repo.sessions() }
            .onSuccess { s -> state.value = state.value.copy(sessions = s.sortedWith(compareBy<SessionInfoDto> { it.nowPlayingItem == null }.thenByDescending { it.lastActivityDate }), sessionsError = null) }
            .onFailure { state.value = state.value.copy(sessionsError = it.message ?: it.javaClass.simpleName) }
    }

    fun loadStats() = viewModelScope.launch {
        runCatching {
            val users = repo.users()
            state.value = state.value.copy(users = users)
            val played = repo.playedByUser(users).mapValues { (_, items) -> items.mapNotNull { i -> i.toLogEntry()?.let { it to i } } }
            state.value = state.value.copy(played = played, statsError = null)
        }.onFailure { state.value = state.value.copy(statsError = it.message ?: it.javaClass.simpleName) }
    }

    fun loadServer() = viewModelScope.launch {
        runCatching { repo.system() }.onSuccess { state.value = state.value.copy(system = it) }
            .onFailure { state.value = state.value.copy(serverError = it.message ?: it.javaClass.simpleName) }
        runCatching { repo.plugins() }.onSuccess { p -> state.value = state.value.copy(plugins = p.sortedBy { it.name.lowercase() }) }
        runCatching { repo.counts() }.onSuccess { state.value = state.value.copy(counts = it) }
    }

    fun send(sessionId: String, text: String, done: (Boolean) -> Unit) = viewModelScope.launch {
        done(runCatching { repo.sendMessage(sessionId, text) }.isSuccess)
    }

    fun command(sessionId: String, cmd: PlaystateCommand) = viewModelScope.launch {
        runCatching { repo.playstate(sessionId, cmd) }
        delay(700); refreshSessions()
    }
}

/** Beheer: alleen voor beheerders (zie MeScreen). */
@Composable
fun AdminScreen(repo: AdminRepository, freed: nl.haidonovan.haimedia.data.FreedLog, onBack: () -> Unit, openItem: (UUID) -> Unit, myId: String = "", myDevice: String = "") {
    val vm = viewModel(key = "admin") { AdminViewModel(repo, freed) }
    val s by vm.state.collectAsState()
    val tv = LocalIsTv.current
    val side = if (tv) 48.dp else 20.dp
    var tab by rememberSaveable { mutableStateOf(AdminTab.NOW) }
    var userDetail by rememberSaveable { mutableStateOf<String?>(null) }

    // "Nu bezig" ververst zichzelf elke 5 s zolang het tabblad open is; andere tabbladen laden bij openen
    LaunchedEffect(tab) {
        when (tab) {
            AdminTab.ACTIVITY -> vm.loadActivity()
            AdminTab.LIBRARY -> { if (s.newest == null) vm.loadNewest(); if (s.cleanup == null) vm.loadCleanup(); if (!s.doneLoaded) vm.loadDone() }
            AdminTab.USERS -> vm.loadDevices()
            AdminTab.SERVER -> while (true) { vm.loadMaintenance(); delay(8_000) }
            else -> {}
        }
        while (tab == AdminTab.NOW) { delay(5_000); vm.refreshSessions() }
    }
    s.notice?.let { n -> LaunchedEffect(n) { delay(3500); vm.clearNotice() } }

    val detailUser = userDetail?.let { id -> s.users.firstOrNull { it.id.toString() == id } }
    if (detailUser != null) {
        UserDetail(detailUser, s.played?.get(detailUser.id).orEmpty(), side, onBack = { userDetail = null }, openItem = openItem)
        return
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
        PageTitle(tr("Beheer", "Admin"), trailing = {
            if (!tv) IconButton(onClick = onBack, modifier = Modifier.background(HaiColors.Diep2, CircleShape)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Terug", "Back"), tint = HaiColors.Schuim)
            }
        })
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AdminTab.entries.forEach { t ->
                val n = if (t == AdminTab.NOW) s.sessions?.count { it.nowPlayingItem != null } ?: 0 else 0
                val u = if (t == AdminTab.SERVER) PluginUpdates.rows(s.plugins, s.packages).count { it.update != null || it.pending != null } else n
                SelectPill(t.label + if (u > 0) " · $u" else "", tab == t, { tab = t })
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.padding(horizontal = side).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) {
                AdminTab.NOW -> NowTab(s, vm)
                AdminTab.STATS -> StatsTab(s, onUser = { userDetail = it.toString() })
                AdminTab.ACTIVITY -> ActivityTab(s, vm)
                AdminTab.LIBRARY -> LibraryTab(s, vm, openItem)
                AdminTab.USERS -> UsersTab(s, vm, me = myId, myDevice = myDevice, onUser = { userDetail = it.toString() })
                AdminTab.SERVER -> ServerTab(s, vm)
            }
        }
    }
    s.notice?.let { n ->
        Text(n, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Abyss,
            modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp).background(HaiColors.Biolicht, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 10.dp))
    }
    }
}

// --- Nu bezig ----------------------------------------------------------------------------

@Composable
private fun NowTab(s: AdminState, vm: AdminViewModel) {
    val sessions = s.sessions
    when {
        sessions == null && s.sessionsError == null -> repeat(2) { Box(Modifier.fillMaxWidth().height(170.dp).shimmer(RoundedCornerShape(20.dp))) }
        sessions == null -> Message(tr("Sessies laden mislukt", "Couldn't load sessions"), s.sessionsError)
        else -> {
            val playing = sessions.filter { it.nowPlayingItem != null }
            val idle = sessions.filter { it.nowPlayingItem == null && it.userName != null }
            if (playing.isEmpty()) Message(tr("Niemand kijkt nu", "Nobody is watching"), tr("Ververst elke 5 seconden.", "Refreshes every 5 seconds."))
            else LoadStrip(playing)
            playing.forEach { SessionCard(it, vm) }
            if (idle.isNotEmpty()) {
                Label(tr("OOK ONLINE", "ALSO ONLINE"))
                Card {
                    val now = LocalDateTime.now()
                    idle.forEach { x ->
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(x.userId?.let { id -> LocalImages.current.user(id.toString(), x.userPrimaryImageTag) }, x.userName.orEmpty(), 32.dp)
                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                Text(x.userName.orEmpty(), style = MaterialTheme.typography.titleSmall)
                                Text(listOfNotNull(x.client, x.deviceName).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(Admin.ago(x.lastActivityDate, now), style = mono(11), color = HaiColors.Nevel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(x: SessionInfoDto, vm: AdminViewModel) {
    val images = LocalImages.current
    val item = x.nowPlayingItem ?: return
    val ps = x.playState
    val tc = x.transcodingInfo
    val transcoding = ps?.playMethod == PlayMethod.TRANSCODE
    val episode = item.type == BaseItemKind.EPISODE
    var messageOpen by remember { mutableStateOf(false) }
    val posterUrl = remember(item.id) {
        if (episode && item.seriesId != null && item.seriesPrimaryImageTag != null)
            images.item(item.seriesId!!, org.jellyfin.sdk.model.api.ImageType.PRIMARY, item.seriesPrimaryImageTag, maxHeight = 300)
        else images.poster(item, 300)
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(x.userId?.let { images.user(it.toString(), x.userPrimaryImageTag) }, x.userName.orEmpty(), 40.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(x.userName.orEmpty(), style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(x.client, x.deviceName, x.remoteEndPoint).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (x.supportsMediaControl) SmallIcon(if (ps?.isPaused == true) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (ps?.isPaused == true) tr("Verder", "Resume") else tr("Pauzeren", "Pause")) {
                vm.command(x.id.orEmpty(), if (ps?.isPaused == true) PlaystateCommand.UNPAUSE else PlaystateCommand.PAUSE)
            }
            SessionActions(x, vm.repo)
        }
        Spacer(Modifier.height(12.dp))
        Row {
            Box(Modifier.width(78.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(HaiColors.Diep2)) {
                NetImage(posterUrl, Modifier.fillMaxSize())
                Text(
                    Admin.methodLabel(ps?.playMethod, tc?.isVideoDirect), style = mono(9).copy(fontWeight = FontWeight.Bold),
                    color = if (transcoding) HaiColors.Abyss else HaiColors.Abyss,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(if (transcoding) HaiColors.Koraal else HaiColors.Biolicht).padding(vertical = 3.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
                )
            }
            Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (episode) item.seriesName.orEmpty() else item.name.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (episode) Text(listOfNotNull(item.name, item.parentIndexNumber?.let { sN -> item.indexNumber?.let { "S${sN}E$it" } }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val chips = listOfNotNull(
                    Admin.resolution(tc?.width, tc?.height) ?: item.mediaStreams?.firstOrNull { it.type == org.jellyfin.sdk.model.api.MediaStreamType.VIDEO }?.let { Admin.resolution(it.width, it.height) },
                    (tc?.videoCodec ?: item.mediaStreams?.firstOrNull { it.type == org.jellyfin.sdk.model.api.MediaStreamType.VIDEO }?.codec)?.uppercase(),
                    (tc?.audioCodec ?: item.mediaStreams?.firstOrNull { it.type == org.jellyfin.sdk.model.api.MediaStreamType.AUDIO }?.codec)?.uppercase()
                        ?.let { a -> (tc?.audioChannels)?.let { "$a ${if (it == 2) "2.0" else if (it == 6) "5.1" else if (it == 8) "7.1" else "${it}ch"}" } ?: a },
                    Admin.mbps(tc?.bitrate),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { chips.forEach { Chip(it) } }
                if (transcoding) Admin.transcodeReasons(tc?.transcodeReasons)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Koraal, maxLines = 2)
                }
            }
        }
        val pos = ps?.positionTicks ?: 0L
        val total = item.runTimeTicks ?: 0L
        if (total > 0) {
            Spacer(Modifier.height(10.dp))
            Waterline((pos.toFloat() / total).coerceIn(0f, 1f), Modifier.fillMaxWidth(), height = 10.dp, amplitude = 1.dp, wavelength = 40.dp)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text((if (ps?.isPaused == true) "⏸ " else "") + Admin.clock(pos), style = mono(11), color = HaiColors.Nevel, modifier = Modifier.weight(1f))
                Text(Admin.clock(total), style = mono(11), color = HaiColors.Nevel)
            }
        }
    }
    if (messageOpen) MessageDialog(x.userName.orEmpty(), onDismiss = { messageOpen = false }) { text, done -> vm.send(x.id.orEmpty(), text, done) }
}

@Composable
private fun MessageDialog(user: String, onDismiss: () -> Unit, send: (String, (Boolean) -> Unit) -> Unit) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = HaiColors.Diep2,
        title = { Text(tr("Bericht aan $user", "Message to $user")) },
        text = {
            Column {
                Text(tr("Verschijnt even in beeld op het apparaat.", "Shows briefly on their screen."), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                Spacer(Modifier.height(10.dp))
                HaiTextField(text, { text = it.take(200) }, Modifier.fillMaxWidth(), singleLine = false)
                if (failed) Text(tr("Versturen mislukt", "Couldn't send"), color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { busy = true; failed = false; send(text.trim()) { ok -> busy = false; if (ok) onDismiss() else failed = true } },
                enabled = text.isNotBlank() && !busy) { Text(tr("Versturen", "Send")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuleren", "Cancel")) } },
    )
}

// --- Statistieken ------------------------------------------------------------------------

@Composable
private fun StatsTab(s: AdminState, onUser: (UUID) -> Unit) {
    var period by rememberSaveable { mutableStateOf(AdminPeriod.D30) }
    val played = s.played
    if (played == null) {
        if (s.statsError != null) Message(tr("Statistieken laden mislukt", "Couldn't load statistics"), s.statsError)
        else {
            Text(tr("Kijkgeschiedenis van alle gebruikers ophalen…", "Fetching everyone's watch history…"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
            repeat(3) { Box(Modifier.fillMaxWidth().height(90.dp).shimmer(RoundedCornerShape(18.dp))) }
        }
        return
    }
    val today = LocalDate.now()
    val perUser = s.users.associate { u -> u.id to Admin.inPeriod(played[u.id].orEmpty().map { it.first }, period, today) }
    val g = Admin.global(perUser.values.toList(), s.users.size, period, today)
    val stats = Admin.ranked(s.users.map { u ->
        Admin.userStat(u.id, u.name.orEmpty(), u.primaryImageTag, u.policy?.isAdministrator == true, u.lastActivityDate, perUser[u.id].orEmpty())
    })

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AdminPeriod.entries.forEach { p -> SelectPill(p.label, period == p, { period = p }) }
    }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(Admin.hoursText(g.hours), style = MaterialTheme.typography.displayMedium, color = HaiColors.Biolicht)
        Text(tr(" uur gekeken", " hours watched"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tile(g.items.toString(), tr("titels gekeken", "titles watched"), Modifier.weight(1f))
        Tile(g.movies.toString(), word(g.movies, "film", "films", "movie", "movies"), Modifier.weight(1f))
        Tile(g.episodes.toString(), word(g.episodes, "aflevering", "afleveringen", "episode", "episodes"), Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tile("${g.activeUsers}/${g.users}", tr("gebruikers actief", "users active"), Modifier.weight(1f))
        Tile(Admin.hoursText(if (g.activeUsers > 0) g.hours / g.activeUsers else 0.0) + tr(" u", " h"), tr("per actieve gebruiker", "per active user"), Modifier.weight(1f))
        val total = g.movies + g.episodes
        Tile(if (total > 0) "${g.episodes * 100 / total}%" else "–", tr("series (rest films)", "shows (rest movies)"), Modifier.weight(1f))
    }
    TrendChart(g)
    Label(tr("GEBRUIKERS", "USERS"))
    Card {
        val max = stats.maxOfOrNull { it.hours }?.takeIf { it > 0 } ?: 1.0
        val now = LocalDateTime.now()
        stats.forEachIndexed { i, u ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onUser(u.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = mono(12), color = if (i < 3) HaiColors.Biolicht else HaiColors.Nevel, modifier = Modifier.width(26.dp))
                Avatar(LocalImages.current.user(u.id.toString(), u.imageTag), u.name, 36.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(u.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (u.isAdmin) AdminBadge()
                    }
                    Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(HaiColors.Outline)) {
                        Box(Modifier.fillMaxWidth((u.hours / max).toFloat()).fillMaxHeight().background(HaiColors.Biolicht))
                    }
                    Text(tr("${u.items} titels · actief ${Admin.ago(u.lastActivity, now)}", "${u.items} titles · active ${Admin.ago(u.lastActivity, now)}"),
                        style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, modifier = Modifier.padding(top = 3.dp))
                }
                Text(Admin.hoursText(u.hours) + tr(" u", " h"), style = MaterialTheme.typography.titleSmall, color = HaiColors.Schuim, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
    Text(
        tr("Kijktijd = speelduur van wat iemand helemaal zag, op de laatste keer dat hij het speelde (Jellyfin bewaart geen volledige kijkgeschiedenis).",
            "Watch time = runtime of what someone finished, on the last time they played it (Jellyfin keeps no full play history)."),
        style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel,
    )
}

@Composable
private fun TrendChart(g: GlobalStat) {
    val max = g.trend.maxOfOrNull { it.count }?.takeIf { it > 0 } ?: 1
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (g.trendPerMonth) tr("Gekeken per maand", "Watched per month") else tr("Gekeken per dag", "Watched per day"),
                style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text("max $max", style = mono(10), color = HaiColors.Nevel)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(if (g.trend.size > 40) 1.dp else 2.dp)) {
            g.trend.forEach { d ->
                Canvas(Modifier.weight(1f).fillMaxHeight()) {
                    val h = if (d.count <= 0) 2.dp.toPx() else maxOf(3.dp.toPx(), d.count.toFloat() / max * size.height)
                    drawRoundRect(if (d.count <= 0) HaiColors.Outline else HaiColors.Biolicht, Offset(0f, size.height - h), Size(size.width, h),
                        CornerRadius(minOf(size.width / 2f, 3.dp.toPx())))
                }
            }
        }
        val fmt = java.time.format.DateTimeFormatter.ofPattern(if (g.trendPerMonth) "MMM yy" else "d MMM", nl.haidonovan.haimedia.i18n.I18n.locale)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(g.trend.firstOrNull()?.date?.format(fmt).orEmpty(), style = mono(10), color = HaiColors.Nevel, modifier = Modifier.weight(1f))
            Text(g.trend.lastOrNull()?.date?.format(fmt).orEmpty(), style = mono(10), color = HaiColors.Nevel)
        }
    }
}

@Composable
private fun UserDetail(u: UserDto, played: List<Pair<LogEntry, BaseItemDto>>, side: Dp, onBack: () -> Unit, openItem: (UUID) -> Unit) {
    val images = LocalImages.current
    val entries = played.map { it.first }
    val st = Admin.userStat(u.id, u.name.orEmpty(), u.primaryImageTag, u.policy?.isAdministrator == true, u.lastActivityDate, entries)
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
        PageTitle(u.name.orEmpty(), trailing = {
            IconButton(onClick = onBack, modifier = Modifier.background(HaiColors.Diep2, CircleShape)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Terug", "Back"), tint = HaiColors.Schuim)
            }
        })
        Column(Modifier.padding(horizontal = side).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(images.user(u.id.toString(), u.primaryImageTag), u.name.orEmpty(), 60.dp)
                    Column(Modifier.padding(start = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(u.name.orEmpty(), style = MaterialTheme.typography.headlineSmall)
                            if (st.isAdmin) AdminBadge()
                        }
                        Text(tr("Laatst actief: ", "Last active: ") + Admin.ago(u.lastActivityDate, LocalDateTime.now()),
                            style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Admin.hoursText(st.hours) + tr(" u", " h"), tr("kijktijd", "watch time"), Modifier.weight(1f))
                Tile(st.movies.toString(), word(st.movies, "film", "films", "movie", "movies"), Modifier.weight(1f))
                Tile(st.episodes.toString(), word(st.episodes, "aflevering", "afleveringen", "episode", "episodes"), Modifier.weight(1f))
            }
            Label(tr("KIJKGESCHIEDENIS", "WATCH HISTORY"))
            if (played.isEmpty()) Message(tr("Nog niets gekeken", "Nothing watched yet"), null)
            var lastDay: LocalDate? = null
            played.take(150).forEach { (e, item) ->
                val day = e.lastPlayed.toLocalDate()
                if (day != lastDay) {
                    lastDay = day
                    Text(day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", nl.haidonovan.haimedia.i18n.I18n.locale)).replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelLarge, color = HaiColors.Biolicht, modifier = Modifier.padding(top = 6.dp))
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HaiColors.Diep).clickable { openItem(item.seriesId ?: item.id) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val url = remember(item.id) {
                        if (item.seriesId != null && item.seriesPrimaryImageTag != null) images.item(item.seriesId!!, org.jellyfin.sdk.model.api.ImageType.PRIMARY, item.seriesPrimaryImageTag, maxHeight = 160)
                        else images.poster(item, 160)
                    }
                    Box(Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(HaiColors.Diep2)) { NetImage(url, Modifier.fillMaxSize()) }
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(if (e.isEpisode) e.seriesName.orEmpty() else e.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (e.isEpisode) Text(listOfNotNull(e.season?.let { sN -> e.episode?.let { "S${sN}E$it" } }, e.title).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(e.lastPlayed.toLocalTime().withSecond(0).withNano(0).toString(),
                        style = mono(11), color = HaiColors.Nevel)
                }
            }
        }
    }
}

// --- Bouwstenen --------------------------------------------------------------------------

@Composable
internal fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(HaiColors.Diep, RoundedCornerShape(20.dp)).padding(16.dp)) { content() }
}

@Composable
internal fun Tile(value: String, label: String, modifier: Modifier) {
    Column(modifier.background(HaiColors.Diep, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = HaiColors.Schuim, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Label(text: String) {
    Text(text, style = mono(11).copy(letterSpacing = 2.sp), color = HaiColors.Biolicht, modifier = Modifier.padding(top = 8.dp))
}

@Composable
internal fun Chip(text: String) {
    Text(text, style = mono(11), color = HaiColors.Schuim,
        modifier = Modifier.padding(start = 0.dp).background(HaiColors.Diep2, RoundedCornerShape(99.dp)).padding(horizontal = 9.dp, vertical = 4.dp), maxLines = 1)
}

@Composable
internal fun AdminBadge() {
    Row(Modifier.padding(start = 6.dp).background(HaiColors.Biolicht.copy(alpha = .15f), RoundedCornerShape(99.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Verified, null, Modifier.size(12.dp), tint = HaiColors.Biolicht)
        Text(tr(" admin", " admin"), style = mono(10), color = HaiColors.Biolicht)
    }
}

@Composable
internal fun Notice(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = HaiColors.Koraal, modifier = Modifier.padding(top = 8.dp)
        .background(HaiColors.Koraal.copy(alpha = .12f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp))
}

@Composable
internal fun SmallIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) { Icon(icon, desc, tint = HaiColors.Schuim, modifier = Modifier.size(22.dp)) }
}

@Composable
internal fun Message(title: String, sub: String?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel) }
    }
}

/** Only the word (the tile shows the number itself). */
internal fun word(n: Int, nlOne: String, nlMany: String, enOne: String, enMany: String) = if (n == 1) tr(nlOne, enOne) else tr(nlMany, enMany)

internal fun mono(size: Int) = TextStyle(fontFamily = HaiFonts.Mono, fontSize = size.sp)

/** Live belasting: streams, hoeveel omgezet (en met welke hardware), totale bandbreedte. */
@Composable
private fun LoadStrip(playing: List<SessionInfoDto>) {
    val trans = playing.filter { it.playState?.playMethod == PlayMethod.TRANSCODE }
    val hw = trans.mapNotNull { it.transcodingInfo?.hardwareAccelerationType?.serialName?.takeIf { h -> h.isNotBlank() && h != "none" } }.distinct()
    val bps = playing.sumOf { (it.transcodingInfo?.bitrate ?: it.nowPlayingItem?.mediaSources?.firstOrNull()?.bitrate ?: 0).toLong() }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tile(playing.size.toString(), word(playing.size, "stream", "streams", "stream", "streams"), Modifier.weight(1f))
        Tile(trans.size.toString(), if (hw.isEmpty()) tr("omgezet", "transcoding") else tr("omgezet · ", "transcoding · ") + hw.joinToString { it.uppercase() }, Modifier.weight(1f))
        Tile(if (bps > 0) Admin.mbps(bps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) ?: "–" else "–", tr("totaal", "total"), Modifier.weight(1f))
    }
}
