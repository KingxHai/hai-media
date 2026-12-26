package nl.haidonovan.haimedia.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import nl.haidonovan.haimedia.i18n.tr
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.pluginApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.api.client.extensions.deviceApi
import org.jellyfin.sdk.api.client.extensions.itemLookupApi
import org.jellyfin.sdk.api.client.extensions.remoteImageApi
import org.jellyfin.sdk.api.client.extensions.libraryStructureApi
import org.jellyfin.sdk.api.client.extensions.scheduledTaskApi
import org.jellyfin.sdk.model.api.ActivityLogEntry
import org.jellyfin.sdk.model.api.DeviceInfoDto
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.PackageInfo
import org.jellyfin.sdk.model.api.SystemStorageDto
import org.jellyfin.sdk.model.api.TaskInfo
import org.jellyfin.sdk.model.api.UserPolicy
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemCounts
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MessageCommand
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PluginInfo
import org.jellyfin.sdk.model.api.SessionInfoDto
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.SystemInfo
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.util.UUID

/**
 * Beheer (alleen voor beheerders, Policy.IsAdministrator): sessies, gebruikers, server en plugins.
 * De server weigert deze aanroepen voor gewone gebruikers; het Beheer-scherm verschijnt alleen voor admins.
 */
class AdminRepository(private val jf: JellyfinRepository) {
    private suspend fun api(): ApiClient = jf.api() ?: error(tr("Niet ingelogd", "Not signed in"))

    /** Apparaten die de afgelopen 16 minuten actief waren (ook zonder afspelen). */
    suspend fun sessions(): List<SessionInfoDto> = withContext(Dispatchers.IO) {
        api().sessionApi.getSessions(activeWithinSeconds = 960).content
    }

    suspend fun sendMessage(sessionId: String, text: String, header: String = "Hai Media") = withContext(Dispatchers.IO) {
        api().sessionApi.sendMessageCommand(sessionId, MessageCommand(header = header.ifBlank { "Hai Media" }, text = text, timeoutMs = 10_000))
    }

    private var meId: java.util.UUID? = null
    /** The signed-in admin (who controls a remote session). */
    private suspend fun me(): java.util.UUID = meId ?: api().userApi.getCurrentUser().content.id.also { meId = it }

    /** One session, fresh (for the remote control while it is open); null = it ended. */
    suspend fun session(id: String): SessionInfoDto? = sessions().firstOrNull { it.id == id }

    /** Remote control: jump to [ticks] in what the session is playing. */
    suspend fun seek(sessionId: String, ticks: Long) = withContext(Dispatchers.IO) {
        api().sessionApi.sendPlaystateCommand(sessionId, PlaystateCommand.SEEK, ticks)
    }

    /** Remote control: the player's volume (0-100). */
    suspend fun setVolume(sessionId: String, volume: Int) = withContext(Dispatchers.IO) {
        api().sessionApi.sendFullGeneralCommand(sessionId, org.jellyfin.sdk.model.api.GeneralCommand(
            org.jellyfin.sdk.model.api.GeneralCommandType.SET_VOLUME, me(), mapOf("Volume" to volume.coerceIn(0, 100).toString())))
    }

    suspend fun playstate(sessionId: String, command: PlaystateCommand) = withContext(Dispatchers.IO) {
        api().sessionApi.sendPlaystateCommand(sessionId, command)
    }

    suspend fun users(): List<UserDto> = withContext(Dispatchers.IO) { api().userApi.getUsers().content }
    suspend fun counts(): ItemCounts = withContext(Dispatchers.IO) { api().libraryApi.getItemCounts().content }
    suspend fun system(): SystemInfo = withContext(Dispatchers.IO) { api().systemApi.getSystemInfo().content }
    suspend fun plugins(): List<PluginInfo> = withContext(Dispatchers.IO) { api().pluginApi.getPlugins().content }

