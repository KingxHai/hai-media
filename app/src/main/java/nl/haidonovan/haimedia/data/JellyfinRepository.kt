package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.flowOn
import nl.haidonovan.haimedia.BuildConfig
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.*
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.QuickConnectDto
import org.jellyfin.sdk.model.api.QuickConnectResult
import org.jellyfin.sdk.model.api.RepeatMode
import java.util.UUID

/** Dunne laag over de Jellyfin Kotlin SDK (LGPL-3.0). */
class JellyfinRepository(context: Context, private val store: SessionStore) {

    private val jellyfin = createJellyfin {
        clientInfo = ClientInfo(name = "Hai Media", version = BuildConfig.VERSION_NAME)
        this.context = context.applicationContext
    }

    private var cachedApi: ApiClient? = null

    private suspend fun device() = DeviceInfo(id = store.deviceId(), name = android.os.Build.MODEL)

    /** API-client voor de opgeslagen sessie, of null als er niet is ingelogd. */
    suspend fun api(): ApiClient? {
        val s = store.current() ?: return null
        cachedApi?.let { if (it.baseUrl == s.serverUrl && it.accessToken == s.accessToken) return it }
        return jellyfin.createApi(baseUrl = s.serverUrl, accessToken = s.accessToken, deviceInfo = device())
            .also { cachedApi = it }
    }

