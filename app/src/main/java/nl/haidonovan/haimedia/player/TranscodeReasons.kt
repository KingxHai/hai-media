package nl.haidonovan.haimedia.player

import org.jellyfin.sdk.model.api.TranscodeReason

/**
 * Waarom transcodeert de server? Zet Jellyfin's `TranscodeReason`s om in gewone tekst,
 * met waar mogelijk een tip die de gebruiker zelf kan toepassen.
 * Puur Kotlin, zodat het met JVM-unittests te testen is.
 */
object TranscodeReasons {

    enum class Lang { NL, EN }

    data class Explanation(val text: String, val tip: String? = null)

    /** Leest `TranscodeReasons=A,B` uit een transcoding-URL van de server (staat daar sinds 10.8). */
    fun parseFromUrl(url: String?): List<TranscodeReason> {
        if (url.isNullOrBlank()) return emptyList()
        val query = url.substringAfter('?', "")
        val raw = query.split('&')
            .firstOrNull { it.substringBefore('=').equals("TranscodeReasons", ignoreCase = true) }
            ?.substringAfter('=', "")
            ?: return emptyList()
        return java.net.URLDecoder.decode(raw, "UTF-8")
            .split(',')
            .mapNotNull { TranscodeReason.fromNameOrNull(it.trim()) }
            .distinct()
    }

    /** Alleen de container past niet: video en audio worden gekopieerd (remux), geen kwaliteitsverlies. */
    fun isRemuxOnly(reasons: Collection<TranscodeReason>): Boolean =
        reasons.isNotEmpty() && reasons.all { it == TranscodeReason.CONTAINER_NOT_SUPPORTED }

    /** Alleen audio wordt omgezet; beeld blijft origineel. */
    fun isAudioOnly(reasons: Collection<TranscodeReason>): Boolean =
        reasons.isNotEmpty() && reasons.all { it in AUDIO_REASONS || it == TranscodeReason.CONTAINER_NOT_SUPPORTED } &&
            reasons.any { it in AUDIO_REASONS }

    private val AUDIO_REASONS = setOf(
        TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED, TranscodeReason.AUDIO_IS_EXTERNAL,
        TranscodeReason.SECONDARY_AUDIO_NOT_SUPPORTED, TranscodeReason.AUDIO_CHANNELS_NOT_SUPPORTED,
        TranscodeReason.AUDIO_PROFILE_NOT_SUPPORTED, TranscodeReason.AUDIO_SAMPLE_RATE_NOT_SUPPORTED,
        TranscodeReason.AUDIO_BIT_DEPTH_NOT_SUPPORTED, TranscodeReason.AUDIO_BITRATE_NOT_SUPPORTED,
        TranscodeReason.UNKNOWN_AUDIO_STREAM_INFO,
    )

    fun explain(reason: TranscodeReason, lang: Lang = if (nl.haidonovan.haimedia.i18n.I18n.isNl) Lang.NL else Lang.EN): Explanation =
        if (lang == Lang.NL) nl(reason) else en(reason)

    fun explainAll(reasons: Collection<TranscodeReason>, lang: Lang = if (nl.haidonovan.haimedia.i18n.I18n.isNl) Lang.NL else Lang.EN): List<Explanation> =
        reasons.map { explain(it, lang) }

