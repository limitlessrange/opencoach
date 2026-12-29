package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.FunctionsView
import dev.opencoach.mobile.api.PlanningView
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.planning
import dev.opencoach.mobile.i18n.weekMessage

/**
 * Which words name what a saved answer to "Hulp bij plannen" means (ADR 0051 H12, look M5 and section 9.1): [SUNDAY] "op zondag rond 18:00",
 * [TONIGHT] "vanavond rond 18:00", [NEXT] "volgende zondag rond 18:00"; [WEEK] = the 200 turned Weekplan on as well (H4, `planning.done.on.week`);
 * [OFF] = the answer is no; [RESUMED] = "Weer sturen" after a pause (step 2, `planning.resumed`).
 */
enum class PlanningLine { SUNDAY, TONIGHT, NEXT, WEEK, OFF, RESUMED }

/**
 * The decisions of ADR 0051 step 1 as pure functions (retro 026: a decision in a Composable has no content test): the weekend, the words,
 * what the card may draw (H7, H10, H11), what is kept and sent (H8, H9). The screens only draw what these say.
 */
object PlanningRules {
    /** H8: the Friday of the weekend [today] is in (Friday, Saturday or Sunday); null on every other day or for a date that is none. */
    fun weekendFriday(today: String): String? {
        val d = CalendarDate.parse(today) ?: return null
        return when (d.isoDayOfWeek) {
            5 -> d
            6 -> d.plusDays(-1)
            7 -> d.plusDays(-2)
            else -> null
        }?.toString()
    }

    /** True when [date] is a Sunday (ISO 7). */
    fun isSunday(date: String): Boolean = CalendarDate.parse(date)?.isoDayOfWeek == 7

    /**
     * H12 / look M5: which words name the first proposal. `nextOn` is today = tonight; today is a Sunday and `nextOn` is not today (after 18:00) =
     * next Sunday; else Sunday. No `nextOn` (a server that did not send it): "Sunday", which is true on every day but Sunday after 18:00.
     */
    fun nextWords(nextOn: String?, today: String): PlanningLine = when {
        nextOn == today -> PlanningLine.TONIGHT
        isSunday(today) -> PlanningLine.NEXT
        else -> PlanningLine.SUNDAY
    }

    /**
     * The line a saved answer says: a no says [PlanningLine.OFF]; a yes that also turned Weekplan on says [PlanningLine.WEEK] (H5, [weekWasOff]);
     * else the moment of the first proposal.
     */
    fun lineFor(on: Boolean, weekWasOff: Boolean, nextOn: String?, today: String): PlanningLine = when {
        !on -> PlanningLine.OFF
        weekWasOff -> PlanningLine.WEEK
        else -> nextWords(nextOn, today)
    }

    /** The result line of the card on Vandaag (look 3 "After yes", "After no"): `planning.once.yes.*`, `planning.done.on.week` or `planning.setup.no`. */
    fun cardLine(line: PlanningLine, lang: Lang, plain: Boolean = false): String = glueTime(
        when (line) {
            PlanningLine.RESUMED -> lang.weekMessage["planning.resumed"]
            PlanningLine.OFF -> lang.planning["planning.setup.no"]
            PlanningLine.WEEK -> lang.planning["planning.done.on.week"]
            PlanningLine.SUNDAY -> lang.planning["planning.once.yes.sunday"]
            PlanningLine.TONIGHT -> lang.planning["planning.once.yes.tonight"]
            PlanningLine.NEXT -> lang.planning["planning.once.yes.next"]
        },
        plain,
    )

    /** The result line under the switch in Functies (look (g)): `planning.done.on.*` or `planning.done.off`. */
    fun switchLine(line: PlanningLine, lang: Lang, plain: Boolean = false): String = glueTime(
        when (line) {
            PlanningLine.RESUMED -> lang.weekMessage["planning.resumed"]
            PlanningLine.OFF -> lang.planning["planning.done.off"]
            PlanningLine.WEEK -> lang.planning["planning.done.on.week"]
            PlanningLine.SUNDAY -> lang.planning["planning.done.on.sunday"]
            PlanningLine.TONIGHT -> lang.planning["planning.done.on.tonight"]
            PlanningLine.NEXT -> lang.planning["planning.done.on.next"]
        },
        plain,
    )

    /** The line under the setup question for the answer the server has: `planning.setup.yes` / `planning.setup.no`; null = never answered ("Mag later."). */
    fun setupLine(answer: Boolean?, lang: Lang): String? = answer?.let { lang.planning[if (it) "planning.setup.yes" else "planning.setup.no"] }

    /** The no-break space the clients set themselves (ADR 0051 section 9: "rond 18:00" never breaks apart). U+00A0 by its code. */
    val NBSP: Char = Char(0xA0)

    /** "rond 18:00" / "around 18:00" stay together on one line; the day before it may stand on the line above (glued too, it broke inside a word at AX5). */
    fun glueTime(text: String, plain: Boolean = false): String =
        if (plain) text else GLUE.replace(text) { "${it.groupValues[1]}$NBSP${it.groupValues[2]}" }

