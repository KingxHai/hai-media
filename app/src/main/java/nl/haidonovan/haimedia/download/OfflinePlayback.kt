package nl.haidonovan.haimedia.download

import nl.haidonovan.haimedia.data.ChapterMark
import nl.haidonovan.haimedia.data.EpisodeCard
import nl.haidonovan.haimedia.data.ExternalSubtitle
import nl.haidonovan.haimedia.data.PlaybackPlan
import nl.haidonovan.haimedia.data.PlayerMeta
import nl.haidonovan.haimedia.data.StreamDecision
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.player.DeviceCapabilities
import nl.haidonovan.haimedia.player.LanguagePrefs
import nl.haidonovan.haimedia.player.PlaybackSettings
import nl.haidonovan.haimedia.player.PlayerEngine
import nl.haidonovan.haimedia.player.StreamInfo
import nl.haidonovan.haimedia.player.TrackChooser
import nl.haidonovan.haimedia.player.osd.Segment
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.player.osd.SegmentLogic
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.io.File
import java.util.UUID

/**
 * Afspelen van een download zonder PlaybackInfo: een [PlaybackPlan] voor het lokale bestand en een [PlayerMeta]
 * uit het bewaarde item. Puur (geen Android), zodat het unit-getest kan worden.
 */
object OfflinePlayback {

    /** Sporen die in het lokale bestand zitten (plus losse ondertitelbestanden). */
    data class LocalTracks(
        val source: MediaSourceInfo,
        val audio: List<StreamInfo>,
        val subtitles: List<StreamInfo>,
        val delivery: Map<Int, SubtitleDeliveryMethod>,
        val external: List<ExternalSubtitle>,
    )

