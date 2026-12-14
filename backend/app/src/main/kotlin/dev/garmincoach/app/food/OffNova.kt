package dev.garmincoach.app.food

import dev.garmincoach.core.food.Nova
import dev.garmincoach.core.food.NovaSource
import dev.garmincoach.core.json.MiniJson

/**
 * ADR 0042 section 2: the ONE pure mapping from an Open Food Facts product node (the untouched `raw`) to OFF's own NOVA group. The OFF
 * fetch and the read of a cached `food_product` row both call it, so a cached product has its group at once (no column).
 *
 * `nova_group` counts as a JSON integer 1..4 or the string "1".."4" ([Nova.of]); absent or anything else is unknown (null).
 */
object OffNova {
    /** The group of a product node's `nova_group` value (a Jackson-free parsed value: number, string or null). */
    fun group(value: Any?): Int? = Nova.of(value, NovaSource.OFF)?.group

    /** The group of the JSON text of a stored `raw -> 'nova_group'` (e.g. `4` or `"4"`); null for none or unreadable text. */
    fun fromJsonText(json: String?): Int? {
        val parsed = try {
            json?.let { MiniJson.parse(it) }
        } catch (_: MiniJson.ParseException) {
            null
        }
        return group(parsed)
    }
}
