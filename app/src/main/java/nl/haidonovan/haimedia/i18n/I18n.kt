package nl.haidonovan.haimedia.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Taal van de app: Nederlands of Engels.
 *
 * - **Automatisch** (standaard): volgt de taal van de telefoon (Nederlands → Nederlands, anders Engels).
 * - Of vast gekozen via Ik → Taal. Op Android 13+ is dat Androids eigen taal-per-app
 *   (ook te zien in de systeeminstellingen); daaronder bewaren we de keuze zelf.
 *
 * Teksten staan in de code als [tr]`("Nederlands", "English")`: werkt overal (Compose, ViewModels,
 * de speler, pure logica en unit tests) zonder Context, en de compiler dwingt af dat beide talen er zijn.
 * Datums/getallen via [locale].
 */
enum class AppLanguage(val tag: String?) { AUTO(null), NL("nl"), EN("en") }

object I18n {
    @Volatile var mode: AppLanguage = AppLanguage.AUTO
        private set

    /** Alleen voor tests: forceer een taal. */
    @Volatile var testOverride: Boolean? = null

    val isNl: Boolean
        get() = testOverride ?: when (mode) {
            AppLanguage.NL -> true
            AppLanguage.EN -> false
            AppLanguage.AUTO -> Locale.getDefault().language == "nl"
        }

    /** Locale voor datums, tijden en getallen. Engels = Brits (23 November, 22:07). */
    val locale: Locale get() = if (isNl) DUTCH else Locale.UK

    /** Taalcode voor servers (Jellyseerr/TMDB): "nl" of "en". */
    val code: String get() = if (isNl) "nl" else "en"

    private val DUTCH = Locale.forLanguageTag("nl-NL")
    private const val PREFS = "app_language"

    /** Bij het opstarten (Application.onCreate). */
    fun init(context: Context) {
        mode = if (Build.VERSION.SDK_INT >= 33) {
            val lm = context.getSystemService(LocaleManager::class.java)
            when (lm?.applicationLocales?.takeIf { !it.isEmpty }?.get(0)?.language) {
                "nl" -> AppLanguage.NL
                "en" -> AppLanguage.EN
                else -> AppLanguage.AUTO
            }
        } else {
            val tag = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", null)
            AppLanguage.entries.firstOrNull { it.name == tag } ?: AppLanguage.AUTO
        }
    }

    /** Kies een taal. Daarna de app opnieuw opbouwen (zie MainActivity.restartForLanguage). */
    fun set(context: Context, value: AppLanguage) {
        mode = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mode", value.name).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (value.tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(value.tag)
        }
    }

    /** Label voor de instelling, in de taal zelf (zo vindt iedereen zijn taal terug). */
    fun label(value: AppLanguage): String = when (value) {
        AppLanguage.AUTO -> tr("Automatisch (taal van je telefoon)", "Automatic (phone language)")
        AppLanguage.NL -> "Nederlands"
        AppLanguage.EN -> "English"
    }
}

/** Tekst in de actieve taal. */
fun tr(nl: String, en: String): String = if (I18n.isNl) nl else en

/** Enkelvoud/meervoud: `plural(n, "seizoen", "seizoenen", "season", "seasons")` → "3 seizoenen". */
fun plural(n: Int, nlOne: String, nlMany: String, enOne: String, enMany: String): String =
    "$n " + if (n == 1) tr(nlOne, enOne) else tr(nlMany, enMany)

/** Kommagetal in de actieve taal: 7,2 / 7.2. */
fun dec(value: Double, decimals: Int = 1): String = String.format(I18n.locale, "%.${decimals}f", value)
