package dev.opencoach.core.food.port

import dev.opencoach.core.food.SavedMeal
import dev.opencoach.core.food.SavedMealItem
import dev.opencoach.core.model.UserId
import java.time.Instant

/**
 * `food_saved_meal` and `food_saved_meal_item` (V60, ADR 0022 F36.4): the person's saved meals. SQL only in the adapter; every call names the
 * user (ADR 0019), another user's id answers like an unknown one (null / false). The name is unique per user, case-insensitive: a second
 * meal with a name that is taken is [dev.opencoach.core.food.SavedMealNameTakenException] (the unique index is the last word under a race).
 * The writes belong in the caller's transaction ([lock] only means something inside one).
 */
interface SavedMealRepository {
    /** The user's meals with their items in order, last used first, then id descending. */
    fun list(userId: UserId): List<SavedMeal>

    /** The meal, or null. [forUpdate] locks its row until the transaction ends. */
    fun find(userId: UserId, id: Long, forUpdate: Boolean = false): SavedMeal?

    /** The meal whose name equals [name] ignoring case, or null. */
    fun byName(userId: UserId, name: String): SavedMeal?

    fun count(userId: UserId): Int

    /** Takes the user's saved-meal lock until the transaction ends: two saves of one user run one after the other (limit and name). */
    fun lock(userId: UserId)

    /** A new meal; [now] is its creation, its update and its last use. The ids of [items] are ignored. @throws dev.opencoach.core.food.SavedMealNameTakenException */
    fun insert(userId: UserId, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal

    /** Puts [items] (new rows) in the meal and drops the old ones; same id; [now] is its update and its last use. Null when the meal does not exist. */
    fun replaceItems(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal?

    /**
     * The edit of F36.5: [items] are rows of this meal (their ids) in their new order with their new sizes; a row of the meal that is not
     * among them is deleted. Null when the meal does not exist. @throws dev.opencoach.core.food.SavedMealNameTakenException
     */
    fun update(userId: UserId, id: Long, name: String, items: List<SavedMealItem>, now: Instant): SavedMeal?

    /** Never touches a logged entry (no foreign key points from `food_entry`). */
    fun delete(userId: UserId, id: Long): Boolean

    fun markUsed(userId: UserId, id: Long, now: Instant)
}
