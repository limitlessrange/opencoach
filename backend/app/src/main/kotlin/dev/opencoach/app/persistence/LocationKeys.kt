package dev.opencoach.app.persistence

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

/**
 * ADR 0046 section 2.3: Garmin's activity JSON names where the person started and ended (`startLatitude`, `endLongitude`, ... also inside the detail's
 * `summaryDTO` and every `splitSummaries[]`) and the place Garmin found for it (`locationName`). Nothing reads them, so they are taken out for
 * EVERYONE before a summary or a detail is stored, and by the nightly job for rows stored before. One function for both, so the rule is one rule.
 *
 * A key goes when its name contains `latitude` or `longitude` (any case), at any depth, or is `locationName` (any case). Everything else is left
 * as Garmin sent it; a document without such a key is returned as the very same string (nothing is parsed and written again).
 */
object LocationKeys {
    private val mapper = JsonMapper.builder().build()

    /** `raw` without the location keys; [raw] itself when it has none or is not JSON (the caller's CAST then fails as it always did). */
    fun strip(raw: String): String {
        if (!mayHaveLocation(raw)) return raw
        val root = try {
            mapper.readTree(raw)
        } catch (e: RuntimeException) {
            return raw
        }
        return if (remove(root)) mapper.writeValueAsString(root) else raw
    }

    /** A cheap look at the text first: most documents (and every document of the nightly job's second pass) have nothing to take out. */
    private fun mayHaveLocation(raw: String): Boolean = raw.contains("atitude", ignoreCase = true) || raw.contains("ongitude", ignoreCase = true) ||
        raw.contains("locationName", ignoreCase = true)

    /** True when [node] or anything below it lost a key. */
    private fun remove(node: JsonNode): Boolean {
        var changed = false
        if (node is ObjectNode) {
            for (name in node.properties().map { it.key }) {
                if (isLocationKey(name)) {
                    node.remove(name)
                    changed = true
                }
            }
            for ((_, child) in node.properties()) if (remove(child)) changed = true
        } else if (node.isArray) {
            for (child in node) if (remove(child)) changed = true
        }
        return changed
    }

    private fun isLocationKey(name: String): Boolean =
        name.contains("latitude", ignoreCase = true) || name.contains("longitude", ignoreCase = true) || name.equals("locationName", ignoreCase = true)
}
