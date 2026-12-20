package nl.haidonovan.haimedia.player.osd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DraaiknopTest {

    @Test fun stepsGetCoarserFurtherAway() {
        assertEquals(1_000L, Draaiknop.stepFor(0.05f))
        assertEquals(5_000L, Draaiknop.stepFor(-0.2f))
        assertEquals(10_000L, Draaiknop.stepFor(0.3f))
        assertEquals(30_000L, Draaiknop.stepFor(0.6f))
        assertEquals(60_000L, Draaiknop.stepFor(0.9f))
    }

    @Test fun offsetIsMonotonicAndSymmetric() {
        var prev = 0L
        for (i in 1..20) {
            val o = Draaiknop.rawOffsetMs(i / 20f)
            assertTrue(o > prev); prev = o
            assertEquals(-o, Draaiknop.rawOffsetMs(-i / 20f))
        }
    }

    @Test fun dragTargetIsQuantizedToStep() {
        val t = Draaiknop.dragTarget(600_000, 0.3f, 3_600_000)
        assertEquals(0L, (t - 600_000) % 10_000)
        assertTrue(t > 600_000)
        val fine = Draaiknop.dragTarget(600_000, 0.05f, 3_600_000)
        assertEquals(0L, (fine - 600_000) % 1_000)
    }

    @Test fun dragTargetClampsToDuration() {
        assertEquals(0L, Draaiknop.dragTarget(5_000, -1f, 100_000))
        assertEquals(100_000L, Draaiknop.dragTarget(95_000, 1f, 100_000))
    }

    @Test fun chaptersSnap() {
        // 0.3 → ~35 s ruwe verschuiving, kwantisatie 10 s → 640 s; hoofdstuk op 642 s trekt.
        val t = Draaiknop.dragTarget(600_000, 0.3f, 3_600_000, chapters = listOf(642_000))
        assertEquals(642_000L, t)
        assertEquals(500_000L, Draaiknop.snapToChapter(503_000, listOf(500_000, 900_000), 4_000, 1_000_000))
        assertEquals(510_000L, Draaiknop.snapToChapter(510_000, listOf(500_000), 4_000, 1_000_000))
    }

    @Test fun barTargetSnapsWithinOnePercent() {
        assertEquals(300_000L, Draaiknop.barTarget(0.302f, 1_000_000, listOf(300_000)))
        assertEquals(500_000L, Draaiknop.barTarget(0.5f, 1_000_000, listOf(300_000)))
    }

    @Test fun tvAccelerates() {
        assertEquals(10_000L, Draaiknop.tvStepFor(0, true))
        assertEquals(30_000L, Draaiknop.tvStepFor(2_000, true))
        assertEquals(60_000L, Draaiknop.tvStepFor(4_000, true))
        assertEquals(null, Draaiknop.tvStepFor(7_000, true))
        assertEquals(120_000L, Draaiknop.tvStepFor(7_000, false))
    }

    @Test fun tvJumpsToNextChapterAfterLongHold() {
        val ch = listOf(0L, 300_000L, 900_000L)
        assertEquals(900_000L, Draaiknop.tvNext(400_000, +1, 8_000, 2_000_000, ch))
        assertEquals(300_000L, Draaiknop.tvNext(400_000, -1, 8_000, 2_000_000, ch))
        assertEquals(410_000L, Draaiknop.tvNext(400_000, +1, 100, 2_000_000, ch))
    }

    @Test fun detentsPreferStrongest() {
        assertEquals(Detent.TICK, Draaiknop.detent(9_000, 11_000, emptyList(), emptyList()))
        assertEquals(Detent.NONE, Draaiknop.detent(11_000, 12_000, emptyList(), emptyList()))
        assertEquals(Detent.CHAPTER, Draaiknop.detent(9_000, 11_000, listOf(10_500), emptyList()))
        assertEquals(Detent.SEGMENT, Draaiknop.detent(9_000, 11_000, listOf(10_500), listOf(10_800)))
        assertEquals(Detent.CHAPTER, Draaiknop.detent(11_000, 9_000, listOf(10_500), emptyList()))
    }
}
