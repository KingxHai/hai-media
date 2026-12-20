package nl.haidonovan.haimedia.ui.admin

import nl.haidonovan.haimedia.ui.logboek.LogEntry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

class AdminModelTest {
    private val today = LocalDate.of(2026, 11, 26)
    private fun e(daysAgo: Long, ep: Boolean = true, min: Long = 30) = LogEntry(
        id = UUID.randomUUID(), isEpisode = ep, title = "x", runtimeTicks = min * 600_000_000L,
        lastPlayed = today.minusDays(daysAgo).atTime(20, 0),
    )

    @Test fun periodFilters() {
        val all = listOf(e(0), e(29), e(30), e(200))
        assertEquals(2, Admin.inPeriod(all, AdminPeriod.D30, today).size)
        assertEquals(4, Admin.inPeriod(all, AdminPeriod.ALL, today).size)
    }

    @Test fun globalCountsAndTrend() {
        val a = listOf(e(0), e(0, ep = false, min = 120)); val b = listOf(e(3)); val c = emptyList<LogEntry>()
        val g = Admin.global(listOf(a, b, c), users = 3, period = AdminPeriod.D30, today = today)
        assertEquals(3, g.items); assertEquals(1, g.movies); assertEquals(2, g.episodes)
        assertEquals(3.0, g.hours, 0.001); assertEquals(2, g.activeUsers)
        assertEquals(30, g.trend.size); assertEquals(2, g.trend.last().count); assertEquals(1, g.trend[g.trend.size - 4].count)
    }

    @Test fun rankingByHoursThenItems() {
        val id = { UUID.randomUUID() }
        val s = Admin.ranked(listOf(
            Admin.userStat(id(), "b", null, false, null, listOf(e(0))),
            Admin.userStat(id(), "a", null, true, null, listOf(e(0, min = 90))),
            Admin.userStat(id(), "c", null, false, null, listOf(e(0), e(1, min = 0))),
        ))
        assertEquals(listOf("a", "c", "b"), s.map { it.name })
    }

    @Test fun resolutionAndClock() {
        assertEquals("4K", Admin.resolution(3840, 2160)); assertEquals("1080p", Admin.resolution(1920, 800)); assertEquals("720p", Admin.resolution(1280, 720))
        assertEquals("1:02:03", Admin.clock(37_230_000_000L)); assertEquals("4:05", Admin.clock(2_450_000_000L))
    }

    @Test fun agoText() {
        val now = LocalDateTime.of(2026, 11, 26, 12, 0)
        assertEquals(true, Admin.ago(now.minusMinutes(5), now).startsWith("5"))
        assertEquals(true, Admin.ago(null, now).isNotBlank())
    }

    @Test fun popularCountsDistinctViewers() {
        val a = UUID.randomUUID(); val b = UUID.randomUUID(); val show = UUID.randomUUID(); val film = UUID.randomUUID()
        val p = AdminLibrary.popular(mapOf(
            a to listOf(Triple(show, "Show", true), Triple(show, "Show", true), Triple(film, "Film", false)),
            b to listOf(Triple(show, "Show", true)),
        ))
        assertEquals(listOf("Show", "Film"), p.map { it.name }); assertEquals(2, p[0].viewers); assertEquals(3, p[0].plays)
    }

    @Test fun qualityTallies() {
        val q = AdminLibrary.quality(listOf(
            StreamFacts(3840, 2160, "hevc", "DOVIWithHDR10", "truehd", "Dolby TrueHD + Dolby Atmos", 8, "mkv"),
            StreamFacts(1920, 1080, "h264", "SDR", "aac", null, 2, "mp4"),
            StreamFacts(1920, 1080, "hevc", "HDR10", "eac3", null, 6, "mkv"),
        ))
        assertEquals("4K", q.resolution.first().label); assertEquals(2, q.resolution.first { it.label == "1080p" }.count)
        assertEquals(setOf("Dolby Vision", "SDR", "HDR10"), q.range.map { it.label }.toSet())
        assertEquals("HEVC", q.videoCodec.first().label)
        assertEquals(setOf("Dolby Atmos", "AAC 2.0", "Dolby Digital+ 5.1"), q.audio.map { it.label }.toSet())
    }

    @Test fun versionCompare() {
        assertEquals(true, AdminLibrary.newer("1.10.0.0", "1.9.2.0")); assertEquals(false, AdminLibrary.newer("1.9.2.0", "1.9.2.0"))
        assertEquals(false, AdminLibrary.newer("12.3", "12.4.0.0"))
    }

