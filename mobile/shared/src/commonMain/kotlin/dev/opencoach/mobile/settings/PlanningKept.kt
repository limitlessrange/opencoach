package dev.opencoach.mobile.settings

import dev.opencoach.mobile.format.CalendarDate

/**
 * ADR 0051 H9 ("a lost report"): the Friday of the weekend in which the question about help with planning was on the screen of this device, kept in the
 * app settings BEFORE it is sent to the server. With a kept Friday that is not this weekend's the question never shows again, and while the server still
 * says "never answered" the same Friday is sent again. One date in `planning.asked`, no user name; it is the account's local data: it goes with the log-in
 * ([forget]: log-out, everywhere, account deleted, a rejected login, another login that replaces this one).
 */
class PlanningKept(private val store: KeyValueStore) {
    /** The kept Friday, or null (none kept, or a value that is no date). */
    fun friday(): String? = store.get(KEY)?.takeIf { CalendarDate.parse(it) != null }

    /** Keep [friday] (written before the report leaves). */
    fun keep(friday: String) = store.set(KEY, friday)

    companion object {
        const val KEY = "planning.asked"

        /** The login ended or changed: the next person starts without it. */
        fun forget(store: KeyValueStore) {
            if (!store.get(KEY).isNullOrEmpty()) store.set(KEY, "")
        }
    }
}
