package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.I18n
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure logica van het Aanvragen-tabblad (ontdekken + titelpagina). Er gaat niets naar een server. */
class SeerrExploreTest {
    @After fun reset() { I18n.testOverride = null }

    private fun res(id: Int, status: SeerrStatus = SeerrStatus.UNKNOWN, type: SeerrMediaType = SeerrMediaType.MOVIE) =
        SeerrResult(id, type, "T$id", null, null, null, null, null, status)

    // --- Verbergen / zaadjes ------------------------------------------------------------------

    @Test fun hideAvailableDropsAvailableExcludedAndDuplicates() {
        val list = listOf(res(1), res(2, SeerrStatus.AVAILABLE), res(3, SeerrStatus.PARTIAL), res(1), res(4, SeerrStatus.PENDING))
        assertEquals(listOf(1, 3, 4), SeerrExplore.hideAvailable(list).map { it.tmdbId })
        assertEquals(listOf(1, 4), SeerrExplore.hideAvailable(list, exclude = setOf("movie-3")).map { it.tmdbId })
    }

    @Test fun pickSeedsDistinctFirstTwo() {
        val bb = TmdbRef("Breaking Bad", SeerrMediaType.TV, 1396)
        val seeds = SeerrExplore.pickSeeds(listOf(bb, bb, TmdbRef("Scott Pilgrim", SeerrMediaType.MOVIE, 22538), TmdbRef("X", SeerrMediaType.MOVIE, 1)))
        assertEquals(listOf(1396, 22538), seeds.map { it.tmdbId })
        // zelfde id, ander type = andere titel
        assertEquals(2, SeerrExplore.pickSeeds(listOf(TmdbRef("a", SeerrMediaType.TV, 5), TmdbRef("b", SeerrMediaType.MOVIE, 5))).size)
    }

    // --- Nieuwe seizoenen ------------------------------------------------------------------------

    private fun season(n: Int, st: SeerrStatus, eps: Int = 8, air: String? = null) = SeerrSeason(n, null, eps, st, air)

    @Test fun openSeasonsSkipsFutureEmptyAndRequested() {
        val seasons = listOf(
            season(1, SeerrStatus.AVAILABLE),
            season(2, SeerrStatus.UNKNOWN, air = "2024-03-01"),
            season(3, SeerrStatus.PENDING),
            season(4, SeerrStatus.DELETED, air = ""),       // weg geweest = weer open; datum onbekend telt mee
            season(5, SeerrStatus.UNKNOWN, air = "2027-01-01"), // nog niet uitgezonden
            season(6, SeerrStatus.UNKNOWN, eps = 0),        // aangekondigd, geen afleveringen
        )
        assertEquals(listOf(2, 4), SeerrExplore.openSeasons(seasons, "2026-11-25"))
    }

    @Test fun newSeasonsNeedsSomethingOnServerAndSortsNewestFirst() {
        fun tv(id: Int, last: String?, vararg s: SeerrSeason) = SeerrDetails(res(id, type = SeerrMediaType.TV), seasons = s.toList(), lastAirDate = last)
        val details = listOf(
            tv(1, "2013-09-29", season(1, SeerrStatus.UNKNOWN), season(2, SeerrStatus.AVAILABLE)),
            tv(2, "2025-06-01", season(1, SeerrStatus.AVAILABLE), season(2, SeerrStatus.UNKNOWN), season(3, SeerrStatus.UNKNOWN)),
            tv(3, "2026-01-01", season(1, SeerrStatus.UNKNOWN)),                       // Seerr kent niets: niet "nieuw"
            tv(4, "2026-02-01", season(1, SeerrStatus.AVAILABLE)),                     // alles er al
        )
        val out = SeerrExplore.newSeasons(details, "2026-11-25")
        assertEquals(listOf(2, 1), out.map { it.result.tmdbId })
        assertEquals(listOf(2, 3), out[0].open)
        I18n.testOverride = false
        assertEquals("NEW S1", out[1].label)
        assertEquals("+2 SEASONS", out[0].label)
        I18n.testOverride = true
        assertEquals("+2 SEIZOENEN", out[0].label)
    }

