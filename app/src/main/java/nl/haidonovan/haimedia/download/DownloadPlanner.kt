package nl.haidonovan.haimedia.download

import nl.haidonovan.haimedia.data.StreamDecision
import java.util.Locale

/** Een ondertitelspoor uit het item, zoals de planner het nodig heeft. */
data class SubtitleSource(
    val index: Int,
    val codec: String?,
    val isExternal: Boolean,
    val language: String?,
    val label: String,
    val isDefault: Boolean,
    val isForced: Boolean,
)

/**
 * Pure regels voor downloads (unit-getest): URL's, paden, grootte-schatting, welke ondertitels mee moeten,
 * DownloadManager-status → [DownloadStatus], en of het past.
 */
object DownloadPlanner {

    /** Audio-bitrate van een omzetting (AAC stereo). */
    const val AUDIO_BITRATE = 192_000

    /** Header voor Jellyfin, zelfde vorm als de SDK: `MediaBrowser Client="Hai Media", Device=…, Token="…"`. */
    fun authHeader(device: String, deviceId: String, version: String, token: String): String {
        fun q(s: String) = s.replace("\"", "").replace("\n", " ")
        return "MediaBrowser Client=\"Hai Media\", Device=\"${q(device)}\", DeviceId=\"${q(deviceId)}\", Version=\"${q(version)}\", Token=\"${q(token)}\""
    }

    /** Origineel bestand: `GET /Items/{id}/Download` (vereist de downloadrechten van de gebruiker). */
    fun originalUrl(base: String, itemId: String): String = "${base.trimEnd('/')}/Items/$itemId/Download"

    /**
     * Omzetting naar H.264/AAC in MP4 (progressief, `static=false`). De server schrijft fragmented MP4 met een
     * `mfra`-index aan het eind; de speler leest die om te kunnen spoelen.
     */
    fun transcodeUrl(base: String, itemId: String, mediaSourceId: String, quality: DownloadQuality, audioIndex: Int?, deviceId: String): String {
        val q = quality.quality
        require(!quality.isOriginal) { "original has no transcode url" }
        return buildString {
            append(base.trimEnd('/')).append("/Videos/").append(itemId).append("/stream.mp4?static=false")
            append("&mediaSourceId=").append(mediaSourceId)
            append("&deviceId=").append(deviceId)
            append("&videoCodec=h264&audioCodec=aac")
            append("&maxWidth=").append(q.maxWidth).append("&maxHeight=").append(q.maxHeight)
            append("&videoBitRate=").append(q.maxBitrate!! - AUDIO_BITRATE)
            append("&audioBitRate=").append(AUDIO_BITRATE).append("&audioChannels=2")
            audioIndex?.let { append("&audioStreamIndex=").append(it) }
            // Ondertitels komen als losse bestanden; niet inbranden
            append("&subtitleMethod=Drop")
        }
    }

    /** Ondertitel als tekstbestand; de server zet ingebedde tekstsporen daarbij om. */
    fun subtitleUrl(base: String, itemId: String, mediaSourceId: String, index: Int, ext: String): String =
        "${base.trimEnd('/')}/Videos/$itemId/$mediaSourceId/Subtitles/$index/0/Stream.$ext"

    /** Bestandsextensie voor een ondertitel-codec; null = kan niet als tekst (PGS, DVD-sub…). */
    fun subtitleExt(codec: String?): String? {
        val c = codec?.lowercase(Locale.ROOT) ?: return "srt"
        if (StreamDecision.subtitleMime(c) == null) return null
        return when (c) { "ssa" -> "ass"; "dfxp" -> "ttml"; else -> StreamDecision.subtitleExt(c) }
    }

    /**
     * Welke ondertitels als los bestand mee moeten. Origineel: alleen externe (ingebedde zitten al in het bestand).
     * Omzetting: alle tekstsporen (het MP4-bestand krijgt geen ondertitels mee).
     */
    fun subtitlesToFetch(quality: DownloadQuality, subs: List<SubtitleSource>): List<SubtitleSource> =
        subs.filter { (it.isExternal || !quality.isOriginal) && subtitleExt(it.codec) != null }

