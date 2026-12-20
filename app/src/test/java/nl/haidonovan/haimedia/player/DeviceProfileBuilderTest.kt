package nl.haidonovan.haimedia.player

import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.VideoRangeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileBuilderTest {

    private val tvBox = DeviceCapabilities(
        video = listOf(
            VideoCodecCaps("h264", true, 4096, 2304, setOf("high", "main", "baseline", "constrained baseline"), 52),
            VideoCodecCaps("hevc", true, 4096, 2304, setOf("main", "main 10"), 153, tenBit = true),
            VideoCodecCaps("av1", false, 1920, 1088, tenBit = true),
        ),
        hdr = HdrCaps(displayHdr10 = true, dvProfiles = setOf(8)),
        audioDecode = setOf("aac", "mp3", "opus", "flac", "dts", "truehd", "eac3", "ac3"),
        audioPassthrough = setOf("ac3", "eac3"),
        maxAudioChannels = 8,
        ffmpegAvailable = true,
    )

    @Test fun directPlayListsProbedCodecs() {
        val p = DeviceProfileBuilder.build(tvBox)
        val video = p.directPlayProfiles.first { it.type == DlnaProfileType.VIDEO }
        assertEquals("h264,hevc,av1", video.videoCodec)
        assertTrue(video.audioCodec!!.split(',').containsAll(listOf("dts", "truehd", "eac3")))
        assertTrue("mkv" in video.container!!.split(','))
        assertFalse("avi" in video.container!!.split(','))
    }

    @Test fun unlimitedBitrateByDefault() {
        assertEquals(DeviceProfileBuilder.UNLIMITED_BITRATE, DeviceProfileBuilder.build(tvBox).maxStreamingBitrate)
        assertEquals(8_000_000, DeviceProfileBuilder.build(tvBox, 8_000_000).maxStreamingBitrate)
    }

    @Test fun hlsTranscodeOnlyHardwareHevc() {
        val t = DeviceProfileBuilder.build(tvBox).transcodingProfiles.first { it.type == DlnaProfileType.VIDEO }
        assertEquals(MediaStreamProtocol.HLS, t.protocol)
        assertEquals("h264,hevc", t.videoCodec) // av1 is hier alleen software
        assertEquals("8", t.maxAudioChannels)
    }

    @Test fun hevcConditions() {
        val p = DeviceProfileBuilder.build(tvBox)
        val hevc = p.codecProfiles.first { it.codec == "hevc" }
        val byProp = hevc.conditions.associateBy { it.property }
        assertEquals("153", byProp[ProfileConditionValue.VIDEO_LEVEL]!!.value)
        assertEquals("10", byProp[ProfileConditionValue.VIDEO_BIT_DEPTH]!!.value)
        assertEquals("main|main 10", byProp[ProfileConditionValue.VIDEO_PROFILE]!!.value)
        val ranges = byProp[ProfileConditionValue.VIDEO_RANGE_TYPE]!!.value!!.split('|')
        assertTrue("HDR10" in ranges)
        assertTrue("DOVIWithHDR10" in ranges)
        assertFalse("DOVI" in ranges)        // geen profiel-5-decoder
        assertFalse("DOVIWithEL" in ranges)  // geen profiel-7-decoder
        // Met de omzetting 7 → 8.1 in de app mag profiel 7 wel direct
        val converting = tvBox.copy(hdr = tvBox.hdr.copy(dv7To81 = true))
        val r2 = DeviceProfileBuilder.build(converting).codecProfiles.first { it.codec == "hevc" }
            .conditions.first { it.property == ProfileConditionValue.VIDEO_RANGE_TYPE }.value!!.split('|')
        assertTrue("DOVIWithEL" in r2)
        assertTrue("DOVIWithELHDR10Plus" in r2)
        assertFalse("DOVI" in r2)
    }

    @Test fun dolbyVisionProfilesUnlockRangeTypes() {
        val v = VideoCodecCaps("hevc", true, 3840, 2160, tenBit = true)
        val r = DeviceProfileBuilder.allowedRangeTypes(v, HdrCaps(dvProfiles = setOf(5, 7, 8)))
        assertTrue(VideoRangeType.DOVI in r)
        assertTrue(VideoRangeType.DOVI_WITH_EL in r)
    }

    @Test fun eightBitDecoderGetsNoHdr() {
        val v = VideoCodecCaps("hevc", true, 1920, 1080, tenBit = false)
        val r = DeviceProfileBuilder.allowedRangeTypes(v, HdrCaps())
        assertFalse(VideoRangeType.HDR10 in r)
        assertTrue(VideoRangeType.SDR in r)
    }

    @Test fun imageSubtitlesAreNeverBurnedForDirectPlay() {
        val subs = DeviceProfileBuilder.build(tvBox).subtitleProfiles
        listOf("pgssub", "dvdsub", "ass", "ssa", "srt", "vtt").forEach { f ->
            assertTrue(f, subs.any { it.format == f && it.method == SubtitleDeliveryMethod.EMBED })
        }
        assertTrue(subs.any { it.format == "ass" && it.method == SubtitleDeliveryMethod.EXTERNAL })
        assertFalse(subs.any { it.method == SubtitleDeliveryMethod.ENCODE })
    }
}
