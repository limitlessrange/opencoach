package dev.garmincoach.core.coach

/**
 * ADR 0025 A14.6: a new card replaces an OPEN card of the same kind for the same target; the older one is then DISMISSED in the
 * transaction that stores the new one. Targets: FOOD_LOG = same date and slot AND at least one item name in common (case-insensitive, trimmed), which makes it a correction: "eggs", then "also toast" leaves both OPEN; PROFILE = every field of the older card is set
 * again by the new cards of the turn (a card that also holds another field stays, so that change is not lost).
 */
object ActionReplacement {
    /** The kinds whose older OPEN cards [replaced] looks at. */
    val KINDS: Set<ActionKind> = setOf(ActionKind.FOOD_LOG, ActionKind.PROFILE)

    private fun key(name: String) = name.trim().lowercase()

    /** True when [older] (an OPEN card) is replaced by the cards [newer] of one turn. */
    fun replaced(older: ActionPayload, newer: List<ActionPayload>): Boolean = when (older) {
        is FoodLogPayload -> {
            val names = older.items.map { key(it.name) }.toSet()
            newer.any { n -> n is FoodLogPayload && n.date == older.date && n.slot == older.slot && n.items.any { key(it.name) in names } }
        }
        is ProfilePayload -> {
            val fields = newer.filterIsInstance<ProfilePayload>().flatMap { p -> p.changes.map { it.field } }.toSet()
            older.changes.isNotEmpty() && older.changes.all { it.field in fields }
        }
        else -> false
    }
}
