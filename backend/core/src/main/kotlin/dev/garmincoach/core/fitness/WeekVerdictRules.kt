package dev.garmincoach.core.fitness

import dev.garmincoach.core.call.TodayCall
import dev.garmincoach.core.dashboard.Dashboard
import dev.garmincoach.core.dashboard.Metric
import dev.garmincoach.core.dashboard.Rounding
import dev.garmincoach.core.dashboard.TrendDirection
import dev.garmincoach.core.insights.EffectMetric
import dev.garmincoach.core.insights.Valence
import dev.garmincoach.core.status.Availability
import dev.garmincoach.core.status.AvailabilityUnit
import dev.garmincoach.core.status.RecoveryRules
import dev.garmincoach.core.status.RecoveryState
import dev.garmincoach.core.status.ThenVsNow
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * ADR 0020 sections 2 and 3: the six evidence rows and the weekly verdict at an end date E. Pure: no clock, no I/O.
 * Associations in the user's own data, never a medical claim.
 */
object WeekVerdictRules {
    /** Section 1: `E - first >= 55` (56 days, both 4-week windows fit). */
    const val MIN_HISTORY_DAYS = 55L
    const val LEARNING_NEED = 56
    const val VO2_THRESHOLD = 1.0
    const val FITNESS_AGE_THRESHOLD = 1.0
    const val MEAN_BAR = 0.5
    const val MIN_VALUES = 14
    const val SIDE_DAYS = 28L
    const val STRONG_RATIO = 1.5
    const val RECOVERY_DAYS = 7L
    const val MIN_JUDGED_MORNINGS = 4
    const val TWELVE_WEEKS = 84L
    const val VO2_WITHIN_DAYS = 28L
    const val MIN_JUDGED_ROWS = 3
    const val MIN_PUSHES = 2
    const val MAX_SIGNALS = 2

    /** W15: a WATCH needs at least one of these among its CAREFUL rows. */
    private val BODY_SIGNALS = setOf(WeekSignal.RESTING_HR, WeekSignal.HRV, WeekSignal.RECOVERY)

    /** Day numbers of a `[E-55, E]` window: `now` is `[E-27, E]`, `then` is `[E-55, E-28]`. */
    private const val THEN_FROM = 55L
    private const val THEN_TO = 28L
    private const val NOW_FROM = 27L

    /**
     * The evaluation at [end]. [today] replaces the stored recovery state of its date (the early evaluation at
     * `E = today` uses the served state, as `VerloopWeeks` does).
     */
    fun evaluate(end: LocalDate, inputs: WeekInputs, today: TodayRecovery? = null): WeekEvaluation {
        val dashboards = inputs.dashboards
        val atEnd = dashboards[end]
        val rows = listOf(
            vo2(end, inputs),
            fitnessAge(end, inputs),
            mean(WeekSignal.RESTING_HR, EffectMetric.RESTING_HR, end, dashboards, atEnd?.restingHeartRate) { it.restingHeartRate },
            mean(WeekSignal.HRV, EffectMetric.HRV, end, dashboards, atEnd?.hrv?.lastNight) { it.hrv.lastNight },
            load(atEnd),
            recovery(end, dashboards, today),
        )
        val first = inputs.firstStoredDay
        val days = first?.let { ChronoUnit.DAYS.between(it, end) }
        if (days == null || days < MIN_HISTORY_DAYS) {
            val have = ((days ?: -1L) + 1L).coerceIn(0L, MIN_HISTORY_DAYS).toInt()
            return WeekEvaluation(end, null, Availability.learning(have, LEARNING_NEED, AvailabilityUnit.DAYS), emptyList(), rows)
        }
        val verdict = verdictOf(rows)
            ?: return WeekEvaluation(end, null, Availability.NO_DATA, emptyList(), rows)
        return WeekEvaluation(end, verdict, Availability.OK, signalsOf(verdict, rows), rows)
    }

