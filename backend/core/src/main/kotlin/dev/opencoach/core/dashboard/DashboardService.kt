package dev.opencoach.core.dashboard

import dev.opencoach.core.model.UserId
import dev.opencoach.core.dashboard.FactorEval.Missing
import dev.opencoach.core.dashboard.FactorEval.Present
import dev.opencoach.core.insights.EffectMetric
import dev.opencoach.core.model.DateRange
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Assembles the ADR 0004 dashboard for one date from the stored inputs. Pure arithmetic: the date is given. */
class DashboardService(private val inputs: DashboardInputs) {

    fun dashboard(userId: UserId, date: LocalDate): Dashboard = compute(date, Snapshot(userId, date, date))

    /** [dashboard] plus the ADR 0011 section 2 trends, which need a 180-day read; only Day details asks for them. */
    fun dashboardWithTrends(userId: UserId, date: LocalDate): Dashboard {
        val base = dashboard(userId, date)
        val days = inputs.days(userId, DateRange(date.minusDays(Trends.LONG_DAYS - 1L), date))
        val wake = MetricSeries.bodyBatteryAtWake(days) { from, to -> inputs.bodyBatterySamples(userId, from, to) }
        val series = mapOf(
            EffectMetric.RESTING_HR to MetricSeries.series(days) { it.restingHeartRate },
            EffectMetric.HRV to MetricSeries.series(days) { it.hrvLastNight },
            EffectMetric.SLEEP_SCORE to MetricSeries.series(days) { it.sleepScore },
            EffectMetric.SLEEP_DURATION to MetricSeries.series(days) { it.sleepSeconds },
            EffectMetric.BODY_BATTERY_AT_WAKE to wake,
        )
        return base.copy(trends = Trends.of(date, series))
    }

    /**
     * The dashboards of [dates], keyed by date, from ONE read of each input over `[min - 28, max]` instead of five per
     * date. Every number equals [dashboard] of that date: each date only looks at its own window inside the snapshot.
     * Dates further than 28 days apart get a read of their own: a year between two dates is never read for nothing (the
     * Body Battery samples are hundreds a day).
     */
    fun dashboards(userId: UserId, dates: Collection<LocalDate>): Map<LocalDate, Dashboard> =
        dashboards(userId, dates, inputs.firstStoredDay(userId))

    /** As above with the first stored day the caller already read (one statement less; ADR 0020 reads it for its own rules). */
    fun dashboards(userId: UserId, dates: Collection<LocalDate>, firstStoredDay: LocalDate?): Map<LocalDate, Dashboard> {
        if (dates.isEmpty()) return emptyMap()
        val lastSyncedAt = inputs.lastSyncedAt(userId)
        val computed = runs(dates).flatMap { run ->
            val snapshot = Snapshot(userId, run.first(), run.last(), firstStoredDay, lastSyncedAt)
            run.map { it to compute(it, snapshot) }
        }.toMap()
        return dates.distinct().associateWith { computed.getValue(it) }
    }

    /** [dates] without doubles, oldest first, split where the 28 days before a date no longer reach the date before it. */
    private fun runs(dates: Collection<LocalDate>): List<List<LocalDate>> {
        val runs = mutableListOf<MutableList<LocalDate>>()
        for (date in dates.toSortedSet()) {
            val run = runs.lastOrNull()
            if (run == null || date.minusDays(BASELINE_SPAN_DAYS).isAfter(run.last())) runs += mutableListOf(date) else run += date
        }
        return runs
    }

    /**
     * The stored inputs every date in `[first, last]` needs, read once. Body Battery at wake is per day (each day's own
     * wake window), the series are maps by date and [Baselines] only reads its own window, so a wider snapshot never
     * changes a date's numbers.
     */
    private inner class Snapshot(
        userId: UserId,
        first: LocalDate,
        last: LocalDate,
        val firstStoredDay: LocalDate? = inputs.firstStoredDay(userId),
        val lastSyncedAt: Instant? = inputs.lastSyncedAt(userId),
    ) {
        val days: Map<LocalDate, DayInputs> =
            inputs.days(userId, DateRange(first.minusDays(BASELINE_SPAN_DAYS), last)).associateBy { it.date }
        val wake: Map<LocalDate, Int> =
            MetricSeries.bodyBatteryAtWake(days.values) { from, to -> inputs.bodyBatterySamples(userId, from, to) }
        val loads: Map<LocalDate, Double> = inputs.dailyTrainingLoad(userId, DateRange(first.minusDays(LOAD_SPAN_DAYS), last))
        val restingHeartRate = MetricSeries.series(days.values) { it.restingHeartRate }
        val sleepScore = MetricSeries.series(days.values) { it.sleepScore }
        val sleepSeconds = MetricSeries.series(days.values) { it.sleepSeconds }
        val hrvLastNight = MetricSeries.series(days.values) { it.hrvLastNight }
        val stressAvg = MetricSeries.series(days.values) { it.stressAvg }
        val steps = MetricSeries.series(days.values) { it.steps }
        val intensity = MetricSeries.series(days.values) { intensityTotal(it) }
    }

