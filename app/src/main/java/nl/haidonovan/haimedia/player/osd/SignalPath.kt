package nl.haidonovan.haimedia.player.osd

import nl.haidonovan.haimedia.i18n.tr

import kotlin.math.roundToInt

/**
 * Het "signaalpad" (signatuur uit richting "Instrument"): van bronbestand naar scherm in één regel,
 * bv. `BRON HEVC 10B DV8 ▸ DIRECT ▸ 4K60 · EAC3 5.1 ▸ PASSTHROUGH`.
 * Puur: de speler vult [SignalInput], dit maakt er tekst van (unit-getest).
 */
object SignalPath {

    enum class Method(private val nl: String, private val en: String) {
        DIRECT("DIRECT", "DIRECT"), REMUX("REMUX", "REMUX"), TRANSCODE("TRANSCODE", "TRANSCODE"), LOCAL("LOKAAL", "LOCAL");
        val label: String get() = tr(nl, en)
    }

    enum class AudioOut { UNKNOWN, PASSTHROUGH, DECODER, FFMPEG }

    data class SignalInput(
        val method: Method,
        val videoCodec: String? = null,
        val bitDepth: Int? = null,
        /** Jellyfin VideoRangeType.serialName ("SDR", "HDR10", "DOVIWithHDR10", …). */
        val rangeType: String? = null,
        val dvProfile: Int? = null,
        /** De app zet Dolby Vision 7 om naar 8.1 (player/DolbyVisionP7.kt). */
        val dvConverted: Boolean = false,
        val videoWidth: Int? = null,
        val videoHeight: Int? = null,
        val fps: Float? = null,
        /** Server zet het beeld om (anders gekopieerd/origineel). */
        val videoTranscoded: Boolean = false,
        /** Codec die de server levert bij omzetten (bv. "h264"). */
        val outVideoCodec: String? = null,
        val audioCodec: String? = null,
        val audioChannels: Int? = null,
        val audioTranscoded: Boolean = false,
        val outAudioCodec: String? = null,
        val audioOut: AudioOut = AudioOut.UNKNOWN,
        /** Gekozen kwaliteit ("1080p · 10 Mbit/s" of "Origineel"); null = niet tonen (lokaal bestand). */
        val quality: String? = null,
        /** De kwaliteit is lager dan de bron (dan Koraal). */
        val qualityLimited: Boolean = false,
        /** Tweede engine ("MPV"); null = Media3 (standaard, niet getoond). */
        val engine: String? = null,
        /** Decoder van die engine: "HW" (MediaCodec) of "SW" (FFmpeg); null = onbekend. */
        val decoder: String? = null,
    )

    /** Een stukje van het pad; [warn] = hier wordt iets omgezet (Koraal); [engine] = de mpv-engine (Getij). */
    data class Part(val text: String, val warn: Boolean = false, val engine: Boolean = false)

    const val ARROW = " ▸ "

    fun parts(i: SignalInput): List<Part> {
        val out = mutableListOf<Part>()
        val src = listOfNotNull(codec(i.videoCodec), i.bitDepth?.takeIf { it >= 10 }?.let { "${it}B" }, range(i.rangeType, i.dvProfile, i.dvConverted))
        if (src.isNotEmpty()) out += Part(tr("BRON ", "SOURCE ") + src.joinToString(" "))
        i.quality?.let { out += Part(it.uppercase(), warn = i.qualityLimited) }
        engineLabel(i)?.let { out += Part(it, engine = true) }
        out += Part(i.method.label, warn = i.method == Method.TRANSCODE && (i.videoTranscoded || i.audioTranscoded))
        val res = resolution(i.videoWidth, i.videoHeight)?.let { it + (fpsLabel(i.fps) ?: "") }
        val video = if (i.videoTranscoded) listOfNotNull(codec(i.outVideoCodec), res).joinToString(" ").ifBlank { null } else res
        val audioSrc = listOfNotNull(codec(i.audioCodec), channels(i.audioChannels)).joinToString(" ").ifBlank { null }
        val mid = listOfNotNull(video, audioSrc).joinToString(" · ")
        if (mid.isNotBlank()) out += Part(mid, warn = i.videoTranscoded)
        audioTail(i)?.let { out += it }
        return out
    }

