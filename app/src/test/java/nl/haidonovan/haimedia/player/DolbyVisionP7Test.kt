package nl.haidonovan.haimedia.player

import androidx.annotation.OptIn
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.TrackOutput
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(UnstableApi::class)
class DolbyVisionP7Test {

    // Media3 detects "running in a test" via Android APIs (stubs here); just enforce the limits.
    @Before fun strictParsable() = ParsableByteArray.setShouldEnforceLimitOnLegacyMethods(true)

    private fun res(name: String) = javaClass.getResourceAsStream("/dovi/$name")!!.use { it.readBytes() }
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private val sc = b(0, 0, 0, 1)
    private val blSlice = b(0x02, 0x01, 0xAF, 0x11, 0x80)
    private val elWrapped = b(0x7E, 0x01, 0x02, 0x09, 0x11)
    private fun rpu(name: String) = b(0x7C, 0x01) + res(name).let { it.copyOfRange(4, it.size) }

    private val p7 = Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs("dvhe.07.06")
        .setInitializationData(listOf(sc + b(0x40, 0x01, 0x0C) + sc + b(0x42, 0x09, 0x01))) // VPS (layer 0) + SPS of layer 1
        .build()

    /** Collects what reaches the "real" output (as SampleQueue would). */
    private class Sink : TrackOutput {
        val formats = mutableListOf<Format>()
        val samples = mutableListOf<ByteArray>()
        private val pending = java.io.ByteArrayOutputStream()
        override fun format(format: Format) { formats += format }
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val tmp = ByteArray(length); val n = input.read(tmp, 0, length); pending.write(tmp, 0, n); return n
        }
        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            val tmp = ByteArray(length); data.readBytes(tmp, 0, length); pending.write(tmp)
        }
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            val all = pending.toByteArray()
            val end = all.size - offset
            samples += all.copyOfRange(end - size, end)
            pending.reset(); pending.write(all, end, offset)
        }
    }

    @Test fun codecs() {
        assertEquals(7, DolbyVisionP7.profileOfCodecs("dvhe.07.06"))
        assertEquals(8, DolbyVisionP7.profileOfCodecs("dvh1.08.09"))
        assertNull(DolbyVisionP7.profileOfCodecs("hvc1.2.4.L153"))
        assertEquals("dvhe.08.06", DolbyVisionP7.codecsTo81("dvhe.07.06"))
        assertTrue(DolbyVisionP7.available(setOf(5, 8)))
        assertFalse(DolbyVisionP7.available(setOf(5, 7, 8)))
        assertFalse(DolbyVisionP7.available(emptySet()))
    }

    @Test fun formatBecomesProfile8WithoutElParameterSets() {
        val f = DolbyVisionP7.formatTo81(p7)
        assertEquals("dvhe.08.06", f.codecs)
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, f.sampleMimeType)
        assertArrayEquals(sc + b(0x40, 0x01, 0x0C), f.initializationData.single())
    }

    @Test fun trackOutputRewritesP7Samples() {
        val sink = Sink()
        val out = DolbyVisionP7.DoviTrackOutput(sink)
        out.format(p7)
        assertTrue(out.converting)
        assertEquals("dvhe.08.06", sink.formats.single().codecs)

        val au = sc + blSlice + sc + elWrapped + sc + rpu("mel_orig.bin")
        // In two chunks, like an extractor reading across buffer boundaries
        out.sampleData(ParsableByteArray(au.copyOfRange(0, 20)), 20, TrackOutput.SAMPLE_DATA_PART_MAIN)
        out.sampleData(ParsableByteArray(au.copyOfRange(20, au.size)), au.size - 20, TrackOutput.SAMPLE_DATA_PART_MAIN)
        out.sampleMetadata(1000, 1, au.size, 0, null)
        assertArrayEquals(sc + blSlice + sc + rpu("mel_to_81.bin"), sink.samples.single())
    }

    @Test fun trackOutputHandlesOffset() {
        val sink = Sink()
        val out = DolbyVisionP7.DoviTrackOutput(sink)
        out.format(p7)
        val au1 = sc + blSlice + sc + rpu("mel_orig.bin")
        val next = sc + blSlice // bytes of the next sample, already written
        val all = au1 + next
        out.sampleData(ParsableByteArray(all), all.size, TrackOutput.SAMPLE_DATA_PART_MAIN)
        out.sampleMetadata(0, 1, au1.size, next.size, null)
        out.sampleMetadata(40_000, 0, next.size, 0, null)
        assertEquals(2, sink.samples.size)
        assertArrayEquals(sc + blSlice + sc + rpu("mel_to_81.bin"), sink.samples[0])
        assertArrayEquals(next, sink.samples[1])
    }

    @Test fun otherFormatsPassStraightThrough() {
        val sink = Sink()
        val out = DolbyVisionP7.DoviTrackOutput(sink)
        val p8 = p7.buildUpon().setCodecs("dvhe.08.06").build()
        out.format(p8)
        assertFalse(out.converting)
        val au = sc + blSlice + sc + elWrapped
        out.sampleData(ParsableByteArray(au), au.size, TrackOutput.SAMPLE_DATA_PART_MAIN)
        out.sampleMetadata(0, 1, au.size, 0, null)
        assertEquals(p8, sink.formats.single())
        assertArrayEquals(au, sink.samples.single())
    }
}
