package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

/** Pure regels rond Jellyfin Quick Connect (unit-getest). */
object QuickConnect {
    const val CODE_LENGTH = 6
    /** Zo vaak vragen we de server of de code al is goedgekeurd. */
    const val POLL_MS = 3_000L

    /** Alleen cijfers, hoogstens zes (plakken van "764 227" of "764-227" werkt ook). */
    fun normalizeCode(input: String): String = input.filter { it in '0'..'9' }.take(CODE_LENGTH)

    fun isComplete(code: String): Boolean = code.length == CODE_LENGTH && code.all { it in '0'..'9' }

    /** "764227" → "764 227" (leesbaarder op het scherm); andere lengtes ongewijzigd. */
    fun display(code: String): String =
        if (code.length == CODE_LENGTH) code.substring(0, 3) + " " + code.substring(3) else code

    /** Foutmelding bij het goedkeuren van een ander apparaat, op basis van de HTTP-status. */
    fun authorizeError(status: Int?): String = when (status) {
        404 -> tr("Deze code klopt niet of is verlopen. Controleer de code op het andere apparaat.", "This code is wrong or has expired. Check the code on the other device.")
        401, 403 -> tr("Quick Connect staat uit op deze server (of je mag het niet gebruiken).", "Quick Connect is off on this server (or you're not allowed to use it).")
        null -> tr("Geen verbinding met de server. Probeer het opnieuw.", "Can't reach the server. Try again.")
        else -> tr("Goedkeuren mislukt (fout $status).", "Approval failed (error $status).")
    }

    /** Foutmelding bij inloggen met Quick Connect op dit apparaat. */
    fun loginError(status: Int?): String = when (status) {
        401, 403 -> tr("Quick Connect staat uit op deze server.", "Quick Connect is off on this server.")
        null -> tr("Geen verbinding met de server. Probeer het opnieuw.", "Can't reach the server. Try again.")
        else -> tr("Quick Connect mislukt (fout $status).", "Quick Connect failed (error $status).")
    }
}
