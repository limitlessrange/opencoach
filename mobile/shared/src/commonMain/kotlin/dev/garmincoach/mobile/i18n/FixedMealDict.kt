package dev.garmincoach.mobile.i18n

/**
 * The words of the fixed meals: ADR 0022 ruling F15.8 (user 2026-11-30, amended by the F15.9 review), copied verbatim, key by key.
 * `{name}` is a placeholder.
 * `FixedMealWordsParityTest` parses the ADR's F15.8 table and fails (never skips) when this file and the ADR differ by one
 * character or one key. `food.entry.note.FIXED` is in this table (and so here), not in [FoodDict].
 */
class FixedMealDict(private val words: Map<String, String>) {
    /** The raw template of [key]; a missing key is a programming error, caught by the parity test. */
    operator fun get(key: String): String = words[key] ?: error("missing fixed meal word: $key")
    val keys: Set<String> get() = words.keys

    /** [key] with its `{name}` placeholders filled. */
    fun w(key: String, vararg values: Pair<String, String>): String =
        values.fold(get(key)) { acc, (name, value) -> acc.replace("{$name}", value) }
}

val Lang.fixedMeal: FixedMealDict get() = if (this == Lang.NL) NlFixedMeal else EnFixedMeal

val NlFixedMeal = FixedMealDict(
    mapOf(
        "fixedMeal.title" to "Vaste maaltijden",
        "fixedMeal.line" to "{slot} · {name} · {kcal} kcal · {days}",
        "fixedMeal.everyDay" to "elke dag",
        "fixedMeal.empty" to "Eet je iets elke dag hetzelfde? Maak het vast vanuit Eten, of vraag het de coach.",
        "fixedMeal.edit" to "Vaste maaltijd",
        "fixedMeal.name" to "Naam",
        "fixedMeal.days" to "Dagen",
        "fixedMeal.remove" to "Vaste maaltijd verwijderen",
        "fixedMeal.makeFromSlot" to "Maak dit je vaste {slot}",
        "fixedMeal.made" to "{Slot} staat nu als vaste maaltijd in je plan.",
        "fixedMeal.overlap" to "Op {days} vervangt dit {name}.",
        "food.entry.note.FIXED" to "vaste maaltijd",
    ),
)

val EnFixedMeal = FixedMealDict(
    mapOf(
        "fixedMeal.title" to "Fixed meals",
        "fixedMeal.line" to "{slot} · {name} · {kcal} kcal · {days}",
        "fixedMeal.everyDay" to "every day",
        "fixedMeal.empty" to "Eat the same thing every day? Make it fixed from Food, or ask the coach.",
        "fixedMeal.edit" to "Fixed meal",
        "fixedMeal.name" to "Name",
        "fixedMeal.days" to "Days",
        "fixedMeal.remove" to "Remove fixed meal",
        "fixedMeal.makeFromSlot" to "Make this your fixed {slot}",
        "fixedMeal.made" to "{Slot} is now a fixed meal in your plan.",
        "fixedMeal.overlap" to "On {days} this replaces {name}.",
        "food.entry.note.FIXED" to "fixed meal",
    ),
)
