package nl.haidonovan.haimedia.ui.admin

import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.logboek.LogEntry
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.TranscodeReason
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

/*
 * Beheer — pure logica (geen Android), getest in AdminModelTest.
 * Bron per gebruiker: wat hij helemaal zag; Jellyfin onthoudt per titel alleen de laatste speeldatum. Kijktijd =
 * speelduur van die titels (herkijken telt één keer), zoals het Logboek.
 */

enum class AdminPeriod(val days: Long?, private val nl: String, private val en: String) {
    D30(30, "30 dagen", "30 days"), D90(90, "90 dagen", "90 days"), YEAR(365, "1 jaar", "1 year"), ALL(null, "Altijd", "All time");
    val label: String get() = tr(nl, en)
}

data class UserStat(
    val id: UUID,
    val name: String,
    val imageTag: String?,
    val isAdmin: Boolean,
    val lastActivity: LocalDateTime?,
    val movies: Int,
    val episodes: Int,
    val hours: Double,
) {
    val items: Int get() = movies + episodes
}

data class DayCount(val date: LocalDate, val count: Int)

data class GlobalStat(
    val items: Int,
    val movies: Int,
    val episodes: Int,
    val hours: Double,
    val activeUsers: Int,
    val users: Int,
    /** Gekeken titels per dag (periode, oudste eerst); bij "altijd" per maand. */
    val trend: List<DayCount>,
    val trendPerMonth: Boolean,
)

object Admin {
    fun inPeriod(e: List<LogEntry>, period: AdminPeriod, today: LocalDate): List<LogEntry> {
        val days = period.days ?: return e
        val from = today.minusDays(days - 1)
        return e.filter { !it.lastPlayed.toLocalDate().isBefore(from) }
    }

    fun userStat(id: UUID, name: String, imageTag: String?, isAdmin: Boolean, last: LocalDateTime?, entries: List<LogEntry>) = UserStat(
        id, name, imageTag, isAdmin, last,
        movies = entries.count { !it.isEpisode }, episodes = entries.count { it.isEpisode },
        hours = entries.sumOf { it.minutes } / 60.0,
    )

    /** Ranglijst: meeste kijktijd eerst, dan meeste titels, dan naam. */
    fun ranked(stats: List<UserStat>): List<UserStat> =
        stats.sortedWith(compareByDescending<UserStat> { it.hours }.thenByDescending { it.items }.thenBy { it.name.lowercase() })

    fun global(perUser: List<List<LogEntry>>, users: Int, period: AdminPeriod, today: LocalDate): GlobalStat {
        val all = perUser.flatten()
        val perMonth = period.days == null
        val trend = if (perMonth) {
            val first = all.minOfOrNull { it.lastPlayed.toLocalDate() }?.withDayOfMonth(1) ?: today.withDayOfMonth(1)
            val months = ChronoUnit.MONTHS.between(first, today.withDayOfMonth(1)).coerceIn(0, 23)
            (months downTo 0).map { m ->
                val start = today.withDayOfMonth(1).minusMonths(m)
                DayCount(start, all.count { val d = it.lastPlayed.toLocalDate(); d.year == start.year && d.month == start.month })
            }
        } else {
            val n = period.days!!.coerceAtMost(90)
            val byDay = all.groupingBy { it.lastPlayed.toLocalDate() }.eachCount()
            (n - 1 downTo 0).map { d -> today.minusDays(d).let { DayCount(it, byDay[it] ?: 0) } }
        }
        return GlobalStat(
            items = all.size, movies = all.count { !it.isEpisode }, episodes = all.count { it.isEpisode },
            hours = all.sumOf { it.minutes } / 60.0, activeUsers = perUser.count { it.isNotEmpty() }, users = users,
            trend = trend, trendPerMonth = perMonth,
        )
    }

