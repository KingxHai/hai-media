package nl.haidonovan.haimedia.player.dovi

/*
 * Dolby Vision RPU (reference processing unit) parser + writer, with the profile 7 → 8.1 conversion
 * ("dovi_tool convert --discard -m 2").
 *
 * Ported from quietvoid's dovi_tool / dolby_vision crate 3.4.0 (https://github.com/quietvoid/dovi_tool,
 * `dolby_vision/src/rpu/`), MIT licence, Copyright (c) quietvoid. Kotlin port for Hai Media (GPL-3.0).
 *
 * Differences from the Rust original:
 * - The DM extension blocks (CM v2.9 / v4.0 levels 1–255) are kept as raw byte payloads per block instead
 *   of being decoded level by level. The conversion never touches them, and because dovi_tool's parser
 *   requires each block to have its canonical length and zero padding, a raw copy writes exactly the same
 *   bits. (Unknown levels are kept instead of rejected.)
 * - Each mapping piece is written with its own mapping_idc (spec behaviour); dovi_tool writes the last
 *   piece's idc for the whole component, which is identical for real streams (one method per component).
 * - Only what playback needs: parse, convert to 8.1 (with or without keeping the mapping), write.
 */

const val RPU_PREFIX = 0x19
private const val FINAL_BYTE = 0x80
private const val CRC32_TERMINATOR_BITS = 40L
private const val DM_DATA_PAYLOAD2_MIN_BITS = 56L
private const val NUM_COMPONENTS = 3
private const val MMR_MAX_COEFFS = 7
private const val RESHAPING_MAX_PIECES = 8

enum class DoviElType { MEL, FEL }