    fun tracks(entry: DownloadEntry, item: BaseItemDto, dir: File): LocalTracks {
        val src = item.mediaSources?.firstOrNull { it.id == entry.mediaSourceId } ?: item.mediaSources?.firstOrNull()
            ?: error("no media source")
        val streams = src.mediaStreams.orEmpty()
        val downloaded = entry.subtitles.map { it.index }.toSet()
        // Origineel: alles wat in het bestand zit. Omzetting: alleen video + het gekozen audiospoor.
        val inFile: List<MediaStream> = if (entry.quality.isOriginal) streams.filter { !it.isExternal }
        else streams.filter { it.type == MediaStreamType.VIDEO }.take(1) +
            listOfNotNull(streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.index == entry.audioIndex }
                ?: streams.firstOrNull { it.type == MediaStreamType.AUDIO })
        val audio = inFile.filter { it.type == MediaStreamType.AUDIO }.map { it.toInfo() }
        val embeddedSubs = inFile.filter { it.type == MediaStreamType.SUBTITLE && it.index !in downloaded }.map { it.toInfo() }
        val externalSubs = entry.subtitles.map { s ->
            StreamInfo(index = s.index, language = s.language, title = s.label, codec = s.codec, isDefault = s.isDefault, isForced = s.isForced, isExternal = true)
        }
        val external = entry.subtitles.mapNotNull { s ->
            val mime = StreamDecision.subtitleMime(s.codec) ?: return@mapNotNull null
            ExternalSubtitle(s.index, File(dir, s.file).absolutePath, mime, s.language, s.label, s.isDefault, s.isForced)
        }
        val delivery = embeddedSubs.associate { it.index to SubtitleDeliveryMethod.EMBED } +
            externalSubs.associate { it.index to SubtitleDeliveryMethod.EXTERNAL }
        val fileStreams = inFile.filter { it.type != MediaStreamType.SUBTITLE || it.index !in downloaded } +
            streams.filter { it.index in downloaded }
        return LocalTracks(src.copy(mediaStreams = fileStreams, size = entry.totalBytes.takeIf { it > 0 } ?: src.size),
            audio, embeddedSubs + externalSubs, delivery, external)
    }

    /**
     * Plan voor het lokale bestand. [audio]/[subtitle] = expliciete keuze (subtitle −1 = uit); anders kiest
     * [TrackChooser] met [langs] (zonder server: eigen instellingen + seriekeuze).
     */
    fun plan(
        entry: DownloadEntry, item: BaseItemDto, dir: File,
        audio: Int?, subtitle: Int?, langs: LanguagePrefs,
        capabilities: DeviceCapabilities, settings: PlaybackSettings, engine: PlayerEngine,
    ): PlaybackPlan {
        val t = tracks(entry, item, dir)
        val auto = TrackChooser.choose(t.audio, t.subtitles, langs)
        val explicit = audio != null || subtitle != null
        val a = audio?.takeIf { i -> t.audio.any { it.index == i } } ?: if (explicit) t.audio.firstOrNull()?.index else auto.audioIndex
        val s = when {
            subtitle == -1 -> null
            subtitle != null -> subtitle.takeIf { i -> t.subtitles.any { it.index == i } }
            explicit -> null
            else -> auto.subtitleIndex
        }
        return PlaybackPlan(
            itemId = item.id,
            mediaSourceId = entry.mediaSourceId ?: entry.itemId,
            playSessionId = null,
            method = PlayMethod.DIRECT_PLAY,
            url = File(dir, entry.videoFile).absolutePath,
            isHls = false,
            headers = emptyMap(),
            source = t.source,
            transcodeReasons = emptyList(),
            audioStreams = t.audio,
            subtitleStreams = t.subtitles,
            audioIndex = a,
            subtitleIndex = s,
            subtitleDelivery = t.delivery,
            externalSubtitles = t.external,
            forcedTranscode = false,
            capabilities = capabilities,
            settings = settings,
            quality = entry.quality.quality,
            engine = engine,
            engineNote = tr("gedownload", "downloaded"),
        )
    }

    /**
     * Spelerinfo uit het bewaarde item. [siblings] = andere afgeronde downloads (voor afleveringen van dezelfde
     * serie: lijst + volgende aflevering, zodat doorspelen ook offline werkt).
     */
    fun meta(entry: DownloadEntry, item: BaseItemDto, siblings: List<Pair<DownloadEntry, BaseItemDto>>): PlayerMeta {
        val isEpisode = item.type == BaseItemKind.EPISODE
        val episodes = if (isEpisode && item.seriesId != null) {
            (siblings.filter { it.second.seriesId == item.seriesId && it.second.id != item.id } + (entry to item))
                .map { it.second }
                .sortedWith(compareBy<BaseItemDto> { it.parentIndexNumber ?: 0 }.thenBy { it.indexNumber ?: 0 })
                .map { e ->
                    EpisodeCard(
                        id = e.id, title = e.name.orEmpty(), label = episodeLabel(e) ?: "", imageUrl = null,
                        runtimeMs = e.runTimeTicks?.div(10_000),
                        playedFraction = ((e.userData?.playedPercentage ?: 0.0) / 100.0).toFloat(),
                        isCurrent = e.id == item.id, played = e.userData?.played == true, index = e.indexNumber,
                    )
                }
        } else emptyList()
        val idx = episodes.indexOfFirst { it.isCurrent }
        return PlayerMeta(
            itemId = item.id,
            title = (if (isEpisode) item.seriesName else null) ?: item.name.orEmpty(),
            subtitle = if (isEpisode) episodeLabel(item)?.let { l -> item.name?.let { "$l · $it" } ?: l } else item.productionYear?.toString(),
            isEpisode = isEpisode,
            syncKey = (item.seriesId ?: item.id).toString(),
            runtimeMs = item.runTimeTicks?.div(10_000),
            chapters = item.chapters.orEmpty().mapIndexed { i, c ->
                ChapterMark(i, c.name?.takeIf { it.isNotBlank() } ?: tr("Hoofdstuk ${i + 1}", "Chapter ${i + 1}"), c.startPositionTicks / 10_000, null)
            },
            segments = SegmentLogic.clean(entry.segments.mapNotNull { s ->
                val kind = SegmentKind.entries.firstOrNull { it.name == s.kind } ?: return@mapNotNull null
                Segment(kind, s.startMs, s.endMs)
            }),
            trickplay = null,
            nextEpisode = if (idx >= 0) episodes.getOrNull(idx + 1) else null,
            episodes = if (episodes.size > 1) episodes else emptyList(),
            cast = emptyList(),
            played = item.userData?.played == true,
        )
    }

    private fun episodeLabel(item: BaseItemDto): String? {
        val e = item.indexNumber ?: return null
        return item.parentIndexNumber?.let { "S$it E$e" } ?: "E$e"
    }

    /** Item-id als UUID (de store bewaart hem zonder streepjes). */
    fun uuid(itemId: String): UUID? = runCatching { UUID.fromString(DownloadPlanner.dashed(itemId)) }.getOrNull()
}

private fun MediaStream.toInfo() = StreamInfo(
    index = index, language = language, title = displayTitle ?: title, codec = codec, isDefault = isDefault,
    isForced = isForced, isExternal = isExternal, isOriginal = isOriginal, isHearingImpaired = isHearingImpaired, channels = channels,
)
