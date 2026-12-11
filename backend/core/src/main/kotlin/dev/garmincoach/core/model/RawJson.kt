package dev.garmincoach.core.model

/**
 * The untouched Garmin JSON for one record, persisted as `jsonb` next to the parsed columns
 * so fields we don't parse today can be used later without re-fetching.
 */
@JvmInline
value class RawJson(val json: String) {
    override fun toString(): String = "RawJson(${json.length} chars)"
}
