package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.FixedMeal
import dev.garmincoach.mobile.api.FixedMealItem
import dev.garmincoach.mobile.api.FoodEntry
import dev.garmincoach.mobile.api.FoodSource
import dev.garmincoach.mobile.api.MealSlot
import dev.garmincoach.mobile.api.Weekday
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.fixedMeal

/** Fixed meals (ADR 0022 F15): their lines and the pure rules of making one from a logged slot. */
object FixedMealText {
    const val MAX_MEALS = 10
    const val MAX_ITEMS = 10
    const val MAX_NAME = 120

    val ALL_DAYS: List<Weekday> = (1..7).map { Weekday(it) }

    /** The `meal.*` word lower-cased for mid-sentence use (F15.8 `{slot}`). */
    fun slotWord(slot: MealSlot, lang: Lang): String = FoodText.slotName(slot, lang).lowercase()

    /** `fixedMeal.everyDay` for all seven days, else the short weekday names in week order, lower case in NL ("ma, wo") and as the EN dictionary has them ("Mon, Wed"), joined with ", " (F15.8). */
    fun daysText(days: List<Weekday>, lang: Lang): String = daysOf(days.map { it.iso }, lang)

    private fun daysOf(isoDays: List<Int>, lang: Lang): String {
        val set = isoDays.filter { it in 1..7 }.distinct().sorted()
        if (set.size == 7) return lang.fixedMeal["fixedMeal.everyDay"]
        // 2026-11-30 is a Monday.
        return set.joinToString(", ") { formatWeekdayShort(CalendarDate(2026, 11, 30).plusDays(it - 1L).toString(), lang) }
    }

    /** The days a [meal] of another fixed meal of the same slot would give up when [days] are taken: `fixedMeal.overlap` lines (F15.9). */
    fun overlapLines(others: List<FixedMeal>, slot: MealSlot, days: Set<Int>, lang: Lang): List<String> = others.mapNotNull { m ->
        if (m.slot != slot) return@mapNotNull null
        val shared = m.weekdays.map { it.iso }.filter { it in days }
        if (shared.isEmpty()) null else PlanText.nb(lang.fixedMeal.w("fixedMeal.overlap", "days" to daysOf(shared, lang), "name" to m.name))
    }

    fun kcal(meal: FixedMeal): Double = meal.items.sumOf { it.kcal ?: 0.0 }

    /** `fixedMeal.line`: "Ontbijt · Havermout · 520 kcal · elke dag". */
    fun line(meal: FixedMeal, lang: Lang): String = PlanText.nb(
        lang.fixedMeal.w(
            "fixedMeal.line",
            "slot" to FoodText.slotName(meal.slot, lang), "name" to meal.name, "kcal" to FoodText.n(kcal(meal), lang), "days" to daysText(meal.weekdays, lang),
        ),
    )

    /** `fixedMeal.made`: `{Slot}` is the slot word capitalised at the start of the sentence. */
    fun made(slot: MealSlot, lang: Lang): String = lang.fixedMeal.w("fixedMeal.made", "Slot" to FoodText.upperFirst(slotWord(slot, lang)))
    fun makeLabel(slot: MealSlot, lang: Lang): String = lang.fixedMeal.w("fixedMeal.makeFromSlot", "slot" to slotWord(slot, lang))

    /**
     * The entries of a slot that a fixed meal can be made of: GarminCoach entries only, 1 to 10, every one with calories. None when the
     * slot holds an entry that was itself logged from a fixed meal (F15.9: it is that meal already) or shows an unlogged fixed meal in [planned] (F33.4).
     */
    fun makeable(entries: List<FoodEntry>, planned: List<dev.garmincoach.mobile.api.PlannedMealItem> = emptyList()): List<FoodEntry>? {
        if (entries.any { it.fixedMealId != null }) return null
        // F33.4: also none while the slot shows an unlogged fixed meal of the day: one tap would replace the real fixed meal.
        if (planned.any { it.fixedMealId != null && it.pending }) return null
        val own = entries.filter { it.source != FoodSource.GARMIN && !it.hidden && !it.invalid }
        return own.takeIf { it.size in 1..MAX_ITEMS && it.all { e -> e.kcal != null } }
    }

    /** F15.7b: the name is the entries' names joined with " + " (max 120), the days are every day, the items are the entries' values. */
    fun fromEntries(slot: MealSlot, entries: List<FoodEntry>, lang: Lang): FixedMeal {
        val names = entries.map { FoodText.entryName(it, lang) }
        return FixedMeal(
            slot = slot,
            name = names.joinToString(" + ").take(MAX_NAME),
            weekdays = ALL_DAYS,
            items = entries.zip(names).map { (e, name) ->
                FixedMealItem(name.take(MAX_NAME), e.amount, e.unit.code.ifEmpty { "serving" }, e.kcal, e.proteinG, e.carbsG, e.fatG, e.alcoholG, Micros.clean(e.micros), Nova.sent(e.nova))
            },
        )
    }

    /**
     * Adds [made] to [meals] keeping at most one meal per (slot, weekday) (F15.1): a meal of the same slot gives up the days the
     * new one takes, and goes when none are left. At most [MAX_MEALS]; null when that would be exceeded.
     */
    fun withMeal(meals: List<FixedMeal>, made: FixedMeal): List<FixedMeal>? {
        val taken = made.weekdays.map { it.iso }.toSet()
        val kept = meals.mapNotNull { m ->
            if (m.slot != made.slot) m else m.copy(weekdays = m.weekdays.filter { it.iso !in taken }).takeIf { it.weekdays.isNotEmpty() }
        }
        return (kept + made).takeIf { it.size <= MAX_MEALS }
    }

    /** The editor's save: [updated] replaces the meal with its id; another meal of the slot gives up days it now shares. */
    fun withEdited(meals: List<FixedMeal>, updated: FixedMeal): List<FixedMeal> {
        val taken = updated.weekdays.map { it.iso }.toSet()
        return meals.mapNotNull { m ->
            when {
                m.id == updated.id -> updated
                m.slot != updated.slot -> m
                else -> m.copy(weekdays = m.weekdays.filter { it.iso !in taken }).takeIf { it.weekdays.isNotEmpty() }
            }
        }
    }

    /** The note of a logged fixed meal: `food.entry.note.FIXED`. */
    fun note(lang: Lang): String = lang.fixedMeal["food.entry.note.FIXED"]
}
