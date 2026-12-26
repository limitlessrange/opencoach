package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ApiException
import dev.opencoach.mobile.api.FixedMealItem
import dev.opencoach.mobile.api.FoodUnit
import dev.opencoach.mobile.api.MacroEstimate
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import kotlin.math.round

/**
 * The items of a fixed meal in the editor (ADR 0022 F28.7): each item's amount is editable, a changed amount scales the item's kcal,
 * protein, carbs, fat and alcohol linearly from the values it had when the editor opened (new / opened amount, rounded to 0.1 on save), and the
 * lines and the total follow. Pure, so the scaling is tested without a screen.
 */
object FixedMealItems {
    /** The unit of an item as the food forms know it (`serving` for anything unknown). */
    fun unitOf(item: FixedMealItem): FoodUnit = when (item.unit) { "g" -> FoodUnit.G; "ml" -> FoodUnit.ML; else -> FoodUnit.SERVING }

    /** F28.7b local bounds as S1: above 0 and at most 3000 g or ml, or 20 servings; null/unreadable fails. */
    fun amountOk(amount: Double?, unit: FoodUnit): Boolean = amount != null && amount.isFinite() && amount > 0 && amount <= (if (unit == FoodUnit.SERVING) 20.0 else 3000.0)

    private fun r1(v: Double): Double = round(v * 10) / 10

    /** [opened] at the new [amount]: every nutrient is the opened one times (amount / opened amount), rounded to 0.1; unknown stays unknown. */
    fun scaled(opened: FixedMealItem, amount: Double): FixedMealItem {
        if (opened.amount <= 0 || amount == opened.amount) return opened.copy(amount = amount)
        val f = amount / opened.amount
        fun s(v: Double?): Double? = v?.let { r1(it * f) }
        // ADR 0041 V15: the item's micros follow the amount through the one shared helper (it drops them on a unit change; this editor has none).
        val unit = unitOf(opened)
        return opened.copy(
            amount = amount, kcal = s(opened.kcal), proteinG = s(opened.proteinG), carbsG = s(opened.carbsG), fatG = s(opened.fatG), alcoholG = s(opened.alcoholG),
            micros = Micros.scale(opened.micros, opened.amount, unit, amount, unit),
        )
    }

    /** ADR 0041: the micros of [opened] at the typed [amount] (what the read-only block shows; null amount = as opened); null when the item knows none. */
    fun microsAt(opened: FixedMealItem, amount: Double?): Map<String, Double>? =
        if (amount == null) Micros.clean(opened.micros) else Micros.scale(opened.micros, opened.amount, unitOf(opened), amount, unitOf(opened))

    /** The unrounded nutrition shown on the line while typing (the rounding is for the save). */
    fun shown(opened: FixedMealItem, amount: Double?): FoodText.Nutrition {
        if (amount == null || opened.amount <= 0) return FoodText.Nutrition(opened.kcal, opened.proteinG, opened.carbsG, opened.fatG, opened.alcoholG)
        val f = amount / opened.amount
        fun s(v: Double?): Double? = v?.times(f)
        return FoodText.Nutrition(s(opened.kcal), s(opened.proteinG), s(opened.carbsG), s(opened.fatG), s(opened.alcoholG))
    }

    /**
     * F28.7a: the parts of an item's preview, starting at kcal (the amount is the field's, never repeated): kcal, protein, carbs, fat, alcohol
     * (unknown parts left out; alcohol only above 0). Each part keeps its word and value on one line (no-break spaces).
     */
    fun previewParts(n: FoodText.Nutrition, lang: Lang): List<String> {
        val kcal = n.kcal ?: return emptyList()
        return listOfNotNull(
            FoodText.kcalText(round(kcal), lang),
            n.protein?.let { FoodText.w(lang, "food.part.protein", "g" to FoodText.n(it, lang)) },
            n.carbs?.let { FoodText.w(lang, "food.part.carbs", "g" to FoodText.n(it, lang)) },
            n.fat?.let { FoodText.w(lang, "food.part.fat", "g" to FoodText.n(it, lang)) },
            FoodText.alcoholPart(n.alcohol, lang),
        ).map { it.replace(' ', FoodText.NBSP) }
    }

    /** The parts on one line: a separator never starts a line (the no-break space sits before the dot). */
    fun joined(parts: List<String>): String = parts.joinToString("${FoodText.NBSP}· ")

    /**
     * A part on a line of its own (accessibility sizes). Its own spaces do not break, which is right in the joined line; here a part can be
     * wider than the screen and then broke inside "38 g". So it may wrap between its words, and only the number stays with its unit.
     */
    fun stacked(part: String): String = part.replace(FoodText.NBSP, ' ').replace(NUMBER_UNIT, "$1${FoodText.NBSP}$2")

    private val NUMBER_UNIT = Regex("""(\d) (g|kcal)$""")

    fun preview(n: FoodText.Nutrition, lang: Lang): String = joined(previewParts(n, lang))

    /** The sum of [items] (each at its shown nutrition): a macro only when every item knows it (as `FixedMeal.proteinG`); kcal of the known; alcohol only above 0. */
    fun total(items: List<FoodText.Nutrition>): FoodText.Nutrition {
        fun every(pick: (FoodText.Nutrition) -> Double?): Double? = if (items.isEmpty() || items.any { pick(it) == null }) null else items.sumOf { pick(it) ?: 0.0 }
        return FoodText.Nutrition(
            kcal = items.mapNotNull { it.kcal }.takeIf { it.isNotEmpty() }?.sum(),
            protein = every { it.protein }, carbs = every { it.carbs }, fat = every { it.fat },
            alcohol = items.mapNotNull { it.alcohol }.takeIf { it.isNotEmpty() }?.sum(),
        )
    }

