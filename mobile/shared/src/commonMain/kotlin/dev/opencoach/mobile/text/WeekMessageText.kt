package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.MessageKind
import dev.opencoach.mobile.api.MessageState
import dev.opencoach.mobile.api.PlanInfo
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.WeekMessage
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.dateTimeParts
import dev.opencoach.mobile.format.formatDayMonth
import dev.opencoach.mobile.format.formatWeekdayLong
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.i18n.weekMessage

/** ADR 0051 H22: Sunday directly under the verdict, Monday in the next-step place. */
enum class MessagePlace { SUNDAY, MONDAY }

/** What the card of a proposal says: the open proposal, or the line after "Neem dit plan" or "Niet deze week". */
enum class MessageFace { OPEN, TAKEN, SKIPPED }

/** One message the server serves now: [message] of [week]; the [face] is the server's state, never the person's own tap. */
data class ServedMessage(val place: MessagePlace, val face: MessageFace, val message: WeekMessage, val week: WeekResponse) {
    /** The same thing to show: the same face of the same message of the same week. What is IN it (the sessions, the count of fixed ones) may differ. */
    fun same(other: ServedMessage): Boolean =
        face == other.face && message.kind == other.message.kind && message.planId == other.message.planId && week.week == other.week.week
}

/** A row of the card: the session and the date it stands on. */
data class MessageRow(val date: String, val workout: PlannedWorkout)

/**
 * ADR 0051 section 3 (H16 to H29, §6.3): which message the app draws and the words it says, as pure functions (a decision in a Composable has no
 * content test, retro 026). The screens only draw what these say; the flow ([dev.opencoach.mobile.state.WeekMessageFlow]) decides when.
 */
object WeekMessageRules {
    private val NBSP: Char = Char(0xA0)

    /**
     * The face of the message in [week], or null = draw nothing: no message, a kind or state this app does not know, a PROPOSAL without a plan id,
     * an OPEN proposal whose plan is not the open draft of the week (H27: it was replaced), FIXED without a count, EMPTY, FIXED and PAUSE not OPEN.
     */
    fun faceOf(week: WeekResponse): MessageFace? {
        val m = week.message ?: return null
        return when (m.kind) {
            MessageKind.PROPOSAL -> {
                val id = m.planId ?: return null
                when (m.state) {
                    MessageState.OPEN -> if (week.draft?.id == id && week.draft.status == dev.opencoach.mobile.api.PlanStatus.DRAFT) MessageFace.OPEN else null
                    MessageState.TAKEN -> if (week.accepted?.id == id) MessageFace.TAKEN else null
                    MessageState.SKIPPED -> MessageFace.SKIPPED
                    MessageState.UNKNOWN -> null
                }
            }
            MessageKind.FIXED -> if (m.state == MessageState.OPEN && (m.fixedCount ?: 0) >= 1) MessageFace.OPEN else null
            MessageKind.EMPTY, MessageKind.PAUSE -> if (m.state == MessageState.OPEN) MessageFace.OPEN else null
            MessageKind.UNKNOWN -> null
        }
    }

    /**
     * The one message the two loaded weeks hold for [today] (the device date): the next-week read is asked first, else the this-week read. Its place
     * follows from the week the message is IN: next week's stands under the verdict (Sunday), the current week's in the next-step place (Monday), only a
     * PAUSE of the current week stands under the verdict on a Sunday. A message of any other week is none. Null week = not loaded, it says nothing.
     */
    fun served(thisWeek: WeekResponse?, nextWeek: WeekResponse?, today: String): ServedMessage? {
        val date = CalendarDate.parse(today) ?: return null
        val currentId = PlanText.weekId(date)
        val nextId = PlanText.weekId(date.plusDays(7))
        // Never from the read that brought it: right after midnight the next-week read still holds what is now the current week.
        fun placeOf(w: WeekResponse, m: WeekMessage): MessagePlace? = when (w.week) {
            nextId -> MessagePlace.SUNDAY
            currentId -> if (m.kind == MessageKind.PAUSE && date.isoDayOfWeek == 7) MessagePlace.SUNDAY else MessagePlace.MONDAY
            else -> null
        }
        nextWeek?.let { w ->
            val face = faceOf(w) ?: return@let
            val m = w.message ?: return@let
            val place = placeOf(w, m) ?: return@let
            return ServedMessage(place, face, m, w)
        }
        thisWeek?.let { w ->
            val face = faceOf(w) ?: return null
            val m = w.message ?: return null
            val place = placeOf(w, m) ?: return null
            return ServedMessage(place, face, m, w)
        }
        return null
    }

