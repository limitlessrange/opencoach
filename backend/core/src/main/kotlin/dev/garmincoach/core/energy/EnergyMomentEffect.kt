package dev.garmincoach.core.energy

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What one moment did to the line (ADR 0034 section 10.3). [usualDelta] and [extra] are null without [EnergyDayRules.USUAL_MIN_DAYS] usual days.
 * Health data: [toString] says nothing of the values.
 */
data class MomentEffect(val before: Int, val after: Int, val delta: Int, val usualDelta: Int?, val extra: Int?) {
    override fun toString(): String = "MomentEffect(redacted)"
}

/** The full-resolution lines of local dates, memoised: the same `EnergyCurve.build` rule as the day view, cut at the request's `now` for today. */
internal class DayLines(
    private val report: Map<LocalDate, List<CurvePoint>>,
    private val own: Map<LocalDate, List<CurvePoint>>,
    private val cutDate: LocalDate,
    private val cutAt: Instant,
    private val zone: ZoneId,
) {
    private val cache = HashMap<LocalDate, EnergyLine>()

    /** The line of one date; [cutDate] is cut at [cutAt], earlier dates run to their end. */
    fun lineOf(day: LocalDate): EnergyLine = cache.getOrPut(day) {
        val cut = if (day == cutDate) cutAt else day.plusDays(1).atStartOfDay(zone).toInstant()
        EnergyCurve.build(report[day].orEmpty(), own[day].orEmpty(), cut, zone)
    }

    companion object {
        fun of(report: List<CurvePoint>, own: List<CurvePoint>, cutDate: LocalDate, cutAt: Instant, zone: ZoneId) = DayLines(
            report.groupBy { LocalDate.ofInstant(it.at, zone) }, own.groupBy { LocalDate.ofInstant(it.at, zone) }, cutDate, cutAt, zone,
        )
    }
}

/**
 * ADR 0034 section 10.3 (pure). `before` = the last line point in `[at - 30 min, at]`, `after` = the last in `[end, end + 30 min]`, `end = at + minutes`
 * (60 when no duration). `usualDelta` = the median over the 28 previous days of the level change between the local times of the actual `before` and
 * `after` points (ADR 0034 D15; the section 6.1
 * "level at time" rule: the last point at most 60 minutes before the time), valid with at least 7 days. Body Battery drops through every day, so only the
 * difference from the usual drop (`extra`) says something.
 */
internal object MomentEffects {
    const val WINDOW_MINUTES = 30L
    const val DEFAULT_MINUTES = 60

    fun of(moment: EnergyMoment, lines: DayLines, zone: ZoneId): MomentEffect? {
        val length = Duration.ofMinutes((moment.minutes ?: DEFAULT_MINUTES).toLong())
        val end = moment.at.plus(length)
        val window = Duration.ofMinutes(WINDOW_MINUTES)
        val before = lastIn(lines, moment.at.minus(window), moment.at, zone) ?: return null
        val after = lastIn(lines, end, end.plus(window), zone) ?: return null
        val delta = after.level - before.level
        // ADR 0034 D15: the usual change between exactly the local times of the actual before and after points
        val usual = usualDelta(before.at, Duration.between(before.at, after.at), lines, zone)
        return MomentEffect(before.level, after.level, delta, usual, usual?.let { delta - it })
    }

    private fun usualDelta(at: Instant, length: Duration, lines: DayLines, zone: ZoneId): Int? {
        val local = at.atZone(zone)
        val changes = (1..EnergyDayRules.USUAL_DAYS).mapNotNull { back ->
            val reference = local.toLocalDate().minusDays(back.toLong()).atTime(local.toLocalTime()).atZone(zone).toInstant()
            val from = levelAt(lines, reference, zone) ?: return@mapNotNull null
            val to = levelAt(lines, reference.plus(length), zone) ?: return@mapNotNull null
            to - from
        }
        return if (changes.size >= EnergyDayRules.USUAL_MIN_DAYS) EnergyMath.median(changes) else null
    }

    /** Section 6.1: the last point at or before [time], at most 60 minutes before it. */
    private fun levelAt(lines: DayLines, time: Instant, zone: ZoneId): Int? =
        lastIn(lines, time.minus(Duration.ofMinutes(EnergyDayRules.USUAL_LOOKBACK_MINUTES)), time, zone)?.level

    /** The last point of the lines with `from <= at <= to`; the window may span midnight. */
    private fun lastIn(lines: DayLines, from: Instant, to: Instant, zone: ZoneId): CurvePoint? {
        var day = LocalDate.ofInstant(from, zone)
        val last = LocalDate.ofInstant(to, zone)
        var found: CurvePoint? = null
        while (!day.isAfter(last)) {
            found = lines.lineOf(day).line.lastOrNull { !it.at.isBefore(from) && !it.at.isAfter(to) } ?: found
            day = day.plusDays(1)
        }
        return found
    }
}

internal object EnergyMath {
    /** The median of whole numbers; an even count takes the mean of the two middle values, rounded half up. */
    fun median(values: List<Int>): Int {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else Math.floorDiv(sorted[mid - 1] + sorted[mid] + 1, 2)
    }
}
