package dev.opencoach.core.food

import dev.opencoach.core.food.port.FoodPortionMemory
import dev.opencoach.core.food.port.RememberedPortion
import dev.opencoach.core.model.UserId
import java.time.Instant
import kotlin.math.roundToLong

/** The portion a product usually comes in, and how many of it make the default serving ("2 plakjes"). */
data class ProductPortion(val size: PortionSize, val count: Double)

/**
 * ADR 0030 section 2: where the grams of a portion come from. First that applies: the person's own memory of the food, an Open Food
 * Facts `serving_size` that names the portion, the portion the model gave, the built-in table. [memory] null = no memory (the rest still applies).
 */
class FoodPortions(private val memory: FoodPortionMemory? = null) {

    /** The size of one [portion] of the food (a product [productCode] when known, else [name]), or null when no source knows it. */
    fun resolve(userId: UserId, productCode: String?, name: String, portion: Portion, product: FoodProduct?, model: PortionSize?): PortionSize? {
        val keys = listOfNotNull(productCode, FoodKeys.of(name)).distinct()
        val unit = product?.unit ?: model?.unit ?: PortionDefaults.size(portion, name)?.unit ?: FoodUnit.GRAM
        // A row in another unit than the food's (g for a drink) is not used.
        val remembered = memory?.recall(userId, keys).orEmpty().filter { it.portionName == portion.wire && it.unit == unit }
            .minWithOrNull(compareBy<RememberedPortion> { keys.indexOf(it.foodKey) }.thenByDescending { it.updatedAt })
        remembered?.let { PortionSize.of(portion.wire, it.amount, it.unit) }?.let { return it }
        product?.let { offServing(it, portion) }?.let { return it }
        model?.takeIf { it.name == portion.wire }?.let { return it }
        return PortionDefaults.size(portion, name)
    }

    /**
     * [item] with its portion settled by [resolve]: the item counts [EstimatedItem.count] x the resolved size, the amount is computed here,
     * and the nutrition the model gave for ITS size is scaled to the new amount. An item without a (known) portion is returned as it is.
     */
    fun apply(userId: UserId, item: EstimatedItem, product: FoodProduct?): EstimatedItem {
        val modelSize = item.portion ?: return item
        val count = item.count ?: return item
        val portion = Portion.parse(modelSize.name) ?: return item
        val size = resolve(userId, product?.code, item.name, portion, product, modelSize)?.takeIf { it.unit == modelSize.unit } ?: modelSize
        val amount = portionAmount(count, size)
        val modelAmount = portionAmount(count, modelSize)
        // A model amount that rounds to 0 (count 0.001 of 1 g) has nothing to scale from: the item stays as the model gave it, never NaN or an exception.
        if (modelAmount <= 0.0 || amount <= 0.0) return item
        val ratio = amount / modelAmount
        if (!ratio.isFinite()) return item
        if (ratio == 1.0) return item.copy(amount = amount, unit = size.unit, portion = size)
        fun scaled(value: Double?) = value?.let { (it * ratio * TENTH).roundToLong() / TENTH }
        return item.copy(
            amount = amount, unit = size.unit, portion = size,
            kcal = (item.kcal * ratio * TENTH).roundToLong() / TENTH, proteinG = scaled(item.proteinG), carbsG = scaled(item.carbsG), fatG = scaled(item.fatG),
            alcoholG = scaled(item.alcoholG), micros = item.micros.scaledBy(ratio)?.rounded(),
        )
    }

    /** The portion of each product that the person remembered (newest), else the one its Open Food Facts serving names. One memory query. */
    fun forProducts(userId: UserId, products: Collection<FoodProduct>): Map<String, ProductPortion> {
        if (products.isEmpty()) return emptyMap()
        val remembered = memory?.recall(userId, products.map { it.code }).orEmpty().groupBy { it.foodKey }
        return products.mapNotNull { p ->
            // The person's own memory (in the product's unit) wins, and its count is 1: the label's count no longer says what they eat.
            val own = remembered[p.code].orEmpty().firstOrNull { it.unit == p.unit }?.let { r -> Portion.parse(r.portionName)?.let { PortionSize.of(it.wire, r.amount, r.unit) } }
            val label = p.servingLabel?.let(Portion::inText)
            val fromLabel = label?.let { (portion, count) -> p.servingG?.let { PortionSize.of(portion.wire, it / count, p.unit) }?.let { s -> ProductPortion(s, count) } }
            (own?.let { ProductPortion(it, 1.0) } ?: fromLabel)?.let { p.code to it }
        }.toMap()
    }

    /**
     * Remembers the size of the portion of a stored [entry] (ADR 0030 section 4). An entry without a portion, or whose size or count is out of
     * [PortionBounds] ([FoodEntry.portion] is then null), is not remembered.
     */
    fun remember(userId: UserId, entry: FoodEntry, now: Instant) {
        val size = entry.portion ?: return
        if (entry.portionCount?.let(PortionBounds::countOk) != true) return
        memory?.remember(userId, foodKeyOf(entry), size.name, size.perPortion, size.unit, now)
    }

    /**
     * ADR 0030 PO3: the portion each own product usually comes in for the person: only their own memory under `own:<id>` (an own product has
     * no label serving), in the product's unit, with count 1. A product without memory is absent.
     */
    fun forOwn(userId: UserId, products: Collection<OwnProduct>): Map<Long, ProductPortion> {
        if (products.isEmpty()) return emptyMap()
        val remembered = memory?.recall(userId, products.map { it.foodKey }).orEmpty().groupBy { it.foodKey }
        return products.mapNotNull { p ->
            val size = remembered[p.foodKey].orEmpty().firstOrNull { it.unit == p.unit }?.let { r -> Portion.parse(r.portionName)?.let { PortionSize.of(it.wire, r.amount, r.unit) } }
            size?.let { p.id to ProductPortion(it, 1.0) }
        }.toMap()
    }

    /** The food key of a stored entry: `own:<id>` while its own product exists, else the product code, else the normalised name (PO3). */
    private fun foodKeyOf(entry: FoodEntry): String =
        if (entry.source == FoodSource.OWN && entry.ownProductId != null) OwnFoodKeys.of(entry.ownProductId) else FoodKeys.of(entry.productCode, entry.name)

    private fun offServing(product: FoodProduct, portion: Portion): PortionSize? {
        val (named, count) = product.servingLabel?.let(Portion::inText) ?: return null
        val serving = product.servingG ?: return null
        return if (named == portion) PortionSize.of(portion.wire, serving / count, product.unit) else null
    }

    private companion object {
        const val TENTH = 10.0
    }
}
