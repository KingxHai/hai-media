package nl.haidonovan.haimedia.player

import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.TranscodeReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineChooserTest {

    private val auto = EngineChoice.AUTO

    @Test fun media3DirectStaysMedia3() {
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.DIRECT_PLAY, emptyList(), hdr = false, qualityLimited = false))
        assertEquals(PlayerEngine.MEDIA3, EngineChooser.pick(auto, PlayMethod.DIRECT_PLAY, null))
    }

    @Test fun hi10pGoesToMpvWhenMpvIsDirect() {
        val r = listOf(TranscodeReason.VIDEO_PROFILE_NOT_SUPPORTED, TranscodeReason.VIDEO_BIT_DEPTH_NOT_SUPPORTED)
        assertTrue(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, r, hdr = false, qualityLimited = false))
        assertEquals(PlayerEngine.MPV, EngineChooser.pick(auto, PlayMethod.TRANSCODE, PlayMethod.DIRECT_PLAY))
    }

    @Test fun vc1AndContainerProbeMpv() {
        assertTrue(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, listOf(TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED), false, false))
        assertTrue(EngineChooser.shouldProbeMpv(auto, PlayMethod.DIRECT_STREAM, listOf(TranscodeReason.CONTAINER_NOT_SUPPORTED), false, false))
    }

    @Test fun mpvNotDirectFallsBackToMedia3Transcode() {
        assertEquals(PlayerEngine.MEDIA3, EngineChooser.pick(auto, PlayMethod.TRANSCODE, PlayMethod.TRANSCODE))
        assertEquals(PlayerEngine.MEDIA3, EngineChooser.pick(auto, PlayMethod.TRANSCODE, null))
    }

    @Test fun hdrStaysWithMedia3() {
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, listOf(TranscodeReason.VIDEO_RANGE_TYPE_NOT_SUPPORTED), hdr = true, qualityLimited = false))
        assertTrue(EngineChooser.isHdr("HDR10"))
        assertTrue(EngineChooser.isHdr("DOVIWithHDR10"))
        assertTrue(EngineChooser.isHdr("HLG"))
        assertFalse(EngineChooser.isHdr("SDR"))
        assertFalse(EngineChooser.isHdr(null))
    }

    @Test fun tooBigOrQualityLimitedStaysWithMedia3() {
        // Codec bekend, alleen te groot: mpv zou ook in software moeten → server.
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, listOf(TranscodeReason.VIDEO_RESOLUTION_NOT_SUPPORTED), false, false))
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, listOf(TranscodeReason.VIDEO_LEVEL_NOT_SUPPORTED), false, false))
        // Gekozen kwaliteit lager dan de bron: de server moet toch omzetten.
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, listOf(TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED), false, qualityLimited = true))
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE,
            listOf(TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED, TranscodeReason.CONTAINER_BITRATE_EXCEEDS_LIMIT), false, false))
        // Terugval na fout: niet opnieuw proberen.
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, listOf(TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED), false, false, forceTranscode = true))
    }

    @Test fun fourKSoftwareStaysWithServer() {
        val decode = listOf(TranscodeReason.VIDEO_PROFILE_NOT_SUPPORTED, TranscodeReason.VIDEO_BIT_DEPTH_NOT_SUPPORTED)
        // 4K HEVC 10-bit zonder 10-bit-decoder: mpv zou in software moeten → server.
        assertFalse(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, decode, false, false, sourceWidth = 3840, sourceHeight = 2160))
        // 1080p Hi10P: software lukt → mpv.
        assertTrue(EngineChooser.shouldProbeMpv(auto, PlayMethod.TRANSCODE, decode, false, false, sourceWidth = 1920, sourceHeight = 1080))
        // 4K met alleen een containerprobleem: mpv decodeert in hardware → mpv.
        assertTrue(EngineChooser.shouldProbeMpv(auto, PlayMethod.DIRECT_STREAM, listOf(TranscodeReason.CONTAINER_NOT_SUPPORTED), false, false,
            sourceWidth = 3840, sourceHeight = 2160))
    }

    @Test fun manualChoices() {
        assertTrue(EngineChooser.shouldProbeMpv(EngineChoice.MPV, PlayMethod.DIRECT_PLAY, emptyList(), hdr = true, qualityLimited = false))
        assertEquals(PlayerEngine.MPV, EngineChooser.pick(EngineChoice.MPV, PlayMethod.DIRECT_PLAY, PlayMethod.TRANSCODE))
        assertFalse(EngineChooser.shouldProbeMpv(EngineChoice.MEDIA3, PlayMethod.TRANSCODE, listOf(TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED), false, false))
        assertEquals(PlayerEngine.MEDIA3, EngineChooser.pick(EngineChoice.MEDIA3, PlayMethod.TRANSCODE, PlayMethod.DIRECT_PLAY))
    }

    @Test fun fallbackOnlyForDecoderErrorsOnce() {
        assertTrue(EngineChooser.fallbackToMpv(auto, PlayerEngine.MEDIA3, 4003, mpvTried = false))
        assertTrue(EngineChooser.fallbackToMpv(auto, PlayerEngine.MEDIA3, 3001, mpvTried = false))
        assertFalse(EngineChooser.fallbackToMpv(auto, PlayerEngine.MEDIA3, 2001, mpvTried = false)) // netwerk
        assertFalse(EngineChooser.fallbackToMpv(auto, PlayerEngine.MEDIA3, 4003, mpvTried = true))
        assertFalse(EngineChooser.fallbackToMpv(auto, PlayerEngine.MPV, 4003, mpvTried = false))
        assertFalse(EngineChooser.fallbackToMpv(EngineChoice.MEDIA3, PlayerEngine.MEDIA3, 4003, mpvTried = false))
    }

    @Test fun choiceKeysRoundTrip() {
        EngineChoice.entries.forEach { assertEquals(it, EngineChoice.fromKey(it.key)) }
        assertEquals(null, EngineChoice.fromKey("vlc"))
    }

    @Test fun mpvProfileDirectPlaysEverything() {
        val p = MpvProfileBuilder.build(emptyList())
        val video = p.directPlayProfiles.first { it.type == org.jellyfin.sdk.model.api.DlnaProfileType.VIDEO }
        assertTrue(video.videoCodec.isNullOrEmpty()) // leeg = elke codec
        assertTrue(video.audioCodec.isNullOrEmpty())
        listOf("mkv", "avi", "wmv", "m2ts", "mp4").forEach { assertTrue(it, it in video.container!!.split(',')) }
        assertTrue(p.codecProfiles!!.isEmpty())
        val subs = p.subtitleProfiles!!
        assertTrue(subs.any { it.format == "ass" && it.method == SubtitleDeliveryMethod.EMBED })
        assertTrue(subs.any { it.format == "pgssub" && it.method == SubtitleDeliveryMethod.EMBED })
        assertTrue(subs.none { it.method == SubtitleDeliveryMethod.ENCODE })
    }

    @Test fun mpvProfileKeepsQualityLimits() {
        val p = MpvProfileBuilder.build(emptyList(), maxBitrate = 8_000_000, maxWidth = 1920, maxHeight = 1080)
        assertEquals(8_000_000, p.maxStreamingBitrate)
        val conds = p.codecProfiles!!.single().conditions!!
        assertEquals(setOf("1920", "1080"), conds.map { it.value }.toSet())
    }
}
