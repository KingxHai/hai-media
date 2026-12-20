package nl.haidonovan.haimedia.player.dovi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Test vectors from dovi_tool (`assets/tests/` .bin files, MIT, see src/test/resources/dovi/NOTICE.txt).
 * Each file is 00 00 00 01 + an escaped RPU (without the 0x7C01 NAL header). Like dovi_tool's own tests,
 * compare `original[4..]` with `written[2..]` (our output does have the 0x7C01 header).
 */
class DoviRpuTest {

    private fun bytes(name: String): ByteArray =
        javaClass.getResourceAsStream("/dovi/$name")!!.use { it.readBytes() }

    private fun parse(name: String) = DoviRpu.parseUnspec62Nalu(bytes(name))

    private fun assertSameRpu(expectedFile: String, written: ByteArray) {
        val expected = bytes(expectedFile)
        assertArrayEquals("bytes differ from $expectedFile", expected.copyOfRange(4, expected.size), written.copyOfRange(2, written.size))
    }

    @Test fun roundTripsAreByteExact() {
        mapOf(
            "fel_orig.bin" to 7, "fel_rpu.bin" to 7, "mel_orig.bin" to 7, "mel_rpu.bin" to 7,
            "fel_to_81.bin" to 8, "mel_to_81.bin" to 8, "profile8.bin" to 8, "profile5.bin" to 5,
            "trailing_bytes_rpu.bin" to 7, "data_before_crc32.bin" to 7, "cmv40_full_rpu.bin" to 8,
            "fix_se_write.bin" to 7,
        ).forEach { (file, profile) ->
            val rpu = parse(file)
            assertEquals("$file profile", profile, rpu.profile)
            assertSameRpu(file, rpu.writeHevcUnspec62Nalu())
        }
    }

    @Test fun elTypes() {
        assertEquals(DoviElType.FEL, parse("fel_orig.bin").elType)
        assertEquals(DoviElType.FEL, parse("fel_rpu.bin").elType)
        assertEquals(DoviElType.MEL, parse("mel_orig.bin").elType)
        assertEquals(DoviElType.MEL, parse("mel_rpu.bin").elType)
        assertNull(parse("profile8.bin").elType)
    }

    /** dovi_tool `mel_conversions`: MEL → 8.1 (mode 2) must equal mel_to_81.bin. */
    @Test fun melTo81MatchesDoviTool() {
        val rpu = parse("mel_orig.bin")
        assertTrue(rpu.convertTo81())
        assertEquals(8, rpu.profile)
        assertSameRpu("mel_to_81.bin", rpu.writeHevcUnspec62Nalu())
    }

    /** dovi_tool `fel_to_p81_preserve_mapping` (mode 4): FEL → 8.1 with mapping must equal fel_to_81.bin. */
    @Test fun felTo81KeepingMappingMatchesDoviTool() {
        val rpu = parse("fel_orig.bin")
        assertTrue(rpu.convertTo81(keepMapping = true))
        assertEquals(8, rpu.profile)
        assertSameRpu("fel_to_81.bin", rpu.writeHevcUnspec62Nalu())
    }

    /**
     * Mode 2 on FEL (what playback uses): same as the mapping-preserving result except that the three
     * reshaping curves become the identity. dovi_tool has no vector for this, so check the structure and
     * that header + DM part (everything outside the mapping) equal fel_to_81.bin.
     */
    @Test fun felTo81RemovesMapping() {
        val rpu = parse("fel_orig.bin")
        assertTrue(rpu.convertTo81())
        assertEquals(8, rpu.profile)
        val out = rpu.writeHevcUnspec62Nalu()
        val again = DoviRpu.parseUnspec62Nalu(out)
        assertEquals(8, again.profile)
        assertNull(again.elType)
        val m = again.mapping!!
        assertNull(m.nlq); assertNull(m.nlqMethodIdc); assertNull(m.nlqPredPivotValue)
        m.curves.forEach { c ->
            assertArrayEquals(intArrayOf(0, 1023), c.pivots)
            val p = c.pieces.single() as MappingPiece.Polynomial
            assertEquals(0L, p.order)
            assertArrayEquals(longArrayOf(0, 1), p.coefInt)
            assertArrayEquals(longArrayOf(0, 0), p.coef)
        }
        val reference = DoviRpu.parseUnspec62Nalu(bytes("fel_to_81.bin"))
        assertEquals(reference.mapping!!.vdrRpuId, m.vdrRpuId)
        assertDmEquals(reference.dm!!, again.dm!!)
        // Header identical too
        val w1 = BitWriter(); reference.header.write(w1)
        val w2 = BitWriter(); again.header.write(w2)
        assertArrayEquals(w1.toByteArray(), w2.toByteArray())
    }

    /** dovi_tool `p8_bypass`: converting a profile 8 RPU changes nothing. */
    @Test fun profile8IsNoOp() {
        val rpu = parse("profile8.bin")
        assertTrue(rpu.convertTo81())
        assertSameRpu("profile8.bin", rpu.writeHevcUnspec62Nalu())
    }

    @Test fun profile5IsNotConverted() {
        assertFalse(parse("profile5.bin").convertTo81())
    }

    @Test fun corruptRpuIsRejected() {
        val b = bytes("mel_orig.bin")
        b[40] = (b[40].toInt() xor 0x10).toByte()
        try { DoviRpu.parseUnspec62Nalu(b); fail("CRC error expected") } catch (e: DoviException) { assertNotNull(e.message) }
    }

    @Test fun emulationPreventionRoundTrip() {
        val raw = byteArrayOf(0x19, 0, 0, 0, 0, 0, 1, 0, 0, 2, 0, 0, 3, 5, 0, 0)
        val esc = Nal.escape(raw)
        assertArrayEquals(byteArrayOf(0x19, 0, 0, 3, 0, 0, 3, 0, 1, 0, 0, 3, 2, 0, 0, 3, 3, 5, 0, 0), esc)
        assertArrayEquals(raw, Nal.unescape(esc))
    }

    @Test fun expGolomb() {
        val w = BitWriter()
        val values = listOf(0L, 1L, 2L, 7L, 255L, 65535L, 1L shl 31)
        values.forEach { w.writeUe(it) }
        listOf(0L, 1L, -1L, 5L, -12345L).forEach { w.writeSe(it) }
        w.byteAlign()
        val r = BitReader(w.toByteArray())
        values.forEach { assertEquals(it, r.readUe()) }
        listOf(0L, 1L, -1L, 5L, -12345L).forEach { assertEquals(it, r.readSe()) }
    }

    private fun assertDmEquals(a: VdrDmData, b: VdrDmData) {
        val w1 = BitWriter(); a.write(w1)
        val w2 = BitWriter(); b.write(w2)
        assertArrayEquals(w1.toByteArray(), w2.toByteArray())
    }
}
