package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.FoodDay
import dev.garmincoach.mobile.api.FoodUnit
import dev.garmincoach.mobile.api.IntakeSource
import dev.garmincoach.mobile.api.MicroDayDto
import dev.garmincoach.mobile.api.MicroKind
import dev.garmincoach.mobile.api.MicroNutrientDto
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.micros
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.round

/**
 * ADR 0041 (vitamins and minerals): every decision the screens make about micronutrients, as pure functions: which nutrients show, in which
 * group and order, the number format (section 8), the lower-bound wording (section 7), the scaling of an item's micros when its amount is
 * edited (section 8, V8) and what the day block says in each state. The server counts the day (V12): nothing here sums across entries.
 */
object Micros {
    enum class Group { FIBRE, VITAMINS, MINERALS }

    /** One nutrient of section 1: wire id, wire unit (`g`, `mg`, `ug`), the reference intake, its kind and the group it is shown in. */
    data class Def(val id: String, val unit: String, val reference: Double, val kind: MicroKind, val group: Group)

    /** Section 1 in display order: the contract. An id the server sends that is not here is ignored in display. */
    val SET: List<Def> = listOf(
        Def("fibre", "g", 30.0, MicroKind.GOAL, Group.FIBRE),
        Def("vitaminA", "ug", 800.0, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminB1", "mg", 1.1, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminB2", "mg", 1.4, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminB3", "mg", 16.0, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminB6", "mg", 1.4, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminB9", "ug", 200.0, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminB12", "ug", 2.5, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminC", "mg", 80.0, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminD", "ug", 5.0, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminE", "mg", 12.0, MicroKind.GOAL, Group.VITAMINS),
        Def("vitaminK", "ug", 75.0, MicroKind.GOAL, Group.VITAMINS),
        Def("calcium", "mg", 800.0, MicroKind.GOAL, Group.MINERALS),
        Def("iron", "mg", 14.0, MicroKind.GOAL, Group.MINERALS),
        Def("magnesium", "mg", 375.0, MicroKind.GOAL, Group.MINERALS),
        Def("phosphorus", "mg", 700.0, MicroKind.GOAL, Group.MINERALS),
        Def("potassium", "mg", 2000.0, MicroKind.GOAL, Group.MINERALS),
        Def("zinc", "mg", 10.0, MicroKind.GOAL, Group.MINERALS),
        Def("iodine", "ug", 150.0, MicroKind.GOAL, Group.MINERALS),
        Def("selenium", "ug", 55.0, MicroKind.GOAL, Group.MINERALS),
        Def("salt", "g", 6.0, MicroKind.MAX, Group.MINERALS),
    )

    private val BY_ID: Map<String, Def> = SET.associateBy { it.id }

    fun def(id: String): Def? = BY_ID[id]

    // ---- the micros of an item ----

    /** The known values of [micros] that section 1 knows (finite, not negative), in section 1 order; null / unknown ids / junk leave nothing. */
    fun known(micros: Map<String, Double>?): List<Pair<Def, Double>> =
        if (micros == null) emptyList() else SET.mapNotNull { d -> micros[d.id]?.takeIf { it.isFinite() && it >= 0 }?.let { d to it } }

    /** `food.micros.itemToggle`'s number: how many nutrients the item knows. 0 = no row at all. */
    fun knownCount(micros: Map<String, Double>?): Int = known(micros).size

    /** The collapsed row's label, "Vitamines en mineralen · 6 bekend"; null when the item knows none (no row). */
    fun itemToggle(micros: Map<String, Double>?, lang: Lang): String? =
        knownCount(micros).takeIf { it > 0 }?.let { fill(lang, "food.micros.itemToggle", "n" to it.toString()) }

    /**
     * One line of an opened item block: the name, the amount in its unit and the percent of the reference intake. [strong] are the parts of
     * [amount] in the numbers' weight: the quantities only, never "van max." (design review W1 A1).
     */
    data class ItemRow(val id: String, val name: String, val amount: String, val percent: String?, val spoken: String, val strong: List<String> = emptyList())

    /** A maximum (salt) reads "0,2 g van max. 6 g" and has no percent line (review A1 S5: it has no daily value to be a percent of). */
    fun itemRows(micros: Map<String, Double>?, lang: Lang): List<ItemRow> = known(micros).map { (d, v) ->
        val name = lang.micros["food.micro.${d.id}"]
        val plain = amountText(v, d.unit, lang)
        if (d.kind == MicroKind.MAX) {
            val max = referenceText(d.reference, d.unit, lang)
            val amount = fill(lang, "food.micros.ofMax", "value" to plain, "max" to max)
            ItemRow(d.id, name, amount, null, FoodText.plain("$name, $amount"), listOf(plain, max))
        } else {
            val pct = fill(lang, "food.micros.ofReference", "pct" to percentOf(v, d.reference).toString())
            ItemRow(d.id, name, plain, pct, FoodText.plain("$name, $plain, $pct"), listOf(plain))
        }
    }

    /** Whole percent of [reference], half up (the server rounds the day the same way). */
    fun percentOf(amount: Double, reference: Double): Int = if (reference <= 0) 0 else floor(100 * amount / reference + 0.5).toInt()

    // ---- scaling (V8): the one helper of the estimate list and the fixed meal editor ----

    private fun r3(v: Double): Double = round(v * 1000) / 1000

    /**
     * [micros] of an item that was [oldAmount] [oldUnit] and is now [newAmount] [newUnit]: every value times new / old, rounded to 0.001. A unit change drops
     * them (null: 40 g and 1 serving are not a ratio); so does an amount that is not above 0 (nothing to scale to) or an item with no old amount. Only
     * section 1 ids with a usable value stay; none left = null (never an empty map: unknown is not 0).
     */
    fun scale(micros: Map<String, Double>?, oldAmount: Double, oldUnit: FoodUnit, newAmount: Double?, newUnit: FoodUnit): Map<String, Double>? {
        val clean = clean(micros) ?: return null
        if (oldUnit != newUnit) return null
        if (newAmount == null || !newAmount.isFinite() || newAmount <= 0 || !oldAmount.isFinite() || oldAmount <= 0) return null
        if (newAmount == oldAmount) return clean
        val f = newAmount / oldAmount
        return clean.mapValues { r3(it.value * f) }.takeIf { it.isNotEmpty() }
    }

    /**
     * ADR 0041 section 8 ("Aanpassen" of an estimate item): the micros follow the KCAL. [micros] of an item that opened at [oldKcal] and now says [newKcal]
     * are scaled by new / old kcal, so an amount edit that leaves the kcal alone leaves the micros alone, and a counted-portion edit (the kcal follows
     * the count) scales them. Opened kcal not above 0 or unknown: new / old amount ([scale]). A unit change drops them, so does a new kcal that is not
     * above 0 or unknown (nothing to follow). Same rounding and cleaning as [scale]; none left = null.
     */
    fun followKcal(
        micros: Map<String, Double>?, oldKcal: Double?, newKcal: Double?, oldAmount: Double, oldUnit: FoodUnit, newAmount: Double?, newUnit: FoodUnit,
    ): Map<String, Double>? {
        if (oldKcal == null || !oldKcal.isFinite() || oldKcal <= 0) return scale(micros, oldAmount, oldUnit, newAmount, newUnit)
        val clean = clean(micros) ?: return null
        if (oldUnit != newUnit) return null
        if (newKcal == null || !newKcal.isFinite() || newKcal <= 0) return null
        if (newKcal == oldKcal) return clean
        val f = newKcal / oldKcal
        return clean.mapValues { r3(it.value * f) }.takeIf { it.isNotEmpty() }
    }

    /** [micros] with only the usable section 1 values, in section 1 order; null when none. */
    fun clean(micros: Map<String, Double>?): Map<String, Double>? =
        known(micros).associate { (d, v) -> d.id to v }.takeIf { it.isNotEmpty() }

    // ---- number format (section 8) ----

    private val NBSP = FoodText.NBSP

    /** `food.micros.unit.<unit>`: `g`, `mg`, `µg`; a unit this app does not know is shown as sent. */
    fun unitWord(unit: String, lang: Lang): String = if (lang.micros.has("food.micros.unit.$unit")) lang.micros["food.micros.unit.$unit"] else unit

    /** g one decimal; mg and µg one decimal below 10, else whole. The number never parts from its unit. */
    fun amountText(value: Double, unit: String, lang: Lang): String {
        val oneDecimal = round(value * 10) / 10
        val digits = if (unit == "g" || oneDecimal < 10) 1 else 0
        return formatNumber(value, lang, digits) + NBSP + unitWord(unit, lang)
    }

    /** The maximum a value is "of" ("van max. 6 g"): a whole number stays whole, else the section 8 format. */
    private fun referenceText(reference: Double, unit: String, lang: Lang): String =
        if (reference == round(reference)) formatNumber(reference, lang, 0) + NBSP + unitWord(unit, lang) else amountText(reference, unit, lang)

    private fun fill(lang: Lang, key: String, vararg vars: Pair<String, String>): String =
        FoodText.nb(PlanText.fill(lang.micros[key], vars.toMap()))

    // ---- the day (sections 6 and 7) ----

    enum class DayState { NONE, PARTIAL, FULL }

    /** The filled share of a bar's track (review W1): a known 0 draws an empty track; any positive value shows at least a 2 % sliver, never more than the track. */
    fun barShare(fraction: Float): Float = if (fraction <= 0f) 0f else fraction.coerceIn(0.02f, 1f)

    /**
     * One shown nutrient of the day (review A1, ADR section 8 Look): [value] is the name's line ("minstens 310 mg", "0,4 g van max. 6 g"); [strong] are the
     * parts of it that are numbers (the rest, "minstens", "van max.", is regular weight); [fraction] (0 to 1) is the bar, drawn to the known value only,
     * with [pct] ("45 %", `food.micros.pct`) at its end; a maximum (salt) has no [pct]. [detail] is the line under the bar, if any (`aboveMax`).
     * [spoken] keeps the whole sentence ("..., 45 % van de dagwaarde").
     */
    data class DayRow(
        val id: String, val name: String, val value: String, val strong: List<String>, val pct: String?, val detail: String?, val fraction: Float,
        val lowerBound: Boolean, val max: Boolean, val aboveMax: Boolean, val spoken: String,
    )

    /** The character ranges of [text] that carry weight: each of [parts] found in order (so "6 g" in "0,4 g van max. 6 g" is the second quantity, not part of the first). */
    fun strongRanges(text: String, parts: List<String>): List<IntRange> {
        var from = 0
        return parts.mapNotNull { p ->
            val at = text.indexOf(p, from).takeIf { it >= 0 } ?: return@mapNotNull null
            from = at + p.length
            at until from
        }
    }

    /** A group of rows; [heading] is null for fibre (no heading). */
    data class DayGroup(val group: Group, val heading: String?, val rows: List<DayRow>)

    data class DayView(
        val state: DayState,
        val title: String,
        val none: String?,
        val groups: List<DayGroup>,
        val coverage: String?,
        val unknownList: String?,
        val source: String?,
    )

    /**
     * The section of the Eten day (not on Vandaag, Week, Dagdoel or the coach cards): none unless the intake is GarminCoach's own entries (the server
     * sends null for GARMIN and NONE too). Then: null (no section at all) when the server sent no block (GARMIN or NONE intake, an older server) or nothing counted
     * (an empty day). [DayState.NONE] (no entry knows a value): the sentence only. Else the rows of the nutrients at least one entry knows (a lower bound
     * while `known < counted`), the coverage line, the one line naming the nutrients nobody knows, and the source footnote.
     */
    fun dayViewOf(day: FoodDay, lang: Lang): DayView? =
        if (day.intakeSource == IntakeSource.GARMINCOACH) dayView(day.micros, lang) else null

    /** [dayViewOf]'s rules on the block alone (the intake source is the day's). */
    fun dayView(block: MicroDayDto?, lang: Lang): DayView? {
        if (block == null || block.counted <= 0) return null
        val title = lang.micros["food.micros.title"]
        if (block.withAny <= 0) return DayView(DayState.NONE, title, lang.micros["food.micros.none"], emptyList(), null, null, null)
        val byId = block.nutrients.associateBy { it.id }
        val shown = SET.mapNotNull { d -> byId[d.id]?.let { d to it } }
        val rows = shown.filter { (_, n) -> n.known > 0 && n.amount != null && n.amount.isFinite() }.map { (d, n) -> d to row(d, n, block.counted, lang) }
        val unknown = shown.filter { (_, n) -> n.known <= 0 || n.amount == null }.map { (d, _) -> lang.micros["food.micro.${d.id}"] }
        val groups = Group.entries.mapNotNull { g ->
            val inGroup = rows.filter { it.first.group == g }.map { it.second }
            if (inGroup.isEmpty()) null else DayGroup(g, heading(g, lang), inGroup)
        }
        val full = block.withAny >= block.counted
        return DayView(
            if (full) DayState.FULL else DayState.PARTIAL, title, null, groups,
            if (full) fill(lang, "food.micros.coverageAll", "total" to block.counted.toString())
            else fill(lang, "food.micros.coverage", "known" to block.withAny.toString(), "total" to block.counted.toString()),
            if (unknown.isEmpty()) null else fill(lang, "food.micros.unknownList", "names" to unknown.joinToString(", ")),
            lang.micros["food.micros.source"],
        )
    }

    private fun heading(g: Group, lang: Lang): String? = when (g) {
        Group.FIBRE -> null
        Group.VITAMINS -> lang.micros["food.micros.group.vitamins"]
        Group.MINERALS -> lang.micros["food.micros.group.minerals"]
    }

    private fun row(d: Def, n: MicroNutrientDto, counted: Int, lang: Lang): DayRow {
        val amount = n.amount ?: 0.0
        val unit = n.unit.ifEmpty { d.unit }
        val reference = if (n.reference > 0) n.reference else d.reference
        val lower = n.known < counted
        val plain = amountText(amount, unit, lang)
        val value = if (lower) fill(lang, "food.micros.atLeast", "value" to plain) else plain
        val max = (n.kind.takeIf { it != MicroKind.UNKNOWN } ?: d.kind) == MicroKind.MAX
        val above = max && amount > reference
        val pct = (n.percent ?: percentOf(amount, reference).toDouble()).let { floor(it + 0.5).toInt() }
        val name = lang.micros["food.micro.${d.id}"]
        // GOAL: "310 mg" + "39 % van de dagwaarde". MAX (salt): one phrase "0,4 g van max. 6 g"; above the maximum the line adds aboveMax, in the
        // neutral text colour (the screen decides the colour: there is none to choose here).
        val shownValue = if (max) fill(lang, "food.micros.ofMax", "value" to value, "max" to referenceText(reference, unit, lang)) else value
        val detail = if (max) lang.micros["food.micros.aboveMax"].takeIf { above } else null
        val pctText = if (max) null else fill(lang, "food.micros.pct", "pct" to pct.toString())
        // The spoken sentence keeps the full words ("45 % van de dagwaarde"); the row shows the short "45 %".
        val spokenPct = if (max) null else fill(lang, "food.micros.ofReference", "pct" to pct.toString())
        val strong = if (max) listOf(plain, referenceText(reference, unit, lang)) else listOf(plain)
        val fraction = if (reference > 0) min(1.0, amount / reference).toFloat() else 0f
        return DayRow(d.id, name, shownValue, strong, pctText, detail, fraction, lower, max, above, FoodText.plain(listOfNotNull(name, shownValue, spokenPct, detail).joinToString(", ")))
    }
}
