package nl.haidonovan.haimedia.ui.logboek

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

class LogboekModelTest {
    // Dinsdag 24 november 2026
    private val today = LocalDate.of(2026, 11, 24)
    private val hour = 60L * 600_000_000L
    private val bb = UUID.randomUUID()
    private val lt = UUID.randomUUID()

    private fun movie(at: LocalDateTime, hours: Double = 2.0, count: Int = 1, genres: List<String> = listOf("Drama")) =
        LogEntry(UUID.randomUUID(), false, "Film", runtimeTicks = (hours * hour).toLong(), playCount = count, lastPlayed = at, genres = genres)

    private fun ep(series: UUID, name: String, at: LocalDateTime, s: Int = 1, e: Int = 1, played: Boolean = true, pos: Long = 0, count: Int = 1) =
        LogEntry(UUID.randomUUID(), true, "Afl", seriesName = name, seriesId = series, season = s, episode = e,
            runtimeTicks = hour, playCount = count, played = played, positionTicks = pos, lastPlayed = at, genres = listOf("Crime"))

    private fun at(y: Int, m: Int, d: Int, h: Int = 20) = LocalDateTime.of(y, m, d, h, 0)

    @Test fun periodStarts() {
        assertEquals(LocalDate.of(2026, 11, 23), Logboek.periodStart(LogPeriod.WEEK, today)) // maandag
        assertEquals(LocalDate.of(2026, 11, 1), Logboek.periodStart(LogPeriod.MONTH, today))
        assertEquals(LocalDate.of(2026, 1, 1), Logboek.periodStart(LogPeriod.YEAR, today))
        assertNull(Logboek.periodStart(LogPeriod.ALL, today))
        // Zondag hoort nog bij de week van maandag ervoor
        assertEquals(LocalDate.of(2026, 11, 23), Logboek.periodStart(LogPeriod.WEEK, LocalDate.of(2026, 11, 29)))
    }

    @Test fun periodFilter() {
        val list = listOf(
            movie(at(2026, 11, 23, 9)), movie(at(2026, 11, 22)), movie(at(2026, 11, 1, 0)),
            movie(at(2026, 10, 31, 23)), movie(at(2025, 12, 31)),
        )
        assertEquals(1, Logboek.inPeriod(list, LogPeriod.WEEK, today).size)
        assertEquals(3, Logboek.inPeriod(list, LogPeriod.MONTH, today).size)
        assertEquals(4, Logboek.inPeriod(list, LogPeriod.YEAR, today).size)
        assertEquals(5, Logboek.inPeriod(list, LogPeriod.ALL, today).size)
    }

    @Test fun hoursCountFinishedOnceAndPartial() {
        val list = listOf(
            movie(at(2026, 11, 24), hours = 2.0, count = 2),             // 2 u (PlayCount telt niet: ook hervatten verhoogt hem)
            ep(bb, "Breaking Bad", at(2026, 11, 24)),                       // 1 u
            ep(bb, "Breaking Bad", at(2026, 11, 24), played = false, pos = hour / 2), // 0,5 u, niet als aflevering geteld
        )
        val st = Logboek.stats(list, LogPeriod.ALL, today)
        assertEquals(3.5, st.hours, 0.001)
        assertEquals(1, st.films)
        assertEquals(1, st.episodes)
        assertEquals(1, st.series)
        assertEquals("3,5", Logboek.hoursText(st.hours))
        assertEquals("84", Logboek.hoursText(83.6))
        assertEquals("0", Logboek.hoursText(0.1))
        assertEquals("1", Logboek.hoursText(0.9))
    }

    @Test fun topSeriesAndGenres() {
        val list = listOf(
            ep(bb, "Breaking Bad", at(2026, 11, 20), e = 1), ep(bb, "Breaking Bad", at(2026, 11, 20), e = 2), ep(bb, "Breaking Bad", at(2026, 11, 21), e = 3),
            ep(lt, "Lanterns", at(2026, 11, 22)),
            movie(at(2026, 11, 23), hours = 3.0, genres = listOf("Sci-Fi", "Drama")),
            movie(at(2026, 11, 23), hours = 1.5, genres = listOf("Drama")),
        )
        val st = Logboek.stats(list, LogPeriod.MONTH, today)
        assertEquals(listOf("Breaking Bad", "Lanterns"), st.topSeries.map { it.name })
        assertEquals(3, st.topSeries[0].episodes)
        assertEquals(3.0, st.topSeries[0].hours, 0.001)
        // Drama 4,5 u > Crime 4 u > Sci-Fi 3 u
        assertEquals(listOf("Drama", "Crime", "Sci-Fi"), st.topGenres.map { it.name })
        assertEquals(2, st.topGenres[0].count)
        assertEquals(2, st.series)
    }