    // --- Collecties ------------------------------------------------------------------------------

    private val collectionJson = """
        {"id":152544,"name":"Green Street Collection","posterPath":"/p.jpg","backdropPath":null,"parts":[
          {"id":3,"mediaType":"movie","title":"Green Street 3","releaseDate":"2013-10-21","mediaInfo":{"status":5}},
          {"id":1,"title":"Green Street","releaseDate":"2005-09-09","mediaInfo":{"status":5}},
          {"id":2,"mediaType":"movie","title":"Green Street 2","releaseDate":"2009-03-23"},
          {"id":4,"mediaType":"movie","title":"Green Street 4","releaseDate":""},
          {"id":5,"mediaType":"movie","title":"Green Street 5","releaseDate":"2030-01-01"}
        ]}
    """.trimIndent()

    @Test fun collectionProgressCountsReleasedOnly() {
        val c = SeerrExplore.parseCollection(collectionJson, "2026-11-25")
        assertEquals("Green Street Collection", c.name)
        assertEquals(listOf(1, 2, 3, 5, 4), c.parts.map { it.tmdbId })   // op datum, onbekend achteraan
        assertEquals(listOf(1, 2, 3), c.released.map { it.tmdbId })
        assertEquals(2, c.have); assertEquals(3, c.total)
        assertTrue(c.incomplete)
        I18n.testOverride = false
        assertEquals("2 of 3", c.progressLabel)
        I18n.testOverride = true
        assertEquals("2 van 3", c.progressLabel)
    }

    @Test fun incompleteCollectionsFiltersAndSorts() {
        fun col(id: Int, have: Int, total: Int) = SeerrCollection(id, "C$id", null, null, emptyList(),
            (1..total).map { res(id * 100 + it, if (it <= have) SeerrStatus.AVAILABLE else SeerrStatus.UNKNOWN) })
        val out = SeerrExplore.incompleteCollections(listOf(col(1, 1, 4), col(2, 3, 3), col(3, 0, 2), col(4, 2, 3), col(4, 2, 3)))
        assertEquals(listOf(4, 1), out.map { it.id })
    }

    @Test fun collectionIdFromMovie() {
        assertEquals(726871, SeerrExplore.collectionId("""{"id":438631,"collection":{"id":726871,"name":"Dune Collection"}}"""))
        assertNull(SeerrExplore.collectionId("""{"id":1,"collection":null}"""))
        assertNull(SeerrExplore.collectionId("niet-json"))
    }

    // --- Aanbieders, trailer, beoordelingen ------------------------------------------------------

    private val providersJson = JSONArray("""
        [{"iso_3166_1":"US","flatrate":[{"id":8,"name":"Netflix","logoPath":"/n.png","displayPriority":1}]},
         {"iso_3166_1":"NL","link":"https://www.themoviedb.org/movie/438631/watch?locale=NL",
          "buy":[{"id":2,"name":"Apple TV Store","logoPath":"/a.png","displayPriority":12},{"id":71,"name":"Pathé Thuis","logoPath":"/p.png","displayPriority":11}],
          "rent":[{"id":2,"name":"Apple TV Store","logoPath":"/a.png","displayPriority":12}],
          "flatrate":[{"id":1825,"name":"HBO Max Amazon Channel","logoPath":"/h2.png","displayPriority":73},{"id":1899,"name":"HBO Max","logoPath":"/h.png","displayPriority":48}]}]
    """)

    @Test fun nlProvidersSortedByPriority() {
        val p = SeerrExplore.providers(providersJson, "NL")
        assertEquals(listOf("HBO Max", "HBO Max Amazon Channel"), p.stream.map { it.name })
        assertEquals(listOf("Apple TV Store", "Pathé Thuis"), p.rentOrBuy.map { it.name })
        assertTrue(p.link!!.contains("locale=NL"))
        assertFalse(p.isEmpty)
    }

    @Test fun noNlEntryIsEmpty() {
        assertTrue(SeerrExplore.providers(JSONArray("""[{"iso_3166_1":"US","flatrate":[]}]"""), "NL").isEmpty)
        assertTrue(SeerrExplore.providers(null).isEmpty)
    }

