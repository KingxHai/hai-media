package nl.haidonovan.haimedia.player

import android.content.Context
import android.os.Build
import android.view.Display
import android.view.Window
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.math.abs
import kotlin.math.roundToInt

private val Context.displayDataStore by preferencesDataStore("display")

/**
 * Beeldfrequentie aanpassen aan de film (Android TV): een 23,976 fps-film op een 60 Hz-scherm hapert (3:2-pulldown),
 * dus vóór het afspelen vraagt de speler het scherm om een modus met dezelfde resolutie en een verversing die een
 * veelvoud van de fps is (23,976 → 23,976/47,952 Hz, 25 → 25/50 Hz, …). Bij het sluiten gaat het scherm terug naar
 * wat het systeem kiest. Via `WindowManager.LayoutParams.preferredDisplayModeId` (zoals Kodi en de officiële
 * Jellyfin-tv-app); het scherm kan 1–2 s zwart worden bij de wissel.
 *
 * [pick] is puur (getest in FrameRateMatchTest).
 */
object FrameRateMatch {
    data class Mode(val id: Int, val width: Int, val height: Int, val refresh: Float)

    /**
     * Beste modus voor [fps], of null als er niets te wisselen valt (al goed, geen fps, of geen passende modus).
     * Alleen modi met de resolutie van [current] (geen resolutiewissel). Voorkeur: exact veelvoud met de kleinste
     * factor (native 24p/25p), anders een bijna-veelvoud (24 Hz voor 23,976: één hapering per ~40 s i.p.v. pulldown).
     */
    fun pick(modes: List<Mode>, current: Mode, fps: Float): Mode? {
        if (fps < 10f || fps > 125f) return null
        val sameRes = modes.filter { it.width == current.width && it.height == current.height }
        fun factor(m: Mode, tolerance: Float): Int? {
            val k = (m.refresh / fps).roundToInt()
            return if (k >= 1 && abs(m.refresh - k * fps) <= tolerance * k) k else null
        }
        // Exact: binnen 0,01 Hz per veelvoud (23,976 ≠ 24,000)
        if (factor(current, EXACT) != null) return null
        sameRes.mapNotNull { m -> factor(m, EXACT)?.let { m to it } }.minWithOrNull(compareBy({ it.second }, { -it.first.refresh }))
            ?.let { return it.first }
        // Bijna (≤ 0,1 %): beter dan pulldown, maar niet wisselen als de huidige ook al "bijna" is
        if (factor(current, near(fps)) != null) return null
        return sameRes.mapNotNull { m -> factor(m, near(fps))?.let { m to it } }.minByOrNull { it.second }?.first
    }

    private const val EXACT = 0.01f
    private fun near(fps: Float) = fps * 0.0011f

    /** Modi van het scherm van dit venster. */
    fun modes(display: Display): List<Mode> = display.supportedModes.map { Mode(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }

    private fun displayOf(window: Window): Display? =
        if (Build.VERSION.SDK_INT >= 30) window.context.display else @Suppress("DEPRECATION") window.windowManager.defaultDisplay

    /** Wisselt (indien nodig) naar de beste modus voor [fps]. Geeft de gekozen modus terug (voor Afspeelinfo). */
    fun apply(window: Window, fps: Float?): Mode? {
        val display = displayOf(window) ?: return null
        val cur = display.mode
        val current = Mode(cur.modeId, cur.physicalWidth, cur.physicalHeight, cur.refreshRate)
        val best = fps?.let { pick(modes(display), current, it) } ?: return null
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.id }
        return best
    }

    /** Terug naar de systeemkeuze (0 = geen voorkeur). */
    fun reset(window: Window) {
        if (window.attributes.preferredDisplayModeId != 0) window.attributes = window.attributes.apply { preferredDisplayModeId = 0 }
    }

    /** Instelling (DataStore "display"); standaard aan. Alleen zichtbaar en actief op TV. */
    class Prefs(context: Context) {
        private val store = context.applicationContext.displayDataStore
        private val key = booleanPreferencesKey("match_frame_rate")
        val enabled: Flow<Boolean> = store.data.map { it[key] ?: true }
        suspend fun current(): Boolean = enabled.first()
        suspend fun set(on: Boolean) { store.edit { it[key] = on } }
    }
}
