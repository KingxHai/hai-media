package nl.haidonovan.haimedia.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel as PL
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.audio.AudioCapabilities
import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DirectPlayProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.EncodingContext
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.ProfileCondition
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.SubtitleProfile
import org.jellyfin.sdk.model.api.TranscodeSeekInfo
import org.jellyfin.sdk.model.api.TranscodingProfile
import org.jellyfin.sdk.model.api.VideoRangeType

/*
 * Jellyfin-DeviceProfile voor engine 1 (Media3/ExoPlayer), opgebouwd uit wat dít apparaat echt kan.
 *
 * Twee delen:
 * 1. [DeviceCapabilityProbe] (Android): MediaCodecList, Display-HDR, AudioCapabilities (HDMI-passthrough)
 *    en de FFmpeg-audiodecoder → een platte [DeviceCapabilities].
 * 2. [DeviceProfileBuilder.build] (puur Kotlin, unit-getest): [DeviceCapabilities] → [DeviceProfile].
 *
 * Eigen implementatie (GPL-3.0); de officiële Jellyfin-apps zijn alleen als naslag voor het idee gebruikt.
 */

/** Wat één videocodec op dit apparaat kan (alle decoders samen, hardware gaat voor). */
data class VideoCodecCaps(
    /** Jellyfin-codecnaam: h264, hevc, av1, vp9, … */
    val codec: String,
    val hardware: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    /** Jellyfin-profielnamen (lowercase), leeg = geen profielvoorwaarde sturen. */
    val profiles: Set<String> = emptySet(),
    /** Jellyfin-level (h264: 51 = 5.1; hevc: 153 = 5.1), null = onbekend. */
    val maxLevel: Int? = null,
    val tenBit: Boolean = false,
    /** Decoder kan HDR10+-metadata verwerken. */
    val hdr10Plus: Boolean = false,
)

data class HdrCaps(
    val displayHdr10: Boolean = false,
    val displayHlg: Boolean = false,
    val displayHdr10Plus: Boolean = false,
    val displayDolbyVision: Boolean = false,
    /** Dolby Vision-profielen waarvoor een decoder bestaat (5, 7, 8, 9, 10). */
    val dvProfiles: Set<Int> = emptySet(),
    /** DV profiel 7 wordt in de app omgezet naar 8.1 ([DolbyVisionP7]): P7 mag dan direct. */
    val dv7To81: Boolean = false,
)

data class DeviceCapabilities(
    val video: List<VideoCodecCaps>,
    val hdr: HdrCaps,
    /** Jellyfin-audiocodecs die we zelf kunnen decoderen (MediaCodec of FFmpeg). */
    val audioDecode: Set<String>,
    /** Jellyfin-audiocodecs die het apparaat onbewerkt naar HDMI/de receiver kan sturen. */
    val audioPassthrough: Set<String>,
    /** Max kanalen van de audio-uitgang (2 op telefoons, 6/8 op een receiver). */
    val maxAudioChannels: Int,
    val ffmpegAvailable: Boolean,
    /** De ASS/SSA-renderer (libass) is beschikbaar. */
    val libass: Boolean = true,
) {
    fun videoCodec(name: String) = video.firstOrNull { it.codec == name }
}

object DeviceProfileBuilder {

    /** "Geen limiet" — Jellyfin wil een getal; 1 Gbit/s is in de praktijk onbegrensd op LAN. */
    const val UNLIMITED_BITRATE = 1_000_000_000

    /** Containers die Media3 kan demuxen (geen AVI/ISO/M2TS-BDMV: die remuxt de server). */
    val VIDEO_CONTAINERS = listOf("mp4", "m4v", "mov", "3gp", "mkv", "webm", "ts", "mpegts", "flv", "mpeg", "mpg", "ogv", "ogg")
    val AUDIO_CONTAINERS = listOf("mp3", "aac", "m4a", "m4b", "flac", "ogg", "oga", "opus", "wav", "webma", "mka")

