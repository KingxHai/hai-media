package nl.haidonovan.haimedia.ui.admin

import org.jellyfin.sdk.model.api.PackageInfo
import org.jellyfin.sdk.model.api.PluginInfo
import org.jellyfin.sdk.model.api.PluginStatus
import org.jellyfin.sdk.model.api.VersionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class PluginUpdatesTest {
    private val id = UUID.randomUUID()
    private fun plugin(v: String, st: PluginStatus) = PluginInfo(name = "Test", version = v, description = "", id = id, canUninstall = true, hasImage = false, status = st)
    private fun version(v: String, log: String? = "nieuw in $v") = VersionInfo(version = v, versionNumber = v, changelog = log, repositoryName = "r", repositoryUrl = "u")
    private fun pkg(vararg v: String) = PackageInfo(name = "Test", description = "", overview = "", owner = "", category = "", guid = id, versions = v.map { version(it) })

    @Test fun `nieuwste versie en alle notities ertussen, ook als de lijst door elkaar staat`() {
        val r = PluginUpdates.rows(listOf(plugin("0.1.9.0", PluginStatus.ACTIVE)), listOf(pkg("0.1.10.0", "0.1.9.0", "0.1.11.0"))).single()
        assertEquals("0.1.11.0", r.update!!.target.version)
        assertEquals(listOf("0.1.11.0", "0.1.10.0"), r.update!!.notes.map { it.first })
    }

    @Test fun `na installeren een regel, wacht op herstart, geen update meer`() {
        val r = PluginUpdates.rows(listOf(plugin("0.1.40.0", PluginStatus.SUPERSEDED), plugin("0.1.41.0", PluginStatus.RESTART)), listOf(pkg("0.1.41.0", "0.1.40.0"))).single()
        assertEquals("0.1.40.0", r.version); assertEquals("0.1.41.0", r.pending)
        assertEquals(PluginStatus.RESTART, r.status); assertNull(r.update)
    }

    @Test fun `bijgewerkt of zonder repository geeft geen update`() {
        assertNull(PluginUpdates.rows(listOf(plugin("1.0.0.0", PluginStatus.ACTIVE)), listOf(pkg("1.0.0.0"))).single().update)
        assertNull(PluginUpdates.rows(listOf(plugin("1.0.0.0", PluginStatus.ACTIVE)), emptyList()).single().update)
    }
}
