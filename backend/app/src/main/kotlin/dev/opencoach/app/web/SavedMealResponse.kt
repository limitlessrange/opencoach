package dev.opencoach.app.web

import dev.opencoach.core.food.SavedMeal
import dev.opencoach.core.food.SavedMealItem

/**
 * ADR 0022 F36.5. [portion] and [count] are the names and the shape the F5.1 entry uses (`portion: {name, grams, ml}` and `count`). Micros and NOVA are kept on the stored item and logged on the entries, but are not shown here.
 */
data class SavedMealItemResponse(
    val id: Long,
    val source: String,
    val name: String,
    val brand: String?,
    val amount: Double,
    val unit: String,
    val portion: PortionResponse?,
    val count: Double?,
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val alcoholG: Double?,
)

/** The totals are the sums of ONE portion; a macro is null when any item does not know it. */
data class SavedMealResponse(
    val id: Long,
    val name: String,
    val kcal: Double,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val items: List<SavedMealItemResponse>,
)

data class SavedMealsResponse(val meals: List<SavedMealResponse>)

/** `POST /api/food/meals`: [entryIds] in the order of the items; [replace] true puts the items in the meal that has the name. */
data class SavedMealBody(val name: String? = null, val entryIds: List<Long?>? = null, val replace: Boolean? = null)

/** `PUT /api/food/meals/{id}`: each item gives [SavedMealItemBody.amount] or [SavedMealItemBody.count], or neither. */
data class SavedMealPutBody(val name: String? = null, val items: List<SavedMealItemBody?>? = null)

data class SavedMealItemBody(val id: Long? = null, val amount: Double? = null, val count: Double? = null)

/** `POST /api/food/days/{date}/meals`. */
data class SavedMealLogBody(val mealId: Long? = null, val slot: String? = null, val portions: Double? = null)

/** An item may hold unrounded numbers (a size change in the PUT multiplies them without rounding, F36.3): the answer rounds as entries do. */
internal fun SavedMealItem.toResponse() = SavedMealItemResponse(
    id, source.name, name, brand, rounded(amount, HUNDRED), unit.wire, portion?.toResponse(), portionCount?.takeIf { portion != null }?.let { rounded(it, TEN_THOUSAND) },
    rounded(kcal, TEN), proteinG?.let { rounded(it, TEN) }, carbsG?.let { rounded(it, TEN) }, fatG?.let { rounded(it, TEN) }, alcoholG?.let { rounded(it, TEN) },
)

private const val TEN = 10.0
private const val HUNDRED = 100.0
private const val TEN_THOUSAND = 10_000.0

private fun rounded(value: Double, scale: Double) = Math.round(value * scale) / scale

internal fun SavedMeal.toResponse() = SavedMealResponse(id, name, kcal, proteinG, carbsG, fatG, items.map { it.toResponse() })
