package dev.garmincoach.app.web

import dev.garmincoach.core.food.MicroBounds
import dev.garmincoach.core.food.MicroDay
import dev.garmincoach.core.food.MicroNutrientDay
import dev.garmincoach.core.food.Micros

/**
 * ADR 0041 section 6: one nutrient of the day. [amount] is the sum of the known values (null when [known] is 0), [percent] the whole
 * percent of [reference] (null with the amount), [kind] is `GOAL` or `MAX` (salt). [unit] is the ASCII wire unit (`g`, `mg`, `ug`).
 */
data class MicroNutrientResponse(
    val id: String,
    val unit: String,
    val amount: Double?,
    val known: Int,
    val reference: Double,
    val kind: String,
    val percent: Int?,
)

/** [counted] = entries that count, [withAny] = those with at least one known value; always all nutrients in display order (V12). */
data class MicroDayResponse(val counted: Int, val withAny: Int, val nutrients: List<MicroNutrientResponse>)

internal fun MicroNutrientDay.toResponse() = MicroNutrientResponse(micro.wire, micro.unit.wire, amount, known, reference, kind.name, percent)

internal fun MicroDay.toResponse() = MicroDayResponse(counted, withAny, nutrients.map { it.toResponse() })

/** `{id: number}` of the known values, or null when none is known (never an empty object). */
internal fun Micros?.toResponse(): Map<String, Double>? = this?.wire()

/**
 * A micronutrient object sent by a client (any JSON), cleaned with [MicroBounds.clean]: anything that is not an object, an unknown id, a
 * non-number or an out-of-bound value is dropped and never an error (ADR 0041 V3).
 */
internal fun microsOf(raw: Any?): Micros? {
    val map = raw as? Map<*, *> ?: return null
    return MicroBounds.clean(map.entries.mapNotNull { (k, v) -> (k as? String)?.let { it to v } })
}