    /**
     * @param maxBitrate bits/s, `null` = geen limiet.
     * @param maxWidth/maxHeight resolutielimiet van de gekozen [Quality]; komt in de CodecProfile-voorwaarden,
     *   zodat de server een grotere bron niet direct laat afspelen en bij transcoden MaxWidth/MaxHeight zet.
     */
    fun build(caps: DeviceCapabilities, maxBitrate: Int? = null, maxWidth: Int? = null, maxHeight: Int? = null): DeviceProfile {
        val bitrate = maxBitrate ?: UNLIMITED_BITRATE
        val videoCodecs = caps.video.map { it.codec }.distinct()
        val audioCodecs = (caps.audioDecode + caps.audioPassthrough).toSortedSet(compareBy({ audioOrder(it) }, { it })).toList()

        val directPlay = buildList {
            if (videoCodecs.isNotEmpty()) add(
                DirectPlayProfile(
                    container = VIDEO_CONTAINERS.joinToString(","),
                    type = DlnaProfileType.VIDEO,
                    videoCodec = videoCodecs.joinToString(","),
                    audioCodec = audioCodecs.joinToString(","),
                )
            )
            add(
                DirectPlayProfile(
                    container = AUDIO_CONTAINERS.joinToString(","),
                    type = DlnaProfileType.AUDIO,
                    audioCodec = audioCodecs.joinToString(","),
                )
            )
        }

        // HLS (fMP4-segmenten). Codecs die de server mag kopiëren (remux) of naar mag transcoderen:
        // h264 eerst (elke server kan dat snel), hevc alleen als we het in hardware decoderen.
        val hlsVideo = buildList {
            add("h264")
            if (caps.videoCodec("hevc")?.hardware == true) add("hevc")
            if (caps.videoCodec("av1")?.hardware == true) add("av1")
        }
        val hlsAudio = listOf("aac", "mp3", "ac3", "eac3", "opus", "flac")
            .filter { it == "aac" || it in caps.audioDecode || it in caps.audioPassthrough }
        val maxChannels = caps.maxAudioChannels.coerceIn(2, 8)
        val transcoding = listOf(
            TranscodingProfile(
                container = "mp4",
                type = DlnaProfileType.VIDEO,
                videoCodec = hlsVideo.joinToString(","),
                audioCodec = hlsAudio.joinToString(","),
                protocol = MediaStreamProtocol.HLS,
                estimateContentLength = false,
                enableMpegtsM2TsMode = false,
                transcodeSeekInfo = TranscodeSeekInfo.AUTO,
                copyTimestamps = false,
                context = EncodingContext.STREAMING,
                enableSubtitlesInManifest = false,
                maxAudioChannels = maxChannels.toString(),
                minSegments = 1,
                segmentLength = 0,
                breakOnNonKeyFrames = false,
                conditions = emptyList(),
                enableAudioVbrEncoding = true,
            ),
            TranscodingProfile(
                container = "mp3",
                type = DlnaProfileType.AUDIO,
                videoCodec = "",
                audioCodec = "mp3",
                protocol = MediaStreamProtocol.HTTP,
                estimateContentLength = false,
                enableMpegtsM2TsMode = false,
                transcodeSeekInfo = TranscodeSeekInfo.AUTO,
                copyTimestamps = false,
                context = EncodingContext.STREAMING,
                enableSubtitlesInManifest = false,
                maxAudioChannels = "2",
                minSegments = 0,
                segmentLength = 0,
                breakOnNonKeyFrames = false,
                conditions = emptyList(),
                enableAudioVbrEncoding = true,
            ),
        )

        val codecProfiles = caps.video.map { v ->
            CodecProfile(
                type = CodecType.VIDEO,
                codec = v.codec,
                conditions = videoConditions(v, caps.hdr, maxWidth, maxHeight),
                applyConditions = emptyList(),
            )
        }

        return DeviceProfile(
            name = "Hai Media (Media3)",
            maxStreamingBitrate = bitrate,
            maxStaticBitrate = bitrate,
            musicStreamingTranscodingBitrate = 320_000,
            maxStaticMusicBitrate = bitrate,
            directPlayProfiles = directPlay,
            transcodingProfiles = transcoding,
            containerProfiles = emptyList(),
            codecProfiles = codecProfiles,
            subtitleProfiles = subtitleProfiles(caps.libass),
        )
    }

