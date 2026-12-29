package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.CallLevel
import dev.opencoach.mobile.api.CalendarFeed
import dev.opencoach.mobile.api.CoachStatus
import dev.opencoach.mobile.api.FallbackReason
import dev.opencoach.mobile.api.FeedStatus
import dev.opencoach.mobile.api.IntegrationsResponse
import dev.opencoach.mobile.api.ItemStatus
import dev.opencoach.mobile.api.MealSlot
import dev.opencoach.mobile.api.MealieConnection
import dev.opencoach.mobile.api.MealieSync
import dev.opencoach.mobile.api.NoTrend
import dev.opencoach.mobile.api.PlanDay
import dev.opencoach.mobile.api.PlanInfo
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlanSource
import dev.opencoach.mobile.api.PlannedKind
import dev.opencoach.mobile.api.PlannedMeal
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.api.PlanStatus
import dev.opencoach.mobile.api.Proposal
import dev.opencoach.mobile.api.ProposalStatus
import dev.opencoach.mobile.api.ProposalTrigger
import dev.opencoach.mobile.api.ProposalWorkout
import dev.opencoach.mobile.api.WeekResponse
import dev.opencoach.mobile.api.WeekView
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.api.WeightSource
import dev.opencoach.mobile.i18n.noGarmin
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.i18n.busySportWords
import dev.opencoach.mobile.format.DASH
import dev.opencoach.mobile.format.dateTimeParts
import dev.opencoach.mobile.format.formatDayMonth
import dev.opencoach.mobile.format.formatDayRange
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.format.formatWeekdayLong
import dev.opencoach.mobile.format.formatWeekdayShort
import dev.opencoach.mobile.format.isoWeek
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.plan
import kotlin.math.abs

/** The lede of Week: [head] in the screen's lede style, [tail] in its lighter tail style (week-coach.md 5.1). */
data class Lede(val head: String, val tail: String?)

/** A proposal card as words: the new item, what it replaces, and why (week-coach.md section 6). */
data class ProposalView(val title: String, val newLine: String, val instead: String?, val why: String?, val spokenAccept: String)

/** The weight row as words (week-coach.md section 12). Null = the part is not shown. */
data class WeightView(val latest: String?, val trend: String?, val goal: String?, val foot: String?, val spoken: String?, val none: String?, val head: String? = null)

/**
 * The words of the week planner and coach (ADR 0021 section 10, week-coach.md). Pure functions of the data and the
 * language; the dictionary is `i18n/PlanDict.kt`. The backend's own text (`focus`, `why`, `title`) is only used for
 * `source=MODEL` (R5).
 */
object PlanText {
    /** The glyph of a plan row's sport chip: the basketball only for a basketball session, else the general workout icon (BL-206 design review). */
    enum class ChipGlyph { BASKETBALL, WORKOUT }

    fun chipGlyph(kind: dev.opencoach.mobile.api.PlannedKind): ChipGlyph =
        if (kind == dev.opencoach.mobile.api.PlannedKind.BASKETBALL) ChipGlyph.BASKETBALL else ChipGlyph.WORKOUT

    private val NBSP: Char = Char(0xA0) // U+00A0 by its code, never as a raw (invisible) character (N24)
    private val OPTIONAL = Regex("""\[([^\[\]]*)]""")
    private val PLACEHOLDER = Regex("""\{([A-Za-z.]+)}""")

    /** Fills `{name}` placeholders; a `[ ... ]` part stays only when every placeholder in it has a non-empty value. */
    fun fill(template: String, vars: Map<String, String?>): String {
        val withOptionals = OPTIONAL.replace(template) { m ->
            val inner = m.groupValues[1]
            val names = PLACEHOLDER.findAll(inner).map { it.groupValues[1] }.toList()
            if (names.all { !vars[it].isNullOrEmpty() }) inner else ""
        }
        return PLACEHOLDER.replace(withOptionals) { m -> vars[m.groupValues[1]] ?: "" }
    }

    private val UNIT_GAP = Regex("""(\d) (kcal|porties|portie|servings|serving|min|kg)\b""")
    private val DATE_GAP = Regex("""(\d) (jan|feb|mrt|apr|mei|jun|jul|aug|sep|sept|okt|oct|nov|dec|Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sept|Oct|Nov|Dec)\b""")

    /** For visible text only (A16): no-break spaces bind a number to its unit and a day to its month; spoken strings stay plain. */
    fun nb(text: String): String = DATE_GAP.replace(UNIT_GAP.replace(text) { "${it.groupValues[1]}$NBSP${it.groupValues[2]}" }) { "${it.groupValues[1]}$NBSP${it.groupValues[2]}" }

    /** One word with its placeholders filled; "{kg} kg" never breaks between the number and the unit. */
    fun w(lang: Lang, key: String, vararg vars: Pair<String, String?>): String =
        fill(lang.plan[key], vars.toMap()).replace(Regex("""(\d) kg"""), "$1${NBSP}kg")

    // ---- Codes as words ----

    fun intensity(i: PlanIntensity, lang: Lang): String = if (i == PlanIntensity.UNKNOWN) DASH else lang.plan["intensity.$i"]
    fun kind(k: PlannedKind, lang: Lang): String = lang.plan["kind.${if (k == PlannedKind.UNKNOWN) PlannedKind.OTHER else k}"]
    /** ADR 0023 section 9: the word of a busy span's sport: the `kind.*` word, except OTHER (and an unknown value), which reads `busy.sport.OTHER`. */
    fun busySport(sport: PlannedKind, lang: Lang): String =
        if (sport == PlannedKind.OTHER || sport == PlannedKind.UNKNOWN) lang.busySportWords["busy.sport.OTHER"] else kind(sport, lang)

