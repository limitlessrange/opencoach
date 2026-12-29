package dev.opencoach.core.energy

import dev.opencoach.core.dashboard.Dashboard
import dev.opencoach.core.dashboard.DashboardInputs
import dev.opencoach.core.dashboard.DashboardService
import dev.opencoach.core.dashboard.Metric
import dev.opencoach.core.dashboard.MetricSeries
import dev.opencoach.core.garmin.GarminMode
import dev.opencoach.core.garmin.GarminModes
import dev.opencoach.core.model.DateRange
import dev.opencoach.core.dashboard.EffectMetric
import dev.opencoach.core.journal.JournalMetric
import dev.opencoach.core.model.Percentiles
import dev.opencoach.core.model.UserId
import dev.opencoach.core.energy.port.EnergyQueries
import dev.opencoach.core.energy.port.EnergySettingsRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

/**
 * ADR 0034 section 6 (L3): assembles `GET /api/energy/day` from the stored data. One `today` and one `now` per request, both from the clock in the sync
 * zone. Own normal only: every comparison is against the person's own data (usual band, ADR 0004 baselines with the ADR 0008 margin rule).
 *
 * States, first match: `CONSENT_MISSING` (no current consent: the settings row is the only thing read), `NO_GARMIN` (mode is not CONNECTED: moments, check
 * and the answers, no curve, no rows), `NO_DATA_YET` (no line point on the date), `OK`. Acts as the user it is given (RLS). Logs nothing.
 */
