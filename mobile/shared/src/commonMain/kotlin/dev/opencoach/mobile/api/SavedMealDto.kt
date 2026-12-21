package dev.opencoach.mobile.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

// "Mijn maaltijden" (ADR 0022 F36.5, docs/design/v4/saved-meals.md D97): mirrors of the REST contract. A saved meal is a name and 1 to 30
// items, per user; totals are the sums of ONE portion (a macro is null when any item does not know it). Unknown JSON keys are ignored and
// an unknown `source` or `unit` decodes to UNKNOWN (ApiJson).

/** One item of a saved meal (F36.5): the F5.1 entry's size and nutrition for exactly this amount; `portion` and `count` as in the entry. */
@Serializable
data class SavedMealItem(
    val id: Long,
    val source: FoodSource = FoodSource.UNKNOWN,
    /** A nameless item (a QUICK entry without a name) is `food.entry.unnamed`. */
    val name: String? = null,
    val brand: String? = null,
    val amount: Double = 1.0,
    val unit: FoodUnit = FoodUnit.SERVING,
    val portion: FoodPortion? = null,
    val count: Double? = null,
    val kcal: Double = 0.0,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val alcoholG: Double? = null,
)

/** A saved meal as `GET /api/food/meals` lists it and as every write answers it. */
@Serializable
data class SavedMeal(
    val id: Long,
    val name: String,
    val kcal: Double = 0.0,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val items: List<SavedMealItem> = emptyList(),
)

/** `GET /api/food/meals`: last used first (saving counts as using), then id descending. */
@Serializable
data class SavedMeals(val meals: List<SavedMeal> = emptyList())

/** `POST /api/food/meals`: the items are those entries of this user, in the order given; `replace` only from "Vervangen" (a replaced meal has no undo). */
@Serializable
data class SavedMealSaveInput(val name: String, val entryIds: List<Long>, val replace: Boolean = false)

/**
 * One item of the PUT: the id alone = unchanged; `amount` or `count` (never both) = a size change. A null key is left OUT of the body
 * (`{ "id": 11 }`), not sent as null.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SavedMealItemPut(
    val id: Long,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val amount: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val count: Double? = null,
)

/** `PUT /api/food/meals/{id}`: the full list in order; an item left out is removed, at least one stays. */
@Serializable
data class SavedMealPutInput(val name: String, val items: List<SavedMealItemPut>)

/** `POST /api/food/days/{date}/meals`: one meal of the day, `portions` more than 0 up to 20 with at most 2 decimals. */
@Serializable
data class SavedMealLogInput(val mealId: Long, val slot: MealSlot, val portions: Double)

/** The 201 answer of logging a meal: the created entries in item order (undo deletes all of their ids, F20.3). */
@Serializable
data class SavedMealLogResponse(val entries: List<FoodEntry> = emptyList())
