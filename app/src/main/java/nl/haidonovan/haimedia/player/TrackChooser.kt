package nl.haidonovan.haimedia.player

import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import java.util.Locale

/** Eén audio- of ondertitelspoor zoals Jellyfin het beschrijft (los van de SDK, zodat het testbaar is). */
data class StreamInfo(
    /** Jellyfin-streamindex (uniek binnen de MediaSource). */
    val index: Int,
    val language: String? = null,
    val title: String? = null,
    val codec: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    val isExternal: Boolean = false,
    val isOriginal: Boolean = false,
    val isHearingImpaired: Boolean = false,
    val channels: Int? = null,
)

/** Taalvoorkeuren: van de server (UserConfiguration) plus onze eigen [PlaybackSettings]. */
data class LanguagePrefs(
    /** ISO 639 (2 of 3 letters), leeg/null = geen voorkeur ingesteld op de server. */
    val audioLanguage: String? = null,
    val subtitleLanguage: String? = null,
    val subtitleMode: SubtitlePlaybackMode = SubtitlePlaybackMode.DEFAULT,
    val playDefaultAudioTrack: Boolean = true,
    val preferOriginalLanguage: Boolean = false,
    /** Originele taal van de film of serie (Jellyfin-metadata); null = onbekend. */
    val originalLanguage: String? = null,
    /** Keuze van de server als de Hai Media-plugin daar de oorspronkelijke taal kiest (houdt ook je eigen keuze per titel). */
    val serverAudioIndex: Int? = null,
    /** Terugval als de server geen taal heeft: Nederlands, dan Engels. */
    val fallbackLanguages: List<String> = listOf("nld", "eng"),
) {
    /** De server staat op "Oorspronkelijke taal" (Jellyfin 12) in plaats van op een vaste taal. */
    val serverWantsOriginal: Boolean get() = audioLanguage.equals(ORIGINAL, ignoreCase = true)

    /** Geen vaste taal ingesteld op de server: dan mag de plugin kiezen. */
    val noFixedLanguage: Boolean get() = audioLanguage.isNullOrBlank() || serverWantsOriginal

    companion object {
        /** Waarde van AudioLanguagePreference voor "Oorspronkelijke taal". */
        const val ORIGINAL = "OriginalLanguage"
    }
}

data class TrackChoice(val audioIndex: Int?, val subtitleIndex: Int?)

/**
 * Kiest standaard audio- en ondertitelsporen. Volgt grofweg de regels van de Jellyfin-server
 * (SubtitlePlaybackMode), met Nederlands → Engels als terugval wanneer er niets is ingesteld.
 */
object TrackChooser {

    fun choose(audio: List<StreamInfo>, subtitles: List<StreamInfo>, prefs: LanguagePrefs): TrackChoice {
        val a = chooseAudio(audio, prefs)
        val audioLang = audio.firstOrNull { it.index == a }?.language
        return TrackChoice(a, chooseSubtitle(subtitles, prefs, audioLang))
    }

    fun chooseAudio(audio: List<StreamInfo>, prefs: LanguagePrefs): Int? {
        if (audio.isEmpty()) return null
        val internal = audio.filter { !it.isExternal }.ifEmpty { audio }
        fun inLang(lang: String?) = lang?.let { l ->
            val n = normalizeLanguage(l)
            internal.filter { normalizeLanguage(it.language) == n }
                .sortedWith(compareByDescending<StreamInfo> { it.isDefault }.thenByDescending { it.channels ?: 0 })
                .firstOrNull()
        }
        prefs.serverAudioIndex?.let { i -> if (audio.any { it.index == i }) return i }
        if (prefs.serverWantsOriginal) {
            // Het standaardspoor telt hier pas als laatste: dat is bij meertalige releases vaak een nasynchronisatie.
            return (original(internal, prefs.originalLanguage) ?: inLang("eng")
                ?: internal.firstOrNull { it.isDefault } ?: internal.first()).index
        }
        prefs.audioLanguage.takeUnless { it.isNullOrBlank() }?.let { inLang(it)?.let { s -> return s.index } }
        if (prefs.preferOriginalLanguage) {
            original(internal, prefs.originalLanguage)?.let { return it.index }
            internal.firstOrNull { it.isDefault }?.let { return it.index }
        }
        if (prefs.audioLanguage.isNullOrBlank()) {
            for (l in prefs.fallbackLanguages) inLang(l)?.let { return it.index }
        }
        if (prefs.playDefaultAudioTrack) internal.firstOrNull { it.isDefault }?.let { return it.index }
        return internal.first().index
    }

