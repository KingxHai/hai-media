package nl.haidonovan.haimedia.player

import nl.haidonovan.haimedia.i18n.tr

import android.media.MediaCodecList
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import nl.haidonovan.haimedia.data.PlaybackPlan
import nl.haidonovan.haimedia.player.osd.SignalPath
import org.jellyfin.sdk.model.api.HardwareAccelerationType
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.TranscodingInfo

/** Wat de speler op dit moment doet (voor het "Afspeelinfo"-paneel). */
data class RuntimeStats(
    val videoFormat: Format? = null,
    val audioFormat: Format? = null,
    val videoDecoder: String? = null,
    val audioDecoder: String? = null,
    /** C.ENCODING_* van de AudioTrack; niet-PCM = passthrough. */
    val audioOutputEncoding: Int? = null,
    val droppedFrames: Int = 0,
    val bufferedMs: Long = 0,
    val transcoding: TranscodingInfo? = null,
    val engine: PlayerEngine = PlayerEngine.MEDIA3,
    /** Live info van mpv (alleen als mpv speelt). */
    val mpv: nl.haidonovan.haimedia.player.mpv.MpvPlayer.Stats? = null,
    /** Bufferdoel van deze sessie ([BufferPolicy]). */
    val buffer: BufferTarget? = null,
)

/** Maakt de tekst voor het "Afspeelinfo / stats for nerds"-paneel. */
@OptIn(UnstableApi::class)
object PlaybackStats {

    fun methodLabel(plan: PlaybackPlan): String = when (plan.method) {
        PlayMethod.DIRECT_PLAY -> tr("Direct afspelen (origineel bestand)", "Direct play (original file)")
        PlayMethod.DIRECT_STREAM -> tr("Direct streamen (remux)", "Direct stream (remux)")
        PlayMethod.TRANSCODE -> when {
            TranscodeReasons.isRemuxOnly(plan.transcodeReasons) -> tr("Remux via server (beeld en geluid gekopieerd)", "Remux via server (video and audio copied)")
            TranscodeReasons.isAudioOnly(plan.transcodeReasons) -> tr("Transcoderen (alleen audio)", "Transcoding (audio only)")
            else -> tr("Transcoderen", "Transcoding")
        }
    } + if (plan.forcedTranscode) tr(" · terugval na fout", " · fallback after error") else ""

