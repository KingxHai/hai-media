package nl.haidonovan.haimedia.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickConnectTest {
    @Test fun codeNormaliseren() {
        assertEquals("764227", QuickConnect.normalizeCode("764 227"))
        assertEquals("764227", QuickConnect.normalizeCode("76-42-27"))
        assertEquals("123456", QuickConnect.normalizeCode("1234567"))
        assertEquals("", QuickConnect.normalizeCode("abc"))
    }

    @Test fun volledigeCode() {
        assertTrue(QuickConnect.isComplete("000123"))
        assertFalse(QuickConnect.isComplete("12345"))
        assertFalse(QuickConnect.isComplete("12345a"))
    }

    @Test fun weergave() {
        assertEquals("764 227", QuickConnect.display("764227"))
        assertEquals("1234", QuickConnect.display("1234"))
    }

    @Test fun foutmeldingen() {
        assertTrue(QuickConnect.authorizeError(404).contains("klopt niet"))
        assertTrue(QuickConnect.authorizeError(401).contains("staat uit"))
        assertTrue(QuickConnect.authorizeError(403).contains("staat uit"))
        assertTrue(QuickConnect.authorizeError(null).contains("verbinding"))
        assertTrue(QuickConnect.authorizeError(500).contains("500"))
        assertTrue(QuickConnect.loginError(401).contains("staat uit"))
    }
}
