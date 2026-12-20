package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.data.Seerr
import nl.haidonovan.haimedia.data.SeerrMediaType
import nl.haidonovan.haimedia.data.SeerrRequest
import nl.haidonovan.haimedia.data.SeerrStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RequestWatchTest {
    private fun r(id: Int, s: SeerrStatus) = SeerrRequest(id, SeerrMediaType.MOVIE, 100 + id, 2, s, emptyList(), null)

    @Test fun onlyAvailableOrPartial() {
        val got = RequestWatch.toNotify(emptySet(), listOf(r(1, SeerrStatus.PROCESSING), r(2, SeerrStatus.AVAILABLE), r(3, SeerrStatus.PARTIAL), r(4, SeerrStatus.PENDING)))
        assertEquals(listOf(2, 3), got.map { it.id })
    }

    @Test fun notTwice() = assertEquals(emptyList<Int>(), RequestWatch.toNotify(setOf("2:5"), listOf(r(2, SeerrStatus.AVAILABLE))).map { it.id })

    @Test fun partialThenFull() = assertEquals(listOf(3), RequestWatch.toNotify(setOf("3:4"), listOf(r(3, SeerrStatus.AVAILABLE))).map { it.id })

    @Test fun fullThenPartialIsQuiet() = assertEquals(emptyList<Int>(), RequestWatch.toNotify(setOf("5:5"), listOf(r(5, SeerrStatus.PARTIAL))).map { it.id })

    @Test fun parsesJellyfinId() {
        val json = """{"results":[{"id":9,"type":"movie","status":2,"media":{"id":3,"tmdbId":550,"status":5,"jellyfinMediaId":"0763b3ac79b5f636d03a5eee807aa37f"}},
            {"id":10,"type":"movie","status":2,"media":{"id":4,"tmdbId":551,"status":3,"jellyfinMediaId":null}}]}"""
        val list = Seerr.parseRequests(json)
        assertEquals("0763b3ac79b5f636d03a5eee807aa37f", list[0].jellyfinId)
        assertNull(list[1].jellyfinId)
    }
}
