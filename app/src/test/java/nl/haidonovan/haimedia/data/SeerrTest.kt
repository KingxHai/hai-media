package nl.haidonovan.haimedia.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure Jellyseerr-logica. Er wordt hier nooit iets naar een server gestuurd. */
class SeerrTest {

    // --- Aanvraag-payload (POST /api/v1/request) ------------------------------------------

    @Test fun moviePayload() {
        val o = JSONObject(Seerr.requestPayload(SeerrMediaType.MOVIE, 438631))
        assertEquals("movie", o.getString("mediaType"))
        assertEquals(438631, o.getInt("mediaId"))
        assertFalse("film heeft geen seizoenen", o.has("seasons"))
        assertEquals(2, o.length())
    }

    @Test fun tvPayloadAll() {
        val o = JSONObject(Seerr.requestPayload(SeerrMediaType.TV, 2316, SeasonChoice.All))
        assertEquals("tv", o.getString("mediaType"))
        assertEquals(2316, o.getInt("mediaId"))
        assertEquals("all", o.getString("seasons"))
    }

    @Test fun tvPayloadSomeSortedDistinct() {
        val o = JSONObject(Seerr.requestPayload(SeerrMediaType.TV, 2316, SeasonChoice.Some(listOf(3, 1, 3))))
        val a = o.getJSONArray("seasons")
        assertEquals(listOf(1, 3), (0 until a.length()).map { a.getInt(it) })
    }

    // --- Seizoenkeuze ----------------------------------------------------------------------

    private val seasons = listOf(
        SeerrSeason(1, null, 6, SeerrStatus.AVAILABLE),
        SeerrSeason(2, null, 10, SeerrStatus.PENDING),
        SeerrSeason(3, null, 10, SeerrStatus.UNKNOWN),
        SeerrSeason(4, null, 10, SeerrStatus.DELETED),
    )

    @Test fun seasonChoiceAll() = assertEquals(SeasonChoice.All, Seerr.seasonChoice(true, emptySet(), seasons))
    @Test fun seasonChoiceDropsClosed() = assertEquals(SeasonChoice.Some(listOf(3, 4)), Seerr.seasonChoice(false, setOf(4, 1, 2, 3), seasons))
    @Test fun seasonChoiceNothingPicked() = assertNull(Seerr.seasonChoice(false, setOf(1), seasons))
    @Test fun seasonChoiceNothingOpen() =
        assertNull(Seerr.seasonChoice(true, emptySet(), seasons.map { it.copy(status = SeerrStatus.AVAILABLE) }))

    // --- URL-codering (Seerr weigert + en gereserveerde tekens) ----------------------------

    @Test fun encodeQuery() {
        assertEquals("dune%20%28part%29", Seerr.encodeQuery("dune (part)"))
        assertEquals("caf%C3%A9%21%2A%27", Seerr.encodeQuery("café!*'"))
        assertEquals("a-b.c_d~e", Seerr.encodeQuery("a-b.c_d~e"))
        assertEquals("1%2B1%26x%3D%2F", Seerr.encodeQuery("1+1&x=/"))
    }

    @Test fun normalizeAndHost() {
        assertEquals("https://requests.example.nl", Seerr.normalizeUrl(" requests.example.nl/ "))
        assertEquals("http://192.168.1.20:5055", Seerr.normalizeUrl("http://192.168.1.20:5055"))
        assertNull(Seerr.normalizeUrl(""))
        assertNull(Seerr.normalizeUrl("  / "))
        assertEquals("stream.example.nl", Seerr.host("https://Stream.Example.nl:443/web/"))
        assertNull(Seerr.host(""))
    }

    @Test fun guessUrlsNextToJellyfin() {
        val g = Seerr.guessUrls("https://stream.example.nl")
        assertEquals("https://requests.example.nl", g.first())
        assertTrue("https://jellyseerr.example.nl" in g)
        assertTrue("https://stream.example.nl:5055" in g)
        assertTrue(g.none { it.contains("haidonovan") })
        // IP-adres: alleen poort 5055
        assertEquals(listOf("http://192.168.1.10:5055"), Seerr.guessUrls("http://192.168.1.10:8096"))
        // Kaal domein: subdomein erbij
        assertTrue("https://requests.example.nl" in Seerr.guessUrls("https://example.nl"))
        assertEquals(emptyList<String>(), Seerr.guessUrls(""))
    }

