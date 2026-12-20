package nl.haidonovan.haimedia.ui.home

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class GetijModelTest {
    private fun lib(name: String, type: CollectionType?) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, name = name, collectionType = type)

    private fun item(type: BaseItemKind = BaseItemKind.MOVIE, series: UUID? = null, pos: Long = 0L) = BaseItemDto(
        id = UUID.randomUUID(), type = type, name = "x", seriesId = series, runTimeTicks = 60L * 600_000_000L,
        userData = UserItemDataDto(playbackPositionTicks = pos, playCount = 0, isFavorite = false, played = false, key = "k", itemId = UUID.randomUUID(),
            playedPercentage = if (pos > 0) 50.0 else null),
    )

    @Test fun filtersSkipPlainLibrariesAndNonVideo() {
        val f = homeFilters(listOf(lib("Films", CollectionType.MOVIES), lib("Animatie", CollectionType.MOVIES), lib("Series", CollectionType.TVSHOWS),
            lib("Anime", CollectionType.TVSHOWS), lib("Muziek", CollectionType.MUSIC), lib("Foto's", CollectionType.PHOTOS)))
        assertEquals(listOf("Alles", "Films", "Series", "Animatie", "Anime"), f.map { it.label })
    }

    @Test fun singleLibraryOfATypeIsPlain() {
        val f = homeFilters(listOf(lib("Mijn films", CollectionType.MOVIES), lib("Thuis", CollectionType.HOMEVIDEOS)))
        assertEquals(listOf("Alles", "Films", "Thuis"), f.map { it.label })
    }

    @Test fun withoutHistoryNuFallsBackAndNeverShowsContinueItems() {
        val s = UUID.randomUUID()
        val resume = List(6) { item(pos = 30L * 600_000_000L) } + item(BaseItemKind.EPISODE, s, 600_000_000L) + item(BaseItemKind.EPISODE, s, 600_000_000L)
        val added = List(15) { item() }
        val never = added.take(3) + List(15) { item() }
        val d = GetijViewModel.build(resume, emptyList(), added, never, emptyList())
        assertEquals(MAX_PICKS, d.picks.size)
        assertEquals(d.picks.size, d.picks.map { it.item.id }.toSet().size)
        // Verder kijken heeft een eigen rij: nooit op de Nu-kaart
        val verderIds = d.verder.map { it.item.id }.toSet()
        assertTrue(d.picks.none { it.item.id in verderIds || it.kind == PickKind.VERDER || it.kind == PickKind.VOLGENDE })
        assertEquals(listOf(PickKind.NIEUW, PickKind.NOOIT, PickKind.NIEUW, PickKind.NIEUW, PickKind.NIEUW), d.picks.map { it.kind })
        assertTrue(d.verder.size <= MAX_ROW && d.nieuw.size <= MAX_ROW && d.volgende.size <= MAX_ROW)
        // één kaart per serie, en geen titel twee keer in de rijen
        assertEquals(7, d.verder.size)
        val rowIds = (d.verder + d.volgende + d.nieuw).map { it.item.id }
        assertEquals(rowIds.size, rowIds.toSet().size)
        assertEquals("NIEUW", d.picks[0].kickerText(0, 5))
    }

    @Test fun forYouGivesThreeRecommendedThenTwoExplore() {
        val rec = List(5) { nl.haidonovan.haimedia.data.LibraryRepository.Suggestion(item(), "OMDAT JE KING LEAR KEEK") }
        val exp = List(3) { nl.haidonovan.haimedia.data.LibraryRepository.Suggestion(item(), "ONTDEK · ★ 8,1") }
        val d = GetijViewModel.build(emptyList(), emptyList(), List(5) { item() }, List(5) { item() }, emptyList(), ForYou(rec, exp))
        assertEquals(listOf(PickKind.AANBEVOLEN, PickKind.AANBEVOLEN, PickKind.AANBEVOLEN, PickKind.ONTDEK, PickKind.ONTDEK), d.picks.map { it.kind })
        assertEquals("OMDAT JE KING LEAR KEEK", d.picks[0].kicker)
        assertEquals("ONTDEK · ★ 8,1", d.picks[3].kicker)
    }

    @Test fun verderIsResumeOnlyAndVolgendeSkipsSeriesAlreadyInVerder() {
        val a = UUID.randomUUID(); val b = UUID.randomUUID(); val c = UUID.randomUUID()
        val resume = listOf(item(pos = 30L * 600_000_000L), item(BaseItemKind.EPISODE, a, 600_000_000L))
        // Next Up: serie A (heeft al een half bekeken aflevering) + B + C, en B dubbel
        val next = listOf(item(BaseItemKind.EPISODE, a), item(BaseItemKind.EPISODE, b), item(BaseItemKind.EPISODE, b), item(BaseItemKind.EPISODE, c))
        val d = GetijViewModel.build(resume, next, emptyList(), emptyList(), emptyList())
        assertEquals(2, d.verder.size)
        assertEquals(listOf(b, c), d.volgende.map { it.item.seriesId })
        assertTrue(d.picks.none { p -> (d.verder + d.volgende).any { it.item.id == p.item.id } })
    }
}