class RpuHeader(
    var rpuType: Int = 2,
    var rpuFormat: Int = 0,
    var vdrRpuProfile: Int = 0,
    var vdrRpuLevel: Int = 0,
    var vdrSeqInfoPresent: Boolean = false,
    var chromaResamplingExplicitFilter: Boolean = false,
    var coefficientDataType: Int = 0,
    var coefficientLog2Denom: Long = 0,
    var vdrRpuNormalizedIdc: Int = 0,
    var blVideoFullRange: Boolean = false,
    var blBitDepthMinus8: Long = 0,
    /** el_bit_depth_minus8 incl. ext_mapping_idc in the upper bits, kept as coded. */
    var elBitDepthMinus8Raw: Long = 0,
    var vdrBitDepthMinus8: Long = 0,
    var spatialResamplingFilter: Boolean = false,
    var reservedZero3Bits: Int = 0,
    var elSpatialResamplingFilter: Boolean = false,
    var disableResidual: Boolean = false,
    var vdrDmMetadataPresent: Boolean = false,
    var usePrevVdrRpu: Boolean = false,
    var prevVdrRpuId: Long = 0,
) {
    val elBitDepthMinus8: Long get() = elBitDepthMinus8Raw and 0xFF
    /** Bits per coefficient (coefficient_log2_denom_length). */
    val coefficientBits: Int get() = when (coefficientDataType) {
        0 -> coefficientLog2Denom.toInt()
        1 -> 32
        else -> 0
    }
    val hasSeqDepthInfo: Boolean get() = rpuFormat and 0x700 == 0

    val doviProfile: Int get() = when {
        vdrRpuProfile == 0 && blVideoFullRange -> 5
        vdrRpuProfile == 1 ->
            if (elSpatialResamplingFilter && !disableResidual) { if (vdrBitDepthMinus8 == 4L) 7 else 4 } else 8
        else -> 0
    }

    internal fun write(w: BitWriter) {
        w.writeBits(6, rpuType.toLong())
        w.writeBits(11, rpuFormat.toLong())
        w.writeBits(4, vdrRpuProfile.toLong())
        w.writeBits(4, vdrRpuLevel.toLong())
        w.writeBit(vdrSeqInfoPresent)
        if (vdrSeqInfoPresent) {
            w.writeBit(chromaResamplingExplicitFilter)
            w.writeBits(2, coefficientDataType.toLong())
            if (coefficientDataType == 0) w.writeUe(coefficientLog2Denom)
            w.writeBits(2, vdrRpuNormalizedIdc.toLong())
            w.writeBit(blVideoFullRange)
            if (hasSeqDepthInfo) {
                w.writeUe(blBitDepthMinus8)
                w.writeUe(elBitDepthMinus8Raw)
                w.writeUe(vdrBitDepthMinus8)
                w.writeBit(spatialResamplingFilter)
                w.writeBits(3, reservedZero3Bits.toLong())
                w.writeBit(elSpatialResamplingFilter)
                w.writeBit(disableResidual)
            }
        }
        w.writeBit(vdrDmMetadataPresent)
        w.writeBit(usePrevVdrRpu)
        if (usePrevVdrRpu) w.writeUe(prevVdrRpuId)
    }

    companion object {
        internal fun parse(r: BitReader): RpuHeader {
            val h = RpuHeader()
            h.rpuType = r.readInt(6)
            if (h.rpuType != 2) throw DoviException("RPU: rpu_type ${h.rpuType} != 2")
            h.rpuFormat = r.readInt(11)
            h.vdrRpuProfile = r.readInt(4)
            h.vdrRpuLevel = r.readInt(4)
            h.vdrSeqInfoPresent = r.readBit()
            if (h.vdrSeqInfoPresent) {
                h.chromaResamplingExplicitFilter = r.readBit()
                h.coefficientDataType = r.readInt(2)
                if (h.coefficientDataType == 0) h.coefficientLog2Denom = r.readUe()
                h.vdrRpuNormalizedIdc = r.readInt(2)
                h.blVideoFullRange = r.readBit()
                if (h.hasSeqDepthInfo) {
                    h.blBitDepthMinus8 = r.readUe()
                    h.elBitDepthMinus8Raw = r.readUe()
                    h.vdrBitDepthMinus8 = r.readUe()
                    h.spatialResamplingFilter = r.readBit()
                    h.reservedZero3Bits = r.readInt(3)
                    h.elSpatialResamplingFilter = r.readBit()
                    h.disableResidual = r.readBit()
                }
                if (h.coefficientDataType > 1) throw DoviException("RPU: invalid coefficient_data_type ${h.coefficientDataType}")
            }
            h.vdrDmMetadataPresent = r.readBit()
            h.usePrevVdrRpu = r.readBit()
            if (h.usePrevVdrRpu) h.prevVdrRpuId = r.readUe()
            return h
        }
    }
}

/** One piece of a reshaping curve: polynomial (luma, usually) or MMR (chroma, usually). */
sealed class MappingPiece {
    class Polynomial(val order: Long, val linearInterp: Boolean, val coefInt: LongArray, val coef: LongArray) : MappingPiece()
    class Mmr(val order: Int, val constantInt: Long, val constant: Long, val coefInt: Array<LongArray>, val coef: Array<LongArray>) : MappingPiece()
}

class ReshapingCurve(var pivots: IntArray, var pieces: List<MappingPiece>) {
    val numPivotsMinus2: Int get() = pivots.size - 2
}

class RpuNlq(
    val offset: IntArray = IntArray(NUM_COMPONENTS),
    val vdrInMaxInt: LongArray = LongArray(NUM_COMPONENTS),
    val vdrInMax: LongArray = LongArray(NUM_COMPONENTS),
    val slopeInt: LongArray = LongArray(NUM_COMPONENTS),
    val slope: LongArray = LongArray(NUM_COMPONENTS),
    val thresholdInt: LongArray = LongArray(NUM_COMPONENTS),
    val threshold: LongArray = LongArray(NUM_COMPONENTS),
) {
    /** MEL = the enhancement layer carries no residual (all NLQ parameters neutral). */
    val isMel: Boolean get() = offset.all { it == 0 } && vdrInMaxInt.all { it == 1L } && vdrInMax.all { it == 0L } &&
        slopeInt.all { it == 0L } && slope.all { it == 0L } && thresholdInt.all { it == 0L } && threshold.all { it == 0L }
}