    fun build(plan: PlaybackPlan?, rt: RuntimeStats): String = buildString {
        if (plan == null) {
            appendLine(tr("Lokaal bestand", "Local file"))
        } else {
            appendLine(tr("Speler    ${engineLine(plan)}", "Player    ${engineLine(plan)}"))
            appendLine(tr("Methode   ${methodLabel(plan)}", "Method    ${methodLabel(plan)}"))
            appendLine(tr("Kwaliteit ${qualityLine(plan)}", "Quality   ${qualityLine(plan)}"))
            val src = plan.source
            val video = src.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }
            val audio = src.mediaStreams?.firstOrNull { it.index == plan.audioIndex }
                ?: src.mediaStreams?.firstOrNull { it.type == MediaStreamType.AUDIO }
            val outContainer = if (plan.method == PlayMethod.DIRECT_PLAY) src.container else
                (src.transcodingContainer ?: rt.transcoding?.container ?: "?") + if (plan.isHls) " (HLS)" else ""
            appendLine("Container ${src.container ?: "?"} → $outContainer")
            if (video != null) {
                val srcV = listOfNotNull(
                    video.codec, video.profile, video.width?.let { "${it}×${video.height}" },
                    video.videoRangeType?.serialName?.takeIf { it != "SDR" && it != "Unknown" },
                    video.realFrameRate?.let { "%.3g fps".format(it) },
                ).joinToString(" ")
                val outV = rt.mpv?.let { m -> listOfNotNull(m.videoCodec, m.pixelFormat, if (m.width > 0) "${m.width}×${m.height}" else null).joinToString(" ").ifBlank { null } }
                    ?: rt.videoFormat?.let { f -> listOfNotNull(shortMime(f.sampleMimeType), f.codecs, if (f.width > 0) "${f.width}×${f.height}" else null).joinToString(" ") }
                    ?: rt.transcoding?.videoCodec ?: "—"
                appendLine("Video     $srcV")
                appendLine("       →  $outV" + (if (rt.transcoding?.isVideoDirect == true) tr(" (kopie)", " (copy)") else "") +
                    (if (dvConverted(video.dvProfile, rt.videoFormat)) tr(" · DV7 → DV8.1 in de app", " · DV7 → DV8.1 in the app") else ""))
            }
            if (audio != null) {
                val srcA = listOfNotNull(audio.codec, audio.channelLayout ?: audio.channels?.let { "${it}ch" }, audio.language).joinToString(" ")
                val outA = rt.mpv?.let { m -> listOfNotNull(m.audioCodec, m.audioChannels?.let { "${it}ch" }).joinToString(" ").ifBlank { null } }
                    ?: rt.audioFormat?.let { f -> listOfNotNull(shortMime(f.sampleMimeType), if (f.channelCount > 0) "${f.channelCount}ch" else null, if (f.sampleRate > 0) "${f.sampleRate / 1000.0} kHz" else null).joinToString(" ") }
                    ?: rt.transcoding?.audioCodec ?: "—"
                appendLine("Audio     $srcA")
                appendLine("       →  $outA" + if (rt.transcoding?.isAudioDirect == true) tr(" (kopie)", " (copy)") else "")
            }
            val subs = plan.subtitleIndex?.let { i -> plan.subtitleStreams.firstOrNull { it.index == i } }
            appendLine(tr("Ondertit. ", "Subtitles ") + (subs?.let { "${it.title ?: it.codec} · ${deliveryLabel(plan)}" } ?: tr("uit", "off")))
            appendLine(tr("Bitrate   bron ${mbps(src.bitrate)}", "Bitrate   source ${mbps(src.bitrate)}") + (rt.transcoding?.bitrate?.let { " → stream ${mbps(it)}" } ?: ""))
            rt.transcoding?.let { t ->
                val hw = t.hardwareAccelerationType?.takeIf { it != HardwareAccelerationType.NONE }?.serialName ?: "software"
                appendLine("Server    encoder $hw" +
                    (t.framerate?.let { " · %.0f fps".format(it) } ?: "") +
                    (t.completionPercentage?.let { " · %.0f%%".format(it) } ?: ""))
            }
        }
        if (rt.engine == PlayerEngine.MPV) {
            appendLine("Decoder   video ${mpvDecoderLabel(rt.mpv)}")
            appendLine("          audio ${rt.mpv?.audioCodec?.let { "$it · FFmpeg (mpv)" } ?: "—"}")
        } else {
            appendLine("Decoder   video ${decoderLabel(rt.videoDecoder)}")
            appendLine("          audio ${audioDecoderLabel(rt)}")
        }
        appendLine(tr("Gemist    ${rt.droppedFrames} frames · buffer ${"%.1f".format(rt.bufferedMs / 1000.0)} s", "Dropped   ${rt.droppedFrames} frames · buffer ${"%.1f".format(rt.bufferedMs / 1000.0)} s"))
        rt.buffer?.let { appendLine(tr("Buffer    ${it.describe()}", "Buffer    ${it.describe()}")) }
        if (plan != null && plan.engine == PlayerEngine.MPV && plan.media3Reasons.isNotEmpty()) {
            appendLine()
            appendLine(tr("Waarom mpv:", "Why mpv:"))
            appendLine(tr("• Met Media3 zou de server moeten omzetten; mpv speelt het origineel direct.", "• With Media3 the server would have to convert; mpv plays the original directly."))
            TranscodeReasons.explainAll(plan.media3Reasons).forEach { appendLine("• ${it.text}") }
        }
        val qualityWhy = plan?.let { qualityReason(it) }
        if (plan != null && (plan.transcodeReasons.isNotEmpty() || qualityWhy != null)) {
            appendLine()
            appendLine(tr("Waarom omzetten:", "Why converting:"))
            qualityWhy?.let { appendLine("• $it") }
            // Bitrate-/resolutieredenen zijn bij een gekozen kwaliteit al uitgelegd.
            val shown = if (qualityWhy != null) plan.transcodeReasons.filterNot { it in QUALITY_REASONS } else plan.transcodeReasons
            TranscodeReasons.explainAll(shown).forEach { e ->
                appendLine("• ${e.text}")
                e.tip?.let { appendLine("  Tip: $it") }
            }
        } else if (plan?.forcedTranscode == true) {
            appendLine()
            appendLine(tr("Waarom omzetten: direct afspelen gaf een decoder- of formaatfout.", "Why converting: direct play hit a decoder or format error."))
        }
    }.trimEnd()

    private val QUALITY_REASONS = setOf(
        org.jellyfin.sdk.model.api.TranscodeReason.CONTAINER_BITRATE_EXCEEDS_LIMIT,
        org.jellyfin.sdk.model.api.TranscodeReason.VIDEO_BITRATE_NOT_SUPPORTED,
        org.jellyfin.sdk.model.api.TranscodeReason.VIDEO_RESOLUTION_NOT_SUPPORTED,
    )

    fun engineLine(plan: PlaybackPlan): String = plan.engine.label + (plan.engineNote?.let { " · $it" } ?: "")

    /** mpv: hardware (MediaCodec via `hwdec-current`) of software (FFmpeg). */
    fun mpvDecoderLabel(m: nl.haidonovan.haimedia.player.mpv.MpvPlayer.Stats?): String = when (m?.hardware) {
        null -> "—"
        true -> "${m.videoCodec ?: "?"} · hardware (${m.hwdec})"
        false -> "${m.videoCodec ?: "?"} · software (FFmpeg)"
    }

    fun qualityLine(plan: PlaybackPlan): String = plan.quality.fullLabel + when {
        plan.onMobileData -> tr(" (standaard mobiel)", " (mobile default)")
        else -> ""
    }

    /** Uitleg als de server omzet omdat de gekozen kwaliteit lager is dan de bron; anders null. */
    fun qualityReason(plan: PlaybackPlan): String? {
        if (!plan.isTranscoding || !plan.qualityLimited) return null
        val chose = tr("Je koos ${plan.quality.label}", "You chose ${plan.quality.label}") + (if (plan.onMobileData) tr(" (standaard op mobiele data)", " (default on mobile data)") else "")
        val onlyQuality = plan.transcodeReasons.all { it in QUALITY_REASONS } && !plan.forcedTranscode
        return if (onlyQuality) tr("$chose; kies Origineel om direct af te spelen.", "$chose; choose Original to play directly.")
        else tr("$chose, dus zet de server om naar die kwaliteit.", "$chose, so the server converts to that quality.")
    }

    /** Invoer voor het signaalpad uit het plan en wat de speler nu doet. */
    fun signalInput(plan: PlaybackPlan?, rt: RuntimeStats): SignalPath.SignalInput {
        val vf = rt.videoFormat
        val af = rt.audioFormat
        val enc = rt.audioOutputEncoding
        val passthrough = enc != null && enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT && enc != C.ENCODING_PCM_24BIT &&
            enc != C.ENCODING_PCM_32BIT && enc != C.ENCODING_PCM_8BIT && enc != C.ENCODING_INVALID && enc != Format.NO_VALUE
        val audioOut = when {
            passthrough -> SignalPath.AudioOut.PASSTHROUGH
            rt.engine == PlayerEngine.MPV && rt.mpv?.audioCodec != null -> SignalPath.AudioOut.FFMPEG
            rt.audioDecoder?.contains("ffmpeg", ignoreCase = true) == true -> SignalPath.AudioOut.FFMPEG
            rt.audioDecoder != null -> SignalPath.AudioOut.DECODER
            else -> SignalPath.AudioOut.UNKNOWN
        }
        val mp = rt.mpv
        val fps = vf?.frameRate?.takeIf { it > 0f } ?: mp?.fps?.toFloat()?.takeIf { it > 0f }
        val engineLabel = if (rt.engine == PlayerEngine.MPV) "MPV" else null
        val decoder = when (mp?.hardware) { true -> "HW"; false -> "SW"; null -> null }
        if (plan == null) {
            return SignalPath.SignalInput(
                method = SignalPath.Method.LOCAL,
                videoCodec = shortMime(vf?.sampleMimeType), videoWidth = vf?.width?.takeIf { it > 0 }, videoHeight = vf?.height?.takeIf { it > 0 },
                fps = fps, audioCodec = shortMime(af?.sampleMimeType), audioChannels = af?.channelCount?.takeIf { it > 0 }, audioOut = audioOut,
            )
        }
        val src = plan.source
        val video = src.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }
        val audio = src.mediaStreams?.firstOrNull { it.index == plan.audioIndex }
            ?: src.mediaStreams?.firstOrNull { it.type == MediaStreamType.AUDIO }
        val r = plan.transcodeReasons
        val method = when (plan.method) {
            PlayMethod.DIRECT_PLAY -> SignalPath.Method.DIRECT
            PlayMethod.DIRECT_STREAM -> SignalPath.Method.REMUX
            PlayMethod.TRANSCODE -> if (TranscodeReasons.isRemuxOnly(r)) SignalPath.Method.REMUX else SignalPath.Method.TRANSCODE
        }
        val t = rt.transcoding
        val isT = method == SignalPath.Method.TRANSCODE
        val videoT = isT && (t?.isVideoDirect?.not() ?: !TranscodeReasons.isAudioOnly(r))
        val audioT = isT && (t?.isAudioDirect?.not() ?: (TranscodeReasons.isAudioOnly(r) || r.any { it.name.startsWith("AUDIO_") }))
        return SignalPath.SignalInput(
            method = method,
            videoCodec = video?.codec,
            bitDepth = video?.bitDepth,
            rangeType = video?.videoRangeType?.serialName,
            dvProfile = video?.dvProfile,
            dvConverted = dvConverted(video?.dvProfile, vf),
            videoWidth = vf?.width?.takeIf { it > 0 } ?: mp?.width?.takeIf { it > 0 } ?: video?.width,
            videoHeight = vf?.height?.takeIf { it > 0 } ?: mp?.height?.takeIf { it > 0 } ?: video?.height,
            fps = fps ?: video?.realFrameRate,
            videoTranscoded = videoT,
            outVideoCodec = t?.videoCodec ?: shortMime(vf?.sampleMimeType),
            audioCodec = audio?.codec,
            audioChannels = audio?.channels,
            audioTranscoded = audioT,
            outAudioCodec = t?.audioCodec ?: shortMime(af?.sampleMimeType),
            audioOut = audioOut,
            quality = plan.quality.fullLabel,
            qualityLimited = plan.qualityLimited,
            engine = engineLabel,
            decoder = decoder,
        )
    }

    private fun deliveryLabel(plan: PlaybackPlan): String = when (plan.subtitleDelivery[plan.subtitleIndex]) {
        org.jellyfin.sdk.model.api.SubtitleDeliveryMethod.ENCODE -> tr("ingebrand door server", "burned in by server")
        org.jellyfin.sdk.model.api.SubtitleDeliveryMethod.EXTERNAL -> tr("los bestand", "separate file")
        org.jellyfin.sdk.model.api.SubtitleDeliveryMethod.HLS -> tr("in HLS", "in HLS")
        else -> tr("in bestand", "in file")
    }

    private fun mbps(bps: Int?) = bps?.let { "%.1f Mbit/s".format(it / 1_000_000.0) } ?: "?"

    private fun shortMime(m: String?) = m?.substringAfter('/')

    /** Bron is DV profiel 7 en de decoder krijgt profiel 8 → de app zet om ([DolbyVisionP7]). */
    fun dvConverted(sourceDvProfile: Int?, playing: Format?): Boolean =
        sourceDvProfile == 7 && playing != null && DolbyVisionP7.profileOf(playing) == 8

    private fun audioDecoderLabel(rt: RuntimeStats): String {
        val enc = rt.audioOutputEncoding
        if (enc != null && enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT && enc != C.ENCODING_PCM_24BIT &&
            enc != C.ENCODING_PCM_32BIT && enc != C.ENCODING_PCM_8BIT && enc != C.ENCODING_INVALID && enc != Format.NO_VALUE
        ) return tr("passthrough (bitstream naar HDMI/receiver)", "passthrough (bitstream to HDMI/receiver)")
        return decoderLabel(rt.audioDecoder)
    }

    fun decoderLabel(name: String?): String {
        if (name.isNullOrBlank()) return "—"
        val n = name.lowercase()
        val kind = when {
            n.contains("ffmpeg") -> "FFmpeg (software)"
            n.startsWith("c2.android.") || n.startsWith("omx.google.") || n.contains(".sw.") -> "software"
            else -> hardwareByName(name)
        }
        return "$name · $kind"
    }

    private val hwCache = HashMap<String, String>()

    private fun hardwareByName(name: String): String = hwCache.getOrPut(name) {
        val info = runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name == name } }.getOrNull()
        when {
            info == null -> "hardware"
            DeviceCapabilityProbe.isHardware(info) -> "hardware"
            else -> "software"
        }
    }
}