    /** The visible line of a busy span that names a sport: "Yoga 19:00–20:00"; null for a plain busy span (it shows as the strip only). */
    fun sportBusyLine(b: dev.opencoach.mobile.api.BusyInterval, lang: Lang): String? =
        b.sport?.let { "${busySport(it, lang)} ${b.start}–${b.end}" }

    fun meal(slot: MealSlot, lang: Lang): String = if (slot == MealSlot.UNKNOWN) DASH else lang.plan["meal.$slot"]

    /** The stair step of an intensity (REST 1 to HARD 4, the call's own glyph, ADR 0021 section 3.1). */
    fun step(i: PlanIntensity): Int = when (i) {
        PlanIntensity.REST -> 1
        PlanIntensity.EASY -> 2
        PlanIntensity.NORMAL -> 3
        PlanIntensity.HARD -> 4
        PlanIntensity.UNKNOWN -> 0
    }

    fun statusWord(s: ItemStatus, lang: Lang): String = when (s) {
        ItemStatus.PLANNED -> lang.plan["status.PLANNED"]
        ItemStatus.DONE -> lang.plan["status.DONE"]
        ItemStatus.SKIPPED -> lang.plan["status.SKIPPED"]
        ItemStatus.MOVED -> lang.plan["status.MOVED"]
        ItemStatus.UNKNOWN -> DASH
    }

    fun statusInline(s: ItemStatus, lang: Lang): String? = when (s) {
        ItemStatus.DONE, ItemStatus.SKIPPED, ItemStatus.MOVED -> lang.plan["status.inline.$s"]
        else -> null
    }

    /**
     * ADR 0048 R32 (#96): a session of TODAY that is still PLANNED (not done, skipped or moved) and whose start + minutes is on or before
     * [nowMinute] (the clock, minutes since local midnight, passed in by the caller). A session that ends after midnight (end > 24:00)
     * has not passed today. A start that does not parse never passes. Vandaag only; the Week page keeps its own form.
     */
    fun sessionPassed(w: PlannedWorkout, nowMinute: Int): Boolean = w.status == ItemStatus.PLANNED && timeOver(w, nowMinute)

    /**
     * ADR 0048 R37 (#277): start + minutes of a session of today is on or before [nowMinute], whatever its status, by the rules of
     * [sessionPassed]. From then on Vandaag gives no advice for beforehand (the sign of its row).
     */
    fun timeOver(w: PlannedWorkout, nowMinute: Int): Boolean {
        val parts = w.start.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return false
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return false
        val end = h * 60 + m + w.minutes
        return end <= 24 * 60 && end <= nowMinute
    }

    /**
     * The status track of a day's item: empty = no track. A plan row of an accepted plan has Gepland, Gedaan, Overgeslagen up to today and none
     * later. An item without a plan row (`occurrenceId`, ADR 0025 A15) has the track on every day of the week, but on a future day only
     * Gepland and Overgeslagen: Gedaan is for today and earlier. An item matched to an activity has none.
     */
    fun statusOptions(w: PlannedWorkout, date: String, today: String, acceptedPlan: Boolean): List<ItemStatus> {
        if (w.activityId != null) return emptyList()
        val past = date <= today
        return when {
            w.occurrenceId != null -> if (past) listOf(ItemStatus.PLANNED, ItemStatus.DONE, ItemStatus.SKIPPED) else listOf(ItemStatus.PLANNED, ItemStatus.SKIPPED)
            acceptedPlan && past -> listOf(ItemStatus.PLANNED, ItemStatus.DONE, ItemStatus.SKIPPED)
            else -> emptyList()
        }
    }

    // ---- Weeks ----

    /** "2026-W49" for a date: the ISO week and its week-year. */
    fun weekId(date: CalendarDate): String {
        val thursday = date.plusDays((4 - date.isoDayOfWeek).toLong())
        return "${thursday.year}-W${(isoWeek(date.toString()) ?: 1).toString().padStart(2, '0')}"
    }

    /** The week id seven days after [today]. */
    fun nextWeekId(today: String): String? = CalendarDate.parse(today)?.let { weekId(it.plusDays(7)) }

    fun range(week: WeekResponse, lang: Lang): String = formatDayRange(week.from, week.to, lang)

    /** The plan the view names: the draft, the accepted plan, or none. */
    fun shown(week: WeekResponse): PlanInfo? = when (week.view) {
        WeekView.DRAFT -> week.draft
        WeekView.ACCEPTED -> week.accepted
        else -> null
    }

    /** True while the shown plan is a draft that is still being made (the screen polls). */
    fun generating(week: WeekResponse): Boolean = week.view == WeekView.DRAFT && week.draft?.status == PlanStatus.GENERATING

    fun coachOn(week: WeekResponse): Boolean = week.coach.available && week.coach.enabled

    fun eyebrow(week: WeekResponse, lang: Lang): String {
        val range = range(week, lang)
        val n = isoWeek(week.from)?.toString()
        val draft = week.draft
        return when {
            week.view == WeekView.DRAFT && draft?.status == PlanStatus.DRAFT ->
                w(lang, if (week.accepted != null) "draft.bannerNew" else "draft.banner", "range" to range)
            week.view == WeekView.ACCEPTED -> w(lang, "week.eyebrow.accepted", "range" to range)
            else -> w(lang, "week.eyebrow.none", "n" to n, "range" to range)
        }
    }

    /** week-coach.md 5.1: the lede head and tail per state; for FALLBACK the server's `focus` is ignored (R5). */
    fun lede(week: WeekResponse, lang: Lang, next: Boolean): Lede {
        val info = shown(week)
        return when {
            week.view == WeekView.NONE || info == null -> Lede(
                lang.plan[if (next) "week.noneNext" else "week.none"],
                lang.plan[if (coachOn(week)) "week.noneBody.coach" else "week.noneBody.rules"],
            )
            info.status == PlanStatus.GENERATING -> Lede(
                lang.plan[if (coachOn(week)) "week.generating" else "week.generatingRules"],
                lang.plan["week.generatingNote"],
            )
            info.status == PlanStatus.FAILED -> Lede(lang.plan["week.failed"], null)
            info.source == PlanSource.FALLBACK -> Lede(
                lang.plan["fallback.focus"],
                if (week.view == WeekView.DRAFT) fallbackNote(info.fallbackReason, lang) else null,
            )
            else -> Lede(info.focus.orEmpty(), null)
        }
    }