    private fun nl(r: TranscodeReason): Explanation = when (r) {
        TranscodeReason.CONTAINER_NOT_SUPPORTED -> Explanation("Dit bestandstype (container) kan de speler niet openen; de server verpakt het opnieuw.", "Beeld en geluid blijven meestal origineel (remux).")
        TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED -> Explanation("Dit apparaat heeft geen decoder voor deze videocodec.", "In Automatisch probeert Hai Media dan eerst mpv (⋯ → Speler).")
        TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED -> Explanation("Deze audiocodec kan het apparaat niet afspelen.", "Kies een ander audiospoor, of zet passthrough aan als je een receiver hebt.")
        TranscodeReason.SUBTITLE_CODEC_NOT_SUPPORTED -> Explanation("Dit ondertitelformaat kan niet los worden getoond, dus wordt het in het beeld gebrand.", "Kies andere ondertitels of zet ze uit.")
        TranscodeReason.AUDIO_IS_EXTERNAL -> Explanation("Het gekozen audiospoor is een los bestand naast de video.", "Kies een audiospoor uit het bestand zelf.")
        TranscodeReason.SECONDARY_AUDIO_NOT_SUPPORTED -> Explanation("Een tweede audiospoor kan niet direct worden afgespeeld.", "Kies het eerste audiospoor.")
        TranscodeReason.VIDEO_PROFILE_NOT_SUPPORTED -> Explanation("Het videoprofiel (bijv. 10-bit of High 4:4:4) wordt door de decoder niet ondersteund.")
        TranscodeReason.VIDEO_LEVEL_NOT_SUPPORTED -> Explanation("Het videolevel is te hoog voor de decoder van dit apparaat.")
        TranscodeReason.VIDEO_RESOLUTION_NOT_SUPPORTED -> Explanation("De resolutie is hoger dan dit apparaat kan decoderen.")
        TranscodeReason.VIDEO_BIT_DEPTH_NOT_SUPPORTED -> Explanation("De kleurdiepte (bijv. 10-bit) wordt door de decoder niet ondersteund.")
        TranscodeReason.VIDEO_FRAMERATE_NOT_SUPPORTED -> Explanation("De framerate is te hoog voor dit apparaat.")
        TranscodeReason.REF_FRAMES_NOT_SUPPORTED -> Explanation("De video gebruikt meer referentieframes dan de decoder aankan.")
        TranscodeReason.ANAMORPHIC_VIDEO_NOT_SUPPORTED -> Explanation("Anamorfe video (niet-vierkante pixels) wordt niet ondersteund.")
        TranscodeReason.INTERLACED_VIDEO_NOT_SUPPORTED -> Explanation("Interlaced video wordt niet ondersteund; de server zet het om naar progressief.")
        TranscodeReason.AUDIO_CHANNELS_NOT_SUPPORTED -> Explanation("Het audiospoor heeft meer kanalen dan de uitgang aankan; de server mixt het terug.")
        TranscodeReason.AUDIO_PROFILE_NOT_SUPPORTED -> Explanation("Het audioprofiel wordt niet ondersteund.")
        TranscodeReason.AUDIO_SAMPLE_RATE_NOT_SUPPORTED -> Explanation("De samplerate van het geluid wordt niet ondersteund.")
        TranscodeReason.AUDIO_BIT_DEPTH_NOT_SUPPORTED -> Explanation("De bitdiepte van het geluid wordt niet ondersteund.")
        TranscodeReason.CONTAINER_BITRATE_EXCEEDS_LIMIT -> Explanation("Het bestand heeft een hogere bitrate dan je ingestelde maximum.", "Verhoog of verwijder de bitratelimiet in de instellingen.")
        TranscodeReason.VIDEO_BITRATE_NOT_SUPPORTED -> Explanation("De videobitrate is hoger dan toegestaan.", "Verhoog de bitratelimiet in de instellingen.")
        TranscodeReason.AUDIO_BITRATE_NOT_SUPPORTED -> Explanation("De audiobitrate is hoger dan toegestaan.")
        TranscodeReason.UNKNOWN_VIDEO_STREAM_INFO -> Explanation("De server kent de eigenschappen van de video niet (niet gescand).", "Laat de bibliotheek opnieuw scannen.")
        TranscodeReason.UNKNOWN_AUDIO_STREAM_INFO -> Explanation("De server kent de eigenschappen van het geluid niet (niet gescand).", "Laat de bibliotheek opnieuw scannen.")
        TranscodeReason.DIRECT_PLAY_ERROR -> Explanation("Direct afspelen mislukte eerder op dit apparaat, dus zet de server het om.")
        TranscodeReason.VIDEO_RANGE_TYPE_NOT_SUPPORTED -> Explanation("Dit HDR-/Dolby Vision-type kan dit apparaat niet weergeven; de server zet het om (tone-mapping).")
        TranscodeReason.VIDEO_CODEC_TAG_NOT_SUPPORTED -> Explanation("De codec-tag van de video (bijv. hev1 i.p.v. hvc1) wordt niet ondersteund.")
        TranscodeReason.STREAM_COUNT_EXCEEDS_LIMIT -> Explanation("Het bestand heeft meer sporen dan de speler aankan.")
        TranscodeReason.VIDEO_ROTATION_NOT_SUPPORTED -> Explanation("Gedraaide video wordt niet ondersteund; de server draait het beeld.")
    }

