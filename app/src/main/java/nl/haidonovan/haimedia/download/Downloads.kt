package nl.haidonovan.haimedia.download

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import nl.haidonovan.haimedia.BuildConfig
import nl.haidonovan.haimedia.data.JellyfinRepository
import nl.haidonovan.haimedia.data.SessionStore
import nl.haidonovan.haimedia.i18n.I18n
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.player.PlaybackPrefs
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.ui.ImageUrls
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Iets wat de gebruiker moet weten (geen rechten, geen ruimte …); [message] is al vertaald. */
class DownloadProblem(message: String) : Exception(message)

/**
 * Downloads voor offline kijken. Het bestand zelf gaat via Android's `DownloadManager` (hervatten, melding,
 * overleeft het afsluiten van de app) naar `getExternalFilesDir("downloads")/<itemId>/` (app-eigen: geen
 * opslagrechten, weg bij verwijderen van de app). Metadata, ondertitels, beeld en segmenten haalt de app zelf.
 */
object Downloads {
    private const val TAG = "HaiMedia"
    private lateinit var appContext: Context
    private lateinit var jellyfin: JellyfinRepository
    private lateinit var session: SessionStore
    lateinit var store: DownloadStore
        private set
    lateinit var sync: OfflineSync
        private set
    lateinit var prefs: DownloadPrefs
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val parsed = ConcurrentHashMap<String, BaseItemDto>()
    /** Uitkomst van de rechtencheck per server+gebruiker (eenmaal per app-start). */
    private val allowed = ConcurrentHashMap<String, Boolean>()

    fun init(context: Context, jellyfin: JellyfinRepository, session: SessionStore) {
        appContext = context.applicationContext
        this.jellyfin = jellyfin
        this.session = session
        store = DownloadStore(appContext)
        sync = OfflineSync(appContext, jellyfin, session)
        prefs = DownloadPrefs(appContext)
        Connectivity.init(appContext, session) { scope.launch { runCatching { sync.sync() } } }
        // Na een herstart: lopende downloads bijwerken en blijven volgen
        if (store.all().any { it.isActive }) startPolling()
    }

    val entries: StateFlow<List<DownloadEntry>> get() = store.entries

    /** Sleutel van een item in de store: id zonder streepjes, kleine letters. */
    fun key(id: String): String = id.replace("-", "").lowercase()
    fun key(id: UUID): String = key(id.toString())

    fun root(): File = appContext.getExternalFilesDir("downloads") ?: File(appContext.filesDir, "downloads")
    fun itemDir(itemId: String) = File(root(), itemId)

    /** Vrije ruimte op de opslag waar downloads komen. */
    fun freeBytes(): Long = runCatching { StatFs(root().apply { mkdirs() }.path).availableBytes }.getOrDefault(0L)

    /** Totale ruimte die downloads innemen (afgerond of bezig). */
    fun usedBytes(list: List<DownloadEntry> = store.all()): Long = list.sumOf { e ->
        if (e.status == DownloadStatus.DONE) e.totalBytes else e.doneBytes
    }

    /** Het item zoals het bewaard is (gecachet). */
    fun item(e: DownloadEntry): BaseItemDto? = parsed[e.itemId] ?: runCatching { json.decodeFromString(BaseItemDto.serializer(), e.itemJson) }
        .onFailure { Log.w(TAG, "Bewaard item lezen mislukt", it) }.getOrNull()?.also { parsed[e.itemId] = it }

    /** Afgeronde download met een bestaand bestand, of null. */
    fun completed(itemId: String): DownloadEntry? =
        store.get(key(itemId))?.takeIf { it.status == DownloadStatus.DONE && videoFile(it).isFile }

    /** Download (in welke staat dan ook) van dit item, of null. */
    fun entry(itemId: String): DownloadEntry? = store.get(key(itemId))

    fun videoFile(e: DownloadEntry) = File(itemDir(e.itemId), e.videoFile)
    fun imageFile(e: DownloadEntry): File? = e.image?.let { File(itemDir(e.itemId), it) }?.takeIf { it.isFile }
    fun posterFile(e: DownloadEntry): File? = File(itemDir(e.itemId), "poster.jpg").takeIf { it.isFile }

