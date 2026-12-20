package nl.haidonovan.haimedia.player

import nl.haidonovan.haimedia.i18n.tr

import org.jellyfin.sdk.model.api.SubtitlePlaybackMode

/** Wanneer ondertitels standaard aan gaan (eigen keuze; `null` in [SubtitleSettings] = zoals op de server). */
enum class SubtitleMode(val key: String, private val nl: String, private val en: String, private val nlDetail: String, private val enDetail: String, val server: SubtitlePlaybackMode) {
    ALWAYS("altijd", "Altijd", "Always", "Altijd ondertitels in je taal", "Always subtitles in your language", SubtitlePlaybackMode.ALWAYS),
    SMART("andere_taal", "Alleen bij andere taal", "Only for other languages", "Als het geluid niet in je eigen taal is", "When the audio isn't in your own language", SubtitlePlaybackMode.SMART),
    ONLY_FORCED("geforceerd", "Alleen geforceerd", "Forced only", "Alleen vertaalde stukjes (bv. buitenaardse taal)", "Only translated bits (e.g. alien languages)", SubtitlePlaybackMode.ONLY_FORCED),
    OFF("uit", "Uit", "Off", "Nooit automatisch", "Never automatically", SubtitlePlaybackMode.NONE);

    val label: String get() = tr(nl, en)
    val detail: String get() = tr(nlDetail, enDetail)

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key }

        /** Label van de serverinstelling, voor "Zoals op de server (…)". */
        fun serverLabel(m: SubtitlePlaybackMode?): String = when (m) {
            SubtitlePlaybackMode.ALWAYS -> tr("altijd", "always")
            SubtitlePlaybackMode.SMART -> tr("bij andere taal", "for other languages")
            SubtitlePlaybackMode.ONLY_FORCED -> tr("alleen geforceerd", "forced only")
            SubtitlePlaybackMode.NONE -> tr("uit", "off")
            SubtitlePlaybackMode.DEFAULT, null -> tr("standaard", "default")
        }
    }
}

enum class SubtitleSize(val key: String, private val nl: String, private val en: String, val scale: Float) {
    SMALL("klein", "Klein", "Small", 0.8f),
    NORMAL("normaal", "Normaal", "Normal", 1.0f),
    LARGE("groot", "Groot", "Large", 1.25f),
    XL("extra_groot", "Extra groot", "Extra large", 1.5f);

    val label: String get() = tr(nl, en)

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

enum class SubtitleColor(val key: String, private val nl: String, private val en: String, val argb: Int) {
    WHITE("wit", "Wit", "White", 0xFFFFFFFF.toInt()),
    YELLOW("geel", "Geel", "Yellow", 0xFFFFE14D.toInt()),
    /** Biolicht uit het Diepte-palet. */
    BIOLICHT("biolicht", "Biolicht", "Biolicht (teal)", 0xFF4FE0C1.toInt());

    val label: String get() = tr(nl, en)

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: WHITE
    }
}

enum class SubtitleBackground(val key: String, private val nl: String, private val en: String) {
    NONE("geen", "Geen", "None"),
    BOX("vlak", "Half doorzichtig vlak", "Semi-transparent box"),
    OUTLINE("rand", "Alleen rand", "Outline only");

    val label: String get() = tr(nl, en)

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: OUTLINE
    }
}

/** Alle ondertitelinstellingen (DataStore "subtitles", zie [SubtitlePrefs]). */
data class SubtitleSettings(
    /** ISO 639-2/T ("nld", "eng"); `null` = zoals op de server. */
    val language: String? = null,
    /** `null` = zoals op de server (UserConfiguration.subtitleMode). */
    val mode: SubtitleMode? = null,
    val size: SubtitleSize = SubtitleSize.NORMAL,
    val color: SubtitleColor = SubtitleColor.WHITE,
    val background: SubtitleBackground = SubtitleBackground.OUTLINE,
    /** Stijl van Android (Toegankelijkheid → Ondertiteling) gebruiken in plaats van de eigen stijl. */
    val useSystemStyle: Boolean = false,
)

/**
 * Kleuren voor `CaptionStyleCompat` (Media3), los van Android zodat het testbaar is.
 * [edge]: 0 = geen, 1 = rand (outline), 2 = schaduw — zelfde waarden als CaptionStyleCompat.EDGE_TYPE_*.
 */
