package nl.haidonovan.haimedia.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import nl.haidonovan.haimedia.i18n.tr

/**
 * Naam van de verbonden Jellyfin-server (bv. "Jansen TV") voor teksten over de inhoud: "Nieuw op Jansen TV".
 * De app zelf blijft "Hai Media". Onthouden zodat hij bij de volgende start meteen klopt.
 * Standaardnamen (computernaam, container-id, "Jellyfin") tellen niet: dan "je bibliotheek".
 */
object ServerBrand {
    private const val PREFS = "server_brand"

    /** Compose-state: teksten die hem lezen, werken vanzelf bij. */
    var name by mutableStateOf<String?>(null)
        private set

    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        name = prefs?.getString("name", null)
    }

    fun set(serverName: String?) {
        val n = serverName?.trim()?.takeIf { it.isNotEmpty() }
        if (n == name) return
        name = n
        prefs?.edit()?.putString("name", n)?.apply()
    }

    /** De naam als hij bruikbaar is, anders null. */
    val display: String? get() = name?.takeUnless { isGeneric(it) }

    val newLabel: String get() = display?.let { tr("Nieuw op $it", "New on $it") } ?: tr("Nieuw in je bibliotheek", "New in your library")

    fun notOnLabel(query: String): String = display?.let { tr("Niet op $it: \"$query\"", "Not on $it: \"$query\"") }
        ?: tr("Niet in je bibliotheek: \"$query\"", "Not in your library: \"$query\"")

    private val GENERIC = setOf("jellyfin", "jellyfin server", "server", "media", "mediaserver", "media server",
        "unraid", "tower", "nas", "localhost", "synology", "diskstation", "truenas", "raspberrypi", "ubuntu", "debian", "docker")

    /** Computer- of containernaam die Jellyfin standaard overneemt ("DESKTOP-4KF2", "3f2a1b9c8d7e", "unraid"). */
    fun isGeneric(name: String): Boolean {
        val n = name.trim()
        val l = n.lowercase()
        return n.isEmpty() || l in GENERIC ||
            Regex("^(desktop|laptop|pc|win|windows|mac|macbook|imac|nas|server|srv)[-_ ]?[a-z0-9-]*\\d[a-z0-9-]*$").matches(l) ||
            Regex("^[0-9a-f]{12,64}$").matches(l) ||          // Docker-container-id
            Regex("^(ds|rs)\\d{3,4}\\+?$").matches(l)          // Synology-modelnaam
    }
}