    private val GLUE = Regex("""(rond|around) (\d{1,2}:\d{2})""")

    /**
     * The part of the view the setup question, the card and the row read, or null when there is none to show (an older server: no question, no row,
     * nothing sent: ADR 0051 section 6.1; Weekplan off: the row and the question are hidden, H5). `week.on` read here is the server's own answer.
     */
    fun planningOf(view: FunctionsView?): PlanningView? = view?.takeIf { it.week.on }?.planning

    /** H11: an answer is "live" when it was read on this local day in this run of the app. */
    fun isLive(answerDay: String?, today: String): Boolean = answerDay != null && answerDay == today

    /** H9: a Friday kept on this device that is not this weekend's: a report of an earlier weekend, the question never shows again. */
    fun keptOther(kept: String?, friday: String?): Boolean = kept != null && friday != null && kept != friday

    /** The server says to ask, on a live answer, in a weekend ([friday] not null). Not yet looked at [keptOther]. */
    fun serverAsks(view: FunctionsView?, live: Boolean, friday: String?): Boolean = live && friday != null && planningOf(view)?.ask == true

    /** The card wants to be on Vandaag: the server asks and this device has not reported an earlier weekend (H7, H9, H11). */
    fun wanted(view: FunctionsView?, live: Boolean, friday: String?, kept: String?): Boolean = serverAsks(view, live, friday) && !keptOther(kept, friday)

    /**
     * H10: the card is drawn from the moment it is wanted and nothing ranks above it ([higher] = a change proposal exists, also while the open check-in
     * hides it); once drawn it stays for the visit ([latched]) whatever arrives later (a proposal that comes meanwhile waits for the next visit).
     * [waiting]: the first read of the week has not ended (a proposal may still come, H10), or a tap of an earlier visit is still saving (its answer
     * decides whether the question is asked at all): nothing is drawn yet, so nothing is reported.
     */
    fun latch(latched: Boolean, wanted: Boolean, higher: Boolean, waiting: Boolean = false): Boolean = latched || (wanted && !higher && !waiting)

    /**
     * Section 8.1 "a re-read lands with `ask: false`": a card on show goes only while the page is at its top and nothing was tapped; else it stays
     * for this visit. [latched] false = nothing on show.
     */
    fun stays(latched: Boolean, wanted: Boolean, tapped: Boolean, atTop: Boolean): Boolean = latched && (wanted || tapped || !atTop)

    /** The live answer says the person never answered (`chosen` false), on any day of the week and whatever Weekplan says. An older server never does. */
    fun neverAnswered(view: FunctionsView?, live: Boolean): Boolean = live && view?.planning?.chosen == false

    /**
     * H9, the re-send, on any day of the week ([friday] null on a weekday): the Friday kept on the device is sent again while the server's answer still
     * says never answered, when it is not this weekend's, and it was not sent this visit.
     */
    fun resend(kept: String?, friday: String?, neverAnswered: Boolean, sentThisVisit: Boolean): String? =
        if (neverAnswered && !sentThisVisit && kept != null && kept != friday) kept else null
}

/**
 * H8, "really on the screen": the question line and each of the two buttons has been completely inside the visible part of the page for one
 * second without a break, not necessarily at the same moment (at the largest text the card is taller than the screen), with the app in front.
 * A bar that covers the page (the tab bar) does not count as visible. The screens measure; this decides. The part's second runs while
 * [running] says so ([inside] and the app in front); a break cancels the part's second, a part already done stays done.
 */
object PlanningSeen {
    /** One second, without a break. */
    const val SEEN_MS = 1000L

    /**
     * True when a part ([top], [bottom], in the same coordinates as the view) lies completely in the visible part of the page: from [viewTop] to
     * [viewBottom] minus [coveredBottom] (the tab bar that floats over the foot of the page) . A zero-height part is never inside.
     * [top] and [bottom] are what the screen delivers: the part's bounds CLIPPED by the page's scroll area, so a part cut at an edge has a smaller height
     * than its own [fullHeight] (and its top or bottom at the edge, which `top >= viewTop` alone would let through): only a part whose clipped height is its
     * full height (within half a pixel) is completely inside.
     */
    fun inside(top: Float, bottom: Float, viewTop: Float, viewBottom: Float, coveredBottom: Float, fullHeight: Float): Boolean =
        bottom > top && kotlin.math.abs((bottom - top) - fullHeight) <= 0.5f && top >= viewTop && bottom <= viewBottom - coveredBottom.coerceAtLeast(0f)

    /** A part's second runs only while it is inside and the app is in front. */
    fun running(inside: Boolean, inFront: Boolean): Boolean = inside && inFront
}

/** The parts of the question that have been seen for their second ([PlanningSeen]); [complete] says true exactly once, when the last one is done. */
class SeenParts(private val count: Int) {
    private val done = BooleanArray(count)
    private var fired = false

    fun isDone(i: Int): Boolean = done[i]

    /** Part [i]'s second ran out without a break. True when that was the last part and the whole card is now seen (once). */
    fun complete(i: Int): Boolean {
        done[i] = true
        if (fired || !done.all { it }) return false
        fired = true
        return true
    }
}
