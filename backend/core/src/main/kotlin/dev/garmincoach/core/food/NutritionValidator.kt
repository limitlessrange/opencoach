package dev.garmincoach.core.food

import java.math.BigDecimal

/**
 * What S1 looks at: one entry or estimate item. Null = missing (a macro may be unknown; kcal and amount must be present).
 * The unit is never null: REST/adapter parsing rejects an unknown unit before S1 (ADR 0022 ruling F3, field `amount`).
 */
data class NutritionCandidate(
    val name: String?,
    val amount: Double?,
    val unit: FoodUnit,
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    /** Grams of alcohol (ADR 0022 F27); null = none known (counted as 0 in the energy balance). */
    val alcoholG: Double? = null,
)

/** The field of a [NutritionViolation]; [wire] is the REST field name (`400 INVALID_NUTRITION` + `field`). */
enum class NutritionField(val wire: String) {
    NAME("name"),
    AMOUNT("amount"),
    KCAL("kcal"),
    PROTEIN("protein"),
    CARBS("carbs"),
    FAT("fat"),
    ALCOHOL("alcohol"),

    /** The 4/4/9/7 energy balance of the macros and alcohol against kcal. */
    MACROS("macros"),

    /** Own products only (ADR 0022 F28.2); S1 itself never returns them. */
    BRAND("brand"),
    BARCODE("barcode"),
}

data class NutritionViolation(val field: NutritionField, val reason: String)

/**
 * Where the values came from (ADR 0022 rulings F6.2 and F16): typed by a person, converted from a source, or estimated by
 * the model (describe, photo, the coach's food items).
 */
enum class NutritionOrigin { ENTERED, CONVERTED, ESTIMATED }

/**
 * The outcome of S1. [violation] is the first rule broken (null = storable). [macrosUnknown] is true only when the ONLY
 * failure was the energy balance, for a [NutritionOrigin.CONVERTED] candidate in either direction, or for a
 * [NutritionOrigin.ESTIMATED] one whose kcal is ABOVE the macro energy (F16: alcohol, as in beer or wine). Then store it with its
 * kcal and protein/carbs/fat as null (alcohol, polyols and fibre carry energy the 4/4/9 rule does not know).
 */
data class NutritionVerdict(val violation: NutritionViolation?, val macrosUnknown: Boolean = false)

/**
 * S1 Nutrition validity (ADR 0022 section 2): the ONE predicate for every stored entry and every estimate item shown to
 * the user. Entry points: POST/PATCH entries, estimate parsing, Garmin import, Mealie/OFF conversion. Pure.
 *
 * Valid when ALL hold:
 * - `0 <= kcal <= 3000`; protein, carbs and fat are `>= 0` (null = unknown, allowed);
 * - when all three macros are known, `|4*protein + 4*carbs + 9*fat - kcal| <= max(20, 0.15*kcal)`;
 * - amount `> 0` and `<= 3000` for g/ml or `<= 20` for servings;
 * - name at most 120 characters (code points), no control characters.
 * Every number must be finite. The macro rule is computed in exact decimal arithmetic, so a value exactly on the
 * boundary is valid on every platform.
 */
object NutritionValidator {
    const val MAX_KCAL = 3000.0
    const val MAX_AMOUNT_MASS_VOLUME = 3000.0
    const val MAX_AMOUNT_SERVINGS = 20.0
    const val MAX_NAME_CODE_POINTS = 120
    private val MIN_ENERGY_TOLERANCE = BigDecimal(20)
    private val ENERGY_TOLERANCE_SHARE = BigDecimal("0.15")
    private val PROTEIN_CARB_KCAL = BigDecimal(4)
    private val FAT_KCAL = BigDecimal(9)
    private val ALCOHOL_KCAL = BigDecimal(7)

    /**
     * ADR 0022 F27.2: whether [alcoholG] passes its own check against [kcal] (finite, not negative, `7 * alcoholG <= kcal + max(20, 0.15 * kcal)`).
     * A CONVERTED (Open Food Facts) entry drops an alcohol value that fails this; every other origin is refused by [check].
     */
    fun alcoholFits(alcoholG: Double, kcal: Double): Boolean {
        if (!alcoholG.isFinite() || alcoholG < 0.0 || !kcal.isFinite() || kcal < 0.0) return false
        val kcalExact = BigDecimal.valueOf(kcal)
        val allowed = MIN_ENERGY_TOLERANCE.max(kcalExact * ENERGY_TOLERANCE_SHARE)
        return BigDecimal.valueOf(alcoholG) * ALCOHOL_KCAL <= kcalExact + allowed
    }