    @Test fun trailerPrefersYoutubeTrailerThenTeaser() {
        val v = JSONArray("""[
            {"site":"YouTube","key":"teaser1","type":"Teaser"},
            {"site":"Vimeo","key":"vim","type":"Trailer"},
            {"site":"YouTube","key":"bts","type":"Behind the Scenes"},
            {"site":"YouTube","key":"trailer1","type":"Trailer"}]""")
        assertEquals("trailer1", SeerrExplore.trailerKey(v))
        assertEquals("teaser1", SeerrExplore.trailerKey(JSONArray("""[{"site":"YouTube","key":"teaser1","type":"Teaser"}]""")))
        assertNull(SeerrExplore.trailerKey(JSONArray("""[{"site":"YouTube","key":"x","type":"Featurette"}]""")))
        assertNull(SeerrExplore.trailerKey(null))
        assertEquals("https://www.youtube.com/watch?v=trailer1", SeerrExplore.youtubeUrl("trailer1"))
    }

    @Test fun ratingsCombinedAndRtOnly() {
        val c = SeerrExplore.parseRatings("""{"rt":{"criticsRating":"Certified Fresh","criticsScore":83,"audienceScore":90},"imdb":{"criticsScore":8,"criticsScoreCount":1104101}}""")
        assertEquals(83, c.rtCritics); assertEquals(90, c.rtAudience); assertEquals(8.0, c.imdb!!, 0.001); assertFalse(c.rotten)
        val rt = SeerrExplore.parseRatings("""{"title":"X","criticsRating":"Rotten","criticsScore":40,"audienceScore":null}""")
        assertEquals(40, rt.rtCritics); assertNull(rt.rtAudience); assertNull(rt.imdb); assertTrue(rt.rotten)
        assertTrue(SeerrExplore.parseRatings("").isEmpty)
        assertTrue(SeerrExplore.parseRatings("{}").isEmpty)
    }

    // --- Parsen ---------------------------------------------------------------------------------

    @Test fun parsePageAndGenres() {
        val p = SeerrExplore.parsePage("""{"page":2,"totalPages":9,"results":[{"id":1,"mediaType":"movie","title":"A"},{"id":2,"mediaType":"person","name":"P"}]}""")
        assertEquals(2, p.page); assertTrue(p.hasMore); assertEquals(1, p.results.size)
        assertFalse(SeerrExplore.parsePage("""{"page":3,"totalPages":3,"results":[]}""").hasMore)
        val g = SeerrExplore.parseGenres("""[{"id":28,"name":"Action","backdrops":["/a.jpg","/b.jpg"]},{"id":12,"name":"Adventure"},{"id":0,"name":"x"}]""")
        assertEquals(listOf(28, 12), g.map { it.id })
        assertEquals("/a.jpg", g[0].backdrops.first()); assertTrue(g[1].backdrops.isEmpty())
    }

