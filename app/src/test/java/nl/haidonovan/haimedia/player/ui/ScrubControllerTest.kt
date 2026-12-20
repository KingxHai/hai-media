package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.player.osd.Detent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrubControllerTest {
    private var now = 0L
    private var pos = 600_000L
    private val seeks = mutableListOf<Long>()
    private val haptics = mutableListOf<Detent>()
    private val state = PlayerUiState(isTv = true).apply { durationMs = 3_600_000 }
    private val c = ScrubController(state, { pos }, { seeks += it }, { haptics += it }, {}, { now })

    @Test fun tvHoldAcceleratesAndSeeksOnRelease() {
        // Eerste herhaling: draaiknop verschijnt, stap 10 s
        c.tvRepeat(+1)
        assertEquals(610_000L, state.scrub!!.targetMs)
        now += 200; c.tvRepeat(+1)
        assertEquals(620_000L, state.scrub!!.targetMs)
        // Te snel na de vorige: geen stap
        now += 50; c.tvRepeat(+1)
        assertEquals(620_000L, state.scrub!!.targetMs)
        // Na 2 s vasthouden: 30 s per stap
        now = 2_000; c.tvRepeat(+1)
        assertEquals(650_000L, state.scrub!!.targetMs)
        assertTrue(seeks.isEmpty())
        c.tvRelease()
        assertNull(state.scrub)
        assertEquals(listOf(650_000L), seeks)
        assertTrue(haptics.contains(Detent.TICK))
    }

    @Test fun dragWithoutMovementDoesNotSeek() {
        c.start(ScrubSource.DRAG)
        c.drag(0f)
        c.end()
        assertTrue(seeks.isEmpty())
    }

    @Test fun barSeeksToFraction() {
        c.start(ScrubSource.BAR)
        c.bar(0.5f)
        c.end()
        assertEquals(listOf(1_800_000L), seeks)
    }
}