    /**
     * Het spoor in de originele taal. Is die taal bekend, dan telt alleen die (een los "original"-vlaggetje kan fout
     * staan); anders het spoor dat als origineel is gemarkeerd.
     */
    private fun original(audio: List<StreamInfo>, language: String?): StreamInfo? {
        val want = normalizeLanguage(language) ?: return audio.firstOrNull { it.isOriginal }
        return audio.filter { normalizeLanguage(it.language) == want }
            .sortedWith(compareByDescending<StreamInfo> { it.isOriginal }.thenByDescending { it.isDefault }.thenByDescending { it.channels ?: 0 })
            .firstOrNull()
    }

    fun chooseSubtitle(subs: List<StreamInfo>, prefs: LanguagePrefs, audioLanguage: String?): Int? {
        if (subs.isEmpty()) return null
        val subLangs = (listOfNotNull(prefs.subtitleLanguage?.takeIf { it.isNotBlank() }) +
            if (prefs.subtitleLanguage.isNullOrBlank()) prefs.fallbackLanguages else emptyList())
            .map { normalizeLanguage(it) }
        val audioLang = normalizeLanguage(audioLanguage)

        fun inLangs(pool: List<StreamInfo>): StreamInfo? {
            for (l in subLangs) {
                pool.filter { normalizeLanguage(it.language) == l }
                    .sortedWith(compareBy<StreamInfo> { it.isForced }.thenBy { it.isHearingImpaired }.thenByDescending { it.isDefault })
                    .firstOrNull()?.let { return it }
            }
            return null
        }
        fun forced(): StreamInfo? {
            val f = subs.filter { it.isForced }
            return f.firstOrNull { normalizeLanguage(it.language) == audioLang }
                ?: f.firstOrNull { normalizeLanguage(it.language) in subLangs }
                ?: f.firstOrNull()
        }
        // "Voorkeur originele taal" zonder expliciete modus: alleen ondertitels als we de taal niet verstaan.
        val mode = if (prefs.preferOriginalLanguage && prefs.subtitleMode == SubtitlePlaybackMode.DEFAULT)
            SubtitlePlaybackMode.SMART else prefs.subtitleMode

        return when (mode) {
            SubtitlePlaybackMode.NONE -> null
            SubtitlePlaybackMode.ONLY_FORCED -> forced()?.index
            SubtitlePlaybackMode.ALWAYS -> (inLangs(subs.filter { !it.isForced }) ?: inLangs(subs) ?: subs.firstOrNull { !it.isForced } ?: subs.first()).index
            SubtitlePlaybackMode.SMART -> {
                val understood = audioLang != null && audioLang in subLangs
                if (understood) forced()?.index else (inLangs(subs.filter { !it.isForced }) ?: forced())?.index
            }
            SubtitlePlaybackMode.DEFAULT -> {
                val flagged = subs.filter { it.isDefault || it.isForced }
                (inLangs(flagged) ?: flagged.firstOrNull())?.index
            }
        }
    }

    private val BIBLIOGRAPHIC = mapOf(
        "dut" to "nld", "ger" to "deu", "fre" to "fra", "chi" to "zho", "cze" to "ces", "gre" to "ell",
        "per" to "fas", "rum" to "ron", "slo" to "slk", "alb" to "sqi", "arm" to "hye", "baq" to "eus",
        "bur" to "mya", "geo" to "kat", "ice" to "isl", "mac" to "mkd", "mao" to "mri", "may" to "msa",
        "tib" to "bod", "wel" to "cym",
    )

    /** "nl", "dut", "nld", "nl-BE" → "nld". Onbekend/"und" → null. */
    fun normalizeLanguage(code: String?): String? {
        val c = code?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')
        if (c.isNullOrEmpty() || c == "und" || c == "unk" || c == "mis" || c == "zxx") return null
        BIBLIOGRAPHIC[c]?.let { return it }
        if (c.length == 2) return runCatching { Locale.forLanguageTag(c).isO3Language }.getOrNull()?.ifEmpty { null } ?: c
        return c
    }
}
