package nl.haidonovan.haimedia.player.cast

import nl.haidonovan.haimedia.i18n.tr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.haidonovan.haimedia.data.ExternalSubtitle
import nl.haidonovan.haimedia.data.JellyfinRepository
import nl.haidonovan.haimedia.data.PlaybackPlan
import nl.haidonovan.haimedia.data.SessionStore
import nl.haidonovan.haimedia.data.StreamDecision
import nl.haidonovan.haimedia.player.PlaybackSettings
import nl.haidonovan.haimedia.player.Quality
import nl.haidonovan.haimedia.player.StreamInfo
import nl.haidonovan.haimedia.player.TranscodeReasons
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.util.UUID

/**
 * PlaybackInfo voor de Chromecast: zelfde flow als [nl.haidonovan.haimedia.data.PlaybackRepository], maar met het
 * [CastProfileBuilder]-profiel en absolute adressen met `api_key` (de Chromecast stuurt geen headers mee).
 *
 * Het resultaat is een gewoon [PlaybackPlan], zodat rapportage (PlayMethod, PlaySessionId), transcode stoppen en de
 * sporenpanelen in de speler ongewijzigd werken. [PlaybackPlan.url] is het adres voor de Chromecast;
 * [PlaybackPlan.externalSubtitles] bevat hooguit één WebVTT-ondertitel (de gekozen).
 */
class CastRepository(
    private val jellyfin: JellyfinRepository,
    private val store: SessionStore,
) {

    /**
     * @param subtitleIndex Jellyfin-index, -1 of null = uit.
     * @param forceTranscode direct play uitzetten (terugval als de Chromecast het bestand niet speelt).
     */
    suspend fun resolve(
        itemId: UUID,
        startMs: Long,
        audioIndex: Int?,
        subtitleIndex: Int?,
        mediaSourceId: String?,
        quality: Quality,
        settings: PlaybackSettings,
        forceTranscode: Boolean = false,
        /** Eerst het moderne profiel (4K/HEVC/HDR); false = het voorzichtige (terugval). */
        modern: Boolean = false,
    ): PlaybackPlan = withContext(Dispatchers.IO) {
        val api = jellyfin.api() ?: error(tr("Niet ingelogd", "Not signed in"))
        val session = store.current() ?: error(tr("Niet ingelogd", "Not signed in"))
        val token = api.accessToken ?: error(tr("Niet ingelogd", "Not signed in"))
        val sub = subtitleIndex?.takeIf { it >= 0 }
        val response = api.mediaInfoApi.getPostedPlaybackInfo(
            itemId = itemId,
            data = PlaybackInfoDto(
                userId = UUID.fromString(session.userId),
                maxStreamingBitrate = if (modern) CastProfileBuilder.modernBitrate(quality) else CastProfileBuilder.bitrate(quality),
                startTimeTicks = startMs * 10_000,
                audioStreamIndex = audioIndex,
                subtitleStreamIndex = sub ?: -1,
                mediaSourceId = mediaSourceId,
                deviceProfile = if (modern) CastProfileBuilder.buildModern(quality) else CastProfileBuilder.build(quality),
                enableDirectPlay = !forceTranscode,
                // Direct stream = remux naar HLS (TS) met gekopieerde H.264/AAC, alleen als die binnen het profiel vallen.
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
            ?: error(tr("De server kan dit item niet naar de Chromecast sturen", "The server can't send this item to the Chromecast"))
        val base = api.baseUrl!!.trimEnd('/')
        val playSessionId = response.playSessionId
        val isHls = method != PlayMethod.DIRECT_PLAY
        val url = if (method == PlayMethod.DIRECT_PLAY) {
            CastUrls.direct(base, itemId.toString(), msId, source.container, token, api.deviceInfo.id, playSessionId, source.eTag)
        } else CastUrls.transcode(base, source.transcodingUrl!!, token, quality)

        val streams = source.mediaStreams.orEmpty()
        val subs = streams.filter { it.type == MediaStreamType.SUBTITLE }
        val delivery = subs.associate { s -> s.index to StreamDecision.delivery(method, s.deliveryMethod, s.isExternal) }
        // Alleen de gekozen ondertitel, als los WebVTT-bestand (ingebrand = zit al in het beeld).
        val chosen = subs.firstOrNull { it.index == sub }
        val external = chosen?.takeIf { delivery[it.index] != SubtitleDeliveryMethod.ENCODE }?.let { s ->
            ExternalSubtitle(
                index = s.index,
                url = CastUrls.subtitle(base, s.deliveryUrl?.takeIf { u -> u.contains(".vtt", true) }, itemId.toString(), msId, s.index, token),
                mimeType = "text/vtt",
                language = s.language,
                label = s.displayTitle ?: s.title ?: s.language ?: tr("Ondertitel ${s.index}", "Subtitle ${s.index}"),
                isDefault = true,
                isForced = s.isForced,
            )
        }

        PlaybackPlan(
            itemId = itemId,
            mediaSourceId = msId,
            playSessionId = playSessionId,
            method = method,
            url = url,
            isHls = isHls,
            headers = emptyMap(),
            source = source,
            transcodeReasons = TranscodeReasons.parseFromUrl(source.transcodingUrl),
            audioStreams = streams.filter { it.type == MediaStreamType.AUDIO }.map { it.toInfo() },
            subtitleStreams = subs.map { it.toInfo() },
            audioIndex = audioIndex ?: source.defaultAudioStreamIndex,
            subtitleIndex = sub,
            subtitleDelivery = delivery,
            externalSubtitles = listOfNotNull(external),
            forcedTranscode = forceTranscode,
            capabilities = if (modern) CastProfileBuilder.modernCapabilities else CastProfileBuilder.capabilities,
            settings = settings,
            quality = quality,
            engineNote = if (modern) "Chromecast (4K/HEVC)" else "Chromecast",
        )
    }

    /** MIME-type voor de Chromecast bij dit plan. */
    fun mimeType(plan: PlaybackPlan): String = CastUrls.mimeType(plan.source.container, plan.isHls)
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
