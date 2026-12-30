package nl.haidonovan.haimedia.ui

import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.PersonKind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class CastCardsTest {
    private val sam = UUID.randomUUID()
    private val alex = UUID.randomUUID()
    private fun p(id: UUID, role: String?, kind: PersonKind) = BaseItemPerson(name = "x", id = id, role = role, type = kind)

    @Test fun `director and writer in one person is one card`() {
        val cards = castCards(listOf(p(sam, "", PersonKind.DIRECTOR), p(alex, "Kok", PersonKind.ACTOR), p(sam, null, PersonKind.WRITER)))
        assertEquals(2, cards.size)
        assertEquals(listOf(PersonKind.DIRECTOR, PersonKind.WRITER), cards[0].kinds)
        assertEquals(null, cards[0].role)
    }

    @Test fun `keys are always unique`() {
        val cards = castCards(listOf(p(sam, "A", PersonKind.ACTOR), p(sam, "A", PersonKind.GUEST_STAR), p(sam, "B", PersonKind.ACTOR), p(sam, " ", PersonKind.DIRECTOR), p(sam, "", PersonKind.WRITER)))
        assertEquals(3, cards.size)
        assertEquals(cards.size, cards.map { it.key }.toSet().size)
    }
}
