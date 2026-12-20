package nl.haidonovan.haimedia.channel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPromptTest {
    private val day = 24 * 3600_000L
    @Test fun asksAfterFivePlaysAndThreeDays() = assertTrue(ReviewPrompt.shouldAsk(5, 0, 3 * day, asked = false, isTv = false))
    @Test fun notTooSoon() = assertFalse(ReviewPrompt.shouldAsk(9, 0, 2 * day, asked = false, isTv = false))
    @Test fun notTooFewPlays() = assertFalse(ReviewPrompt.shouldAsk(4, 0, 30 * day, asked = false, isTv = false))
    @Test fun onlyOnce() = assertFalse(ReviewPrompt.shouldAsk(20, 0, 30 * day, asked = true, isTv = false))
    @Test fun neverOnTv() = assertFalse(ReviewPrompt.shouldAsk(20, 0, 30 * day, asked = false, isTv = true))
}
