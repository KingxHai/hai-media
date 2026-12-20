package nl.haidonovan.haimedia.player

import org.jellyfin.sdk.model.api.TranscodeReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscodeReasonsTest {

    @Test fun parsesReasonsFromTranscodingUrl() {
        val url = "/videos/abc/master.m3u8?DeviceId=x&VideoCodec=h264&TranscodeReasons=ContainerNotSupported,AudioCodecNotSupported&Tag=1"
        assertEquals(
            listOf(TranscodeReason.CONTAINER_NOT_SUPPORTED, TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED),
            TranscodeReasons.parseFromUrl(url),
        )
    }

    @Test fun parsesUrlEncodedAndIgnoresUnknown() {
        val url = "/x?transcodereasons=VideoRangeTypeNotSupported%2CSomethingNew"
        assertEquals(listOf(TranscodeReason.VIDEO_RANGE_TYPE_NOT_SUPPORTED), TranscodeReasons.parseFromUrl(url))
    }

    @Test fun noReasonsWithoutUrl() {
        assertTrue(TranscodeReasons.parseFromUrl(null).isEmpty())
        assertTrue(TranscodeReasons.parseFromUrl("/Videos/1/stream?static=true").isEmpty())
    }

    @Test fun everyReasonHasTextInBothLanguages() {
        TranscodeReason.entries.forEach { r ->
            assertTrue(r.name, TranscodeReasons.explain(r, TranscodeReasons.Lang.NL).text.isNotBlank())
            assertTrue(r.name, TranscodeReasons.explain(r, TranscodeReasons.Lang.EN).text.isNotBlank())
        }
    }

    @Test fun englishTextIsReadable() {
        assertEquals("This device can't play this audio codec.",
            TranscodeReasons.explain(TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED, TranscodeReasons.Lang.EN).text)
    }

    @Test fun remuxAndAudioOnlyClassification() {
        assertTrue(TranscodeReasons.isRemuxOnly(listOf(TranscodeReason.CONTAINER_NOT_SUPPORTED)))
        assertFalse(TranscodeReasons.isRemuxOnly(listOf(TranscodeReason.CONTAINER_NOT_SUPPORTED, TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED)))
        assertTrue(TranscodeReasons.isAudioOnly(listOf(TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED)))
        assertTrue(TranscodeReasons.isAudioOnly(listOf(TranscodeReason.AUDIO_CHANNELS_NOT_SUPPORTED, TranscodeReason.CONTAINER_NOT_SUPPORTED)))
        assertFalse(TranscodeReasons.isAudioOnly(listOf(TranscodeReason.CONTAINER_NOT_SUPPORTED)))
        assertFalse(TranscodeReasons.isAudioOnly(listOf(TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED, TranscodeReason.VIDEO_LEVEL_NOT_SUPPORTED)))
    }
}
