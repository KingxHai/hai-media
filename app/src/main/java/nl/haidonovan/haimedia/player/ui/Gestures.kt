package nl.haidonovan.haimedia.player.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.composed
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Wat de gebarenlaag meldt. Zones: links = −1, midden = 0, rechts = +1. */
interface GestureListener {
    fun onTap()
    /** Dubbeltik (of vervolgtik kort daarna) in een zone. */
    fun onDoubleTap(zone: Int)
    fun onScrubStart()
    /** Genormaliseerde horizontale afstand vanaf het startpunt (dx / breedte). */
    fun onScrub(n: Float)
    fun onScrubEnd()
    fun onLevelStart(kind: LevelKind)
    /** Verticale fractie sinds vorige melding (omhoog = positief). */
    fun onLevel(kind: LevelKind, delta: Float)
    fun onLevelEnd()
    fun onDive()
    fun onSurface()
    fun onPinch(zoomIn: Boolean)
}

private enum class Mode { NONE, SCRUB, BRIGHT, VOLUME, DIVE, PINCH }

/**
 * MX-standaard gebaren: dubbeltik ±10 s, links verticaal = helderheid, rechts = volume,
 * horizontaal slepen = scrubben (draaiknop), knijpen = passend/vullen, midden omlaag = Onder water.
 * Slepen begint niet in de randzones van het systeem (terug-gebaar, meldingen, home-balk).
 * [surfaceOnly]: alleen tikken + omhoog vegen (in Onder water).
 */
fun Modifier.playerGestures(listener: GestureListener, enabled: Boolean, surfaceOnly: Boolean = false): Modifier = composed {
    val vc = LocalViewConfiguration.current
    if (!enabled) return@composed this
    this.pointerInput(surfaceOnly) {
        val edgeX = 28.dp.toPx()
        val edgeY = 44.dp.toPx()
        val slop = vc.touchSlop
        val doubleTapMs = vc.doubleTapTimeoutMillis
        var lastTapAt = 0L
        var lastTapZone = 99
        var lastSeekAt = 0L
        var lastSeekZone = 99
        var pendingTap: Job? = null
        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                val start = down.position
                val zone = when {
                    start.x < w / 3f -> -1
                    start.x > w * 2f / 3f -> 1
                    else -> 0
                }
                val inEdge = start.x < edgeX || start.x > w - edgeX || start.y < edgeY || start.y > h - edgeY
                var mode = Mode.NONE
                var total = Offset.Zero
                var zoom = 1f
                var lastY = start.y
                var dived = false
                while (true) {
                    val ev = awaitPointerEvent()
                    val pressed = ev.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2 && !surfaceOnly && (mode == Mode.NONE || mode == Mode.PINCH)) {
                        mode = Mode.PINCH
                        zoom *= ev.calculateZoom()
                        ev.changes.forEach { it.consume() }
                        continue
                    }
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    total += ch.positionChange()
                    if (mode == Mode.NONE && total.getDistance() > slop && !inEdge) {
                        val horizontal = abs(total.x) > abs(total.y)
                        mode = when {
                            surfaceOnly -> if (!horizontal && total.y < 0) Mode.DIVE else Mode.NONE
                            horizontal -> Mode.SCRUB
                            zone == -1 -> Mode.BRIGHT
                            zone == 1 -> Mode.VOLUME
                            else -> Mode.DIVE
                        }
                        when (mode) {
                            Mode.SCRUB -> listener.onScrubStart()
                            Mode.BRIGHT -> listener.onLevelStart(LevelKind.BRIGHTNESS)
                            Mode.VOLUME -> listener.onLevelStart(LevelKind.VOLUME)
                            else -> {}
                        }
                        lastY = ch.position.y
                    }
                    when (mode) {
                        Mode.SCRUB -> listener.onScrub(total.x / w)
                        Mode.BRIGHT, Mode.VOLUME -> {
                            val d = (lastY - ch.position.y) / (h * 0.8f)
                            lastY = ch.position.y
                            listener.onLevel(if (mode == Mode.BRIGHT) LevelKind.BRIGHTNESS else LevelKind.VOLUME, d)
                        }
                        Mode.DIVE -> if (!dived) {
                            val needed = 56.dp.toPx()
                            if (!surfaceOnly && total.y > needed) { dived = true; listener.onDive() }
                            if (surfaceOnly && total.y < -needed) { dived = true; listener.onSurface() }
                        }
                        else -> {}
                    }
                    if (mode != Mode.NONE) ch.consume()
                }
                when (mode) {
                    Mode.SCRUB -> listener.onScrubEnd()
                    Mode.BRIGHT, Mode.VOLUME -> listener.onLevelEnd()
                    Mode.PINCH -> if (zoom > 1.12f) listener.onPinch(true) else if (zoom < 0.89f) listener.onPinch(false)
                    Mode.NONE -> if (total.getDistance() <= slop) {
                        // Tik: dubbeltik/vervolgtik zoeken, anders (na de wachttijd) OSD tonen/verbergen
                        val now = System.currentTimeMillis()
                        if (!surfaceOnly && zone != 0 && zone == lastSeekZone && now - lastSeekAt < 700) {
                            pendingTap?.cancel()
                            lastSeekAt = now
                            listener.onDoubleTap(zone)
                        } else if (!surfaceOnly && now - lastTapAt < doubleTapMs && zone == lastTapZone) {
                            pendingTap?.cancel()
                            lastTapAt = 0
                            if (zone != 0) { lastSeekAt = now; lastSeekZone = zone }
                            listener.onDoubleTap(zone)
                        } else {
                            lastTapAt = now
                            lastTapZone = zone
                            pendingTap?.cancel()
                            pendingTap = launch {
                                delay(if (surfaceOnly) 0 else doubleTapMs)
                                listener.onTap()
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
    }
}
