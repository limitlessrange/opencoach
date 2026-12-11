package dev.garmincoach.core.food

import java.math.BigDecimal
import java.math.RoundingMode

/** The macros the coach may supply for a logged item (ADR 0022 F32); [wire] is the REST name, the order is the order of `filled`. */
enum class MacroField(val wire: String) {
    PROTEIN("proteinG"),
    CARBS("carbsG"),
    FAT("fatG"),
    ALCOHOL("alcoholG"),
}

/**
 * The four macro values of an entry after the fill (ADR 0022 F32.2): a field not in [filled] is the entry's own value
 * (possibly null); [filled] lists what the coach supplied.
 */
data class MacroFilled(val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val alcoholG: Double?, val filled: List<MacroField>)

/**
 * ADR 0022 F32.4: the pure rule that splits the known kcal of a QUICK or ESTIMATE entry over its empty macros, using the
 * model's estimate only for the split. Exact decimal arithmetic, so a value exactly on a boundary decides the same everywhere.
 * Never stores anything, never changes a known field.
 */
object MacroFill {
    private val PROTEIN_CARB_KCAL = BigDecimal(4)
    private val FAT_KCAL = BigDecimal(9)
    private val ALCOHOL_KCAL = BigDecimal(7)
    private val MIN_TOLERANCE = BigDecimal(20)
    private val TOLERANCE_SHARE = BigDecimal("0.15")
    private val HALF = BigDecimal("0.5")
    private val TWO = BigDecimal(2)
    private const val DIVISION_SCALE = 20

    /** F32.1: a counted QUICK or ESTIMATE entry with a name, a kcal and at least one of protein, carbs, fat null. */
    fun eligible(entry: FoodEntry): Boolean =
        (entry.source == FoodSource.QUICK || entry.source == FoodSource.ESTIMATE) && !entry.hidden && !entry.invalid && eligible(entry.nutrition())

    /** ADR 0022 F34.1: an item with a name that is not blank, a kcal and at least one of protein, carbs, fat null. */
    fun eligible(item: NutritionCandidate): Boolean =
        !item.name.isNullOrBlank() && item.kcal != null && (item.proteinG == null || item.carbsG == null || item.fatG == null)

    /**
     * What goes to the model (F32.3): `"{name}, {amount} {unit}"`, a QUICK entry always one serving. Nothing else of the entry.
     * The unit words: `g`, `ml`, `portie`/`porties` (nl), `serving`/`servings` (en); the amount a point decimal without trailing zeros.
     */
    fun describe(entry: FoodEntry, language: String?): String {
        if (entry.source == FoodSource.QUICK) return "${entry.name}, 1 ${if (language == "en") "serving" else "portie"}"
        return describe(entry.nutrition(), language)
    }

    /** F34.4: the item's own amount, also in servings (`Banaan, 1 portie`, `Banaan, 2 servings`). */
    fun describe(item: NutritionCandidate, language: String?): String {
        val english = language == "en"
        val value = checkNotNull(item.amount) { "describe needs an item that passed S1 (amount)" }
        val name = checkNotNull(item.name) { "describe needs an eligible item (name)" }
        val amount = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
        val unit = when (item.unit) {
            FoodUnit.GRAM -> "g"
            FoodUnit.MILLILITRE -> "ml"
            FoodUnit.SERVING -> if (value == 1.0) (if (english) "serving" else "portie") else (if (english) "servings" else "porties")
        }
        return "$name, $amount $unit"
    }

    private fun FoodEntry.nutrition() = NutritionCandidate(name, amount, unit, kcal, proteinG, carbsG, fatG, alcoholG)

    /** The entry's macros after the fill, or null = refused (F32.4; the caller answers 422 `MACROS_NOT_ESTIMATED`). */
    fun fill(entry: FoodEntry, estimate: FoodEstimate): MacroFilled? = if (eligible(entry)) fill(entry.nutrition(), estimate) else null

