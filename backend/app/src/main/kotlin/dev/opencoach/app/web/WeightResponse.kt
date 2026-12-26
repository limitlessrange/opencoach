package dev.opencoach.app.web

import dev.opencoach.core.weight.Composition
import dev.opencoach.core.weight.TrendLine
import dev.opencoach.core.weight.WeightPoint
import dev.opencoach.core.weight.WeightTrendResult
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * ADR 0021 section 9, `GET /api/weight`. Kilograms with two decimals; explicit `null` for what is not known. [toString] prints no kg, so Spring's
 * DEBUG line "Writing [...]" shows none (ADR 0033 section 7, E28).
 */
data class WeightResponse(
    val latestKg: Double?,
    val latestDate: LocalDate?,
    val avg7Kg: Double?,
    val changePerWeekKg: Double?,
    /** ADR 0022 F24.10: `FEW` | `SHORT` | `NOISY`, why there is no change per week; explicit `null` exactly when there is one. */
    val noTrend: String?,
    val goalKg: Double?,
    /** `GARMIN` | `PROFILE` | null. */
    val goalSource: String?,
    /** ADR 0040 R1: Garmin's own goal, whatever the profile holds; explicit `null` without one. */
    val garminGoalKg: Double?,
    /** ADR 0048 R35: the distance between `latestKg` and `goalKg`, two decimals, never negative; explicit `null` without one of the two. */
    val toGoalKg: Double?,
    /** ADR 0048 R35: the goal is reached (see `GoalProgress`); explicit `null` exactly when [toGoalKg] is. */
    val goalReached: Boolean?,
    val points: List<WeightPointResponse>,
    /** ADR 0033 section 5.3: the person may enter a weight by hand (mode is not CONNECTED). */
    val canEnter: Boolean,
    /** ADR 0036 section 5: where the 28-day change sits; explicit `null` without a composition day in the last 90 days. */
    val composition: WeightCompositionResponse?,
) {
    override fun toString(): String = "WeightResponse(redacted)"
}

/**
 * ADR 0036 section 5. [verdict] and [course] are the enum names; the change values are null when the verdict is UNCLEAR. The lean slope is
 * not in REST. [toString] prints no value (ADR 0033 E28).
 */
data class WeightCompositionResponse(
    val latestDate: LocalDate,
    val fatKg: Double,
    val fatPct: Double,
    val muscleKg: Double,
    val fatChangePerWeekKg: Double?,
    val muscleChangePerWeekKg: Double?,
    val verdict: String,
    val course: String?,
    /** ADR 0037 section 3: the latest composition day's body water %; null when that reading had none. */
    val waterPct: Double?,
    /** Every composition day in the last 90 days, oldest first; never empty. */
    val points: List<WeightCompositionPointResponse>,
    /** The 28-day trend lines; non-null exactly when the matching change value is. */
    val fatLine: WeightTrendLineResponse?,
    val muscleLine: WeightTrendLineResponse?,
) {
    override fun toString(): String = "WeightCompositionResponse(redacted)"
}

/** ADR 0037 section 3, one composition day. [toString] prints no value (ADR 0033 E28). */
data class WeightCompositionPointResponse(val date: LocalDate, val fatKg: Double, val muscleKg: Double, val waterPct: Double?) {
    override fun toString(): String = "WeightCompositionPointResponse(redacted)"
}

/** ADR 0037 C5, a 28-day trend line. [toString] prints no value (ADR 0033 E28). */
data class WeightTrendLineResponse(val fromDate: LocalDate, val fromKg: Double, val toDate: LocalDate, val toKg: Double) {
    override fun toString(): String = "WeightTrendLineResponse(redacted)"
}

/** [source] `GARMIN` | `MANUAL`: the reading that stands for the day (ADR 0033 section 5.3). [toString] prints no kg. */
data class WeightPointResponse(val date: LocalDate, val kg: Double, val avg7Kg: Double?, val source: String) {
    override fun toString(): String = "WeightPointResponse(redacted)"
}

fun WeightTrendResult.toResponse() = WeightResponse(
    latestKg = latestKg?.kg2(),
    latestDate = latestDate,
    avg7Kg = avg7Kg?.kg2(),
    changePerWeekKg = changePerWeekKg?.kg2(),
    noTrend = noTrend?.name,
    goalKg = goalKg?.kg2(),
    goalSource = goalSource?.name,
    garminGoalKg = garminGoalKg?.kg2(),
    // already rounded in core (GoalProgress): the one place that rounds this
    toGoalKg = goalProgress?.toGoalKg,
    goalReached = goalProgress?.reached,
    points = points.map { it.toResponse() },
    canEnter = canEnter,
    composition = composition?.toResponse(),
)

private fun Composition.toResponse() = WeightCompositionResponse(
    latestDate = latestDate,
    fatKg = fatKg.kg2(),
    fatPct = fatPct.kg2(),
    muscleKg = muscleKg.kg2(),
    fatChangePerWeekKg = fatChangePerWeekKg?.kg2(),
    muscleChangePerWeekKg = muscleChangePerWeekKg?.kg2(),
    verdict = verdict.name,
    course = course?.name,
    waterPct = waterPct?.kg2(),
    points = points.map { WeightCompositionPointResponse(it.date, it.fatKg.kg2(), it.muscleKg.kg2(), it.waterPct?.kg2()) },
    fatLine = fatLine?.toResponse(),
    muscleLine = muscleLine?.toResponse(),
)

private fun TrendLine.toResponse() = WeightTrendLineResponse(fromDate, fromKg.kg2(), toDate, toKg.kg2())

private fun WeightPoint.toResponse() = WeightPointResponse(date, kg.kg2(), avg7Kg?.kg2(), source.name)

private fun Double.kg2(): Double = BigDecimal.valueOf(this).setScale(2, RoundingMode.HALF_UP).toDouble()