    /** Extensie van het videobestand: origineel = container van de bron, omzetting = mp4. */
    fun videoExt(quality: DownloadQuality, container: String?): String {
        if (!quality.isOriginal) return "mp4"
        val c = container?.substringBefore(',')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            c.isEmpty() -> "mkv"
            c == "matroska" -> "mkv"
            c.all { it.isLetterOrDigit() } && c.length <= 5 -> c
            else -> "mkv"
        }
    }

    /** "abcd…" (32 tekens) → UUID-vorm met streepjes. */
    fun dashed(s: String): String =
        if (s.length == 32) "${s.substring(0, 8)}-${s.substring(8, 12)}-${s.substring(12, 16)}-${s.substring(16, 20)}-${s.substring(20)}" else s

    /** Relatief pad onder `getExternalFilesDir("downloads")`. */
    fun relativePath(itemId: String, file: String) = "$itemId/$file"

    /**
     * Verwachte grootte. Origineel = `MediaSource.size` (exact). Omzetting = bitrate × speelduur, maar nooit
     * groter dan het origineel (de server gaat niet boven de bron). Geeft (bytes, geschat).
     */
    fun estimateBytes(quality: DownloadQuality, originalSize: Long?, runtimeTicks: Long?, sourceBitrate: Int?): Pair<Long, Boolean> {
        if (quality.isOriginal) return (originalSize ?: 0L) to (originalSize == null)
        val seconds = (runtimeTicks ?: 0L) / 10_000_000.0
        val target = quality.quality.maxBitrate!!.toLong()
        val bps = if (sourceBitrate != null && sourceBitrate > 0) minOf(target, sourceBitrate.toLong()) else target
        val est = (bps * seconds / 8).toLong()
        val capped = if (originalSize != null && originalSize > 0) minOf(est, originalSize) else est
        return capped to true
    }

    /** Past het? Houdt 200 MB marge over voor het systeem. */
    /**
     * Heeft een omzetting zin? Alleen als hij duidelijk kleiner is dan het origineel (< 85 %). Bij een bron met een
     * lage bitrate zouden 1080p/720p anders even groot zijn als Origineel, maar wel slechter. Onbekend origineel = tonen.
     */
    fun worthConverting(estimateBytes: Long, originalBytes: Long?): Boolean =
        originalBytes == null || originalBytes <= 0 || estimateBytes < originalBytes * 0.85

    fun fits(neededBytes: Long, freeBytes: Long, marginBytes: Long = 200L * 1024 * 1024): Boolean = neededBytes + marginBytes <= freeBytes

    // DownloadManager-constanten (android.app.DownloadManager), hier gespiegeld zodat dit puur testbaar blijft
    const val DM_PENDING = 1
    const val DM_RUNNING = 2
    const val DM_PAUSED = 4
    const val DM_SUCCESSFUL = 8
    const val DM_FAILED = 16
    const val DM_ERROR_CANNOT_RESUME = 1008
    const val DM_ERROR_INSUFFICIENT_SPACE = 1006
    const val DM_ERROR_HTTP_DATA = 1004
    const val DM_ERROR_UNHANDLED_HTTP_CODE = 1002

    /** DownloadManager-status (+ reden) → onze status en eventueel een fout. */
    fun fromDownloadManager(status: Int, reason: Int): Pair<DownloadStatus, DownloadError?> = when (status) {
        DM_SUCCESSFUL -> DownloadStatus.DONE to null
        DM_RUNNING -> DownloadStatus.DOWNLOADING to null
        DM_PENDING, DM_PAUSED -> DownloadStatus.QUEUED to null
        DM_FAILED -> DownloadStatus.FAILED to errorFor(reason)
        else -> DownloadStatus.FAILED to DownloadError.UNKNOWN
    }

    /** Reden van DownloadManager (HTTP-code of ERROR_*) → fout. */
    fun errorFor(reason: Int): DownloadError = when (reason) {
        401, 403 -> DownloadError.FORBIDDEN
        DM_ERROR_INSUFFICIENT_SPACE -> DownloadError.NO_SPACE
        DM_ERROR_CANNOT_RESUME, DM_ERROR_HTTP_DATA -> DownloadError.INTERRUPTED
        in 400..599, DM_ERROR_UNHANDLED_HTTP_CODE -> DownloadError.HTTP
        else -> DownloadError.UNKNOWN
    }

    /** "1,2 GB" / "350 MB". */
    fun formatBytes(bytes: Long, locale: Locale): String {
        val mb = bytes / 1_000_000.0
        return when {
            mb >= 1000 -> String.format(locale, if (mb >= 10_000) "%.0f GB" else "%.1f GB", mb / 1000)
            mb >= 1 -> String.format(locale, "%.0f MB", mb)
            bytes > 0 -> "< 1 MB"
            else -> "0 MB"
        }
    }
}
