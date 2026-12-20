package nl.haidonovan.haimedia.player

import nl.haidonovan.haimedia.player.FrameRateMatch.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameRateMatchTest {
    // Typische 4K-tv: 23,976 / 24 / 25 / 29,97 / 50 / 59,94 / 60 Hz, plus 1080p-modi
    private val uhd = listOf(23.976f, 24f, 25f, 29.97f, 50f, 59.94f, 60f).mapIndexed { i, r -> Mode(i + 1, 3840, 2160, r) }
    private val fhd = listOf(Mode(20, 1920, 1080, 23.976f), Mode(21, 1920, 1080, 60f))
    private val all = uhd + fhd
    private fun m(r: Float) = uhd.first { it.refresh == r }

    @Test fun film23976GoesToExact() = assertEquals(23.976f, FrameRateMatch.pick(all, m(60f), 23.976f)!!.refresh)
    @Test fun film24GoesTo24() = assertEquals(24f, FrameRateMatch.pick(all, m(60f), 24f)!!.refresh)
    @Test fun pal25GoesTo25() = assertEquals(25f, FrameRateMatch.pick(all, m(60f), 25f)!!.refresh)
    @Test fun pal50GoesTo50() = assertEquals(50f, FrameRateMatch.pick(all, m(60f), 50f)!!.refresh)
    @Test fun ntsc2997GoesTo2997() = assertEquals(29.97f, FrameRateMatch.pick(all, m(60f), 29.97f)!!.refresh)
    @Test fun alreadyRightNoSwitch() = assertNull(FrameRateMatch.pick(all, m(23.976f), 23.976f))
    @Test fun sixtyOnSixtyNoSwitch() = assertNull(FrameRateMatch.pick(all, m(60f), 60f))
    @Test fun thirtyOnSixtyNoSwitch() = assertNull(FrameRateMatch.pick(all, m(60f), 30f))
    @Test fun keepsResolution() = assertEquals(3840, FrameRateMatch.pick(all, m(60f), 23.976f)!!.width)
    @Test fun noFpsNoSwitch() = assertNull(FrameRateMatch.pick(all, m(60f), 0f))

    @Test fun nearMatchWhenNoExact() {
        val tv = listOf(Mode(1, 1920, 1080, 24f), Mode(2, 1920, 1080, 60f))
        assertEquals(24f, FrameRateMatch.pick(tv, tv[1], 23.976f)!!.refresh)
    }

    @Test fun prefersDoubleOverNothing() {
        val tv = listOf(Mode(1, 1920, 1080, 47.952f), Mode(2, 1920, 1080, 60f))
        assertEquals(47.952f, FrameRateMatch.pick(tv, tv[1], 23.976f)!!.refresh)
    }

    @Test fun onlySixtyNoSwitch() {
        val tv = listOf(Mode(1, 1920, 1080, 60f))
        assertNull(FrameRateMatch.pick(tv, tv[0], 23.976f))
    }
}
