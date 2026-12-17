package dev.opencoach.core.food

import dev.opencoach.core.model.UserId
import dev.opencoach.core.planner.FoodDuplicates
import dev.opencoach.core.port.FoodRepository
import java.time.Clock
import java.time.LocalDate

/**
 * ADR 0041 V18: a fixed meal made again with micros also gives them to what was already logged of that meal on one day. Only an entry that
 * knows none gets them, and only one whose nutrition is the person's own estimate or the fixed meal's: a product, recipe or quick entry keeps
 * what its source says. Calories, macros, amount and NOVA group stay as they are.
 */
internal class MicrosFill(private val repository: FoodRepository, private val clock: Clock) {

    fun possible(userId: UserId, date: LocalDate, slot: FoodSlot, items: List<EstimatedItem>): Boolean =
        repository.entries(userId, date).any { filled(it, slot, items) != null }

    /** Reads every entry again under its row lock, so that an edit made meanwhile is never overwritten. Returns how many entries were filled. */
    fun fill(userId: UserId, date: LocalDate, slot: FoodSlot, items: List<EstimatedItem>): Int {
        val now = clock.instant()
        return repository.entries(userId, date).filter { filled(it, slot, items) != null }.count { candidate ->
            val entry = repository.entry(userId, candidate.id, forUpdate = true)?.takeIf { it.date == date }
            entry?.let { filled(it, slot, items) }?.let { repository.replace(userId, candidate.id, it, now) } != null
        }
    }

    /** [e] with the micros of its item in [items], scaled to the amount that was logged; null when there is nothing to fill in. */
    private fun filled(e: FoodEntry, slot: FoodSlot, items: List<EstimatedItem>): NewFoodEntry? {
        if (e.slot != slot || e.hidden || e.invalid || e.micros != null || !e.fillable()) return null
        val kcal = e.kcal ?: return null
        val name = FoodDuplicates.normalise(e.name)
        val item = items.firstOrNull { it.micros != null && it.unit == e.unit && it.amount > 0.0 && FoodDuplicates.normalise(it.name) == name } ?: return null
        val micros = MicroBounds.limit(item.micros.scaledBy(e.amount / item.amount)) ?: return null
        val count = e.portionCount?.takeIf { it > 0.0 }
        return NewFoodEntry(
            e.date, e.slot, e.source, e.name, e.amount, e.unit, kcal, e.proteinG, e.carbsG, e.fatG, e.productCode, e.recipeId, e.plannedMealId,
            e.fixedMealId, e.portionName, e.portionCount,
            // A later change of the count computes from one portion, so that must know them too.
            if (count == null) e.portionNutrition else e.portionNutrition?.copy(micros = micros.scaledBy(1.0 / count)),
            e.alcoholG, e.ownProductId, e.ownSnapshot, micros.rounded(), e.nova,
        )
    }

    private fun FoodEntry.fillable() = source == FoodSource.ESTIMATE || (source == FoodSource.PLANNED && fixedMealId != null)
}
