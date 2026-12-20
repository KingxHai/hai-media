package nl.haidonovan.haimedia.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackInfoTest {
    @Test fun containsVersionsButNoPersonalData() {
        val s = feedbackInfo(tv = true, serverVersion = "12.4.0", model = "Google Chromecast", androidVersion = "14 (API 34)")
        assertTrue(s.contains("Hai Media ")); assertTrue(s.contains("TV: Google Chromecast"))
        assertTrue(s.contains("Android 14 (API 34)")); assertTrue(s.contains("Jellyfin 12.4.0"))
        assertFalse(s.contains("http"))
    }
    @Test fun noServerVersionLine() = assertFalse(feedbackInfo(false, null, "X Y", "13 (API 33)").contains("Jellyfin"))
}