    fun fallbackNote(reason: FallbackReason?, lang: Lang): String? = when (reason) {
        FallbackReason.OFF -> lang.plan["draft.fallback.off"]
        FallbackReason.NOT_CONFIGURED -> lang.plan["draft.fallback.notConfigured"]
        FallbackReason.FAILED -> lang.plan["draft.fallback.failed"]
        else -> null
    }

    /** The plan-level Mealie line of an accepted plan: PENDING and FAILED say something, DONE and NONE nothing. */
    fun mealieLine(week: WeekResponse, lang: Lang): String? = when (week.accepted?.mealieSync) {
        MealieSync.PENDING -> lang.plan["week.mealie.PENDING"]
        MealieSync.FAILED -> lang.plan["week.mealie.FAILED"]
        else -> null
    }

    fun discardNote(week: WeekResponse, lang: Lang): String = lang.plan[if (week.accepted != null) "draft.discardNote.keep" else "draft.discardNote.none"]

    // ---- Days, workouts, meals ----

    /** "Ma 30 nov" (the day head of a plain day). */
    fun dayShort(date: String, lang: Lang): String =
        "${formatWeekdayShort(date, lang).replaceFirstChar(Char::uppercaseChar)} ${formatDayShort(date, lang)}"

    fun dayHead(date: String, today: String?, lang: Lang): String = when (date) {
        today -> "${lang.plan["day.today"]} · ${formatWeekdayShort(date, lang)} ${formatDayShort(date, lang)}"
        else -> dayShort(date, lang)
    }

    fun callWord(level: CallLevel?, lang: Lang): String? = level?.let { lang.dict.day.call.short[it] }

    fun energyWord(day: PlanDay, lang: Lang): String? =
        day.checkinEnergy?.let { lang.dict.v2.energyWords.getOrNull(it - 1) }?.lowercase()?.let { w(lang, "day.energy", "word" to it) }

    /** The day's group label for a screen reader: "Dinsdag 1 december, vandaag. Advies: ... Bezet 09:00 tot 17:30." */
    fun daySpoken(day: PlanDay, today: String?, linked: Boolean, lang: Lang): String {
        val parts = mutableListOf<String>()
        val long = "${formatWeekdayLong(day.date, lang).replaceFirstChar(Char::uppercaseChar)} ${formatDayMonth(day.date, lang)}"
        parts += if (day.date == today) "$long, ${lang.plan["day.today"].lowercase()}" else long
        callWord(day.callLevel, lang)?.let { parts += "${lang.dict.day.call.todaysCall}: $it" }
        parts += busySpoken(day, linked, lang)
        return parts.filter { it.isNotEmpty() }.joinToString(". ") + "."
    }

    /** `busy.spoken` per interval, `busy.allDay`, or `busy.none` when a calendar is linked; empty when none is. */
    fun busySpoken(day: PlanDay, linked: Boolean, lang: Lang): String = when {
        day.allDayBusy -> lang.plan["busy.allDay"]
        day.busy.isNotEmpty() -> day.busy.joinToString(". ") { b ->
            b.sport?.let { fill(lang.busySportWords["busy.sportSpoken"], mapOf("sport" to busySport(it, lang), "from" to b.start, "to" to b.end)) }
                ?: w(lang, "busy.spoken", "from" to b.start, "to" to b.end)
        }
        linked -> lang.plan["busy.none"]
        else -> ""
    }

    /** "07:30" as minutes since midnight; null when it is not a time. */
    fun toMinutes(time: String): Int? {
        val h = time.substringBefore(':').toIntOrNull() ?: return null
        val m = time.substringAfter(':', "").toIntOrNull() ?: return null
        return h * 60 + m
    }

    /**
     * The time domain of every day strip of a week: 06:00 to 22:00, widened to whole hours so that every busy interval
     * and workout of the week fits (week-coach.md section 3). Returns the first and the last hour.
     */
    fun stripHours(days: List<PlanDay>, earliest: String? = null, latestEnd: String? = null): Pair<Int, Int> {
        var from = 6 * 60
        var to = 22 * 60
        fun widen(start: Int?, end: Int?) {
            if (start != null) from = minOf(from, start)
            if (end != null) to = maxOf(to, end)
        }
        days.forEach { d ->
            d.busy.forEach { widen(toMinutes(it.start), toMinutes(it.end)) }
            d.workouts.forEach { w -> toMinutes(w.start).let { s -> widen(s, s?.plus(w.minutes)) } }
        }
        widen(earliest?.let(::toMinutes), latestEnd?.let(::toMinutes))
        return from / 60 to (to + 59) / 60
    }

    fun minutes(n: Int, lang: Lang): String = w(lang, "workout.minutes", "n" to n.toString())

    /** The plan's title, or the kind word when it is empty. */
    fun workoutTitle(title: String?, kind: PlannedKind, lang: Lang): String = title?.takeIf { it.isNotBlank() } ?: kind(kind, lang)

    fun workoutTitle(w: PlannedWorkout, lang: Lang): String = workoutTitle(w.title, w.kind, lang)

    /**
     * R18, R20.1: in a FALLBACK plan a workout from a fixed session keeps the title the user typed; every other workout
     * is named by its kind word (the server's title is generated text there).
     */
    fun workoutTitle(w: PlannedWorkout, lang: Lang, fallbackPlan: Boolean): String =
        if (fallbackPlan && !w.fixed) kind(w.kind, lang) else workoutTitle(w, lang)

    // ---- The user's language model and the first-time setup (R16, R15.4; status only, D44) ----

