package dev.garmincoach.core.food

import dev.garmincoach.core.weight.WeightGrip
import dev.garmincoach.core.weight.WeightSlope
import dev.garmincoach.core.weight.WeightSlopes
import java.time.LocalDate

/**
 * What the estimator knows of one past day: Garmin's burned calories (null = not reported), the day's intake (the day
 * intake rule's kcal; null when [IntakeSource.NONE]) and the user's "not everything logged" flag.
 */
data class DayFacts(val date: LocalDate, val garminTotalKcal: Double?, val garminBmrKcal: Double?, val intakeKcal: Double?, val incomplete: Boolean)

/** The estimate of one day. [expenditureKcal] is `E`; [garminKcal] is `E_g`; [adaptiveKcal] is the smoothed `E_a`. */
data class ExpenditureEstimate(
    val source: ExpenditureSource,
    val expenditureKcal: Double?,
    val garminKcal: Double?,
    val adaptiveKcal: Double?,
    /** Garmin's resting expenditure averaged over the last 7 days before today; null when none reported it. */
    val bmrKcal: Double?,
    /** Complete log days in the adaptive window (the clients show "n of 14"). */
    val completeDays: Int,
    /** ADR 0022 F24: the trend line through the weigh-ins of the adaptive window and its grip. */
    val weight: WeightSlope,
    /** ADR 0033 section 5.4: `E_b` from body data as it was given (null = none); the expenditure only with source BODY. */
    val bodyKcal: Double? = null,
)

/**
 * Expenditure estimate (ADR 0022 section 3 with F24), pure. [estimate] looks only at days BEFORE `today`: today is not over.
 *
 * `E_g` = mean Garmin total of the last 7 days before today (at least 4 days report one). A day is a complete log day
 * when it is not marked incomplete and its intake reaches half of that day's Garmin total (1200 kcal without one).
 * `E_a` needs 14 complete days in the 28 days before today and a weight slope of those 28 days with grip OK (F24): mean
 * intake of the complete days minus `7700 * slope` (kg/day), clamped to 0.75..1.25 of `E_g` when that exists, then smoothed
 * 0.8 / 0.2 with the previous stored `E_a`. F24.3: with the 14 days but a SPARSE or NOISY grip nothing is learned: `E_a`
 * stays the previous stored one (no jump), and without one the source falls back to Garmin. F24.8.2: it is kept only within
 * 28 days after the last day whose grip was OK; after that the source is Garmin until the grip is OK again. Clients tell a
 * kept `E_a` by source ADAPTIVE with a grip that is not OK.
 *
 * ADR 0033 section 5.4 (ADR 0022 F30): the order of `E` is `E_a` (ADAPTIVE), else `E_g` (GARMIN), else `E_b` from body data (BODY), else
 * none (NONE); `E_b` is never used while `E_g` exists. `E_a`'s clamp uses `E_g` when it exists, else `E_b`; its smoothing seed is the previous
 * stored `E_a`, else `E_b` when `E_g` is null (no jump on the hand-over day). A kept `E_a` that expired falls back to `E_g`, else `E_b`.
 */
object ExpenditureEstimator {
    const val GARMIN_DAYS = 7
    const val MIN_GARMIN_DAYS = 4
    const val WINDOW_DAYS = WeightSlopes.WINDOW_DAYS
    const val MIN_COMPLETE_DAYS = 14
    const val COMPLETE_FRACTION = 0.5
    const val COMPLETE_MIN_KCAL_WITHOUT_GARMIN = 1200.0
    const val CLAMP_LOW = 0.75
    const val CLAMP_HIGH = 1.25
    const val SMOOTH_PREVIOUS = 0.8
    const val SMOOTH_MEASURED = 0.2

    /** F24.8.2: a kept `E_a` lives at most this many days after the last day whose grip was OK. */
    const val KEEP_DAYS = 28

    /** How far back [estimate] needs weigh-ins: the window of the oldest day [lastOkDay] looks at. */
    const val WEIGH_IN_LOOKBACK_DAYS = WINDOW_DAYS + KEEP_DAYS

    /** Whether [day] counts when learning the expenditure. */
    fun isComplete(day: DayFacts): Boolean {
        if (day.incomplete) return false
        val intake = day.intakeKcal ?: return false
        val threshold = day.garminTotalKcal?.takeIf { it > 0.0 }?.let { COMPLETE_FRACTION * it } ?: COMPLETE_MIN_KCAL_WITHOUT_GARMIN
        return intake >= threshold
    }

