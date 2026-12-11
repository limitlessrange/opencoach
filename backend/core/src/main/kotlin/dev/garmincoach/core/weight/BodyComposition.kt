package dev.garmincoach.core.weight

import dev.garmincoach.core.planner.WeightDirection
import dev.garmincoach.core.port.WeightReading
import dev.garmincoach.core.port.WeightSource
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** ADR 0036 section 3: where the 28-day weight change sits. Fat against lean mass (everything that is not fat). */
enum class CompositionVerdict {
    GAIN_MOSTLY_LEAN, GAIN_MIXED, GAIN_MOSTLY_FAT, LOSS_MOSTLY_FAT, LOSS_MIXED, LOSS_MOSTLY_LEAN,
    STEADY, STEADY_FAT_DOWN, STEADY_FAT_UP, UNCLEAR,
}

/** ADR 0036 section 4: how a verdict reads against the person's [WeightDirection]. */
enum class CompositionCourse { FITS, PARTLY, DIFFERS }

/**
 * The latest composition day ([latestDate], [fatKg], [fatPct], [muscleKg]) and the 28-day slopes in kg per week. The three change values
 * are null when [verdict] is UNCLEAR. [course] is null for UNCLEAR and without a direction.
 */
data class Composition(
    val latestDate: LocalDate,
    val fatKg: Double,
    val fatPct: Double,
    val muscleKg: Double,
    val fatChangePerWeekKg: Double?,
    val leanChangePerWeekKg: Double?,
    val muscleChangePerWeekKg: Double?,
    val verdict: CompositionVerdict,
    val course: CompositionCourse?,
    /** ADR 0037 C4: body water percentage of the latest composition day's own reading; null when that reading had none. */
    val waterPct: Double? = null,
    /** ADR 0037 section 3: every composition day in the 90-day window, oldest first. */
    val points: List<CompositionPoint> = emptyList(),
    /** ADR 0037 C5: non-null exactly when [fatChangePerWeekKg] / [muscleChangePerWeekKg] is. */
    val fatLine: TrendLine? = null,
    val muscleLine: TrendLine? = null,
)

/** One composition day for the charts (ADR 0037 section 3); [waterPct] is null when that reading had none. */
data class CompositionPoint(val date: LocalDate, val fatKg: Double, val muscleKg: Double, val waterPct: Double?)

/** The 28-day Theil-Sen line of one series, from its first to its last composition day in the window (ADR 0037 C5). */
data class TrendLine(val fromDate: LocalDate, val fromKg: Double, val toDate: LocalDate, val toKg: Double)

/** ADR 0036, pure. Composition never feeds a target or the expenditure estimate (L1). */
object BodyComposition {
    /** The steady threshold in kg per week, as the clients use for weight. */
    const val BAND = 0.1
    const val MOSTLY_FAT_SHARE = 0.75
    const val MOSTLY_LEAN_SHARE = 0.25
    const val FAT_SIGMA_FLOOR_KG = 0.3
    const val MUSCLE_SIGMA_FLOOR_KG = 0.15
    const val COMPONENT_MAX_SE_KG_PER_WEEK = 0.16
    private const val DAYS_PER_WEEK = 7
    private const val GRAMS_PER_KG = 1000.0
    private const val PERCENT = 100.0

    private class Day(
        val date: LocalDate,
        val weightKg: Double,
        val fatKg: Double,
        val fatPct: Double,
        val muscleKg: Double,
        val waterPct: Double?,
    ) {
        val leanKg get() = weightKg - fatKg
    }

    /** The latest GARMIN reading of each date that has both fat and muscle, up to [today] and within the point window. */
    private fun compositionDays(readings: List<WeightReading>, today: LocalDate): List<Day> {
        val first = today.minusDays(WeightTrend.POINT_DAYS - 1L)
        return readings
            .filter { it.source == WeightSource.GARMIN && it.fatPct != null && it.muscleGrams != null && !it.date.isAfter(today) && !it.date.isBefore(first) }
            .groupBy { it.date }
            .map { (date, day) ->
                val r = day.maxBy { it.timestamp }
                val fatPct = checkNotNull(r.fatPct)
                val fat = r.weightKg * fatPct / PERCENT
                Day(date, r.weightKg, fat, fatPct, checkNotNull(r.muscleGrams) / GRAMS_PER_KG, r.waterPct)
            }
            .sortedBy { it.date }
    }

