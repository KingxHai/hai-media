package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.ui.licenses.Licenses
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** De handmatige licentielijst (assets/licenses) moet kloppen: elk licentie-id bestaat en elk tekstbestand staat er. */
class LicensesTest {
    private val dir = File("src/main/assets/${Licenses.DIR}")
    private val catalog = Licenses.parse(File(dir, "libraries.json").readText())

    @Test fun everyLibraryHasAKnownLicenseWithText() {
        assertTrue(catalog.libraries.size > 10)
        catalog.libraries.forEach { lib ->
            val l = catalog.licenses[lib.license]
            assertTrue("${lib.name}: onbekende licentie ${lib.license}", l != null)
            assertTrue("${lib.name}: ${l!!.file} ontbreekt", File(dir, l.file).length() > 500)
        }
    }

    @Test fun gplAndKeyLibrariesPresent() {
        assertTrue(File(dir, catalog.licenses.getValue("GPL-3.0").file).readText().contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(File(dir, catalog.licenses.getValue("LGPL-3.0").file).readText().contains("LESSER"))
        listOf("Media3", "Jellyfin Kotlin SDK", "libmpv", "FFmpeg decoder", "Coil", "SLF4J", "libass", "Bricolage").forEach { n ->
            assertTrue("$n ontbreekt in libraries.json", catalog.libraries.any { n in it.name })
        }
    }

    @Test fun notesInBothLanguages() {
        catalog.libraries.forEach { assertTrue("${it.name}: note_nl zonder note_en (of andersom)", (it.noteNl == null) == (it.noteEn == null)) }
    }
}