    fun hoursText(h: Double): String = when {
        h >= 100 -> "${h.toLong()}"
        h >= 10 -> String.format(nl.haidonovan.haimedia.i18n.I18n.locale, "%.0f", h)
        else -> String.format(nl.haidonovan.haimedia.i18n.I18n.locale, "%.1f", h)
    }

    /** "3 min geleden", "2 uur geleden", "gisteren", "12 nov". Jellyfin-SDK-datums zijn lokale tijd (DateTimeSerializer → systemDefault), dus [now] ook. */
    fun ago(t: LocalDateTime?, now: LocalDateTime): String {
        if (t == null) return tr("nooit", "never")
        val min = ChronoUnit.MINUTES.between(t, now)
        return when {
            min < 2 -> tr("nu", "now")
            min < 60 -> tr("$min min geleden", "$min min ago")
            min < 24 * 60 -> tr("${min / 60} uur geleden", "${min / 60} h ago")
            t.toLocalDate() == now.toLocalDate().minusDays(1) -> tr("gisteren", "yesterday")
            else -> t.toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("d MMM", nl.haidonovan.haimedia.i18n.I18n.locale))
        }
    }

    /** Waarom de server omzet, in gewone taal (de eerste twee redenen). */
    fun transcodeReasons(reasons: List<TranscodeReason>?): String? = reasons?.takeIf { it.isNotEmpty() }?.take(2)?.joinToString(" · ") { reason(it) }

    fun reason(r: TranscodeReason): String = when (r) {
        TranscodeReason.CONTAINER_NOT_SUPPORTED -> tr("bestandstype niet ondersteund", "container not supported")
        TranscodeReason.VIDEO_CODEC_NOT_SUPPORTED -> tr("videocodec niet ondersteund", "video codec not supported")
        TranscodeReason.AUDIO_CODEC_NOT_SUPPORTED -> tr("audiocodec niet ondersteund", "audio codec not supported")
        TranscodeReason.SUBTITLE_CODEC_NOT_SUPPORTED -> tr("ondertitels ingebrand", "subtitles burned in")
        TranscodeReason.CONTAINER_BITRATE_EXCEEDS_LIMIT, TranscodeReason.VIDEO_BITRATE_NOT_SUPPORTED -> tr("bitrate boven limiet", "bitrate over limit")
        TranscodeReason.VIDEO_RESOLUTION_NOT_SUPPORTED -> tr("resolutie te hoog", "resolution too high")
        TranscodeReason.VIDEO_RANGE_TYPE_NOT_SUPPORTED -> tr("HDR niet ondersteund", "HDR not supported")
        TranscodeReason.AUDIO_CHANNELS_NOT_SUPPORTED -> tr("te veel audiokanalen", "too many audio channels")
        else -> r.name.lowercase().replace('_', ' ')
    }

    fun methodLabel(m: PlayMethod?, videoDirect: Boolean?): String = when (m) {
        PlayMethod.DIRECT_PLAY -> tr("DIRECT", "DIRECT")
        PlayMethod.DIRECT_STREAM -> tr("DIRECT STREAM", "DIRECT STREAM")
        PlayMethod.TRANSCODE -> if (videoDirect == true) tr("AUDIO OMZETTEN", "AUDIO TRANSCODE") else tr("OMZETTEN", "TRANSCODE")
        null -> ""
    }

    fun mbps(bps: Int?): String? = bps?.takeIf { it > 0 }?.let { String.format(nl.haidonovan.haimedia.i18n.I18n.locale, "%.1f Mbps", it / 1_000_000.0) }

    fun resolution(width: Int?, height: Int?): String? {
        val h = height ?: return null; val w = width ?: 0
        return when {
            w >= 3200 || h >= 1800 -> "4K"
            w >= 2200 || h >= 1300 -> "1440p"
            w >= 1700 || h >= 900 -> "1080p"
            w >= 1100 || h >= 650 -> "720p"
            else -> "${h}p"
        }
    }

    fun clock(ticks: Long?): String {
        val s = (ticks ?: 0L) / 10_000_000L
        val h = s / 3600; val m = s % 3600 / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}