    @Test fun parseDetailsTitlePageFields() {
        val movie = """
            {"id":438631,"title":"Dune","releaseDate":"2021-09-15","runtime":155,"tagline":"Beyond fear, destiny awaits.",
             "genres":[{"id":878,"name":"Science Fiction"}],
             "collection":{"id":726871,"name":"Dune Collection"},
             "credits":{"cast":[{"id":2,"name":"Zendaya","character":"Chani","order":1},{"id":1,"name":"Timothée Chalamet","character":"Paul","order":0,"profilePath":"/c.jpg"}]},
             "relatedVideos":[{"site":"YouTube","key":"n9xhJrPXop4","type":"Trailer"}],
             "watchProviders":[{"iso_3166_1":"NL","flatrate":[{"id":1899,"name":"HBO Max","logoPath":"/h.png"}]}],
             "mediaInfo":{"status":5,"jellyfinMediaId":"0763b3ac79b5f636d03a5eee807aa37f"}}
        """
        val d = Seerr.parseDetails(movie, SeerrMediaType.MOVIE)
        assertEquals("Beyond fear, destiny awaits.", d.tagline)
        assertEquals(listOf("Timothée Chalamet", "Zendaya"), d.cast.map { it.name })
        assertEquals("n9xhJrPXop4", d.trailerKey)
        assertEquals(listOf("HBO Max"), d.providersNl.stream.map { it.name })
        assertEquals(726871, d.collectionId)
        assertEquals("2021-09-15", d.date)
        assertEquals(SeerrStatus.AVAILABLE, d.result.status)

        val tv = Seerr.parseDetails("""
            {"id":1396,"name":"Breaking Bad","firstAirDate":"2008-01-20","lastAirDate":"2013-09-29","networks":[{"id":174,"name":"AMC"}],
             "seasons":[{"seasonNumber":0,"episodeCount":9},{"seasonNumber":1,"episodeCount":7,"airDate":"2008-01-20"},{"seasonNumber":2,"episodeCount":13,"airDate":""}],
             "mediaInfo":{"status":4,"seasons":[{"seasonNumber":2,"status":5}]}}
        """, SeerrMediaType.TV)
        assertEquals("2013-09-29", tv.lastAirDate)
        assertEquals(listOf("AMC"), tv.networks)
        assertEquals(listOf(1, 2), tv.seasons.map { it.number })
        assertEquals("2008-01-20", tv.seasons[0].airDate)
        assertNull(tv.seasons[1].airDate)
        assertEquals(listOf(1), SeerrExplore.openSeasons(tv.seasons, "2026-11-25"))
    }

    // --- Bronnen voor het grid -------------------------------------------------------------------

    @Test fun browseSourcePathsAndRoundTrip() {
        val today = java.time.LocalDate.of(2026, 11, 25)
        val all = listOf(
            BrowseSource.Discover(SeerrDiscover.UPCOMING_TV) to "/api/v1/discover/tv/upcoming?page=2&language=nl",
            BrowseSource.Trending(SeerrMediaType.TV) to "/api/v1/discover/trending?page=2&language=nl",
            BrowseSource.Genre(SeerrMediaType.MOVIE, 28) to "/api/v1/discover/movies?page=2&genre=28&sortBy=popularity.desc",
            BrowseSource.Genre(SeerrMediaType.TV, 18, BrowseSort.NEW) to "/api/v1/discover/tv?page=2&genre=18&sortBy=first_air_date.desc&firstAirDateLte=2026-11-25",
            BrowseSource.Studio(41077, BrowseSort.SOON) to "/api/v1/discover/movies?page=2&studio=41077&sortBy=primary_release_date.asc&primaryReleaseDateGte=2026-11-26",
            BrowseSource.Network(213, BrowseSort.POPULAR_NOW) to "/api/v1/discover/tv?page=2&network=213&sortBy=popularity.desc&firstAirDateGte=2025-11-25&firstAirDateLte=2026-11-25",
            BrowseSource.Network(213, BrowseSort.TOP_RATED) to "/api/v1/discover/tv?page=2&network=213&sortBy=vote_average.desc&voteCountGte=250",
            BrowseSource.Recommendations(SeerrMediaType.TV, 1396) to "/api/v1/tv/1396/recommendations?page=2&language=nl",
            BrowseSource.Similar(SeerrMediaType.TV, 32726, listOf(16, 35), listOf(380, 161919)) to "/api/v1/discover/tv?page=2&sortBy=popularity.desc&genre=16%2C35&keywords=380%7C161919",
            BrowseSource.Collection(726871) to "/api/v1/collection/726871?language=nl",
        )
        all.forEach { (src, path) ->
            assertEquals(path, src.path(2, "nl", today))
            assertEquals(src, BrowseSource.decode(src.encode()))
        }
        // Oude routes zonder sortering blijven werken
        assertEquals(BrowseSource.Network(213), BrowseSource.decode("network:213"))
        assertFalse(BrowseSource.Collection(1).paged)
        assertNull(BrowseSource.decode("genre:boek:1"))
        assertNull(BrowseSource.decode("list:NOPE"))
        assertNull(BrowseSource.decode(""))
    }

