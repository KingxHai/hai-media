package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

/**
 * Verbinden met een Jellyfin-server: adreskandidaten, foutsoorten en de versiecheck. Puur (zonder Android of
 * netwerk), zodat het in JVM-tests te controleren is. Het echte werk zit in [JellyfinRepository.probeServer].
 */

/** Een server die op het adres antwoordde. [url] = genormaliseerd adres dat de app bewaart. */
data class ProbedServer(val url: String, val name: String?, val version: String?, val id: String?)

/** Een server die op het lokale netwerk antwoordde op de UDP-vraag (poort 7359). */
data class DiscoveredServer(val id: String, val name: String, val address: String)

/** Waarom verbinden niet lukte, van minst naar meest specifiek (de meest specifieke fout wint). */
enum class ServerProblem { UNREACHABLE, SECURE_CONNECTION, NOT_JELLYFIN, TOO_OLD }

class ServerProbeException(
    val problem: ServerProblem,
    val input: String,
    val version: String? = null,
    cause: Throwable? = null,
) : Exception(ServerConnect.problemText(problem, input, version), cause)

object ServerConnect {
    /** Openbare demo van het Jellyfin-project (voor wie nog geen server heeft, en voor de Play-review). */
    const val DEMO_URL = "https://demo.jellyfin.org/stable"
    const val DEMO_USER = "demo"

    /** Oudste ondersteunde serverversie: Jellyfin SDK 1.9 is gebouwd voor 10.10 en nieuwer (incl. 12.x). */
    val MINIMUM_VERSION = intArrayOf(10, 10, 0)

    /**
     * "192.168.1.5:8096" → probeer https, dan http, dan http met :8096. Met schema: alleen dat adres.
     * Spaties en / aan het eind gaan weg. Een adres met poort krijgt geen extra :8096.
     */
    fun candidates(input: String): List<String> {
        val raw = input.trim().trimEnd('/')
        if (raw.isEmpty()) return emptyList()
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) return listOf(raw)
        val hostPort = raw.substringBefore('/')
        val hasPort = hostPort.substringAfterLast(']').contains(':')
        return if (hasPort) listOf("https://$raw", "http://$raw")
        else {
            val path = raw.substring(hostPort.length)
            listOf("https://$raw", "http://$raw", "http://$hostPort:8096$path")
        }
    }

    /** "10.11.3", "12.0.0-rc1" → [10, 11, 3]; onleesbaar → null. */
    fun parseVersion(v: String?): IntArray? {
        val parts = v?.trim()?.split('.', '-', '+')?.take(3)?.map { it.toIntOrNull() } ?: return null
        if (parts.isEmpty() || parts[0] == null) return null
        return IntArray(3) { parts.getOrNull(it) ?: 0 }
    }

    /** Ondersteund? Onbekende versie = laten proberen (de server zelf weet het beter dan wij). */
    fun versionSupported(v: String?, minimum: IntArray = MINIMUM_VERSION): Boolean {
        val p = parseVersion(v) ?: return true
        for (i in 0 until 3) if (p[i] != minimum[i]) return p[i] > minimum[i]
        return true
    }

    /**
     * Soort fout uit de oorzaak-keten. Kreeg je antwoord maar geen Jellyfin-JSON (404, HTML, iets anders) → geen
     * Jellyfin; TLS/certificaat → beveiligde verbinding; de rest (DNS, timeout, geweigerd) → onbereikbaar.
     */
    fun classify(t: Throwable): ServerProblem {
        var c: Throwable? = t
        var depth = 0
        while (c != null && depth++ < 8) {
            if (c is ServerProbeException) return c.problem
            val n = c.javaClass.name
            when {
                n.endsWith("InvalidStatusException") || n.endsWith("InvalidContentException") ||
                    n.startsWith("kotlinx.serialization.") -> return ServerProblem.NOT_JELLYFIN
                n.endsWith("SecureConnectionException") || c is javax.net.ssl.SSLException -> return ServerProblem.SECURE_CONNECTION
            }
            c = c.cause
        }
        return ServerProblem.UNREACHABLE
    }

    /** Is dit antwoord van een Jellyfin-server (en niet van bv. Emby)? Leeg productnaam = goed genoeg. */
    fun isJellyfinProduct(productName: String?): Boolean = productName.isNullOrBlank() || productName.contains("Jellyfin", ignoreCase = true)

    fun problemText(problem: ServerProblem, input: String, version: String? = null): String {
        val where = input.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')
        val min = "${MINIMUM_VERSION[0]}.${MINIMUM_VERSION[1]}"
        return when (problem) {
            ServerProblem.UNREACHABLE -> tr(
                "Kan $where niet bereiken. Klopt het adres, staat de server aan en zit je op hetzelfde netwerk (of is hij van buitenaf bereikbaar)?",
                "Can't reach $where. Is the address right, is the server on, and are you on the same network (or is it reachable from outside)?")
            ServerProblem.SECURE_CONNECTION -> tr(
                "De beveiligde verbinding met $where mislukte (certificaat?). Probeer het adres met http:// als de server geen https heeft.",
                "The secure connection to $where failed (certificate?). Try the address with http:// if the server has no https.")
            ServerProblem.NOT_JELLYFIN -> tr(
                "Op $where draait geen Jellyfin-server. Controleer het adres en de poort (meestal 8096).",
                "There's no Jellyfin server at $where. Check the address and port (usually 8096).")
            ServerProblem.TOO_OLD -> tr(
                "Deze server draait Jellyfin ${version ?: "?"}. Hai Media heeft Jellyfin $min of nieuwer nodig; vraag de beheerder om de server bij te werken.",
                "This server runs Jellyfin ${version ?: "?"}. Hai Media needs Jellyfin $min or newer; ask the admin to update the server.")
        }
    }

    /** Foutmelding bij inloggen (na een geslaagde servercheck). */
    fun loginErrorText(t: Throwable): String {
        if (t is ServerProbeException) return t.message ?: problemText(t.problem, t.input, t.version)
        val status = (t as? org.jellyfin.sdk.api.client.exception.InvalidStatusException)?.status
        return when (status) {
            401 -> tr("Gebruikersnaam of wachtwoord klopt niet.", "Wrong username or password.")
            403 -> tr("Deze gebruiker mag niet inloggen (uitgeschakeld of geen toegang vanaf dit netwerk).", "This user isn't allowed to sign in (disabled, or no access from this network).")
            null -> when (classify(t)) {
                ServerProblem.UNREACHABLE -> tr("De server reageert niet meer. Controleer je verbinding en probeer het opnieuw.", "The server stopped responding. Check your connection and try again.")
                else -> tr("Inloggen mislukt.", "Sign-in failed.")
            }
            else -> tr("Inloggen mislukt (HTTP $status).", "Sign-in failed (HTTP $status).")
        }
    }

    /** Dubbele antwoorden (meerdere netwerkkaarten) samenvoegen op server-id; volgorde van binnenkomst. */
    fun mergeDiscovered(list: List<DiscoveredServer>, found: DiscoveredServer): List<DiscoveredServer> =
        if (list.any { it.id == found.id || it.address.trimEnd('/') == found.address.trimEnd('/') }) list else list + found
}