    /** Alles wat [user] helemaal zag (films + afleveringen), laatst gespeeld eerst; max [cap]. */
    suspend fun played(user: UUID, cap: Int = 5000): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val out = ArrayList<BaseItemDto>()
        var total = Int.MAX_VALUE
        while (out.size < total && out.size < cap) {
            val page = api().libraryApi.getItems(
                GetItemsRequest(
                    userId = user, recursive = true,
                    includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
                    filters = listOf(ItemFilter.IS_PLAYED),
                    sortBy = listOf(ItemSortBy.DATE_PLAYED), sortOrder = listOf(SortOrder.DESCENDING),
                    startIndex = out.size, limit = minOf(1000, cap - out.size),
                    enableUserData = true, enableTotalRecordCount = true,
                    imageTypeLimit = 1, enableImageTypes = listOf(ImageType.PRIMARY),
                )
            ).content
            total = page.totalRecordCount
            if (page.items.isEmpty()) break
            out += page.items
        }
        out
    }

    /** Per gebruiker wat hij zag; 4 tegelijk, zodat een grote server niet in één keer bestookt wordt. */
    suspend fun playedByUser(users: List<UserDto>): Map<UUID, List<BaseItemDto>> = coroutineScope {
        val gate = Semaphore(4)
        users.map { u -> async { u.id to gate.withPermit { runCatching { played(u.id) }.getOrDefault(emptyList()) } } }
            .awaitAll().toMap()
    }

    // --- Activiteit, opslag, onderhoud, apparaten, bibliotheek --------------------------

    /** Activiteitenlog van de server, nieuwste eerst. */
    suspend fun activity(limit: Int = 150): List<ActivityLogEntry> = withContext(Dispatchers.IO) {
        api().systemApi.getLogEntries(startIndex = 0, limit = limit).content.items
    }

    suspend fun storage(): SystemStorageDto = withContext(Dispatchers.IO) { api().systemApi.getSystemStorage().content }
    suspend fun tasks(): List<TaskInfo> = withContext(Dispatchers.IO) { api().scheduledTaskApi.getTasks(isHidden = false).content }
    suspend fun startTask(id: String) = withContext(Dispatchers.IO) { api().scheduledTaskApi.startTask(id) }
    suspend fun stopTask(id: String) = withContext(Dispatchers.IO) { api().scheduledTaskApi.stopTask(id) }
    suspend fun logs(): List<org.jellyfin.sdk.model.api.LogFile> = withContext(Dispatchers.IO) { api().systemApi.getServerLogs().content }
    /** Platte tekst; de SDK zelf verwacht hier ten onrechte JSON. */
    suspend fun log(name: String): String = withContext(Dispatchers.IO) {
        api().request(org.jellyfin.sdk.api.client.HttpMethod.GET, "/System/Logs/Log", emptyMap(), mapOf("name" to name), null).body.decodeToString()
    }
    suspend fun backups(): List<org.jellyfin.sdk.model.api.BackupManifestDto> = withContext(Dispatchers.IO) { org.jellyfin.sdk.api.operations.BackupApi(api()).listBackups().content }
    /** Alleen de database: gebruikers, kijkstatus, instellingen; Jellyfin doet de config er altijd bij. */
    suspend fun createBackup() = withContext(Dispatchers.IO) {
        org.jellyfin.sdk.api.operations.BackupApi(api()).createBackup(org.jellyfin.sdk.model.api.BackupOptionsDto(metadata = false, trickplay = false, subtitles = false, database = true))
    }
    suspend fun setPlugin(id: UUID, version: String, on: Boolean) = withContext(Dispatchers.IO) {
        if (on) api().pluginApi.enablePlugin(id, version) else api().pluginApi.disablePlugin(id, version)
    }
    suspend fun uninstallPlugin(id: UUID, version: String) = withContext(Dispatchers.IO) { api().pluginApi.uninstallPluginByVersion(id, version) }
    /** Eén bibliotheek: nieuwe en verwijderde bestanden zoeken, zoals "Bibliotheek scannen" in het dashboard. */
    suspend fun scanLibrary(id: UUID) = withContext(Dispatchers.IO) {
        val mode = org.jellyfin.sdk.model.api.MetadataRefreshMode.DEFAULT
        api().libraryApi.refreshItem(id, metadataRefreshMode = mode, imageRefreshMode = mode, replaceAllMetadata = false, replaceAllImages = false)
    }
    suspend fun scanLibraries() = withContext(Dispatchers.IO) { api().libraryApi.refreshLibrary() }
    suspend fun restartServer() = withContext(Dispatchers.IO) { api().systemApi.restartApplication() }
    suspend fun packages(): List<PackageInfo> = withContext(Dispatchers.IO) { api().pluginApi.getPackages().content }
    suspend fun installPackage(name: String, id: UUID, version: String, repo: String?) = withContext(Dispatchers.IO) {
        api().pluginApi.installPackage(name = name, assemblyGuid = id, version = version, repositoryUrl = repo)
    }

    suspend fun devices(): List<DeviceInfoDto> = withContext(Dispatchers.IO) { api().deviceApi.getDevices().content.items }
    suspend fun deleteDevice(id: String) = withContext(Dispatchers.IO) { api().deviceApi.deleteDevice(listOf(id)) }
    suspend fun updatePolicy(user: UUID, policy: UserPolicy) = withContext(Dispatchers.IO) { api().userApi.updateUserPolicy(user, policy) }

    /** Nieuwste films en series (voor "nieuw, nog door niemand gezien"). */
    suspend fun newest(limit: Int = 80): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api().libraryApi.getItems(
            GetItemsRequest(
                recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                sortBy = listOf(ItemSortBy.DATE_CREATED), sortOrder = listOf(SortOrder.DESCENDING), limit = limit,
                fields = listOf(ItemFields.DATE_CREATED), imageTypeLimit = 1, enableImageTypes = listOf(ImageType.PRIMARY),
            )
        ).content.items
    }

    // --- Opruimen: wat niemand (meer) kijkt ------------------------------------------------

    /** Alle films en series (naam, jaar, toegevoegd), in pagina's. */
    suspend fun titles(cap: Int = 20_000): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val out = ArrayList<BaseItemDto>(); var total = Int.MAX_VALUE
        while (out.size < total && out.size < cap) {
            val page = api().libraryApi.getItems(
                GetItemsRequest(
                    recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                    sortBy = listOf(ItemSortBy.DATE_CREATED), sortOrder = listOf(SortOrder.ASCENDING),
                    startIndex = out.size, limit = 1000, enableTotalRecordCount = true,
                    fields = listOf(ItemFields.DATE_CREATED, ItemFields.PROVIDER_IDS), imageTypeLimit = 1, enableImageTypes = listOf(ImageType.PRIMARY),
                )
            ).content
            total = page.totalRecordCount
            if (page.items.isEmpty()) break
            out += page.items
        }
        out
    }

    /**
     * Films en afleveringen die [user] ooit startte (helemaal of deels gezien), laatst gespeeld eerst. Gesorteerd op
     * speeldatum komen titels zonder datum achteraan: daar stoppen we.
     */
    suspend fun lastPlayed(user: UUID, cap: Int = 20_000): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val out = ArrayList<BaseItemDto>()
        while (out.size < cap) {
            val page = api().libraryApi.getItems(
                GetItemsRequest(
                    userId = user, recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
                    sortBy = listOf(ItemSortBy.DATE_PLAYED), sortOrder = listOf(SortOrder.DESCENDING),
                    startIndex = out.size, limit = 500, enableUserData = true, enableImages = false,
                )
            ).content.items
            if (page.isEmpty()) break
            val dated = page.filter { it.userData?.lastPlayedDate != null }
            out += dated
            if (dated.size < page.size) break
        }
        out
    }

    suspend fun lastPlayedByUser(users: List<UserDto>): Map<UserDto, List<BaseItemDto>> = coroutineScope {
        val gate = Semaphore(4)
        users.map { u -> async { u to gate.withPermit { runCatching { lastPlayed(u.id) }.getOrDefault(emptyList()) } } }.awaitAll().toMap()
    }

    /**
     * Kijkgeschiedenis uit de plugin Playback Reporting (alleen als die geïnstalleerd is): per film/aflevering de
     * laatste echte afspeelsessie, wie, en hoe vaak. Sessies korter dan [minSeconds] tellen niet (per ongeluk gestart).
     * null = plugin niet aanwezig of antwoord onleesbaar (dan alleen Jellyfins eigen laatste-speeldatum).
     */
    suspend fun playbackHistory(minSeconds: Int = 60): List<Triple<UUID, String, Pair<java.time.LocalDateTime, Int>>>? = withContext(Dispatchers.IO) {
        runCatching {
            val sql = "SELECT ItemId, UserId, MAX(DateCreated) AS LastPlayed, COUNT(1) AS Plays FROM PlaybackActivity " +
                "WHERE PlayDuration >= $minSeconds GROUP BY ItemId"
            val body = kotlinx.serialization.json.buildJsonObject {
                put("CustomQueryString", kotlinx.serialization.json.JsonPrimitive(sql))
                put("ReplaceUserId", kotlinx.serialization.json.JsonPrimitive(true))
            }
            val raw = api().request(org.jellyfin.sdk.api.client.HttpMethod.POST, "/user_usage_stats/submit_custom_query", emptyMap(), emptyMap(), body)
            if (raw.status !in 200..299) return@runCatching null
            val json = kotlinx.serialization.json.Json.parseToJsonElement(raw.body.decodeToString()).let { it as kotlinx.serialization.json.JsonObject }
            fun strings(e: kotlinx.serialization.json.JsonElement?) = (e as? kotlinx.serialization.json.JsonArray)?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            val cols = strings(json["colums"] ?: json["columns"])?.filterNotNull() ?: return@runCatching null
            val rows = (json["results"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { strings(it) } ?: return@runCatching null
            nl.haidonovan.haimedia.ui.admin.AdminCleanup.parseHistory(cols, rows)
        }.getOrNull()
    }

    /** Alle afleveringen, alleen id/serie/seizoen (om geschiedenis en kijkdata per seizoen te koppelen). */
    suspend fun episodes(cap: Int = 60_000): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val out = ArrayList<BaseItemDto>(); var total = Int.MAX_VALUE
        while (out.size < total && out.size < cap) {
            val page = api().libraryApi.getItems(
                GetItemsRequest(recursive = true, includeItemTypes = listOf(BaseItemKind.EPISODE), startIndex = out.size, limit = 2000,
                    enableTotalRecordCount = true, enableImages = false, enableUserData = false)
            ).content
            total = page.totalRecordCount
            if (page.items.isEmpty()) break
            out += page.items
        }
        out
    }

    /** Bestandsgrootte van alle afleveringen onder een serie of seizoen (bytes; null = onbekend). */
    suspend fun parentSize(id: UUID): Long? = withContext(Dispatchers.IO) {
        api().libraryApi.getItems(
            GetItemsRequest(parentId = id, recursive = true, includeItemTypes = listOf(BaseItemKind.EPISODE),
                fields = listOf(ItemFields.MEDIA_SOURCES), enableImages = false, limit = 5000)
        ).content.items.sumOf { fileSize(it) }.takeIf { it > 0 }
    }

    /** Is Sonarr gekoppeld in de Hai Media-plugin op de server? (false als de plugin of het eindpunt ontbreekt) */
    suspend fun sonarrLinked(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val raw = api().request(org.jellyfin.sdk.api.client.HttpMethod.GET, "/HaiMedia/Arr/Status", emptyMap(), emptyMap(), null)
            raw.status in 200..299 && (kotlinx.serialization.json.Json.parseToJsonElement(raw.body.decodeToString()) as? kotlinx.serialization.json.JsonObject)
                ?.get("sonarr")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content == "true" } == true
        }.getOrDefault(false)
    }

    /**
     * Laat Sonarr een seizoen niet meer volgen (via de Hai Media-plugin, die de Sonarr-sleutel heeft). Gooit niet:
     * (gelukt, melding).
     */
    suspend fun unmonitorSeason(tvdbId: Int, season: Int): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("tvdbId", kotlinx.serialization.json.JsonPrimitive(tvdbId)); put("season", kotlinx.serialization.json.JsonPrimitive(season))
            }
            val raw = api().request(org.jellyfin.sdk.api.client.HttpMethod.POST, "/HaiMedia/Arr/Sonarr/UnmonitorSeason", emptyMap(), emptyMap(), body)
            val o = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(raw.body.decodeToString()) as? kotlinx.serialization.json.JsonObject }.getOrNull()
            val msg = (o?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "HTTP ${raw.status}"
            (raw.status in 200..299) to msg
        }.getOrElse { false to (it.message ?: it.javaClass.simpleName) }
    }

    /** "Klaar mee"-markeringen van kijkers (Hai Media-plugin). */
    val done = DoneRepository(jf)

    /** Films/series op id, met provider-ids (voor posters en verwijderen via Jellyseerr). */
    suspend fun itemsByIds(ids: List<UUID>): List<BaseItemDto> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) emptyList()
        else api().libraryApi.getItems(GetItemsRequest(ids = ids, fields = listOf(ItemFields.PROVIDER_IDS, ItemFields.DATE_CREATED),
            imageTypeLimit = 1, enableImageTypes = listOf(ImageType.PRIMARY))).content.items
    }

    /** Bestandsgrootte van een film, of van alle afleveringen van een serie (bytes; null = onbekend). */
    suspend fun titleSize(item: BaseItemDto): Long? = withContext(Dispatchers.IO) {
        val parts = if (item.type == BaseItemKind.SERIES) api().libraryApi.getItems(
            GetItemsRequest(parentId = item.id, recursive = true, includeItemTypes = listOf(BaseItemKind.EPISODE),
                fields = listOf(ItemFields.MEDIA_SOURCES), enableImages = false, limit = 5000)
        ).content.items
        else api().libraryApi.getItems(GetItemsRequest(ids = listOf(item.id), fields = listOf(ItemFields.MEDIA_SOURCES), enableImages = false)).content.items
        parts.sumOf { fileSize(it) }.takeIf { it > 0 }
    }

    /** Alle versies van een titel samen (4K naast 1080p); elk bestand telt één keer. */
    private fun fileSize(item: BaseItemDto): Long =
        item.mediaSources.orEmpty().distinctBy { it.path ?: it.id }.sumOf { it.size ?: 0L }

    /** Grootte vlak vóór het verwijderen (daarna weet Jellyfin het niet meer); 0 = onbekend, en dat houdt het verwijderen nooit tegen. */
    suspend fun sizeBeforeDelete(item: BaseItemDto): Long =
        kotlinx.coroutines.withTimeoutOrNull(10_000) { runCatching { if (item.type == BaseItemKind.SEASON) parentSize(item.id) else titleSize(item) }.getOrNull() } ?: 0L

    /**
     * Alle films en afleveringen met hun streams, in pagina's (voor de kwaliteitsanalyse); [progress] krijgt
     * (gedaan, totaal). Stopt bij [cap].
     */
    suspend fun mediaStreams(cap: Int = 40_000, progress: (Int, Int) -> Unit): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val out = ArrayList<BaseItemDto>(); var total = Int.MAX_VALUE
        while (out.size < total && out.size < cap) {
            val page = api().libraryApi.getItems(
                GetItemsRequest(
                    recursive = true, includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
                    startIndex = out.size, limit = 400, fields = listOf(ItemFields.MEDIA_STREAMS),
                    enableImages = false, enableUserData = false, enableTotalRecordCount = true,
                )
            ).content
            total = page.totalRecordCount
            if (page.items.isEmpty()) break
            out += page.items
            progress(out.size, minOf(total, cap))
        }
        out
    }

    // --- Titels beheren ----------------------------------------------------------------

    /** Metadata opnieuw ophalen; [replaceAll] = alles vervangen (anders alleen wat ontbreekt). */
    suspend fun refreshItem(id: UUID, replaceAll: Boolean) = withContext(Dispatchers.IO) {
        val mode = org.jellyfin.sdk.model.api.MetadataRefreshMode.FULL_REFRESH
        api().libraryApi.refreshItem(id, metadataRefreshMode = mode, imageRefreshMode = mode, replaceAllMetadata = replaceAll, replaceAllImages = replaceAll)
    }

    /** Kandidaten bij "opnieuw identificeren" (film of serie). */
    suspend fun identifySearch(item: BaseItemDto, name: String, year: Int?): List<org.jellyfin.sdk.model.api.RemoteSearchResult> = withContext(Dispatchers.IO) {
        if (item.type == BaseItemKind.SERIES) api().itemLookupApi.getSeriesRemoteSearchResults(
            org.jellyfin.sdk.model.api.SeriesInfoRemoteSearchQuery(searchInfo = org.jellyfin.sdk.model.api.SeriesInfo(name = name, originalTitle = null, path = null, metadataLanguage = null, metadataCountryCode = null, providerIds = null, year = year, indexNumber = null, parentIndexNumber = null, premiereDate = null, isAutomated = false), itemId = item.id, searchProviderName = null, includeDisabledProviders = false)
        ).content
        else api().itemLookupApi.getMovieRemoteSearchResults(
            org.jellyfin.sdk.model.api.MovieInfoRemoteSearchQuery(searchInfo = org.jellyfin.sdk.model.api.MovieInfo(name = name, originalTitle = null, path = null, metadataLanguage = null, metadataCountryCode = null, providerIds = null, year = year, indexNumber = null, parentIndexNumber = null, premiereDate = null, isAutomated = false), itemId = item.id, searchProviderName = null, includeDisabledProviders = false)
        ).content
    }

    suspend fun applyIdentify(id: UUID, result: org.jellyfin.sdk.model.api.RemoteSearchResult) = withContext(Dispatchers.IO) {
        api().itemLookupApi.applySearchCriteria(id, replaceAllImages = true, data = result)
    }

    suspend fun remoteImages(id: UUID, type: ImageType): List<org.jellyfin.sdk.model.api.RemoteImageInfo> = withContext(Dispatchers.IO) {
        api().remoteImageApi.getRemoteImages(id, type = type, limit = 60, includeAllLanguages = true).content.images.orEmpty()
    }

    suspend fun setRemoteImage(id: UUID, type: ImageType, url: String) = withContext(Dispatchers.IO) {
        api().remoteImageApi.downloadRemoteImage(id, type = type, imageUrl = url)
    }

    suspend fun deleteItem(id: UUID) = withContext(Dispatchers.IO) { api().libraryApi.deleteItem(id) }

    // --- Gebruikers beheren ------------------------------------------------------------

    suspend fun libraries(): List<org.jellyfin.sdk.model.api.VirtualFolderInfo> = withContext(Dispatchers.IO) {
        api().libraryStructureApi.getVirtualFolders().content
    }

    suspend fun createUser(name: String, password: String): UserDto = withContext(Dispatchers.IO) {
        api().userApi.createUserByName(org.jellyfin.sdk.model.api.CreateUserByName(name = name, password = password)).content
    }

    suspend fun setPassword(user: UUID, password: String) = withContext(Dispatchers.IO) {
        api().userApi.updateUserPassword(user, org.jellyfin.sdk.model.api.UpdateUserPassword(newPw = password, resetPassword = false))
    }

    suspend fun user(id: UUID): UserDto = withContext(Dispatchers.IO) { api().userApi.getUserById(id).content }
}