    /** Waar verder kijken begint: lokale positie, anders die van de server bij het downloaden. */
    fun resumeMs(e: DownloadEntry): Long = when {
        e.playedLocally -> 0
        e.resumeMs != null -> e.resumeMs
        else -> (item(e)?.userData?.playbackPositionTicks ?: 0L) / 10_000
    }

    /** Lokale voortgang onthouden (na afspelen van de download). */
    fun saveLocalProgress(itemId: String, positionMs: Long, durationMs: Long?) {
        val played = SyncRules.isPlayed(positionMs, durationMs)
        store.update(key(itemId)) { it.copy(resumeMs = if (played) 0 else positionMs, playedLocally = played) }
    }

    /** Verzoek om het Downloads-scherm te openen (tik op de downloadmelding). */
    val openRequest = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Offline bij de start al één keer naar Downloads gestuurd (niet steeds opnieuw). */
    @Volatile var autoRouted = false

    // --- Voorbereiden ----------------------------------------------------------------------

    /** Wat een download van [item] in [quality] ongeveer kost (bytes, geschat?). */
    fun estimate(item: BaseItemDto, quality: DownloadQuality): Pair<Long, Boolean> {
        val src = item.mediaSources?.firstOrNull()
        return DownloadPlanner.estimateBytes(quality, src?.size, item.runTimeTicks ?: src?.runTimeTicks, src?.bitrate)
    }

    /** Mag deze gebruiker downloaden (`Policy.EnableContentDownloading`)? Bij twijfel: ja (de server weigert dan zelf). */
    suspend fun mayDownload(): Boolean = withContext(Dispatchers.IO) {
        val s = session.current() ?: return@withContext false
        val key = s.serverUrl + "|" + s.userId
        allowed[key]?.let { return@withContext it }
        val ok = runCatching { jellyfin.api()!!.userApi.getCurrentUser().content.policy?.enableContentDownloading }
            .getOrNull() ?: return@withContext true
        allowed[key] = ok
        ok
    }

    /**
     * Zet downloads klaar. Controleert rechten en vrije ruimte voor alles samen; gooit [DownloadProblem]
     * met een melding voor de gebruiker. [audioIndex] alleen bij één item (anders de seriekeuze of standaard).
     */
    suspend fun enqueue(itemIds: List<UUID>, quality: DownloadQuality, audioIndex: Int? = null): Int = withContext(Dispatchers.IO) {
        if (itemIds.isEmpty()) return@withContext 0
        if (!mayDownload()) throw DownloadProblem(DownloadError.FORBIDDEN.message)
        val api = jellyfin.api() ?: throw DownloadProblem(tr("Niet ingelogd", "Not signed in"))
        val items = itemIds.map { id -> api.libraryApi.getItem(itemId = id).content }
            .filter { store.get(key(it.id))?.let { e -> e.status == DownloadStatus.FAILED } ?: true }
        if (items.isEmpty()) return@withContext 0
        val need = items.sumOf { estimate(it, quality).first }
        val free = freeBytes()
        if (!DownloadPlanner.fits(need, free)) throw DownloadProblem(
            tr("Past niet: nodig ≈ ${fmt(need)}, vrij ${fmt(free)}", "Won't fit: needs ≈ ${fmt(need)}, ${fmt(free)} free")
        )
        items.forEach { start(it, quality, if (items.size == 1) audioIndex else null) }
        startPolling()
        items.size
    }

    private fun fmt(b: Long) = DownloadPlanner.formatBytes(b, I18n.locale)