    private fun en(r: TranscodeReason): Explanation = when (r) {
        TranscodeReason.CONTAINER_NOT_SUPPORTED -> Explanation("The player can't open this file type (container), so the server repackages it.", "Video and audio usually stay original (remux).")
        TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED -> Explanation("This device has no decoder for this video codec.", "In Automatic mode Hai Media tries mpv first (⋯ → Player).")
        TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED -> Explanation("This device can't play this audio codec.", "Pick another audio track, or turn on passthrough if you use a receiver.")
        TranscodeReason.SUBTITLE_CODEC_NOT_SUPPORTED -> Explanation("This subtitle format can't be shown separately, so it is burned into the picture.", "Pick other subtitles or turn them off.")
        TranscodeReason.AUDIO_IS_EXTERNAL -> Explanation("The selected audio track is a separate file next to the video.", "Pick an audio track from the file itself.")
        TranscodeReason.SECONDARY_AUDIO_NOT_SUPPORTED -> Explanation("A secondary audio track can't be played directly.", "Pick the first audio track.")
        TranscodeReason.VIDEO_PROFILE_NOT_SUPPORTED -> Explanation("The decoder doesn't support this video profile (e.g. 10-bit or High 4:4:4).")
        TranscodeReason.VIDEO_LEVEL_NOT_SUPPORTED -> Explanation("The video level is too high for this device's decoder.")
        TranscodeReason.VIDEO_RESOLUTION_NOT_SUPPORTED -> Explanation("The resolution is higher than this device can decode.")
        TranscodeReason.VIDEO_BIT_DEPTH_NOT_SUPPORTED -> Explanation("The decoder doesn't support this colour depth (e.g. 10-bit).")
        TranscodeReason.VIDEO_FRAMERATE_NOT_SUPPORTED -> Explanation("The frame rate is too high for this device.")
        TranscodeReason.REF_FRAMES_NOT_SUPPORTED -> Explanation("The video uses more reference frames than the decoder can handle.")
        TranscodeReason.ANAMORPHIC_VIDEO_NOT_SUPPORTED -> Explanation("Anamorphic video (non-square pixels) isn't supported.")
        TranscodeReason.INTERLACED_VIDEO_NOT_SUPPORTED -> Explanation("Interlaced video isn't supported; the server deinterlaces it.")
        TranscodeReason.AUDIO_CHANNELS_NOT_SUPPORTED -> Explanation("The audio has more channels than the output supports; the server downmixes it.")
        TranscodeReason.AUDIO_PROFILE_NOT_SUPPORTED -> Explanation("The audio profile isn't supported.")
        TranscodeReason.AUDIO_SAMPLE_RATE_NOT_SUPPORTED -> Explanation("The audio sample rate isn't supported.")
        TranscodeReason.AUDIO_BIT_DEPTH_NOT_SUPPORTED -> Explanation("The audio bit depth isn't supported.")
        TranscodeReason.CONTAINER_BITRATE_EXCEEDS_LIMIT -> Explanation("The file's bitrate is above your maximum streaming bitrate.", "Raise or remove the bitrate limit in settings.")
        TranscodeReason.VIDEO_BITRATE_NOT_SUPPORTED -> Explanation("The video bitrate is above the allowed limit.", "Raise the bitrate limit in settings.")
        TranscodeReason.AUDIO_BITRATE_NOT_SUPPORTED -> Explanation("The audio bitrate is above the allowed limit.")
        TranscodeReason.UNKNOWN_VIDEO_STREAM_INFO -> Explanation("The server doesn't know the video's properties (not scanned).", "Rescan the library.")
        TranscodeReason.UNKNOWN_AUDIO_STREAM_INFO -> Explanation("The server doesn't know the audio's properties (not scanned).", "Rescan the library.")
        TranscodeReason.DIRECT_PLAY_ERROR -> Explanation("Direct play failed earlier on this device, so the server converts it.")
        TranscodeReason.VIDEO_RANGE_TYPE_NOT_SUPPORTED -> Explanation("This device can't show this HDR/Dolby Vision type; the server converts it (tone mapping).")
        TranscodeReason.VIDEO_CODEC_TAG_NOT_SUPPORTED -> Explanation("The video's codec tag (e.g. hev1 instead of hvc1) isn't supported.")
        TranscodeReason.STREAM_COUNT_EXCEEDS_LIMIT -> Explanation("The file has more streams than the player supports.")
        TranscodeReason.VIDEO_ROTATION_NOT_SUPPORTED -> Explanation("Rotated video isn't supported; the server rotates the picture.")
    }
}
