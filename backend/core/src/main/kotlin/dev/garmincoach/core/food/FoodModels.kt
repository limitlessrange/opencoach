package dev.garmincoach.core.food

import dev.garmincoach.core.model.RawJson
import java.time.LocalDate

/** The meal an entry belongs to (ADR 0022 section 1). */
enum class FoodSlot { BREAKFAST, LUNCH, DINNER, SNACK }

/** Where an entry came from (ADR 0022 section 1). Only [GARMIN] is read-only. [OWN] is the person's own product (F28). */
enum class FoodSource { OFF, MEALIE, PLANNED, ESTIMATE, QUICK, GARMIN, OWN }

/** The unit of an entry's amount; [wire] is what `food_entry.unit` and the REST contract carry. */
enum class FoodUnit(val wire: String) {
    GRAM("g"),
    MILLILITRE("ml"),
    SERVING("serving"),
    ;

    companion object {
        fun ofWire(value: String): FoodUnit? = entries.firstOrNull { it.wire == value }
    }
}

/** Garmin's own totals of one day (`dailyNutritionContent`); null = Garmin did not report it. */
data class GarminFoodDay(
    val date: LocalDate,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val raw: RawJson,
) {
    /** True when Garmin reported at least one total. */
    val hasTotals: Boolean get() = kcal != null || proteinG != null || carbsG != null || fatG != null
}

/**
 * One `mealDetails[].loggedFoods[]` item of Garmin's food log, keyed by Garmin's [logId]. Always `serving` as the
 * unit: [amount] is Garmin's `servingQty`. The values are the eaten total: `nutritionContent` (one serving) times
 * `servingQty` (ADR 0022 ruling F3), null when Garmin omitted them.
 */
data class GarminFoodItem(
    val logId: String,
    val slot: FoodSlot,
    val name: String?,
    val amount: Double?,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val raw: RawJson,
) {
    /** The item as the one predicate of S1 sees an entry. */
    fun asCandidate() = NutritionCandidate(name, amount, FoodUnit.SERVING, kcal, proteinG, carbsG, fatG)
}

/** The food log of one day as Garmin returned it (a day without any is `null` at the port, not an empty log). */
data class GarminFoodLog(val day: GarminFoodDay, val items: List<GarminFoodItem>)

/** A Garmin item after S1: an [invalid] one is stored with `invalid = true` (separate from the user's `hidden`) and is never counted. */
data class ValidatedGarminFood(val item: GarminFoodItem, val invalid: Boolean)
