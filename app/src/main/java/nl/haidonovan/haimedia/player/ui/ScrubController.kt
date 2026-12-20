package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.player.osd.Detent
import nl.haidonovan.haimedia.player.osd.Draaiknop
import nl.haidonovan.haimedia.player.osd.SegmentLogic

/**
 * Draaiknop-besturing: één plek voor slepen op het beeld, vasthouden van de waterlijn en
 * links/rechts vasthouden op TV. Werkt [PlayerUiState.scrub] bij, geeft haptische detents
 * en vraagt trickplay-plaatjes op. Zoekt pas bij loslaten.
 */
class ScrubController(
    private val state: PlayerUiState,
    private val position: () -> Long,
    private val seek: (Long) -> Unit,
    private val haptic: (Detent) -> Unit,
    private val preview: (Long) -> Unit,
    private val clock: () -> Long = { android.os.SystemClock.uptimeMillis() },
) {
    private var last = 0L

    fun start(source: ScrubSource) {
        val p = position()
        state.scrub = Scrub(source, p, p)
        last = p
        preview(p)
        state.poke()
    }

    private fun move(target: Long, stepLabel: String? = null) {
        val s = state.scrub ?: return
        if (target == s.targetMs && stepLabel == s.stepLabel) return
        val d = Draaiknop.detent(last, target, state.chapterStarts, SegmentLogic.edges(state.segments))
        if (d != Detent.NONE) haptic(d)
        last = target
        state.scrub = s.copy(targetMs = target, stepLabel = stepLabel)
        preview(target)
    }

    /** Slepen op het beeld; n = dx / breedte. */
    fun drag(n: Float) {
        val s = state.scrub ?: return
        val step = Draaiknop.stepFor(n)
        move(Draaiknop.dragTarget(s.startMs, n, state.durationMs, state.chapterStarts), stepLabel(step))
    }

    /** Slepen óp de waterlijn; fraction 0..1. */
    fun bar(fraction: Float) {
        move(Draaiknop.barTarget(fraction, state.durationMs, state.chapterStarts))
    }

    fun end(commit: Boolean = true) {
        val s = state.scrub ?: return
        state.scrub = null
        state.trickFrame = null
        if (commit && s.targetMs != s.startMs) seek(s.targetMs)
        state.poke()
    }

    // --- TV: links/rechts vasthouden ---
    private var holdStart = 0L
    private var lastStep = 0L
    private var holdDir = 0

    /** Herhaalde key-down (repeatCount > 0): draaiknop met versnellende stappen. */
    fun tvRepeat(dir: Int) {
        val now = clock()
        if (state.scrub?.source != ScrubSource.TV || holdDir != dir) {
            end(commit = true)
            holdDir = dir
            holdStart = now
            lastStep = now - TV_STEP_INTERVAL_MS
            start(ScrubSource.TV)
        }
        if (now - lastStep < TV_STEP_INTERVAL_MS) return
        lastStep = now
        val s = state.scrub ?: return
        val held = now - holdStart
        val next = Draaiknop.tvNext(s.targetMs, dir, held, state.durationMs, state.chapterStarts)
        move(next, Draaiknop.tvStepLabel(held, state.chapterStarts.isNotEmpty()))
    }

    fun tvRelease() {
        if (state.scrub?.source == ScrubSource.TV) end(commit = true)
        holdDir = 0
    }

    val isTvHolding get() = state.scrub?.source == ScrubSource.TV

    private fun stepLabel(step: Long) = if (step < 60_000) tr("stap ${step / 1000} s", "step ${step / 1000} s") else tr("stap ${step / 60_000} min", "step ${step / 60_000} min")

    companion object {
        const val TV_STEP_INTERVAL_MS = 160L
    }
}