    /**
     * Normaliseer "192.168.1.5:8096" → "http://192.168.1.5:8096" en check of het een (ondersteunde) Jellyfin-server
     * is. Gooit [ServerProbeException] met de meest specifieke fout over alle kandidaten (te oud > geen Jellyfin >
     * certificaat > onbereikbaar).
     */
    suspend fun probeServer(input: String): ProbedServer = withContext(Dispatchers.IO) {
        val candidates = ServerConnect.candidates(input)
        if (candidates.isEmpty()) throw ServerProbeException(ServerProblem.UNREACHABLE, input)
        var worst: ServerProbeException? = null
        for (url in candidates) {
            try {
                val info = jellyfin.createApi(baseUrl = url, deviceInfo = device()).systemApi.getPublicSystemInfo().content
                if (!ServerConnect.isJellyfinProduct(info.productName)) throw ServerProbeException(ServerProblem.NOT_JELLYFIN, input)
                if (!ServerConnect.versionSupported(info.version)) throw ServerProbeException(ServerProblem.TOO_OLD, input, info.version)
                return@withContext ProbedServer(url, info.serverName, info.version, info.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.w("HaiMedia", "Server-check mislukt voor $url: ${t.javaClass.simpleName}")
                val p = t as? ServerProbeException ?: ServerProbeException(ServerConnect.classify(t), input, cause = t)
                if (p.problem == ServerProblem.TOO_OLD) throw p
                if (worst == null || p.problem.ordinal > worst.problem.ordinal) worst = p
            }
        }
        throw worst!!
    }

    /** Jellyfin-servers op het lokale netwerk (UDP-broadcast "who is JellyfinServer?" op poort 7359), ~3 s lang. */
    fun discoverServers(): kotlinx.coroutines.flow.Flow<DiscoveredServer> =
        kotlinx.coroutines.flow.flow {
            jellyfin.discovery.discoverLocalServers().collect { d ->
                val address = d.address?.trimEnd('/') ?: return@collect
                emit(DiscoveredServer(id = d.id ?: address, name = d.name?.ifBlank { null } ?: address, address = address))
            }
        }.flowOn(Dispatchers.IO)

    suspend fun login(serverInput: String, username: String, password: String): Session = withContext(Dispatchers.IO) {
        val url = probeServer(serverInput).url
        val api = jellyfin.createApi(baseUrl = url, deviceInfo = device())
        val result = api.authenticationApi.authenticateUserByName(username = username, password = password).content
        val token = result.accessToken ?: error(tr("Server gaf geen token terug", "Server returned no token"))
        val user = result.user ?: error(tr("Server gaf geen gebruiker terug", "Server returned no user"))
        Session(url, token, user.id.toString(), user.name ?: username).also { cachedApi = null; store.save(it) }
    }

    /** Laatst gebruikte serveradres (blijft na uitloggen staan), om het welkomstscherm voor te vullen. */
    suspend fun lastServer(): String? = store.lastServer()

    // --- Quick Connect -------------------------------------------------------------------

    /** Staat Quick Connect aan op deze server? [url] = genormaliseerd adres (uit [probeServer]). */
    suspend fun quickConnectEnabled(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { jellyfin.createApi(baseUrl = url, deviceInfo = device()).authenticationApi.getQuickConnectEnabled().content }
            .getOrDefault(false)
    }

    /** Nieuwe Quick Connect-aanvraag voor dit apparaat: geeft code (voor de gebruiker) en geheim (om te pollen). */
    suspend fun quickConnectInitiate(url: String): QuickConnectResult = withContext(Dispatchers.IO) {
        jellyfin.createApi(baseUrl = url, deviceInfo = device()).authenticationApi.initiateQuickConnect().content
    }

    /** Status van een aanvraag; null = verlopen of onbekend (server geeft 404). */
    suspend fun quickConnectState(url: String, secret: String): QuickConnectResult? = withContext(Dispatchers.IO) {
        try {
            jellyfin.createApi(baseUrl = url, deviceInfo = device()).authenticationApi.getQuickConnectState(secret).content
        } catch (e: org.jellyfin.sdk.api.client.exception.InvalidStatusException) {
            if (e.status == 404) null else throw e
        }
    }

    /** Goedgekeurde aanvraag omzetten in een sessie (bewaard zoals bij inloggen met wachtwoord). */
    suspend fun loginWithQuickConnect(url: String, secret: String): Session = withContext(Dispatchers.IO) {
        val api = jellyfin.createApi(baseUrl = url, deviceInfo = device())
        val result = api.authenticationApi.authenticateWithQuickConnect(QuickConnectDto(secret = secret)).content
        val token = result.accessToken ?: error(tr("Server gaf geen token terug", "Server returned no token"))
        val user = result.user ?: error(tr("Server gaf geen gebruiker terug", "Server returned no user"))
        Session(url, token, user.id.toString(), user.name ?: "").also { cachedApi = null; store.save(it) }
    }

    /** Quick Connect aan op de server van de huidige sessie? */
    suspend fun quickConnectEnabledHere(): Boolean = store.current()?.let { quickConnectEnabled(it.serverUrl) } ?: false

    /**
     * Een ander apparaat inloggen als de huidige gebruiker (code van dat apparaat).
     * Gooit [org.jellyfin.sdk.api.client.exception.InvalidStatusException] bij een onbekende code (404) of als
     * Quick Connect uit staat (401/403).
     */
    suspend fun authorizeQuickConnect(code: String): Boolean = withContext(Dispatchers.IO) {
        val api = api() ?: error(tr("Niet ingelogd", "Not signed in"))
        val userId = store.current()?.userId?.let { UUID.fromString(it) }
        api.authenticationApi.authorizeQuickConnect(code = code, userId = userId).content
    }

    suspend fun logout() {
        cachedApi = null
        store.clear()
    }

    private val cardFields = listOf(ItemFields.PRIMARY_IMAGE_ASPECT_RATIO, ItemFields.OVERVIEW)

    suspend fun resumeItems(): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val api = api() ?: return@withContext emptyList()
        api.libraryApi.getResumeItems(limit = 20, mediaTypes = listOf(MediaType.VIDEO), fields = cardFields)
            .content.items
    }