data class CaptionColors(val foreground: Int, val background: Int, val window: Int, val edge: Int, val edgeColor: Int)

object SubtitleRules {

    const val EDGE_NONE = 0
    const val EDGE_OUTLINE = 1
    const val EDGE_DROP_SHADOW = 2
    private const val TRANSPARENT = 0x00000000
    private const val BLACK = 0xFF000000.toInt()
    /** Zwart op ~60 %: leesbaar, het beeld schemert er nog door. */
    private const val BOX = 0x99000000.toInt()

    /**
     * Combineert de serverinstellingen met de eigen keuze: wat de gebruiker in de app kiest wint,
     * de rest komt van de server. Met een eigen taal vervalt de terugval (Nederlands → Engels).
     */
    fun languagePrefs(base: LanguagePrefs, s: SubtitleSettings): LanguagePrefs = base.copy(
        subtitleLanguage = s.language?.let { TrackChooser.normalizeLanguage(it) ?: it } ?: base.subtitleLanguage,
        subtitleMode = s.mode?.server ?: base.subtitleMode,
    )

    fun colors(s: SubtitleSettings): CaptionColors = when (s.background) {
        SubtitleBackground.NONE -> CaptionColors(s.color.argb, TRANSPARENT, TRANSPARENT, EDGE_DROP_SHADOW, BLACK)
        SubtitleBackground.BOX -> CaptionColors(s.color.argb, BOX, TRANSPARENT, EDGE_NONE, TRANSPARENT)
        SubtitleBackground.OUTLINE -> CaptionColors(s.color.argb, TRANSPARENT, TRANSPARENT, EDGE_OUTLINE, BLACK)
    }

    /** ISO 639-2/T → (Nederlandse naam, Engelse naam). */
    private val NAMES: List<Triple<String, String, String>> = listOf(
        Triple("nld", "Nederlands", "Dutch"), Triple("eng", "Engels", "English"),
        Triple("ara", "Arabisch", "Arabic"), Triple("bul", "Bulgaars", "Bulgarian"), Triple("zho", "Chinees", "Chinese"),
        Triple("dan", "Deens", "Danish"), Triple("deu", "Duits", "German"), Triple("est", "Estisch", "Estonian"),
        Triple("fin", "Fins", "Finnish"), Triple("fra", "Frans", "French"), Triple("ell", "Grieks", "Greek"),
        Triple("heb", "Hebreeuws", "Hebrew"), Triple("hin", "Hindi", "Hindi"), Triple("hun", "Hongaars", "Hungarian"),
        Triple("ind", "Indonesisch", "Indonesian"), Triple("ita", "Italiaans", "Italian"), Triple("jpn", "Japans", "Japanese"),
        Triple("kor", "Koreaans", "Korean"), Triple("hrv", "Kroatisch", "Croatian"), Triple("lav", "Lets", "Latvian"),
        Triple("lit", "Litouws", "Lithuanian"), Triple("nor", "Noors", "Norwegian"), Triple("ukr", "Oekraïens", "Ukrainian"),
        Triple("pol", "Pools", "Polish"), Triple("por", "Portugees", "Portuguese"), Triple("ron", "Roemeens", "Romanian"),
        Triple("rus", "Russisch", "Russian"), Triple("srp", "Servisch", "Serbian"), Triple("slk", "Slowaaks", "Slovak"),
        Triple("slv", "Sloveens", "Slovenian"), Triple("spa", "Spaans", "Spanish"), Triple("tha", "Thai", "Thai"),
        Triple("ces", "Tsjechisch", "Czech"), Triple("tur", "Turks", "Turkish"), Triple("vie", "Vietnamees", "Vietnamese"),
        Triple("swe", "Zweeds", "Swedish"),
    )

    /** Talen voor de keuzelijst (code → naam in de app-taal); Nederlands en Engels bovenaan, de rest op naam. */
    val LANGUAGES: List<Pair<String, String>>
        get() {
            val all = NAMES.map { it.first to tr(it.second, it.third) }
            return all.take(2) + all.drop(2).sortedBy { it.second }
        }

    fun languageName(code: String?): String? {
        val n = TrackChooser.normalizeLanguage(code) ?: return null
        return LANGUAGES.firstOrNull { it.first == n }?.second ?: n
    }
}
