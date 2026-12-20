package nl.haidonovan.haimedia.player.cast

import nl.haidonovan.haimedia.player.Quality
import org.jellyfin.sdk.model.api.CodecType
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastProfileTest {

    @Test fun directPlayIsConservative() {
        val p = CastProfileBuilder.build()
        val video = p.directPlayProfiles.filter { it.type == DlnaProfileType.VIDEO }
        val mp4 = video.first { "mp4" in it.container!!.split(',') }
        assertEquals("h264", mp4.videoCodec)
        assertEquals(listOf("aac", "mp3", "opus"), mp4.audioCodec!!.split(','))
        val webm = video.first { it.container == "webm" }
        assertEquals("vp8,vp9", webm.videoCodec)
        // Geen MKV/HEVC/AC3 direct: dat laat de Default Media Receiver op oudere Chromecasts vallen.
        assertTrue(video.none { "mkv" in it.container!!.split(',') })
        assertTrue(video.none { "hevc" in it.videoCodec.orEmpty() })
        assertTrue(video.none { "ac3" in it.audioCodec.orEmpty() })
    }

    @Test fun transcodesToHlsTsH264AacStereo() {
        val t = CastProfileBuilder.build().transcodingProfiles.first { it.type == DlnaProfileType.VIDEO }
        assertEquals(MediaStreamProtocol.HLS, t.protocol)
        assertEquals("ts", t.container)
        assertEquals("h264", t.videoCodec)
        assertEquals("aac", t.audioCodec)
        assertEquals("2", t.maxAudioChannels)
    }

    @Test fun h264LimitedTo1080pLevel42Sdr() {
        val h264 = CastProfileBuilder.build().codecProfiles.first { it.codec == "h264" }
        val byProp = h264.conditions.associateBy { it.property }
        assertEquals("1920", byProp[ProfileConditionValue.WIDTH]!!.value)
        assertEquals("1080", byProp[ProfileConditionValue.HEIGHT]!!.value)
        assertEquals("42", byProp[ProfileConditionValue.VIDEO_LEVEL]!!.value)
        assertEquals("8", byProp[ProfileConditionValue.VIDEO_BIT_DEPTH]!!.value)
        assertEquals("SDR", byProp[ProfileConditionValue.VIDEO_RANGE_TYPE]!!.value)
        assertFalse("high 10" in byProp[ProfileConditionValue.VIDEO_PROFILE]!!.value!!.split('|'))
    }

    @Test fun stereoAudioOnly() {
        val audio = CastProfileBuilder.build().codecProfiles.first { it.type == CodecType.VIDEO_AUDIO }
        assertEquals("2", audio.conditions.first { it.property == ProfileConditionValue.AUDIO_CHANNELS }.value)
    }

    @Test fun qualityIsRespectedButCapped() {
        assertEquals(CastProfileBuilder.MAX_BITRATE, CastProfileBuilder.build(Quality.ORIGINAL).maxStreamingBitrate)
        val hd = Quality.entries.first { it.maxHeight == 720 }
        val p = CastProfileBuilder.build(hd)
        assertEquals(hd.maxBitrate, p.maxStreamingBitrate)
        val h264 = p.codecProfiles.first { it.codec == "h264" }.conditions.associateBy { it.property }
        assertEquals("720", h264[ProfileConditionValue.HEIGHT]!!.value)
        // Een hogere stand dan de Chromecast aankan valt terug op 1080p / 20 Mbit/s.
        val uhd = Quality.entries.first { it.maxHeight == 2160 }
        val pu = CastProfileBuilder.build(uhd)
        assertTrue(pu.maxStreamingBitrate!! <= CastProfileBuilder.MAX_BITRATE)
        assertEquals("1080", pu.codecProfiles.first { it.codec == "h264" }.conditions.first { it.property == ProfileConditionValue.HEIGHT }.value)
    }

    @Test fun subtitlesAsExternalVttOnly() {
        val subs = CastProfileBuilder.build().subtitleProfiles
        assertEquals(1, subs.size)
        assertEquals("vtt", subs[0].format)
        assertEquals(SubtitleDeliveryMethod.EXTERNAL, subs[0].method)
    }
}