class RpuMapping(
    var vdrRpuId: Long = 0,
    var mappingColorSpace: Long = 0,
    var mappingChromaFormatIdc: Long = 0,
    var curves: Array<ReshapingCurve> = emptyArray(),
    var nlqMethodIdc: Int? = null,
    var nlqPredPivotValue: IntArray? = null,
    var numXPartitionsMinus1: Long = 0,
    var numYPartitionsMinus1: Long = 0,
    var nlq: RpuNlq? = null,
) {
    /** All three curves to the 8.1 no-op: pivots 0–1023, one linear piece y = x. */
    fun setEmptyP81Mapping() {
        curves = Array(NUM_COMPONENTS) {
            ReshapingCurve(intArrayOf(0, 1023), listOf(MappingPiece.Polynomial(0, false, longArrayOf(0, 1), longArrayOf(0, 0))))
        }
    }

    internal fun write(w: BitWriter, h: RpuHeader) {
        val blBits = (h.blBitDepthMinus8 + 8).toInt()
        val coefBits = h.coefficientBits
        w.writeUe(vdrRpuId)
        w.writeUe(mappingColorSpace)
        w.writeUe(mappingChromaFormatIdc)
        for (c in curves) {
            w.writeUe(c.numPivotsMinus2.toLong())
            c.pivots.forEach { w.writeBits(blBits, it.toLong()) }
        }
        if (h.hasSeqDepthInfo && !h.disableResidual) {
            nlqMethodIdc?.let { w.writeBits(3, it.toLong()) }
            nlqPredPivotValue?.forEach { w.writeBits(blBits, it.toLong()) }
        }
        w.writeUe(numXPartitionsMinus1)
        w.writeUe(numYPartitionsMinus1)
        for (c in curves) {
            for (p in c.pieces) when (p) {
                is MappingPiece.Polynomial -> {
                    w.writeUe(0)
                    w.writeUe(p.order)
                    if (p.order == 0L) w.writeBit(p.linearInterp)
                    if (p.order == 0L && p.linearInterp) throw DoviException("RPU: linear interpolation is not supported")
                    for (j in 0..p.order.toInt() + 1) {
                        if (h.coefficientDataType == 0) w.writeSe(p.coefInt[j])
                        w.writeBits(coefBits, p.coef[j])
                    }
                }
                is MappingPiece.Mmr -> {
                    w.writeUe(1)
                    w.writeBits(2, p.order.toLong())
                    if (h.coefficientDataType == 0) w.writeSe(p.constantInt)
                    w.writeBits(coefBits, p.constant)
                    for (j in 0..p.order) for (k in 0 until MMR_MAX_COEFFS) {
                        if (h.coefficientDataType == 0) w.writeSe(p.coefInt[j][k])
                        w.writeBits(coefBits, p.coef[j][k])
                    }
                }
            }
        }
        nlq?.let { n ->
            val elBits = (h.elBitDepthMinus8 + 8).toInt()
            for (cmp in 0 until NUM_COMPONENTS) {
                w.writeBits(elBits, n.offset[cmp].toLong())
                if (h.coefficientDataType == 0) w.writeUe(n.vdrInMaxInt[cmp])
                w.writeBits(coefBits, n.vdrInMax[cmp])
                if (nlqMethodIdc == 0) {
                    if (h.coefficientDataType == 0) w.writeUe(n.slopeInt[cmp])
                    w.writeBits(coefBits, n.slope[cmp])
                    if (h.coefficientDataType == 0) w.writeUe(n.thresholdInt[cmp])
                    w.writeBits(coefBits, n.threshold[cmp])
                }
            }
        }
    }

    companion object {
        internal fun parse(r: BitReader, h: RpuHeader): RpuMapping {
            val m = RpuMapping(vdrRpuId = r.readUe(), mappingColorSpace = r.readUe(), mappingChromaFormatIdc = r.readUe())
            val blBits = (h.blBitDepthMinus8 + 8).toInt()
            if (blBits !in 8..16) throw DoviException("RPU: invalid BL bit depth $blBits")
            val coefBits = h.coefficientBits
            val pivots = Array(NUM_COMPONENTS) {
                val n = r.readUe()
                if (n >= RESHAPING_MAX_PIECES) throw DoviException("RPU: num_pivots_minus2 $n too large")
                IntArray(n.toInt() + 2) { r.readInt(blBits) }
            }
            if (h.hasSeqDepthInfo && !h.disableResidual) {
                val idc = r.readInt(3)
                if (idc != 0) throw DoviException("RPU: unsupported nlq_method_idc $idc")
                m.nlqMethodIdc = idc
                m.nlqPredPivotValue = IntArray(2) { r.readInt(blBits) }
            }
            m.numXPartitionsMinus1 = r.readUe()
            m.numYPartitionsMinus1 = r.readUe()
            m.curves = Array(NUM_COMPONENTS) { cmp ->
                val numPieces = pivots[cmp].size - 1
                val pieces = List(numPieces) {
                    when (val idc = r.readUe()) {
                        0L -> {
                            val order = r.readUe()
                            if (order > 1) throw DoviException("RPU: poly_order_minus1 $order > 1")
                            val linear = if (order == 0L) r.readBit() else false
                            if (order == 0L && linear) throw DoviException("RPU: linear interpolation is not supported")
                            val count = order.toInt() + 2
                            val ints = LongArray(count)
                            val coefs = LongArray(count)
                            for (j in 0 until count) {
                                if (h.coefficientDataType == 0) ints[j] = r.readSe()
                                coefs[j] = r.readBits(coefBits)
                            }
                            MappingPiece.Polynomial(order, linear, ints, coefs)
                        }
                        1L -> {
                            val order = r.readInt(2)
                            if (order > 2) throw DoviException("RPU: mmr_order_minus1 $order > 2")
                            val cInt = if (h.coefficientDataType == 0) r.readSe() else 0L
                            val c = r.readBits(coefBits)
                            val ints = Array(order + 1) { LongArray(MMR_MAX_COEFFS) }
                            val coefs = Array(order + 1) { LongArray(MMR_MAX_COEFFS) }
                            for (j in 0..order) for (k in 0 until MMR_MAX_COEFFS) {
                                if (h.coefficientDataType == 0) ints[j][k] = r.readSe()
                                coefs[j][k] = r.readBits(coefBits)
                            }
                            MappingPiece.Mmr(order, cInt, c, ints, coefs)
                        }
                        else -> throw DoviException("RPU: invalid mapping_idc $idc")
                    }
                }
                ReshapingCurve(pivots[cmp], pieces)
            }
            if (m.nlqMethodIdc != null) {
                val n = RpuNlq()
                val elBits = (h.elBitDepthMinus8 + 8).toInt()
                for (cmp in 0 until NUM_COMPONENTS) {
                    n.offset[cmp] = r.readInt(elBits)
                    if (h.coefficientDataType == 0) n.vdrInMaxInt[cmp] = r.readUe()
                    n.vdrInMax[cmp] = r.readBits(coefBits)
                    if (h.coefficientDataType == 0) n.slopeInt[cmp] = r.readUe()
                    n.slope[cmp] = r.readBits(coefBits)
                    if (h.coefficientDataType == 0) n.thresholdInt[cmp] = r.readUe()
                    n.threshold[cmp] = r.readBits(coefBits)
                }
                m.nlq = n
            }
            return m
        }
    }
}