    suspend fun nextUp(): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val api = api() ?: return@withContext emptyList()
        api.showApi.getNextUp(limit = 20, fields = cardFields).content.items
    }

    suspend fun libraries(): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val api = api() ?: return@withContext emptyList()
        api.userViewApi.getUserViews().content.items
    }

    suspend fun latest(parentId: UUID): List<BaseItemDto> = withContext(Dispatchers.IO) {
        val api = api() ?: return@withContext emptyList()
        api.libraryApi.getLatestMedia(parentId = parentId, limit = 20, fields = cardFields).content
    }

    suspend fun item(id: UUID): BaseItemDto = withContext(Dispatchers.IO) {
        api()!!.libraryApi.getItem(itemId = id).content
    }

    suspend fun episodes(seriesId: UUID): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api()!!.showApi.getEpisodes(seriesId = seriesId, fields = cardFields + ItemFields.MEDIA_SOURCES).content.items
    }

    /** Per seizoen het aantal afleveringen dat echt op de server staat (dubbele versies één keer). */
    suspend fun episodeCounts(seriesId: UUID): Map<Int, Int> = withContext(Dispatchers.IO) {
        api()!!.showApi.getEpisodes(seriesId = seriesId, isMissing = false, enableImages = false, enableUserData = false).content.items
            .filter { it.parentIndexNumber != null && it.indexNumber != null }
            .groupBy { it.parentIndexNumber!! }.mapValues { (_, l) -> l.flatMap { e -> e.indexNumber!!..(e.indexNumberEnd ?: e.indexNumber!!) }.distinct().size }
    }

    suspend fun children(parentId: UUID): List<BaseItemDto> = withContext(Dispatchers.IO) {
        api()!!.libraryApi.getItems(parentId = parentId, fields = cardFields, sortBy = listOf(ItemSortBy.SORT_NAME)).content.items
    }

    /** Beeld-URL; voor afleveringen/nog niet bekeken items valt het terug op de serie of thumbnail. */
    suspend fun imageUrl(item: BaseItemDto, wide: Boolean = false, maxHeight: Int = 480): String? {
        val api = api() ?: return null
        val type = if (wide) ImageType.THUMB else ImageType.PRIMARY
        return when {
            wide && item.imageTags?.containsKey(ImageType.THUMB) == true ->
                api.imageApi.getItemImageUrl(item.id, ImageType.THUMB, maxHeight = maxHeight)
            wide && item.backdropImageTags?.isNotEmpty() == true ->
                api.imageApi.getItemImageUrl(item.id, ImageType.BACKDROP, maxHeight = maxHeight)
            wide && item.parentThumbItemId != null ->
                api.imageApi.getItemImageUrl(item.parentThumbItemId!!, ImageType.THUMB, maxHeight = maxHeight)
            item.imageTags?.containsKey(ImageType.PRIMARY) == true ->
                api.imageApi.getItemImageUrl(item.id, ImageType.PRIMARY, maxHeight = maxHeight)
            item.seriesId != null && item.seriesPrimaryImageTag != null ->
                api.imageApi.getItemImageUrl(item.seriesId!!, type, maxHeight = maxHeight)
            else -> null
        }
    }

    // --- Afspelen -------------------------------------------------------------------------

    /**
     * Voorlopig: altijd "direct play" van het originele bestand (static=true).
     * Volgende stap (zie docs/roadmap.md): PlaybackInfo + DeviceProfile per engine,
     * met transcode als laatste redmiddel.
     */
    suspend fun directStreamUrl(itemId: UUID): String {
        val s = store.current() ?: error(tr("Niet ingelogd", "Not signed in"))
        return "${s.serverUrl}/Videos/$itemId/stream?static=true"
    }

    suspend fun authHeader(): Map<String, String> {
        val s = store.current() ?: return emptyMap()
        return mapOf("Authorization" to "MediaBrowser Token=\"${s.accessToken}\"")
    }

    suspend fun reportStart(itemId: UUID, positionMs: Long) = runCatching {
        api()?.sessionApi?.reportPlaybackStart(
            PlaybackStartInfo(
                itemId = itemId,
                positionTicks = positionMs * 10_000,
                canSeek = true, isPaused = false, isMuted = false,
                playMethod = PlayMethod.DIRECT_PLAY,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
            )
        )
    }

    suspend fun reportProgress(itemId: UUID, positionMs: Long, paused: Boolean) = runCatching {
        api()?.sessionApi?.reportPlaybackProgress(
            PlaybackProgressInfo(
                itemId = itemId,
                positionTicks = positionMs * 10_000,
                canSeek = true, isPaused = paused, isMuted = false,
                playMethod = PlayMethod.DIRECT_PLAY,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
            )
        )
    }

    suspend fun reportStop(itemId: UUID, positionMs: Long) = runCatching {
        api()?.sessionApi?.reportPlaybackStopped(
            PlaybackStopInfo(itemId = itemId, positionTicks = positionMs * 10_000, failed = false)
        )
    }
}