    /** Section 3 without the history check; null below [MIN_JUDGED_ROWS] judged rows of rows 3-6. */
    private fun verdictOf(rows: List<EvidenceRow>): WeekVerdict? {
        if (rows.drop(2).count { it.judged } < MIN_JUDGED_ROWS) return null
        val careful = rows.count { it.push == WeekPush.CAREFUL }
        val fitter = rows.count { it.push == WeekPush.FITTER }
        val bodyCareful = rows.any { it.push == WeekPush.CAREFUL && it.signal in BODY_SIGNALS }
        val worseFitness = rows.take(2).any { it.valence == Valence.WORSE }
        return when {
            careful >= MIN_PUSHES && bodyCareful -> WeekVerdict.WATCH
            fitter >= MIN_PUSHES && careful == 0 && !worseFitness -> WeekVerdict.FITTER
            else -> WeekVerdict.STABLE
        }
    }

    /** The rows that push the verdict's way in row order, at most 2; LOAD first for a strong WATCH. */
    private fun signalsOf(verdict: WeekVerdict, rows: List<EvidenceRow>): List<WeekSignal> {
        val push = when (verdict) {
            WeekVerdict.WATCH -> WeekPush.CAREFUL
            WeekVerdict.FITTER -> WeekPush.FITTER
            WeekVerdict.STABLE -> return emptyList()
        }
        val pushing = rows.filter { it.push == push }
        val ordered = if (verdict == WeekVerdict.WATCH) pushing.sortedByDescending { it.strong } else pushing
        return ordered.take(MAX_SIGNALS).map { it.signal }
    }

    // --- rows ---

    /** Delta of two 1-decimal values, with float noise removed (47.2 - 46.2 must be 1.0, not 0.9999999999999929). */
    private fun delta(now: Double, then: Double): Double = Rounding.round(now - then, 4)

    private fun direction(delta: Double, threshold: Double): TrendDirection = when {
        abs(delta) < threshold -> TrendDirection.STABLE
        delta > 0 -> TrendDirection.UP
        else -> TrendDirection.DOWN
    }

    private fun row(
        signal: WeekSignal, now: Double?, then: Double?, direction: TrendDirection?, betterWhenUp: Boolean, fitterDirection: TrendDirection,
        careful: Boolean,
    ): EvidenceRow {
        val valence = ThenVsNow.valence(direction, betterWhenUp)
        val push = when {
            direction == null -> WeekPush.NONE
            direction == fitterDirection -> WeekPush.FITTER
            careful && valence == Valence.WORSE -> WeekPush.CAREFUL
            else -> WeekPush.NONE
        }
        return EvidenceRow(signal, now, then, null, direction, valence, push, direction != null, false, null, null)
    }

    /**
     * Row 1: latest value on/before E against the newest within 28 days around `E - 84` (S16b). W14: `then` must be a
     * different reading dated strictly before the date of `now`, else null (not judged).
     */
    private fun vo2(end: LocalDate, inputs: WeekInputs): EvidenceRow {
        val series = inputs.vo2
        val latest = series.lastOrNull { !it.first.isAfter(end) }
        val now = latest?.second?.let { Rounding.round(it, 1) }
        val anchor = end.minusDays(TWELVE_WEEKS)
        val then = latest?.let { l ->
            series.lastOrNull { it.first.isBefore(l.first) && abs(ChronoUnit.DAYS.between(anchor, it.first)) <= VO2_WITHIN_DAYS }
        }?.second?.let { Rounding.round(it, 1) }
        val direction = if (now != null && then != null) direction(delta(now, then), VO2_THRESHOLD) else null
        return row(WeekSignal.VO2_MAX, now, then, direction, betterWhenUp = true, fitterDirection = TrendDirection.UP, careful = false)
    }