    /** "Google Gemini · gemini-2.5-flash": the provider's display name (or `provider.unknown`) and the model. */
    fun modelLine(c: dev.opencoach.mobile.api.CoachConnection, lang: Lang): String =
        listOfNotNull(c.providerName?.takeIf { it.isNotBlank() } ?: lang.plan["provider.unknown"], c.model?.takeIf { it.isNotBlank() }).joinToString(" · ")

    /** The state of the model link in words: `werkt · gecontroleerd 10:30`, or the error word of the last check. */
    fun modelStatus(c: dev.opencoach.mobile.api.CoachConnection, today: String?, lang: Lang): String {
        val check = c.lastCheck ?: return DASH
        if (check.ok) return w(lang, "model.ok", "time" to when_(check.at, today, lang))
        val key = check.errorCode?.let { "error.$it" }
        return if (key != null && lang.plan.has(key)) lang.plan[key] else DASH
    }

    fun setupStep(id: String, lang: Lang): String = if (lang.plan.has("setup.step.$id")) lang.plan["setup.step.$id"] else id

    /** `{intensity} · {n} min[ · vaste training][ · ✓ gedaan]` (week-coach.md section 4). */
    fun workoutLine(w: PlannedWorkout, lang: Lang, passed: Boolean = false): String = fill(
        lang.plan["workout.line"],
        mapOf(
            "intensity" to intensity(w.intensity, lang),
            "minutes" to minutes(w.minutes, lang),
            "fixed" to if (w.fixed) lang.plan["workout.fixed"] else null,
            // R32: [passed] only from Vandaag (see [sessionPassed]); a status of its own always wins.
            "status.inline" to (statusInline(w.status, lang) ?: if (passed) lang.plan["status.inline.PASSED"] else null),
        ),
    )

    /** "19:30 Basketbal, Zwaar, 90 min, vaste training": what the disclosure button says aloud. */
    fun workoutSpoken(w: PlannedWorkout, lang: Lang, fallbackPlan: Boolean = false, passed: Boolean = false): String =
        withoutTick("${w.start} ${workoutTitle(w, lang, fallbackPlan)}, ${workoutLine(w, lang, passed).replace(" · ", ", ")}")

    /** One adjusted line, first match wins: G3, G2, G1 or G5, G7; other ids show nothing. */
    fun adjustedLine(adjustedBy: List<String>, lang: Lang): String? = when {
        "G3" in adjustedBy -> lang.plan["adjusted.spot"]
        "G2" in adjustedBy -> lang.plan["adjusted.week"]
        "G1" in adjustedBy || "G5" in adjustedBy -> lang.plan["adjusted.recovery"]
        "G7" in adjustedBy -> lang.plan["adjusted.calendar"]
        else -> null
    }

    /** `{slot} · {recipe}[ · {servings}][ · {kcal}]` and, for a meal that is not in Mealie, ` · niet in Mealie`. */
    fun mealLine(m: PlannedMeal, lang: Lang): String {
        val servings = m.servings?.let { s ->
            if (s == 1.0) lang.plan["meal.servings.one"] else w(lang, "meal.servings.other", "n" to formatNumber(s, lang, if (s % 1.0 == 0.0) 0 else 1))
        }
        val kcal = (if (m.fixed) m.kcal else m.kcalPerServing)?.let { w(lang, "meal.kcal", "n" to formatNumber(it, lang)) }
        val line = fill(lang.plan["meal.line"], mapOf("slot" to meal(m.slot, lang), "recipe" to m.recipeName, "servings" to servings, "kcal" to kcal))
        // F15.5: a fixed meal says so in a small trailing note (the screen draws it in ink3, like the Mealie note).
        if (m.fixed) return "$line · ${FixedMealText.note(lang)}"
        return if (m.mealieStatus == MealieSync.FAILED) "$line · ${lang.plan["mealie.FAILED"]}" else line
    }

    /** "Eerder deze week" row: the day's workout titles joined ", " (or "Rust") and its status in words. */
    fun pastRow(day: PlanDay, lang: Lang, fallbackPlan: Boolean = false, hasPlan: Boolean = true): Pair<String, String?> {
        // "Rust" claims a plan: without one the middle cell is the energy word or empty (D35, D49).
        val none = if (hasPlan) intensity(PlanIntensity.REST, lang) else energyWord(day, lang).orEmpty()
        val titles = day.workouts.joinToString(", ") { workoutTitle(it, lang, fallbackPlan) }.ifEmpty { none }
        val status = day.workouts.map { statusInline(it.status, lang) }.firstOrNull { it != null }
        return titles to status
    }

    /** What the "Eerder deze week" row says aloud: the day, the titles, the status in words (no check mark). The open/closed state is the row's own state. */
    fun pastRowSpoken(day: PlanDay, lang: Lang, fallbackPlan: Boolean = false, hasPlan: Boolean = true): String {
        val (titles, status) = pastRow(day, lang, fallbackPlan, hasPlan)
        return "${daySpoken(day, null, false, lang).removeSuffix(".")}: $titles${status?.let { ", ${withoutTick(it)}" } ?: ""}."
    }

    // ---- Proposals ----

    /** The change proposals a page shows: the open ones, and those [decided] in this visit (they stay as their result line). */
    fun shownProposals(week: WeekResponse, decided: Set<Long>): List<Proposal> = week.proposals.filter { it.status == ProposalStatus.OPEN || it.id in decided }

    /** The one of [shownProposals] that stands on Vandaag: the first about [today] or tomorrow; null = none. It ranks above Monday's week message (ADR 0051 H10, H22). */
    fun nearProposal(week: WeekResponse, today: String, decided: Set<Long>): Proposal? {
        val tomorrow = CalendarDate.parse(today)?.plusDays(1)?.toString()
        return shownProposals(week, decided).firstOrNull { p -> oldWorkout(p, week.days)?.date.let { it != null && (it == today || it == tomorrow) } }
    }

