package nl.haidonovan.haimedia.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import nl.haidonovan.haimedia.player.osd.SignalPath
import org.junit.Test

class QualityTest {

    @Test fun migratesOldBitrateToNearestPreset() {
        assertEquals(Quality.ORIGINAL, Quality.fromBitrate(null))
        assertEquals(Quality.ORIGINAL, Quality.fromBitrate(0))
        assertEquals(Quality.UHD, Quality.fromBitrate(120_000_000))
        assertEquals(Quality.UHD, Quality.fromBitrate(80_000_000))
        assertEquals(Quality.UHD, Quality.fromBitrate(40_000_000))   // log: dichter bij 60 dan bij 25
        assertEquals(Quality.QHD, Quality.fromBitrate(28_000_000))
        assertEquals(Quality.UHD, Quality.fromBitrate(50_000_000))
        assertEquals(Quality.FHD_HIGH, Quality.fromBitrate(20_000_000))
        assertEquals(Quality.FHD, Quality.fromBitrate(10_000_000))
        assertEquals(Quality.FHD, Quality.fromBitrate(8_000_000))
        assertEquals(Quality.HD, Quality.fromBitrate(4_000_000))
        assertEquals(Quality.SD, Quality.fromBitrate(2_000_000))
        assertEquals(Quality.SD, Quality.fromBitrate(1_000_000))
        assertEquals(Quality.SD, Quality.fromBitrate(300_000))
    }

    @Test fun keysRoundTrip() {
        Quality.entries.forEach { assertEquals(it, Quality.fromKey(it.key)) }
        assertNull(Quality.fromKey("onzin"))
        assertNull(Quality.fromKey(null))
    }

    @Test fun labels() {
        assertEquals("1080p · 10 Mbit/s", Quality.FHD.fullLabel)
        assertEquals("Origineel", Quality.ORIGINAL.fullLabel)
        assertEquals("5 Mbit/s", Quality.HD.detail)
        assertEquals("5 Mbit/s · ≈ 2,3 GB per uur", Quality.HD.detail(showData = true))
        assertEquals("4,5 GB", Quality.gbPerHour(10_000_000))
        assertEquals("450 MB", Quality.gbPerHour(1_000_000))
        assertEquals("27 GB", Quality.gbPerHour(60_000_000))
        assertEquals("9 GB", Quality.gbPerHour(20_000_000))
        assertEquals("1,5 Mbit/s", Quality.mbit(1_500_000))
    }

    @Test fun sourceTierHandlesScopeAndUnknown() {
        assertEquals(1080, Quality.sourceTier(1920, 800))
        assertEquals(2160, Quality.sourceTier(3840, 1600))
        assertEquals(1440, Quality.sourceTier(2560, 1440))
        assertEquals(1440, Quality.sourceTier(2560, 1080)) // ultrawide 1440p
        assertEquals(720, Quality.sourceTier(1280, 720))
        assertEquals(480, Quality.sourceTier(720, 480))
        assertEquals(360, Quality.sourceTier(640, 360))
        assertNull(Quality.sourceTier(null, null))
    }

    @Test fun choicesHideHigherThanSourceButKeepOriginal() {
        assertEquals(
            listOf(Quality.ORIGINAL, Quality.FHD_HIGH, Quality.FHD, Quality.HD, Quality.SD),
            Quality.choicesFor(1920, 1080),
        )
        assertEquals(listOf(Quality.ORIGINAL), Quality.choicesFor(640, 360))
        assertEquals(Quality.SD, Quality.fromKey("360p")) // oude stand → 480p
        assertEquals(Quality.entries.toList(), Quality.choicesFor(null, null))
        assertEquals(Quality.entries.toList(), Quality.choicesFor(3840, 2160))
    }

    @Test fun limitsWhenResolutionOrBitrateTooHigh() {
        assertFalse(Quality.limits(Quality.ORIGINAL, 3840, 2160, 80_000_000))
        assertTrue(Quality.limits(Quality.HD, 1920, 1080, 3_000_000))      // resolutie
        assertTrue(Quality.limits(Quality.FHD, 1920, 1080, 15_000_000))   // bitrate
        assertFalse(Quality.limits(Quality.FHD, 1920, 1080, 8_000_000))   // past
        assertFalse(Quality.limits(Quality.FHD_HIGH, 1920, 800, null))
    }

    @Test fun networkDefault() {
        assertEquals(Quality.HD, Quality.forNetwork(Quality.ORIGINAL, Quality.HD, onMobileData = true))
        assertEquals(Quality.ORIGINAL, Quality.forNetwork(Quality.ORIGINAL, Quality.HD, onMobileData = false))
    }

    @Test fun addsResolutionLimitsToTranscodeUrlOnlyWhenMissing() {
        val url = "/videos/abc/master.m3u8?VideoBitrate=4000000&TranscodeReasons=ContainerBitrateExceedsLimit"
        assertEquals("$url&MaxHeight=720&MaxWidth=1280", Quality.withLimits(url, Quality.HD))
        val has = "/videos/abc/master.m3u8?maxHeight=720&MaxWidth=1280"
        assertEquals(has, Quality.withLimits(has, Quality.HD))
        assertEquals(url, Quality.withLimits(url, Quality.ORIGINAL))
    }

    @Test fun profileConditionsUseQualityLimit() {
        val v = VideoCodecCaps("h264", hardware = true, maxWidth = 3840, maxHeight = 2160)
        val conds = DeviceProfileBuilder.videoConditions(v, HdrCaps(), maxWidth = 1280, maxHeight = 720)
        assertEquals("1280", conds.first { it.property.serialName == "Width" }.value)
        assertEquals("720", conds.first { it.property.serialName == "Height" }.value)
        // Zonder kwaliteitslimiet blijft de decoderlimiet staan
        val free = DeviceProfileBuilder.videoConditions(v, HdrCaps())
        assertEquals("2160", free.first { it.property.serialName == "Height" }.value)
    }

    @Test fun signalPathShowsQuality() {
        val direct = SignalPath.SignalInput(SignalPath.Method.DIRECT, quality = Quality.ORIGINAL.fullLabel)
        assertEquals("ORIGINEEL ▸ DIRECT", SignalPath.text(direct))
        val limited = SignalPath.SignalInput(SignalPath.Method.TRANSCODE, videoTranscoded = true, quality = Quality.FHD.fullLabel, qualityLimited = true)
        assertEquals("1080P · 10 MBIT/S ▸ TRANSCODE", SignalPath.text(limited))
        assertTrue(SignalPath.parts(limited).first().warn)
        assertEquals("1080P ▸ TRANSCODE", SignalPath.shortText(limited))
        // Zonder kwaliteit (lokaal bestand) ongewijzigd
        assertEquals("LOKAAL", SignalPath.text(SignalPath.SignalInput(SignalPath.Method.LOCAL)))
    }
}
