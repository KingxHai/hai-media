package nl.haidonovan.haimedia.player.cast

import nl.haidonovan.haimedia.player.DeviceCapabilities
import nl.haidonovan.haimedia.player.HdrCaps
import nl.haidonovan.haimedia.player.Quality
import nl.haidonovan.haimedia.player.VideoCodecCaps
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

/*
 * Jellyfin-DeviceProfile voor een Chromecast met de Default Media Receiver (puur Kotlin, unit-getest).
 *
 * Bewust voorzichtig, zodat het op elke Chromecast werkt (ook de oude 1080p-sticks):
 * - direct: MP4 met H.264 (≤ 1080p, level ≤ 4.2, 8-bit SDR) of WebM met VP8/VP9, audio AAC/MP3/Opus/Vorbis stereo;
 * - anders HLS (MPEG-TS) met H.264 + AAC stereo, gemaakt door de server;
 * - ondertitels: tekst als los WebVTT-bestand (de server zet SRT/ASS om), beeldondertitels (PGS e.d.) brandt
 *   de server in.
 * Eigen implementatie (GPL-3.0). Moderne toestellen krijgen eerst [buildModern] (4K/HEVC/HDR, remux i.p.v. omzetten).
 */
object CastProfileBuilder {

    /** Wat de Chromecast zonder risico aankan; ook de bovengrens bij "Origineel". */
    const val MAX_BITRATE = 20_000_000
    const val MAX_WIDTH = 1920
    const val MAX_HEIGHT = 1080
    /** H.264 level 4.2 (Jellyfin-notatie). */
    const val MAX_H264_LEVEL = 42

    val DIRECT_AUDIO_MP4 = listOf("aac", "mp3", "opus")
    val DIRECT_AUDIO_WEBM = listOf("opus", "vorbis")

    /** Bitrate voor de aanvraag: de gekozen kwaliteit, maar nooit boven [MAX_BITRATE]. */
    fun bitrate(q: Quality): Int = q.maxBitrate?.coerceAtMost(MAX_BITRATE) ?: MAX_BITRATE

