package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.Rounding
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** ADR 0034 section 23.2: what the day has. `FULL` = it has a lowest, `PART` = a line point but no lowest, `NONE` = no line point. */
enum class WeekMeasured { FULL, PART, NONE }

/** ADR 0034 section 23.4: the four series of the twelve weeks, in this order. */
enum class WeekSeriesKey { BODY, FEELING, MIND, LOWEST }

/** Limits of the looking back (ADR 0034 section 23). */
object EnergyWeekRules {
    /** The page shows this many days, `end - 6 ... end`. */
    const val DAYS = 7L

    /** The twelve weeks, `end - 83 ... end`. */
    const val WEEK_DAYS = 84L

    /** Three blocks of 28 days. */
    const val BLOCK_DAYS = 28L
    const val BLOCKS = 3

    /** A block with fewer days of a series has no mean. */
    const val MIN_DAYS_IN_BLOCK = 5

    /** `end` may be `today - 92`, the 7 days past 85 are for a page that was open over midnight. */
    const val END_BACK_DAYS = 92L

    /** `earlier` is offered at or after `today - 85`. */
    const val EARLIEST_BACK_DAYS = 85L
}

/** One day of the page (section 23.2 and 23.3). [scores] is null when no part has a score. Health data: redacted in [toString]. */
class WeekDay(
    val date: LocalDate,
    /** The midnights of [date] in the sync zone: a day of 23 or 25 hours has its true length (section 23.2). */
    val start: Instant,
    val end: Instant,
    val measured: WeekMeasured,
    val lowest: CurvePoint?,
    val line: EnergyLine,
    val moments: List<EnergyMoment>,
    val scores: Map<Battery, Int?>?,
    val overLimit: Boolean?,
) {
    override fun toString(): String = "WeekDay(redacted)"
}

/** One day with a value of a series of the twelve weeks. */
class WeekValue(val date: LocalDate, val value: Int) {
    override fun toString(): String = "WeekValue(redacted)"
}

/** One series of the twelve weeks: the days that have a value, oldest first, and the mean of each of the three blocks (null with fewer than 5 days). */
class WeekSeries(val key: WeekSeriesKey, val days: List<WeekValue>, val averages: List<Int?>) {
    override fun toString(): String = "WeekSeries(redacted)"
}

/** The twelve weeks: `from` to `to`, the first day of each block, and the four series. */
class WeekWeeks(val from: LocalDate, val to: LocalDate, val blocks: List<LocalDate>, val series: List<WeekSeries>) {
    override fun toString(): String = "WeekWeeks(redacted)"
}

/** Everything [EnergyWeek.of] needs, read once over `end - 83 ... end`. Without a connected Garmin the caller passes empty [report] and [own]. */
class WeekInput(
    val end: LocalDate,
    val today: LocalDate,
    val zone: ZoneId,
    val threshold: Int,
    val report: List<CurvePoint>,
    val own: List<CurvePoint>,
    val moments: List<EnergyMoment>,
    val checks: List<FatigueCheck>,
    val batteryDays: Map<LocalDate, StoredBatteryDay>,
    val ownCategories: List<OwnCategory>,
) {
    override fun toString(): String = "WeekInput(redacted)"
}

/**
 * ADR 0034 section 23 (pure): the seven days and twelve weeks of Energie up to [to]. The line of a day is the display series of section 3.6 ([DayLines]);
 * its lowest is the lowest point from 08:00 up to the next midnight, only on a day that passes the coverage rule ([DayLowest.covered]); the scores are
 * [BatteryDay.of]. The server compares nothing and says nothing about up or down. Health data: redacted in [toString].
 */
