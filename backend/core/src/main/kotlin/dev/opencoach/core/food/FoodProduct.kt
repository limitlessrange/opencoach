package dev.opencoach.core.food

import dev.opencoach.core.model.RawJson
import java.time.Instant

/** Nutrition per 100 g or 100 ml; null = unknown (ADR 0022 ruling F1.5). */
data class Per100(
    val kcal: Double?,
    val proteinG: Double?,
    val carbsG: Double?,
    val fatG: Double?,
    val alcoholG: Double? = null,
    /** ADR 0041: the micronutrients per 100 g or 100 ml (an OFF product's label values, wire units); null = none known. */
    val micros: Micros? = null,
)

/**
 * An Open Food Facts product (ADR 0022 sections 4 and 7). OFF data only, never mixed with another source and never
 * anything of a user. [unit] is [FoodUnit.GRAM] or [FoodUnit.MILLILITRE]; [servingG] is the serving in that unit.
 */
data class FoodProduct(
    val code: String,
    val name: String,
    val brand: String?,
    val per100: Per100,
    val servingG: Double?,
    val servingLabel: String?,
    val unit: FoodUnit,
    val raw: RawJson,
    /** ADR 0042: Open Food Facts' own `nova_group` (1..4, cleaned by the adapter); null = OFF has none. */
    val novaGroup: Int? = null,
    /**
     * ADR 0029 P5: the brands after [brand], as a fresh answer gives them ("Lidl" of a Maribel jar), only to recognise a named brand; never stored.
     * Of a cached product they are missing. That matters only for a scanned barcode whose brand is a second one: it then goes to the search, which
     * is always fresh, so the product is offered there instead of taken at once. Not worth a column.
     */
    val otherBrands: List<String> = emptyList(),
) {
    init {
        require(unit != FoodUnit.SERVING) { "A product is per 100 g or 100 ml" }
    }
}

/** What a barcode lookup found (ADR 0022 F28.3): an Open Food Facts product, or one of the user's own. */
sealed interface FoundProduct {
    data class Off(val product: FoodProduct) : FoundProduct
    data class Own(val product: OwnProduct) : FoundProduct
}

/** A cached product with the instant it was fetched (the 30-day refresh runs on use). */
data class StoredProduct(val product: FoodProduct, val fetchedAt: Instant)

/** Why Open Food Facts gave no product. */
class FoodSourceException(val kind: Kind) : RuntimeException("The product source answered: ${kind.name}") {
    enum class Kind {
        /** `product_not_found` (or a code that cannot be a barcode: nothing was asked). */
        NOT_FOUND,

        /** Our own server-wide limit is used up, or OFF said 429: nothing (more) was asked. */
        RATE_LIMITED,

        /** A 5xx, a timeout, a network error or an answer that is not OFF's. */
        UNAVAILABLE,
    }
}
