package nl.haidonovan.haimedia.data

import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamDecisionTest {

    @Test fun methodOrder() {
        assertEquals(PlayMethod.DIRECT_PLAY, StreamDecision.method(true, true, null, false))
        assertEquals(PlayMethod.DIRECT_STREAM, StreamDecision.method(false, true, "/master.m3u8", false))
        assertEquals(PlayMethod.TRANSCODE, StreamDecision.method(false, false, "/master.m3u8", false))
        assertNull(StreamDecision.method(false, false, null, false))
    }

    @Test fun forcedTranscodeSkipsDirect() {
        assertEquals(PlayMethod.TRANSCODE, StreamDecision.method(true, true, "/master.m3u8", true))
        // Server biedt geen transcode aan: dan toch maar direct
        assertEquals(PlayMethod.DIRECT_PLAY, StreamDecision.method(true, false, null, true))
    }

    @Test fun deliveryDefaults() {
        assertEquals(SubtitleDeliveryMethod.EMBED, StreamDecision.delivery(PlayMethod.DIRECT_PLAY, null, false))
        assertEquals(SubtitleDeliveryMethod.EXTERNAL, StreamDecision.delivery(PlayMethod.DIRECT_PLAY, null, true))
        assertEquals(SubtitleDeliveryMethod.ENCODE, StreamDecision.delivery(PlayMethod.TRANSCODE, null, false))
        assertEquals(SubtitleDeliveryMethod.HLS, StreamDecision.delivery(PlayMethod.TRANSCODE, SubtitleDeliveryMethod.HLS, false))
    }

    private val delivery = mapOf(
        3 to SubtitleDeliveryMethod.EMBED,
        4 to SubtitleDeliveryMethod.EXTERNAL,
        5 to SubtitleDeliveryMethod.ENCODE,
    )

    @Test fun directPlaySwitchesLocallyUnlessBurnIn() {
        assertFalse(StreamDecision.needsNewRequest(PlayMethod.DIRECT_PLAY, 1, null, 2, 3, delivery))
        assertFalse(StreamDecision.needsNewRequest(PlayMethod.DIRECT_PLAY, 1, 3, 1, null, delivery))
        assertTrue(StreamDecision.needsNewRequest(PlayMethod.DIRECT_PLAY, 1, null, 1, 5, delivery))
    }

    @Test fun transcodeAudioChangeNeedsServer() {
        assertTrue(StreamDecision.needsNewRequest(PlayMethod.TRANSCODE, 1, null, 2, null, delivery))
        assertFalse(StreamDecision.needsNewRequest(PlayMethod.TRANSCODE, 1, null, 1, null, delivery))
    }

    @Test fun transcodeSubtitleRules() {
        // extern geleverd: Media3 kan het zelf
        assertFalse(StreamDecision.needsNewRequest(PlayMethod.TRANSCODE, 1, null, 1, 4, delivery))
        // uitzetten terwijl er niets ingebrand is
        assertFalse(StreamDecision.needsNewRequest(PlayMethod.TRANSCODE, 1, 4, 1, null, delivery))
        // ingebrand → uit: server moet opnieuw
        assertTrue(StreamDecision.needsNewRequest(PlayMethod.TRANSCODE, 1, 5, 1, null, delivery))
        // ingebed spoor bij transcode: server
        assertTrue(StreamDecision.needsNewRequest(PlayMethod.TRANSCODE, 1, null, 1, 3, delivery))
    }

    @Test fun subtitleMimes() {
        assertEquals("application/x-subrip", StreamDecision.subtitleMime("subrip"))
        assertEquals("text/x-ssa", StreamDecision.subtitleMime("ASS"))
        assertNull(StreamDecision.subtitleMime("pgssub"))
        assertEquals("srt", StreamDecision.subtitleExt("subrip"))
    }
}