// --- Bibliotheek: populair, nog niet gezien, kwaliteit -------------------------------------

/** Een titel (film of serie) met het aantal verschillende kijkers. */
data class Popular(val id: UUID, val name: String, val isSeries: Boolean, val viewers: Int, val plays: Int)

data class Tally(val label: String, val count: Int)

data class Quality(
    val total: Int,
    val resolution: List<Tally>,
    val range: List<Tally>,
    val videoCodec: List<Tally>,
    val audio: List<Tally>,
    val container: List<Tally>,
)

/** Eén video-item teruggebracht tot wat de kwaliteitsanalyse nodig heeft (los van de SDK, zodat het testbaar is). */
data class StreamFacts(
    val width: Int?, val height: Int?, val videoCodec: String?, val rangeType: String?,
    val audioCodec: String?, val audioProfile: String?, val channels: Int?, val container: String?,
)

object AdminLibrary {
    /** Per titel (serie of film): hoeveel verschillende gebruikers er iets van uitkeken. */
    fun popular(perUser: Map<UUID, List<Triple<UUID, String, Boolean>>>, top: Int = 15): List<Popular> {
        val viewers = HashMap<UUID, MutableSet<UUID>>(); val plays = HashMap<UUID, Int>(); val names = HashMap<UUID, Pair<String, Boolean>>()
        perUser.forEach { (user, titles) ->
            titles.forEach { (id, name, series) ->
                viewers.getOrPut(id) { mutableSetOf() } += user
                plays[id] = (plays[id] ?: 0) + 1
                names.putIfAbsent(id, name to series)
            }
        }
        return viewers.map { (id, set) -> Popular(id, names[id]!!.first, names[id]!!.second, set.size, plays[id] ?: 0) }
            .sortedWith(compareByDescending<Popular> { it.viewers }.thenByDescending { it.plays }.thenBy { it.name.lowercase() })
            .take(top)
    }

    fun quality(items: List<StreamFacts>): Quality {
        fun tally(f: (StreamFacts) -> String?): List<Tally> =
            items.mapNotNull(f).groupingBy { it }.eachCount().map { Tally(it.key, it.value) }.sortedByDescending { it.count }
        return Quality(
            total = items.size,
            resolution = tally { Admin.resolution(it.width, it.height) ?: if (it.videoCodec == null) null else tr("onbekend", "unknown") }.let { order(it, listOf("4K", "1440p", "1080p", "720p")) },
            range = tally { rangeLabel(it.rangeType) },
            videoCodec = tally { it.videoCodec?.let(::codecLabel) },
            audio = tally { audioLabel(it.audioCodec, it.audioProfile, it.channels) },
            container = tally { it.container?.substringBefore(',')?.uppercase() },
        )
    }

    /** 4K, 1440p, 1080p, 720p first, then the rest by height ("480p" before "356p"), unknown last. */
    private fun order(list: List<Tally>, first: List<String>) = list.sortedWith(
        compareBy<Tally> { t -> first.indexOf(t.label).let { if (it < 0) first.size else it } }
            .thenByDescending { t -> t.label.removeSuffix("p").toIntOrNull() ?: -1 })

    fun rangeLabel(t: String?): String? = when (t?.uppercase()) {
        null, "" , "UNKNOWN" -> null
        "SDR" -> "SDR"
        "HDR10" -> "HDR10"
        "HDR10PLUS" -> "HDR10+"
        "HLG" -> "HLG"
        else -> if (t.uppercase().startsWith("DOVI")) "Dolby Vision" else t.uppercase()
    }

    fun codecLabel(c: String): String = when (c.lowercase()) {
        "hevc", "h265" -> "HEVC"; "h264", "avc" -> "H.264"; "av1" -> "AV1"; "vp9" -> "VP9"; "mpeg2video" -> "MPEG-2"; else -> c.uppercase()
    }