    internal fun videoConditions(v: VideoCodecCaps, hdr: HdrCaps, maxWidth: Int? = null, maxHeight: Int? = null): List<ProfileCondition> = buildList {
        val w = maxWidth?.let { minOf(it, v.maxWidth) } ?: v.maxWidth
        val h = maxHeight?.let { minOf(it, v.maxHeight) } ?: v.maxHeight
        add(cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.WIDTH, w.toString()))
        add(cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.HEIGHT, h.toString()))
        add(cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.VIDEO_BIT_DEPTH, if (v.tenBit) "10" else "8"))
        if (v.profiles.isNotEmpty()) {
            add(cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_PROFILE, v.profiles.sorted().joinToString("|")))
        }
        v.maxLevel?.let { add(cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.VIDEO_LEVEL, it.toString())) }
        if (v.codec in HDR_CAPABLE_CODECS) {
            add(cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_RANGE_TYPE,
                allowedRangeTypes(v, hdr).joinToString("|") { it.serialName }))
        }
    }

    private val HDR_CAPABLE_CODECS = setOf("hevc", "av1", "vp9", "h264")

    /**
     * Welke dynamische bereiken direct mogen.
     * - HDR10/HLG/HDR10+: als de decoder 10-bit kan. Zonder HDR-scherm mapt Android/de SoC zelf naar SDR;
     *   dat is beter dan een zware tone-mapping-transcode op de server.
     * - DV met een HDR10/HLG/SDR-basislaag (profiel 8.x, 10.x): mag altijd als die basis mag — zonder
     *   DV-decoder speelt Media3 de basislaag af.
     * - DV profiel 5 (geen basislaag) en profiel 7 (dual layer): alleen met een DV-decoder voor dat profiel,
     *   anders kleuren paars/groen of zwart beeld → laat de server het oplossen.
     * - Profiel 7 ook als de app het zelf naar 8.1 omzet ([HdrCaps.dv7To81]: P8-decoder + instelling aan).
     */
    internal fun allowedRangeTypes(v: VideoCodecCaps, hdr: HdrCaps): List<VideoRangeType> = buildList {
        add(VideoRangeType.SDR)
        add(VideoRangeType.UNKNOWN)
        if (v.codec == "h264") return@buildList
        if (v.tenBit) {
            add(VideoRangeType.HDR10); add(VideoRangeType.HLG); add(VideoRangeType.HDR10_PLUS)
            add(VideoRangeType.DOVI_WITH_HDR10); add(VideoRangeType.DOVI_WITH_HLG)
            add(VideoRangeType.DOVI_WITH_HDR10_PLUS)
        }
        add(VideoRangeType.DOVI_WITH_SDR)
        if (v.codec == "hevc" && 5 in hdr.dvProfiles) add(VideoRangeType.DOVI)
        if (v.codec == "av1" && 10 in hdr.dvProfiles) add(VideoRangeType.DOVI)
        if (v.codec == "hevc" && (7 in hdr.dvProfiles || hdr.dv7To81)) {
            add(VideoRangeType.DOVI_WITH_EL); add(VideoRangeType.DOVI_WITH_ELHDR10_PLUS)
        }
    }.distinct()

    internal fun subtitleProfiles(libass: Boolean): List<SubtitleProfile> = buildList {
        fun sub(format: String, vararg methods: SubtitleDeliveryMethod) =
            methods.forEach { add(SubtitleProfile(format = format, method = it)) }
        val e = SubtitleDeliveryMethod.EMBED
        val x = SubtitleDeliveryMethod.EXTERNAL
        // Tekst: in de container én als los bestand (bij transcode haalt de server ze los op).
        sub("srt", e, x); sub("subrip", e, x)
        sub("vtt", e, x); sub("webvtt", e, x)
        sub("ttml", e, x)
        sub("mov_text", e); sub("tx3g", e)
        // ASS/SSA: Media3 kan het zelf (beperkt), libass rendert de volledige opmaak.
        sub("ass", e, x); sub("ssa", e, x)
        // Beeld-ondertitels: Media3 rendert ze in de container (MKV/MP4/TS). Nooit inbranden bij direct play.
        sub("pgssub", e); sub("pgs", e)
        sub("dvdsub", e); sub("vobsub", e)
        sub("dvbsub", e)
    }

    private fun audioOrder(codec: String) = AUDIO_PRIORITY.indexOf(codec).let { if (it < 0) 999 else it }
    private val AUDIO_PRIORITY = listOf("aac", "mp3", "ac3", "eac3", "opus", "flac", "vorbis", "alac", "dts", "truehd", "mp2", "pcm_s16le", "pcm_s24le")

    private fun cond(type: ProfileConditionType, prop: ProfileConditionValue, value: String) =
        ProfileCondition(condition = type, property = prop, value = value, isRequired = false)
}

