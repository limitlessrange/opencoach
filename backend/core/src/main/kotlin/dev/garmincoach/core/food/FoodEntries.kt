package dev.garmincoach.core.food

import java.time.LocalDate
import kotlin.math.roundToLong

/**
 * The nutrition of ONE portion, unrounded (ADR 0030): a count edit multiplies from it and rounds only the result, so 3 -> 7 -> 3 plakjes
 * returns the original numbers. Null macro = unknown.
 */
data class PortionNutrition(val kcal: Double, val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val alcoholG: Double? = null) {
    /** The nutrition of [count] portions, rounded to one decimal like every stored value. */
    fun times(count: Double): PortionNutrition =
        PortionNutrition(round1(kcal * count), proteinG?.let { round1(it * count) }, carbsG?.let { round1(it * count) }, fatG?.let { round1(it * count) }, alcoholG?.let { round1(it * count) })

    fun scaled(ratio: Double): PortionNutrition = PortionNutrition(kcal * ratio, proteinG?.let { it * ratio }, carbsG?.let { it * ratio }, fatG?.let { it * ratio }, alcoholG?.let { it * ratio })

    companion object {
        private const val TENTH = 10.0
        private fun round1(value: Double) = (value * TENTH).roundToLong() / TENTH

        /** [kcal] and the macros of [count] portions divided into one. */
        fun of(kcal: Double, proteinG: Double?, carbsG: Double?, fatG: Double?, count: Double, alcoholG: Double? = null) =
            PortionNutrition(kcal / count, proteinG?.div(count), carbsG?.div(count), fatG?.div(count), alcoholG?.div(count))
    }
}

/** One stored entry of a day (`food_entry`). [per100] is attached for [FoodSource.OFF] entries (ruling F1.5). */
data class FoodEntry(
    val id: Long,
    val date: LocalDate,
    val slot: FoodSlot,
    val source: FoodSource,
    val name: String,
    val amount: Double,
    val unit: FoodUnit,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val productCode: String?,
    val recipeId: String?,
    val plannedMealId: Long?,
    val hidden: Boolean,
    val invalid: Boolean,
    val per100: Per100? = null,
    val brand: String? = null,
    val servingG: Double? = null,
    val servingLabel: String? = null,
    /** ADR 0022 F15.6: the fixed meal the entry was logged from. */
    val fixedMealId: String? = null,
    /** ADR 0030: the portion the entry counts ("plakje") and how many; [amount] and [unit] stay the grams or ml. Both or neither. */
    val portionName: String? = null,
    val portionCount: Double? = null,
    /** The nutrition of ONE portion as it was set (unrounded); null for an entry without a portion and for one stored before it existed. */
    val portionNutrition: PortionNutrition? = null,
    /** ADR 0022 F27: grams of alcohol of exactly this amount; null = none known. */
    val alcoholG: Double? = null,
    /** ADR 0022 F28: the own product of an [FoodSource.OWN] entry; null after the product was deleted. */
    val ownProductId: Long? = null,
    /** The own product as it was when the entry was made; set for every OWN entry (the entry edits its amount from it). */
    val ownSnapshot: OwnSnapshot? = null,
) {
    /** What ONE portion weighs or holds (amount / count), or null for an entry without a portion. */
    val portion: PortionSize? get() {
        val count = portionCount?.takeIf { it > 0.0 } ?: return null
        val name = portionName ?: return null
        return PortionSize.of(name, (amount / count * ROUND).roundToLong() / ROUND, unit)
    }

    fun asIntake() = IntakeEntry(source, kcal, proteinG, carbsG, fatG, hidden, invalid, alcoholG)

    /** Everything but GARMIN is the user's own and editable. */
    val editable: Boolean get() = source != FoodSource.GARMIN

    private companion object {
        const val ROUND = 100.0
    }
}