    @Test fun belongsToNeedsSeerrAndSameJellyfin() {
        val ok = JSONObject("""{"initialized":true,"applicationTitle":"Jellyseerr","mediaServerType":2,"jellyfinExternalHost":"https://stream.example.nl"}""")
        assertTrue(Seerr.isSeerr(ok))
        assertTrue(Seerr.belongsTo(ok, "https://stream.example.nl/"))
        assertFalse(Seerr.belongsTo(ok, "https://other.example.nl"))
        assertFalse(Seerr.isSeerr(JSONObject("""{"ServerName":"x"}""")))
        val plex = JSONObject("""{"initialized":true,"applicationTitle":"Overseerr","mediaServerType":1,"jellyfinExternalHost":"https://stream.example.nl"}""")
        assertFalse(Seerr.belongsTo(plex, "https://stream.example.nl"))
    }

    @Test fun silentLinkOnlyForSameJellyfin() {
        val s = JSONObject("""{"mediaServerType":2,"mediaServerLogin":true,"jellyfinExternalHost":"https://stream.example.nl"}""")
        assertTrue(Seerr.mayLinkSilently(s, "https://stream.example.nl"))
        assertFalse(Seerr.mayLinkSilently(s, "https://demo.jellyfin.org/stable"))
        assertFalse(Seerr.mayLinkSilently(JSONObject(s.toString()).put("mediaServerType", 1), "https://stream.example.nl"))
        assertFalse(Seerr.mayLinkSilently(JSONObject(s.toString()).put("mediaServerLogin", false), "https://stream.example.nl"))
    }

    // --- Parsen ----------------------------------------------------------------------------

    private val searchJson = """
        {"page":1,"totalPages":1,"totalResults":4,"results":[
          {"id":693134,"mediaType":"movie","title":"Dune: Part Two","releaseDate":"2024-02-27","posterPath":"/p.jpg","backdropPath":"/b.jpg","voteAverage":8.1,"overview":"Paul…"},
          {"id":2316,"mediaType":"tv","name":"The Office US","firstAirDate":"2005-03-24","posterPath":null,"voteAverage":8.5,"mediaInfo":{"status":5}},
          {"id":66888,"mediaType":"tv","name":"En Otra Piel","firstAirDate":"","voteAverage":0,"mediaInfo":{"status":3}},
          {"id":3328503,"mediaType":"person","name":"Iemand"}
        ]}
    """.trimIndent()

    @Test fun parseSearchSkipsPersons() {
        val r = Seerr.parseSearch(searchJson)
        assertEquals(3, r.size)
        val dune = r[0]
        assertEquals(SeerrMediaType.MOVIE, dune.type)
        assertEquals("2024", dune.year)
        assertEquals(SeerrStatus.UNKNOWN, dune.status)
        assertEquals("https://image.tmdb.org/t/p/w342/p.jpg", Seerr.poster(dune.posterPath))
        assertNull(r[1].posterPath)
        assertNull(r[2].year)
        assertNull(r[2].rating)
        assertEquals(SeerrStatus.PROCESSING, r[2].status)
    }

    @Test fun requestListHidesAvailable() {
        val list = Seerr.forRequestList(Seerr.parseSearch(searchJson))
        assertEquals(listOf(693134, 66888), list.map { it.tmdbId })
    }

    @Test fun statusLabels() {
        assertEquals("Aangevraagd", SeerrStatus.of(2).label)
        assertEquals("Wordt verwerkt", SeerrStatus.of(3).label)
        assertEquals("Deels beschikbaar", SeerrStatus.of(4).label)
        assertEquals("Beschikbaar", SeerrStatus.of(5).label)
        assertNull(SeerrStatus.of(null).label)
        assertTrue(SeerrStatus.PARTIAL.requestable)
        assertFalse(SeerrStatus.PENDING.requestable)
    }

    @Test fun parseSeasonsMergesRequests() {
        val tv = JSONObject("""
            {"id":1,"name":"X","seasons":[
              {"seasonNumber":0,"episodeCount":3},{"seasonNumber":2,"episodeCount":8},{"seasonNumber":1,"episodeCount":6},
              {"seasonNumber":3,"episodeCount":8},{"seasonNumber":4,"episodeCount":8}],
             "mediaInfo":{"status":4,
               "seasons":[{"seasonNumber":1,"status":5}],
               "requests":[
                 {"status":2,"seasons":[{"seasonNumber":2,"status":2}]},
                 {"status":3,"seasons":[{"seasonNumber":3,"status":3}]}
               ]}}
        """.trimIndent())
        val s = Seerr.parseSeasons(tv)
        assertEquals(listOf(1, 2, 3, 4), s.map { it.number })
        assertEquals(listOf(SeerrStatus.AVAILABLE, SeerrStatus.PENDING, SeerrStatus.UNKNOWN, SeerrStatus.UNKNOWN), s.map { it.status })
        assertEquals(listOf(false, false, true, true), s.map { it.requestable })
    }

