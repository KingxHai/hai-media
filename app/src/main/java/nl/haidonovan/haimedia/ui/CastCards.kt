package nl.haidonovan.haimedia.ui

import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.PersonKind

/** Eén kaart in de rij Rolverdeling. [key] is uniek binnen de rij: een dubbele sleutel laat een LazyRow crashen. */
data class CastEntry(val person: BaseItemPerson, val role: String?, val kinds: List<PersonKind>) {
    val key: String get() = person.id.toString() + role.orEmpty()
}

/**
 * De server noemt iemand die regisseert én schrijft twee keer, allebei zonder rol. Die regels worden
 * samen één kaart ("Regie, Scenario"). Speelt iemand twee rollen, dan blijven dat twee kaarten.
 */
fun castCards(people: List<BaseItemPerson>): List<CastEntry> =
    people.groupBy { it.id to it.role?.takeIf { r -> r.isNotBlank() } }
        .map { (k, same) -> CastEntry(same.first(), k.second, same.map { it.type }.distinct()) }
