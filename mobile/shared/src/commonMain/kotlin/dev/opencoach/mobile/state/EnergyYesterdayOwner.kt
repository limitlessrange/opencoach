package dev.opencoach.mobile.state

/**
 * Who owns the store of "Gisteren" (#358, ADR 0034 section 20.14 "The app going away"): the composition of the page made it, so the shell's word
 * "hidden" (another tab, a sheet, an alert) never reached it, as it never reached the day's own before #245. The owner is app-wide so the shell can
 * reach the open store directly. One store at most: a page that is closed gives it back at once and no old day stays alive; a new opening hides the
 * one that was open.
 */
class EnergyYesterdayOwner(private val make: (String) -> EnergyDayStore) {
    private var open: EnergyDayStore? = null

    /** The store for the page of [date], a new one per opening ("Gisteren" asks when it opens, not on a return). */
    fun open(date: String): EnergyDayStore {
        open?.setVisible(false)
        return make(date).also { open = it }
    }

    /** The page was closed: its store stops and is let go. A store that was replaced meanwhile is only stopped. */
    fun close(store: EnergyDayStore) {
        store.setVisible(false)
        if (open === store) open = null
    }

    /** The shell's word for the page that is open, straight to its store (idempotent); nothing is open: nothing happens. */
    fun setVisible(on: Boolean) {
        open?.setVisible(on)
    }

    /** Whether a store is held now (a closed page holds none). */
    val isOpen: Boolean get() = open != null
}
