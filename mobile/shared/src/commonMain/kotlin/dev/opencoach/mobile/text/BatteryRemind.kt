package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.EnergyDay
import dev.opencoach.mobile.api.EnergyState
import dev.opencoach.mobile.api.NotificationSettings

// ADR 0035 section 11.8, 11.12 and 11.13: what the reminder question of the card and the tap on a reminder decide. Pure, so a test can prove each rule
// (the table of states); the store holds the value and the Composables only draw the plan.

/**
 * The one value the visit to today's page holds about the question (section 11.12): never the card (it is replaced per date) and nothing on the
 * device. It starts at [Open] and ends with the visit or with another date.
 */
sealed interface Remind {
    data object Open : Remind

    /** The answer on its way; [at] is the day's `askReminderAt` of the tap (the block stands until the answer lands, also when a read drops the field). */
    data class Busy(val yes: Boolean, val at: String) : Remind

    /** The answer was not stored: "Niet opgeslagen." and "Opnieuw" send [yes] again. */
    data class Failed(val yes: Boolean) : Remind

    /** A 200 to yes with a device that gets it: the line `battery.remind.on` with [at] (the `dayCheckAt` of the 200), a link to Meldingen. */
    data class On(val at: String) : Remind

    /** Nothing more to show: a no, a yes that sent the person to Meldingen, or the switch turned off there. */
    data object Done : Remind
}

/** What the block of the card draws. [at] is the time for `battery.remind.sub` (question) or `battery.remind.on` (line). */
sealed interface RemindPlan {
    /** The question, its sub line and the two verbs; [busy] = the verb that was tapped while its answer is on its way (both announced as disabled), [failed] adds "Niet opgeslagen." with "Opnieuw". */
    data class Question(val at: String, val busy: Boolean?, val failed: Boolean) : RemindPlan

    /** Only the line, the whole of it a link to Meldingen. */
    data class Line(val at: String) : RemindPlan
}

/** Where a 200 of `PUT /api/notifications/day-check` leads the page (table of section 11.12). */
enum class RemindLanding {
    /** Yes, and a device gets it: the line, focus to it. */
    LINE,

    /** Yes, and no device gets it: Meldingen opens; coming back shows no line (it would not be true yet). */
    MELDINGEN,

    /** No: the block goes, focus to the card's heading. */
    GONE,
}

object BatteryRemind {
    /**
     * The block of the card, or null. [askReminderAt] is the day as last applied; [yesterday] the page of Gisteren (never a block); [cardDrawn] the card is
     * there at all (no consent: it is not). The question stands in Open and Failed only while the day carries the field; in Busy until its answer lands.
     * The line stands only in On; the app moves On to Done when the notification store says `types.dayCheck` false ([EnergyDayStore.dayCheckSaid]).
     */
    fun plan(remind: Remind, askReminderAt: String?, yesterday: Boolean, cardDrawn: Boolean, smallThere: Boolean = false): RemindPlan? {
        if (yesterday || !cardDrawn) return null
        return when (remind) {
            // something small is in the card (ADR 0035 section 12.12): a question that is only `open` waits; busy, failed and on stay (an answer that was not stored stays on the page)
            Remind.Open -> if (smallThere) null else askReminderAt?.let { RemindPlan.Question(it, null, false) }
            is Remind.Busy -> RemindPlan.Question(remind.at, remind.yes, false)
            is Remind.Failed -> askReminderAt?.let { RemindPlan.Question(it, null, true) }
            is Remind.On -> RemindPlan.Line(remind.at)
            Remind.Done -> null
        }
    }

    /** What a 200 to [yes] does: `reachesDevice` false is the only reason for the detour (null = a server that does not say: the line). */
    fun landing(yes: Boolean, reachesDevice: Boolean?): RemindLanding = when {
        !yes -> RemindLanding.GONE
        reachesDevice == false -> RemindLanding.MELDINGEN
        else -> RemindLanding.LINE
    }

    /** The row at Meldingen directly under "Lage energie": its time, or null = not drawn (no `dayCheckAt`, or `hidden` holds `dayCheck`). `types.dayCheck` missing reads as false. */
    fun meldingenTime(s: NotificationSettings): String? = s.dayCheckAt?.takeIf { "dayCheck" !in s.hidden }

    fun meldingenOn(s: NotificationSettings): Boolean = s.types.dayCheck == true

    /**
     * `?check=1` (section 11.13): the check opens at the first statement when the read that takes the flag has `batteries`, editable, nothing answered and
     * the check is not open already; anything else opens nothing (the flag is used up either way).
     */
    fun opensCheck(d: EnergyDay, flowOpen: Boolean, dateError: Boolean): Boolean {
        val b = d.batteries ?: return false
        return d.state != EnergyState.CONSENT_MISSING && b.editable && b.answered == 0 && !flowOpen && !dateError
    }
}
