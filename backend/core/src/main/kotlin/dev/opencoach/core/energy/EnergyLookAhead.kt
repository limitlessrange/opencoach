package dev.opencoach.core.energy

import dev.opencoach.core.model.Percentiles
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * ADR 0034 section 22: when the person probably drops below their own limit today. [minute] is the local minute of the day of the time said (a multiple of
 * 30), or null for "within the hour" (no time). The web layer only formats it as `HH:mm`. Health data: [toString] says nothing of the value.
 */
data class LookAhead(val minute: Int?) {
    override fun toString(): String = "LookAhead(redacted)"
}

/**
 * ADR 0034 section 22.1 to 22.3 (pure). Every time is a local minute of the day (hour times 60 plus minute, seconds dropped), the request's `now` too. For
 * each of the 28 dates before today: `ref` = the last point of that day's line at or before the reading's minute and at most 60 minutes before it; the day
 * is used when it has a `ref` and passes the coverage rule of [DayLowest]; its crossing = the first point of its display series after the reading's minute
 * and up to 22:00 with `level + (point - ref) <= threshold`, none = later than every time. The median crossing (nearest rank, as section 6.1), rounded to
 * the half hour, is said, and only when all of the points of section 22.3 hold. Reads nothing but the earlier days of [lines].
 */
internal object EnergyLookAhead {
    const val MIN_DAYS = 14
    const val MAX_SPREAD_MINUTES = 120
    const val MAX_AHEAD_MINUTES = 240
    const val WITHIN_HOUR_MINUTES = 60
    const val REF_LOOKBACK_MINUTES = 60
    const val FIRST_NOW_MINUTE = 8 * 60
    const val LAST_MINUTE = 22 * 60
    private const val HALF_HOUR = 30
    private const val MINUTES_PER_HOUR = 60
    private const val NEVER = Int.MAX_VALUE

    /** [reading] is the newest point of today's line (not read from [lines]); [now] the request's one `now`. Null = nothing is said. */
    fun of(lines: DayLines, today: LocalDate, now: Instant, reading: NowReading, threshold: Int, zone: ZoneId): LookAhead? {
        if (reading.stale || reading.level <= threshold) return null
        val nowMinute = minuteOf(now, zone)
        if (nowMinute < FIRST_NOW_MINUTE || nowMinute >= LAST_MINUTE) return null
        val readingMinute = minuteOf(reading.at, zone)
        val usable = (1..EnergyDayRules.USUAL_DAYS).mapNotNull { back ->
            crossing(lines, today.minusDays(back.toLong()), readingMinute, reading.level, threshold, zone)
        }
        if (usable.size < MIN_DAYS) return null
        val crossings = usable.map { it.minute ?: NEVER }
        val p25 = Percentiles.nearestRank(crossings, 25)
        val p50 = Percentiles.nearestRank(crossings, 50)
        val p75 = Percentiles.nearestRank(crossings, 75)
        if (p75 == NEVER || p75 - p25 > MAX_SPREAD_MINUTES) return null
        val time = (p50 + HALF_HOUR / 2) / HALF_HOUR * HALF_HOUR // 15 minutes goes up
        val ahead = time - nowMinute
        return when {
            ahead < WITHIN_HOUR_MINUTES -> LookAhead(null)
            ahead <= MAX_AHEAD_MINUTES -> LookAhead(time)
            else -> null
        }
    }

    /** A used day; [minute] null = the day never gets there. */
    private class Crossing(val minute: Int?)

    /** Null = the day cannot be used (no `ref`, or a hole in its 08:00-20:00 coverage). */
    private fun crossing(lines: DayLines, day: LocalDate, readingMinute: Int, level: Int, threshold: Int, zone: ZoneId): Crossing? {
        val line = lines.lineOf(day)
        val ref = line.line.lastOrNull { val m = minuteOf(it.at, zone); m <= readingMinute && readingMinute - m <= REF_LOOKBACK_MINUTES } ?: return null
        if (DayLowest.covered(line.line, day, zone) == null) return null
        val hit = line.points.firstOrNull {
            val m = minuteOf(it.at, zone)
            m > readingMinute && m <= LAST_MINUTE && level + (it.level - ref.level) <= threshold
        }
        return Crossing(hit?.let { minuteOf(it.at, zone) })
    }

    private fun minuteOf(at: Instant, zone: ZoneId): Int = at.atZone(zone).let { it.hour * MINUTES_PER_HOUR + it.minute }
}