    /** The complete log days of the 28 days before [today] (the adaptive window; ADR 0031 A5 reads it too). */
    fun completeDays(today: LocalDate, days: Map<LocalDate, DayFacts>): List<DayFacts> =
        (1..WINDOW_DAYS).mapNotNull { days[today.minusDays(it.toLong())] }.filter { isComplete(it) }

    /** F24.1: the weight slope of the adaptive window, from one value per day ([dev.garmincoach.core.weight.WeightTrend.dailyValues]). */
    fun weightSlope(today: LocalDate, weighIns: Map<LocalDate, Double>): WeightSlope = WeightSlopes.before(today, weighIns)

    /**
     * F24.8.2: the latest of the [KEEP_DAYS] days before [today] whose own window had grip OK, or null (a kept `E_a` has
     * expired). Recomputed from the weigh-ins like a past day's grip (F24.7), so nothing new is stored; [weighIns] must reach
     * back [WEIGH_IN_LOOKBACK_DAYS] days.
     */
    fun lastOkDay(today: LocalDate, weighIns: Map<LocalDate, Double>): LocalDate? =
        (1..KEEP_DAYS).map { today.minusDays(it.toLong()) }.firstOrNull { weightSlope(it, weighIns).grip == WeightGrip.OK }

    /**
     * [days] holds the facts of the days it knows (days missing from it are days without data); [weighIns] is one weight per
     * day (that day's latest reading); [previousAdaptiveKcal] is the stored `E_a` of the latest earlier day; [bodyKcal] is `E_b`
     * ([BodyEstimate.of], null without body data or a recent weigh-in).
     */
    fun estimate(
        today: LocalDate,
        days: Map<LocalDate, DayFacts>,
        weighIns: Map<LocalDate, Double>,
        previousAdaptiveKcal: Double?,
        bodyKcal: Double? = null,
    ): ExpenditureEstimate {
        val garminDays = (1..GARMIN_DAYS).mapNotNull { days[today.minusDays(it.toLong())] }.filter { (it.garminTotalKcal ?: 0.0) > 0.0 }
        val garmin = garminDays.takeIf { it.size >= MIN_GARMIN_DAYS }?.map { checkNotNull(it.garminTotalKcal) }?.average()
        // The floor wants the resting expenditure whenever Garmin reported any in the week, also without the 4 days E_g needs.
        val bmr = (1..GARMIN_DAYS).mapNotNull { days[today.minusDays(it.toLong())]?.garminBmrKcal }.filter { it > 0.0 }.takeIf { it.isNotEmpty() }?.average()
        // ADR 0033 section 5.4.4: the clamp's reference is E_g, else E_b; the seed falls back to E_b only while E_g is null.
        val reference = garmin ?: bodyKcal
        val seed = previousAdaptiveKcal ?: bodyKcal.takeIf { garmin == null }

        val complete = completeDays(today, days)
        val slope = weightSlope(today, weighIns)
        val adaptive = when {
            complete.size < MIN_COMPLETE_DAYS -> null
            // F24.3: no new learning, no jump; F24.8.2: only within 28 days after the last day whose grip was OK
            slope.grip != WeightGrip.OK -> previousAdaptiveKcal?.takeIf { lastOkDay(today, weighIns) != null }
            else -> {
                val measured = measured(complete, checkNotNull(slope.kgPerDay) { "a slope with grip OK has a value" })
                val clamped = reference?.let { measured.coerceIn(CLAMP_LOW * it, CLAMP_HIGH * it) } ?: measured
                seed?.let { SMOOTH_PREVIOUS * it + SMOOTH_MEASURED * clamped } ?: clamped
            }
        }
        return when {
            adaptive != null -> ExpenditureEstimate(ExpenditureSource.ADAPTIVE, adaptive, garmin, adaptive, bmr, complete.size, slope, bodyKcal)
            garmin != null -> ExpenditureEstimate(ExpenditureSource.GARMIN, garmin, garmin, null, bmr, complete.size, slope, bodyKcal)
            bodyKcal != null -> ExpenditureEstimate(ExpenditureSource.BODY, bodyKcal, null, null, bmr, complete.size, slope, bodyKcal)
            else -> ExpenditureEstimate(ExpenditureSource.NONE, null, null, null, bmr, complete.size, slope)
        }
    }

    /** The unsmoothed, unclamped adaptive value: mean intake of the complete days minus the energy of the weight change per day. */
    private fun measured(complete: List<DayFacts>, kgPerDay: Double): Double =
        complete.map { checkNotNull(it.intakeKcal) }.average() - TargetCalculator.KCAL_PER_KG * kgPerDay
}
