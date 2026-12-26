package nl.haidonovan.haimedia.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FreedTotalTest {
    @Test fun `telt op, onbekende grootte telt als titel maar niet als ruimte`() {
        val t = FreedTotal() + Freed("A \"1\"", 5_000_000_000, 1) + Freed("B", -1, 2)
        assertEquals(5_000_000_000, t.bytes); assertEquals(2, t.count); assertEquals(listOf("B", "A \"1\""), t.items.map { it.name })
        assertEquals(t, FreedTotal.parse(t.toJson()))
    }

    @Test fun `totaal blijft kloppen als oude regels wegvallen`() {
        var t = FreedTotal(); repeat(FreedTotal.KEEP + 20) { t += Freed("$it", 10, it.toLong()) }
        assertEquals(1200L, t.bytes); assertEquals(120, t.count); assertEquals(FreedTotal.KEEP, t.items.size)
    }

    @Test fun `leeg of kapot is nul`() {
        assertEquals(FreedTotal(), FreedTotal.parse(null)); assertEquals(FreedTotal(), FreedTotal.parse("{kapot"))
    }
}
