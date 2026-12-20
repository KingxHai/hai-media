package nl.haidonovan.haimedia.player.osd

import nl.haidonovan.haimedia.i18n.tr

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

/** Tijdcodes en "eindigt om …" (puur, unit-getest). */
object TimeText {

    private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** 83_000 → "1:23", 3_723_000 → "1:02:03". Negatief krijgt een "−". */
    fun timecode(ms: Long, forceHours: Boolean = false): String {
        val neg = ms < 0
        val total = abs(ms) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        val body = if (h > 0 || forceHours) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        return if (neg) "−$body" else body
    }

    /** Resterende speeltijd in echte (klok)tijd bij deze snelheid. */
    fun remainingWallMs(durationMs: Long, positionMs: Long, speed: Float): Long {
        if (durationMs <= 0) return 0
        val left = (durationMs - positionMs).coerceAtLeast(0)
        val sp = if (speed <= 0f) 1f else speed
        return (left / sp).roundToLong()
    }

    /** Kloktijd waarop het afgelopen is. */
    fun endTime(nowMs: Long, durationMs: Long, positionMs: Long, speed: Float, zone: ZoneId = ZoneId.systemDefault()): LocalTime =
        Instant.ofEpochMilli(nowMs + remainingWallMs(durationMs, positionMs, speed)).atZone(zone).toLocalTime()

    fun clock(t: LocalTime): String = t.format(HHMM)

    /** "eindigt om 22:07", of null zonder bekende duur. */
    fun endsAtLabel(nowMs: Long, durationMs: Long, positionMs: Long, speed: Float, zone: ZoneId = ZoneId.systemDefault()): String? =
        if (durationMs <= 0) null else tr("eindigt om ", "ends at ") + clock(endTime(nowMs, durationMs, positionMs, speed, zone))

    /** "nog 24 min" / "nog 1 u 05" / "nog 40 s". */
    fun remainingLabel(durationMs: Long, positionMs: Long, speed: Float = 1f): String {
        val left = remainingWallMs(durationMs, positionMs, speed) / 1000
        return when {
            left < 60 -> tr("nog $left s", "$left s left")
            left < 3600 -> tr("nog ${(left + 30) / 60} min", "${(left + 30) / 60} min left")
            else -> {
                val mins = (left + 30) / 60
                tr("nog ${mins / 60} u %02d", "${mins / 60} h %02d left").format(mins % 60)
            }
        }
    }
}