    /** `food.fixedItems.total`: "Samen: 520 kcal · eiwit 20 g ..."; null when no item knows a kcal. */
    fun totalLine(items: List<FoodText.Nutrition>, lang: Lang): String? {
        val parts = totalParts(items, lang)
        if (parts.isEmpty()) return null
        return FoodText.w(lang, "food.fixedItems.total", "preview" to joined(parts))
    }

    /** The parts of the total (as [previewParts]); empty when no item knows a kcal. */
    fun totalParts(items: List<FoodText.Nutrition>, lang: Lang): List<String> = previewParts(total(items), lang)

    /** "Samen:" alone: the head over the one-part-per-line total at an accessibility size. */
    fun totalHead(lang: Lang): String = FoodText.w(lang, "food.fixedItems.total", "preview" to "").trim()

    // ---- ADR 0022 F34: "Laat de coach schatten" for an item without protein, carbs or fat ----

    /** F34.1: a named item with a kcal and an unknown protein, carbs or fat. A null alcohol never makes an item eligible. */
    fun estimable(item: FixedMealItem): Boolean =
        item.name.trim().isNotEmpty() && item.kcal != null && (item.proteinG == null || item.carbsG == null || item.fatG == null)

    /** F34.6a: the macros the item does not know, in the order eiwit, koolhydraten, vet (as `FoodText.missingMacros` of an entry). */
    fun missingMacros(item: FixedMealItem, lang: Lang): List<String> = listOfNotNull(
        lang.food["food.macro.protein"].takeIf { item.proteinG == null },
        lang.food["food.macro.carbs"].takeIf { item.carbsG == null },
        lang.food["food.macro.fat"].takeIf { item.fatG == null },
    )

    /** F34.6a: `food.entry.note.kcalOnly` when all three are unknown, else `food.entry.note.unknown` naming them; null when all are known (as `FoodText.macroNote`). */
    fun marker(item: FixedMealItem, lang: Lang): String? {
        val missing = missingMacros(item, lang)
        return when {
            missing.isEmpty() -> null
            missing.size == 3 -> lang.food["food.entry.note.kcalOnly"]
            else -> FoodText.w(lang, "food.entry.note.unknown", "macros" to FoodText.andList(missing, lang))
        }
    }

    /** The parts of an item's line: the preview parts, then the marker (joined by [joined]; one per line at an accessibility size; never a line of its own). */
    fun lineParts(parts: List<String>, marker: String?): List<String> = parts + listOfNotNull(marker)

    /**
     * F34.6d: [sent] (the item as the POST sent it) with the fields named in `filled` set from the answer; a field not named keeps its value, an answer
     * value that is null sets nothing. Null when the item is unchanged, i.e. nothing was filled (the editor then shows no `food.entry.estimated`).
     */
    fun withFill(sent: FixedMealItem, answer: MacroEstimate): FixedMealItem? {
        fun pick(name: String, now: Double?, got: Double?): Double? = if (name in answer.filled && got != null) got else now
        val next = sent.copy(
            proteinG = pick("proteinG", sent.proteinG, answer.proteinG), carbsG = pick("carbsG", sent.carbsG, answer.carbsG),
            fatG = pick("fatG", sent.fatG, answer.fatG), alcoholG = pick("alcoholG", sent.alcoholG, answer.alcoholG),
        )
        return next.takeIf { it != sent }
    }

    /** F34.6f (e): a 404 without a code is an older server: the link goes, nothing is said. */
    private fun olderServer(e: ApiException): Boolean = e.status == 404 && e.code == null

    private val GONE_CODES = setOf("MACROS_KNOWN", "COACH_DISABLED", "COACH_UNAVAILABLE", "ESTIMATE_DAILY_LIMIT", "INVALID_NUTRITION")

    /**
     * F34.6f: the words of a refused estimate under the item. (a) the default (ESTIMATE_FAILED, INVALID_PARAMETER, a network error, a timeout, a 5xx,
     * any other code): `food.entry.estimateFailed`; (b) MODEL_BUSY: `error.MODEL_BUSY`; (c) MACROS_KNOWN, COACH_DISABLED, COACH_UNAVAILABLE,
     * ESTIMATE_DAILY_LIMIT and (d) INVALID_NUTRITION: their own `error.<code>`; (c2) MACROS_NOT_ESTIMATED: `food.fixedItems.notEstimated` (the entry
     * editor's `error.MACROS_NOT_ESTIMATED` says to fill it in yourself, which this editor cannot); (e) null = silent.
     */
    fun problemWords(e: ApiException, lang: Lang): String? = when {
        olderServer(e) -> null
        e.code == "MODEL_BUSY" -> lang.plan["error.MODEL_BUSY"]
        e.code == "MACROS_NOT_ESTIMATED" -> lang.food["food.fixedItems.notEstimated"]
        e.code in GONE_CODES -> lang.food["error.${e.code}"]
        else -> lang.food["food.entry.estimateFailed"]
    }

    /** F34.6f: (a) and (b) keep the link for a retry; (c), (c2), (d) and (e) remove it. */
    fun keepsLink(e: ApiException): Boolean = when {
        olderServer(e) -> false
        e.code == "MACROS_NOT_ESTIMATED" -> false
        e.code in GONE_CODES -> false
        else -> true
    }

    /** F34.6b: the spoken name of the link, `{name}, {link}`; busy `{name}, {estimate.working}` (", " as the amount field's label). */
    fun linkLabel(name: String, busy: Boolean, lang: Lang): String = "$name, ${lang.food[if (busy) "estimate.working" else "food.search.estimate"]}"

    /** `food.fixedItems.remove`: "{name} weghalen". */
    fun removeLabel(name: String, lang: Lang): String = FoodText.w(lang, "food.fixedItems.remove", "name" to name)
}
