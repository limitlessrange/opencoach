package dev.opencoach.app.persistence

import dev.opencoach.core.food.FoodUnit
import dev.opencoach.core.food.Nova
import dev.opencoach.core.food.NovaSource
import dev.opencoach.core.food.OwnSnapshot
import dev.opencoach.core.food.Per100
import dev.opencoach.core.food.PortionNutrition
import dev.opencoach.core.json.MiniJson
import java.math.BigDecimal

/**
 * The jsonb and NOVA columns an entry (`food_entry`, V21 to V57) and an item of a saved meal (`food_saved_meal_item`, V60) share: one reader
 * and one writer for both tables, so a saved item round-trips what the entry held.
 */
internal object FoodEntryJson {
    /** ADR 0042: group and source are both set or both null (the CHECK); an unknown source reads as unknown. */
    fun nova(group: Int?, source: String?): Nova? {
        val parsed = NovaSource.entries.firstOrNull { it.name == source } ?: return null
        return Nova.of(group, parsed)
    }

    /** `{unit, brand, per100: {kcal, proteinG, carbsG, fatG, alcoholG}}` of V41; null when it cannot be read. */
    fun ownSnapshot(json: String): OwnSnapshot? {
        val map = MiniJson.parse(json) as? Map<*, *> ?: return null
        val per = map["per100"] as? Map<*, *> ?: return null
        fun number(key: String) = (per[key] as? BigDecimal)?.toDouble()
        return OwnSnapshot(
            FoodUnit.ofWire(map["unit"] as? String ?: return null) ?: return null, map["brand"] as? String,
            Per100(number("kcal") ?: return null, number("proteinG"), number("carbsG"), number("fatG"), number("alcoholG")),
        )
    }

    fun ownSnapshotJson(s: OwnSnapshot): String = MiniJson.write(
        linkedMapOf(
            "unit" to s.unit.wire, "brand" to s.brand,
            "per100" to linkedMapOf("kcal" to s.per100.kcal, "proteinG" to s.per100.proteinG, "carbsG" to s.per100.carbsG, "fatG" to s.per100.fatG, "alcoholG" to s.per100.alcoholG),
        ),
    )

    fun portionNutrition(json: String): PortionNutrition? {
        val map = MiniJson.parse(json) as? Map<*, *> ?: return null
        fun number(key: String) = (map[key] as? BigDecimal)?.toDouble()
        return PortionNutrition(number("kcal") ?: return null, number("proteinG"), number("carbsG"), number("fatG"), number("alcoholG"), MicrosJson.fromValue(map["micros"]))
    }

    /** The `micros` key is written only when the portion has some (absent = none known, ADR 0041). */
    fun portionNutritionJson(p: PortionNutrition): String = MiniJson.write(
        linkedMapOf<String, Any?>("kcal" to p.kcal, "proteinG" to p.proteinG, "carbsG" to p.carbsG, "fatG" to p.fatG, "alcoholG" to p.alcoholG)
            .also { m -> MicrosJson.embed(p.micros)?.let { m["micros"] = it } },
    )
}
