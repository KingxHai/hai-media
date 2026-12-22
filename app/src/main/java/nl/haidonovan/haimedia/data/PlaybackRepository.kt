package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.haidonovan.haimedia.player.DeviceCapabilities
import nl.haidonovan.haimedia.player.DeviceCapabilityProbe
import nl.haidonovan.haimedia.player.DeviceProfileBuilder
import nl.haidonovan.haimedia.player.EngineChoice
import nl.haidonovan.haimedia.player.EngineChooser
import nl.haidonovan.haimedia.player.MpvProfileBuilder
import nl.haidonovan.haimedia.player.PlayerEngine
import nl.haidonovan.haimedia.player.LanguagePrefs
import nl.haidonovan.haimedia.player.PlaybackPrefs
import nl.haidonovan.haimedia.player.PlaybackSettings
import nl.haidonovan.haimedia.player.Network
import nl.haidonovan.haimedia.player.Quality
import nl.haidonovan.haimedia.player.SubtitlePrefs
import nl.haidonovan.haimedia.player.SubtitleRules
import nl.haidonovan.haimedia.player.StreamInfo
import nl.haidonovan.haimedia.player.TrackChooser
import nl.haidonovan.haimedia.player.TranscodeReasons
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.TranscodeReason
import org.jellyfin.sdk.model.api.TranscodingInfo
import org.jellyfin.sdk.model.api.UserConfiguration
import java.util.UUID

/** Een los ondertitelbestand dat Media3 naast de video laadt (SubtitleConfiguration). */
data class ExternalSubtitle(
    val index: Int,
    val url: String,
    val mimeType: String,
    val language: String?,
    val label: String,
    val isDefault: Boolean,
    val isForced: Boolean,
)

/** Alles wat de speler nodig heeft om één item af te spelen, zoals de server het besliste. */
data class PlaybackPlan(
    val itemId: UUID,
    val mediaSourceId: String,
    val playSessionId: String?,
    val method: PlayMethod,
    val url: String,
    val isHls: Boolean,
    val headers: Map<String, String>,
    val source: MediaSourceInfo,
    val transcodeReasons: List<TranscodeReason>,
    val audioStreams: List<StreamInfo>,
    /** Alle ondertitelsporen (ingebed en extern). */
    val subtitleStreams: List<StreamInfo>,
    /** Gekozen Jellyfin-indexen; null = geen (ondertitels uit). */
    val audioIndex: Int?,
    val subtitleIndex: Int?,
    /** Hoe de server elk ondertitelspoor levert (EMBED/EXTERNAL/ENCODE/HLS), per Jellyfin-index. */
    val subtitleDelivery: Map<Int, SubtitleDeliveryMethod>,
    val externalSubtitles: List<ExternalSubtitle>,
    /** Deze aanvraag is een terugval na een mislukte direct play. */
    val forcedTranscode: Boolean,
    val capabilities: DeviceCapabilities,
    val settings: PlaybackSettings,
    /** Kwaliteit van deze aanvraag (standaard per netwerk, of gekozen in de speler). */
    val quality: Quality = Quality.ORIGINAL,
    /** De standaard kwam van mobiele data (voor de uitleg in Afspeelinfo). */
    val onMobileData: Boolean = false,
    /** Engine die dit plan afspeelt (Media3 of mpv). */
    val engine: PlayerEngine = PlayerEngine.MEDIA3,
    /** Waarom deze engine (voor Afspeelinfo), bv. "Media3 kan dit niet direct". null = standaard. */
    val engineNote: String? = null,
    /** Bij mpv na een Media3-antwoord: waarom Media3 had moeten omzetten. */
    val media3Reasons: List<TranscodeReason> = emptyList(),
) {
    private val sourceVideo get() = source.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }
    val sourceWidth: Int? get() = sourceVideo?.width
    val sourceHeight: Int? get() = sourceVideo?.height
    /** De gekozen kwaliteit is lager dan de bron: de server zet (mede) daardoor om. */
    val qualityLimited: Boolean get() = Quality.limits(quality, sourceWidth, sourceHeight, source.bitrate)

    val isTranscoding get() = method != PlayMethod.DIRECT_PLAY
    val subtitleBurnedIn get() = subtitleIndex != null && subtitleDelivery[subtitleIndex] == SubtitleDeliveryMethod.ENCODE
}