    private fun compute(date: LocalDate, s: Snapshot): Dashboard {
        val today = s.days[date]
        val rhr = metric(date, s.restingHeartRate)
        val load = load(date, s)
        val sleepScore = metric(date, s.sleepScore)
        val hrvMetric = metric(date, s.hrvLastNight)
        val wakeMetric = metric(date, s.wake)
        val hrvBand = HrvBand(today?.hrvLowUpper, today?.hrvBalancedLow, today?.hrvBalancedUpper)

        val readiness = ReadinessModel.assess(
            mapOf(
                FactorKey.SLEEP to sleepEval(today),
                FactorKey.HRV to hrvEval(today),
                FactorKey.RESTING_HR to restingHrEval(today, rhr.baseline7d),
                FactorKey.BODY_BATTERY to s.wake[date]?.let { Present(it.toDouble(), null, it.toDouble()) },
                FactorKey.LOAD to loadEval(load),
            ).mapValues { it.value ?: Missing(MissingReason.NO_DATA) },
        )

        return Dashboard(
            date = date,
            lastSyncedAt = s.lastSyncedAt,
            readiness = readiness,
            sleep = SleepSection(
                score = sleepScore.metric,
                duration = metric(date, s.sleepSeconds).metric,
                qualifier = today?.sleepQualifier,
                stages = SleepStages(today?.deepSleepSeconds, today?.lightSleepSeconds, today?.remSleepSeconds, today?.awakeSleepSeconds),
                needMinutes = SleepNeed(today?.sleepNeedMinutes, today?.sleepNeedBaselineMinutes),
                feedback = sleepFeedback(today),
            ),
            hrv = HrvSection(
                lastNight = hrvMetric.metric,
                weeklyAvg = today?.hrvWeeklyAvg,
                status = today?.hrvStatus,
                band = hrvBand,
            ),
            bodyBattery = BodyBatterySection(
                atWake = wakeMetric.metric,
                charged = today?.bodyBatteryCharged,
                drained = today?.bodyBatteryDrained,
                highest = today?.bodyBatteryHighest,
                lowest = today?.bodyBatteryLowest,
            ),
            restingHeartRate = rhr.metric,
            stress = StressSection(
                average = metric(date, s.stressAvg).metric,
                max = today?.stressMax,
                durations = StressDurations(
                    today?.stressRestSeconds, today?.stressLowSeconds, today?.stressMediumSeconds, today?.stressHighSeconds,
                ),
            ),
            activity = ActivitySection(
                steps = metric(date, s.steps).metric,
                stepGoal = today?.stepGoal,
                intensityMinutes = metric(date, s.intensity).metric,
                intensityMinutesBreakdown = IntensityBreakdown(
                    today?.intensityMinutesModerate, today?.intensityMinutesVigorous, today?.intensityMinutesGoal,
                ),
            ),
            load = load.output,
            ranges = listOf(
                KeyedRange(FactorKey.SLEEP, Ranges.sd28(sleepScore.metric)),
                KeyedRange(FactorKey.HRV, Ranges.hrv(hrvMetric.metric, hrvBand)),
                KeyedRange(FactorKey.RESTING_HR, Ranges.sd28(rhr.metric)),
                KeyedRange(FactorKey.BODY_BATTERY, Ranges.sd28(wakeMetric.metric)),
                KeyedRange(
                    FactorKey.LOAD,
                    Ranges.load(load.output.ratio, load.enoughHistory, s.firstStoredDay?.let { ChronoUnit.DAYS.between(it, date) }),
                ),
            ),
        )
    }

