package nl.haidonovan.haimedia.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerConnectTest {
    @Test fun candidates() {
        assertEquals(listOf("https://jf.example.nl", "http://jf.example.nl", "http://jf.example.nl:8096"), ServerConnect.candidates(" jf.example.nl/ "))
        assertEquals(listOf("https://192.168.1.10:8096", "http://192.168.1.10:8096"), ServerConnect.candidates("192.168.1.10:8096"))
        assertEquals(listOf("http://10.0.0.2:8096"), ServerConnect.candidates("http://10.0.0.2:8096/"))
        assertEquals(listOf("https://example.nl/jellyfin", "http://example.nl/jellyfin", "http://example.nl:8096/jellyfin"), ServerConnect.candidates("example.nl/jellyfin"))
        assertEquals(emptyList<String>(), ServerConnect.candidates("   "))
    }

    @Test fun versions() {
        assertTrue(ServerConnect.versionSupported("10.10.0"))
        assertTrue(ServerConnect.versionSupported("10.11.3"))
        assertTrue(ServerConnect.versionSupported("12.4.0"))
        assertTrue(ServerConnect.versionSupported("12.0.0-rc1"))
        assertFalse(ServerConnect.versionSupported("10.9.11"))
        assertFalse(ServerConnect.versionSupported("10.8.13"))
        assertTrue(ServerConnect.versionSupported(null)) // onbekend: laten proberen
        assertTrue(ServerConnect.versionSupported("onzin"))
        assertNull(ServerConnect.parseVersion("x.y"))
    }

    @Test fun classify() {
        assertEquals(ServerProblem.UNREACHABLE, ServerConnect.classify(java.net.UnknownHostException("x")))
        assertEquals(ServerProblem.UNREACHABLE, ServerConnect.classify(RuntimeException(java.net.SocketTimeoutException())))
        assertEquals(ServerProblem.SECURE_CONNECTION, ServerConnect.classify(RuntimeException(javax.net.ssl.SSLHandshakeException("cert"))))
        assertEquals(ServerProblem.NOT_JELLYFIN, ServerConnect.classify(kotlinx.serialization.SerializationException("html")))
        assertEquals(ServerProblem.TOO_OLD, ServerConnect.classify(ServerProbeException(ServerProblem.TOO_OLD, "x", "10.8.0")))
    }

    @Test fun productAndMerge() {
        assertTrue(ServerConnect.isJellyfinProduct("Jellyfin Server"))
        assertTrue(ServerConnect.isJellyfinProduct(null))
        assertFalse(ServerConnect.isJellyfinProduct("Emby Server"))
        val a = DiscoveredServer("1", "Thuis", "http://192.168.1.10:8096")
        val list = ServerConnect.mergeDiscovered(emptyList(), a)
        assertEquals(1, ServerConnect.mergeDiscovered(list, a.copy(address = "http://10.0.0.5:8096")).size)
        assertEquals(1, ServerConnect.mergeDiscovered(list, DiscoveredServer("2", "x", "http://192.168.1.10:8096/")).size)
        assertEquals(2, ServerConnect.mergeDiscovered(list, DiscoveredServer("2", "Ander", "http://192.168.1.11:8096")).size)
    }

    @Test fun messagesMentionVersion() {
        val m = ServerConnect.problemText(ServerProblem.TOO_OLD, "jf.example.nl", "10.8.13")
        assertTrue(m.contains("10.8.13") && m.contains("10.10"))
    }
}