/** One DM extension metadata block, payload kept as coded (exactly `length` bytes). */
class ExtBlock(val level: Int, val payload: ByteArray)

class VdrDmData(
    val compressed: Boolean,
    var affectedDmMetadataId: Long = 0,
    var currentDmMetadataId: Long = 0,
    var sceneRefreshFlag: Long = 0,
    /** ycc_to_rgb_coef0..8 (16-bit signed, stored as coded). */
    val yccToRgbCoef: IntArray = IntArray(9),
    val yccToRgbOffset: LongArray = LongArray(3),
    val rgbToLmsCoef: IntArray = IntArray(9),
    var signalEotf: Int = 0,
    var signalEotfParam0: Int = 0,
    var signalEotfParam1: Int = 0,
    var signalEotfParam2: Long = 0,
    var signalBitDepth: Int = 0,
    var signalColorSpace: Int = 0,
    var signalChromaFormat: Int = 0,
    var signalFullRangeFlag: Int = 0,
    var sourceMinPq: Int = 0,
    var sourceMaxPq: Int = 0,
    var sourceDiagonal: Int = 0,
    var cmv29: List<ExtBlock>? = null,
    var cmv40: List<ExtBlock>? = null,
) {
    /** Same values as dovi_tool's `set_p81_coeffs` (BT.2020 YCbCr → RGB → LMS). */
    fun setP81Coeffs() {
        intArrayOf(9574, 0, 13802, 9574, -1540, -5348, 9574, 17610, 0).copyInto(yccToRgbCoef)
        longArrayOf(16777216, 134217728, 134217728).copyInto(yccToRgbOffset)
        intArrayOf(7222, 8771, 390, 2654, 12430, 1300, 0, 422, 15962).copyInto(rgbToLmsCoef)
        signalColorSpace = 0
    }

    internal fun write(w: BitWriter) {
        w.writeUe(affectedDmMetadataId)
        w.writeUe(currentDmMetadataId)
        w.writeUe(sceneRefreshFlag)
        if (!compressed) {
            yccToRgbCoef.forEach { w.writeBits(16, it.toLong()) }
            yccToRgbOffset.forEach { w.writeBits(32, it) }
            rgbToLmsCoef.forEach { w.writeBits(16, it.toLong()) }
            w.writeBits(16, signalEotf.toLong())
            w.writeBits(16, signalEotfParam0.toLong())
            w.writeBits(16, signalEotfParam1.toLong())
            w.writeBits(32, signalEotfParam2)
            w.writeBits(5, signalBitDepth.toLong())
            w.writeBits(2, signalColorSpace.toLong())
            w.writeBits(2, signalChromaFormat.toLong())
            w.writeBits(2, signalFullRangeFlag.toLong())
            w.writeBits(12, sourceMinPq.toLong())
            w.writeBits(12, sourceMaxPq.toLong())
            w.writeBits(10, sourceDiagonal.toLong())
        }
        cmv29?.let { writeBlocks(w, it) }
        cmv40?.let { writeBlocks(w, it) }
    }

    private fun writeBlocks(w: BitWriter, blocks: List<ExtBlock>) {
        w.writeUe(blocks.size.toLong())
        w.byteAlign() // dm_alignment_zero_bit
        for (b in blocks) {
            w.writeUe(b.payload.size.toLong())
            w.writeBits(8, b.level.toLong())
            b.payload.forEach { w.writeBits(8, (it.toInt() and 0xFF).toLong()) }
        }
    }

    companion object {
        internal fun parse(r: BitReader, h: RpuHeader): VdrDmData {
            val compressed = h.reservedZero3Bits == 1
            val d = VdrDmData(compressed, r.readUe(), r.readUe(), r.readUe())
            if (d.affectedDmMetadataId > 15) throw DoviException("RPU: affected_dm_metadata_id > 15")
            if (!compressed) {
                for (i in 0 until 9) d.yccToRgbCoef[i] = r.readInt(16)
                for (i in 0 until 3) d.yccToRgbOffset[i] = r.readBits(32)
                for (i in 0 until 9) d.rgbToLmsCoef[i] = r.readInt(16)
                d.signalEotf = r.readInt(16)
                d.signalEotfParam0 = r.readInt(16)
                d.signalEotfParam1 = r.readInt(16)
                d.signalEotfParam2 = r.readBits(32)
                d.signalBitDepth = r.readInt(5)
                d.signalColorSpace = r.readInt(2)
                d.signalChromaFormat = r.readInt(2)
                d.signalFullRangeFlag = r.readInt(2)
                d.sourceMinPq = r.readInt(12)
                d.sourceMaxPq = r.readInt(12)
                d.sourceDiagonal = r.readInt(10)
            }
            d.cmv29 = parseBlocks(r, maxBlocks = 13)
            if (r.available() >= DM_DATA_PAYLOAD2_MIN_BITS) d.cmv40 = parseBlocks(r, maxBlocks = 64)
            return d
        }

        private fun parseBlocks(r: BitReader, maxBlocks: Int): List<ExtBlock> {
            val n = r.readUe()
            if (n > maxBlocks) throw DoviException("RPU: too many extension blocks ($n)")
            while (!r.byteAligned) if (r.readBit()) throw DoviException("RPU: dm_alignment_zero_bit != 0")
            return List(n.toInt()) {
                val length = r.readUe()
                if (length > 1024 || length * 8 + 8 > r.available()) throw DoviException("RPU: invalid extension block length $length")
                val level = r.readInt(8)
                ExtBlock(level, ByteArray(length.toInt()) { r.readInt(8).toByte() })
            }
        }
    }
}