    @Test fun cleanupNeverAndStale() {
        val now = LocalDateTime.of(2026, 12, 1, 12, 0)
        fun t(name: String, addedDaysAgo: Long?, series: Boolean = false) = CleanupTitle(UUID.randomUUID(), name, series, 2020, addedDaysAgo?.let { now.minusDays(it) })
        val oldMovie = t("Old movie", 900); val newMovie = t("Just added", 5); val midShow = t("Show", 400, series = true)
        val watchedLongAgo = t("Watched long ago", 1000); val watchedRecently = t("Watched recently", 1000)
        val watches = listOf(
            CleanupWatch(watchedLongAgo.id, "Sam", now.minusDays(500)),
            CleanupWatch(watchedRecently.id, "Hai", now.minusDays(3)),
            CleanupWatch(watchedRecently.id, "Sam", now.minusDays(40)),   // older watch of the same title: ignored
            CleanupWatch(midShow.id, "Sam", now.minusDays(200)),           // an episode of the show
        )
        val c = AdminCleanup.build(listOf(newMovie, midShow, watchedRecently, oldMovie, watchedLongAgo), watches, now)
        assertEquals(listOf("Old movie"), c.never.map { it.title.name })             // "Just added" is within the grace period
        assertEquals(listOf("Watched long ago", "Show", "Watched recently"), c.stale.map { it.title.name })
        assertEquals("Hai", c.stale.last().lastBy)
    }

    @Test fun bytesUnits() {
        // (decimal separator follows the app language: compare digits and unit only)
        fun norm(x: String) = x.replace(',', '.')
        assertEquals("350 MB", norm(AdminLibrary.bytes(350_000_000L)))
        assertEquals("4.2 GB", norm(AdminLibrary.bytes(4_200_000_000L)))
        assertEquals("57 GB", norm(AdminLibrary.bytes(57_000_000_000L)))
        assertEquals("1.5 TB", norm(AdminLibrary.bytes(1_500_000_000_000L)))
    }

    @Test fun cleanupHistoryPlaysAndSeasons() {
        val now = LocalDateTime.of(2026, 12, 1, 12, 0)
        val show = CleanupTitle(UUID.randomUUID(), "Show", true, 2015, now.minusDays(800))
        val movie = CleanupTitle(UUID.randomUUID(), "Movie", false, 2012, now.minusDays(800))
        val s1 = UUID.randomUUID(); val s2 = UUID.randomUUID(); val s3 = UUID.randomUUID()
        val watches = listOf(
            // Jellyfin's last-played date: someone "marked" the movie recently, the history knows an older real play
            CleanupWatch(movie.id, "Hai", now.minusDays(2)),
            CleanupWatch(movie.id, "Sam", now.minusDays(300), plays = 3, fromHistory = true),
            CleanupWatch(show.id, "Sam", now.minusDays(400), season = 1, plays = 2, fromHistory = true),
            CleanupWatch(show.id, "Hai", now.minusDays(90), season = 2),
        )
        val c = AdminCleanup.build(listOf(show, movie), watches, now, seasons = mapOf(show.id to listOf(2 to s2, 1 to s1, 3 to s3)), withHistory = true)
        val m = c.stale.first { it.title.name == "Movie" }
        assertEquals(3, m.plays); assertEquals(false, m.fromHistory)     // most recent counts; plays come from the history
        val sh = c.stale.first { it.title.name == "Show" }
        assertEquals(listOf(1, 2, 3), sh.seasons.map { it.number })
        assertEquals("Sam", sh.seasons[0].lastBy); assertEquals(now.minusDays(90), sh.seasons[1].lastWatched)
        assertEquals(null, sh.seasons[2].lastWatched)                    // season 3: nobody ever
        assertEquals(true, c.withHistory)
    }

    @Test fun parsePlaybackReportingAnswer() {
        val rows = AdminCleanup.parseHistory(
            listOf("ItemId", "UserName", "LastPlayed", "Plays", "Secs"),
            listOf(listOf("e4ba1bc287b60e1bbfdb91bfa06eb71d", "kijker", "2026-12-01 00:54:01.7084862", "4", "70"), listOf("not-an-id", "x", "2026-01-01 00:00:00", "1", "1")),
        )
        assertEquals(1, rows.size)
        assertEquals(UUID.fromString("e4ba1bc2-87b6-0e1b-bfdb-91bfa06eb71d"), rows[0].first)
        assertEquals("kijker", rows[0].second)
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 54, 1), rows[0].third.first)
        assertEquals(4, rows[0].third.second)
    }
}
