package nl.haidonovan.haimedia.player.cast

import nl.haidonovan.haimedia.player.Quality
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastModernProfileTest {
    private val p = CastProfileBuilder.buildModern()

    @Test fun hevcDirectInMp4() {
        val mp4 = p.directPlayProfiles.first { it.type == DlnaProfileType.VIDEO && "mp4" in it.container!!.split(',') }
        assertTrue("hevc" in mp4.videoCodec!!.split(','))
        assertTrue("eac3" in mp4.audioCodec!!.split(','))
        // Geen MKV direct (de Default Media Receiver speelt geen Matroska): die remuxt de server naar fMP4-HLS
        assertTrue(p.directPlayProfiles.none { "mkv" in it.container.orEmpty() })
    }

    @Test fun remuxToFmp4Hls() {
        val t = p.transcodingProfiles.first { it.type == DlnaProfileType.VIDEO }
        assertEquals(MediaStreamProtocol.HLS, t.protocol)
        assertEquals("mp4", t.container)
        // Omzetten naar H.264 (eerste), HEVC mag gekopieerd worden
        assertEquals(listOf("h264", "hevc"), t.videoCodec!!.split(','))
        // fMP4 + MSE: alleen AAC stereo (geen AC-3/E-AC-3 kopiëren)
        assertEquals("aac", t.audioCodec)
        assertEquals("2", t.maxAudioChannels)
    }

    @Test fun aacStereoDolbyMultichannel() {
        val aac = p.codecProfiles.first { it.codec?.contains("aac") == true }
        assertEquals("2", aac.conditions!!.first().value)
        val dolby = p.codecProfiles.first { it.codec?.contains("eac3") == true }
        assertEquals("8", dolby.conditions!!.first().value)
    }

    @Test fun hevcAllowsHdr10And4k() {
        val hevc = p.codecProfiles.first { it.codec == "hevc" }
        val range = hevc.conditions!!.first { it.property == ProfileConditionValue.VIDEO_RANGE_TYPE }.value!!.split('|')
        assertTrue("HDR10" in range && "DOVIWithHDR10" in range)
        assertFalse("DOVIWithEL" in range || "DOVI" in range)
        assertEquals("2160", hevc.conditions!!.first { it.property == ProfileConditionValue.HEIGHT }.value)
    }

    @Test fun qualityStillLimits() {
        val q = Quality.entries.first { it.maxHeight == 1080 }
        val hevc = CastProfileBuilder.buildModern(q).codecProfiles.first { it.codec == "hevc" }
        assertEquals("1080", hevc.conditions!!.first { it.property == ProfileConditionValue.HEIGHT }.value)
    }

    @Test fun fmp4Detection() {
        assertTrue(CastItemConverter.isFmp4Hls("https://x/videos/1/master.m3u8?VideoCodec=hevc&SegmentContainer=mp4&api_key=k"))
        assertFalse(CastItemConverter.isFmp4Hls("https://x/videos/1/master.m3u8?SegmentContainer=ts&api_key=k"))
    }
}
