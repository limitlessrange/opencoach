package dev.garmincoach.core.food

import dev.garmincoach.core.model.UserId
import dev.garmincoach.core.planner.PlanParser
import dev.garmincoach.core.port.OwnProductRepository
import java.time.Clock

/**
 * The person's own product per 100 g or 100 ml (ADR 0022 F28, `food_own_product`). Never mixed with Open Food Facts data (ODbL) and
 * never sent anywhere. [per100] always has a kcal; the macros and the alcohol are null when the person did not give them.
 */
data class OwnProduct(
    val id: Long,
    val name: String,
    val brand: String?,
    val barcode: String?,
    val unit: FoodUnit,
    val per100: Per100,
) {
    init {
        require(unit != FoodUnit.SERVING) { "An own product is per 100 g or 100 ml" }
        require(per100.kcal != null) { "An own product has calories" }
    }

    /** The client key of the product (ADR 0022 F28.3): its barcode, else `own:<id>`; never sent anywhere. */
    val code: String get() = barcode ?: foodKey

    /** The food key of the portion memory and the recent list (ADR 0030 PO3). */
    val foodKey: String get() = OwnFoodKeys.of(id)

    fun snapshot() = OwnSnapshot(unit, brand, per100)
}

/** What a person types into the own-product form, after [OwnProductService] cleaned and checked it. */
data class OwnProductDraft(
    val name: String,
    val brand: String?,
    val barcode: String?,
    val unit: FoodUnit,
    val per100: Per100,
)

/**
 * The product as it was when an entry was made (ADR 0022 F28.1 `own_snapshot`): an OWN entry edits its amount from this, never from the
 * live product, and an entry of a deleted product still can.
 */
data class OwnSnapshot(val unit: FoodUnit, val brand: String?, val per100: Per100)

object OwnFoodKeys {
    const val PREFIX = "own:"
    fun of(id: Long): String = "$PREFIX$id"
}

class OwnProductNotFoundException : RuntimeException("No such own product")

/** Another own product of the same user carries the barcode (409 BARCODE_TAKEN). */
class BarcodeTakenException : RuntimeException("An own product already has this barcode")

/** The person has [OwnProductService.MAX_PRODUCTS] own products (409 OWN_PRODUCT_LIMIT). */
class OwnProductLimitException : RuntimeException("The limit of own products is reached")

/**
 * ADR 0022 F28.2: the rules of the own products, in one function ([checked]). Every call names the user; another user's id answers like an
 * unknown one. Field errors are [InvalidNutritionException] with the field of the form.
 */
class OwnProductService(private val repository: OwnProductRepository, private val clock: Clock) {

    /** The user's products by name (case-insensitive), then id. */
    fun list(userId: UserId): List<OwnProduct> = repository.list(userId)

    /** @throws InvalidNutritionException @throws BarcodeTakenException @throws OwnProductLimitException */
    fun create(userId: UserId, draft: OwnProductDraft): OwnProduct {
        val checked = checked(draft)
        // Validation first (a 400 beats a 409), then the limit, then the barcode.
        if (repository.count(userId) >= MAX_PRODUCTS) throw OwnProductLimitException()
        checked.barcode?.let { if (repository.byBarcode(userId, it) != null) throw BarcodeTakenException() }
        return repository.insert(userId, checked, clock.instant())
    }

    /** Full replace. @throws OwnProductNotFoundException @throws InvalidNutritionException @throws BarcodeTakenException */
    fun replace(userId: UserId, id: Long, draft: OwnProductDraft): OwnProduct {
        val checked = checked(draft)
        repository.find(userId, id) ?: throw OwnProductNotFoundException()
        checked.barcode?.let { code -> repository.byBarcode(userId, code)?.takeIf { it.id != id }?.let { throw BarcodeTakenException() } }
        return repository.update(userId, id, checked, clock.instant()) ?: throw OwnProductNotFoundException()
    }

    /** Entries keep their copy (F28.4): the foreign key clears their link. @throws OwnProductNotFoundException */
    fun delete(userId: UserId, id: Long) {
        if (!repository.delete(userId, id)) throw OwnProductNotFoundException()
    }

    /**
     * The one validation function (F28.2). The order of the fields: name, brand, barcode, kcal, protein, carbs, fat, alcohol, then S1 on
     * (name, 100, unit, kcal, protein, carbs, fat, alcohol) as ENTERED, so the energy balance holds (field `macros`). The unit is already g or ml.
     */
    fun checked(draft: OwnProductDraft): OwnProductDraft {
        val name = PlanParser.clean(draft.name)
        if (name.isEmpty() || name.codePointCount(0, name.length) > MAX_TEXT) throw InvalidNutritionException(NutritionField.NAME)
        val brand = draft.brand?.let(PlanParser::clean)?.takeIf { it.isNotEmpty() }
        if (brand != null && brand.codePointCount(0, brand.length) > MAX_TEXT) throw InvalidNutritionException(NutritionField.BRAND)
        val barcode = draft.barcode?.trim()?.takeIf { it.isNotEmpty() }
        if (barcode != null && !BARCODE.matches(barcode)) throw InvalidNutritionException(NutritionField.BARCODE)
        if (draft.unit == FoodUnit.SERVING) throw InvalidNutritionException(NutritionField.AMOUNT)

        val per100 = draft.per100
        val kcal = per100.kcal
        if (kcal == null || !kcal.isFinite() || kcal < 0.0 || kcal > MAX_KCAL_PER_100) throw InvalidNutritionException(NutritionField.KCAL)
        for ((field, value) in listOf(
            NutritionField.PROTEIN to per100.proteinG, NutritionField.CARBS to per100.carbsG, NutritionField.FAT to per100.fatG, NutritionField.ALCOHOL to per100.alcoholG,
        )) {
            if (value != null && (!value.isFinite() || value < 0.0 || value > MAX_GRAMS_PER_100)) throw InvalidNutritionException(field)
        }
        val candidate = NutritionCandidate(name, PER_100, draft.unit, kcal, per100.proteinG, per100.carbsG, per100.fatG, per100.alcoholG)
        NutritionValidator.check(candidate, NutritionOrigin.ENTERED).violation?.let { throw InvalidNutritionException(it.field) }
        return OwnProductDraft(name, brand, barcode, draft.unit, per100)
    }

    companion object {
        const val MAX_PRODUCTS = 200
        const val MAX_TEXT = 120
        const val MAX_KCAL_PER_100 = 900.0
        const val MAX_GRAMS_PER_100 = 100.0
        private const val PER_100 = 100.0
        private val BARCODE = Regex("[0-9]{6,14}")
    }
}
