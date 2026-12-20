package nl.haidonovan.haimedia.player.osd

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class TimeTextTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDateTime.of(2026, 11, 24, 21, 19, 0).toInstant(zone).toEpochMilli()

    @Test fun timecodes() {
        assertEquals("0:00", TimeText.timecode(0))
        assertEquals("1:23", TimeText.timecode(83_000))
        assertEquals("1:02:03", TimeText.timecode(3_723_000))
        assertEquals("−24:12", TimeText.timecode(-1_452_000))
        assertEquals("0:01:05", TimeText.timecode(65_000, forceHours = true))
    }

    @Test fun endTimeAtNormalSpeed() {
        // 48 min resterend vanaf 21:19 → 22:07
        assertEquals("eindigt om 22:07", TimeText.endsAtLabel(now, 60 * 60_000L, 12 * 60_000L, 1f, zone))
    }

    @Test fun endTimeRespectsSpeed() {
        // 48 min op 2× = 24 min → 21:43
        assertEquals("eindigt om 21:43", TimeText.endsAtLabel(now, 60 * 60_000L, 12 * 60_000L, 2f, zone))
    }

    @Test fun noEndTimeWithoutDuration() {
        assertEquals(null, TimeText.endsAtLabel(now, 0, 0, 1f, zone))
    }

    @Test fun remaining() {
        assertEquals("nog 40 s", TimeText.remainingLabel(100_000, 60_000))
        assertEquals("nog 24 min", TimeText.remainingLabel(48 * 60_000L, 24 * 60_000L))
        assertEquals("nog 1 u 05", TimeText.remainingLabel(65 * 60_000L, 0))
    }
}
