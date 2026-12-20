package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

/**
 * "Geen spoilers" (Ik → Geen spoilers, standaard uit): één centrale plek, zodat schermen geen eigen logica hebben.
 *
 * Verborgen wordt een **onbekeken aflevering** (UserData.played == false) die je niet zelf geopend hebt:
 * beeld vervaagd ([spoilerBlur]: Android 12+ echte blur; 10/11 een piepklein beeld opgeschaald via
 * [spoilerUrl] + donkere laag), samenvatting → "Samenvatting verborgen", titel → "Aflevering N".
 * Eén item tonen kan met het oogje ([SpoilerRevealButton]) en geldt voor deze sessie (tot de app stopt).
 *
 * Films niet: een filmtitel en -poster zijn juist hoe je hem kiest, en de samenvatting lees je bewust op de
 * detailpagina. Afleveringsbeelden en -titels verraden wel wat er gebeurt (wie er nog leeft, wie trouwt…).
 *
 * Gebruik in Compose: [hidesSpoilers], [spoilerSafeTitle], [spoilerSafeOverview], [spoilerSafeUrl],
 * `Modifier.spoilerBlur(item)`, [withoutSpoilers] (voor al opgebouwde regels als "S2 E4 · Titel").
 * Buiten Compose (speler): [Spoilers.hidesEpisode]. State is snapshot-state: lezen tijdens compositie
 * hercomponeert vanzelf als de instelling of een "toon" verandert.
 */
object Spoilers {
    private const val PREFS = "spoilers"
    private const val KEY = "enabled"
    private var appContext: Context? = null

    var enabled by mutableStateOf(false)
        private set

    private val revealed = mutableStateSetOf<UUID>()

    /** Bij het opstarten (Application.onCreate). */
    fun init(context: Context) {
        appContext = context.applicationContext
        enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }

    fun update(value: Boolean) {
        enabled = value
        if (!value) { revealed.clear(); revealedSeries.clear() }
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean(KEY, value)?.apply()
    }

    /** Toon dit ene item (tot de app stopt). */
    fun reveal(id: UUID) { revealed.add(id) }
    fun isRevealed(id: UUID): Boolean = id in revealed

    /**
     * Hele serie tonen (deze sessie): de knop "Spoilers tonen" op de serie-/seizoen-/afleveringspagina. Vooral voor
     * TV, waar het oogje per kaart niet te bereiken is (kaarten zijn daar één focusdoel).
     */
    private val revealedSeries = mutableStateSetOf<UUID>()
    fun revealSeries(seriesId: UUID, show: Boolean) { if (show) revealedSeries.add(seriesId) else revealedSeries.remove(seriesId) }
    fun isSeriesRevealed(seriesId: UUID?): Boolean = seriesId != null && seriesId in revealedSeries

    /** Pure regel (unit-getest). */
    fun shouldHide(enabled: Boolean, isEpisode: Boolean, played: Boolean, revealed: Boolean): Boolean =
        enabled && isEpisode && !played && !revealed

    /** Voor plekken zonder BaseItemDto (speler, Logboek). */
    fun hidesEpisode(id: UUID, played: Boolean, isEpisode: Boolean = true): Boolean =
        shouldHide(enabled, isEpisode, played, isRevealed(id))

    fun hides(item: BaseItemDto?): Boolean =
        item != null && shouldHide(enabled, item.type == BaseItemKind.EPISODE, item.userData?.played == true, isRevealed(item.id) || isSeriesRevealed(item.seriesId))

    /** "Aflevering 4" (of "Aflevering" zonder nummer). */
    fun episodeTitle(index: Int?): String = if (index != null) tr("Aflevering $index", "Episode $index") else tr("Aflevering", "Episode")

    fun chapterTitle(index: Int): String = tr("Hoofdstuk ${index + 1}", "Chapter ${index + 1}")

    val hiddenOverview: String get() = tr("Samenvatting verborgen", "Summary hidden")

    /**
     * Haalt [name] uit een samengestelde regel ("S2 E4 · Titel · 45 min" → "S2 E4 · 45 min").
     * Leeg resultaat → null.
     */
    fun scrub(text: String?, name: String?, hide: Boolean): String? {
        if (text == null || !hide || name.isNullOrBlank()) return text
        return text.split(" · ").filter { it.trim() != name.trim() }.joinToString(" · ").ifBlank { null }
    }

    /**
     * Alleen het eigen beeld van de aflevering verraadt iets; valt een kaart terug op de serie-poster of
     * -achtergrond, dan blijft die gewoon scherp.
     */
    fun hidesImage(hide: Boolean, url: String?, id: UUID): Boolean =
        hide && url != null && (url.contains("/Items/$id/") || url.contains("/Items/${id.toString().replace("-", "")}/"))

    private val SIZE = Regex("([?&])max(Width|Height)=\\d+")

    /** Zelfde beeld, maar piepklein (48 px): opgeschaald is het vaag, en laden kost bijna niets. */
    fun lowRes(url: String?): String? {
        if (url == null) return null
        return if (SIZE.containsMatchIn(url)) url.replace(SIZE, "$1max$2=$LOW_RES")
        else url + (if ('?' in url) "&" else "?") + "maxWidth=$LOW_RES"
    }

