package nl.haidonovan.haimedia.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class RequestStatusTest {
    private val today = LocalDate.parse("2026-12-28")
    private fun r(type: String, status: Int, media: Int, seasons: List<Int> = emptyList(), created: String = "2026-12-28", dl: String = "[]") = Seerr.parseRequests(
        """{"results":[{"id":1,"type":"$type","status":$status,"createdAt":"${created}T10:00:00.000Z","updatedAt":"${created}T10:00:00.000Z","seasons":[${seasons.joinToString(",") { """{"seasonNumber":$it}""" }}],
        "media":{"id":3,"tmdbId":9,"status":$media,"downloadStatus":$dl}}]}""")[0]
    private fun tv(vararg s: Pair<Int, Int>) = Seerr.parseDetails("""{"id":9,"name":"X","seasons":[${s.joinToString(",") { """{"seasonNumber":${it.first},"episodeCount":10}""" }}],
        "mediaInfo":{"status":4,"seasons":[${s.joinToString(",") { """{"seasonNumber":${it.first},"status":${it.second}}""" }}]}}""", SeerrMediaType.TV)
    private fun film(date: String?, releases: String = "") = Seerr.parseDetails("""{"id":9,"title":"X","releaseDate":"${date.orEmpty()}","releases":{"results":[{"iso_3166_1":"US","release_dates":[$releases]}]}}""", SeerrMediaType.MOVIE)
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun `alleen het gevraagde seizoen telt`() {
        val bb = tv(1 to 1, 2 to 5, 3 to 1)
        assertEquals(RequestState.READY, RequestStatus.of(r("tv", 5, 4, listOf(2)), bb, today).state)
        assertEquals(SeerrStatus.AVAILABLE, RequestStatus.asked(r("tv", 5, 4, listOf(2)), bb))
        // seizoen 1 stond er al, 2 is net gevraagd: niet "deels beschikbaar"
        assertEquals(SeerrStatus.PROCESSING, RequestStatus.asked(r("tv", 2, 4, listOf(2)), tv(1 to 5, 2 to 3)))
    }

    @Test fun `klaar gaat voor mislukt, weggehaald blijft zichtbaar`() {
        assertEquals(RequestState.READY, RequestStatus.of(r("tv", 4, 4, listOf(1)), tv(1 to 5), today).state)
        assertEquals(RequestState.REMOVED, RequestStatus.of(r("tv", 5, 4, listOf(1)), tv(1 to 7), today).state)
        val p = RequestStatus.of(r("tv", 5, 4, listOf(1, 2)), tv(1 to 5, 2 to 7), today)
        assertEquals(RequestState.READY, p.state); assertEquals("Weer weggehaald: seizoen 2", p.hint)
    }

    @Test fun `seizoen dat TMDB niet kent houdt hem niet tegen`() =
        assertEquals(RequestState.READY, RequestStatus.of(r("tv", 2, 4, listOf(1, 2)), tv(1 to 5), today).state)

    @Test fun `lopend seizoen is bij`() {
        val dates = mapOf(1 to listOf(d("2026-12-20"), d("2026-12-27"), d("2027-01-03"), null))
        val q = r("tv", 2, 4, listOf(1), "2026-12-01"); val s = tv(1 to 4)
        val p = RequestStatus.of(q, s, today, dates, mapOf(1 to 2))
        assertEquals(RequestState.UP_TO_DATE, p.state); assertEquals("Bij: 2 van 4 afleveringen", p.label); assertEquals("Volgende aflevering op 3 januari 2027", p.hint)
        val m = RequestStatus.of(q, s, today, dates, mapOf(1 to 1))
        assertEquals(RequestState.PARTLY, m.state); assertEquals("1 van 4 afleveringen staan erop, de rest wordt gezocht", m.hint)
    }

    @Test fun `nog niet uit, met en zonder datum`() {
        val q = r("tv", 2, 3, listOf(2), "2026-10-01"); val s = tv(1 to 5, 2 to 3)
        assertEquals("Komt uit op 21 februari 2027", RequestStatus.of(q, s, today, mapOf(2 to listOf(d("2027-02-21"))), emptyMap()).hint)
        val p = RequestStatus.of(q, s, today, mapOf(2 to listOf(null)), emptyMap())
        assertEquals(RequestState.COMING, p.state); assertEquals("Datum nog niet bekend", p.hint)
        assertEquals(RequestState.UP_TO_DATE, RequestStatus.of(r("tv", 2, 4, listOf(1, 2), "2026-10-01"), s, today, mapOf(2 to listOf(null)), mapOf(1 to 10)).state)
    }

    @Test fun `film zoeken, niet gevonden, bioscoop`() {
        assertEquals(RequestState.SEARCHING, RequestStatus.of(r("movie", 2, 3), film("2020-01-01"), today).state)
        assertEquals(RequestState.NOT_FOUND, RequestStatus.of(r("movie", 2, 3, created = "2026-12-20"), film("2020-01-01"), today).state)
        assertEquals(RequestState.COMING, RequestStatus.of(r("movie", 2, 3), film("2027-03-01"), today).state)
        assertEquals(RequestState.CINEMA, RequestStatus.of(r("movie", 2, 3, created = "2026-12-01"), film("2026-12-01", """{"type":3,"release_date":"2026-12-01T00:00:00.000Z"}"""), today).state)
        assertEquals("Verwacht morgen", RequestStatus.of(r("movie", 2, 3), film("2026-12-01", """{"type":4,"release_date":"2026-12-29T00:00:00.000Z"}"""), today).hint)
        // gisteren digitaal uitgekomen: de zoektijd begint dan pas
        assertEquals(RequestState.SEARCHING, RequestStatus.of(r("movie", 2, 3, created = "2026-10-01"), film("2026-09-01", """{"type":4,"release_date":"2026-12-27T00:00:00.000Z"}"""), today).state)
        assertEquals(RequestState.READY, RequestStatus.of(r("movie", 5, 5), null, today).state)
    }

    @Test fun `downloaden`() {
        val p = RequestStatus.of(r("movie", 2, 3, dl = """[{"size":1000,"sizeLeft":550,"timeLeft":"00:20:10"}]"""), film("2020-01-01"), today)
        assertEquals("Downloadt · 45%", p.label); assertEquals("nog 20 min", p.hint)
        // download van een ander seizoen dan gevraagd telt niet
        val q = r("tv", 2, 3, listOf(1), dl = """[{"size":10,"sizeLeft":5,"episode":{"seasonNumber":2,"episodeNumber":1}}]""")
        assertEquals(RequestState.SEARCHING, RequestStatus.of(q, tv(1 to 3, 2 to 3), today).state)
        assertEquals("nog 1 dag", RequestStatus.timeLeft("1.02:00:00")); assertNull(RequestStatus.timeLeft("?"))
    }

    @Test fun `wachten en afgewezen`() {
        assertEquals(RequestState.PENDING, RequestStatus.of(r("movie", 1, 2), null, today).state)
        assertEquals(RequestState.DECLINED, RequestStatus.of(r("movie", 3, 1), null, today).state)
    }
}
