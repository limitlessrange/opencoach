package dev.garmincoach.core.food

import java.text.Normalizer
import kotlin.math.roundToLong

/**
 * The fixed list of natural portions (ADR 0030 section 1). [wire] is the Dutch singular and what the REST contract, the model
 * schemas and `food_entry.portion_name` carry; the other words are what a person (or a model) may write for it.
 */
enum class Portion(
    val wire: String,
    val nlOne: String,
    val nlMany: String,
    val enOne: String,
    val enMany: String,
) {
    PLAKJE("plakje", "plakje", "plakjes", "slice", "slices"),
    STUK("stuk", "stuk", "stuks", "piece", "pieces"),
    BOTERHAM("boterham", "boterham", "boterhammen", "slice of bread", "slices of bread"),
    EETLEPEL("eetlepel", "eetlepel", "eetlepels", "tablespoon", "tablespoons"),
    THEELEPEL("theelepel", "theelepel", "theelepels", "teaspoon", "teaspoons"),
    KOPJE("kopje", "kopje", "kopjes", "cup", "cups"),
    GLAS("glas", "glas", "glazen", "glass", "glasses"),
    SCHAALTJE("schaaltje", "schaaltje", "schaaltjes", "small bowl", "small bowls"),
    BORD("bord", "bord", "borden", "plate", "plates"),
    PORTIE("portie", "portie", "porties", "serving", "servings"),
    ;

    /** Every word that names this portion, longest first so that "slice of bread" is tried before "slice". */
    val words: List<String> get() = listOf(nlOne, nlMany, enOne, enMany).distinct()

    companion object {
        private val BY_WORD: Map<String, Portion> = entries.flatMap { p -> p.words.map { it to p } }.toMap()

        /** Every word of every portion, longest first, for matching inside a label. */
        private val LONGEST_FIRST: List<Pair<String, Portion>> = BY_WORD.toList().sortedByDescending { it.first.length }

        /** The portion a [word] (any language, singular or plural, any case) names; null for anything else. */
        fun parse(word: String?): Portion? = word?.trim()?.lowercase()?.let(BY_WORD::get)

        /** The first portion named in free [text] ("1 plakje (12 g)", "2 slices (30g)"), matched as whole words. */
        fun inText(text: String): Pair<Portion, Double>? {
            val lower = text.lowercase()
            for ((word, portion) in LONGEST_FIRST) {
                val match = Regex("(?<![\\p{L}])(?:(\\d+(?:[.,]\\d+)?)\\s*)?${Regex.escape(word)}(?![\\p{L}])").find(lower) ?: continue
                val count = match.groupValues[1].replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                return portion to count
            }
            return null
        }
    }
}

/**
 * One portion of a food: its [name] ([Portion.wire]) and what ONE of it weighs ([grams]) or holds ([ml]); exactly one of the two is set.
 * The unit of an item that counts this portion follows from it.
 */
data class PortionSize(val name: String, val grams: Double?, val ml: Double?) {
    init {
        require((grams != null) != (ml != null)) { "a portion has grams or ml, not both and not neither" }
        require(PortionBounds.sizeOk(name, perPortion)) { "a portion is more than 0 and within its limit" }
    }

    val perPortion: Double get() = grams ?: checkNotNull(ml)
    val unit: FoodUnit get() = if (ml != null) FoodUnit.MILLILITRE else FoodUnit.GRAM

    companion object {
        /** The size, or null when the unit is not g or ml or the number is out of [PortionBounds]. The one way for untrusted input to become a [PortionSize]. */
        fun of(name: String, perPortion: Double, unit: FoodUnit): PortionSize? {
            if (!PortionBounds.sizeOk(name, perPortion)) return null
            return when (unit) {
                FoodUnit.GRAM -> PortionSize(name, perPortion, null)
                FoodUnit.MILLILITRE -> PortionSize(name, null, perPortion)
                FoodUnit.SERVING -> null
            }
        }

        /** Like [of] for a `{grams, ml}` pair as the model or a client writes it: exactly one positive number, else null. */
        fun orNull(name: String, grams: Double?, ml: Double?): PortionSize? = when {
            grams != null && ml == null -> of(name, grams, FoodUnit.GRAM)
            ml != null && grams == null -> of(name, ml, FoodUnit.MILLILITRE)
            else -> null
        }
    }
}

