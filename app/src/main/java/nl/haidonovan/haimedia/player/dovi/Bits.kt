package nl.haidonovan.haimedia.player.dovi

/*
 * Bit-level reader/writer for the Dolby Vision RPU (MSB first, Exp-Golomb ue/se), plus the HEVC
 * emulation-prevention helpers and CRC-32/MPEG-2.
 *
 * Ported from quietvoid's dovi_tool / dolby_vision crate (https://github.com/quietvoid/dovi_tool),
 * MIT licence, Copyright (c) quietvoid. Kotlin port for Hai Media (GPL-3.0).
 */

class DoviException(message: String) : Exception(message)

internal class BitReader(private val data: ByteArray, private val endByte: Int = data.size) {
    var pos = 0L
        private set

    fun available(): Long = endByte * 8L - pos

    val byteAligned: Boolean get() = pos % 8 == 0L

    fun readBit(): Boolean {
        if (pos >= endByte * 8L) throw DoviException("RPU: unexpected end of data")
        val b = data[(pos ushr 3).toInt()].toInt()
        val bit = (b shr (7 - (pos and 7).toInt())) and 1
        pos++
        return bit == 1
    }

    /** Reads [n] (0..64) bits as an unsigned value. */
    fun readBits(n: Int): Long {
        require(n in 0..64)
        if (available() < n) throw DoviException("RPU: unexpected end of data")
        var v = 0L
        repeat(n) { v = (v shl 1) or (if (readBit()) 1L else 0L) }
        return v
    }

    fun readInt(n: Int): Int = readBits(n).toInt()

    fun readUe(): Long {
        var zeros = 0
        while (!readBit()) {
            zeros++
            if (zeros > 32) throw DoviException("RPU: invalid Exp-Golomb code")
        }
        if (zeros == 0) return 0
        return (1L shl zeros) - 1 + readBits(zeros)
    }

    fun readSe(): Long {
        val k = readUe()
        return if (k and 1L == 1L) (k + 1) / 2 else -(k / 2)
    }
}

internal class BitWriter(capacity: Int = 512) {
    private var buf = ByteArray(capacity)
    private var bitPos = 0L

    val byteAligned: Boolean get() = bitPos % 8 == 0L

    private fun ensure(bits: Long) {
        val needBytes = ((bitPos + bits + 7) ushr 3).toInt()
        if (needBytes > buf.size) buf = buf.copyOf(maxOf(needBytes, buf.size * 2))
    }

    fun writeBit(bit: Boolean) {
        ensure(1)
        if (bit) {
            val i = (bitPos ushr 3).toInt()
            buf[i] = (buf[i].toInt() or (1 shl (7 - (bitPos and 7).toInt()))).toByte()
        }
        bitPos++
    }

    /** Writes the low [n] bits of [value], MSB first. */
    fun writeBits(n: Int, value: Long) {
        require(n in 0..64)
        ensure(n.toLong())
        for (i in n - 1 downTo 0) writeBit((value ushr i) and 1L == 1L)
    }

    fun writeUe(value: Long) {
        require(value >= 0) { "ue value must be >= 0" }
        val v = value + 1
        val len = 64 - java.lang.Long.numberOfLeadingZeros(v)
        writeBits(len - 1, 0)
        writeBits(len, v)
    }

    fun writeSe(value: Long) = writeUe(if (value > 0) 2 * value - 1 else -2 * value)

    fun byteAlign() { while (!byteAligned) writeBit(false) }

    /** Bytes written so far (the last byte is zero-padded if not aligned). */
    fun toByteArray(): ByteArray = buf.copyOf(((bitPos + 7) ushr 3).toInt())
}

object Nal {
    /** Removes the HEVC emulation-prevention bytes (00 00 03 → 00 00). Same as dovi_tool. */
    fun unescape(data: ByteArray, from: Int = 0, to: Int = data.size): ByteArray {
        val len = to - from
        if (len <= 2) return data.copyOfRange(from, to)
        val out = java.io.ByteArrayOutputStream(len)
        out.write(data[from].toInt()); out.write(data[from + 1].toInt())
        for (i in from + 2 until to) {
            if (!(data[i - 2].toInt() == 0 && data[i - 1].toInt() == 0 && data[i].toInt() == 3)) out.write(data[i].toInt())
        }
        return out.toByteArray()
    }

    /** Inserts emulation-prevention bytes (00 00 0x with x <= 3 → 00 00 03 0x). Same as dovi_tool. */
    fun escape(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(data.size + data.size / 64 + 4)
        var zeros = 0
        for ((i, b) in data.withIndex()) {
            val v = b.toInt() and 0xFF
            // dovi_tool only checks from index 3 on (`i > 2`); RPUs start with 0x19 so it never matters.
            if (i > 2 && zeros >= 2 && v <= 3) {
                out.write(3)
                zeros = 0
            }
            out.write(v)
            zeros = if (v == 0) zeros + 1 else 0
        }
        return out.toByteArray()
    }
}

internal object Crc32Mpeg2 {
    private val table = IntArray(256) { n ->
        var c = n shl 24
        repeat(8) { c = if (c and 0x80000000.toInt() != 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }
        c
    }

    fun compute(data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        var crc = -1
        for (i in from until to) crc = (crc shl 8) xor table[((crc ushr 24) xor (data[i].toInt() and 0xFF)) and 0xFF]
        return crc
    }
}
