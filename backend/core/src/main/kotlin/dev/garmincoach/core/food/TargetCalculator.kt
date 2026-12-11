package dev.garmincoach.core.food

import dev.garmincoach.core.planner.Intensity
import dev.garmincoach.core.planner.WeightDirection
import kotlin.math.ceil
import kotlin.math.roundToLong

/** Where the expenditure behind a target came from (ADR 0022 section 3; BODY: the calorie start from body data, ADR 0033 section 5.4). */
enum class ExpenditureSource { GARMIN, ADAPTIVE, BODY, NONE }

/**
 * What set the floor of a target (ADR 0033 E35, ADR 0022 F30.7): [GARMIN] the Garmin BMR mean, [BODY] the RMR from body data,
 * [NONE] only the 1200 kcal minimum (no resting figure, or one that does not rise above it).
 */
enum class FloorBasis { GARMIN, BODY, NONE }

/**
 * Inputs of S2 (ADR 0022 section 2). [expenditureKcal] is the estimate `E` (null = none); [direction] (null = not chosen,
 * computed as HOLD) and [paceKgPerWeek] must be a valid pair (F23, [WeightDirection.valid]). [weightKg] is the 7-day average,
 * else the latest weigh-in; [avg7Kg] is only used to judge whether the goal is reached. [bmrKcal] is the mean Garmin BMR
 * (resting expenditure). [intensity] is today's planned workout.
 */
data class TargetInput(
    val expenditureKcal: Double?,
    val source: ExpenditureSource,
    val paceKgPerWeek: Double,
    /** ADR 0022 F23: lose, maintain or gain; null = not chosen, computed as HOLD. */
    val direction: WeightDirection?,
    val weightKg: Double?,
    val avg7Kg: Double?,
    val goalKg: Double?,
    val bmrKcal: Double?,
    val intensity: Intensity?,
    /** ADR 0022 F22: today's training day (class, minutes); null = [TrainingDayResult.REST]. [intensity] is its `strongest` when the caller has one. */
    val day: TrainingDayResult? = null,
    /** F22: the person turned the carb guide on. Only then the long-day kcal change (S2 amendment) and the carb number apply. */
    val carbGuide: Boolean = false,
    /** F22: the sum of tLong over the 7 days before today (from done activities); its seventh is the spread. Read only with [carbGuide]. */
    val priorLongKcal: Int = 0,
    /**
     * ADR 0033 section 5.4.2: the resting expenditure `RMR` from body data ([BodyEstimateResult.restingKcal]; null without body data or a
     * recent weigh-in). The floor's `B` when Garmin reported no [bmrKcal].
     */
    val bodyRestingKcal: Double? = null,
)

/** Which cap held the pace back (F23 cap honesty): 1 % (LOSE) or 0.5 % (GAIN) of body weight a week, or the kcal a day (1000 / 500). */
enum class PaceCap { WEIGHT, KCAL }

/**
 * The target of one day. [kcal] is null exactly when there is no expenditure ([source] [ExpenditureSource.NONE]).
 * [proteinG] is null only when neither a goal weight nor a current weight is known (nothing to base it on).
 */
data class Target(
    val kcal: Int?,
    val proteinG: Int?,
    val source: ExpenditureSource,
    val expenditureKcal: Double?,
    val deficitKcal: Double,
    val trainingAdjustKcal: Int,
    val floorApplied: Boolean,
    /** F22, all stored with the day. [trainingAdjustKcal] above is t + tLong; [longSpreadKcal] is the week spread taken off the cut. */
    val longSpreadKcal: Int = 0,
    val trainingMinutes: Int = 0,
    val dayClass: DayClass? = null,
    val carbGuide: CarbGuideState = CarbGuideState.OFF,
    val carbs: CarbTarget? = null,
    val carbsNone: CarbNone? = null,
    /**
     * F23: the direction and pace the day was computed with ([direction] null = not chosen), the surplus (>= 0; of [deficitKcal] and
     * [surplusKcal] at most one is non-zero) and the cap that bound the pace, if one did.
     */
    val direction: WeightDirection? = null,
    val paceKgPerWeek: Double = 0.0,
    val surplusKcal: Double = 0.0,
    val paceCap: PaceCap? = null,
    /** ADR 0033 E35: which `B` set the floor; not stored (an earlier day gets a best guess, see TargetService). */
    val floorBasis: FloorBasis = FloorBasis.NONE,
)

/**
 * S2 target safety (ADR 0022 section 2): the ONE function that turns an expenditure estimate into a daily target. The API,
 * the coach context and the planner call it; nothing else computes a target. The floor, the deficit and surplus caps and the
 * rounding live only here.
 */
object TargetCalculator {
    const val ABSOLUTE_FLOOR_KCAL = 1200
    const val MAX_DEFICIT_KCAL = 1000.0
    const val KCAL_PER_KG = 7700.0
    const val MAX_DEFICIT_FRACTION_OF_WEIGHT = 0.01

    /** F23: the surplus never exceeds 500 kcal a day nor 0.5 % of body weight a week. */
    const val MAX_SURPLUS_KCAL = 500.0
    const val MAX_SURPLUS_FRACTION_OF_WEIGHT = 0.005
    const val PROTEIN_G_PER_KG = 1.8
    private const val DAYS_PER_WEEK = 7.0
    private const val ROUND_TO = 10L

