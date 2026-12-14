package dev.garmincoach.app.web

import dev.garmincoach.core.food.Nova
import dev.garmincoach.core.food.NovaDay
import dev.garmincoach.core.food.NovaSource

/** ADR 0042 section 6: the NOVA group of a food and where it comes from (`OFF`, `ESTIMATE`, `USER`); null where it is unknown. */
data class NovaResponse(val group: Int, val source: String)

internal fun Nova?.toResponse(): NovaResponse? = this?.let { NovaResponse(it.group, it.source.name) }

/** ADR 0042 section 6/7: the day's ultra-processed share; the server decides [state] and the percentages (clients never compute them). */
data class NovaDayResponse(
    val state: String,
    val counted: Int,
    val kcal: Double,
    val knownKcal: Double,
    val upfKcal: Double,
    val percent: Int?,
    val knownPercent: Int,
)

internal fun NovaDay.toResponse() = NovaDayResponse(state.name, counted, kcal, knownKcal, upfKcal, percent, knownPercent)

/**
 * A `nova` object sent by a client (any JSON) for POST or a fixed meal item: `{group, source}` read through [Nova.of] (an integral 1..4
 * and a known source); anything else, a missing or unknown source included, is unknown (null), never an error (ADR 0042 section 1:
 * group and source are both set or both null).
 */
internal fun novaOf(raw: Any?): Nova? {
    val map = raw as? Map<*, *> ?: return null
    val source = (map["source"] as? String)?.let { name -> NovaSource.entries.firstOrNull { it.name == name } } ?: return null
    return Nova.of(map["group"], source)
}
