package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.Spot
import dev.opencoach.mobile.format.CalendarDate

/**
 * "Which spot is asked" (design v5 section 13.5, BL-263 and BL-295), the one rule behind the card, the link, the strip, the spot page, the
 * body page and the feel block's due rows: a spot that was open BEFORE today is asked, or one that has an answer of today (stored, "Weg" too,
 * or held). A spot reported for the first time today is asked nowhere: there is no yesterday to compare with, and the server refuses the answer.
 */
object SpotAsk {
    /** The spot began before [date] (the status date); an unreadable date can never be asked. */
    fun openBeforeToday(since: String?, date: String?): Boolean {
        val s = CalendarDate.parse(since) ?: return false
        val d = CalendarDate.parse(date) ?: return false
        return s < d
    }

    /** Due: known kind, not answered yet today, and open before today. */
    fun due(spot: Spot, date: String?): Boolean = spot.kind != BodyKind.UNKNOWN && !spot.answeredToday && openBeforeToday(spot.since, date)

    /**
     * Asked in the "Wijzig" form: due, or has an answer of today ([answeredParts]: the parts the check-in holds an answer for, the queue's
     * held ones too). A spot answered "Weg" today and reported again today (day 1) has an answer, so it stays correctable.
     */
    fun asked(spot: Spot, date: String?, answeredParts: Set<String>): Boolean =
        spot.kind != BodyKind.UNKNOWN && (spot.answeredToday || spot.part in answeredParts || openBeforeToday(spot.since, date))
}