    /** H21: the evening note is not drawn beside a message that stands, on a Sunday (by the local day [today], never by the card's place). */
    fun noteGivesWay(messageStands: Boolean, today: String): Boolean = messageStands && PlanningRules.isSunday(today)

    /** The plan the message is about: the draft, or (after taking it) the accepted plan. */
    fun planOf(week: WeekResponse): PlanInfo? = week.draft ?: week.accepted

    /** H28: the plan came from the rules, not from the coach. */
    fun fromRules(week: WeekResponse): Boolean = planOf(week)?.source == PlanSource.FALLBACK

    /** H28: EMPTY, FIXED and PAUSE say "ik" when the coach is on and its model is available, else "we". */
    fun coachSpeaks(week: WeekResponse): Boolean = week.coach.enabled && week.coach.available

    /**
     * H22: the rows the card shows, in time order: every workout of the week's days, without the days before [today] and without today's sessions
     * that are over ([PlanText.sessionPassed], a fixed one too). With none left the text and buttons stand alone.
     */
    fun rows(week: WeekResponse, today: String, nowMinute: Int): List<MessageRow> =
        week.days.sortedBy { it.date }.flatMap { d ->
            d.workouts.sortedBy { it.start }.filter { w ->
                d.date > today || (d.date == today && !PlanText.sessionPassed(w, nowMinute))
            }.map { MessageRow(d.date, it) }
        }

    /** H23: the first session of the accepted plan that is PLANNED and not over; null = none left. */
    fun firstAhead(week: WeekResponse, today: String, nowMinute: Int): MessageRow? =
        rows(week, today, nowMinute).firstOrNull { it.workout.status == ItemStatus.PLANNED }

    /** H22: the plan's meals (not the fixed ones, which the person made) that taking the plan writes to Mealie. */
    fun mealCount(week: WeekResponse): Int = week.days.sumOf { d -> d.meals.count { !it.fixed } }

    /** H29: a workout carries G3, an open sore spot. */
    fun eased(week: WeekResponse): Boolean = week.days.any { d -> d.workouts.any { "G3" in it.adjustedBy } }

    // ---- Words ----

    private fun fill(text: String, vars: Map<String, String>): String =
        Regex("""\{(\w+)}""").replace(text) { vars[it.groupValues[1]] ?: it.value }

    /** "11 – 17 januari" / "28 december – 3 januari": the range of the week with the full month; a day stays with its month. */
    fun range(week: WeekResponse, lang: Lang): String {
        val a = CalendarDate.parse(week.from)
        val b = CalendarDate.parse(week.to)
        val to = formatDayMonth(week.to, lang).replace(' ', NBSP)
        return if (a != null && b != null && a.month == b.month && a.year == b.year) "${a.day} – $to" else "${formatDayMonth(week.from, lang).replace(' ', NBSP)} – $to"
    }

    fun title(week: WeekResponse, lang: Lang): String = fill(lang.weekMessage["week.msg.title"], mapOf("range" to range(week, lang)))

    /**
     * The line above the title of a proposal: from the coach ("Van je coach · 17:05", with the weekday when it was made on another day) or, for a
     * FALLBACK plan (H28), the weekday and time alone (a capital, with the calendar mark). [today] is the device date.
     */
    fun eyebrow(week: WeekResponse, message: WeekMessage, today: String, lang: Lang): String {
        val parts = dateTimeParts(message.madeAt)
        val time = parts?.second ?: ""
        val date = parts?.first
        val w = lang.weekMessage
        // A proposal says "Van je coach" when its plan came from the model; the others when the coach speaks (H28: "ik" or "we").
        if (eyebrowIsRules(week, message)) {
            val day = date?.let { formatWeekdayLong(it, lang).replaceFirstChar(Char::uppercaseChar) } ?: ""
            return fill(w["week.msg.from.rules"], mapOf("day" to day, "time" to time)).trim()
        }
        if (date == null || date == today) return fill(w["week.msg.from.coach"], mapOf("time" to time))
        return fill(w["week.msg.from.coach.day"], mapOf("day" to formatWeekdayLong(date, lang), "time" to time))
    }