class DoviRpu(
    val header: RpuHeader,
    var mapping: RpuMapping?,
    var dm: VdrDmData?,
    /** Bits between the RPU alignment and the CRC32 (rare), kept as coded. */
    private val remainingBits: BooleanArray?,
    private val crc32: Int,
    private val trailingZeroes: Int,
) {
    var modified = false
        private set

    val profile: Int get() = header.doviProfile
    val elType: DoviElType? get() = mapping?.nlq?.let { if (it.isMel) DoviElType.MEL else DoviElType.FEL }

    /**
     * Profile 7 (or 8) → 8.1, as `dovi_tool convert -m 2`: the residual/NLQ part goes, the DM matrix becomes
     * the 8.1 one and — for FEL only (its mapping only made sense together with the residual) — the
     * reshaping becomes the no-op. [keepMapping] = dovi_tool's mode 4 ("to 8.1, preserving the mapping").
     * @return false if this RPU's profile can't be converted (left unchanged).
     */
    fun convertTo81(keepMapping: Boolean = false): Boolean {
        if (profile != 7 && profile != 8) return false
        val fel = elType == DoviElType.FEL
        modified = true
        header.elSpatialResamplingFilter = false
        header.disableResidual = true
        mapping?.apply {
            nlqMethodIdc = null
            nlqPredPivotValue = null
            numXPartitionsMinus1 = 0
            numYPartitionsMinus1 = 0
            nlq = null
        }
        dm?.setP81Coeffs()
        if (fel && !keepMapping) mapping?.setEmptyP81Mapping()
        return true
    }

    /** RPU bytes without NAL header and without emulation prevention (starts with 0x19). */
    fun writeRpu(): ByteArray {
        val w = BitWriter()
        w.writeBits(8, RPU_PREFIX.toLong())
        header.write(w)
        if (header.rpuType == 2) {
            if (!header.usePrevVdrRpu) mapping?.write(w, header)
            if (header.vdrDmMetadataPresent) dm?.write(w)
        }
        remainingBits?.forEach { w.writeBit(it) }
        w.byteAlign()
        val body = w.toByteArray()
        val crc = Crc32Mpeg2.compute(body, 1, body.size)
        if (!modified && crc != crc32) throw DoviException("RPU: CRC32 mismatch after rewrite")
        val out = body.copyOf(body.size + 5 + trailingZeroes)
        out[body.size] = (crc ushr 24).toByte()
        out[body.size + 1] = (crc ushr 16).toByte()
        out[body.size + 2] = (crc ushr 8).toByte()
        out[body.size + 3] = crc.toByte()
        out[body.size + 4] = FINAL_BYTE.toByte()
        return out
    }

    /** Complete HEVC UNSPEC62 NAL payload: 0x7C 0x01 + escaped RPU. */
    fun writeHevcUnspec62Nalu(): ByteArray {
        val escaped = Nal.escape(writeRpu())
        return byteArrayOf(0x7C, 0x01) + escaped
    }

    companion object {
        /**
         * Parses an RPU as found in an HEVC stream: with or without start code / 0x7C01 NAL header,
         * still escaped (emulation-prevention bytes are removed here).
         */
        fun parseUnspec62Nalu(data: ByteArray, from: Int = 0, to: Int = data.size): DoviRpu {
            val start = trimmedStart(data, from, to)
            return parse(Nal.unescape(data, start, to))
        }

        private fun trimmedStart(d: ByteArray, from: Int, to: Int): Int {
            if (to - from < 25) throw DoviException("RPU: invalid length ${to - from}")
            fun b(i: Int) = d[from + i].toInt() and 0xFF
            return when {
                b(0) == 0 && b(1) == 0 && b(2) == 0 && b(3) == 1 && b(4) == 25 -> from + 4
                b(0) == 0 && b(1) == 0 && b(2) == 1 && b(3) == 25 && b(4) == 8 -> from + 3
                (b(0) == 0 || b(0) == 0x7C) && b(1) == 1 && b(2) == 25 && b(3) == 8 && b(4) == 9 -> from + 2
                b(0) == 1 && b(1) == 25 && b(2) == 8 && b(3) == 9 -> from + 1
                b(0) == 25 && b(1) == 8 && b(2) == 9 -> from
                else -> throw DoviException("RPU: invalid start bytes")
            }
        }

        /** Parses unescaped RPU bytes starting with 0x19. */
        fun parse(data: ByteArray): DoviRpu {
            var trailing = 0
            while (trailing < data.size && data[data.size - 1 - trailing].toInt() == 0) trailing++
            val end = data.size - trailing
            if (end < 7) throw DoviException("RPU: too short")
            if (data[end - 1].toInt() and 0xFF != FINAL_BYTE) throw DoviException("RPU: invalid last byte")
            val crcStart = end - 5
            val computed = Crc32Mpeg2.compute(data, 1, crcStart)
            val received = ((data[crcStart].toInt() and 0xFF) shl 24) or ((data[crcStart + 1].toInt() and 0xFF) shl 16) or
                ((data[crcStart + 2].toInt() and 0xFF) shl 8) or (data[crcStart + 3].toInt() and 0xFF)
            if (computed != received) throw DoviException("RPU: CRC32 mismatch")

            val r = BitReader(data, end)
            if (r.readInt(8) != RPU_PREFIX) throw DoviException("RPU: prefix != 0x19")
            val header = RpuHeader.parse(r)
            if (header.vdrRpuLevel != 0) throw DoviException("RPU: vdr_rpu_level != 0")
            val mapping = if (!header.usePrevVdrRpu) RpuMapping.parse(r, header) else null
            val dm = if (header.vdrDmMetadataPresent) VdrDmData.parse(r, header) else null
            while (!r.byteAligned) if (r.readBit()) throw DoviException("RPU: rpu_alignment_zero_bit != 0")
            val remaining = if (r.available() > CRC32_TERMINATOR_BITS)
                BooleanArray((r.available() - CRC32_TERMINATOR_BITS).toInt()) { r.readBit() } else null
            if (r.available() != CRC32_TERMINATOR_BITS) throw DoviException("RPU: expected 40 bits before the end, have ${r.available()}")
            return DoviRpu(header, mapping, dm, remaining, received, trailing)
        }
    }
}
