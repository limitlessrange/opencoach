package dev.opencoach.app.food

import dev.opencoach.core.food.FoodEntry
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.SavedMeal
import dev.opencoach.core.food.SavedMealItemEdit
import dev.opencoach.core.food.SavedMealService
import dev.opencoach.core.model.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

/**
 * ADR 0022 F36: every write of the saved meals is ONE transaction, like [FoodCopyTransactions]: the limit and the name (under the user's lock),
 * a replace (the old items go and the new ones come, or nothing changes) and a log (all its entries and `last_used_at`, or none). An exception
 * rolls it back.
 */
@Service
class SavedMealTransactions(private val meals: SavedMealService) {
    fun list(userId: UserId): List<SavedMeal> = meals.list(userId)

    @Transactional
    fun save(userId: UserId, name: String?, entryIds: List<Long>?, replace: Boolean): SavedMeal = meals.save(userId, name, entryIds, replace)

    @Transactional
    fun update(userId: UserId, id: Long, name: String?, items: List<SavedMealItemEdit>?): SavedMeal = meals.update(userId, id, name, items)

    @Transactional
    fun delete(userId: UserId, id: Long) = meals.delete(userId, id)

    @Transactional
    fun log(userId: UserId, date: LocalDate, slot: FoodSlot, mealId: Long, portions: Double): List<FoodEntry> = meals.log(userId, date, slot, mealId, portions)
}