    @Test fun barsPerPeriod() {
        val list = listOf(movie(at(2026, 11, 23), 2.0), movie(at(2026, 11, 24), 1.0), movie(at(2026, 3, 5), 2.0), movie(at(2023, 6, 1), 1.0))
        val (week, wu) = Logboek.bars(Logboek.inPeriod(list, LogPeriod.WEEK, today), LogPeriod.WEEK, today)
        assertEquals("per dag", wu)
        assertEquals(listOf("ma", "di", "wo", "do", "vr", "za", "zo"), week.map { it.label })
        assertEquals(listOf(2.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0), week.map { it.hours })
        val (month, _) = Logboek.bars(Logboek.inPeriod(list, LogPeriod.MONTH, today), LogPeriod.MONTH, today)
        assertEquals(30, month.size)
        val (year, yu) = Logboek.bars(Logboek.inPeriod(list, LogPeriod.YEAR, today), LogPeriod.YEAR, today)
        assertEquals("per maand", yu)
        assertEquals(12, year.size)
        assertEquals(2.0, year[2].hours, 0.001)
        assertEquals(3.0, year[10].hours, 0.001)
        // Altijd met meer dan twee jaar geschiedenis → per jaar
        val (all, au) = Logboek.bars(list, LogPeriod.ALL, today)
        assertEquals("per jaar", au)
        assertEquals(listOf("'23", "'24", "'25", "'26"), all.map { it.label })
        // Korte geschiedenis → per maand, minstens zes staven
        val (short, su) = Logboek.bars(list.take(2), LogPeriod.ALL, today)
        assertEquals("per maand", su)
        assertEquals(6, short.size)
        assertEquals(3.0, short.last().hours, 0.001)
    }

    @Test fun dayGroupingAndLabels() {
        val list = listOf(
            movie(at(2026, 11, 24, 8)), movie(at(2026, 11, 24, 22)), movie(at(2026, 11, 23)),
            movie(at(2026, 11, 16)), movie(at(2025, 11, 16)),
        )
        val days = Logboek.days(list, today)
        assertEquals(listOf("Vandaag", "Gisteren", "Maandag 16 november", "Zondag 16 november 2025"), days.map { it.label })
        assertEquals(2, days[0].entries.size)
        assertEquals(22, days[0].entries[0].lastPlayed.hour) // nieuwste eerst binnen de dag
    }

    @Test fun subtitles() {
        val e = ep(bb, "Breaking Bad", at(2026, 11, 24), s = 2, e = 3)
        assertEquals("Breaking Bad · S2 E3", Logboek.subtitle(e))
        assertEquals("Film", Logboek.subtitle(movie(at(2026, 11, 24))))
    }

    @Test fun mapsFromJellyfinAndMerges() {
        val id = UUID.randomUUID()
        fun dto(played: Boolean, last: LocalDateTime?, type: BaseItemKind = BaseItemKind.EPISODE) = BaseItemDto(
            id = id, type = type, name = "Grilled", seriesName = "Breaking Bad", seriesId = bb, parentIndexNumber = 2, indexNumber = 2,
            runTimeTicks = hour, genres = listOf("Crime"),
            userData = UserItemDataDto(playbackPositionTicks = 0, playCount = 1, isFavorite = false, played = played, lastPlayedDate = last, key = "k", itemId = id),
        )
        val e = dto(true, at(2026, 11, 24)).toLogEntry()!!
        assertTrue(e.isEpisode); assertEquals(2, e.season); assertEquals("Breaking Bad", e.seriesName)
        assertNull(dto(true, null).toLogEntry())
        assertNull(dto(true, at(2026, 11, 24), BaseItemKind.SERIES).toLogEntry())
        // Dubbel (zelfde id in gezien én hervatten) → één keer
        assertEquals(1, Logboek.merge(listOf(e), listOf(e.copy(played = false))).size)
    }
}