/** ADR 0030 limits, shared by every path: grams or ml of ONE portion above 0 and at most 500 (bord and portie 1000), a count above 0 and at most 100. */
object PortionBounds {
    const val MAX_SIZE = 500.0
    const val MAX_SIZE_LARGE = 1000.0
    const val MAX_COUNT = 100.0

    fun maxSize(name: String): Double = if (Portion.parse(name).let { it == Portion.BORD || it == Portion.PORTIE }) MAX_SIZE_LARGE else MAX_SIZE

    fun sizeOk(name: String, perPortion: Double): Boolean = perPortion.isFinite() && perPortion > 0.0 && perPortion <= maxSize(name)

    fun countOk(count: Double): Boolean = count.isFinite() && count > 0.0 && count <= MAX_COUNT
}

/** The built-in fallback of ADR 0030 section 2.4: a few common portions. A fallback, never the source of truth. */
object PortionDefaults {
    private const val CHEESE_SLICE_G = 20.0
    private const val COLD_CUT_SLICE_G = 10.0
    private val CHEESE_WORDS = listOf("kaas", "cheese")

    fun size(portion: Portion, foodName: String): PortionSize? = when (portion) {
        Portion.EETLEPEL -> PortionSize(portion.wire, 15.0, null)
        Portion.THEELEPEL -> PortionSize(portion.wire, 5.0, null)
        Portion.BOTERHAM -> PortionSize(portion.wire, 35.0, null)
        Portion.PLAKJE -> PortionSize(portion.wire, if (CHEESE_WORDS.any { FoodKeys.of(foodName).contains(it) }) CHEESE_SLICE_G else COLD_CUT_SLICE_G, null)
        Portion.GLAS -> PortionSize(portion.wire, null, 200.0)
        Portion.KOPJE -> PortionSize(portion.wire, null, 150.0)
        Portion.STUK, Portion.SCHAALTJE, Portion.BORD, Portion.PORTIE -> null
    }
}

/** `food_portion_memory.food_key` (ADR 0030 section 4). */
object FoodKeys {
    private val DIACRITICS = Regex("\\p{M}+")
    private val NON_WORD = Regex("[^a-z0-9]+")
    private const val MIN_PLURAL_WORD = 4
    private const val MIN_EN_WORD = 6

    /** The product code when known, else [of] the name. */
    fun of(productCode: String?, name: String): String = productCode?.takeIf { it.isNotBlank() } ?: of(name)

    /**
     * Lower case, no accents, single spaces, each word singular as far as a plain rule gets it ("boterhammen" -> "boterham",
     * "plakjes" -> "plakje"; "kaas" and "kalkoen" stay). Best effort: the key only has to be the same every time the same food is written.
     */
    fun of(name: String): String = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(DIACRITICS, "").split(NON_WORD)
        .filter { it.isNotEmpty() }.joinToString(" ") { singular(it) }

    private fun singular(word: String): String = when {
        // "boterhammen" -> "boterham", "kippen" -> "kip": the doubled consonant of a Dutch plural. "kalkoen" stays "kalkoen".
        word.length >= MIN_EN_WORD && word.endsWith("en") && doubled(word.dropLast(2)) -> word.dropLast(3)
        // "plakjes" -> "plakje", "appels" -> "appel"; not "kaas", "ananas", "hummus", "mais" (a vowel before the s is part of the word)
        word.length >= MIN_PLURAL_WORD && word.endsWith("s") && word[word.length - 2] in "ejklmnprt" -> word.dropLast(1)
        else -> word
    }

    private fun doubled(stem: String): Boolean = stem.length >= 2 && stem.last() == stem[stem.length - 2] && stem.last() !in "aeiou"
}

/** The amount of an item that counts a portion: [count] x [PortionSize.perPortion], rounded to two decimals. */
internal fun portionAmount(count: Double, size: PortionSize): Double = (count * size.perPortion * 100.0).roundToLong() / 100.0