    @Test fun parseUserAndPermissions() {
        val u = Seerr.parseUser("""{"id":19,"displayName":"Alex","permissions":71303328,"requestCount":0}""")
        assertEquals(19, u.id)
        assertEquals("Alex", u.displayName)
        assertTrue("REQUEST-bit", Seerr.canRequest(u.permissions, SeerrMediaType.MOVIE))
        assertTrue(Seerr.canRequest(262_144L, SeerrMediaType.MOVIE))
        assertFalse(Seerr.canRequest(262_144L, SeerrMediaType.TV))
        assertFalse(Seerr.canRequest(0L, SeerrMediaType.TV))
        assertTrue("admin", Seerr.canRequest(2L, SeerrMediaType.TV))
    }

    @Test fun parseRequests() {
        val json = """{"pageInfo":{},"results":[
            {"id":302,"status":2,"type":"tv","createdAt":"2026-11-24T19:15:29.000Z","media":{"tmdbId":2316,"mediaType":"tv","status":3},"seasons":[{"seasonNumber":2},{"seasonNumber":1}]},
            {"id":303,"status":3,"type":"movie","media":{"tmdbId":1,"mediaType":"movie","status":1},"seasons":[]}
        ]}"""
        val r = Seerr.parseRequests(json)
        assertEquals(2, r.size)
        assertEquals(listOf(1, 2), r[0].seasons)
        assertEquals("Wordt verwerkt", Seerr.requestStatusLabel(r[0]))
        assertEquals("Afgewezen", Seerr.requestStatusLabel(r[1]))
    }

    // --- Na een aanvraag / fouten ----------------------------------------------------------

    @Test fun statusAfterRequest() {
        assertEquals(SeerrStatus.PROCESSING, Seerr.statusAfterRequest("""{"status":2,"media":{"status":1}}"""))
        assertEquals(SeerrStatus.PENDING, Seerr.statusAfterRequest("""{"status":1,"media":{"status":2}}"""))
        assertEquals(SeerrStatus.PROCESSING, Seerr.statusAfterRequest("""{"status":2,"media":{"status":3}}"""))
        assertEquals(SeerrStatus.PENDING, Seerr.statusAfterRequest("niet-json"))
    }

    @Test fun errorTexts() {
        assertEquals("Je aanvraaglimiet is bereikt. Probeer het later opnieuw.", Seerr.requestErrorText(403, "Movie Quota exceeded."))
        assertEquals("Deze titel is al aangevraagd.", Seerr.requestErrorText(409, "Request for this media already exists."))
        assertEquals("Je account mag dit niet aanvragen in Jellyseerr.", Seerr.requestErrorText(403, "You do not have permission to make movie requests."))
        assertEquals("Er zijn geen seizoenen meer om aan te vragen.", Seerr.requestErrorText(202, "No seasons available to request"))
        assertTrue(Seerr.requestErrorText(500, null).contains("500"))
        assertEquals("Movie Quota exceeded.", Seerr.errorMessage("""{"message":"Movie Quota exceeded."}"""))
        assertNull(Seerr.errorMessage("<html>"))
    }

    @Test fun discoverParsesJellyfinIdAndDropsPeople() {
        val json = """{"page":1,"results":[
            {"id":1,"mediaType":"movie","title":"A","releaseDate":"2026-01-02","mediaInfo":{"status":5,"jellyfinMediaId":"0763b3ac79b5f636d03a5eee807aa37f"}},
            {"id":2,"mediaType":"tv","name":"B","mediaInfo":{"status":3,"jellyfinMediaId":null}},
            {"id":3,"mediaType":"person","name":"C"},
            {"id":1,"mediaType":"movie","title":"A dubbel"},
            {"id":4,"mediaType":"movie","title":"D","mediaInfo":{"status":5,"jellyfinMediaId":"rommel"}}
        ]}"""
        val r = Seerr.parseDiscover(json)
        assertEquals(listOf("movie-1", "tv-2", "movie-4"), r.map { it.key })
        assertEquals(java.util.UUID.fromString("0763b3ac-79b5-f636-d03a-5eee807aa37f"), r[0].jellyfinUuid)
        assertEquals(SeerrStatus.PROCESSING, r[1].status)
        assertEquals(null, r[1].jellyfinUuid)
        assertEquals(null, r[2].jellyfinUuid) // ongeldige id → alleen de badge
        assertEquals(java.util.UUID.fromString("0763b3ac-79b5-f636-d03a-5eee807aa37f"), Seerr.parseJellyfinId("0763b3ac-79b5-f636-d03a-5eee807aa37f"))
    }
}
