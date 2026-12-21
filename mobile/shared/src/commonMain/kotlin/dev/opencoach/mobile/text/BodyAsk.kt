package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.FollowUp
import dev.opencoach.mobile.state.TodayStore

/**
 * Which questions the body page (Lichaam) asks (design v5 section 13.5, "The body page"): the due spots and every held one; a spot answered in
 * this visit stays, with its word and line, until the person leaves the page. On the next visit it is gone.
 */
object BodyAsk {
    /** The parts the server lists as due ([FollowUp]s of the home), by [SpotAsk]: a spot of day 1 is not asked. */
    fun due(followUps: List<FollowUp>, date: String?): List<String> =
        followUps.filter { it.last.kind != BodyKind.UNKNOWN && SpotAsk.openBeforeToday(it.since, date) }.map { it.part }

    /**
     * The rows of this visit: what stood before ([latched], in its order: nothing is taken away within a visit, also not an answered one, which
     * the home no longer lists), then the due parts and the held spots (the queue's, energy excluded) that are new. The caller keeps the result
     * for the visit; a new visit starts from nothing.
     */
    fun rows(latched: List<String>, due: List<String>, held: Collection<String>): List<String> =
        (latched + due + held.filter { it != TodayStore.ENERGY }).distinct()
}
