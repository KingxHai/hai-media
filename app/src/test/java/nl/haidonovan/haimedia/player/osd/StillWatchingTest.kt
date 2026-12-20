package nl.haidonovan.haimedia.player.osd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StillWatchingTest {

    @Test fun vraagtNaDrieAfleveringenZonderInteractie() {
        val t = StillWatchingTracker(StillWatchingChoice.AFTER_3)
        assertFalse(t.onAutoAdvance()) // einde aflevering 1 → 2 start
        assertFalse(t.onAutoAdvance()) // einde 2 → 3 start
        assertTrue(t.onAutoAdvance())  // einde 3 → vragen vóór 4
    }

    @Test fun interactieZetTellerOpNul() {
        val t = StillWatchingTracker(StillWatchingChoice.AFTER_2)
        assertFalse(t.onAutoAdvance())
        t.onInteraction()
        assertEquals(0, t.episodes)
        assertFalse(t.onAutoAdvance())
        assertTrue(t.onAutoAdvance())
    }

    @Test fun uitVraagtNooit() {
        val t = StillWatchingTracker(StillWatchingChoice.OFF)
        repeat(20) { assertFalse(t.onAutoAdvance()) }
        repeat(10_000) { t.onPlayed(4_000) }
        assertFalse(t.limitReached())
    }

    @Test fun tijdslimietVraagtBijDeEersteGrens() {
        val t = StillWatchingTracker(StillWatchingChoice.AFTER_3) // 2,5 uur
        // 2 uur en 29 minuten afspelen: nog niet
        repeat(149 * 60 * 4) { t.onPlayed(250) }
        assertFalse(t.limitReached())
        repeat(60 * 4) { t.onPlayed(250) }
        assertTrue(t.limitReached())
        // Pas bij een grens vragen: de eerste automatische overgang vraagt meteen
        assertTrue(t.onAutoAdvance())
    }

    @Test fun groteSprongenTellenNiet() {
        val t = StillWatchingTracker(StillWatchingChoice.AFTER_2)
        t.onPlayed(3 * 60 * 60_000L) // app lag uren stil
        t.onPlayed(0)
        t.onPlayed(-500)
        assertEquals(0L, t.playedMs)
        t.onPlayed(StillWatchingTracker.MAX_TICK_MS)
        assertEquals(StillWatchingTracker.MAX_TICK_MS, t.playedMs)
    }

    @Test fun interactieZetOokDeTijdOpNul() {
        val t = StillWatchingTracker(StillWatchingChoice.AFTER_2)
        repeat(1000) { t.onPlayed(1000) }
        t.onInteraction()
        assertEquals(0L, t.playedMs)
    }

    @Test fun instellingWisselenGeldtMeteen() {
        val t = StillWatchingTracker(StillWatchingChoice.AFTER_5)
        repeat(2) { assertFalse(t.onAutoAdvance()) }
        t.choice = StillWatchingChoice.AFTER_2
        assertTrue(t.limitReached())
    }

    @Test fun dimmenNaEenMinuut() {
        assertFalse(StillWatchingTracker.dimmed(59_999, 0))
        assertTrue(StillWatchingTracker.dimmed(60_000, 0))
    }

    @Test fun keuzesEnTeksten() {
        assertEquals(StillWatchingChoice.AFTER_3, StillWatchingChoice.DEFAULT)
        assertEquals(StillWatchingChoice.AFTER_5, StillWatchingChoice.fromKey("5"))
        assertNull(StillWatchingChoice.fromKey("x"))
        assertNull(StillWatchingChoice.OFF.detail)
        assertEquals("of na 2,5 uur afspelen zonder iets aan te raken", StillWatchingChoice.AFTER_3.detail)
        assertEquals("of na 1,5 uur afspelen zonder iets aan te raken", StillWatchingChoice.AFTER_2.detail)
        assertEquals("of na 4 uur afspelen zonder iets aan te raken", StillWatchingChoice.AFTER_5.detail)
    }
}
