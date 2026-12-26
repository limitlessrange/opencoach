package dev.opencoach.core.food.port

import dev.opencoach.core.food.DayClass
import dev.opencoach.core.food.DayStatement
import dev.opencoach.core.food.ExpenditureSource
import dev.opencoach.core.food.PaceCap
import dev.opencoach.core.food.RefWeight
import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.GarminTotals
import dev.opencoach.core.model.UserId
import dev.opencoach.core.weight.WeightDirection
import java.time.Instant
import java.time.LocalDate

/** Garmin's burned calories of one day (`daily_summary`, ADR 0022 F1/F2); null = Garmin did not report it. */
data class DayBurn(
    val totalKcal: Double?,
    val bmrKcal: Double?,
    /** ADR 0022 F37.2: the row has a measured heart rate (`min_heart_rate`), so the watch has uploaded that day; only the history's "yesterday waits" reads it. */
    val heartRateMeasured: Boolean = false,
)

/** One `food_target_day` row (ADR 0022 sections 2 and 3): what was computed for [date] and shown to the user. */
data class StoredTarget(
    val date: LocalDate,
    val garminKcal: Double?,
    val adaptiveKcal: Double?,
    val expenditureKcal: Double?,
    val targetKcal: Int?,
    val proteinTargetG: Int?,
    val deficitKcal: Double?,
    val trainingAdjustKcal: Int?,
    val floorApplied: Boolean,
    val source: ExpenditureSource,
    /** ADR 0022 F22 (V34): the day class and the training it was read from are stored always; the carb columns only when the guide gave a number. */
    val carbTargetG: Int? = null,
    val carbGPerKg: Int? = null,
    val carbGuideG: Int? = null,
    val carbCapped: Boolean? = null,
    val carbRefKg: RefWeight? = null,
    val carbDayClass: DayClass? = null,
    val trainingMinutes: Int? = null,
    val longSpreadKcal: Int? = null,
    /** ADR 0022 F23 (V35): the direction and pace the day was computed with (direction null = not chosen), the surplus and the cap that bound the pace. */
    val direction: WeightDirection? = null,
    val paceKgPerWeek: Double? = null,
    val surplusKcal: Int? = null,
    val paceCap: PaceCap? = null,
)

/**
 * Range reads and the daily write of the expenditure estimate and target (ADR 0022 F3). SQL only in the adapter; every
 * call names the user (ADR 0019). Ranges are inclusive.
 */
interface TargetQueries {
    /** Every entry (all sources, hidden and invalid too) with a date in the range. */
    fun entriesBetween(userId: UserId, from: LocalDate, to: LocalDate): List<FoodEntry>

    fun garminTotalsBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, GarminTotals>

    /** What the user said about each day of the range (ADR 0022 F38.2); a day they said nothing about is not in the map. */
    fun dayStatements(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, DayStatement>

    fun burnedBetween(userId: UserId, from: LocalDate, to: LocalDate): Map<LocalDate, DayBurn>

    fun storedBetween(userId: UserId, from: LocalDate, to: LocalDate): List<StoredTarget>

    /** Idempotent per (user, date): a second call replaces the row. */
    fun save(userId: UserId, target: StoredTarget, now: Instant)
}
