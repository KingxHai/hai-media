package nl.haidonovan.haimedia.player.dovi

/**
 * Rewrites one HEVC access unit (Annex B, as Media3's MKV/MP4 extractors hand it to the TrackOutput)
 * from Dolby Vision profile 7 to profile 8.1, like `dovi_tool convert --discard -m 2`:
 * - enhancement-layer NAL units are dropped: NAL type 63 (UNSPEC63, how single-track BD rips carry the
 *   EL) and anything with nuh_layer_id != 0;
 * - every RPU (NAL type 62, UNSPEC62) is converted to profile 8.1 ([DoviRpu.convertTo81]); an RPU that
 *   can't be parsed is dropped (better no metadata for one frame than P7 metadata on an 8.1 stream).
 *
 * Pure Kotlin (no Android), not thread-safe: one instance per track.
 */
class DoviSampleConverter(private val keepMapping: Boolean = false) {

    var samples = 0L; private set
    var rpusConverted = 0L; private set
    var rpusDropped = 0L; private set
    var elNalsDropped = 0L; private set
    /** Last error while converting an RPU (for logging). */
    var lastError: String? = null; private set

    private val out = java.io.ByteArrayOutputStream(1 shl 16)

    /**
     * @return the rewritten access unit, or [data] itself (same array) if nothing had to change
     *   or the data isn't Annex B.
     */
    fun convert(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): ByteArray {
        samples++
        val end = offset + length
        val nals = splitAnnexB(data, offset, end) ?: return sliceOrSame(data, offset, length)
        var changed = false
        for (n in nals) if (n.type == NAL_UNSPEC62 || isEnhancementLayer(n)) { changed = true; break }
        if (!changed) return sliceOrSame(data, offset, length)

        out.reset()
        for (n in nals) {
            when {
                isEnhancementLayer(n) -> elNalsDropped++
                n.type == NAL_UNSPEC62 -> {
                    val rewritten = runCatching {
                        val rpu = DoviRpu.parseUnspec62Nalu(data, n.start, n.end)
                        if (!rpu.convertTo81(keepMapping)) throw DoviException("RPU profile ${rpu.profile} can't become 8.1")
                        rpu.writeHevcUnspec62Nalu()
                    }.onFailure { lastError = it.message ?: it.toString() }.getOrNull()
                    if (rewritten == null) rpusDropped++ else {
                        rpusConverted++
                        out.write(START_CODE)
                        out.write(rewritten)
                    }
                }
                else -> {
                    out.write(START_CODE)
                    out.write(data, n.start, n.end - n.start)
                }
            }
        }
        return out.toByteArray()
    }

    private fun sliceOrSame(data: ByteArray, offset: Int, length: Int) =
        if (offset == 0 && length == data.size) data else data.copyOfRange(offset, offset + length)

    /** Start (after the start code) and end of one NAL unit, plus its header fields. */
    class NalRange(val start: Int, val end: Int, val type: Int, val layerId: Int)

    companion object {
        const val NAL_UNSPEC62 = 62
        const val NAL_UNSPEC63 = 63
        private val START_CODE = byteArrayOf(0, 0, 0, 1)

        fun isEnhancementLayer(n: NalRange) = n.type == NAL_UNSPEC63 || n.layerId != 0

        /**
         * Splits Annex B data into NAL units. null if the data doesn't start with a start code
         * (then it isn't Annex B and we leave it alone).
         */
        fun splitAnnexB(d: ByteArray, from: Int = 0, to: Int = d.size): List<NalRange>? {
            val first = findStartCode(d, from, to)
            if (first < 0) return null
            // Only zero bytes may come before the first start code.
            for (i in from until first) if (d[i].toInt() != 0) return null
            val list = ArrayList<NalRange>(8)
            var nalStart = first + 3
            while (nalStart < to) {
                val next = findStartCode(d, nalStart, to)
                var nalEnd = if (next < 0) to else next
                // A 4-byte start code: its leading zero isn't part of this NAL unit.
                if (next >= 0 && nalEnd > nalStart && d[nalEnd - 1].toInt() == 0) nalEnd--
                if (nalEnd - nalStart >= 2) {
                    val b0 = d[nalStart].toInt() and 0xFF
                    val b1 = d[nalStart + 1].toInt() and 0xFF
                    list += NalRange(nalStart, nalEnd, (b0 shr 1) and 0x3F, ((b0 and 1) shl 5) or (b1 shr 3))
                }
                if (next < 0) break
                nalStart = next + 3
            }
            return list
        }

        /** Index of the next 00 00 01 at or after [from], or -1. */
        private fun findStartCode(d: ByteArray, from: Int, to: Int): Int {
            var i = from
            while (i + 2 < to) {
                val b2 = d[i + 2].toInt()
                when {
                    b2 > 1 || b2 < 0 -> i += 3
                    b2 == 0 -> i += 1
                    // b2 == 1
                    d[i + 1].toInt() == 0 && d[i].toInt() == 0 -> return i
                    else -> i += 3
                }
            }
            return -1
        }
    }
}
