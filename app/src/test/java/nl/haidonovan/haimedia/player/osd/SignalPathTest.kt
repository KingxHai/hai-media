package nl.haidonovan.haimedia.player.osd

import nl.haidonovan.haimedia.player.osd.SignalPath.AudioOut
import nl.haidonovan.haimedia.player.osd.SignalPath.Method
import nl.haidonovan.haimedia.player.osd.SignalPath.SignalInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalPathTest {

    private val direct = SignalInput(
        method = Method.DIRECT, videoCodec = "hevc", bitDepth = 10, rangeType = "DOVIWithHDR10", dvProfile = 8,
        videoWidth = 3840, videoHeight = 2160, fps = 59.94f, audioCodec = "eac3", audioChannels = 6, audioOut = AudioOut.PASSTHROUGH,
    )

    @Test fun directPlayLine() {
        assertEquals("BRON HEVC 10B DV8 ▸ DIRECT ▸ 4K60 · EAC3 5.1 ▸ PASSTHROUGH", SignalPath.text(direct))
        assertFalse(SignalPath.isAltered(direct))
        assertTrue(SignalPath.parts(direct).none { it.warn })
    }

    @Test fun shortLine() {
        assertEquals("DIRECT ▸ 4K60 ▸ PASSTHROUGH", SignalPath.shortText(direct))
    }

    @Test fun transcodeIsMarked() {
        val t = direct.copy(method = Method.TRANSCODE, videoTranscoded = true, outVideoCodec = "h264", videoWidth = 1920, videoHeight = 1080,
            fps = 23.976f, audioTranscoded = true, outAudioCodec = "aac", audioOut = AudioOut.DECODER)
        assertEquals("BRON HEVC 10B DV8 ▸ TRANSCODE ▸ H264 1080p24 · EAC3 5.1 ▸ AAC", SignalPath.text(t))
        assertTrue(SignalPath.isAltered(t))
        assertTrue(SignalPath.parts(t)[1].warn)
    }

    @Test fun remuxIsNotAltered() {
        val r = direct.copy(method = Method.REMUX, rangeType = "SDR", bitDepth = 8, audioOut = AudioOut.FFMPEG)
        assertEquals("BRON HEVC ▸ REMUX ▸ 4K60 · EAC3 5.1 ▸ FFMPEG", SignalPath.text(r))
        assertFalse(SignalPath.isAltered(r))
    }

    @Test fun helpers() {
        assertEquals("HDR10+", SignalPath.range("HDR10Plus", null))
        assertEquals("DV", SignalPath.range("DOVI", null))
        assertEquals("DV7→DV8.1", SignalPath.range("DOVIWithEL", 7, dvConverted = true))
        assertEquals("DV7", SignalPath.range("DOVIWithEL", 7))
        assertEquals(null, SignalPath.range("SDR", null))
        assertEquals("720p", SignalPath.resolution(1280, 720))
        assertEquals("480p", SignalPath.resolution(720, 480))
        assertEquals("AAC", SignalPath.codec("mp4a-latm"))
        assertEquals("7.1", SignalPath.channels(8))
    }

    @Test fun mpvEngineIsShown() {
        val m = SignalInput(method = Method.DIRECT, videoCodec = "vc1", videoWidth = 1920, videoHeight = 1080, fps = 23.976f,
            audioCodec = "ac3", audioChannels = 6, audioOut = AudioOut.FFMPEG, engine = "MPV", decoder = "SW")
        assertEquals("BRON VC-1 ▸ MPV SW ▸ DIRECT ▸ 1080p24 · AC3 5.1 ▸ FFMPEG", SignalPath.text(m))
        assertEquals("MPV SW ▸ DIRECT ▸ 1080p24 ▸ FFMPEG", SignalPath.shortText(m))
        val part = SignalPath.parts(m).first { it.engine }
        assertEquals("MPV SW", part.text)
        assertFalse(part.warn)
        assertFalse(SignalPath.isAltered(m))
    }

    @Test fun media3HasNoEnginePart() {
        assertTrue(SignalPath.parts(direct).none { it.engine })
    }
}
