package dev.garmincoach.mobile.settings

import dev.garmincoach.mobile.api.WeightDirection

/**
 * Vandaag's device-only memories (ADR 0024 section 4.5, D78): the weight direction the page last saw (so the order does not jump
 * while the profile loads), whether the "Training, herstel en slaap" disclosure is open, and whether the last Garmin mode was
 * CONNECTED (ADR 0033). Never sent to the server.
 */
class TodayPrefs(private val store: KeyValueStore) {
    /** The last known direction: LOSE, GAIN or HOLD; null = none seen yet or "not chosen" (day order). */
    val direction: WeightDirection?
        get() = store.get(DIRECTION)?.let { name -> WeightDirection.entries.firstOrNull { it.name == name && it != WeightDirection.UNKNOWN } }

    fun rememberDirection(d: WeightDirection?) = store.set(DIRECTION, d?.name ?: NONE)

    /** The disclosure; closed until the person opens it once. */
    var moreOpen: Boolean
        get() = store.get(MORE_OPEN) == "true"
        set(value) = store.set(MORE_OPEN, value.toString())

    /**
     * ADR 0033 (A12): true when the last answer of `GET /api/functions` this device saw was CONNECTED. Vandaag holds its verdict area
     * on the mode's first read only when this is not true, so a person with a Garmin sees the verdict at once, as before O3.
     */
    var lastSawConnected: Boolean
        get() = store.get(LAST_MODE) == "CONNECTED"
        set(value) = store.set(LAST_MODE, if (value) "CONNECTED" else NONE)

    companion object {
        const val DIRECTION = "today.direction"
        const val MORE_OPEN = "today.moreOpen"
        const val LAST_MODE = "today.lastMode"
        private const val NONE = "NONE"

        /** o3-fixes-2 A10: the last mode belongs to the user who saw it; signing out forgets it (the next user's first read holds again). */
        fun forgetMode(store: KeyValueStore) {
            if (store.get(LAST_MODE) != null) store.set(LAST_MODE, NONE)
        }
    }
}
