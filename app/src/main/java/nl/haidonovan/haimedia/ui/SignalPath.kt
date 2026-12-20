package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.player.PlaybackPrefs
import nl.haidonovan.haimedia.ui.diepte.Waterline
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaStreamType

/**
 * Voorproefje van het signaalpad op de detailpagina: "Verwacht: direct afspelen ✓".
 * Bewust een eenvoudige inschatting op basis van de media-info + decoders van dit toestel
 * (de echte beslissing neemt PlaybackRepository/de server pas bij afspelen).
 */
data class Expectation(val direct: Boolean, val source: String, val verdict: String)

object ExpectedPlayback {
    private val containers = setOf("mkv", "matroska", "webm", "mp4", "m4v", "mov", "ts", "mpegts", "m2ts", "avi", "ogg", "flv", "3gp")
    private val mimeOf = mapOf(
        "h264" to "video/avc", "avc" to "video/avc", "hevc" to "video/hevc", "h265" to "video/hevc",
        "vp9" to "video/x-vnd.on2.vp9", "vp8" to "video/x-vnd.on2.vp8", "av1" to "video/av01",
        "mpeg2video" to "video/mpeg2", "mpeg4" to "video/mp4v-es", "h263" to "video/3gpp", "vc1" to "video/wvc1",
    )
    private val decoderCache = HashMap<String, Boolean>()

    /** Is er een decoder voor dit mime-type (en bij 10-bit HEVC: Main10)? */
    @Synchronized
    private fun canDecode(mime: String, tenBit: Boolean): Boolean = decoderCache.getOrPut("$mime/$tenBit") {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(mime, true) } && (!tenBit || mime != "video/hevc" ||
                    info.getCapabilitiesForType(mime).profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                        it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 })
            }
        }.getOrDefault(true)
    }

    fun of(item: BaseItemDto, maxBitrate: Int?): Expectation? {
        val src = item.mediaSources?.firstOrNull() ?: return null
        val streams = src.mediaStreams ?: item.mediaStreams ?: return null
        val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
        val audio = streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.isDefault } ?: streams.firstOrNull { it.type == MediaStreamType.AUDIO }
        val container = src.container?.lowercase()?.split(',')?.firstOrNull()
        val tenBit = (video?.bitDepth ?: 8) >= 10
        val sourceText = listOfNotNull(
            container?.uppercase(),
            video?.codec?.uppercase()?.let { if (tenBit) "$it 10-bit" else it },
            audio?.let { a -> listOfNotNull(a.codec?.uppercase(), a.channelLayout).joinToString(" ") }?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")

        val reason: String? = when {
            container != null && container !in containers -> tr("container ${container.uppercase()} → server pakt om", "container ${container.uppercase()} → server remuxes")
            video?.codec != null && mimeOf[video.codec!!.lowercase()]?.let { canDecode(it, tenBit) } == false ->
                tr("geen decoder voor ${video.codec!!.uppercase()}${if (tenBit) " 10-bit" else ""} → server zet om", "no decoder for ${video.codec!!.uppercase()}${if (tenBit) " 10-bit" else ""} → server converts")
            video?.codec != null && mimeOf[video.codec!!.lowercase()] == null -> tr("onbekende video (${video.codec}) → server zet om", "unknown video (${video.codec}) → server converts")
            maxBitrate != null && (src.bitrate ?: 0) > maxBitrate -> tr("boven je limiet van ${maxBitrate / 1_000_000} Mbit/s → server zet om", "above your ${maxBitrate / 1_000_000} Mbit/s limit → server converts")
            else -> null
        }
        return Expectation(reason == null, sourceText, if (reason == null) tr("Verwacht: direct afspelen ✓", "Expected: direct play ✓") else tr("Verwacht: $reason", "Expected: $reason"))
    }
}

/** Kleine signaalpadregel: bron ~~~ dit toestel, met het oordeel eronder. */
@Composable
fun SignalPathPreview(item: BaseItemDto, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val prefs = remember { PlaybackPrefs(ctx) }
    val settings by prefs.settings.collectAsState(initial = null)
    val exp = remember(item.id, item.mediaSources, settings?.maxBitrate) { ExpectedPlayback.of(item, settings?.maxBitrate) } ?: return
    val color = if (exp.direct) HaiColors.Biolicht else HaiColors.Koraal
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = tr("${exp.verdict}. Bron: ${exp.source}", "${exp.verdict}. Source: ${exp.source}") },
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(exp.source, style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel, maxLines = 1)
            Waterline(1f, Modifier.width(48.dp), height = 8.dp, amplitude = 1.5.dp, wavelength = 12.dp, played = color)
            Text(tr("dit toestel", "this device"), style = MaterialTheme.typography.labelSmall, color = HaiColors.Nevel, maxLines = 1)
        }
        Text(exp.verdict, style = MaterialTheme.typography.labelSmall, color = color)
    }
}