    private suspend fun start(item: BaseItemDto, quality: DownloadQuality, explicitAudio: Int?) {
        val s = session.current() ?: return
        val id = key(item.id)
        val source: MediaSourceInfo = item.mediaSources?.firstOrNull() ?: throw DownloadProblem(tr("Geen bestand om te downloaden", "No file to download"))
        val msId = source.id ?: id
        val streams = source.mediaStreams.orEmpty()
        val audio = explicitAudio ?: seriesAudio(item, streams) ?: source.defaultAudioStreamIndex
            ?: streams.firstOrNull { it.type == MediaStreamType.AUDIO }?.index
        val ext = DownloadPlanner.videoExt(quality, source.container)
        val videoFile = "video.$ext"
        val (bytes, estimated) = estimate(item, quality)

        val dir = itemDir(id)
        cancelDm(store.get(id))
        dir.deleteRecursively()
        dir.mkdirs()

        val base = s.serverUrl.trimEnd('/')
        val deviceId = session.deviceId()
        val auth = DownloadPlanner.authHeader(android.os.Build.MODEL, deviceId, BuildConfig.VERSION_NAME, s.accessToken)
        val url = if (quality.isOriginal) DownloadPlanner.originalUrl(base, id)
        else DownloadPlanner.transcodeUrl(base, id, msId, quality, audio, deviceId)

        val title = listOfNotNull(item.seriesName, episodeCode(item), item.name).joinToString(" · ")
        val dm = appContext.getSystemService(DownloadManager::class.java)
        val req = DownloadManager.Request(Uri.parse(url))
            .addRequestHeader("Authorization", auth)
            .setTitle(title.ifBlank { "Hai Media" })
            .setDescription("Hai Media · ${quality.label}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(!prefs.wifiOnly)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalFilesDir(appContext, "downloads", DownloadPlanner.relativePath(id, videoFile))
        val dmId = dm.enqueue(req)
        parsed[id] = item
        store.put(
            DownloadEntry(
                itemId = id, serverUrl = s.serverUrl, userId = s.userId,
                itemJson = json.encodeToString(BaseItemDto.serializer(), item),
                quality = quality, status = DownloadStatus.QUEUED, dmId = dmId, videoFile = videoFile,
                totalBytes = bytes, estimated = estimated, mediaSourceId = msId, audioIndex = audio,
            )
        )
        // Bijzaken (klein): beeld, ondertitels, segmenten. Mislukt iets, dan werkt de video gewoon zonder.
        scope.launch {
            val images = ImageUrls(s.serverUrl)
            val wide = if (item.type == BaseItemKind.EPISODE) images.wide(item, 560) else images.backdrop(item, 960)
            val image = wide?.let { if (fetch(it, File(dir, "wide.jpg"), null)) "wide.jpg" else null }
            images.poster(item, 450)?.let { fetch(it, File(dir, "poster.jpg"), null) }

            val subs = DownloadPlanner.subtitlesToFetch(quality, streams.filter { it.type == MediaStreamType.SUBTITLE }.map { st ->
                SubtitleSource(st.index, st.codec, st.isExternal, st.language,
                    st.displayTitle ?: st.title ?: st.language ?: "#${st.index}", st.isDefault, st.isForced)
            }).mapNotNull { st ->
                val sext = DownloadPlanner.subtitleExt(st.codec) ?: return@mapNotNull null
                val name = "sub-${st.index}.$sext"
                if (fetch(DownloadPlanner.subtitleUrl(base, id, msId, st.index, sext), File(dir, name), auth))
                    DownloadedSubtitle(st.index, name, sext, st.language, st.label, st.isDefault, st.isForced) else null
            }
            val segments = runCatching {
                jellyfin.api()!!.mediaSegmentApi.getItemSegments(itemId = item.id).content.items.mapNotNull { sg ->
                    val kind = when (sg.type) {
                        MediaSegmentType.INTRO -> SegmentKind.INTRO
                        MediaSegmentType.RECAP -> SegmentKind.RECAP
                        MediaSegmentType.OUTRO -> SegmentKind.OUTRO
                        MediaSegmentType.PREVIEW -> SegmentKind.PREVIEW
                        MediaSegmentType.COMMERCIAL -> SegmentKind.COMMERCIAL
                        else -> null
                    } ?: return@mapNotNull null
                    SavedSegment(kind.name, sg.startTicks / 10_000, sg.endTicks / 10_000)
                }
            }.getOrDefault(emptyList())
            store.update(id) { it.copy(subtitles = subs, segments = segments, image = image) }
        }
    }

    /** Audiospoor in de taal die voor deze serie gekozen is (detailpagina/speler), of null. */
    private suspend fun seriesAudio(item: BaseItemDto, streams: List<org.jellyfin.sdk.model.api.MediaStream>): Int? {
        val key = item.seriesId?.toString() ?: return null
        val lang = runCatching { PlaybackPrefs(appContext).seriesTracks(key).audio }.getOrNull() ?: return null
        return streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.language == lang }?.index
    }

