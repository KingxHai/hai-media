package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.player.SeriesTracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesTracksCodecTest {
    private val series = "1aaa4ebf-7907-bee9-c301-16b7346d54a6"

    @Test fun keysWithAndWithoutDashes() {
        assertEquals("1aaa4ebf7907bee9c30116b7346d54a6", SeriesTracksCodec.remoteKey(series))
        assertEquals(series, SeriesTracksCodec.localKey("1AAA4EBF7907BEE9C30116B7346D54A6"))
        assertEquals(series, SeriesTracksCodec.localKey(series))
        assertNull(SeriesTracksCodec.localKey("not-an-id"))
        assertNull(SeriesTracksCodec.localKey("1aaa4ebf7907bee9c30116b7346d54zz"))
    }

    @Test fun encodeDecodeRoundTrip() {
        assertEquals("a=nld;s=off", SeriesTracksCodec.encode(SeriesTracks("nld", SeriesTracks.OFF)))
        assertEquals("s=eng", SeriesTracksCodec.encode(SeriesTracks(subtitle = "eng")))
        assertNull(SeriesTracksCodec.encode(SeriesTracks()))
        assertEquals(SeriesTracks("dut", "off"), SeriesTracksCodec.decode("a=dut;s=off"))
        assertEquals(SeriesTracks(null, "eng"), SeriesTracksCodec.decode(" s = eng ;x=1"))
        assertEquals(SeriesTracks(), SeriesTracksCodec.decode(null))
        assertEquals(SeriesTracks(), SeriesTracksCodec.decode("a=;s="))
    }

    @Test fun withChoiceKeepsOtherEntries() {
        val other = "ffffffffffffffffffffffffffffffff"
        val start = mapOf(other to "a=jpn", "somethingElse" to "x")
        val set = SeriesTracksCodec.withChoice(start, series, SeriesTracks("nld", null))
        assertEquals(mapOf(other to "a=jpn", "somethingElse" to "x", "1aaa4ebf7907bee9c30116b7346d54a6" to "a=nld"), set)
        assertEquals(start, SeriesTracksCodec.withChoice(set, series, SeriesTracks()))
    }

    @Test fun allSkipsForeignKeys() {
        val all = SeriesTracksCodec.all(mapOf("1aaa4ebf7907bee9c30116b7346d54a6" to "a=nld;s=off", "somethingElse" to "x"))
        assertEquals(mapOf(series to SeriesTracks("nld", "off")), all)
    }
}
