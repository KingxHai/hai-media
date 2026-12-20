package nl.haidonovan.haimedia.player.osd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentsTest {
    private val intro = Segment(SegmentKind.INTRO, 30_000, 90_000)
    private val outro = Segment(SegmentKind.OUTRO, 2_500_000, 2_599_500)
    private val segs = listOf(intro, outro)

    @Test fun cleanDropsTinyAndSorts() {
        val s = SegmentLogic.clean(listOf(outro, Segment(SegmentKind.RECAP, 0, 500), intro))
        assertEquals(listOf(intro, outro), s)
    }

    @Test fun buttonStaysForWholeSegment() {
        val c = SkipController()
        assertEquals(SkipDecision.None, c.onPosition(29_999, segs))
        assertEquals(SkipDecision.Show(intro), c.onPosition(30_000, segs))
        assertEquals(SkipDecision.Show(intro), c.onPosition(89_000, segs))
        assertEquals(SkipDecision.None, c.onPosition(90_000, segs))
    }

    @Test fun autoSkipOnlyOncePerSegment() {
        val c = SkipController(setOf(SegmentKind.INTRO))
        assertEquals(SkipDecision.AutoSkip(intro), c.onPosition(31_000, segs))
        // Teruggespoeld in de intro: nu alleen de knop.
        assertEquals(SkipDecision.Show(intro), c.onPosition(40_000, segs))
        c.reset()
        assertEquals(SkipDecision.AutoSkip(intro), c.onPosition(40_000, segs))
    }

    @Test fun labelsAreDutch() {
        assertEquals("Intro overslaan →", SegmentLogic.buttonLabel(intro, true))
        assertEquals("Aftiteling → volgende aflevering", SegmentLogic.buttonLabel(outro, true))
        assertEquals("Aftiteling overslaan →", SegmentLogic.buttonLabel(outro, false))
    }

    @Test fun skipTargetAtEndMeansEndOfItem() {
        assertEquals(90_000L, SegmentLogic.skipTarget(intro, 2_600_000))
        assertEquals(2_600_000L, SegmentLogic.skipTarget(outro, 2_600_000))
        assertTrue(SegmentLogic.endsItem(outro, 2_600_000))
        assertFalse(SegmentLogic.endsItem(intro, 2_600_000))
    }

    @Test fun upNextDuringOutroOrNearEnd() {
        assertTrue(UpNext.shouldShow(2_510_000, 2_600_000, segs, hasNext = true, dismissed = false))
        assertFalse(UpNext.shouldShow(2_400_000, 2_600_000, segs, hasNext = true, dismissed = false))
        assertFalse(UpNext.shouldShow(2_510_000, 2_600_000, segs, hasNext = false, dismissed = false))
        assertFalse(UpNext.shouldShow(2_510_000, 2_600_000, segs, hasNext = true, dismissed = true))
        // Zonder aftiteling: laatste 30 s.
        assertTrue(UpNext.shouldShow(2_575_000, 2_600_000, emptyList(), hasNext = true, dismissed = false))
        assertFalse(UpNext.shouldShow(2_500_000, 2_600_000, emptyList(), hasNext = true, dismissed = false))
    }

    @Test fun countdown() {
        assertEquals(10, UpNext.secondsLeft(1_000, 1_000))
        assertEquals(7, UpNext.secondsLeft(4_200, 1_000))
        assertEquals(0, UpNext.secondsLeft(60_000, 1_000))
    }
}