    private fun episodeCode(item: BaseItemDto): String? {
        if (item.type != BaseItemKind.EPISODE) return null
        val e = item.indexNumber ?: return null
        return item.parentIndexNumber?.let { "S$it E$e" } ?: "E$e"
    }

    /** Klein bestand ophalen (beeld, ondertitel). Token alleen in de header, nooit in de log. */
    private fun fetch(url: String, target: File, auth: String?): Boolean = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        auth?.let { c.setRequestProperty("Authorization", it) }
        try {
            if (c.responseCode !in 200..299) return@runCatching false
            val tmp = File(target.parentFile, target.name + ".part")
            c.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(target)
        } finally { c.disconnect() }
    }.onFailure { Log.w(TAG, "Bijbestand downloaden mislukt (${target.name}): ${it.javaClass.simpleName}") }.getOrDefault(false)

    // --- Voortgang -------------------------------------------------------------------------

    /** Volg DownloadManager zolang er iets loopt (elke seconde). */
    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                refresh()
                if (store.all().none { it.isActive }) break
                delay(1000)
            }
        }
    }

    /** Status en voortgang van alle lopende downloads uit DownloadManager overnemen. */
    fun refresh() {
        val active = store.all().filter { it.isActive && it.dmId >= 0 }
        if (active.isEmpty()) return
        val dm = appContext.getSystemService(DownloadManager::class.java)
        val seen = mutableSetOf<Long>()
        runCatching {
            dm.query(DownloadManager.Query().setFilterById(*active.map { it.dmId }.toLongArray()))?.use { c ->
                val iId = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                val iStatus = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                val iReason = c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
                val iDone = c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val iTotal = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                while (c.moveToNext()) {
                    val dmId = c.getLong(iId)
                    seen += dmId
                    val e = active.firstOrNull { it.dmId == dmId } ?: continue
                    val (status, error) = DownloadPlanner.fromDownloadManager(c.getInt(iStatus), c.getInt(iReason))
                    val done = c.getLong(iDone).coerceAtLeast(0)
                    val total = c.getLong(iTotal)
                    if (error != null) Log.w(TAG, "Download mislukt: ${e.itemId} reden ${c.getInt(iReason)}")
                    store.update(e.itemId) { cur ->
                        cur.copy(
                            status = status, error = error, errorCode = if (error != null) c.getInt(iReason) else null,
                            doneBytes = done,
                            // Exacte grootte zodra bekend; bij een omzetting (geen lengte) blijft de schatting staan
                            totalBytes = when {
                                status == DownloadStatus.DONE -> videoFile(cur).length().takeIf { it > 0 } ?: done
                                total > 0 -> total
                                else -> maxOf(cur.totalBytes, done)
                            },
                            estimated = if (status == DownloadStatus.DONE || total > 0) false else cur.estimated,
                        )
                    }
                }
            }
        }.onFailure { Log.w(TAG, "DownloadManager uitlezen mislukt", it) }
        // Door de gebruiker in de melding geannuleerd: weg uit DownloadManager → hier ook als mislukt tonen
        active.filter { it.dmId !in seen }.forEach { e ->
            store.update(e.itemId) { it.copy(status = DownloadStatus.FAILED, error = DownloadError.INTERRUPTED) }
        }
    }

    // --- Verwijderen -----------------------------------------------------------------------

    private fun cancelDm(e: DownloadEntry?) {
        if (e == null || e.dmId < 0) return
        runCatching { appContext.getSystemService(DownloadManager::class.java).remove(e.dmId) }
    }

    fun delete(rawId: String) {
        val itemId = key(rawId)
        val e = store.get(itemId)
        cancelDm(e)
        itemDir(itemId).deleteRecursively()
        store.remove(itemId)
        parsed.remove(itemId)
    }

    fun deleteAll(ids: List<String> = store.all().map { it.itemId }) = ids.forEach(::delete)

    /** Mislukte download opnieuw (zelfde kwaliteit en audiospoor). */
    suspend fun retry(rawId: String) {
        val itemId = key(rawId)
        val e = store.get(itemId) ?: return
        val id = runCatching { UUID.fromString(dashed(itemId)) }.getOrNull() ?: return
        enqueue(listOf(id), e.quality, e.audioIndex)
    }

    fun dashed(s: String): String = DownloadPlanner.dashed(s)
}