/** Leest de mogelijkheden van het apparaat uit. Het resultaat wordt per proces gecachet (de probe kost ~50 ms). */
@OptIn(UnstableApi::class)
object DeviceCapabilityProbe {

    @Volatile private var cachedVideo: Pair<List<VideoCodecCaps>, Set<Int>>? = null

    /** Dolby Vision-profielen waarvoor dit apparaat een decoder heeft (gecachet, zoals [probe]). */
    fun dvDecoderProfiles(): Set<Int> = (cachedVideo ?: probeVideo().also { cachedVideo = it }).second

    fun probe(context: Context, passthroughEnabled: Boolean): DeviceCapabilities {
        val (video, dvProfiles) = cachedVideo ?: probeVideo().also { cachedVideo = it }
        val ffmpeg = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
        val audioCaps = runCatching {
            AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
        }.getOrDefault(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)

        val decode = mutableSetOf<String>()
        val decoderMimes = allDecoderMimes()
        for ((jf, mimes) in AUDIO_MIMES) {
            if (mimes.any { it in decoderMimes }) decode += jf
            if (ffmpeg && mimes.any { m -> runCatching { FfmpegLibrary.supportsFormat(m) }.getOrDefault(false) }) decode += jf
        }
        decode += listOf("pcm_s16le", "pcm_s24le", "pcm_u8") // raw PCM kan altijd

        val passthrough = mutableSetOf<String>()
        if (passthroughEnabled) {
            if (audioCaps.supportsEncoding(C.ENCODING_AC3)) passthrough += "ac3"
            if (audioCaps.supportsEncoding(C.ENCODING_E_AC3) || audioCaps.supportsEncoding(C.ENCODING_E_AC3_JOC)) passthrough += "eac3"
            if (audioCaps.supportsEncoding(C.ENCODING_DTS) || audioCaps.supportsEncoding(C.ENCODING_DTS_HD)) passthrough += "dts"
            if (audioCaps.supportsEncoding(C.ENCODING_DOLBY_TRUEHD)) passthrough += "truehd"
        }

        return DeviceCapabilities(
            video = video,
            hdr = probeHdr(context, dvProfiles),
            audioDecode = decode,
            audioPassthrough = passthrough,
            maxAudioChannels = if (passthrough.isNotEmpty()) maxOf(6, audioCaps.maxChannelCount) else maxOf(2, audioCaps.maxChannelCount),
            ffmpegAvailable = ffmpeg,
        )
    }

    private val AUDIO_MIMES: Map<String, List<String>> = mapOf(
        "aac" to listOf("audio/mp4a-latm"),
        "mp3" to listOf("audio/mpeg"),
        "mp2" to listOf("audio/mpeg-L2"),
        "opus" to listOf("audio/opus"),
        "vorbis" to listOf("audio/vorbis"),
        "flac" to listOf("audio/flac"),
        "alac" to listOf("audio/alac"),
        "ac3" to listOf("audio/ac3"),
        "eac3" to listOf("audio/eac3", "audio/eac3-joc"),
        "dts" to listOf("audio/vnd.dts", "audio/vnd.dts.hd"),
        "truehd" to listOf("audio/true-hd"),
        "pcm_alaw" to listOf("audio/g711-alaw"),
        "pcm_mulaw" to listOf("audio/g711-mlaw"),
    )

