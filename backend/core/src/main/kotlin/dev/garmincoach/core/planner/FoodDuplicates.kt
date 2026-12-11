package dev.garmincoach.core.planner

import java.text.Normalizer
import java.util.Locale

/**
 * ADR 0025 A21.2: is a food item the coach is about to prepare already in the food log of that date? An entry matches an item when both have
 * the same normalised name (lower case, no accents, trimmed) or share a significant word: 3 or more letters, not a number, not a unit,
 * quantity or other word of [STOPWORDS]. So "Bud bier" matches "3 Halve Liter Bud", and "brood" never blocks "kipfilet".
 */
internal object FoodDuplicates {
    /** Words that say how much or join words, never what it is (Dutch and English): numbers are dropped by the tokenizer, not listed here. */
    val STOPWORDS: Set<String> = setOf(
        "met", "een", "het", "van", "the", "and", "with", "for", "per",
        "liter", "litre", "halve", "half", "gram", "gr", "kilo", "kg", "ml", "cl", "dl",
        "glas", "glazen", "kopje", "kopjes", "beker", "flesje", "fles", "blikje", "blik", "stuk", "stuks", "stukje", "stukjes",
        "plak", "plakje", "plakjes", "portie", "porties", "serving", "servings", "bord", "schaal", "handje", "eetlepel", "theelepel",
        "cup", "cups", "slice", "slices", "piece", "pieces",
    )

    private val ACCENTS = Regex("\\p{M}+")
    private val NON_LETTER = Regex("[^\\p{L}]+")
    private const val MIN_WORD = 3

    fun normalise(name: String): String = ACCENTS.replace(Normalizer.normalize(name.trim(), Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    /** The significant words of [name]: letters only (so a number or "615g" leaves nothing), at least [MIN_WORD] long, no stopword. */
    fun words(name: String): Set<String> =
        normalise(name).split(NON_LETTER).filter { it.length >= MIN_WORD && it !in STOPWORDS }.toSet()

    fun matches(item: String, entry: String): Boolean {
        val a = normalise(item)
        val b = normalise(entry)
        if (a.isNotEmpty() && a == b) return true
        return words(item).intersect(words(entry)).isNotEmpty()
    }
}
