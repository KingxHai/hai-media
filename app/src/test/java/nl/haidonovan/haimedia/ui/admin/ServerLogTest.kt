package nl.haidonovan.haimedia.ui.admin

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerLogTest {
    private val raw = """
        [2026-12-22 22:40:00.123 +01:00] [INF] [1] Main: Jellyfin version: 12.4.0
        [2026-12-22 22:41:00.123 +01:00] [ERR] [7] Emby.Server.Tasks.Foo: Error: kapot
        System.Exception: x
           at Foo.Bar()
        [2026-12-22 22:42:00.123 +01:00] [WRN] [7] A.B: let op
        [2026-12-22 22:43:00.123 +01:00] [ERR] [9] Emby.Server.Tasks.Foo: Error: kapot
    """.trimIndent()

    @Test fun `nieuwste eerst, met stacktrace bij de juiste melding`() {
        val l = ServerLog.parse(raw)
        assertEquals(listOf("22:43:00", "22:42:00", "22:41:00", "22:40:00"), l.map { it.time })
        assertEquals("Foo", l[2].source); assertEquals("Error: kapot", l[2].text)
        assertEquals("System.Exception: x\nat Foo.Bar()", l[2].detail)
        assertEquals("Jellyfin version: 12.4.0", l[3].text)
    }

    @Test fun `problemen zonder info, dubbele meldingen een keer`() {
        val p = ServerLog.problems(ServerLog.parse(raw))
        assertEquals(listOf("ERR" to 2, "WRN" to 1), p.map { it.level to it.count })
    }
}
