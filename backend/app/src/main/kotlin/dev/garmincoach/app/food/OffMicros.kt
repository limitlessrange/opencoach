package dev.garmincoach.app.food

import dev.garmincoach.core.food.Micro
import dev.garmincoach.core.food.MicroUnit
import dev.garmincoach.core.food.Micros
import dev.garmincoach.core.json.MiniJson
import java.math.BigDecimal

/**
 * ADR 0041 section 3 / ruling V5: the ONE pure mapping from an Open Food Facts product node (the untouched `raw`) to the micronutrients
 * per 100 g or ml, in wire units. The OFF fetch and the read of a cached `food_product` row both call [fromRaw], so every cached product
 * has micros at once (no column, no backfill).
 *
 * Only `nutriments.<key>_100g` counts (never `_value` or `_unit`) and only as a JSON number. OFF stores grams, so mg = g x 1e3 and
 * ug = g x 1e6; a value above 100 g per 100 g, a negative one or a non-number is unknown (that nutrient only). Salt is `salt_100g`, else
 * `sodium_100g` x 2.5 (1169/2011 Annex I point 11); folate is `vitamin-b9_100g`, else `folates_100g`. A key that is present but unusable
 * is unknown, it does not fall back to the second key.
 */
object OffMicros {
    private const val MAX_G_PER_100 = 100
    private const val SODIUM_TO_SALT = "2.5"
    private val MILLI = BigDecimal(1_000)
    private val MICRO = BigDecimal(1_000_000)

    /** The OFF key(s) of each nutrient in order of preference; salt and folate have two, salt's second one is sodium (times 2.5). */
    private val keys: Map<Micro, List<String>> = mapOf(
        Micro.FIBRE to listOf("fiber"),
        Micro.VITAMIN_A to listOf("vitamin-a"),
        Micro.VITAMIN_B1 to listOf("vitamin-b1"),
        Micro.VITAMIN_B2 to listOf("vitamin-b2"),
        Micro.VITAMIN_B3 to listOf("vitamin-pp"),
        Micro.VITAMIN_B6 to listOf("vitamin-b6"),
        Micro.VITAMIN_B9 to listOf("vitamin-b9", "folates"),
        Micro.VITAMIN_B12 to listOf("vitamin-b12"),
        Micro.VITAMIN_C to listOf("vitamin-c"),
        Micro.VITAMIN_D to listOf("vitamin-d"),
        Micro.VITAMIN_E to listOf("vitamin-e"),
        Micro.VITAMIN_K to listOf("vitamin-k"),
        Micro.CALCIUM to listOf("calcium"),
        Micro.IRON to listOf("iron"),
        Micro.MAGNESIUM to listOf("magnesium"),
        Micro.PHOSPHORUS to listOf("phosphorus"),
        Micro.POTASSIUM to listOf("potassium"),
        Micro.ZINC to listOf("zinc"),
        Micro.IODINE to listOf("iodine"),
        Micro.SELENIUM to listOf("selenium"),
        Micro.SALT to listOf("salt", "sodium"),
    )

    /** The micros per 100 of the `nutriments` object as JSON text; null when there is none, it cannot be read, or it holds no usable value. */
    fun fromNutrimentsJson(json: String?): Micros? {
        val nutriments = try {
            json?.let { MiniJson.parse(it) } as? Map<*, *>
        } catch (_: MiniJson.ParseException) {
            null
        } ?: return null
        return fromNutriments(nutriments)
    }

    /** The micros per 100 of a parsed `nutriments` object (numbers as [BigDecimal], as MiniJson reads them). */
    fun fromNutriments(nutriments: Map<*, *>): Micros? {
        val known = LinkedHashMap<Micro, Double>()
        for ((micro, names) in keys) {
            val grams = names.firstNotNullOfOrNull { name -> nutriments["${name}_100g"]?.let { name to it } } ?: continue
            val g = (grams.second as? BigDecimal)?.takeIf { it.signum() >= 0 && it <= BigDecimal(MAX_G_PER_100) } ?: continue
            val inG = if (grams.first == "sodium") g.multiply(BigDecimal(SODIUM_TO_SALT)) else g
            if (inG > BigDecimal(MAX_G_PER_100)) continue // sodium x 2.5 can pass the bound even when sodium did not
            known[micro] = when (micro.unit) {
                MicroUnit.G -> inG
                MicroUnit.MG -> inG.multiply(MILLI)
                MicroUnit.UG -> inG.multiply(MICRO)
            }.stripTrailingZeros().toDouble()
        }
        return Micros.orNull(known)
    }
}