    /** The first violation of an [NutritionOrigin.ENTERED] candidate, or null when valid. */
    fun validate(c: NutritionCandidate): NutritionViolation? = check(c, NutritionOrigin.ENTERED).violation

    /**
     * The one S1 function. The first violation is name, amount, kcal, protein, carbs, fat, then the energy balance as
     * macros. A [NutritionOrigin.CONVERTED] candidate failing only that last rule is accepted with
     * [NutritionVerdict.macrosUnknown] (ruling F6.2); so is a [NutritionOrigin.ESTIMATED] one whose kcal exceeds the macro
     * energy (ruling F16: energy the macros cannot explain, such as alcohol). Every other rule still rejects, and an
     * estimate whose macros carry MORE energy than its kcal stays rejected: nothing explains that.
     */
    fun check(c: NutritionCandidate, origin: NutritionOrigin): NutritionVerdict {
        val name = c.name.orEmpty()
        if (name.codePointCount(0, name.length) > MAX_NAME_CODE_POINTS) return rejected(NutritionField.NAME, "longer than $MAX_NAME_CODE_POINTS characters")
        if (name.codePoints().anyMatch { Character.getType(it) == Character.CONTROL.toInt() }) return rejected(NutritionField.NAME, "contains a control character")

        val unit = c.unit
        val amount = c.amount
        if (amount == null || !amount.isFinite() || amount <= 0.0) return rejected(NutritionField.AMOUNT, "must be greater than 0")
        val maxAmount = if (unit == FoodUnit.SERVING) MAX_AMOUNT_SERVINGS else MAX_AMOUNT_MASS_VOLUME
        if (amount > maxAmount) return rejected(NutritionField.AMOUNT, "above $maxAmount ${unit.wire}")

        val kcal = c.kcal
        if (kcal == null || !kcal.isFinite() || kcal < 0.0 || kcal > MAX_KCAL) return rejected(NutritionField.KCAL, "must be between 0 and ${MAX_KCAL.toInt()}")
        for ((field, value) in listOf(NutritionField.PROTEIN to c.proteinG, NutritionField.CARBS to c.carbsG, NutritionField.FAT to c.fatG)) {
            if (value != null && (!value.isFinite() || value < 0.0)) return rejected(field, "must be 0 or more")
        }

        val alcohol = c.alcoholG
        val kcalExact = BigDecimal.valueOf(kcal)
        val allowed = MIN_ENERGY_TOLERANCE.max(kcalExact * ENERGY_TOLERANCE_SHARE)
        if (alcohol != null) {
            if (!alcohol.isFinite() || alcohol < 0.0) return rejected(NutritionField.ALCOHOL, "must be 0 or more")
            if (BigDecimal.valueOf(alcohol) * ALCOHOL_KCAL > kcalExact + allowed) return rejected(NutritionField.ALCOHOL, "carries more energy than kcal")
        }

        val protein = c.proteinG
        val carbs = c.carbsG
        val fat = c.fatG
        if (protein != null && carbs != null && fat != null) {
            val alcoholEnergy = alcohol?.let { BigDecimal.valueOf(it) * ALCOHOL_KCAL } ?: BigDecimal.ZERO
            val energy = BigDecimal.valueOf(protein) * PROTEIN_CARB_KCAL + BigDecimal.valueOf(carbs) * PROTEIN_CARB_KCAL + BigDecimal.valueOf(fat) * FAT_KCAL + alcoholEnergy
            if ((energy - kcalExact).abs() > allowed) {
                val unexplainedEnergy = kcalExact > energy
                return when {
                    origin == NutritionOrigin.CONVERTED -> NutritionVerdict(null, macrosUnknown = true)
                    origin == NutritionOrigin.ESTIMATED && unexplainedEnergy -> NutritionVerdict(null, macrosUnknown = true)
                    else -> rejected(NutritionField.MACROS, "do not match kcal")
                }
            }
        }
        return NutritionVerdict(null)
    }

    private fun rejected(field: NutritionField, reason: String) = NutritionVerdict(NutritionViolation(field, reason))
}
