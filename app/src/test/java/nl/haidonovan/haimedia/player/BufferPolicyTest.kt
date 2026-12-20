package nl.haidonovan.haimedia.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferPolicyTest {
    private val mib = 1024L * 1024L

    @Test fun autoIsLargeOnWifiOnly() {
        assertTrue(BufferPolicy.useLarge(BufferChoice.AUTO, onMobileData = false, lowRamDevice = false))
        assertFalse(BufferPolicy.useLarge(BufferChoice.AUTO, onMobileData = true, lowRamDevice = false))
        assertFalse(BufferPolicy.useLarge(BufferChoice.AUTO, onMobileData = false, lowRamDevice = true))
        assertTrue(BufferPolicy.useLarge(BufferChoice.LARGE, onMobileData = true, lowRamDevice = true))
        assertFalse(BufferPolicy.useLarge(BufferChoice.NORMAL, onMobileData = false, lowRamDevice = false))
    }

    @Test fun bytesAreBitrateTimesSecondsPlusMargin() {
        // 8 Mbit/s = 1 MB/s → 240 s = 240 MB + 10 %
        assertEquals(264_000_000L, BufferPolicy.bytesFor(8_000_000, 240))
        // onbekend → 20 Mbit/s
        assertEquals(BufferPolicy.bytesFor(20_000_000, 60), BufferPolicy.bytesFor(null, 60))
        assertEquals(240, BufferPolicy.secondsFor(8_000_000, 264_000_000L))
    }

    @Test fun lowBitrateGetsFullFourMinutes() {
        val t = BufferPolicy.media3(large = true, bitrate = 4_000_000, maxHeapBytes = 512 * mib)
        assertTrue(t.large)
        assertEquals(240, t.seconds)
        assertEquals(240, t.fitSeconds)
        // 4 Mbit/s × 240 s = 132 MB < Media3-standaard: het plafond blijft de standaard (tijd begrenst hier)
        assertEquals(BufferPolicy.MEDIA3_DEFAULT_BYTES, t.bytes)
        assertEquals(BufferPolicy.bytesFor(12_000_000, 240), BufferPolicy.media3(true, 12_000_000, 1024 * mib).bytes)
        assertEquals(2_000, t.startMs)
        assertEquals(2_500, t.rebufferMs)
    }

    @Test fun remux4kIsCappedByHeap() {
        // 80 Mbit/s × 240 s = 2,6 GB; heap 512 MB → budget 256 MB
        val t = BufferPolicy.media3(large = true, bitrate = 80_000_000, maxHeapBytes = 512 * mib)
        assertEquals(256 * mib, t.bytes)
        assertTrue(t.fitSeconds!! in 20..30)
    }

    @Test fun largeIsNeverSmallerThanMedia3Default() {
        // Kleine heap (192 MB): budget zou 96 MB zijn, maar Normaal gebruikt al ~137 MB.
        val t = BufferPolicy.media3(large = true, bitrate = 80_000_000, maxHeapBytes = 192 * mib)
        assertEquals(BufferPolicy.MEDIA3_DEFAULT_BYTES, t.bytes)
    }

    @Test fun hugeHeapIsCappedAtOneGigabyte() {
        assertEquals(BufferPolicy.MAX_BYTES, BufferPolicy.media3Budget(8L * 1024 * mib))
    }

    @Test fun normalKeepsDefaults() {
        val t = BufferPolicy.media3(large = false, bitrate = null, maxHeapBytes = 512 * mib)
        assertFalse(t.large)
        assertEquals(50, t.seconds)
        assertEquals(BufferPolicy.MEDIA3_DEFAULT_BYTES, t.bytes)
        assertNull(t.fitSeconds)
        val m = BufferPolicy.mpv(large = false, bitrate = 10_000_000, availRamBytes = 4096 * mib)
        assertEquals(64 * mib, m.bytes)
        assertEquals(32 * mib, m.backBytes)
    }

    @Test fun mpvUsesQuarterOfFreeRam() {
        // 2 GB vrij → 512 MB budget; 80 Mbit/s past daar ~48 s in
        val m = BufferPolicy.mpv(large = true, bitrate = 80_000_000, availRamBytes = 2048 * mib)
        assertEquals(512 * mib, m.bytes)
        assertEquals(128 * mib, m.backBytes)
        // weinig vrij → nooit onder de oude 64 MB
        assertEquals(64 * mib, BufferPolicy.mpv(large = true, bitrate = 80_000_000, availRamBytes = 100 * mib).bytes)
    }

    @Test fun describeShowsFitWhenCapped() {
        val t = BufferPolicy.media3(large = true, bitrate = 80_000_000, maxHeapBytes = 512 * mib)
        val text = t.describe()
        assertTrue(text, text.startsWith("Groot · doel 4:00 · ≈ 0:"))
        assertTrue(text, text.endsWith("max 256 MB"))
    }
}
