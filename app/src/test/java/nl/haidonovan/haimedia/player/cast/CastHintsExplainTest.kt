package nl.haidonovan.haimedia.player.cast

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastHintsExplainTest {
    @Test fun noCodeNoText() = assertNull(CastHints.explain(null, true))
    @Test fun decoderErrorWhileConverting() = assertTrue(CastHints.explain(102, true)!!.contains("omzetten"))
    @Test fun decoderErrorDirect() = assertTrue(CastHints.explain(104, false)!!.contains("speelt dit bestand niet af"))
    @Test fun networkError() = assertTrue(CastHints.explain(311, true)!!.contains("Cloudflare"))
    @Test fun otherCode() = assertTrue(CastHints.explain(999, false)!!.contains("999"))
}