    fun build(q: Quality = Quality.ORIGINAL): DeviceProfile {
        val bitrate = bitrate(q)
        val maxW = q.maxWidth?.coerceAtMost(MAX_WIDTH) ?: MAX_WIDTH
        val maxH = q.maxHeight?.coerceAtMost(MAX_HEIGHT) ?: MAX_HEIGHT

        val directPlay = listOf(
            DirectPlayProfile(container = "mp4,m4v", type = DlnaProfileType.VIDEO, videoCodec = "h264", audioCodec = DIRECT_AUDIO_MP4.joinToString(",")),
            DirectPlayProfile(container = "webm", type = DlnaProfileType.VIDEO, videoCodec = "vp8,vp9", audioCodec = DIRECT_AUDIO_WEBM.joinToString(",")),
            DirectPlayProfile(container = "mp3", type = DlnaProfileType.AUDIO, audioCodec = "mp3"),
            DirectPlayProfile(container = "m4a,aac", type = DlnaProfileType.AUDIO, audioCodec = "aac"),
        )

        val transcoding = listOf(
            TranscodingProfile(
                container = "ts",
                type = DlnaProfileType.VIDEO,
                videoCodec = "h264",
                audioCodec = "aac",
                protocol = MediaStreamProtocol.HLS,
                estimateContentLength = false,
                enableMpegtsM2TsMode = false,
                transcodeSeekInfo = TranscodeSeekInfo.AUTO,
                copyTimestamps = false,
                context = EncodingContext.STREAMING,
                enableSubtitlesInManifest = false,
                maxAudioChannels = "2",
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

        val sizeConditions = listOf(
            cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.WIDTH, maxW.toString()),
            cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.HEIGHT, maxH.toString()),
            cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.VIDEO_BIT_DEPTH, "8"),
            cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_RANGE_TYPE, "SDR"),
        )
        val codecProfiles = listOf(
            CodecProfile(
                type = CodecType.VIDEO, codec = "h264", applyConditions = emptyList(),
                conditions = sizeConditions + listOf(
                    cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_PROFILE, "high|main|baseline|constrained baseline"),
                    cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.VIDEO_LEVEL, MAX_H264_LEVEL.toString()),
                ),
            ),
            CodecProfile(type = CodecType.VIDEO, codec = "vp8", applyConditions = emptyList(), conditions = sizeConditions),
            CodecProfile(type = CodecType.VIDEO, codec = "vp9", applyConditions = emptyList(), conditions = sizeConditions),
            // Alleen stereo direct; meerkanaals mixt de server naar 2 kanalen.
            CodecProfile(
                type = CodecType.VIDEO_AUDIO, applyConditions = emptyList(),
                conditions = listOf(cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.AUDIO_CHANNELS, "2")),
            ),
        )

        return DeviceProfile(
            name = "Hai Media (Chromecast)",
            maxStreamingBitrate = bitrate,
            maxStaticBitrate = bitrate,
            musicStreamingTranscodingBitrate = 320_000,
            maxStaticMusicBitrate = bitrate,
            directPlayProfiles = directPlay,
            transcodingProfiles = transcoding,
            containerProfiles = emptyList(),
            codecProfiles = codecProfiles,
            // Alleen WebVTT als los bestand: tekstondertitels zet de server om, beeldondertitels brandt hij in.
            subtitleProfiles = listOf(SubtitleProfile(format = "vtt", method = SubtitleDeliveryMethod.EXTERNAL)),
        )
    }

    // --- Modern: eerst proberen (Chromecast with Google TV / Ultra / Google TV Streamer, tv's met Chromecast) ---------

    /** Zoals Jellyfin's eigen Cast-ontvanger (120 Mbit/s); de kwaliteitskeuze en de serverlimiet per gebruiker gelden nog. */
    const val MODERN_MAX_BITRATE = 120_000_000
    const val MODERN_MAX_WIDTH = 3840
    const val MODERN_MAX_HEIGHT = 2160
    /** H.264 level 5.1 (4K). */
    const val MODERN_MAX_H264_LEVEL = 51
    val MODERN_AUDIO_MP4 = listOf("aac", "mp3", "opus", "flac", "ac3", "eac3")
    /** HDR die een modern casttoestel zelf toont; DV alleen met een HDR10/HLG/SDR-basislaag (zonder EL). */
    val MODERN_RANGES = listOf("SDR", "HDR10", "HLG", "HDR10Plus", "DOVIWithHDR10", "DOVIWithHLG", "DOVIWithSDR", "DOVIWithHDR10Plus")

    fun modernBitrate(q: Quality): Int = q.maxBitrate?.coerceAtMost(MODERN_MAX_BITRATE) ?: MODERN_MAX_BITRATE

    /**
     * Optimistisch profiel: 4K HEVC (ook 10-bit HDR10/HLG, DV met HDR10-basislaag) en AC3/E-AC3 direct, en anders
     * HLS met fMP4-segmenten waarin de server HEVC/H.264 kopieert (remux, geen omzetten). Lukt het afspelen niet,
     * dan valt de speler terug op [build] (het voorzichtige profiel); zie PlayerActivity.onCastFailed.
     */
    fun buildModern(q: Quality = Quality.ORIGINAL): DeviceProfile {
        val bitrate = modernBitrate(q)
        val maxW = q.maxWidth?.coerceAtMost(MODERN_MAX_WIDTH) ?: MODERN_MAX_WIDTH
        val maxH = q.maxHeight?.coerceAtMost(MODERN_MAX_HEIGHT) ?: MODERN_MAX_HEIGHT
        val directPlay = listOf(
            DirectPlayProfile(container = "mp4,m4v", type = DlnaProfileType.VIDEO, videoCodec = "h264,hevc", audioCodec = MODERN_AUDIO_MP4.joinToString(",")),
            DirectPlayProfile(container = "webm", type = DlnaProfileType.VIDEO, videoCodec = "vp8,vp9", audioCodec = DIRECT_AUDIO_WEBM.joinToString(",")),
            DirectPlayProfile(container = "mp3", type = DlnaProfileType.AUDIO, audioCodec = "mp3"),
            DirectPlayProfile(container = "m4a,aac", type = DlnaProfileType.AUDIO, audioCodec = "aac"),
        )
        val transcoding = listOf(
            TranscodingProfile(
                // fMP4-HLS: de server kan HEVC (en H.264) dan kopiëren i.p.v. omzetten; omzetten gebeurt naar H.264.
                // Audio alleen AAC stereo: de MSE-speler van de receiver weigert AC-3/E-AC-3/Opus in fMP4 en kent geen
                // AAC 5.1 (zoals jellyfin-chromecast, deviceprofileBuilder.ts). Geluid omzetten is goedkoop.
                container = "mp4", type = DlnaProfileType.VIDEO, videoCodec = "h264,hevc", audioCodec = "aac",
                protocol = MediaStreamProtocol.HLS, estimateContentLength = false, enableMpegtsM2TsMode = false,
                transcodeSeekInfo = TranscodeSeekInfo.AUTO, copyTimestamps = false, context = EncodingContext.STREAMING,
                enableSubtitlesInManifest = false, maxAudioChannels = "2", minSegments = 1, segmentLength = 0,
                breakOnNonKeyFrames = false, conditions = emptyList(), enableAudioVbrEncoding = true,
            ),
            build(q).transcodingProfiles.first { it.type == DlnaProfileType.AUDIO },
        )
        val size = listOf(
            cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.WIDTH, maxW.toString()),
            cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.HEIGHT, maxH.toString()),
        )
        val codecProfiles = listOf(
            CodecProfile(type = CodecType.VIDEO, codec = "h264", applyConditions = emptyList(), conditions = size + listOf(
                cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.VIDEO_BIT_DEPTH, "8"),
                cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_RANGE_TYPE, "SDR"),
                cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_PROFILE, "high|main|baseline|constrained baseline"),
                cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.VIDEO_LEVEL, MODERN_MAX_H264_LEVEL.toString()),
            )),
            CodecProfile(type = CodecType.VIDEO, codec = "hevc", applyConditions = emptyList(), conditions = size + listOf(
                cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.VIDEO_BIT_DEPTH, "10"),
                cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_RANGE_TYPE, MODERN_RANGES.joinToString("|")),
                cond(ProfileConditionType.EQUALS_ANY, ProfileConditionValue.VIDEO_PROFILE, "main|main 10"),
            )),
            CodecProfile(type = CodecType.VIDEO, codec = "vp9", applyConditions = emptyList(), conditions = size),
            // Meerkanaals alleen Dolby (AC-3/E-AC-3, doorgegeven) en Opus; AAC/MP3/FLAC stereo (de receiver kent geen
            // AAC 5.1 en mixt de rest stil terug), zoals jellyfin-chromecast.
            CodecProfile(type = CodecType.VIDEO_AUDIO, codec = "aac,mp3,flac,vorbis", applyConditions = emptyList(),
                conditions = listOf(cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.AUDIO_CHANNELS, "2"))),
            CodecProfile(type = CodecType.VIDEO_AUDIO, codec = "ac3,eac3,opus", applyConditions = emptyList(),
                conditions = listOf(cond(ProfileConditionType.LESS_THAN_EQUAL, ProfileConditionValue.AUDIO_CHANNELS, "8"))),
        )
        return DeviceProfile(
            name = "Hai Media (Chromecast, modern)",
            maxStreamingBitrate = bitrate, maxStaticBitrate = bitrate, musicStreamingTranscodingBitrate = 320_000, maxStaticMusicBitrate = bitrate,
            directPlayProfiles = directPlay, transcodingProfiles = transcoding, containerProfiles = emptyList(), codecProfiles = codecProfiles,
            subtitleProfiles = listOf(SubtitleProfile(format = "vtt", method = SubtitleDeliveryMethod.EXTERNAL)),
        )
    }

    val modernCapabilities = DeviceCapabilities(
        video = listOf(
            VideoCodecCaps("h264", true, MODERN_MAX_WIDTH, MODERN_MAX_HEIGHT, setOf("high", "main", "baseline", "constrained baseline"), MODERN_MAX_H264_LEVEL),
            VideoCodecCaps("hevc", true, MODERN_MAX_WIDTH, MODERN_MAX_HEIGHT, setOf("main", "main 10"), tenBit = true),
            VideoCodecCaps("vp9", true, MODERN_MAX_WIDTH, MODERN_MAX_HEIGHT),
        ),
        hdr = HdrCaps(displayHdr10 = true, displayHlg = true),
        audioDecode = setOf("aac", "mp3", "opus", "vorbis", "flac", "ac3", "eac3"),
        audioPassthrough = emptySet(),
        maxAudioChannels = 8,
        ffmpegAvailable = false,
        libass = false,
    )

    /** Wat de Chromecast kan, in de vorm die Afspeelinfo/het signaalpad verwacht. */
    val capabilities = DeviceCapabilities(
        video = listOf(
            VideoCodecCaps("h264", true, MAX_WIDTH, MAX_HEIGHT, setOf("high", "main", "baseline", "constrained baseline"), MAX_H264_LEVEL),
            VideoCodecCaps("vp8", true, MAX_WIDTH, MAX_HEIGHT),
            VideoCodecCaps("vp9", true, MAX_WIDTH, MAX_HEIGHT),
        ),
        hdr = HdrCaps(),
        audioDecode = setOf("aac", "mp3", "opus", "vorbis"),
        audioPassthrough = emptySet(),
        maxAudioChannels = 2,
        ffmpegAvailable = false,
        libass = false,
    )

    private fun cond(type: ProfileConditionType, prop: ProfileConditionValue, value: String) =
        ProfileCondition(condition = type, property = prop, value = value, isRequired = false)
}