    fun compute(readings: List<WeightReading>, today: LocalDate, direction: WeightDirection?): Composition? {
        val days = compositionDays(readings, today)
        val latest = days.lastOrNull() ?: return null
        fun series(value: (Day) -> Double) = days.associate { it.date to value(it) }
        val weight = WeightSlopes.through(today, series { it.weightKg })
        val fat = WeightSlopes.through(today, series { it.fatKg }, FAT_SIGMA_FLOOR_KG, COMPONENT_MAX_SE_KG_PER_WEEK)
        val lean = WeightSlopes.through(today, series { it.leanKg })
        val muscle = WeightSlopes.through(today, series { it.muscleKg }, MUSCLE_SIGMA_FLOOR_KG, COMPONENT_MAX_SE_KG_PER_WEEK)
        val w = weight.kgPerDay?.takeIf { weight.grip == WeightGrip.OK }?.times(DAYS_PER_WEEK)
        val f = fat.kgPerDay?.takeIf { fat.grip == WeightGrip.OK }?.times(DAYS_PER_WEEK)
        val m = muscle.kgPerDay?.takeIf { muscle.grip == WeightGrip.OK }?.times(DAYS_PER_WEEK)
        val l = lean.kgPerDay?.times(DAYS_PER_WEEK)
        val verdict = if (w == null || f == null || m == null || l == null) CompositionVerdict.UNCLEAR else verdict(w, f, l)
        val clear = verdict != CompositionVerdict.UNCLEAR
        return Composition(
            latestDate = latest.date,
            fatKg = latest.fatKg,
            fatPct = latest.fatPct,
            muscleKg = latest.muscleKg,
            fatChangePerWeekKg = f.takeIf { clear },
            leanChangePerWeekKg = l.takeIf { clear },
            muscleChangePerWeekKg = m.takeIf { clear },
            verdict = verdict,
            course = course(verdict, direction),
            waterPct = latest.waterPct,
            points = days.map { CompositionPoint(it.date, it.fatKg, it.muscleKg, it.waterPct) },
            fatLine = trendLine(fat, days, today).takeIf { clear },
            muscleLine = trendLine(muscle, days, today).takeIf { clear },
        )
    }

    /** ADR 0037 C5: [slope]'s line from its first day to the last composition day in the 28-day window; null without a full line. */
    private fun trendLine(slope: WeightSlope, days: List<Day>, today: LocalDate): TrendLine? {
        val from = slope.firstDay ?: return null
        val intercept = slope.interceptKg ?: return null
        val perDay = slope.kgPerDay ?: return null
        val windowStart = today.minusDays(WeightSlopes.WINDOW_DAYS - 1L)
        val to = days.lastOrNull { !it.date.isBefore(windowStart) }?.date ?: return null
        return TrendLine(from, intercept, to, intercept + perDay * ChronoUnit.DAYS.between(from, to))
    }

    /** Section 3 steps 2 and 3 on unrounded slopes (kg per week) of weight [w], fat [f] and lean [l]. */
    internal fun verdict(w: Double, f: Double, l: Double): CompositionVerdict {
        if (abs(w) < BAND) {
            return when {
                f >= BAND -> CompositionVerdict.STEADY_FAT_UP
                f <= -BAND -> CompositionVerdict.STEADY_FAT_DOWN
                else -> CompositionVerdict.STEADY
            }
        }
        val d = f + l
        if (abs(d) < BAND || (d > 0) != (w > 0)) return CompositionVerdict.UNCLEAR
        val share = f / d
        val gain = w > 0
        return when {
            share >= MOSTLY_FAT_SHARE -> if (gain) CompositionVerdict.GAIN_MOSTLY_FAT else CompositionVerdict.LOSS_MOSTLY_FAT
            share <= MOSTLY_LEAN_SHARE -> if (gain) CompositionVerdict.GAIN_MOSTLY_LEAN else CompositionVerdict.LOSS_MOSTLY_LEAN
            else -> if (gain) CompositionVerdict.GAIN_MIXED else CompositionVerdict.LOSS_MIXED
        }
    }

    /** The section 4 table; null for UNCLEAR and for no direction. */
    fun course(verdict: CompositionVerdict, direction: WeightDirection?): CompositionCourse? {
        if (direction == null) return null
        val (lose, hold, gain) = COURSES[verdict] ?: return null
        return when (direction) {
            WeightDirection.LOSE -> lose
            WeightDirection.HOLD -> hold
            WeightDirection.GAIN -> gain
        }
    }

    private val F = CompositionCourse.FITS
    private val P = CompositionCourse.PARTLY
    private val D = CompositionCourse.DIFFERS

    /** LOSE, HOLD, GAIN per verdict. */
    private val COURSES: Map<CompositionVerdict, Triple<CompositionCourse, CompositionCourse, CompositionCourse>> = mapOf(
        CompositionVerdict.GAIN_MOSTLY_LEAN to Triple(D, P, F),
        CompositionVerdict.GAIN_MIXED to Triple(D, D, F),
        CompositionVerdict.GAIN_MOSTLY_FAT to Triple(D, D, P),
        CompositionVerdict.LOSS_MOSTLY_FAT to Triple(F, P, D),
        CompositionVerdict.LOSS_MIXED to Triple(F, P, D),
        CompositionVerdict.LOSS_MOSTLY_LEAN to Triple(P, P, D),
        CompositionVerdict.STEADY to Triple(D, F, D),
        CompositionVerdict.STEADY_FAT_DOWN to Triple(P, F, P),
        CompositionVerdict.STEADY_FAT_UP to Triple(D, P, D),
    )
}
