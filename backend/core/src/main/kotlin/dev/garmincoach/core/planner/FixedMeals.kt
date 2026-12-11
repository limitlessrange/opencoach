package dev.garmincoach.core.planner

import dev.garmincoach.core.food.EstimatedItem
import dev.garmincoach.core.food.NutritionCandidate
import dev.garmincoach.core.food.NutritionOrigin
import dev.garmincoach.core.food.NutritionValidator
import dev.garmincoach.core.port.MealSlot
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

/**
 * A meal the person eats the same way on set weekdays (ADR 0022 F15). [id] is assigned by the server (blank = not yet);
 * [items] are the foods it consists of, each valid under S1.
 */
data class FixedMeal(
    val id: String,
    val slot: MealSlot,
    val name: String,
    val weekdays: List<DayOfWeek>,
    val items: List<EstimatedItem>,
    /** Server-set, read-only (ADR 0022 F15.4): the day this meal was made from entries already logged in its slot; `logged` there. */
    val madeFrom: LocalDate? = null,
    /** Server-set, read-only (F15.9): the day the meal was new; it applies to dates from then on, the past is never rewritten. */
    val since: LocalDate? = null,
) {
    /** The calories of all items together. */
    val kcal: Double get() = items.sumOf { it.kcal }

    /** The summed protein, null when any item does not know it (never "0 g" for nothing). */
    val proteinG: Double? get() = sumOrNull { it.proteinG }
    val carbsG: Double? get() = sumOrNull { it.carbsG }
    val fatG: Double? get() = sumOrNull { it.fatG }

    private fun sumOrNull(pick: (EstimatedItem) -> Double?): Double? =
        if (items.any { pick(it) == null }) null else items.sumOf { pick(it) ?: 0.0 }

    /** True when this meal is planned on [date]: a weekday of it, and not before [since] (F15.9). */
    fun appliesOn(date: LocalDate): Boolean = date.dayOfWeek in weekdays && (since == null || date >= since)

    /** True when the item list and name pass F15.1 (the id is checked by [FixedMeals.validate]). */
    internal fun isValid(): Boolean = name.isNotBlank() && name.codePointCount(0, name.length) <= FixedMeals.MAX_NAME &&
        weekdays.isNotEmpty() && weekdays.size == weekdays.distinct().size &&
        items.size in 1..FixedMeals.MAX_ITEMS &&
        items.all {
            NutritionValidator.check(NutritionCandidate(it.name, it.amount, it.unit, it.kcal, it.proteinG, it.carbsG, it.fatG, it.alcoholG), NutritionOrigin.ENTERED).violation == null
        }
}

/** The rules of the list of fixed meals (ADR 0022 F15.1). */
object FixedMeals {
    const val MAX_MEALS = 10
    const val MAX_ITEMS = 10
    const val MAX_NAME = 120
    private const val MAX_ID = 64

    /** A name as stored: control characters become spaces and the ends are trimmed, like other text (F15.9). */
    fun cleanName(text: String): String = PlanParser.clean(text)

    /** [meals] with an id for every meal that has none. */
    fun withIds(meals: List<FixedMeal>): List<FixedMeal> = meals.map { if (it.id.isBlank()) it.copy(id = UUID.randomUUID().toString()) else it }

    /**
     * `madeFrom` of ADR 0022 F15.4: a meal whose id is in [stored] keeps what is stored (the sent value is ignored); a new one gets
     * [today] when today is one of its weekdays and [hasEntries] says its slot already holds entries today, else nothing.
     */
    fun stampMadeFrom(meals: List<FixedMeal>, stored: List<FixedMeal>, today: LocalDate, hasEntries: (MealSlot) -> Boolean): List<FixedMeal> {
        val known = stored.associateBy { it.id }
        return meals.map { m ->
            val old = known[m.id]
            when {
                old != null -> m.copy(madeFrom = old.madeFrom, since = old.since)
                today.dayOfWeek in m.weekdays && hasEntries(m.slot) -> m.copy(madeFrom = today, since = today)
                else -> m.copy(madeFrom = null, since = today)
            }
        }
    }

    /** True when [meals] is a valid list: max [MAX_MEALS], each valid, ids distinct and not blank, one per (slot, weekday). */
    fun validate(meals: List<FixedMeal>): Boolean {
        if (meals.size > MAX_MEALS || !meals.all { it.isValid() && it.id.isNotBlank() && it.id.length <= MAX_ID }) return false
        if (meals.map { it.id }.distinct().size != meals.size) return false
        val taken = meals.flatMap { m -> m.weekdays.map { m.slot to it } }
        return taken.size == taken.distinct().size
    }

    /**
     * [meals] with [added] in it. A meal of the same slot that overlaps [added] gives up only the overlapping days (F15.9, ADR 0025
     * A9) and goes when none are left, so the result stays valid (one meal per slot and weekday).
     */
    fun with(meals: List<FixedMeal>, added: FixedMeal): List<FixedMeal> =
        meals.mapNotNull { m ->
            if (m.slot != added.slot) m else m.copy(weekdays = m.weekdays.filter { it !in added.weekdays }).takeIf { it.weekdays.isNotEmpty() }
        } + added

    /** The meal of [slot] that applies on [date], if any. */
    fun of(meals: List<FixedMeal>, slot: MealSlot, date: LocalDate): FixedMeal? = meals.firstOrNull { it.slot == slot && it.appliesOn(date) }
}
