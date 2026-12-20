package nl.haidonovan.haimedia.player.osd

import nl.haidonovan.haimedia.i18n.tr

/** Soorten media-segmenten (Jellyfin MediaSegmentType, zonder "Unknown"). */
enum class SegmentKind(val key: String, private val nl: String, private val en: String) {
    INTRO("intro", "Intro", "Intro"),
    RECAP("recap", "Recap", "Recap"),
    OUTRO("outro", "Aftiteling", "Credits"),
    PREVIEW("preview", "Voorproefje", "Preview"),
    COMMERCIAL("commercial", "Reclame", "Commercial");

    val label: String get() = tr(nl, en)

    companion object {
        fun fromKey(k: String): SegmentKind? = entries.firstOrNull { it.key == k }
    }
}

data class Segment(val kind: SegmentKind, val startMs: Long, val endMs: Long) {
    operator fun contains(posMs: Long) = posMs in startMs until endMs
    val lengthMs get() = endMs - startMs
}

/** Wat de speler met een segment moet doen. */
sealed interface SkipDecision {
    data object None : SkipDecision
    /** Knop tonen (blijft het hele segment staan). */
    data class Show(val segment: Segment) : SkipDecision
    /** Automatisch overslaan (eenmalig per segment). */
    data class AutoSkip(val segment: Segment) : SkipDecision
}

/** Pure regels rond segmenten (unit-getest). */
object SegmentLogic {

    /** Segmenten korter dan dit negeren (meetfouten van plugins). */
    const val MIN_LENGTH_MS = 1_000L

    fun clean(segments: List<Segment>): List<Segment> =
        segments.filter { it.lengthMs >= MIN_LENGTH_MS }.sortedBy { it.startMs }

    fun active(posMs: Long, segments: List<Segment>): Segment? = segments.firstOrNull { posMs in it }

    fun edges(segments: List<Segment>): List<Long> = segments.flatMap { listOf(it.startMs, it.endMs) }

    /** Tekst op de overslaan-knop. */
    fun buttonLabel(s: Segment, hasNext: Boolean): String = when (s.kind) {
        SegmentKind.INTRO -> tr("Intro overslaan →", "Skip intro →")
        SegmentKind.RECAP -> tr("Recap overslaan →", "Skip recap →")
        SegmentKind.OUTRO -> if (hasNext) tr("Aftiteling → volgende aflevering", "Credits → next episode") else tr("Aftiteling overslaan →", "Skip credits →")
        SegmentKind.PREVIEW -> tr("Voorproefje overslaan →", "Skip preview →")
        SegmentKind.COMMERCIAL -> tr("Reclame overslaan →", "Skip commercial →")
    }

    /** Waar overslaan heen gaat; een segment dat (bijna) tot het einde loopt = einde van het item. */
    fun skipTarget(s: Segment, durationMs: Long): Long =
        if (durationMs > 0 && durationMs - s.endMs < 2_000) durationMs else s.endMs

    /** Loopt dit segment tot het einde (dan betekent overslaan: volgende aflevering of stoppen)? */
    fun endsItem(s: Segment, durationMs: Long): Boolean = durationMs > 0 && durationMs - s.endMs < 2_000
}

/**
 * Houdt per item bij welke segmenten al automatisch zijn overgeslagen: terugspoelen in een intro
 * slaat hem niet nog eens over, dan staat er alleen de knop.
 */
class SkipController(var autoSkip: Set<SegmentKind> = emptySet()) {
    private val done = mutableSetOf<Segment>()

    fun reset() = done.clear()

    fun onPosition(posMs: Long, segments: List<Segment>): SkipDecision {
        val s = SegmentLogic.active(posMs, segments) ?: return SkipDecision.None
        if (s.kind in autoSkip && s !in done) {
            done += s
            return SkipDecision.AutoSkip(s)
        }
        return SkipDecision.Show(s)
    }

    /** Handmatig overgeslagen: telt ook als gedaan. */
    fun markDone(s: Segment) { done += s }
}

/** "Volgende aflevering" met aftellen. */
object UpNext {
    const val COUNTDOWN_S = 10
    /** Zonder aftitelingsegment verschijnt de kaart zoveel vóór het einde. */
    const val FALLBACK_BEFORE_END_MS = 30_000L

    fun shouldShow(posMs: Long, durationMs: Long, segments: List<Segment>, hasNext: Boolean, dismissed: Boolean): Boolean {
        if (!hasNext || dismissed || durationMs <= 0) return false
        val outros = segments.filter { it.kind == SegmentKind.OUTRO }
        if (outros.isNotEmpty()) return outros.any { posMs in it || (SegmentLogic.endsItem(it, durationMs) && posMs >= it.startMs) }
        return durationMs - posMs <= FALLBACK_BEFORE_END_MS && posMs > durationMs / 2
    }

    /** Seconden over; 0 = nu starten. */
    fun secondsLeft(nowMs: Long, startedMs: Long, total: Int = COUNTDOWN_S): Int =
        (total - ((nowMs - startedMs) / 1000).toInt()).coerceIn(0, total)
}
