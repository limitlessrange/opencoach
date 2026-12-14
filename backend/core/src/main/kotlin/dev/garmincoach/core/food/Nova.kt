package dev.garmincoach.core.food

/** Where a [Nova] group comes from (ADR 0042 section 1): Open Food Facts, the model's estimate, or the person's own choice. */
enum class NovaSource { OFF, ESTIMATE, USER }

/**
 * The NOVA processing group (1 unprocessed .. 4 ultra-processed) of a food and where it comes from (ADR 0042). It describes the food,
 * never the quantity. Null where a [Nova] is optional = unknown, never "group 1"; group and source are always both set or both null.
 */
data class Nova(val group: Int, val source: NovaSource) {
    init {
        require(group in GROUPS) { "A NOVA group is 1..4" }
    }

    companion object {
        val GROUPS = 1..4

        /**
         * The ONE cleaner for every source: an integral number 1..4 (or the string "1".."4", Open Food Facts) becomes a [Nova] with [source];
         * anything else is unknown (null). A bad NOVA never refuses an item or an entry.
         */
        fun of(group: Any?, source: NovaSource): Nova? = groupOf(group)?.let { Nova(it, source) }

        /** [of] without the source: the group alone, or null. */
        fun groupOf(group: Any?): Int? {
            val value = when (group) {
                is Int -> group
                is Long -> group.takeIf { it in GROUPS.first.toLong()..GROUPS.last.toLong() }?.toInt()
                is Short, is Byte -> (group as Number).toInt()
                is Double, is Float -> (group as Number).toDouble().takeIf { it.isFinite() && it == Math.floor(it) && it in GROUPS.first.toDouble()..GROUPS.last.toDouble() }?.toInt()
                is java.math.BigDecimal, is java.math.BigInteger -> (group as Number).toDouble().takeIf { it == Math.floor(it) && it in GROUPS.first.toDouble()..GROUPS.last.toDouble() }?.toInt()
                is String -> group.takeIf { it.length == 1 }?.toIntOrNull()
                else -> null
            }
            return value?.takeIf { it in GROUPS }
        }
    }
}

/** PATCH of the NOVA group (ADR 0042 N12): [group] sets it with source USER, a null [group] clears it. No edit at all is a null [EntryCommand.novaEdit]. */
data class NovaEdit(val group: Int?) {
    init {
        require(group == null || group in Nova.GROUPS) { "A NOVA group is 1..4" }
    }
}
