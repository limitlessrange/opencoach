package dev.garmincoach.core.status

import dev.garmincoach.core.body.BodyEpisodes
import dev.garmincoach.core.port.StatusSession
import dev.garmincoach.core.body.BodyLogRow
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.dashboard.TrendDirection
import dev.garmincoach.core.fitness.WeekVerdict
import dev.garmincoach.core.insights.EffectMetric
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.workout.ManualKinds
import dev.garmincoach.core.workout.ManualWorkout
import java.time.LocalDate
import kotlin.math.abs

/** ADR 0014 S16: then (`[D-34, D-28]`) vs now (`[D-6, D]`), always 5 rows in [ThenVsNowMetric] order. */
object ThenVsNow {
    const val MIN_VALUES = 4
    const val BAR = 0.5
    const val VO2_THRESHOLD = 1.0
    const val PAIN_THRESHOLD = 3.0
    const val PAIN_WINDOW_DAYS = 28L
    const val VO2_WITHIN_DAYS = 28L

    /**
     * [dashboards] must hold every date of `[D-34, D]`; [vo2] is the chosen-sport series (date to value, ascending);
     * [bodyRows] all body log rows.
     */
    fun rows(today: LocalDate, dashboards: Map<LocalDate, Dashboard>, vo2: List<Pair<LocalDate, Double>>, bodyRows: List<BodyLogRow>): List<ThenVsNowRow> {
        val todayDashboard = dashboards.getValue(today)
        return listOf(
            mean(ThenVsNowMetric.RESTING_HR, EffectMetric.RESTING_HR, today, dashboards, todayDashboard.restingHeartRate, 1.0) { it.restingHeartRate },
            mean(ThenVsNowMetric.HRV, EffectMetric.HRV, today, dashboards, todayDashboard.hrv.lastNight, 1.0) { it.hrv.lastNight },
            mean(ThenVsNowMetric.SLEEP_DURATION, EffectMetric.SLEEP_DURATION, today, dashboards, todayDashboard.sleep.duration, SECONDS_PER_MINUTE) { it.sleep.duration },
            vo2(today, vo2),
            painDays(today, bodyRows),
        )
    }

    /** Means in the metric's display unit ([divisor] turns seconds into minutes); bar = 0.5 x today's 28-day SD, else the fixed margin. */
    private fun mean(
        row: ThenVsNowMetric,
        metric: EffectMetric,
        today: LocalDate,
        dashboards: Map<LocalDate, Dashboard>,
        todayMetric: Metric,
        divisor: Double,
        select: (Dashboard) -> Metric,
    ): ThenVsNowRow {
        fun side(from: Long, to: Long): List<Int> = (from downTo to).mapNotNull { dashboards[today.minusDays(it)]?.let(select)?.value }
        val then = side(34, 28)
        val now = side(6, 0)
        val thenMean = then.takeIf { it.size >= MIN_VALUES }?.let { Rounding.round(it.average() / divisor, 1) }
        val nowMean = now.takeIf { it.size >= MIN_VALUES }?.let { Rounding.round(it.average() / divisor, 1) }
        val sd = todayMetric.baseline28d.sd
        val margin = margin(sd, metric.fallbackMargin) / divisor
        val direction = direction(thenMean, nowMean, BAR * margin)
        return ThenVsNowRow(row, thenMean, nowMean, then.size, now.size, direction, valence(direction, metric.betterWhenUp))
    }

    /** Latest value on/before D vs on/before D-28, each within 28 days; n = 1 per present side. */
    private fun vo2(today: LocalDate, series: List<Pair<LocalDate, Double>>): ThenVsNowRow {
        fun latest(on: LocalDate) = series.lastOrNull { (d, _) -> !d.isAfter(on) && d.isAfter(on.minusDays(VO2_WITHIN_DAYS)) }?.second
        val now = latest(today)?.let { Rounding.round(it, 1) }
        val then = latest(today.minusDays(VO2_WITHIN_DAYS))?.let { Rounding.round(it, 1) }
        val direction = direction(then, now, VO2_THRESHOLD)
        return ThenVsNowRow(ThenVsNowMetric.VO2_MAX, then, now, if (then != null) 1 else 0, if (now != null) 1 else 0, direction, valence(direction, true))
    }

    /** Days with >= 1 open episode, `[D-27, D]` vs `[D-55, D-28]`; a side is null when it starts before the first body-log row. */
    private fun painDays(today: LocalDate, rows: List<BodyLogRow>): ThenVsNowRow {
        val first = rows.minOfOrNull { it.date }
        val byPart = rows.sortedBy { it.date }.groupBy { it.part }
        fun side(end: LocalDate): Double? {
            val start = end.minusDays(PAIN_WINDOW_DAYS - 1)
            if (first == null || start.isBefore(first)) return null
            val days = (0 until PAIN_WINDOW_DAYS).count { back ->
                val d = end.minusDays(back)
                byPart.values.any { BodyEpisodes.of(it, d).openToday != null }
            }
            return days.toDouble()
        }
        val now = side(today)
        val then = side(today.minusDays(PAIN_WINDOW_DAYS))
        val direction = direction(then, now, PAIN_THRESHOLD)
        val n = PAIN_WINDOW_DAYS.toInt()
        return ThenVsNowRow(ThenVsNowMetric.PAIN_DAYS, then, now, if (then != null) n else 0, if (now != null) n else 0, direction, valence(direction, false))
    }