/** What the repository inserts or replaces for a user's own (non-GARMIN) entry. Nutrition is final here: S1 has passed. */
data class NewFoodEntry(
    val date: LocalDate,
    val slot: FoodSlot,
    val source: FoodSource,
    val name: String,
    val amount: Double,
    val unit: FoodUnit,
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val productCode: String?,
    val recipeId: String?,
    val plannedMealId: Long?,
    val fixedMealId: String? = null,
    /** ADR 0030: the counted portion; [amount] is already count x grams. */
    val portionName: String? = null,
    val portionCount: Double? = null,
    val portionNutrition: PortionNutrition? = null,
    val alcoholG: Double? = null,
    /** ADR 0022 F28: written on insert only; a replace never changes the link or the snapshot. */
    val ownProductId: Long? = null,
    val ownSnapshot: OwnSnapshot? = null,
)

/** The request of POST (all of it) or PATCH (a null is "unchanged") `/api/food/entries`. Strings are already parsed to enums by the adapter. */
data class EntryCommand(
    val date: LocalDate? = null,
    val slot: FoodSlot? = null,
    val source: FoodSource? = null,
    val name: String? = null,
    val amount: Double? = null,
    val unit: FoodUnit? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val productCode: String? = null,
    val recipeId: String? = null,
    val plannedMealId: Long? = null,
    val servings: Double? = null,
    val hidden: Boolean? = null,
    /** ADR 0022 F15.6: with source PLANNED, logs the fixed meal of the profile; name and nutrition then come from it. */
    val fixedMealId: String? = null,
    /** ADR 0030: [portion] (what ONE weighs or holds) and [count] come together; the server computes amount = count x grams and ignores a client amount that disagrees. */
    val portion: PortionSize? = null,
    val count: Double? = null,
    /** ADR 0022 F27: grams of alcohol for QUICK and ESTIMATE (ignored for computed sources). */
    val alcoholG: Double? = null,
    /** ADR 0022 F28: with source OWN, the product of the user to log; nutrition and name then come from it. */
    val ownProductId: Long? = null,
)

/** A planned meal of the day (ADR 0021) as the food page offers it; [logged] when an entry of the user points at it. */
data class PlannedMealOfDay(
    /** Null on a fixed meal (ADR 0022 F15.4), which carries [fixedMealId] and no recipe instead. */
    val plannedMealId: Long?,
    val slot: FoodSlot,
    val recipeId: String?,
    val recipeName: String,
    val kcalPerServing: Double?,
    val proteinPerServingG: Double?,
    val carbsPerServingG: Double?,
    val fatPerServingG: Double?,
    val logged: Boolean,
    val fixedMealId: String? = null,
)

/** `GET /api/food` before the adapter shapes it. The target is F3's: absent here. */
data class FoodDay(
    val date: LocalDate,
    val intake: DayIntake,
    val incomplete: Boolean,
    val entries: List<FoodEntry>,
    val plannedMeals: List<PlannedMealOfDay>,
    val offAttribution: Boolean,
)

/** One distinct item of `GET /api/food/recent` (ruling F1.2). [source] is OFF, MEALIE, ESTIMATE or QUICK (a PLANNED entry is its recipe: MEALIE). */
data class RecentItem(
    val name: String,
    val brand: String?,
    val source: FoodSource,
    val productCode: String?,
    val recipeId: String?,
    val amount: Double,
    val unit: FoodUnit,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val per100: Per100?,
    /** ADR 0030: the portion the entry counted, so that logging it again is one tap in the same words. */
    val portion: PortionSize? = null,
    val count: Double? = null,
    val alcoholG: Double? = null,
    /** ADR 0022 F28: the live own product behind an OWN item. */
    val ownProductId: Long? = null,
    /** ADR 0022 F29: the meals the item was logged in among the scanned entries (enum order); never empty from [FoodService.recent]. */
    val slots: Set<FoodSlot> = emptySet(),
)

class InvalidNutritionException(val field: NutritionField) : RuntimeException("The entry has a value that does not add up: ${field.wire}")

/** GARMIN through POST, a PLANNED/MEALIE/OFF source that cannot be resolved, or a recipe or product without calories (ruling F1.6). */
class InvalidFoodSourceException : RuntimeException("This cannot be added as that source")

class FoodEntryNotFoundException : RuntimeException("No such food entry")

/** A search text outside 3..80 characters. */
class InvalidFoodQueryException(val tooShort: Boolean) : RuntimeException("The search text must be 3 to 80 characters")
