package nl.haidonovan.haimedia.ui.diepte

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import java.util.UUID

/**
 * "Duik": het beeld van een kaart groeit naadloos uit tot de backdrop van de detailpagina
 * (Compose SharedTransitionLayout). AppShell zet de scopes; schermen gebruiken alleen [diveImage]/[diveBounds].
 * Op zwakke apparaten of met "animaties verwijderen" is het een no-op (dan gewoon een cross-fade).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalNavScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Gedempte veer voor het groeien van het beeld: drijft op zijn plek, schiet niet door. */
@OptIn(ExperimentalSharedTransitionApi::class)
private val diveBoundsTransform = BoundsTransform { _: Rect, _: Rect ->
    spring(dampingRatio = HaiMotion.DAMPING, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = Rect.VisibilityThreshold)
}

/**
 * Waar een duik begon ("nu", "verder", "nieuw", …). Dezelfde titel kan op één scherm op meerdere plekken staan;
 * met de plek in de sleutel heeft elk exemplaar een eigen duik-element. De kaart zet de plek bij het tikken,
 * de detailpagina leest hem terug (ook bij Terug, zodat het beeld naar dezelfde kaart terugkrimpt).
 */
object DiveOrigin {
    private val map = java.util.concurrent.ConcurrentHashMap<UUID, String>()
    private val images = java.util.concurrent.ConcurrentHashMap<UUID, String>()
    fun set(id: UUID, origin: String, imageUrl: String? = null) {
        if (origin.isEmpty()) map.remove(id) else map[id] = origin
        if (imageUrl == null) images.remove(id) else images[id] = imageUrl
    }
    fun of(id: UUID): String = map[id].orEmpty()
    /** Beeld dat de kaart toonde: de detailpagina legt het eronder tot het grote beeld geladen is (geen leeg vlak tijdens de duik). */
    fun image(id: UUID): String? = images[id]
}

fun diveKey(id: UUID, origin: String = "") = if (origin.isEmpty()) "duik-$id" else "duik-$origin-$id"

/** Beeld dat meegroeit (zelfde item-id = zelfde element op kaart en detail). */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.diveImage(id: UUID, cornerRadius: Dp = 0.dp, origin: String = ""): Modifier {
    if (LocalLowEnd.current || LocalReduceMotion.current) return this
    val shared = LocalSharedScope.current ?: return this
    val anim = LocalNavScope.current ?: return this
    return with(shared) {
        this@diveImage.sharedBounds(
            rememberSharedContentState(diveKey(id, origin)),
            anim,
            enter = fadeIn(),
            exit = fadeOut(),
            boundsTransform = diveBoundsTransform,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(cornerRadius)),
        )
    }
}

/** Tekst/titel die meeglijdt (bv. titel op kaart → titel op detail). */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.diveBounds(key: String): Modifier {
    if (LocalLowEnd.current || LocalReduceMotion.current) return this
    val shared = LocalSharedScope.current ?: return this
    val anim = LocalNavScope.current ?: return this
    return with(shared) {
        this@diveBounds.sharedBounds(rememberSharedContentState(key), anim, boundsTransform = diveBoundsTransform)
    }
}

/**
 * Inhoud die tijdens de duik binnenkomt (titel, meta, knoppen): vervaagt in en drijft iets omhoog
 * terwijl het beeld nog groeit, zodat niets na afloop "opploept". [delayMs] verspringt de lagen.
 */
@Composable
fun Modifier.diveReveal(delayMs: Int = 120): Modifier {
    if (LocalReduceMotion.current) return this
    val anim = LocalNavScope.current ?: return this
    return with(anim) {
        this@diveReveal.animateEnterExit(
            enter = fadeIn(androidx.compose.animation.core.tween(durationMillis = 320, delayMillis = delayMs)) +
                androidx.compose.animation.slideInVertically(
                    androidx.compose.animation.core.tween(durationMillis = 380, delayMillis = delayMs,
                        easing = androidx.compose.animation.core.FastOutSlowInEasing),
                ) { it / 6 },
            exit = fadeOut(androidx.compose.animation.core.tween(durationMillis = 120)),
        )
    }
}
