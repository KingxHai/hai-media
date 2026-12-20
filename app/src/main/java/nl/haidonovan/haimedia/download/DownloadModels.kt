package nl.haidonovan.haimedia.download

import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.player.Quality
import org.json.JSONArray
import org.json.JSONObject

/**
 * Downloadkwaliteit: het originele bestand, of een kleinere omzetting door de server (H.264 + AAC in MP4).
 * De omzettingen gebruiken dezelfde standen als de speler ([Quality.FHD], [Quality.HD]).
 */
enum class DownloadQuality(val key: String, val quality: Quality) {
    ORIGINAL("origineel", Quality.ORIGINAL),
    FHD("1080p", Quality.FHD),
    HD("720p", Quality.HD);

    val isOriginal get() = this == ORIGINAL

    /** "Origineel" / "1080p · 10 Mbit/s". */
    val label: String get() = if (isOriginal) tr("Origineel", "Original") else quality.fullLabel

    companion object {
        val DEFAULT = HD
        fun fromKey(key: String?): DownloadQuality? = entries.firstOrNull { it.key == key }
    }
}

/** Waar een download staat. */
enum class DownloadStatus(val key: String) {
    /** Bij DownloadManager in de wachtrij (of wacht op wifi/netwerk). */
    QUEUED("queued"),
    DOWNLOADING("downloading"),
    DONE("done"),
    FAILED("failed");

    companion object {
        fun fromKey(key: String?): DownloadStatus = entries.firstOrNull { it.key == key } ?: FAILED
    }
}

/** Waarom een download mislukte (voor een duidelijke melding). */
enum class DownloadError(val key: String) {
    /** 401/403: de beheerder staat downloaden niet toe. */
    FORBIDDEN("forbidden"),
    NO_SPACE("space"),
    /** Omzetting/verbinding afgebroken (kan niet hervatten). */
    INTERRUPTED("interrupted"),
    HTTP("http"),
    UNKNOWN("unknown");

    val message: String get() = when (this) {
        FORBIDDEN -> tr("Je serverbeheerder heeft downloaden voor jouw account niet toegestaan", "Your server administrator hasn't allowed downloads for your account")
        NO_SPACE -> tr("Niet genoeg opslagruimte", "Not enough storage space")
        INTERRUPTED -> tr("Onderbroken, probeer het opnieuw", "Interrupted, try again")
        HTTP -> tr("De server gaf een fout", "The server returned an error")
        UNKNOWN -> tr("Download mislukt", "Download failed")
    }

    companion object {
        fun fromKey(key: String?): DownloadError? = entries.firstOrNull { it.key == key }
    }
}

/** Een los ondertitelbestand naast de video (werkt offline). */
data class DownloadedSubtitle(
    /** Jellyfin-streamindex in het originele item. */
    val index: Int,
    /** Bestandsnaam in de map van het item, bv. "sub-3.srt". */
    val file: String,
    val codec: String,
    val language: String?,
    val label: String,
    val isDefault: Boolean,
    val isForced: Boolean,
)

/** Intro/recap/aftiteling, bewaard zodat "Overslaan" ook offline werkt. */
data class SavedSegment(val kind: String, val startMs: Long, val endMs: Long)

/**
 * Eén download: het item (BaseItemDto als JSON), waar het bestand staat en hoe ver het is.
 * Opgeslagen in `filesDir/downloads.json` ([DownloadStore]); de bestanden zelf in
 * `getExternalFilesDir("downloads")/<itemId>/`.
 */
