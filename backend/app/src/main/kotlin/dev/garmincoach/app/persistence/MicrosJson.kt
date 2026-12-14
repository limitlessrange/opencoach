package dev.garmincoach.app.persistence

import dev.garmincoach.core.food.MicroBounds
import dev.garmincoach.core.food.Micros
import dev.garmincoach.core.json.MiniJson

/**
 * ADR 0041 section 4: the stored form of [Micros], `{"vitaminC": 120, "salt": 0.2}` (wire ids, known keys only). Used for
 * `food_entry.micros`, the `micros` key of `portion_nutrition` and of a fixed meal item. None known is NULL / an absent key, never `{}`.
 * A read holds the value to [MicroBounds] again: a bad stored key or value is ignored, never fatal.
 */
internal object MicrosJson {
    /** The JSON text of [micros], or null when none is known. */
    fun write(micros: Micros?): String? = micros?.let { MiniJson.write(it.wire()) }

    /** The value to embed in a larger JSON document, or null (the key is then omitted by the caller). */
    fun embed(micros: Micros?): Map<String, Double>? = micros?.wire()

    /** [json] (a stored text) as micros; null for none, a non-object or unreadable text. */
    fun read(json: String?): Micros? {
        val parsed = try {
            json?.let { MiniJson.parse(it) }
        } catch (_: MiniJson.ParseException) {
            null
        }
        return fromValue(parsed)
    }

    /** An already parsed JSON value (an object of id to number) as micros; anything else is none. */
    fun fromValue(value: Any?): Micros? {
        val map = value as? Map<*, *> ?: return null
        return MicroBounds.clean(map.entries.mapNotNull { (k, v) -> (k as? String)?.let { it to v } })
    }
}