    @Test fun trendingFilterAndSimilarSource() {
        fun r(id: Int, t: SeerrMediaType) = SeerrResult(id, t, "x", null, null, null, null, null, SeerrStatus.UNKNOWN)
        val tv = BrowseSource.Trending(SeerrMediaType.TV)
        org.junit.Assert.assertTrue(tv.keep(r(1, SeerrMediaType.TV)))
        assertFalse(tv.keep(r(2, SeerrMediaType.MOVIE)))
        org.junit.Assert.assertTrue(BrowseSource.Trending(null).keep(r(2, SeerrMediaType.MOVIE)))
        // Animatie bepaalt de lijst: komt eerst, max 2 genres, max 10 trefwoorden, de titel zelf valt weg
        val sim = SeerrExplore.similarSource(SeerrMediaType.TV, 32726, listOf(35, 16, 18), (1..14).toList())
        assertEquals(listOf(16, 35), sim.genres)
        assertEquals(10, sim.keywords.size)
        assertFalse(sim.keep(r(32726, SeerrMediaType.TV)))
        assertEquals(listOf(BrowseSort.POPULAR, BrowseSort.POPULAR_NOW, BrowseSort.NEW, BrowseSort.SOON, BrowseSort.TOP_RATED), BrowseSort.entries)
        org.junit.Assert.assertNull(BrowseSource.Trending(null).sort)
        assertEquals(BrowseSort.POPULAR, BrowseSource.Studio(1).sort)
    }

    @Test fun logoUrls() {
        assertEquals("https://image.tmdb.org/t/p/w300_filter(duotone,ffffff,bababa)/l.png", SeerrExplore.whiteLogo("/l.png"))
        assertNull(SeerrExplore.whiteLogo(null)); assertNull(SeerrExplore.whiteLogo(""))
        assertTrue(SeerrExplore.studios.none { it.network } && SeerrExplore.networks.all { it.network })
        assertEquals(SeerrExplore.studios.size, SeerrExplore.studios.distinctBy { it.id }.size)
    }

    @Test fun genreTilesGetDistinctBackdrops() {
        val g = SeerrExplore.distinctBackdrops(listOf(
            SeerrGenre(28, "Action", listOf("/iron.jpg", "/a2.jpg")),
            SeerrGenre(12, "Adventure", listOf("/iron.jpg", "/b2.jpg")),
            SeerrGenre(16, "Animation", listOf("/iron.jpg")),
            SeerrGenre(35, "Comedy", emptyList()),
        ))
        assertEquals(listOf("/iron.jpg", "/b2.jpg", "/iron.jpg"), g.take(3).map { it.backdrops.first() })
        assertTrue(g[3].backdrops.isEmpty())
    }

    @Test fun jsonFixtureStillValid() { JSONObject(collectionJson) }

    @Test fun mediaRecordIdForRemoval() {
        assertEquals(42, Seerr.mediaRecordId("""{"id":603,"title":"x","mediaInfo":{"id":42,"status":5}}"""))
        assertEquals(null, Seerr.mediaRecordId("""{"id":603,"title":"x"}"""))          // Jellyseerr doesn't track it
        assertEquals(null, Seerr.mediaRecordId("not json"))
    }

    @Test fun issuePayloadAndReportable() {
        val o = org.json.JSONObject(Seerr.issuePayload(42, SeerrIssueType.AUDIO, "  geen geluid  ", 3))
        assertEquals(2, o.getInt("issueType")); assertEquals("geen geluid", o.getString("message"))
        assertEquals(42, o.getInt("mediaId")); assertEquals(3, o.getInt("problemSeason")); assertEquals(0, o.getInt("problemEpisode"))
        val avail = SeerrRequest(1, SeerrMediaType.TV, 5, 5, SeerrStatus.AVAILABLE, listOf(1), null, mediaId = 9)
        assertEquals(true, avail.canReportIssue)
        assertEquals(false, avail.copy(mediaStatus = SeerrStatus.PROCESSING).canReportIssue)
        assertEquals(false, avail.copy(mediaId = 0).canReportIssue)
    }
}
