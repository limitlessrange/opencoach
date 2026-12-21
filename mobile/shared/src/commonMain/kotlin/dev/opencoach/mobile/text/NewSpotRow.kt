package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.BodyKind
import dev.opencoach.mobile.api.Status
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.spotNewToday
import dev.opencoach.mobile.i18n.v3

/**
 * The line under "Er doet iets pijn" ([text]); [reported] = a spot was reported for the first time today, so the card draws a tick before it
 * (the tick is drawn, never typed: the text and the spoken label hold the words only).
 */
data class NewSpotLine(val text: String, val reported: Boolean)

/**
 * "Er doet iets pijn" in the check-in card (design v5 section 13.2, BL-265; the web's `NewSpotRow`). The line under the label is `spot.newSub`, or,
 * once a spot was reported for the first time today, `spot.newToday` with the names, for the rest of the day: read from the served spots (a
 * spot on day 1 is one that began today), so it holds for as long as the status says so.
 */
object NewSpotRow {
    /** The names (lower-case phrases) of the spots that began today, in the order they are served; an unknown kind is not drawn anywhere. */
    fun reportedToday(status: Status, lang: Lang): List<String> =
        status.recovery.spots.filter { it.kind != BodyKind.UNKNOWN && it.day == 1 }.map { BodyParts.phrase(it.part, lang) }

    fun line(status: Status, lang: Lang): NewSpotLine {
        val names = reportedToday(status, lang)
        return if (names.isEmpty()) NewSpotLine(lang.v3.spotNewSub, false)
        else NewSpotLine(lang.v3.spotNewToday.replace("{spots}", names.joinToString(", ")), true)
    }

    /** What a screen reader says for the row: the label, then its line ("Er doet iets pijn. Een nieuwe plek, ..."). */
    fun spoken(status: Status, lang: Lang): String = "${lang.v3.spotNew}. ${line(status, lang).text}"
}