    private const val LOW_RES = 48
}

/**
 * `null` = volg de instelling. Een scherm kan het lokaal uitzetten (`provides false`), bv. voor het item dat
 * je zelf opende. Standaard niet gezet.
 */
val LocalSpoilerFree = compositionLocalOf<Boolean?> { null }

@Composable
fun BaseItemDto.hidesSpoilers(): Boolean = (LocalSpoilerFree.current ?: Spoilers.enabled) && Spoilers.hides(this)

/** Afleveringstitel, of "Aflevering N" als hij verborgen is. Andere items: hun naam. */
@Composable
fun BaseItemDto.spoilerSafeTitle(): String = if (hidesSpoilers()) Spoilers.episodeTitle(indexNumber) else name.orEmpty()

@Composable
fun BaseItemDto.spoilerSafeOverview(): String? = overview?.let { if (hidesSpoilers()) Spoilers.hiddenOverview else it }

/** Beeld-URL: piepklein als het een spoiler is (Android 10/11 heeft geen blur; op 12+ blurt [spoilerBlur] erbovenop). */
@Composable
fun spoilerSafeUrl(item: BaseItemDto, url: String?): String? = if (Spoilers.hidesImage(item.hidesSpoilers(), url, item.id)) Spoilers.lowRes(url) else url

/** Regel waar de afleveringstitel al in zit ("S2 E4 · Titel"): titel eruit als hij verborgen is. */
@Composable
fun String?.withoutSpoilers(item: BaseItemDto): String? = Spoilers.scrub(this, item.name, item.hidesSpoilers())

@Composable
fun Modifier.spoilerBlur(item: BaseItemDto): Modifier = spoilerBlur(item.hidesSpoilers())

/** Vervagen: Android 12+ `blur`, daaronder alleen een donkere laag (het beeld is dan al piepklein, zie [Spoilers.lowRes]). */
fun Modifier.spoilerBlur(hide: Boolean): Modifier {
    if (!hide) return this
    val blurred = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) blur(20.dp, BlurredEdgeTreatment.Rectangle) else this
    val alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.2f else 0.45f
    return blurred.drawWithContent {
        drawContent()
        drawRect(HaiColors.Abyss.copy(alpha = alpha))
    }
}

/**
 * Oogje op een vervaagd beeld: tik = dit item tonen (deze sessie). Niet focusbaar (op TV is de kaart één
 * focusdoel); op TV gebruik je "Spoilers tonen" op de serie-/afleveringspagina (of zet je de instelling uit).
 */
@Composable
fun BoxScope.SpoilerRevealButton(hide: Boolean, id: UUID, modifier: Modifier = Modifier) {
    if (!hide) return
    Box(
        modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape)
            .background(HaiColors.Abyss.copy(alpha = 0.7f))
            .focusProperties { canFocus = false }
            .clickable(onClickLabel = tr("Tik om te tonen", "Tap to show")) { Spoilers.reveal(id) },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.VisibilityOff, tr("Verborgen, tik om te tonen", "Hidden, tap to show"), Modifier.size(16.dp), tint = HaiColors.Schuim) }
}

@Composable
fun BoxScope.SpoilerRevealButton(item: BaseItemDto, modifier: Modifier = Modifier) =
    SpoilerRevealButton(item.hidesSpoilers(), item.id, modifier)

// --- Speler (PlayerMeta heeft geen BaseItemDto) ----------------------------------------------

/** Het spelende item verbergt trickplay vooruit en hoofdstuknamen/-beelden (onbekeken aflevering). */
fun nl.haidonovan.haimedia.data.PlayerMeta.hidesSpoilers(): Boolean = isEpisode && Spoilers.hidesEpisode(itemId, played)

/** Andere aflevering in de speler (volgende, Onder water); de huidige niet: die heb je zelf gekozen. */
fun nl.haidonovan.haimedia.data.EpisodeCard.hidesSpoilers(): Boolean = !isCurrent && Spoilers.hidesEpisode(id, played)

/** "S1 E3 · Titel", of alleen "S1 E3" als de titel verborgen is. */
fun nl.haidonovan.haimedia.data.EpisodeCard.spoilerSafeLine(): String =
    if (hidesSpoilers()) label.ifBlank { Spoilers.episodeTitle(index) } else listOf(label, title).filter { it.isNotBlank() }.joinToString(" · ")

fun nl.haidonovan.haimedia.data.EpisodeCard.spoilerSafeImage(): String? = if (hidesSpoilers()) Spoilers.lowRes(imageUrl) else imageUrl

/** Hoofdstuknaam, of "Hoofdstuk 3" bij een onbekeken aflevering. */
fun nl.haidonovan.haimedia.data.ChapterMark.spoilerSafeName(meta: nl.haidonovan.haimedia.data.PlayerMeta?): String =
    if (meta?.hidesSpoilers() == true) Spoilers.chapterTitle(index) else name