data class DownloadEntry(
    val itemId: String,
    val serverUrl: String,
    val userId: String,
    /** BaseItemDto (kotlinx-serialization) zoals de server hem gaf bij het downloaden. */
    val itemJson: String,
    val quality: DownloadQuality,
    val status: DownloadStatus,
    /** DownloadManager-id (−1 = nog niet aangemeld). */
    val dmId: Long = -1,
    /** Bestandsnaam van de video in de itemmap, bv. "video.mkv". */
    val videoFile: String,
    /** Verwachte grootte in bytes (bij een omzetting een schatting, zie [estimated]). */
    val totalBytes: Long = 0,
    val doneBytes: Long = 0,
    val estimated: Boolean = false,
    val mediaSourceId: String? = null,
    /** Gekozen audiospoor (Jellyfin-index); bij een omzetting het enige spoor in het bestand. */
    val audioIndex: Int? = null,
    val subtitles: List<DownloadedSubtitle> = emptyList(),
    val segments: List<SavedSegment> = emptyList(),
    /** Beeld in de itemmap ("image.jpg"), of null. */
    val image: String? = null,
    val error: DownloadError? = null,
    /** HTTP-code of DownloadManager-reden bij een fout (voor de log). */
    val errorCode: Int? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Laatste positie van lokaal afspelen (ms); null = gebruik de voortgang uit het bewaarde item. */
    val resumeMs: Long? = null,
    /** Lokaal helemaal gezien. */
    val playedLocally: Boolean = false,
) {
    val progress: Float get() = if (status == DownloadStatus.DONE) 1f else if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    val isActive: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING

    fun toJson(): JSONObject = JSONObject().apply {
        put("itemId", itemId); put("serverUrl", serverUrl); put("userId", userId); put("item", itemJson)
        put("quality", quality.key); put("status", status.key); put("dmId", dmId); put("videoFile", videoFile)
        put("totalBytes", totalBytes); put("doneBytes", doneBytes); put("estimated", estimated)
        mediaSourceId?.let { put("mediaSourceId", it) }
        audioIndex?.let { put("audioIndex", it) }
        put("subtitles", JSONArray().apply {
            subtitles.forEach { s ->
                put(JSONObject().apply {
                    put("index", s.index); put("file", s.file); put("codec", s.codec); s.language?.let { put("language", it) }
                    put("label", s.label); put("isDefault", s.isDefault); put("isForced", s.isForced)
                })
            }
        })
        put("segments", JSONArray().apply {
            segments.forEach { s -> put(JSONObject().apply { put("kind", s.kind); put("startMs", s.startMs); put("endMs", s.endMs) }) }
        })
        image?.let { put("image", it) }
        error?.let { put("error", it.key) }
        errorCode?.let { put("errorCode", it) }
        put("createdAt", createdAt)
        resumeMs?.let { put("resumeMs", it) }
        put("playedLocally", playedLocally)
    }

    companion object {
        fun fromJson(o: JSONObject): DownloadEntry = DownloadEntry(
            itemId = o.getString("itemId"),
            serverUrl = o.optString("serverUrl"),
            userId = o.optString("userId"),
            itemJson = o.getString("item"),
            quality = DownloadQuality.fromKey(o.optString("quality")) ?: DownloadQuality.ORIGINAL,
            status = DownloadStatus.fromKey(o.optString("status")),
            dmId = o.optLong("dmId", -1),
            videoFile = o.optString("videoFile", "video"),
            totalBytes = o.optLong("totalBytes"),
            doneBytes = o.optLong("doneBytes"),
            estimated = o.optBoolean("estimated"),
            mediaSourceId = o.optString("mediaSourceId").ifEmpty { null },
            audioIndex = if (o.has("audioIndex")) o.getInt("audioIndex") else null,
            subtitles = o.optJSONArray("subtitles")?.let { a ->
                (0 until a.length()).map { i ->
                    val s = a.getJSONObject(i)
                    DownloadedSubtitle(s.getInt("index"), s.getString("file"), s.optString("codec", "srt"),
                        s.optString("language").ifEmpty { null }, s.optString("label"), s.optBoolean("isDefault"), s.optBoolean("isForced"))
                }
            }.orEmpty(),
            segments = o.optJSONArray("segments")?.let { a ->
                (0 until a.length()).map { i -> a.getJSONObject(i).let { SavedSegment(it.getString("kind"), it.getLong("startMs"), it.getLong("endMs")) } }
            }.orEmpty(),
            image = o.optString("image").ifEmpty { null },
            error = DownloadError.fromKey(o.optString("error")),
            errorCode = if (o.has("errorCode")) o.getInt("errorCode") else null,
            createdAt = o.optLong("createdAt", 0),
            resumeMs = if (o.has("resumeMs")) o.getLong("resumeMs") else null,
            playedLocally = o.optBoolean("playedLocally"),
        )

        fun listToJson(list: List<DownloadEntry>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

        fun listFromJson(text: String): List<DownloadEntry> = runCatching {
            val a = JSONArray(text)
            (0 until a.length()).mapNotNull { i -> runCatching { fromJson(a.getJSONObject(i)) }.getOrNull() }
        }.getOrDefault(emptyList())
    }
}
