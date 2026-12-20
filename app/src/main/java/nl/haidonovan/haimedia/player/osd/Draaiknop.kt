package nl.haidonovan.haimedia.player.osd

import nl.haidonovan.haimedia.i18n.tr

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sign

/** Soort haptische tik tijdens het scrubben (sterkste wint). */
enum class Detent { NONE, TICK, CHAPTER, SEGMENT }

/**
 * Rekenwerk van de draaiknop (signatuur uit richting "Instrument"), puur en unit-getest.
 * - Telefoon: hoe verder je sleept vanaf het startpunt, hoe grover de stappen.
 * - TV: links/rechts vasthouden versnelt 10 s → 30 s → 1 min → hoofdstuk.
 * - Hoofdstukken snappen; detents geven tikken (10 s), klikken (hoofdstuk) en dubbelklikken (segmentrand).
 */
object Draaiknop {

    /** Stapgrootte (ms) bij genormaliseerde afstand |n| = |dx| / breedte. */
    fun stepFor(n: Float): Long {
        val a = abs(n)
        return when {
            a < 0.10f -> 1_000
            a < 0.25f -> 5_000
            a < 0.45f -> 10_000
            a < 0.70f -> 30_000
            else -> 60_000
        }
    }

    /** Ruwe verschuiving (ms) bij genormaliseerde afstand n (−1..1): fijn bij het midden, grof aan de rand. */
    fun rawOffsetMs(n: Float): Long {
        val a = abs(n).coerceAtMost(1.5f).toDouble()
        val seconds = 90.0 * a + 600.0 * a * a * a
        return (sign(n) * seconds * 1000.0).roundToLong()
    }

    /**
     * Doelpositie bij slepen op het beeld.
     * @param startMs positie bij het begin van het slepen
     * @param n genormaliseerde horizontale afstand
     * @param chapters hoofdstukstarts (ms), voor snappen
     */
    fun dragTarget(startMs: Long, n: Float, durationMs: Long, chapters: List<Long> = emptyList()): Long {
        val step = stepFor(n)
        val off = rawOffsetMs(n)
        val quantized = (off.toDouble() / step).roundToLong() * step
        val raw = clamp(startMs + quantized, durationMs)
        return snapToChapter(raw, chapters, snapWindowMs(step), durationMs)
    }

    /** Venster waarbinnen een hoofdstuk "trekt". */
    fun snapWindowMs(step: Long): Long = maxOf(step, 4_000L)

    fun snapToChapter(target: Long, chapters: List<Long>, windowMs: Long, durationMs: Long): Long {
        val nearest = chapters.minByOrNull { abs(it - target) } ?: return target
        return if (abs(nearest - target) <= windowMs) clamp(nearest, durationMs) else target
    }

    /** Absolute positie bij slepen óp de waterlijn (fractie 0..1), met hoofdstuksnap binnen 1% van de duur. */
    fun barTarget(fraction: Float, durationMs: Long, chapters: List<Long> = emptyList()): Long {
        if (durationMs <= 0) return 0
        val raw = (fraction.coerceIn(0f, 1f) * durationMs).roundToLong()
        return snapToChapter(raw, chapters, maxOf(durationMs / 100, 1_000L), durationMs)
    }

    // --- TV: vasthouden ---------------------------------------------------------------------

    /** Stap per herhaling bij links/rechts vasthouden; null = spring naar het volgende hoofdstuk. */
    fun tvStepFor(holdMs: Long, hasChapters: Boolean): Long? = when {
        holdMs < 1_500 -> 10_000
        holdMs < 3_500 -> 30_000
        holdMs < 6_000 -> 60_000
        hasChapters -> null
        else -> 120_000
    }

    /** Eén TV-stap vanaf [currentMs] in richting [dir] (−1/+1). */
    fun tvNext(currentMs: Long, dir: Int, holdMs: Long, durationMs: Long, chapters: List<Long>): Long {
        val step = tvStepFor(holdMs, chapters.isNotEmpty())
        if (step != null) return clamp(currentMs + dir * step, durationMs)
        val sorted = chapters.sorted()
        val next = if (dir > 0) sorted.firstOrNull { it > currentMs + 1_000 }
        else sorted.lastOrNull { it < currentMs - 1_000 }
        return clamp(next ?: (if (dir > 0) durationMs else 0L), durationMs)
    }

    /** Label voor in de knop ("±10 s", "1 min", "hoofdstuk"). */
    fun tvStepLabel(holdMs: Long, hasChapters: Boolean): String = when (val s = tvStepFor(holdMs, hasChapters)) {
        null -> tr("hoofdstuk", "chapter")
        in 0 until 60_000 -> "${s / 1000} s"
        else -> "${s / 60_000} min"
    }

    // --- Detents ----------------------------------------------------------------------------

    /**
     * Welke tik hoort bij een beweging van [fromMs] naar [toMs]?
     * Segmentrand (dubbel) > hoofdstukgrens (zwaar) > elke 10 s (licht).
     */
    fun detent(fromMs: Long, toMs: Long, chapters: List<Long>, segmentEdges: List<Long>): Detent {
        if (fromMs == toMs) return Detent.NONE
        val lo = minOf(fromMs, toMs)
        val hi = maxOf(fromMs, toMs)
        fun crossed(p: Long) = if (toMs > fromMs) p in (lo + 1)..hi else p in lo until hi
        if (segmentEdges.any(::crossed)) return Detent.SEGMENT
        if (chapters.any { it > 0 && crossed(it) }) return Detent.CHAPTER
        if (fromMs / 10_000 != toMs / 10_000) return Detent.TICK
        return Detent.NONE
    }

    private fun clamp(ms: Long, durationMs: Long): Long =
        if (durationMs > 0) ms.coerceIn(0, durationMs) else ms.coerceAtLeast(0)
}