    /** @throws IllegalArgumentException when direction and pace are not a valid pair (the profile and its table constraint keep it so). */
    fun calculate(input: TargetInput): Target {
        require(WeightDirection.valid(input.direction, input.paceKgPerWeek)) {
            "pace ${input.paceKgPerWeek} is not allowed with direction ${input.direction}"
        }
        val weight = input.weightKg
        val protein = (input.goalKg ?: weight)?.let { (PROTEIN_G_PER_KG * it).roundToLong().toInt() }
        // Rounded up: the integer floor is never below the (fractional) resting expenditure. ADR 0033 section 5.4.2: B = the Garmin BMR mean
        // when Garmin reported one, else the body data's RMR; the floor only rises.
        val resting = input.bmrKcal ?: input.bodyRestingKcal
        val restingFloor = resting?.let { ceil(it).toInt() } ?: 0
        val floor = maxOf(ABSOLUTE_FLOOR_KCAL, restingFloor)
        // E35: the basis is the B only when it set the floor (rose above the 1200 minimum).
        val basis = when {
            restingFloor <= ABSOLUTE_FLOOR_KCAL -> FloorBasis.NONE
            input.bmrKcal != null -> FloorBasis.GARMIN
            else -> FloorBasis.BODY
        }
        val day = input.day ?: TrainingDayResult.REST
        val expenditure = input.expenditureKcal
        if (expenditure == null) {
            return Target(
                null, protein, ExpenditureSource.NONE, null, 0.0, 0, false,
                trainingMinutes = day.minutes, dayClass = day.dayClass, carbGuide = guideState(input.carbGuide),
                direction = input.direction, paceKgPerWeek = input.paceKgPerWeek, floorBasis = basis,
            )
        }
        val energy = energyRow(input, weight)
        val deficit = energy.deficit
        val training = training(input.intensity)
        // The long-day change (F22.1): nothing of it without the guide, so the old formula holds exactly.
        val tLong = if (input.carbGuide) TrainingDay.longKcal(day) else 0
        val spread = if (input.carbGuide) input.priorLongKcal / DAYS_PER_WEEK else 0.0
        val cut = minOf(MAX_DEFICIT_KCAL, deficit + spread)
        val wanted = expenditure - cut + energy.surplus + training + tLong
        val target = maxOf(floor, round10(wanted))
        val ref = if (input.goalKg != null) RefWeight.GOAL else RefWeight.WEIGHT
        val carbs = CarbGuide.of(input.carbGuide, day, target, protein, input.goalKg ?: weight, ref)
        return Target(
            target, protein, input.source, expenditure, deficit, training + tLong, wanted < floor,
            longSpreadKcal = (cut - deficit).roundToLong().toInt(), trainingMinutes = day.minutes, dayClass = day.dayClass,
            carbGuide = guideState(input.carbGuide), carbs = carbs.target, carbsNone = carbs.none,
            direction = input.direction, paceKgPerWeek = input.paceKgPerWeek, surplusKcal = energy.surplus, paceCap = energy.cap,
            floorBasis = basis,
        )
    }

    private fun guideState(on: Boolean) = if (on) CarbGuideState.ON else CarbGuideState.OFF

    private class Energy(val deficit: Double, val surplus: Double, val cap: PaceCap?)

    /**
     * The one energy row (F23): exactly one of deficit and surplus is non-zero, or neither. LOSE: `min(p * 7700 / 7, 1000, 0.01 * W * 7700 / 7)`,
     * 0 when the goal is reached (avg7 <= goal; a goal above you counts as reached). GAIN: `min(p * 7700 / 7, 500, 0.005 * W * 7700 / 7)`, 0 when
     * avg7 >= goal (a goal below you counts as reached). HOLD and not chosen: 0. Without a weight the weight cap cannot be judged and is skipped
     * (ADR 0022 ruling F7.3): the pace and the kcal cap remain. [Energy.cap] names the cap that made the value smaller than the pace asked.
     */
    private fun energyRow(input: TargetInput, weight: Double?): Energy {
        val direction = input.direction ?: WeightDirection.HOLD
        val pace = input.paceKgPerWeek
        val goal = input.goalKg
        val avg7 = input.avg7Kg
        val none = Energy(0.0, 0.0, null)
        if (direction == WeightDirection.HOLD || pace == 0.0) return none
        val losing = direction == WeightDirection.LOSE
        val reached = goal != null && avg7 != null && (if (losing) avg7 <= goal else avg7 >= goal)
        if (reached) return none
        val kcalCap = if (losing) MAX_DEFICIT_KCAL else MAX_SURPLUS_KCAL
        val fraction = if (losing) MAX_DEFICIT_FRACTION_OF_WEIGHT else MAX_SURPLUS_FRACTION_OF_WEIGHT
        val wanted = pace * KCAL_PER_KG / DAYS_PER_WEEK
        val weightCap = weight?.let { fraction * it * KCAL_PER_KG / DAYS_PER_WEEK } ?: Double.MAX_VALUE
        val value = minOf(wanted, kcalCap, weightCap)
        val cap = when {
            value >= wanted -> null
            weightCap <= kcalCap -> PaceCap.WEIGHT
            else -> PaceCap.KCAL
        }
        return if (losing) Energy(value, 0.0, cap) else Energy(0.0, value, cap)
    }

    private fun training(intensity: Intensity?): Int = when (intensity) {
        Intensity.EASY -> 100
        Intensity.NORMAL -> 200
        Intensity.HARD -> 300
        Intensity.REST, null -> 0
    }

    private fun round10(value: Double): Int = ((value / ROUND_TO).roundToLong() * ROUND_TO).toInt()
}
