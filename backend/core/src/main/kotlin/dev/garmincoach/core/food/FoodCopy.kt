package dev.garmincoach.core.food

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.port.CoachProfileRepository
import dev.garmincoach.core.port.FoodRepository
import java.time.Clock
import java.time.LocalDate

/** The target slot already holds a counted entry, or the source slot has nothing to copy (ADR 0022 F20.1: 409 COPY_STALE). */
class CopyStaleException : RuntimeException("The meal changed in the meantime")

/** A future target day, or a source day that is not before the target (ADR 0022 F20.1: 400 INVALID_DATE). */
class InvalidCopyDateException : RuntimeException("The copy needs a day that is not in the future and a source day before it")

/**
 * ADR 0022 F20: "Ook vandaag". Copies the counted entries of one slot of an earlier day to the same slot of the target day through
 * the repository port. The caller makes it ONE transaction. The stored nutrition is copied as it is (no recompute, so the result
 * equals the preview), and nothing here teaches the portion memory: a copy is the same portion (F20.2).
 */
class FoodCopy(
    private val repository: FoodRepository,
    private val profiles: CoachProfileRepository,
    private val clock: Clock,
) {
    /** The created entries, in the order of the source. @throws InvalidCopyDateException @throws CopyStaleException */
    fun copy(userId: UserId, today: LocalDate, date: LocalDate, from: LocalDate, slot: FoodSlot): List<FoodEntry> {
        if (date.isAfter(today) || !from.isBefore(date)) throw InvalidCopyDateException()
        repository.lockCopies(userId) // before the "target is empty" check: a second copy of this user waits here, then sees the first
        val source = repository.entries(userId, from).filter { it.slot == slot && it.counted() && it.source != FoodSource.GARMIN }
        val taken = repository.entries(userId, date).any { it.slot == slot && it.counted() }
        if (taken) throw CopyStaleException()
        val fixedIds = profiles.find(userId)?.fixedMeals.orEmpty().map { it.id }.toSet()
        val copies = source.mapNotNull { copyOf(it, date, slot, fixedIds) }
        if (copies.isEmpty()) throw CopyStaleException()
        val now = clock.instant()
        return copies.map { repository.insert(userId, it, now) }
    }

    /** Null when the entry has no calories (only a bad old row): nothing to store. */
    private fun copyOf(e: FoodEntry, date: LocalDate, slot: FoodSlot, fixedIds: Set<String>): NewFoodEntry? {
        val kcal = e.kcal ?: return null
        val plain = NewFoodEntry(
            date, slot, e.source, e.name, e.amount, e.unit, kcal, e.proteinG, e.carbsG, e.fatG, e.productCode, e.recipeId, null,
            null, e.portionName, e.portionCount, e.portionNutrition, e.alcoholG,
            e.ownProductId, e.ownSnapshot, // ADR 0022 F28.3: an OWN entry is copied like an OFF one, with its snapshot and its link as stored
            e.micros, // ADR 0041 V8: a copy keeps the stored micros as they are
            e.nova, // ADR 0042 row 12: and the stored NOVA group and its source (also in the QUICK fallback below)
        )
        return when {
            e.source != FoodSource.PLANNED -> plain
            e.fixedMealId != null && e.fixedMealId in fixedIds -> plain.copy(fixedMealId = e.fixedMealId)
            // A planned meal is the recipe once it is eaten: the same recipe and servings, no link to that day's plan.
            !e.fixedMealId.isNullOrEmpty() || e.recipeId.isNullOrEmpty() -> quick(plain)
            else -> plain.copy(source = FoodSource.MEALIE)
        }
    }

    /** A fixed meal that is gone, or a planned entry without a recipe, stays as what it was: a name and numbers. */
    private fun quick(e: NewFoodEntry) = e.copy(
        source = FoodSource.QUICK, amount = 1.0, unit = FoodUnit.SERVING, productCode = null, recipeId = null,
        portionName = null, portionCount = null, portionNutrition = null,
        micros = null, // ADR 0041 V8: QUICK has none
    )

    private fun FoodEntry.counted() = !hidden && !invalid
}
