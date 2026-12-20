package nl.haidonovan.haimedia.player

import nl.haidonovan.haimedia.i18n.tr

import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DirectPlayProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.ProfileCondition
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.SubtitleProfile
import org.jellyfin.sdk.model.api.TranscodeReason
import org.jellyfin.sdk.model.api.TranscodingProfile

/** Welke engine een plan afspeelt. */
enum class PlayerEngine(val label: String) { MEDIA3("Media3"), MPV("mpv") }

/** Keuze van de gebruiker (Ik → Afspelen als standaard, ⋯ in de speler per sessie). */
enum class EngineChoice(val key: String, private val nl: String, private val en: String, private val nlDetail: String, private val enDetail: String) {
    AUTO("auto", "Automatisch", "Automatic", "Media3, mpv als Media3 het niet direct kan", "Media3, mpv when Media3 can't play it directly"),
    MEDIA3("media3", "Media3", "Media3", "altijd Media3 (server zet om wat niet kan)", "always Media3 (the server converts what it can't)"),
    MPV("mpv", "mpv", "mpv", "altijd mpv", "always mpv");

    val label: String get() = tr(nl, en)
    val detail: String get() = tr(nlDetail, enDetail)

    companion object {
        val DEFAULT = AUTO
        fun fromKey(key: String?): EngineChoice? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Engine-keuze (puur, unit-getest). Volgorde:
 * (a) Media3 kan direct → Media3. (b) Anders mpv kan direct → mpv. (c) Anders transcode via Media3.
 * HDR10/HDR10+/Dolby Vision blijven bij Media3 (mpv-HDR op Android is wankel), behalve na een fout.
 */
object EngineChooser {

    /**
     * Redenen waarbij mpv wél helpt: de codec, het profiel, de bitdiepte, de container of het
     * ondertitel-/audioformaat kent Media3 niet. Niet bij alleen resolutie/level/bitrate (dan is de
     * codec bekend maar het bestand te zwaar: mpv zou in software moeten, de server is dan beter).
     */
    private val MPV_HELPS = setOf(
        TranscodeReason.CONTAINER_NOT_SUPPORTED,
        TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED,
        TranscodeReason.VIDEO_PROFILE_NOT_SUPPORTED,
        TranscodeReason.VIDEO_BIT_DEPTH_NOT_SUPPORTED,
        TranscodeReason.VIDEO_RANGE_TYPE_NOT_SUPPORTED,
        TranscodeReason.VIDEO_CODEC_TAG_NOT_SUPPORTED,
        TranscodeReason.ANAMORPHIC_VIDEO_NOT_SUPPORTED,
        TranscodeReason.INTERLACED_VIDEO_NOT_SUPPORTED,
        TranscodeReason.REF_FRAMES_NOT_SUPPORTED,
        TranscodeReason.UNKNOWN_VIDEO_STREAM_INFO,
        TranscodeReason.SUBTITLE_CODEC_NOT_SUPPORTED,
        TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED,
        TranscodeReason.AUDIO_PROFILE_NOT_SUPPORTED,
        TranscodeReason.SECONDARY_AUDIO_NOT_SUPPORTED,
        TranscodeReason.AUDIO_CHANNELS_NOT_SUPPORTED,
        TranscodeReason.AUDIO_SAMPLE_RATE_NOT_SUPPORTED,
        TranscodeReason.AUDIO_BIT_DEPTH_NOT_SUPPORTED,
        TranscodeReason.UNKNOWN_AUDIO_STREAM_INFO,
    )

    /** Redenen waarbij ook MediaCodec het beeld niet kan: mpv moet dan in software (FFmpeg) decoderen. */
    private val VIDEO_DECODE = setOf(
        TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED,
        TranscodeReason.VIDEO_PROFILE_NOT_SUPPORTED,
        TranscodeReason.VIDEO_BIT_DEPTH_NOT_SUPPORTED,
        TranscodeReason.VIDEO_RANGE_TYPE_NOT_SUPPORTED,
        TranscodeReason.VIDEO_CODEC_TAG_NOT_SUPPORTED,
    )

    /** Boven 1080p is software-decoderen op een telefoon te zwaar (haperen); dan beter de server. */
    fun tooHeavyForSoftware(width: Int?, height: Int?): Boolean = (width ?: 0) > 1920 || (height ?: 0) > 1088

    /** Redenen die van de gekozen kwaliteit komen (dan geen mpv: de server moet toch omzetten). */
    private val QUALITY = setOf(
        TranscodeReason.CONTAINER_BITRATE_EXCEEDS_LIMIT,
        TranscodeReason.VIDEO_BITRATE_NOT_SUPPORTED,
        TranscodeReason.AUDIO_BITRATE_NOT_SUPPORTED,
    )

    /** HDR10/HLG/HDR10+/Dolby Vision (Jellyfin VideoRangeType.serialName). */
    fun isHdr(rangeType: String?): Boolean {
        val t = rangeType ?: return false
        return t.startsWith("HDR", true) || t.startsWith("DOVI", true) || t.equals("HLG", true)
    }

    /**
     * Moet de speler na een Media3-antwoord de server nog eens vragen met het mpv-profiel?
     * @param media3Method wat de server met het Media3-profiel besliste.
     * @param reasons de TranscodeReasons van dat antwoord.
     * @param qualityLimited de gekozen kwaliteit is lager dan de bron.
     * @param sourceWidth/sourceHeight bronresolutie: boven 1080p geen mpv als die in software zou moeten.
     */
    fun shouldProbeMpv(
        choice: EngineChoice,
        media3Method: PlayMethod,
        reasons: Collection<TranscodeReason>,
        hdr: Boolean,
        qualityLimited: Boolean,
        forceTranscode: Boolean = false,
        sourceWidth: Int? = null,
        sourceHeight: Int? = null,
    ): Boolean = when (choice) {
        EngineChoice.MPV -> true
        EngineChoice.MEDIA3 -> false
        EngineChoice.AUTO -> !forceTranscode && media3Method != PlayMethod.DIRECT_PLAY && !hdr && !qualityLimited &&
            reasons.any { it in MPV_HELPS } && reasons.none { it in QUALITY } &&
            !(tooHeavyForSoftware(sourceWidth, sourceHeight) && reasons.any { it in VIDEO_DECODE })
    }

    /** Eindkeuze na (eventueel) het tweede antwoord. [mpvMethod] = null als niet gevraagd. */
    fun pick(choice: EngineChoice, media3Method: PlayMethod, mpvMethod: PlayMethod?): PlayerEngine = when {
        choice == EngineChoice.MEDIA3 -> PlayerEngine.MEDIA3
        choice == EngineChoice.MPV && mpvMethod != null -> PlayerEngine.MPV
        media3Method == PlayMethod.DIRECT_PLAY -> PlayerEngine.MEDIA3
        mpvMethod == PlayMethod.DIRECT_PLAY -> PlayerEngine.MPV
        else -> PlayerEngine.MEDIA3
    }

    /**
     * Fout tijdens afspelen met Media3: eerst mpv proberen (direct play op dezelfde positie)?
     * Alleen bij decoder-/formaat-/renderfouten (3000–5999), in Automatisch, één keer per item.
     */
    fun fallbackToMpv(choice: EngineChoice, current: PlayerEngine, errorCode: Int, mpvTried: Boolean): Boolean =
        choice == EngineChoice.AUTO && current == PlayerEngine.MEDIA3 && !mpvTried && errorCode in 3000..5999
}

/**
 * Jellyfin-DeviceProfile voor engine 2 (libmpv + FFmpeg): speelt vrijwel alles direct. Alleen de limieten
 * van de gekozen kwaliteit gelden. Transcoden (als het toch moet) zoals bij Media3: HLS met h264.
 */
object MpvProfileBuilder {

    val VIDEO_CONTAINERS = listOf(
        "mkv", "webm", "mp4", "m4v", "mov", "3gp", "avi", "divx", "wmv", "asf", "ts", "mpegts", "m2ts", "mts",
        "mpeg", "mpg", "vob", "flv", "ogv", "ogg", "ogm", "rm", "rmvb", "dv", "mxf", "wtv", "nut",
    )
    val AUDIO_CONTAINERS = DeviceProfileBuilder.AUDIO_CONTAINERS +
        listOf("wma", "ape", "wv", "dsf", "dff", "aiff", "aif", "mpc", "ac3", "eac3", "dts", "mp2", "amr", "tta")

    /** Tekst-ondertitels mogen in het bestand of los; beeld-ondertitels alleen in het bestand (mpv rendert alles). */
    private val TEXT_SUBS = listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt", "ttml", "mov_text", "tx3g", "smi", "sami", "microdvd", "sub", "mpl2", "pjs", "realtext", "jacosub", "subviewer", "stl", "text")
    private val IMAGE_SUBS = listOf("pgssub", "pgs", "dvdsub", "vobsub", "dvbsub", "xsub", "sup")

    /**
     * @param transcoding de transcodeprofielen van het Media3-profiel (zelfde HLS-route als terugval).
     */
    fun build(transcoding: List<TranscodingProfile>, maxBitrate: Int? = null, maxWidth: Int? = null, maxHeight: Int? = null): DeviceProfile {
        val bitrate = maxBitrate ?: DeviceProfileBuilder.UNLIMITED_BITRATE
        val limits = buildList {
            maxWidth?.let { add(cond(ProfileConditionValue.WIDTH, it)) }
            maxHeight?.let { add(cond(ProfileConditionValue.HEIGHT, it)) }
        }
        return DeviceProfile(
            name = "Hai Media (mpv)",
            maxStreamingBitrate = bitrate,
            maxStaticBitrate = bitrate,
            musicStreamingTranscodingBitrate = 320_000,
            maxStaticMusicBitrate = bitrate,
            // Lege codeclijst = elke codec (Jellyfin-regel).
            directPlayProfiles = listOf(
                DirectPlayProfile(container = VIDEO_CONTAINERS.joinToString(","), type = DlnaProfileType.VIDEO),
                DirectPlayProfile(container = AUDIO_CONTAINERS.joinToString(","), type = DlnaProfileType.AUDIO),
            ),
            transcodingProfiles = transcoding,
            containerProfiles = emptyList(),
            codecProfiles = if (limits.isEmpty()) emptyList() else listOf(
                CodecProfile(type = CodecType.VIDEO, conditions = limits, applyConditions = emptyList()),
            ),
            subtitleProfiles = buildList {
                TEXT_SUBS.forEach {
                    add(SubtitleProfile(format = it, method = SubtitleDeliveryMethod.EMBED))
                    add(SubtitleProfile(format = it, method = SubtitleDeliveryMethod.EXTERNAL))
                }
                IMAGE_SUBS.forEach { add(SubtitleProfile(format = it, method = SubtitleDeliveryMethod.EMBED)) }
            },
        )
    }

    private fun cond(prop: ProfileConditionValue, value: Int) =
        ProfileCondition(condition = ProfileConditionType.LESS_THAN_EQUAL, property = prop, value = value.toString(), isRequired = false)
}