    /** ADR 0011 section 4: NONE and INVALID mean "nothing to say"; both null means no feedback object. */
    private fun sleepFeedback(d: DayInputs?): SleepFeedback? {
        val score = d?.sleepScoreFeedback?.takeUnless { it == "NONE" || it == "INVALID" }
        val insight = d?.sleepScoreInsight?.takeUnless { it == "NONE" || it == "INVALID" }
        return if (score == null && insight == null) null else SleepFeedback(score, insight)
    }

    private class Computed(val metric: Metric, val baseline7d: ExactBaseline)

    private fun metric(date: LocalDate, series: Map<LocalDate, Int>): Computed {
        val stats = MetricSeries.stats(series, date)
        val delta = stats.delta?.let { Rounding.round(it, 1) }
        val last7 = (6L downTo 0L).map { DailyValue(date.minusDays(it), series[date.minusDays(it)]) }
        return Computed(Metric(stats.value, stats.baseline7d.toBaseline(), stats.baseline28d.toBaseline(), delta, last7), stats.baseline7d)
    }

    /** Intensity total = moderate + 2 x vigorous; null when either part is null (R8). */
    private fun intensityTotal(d: DayInputs): Int? {
        val moderate = d.intensityMinutesModerate ?: return null
        val vigorous = d.intensityMinutesVigorous ?: return null
        return moderate + 2 * vigorous
    }

    private class LoadResult(val output: Load, val ratio: Double?, val enoughHistory: Boolean)

    private fun load(date: LocalDate, s: Snapshot): LoadResult {
        val loads = s.loads
        val acute = loads.filterKeys { !it.isBefore(date.minusDays(6)) && !it.isAfter(date) }.values.sum()
        val chronicWeekly = loads.filterKeys { !it.isBefore(date.minusDays(27)) && !it.isAfter(date) }.values.sum() / 4.0
        val first = s.firstStoredDay
        val enoughHistory = first != null && ChronoUnit.DAYS.between(first, date) >= ReadinessModel.MIN_LOAD_HISTORY_DAYS
        val ratio = if (enoughHistory && chronicWeekly > 0.0) acute / chronicWeekly else null
        val output = Load(Rounding.round(acute, 1), Rounding.round(chronicWeekly, 1), ratio?.let { Rounding.round(it, 2) })
        return LoadResult(output, ratio, enoughHistory)
    }

    private fun sleepEval(d: DayInputs?): FactorEval? =
        d?.sleepScore?.let { Present(it.toDouble(), null, it.toDouble()) }

    private fun hrvEval(d: DayInputs?): FactorEval? {
        val x = d?.hrvLastNight ?: return null
        val low = d.hrvLowUpper
        val balanced = d.hrvBalancedLow
        val upper = d.hrvBalancedUpper
        if (low == null || balanced == null || upper == null || low <= 0 || low >= balanced) {
            return Missing(MissingReason.BASELINE_NOT_READY)
        }
        return Present(x.toDouble(), FactorReference.Hrv(low, balanced, upper), ReadinessModel.hrvSubScore(x, low, balanced))
    }

    private fun restingHrEval(d: DayInputs?, baseline: ExactBaseline): FactorEval? {
        val value = d?.restingHeartRate ?: return null
        val mean = baseline.mean ?: return Missing(MissingReason.BASELINE_NOT_READY)
        return Present(value.toDouble(), FactorReference.RestingHr(Rounding.round(mean, 1)), ReadinessModel.restingHrSubScore(value, mean))
    }

    /** R6 order: not enough history, then a zero chronic load, then the ratio. */
    private fun loadEval(load: LoadResult): FactorEval {
        if (!load.enoughHistory) return Missing(MissingReason.NOT_ENOUGH_HISTORY)
        val ratio = load.ratio ?: return Missing(MissingReason.NO_DATA)
        val reference = FactorReference.LoadRatio(load.output.acute7d, load.output.chronic28dWeekly, ReadinessModel.SAFE_LOAD_MAX)
        return Present(Rounding.round(ratio, 2), reference, ReadinessModel.loadSubScore(ratio))
    }

    private companion object {
        const val BASELINE_SPAN_DAYS = 28L
        const val LOAD_SPAN_DAYS = 27L
    }
}
