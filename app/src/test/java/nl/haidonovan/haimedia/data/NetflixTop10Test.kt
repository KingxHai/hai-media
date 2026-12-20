package nl.haidonovan.haimedia.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetflixTop10Test {
    private fun r(id: Int, t: SeerrMediaType, title: String) = SeerrResult(id, t, title, null, null, null, null, null, SeerrStatus.UNKNOWN)

    @Test fun parsesCountryJson() {
        val json = """{"country":"NL","name":"Netherlands","week":"2026-11-22",
            "films":[{"rank":2,"title":"Heartland","weeks":2},{"rank":1,"title":"Guarding Stars","weeks":1}],
            "tv":[{"rank":1,"title":"Black Doves","season":"Black Doves: Season 2","weeks":2}]}"""
        val t = NetflixTop10.parse(json)!!
        assertEquals("Netherlands", t.name)
        assertEquals(listOf("Guarding Stars", "Heartland"), t.films.map { it.title })
        assertEquals("Black Doves: Season 2", t.tv[0].season)
        assertNull(NetflixTop10.parse("""{"error":"unknown country"}"""))
        assertNull(NetflixTop10.parse("geen json"))
    }

    @Test fun picksSameTypeAndName() {
        val results = listOf(r(1, SeerrMediaType.MOVIE, "Black Doves"), r(2, SeerrMediaType.TV, "Black Doves"), r(3, SeerrMediaType.TV, "Black Dove Diaries"))
        assertEquals(2, NetflixTop10.pick(results, SeerrMediaType.TV, "Black Doves")?.tmdbId)
        assertEquals(1, NetflixTop10.pick(results, SeerrMediaType.MOVIE, "Black Doves")?.tmdbId)
        // Accenten, leestekens, "the" en & maken niet uit
        assertEquals(9, NetflixTop10.pick(listOf(r(9, SeerrMediaType.MOVIE, "St. Nick & Friends: Animals on the Loose")), SeerrMediaType.MOVIE, "St. Nick & Friends: animals on the loose")?.tmdbId)
        assertEquals(5, NetflixTop10.pick(listOf(r(5, SeerrMediaType.TV, "Pokémon")), SeerrMediaType.TV, "Pokemon")?.tmdbId)
        assertNull(NetflixTop10.pick(listOf(r(7, SeerrMediaType.TV, "Iets anders")), SeerrMediaType.TV, "Lupin"))
    }
}
