package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.FoodPortion
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.PortionWord
import dev.garmincoach.mobile.api.PortionWords
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.portion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Natural portions (ADR 0030): the fixed list of words, the stepper arithmetic and the proportional preview, mirrored from the web
 * (`frontend/lib/portions.ts`, `components/food/portionForm.ts`). Pure: no state, no fetch. The nutrition of ONE portion is the base the
 * preview multiplies, so typing a size or stepping a count never compounds.
 */
object Portions {
    /** The fixed list of ADR 0030 section 1 as a local copy: the first render, and what is used when `GET /api/food/portions` fails. */
    val FALLBACK: List<PortionWords> = listOf(
        entry("plakje", "plakje", "slice", "plakjes", "slices"),
        entry("stuk", "stuk", "piece", "stuks", "pieces"),
        entry("boterham", "boterham", "slice of bread", "boterhammen", "slices of bread"),
        entry("eetlepel", "eetlepel", "tablespoon", "eetlepels", "tablespoons"),
        entry("theelepel", "theelepel", "teaspoon", "theelepels", "teaspoons"),
        entry("kopje", "kopje", "cup", "kopjes", "cups"),
        entry("glas", "glas", "glass", "glazen", "glasses"),
        entry("schaaltje", "schaaltje", "small bowl", "schaaltjes", "small bowls"),
        entry("bord", "bord", "plate", "borden", "plates"),
        entry("portie", "portie", "serving", "porties", "servings"),
    )

    private fun entry(name: String, nlOne: String, enOne: String, nlMany: String, enMany: String) =
        PortionWords(name, PortionWord(nlOne, enOne), PortionWord(nlMany, enMany))

    const val MIN_COUNT = 0.5
    /** The amount of an entry never exceeds 3000 g/ml (S1), so a count stops there. */
    const val MAX_AMOUNT = 3000.0

    private fun pick(word: PortionWord, lang: Lang) = if (lang == Lang.NL) word.nl else word.en

    /** The word of a portion for a count: the singular for exactly 1, else the plural. An unknown name is shown as it is. */
    fun word(list: List<PortionWords>, name: String, count: Double, lang: Lang): String {
        val found = list.firstOrNull { it.name == name } ?: return name
        return pick(if (count == 1.0) found.singular else found.plural, lang)
    }

    /** The singular word, for a picker. */
    fun singular(list: List<PortionWords>, name: String, lang: Lang): String = word(list, name, 1.0, lang)

    /** "4 plakjes" (`portion.count`); the count never parts from its word. */
    fun countText(list: List<PortionWords>, name: String, count: Double, lang: Lang): String =
        countText(list, name, count, FoodText.trimmed(count, lang, 2), lang)

    /** The same with the count as the person typed it ([shown]); the word still follows the number. */
    fun countText(list: List<PortionWords>, name: String, count: Double, shown: String, lang: Lang): String =
        PlanText.fill(lang.portion["portion.count"].replace("{count} ", "{count}${FoodText.NBSP}"), mapOf("count" to shown, "portion" to word(list, name, count, lang)))

    /** "10 g per plakje" (`portion.grams`) or "150 ml per kopje" (`portion.ml`); null while the size is not a positive number. */
    fun perText(list: List<PortionWords>, portion: FoodPortion, lang: Lang): String? {
        val size = portion.size ?: return null
        val key = if (portion.unit == FoodUnit.G) "portion.grams" else "portion.ml"
        val shown = FoodText.trimmed(size, lang, 2)
        return FoodText.nb(PlanText.fill(lang.portion[key], mapOf("grams" to shown, "ml" to shown, "portion" to singular(list, portion.name, lang))))
    }

    private fun round2(n: Double): Double = round(n * 100) / 100

    /**
     * The next count of a - / + stepper: steps of 0.5 up to 1, steps of 1 above it, never below 0.5. A count that is not on the grid (a
     * typed 2.5) first lands on it: down goes to 2, up goes to 3.
     */
    fun step(count: Double, dir: Int): Double =
        if (dir > 0) round2(if (count < 1) floor(count * 2) / 2 + 0.5 else floor(count) + 1)
        else if (count <= 1) max(MIN_COUNT, round2(ceil(count * 2) / 2 - 0.5))
        else if (count == floor(count)) count - 1 else floor(count)

    /** The largest count whose amount stays within the S1 limit for a portion of [size]. */
    fun maxCount(size: Double): Double = max(MIN_COUNT, min(MAX_COUNT, floor(MAX_AMOUNT / size)))

    /** ADR 0030 PO1 c / PO2: a count is more than 0 and at most 100. */
    const val MAX_COUNT = 100.0

    fun countOk(count: Double?): Boolean = count != null && count > 0 && count <= MAX_COUNT

    /** ADR 0030 PO1 c: one portion is more than 0 and at most 500 g/ml (a bord and a portie 1000). */
    fun maxSize(name: String): Double = if (name == "bord" || name == "portie") 1000.0 else 500.0

    fun sizeOk(name: String, size: Double?): Boolean = size != null && size > 0 && size <= maxSize(name)

    /** `portion.sizeRange`: "Een portie is meer dan 0 en hoogstens 500 g." */
    fun sizeRangeText(name: String, unit: FoodUnit, lang: Lang): String =
        FoodText.nb(PlanText.fill(lang.portion["portion.sizeRange"], mapOf("max" to maxSize(name).toInt().toString(), "unit" to FoodText.unitWord(unit, lang))))

    /** The text after a - / + press; a blank or unreadable text steps from 1. */
    fun stepped(text: String, dir: Int, size: Double, lang: Lang): String =
        field(min(maxCount(size), step(countOf(text) ?: 1.0, dir)), lang)

    /** A count or size as text for an input: locale decimal separator, no grouping, at most two decimals (a 12,25 g plakje stays). */
    fun field(v: Double?, lang: Lang): String {
        if (v == null || !v.isFinite()) return ""
        val s = FoodText.trimmed(v, lang, 2)
        return if (lang == Lang.NL) s.replace(".", "") else s.replace(",", "")
    }

    /** The number in a typed text when it is above 0, else null (a count and a size share the rule). */
    fun countOf(text: String): Double? = FoodText.parseDecimal(text)?.takeIf { it.isFinite() && it > 0 }

    /** kcal and macros of ONE portion; null = unknown, which stays unknown at any count. */
    data class Per(val kcal: Double?, val protein: Double?, val carbs: Double?, val fat: Double?, val alcohol: Double? = null) {
        fun times(by: Double) = Per(kcal?.times(by), protein?.times(by), carbs?.times(by), fat?.times(by), alcohol?.times(by))

        /** Per one portion of a different weight: the nutrition follows the grams (a 15 g plakje has 1.5x the kcal of a 10 g one). */
        fun forSize(from: Double, to: Double): Per = if (from <= 0 || abs(from - to) < 1e-9) this else times(to / from)
    }

    /** What the nutrition fields say for [count] portions, divided back to one portion. */
    fun perOf(kcal: Double?, protein: Double?, carbs: Double?, fat: Double?, count: Double, alcohol: Double? = null): Per = Per(kcal, protein, carbs, fat, alcohol).times(1 / count)
}