    private fun decoders(): List<MediaCodecInfo> =
        runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }.getOrDefault(emptyList())

    private fun allDecoderMimes(): Set<String> =
        decoders().flatMap { it.supportedTypes.map(String::lowercase) }.toSet()

    private data class VideoSpec(val codec: String, val mime: String)

    private val VIDEO_SPECS = listOf(
        VideoSpec("h264", "video/avc"),
        VideoSpec("hevc", "video/hevc"),
        VideoSpec("av1", "video/av01"),
        VideoSpec("vp9", "video/x-vnd.on2.vp9"),
        VideoSpec("vp8", "video/x-vnd.on2.vp8"),
        VideoSpec("mpeg2video", "video/mpeg2"),
        VideoSpec("mpeg4", "video/mp4v-es"),
        VideoSpec("h263", "video/3gpp"),
        VideoSpec("vc1", "video/wvc1"),
        VideoSpec("vvc", "video/vvc"),
    )

    private fun probeVideo(): Pair<List<VideoCodecCaps>, Set<Int>> {
        val all = decoders()
        val result = mutableListOf<VideoCodecCaps>()
        for (spec in VIDEO_SPECS) {
            val infos = all.filter { info -> info.supportedTypes.any { it.equals(spec.mime, true) } }
            if (infos.isEmpty()) continue
            val hw = infos.filter { isHardware(it) }
            // Met een hardwaredecoder tellen alleen die mee; software alleen tot 1080p.
            val use = hw.ifEmpty { infos }
            var maxW = 0; var maxH = 0
            val profiles = mutableSetOf<String>()
            var maxLevel: Int? = null
            var tenBit = false
            var hdr10Plus = false
            for (info in use) {
                val caps = runCatching { info.getCapabilitiesForType(spec.mime) }.getOrNull() ?: continue
                caps.videoCapabilities?.let { vc ->
                    maxW = maxOf(maxW, vc.supportedWidths.upper)
                    maxH = maxOf(maxH, vc.supportedHeights.upper)
                }
                for (pl in caps.profileLevels) {
                    jfProfile(spec.codec, pl.profile)?.let { profiles += it }
                    if (isTenBit(spec.codec, pl.profile)) tenBit = true
                    if (isHdr10Plus(spec.codec, pl.profile)) hdr10Plus = true
                    jfLevel(spec.codec, pl.level)?.let { l -> maxLevel = maxOf(maxLevel ?: 0, l) }
                }
            }
            if (hw.isEmpty()) { maxW = minOf(maxW, 1920); maxH = minOf(maxH, 1088) }
            if (maxW == 0 || maxH == 0) { maxW = 1920; maxH = 1080 }
            if ("baseline" in profiles) profiles += "constrained baseline"
            result += VideoCodecCaps(
                codec = spec.codec,
                hardware = hw.isNotEmpty(),
                maxWidth = maxW,
                maxHeight = maxH,
                profiles = when (spec.codec) {
                    // h264/hevc: profielvoorwaarde sturen; Jellyfin kent "constrained baseline" e.d.
                    "h264", "hevc" -> profiles
                    else -> emptySet()
                },
                maxLevel = if (spec.codec == "h264" || spec.codec == "hevc") maxLevel else null,
                tenBit = tenBit,
                hdr10Plus = hdr10Plus,
            )
        }
        // Dolby Vision-decoders
        val dv = mutableSetOf<Int>()
        all.filter { info -> info.supportedTypes.any { it.equals("video/dolby-vision", true) } }.forEach { info ->
            runCatching { info.getCapabilitiesForType("video/dolby-vision") }.getOrNull()?.profileLevels?.forEach { pl ->
                dvProfileNumber(pl.profile)?.let { dv += it }
            }
        }
        return result to dv
    }

    fun isHardware(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 29) return info.isHardwareAccelerated && !info.isSoftwareOnly
        val n = info.name.lowercase()
        return !(n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.contains(".sw."))
    }

    private fun jfProfile(codec: String, p: Int): String? = when (codec) {
        "h264" -> when (p) {
            PL.AVCProfileBaseline -> "baseline"
            PL.AVCProfileConstrainedBaseline -> "constrained baseline"
            PL.AVCProfileMain -> "main"
            PL.AVCProfileExtended -> "extended"
            PL.AVCProfileHigh, PL.AVCProfileConstrainedHigh -> "high"
            PL.AVCProfileHigh10 -> "high 10"
            else -> null
        }
        "hevc" -> when (p) {
            PL.HEVCProfileMain -> "main"
            PL.HEVCProfileMain10, PL.HEVCProfileMain10HDR10, PL.HEVCProfileMain10HDR10Plus -> "main 10"
            PL.HEVCProfileMainStill -> "main still picture"
            else -> null
        }
        else -> null
    }

    private fun isTenBit(codec: String, p: Int) = when (codec) {
        "h264" -> p == PL.AVCProfileHigh10
        "hevc" -> p == PL.HEVCProfileMain10 || p == PL.HEVCProfileMain10HDR10 || p == PL.HEVCProfileMain10HDR10Plus
        "av1" -> p == PL.AV1ProfileMain10 || p == PL.AV1ProfileMain10HDR10 || p == PL.AV1ProfileMain10HDR10Plus
        "vp9" -> p == PL.VP9Profile2 || p == PL.VP9Profile3 || p == PL.VP9Profile2HDR || p == PL.VP9Profile3HDR ||
            p == PL.VP9Profile2HDR10Plus || p == PL.VP9Profile3HDR10Plus
        else -> false
    }

    private fun isHdr10Plus(codec: String, p: Int) = when (codec) {
        "hevc" -> p == PL.HEVCProfileMain10HDR10Plus
        "av1" -> p == PL.AV1ProfileMain10HDR10Plus
        "vp9" -> p == PL.VP9Profile2HDR10Plus || p == PL.VP9Profile3HDR10Plus
        else -> false
    }

    private val AVC_LEVELS = mapOf(
        PL.AVCLevel1 to 10, PL.AVCLevel1b to 10, PL.AVCLevel11 to 11, PL.AVCLevel12 to 12, PL.AVCLevel13 to 13,
        PL.AVCLevel2 to 20, PL.AVCLevel21 to 21, PL.AVCLevel22 to 22, PL.AVCLevel3 to 30, PL.AVCLevel31 to 31,
        PL.AVCLevel32 to 32, PL.AVCLevel4 to 40, PL.AVCLevel41 to 41, PL.AVCLevel42 to 42, PL.AVCLevel5 to 50,
        PL.AVCLevel51 to 51, PL.AVCLevel52 to 52, PL.AVCLevel6 to 60, PL.AVCLevel61 to 61, PL.AVCLevel62 to 62,
    )

    // Jellyfin/ffprobe: HEVC-level = level × 30 (5.1 → 153)
    private val HEVC_LEVELS = mapOf(
        PL.HEVCMainTierLevel1 to 30, PL.HEVCHighTierLevel1 to 30,
        PL.HEVCMainTierLevel2 to 60, PL.HEVCHighTierLevel2 to 60,
        PL.HEVCMainTierLevel21 to 63, PL.HEVCHighTierLevel21 to 63,
        PL.HEVCMainTierLevel3 to 90, PL.HEVCHighTierLevel3 to 90,
        PL.HEVCMainTierLevel31 to 93, PL.HEVCHighTierLevel31 to 93,
        PL.HEVCMainTierLevel4 to 120, PL.HEVCHighTierLevel4 to 120,
        PL.HEVCMainTierLevel41 to 123, PL.HEVCHighTierLevel41 to 123,
        PL.HEVCMainTierLevel5 to 150, PL.HEVCHighTierLevel5 to 150,
        PL.HEVCMainTierLevel51 to 153, PL.HEVCHighTierLevel51 to 153,
        PL.HEVCMainTierLevel52 to 156, PL.HEVCHighTierLevel52 to 156,
        PL.HEVCMainTierLevel6 to 180, PL.HEVCHighTierLevel6 to 180,
        PL.HEVCMainTierLevel61 to 183, PL.HEVCHighTierLevel61 to 183,
        PL.HEVCMainTierLevel62 to 186, PL.HEVCHighTierLevel62 to 186,
    )

    private fun jfLevel(codec: String, level: Int): Int? = when (codec) {
        "h264" -> AVC_LEVELS[level]
        "hevc" -> HEVC_LEVELS[level]
        else -> null
    }

    private fun dvProfileNumber(p: Int): Int? = when (p) {
        PL.DolbyVisionProfileDvheStn -> 5
        PL.DolbyVisionProfileDvheDtb -> 7
        PL.DolbyVisionProfileDvheSt -> 8
        PL.DolbyVisionProfileDvavSe -> 9
        PL.DolbyVisionProfileDvav110 -> 10
        PL.DolbyVisionProfileDvheDtr -> 4
        else -> null
    }

    @Suppress("DEPRECATION")
    private fun probeHdr(context: Context, dvProfiles: Set<Int>): HdrCaps {
        val display = runCatching {
            (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        }.getOrNull() ?: return HdrCaps(dvProfiles = dvProfiles, dv7To81 = DolbyVisionP7.active(dvProfiles))
        val types: IntArray = runCatching {
            if (Build.VERSION.SDK_INT >= 34) display.mode.supportedHdrTypes
            else display.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
        }.getOrDefault(IntArray(0))
        return HdrCaps(
            displayHdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in types,
            displayHlg = Display.HdrCapabilities.HDR_TYPE_HLG in types,
            displayHdr10Plus = Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in types,
            displayDolbyVision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in types,
            dvProfiles = dvProfiles,
            dv7To81 = DolbyVisionP7.active(dvProfiles),
        )
    }
}
