package nl.haidonovan.haimedia.player.dovi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Synthetic DV profile 7 access units (BL + EL + RPU from dovi_tool's vectors) through the sample converter. */
class DoviSampleConverterTest {

    private fun bytes(name: String): ByteArray =
        javaClass.getResourceAsStream("/dovi/$name")!!.use { it.readBytes() }

    /** Escaped RPU payload of a test vector (file minus the 4-byte start code). */
    private fun rpuPayload(name: String) = bytes(name).let { it.copyOfRange(4, it.size) }

    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private val sc4 = b(0, 0, 0, 1)
    private val sc3 = b(0, 0, 1)
    // AUD (type 35), a BL slice (type 1, layer 0) with an emulation-prevention byte in it,
    private val aud = b(0x46, 0x01, 0x50)
    private val blSlice = b(0x02, 0x01, 0xAF, 0x00, 0x00, 0x03, 0x01, 0x7F, 0x80)
    // EL as single-track BD rips carry it (UNSPEC63 wrapping an EL NAL), and an EL slice with nuh_layer_id 1.
    private val elWrapped = b(0x7E, 0x01, 0x02, 0x09, 0x11, 0x22, 0x33)
    private val elLayer1 = b(0x02, 0x09, 0x44, 0x55, 0x66)
    private val suffixSei = b(0x50, 0x01, 0x04, 0x01, 0x80)

    private fun join(vararg parts: ByteArray): ByteArray = parts.fold(ByteArray(0)) { acc, p -> acc + p }

    @Test fun melAccessUnitBecomesProfile81() {
        val rpu = b(0x7C, 0x01) + rpuPayload("mel_orig.bin")
        val au = join(sc4, aud, sc4, blSlice, sc3, elWrapped, sc4, elLayer1, sc4, rpu, sc3, suffixSei)
        val conv = DoviSampleConverter()
        val out = conv.convert(au)
        val expectedRpu = b(0x7C, 0x01) + rpuPayload("mel_to_81.bin")
        assertArrayEquals(join(sc4, aud, sc4, blSlice, sc4, expectedRpu, sc4, suffixSei), out)
        assertEquals(1L, conv.rpusConverted)
        assertEquals(2L, conv.elNalsDropped)
        assertEquals(0L, conv.rpusDropped)
    }

    @Test fun felAccessUnitIsParseableAs81() {
        val au = join(sc4, blSlice, sc4, b(0x7C, 0x01) + rpuPayload("fel_orig.bin"), sc4, elWrapped)
        val out = DoviSampleConverter().convert(au)
        val nals = DoviSampleConverter.splitAnnexB(out)!!
        assertEquals(listOf(1, 62), nals.map { it.type })
        val rpu = DoviRpu.parseUnspec62Nalu(out, nals[1].start, nals[1].end)
        assertEquals(8, rpu.profile)
        // FEL in mode 2: identity mapping
        rpu.mapping!!.curves.forEach { assertArrayEquals(intArrayOf(0, 1023), it.pivots) }
    }

    @Test fun brokenRpuIsDroppedNotPassedOn() {
        val bad = b(0x7C, 0x01) + rpuPayload("mel_orig.bin").also { it[50] = (it[50].toInt() xor 0x40).toByte() }
        val conv = DoviSampleConverter()
        val out = conv.convert(join(sc4, blSlice, sc4, bad))
        assertArrayEquals(join(sc4, blSlice), out)
        assertEquals(1L, conv.rpusDropped)
    }

    @Test fun plainHevcIsUntouched() {
        val au = join(sc4, aud, sc3, blSlice, sc4, suffixSei)
        assertSame(au, DoviSampleConverter().convert(au))
    }

    @Test fun nonAnnexBIsUntouched() {
        val lengthPrefixed = b(0, 0, 0, 9) + blSlice
        assertSame(lengthPrefixed, DoviSampleConverter().convert(lengthPrefixed))
    }

    @Test fun offsetAndLength() {
        val rpu = b(0x7C, 0x01) + rpuPayload("mel_orig.bin")
        val au = join(sc4, blSlice, sc4, rpu, sc4, elLayer1)
        val padded = b(9, 9, 9) + au + b(7, 7)
        val out = DoviSampleConverter().convert(padded, 3, au.size)
        assertArrayEquals(join(sc4, blSlice, sc4, b(0x7C, 0x01) + rpuPayload("mel_to_81.bin")), out)
    }

    @Test fun splitHeaders() {
        val nals = DoviSampleConverter.splitAnnexB(join(sc4, aud, sc3, elLayer1, sc4, elWrapped))!!
        assertEquals(listOf(35, 1, 63), nals.map { it.type })
        assertEquals(listOf(0, 1, 0), nals.map { it.layerId })
    }
}