class EnergyWeek(
    val from: LocalDate,
    val to: LocalDate,
    val earlier: LocalDate?,
    val later: LocalDate?,
    val threshold: Int,
    val days: List<WeekDay>,
    val ownCategories: List<OwnCategory>,
    val weeks: WeekWeeks,
) {
    override fun toString(): String = "EnergyWeek(redacted)"

    companion object {
        fun of(input: WeekInput): EnergyWeek {
            val end = input.end
            val zone = input.zone
            val first = end.minusDays(EnergyWeekRules.WEEK_DAYS - 1)
            val cutAt = input.today.atStartOfDay(zone).toInstant()
            val lines = DayLines.of(input.report, input.own, input.today, cutAt, zone)
            val momentsByDate = input.moments.groupBy { it.localDate }
            val checkByDate = input.checks.associateBy { it.date }

            val all = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.map { date ->
                val line = lines.lineOf(date)
                val lowest = lowestOf(line, date, zone)
                val battery = input.batteryDays[date]?.let { BatteryDay.of(date, it, editable = false) }
                val scores = battery?.scores?.takeIf { s -> s.values.any { it != null } }
                // the battery day's own answer wins where that row exists, also when it is empty there; else the old check (ADR 0035 section 6.1)
                val overLimit = if (battery != null) battery.overLimit else checkByDate[date]?.overLimit
                WeekDay(
                    date = date,
                    start = date.atStartOfDay(zone).toInstant(),
                    end = date.plusDays(1).atStartOfDay(zone).toInstant(),
                    measured = when {
                        lowest != null -> WeekMeasured.FULL
                        line.line.isNotEmpty() -> WeekMeasured.PART
                        else -> WeekMeasured.NONE
                    },
                    lowest = lowest,
                    line = line,
                    moments = momentsByDate[date].orEmpty(),
                    scores = scores,
                    overLimit = overLimit,
                )
            }.toList()

            val shown = all.takeLast(EnergyWeekRules.DAYS.toInt())
            val used = shown.flatMap { d -> d.moments.mapNotNull { it.ownCategory } }.toSet()
            return EnergyWeek(
                from = end.minusDays(EnergyWeekRules.DAYS - 1),
                to = end,
                earlier = earlier(input, all),
                later = if (end >= input.today.minusDays(1)) null else minOf(end.plusDays(EnergyWeekRules.DAYS), input.today.minusDays(1)),
                threshold = input.threshold,
                days = shown,
                ownCategories = input.ownCategories.filter { it.id in used }.sortedBy { it.id },
                weeks = weeks(first, end, all),
            )
        }

        /** Section 23.2: the lowest point of the display series from 08:00 up to the next midnight; the earliest of equal ones; only on a covered day. */
        private fun lowestOf(line: EnergyLine, date: LocalDate, zone: ZoneId): CurvePoint? {
            if (DayLowest.covered(line.line, date, zone) == null) return null
            return DayLowest.shownOf(line.points, date, zone)
        }

        /** Section 23.5: `end - 7` when it is at or after `today - 85` and there is something in `end - 83 ... end - 7`. */
        private fun earlier(input: WeekInput, all: List<WeekDay>): LocalDate? {
            val candidate = input.end.minusDays(EnergyWeekRules.DAYS)
            if (candidate.isBefore(input.today.minusDays(EnergyWeekRules.EARLIEST_BACK_DAYS))) return null
            val something = all.any { d ->
                !d.date.isAfter(candidate) &&
                    (d.line.line.isNotEmpty() || d.moments.isNotEmpty() || d.scores != null || d.overLimit != null)
            }
            return candidate.takeIf { something }
        }

        private fun weeks(first: LocalDate, end: LocalDate, all: List<WeekDay>): WeekWeeks {
            val blocks = (0 until EnergyWeekRules.BLOCKS).map { first.plusDays(it * EnergyWeekRules.BLOCK_DAYS) }
            val series = WeekSeriesKey.entries.map { key ->
                val values = all.mapNotNull { d ->
                    val value = when (key) {
                        WeekSeriesKey.LOWEST -> d.lowest?.level
                        else -> d.scores?.get(Battery.valueOf(key.name))
                    }
                    value?.let { WeekValue(d.date, it) }
                }
                val averages = blocks.map { start ->
                    mean(values.filter { ChronoUnit.DAYS.between(start, it.date) in 0 until EnergyWeekRules.BLOCK_DAYS }.map { it.value })
                }
                WeekSeries(key, values, averages)
            }
            return WeekWeeks(first, end, blocks, series)
        }

        /** The mean rounded half up; null with fewer than 5 days. */
        private fun mean(values: List<Int>): Int? {
            if (values.size < EnergyWeekRules.MIN_DAYS_IN_BLOCK) return null
            return Rounding.roundToInt(BigDecimal(values.sum()).divide(BigDecimal(values.size), 6, RoundingMode.HALF_UP))
        }
    }
}
