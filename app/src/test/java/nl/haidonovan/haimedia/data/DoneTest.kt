package nl.haidonovan.haimedia.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/** Pure "klaar mee"-logica (antwoorden van de serverplugin). */
class DoneTest {

    private val a = "0123456789abcdef0123456789abcdef"
    private val b = "fedcba9876543210fedcba9876543210"

    @Test fun uuidRoundTrip() {
        val id = Done.toUuid(a)!!
        assertEquals(UUID.fromString("01234567-89ab-cdef-0123-456789abcdef"), id)
        assertEquals(a, Done.hex(id))
        assertEquals(id, Done.toUuid("01234567-89AB-CDEF-0123-456789ABCDEF"))
    }

    @Test fun uuidRejectsJunk() {
        assertNull(Done.toUuid(null))
        assertNull(Done.toUuid(""))
        assertNull(Done.toUuid("1234"))
        assertNull(Done.toUuid("zz23456789abcdef0123456789abcdef"))
    }

    @Test fun parseMine() {
        val s = Done.parseMine("""{"items":["$a","$b","nope"]}""")
        assertEquals(setOf(Done.toUuid(a), Done.toUuid(b)), s)
        assertTrue(Done.parseMine("""{"items":[]}""").isEmpty())
        assertTrue(Done.parseMine("{}").isEmpty())
    }

    @Test fun parseList() {
        val json = """{"users":3,"items":[
            {"itemId":"$a","name":"Ocean Story","year":2019,"type":"Series","marks":[
                {"userId":"u1","userName":"Sam","markedAt":"2026-12-17T10:00:00+00:00"},
                {"userId":"u2","userName":"Alex","markedAt":"2026-12-20T10:00:00+00:00"}]},
            {"itemId":"$b","name":"Quiet Film","type":"Movie","marks":[{"userId":"u1","userName":"Sam","markedAt":"bad"}]},
            {"itemId":"broken","name":"x","type":"Movie","marks":[]}
        ]}"""
        val o = Done.parseList(json)
        assertEquals(3, o.users)
        assertEquals(2, o.items.size)
        val first = o.items[0]
        assertEquals(Done.toUuid(a), first.itemId)
        assertEquals("Ocean Story", first.name)
        assertEquals(2019, first.year)
        assertTrue(first.isSeries)
        assertEquals(listOf("Sam", "Alex"), first.names)
        val expected = java.time.OffsetDateTime.parse("2026-12-20T10:00:00+00:00")
            .atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime()
        assertEquals(expected, first.newest)
        val second = o.items[1]
        assertFalse(second.isSeries)
        assertNull(second.year)
        assertNull(second.newest)   // an unreadable date is ignored
        assertEquals(1, second.marks.size)
    }

    @Test fun parseListEmpty() {
        val o = Done.parseList("""{"users":2,"items":[]}""")
        assertEquals(2, o.users)
        assertTrue(o.items.isEmpty())
    }
}