/**
 * Slimme afspeelflow: DeviceProfile → `POST /Items/{id}/PlaybackInfo` → direct play / direct stream / transcode.
 * Houdt de PlaySessionId bij, rapporteert met de juiste PlayMethod en stopt transcodes op de server.
 */
class PlaybackRepository(
    private val context: Context,
    private val jellyfin: JellyfinRepository,
    private val store: SessionStore,
) {
    private val prefs = PlaybackPrefs(context)
    private val subtitlePrefs = SubtitlePrefs(context)
    private var userConfig: UserConfiguration? = null

    private suspend fun api(): ApiClient = jellyfin.api() ?: error(tr("Niet ingelogd", "Not signed in"))

    /** Taalvoorkeuren van de server (eenmaal per sessie opgehaald) + eigen instellingen. */
    suspend fun languagePrefs(settings: PlaybackSettings): LanguagePrefs {
        val cfg = userConfig ?: runCatching { api().userApi.getCurrentUser().content.configuration }
            .onFailure { Log.w(TAG, "Gebruikersinstellingen ophalen mislukt", it) }
            .getOrNull()?.also { userConfig = it }
        return LanguagePrefs(
            audioLanguage = cfg?.audioLanguagePreference,
            subtitleLanguage = cfg?.subtitleLanguagePreference,
            subtitleMode = cfg?.subtitleMode ?: org.jellyfin.sdk.model.api.SubtitlePlaybackMode.DEFAULT,
            playDefaultAudioTrack = cfg?.playDefaultAudioTrack ?: true,
            preferOriginalLanguage = settings.preferOriginalLanguage,
        )
    }

    /**
     * Vraag de server hoe [itemId] af te spelen.
     * @param audioIndex/subtitleIndex expliciete keuze (subtitleIndex -1 = uit); null = kies zelf volgens voorkeuren.
     * @param forceTranscode direct play/stream uitzetten (terugval na een decoderfout).
     * @param quality gekozen kwaliteit voor deze sessie; null = standaard uit de instellingen
     *   (thuis of mobiel, via ConnectivityManager).
     * @param engine engine-keuze: Automatisch = eerst het Media3-profiel; kan Media3 het niet direct
     *   (codec/profiel/container, geen HDR, geen kwaliteitslimiet) dan nog eens met het mpv-profiel, en
     *   speelt mpv het direct dan wordt het mpv. mpv = alleen het mpv-profiel. null = standaard uit de instellingen.
     */
    suspend fun resolve(
        itemId: UUID,
        startMs: Long,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        mediaSourceId: String? = null,
        forceTranscode: Boolean = false,
        quality: Quality? = null,
        engine: EngineChoice? = null,
        seriesKey: String? = null,
    ): PlaybackPlan = withContext(Dispatchers.IO) {
        val settings = prefs.current()
        val choice = engine ?: settings.engine
        val mobile = Network.isOnMobileData(context)
        val q = quality ?: Quality.forNetwork(settings.qualityWifi, settings.qualityMobile, mobile)
        val caps = DeviceCapabilityProbe.probe(context, settings.passthrough)
        val explicit = audioIndex != null || subtitleIndex != null

        var plan: PlaybackPlan
        if (choice == EngineChoice.MPV) {
            plan = request(itemId, startMs, audioIndex, subtitleIndex, mediaSourceId, forceTranscode, caps, settings, q, PlayerEngine.MPV)
                .copy(engineNote = tr("zelf gekozen", "chosen by you"))
        } else {
            plan = request(itemId, startMs, audioIndex, subtitleIndex, mediaSourceId, forceTranscode, caps, settings, q, PlayerEngine.MEDIA3)
            val hdr = EngineChooser.isHdr(plan.source.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }?.videoRangeType?.serialName)
            if (EngineChooser.shouldProbeMpv(choice, plan.method, plan.transcodeReasons, hdr, plan.qualityLimited, forceTranscode,
                    plan.sourceWidth, plan.sourceHeight)) {
                val m = runCatching {
                    request(itemId, startMs, audioIndex, subtitleIndex, plan.mediaSourceId, false, caps, settings, q, PlayerEngine.MPV)
                }.onFailure { Log.w(TAG, "PlaybackInfo met mpv-profiel mislukt", it) }.getOrNull()
                if (m != null && EngineChooser.pick(choice, plan.method, m.method) == PlayerEngine.MPV) {
                    Log.i(TAG, "Engine: mpv (Media3 zou ${plan.method} doen: ${plan.transcodeReasons})")
                    plan = m.copy(engineNote = tr("Media3 kan dit niet direct", "Media3 can't play this directly"), media3Reasons = plan.transcodeReasons)
                }
            }
        }
        if (!explicit) {
            val own = SubtitleRules.languagePrefs(languagePrefs(settings), subtitlePrefs.current())
            val base = when {
                own.noFixedLanguage && pluginPicksOriginal() -> own.copy(serverAudioIndex = plan.audioIndex, originalLanguage = originalLanguageOf(itemId))
                own.serverWantsOriginal || own.preferOriginalLanguage -> own.copy(originalLanguage = originalLanguageOf(itemId))
                else -> own
            }
            // Seriekeuze (detailpagina of speler) gaat voor de algemene voorkeuren
            val series = (seriesKey ?: seriesIdOf(itemId))?.let { SeriesTracksSync.refresh(); prefs.seriesTracks(it) }
            val langs = series?.applyTo(base) ?: base
            val tracks = TrackChooser.choose(plan.audioStreams, plan.subtitleStreams, langs)
            if (StreamDecision.needsNewRequest(plan.method, plan.audioIndex, plan.subtitleIndex, tracks.audioIndex, tracks.subtitleIndex, plan.subtitleDelivery)) {
                stopEncoding(plan)
                plan = request(itemId, startMs, tracks.audioIndex, tracks.subtitleIndex ?: -1, plan.mediaSourceId, forceTranscode, caps, settings, q, plan.engine)
                    .copy(engineNote = plan.engineNote, media3Reasons = plan.media3Reasons)
            } else {
                // Direct play: de speler kiest de sporen zelf (in Media3 of mpv).
                plan = plan.copy(audioIndex = tracks.audioIndex ?: plan.audioIndex, subtitleIndex = tracks.subtitleIndex)
            }
        }
        plan.copy(onMobileData = mobile && quality == null)
    }

    private val seriesIds = mutableMapOf<UUID, String?>()

    /** Serie-id van een aflevering (gecachet); null bij films of als het niet lukt. */
    private suspend fun seriesIdOf(itemId: UUID): String? = seriesIds.getOrPut(itemId) {
        runCatching { api().libraryApi.getItem(itemId = itemId).content.seriesId?.toString() }
            .onFailure { Log.w(TAG, "Serie-id ophalen mislukt", it) }.getOrNull()
    }

    private var pluginOriginal: Boolean? = null

    /** Kiest de Hai Media-plugin op de server de oorspronkelijke taal? (false zonder plugin; netwerkfout = later opnieuw vragen) */
    private suspend fun pluginPicksOriginal(): Boolean = pluginOriginal ?: try {
        val raw = api().request(HttpMethod.GET, "/HaiMedia/Config", emptyMap(), emptyMap(), null)
        PluginFeatures.originalAudio(raw.body.decodeToString()).also { pluginOriginal = it }
    } catch (e: InvalidStatusException) {
        false.also { pluginOriginal = it }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Plugininstellingen ophalen mislukt", e); false
    }

    private val originalLanguages = mutableMapOf<UUID, String?>()

    /** Originele taal (gecachet). Bij een aflevering staat die meestal alleen bij de serie. */
    private suspend fun originalLanguageOf(itemId: UUID): String? {
        if (itemId in originalLanguages) return originalLanguages[itemId]
        return runCatching {
            val item = api().libraryApi.getItem(itemId = itemId).content
            item.originalLanguage?.takeIf { it.isNotBlank() }
                ?: item.seriesId?.let { api().libraryApi.getItem(itemId = it).content.originalLanguage?.takeIf { l -> l.isNotBlank() } }
        }.onSuccess { originalLanguages[itemId] = it }
            .onFailure { Log.w(TAG, "Originele taal ophalen mislukt", it) }.getOrNull()
    }

    private suspend fun request(
        itemId: UUID, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?,
        forceTranscode: Boolean, caps: DeviceCapabilities, settings: PlaybackSettings, quality: Quality,
        engine: PlayerEngine,
    ): PlaybackPlan {
        val api = api()
        val session = store.current() ?: error(tr("Niet ingelogd", "Not signed in"))
        val media3 = DeviceProfileBuilder.build(caps, quality.maxBitrate, quality.maxWidth, quality.maxHeight)
        val profile = if (engine == PlayerEngine.MPV)
            MpvProfileBuilder.build(media3.transcodingProfiles, quality.maxBitrate, quality.maxWidth, quality.maxHeight)
        else media3
        val response = api.mediaInfoApi.getPostedPlaybackInfo(
            itemId = itemId,
            data = PlaybackInfoDto(
                userId = UUID.fromString(session.userId),
                maxStreamingBitrate = quality.maxBitrate ?: DeviceProfileBuilder.UNLIMITED_BITRATE,
                startTimeTicks = startMs * 10_000,
                audioStreamIndex = audioIndex,
                subtitleStreamIndex = subtitleIndex,
                mediaSourceId = mediaSourceId,
                deviceProfile = profile,
                enableDirectPlay = !forceTranscode,
                enableDirectStream = !forceTranscode,
                enableTranscoding = true,
                allowVideoStreamCopy = true,
                allowAudioStreamCopy = true,
                autoOpenLiveStream = true,
            ),
        ).content
        response.errorCode?.let { error(tr("Server weigert afspelen: ${it.serialName}", "Server refuses playback: ${it.serialName}")) }
        val source = response.mediaSources.firstOrNull { mediaSourceId == null || it.id == mediaSourceId }
            ?: response.mediaSources.firstOrNull()
            ?: error(tr("Geen afspeelbare bron gevonden", "No playable source found"))
        val msId = source.id ?: itemId.toString().replace("-", "")
        val method = StreamDecision.method(source.supportsDirectPlay, source.supportsDirectStream, source.transcodingUrl, forceTranscode)
            ?: error(tr("De server kan dit item niet afspelen of omzetten", "The server can't play or convert this item"))

        val base = api.baseUrl!!.trimEnd('/')
        val playSessionId = response.playSessionId
        val url = if (method == PlayMethod.DIRECT_PLAY) {
            buildString {
                append("$base/Videos/$itemId/stream?static=true&mediaSourceId=$msId")
                append("&deviceId=").append(api.deviceInfo.id)
                playSessionId?.let { append("&playSessionId=").append(it) }
                source.eTag?.let { append("&tag=").append(it) }
            }
        } else base + Quality.withLimits(source.transcodingUrl!!, quality)

        val streams = source.mediaStreams.orEmpty()
        val audio = streams.filter { it.type == MediaStreamType.AUDIO }.map { it.toInfo() }
        val subs = streams.filter { it.type == MediaStreamType.SUBTITLE }
        val delivery = subs.associate { s -> s.index to StreamDecision.delivery(method, s.deliveryMethod, s.isExternal) }

        val external = subs.mapNotNull { s ->
            val d = delivery[s.index]
            if (d != SubtitleDeliveryMethod.EXTERNAL) return@mapNotNull null
            val mime = StreamDecision.subtitleMime(s.codec) ?: return@mapNotNull null
            val path = s.deliveryUrl ?: "/Videos/$itemId/$msId/Subtitles/${s.index}/0/Stream.${StreamDecision.subtitleExt(s.codec)}"
            ExternalSubtitle(
                index = s.index,
                url = if (path.startsWith("http")) path else base + path,
                mimeType = mime,
                language = s.language,
                label = s.displayTitle ?: s.title ?: s.language ?: tr("Ondertitel ${s.index}", "Subtitle ${s.index}"),
                isDefault = s.isDefault,
                isForced = s.isForced,
            )
        }

        val serverAudio = audioIndex ?: source.defaultAudioStreamIndex
        val serverSub = (subtitleIndex ?: source.defaultSubtitleStreamIndex)?.takeIf { it >= 0 }

        return PlaybackPlan(
            itemId = itemId,
            mediaSourceId = msId,
            playSessionId = playSessionId,
            method = method,
            url = url,
            isHls = method != PlayMethod.DIRECT_PLAY && (source.transcodingSubProtocol?.serialName == "hls" || url.contains(".m3u8")),
            headers = jellyfin.authHeader() + source.requiredHttpHeaders.orEmpty().filterValues { it != null }.mapValues { it.value!! },
            source = source,
            transcodeReasons = TranscodeReasons.parseFromUrl(source.transcodingUrl),
            audioStreams = audio,
            subtitleStreams = subs.map { it.toInfo() },
            audioIndex = serverAudio,
            subtitleIndex = serverSub,
            subtitleDelivery = delivery,
            externalSubtitles = external,
            forcedTranscode = forceTranscode,
            capabilities = caps,
            settings = settings,
            quality = quality,
            engine = engine,
        )
    }

    // --- Rapportage -----------------------------------------------------------------------

    suspend fun reportStart(plan: PlaybackPlan, positionMs: Long) = runCatching {
        api().sessionApi.reportPlaybackStart(
            PlaybackStartInfo(
                itemId = plan.itemId,
                mediaSourceId = plan.mediaSourceId,
                playSessionId = plan.playSessionId,
                audioStreamIndex = plan.audioIndex,
                subtitleStreamIndex = plan.subtitleIndex ?: -1,
                positionTicks = positionMs * 10_000,
                canSeek = true, isPaused = false, isMuted = false,
                playMethod = plan.method,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
            )
        )
    }.onFailure { Log.w(TAG, "reportStart mislukt", it) }

    suspend fun reportProgress(plan: PlaybackPlan, positionMs: Long, paused: Boolean, audioIndex: Int?, subtitleIndex: Int?) = runCatching {
        api().sessionApi.reportPlaybackProgress(
            PlaybackProgressInfo(
                itemId = plan.itemId,
                mediaSourceId = plan.mediaSourceId,
                playSessionId = plan.playSessionId,
                audioStreamIndex = audioIndex,
                subtitleStreamIndex = subtitleIndex ?: -1,
                positionTicks = positionMs * 10_000,
                canSeek = true, isPaused = paused, isMuted = false,
                playMethod = plan.method,
                repeatMode = RepeatMode.REPEAT_NONE,
                playbackOrder = PlaybackOrder.DEFAULT,
            )
        )
    }

    /** Stop-rapport; de server ruimt daarbij ook de transcode van deze PlaySessionId op. */
    suspend fun reportStop(plan: PlaybackPlan, positionMs: Long, failed: Boolean = false) = runCatching {
        api().sessionApi.reportPlaybackStopped(
            PlaybackStopInfo(
                itemId = plan.itemId,
                mediaSourceId = plan.mediaSourceId,
                playSessionId = plan.playSessionId,
                positionTicks = positionMs * 10_000,
                failed = failed,
            )
        )
    }.onFailure { Log.w(TAG, "reportStop mislukt", it) }

    /** Stopt een lopende transcode (bij wisselen van spoor of stoppen). Geen effect bij direct play. */
    suspend fun stopEncoding(plan: PlaybackPlan) {
        if (!plan.isTranscoding) return
        val psid = plan.playSessionId ?: return
        runCatching {
            val api = api()
            api.request(
                HttpMethod.DELETE, "/Videos/ActiveEncodings", emptyMap(),
                mapOf("deviceId" to api.deviceInfo.id, "playSessionId" to psid), null,
            )
        }.onFailure { Log.w(TAG, "Transcode stoppen mislukt", it) }
    }

    /** Live transcode-info van de server (bitrate, hardwareversnelling, voortgang), of null. */
    suspend fun transcodingInfo(plan: PlaybackPlan): TranscodingInfo? = withContext(Dispatchers.IO) {
        if (!plan.isTranscoding) return@withContext null
        runCatching {
            val api = api()
            api.sessionApi.getSessions(deviceId = api.deviceInfo.id).content
                .firstOrNull { it.nowPlayingItem?.id == plan.itemId }?.transcodingInfo
        }.getOrNull()
    }

    companion object {
        private const val TAG = "HaiMedia"
    }
}