    /**
     * Row 2: latest snapshot on/before E against the latest on/before `E - 84`; context until that one exists (W2). W14: `then` is
     * a snapshot dated strictly before the one `now` comes from.
     */
    private fun fitnessAge(end: LocalDate, inputs: WeekInputs): EvidenceRow {
        val rows = inputs.fitnessAge
        val latest = rows.lastOrNull { !it.date.isAfter(end) }
        val now = latest?.fitnessAge?.let { Rounding.round(it, 1) }
        val then = latest?.let { l ->
            rows.lastOrNull { it.date.isBefore(l.date) && !it.date.isAfter(end.minusDays(TWELVE_WEEKS)) && it.fitnessAge != null }
        }?.fitnessAge?.let { Rounding.round(it, 1) }
        val direction = if (now != null && then != null) direction(delta(now, then), FITNESS_AGE_THRESHOLD) else null
        return row(WeekSignal.FITNESS_AGE, now, then, direction, betterWhenUp = false, fitterDirection = TrendDirection.DOWN, careful = false)
    }

    /** Rows 3 and 4: `[E-27, E]` against `[E-55, E-28]`, a side needs [MIN_VALUES]; bar = 0.5 x the S16 margin of E's dashboard. */
    private fun mean(
        signal: WeekSignal,
        metric: EffectMetric,
        end: LocalDate,
        dashboards: Map<LocalDate, Dashboard>,
        atEnd: Metric?,
        select: (Dashboard) -> Metric,
    ): EvidenceRow {
        fun side(from: Long, to: Long): Double? {
            val values = (from downTo to).mapNotNull { dashboards[end.minusDays(it)]?.let(select)?.value }
            return values.takeIf { it.size >= MIN_VALUES }?.let { Rounding.round(it.average(), 1) }
        }
        val now = side(NOW_FROM, 0)
        val then = side(THEN_FROM, THEN_TO)
        val margin = ThenVsNow.margin(atEnd?.baseline28d?.sd, metric.fallbackMargin)
        val direction = if (now != null && then != null) direction(delta(now, then), MEAN_BAR * margin) else null
        val fitterDirection = if (metric.betterWhenUp) TrendDirection.UP else TrendDirection.DOWN
        return row(signal, now, then, direction, metric.betterWhenUp, fitterDirection, careful = true)
    }

    /** Row 5: the ADR 0004 ratio of E's dashboard; CAREFUL above 1.3, strong from 1.5. */
    private fun load(atEnd: Dashboard?): EvidenceRow {
        val load = atEnd?.load
        val ratio = load?.ratio
        val careful = ratio != null && ratio > TodayCall.SAFE_MAX_LOAD_RATIO
        return EvidenceRow(
            signal = WeekSignal.LOAD, now = ratio, then = null, of = null, direction = null,
            valence = if (careful) Valence.WORSE else null,
            push = if (careful) WeekPush.CAREFUL else WeekPush.NONE,
            judged = ratio != null,
            strong = ratio != null && ratio >= STRONG_RATIO,
            acute7d = load?.acute7d.takeIf { ratio != null },
            chronic28dWeekly = load?.chronic28dWeekly.takeIf { ratio != null },
        )
    }

    /** Row 6: recovered mornings of `[E-6, E]` (S4) out of the judged ones; judged from 4 mornings. */
    private fun recovery(end: LocalDate, dashboards: Map<LocalDate, Dashboard>, today: TodayRecovery?): EvidenceRow {
        val states = (RECOVERY_DAYS - 1 downTo 0L).map { back ->
            val d = end.minusDays(back)
            if (today != null && d == today.date) today.state else dashboards[d]?.let { RecoveryRules.evaluate(it).state }
        }
        val judged = states.count { it != null }
        val recovered = states.count { it == RecoveryState.RECOVERED }
        val enough = judged >= MIN_JUDGED_MORNINGS
        val careful = enough && 2 * recovered < judged
        return EvidenceRow(
            signal = WeekSignal.RECOVERY, now = recovered.toDouble(), then = null, of = judged, direction = null,
            valence = if (careful) Valence.WORSE else null,
            push = if (careful) WeekPush.CAREFUL else WeekPush.NONE,
            judged = enough, strong = false, acute7d = null, chronic28dWeekly = null,
        )
    }
}