    fun audioLabel(codec: String?, profile: String?, channels: Int?): String? {
        codec ?: return null
        val p = profile.orEmpty().lowercase(); val c = codec.lowercase()
        val name = when {
            "atmos" in p -> "Dolby Atmos"
            c == "truehd" -> "TrueHD"
            c == "dts" && ("ma" in p || "hd" in p) -> "DTS-HD MA"
            c == "dts" -> "DTS"
            c == "eac3" -> "Dolby Digital+"
            c == "ac3" -> "Dolby Digital"
            c == "aac" -> "AAC"
            c == "flac" -> "FLAC"
            c == "opus" -> "Opus"
            else -> codec.uppercase()
        }
        val ch = when (channels) { null -> ""; 1 -> " 1.0"; 2 -> " 2.0"; 6 -> " 5.1"; 8 -> " 7.1"; else -> " ${channels}ch" }
        return if (name == "Dolby Atmos" || name == "TrueHD" || name == "DTS-HD MA") name else name + ch
    }

    /** "1,8 TB" / "640 GB". */
    fun bytes(b: Long): String {
        val gb = b / 1_000_000_000.0
        val l = nl.haidonovan.haimedia.i18n.I18n.locale
        return when {
            gb >= 1000 -> String.format(l, "%.1f TB", gb / 1000)
            gb >= 10 -> String.format(l, "%.0f GB", gb)
            gb >= 1 -> String.format(l, "%.1f GB", gb)
            else -> String.format(l, "%.0f MB", b / 1_000_000.0)   // single episodes / small movies (clean-up list)
        }
    }

    /** "Dune verwijderd · 22 GB vrijgemaakt"; zonder grootte alleen dat het weg is. */
    fun deletedText(name: String, bytes: Long): String =
        tr("$name verwijderd", "$name deleted") + if (bytes > 0) tr(" · ${bytes(bytes)} vrijgemaakt", " · ${bytes(bytes)} freed") else ""

    /** Is [candidate] een hogere versie dan [installed]? ("1.10.0.0" > "1.9.2.0") */
    fun newer(candidate: String, installed: String): Boolean {
        val a = candidate.split('.').map { it.toIntOrNull() ?: 0 }; val b = installed.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }; if (x != y) return x > y }
        return false
    }
}

/** A title (movie or show) as the clean-up list sees it. */
data class CleanupTitle(val id: UUID, val name: String, val isSeries: Boolean, val year: Int?, val added: LocalDateTime?)

/**
 * One watch: [titleId] = the movie, or the show an episode belongs to (then [season] = its season number); [at] = when.
 * [fromHistory] = a real play session from Playback Reporting ([plays] times), otherwise Jellyfin's last-played date.
 */
data class CleanupWatch(
    val titleId: UUID, val user: String, val at: LocalDateTime,
    val season: Int? = null, val plays: Int = 0, val fromHistory: Boolean = false,
)

/** A season of a show in the clean-up list: when anyone last watched one of its episodes (null = never). */
data class SeasonUsage(val number: Int, val id: UUID?, val lastWatched: LocalDateTime?, val lastBy: String?)

data class CleanupRow(
    val title: CleanupTitle, val lastWatched: LocalDateTime?, val lastBy: String?,
    /** Real play sessions in the history (0 without Playback Reporting). */
    val plays: Int = 0,
    /** The last watch comes from the play history (not just Jellyfin's last-played date). */
    val fromHistory: Boolean = false,
    /** Shows: per season, oldest first by number. */
    val seasons: List<SeasonUsage> = emptyList(),
)

data class Cleanup(
    /** Nobody ever started it: added longest ago first. */
    val never: List<CleanupRow>,
    /** Watched, but longest ago (by anyone) first. */
    val stale: List<CleanupRow>,
    /** Playback Reporting's history was included. */
    val withHistory: Boolean = false,
)