private fun MediaStream.toInfo() = StreamInfo(
    index = index,
    language = language,
    title = displayTitle ?: title,
    codec = codec,
    isDefault = isDefault,
    isForced = isForced,
    isExternal = isExternal,
    isOriginal = isOriginal,
    isHearingImpaired = isHearingImpaired,
    channels = channels,
)

/** Pure beslisregels (unit-getest). */
object StreamDecision {

    /** direct play → direct stream → transcode; null als de server niets kan. */
    fun method(supportsDirectPlay: Boolean, supportsDirectStream: Boolean, transcodingUrl: String?, forceTranscode: Boolean): PlayMethod? = when {
        supportsDirectPlay && !forceTranscode -> PlayMethod.DIRECT_PLAY
        transcodingUrl != null && supportsDirectStream && !forceTranscode -> PlayMethod.DIRECT_STREAM
        transcodingUrl != null -> PlayMethod.TRANSCODE
        supportsDirectPlay -> PlayMethod.DIRECT_PLAY
        else -> null
    }

    /**
     * Hoe een ondertitelspoor bij ons aankomt. Bij direct play zit een ingebed spoor gewoon in het bestand;
     * de server vult `deliveryMethod` dan niet altijd in.
     */
    fun delivery(method: PlayMethod, server: SubtitleDeliveryMethod?, isExternal: Boolean): SubtitleDeliveryMethod = when {
        server != null -> server
        method == PlayMethod.DIRECT_PLAY && !isExternal -> SubtitleDeliveryMethod.EMBED
        isExternal -> SubtitleDeliveryMethod.EXTERNAL
        else -> SubtitleDeliveryMethod.ENCODE
    }

