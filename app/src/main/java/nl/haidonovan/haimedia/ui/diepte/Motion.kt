package nl.haidonovan.haimedia.ui.diepte

import android.app.ActivityManager
import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Bewegingstaal van Diepte: drijvend, niet stuiterend. Veren met hoge demping (~0.85),
 * diepte via schaal + dimmen (nooit blur). Respecteert "animaties verwijderen".
 */
object HaiMotion {
    const val DAMPING = 0.85f
    /** Schaal van een "gezonken" laag/kaart. */
    const val SUNKEN_SCALE = 0.94f
    /** Zwarte sluier over gezonken lagen (≈60% helderheid). */
    const val SUNKEN_DIM = 0.4f
    /** Focus op TV: kaart komt iets omhoog. */
    const val RISE_SCALE = 1.06f

    /** Ruimtelijke veer (positie, grootte, schaal). */
    fun <T> spatial(reduce: Boolean = false, stiffness: Float = 380f): FiniteAnimationSpec<T> =
        if (reduce) snap() else spring(dampingRatio = DAMPING, stiffness = stiffness)

    /** Effect-veer (kleur, alpha): geen doorschieten. */
    fun <T> effect(reduce: Boolean = false): FiniteAnimationSpec<T> =
        if (reduce) tween(150) else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)

    /** Kleurovergang van de achtergrond (spec: 300 ms cross-fade). */
    fun <T> colorFade(reduce: Boolean = false): AnimationSpec<T> = tween(if (reduce) 0 else 300)
}

/** true als de gebruiker "animaties verwijderen" aan heeft (animator-schaal 0): dan alleen cross-fades. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** true op zwakke apparaten: statische verlopen, geen shared-element-animatie. */
val LocalLowEnd = staticCompositionLocalOf { false }

fun Context.animationsRemoved(): Boolean =
    runCatching { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

/** Zwak apparaat: officieel low-RAM, of < 2,5 GB werkgeheugen (Chromecast HD / Fire TV Stick-klasse). */
fun Context.isLowEndDevice(): Boolean {
    val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
    if (am.isLowRamDevice) return true
    val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    return mem.totalMem in 1 until 2_500L * 1024 * 1024
}