/** Admin → Library → Clean up: what nobody watches (candidates to delete). Pure, tested in AdminModelTest. */
object AdminCleanup {
    /**
     * [watches]: every title anyone played or started, from both sources (also partly watched: a movie someone is
     * halfway through is not a candidate); the most recent one counts. A show counts as watched when any of its
     * episodes was. [seasons]: per show, its seasons (number + season id). Titles added within [graceDays] are left out
     * of "never watched" (just added, nobody had the chance yet).
     */
    fun build(
        titles: List<CleanupTitle>, watches: List<CleanupWatch>, now: LocalDateTime,
        seasons: Map<UUID, List<Pair<Int, UUID>>> = emptyMap(), withHistory: Boolean = false, graceDays: Long = 30,
    ): Cleanup {
        val last = HashMap<UUID, CleanupWatch>()
        val plays = HashMap<UUID, Int>()
        val lastSeason = HashMap<Pair<UUID, Int>, CleanupWatch>()
        for (w in watches) {
            val cur = last[w.titleId]; if (cur == null || w.at.isAfter(cur.at)) last[w.titleId] = w
            if (w.fromHistory) plays[w.titleId] = (plays[w.titleId] ?: 0) + w.plays
            if (w.season != null) { val k = w.titleId to w.season; val c = lastSeason[k]; if (c == null || w.at.isAfter(c.at)) lastSeason[k] = w }
        }
        fun seasonsOf(t: CleanupTitle) = if (!t.isSeries) emptyList() else (seasons[t.id] ?: emptyList()).sortedBy { it.first }
            .map { (n, id) -> lastSeason[t.id to n].let { w -> SeasonUsage(n, id, w?.at, w?.user) } }
        val never = titles.filter { it.id !in last && (it.added == null || it.added.isBefore(now.minusDays(graceDays))) }
            .sortedWith(compareBy<CleanupTitle, LocalDateTime?>(nullsFirst()) { it.added }.thenBy { it.name.lowercase() })
            .map { CleanupRow(it, null, null, seasons = seasonsOf(it)) }
        val stale = titles.mapNotNull { t -> last[t.id]?.let { CleanupRow(t, it.at, it.user, plays[t.id] ?: 0, it.fromHistory, seasonsOf(t)) } }
            .sortedBy { it.lastWatched }
        return Cleanup(never, stale, withHistory)
    }

    /**
     * Playback Reporting's custom-query answer ({"colums": [...], "results": [[...]]}, values as text) → rows of
     * (item id, user name, last played, plays). Unknown or broken rows are skipped.
     */
    fun parseHistory(columns: List<String>, rows: List<List<String?>>): List<Triple<UUID, String, Pair<LocalDateTime, Int>>> {
        val iId = columns.indexOfFirst { it.equals("ItemId", true) }
        val iUser = columns.indexOfFirst { it.equals("UserName", true) || it.equals("UserId", true) }
        val iLast = columns.indexOfFirst { it.equals("LastPlayed", true) }
        val iPlays = columns.indexOfFirst { it.equals("Plays", true) }
        if (iId < 0 || iLast < 0) return emptyList()
        return rows.mapNotNull { r ->
            val id = r.getOrNull(iId)?.let(::uuidOf) ?: return@mapNotNull null
            val at = r.getOrNull(iLast)?.let(::dateOf) ?: return@mapNotNull null
            Triple(id, r.getOrNull(iUser).orEmpty(), at to (r.getOrNull(iPlays)?.toIntOrNull() ?: 1))
        }
    }

    /** "e4ba1bc2…" (32 hex, no dashes) or a normal UUID. */
    fun uuidOf(s: String): UUID? = runCatching {
        val h = s.trim().replace("-", "")
        if (h.length != 32) null else UUID.fromString("${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}")
    }.getOrNull()

    /** "2026-12-01 00:54:01.7084862" (server local time, as Playback Reporting stores it). */
    fun dateOf(s: String): LocalDateTime? = runCatching {
        val t = s.trim().replace(' ', 'T')
        val main = t.substringBefore('.')
        LocalDateTime.parse(main)
    }.getOrNull()
}
