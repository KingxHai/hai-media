package nl.haidonovan.haimedia.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SyncRulesTest {
    @Test fun playedAt90Percent() {
        assertTrue(SyncRules.isPlayed(90_000, 100_000))
        assertFalse(SyncRules.isPlayed(89_999, 100_000))
        assertFalse(SyncRules.isPlayed(50_000, null))
        assertFalse(SyncRules.isPlayed(50_000, 0))
    }

    @Test fun neverOverwriteNewerServerProgress() {
        // Server weet niets: sturen
        assertTrue(SyncRules.shouldSend(1_000, null))
        // Lokaal later gekeken dan de server: sturen
        assertTrue(SyncRules.shouldSend(2_000, 1_000))
        // Ondertussen op een ander apparaat verder gekeken: server wint
        assertFalse(SyncRules.shouldSend(1_000, 2_000))
        assertFalse(SyncRules.shouldSend(1_000, 1_000))
    }

    @Test fun keepsLatestPerItem() {
        val a1 = PendingProgress("a", "s", "u", 10, false, 1)
        val b = PendingProgress("b", "s", "u", 20, false, 2)
        val a2 = PendingProgress("a", "s", "u", 30, true, 3)
        val other = PendingProgress("a", "s", "other-user", 5, false, 4)
        val q = SyncRules.merge(SyncRules.merge(SyncRules.merge(listOf(a1), b), other), a2)
        assertEquals(listOf(b, other, a2), q)
    }

    @Test fun utcRoundTrip() {
        val t = LocalDateTime.of(2026, 11, 25, 10, 30, 0)
        val ms = SyncRules.toEpochMs(t)!!
        assertEquals(1795602600000L, ms)
        assertEquals(t, SyncRules.toUtc(ms))
        assertEquals(null, SyncRules.toEpochMs(null))
    }
}