    /** The item's macros after the fill, or null = refused (F32.4 over an item; F34.3). */
    fun fill(item: NutritionCandidate, estimate: FoodEstimate): MacroFilled? {
        if (!eligible(item)) return null
        val kcal = BigDecimal.valueOf(item.kcal ?: return null)
        if (estimate.items.isEmpty() || estimate.dropped > 0) return null

        val own = mapOf(
            MacroField.PROTEIN to item.proteinG?.let(BigDecimal::valueOf),
            MacroField.CARBS to item.carbsG?.let(BigDecimal::valueOf),
            MacroField.FAT to item.fatG?.let(BigDecimal::valueOf),
            MacroField.ALCOHOL to item.alcoholG?.let(BigDecimal::valueOf),
        )
        val estimated = mapOf(
            MacroField.PROTEIN to everyItemKnows(estimate) { it.proteinG },
            MacroField.CARBS to everyItemKnows(estimate) { it.carbsG },
            MacroField.FAT to everyItemKnows(estimate) { it.fatG },
            // Alcohol is "none known" when absent (as in S1), so the estimate's is the sum of what its items report.
            MacroField.ALCOHOL to estimate.items.fold(BigDecimal.ZERO) { sum, item -> sum + (item.alcoholG?.let(BigDecimal::valueOf) ?: BigDecimal.ZERO) },
        )
        val targets = MacroField.entries.mapNotNull { field ->
            val value = estimated[field] ?: return@mapNotNull null
            if (own[field] != null) null
            else if (field == MacroField.ALCOHOL && value.signum() <= 0) null
            else field to value
        }.toMap()
        if (targets.isEmpty()) return null

        val ek = own.entries.sumOf { (field, value) -> value?.let { it * factor(field) } ?: BigDecimal.ZERO }
        val ef = targets.entries.sumOf { (field, value) -> value * factor(field) }
        val tolerance = MIN_TOLERANCE.max(kcal * TOLERANCE_SHARE)
        val balanced = listOf(MacroField.PROTEIN, MacroField.CARBS, MacroField.FAT).all { own[it] != null || it in targets }

        val values: Map<MacroField, BigDecimal> = if (balanced) {
            val remainder = kcal - ek
            if (ef.signum() == 0) {
                if (remainder.abs() > tolerance) return null
                targets.mapValues { BigDecimal.ZERO.setScale(1) }
            } else {
                // s = remainder / ef must lie in [0.5, 2], checked without dividing: ef > 0.
                if (remainder < ef * HALF || remainder > ef * TWO) return null
                targets.mapValues { (_, value) -> (value * remainder).divide(ef, DIVISION_SCALE, RoundingMode.HALF_UP).setScale(1, RoundingMode.HALF_UP) }
            }
        } else {
            if (ek + ef > kcal + tolerance) return null
            targets.mapValues { (_, value) -> value.setScale(1, RoundingMode.HALF_UP) }
        }

        fun merged(field: MacroField): Double? = (own[field] ?: values[field])?.toDouble()
        val result = MacroFilled(
            merged(MacroField.PROTEIN), merged(MacroField.CARBS), merged(MacroField.FAT), merged(MacroField.ALCOHOL),
            MacroField.entries.filter { it in values },
        )
        val candidate = NutritionCandidate(item.name, item.amount, item.unit, item.kcal, result.proteinG, result.carbsG, result.fatG, result.alcoholG)
        if (NutritionValidator.check(candidate, NutritionOrigin.ENTERED).violation != null) return null
        return result
    }

    /** The sum of a macro over all items, or null when any item does not know it. */
    private fun everyItemKnows(estimate: FoodEstimate, of: (EstimatedItem) -> Double?): BigDecimal? {
        var sum = BigDecimal.ZERO
        for (item in estimate.items) sum += BigDecimal.valueOf(of(item) ?: return null)
        return sum
    }

    private fun factor(field: MacroField) = when (field) {
        MacroField.PROTEIN, MacroField.CARBS -> PROTEIN_CARB_KCAL
        MacroField.FAT -> FAT_KCAL
        MacroField.ALCOHOL -> ALCOHOL_KCAL
    }
}