    /** The old item of a proposal: the server's snapshot (R6), else the workout in the shown days (the Gap of section 6). */
    fun oldWorkout(p: Proposal, days: List<PlanDay>): ProposalWorkout? = p.workout ?: days.firstNotNullOfOrNull { d ->
        d.workouts.firstOrNull { it.id == p.workoutId }?.let { ProposalWorkout(d.date, it.start, it.kind, it.title, it.intensity, it.minutes) }
    }

    private fun dayWord(date: String, today: String?, lang: Lang): String {
        val tomorrow = today?.let { CalendarDate.parse(it)?.plusDays(1)?.toString() }
        return when (date) {
            today -> lang.plan["day.today"]
            tomorrow -> lang.plan["day.tomorrow"]
            else -> dayShort(date, lang)
        }
    }

    private fun isRelative(date: String, today: String?): Boolean =
        today != null && (date == today || date == CalendarDate.parse(today)?.plusDays(1)?.toString())

    /** "do 3 dec": the weekday in lower case in Dutch (English keeps "Thu"), the day and month never split (the web's weekdayDate). */
    private fun weekdayDate(date: String, lang: Lang): String {
        val weekday = formatWeekdayShort(date, lang).let { if (lang == Lang.NL) it.lowercase() else it.replaceFirstChar(Char::uppercaseChar) }
        return "$weekday ${formatDayShort(date, lang).replace(' ', Char(0xA0))}"
    }

    /** R44 / R3: "Vandaag" / "Morgen" / "do 3 dec" (the web's moveDay). */
    private fun moveDay(date: String, today: String?, lang: Lang): String =
        if (isRelative(date, today)) dayWord(date, today, lang) else weekdayDate(date, lang)

    /** The proposal's why: MODEL as sent, FALLBACK as `proposal.fallback.{trigger}`; the server text is ignored there (R5). */
    fun proposalWhy(p: Proposal, lang: Lang): String? =
        if (p.source == PlanSource.FALLBACK) {
            when (p.trigger) {
                ProposalTrigger.T1, ProposalTrigger.T2, ProposalTrigger.T3, ProposalTrigger.T4 -> lang.plan["proposal.fallback.${p.trigger}"]
                ProposalTrigger.CHAT, ProposalTrigger.USER, ProposalTrigger.UNKNOWN -> null
            }
        } else if (p.trigger == ProposalTrigger.USER) null // R44: the person's own move has no reason line
        else p.why?.takeIf { it.isNotBlank() }

    /** [showDay] is true outside Week (Vandaag, the chat): "Vandaag 19:30 ...". */
    fun proposal(p: Proposal, old: ProposalWorkout?, showDay: Boolean, today: String?, lang: Lang, fallbackPlan: Boolean = false): ProposalView {
        // R44.7: the title of a USER move comes before the FALLBACK / MODEL rule ("Verplaatsen?").
        val title = lang.plan[if (p.trigger == ProposalTrigger.USER) "proposal.moveTitle" else if (p.source == PlanSource.FALLBACK) "proposal.titleFallback" else "proposal.title"]
        val why = proposalWhy(p, lang)
        val c = p.change
        val moveDate = c.date.takeIf { p.trigger == ProposalTrigger.USER }
        if (old != null && moveDate != null) {
            // R44.7: the next line always shows the new day; "in plaats van" names the old day and nothing else (nothing else changes).
            val oldName = if (fallbackPlan) kind(old.kind, lang) else workoutTitle(old.title, old.kind, lang)
            // R3: the card's item line is a data line ("vr 4 dec 07:00 Kracht …", a relative word keeps its capital at the line start);
            // inside the sentence every day is lower case ("in plaats van morgen", "in plaats van do 3 dec"; English keeps "Thu").
            val newDay = moveDay(moveDate, today, lang)
            val oldDay = moveDay(old.date, today, lang).let { if (isRelative(old.date, today)) it.replaceFirstChar(Char::lowercaseChar) else it }
            val start = c.start ?: old.start
            val newLine = fill(lang.plan["proposal.item"], mapOf("day" to newDay, "start" to start, "name" to oldName, "intensity" to intensity(old.intensity, lang), "minutes" to minutes(old.minutes, lang)))
            return ProposalView(title, newLine, w(lang, "proposal.instead", "old" to oldDay), null, newLine)
        }
        if (old == null) {
            // The Gap: only the new line, built from what the change itself says.
            val line = listOfNotNull(
                c.start,
                c.kind?.let { kind(it, lang) },
                if (c.rest) intensity(PlanIntensity.REST, lang) else c.intensity?.let { intensity(it, lang) },
                c.minutes?.let { minutes(it, lang) },
            ).joinToString(" · ")
            return ProposalView(title, line, null, why, line)
        }
        val day = if (showDay) dayWord(old.date, today, lang) else null
        // R18/R20.1: in a FALLBACK plan the server's title is generated text; the snapshot cannot say "fixed", so the kind word.
        val oldName = if (fallbackPlan) kind(old.kind, lang) else workoutTitle(old.title, old.kind, lang)
        val oldItem = fill(lang.plan["proposal.item"], mapOf("day" to day, "start" to old.start, "name" to oldName, "intensity" to intensity(old.intensity, lang), "minutes" to minutes(old.minutes, lang)))
        if (c.rest) {
            val oldOnly = listOfNotNull(old.start + " " + oldName, intensity(old.intensity, lang), minutes(old.minutes, lang)).joinToString(" · ")
            val rest = intensity(PlanIntensity.REST, lang)
            val newLine = listOfNotNull(day, "${old.start} $oldName").joinToString(" ") + " · $rest"
            return ProposalView(title, newLine, w(lang, "proposal.instead", "old" to oldOnly), why, newLine)
        }
        val start = c.start ?: old.start
        val newKind = c.kind?.takeIf { it != old.kind && it != PlannedKind.UNKNOWN }
        val kindChanged = newKind != null
        val name = newKind?.let { kind(it, lang) } ?: oldName
        val level = c.intensity?.takeIf { it != PlanIntensity.UNKNOWN } ?: old.intensity
        val min = c.minutes ?: old.minutes
        val newLine = fill(lang.plan["proposal.item"], mapOf("day" to day, "start" to start, "name" to name, "intensity" to intensity(level, lang), "minutes" to minutes(min, lang)))
        // The old values of the changed fields, in item order: start, name, intensity, minutes.
        val head = listOfNotNull(if (start != old.start) old.start else null, if (kindChanged) oldName else null).joinToString(" ")
        val tailParts = listOfNotNull(
            if (level != old.intensity) intensity(old.intensity, lang) else null,
            if (min != old.minutes) minutes(old.minutes, lang) else null,
        )
        val changed = (listOf(head).filter { it.isNotEmpty() } + tailParts).joinToString(" · ")
        val instead = if (changed.isEmpty()) oldItem else changed
        return ProposalView(title, newLine, w(lang, "proposal.instead", "old" to instead), why, newLine)
    }

