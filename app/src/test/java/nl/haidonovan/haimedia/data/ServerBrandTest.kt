package nl.haidonovan.haimedia.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerBrandTest {
    @Test fun genericNames() {
        listOf("DESKTOP-4KF2A1B", "unraid", "Tower", "Jellyfin", "3f2a1b9c8d7e", "localhost", "DS920+", "nas01", "srv-2", " ").forEach {
            assertTrue(it, ServerBrand.isGeneric(it))
        }
    }

    @Test fun realNames() {
        listOf("Jansen TV", "Stable Demo", "Plexy McPlexface", "Familie Jansen", "Home Cinema", "Nas Movies").forEach {
            assertFalse(it, ServerBrand.isGeneric(it))
        }
    }
}
