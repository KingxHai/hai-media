package nl.haidonovan.haimedia.player.osd

import kotlin.math.max
import kotlin.math.min

/** Trickplay-informatie van Jellyfin (één resolutie). */
data class TrickplaySpec(
    val width: Int,
    val height: Int,
    val tileWidth: Int,
    val tileHeight: Int,
    val thumbnailCount: Int,
    val intervalMs: Int,
)

/** Waar een trickplay-plaatje staat: welk tegelblad en welk vak (in pixels). */
data class TrickplayCell(val tileIndex: Int, val left: Int, val top: Int, val width: Int, val height: Int)

/** Pure geometrie voor de speler (unit-getest). */
object Geometry {

    fun trickplayCell(spec: TrickplaySpec, positionMs: Long): TrickplayCell? {
        if (spec.thumbnailCount <= 0 || spec.intervalMs <= 0 || spec.tileWidth <= 0 || spec.tileHeight <= 0) return null
        val index = (positionMs.coerceAtLeast(0) / spec.intervalMs).toInt().coerceAtMost(spec.thumbnailCount - 1)
        val perTile = spec.tileWidth * spec.tileHeight
        val within = index % perTile
        return TrickplayCell(
            tileIndex = index / perTile,
            left = (within % spec.tileWidth) * spec.width,
            top = (within / spec.tileWidth) * spec.height,
            width = spec.width,
            height = spec.height,
        )
    }

    /** Kies de trickplay-breedte die het dichtst bij [wanted] ligt. */
    fun pickTrickplayWidth(available: Collection<Int>, wanted: Int = 320): Int? =
        available.minByOrNull { kotlin.math.abs(it - wanted) }

    /** Beeldverhouding voor beeld-in-beeld binnen Android's grenzen (1:2.39 … 2.39:1), als teller/noemer. */
    fun pipAspect(videoWidth: Int, videoHeight: Int): Pair<Int, Int> {
        if (videoWidth <= 0 || videoHeight <= 0) return 16 to 9
        val r = videoWidth.toDouble() / videoHeight
        return when {
            r > 2.39 -> 239 to 100
            r < 1 / 2.39 -> 100 to 239
            else -> videoWidth to videoHeight
        }
    }

    /**
     * Rechthoek (l, t, r, b) waarin het beeld werkelijk zichtbaar is binnen een view van [viewW]×[viewH],
     * bij passend (fit) of vullend (zoom) schalen. Ondertitels horen hierbinnen (niet in de zwarte balken).
     */
    fun visibleVideoRect(viewW: Int, viewH: Int, videoAspect: Float, zoom: Boolean): IntArray {
        if (viewW <= 0 || viewH <= 0 || videoAspect <= 0f) return intArrayOf(0, 0, viewW, viewH)
        val viewAspect = viewW.toFloat() / viewH
        val (w, h) = if ((videoAspect > viewAspect) xor zoom) viewW.toFloat() to viewW / videoAspect
        else viewH * videoAspect to viewH.toFloat()
        val l = ((viewW - w) / 2).toInt()
        val t = ((viewH - h) / 2).toInt()
        return intArrayOf(max(0, l), max(0, t), min(viewW, l + w.toInt()), min(viewH, t + h.toInt()))
    }
}