class EnergyDayService(
    private val settings: EnergySettingsRepository,
    private val modes: GarminModes,
    private val queries: EnergyQueries,
    private val dashboard: DashboardService,
    private val inputs: DashboardInputs,
    private val questions: EnergyQuestionFinder,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    /**
     * [askForNew] is `questions=new` (section 20.4): only then are new questions looked for and stored. The questions are decided before anything the person
     * can write is read, so the moments and the settings of the answer are those the questions were decided on.
     *
     * @throws EnergyDayDateException [date] is before today minus 27 days or after today.
     */
    fun day(userId: UserId, date: LocalDate?, askForNew: Boolean = false): EnergyDay {
        val now = clock.instant()
        val today = LocalDate.ofInstant(now, zone)
        val requested = date ?: today
        if (requested.isAfter(today) || requested.isBefore(today.minusDays(EnergyDayRules.HISTORY_DAYS))) throw EnergyDayDateException()

        val found = settings.find(userId)
        if (found == null || found.consent != ConsentState.CURRENT) return EnergyDay.ConsentMissing(requested, EnergyConsent.CURRENT_VERSION)

        val connected = modes.mode(userId) == GarminMode.CONNECTED
        val isToday = requested == today
        val points = if (connected) points(userId, requested) else null
        val asked = when {
            points == null || requested.isBefore(today.minusDays(1)) -> QuestionsRead.Read(found, null, emptyList())
            else -> questions.questions(userId, QuestionRequest(requested, today, now, askForNew, found, points.report, points.own))
        }
        if (asked !is QuestionsRead.Read) return EnergyDay.ConsentMissing(requested, EnergyConsent.CURRENT_VERSION)
        val stored = asked.settings

        val moments = asked.moments ?: queries.moments(userId, requested)
        val ownCategories = queries.ownCategoriesUsedOn(userId, requested)
        val check = queries.check(userId, requested)
        val batteries = batteries(userId, requested, today, check)
        val medication = stored.heartRateMedication
        val greyed = if (medication == true) GreyedRow.entries.toList() else emptyList()

        if (points == null) {
            return full(
                requested, EnergyDayState.NO_GARMIN, stored.threshold, moments, ownCategories, check, medication, greyed,
                now = null, usual = UsualBand(null, null, 0, false, null), wake = null, line = EMPTY_LINE, events = emptyList(), rows = DayRows.EMPTY,
                batteries = batteries,
            )
        }

        val history = DayLines.of(points.report, points.own, requested, if (isToday) now else endOfDay(requested), zone)
        val line = history.lineOf(requested)
        val reading = if (isToday) {
            line.now?.let {
                val age = maxOf(Duration.ZERO, Duration.between(it.at, now))
                NowReading(it.level, it.at, age.toMinutes(), age > Duration.ofMinutes(EnergyDayRules.STALE_AFTER_MINUTES))
            }
        } else {
            null
        }
        val usual = if (reading != null) usualBand(requested, reading, history) else UsualBand(null, null, 0, false, null)
        val day = dashboard.dashboard(userId, requested)
        val effects = moments.mapNotNull { m -> MomentEffects.of(m, history, zone)?.let { m.id to it } }.toMap()
        return full(
            requested, if (line.line.isEmpty()) EnergyDayState.NO_DATA_YET else EnergyDayState.OK, stored.threshold, moments, ownCategories, check, medication, greyed,
            now = reading, usual = usual, wake = wake(day), line = line, events = queries.garminEvents(userId, requested), rows = rows(day),
            outlook = outlook(userId, requested, medication, history), momentEffects = effects,
            lookAhead = reading?.let { EnergyLookAhead.of(history, today, now, it, stored.threshold, zone) },
            batteries = batteries, questions = asked.questions,
        )
    }

    /**
     * ADR 0035 section 5.3: present when the date has a day row; for today and yesterday also without one (the empty card), unless the date has an old
     * check (then the old answer stands alone); null for an older date without a day row. A day row is a day with an answer or an over-limit answer.
     */
    private fun batteries(userId: UserId, date: LocalDate, today: LocalDate, check: FatigueCheck?): BatteryDay? {
        val stored = queries.batteryDay(userId, date)
        val editable = date == today || date == today.minusDays(1)
        if (stored == null && (!editable || check != null)) return null
        return BatteryDay.of(date, stored, editable)
    }

    @Suppress("LongParameterList")
    private fun full(
        date: LocalDate,
        state: EnergyDayState,
        threshold: Int,
        moments: List<EnergyMoment>,
        ownCategories: List<OwnCategory>,
        check: FatigueCheck?,
        medication: Boolean?,
        greyed: List<GreyedRow>,
        now: NowReading?,
        usual: UsualBand,
        wake: WakeReading?,
        line: EnergyLine,
        events: List<GarminEnergyEvent>,
        rows: DayRows,
        outlook: Outlook? = null,
        momentEffects: Map<java.util.UUID, MomentEffect> = emptyMap(),
        lookAhead: LookAhead? = null,
        batteries: BatteryDay? = null,
        questions: List<StoredQuestion> = emptyList(),
    ) = EnergyDay.Full(
        date = date,
        state = state,
        consentVersion = EnergyConsent.CURRENT_VERSION,
        threshold = threshold,
        now = now,
        usual = usual,
        wake = wake,
        lowest = DayLowest.shownOf(line.points, date, zone),
        curveSource = line.source,
        curveFirstOwnAt = line.firstOwnAt,
        curve = line.points,
        moments = moments,
        ownCategories = ownCategories,
        garminEvents = events,
        check = check,
        rows = rows,
        heartRateMedication = medication,
        greyed = greyed,
        outlook = outlook,
        momentEffects = momentEffects,
        lookAhead = lookAhead,
        batteries = batteries,
        questions = questions,
    )

    private fun endOfDay(date: LocalDate): Instant = date.plusDays(1).atStartOfDay(zone).toInstant()

    private class Points(val report: List<CurvePoint>, val own: List<CurvePoint>)

    /** The report points and own samples of `[date - 56, date]` (one read each; the usual band looks 28 days back, "mornings like this" 56). */
    private fun points(userId: UserId, date: LocalDate): Points {
        val first = date.minusDays(EnergyInsightRules.LIKE_TODAY_DAYS)
        return Points(queries.reportPoints(userId, first.atStartOfDay(zone).toInstant(), endOfDay(date)), queries.ownSamples(userId, first, date))
    }

    /** Section 10.1: the outlook of [date] from the person's own baselines, with "mornings like this" over the 56 days before it. */
    private fun outlook(userId: UserId, date: LocalDate, medication: Boolean?, lines: DayLines): Outlook {
        val from = date.minusDays(EnergyInsightRules.LIKE_TODAY_DAYS + EnergyDayRules.USUAL_DAYS)
        val days = inputs.days(userId, DateRange(from, date))
        val series = OutlookSeries(days, MetricSeries.bodyBatteryAtWake(days) { inputs.bodyBatterySamples(userId, it) })
        val outlook = EnergyOutlook.of(series.inputs(date), medication)
        val level = outlook.level ?: return outlook
        val lowests = (1..EnergyInsightRules.LIKE_TODAY_DAYS).mapNotNull { back ->
            val day = date.minusDays(back)
            val past = EnergyOutlook.of(series.inputs(day), medication)
            if (past.level != level) return@mapNotNull null
            DayLowest.pointOf(lines.lineOf(day).line, day, zone) // D15: the same coverage rule and 08:00-20:00 window as LOWEST_SAME
        }
        if (lowests.size < EnergyInsightRules.LIKE_TODAY_MIN_DAYS) return outlook
        val minutes = lowests.map { it.at.atZone(zone).toLocalTime().let { t -> t.hour * MINUTES_PER_HOUR + t.minute } }
        val median = EnergyMath.median(minutes)
        val atMedian = "%02d:%02d".format(median / MINUTES_PER_HOUR, median % MINUTES_PER_HOUR)
        return outlook.copy(likeToday = LikeToday(lowests.size, EnergyMath.median(lowests.map { it.level }), atMedian))
    }

    /**
     * Section 6.1: for each of the 28 previous local dates, the level at the same local time as [reading] (the last point of that day's line at or
     * before it, at most 60 minutes before it). With at least 7 such days, low and high are the 25th and 75th percentile (nearest rank).
     */
    private fun usualBand(date: LocalDate, reading: NowReading, history: DayLines): UsualBand {
        val time: LocalTime = reading.at.atZone(zone).toLocalTime()
        val levels = (1..EnergyDayRules.USUAL_DAYS).mapNotNull { back ->
            val day = date.minusDays(back.toLong())
            val reference = day.atTime(time).atZone(zone).toInstant()
            val earliest = reference.minus(Duration.ofMinutes(EnergyDayRules.USUAL_LOOKBACK_MINUTES))
            history.lineOf(day).line.lastOrNull { !it.at.isAfter(reference) && !it.at.isBefore(earliest) }?.level
        }
        if (levels.size < EnergyDayRules.USUAL_MIN_DAYS) return UsualBand(null, null, levels.size, false, null)
        val low = Percentiles.nearestRank(levels, 25)
        val high = Percentiles.nearestRank(levels, 75)
        val comparison = when {
            reading.level < low -> EnergyComparison.BELOW
            reading.level > high -> EnergyComparison.ABOVE
            else -> EnergyComparison.WITHIN
        }
        return UsualBand(low, high, levels.size, true, comparison)
    }

    /** ADR 0004 section 1 value and `baseline28d`, judged by the ADR 0008 section 1 margin (28-day SD, else the fixed 5). */
    private fun wake(day: Dashboard): WakeReading? {
        val metric = day.bodyBattery.atWake
        val level = metric.value ?: return null
        val mean = metric.baseline28d.mean
        val comparison = mean?.let { judge(level - it, margin(metric, EffectMetric.BODY_BATTERY_AT_WAKE.fallbackMargin)) }
        return WakeReading(level, mean, metric.baseline28d.sampleDays, comparison)
    }

    private fun rows(day: Dashboard): DayRows {
        val sleep = day.sleep.duration
        return DayRows(
            sleepMinutes = sleep.value?.let { Math.round(it / SECONDS_PER_MINUTE).toInt() },
            sleep = compare(sleep, EffectMetric.SLEEP_DURATION.fallbackMargin),
            restingHr = day.restingHeartRate.value,
            restingHrCmp = compare(day.restingHeartRate, EffectMetric.RESTING_HR.fallbackMargin),
            hrv = day.hrv.lastNight.value,
            hrvCmp = compare(day.hrv.lastNight, EffectMetric.HRV.fallbackMargin),
            stressAvg = day.stress.average.value,
            stress = compare(day.stress.average, JournalMetric.DAY_STRESS.fallbackMargin),
        )
    }

    /** The value against the 7-day baseline (ADR 0004 R4 delta) in units of the margin: the rule of the dashboard verdicts, without good or bad. */
    private fun compare(metric: Metric, fallback: Double): EnergyComparison? {
        val delta = metric.deltaVs7d
        if (metric.value == null || delta == null || !metric.baseline7d.valid) return null
        return judge(delta, margin(metric, fallback))
    }

    private fun margin(metric: Metric, fallback: Double): Double = metric.baseline28d.sd?.takeIf { it > 0.0 } ?: fallback

    private fun judge(delta: Double, margin: Double): EnergyComparison = when {
        abs(delta) < margin -> EnergyComparison.WITHIN
        delta > 0 -> EnergyComparison.ABOVE
        else -> EnergyComparison.BELOW
    }

    private companion object {
        val EMPTY_LINE = EnergyLine(null, emptyList(), emptyList(), null)
        const val SECONDS_PER_MINUTE = 60.0
        const val MINUTES_PER_HOUR = 60
    }
}
