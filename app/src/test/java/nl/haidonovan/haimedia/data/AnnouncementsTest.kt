package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.ui.announce.AnnounceWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AnnouncementsTest {
    private val json = """{"users":4,"items":[
        {"id":"a","title":"Onderhoud","text":"Zaterdag een uur weg","sticky":true,"createdAt":"2026-12-30T10:00:00+00:00","until":"2027-01-02T22:59:00+00:00","closed":2},
        {"id":"b","title":"","text":"Hoi","sticky":false,"createdAt":"2026-12-30T10:00:00.1234567+00:00","until":null},{"title":"zonder id"}]}"""

    @Test fun lezen() {
        val o = Announcements.parse(json)
        assertEquals(4, o.users); assertEquals(listOf("a", "b"), o.items.map { it.id })
        assertTrue(o.items[0].sticky); assertEquals(2, o.items[0].closed); assertEquals(22, o.items[0].until!!.hour)
        assertNull(o.items[1].until); assertEquals(2026, o.items[1].createdAt!!.year)
        assertTrue(Announcements.parse("{}").items.isEmpty())
    }

    @Test fun `eerste keer en al gezien geven geen melding`() {
        val l = Announcements.parse(json).items
        assertTrue(AnnounceWatch.toNotify(false, emptySet(), l).isEmpty())
        assertEquals(listOf("b"), AnnounceWatch.toNotify(true, setOf("a"), l).map { it.id })
    }

    @Test fun `tot en met de hele dag`() =
        assertEquals("2027-01-02T22:59Z", Announcements.endOf(LocalDate.of(2027, 1, 2), ZoneId.of("Europe/Amsterdam")).toInstant().atOffset(java.time.ZoneOffset.UTC).toString())
}
