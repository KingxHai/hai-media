package nl.haidonovan.haimedia.data

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.VideoRangeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class HomeConfigTest {
    private val user = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val lib = "11111111-2222-3333-4444-555555555555"

    // --- filter → GetItemsRequest ---------------------------------------------------------

    @Test fun emptyFilterIsMoviesAndSeriesNewestFirst() {
        val r = ShelfFilter().toRequest(user, 0, 10)
        assertEquals(listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), r.includeItemTypes)
        assertEquals(true, r.recursive)
        assertNull(r.parentId); assertNull(r.genres); assertNull(r.years); assertNull(r.filters)
        assertNull(r.minCommunityRating); assertNull(r.is4k)
        assertEquals(listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME), r.sortBy)
        assertEquals(listOf(SortOrder.DESCENDING), r.sortOrder)
        assertEquals(10, r.limit); assertEquals(0, r.startIndex)
    }

    @Test fun fullFilterMapsEveryField() {
        val f = ShelfFilter(
            libraryId = lib, type = ShelfType.MOVIES, genres = listOf("Action", "Drama"), decades = listOf(1990, 1980),
            minRating = 7.0, watched = WatchedChoice.UNWATCHED, uhd = true, sort = ShelfSort.RATING,
        )
        val r = f.toRequest(user, 20, 50, listOf(ItemFields.OVERVIEW))
        assertEquals(UUID.fromString(lib), r.parentId)
        assertEquals(listOf(BaseItemKind.MOVIE), r.includeItemTypes)
        assertEquals(listOf("Action", "Drama"), r.genres)
        assertEquals((1980..1999).toList(), r.years)
        assertEquals(7.0, r.minCommunityRating!!, 0.0)
        assertEquals(listOf(ItemFilter.IS_UNPLAYED), r.filters)
        assertEquals(true, r.is4k)
        assertEquals(listOf(ItemSortBy.COMMUNITY_RATING, ItemSortBy.SORT_NAME), r.sortBy)
        assertEquals(20, r.startIndex); assertEquals(50, r.limit)
        // 4K → mediastreams mee (voor de badge)
        assertEquals(listOf(ItemFields.OVERVIEW, ItemFields.MEDIA_STREAMS), r.fields)
        assertEquals(user, r.userId)
    }

    @Test fun seriesAndWatched() {
        val r = ShelfFilter(type = ShelfType.SERIES, watched = WatchedChoice.WATCHED, sort = ShelfSort.NAME).toRequest(user, 0, 10)
        assertEquals(listOf(BaseItemKind.SERIES), r.includeItemTypes)
        assertEquals(listOf(ItemFilter.IS_PLAYED), r.filters)
        assertEquals(listOf(SortOrder.ASCENDING), r.sortOrder)
    }

    @Test fun longAgoImpliesPlayedAndOldestFirst() {
        val r = ShelfFilter(sort = ShelfSort.LONG_AGO).toRequest(user, 0, 10)
        assertEquals(listOf(ItemFilter.IS_PLAYED), r.filters)
        assertEquals(listOf(ItemSortBy.DATE_PLAYED, ItemSortBy.SORT_NAME), r.sortBy)
        assertEquals(listOf(SortOrder.ASCENDING), r.sortOrder)
    }

    @Test fun invalidLibraryIdIsIgnored() {
        assertNull(ShelfFilter(libraryId = "kapot").toRequest(user, 0, 10).parentId)
    }

    @Test fun clientFiltersOverFetchAndMatch() {
        val f = ShelfFilter(maxMinutes = 90, hdr = true)
        assertTrue(f.needsClientFilter)
        assertEquals(60, f.fetchSize(10))
        assertEquals(10, ShelfFilter().fetchSize(10))
        assertEquals(listOf(ItemFields.MEDIA_STREAMS), f.toRequest(user, 0, 60).fields)

        fun movie(min: Long, range: VideoRangeType?) = BaseItemDto(
            id = UUID.randomUUID(), type = BaseItemKind.MOVIE, runTimeTicks = min * ShelfFilter.TICKS_PER_MINUTE,
            mediaStreams = range?.let { listOf(stream(it)) },
        )
        assertTrue(f.matches(movie(85, VideoRangeType.HDR10)))
        assertTrue(f.matches(movie(90, VideoRangeType.DOVI_WITH_HDR10)))
        assertFalse(f.matches(movie(91, VideoRangeType.HDR10)))      // te lang
        assertFalse(f.matches(movie(80, VideoRangeType.SDR)))        // geen HDR
        assertFalse(f.matches(movie(80, null)))                       // geen streams bekend
        assertFalse(ShelfFilter(maxMinutes = 90).matches(movie(0, null))) // lengte onbekend
        assertTrue(ShelfFilter().matches(movie(200, null)))
    }

    private fun stream(range: VideoRangeType) = MediaStream(
        type = MediaStreamType.VIDEO, index = 0, isInterlaced = false, isDefault = true, isForced = false, isHearingImpaired = false,
        isExternal = false, isOriginal = false, isTextSubtitleStream = false, supportsExternalStream = false, videoRangeType = range,
        videoRange = org.jellyfin.sdk.model.api.VideoRange.HDR, audioSpatialFormat = org.jellyfin.sdk.model.api.AudioSpatialFormat.NONE,
    )

    // --- (de)serialisatie -----------------------------------------------------------------

    @Test fun jsonRoundTrip() {
        val custom = Shelf("eigen-1", ShelfKind.CUSTOM, true, "Jaren 90 actie",
            ShelfFilter(libraryId = lib, type = ShelfType.MOVIES, genres = listOf("Action"), decades = listOf(1990), minRating = 6.5,
                watched = WatchedChoice.UNWATCHED, uhd = true, hdr = true, maxMinutes = 120, sort = ShelfSort.RANDOM))
        val cfg = HomeConfig(
            listOf(Shelf("nieuw", ShelfKind.NIEUW), custom, Shelf("voor_jou", ShelfKind.VOOR_JOU, enabled = false),
                Shelf("meer_zoals", ShelfKind.MORE_LIKE), Shelf("verder", ShelfKind.VERDER), Shelf("volgende", ShelfKind.VOLGENDE)),
            updated = 1234L,
        )
        assertEquals(cfg, HomeConfig.fromJson(cfg.toJson()))
    }

    @Test fun defaultRoundTripAndBadJson() {
        assertEquals(HomeConfig.DEFAULT, HomeConfig.fromJson(HomeConfig.DEFAULT.toJson()))
        assertNull(HomeConfig.fromJson(null))
        assertNull(HomeConfig.fromJson(""))
        assertNull(HomeConfig.fromJson("{kapot"))
    }

    @Test fun unknownKindsAndMissingFixedRowsAreRepaired() {
        val json = """{"v":9,"updated":5,"shelves":[
            {"id":"verder","kind":"verder","on":false},
            {"id":"x","kind":"toekomst"},
            {"id":"e1","kind":"eigen","name":"A","filter":{"sort":"onbekend","type":"raar","decades":[1990,"x"]}},
            {"id":"e1","kind":"eigen","name":"dubbel"},
            {"kind":"eigen","name":"zonder id"}
        ]}"""
        val cfg = HomeConfig.fromJson(json)!!
        assertEquals(listOf("verder", "e1", "voor_jou", "volgende", "nieuw"), cfg.shelves.map { it.id })
        assertFalse(cfg.shelf("verder")!!.enabled)
        val e1 = cfg.shelf("e1")!!
        assertEquals("A", e1.name)
        assertEquals(ShelfSort.ADDED, e1.filter.sort)
        assertEquals(ShelfType.ALL, e1.filter.type)
        assertEquals(listOf(1990), e1.filter.decades)
        assertEquals(5L, cfg.updated)
    }

    @Test fun onlyOneRecommendationRowPerKind() {
        val cfg = HomeConfig(HomeConfig.DEFAULT.shelves + Shelf("meer_zoals", ShelfKind.MORE_LIKE) + Shelf("meer_zoals2", ShelfKind.MORE_LIKE)).normalized()
        assertEquals(1, cfg.shelves.count { it.kind == ShelfKind.MORE_LIKE })
    }

    // --- volgorde --------------------------------------------------------------------------

    @Test fun ordering() {
        val d = HomeConfig.DEFAULT
        assertEquals(listOf("voor_jou", "verder", "volgende", "nieuw"), d.shelves.map { it.id })
        assertEquals(listOf("verder", "voor_jou", "volgende", "nieuw"), d.moveDown("voor_jou").shelves.map { it.id })
        assertEquals(listOf("voor_jou", "verder", "nieuw", "volgende"), d.moveUp("nieuw").shelves.map { it.id })
        assertEquals(d, d.moveUp("voor_jou"))         // al bovenaan
        assertEquals(d, d.moveDown("nieuw"))          // al onderaan
        assertEquals(d, d.moveUp("bestaat-niet"))
        assertEquals(listOf("volgende", "voor_jou", "verder", "nieuw"), d.move(2, 0).shelves.map { it.id })
        assertEquals(listOf("verder", "volgende", "nieuw", "voor_jou"), d.move(0, 3).shelves.map { it.id })
    }

    @Test fun toggleRemoveUpsertAndVisible() {
        val custom = Shelf("eigen-a", ShelfKind.CUSTOM, name = "A")
        var c = HomeConfig.DEFAULT.upsert(custom)
        assertEquals("eigen-a", c.shelves.last().id)
        c = c.toggle("verder", false)
        assertEquals(listOf("voor_jou", "volgende", "nieuw", "eigen-a"), c.visible.map { it.id })
        c = c.upsert(custom.copy(name = "B"))
        assertEquals("B", c.shelf("eigen-a")!!.name)
        assertEquals(5, c.shelves.size)
        // vaste rijen kunnen niet weg, eigen wel
        assertEquals(c, c.remove("verder"))
        assertNull(c.remove("eigen-a").shelf("eigen-a"))
    }

    // --- lokaal vs. server ------------------------------------------------------------------

    @Test fun syncDecision() {
        val old = HomeConfig.DEFAULT.copy(updated = 100)
        val new = HomeConfig.DEFAULT.toggle("verder", false).copy(updated = 200)
        assertEquals(HomeConfigSync.Decision(HomeConfig.DEFAULT, false), HomeConfigSync.choose(null, false, null))
        assertEquals(HomeConfigSync.Decision(new, true), HomeConfigSync.choose(new, true, null))     // server leeg, lokaal gewijzigd
        assertEquals(HomeConfigSync.Decision(new, false), HomeConfigSync.choose(new, false, null))
        assertEquals(HomeConfigSync.Decision(new, false), HomeConfigSync.choose(null, false, new))   // nieuw toestel / herinstallatie
        assertEquals(HomeConfigSync.Decision(new, false), HomeConfigSync.choose(old, false, new))    // ander toestel later gewijzigd
        assertEquals(HomeConfigSync.Decision(new, false), HomeConfigSync.choose(old, true, new))     // server is nieuwer dan onze niet-gepushte wijziging
        assertEquals(HomeConfigSync.Decision(new, true), HomeConfigSync.choose(new, true, old))      // onze wijziging nog niet op de server
        assertEquals(HomeConfigSync.Decision(new, true), HomeConfigSync.choose(new, false, old))     // server achter: bijwerken
    }

    // --- suggesties -------------------------------------------------------------------------

    @Test fun suggestionsSkipWhatIsAlreadyThere() {
        val ready = ShelfSuggestions.ready()
        assertEquals(5, ready.size)
        val cfg = HomeConfig.DEFAULT.upsert(ready[0]).upsert(Shelf("meer_zoals", ShelfKind.MORE_LIKE))
        val left = ShelfSuggestions.notIn(cfg, ShelfSuggestions.ready() + ShelfSuggestions.recommendations)
        assertEquals(5, left.size) // 4 kant-en-klare + "Met <acteur>"
        assertTrue(left.none { it.filter == ready[0].filter && it.kind == ShelfKind.CUSTOM })
        assertTrue(left.any { it.kind == ShelfKind.WITH_ACTOR })
        assertEquals(listOf("Horror"), ShelfSuggestions.genre("Horror").filter.genres)
    }
}
