package nl.haidonovan.haimedia.player.osd

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GeometryTest {
    // Zoals de demo-server: 320×180, tegels 10×10, elke 10 s.
    private val spec = TrickplaySpec(320, 180, 10, 10, 232, 10_000)

    @Test fun firstCell() {
        assertEquals(TrickplayCell(0, 0, 0, 320, 180), Geometry.trickplayCell(spec, 0))
    }

    @Test fun cellInsideTile() {
        // 125 s → index 12 → rij 1, kolom 2
        assertEquals(TrickplayCell(0, 640, 180, 320, 180), Geometry.trickplayCell(spec, 125_000))
    }

    @Test fun secondTileAndClamp() {
        assertEquals(1, Geometry.trickplayCell(spec, 1_000_000)!!.tileIndex)
        assertEquals(2, Geometry.trickplayCell(spec, 99_999_000)!!.tileIndex) // index 231
    }

    @Test fun pickWidth() {
        assertEquals(320, Geometry.pickTrickplayWidth(listOf(320, 480)))
        assertEquals(null, Geometry.pickTrickplayWidth(emptyList()))
    }

    @Test fun pipAspectIsClamped() {
        assertEquals(1920 to 1080, Geometry.pipAspect(1920, 1080))
        assertEquals(239 to 100, Geometry.pipAspect(2880, 1080))
        assertEquals(100 to 239, Geometry.pipAspect(400, 1200))
        assertEquals(16 to 9, Geometry.pipAspect(0, 0))
    }

    @Test fun visibleRectLetterbox() {
        // 2.39:1 film op 16:9-scherm (1920×1080): balken boven en onder.
        val r = Geometry.visibleVideoRect(1920, 1080, 2.39f, zoom = false)
        assertArrayEquals(intArrayOf(0, 138, 1920, 941), r)
        // Vullen: hele scherm.
        assertArrayEquals(intArrayOf(0, 0, 1920, 1080), Geometry.visibleVideoRect(1920, 1080, 2.39f, zoom = true))
    }
}