    // ---- "Verplaats naar…" (ADR 0021 R44.7, D85) ----

    /**
     * One row of the day list (R3: a label, so it starts with a capital): "Vandaag" / "Morgen" with [sub] = its date ("wo 2 dec", like the
     * web's moveRow), or "Do 3 dec" with no sub.
     */
    data class MoveTarget(val date: String, val label: String, val sub: String? = null) {
        /** The row as one spoken line: "Morgen · wo 2 dec". */
        val spoken: String get() = if (sub == null) label else "$label · $sub"
    }

    private fun minutesOf(start: String): Int? {
        val parts = start.split(':')
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return h * 60 + m
    }

    /** True while [date] + [start] is still ahead of the device clock ([today], [nowMinute]). */
    private fun startAhead(date: String, start: String, today: String, nowMinute: Int): Boolean =
        date > today || (date == today && (minutesOf(start) ?: 0) > nowMinute)

    /**
     * The day list: the plan week's days from today on, the item's own day absent, today only while the item's start is still ahead
     * (the server checks the same, R44.3). Nothing past the plan week: [days] are the plan week's.
     */
    fun moveTargets(days: List<PlanDay>, itemDate: String, itemStart: String, today: String, nowMinute: Int, lang: Lang): List<MoveTarget> =
        days.filter { it.date >= today && it.date != itemDate && startAhead(it.date, itemStart, today, nowMinute) }
            .map {
                if (isRelative(it.date, today)) MoveTarget(it.date, dayWord(it.date, today, lang), weekdayDate(it.date, lang))
                else MoveTarget(it.date, weekdayDate(it.date, lang).replaceFirstChar(Char::uppercaseChar))
            }

    /**
     * R44.7: the action shows only for a plan row (`id > 0`) of the accepted plan with status PLANNED or MOVED, intensity not REST, a start in
     * the future, no OPEN proposal on it and at least one target day.
     */
    fun movable(week: WeekResponse, day: PlanDay, w: PlannedWorkout, today: String, nowMinute: Int, lang: Lang): Boolean =
        // ADR 0021 R44.10.1: a fixed session does not move (the server answers 422 MOVE_NOT_VALID for it).
        week.view == WeekView.ACCEPTED && w.id > 0 && w.occurrenceId == null && !w.fixed &&
            (w.status == ItemStatus.PLANNED || w.status == ItemStatus.MOVED) && w.intensity != PlanIntensity.REST &&
            startAhead(day.date, w.start, today, nowMinute) &&
            week.proposals.none { it.workoutId == w.id && it.status == dev.opencoach.mobile.api.ProposalStatus.OPEN } &&
            moveTargets(week.days, day.date, w.start, today, nowMinute, lang).isNotEmpty()

    fun moreProposals(n: Int, lang: Lang): String = if (n == 1) lang.plan["proposal.more.one"] else w(lang, "proposal.more.other", "n" to n.toString())

    // ---- Chat ----

    /** A block of a coach message: a paragraph, or a list of "- " lines. Nothing else is rendered (no headings, no links). */
    sealed interface ChatBlock {
        data class Paragraph(val text: String) : ChatBlock
        data class Bullets(val items: List<String>) : ChatBlock
    }

