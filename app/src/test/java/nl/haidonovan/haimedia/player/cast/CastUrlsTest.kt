package nl.haidonovan.haimedia.player.cast

import nl.haidonovan.haimedia.i18n.I18n
import nl.haidonovan.haimedia.player.Quality
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastUrlsTest {
    @After fun reset() { I18n.testOverride = null }

    private val base = "http://192.168.1.10:8096/"

    @Test fun directUrlIsAbsoluteStaticWithApiKey() {
        val u = CastUrls.direct(base, "abc", "ms1", "mov,mp4,m4a,3gp,3g2,mj2", "tok123", "dev 1", "ps9", "etag")
        assertTrue(u.startsWith("http://192.168.1.10:8096/Videos/abc/stream.mp4?static=true&mediaSourceId=ms1"))
        assertTrue("&deviceId=dev+1" in u)
        assertTrue("&playSessionId=ps9" in u)
        assertTrue("&tag=etag" in u)
        assertTrue(u.endsWith("&api_key=tok123"))
    }

    @Test fun directUrlWithoutContainer() {
        val u = CastUrls.direct(base, "abc", "ms1", null, "t", "d", null, null)
        assertTrue(u.startsWith("http://192.168.1.10:8096/Videos/abc/stream?static=true"))
        assertFalse("playSessionId" in u)
    }

    @Test fun transcodeUrlGetsBaseLimitsAndToken() {
        val u = CastUrls.transcode(base, "/videos/abc/master.m3u8?MediaSourceId=ms1&VideoCodec=h264", "tok", Quality.HD)
        assertTrue(u.startsWith("http://192.168.1.10:8096/videos/abc/master.m3u8?"))
        assertTrue("MaxHeight=720" in u)
        assertTrue(u.endsWith("api_key=tok"))
    }

    @Test fun existingTokenIsNotDuplicated() {
        val withKey = "http://s/videos/abc/master.m3u8?ApiKey=xyz&a=1"
        assertEquals(withKey, CastUrls.withApiKey(withKey, "tok"))
        val withKey2 = "http://s/x?api_key=xyz"
        assertEquals(withKey2, CastUrls.withApiKey(withKey2, "tok"))
        assertEquals("http://s/x?api_key=tok", CastUrls.withApiKey("http://s/x", "tok"))
    }

    @Test fun subtitleUrlIsVttWithToken() {
        assertEquals(
            "http://192.168.1.10:8096/Videos/abc/ms1/Subtitles/3/0/Stream.vtt?api_key=tok",
            CastUrls.subtitle(base, null, "abc", "ms1", 3, "tok"),
        )
        // deliveryUrl van de server gaat voor (al met een query)
        assertEquals(
            "http://192.168.1.10:8096/Videos/abc/ms1/Subtitles/3/0/Stream.vtt?copyTimestamps=true&api_key=tok",
            CastUrls.subtitle(base, "/Videos/abc/ms1/Subtitles/3/0/Stream.vtt?copyTimestamps=true", "abc", "ms1", 3, "tok"),
        )
    }

    @Test fun containerAndMime() {
        assertEquals("mp4", CastUrls.container("mov,mp4,m4a,3gp,3g2,mj2"))
        assertEquals("webm", CastUrls.container("matroska,webm"))
        assertEquals("mkv", CastUrls.container("mkv"))
        assertNull(CastUrls.container(null))
        assertEquals("video/mp4", CastUrls.mimeType("mov,mp4,m4a", false))
        assertEquals("video/webm", CastUrls.mimeType("webm", false))
        assertEquals("application/x-mpegURL", CastUrls.mimeType("mkv", true))
    }

    @Test fun reachability() {
        assertEquals(CastUrls.Reach.LOOPBACK, CastUrls.reach("http://localhost:8096"))
        assertEquals(CastUrls.Reach.LOOPBACK, CastUrls.reach("http://127.0.0.1:8096"))
        assertEquals(CastUrls.Reach.LOOPBACK, CastUrls.reach("http://[::1]:8096"))
        assertEquals(CastUrls.Reach.EMULATOR_HOST, CastUrls.reach("http://10.0.2.2:8096"))
        assertEquals(CastUrls.Reach.OK, CastUrls.reach("https://stream.example.org"))
        assertEquals(CastUrls.Reach.OK, CastUrls.reach("http://192.168.1.10:8096"))
        assertTrue(CastUrls.isPrivateLan("http://192.168.1.10:8096"))
        assertTrue(CastUrls.isPrivateLan("http://172.20.0.5"))
        assertTrue(CastUrls.isPrivateLan("http://nas.local:8096"))
        assertFalse(CastUrls.isPrivateLan("https://stream.example.org"))
        assertFalse(CastUrls.isPrivateLan("http://172.32.0.1"))
    }

    @Test fun hintsInBothLanguages() {
        I18n.testOverride = true
        assertNull(CastHints.unreachable("http://192.168.1.10:8096"))
        assertTrue(CastHints.unreachable("http://localhost:8096")!!.contains("je telefoon zelf"))
        assertTrue(CastHints.loadFailed("http://192.168.1.10:8096").contains("hetzelfde netwerk"))
        I18n.testOverride = false
        assertNotNull(CastHints.unreachable("http://127.0.0.1"))
        assertTrue(CastHints.unreachable("http://127.0.0.1")!!.contains("your phone itself"))
        assertTrue(CastHints.loadFailed("https://stream.example.org").contains("Can the TV reach"))
    }
}