    /** H28: the eyebrow has no "Van je coach" and carries the calendar mark. */
    fun eyebrowIsRules(week: WeekResponse, message: WeekMessage): Boolean =
        if (message.kind == MessageKind.PROPOSAL) fromRules(week) else !coachSpeaks(week)

    /** H16, H28: what the coach says (the plan's focus); null for a plan of the rules, which has no coach text. */
    fun coachText(week: WeekResponse): String? = planOf(week)?.takeIf { it.source != PlanSource.FALLBACK }?.focus?.takeIf { it.isNotBlank() }

    /** H28: under the rows of a plan of the rules, the `draft.fallback.*` line of ADR 0021 section 10; null when the reason is not one of those. */
    fun rulesNote(week: WeekResponse, lang: Lang): String? =
        if (fromRules(week)) PlanText.fallbackNote(planOf(week)?.fallbackReason, lang) else null

    fun mealsLine(n: Int, lang: Lang): String? = when {
        n <= 0 -> null
        n == 1 -> lang.weekMessage["week.msg.meals.one"]
        else -> fill(lang.weekMessage["week.msg.meals"], mapOf("n" to n.toString()))
    }

    /** `week.msg.taken.first` ("Je eerste training is morgen om 18:00: Hardlopen.") or, with no session left, `week.msg.taken`. */
    fun takenLine(week: WeekResponse, today: String, nowMinute: Int, lang: Lang): String {
        val first = firstAhead(week, today, nowMinute) ?: return lang.weekMessage["week.msg.taken"]
        val tomorrow = CalendarDate.parse(today)?.plusDays(1)?.toString()
        val day = when (first.date) {
            today -> lang.plan["day.today"].lowercase()
            tomorrow -> lang.plan["day.tomorrow"].lowercase()
            else -> formatWeekdayLong(first.date, lang)
        }
        return fill(lang.weekMessage["week.msg.taken.first"], mapOf("day" to day, "time" to first.workout.start, "name" to PlanText.workoutTitle(first.workout, lang, fromRules(week))))
    }

    /** The words of EMPTY, FIXED and PAUSE: which sentence, with "ik" or "we". */
    fun plainText(served: ServedMessage, today: String, lang: Lang): String {
        val w = lang.weekMessage
        val me = coachSpeaks(served.week)
        val m = served.message
        return when (m.kind) {
            MessageKind.EMPTY -> w[if (me) "week.msg.empty.coach" else "week.msg.empty.rules"]
            MessageKind.PAUSE -> w[if (me) "week.msg.pause.coach" else "week.msg.pause.rules"]
            MessageKind.FIXED -> {
                val n = m.fixedCount ?: 0
                val thisWeek = served.place == MessagePlace.MONDAY
                val first = when {
                    n == 1 -> w[if (thisWeek) "week.msg.fixed.this.one" else "week.msg.fixed.next.one"]
                    else -> fill(w[if (thisWeek) "week.msg.fixed.this" else "week.msg.fixed.next"], mapOf("n" to n.toString()))
                }
                "$first ${w[if (me) "week.msg.fixed.nothing.coach" else "week.msg.fixed.nothing.rules"]}"
            }
            else -> ""
        }
    }

    /** What VoiceOver reads for a row: `week.msg.row.spoken` with the weekday and date, time, name, intensity and minutes. */
    fun rowSpoken(row: MessageRow, fromRules: Boolean, lang: Lang): String {
        val day = "${formatWeekdayLong(row.date, lang)} ${formatDayMonth(row.date, lang)}"
        return fill(
            lang.weekMessage["week.msg.row.spoken"],
            mapOf(
                "date" to day, "time" to row.workout.start, "name" to PlanText.workoutTitle(row.workout, lang, fromRules),
                "intensity" to PlanText.intensity(row.workout.intensity, lang), "n" to row.workout.minutes.toString(),
            ),
        )
    }

    /** True while the verdict has no answer yet ("Nu ophalen"): "Neem dit plan" then gives way to the lighter button (look M6). */
    fun takeIsSecondary(verdictPending: Boolean): Boolean = verdictPending

    /** Look M7: while a message stands the fold ladder stays at its first step. */
    fun foldStep(step: Int, messageStands: Boolean): Int = if (messageStands) 0 else step

    /** The `week` of the other loaded week is a draft with `sunday: true`: Vandaag's draft card does not draw it (H21). */
    fun draftIsSundays(week: WeekResponse): Boolean = week.view == WeekView.DRAFT && week.draft?.sunday == true
}