    private fun audioTail(i: SignalInput): Part? = when {
        i.audioTranscoded -> Part(codec(i.outAudioCodec) ?: tr("OMGEZET", "CONVERTED"), warn = true)
        i.audioOut == AudioOut.PASSTHROUGH -> Part("PASSTHROUGH")
        i.audioOut == AudioOut.FFMPEG -> Part("FFMPEG")
        i.audioOut == AudioOut.DECODER -> Part("DECODER")
        else -> null
    }

    fun text(i: SignalInput): String = parts(i).joinToString(ARROW) { it.text }

    /** Korte versie voor smalle schermen: `DIRECT ▸ 4K60 ▸ PASSTHROUGH`. */
    fun shortText(i: SignalInput): String {
        val res = resolution(i.videoWidth, i.videoHeight)?.let { it + (fpsLabel(i.fps) ?: "") }
        val q = i.quality?.takeIf { i.qualityLimited }?.substringBefore(" · ")?.uppercase()
        return listOfNotNull(q, engineLabel(i), i.method.label, res, audioTail(i)?.text).joinToString(ARROW)
    }

    /**
     * Eenvoudige versie (standaard): alleen de kwaliteit en of het direct speelt, bv. `1080P ▸ DIRECT`
     * of `720P ▸ OMGEZET`. Bij een gekozen lagere kwaliteit die kwaliteit, anders de resolutie van het beeld.
     */
    fun simpleText(i: SignalInput): String {
        val q = if (i.qualityLimited) i.quality?.substringBefore(" · ") else resolution(i.videoWidth, i.videoHeight)
        val how = if (i.method == Method.TRANSCODE && (i.videoTranscoded || i.audioTranscoded)) tr("OMGEZET", "CONVERTED") else "DIRECT"
        return listOfNotNull(q?.uppercase(), how).joinToString(ARROW)
    }

    /** "MPV HW" / "MPV SW" / "MPV"; null bij Media3. */
    fun engineLabel(i: SignalInput): String? = i.engine?.let { e -> listOfNotNull(e, i.decoder).joinToString(" ") }

    /** Wordt er ergens omgezet (dan Koraal, anders Biolicht)? */
    fun isAltered(i: SignalInput): Boolean = i.videoTranscoded || i.audioTranscoded || i.qualityLimited

    fun codec(c: String?): String? = when (val l = c?.lowercase()?.trim()) {
        null, "" -> null
        "h264", "avc", "avc1" -> "H264"
        "hevc", "h265", "hev1", "hvc1" -> "HEVC"
        "mpeg2video" -> "MPEG2"
        "vc1", "wvc1", "wmv3" -> "VC-1"
        "msmpeg4v3", "mpeg4" -> "MPEG4"
        "dca", "vnd.dts", "vnd.dts.hd" -> "DTS"
        "mp4a-latm", "mp4a" -> "AAC"
        "true-hd" -> "TRUEHD"
        "x-flac" -> "FLAC"
        "raw" -> "PCM"
        else -> l.uppercase()
    }

    fun range(type: String?, dvProfile: Int?, dvConverted: Boolean = false): String? {
        val t = type ?: return null
        return when {
            t.startsWith("DOVI", ignoreCase = true) && dvConverted -> "DV${dvProfile ?: 7}→DV8.1"
            t.startsWith("DOVI", ignoreCase = true) -> "DV" + (dvProfile?.toString() ?: "")
            t.equals("HDR10Plus", true) -> "HDR10+"
            t.equals("HDR10", true) -> "HDR10"
            t.equals("HLG", true) -> "HLG"
            else -> null
        }
    }

    fun resolution(w: Int?, h: Int?): String? {
        val width = w ?: 0
        val height = h ?: 0
        if (width <= 0 && height <= 0) return null
        return when {
            width >= 3200 || height >= 2000 -> "4K"
            width >= 2400 || height >= 1300 -> "1440p"
            width >= 1800 || height >= 1000 -> "1080p"
            width >= 1200 || height >= 700 -> "720p"
            else -> "${height}p"
        }
    }

    fun fpsLabel(fps: Float?): String? = fps?.takeIf { it > 1f }?.roundToInt()?.toString()

    fun channels(n: Int?): String? = when (n) {
        null, 0 -> null
        1 -> "1.0"
        2 -> "2.0"
        3 -> "2.1"
        6 -> "5.1"
        7 -> "6.1"
        8 -> "7.1"
        else -> "${n}CH"
    }
}
