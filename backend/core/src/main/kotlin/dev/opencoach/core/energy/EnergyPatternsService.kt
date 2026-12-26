package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.MetricSeries
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.model.UserId
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergySettingsRepository
import dev.opencoach.core.effect.port.InsightsQueries
import dev.opencoach.core.journal.port.JournalEntryQueries
import dev.opencoach.core.journal.port.JournalQueries
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** `GET /api/energy/patterns` (ADR 0034 section 9): without the current consent nothing else was read. */
sealed interface EnergyPatternsResult {
    data object ConsentMissing : EnergyPatternsResult

    class Ok(val patterns: EnergyPatterns) : EnergyPatternsResult {
        override fun toString(): String = "EnergyPatternsResult.Ok(redacted)"
    }
}

/**
 * ADR 0034 section 10.2 and 10.3: "what goes with what", assembled from the person's own data. One `today` and one `now` per request. Reads in a fixed
 * number of queries (the days are never read one by one): the moments of the 56 days, the own categories, the checks, the Garmin report points and own
 * samples, the daily series, the Body Battery events, the activities and the journal. The arithmetic is [EnergyPatterns.of] on top of the ADR 0010 engine.
 */
class EnergyPatternsService(
    private val settings: EnergySettingsRepository,
    private val queries: EnergyQueries,
    private val journal: JournalEntryQueries,
    private val journalQueries: JournalQueries,
    private val sessions: InsightsQueries,
    private val inputs: DashboardInputs,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    fun patterns(userId: UserId): EnergyPatternsResult {
        val stored = settings.find(userId)
        if (stored == null || stored.consent != ConsentState.CURRENT) return EnergyPatternsResult.ConsentMissing

        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        val from = today.minusDays(EnergyInsightRules.LIKE_TODAY_DAYS - 1)
        val seriesFrom = from.minusDays(EnergyInsightRules.BASELINE_DAYS)

        val report = queries.reportPoints(userId, seriesFrom.atStartOfDay(zone).toInstant(), today.plusDays(1).atStartOfDay(zone).toInstant())
        val own = queries.ownSamples(userId, seriesFrom, today)
        val lines = DayLines.of(report, own, today, now, zone)

        val moments = queries.momentsBetween(userId, from, today).map { MomentWithEffect(it, MomentEffects.of(it, lines, zone)) }
        val checks = queries.checksBetween(userId, seriesFrom, today)
        val batteryDays = queries.batteryDaysBetween(userId, seriesFrom, today)
        val days = inputs.days(userId, DateRange(seriesFrom, today))
        val lowest = generateSequence(seriesFrom) { it.plusDays(1) }.takeWhile { it < today }
            .mapNotNull { day -> DayLowest.of(lines.lineOf(day).line, day, zone)?.let { day to it } }.toMap()

        val world = PatternsWorld(
            today = today,
            from = from,
            moments = moments,
            ownCategories = queries.allOwnCategories(userId),
            checkDates = checks.map { it.date }.toSet(),
            fatigue = checks.associate { it.date to it.level },
            overLimit = checks.mapNotNull { c -> c.overLimit?.let { c.date to if (it) 1 else 0 } }.toMap(),
            bodyBatteryAtWake = MetricSeries.bodyBatteryAtWake(days) { inputs.bodyBatterySamples(userId, it) },
            lowest = lowest,
            journal = journal.entriesIn(userId, from, today),
            garminEvents = journalQueries.bodyBatteryEvents(userId, from, today),
            workoutDates = sessions.sessions(userId).filter { it.typeKey != null }.map { it.startTime.atZone(zone).toLocalDate() }.toSet(),
            firstLoggingDay = queries.firstLoggingDay(userId),
            batteryDays = batteryDays.keys,
            // the score of the date, as the day view shows it (one rule: BatteryDay.of); a date with fewer than two answers of a part has no score of it
            batteryScores = Battery.entries.associateWith { part ->
                batteryDays.mapNotNull { (date, stored) -> BatteryDay.of(date, stored, editable = false).scores[part]?.let { date to it } }.toMap()
            },
            batteryOverLimit = batteryDays.mapNotNull { (date, stored) -> stored.overLimit?.let { date to if (it) 1 else 0 } }.toMap(),
        )
        return EnergyPatternsResult.Ok(EnergyPatterns.of(world))
    }
}

/**
 * ADR 0034 section 10.2 `LOWEST_SAME`: the day's lowest line level, only on a day with a line point at least every 2 hours between 08:00 and 20:00 local (a
 * point by 10:00, a point from 18:00, no gap over 2 hours between the points in the window). A day with a hole says nothing about its lowest.
 */
internal object DayLowest {
    private val OPEN: LocalTime = LocalTime.of(8, 0)
    private val CLOSE: LocalTime = LocalTime.of(20, 0)
    private val MAX_GAP: Duration = Duration.ofHours(2)

    fun of(line: List<CurvePoint>, day: LocalDate, zone: ZoneId): Int? = pointOf(line, day, zone)?.level

    /** The lowest point (the earliest of equal ones) under the same rule; also used by the morning outlook's `likeToday` (D15). */
    fun pointOf(line: List<CurvePoint>, day: LocalDate, zone: ZoneId): CurvePoint? {
        val open = day.atTime(OPEN).atZone(zone).toInstant()
        val close = day.atTime(CLOSE).atZone(zone).toInstant()
        val inWindow = line.filter { !it.at.isBefore(open) && !it.at.isAfter(close) }.sortedBy { it.at }
        if (inWindow.isEmpty()) return null
        if (Duration.between(open, inWindow.first().at) > MAX_GAP) return null
        if (Duration.between(inWindow.last().at, close) > MAX_GAP) return null
        if (inWindow.zipWithNext().any { (a, b) -> Duration.between(a.at, b.at) > MAX_GAP }) return null
        return inWindow.minWithOrNull(compareBy<CurvePoint>({ it.level }, { it.at })) // D15: the minimum inside 08:00-20:00, never the night tail
    }
}