    private fun direction(then: Double?, now: Double?, threshold: Double): TrendDirection? {
        if (then == null || now == null) return null
        val delta = now - then
        return when {
            abs(delta) < threshold -> TrendDirection.STABLE
            delta > 0 -> TrendDirection.UP
            else -> TrendDirection.DOWN
        }
    }

    /** The S16 margin: the 28-day SD when valid and > 0, else the ADR 0004 fixed margin (shared with ADR 0020). */
    internal fun margin(sd: Double?, fallback: Double): Double = if (sd != null && sd > 0.0) sd else fallback

    internal fun valence(direction: TrendDirection?, betterWhenUp: Boolean): Valence? = when (direction) {
        TrendDirection.UP -> if (betterWhenUp) Valence.BETTER else Valence.WORSE
        TrendDirection.DOWN -> if (betterWhenUp) Valence.WORSE else Valence.BETTER
        else -> null
    }

    private const val SECONDS_PER_MINUTE = 60.0
}

/** ADR 0014 S16a: 8 ISO weeks (Mon-Sun) ending with the current one, from the batched dashboards. */
object VerloopWeeks {
    const val WEEKS = 8
    private const val METERS_PER_KM = 1000.0

    /** One session as `sports` counts it: a Garmin activity or a manual workout (which has no load). */
    private data class SportRow(val typeKey: String?, val distanceMeters: Double?, val load: Double?)

    /** [performingOn] is S3 with D = the week's Sunday (current week: today); [recoveryToday] the served state of today. */
    fun weeks(
        today: LocalDate,
        dashboards: Map<LocalDate, Dashboard>,
        recoveryToday: RecoveryState?,
        /** ADR 0020: the weekly verdict at a past week's Sunday (null = none). */
        fitnessAt: (LocalDate) -> WeekVerdict? = { null },
        /** ADR 0020: an early warning is active, so the current partial week reads WATCH. */
        earlyWarning: Boolean = false,
        /** ADR 0014 S16c: the stored sessions (the status already reads 120 days); filled per week as `sports`. */
        sessions: List<StatusSession> = emptyList(),
        /** ADR 0033 section 5.5: the person's own workouts; they only add to `sports` (sessions and distance), never to load, the state or the verdict. */
        manual: List<ManualWorkout> = emptyList(),
        performingOn: (LocalDate) -> PerformingState?,
    ): List<VerloopWeek> {
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        return (WEEKS - 1 downTo 0).map { i ->
            val from = monday.minusWeeks(i.toLong())
            val to = from.plusDays(6)
            val dates = (0L..6L).map { from.plusDays(it) }.filter { !it.isAfter(today) }
            val recovery = dates.map { d -> if (d == today) recoveryToday else dashboards[d]?.let { RecoveryRules.evaluate(it).state } }
            val sleep = dates.mapNotNull { d -> dashboards[d] }
            VerloopWeek(
                from = from,
                to = to,
                performingState = performingOn(if (to.isAfter(today)) today else to),
                recoveredMornings = recovery.count { it == RecoveryState.RECOVERED },
                judgedMornings = recovery.count { it != null },
                shortNights = sleep.count { SleepStressRules.morning(it).state == SleepStressState.SHORT },
                nights = sleep.count { it.sleep.duration.value != null },
                fitness = if (i == 0) WeekVerdict.WATCH.takeIf { earlyWarning } else fitnessAt(to),
                sports = sports(
                    sessions.filter { s -> s.startTimeLocal.toLocalDate().let { d -> d in from..to && !d.isAfter(today) } },
                    manual.filter { m -> m.date in from..to && !m.date.isAfter(today) },
                ),
            )
        }
    }

    /** S16c.2: one entry per type key; sums of positive distances (whole metres) and non-null loads (one decimal). */
    internal fun sports(week: List<StatusSession>, manual: List<ManualWorkout> = emptyList()): List<VerloopSport> =
        (week.map { SportRow(it.typeKey, it.distanceMeters, it.trainingLoad) } + manual.map { SportRow(ManualKinds.typeKey(it.kind), it.distanceKm?.let { km -> km * METERS_PER_KM }, null) })
            .groupBy { it.typeKey }.map { (typeKey, list) ->
            val distances = list.mapNotNull { it.distanceMeters }.filter { it > 0.0 }
            val loads = list.mapNotNull { it.load }
            VerloopSport(
                typeKey = typeKey,
                sessions = list.size,
                distanceMeters = if (distances.isEmpty()) null else Math.round(distances.sum()).toInt(),
                load = if (loads.isEmpty()) null else Math.round(loads.sum() * 10.0) / 10.0,
            )
        }.sortedWith(
            compareByDescending<VerloopSport> { it.sessions }
                .thenByDescending { it.distanceMeters ?: Int.MIN_VALUE }
                .thenBy(nullsLast()) { it.typeKey },
        )
}