    /**
     * Moet er een nieuwe PlaybackInfo-aanvraag komen voor de gekozen sporen?
     * Bij direct play kiest Media3 zelf, tenzij het ondertitel ingebrand moet worden.
     * Bij transcode/direct stream bepaalt de server de sporen in de stream.
     */
    fun needsNewRequest(
        method: PlayMethod,
        currentAudio: Int?, currentSubtitle: Int?,
        wantedAudio: Int?, wantedSubtitle: Int?,
        delivery: Map<Int, SubtitleDeliveryMethod>,
    ): Boolean {
        val wantedDelivery = wantedSubtitle?.let { delivery[it] }
        if (method == PlayMethod.DIRECT_PLAY) return wantedDelivery == SubtitleDeliveryMethod.ENCODE
        if (wantedAudio != null && wantedAudio != currentAudio) return true
        if (wantedSubtitle == currentSubtitle) return false
        // Een extern geleverd spoor kan Media3 zelf aan/uit zetten, zolang er niets ingebrand is.
        val currentBurned = currentSubtitle != null && delivery[currentSubtitle] == SubtitleDeliveryMethod.ENCODE
        if (currentBurned) return true
        return wantedSubtitle != null && wantedDelivery != SubtitleDeliveryMethod.EXTERNAL
    }

    fun subtitleMime(codec: String?): String? = when (codec?.lowercase()) {
        "srt", "subrip" -> "application/x-subrip"
        "vtt", "webvtt" -> "text/vtt"
        "ass", "ssa" -> "text/x-ssa"
        "ttml", "dfxp" -> "application/ttml+xml"
        else -> null
    }

    fun subtitleExt(codec: String?): String = when (codec?.lowercase()) {
        "subrip" -> "srt"
        "webvtt" -> "vtt"
        null -> "srt"
        else -> codec.lowercase()
    }
}