    /** Paragraphs on blank lines and "- " lines as a list; markdown emphasis characters are stripped, never shown raw. */
    fun chatBlocks(text: String): List<ChatBlock> {
        val blocks = mutableListOf<ChatBlock>()
        val paragraph = mutableListOf<String>()
        val bullets = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) blocks += ChatBlock.Paragraph(paragraph.joinToString(" ")).also { paragraph.clear() }
            if (bullets.isNotEmpty()) blocks += ChatBlock.Bullets(bullets.toList()).also { bullets.clear() }
        }
        text.replace("**", "").replace("__", "").lines().forEach { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> flush()
                line.startsWith("- ") -> {
                    if (paragraph.isNotEmpty()) blocks += ChatBlock.Paragraph(paragraph.joinToString(" ")).also { paragraph.clear() }
                    bullets += line.removePrefix("- ").trim()
                }
                else -> {
                    if (bullets.isNotEmpty()) blocks += ChatBlock.Bullets(bullets.toList()).also { bullets.clear() }
                    paragraph += line
                }
            }
        }
        flush()
        return blocks
    }

    /** The local day of a message and its separator word: today, yesterday, or "30 nov". */
    fun chatDay(createdAt: String?, today: String, lang: Lang): Pair<String, String>? {
        val date = dateTimeParts(createdAt)?.first ?: return null
        val yesterday = CalendarDate.parse(today)?.plusDays(-1)?.toString()
        val label = when (date) {
            today -> lang.plan["day.today"]
            yesterday -> lang.plan["chat.yesterday"]
            else -> dayShort(date, lang)
        }
        return date to label
    }

    // ---- Vandaag ----

    /** ADR 0025 A19: today has a planned session when an `acceptedToday` item is not skipped (the verdict's "as planned"). */
    fun hasPlannedSession(acceptedToday: List<PlannedWorkout>): Boolean = acceptedToday.any { it.status != ItemStatus.SKIPPED }

    /**
     * Gepland without a plan and without a session today. On the last day of the week a missing plan is no news (planning it is over, and right under
     * "Je plan staat." it reads as if the tap did not work), so it only says that today has none (ADR 0051 H32, #348).
     */
    fun noPlanToday(week: WeekResponse, today: String, lang: Lang): String = lang.plan[if (today == week.to) "today.plannedNone" else "week.none"]

    /** The value of the "Gepland" row: today's workouts `{start} {name} · {intensity}` joined ", "; two: `{start} {kind}` each. */
    fun plannedToday(workouts: List<PlannedWorkout>, lang: Lang, fallbackPlan: Boolean = false): String = when {
        workouts.isEmpty() -> lang.plan["today.plannedNone"]
        else -> workouts.joinToString(", ") { w ->
            val inline = statusInline(w.status, lang)
            val base = if (workouts.size > 1) "${w.start} ${kind(w.kind, lang)}" else "${w.start} ${workoutTitle(w, lang, fallbackPlan)} · ${intensity(w.intensity, lang)}"
            if (inline != null) "$base · $inline" else base
        }
    }

    fun draftDoorPreview(next: WeekResponse, lang: Lang): String = range(next, lang)

    // ---- Weight ----

    private fun kg(value: Double, lang: Lang) = formatNumber(abs(value), lang, 1)

    /** ADR 0022 F24.10: the reason's own sentence; FEW, an unknown reason and an older server (null) keep `weight.noTrend`. */
    private fun noTrendKey(reason: NoTrend?): String = when (reason) {
        NoTrend.SHORT -> "weight.noTrend.SHORT"
        NoTrend.NOISY -> "weight.noTrend.NOISY"
        NoTrend.FEW, NoTrend.UNKNOWN, null -> "weight.noTrend"
    }

    /** ADR 0048 R35: `weight.atGoal` by `goalReached`, else `weight.toGoal` with `toGoalKg`; null unless goal, distance and judgement are all there. */
    fun goalSentence(r: WeightResponse, lang: Lang): String? {
        val goal = r.goalKg ?: return null
        val to = r.toGoalKg ?: return null
        val reached = r.goalReached ?: return null
        val goalText = formatNumber(goal, lang, 1)
        return if (reached) w(lang, "weight.atGoal", "goal" to goalText) else w(lang, "weight.toGoal", "kg" to kg(to, lang), "goal" to goalText)
    }

    /** week-coach.md section 12: the number, the trend sentence, the goal sentence, the window; the unit joined by no-break space. */
    fun weight(r: WeightResponse, lang: Lang): WeightView {
        val latest = r.latestKg ?: return WeightView(null, null, null, null, null, lang.plan["weight.none"])
        val date = formatDayShort(r.latestDate, lang)
        val change = r.changePerWeekKg
        val trend = when {
            change == null -> lang.plan[noTrendKey(r.noTrend)]
            abs(change) < 0.1 -> lang.plan["weight.steady"]
            change < 0 -> w(lang, "weight.down", "kg" to kg(change, lang))
            else -> w(lang, "weight.up", "kg" to kg(change, lang))
        }
        // ADR 0048 R35: the server judges and measures; no subtraction, no tolerance here. One key missing (no goal, an older server) = no sentence.
        val goal = goalSentence(r, lang)
        val latestText = formatNumber(latest, lang, 1)
        val latestLine = w(lang, "weight.latest", "kg" to latestText, "date" to date)
        // ADR 0033 D92: "· zelf ingevoerd" ends the readout line when the day's winning reading is the person's own. A word, never a badge.
        val own = r.points.lastOrNull { it.date == r.latestDate }?.source == WeightSource.MANUAL
        val ownWord = if (own) lang.noGarmin["nog.weight.manual"] else null
        return WeightView(
            latest = latestLine.substringBefore(" · "),
            trend = trend,
            goal = goal,
            // E46 (#189): a no-break space before each dot, so no line starts with one; `nog.weight.manual` keeps its own words together.
            foot = listOfNotNull(latestLine.substringAfter(" · "), lang.plan["weight.window"], ownWord).joinToString("$NBSP· "),
            spoken = listOfNotNull(
                w(lang, "weight.spoken", "kg" to latestText, "date" to formatDayMonth(r.latestDate, lang)),
                trend,
                goal,
                ownWord?.let { "$it." },
            ).joinToString(" "),
            none = null,
            // "Gewicht 84,2 kg, gewogen 28 november.": the part of the spoken label before the trend and the goal sentence.
            head = w(lang, "weight.spoken", "kg" to latestText, "date" to formatDayMonth(r.latestDate, lang)),
        )
    }

    // ---- Settings ----

    fun providerName(coach: CoachStatus, lang: Lang): String = coach.providerName?.takeIf { it.isNotBlank() } ?: lang.plan["provider.unknown"]

    /** The value of the Coach row: `coach.on`, `coach.off` or `coach.unavailable`. */
    fun coachValue(coach: CoachStatus, lang: Lang): String = when {
        !coach.available -> lang.plan["coach.unavailable"]
        coach.enabled -> lang.plan["coach.on"]
        else -> lang.plan["coach.off"]
    }

    /** [weekOn] false (ADR 0033 E50): the off line without the promise of a week plan, `settings.coachNote.offNoPlan`. */
    fun coachNote(coach: CoachStatus, lang: Lang, weekOn: Boolean = true): String = when {
        !coach.available -> lang.plan["chat.notConfigured"]
        coach.enabled -> w(lang, "settings.coachNote.on", "provider" to providerName(coach, lang))
        else -> FunctionsText.weekText(weekOn, "settings.coachNote.off", lang)
    }

    /** The value of the Koppelingen row: `2 agenda's · Mealie`, `Mealie`, `1 agenda` or `Niet gekoppeld`. */
    fun linksValue(i: IntegrationsResponse, lang: Lang): String {
        val n = i.calendar.feeds.size
        val calendars = when (n) {
            0 -> null
            1 -> lang.plan["settings.linksValue.calendars.one"]
            else -> w(lang, "settings.linksValue.calendars.other", "n" to n.toString())
        }
        val mealie = if (i.mealie.configured) lang.plan["settings.linksValue.mealie"] else null
        return when {
            calendars != null -> fill(lang.plan["settings.linksValue"], mapOf("calendars" to calendars, "mealie" to mealie))
            mealie != null -> mealie
            else -> lang.plan["settings.linksValue.none"]
        }
    }

    /** "10:30" for today, "28 nov, 10:30" earlier. */
    fun when_(iso: String?, today: String?, lang: Lang): String {
        val (date, time) = dateTimeParts(iso) ?: return DASH
        return if (date == today) time else "${formatDayShort(date, lang)}, $time"
    }

    fun feedError(code: String?, lang: Lang): String {
        val known = code?.let { "feed.error.$it" }
        if (known != null && lang.plan.has(known)) return lang.plan[known]
        if (code != null && code.startsWith("HTTP_")) return w(lang, "feed.error.HTTP", "status" to code.removePrefix("HTTP_"))
        return lang.plan["feed.error.UNREACHABLE"]
    }

    /** The status of one feed in words: `bijgewerkt 10:30`, `wordt opgehaald…` or `niet bereikbaar · we gebruiken …`. */
    fun feedLine(f: CalendarFeed, today: String?, lang: Lang): String = when (f.status) {
        FeedStatus.OK -> w(lang, "feed.OK", "time" to when_(f.lastFetchedAt, today, lang))
        FeedStatus.PENDING -> lang.plan["feed.PENDING"]
        FeedStatus.FAILED -> w(lang, "feed.FAILED", "error" to feedError(f.errorCode, lang))
        FeedStatus.UNKNOWN -> DASH
    }

    fun mealieStatusLine(m: MealieConnection, today: String?, lang: Lang): String = when (m.status) {
        FeedStatus.OK -> w(lang, "mealie.status.OK", "n" to (m.recipeCount ?: 0).toString(), "time" to when_(m.lastFetchedAt, today, lang))
        FeedStatus.PENDING -> lang.plan["mealie.status.PENDING"]
        // R22: a stored token that no longer decrypts says to link again.
        FeedStatus.FAILED -> lang.plan[if (m.errorCode == "RELINK") "mealie.status.RELINK" else "mealie.status.FAILED"]
        else -> DASH
    }

    fun weekdayWord(iso: Int, lang: Lang): String {
        if (iso !in 1..7) return DASH
        // 2026-11-30 is a Monday.
        val date = CalendarDate(2026, 11, 30).plusDays(iso - 1L).toString()
        return formatWeekdayShort(date, lang).replaceFirstChar(Char::uppercaseChar)
    }

    /** `Di 19:30 · Basketbal · Zwaar · 90 min` (profile.fixedLine). */
    fun fixedLine(s: dev.opencoach.mobile.api.FixedSession, lang: Lang): String = fill(
        lang.plan["profile.fixedLine"],
        mapOf("weekday" to weekdayWord(s.weekday.iso, lang), "start" to s.start, "kind" to kind(s.kind, lang), "intensity" to intensity(s.intensity, lang), "minutes" to minutes(s.minutes, lang)),
    )

    fun timesLine(p: dev.opencoach.mobile.api.CoachProfile, lang: Lang): String =
        w(lang, "profile.timesLine", "earliest" to p.earliest, "latestEnd" to p.latestEnd, "buffer" to p.bufferMinutes.toString())

    fun mealSlotsLine(p: dev.opencoach.mobile.api.CoachProfile, lang: Lang): String =
        p.mealSlots.filter { it != MealSlot.UNKNOWN }.joinToString(", ") { meal(it, lang) }.ifEmpty { DASH }

    fun weightGoalLine(p: dev.opencoach.mobile.api.CoachProfile, lang: Lang): String {
        val kg = p.weightGoalKg ?: return DASH
        // The day stays with its month where the value wraps (#303).
        val date = p.weightGoalDate?.let { formatDayMonth(it, lang).replace(' ', NBSP) }
        return if (date == null) "${formatNumber(kg, lang, 1)}${NBSP}kg"
        else w(lang, "profile.weightGoalLine", "kg" to formatNumber(kg, lang, 1), "date" to date)
    }

    /** Client-side check before PUT (week-coach.md section 10): time order, counts, lengths. */
    fun profileValid(p: dev.opencoach.mobile.api.CoachProfile): Boolean {
        fun time(t: String): Int? {
            val m = Regex("""^(\d{2}):(\d{2})$""").matchEntire(t) ?: return null
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            return if (h in 0..23 && min in 0..59) h * 60 + min else null
        }
        val earliest = time(p.earliest) ?: return false
        val end = time(p.latestEnd) ?: return false
        return earliest < end &&
            p.bufferMinutes in 0..120 &&
            (p.sessionsPerWeek == null || p.sessionsPerWeek in 1..14) &&
            p.fixedSessions.size <= 10 &&
            p.fixedSessions.all { time(it.start) != null && it.minutes in 10..120 } &&
            (p.goalText?.length ?: 0) <= 500 && (p.dislikes?.length ?: 0) <= 500 && (p.notes?.length ?: 0) <= 500 &&
            (p.weightGoalKg == null || p.weightGoalKg > 0.0)
    }
}
