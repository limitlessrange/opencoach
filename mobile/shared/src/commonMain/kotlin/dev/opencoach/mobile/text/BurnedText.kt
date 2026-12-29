package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.TargetHistory
import dev.opencoach.mobile.api.TargetHistoryDay
import dev.opencoach.mobile.api.TargetHistoryWeek
import dev.opencoach.mobile.format.CalendarDate
import dev.opencoach.mobile.format.DASH
import dev.opencoach.mobile.format.formatDayRange
import dev.opencoach.mobile.format.formatDayMonth
import dev.opencoach.mobile.format.formatWeekdayLong
import dev.opencoach.mobile.format.formatWeekdayShort
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.food
import dev.opencoach.mobile.i18n.plan
import dev.opencoach.mobile.state.LoadState
import kotlin.math.abs

/** What the Gewicht history section shows (design D98 section 4): the states of the table, one per call of [Burned.phase]. */
enum class HistoryPhase {
    /** Nothing known yet, mode not known to be without a Garmin: no heading, two blocks. */
    LOADING,
    /** Nothing known yet, mode known without a Garmin: the existing section's own skeleton, as today. */
    CHART_LOADING,
    /** The first read failed: `target.historyError` and the verb. */
    FAILED,
    /** As [FAILED] while a read after "Probeer opnieuw" (or a pull, or a new day) is running: the verb is busy. */
    FAILED_BUSY,
    /** The existing chart, exactly as it is on Dagdoel. */
    CHART,
    /** "Gegeten en verbrand". */
    WEEK,
}

/** The week in one sentence (design 2 "The week"): a lead with its tail, or only the few-days line. */
sealed interface BurnedMean {
    data class Lead(val lead: String, val tail: String) : BurnedMean
    data class Few(val text: String) : BurnedMean
}

/** The kinds of a day's word, in the order of the design table (first match wins). */
enum class BurnedWord { TODAY, NONE, EVEN, UNDER, OVER, NO_FOOD, INCOMPLETE, NO_GARMIN, WAITING }

/** One day row as words and lengths; [eatenPct] and [burnedPct] are 0..100 or null (a null is a dash, never a bar). */
data class BurnedDay(
    val date: String,
    val kind: BurnedWord,
    /** "ma 7". */
    val shortDate: String,
    val word: String,
    /** The two words with a difference are 15/21 640 ink, the rest 13/18 400 ink2. */
    val strong: Boolean,
    val eaten: String,
    val burned: String,
    val eatenPct: Float?,
    val burnedPct: Float?,
    val eatenOpen: Boolean,
    val burnedOpen: Boolean,
    /** A day opens with a burned value or with a line of design 8 (`logStatus`); else it is plain text. */
    val canOpen: Boolean,
    /** The day has `burnedKcal`: its open block holds the resting and active lines (or `burned.day.noParts`); without it only the log. */
    val hasBurned: Boolean,
    /** Design 8: the reason line and the one button of the day, null = none. */
    val log: DayLog?,
    /** ADR 0022 F40.3: the open day ends with the door to its page in Eten. */
    val door: Boolean = false,
    /** The first line of an open day, only with a difference (0 = "Evenveel"). */
    val first: String?,
    /** The resting and active lines of an open day, null = the `burned.day.noParts` line. */
    val parts: Pair<String, String>?,
    /** "gegeten 2.210 kcal" (null: nothing eaten) and "verbrand 2.630 kcal" (null: nothing burned), for the stacked row. */
    val eatenText: String?,
    val burnedText: String?,
    val spoken: String,
)

/**
 * "Gegeten en verbrand" on Gewicht (design D98 docs/design/v4/burned-eaten.md; ADR 0022 F37): every decision of the section in one pure
 * place, so the screen only draws. No client arithmetic on the answer: a difference and a mean are fields of it (`balanceKcal`,
 * `meanBalanceKcal`); the only numbers made here are the rounded ones for show and the length of a bar. The web twin is `lib/burned.ts`.
 */
object Burned {
    /** `food.week.even`: a difference under 100 kcal either way is "about equal". */
    const val EVEN_BELOW = 100.0

    private val NBSP = FoodText.NBSP

    private fun weeksOf(h: TargetHistory): List<TargetHistoryWeek> = h.weeks.sortedBy { it.from }

    /**
     * Which of the two sections Gewicht shows (design 1): the answer holds a burned value, an eaten value and a week, and the mode is not
     * known to be without a Garmin (null = not known yet: the answer decides, the server knew it).
     */
    fun showsBurned(h: TargetHistory, noGarmin: Boolean?): Boolean =
        noGarmin != true && h.days.any { it.burnedKcal != null } && h.days.any { it.intakeKcal != null } && h.weeks.isNotEmpty()

    /** True when the mode is known to be without a Garmin (NONE or PENDING); null while it is not known. */
    fun noGarmin(mode: dev.opencoach.mobile.api.GarminMode?): Boolean? = mode?.let { it != dev.opencoach.mobile.api.GarminMode.CONNECTED }

    /**
     * The state of the section (design 4). [kept] = the last answer of this visit: Dagdoel and the profile form read the same loader
     * without `keepOnError`, so the store can be Error or Loading while an answer is known; that answer stays on screen (FAILED is only for
     * "nothing known"). [wasFailed]: nothing was known and a read of this visit failed, so a read that starts now is the verb's busy state,
     * not the skeleton. [readStarted]: the read that opening the page starts has begun; an old Error of an earlier visit before that is
     * the skeleton, not the error line. [noGarmin] as [showsBurned].
     */
    fun phase(state: LoadState<TargetHistory>, kept: TargetHistory?, wasFailed: Boolean, noGarmin: Boolean?, readStarted: Boolean = true): HistoryPhase {
        val answer = (state as? LoadState.Data)?.value ?: kept
        if (answer != null) return if (showsBurned(answer, noGarmin)) HistoryPhase.WEEK else HistoryPhase.CHART
        val skeleton = if (noGarmin == true) HistoryPhase.CHART_LOADING else HistoryPhase.LOADING
        return when {
            state is LoadState.Error && readStarted -> HistoryPhase.FAILED
            wasFailed && state is LoadState.Loading -> HistoryPhase.FAILED_BUSY
            else -> skeleton
        }
    }

    /** The Monday of the week a calendar date is in; null for something that is no date. */
    fun mondayOf(date: String): String? = CalendarDate.parse(date)?.let { it.plusDays(-(it.isoDayOfWeek - 1).toLong()).toString() }

    private fun plusDays(date: String, n: Long): String = CalendarDate.parse(date)?.plusDays(n)?.toString() ?: date

    /** Design 2: it opens on the week of "yesterday", the last day but one of the answer (on a Monday that is last week). */
    fun defaultMonday(days: List<TargetHistoryDay>): String? {
        val yesterday = if (days.size >= 2) days[days.size - 2] else days.lastOrNull()
        return yesterday?.let { mondayOf(it.date) }
    }

    /** The Monday on screen: the picked one while the answer still lists it, else the default week (a week gone from `weeks`). */
    fun resolveMonday(picked: String?, h: TargetHistory): String {
        val weeks = weeksOf(h)
        if (picked != null && weeks.any { it.from == picked }) return picked
        val default = defaultMonday(h.days)
        if (default != null && weeks.any { it.from == default }) return default
        return weeks.lastOrNull()?.from ?: default ?: ""
    }

    /** The neighbours of a week in `weeks`; null at an end (that button is hidden and keeps its width). */
    fun neighbours(h: TargetHistory, monday: String): Pair<String?, String?> {
        val weeks = weeksOf(h)
        val i = weeks.indexOfFirst { it.from == monday }
        return (if (i > 0) weeks[i - 1].from else null) to (if (i >= 0 && i < weeks.size - 1) weeks[i + 1].from else null)
    }

    fun weekOf(h: TargetHistory, monday: String): TargetHistoryWeek? = weeksOf(h).firstOrNull { it.from == monday }

    /** "Today" for this section only = the last day of the answer; never the device clock. */
    fun lastDate(h: TargetHistory): String? = h.days.lastOrNull()?.date

    /** The days of a week that have a row: Monday first, up to the last day of the answer (days still to come get none). */
    fun weekDays(h: TargetHistory, monday: String): List<TargetHistoryDay> {
        val sunday = plusDays(monday, 6)
        return h.days.filter { it.date >= monday && it.date <= sunday }
    }

    /**
     * "Day changed" (design 4): the page is shown on a later calendar day than the last day of the answer. The caller asks once per
     * RETURN to the page, never from the state, so a server that still answers yesterday cannot make a loop. Nothing known and the read
     * failed (design 4 FAILED x midnight): [failedOn] = the device day of that failed read; a return on a later day reads once.
     */
    fun dayChanged(h: TargetHistory?, today: String, failedOn: String? = null): Boolean {
        val last = h?.let { lastDate(it) } ?: failedOn ?: return false
        return today > last
    }

    /**
     * Design 2 "Week label": the running week (it holds the last day) and the one before name themselves; older weeks are the range alone.
     * [stacked] puts the range on a second line (design 5).
     */
    fun weekLabel(lang: Lang, h: TargetHistory, monday: String, stacked: Boolean = false): String {
        val range = formatDayRange(monday, plusDays(monday, 6), lang)
        val last = lastDate(h)
        val sunday = plusDays(monday, 6)
        val prefix = when {
            last != null && last >= monday && last <= sunday -> lang.plan["week.this"]
            last != null && last >= plusDays(monday, 7) && last <= plusDays(monday, 13) -> lang.food["burned.lastWeek"]
            else -> null
        } ?: return range
        return if (stacked) "$prefix\n$range" else "${prefix}${NBSP}· $range"
    }

    private val DAYS_GAP = Regex("""(\d) (dagen|days)""")
    private val OF_FOUR_GAP = Regex("""(\d) (van de 4|of the 4)""")

    /** A number never parts from "dagen", and "{n} van de 4" ("{n} of the 4") is glued at every space (design 6, S6). */
    private fun days(text: String): String =
        OF_FOUR_GAP.replace(DAYS_GAP.replace(text) { "${it.groupValues[1]}$NBSP${it.groupValues[2]}" }) { "${it.groupValues[1]}$NBSP${it.groupValues[2].replace(' ', NBSP)}" }

    /** The week in one sentence; null when the answer lists no such week. */
    fun mean(lang: Lang, week: TargetHistoryWeek?): BurnedMean? {
        if (week == null) return null
        val mean = week.meanBalanceKcal ?: return BurnedMean.Few(days(FoodText.w(lang, "burned.mean.few", "n" to week.countedDays.toString())))
        val n = week.countedDays.toString()
        if (abs(mean) < EVEN_BELOW) return BurnedMean.Lead(lang.food["burned.mean.even"], days(FoodText.w(lang, "burned.mean.evenTail", "n" to n)))
        val lead = FoodText.w(lang, if (mean < 0) "burned.mean.under" else "burned.mean.over", "kcal" to FoodText.n(abs(mean), lang))
        return BurnedMean.Lead(lead, days(FoodText.w(lang, "burned.mean.tail", "n" to n)))
    }

    /** Design 2 "The word of a day", first match wins. */
    fun wordKind(d: TargetHistoryDay, isToday: Boolean): BurnedWord {
        val balance = d.balanceKcal
        return when {
            isToday -> BurnedWord.TODAY
            d.intakeKcal == null && d.burnedKcal == null -> BurnedWord.NONE
            balance != null && abs(balance) < EVEN_BELOW -> BurnedWord.EVEN
            balance != null -> if (balance < 0) BurnedWord.UNDER else BurnedWord.OVER
            d.intakeKcal == null -> BurnedWord.NO_FOOD
            !d.complete -> BurnedWord.INCOMPLETE
            d.burnedKcal == null -> BurnedWord.NO_GARMIN
            else -> BurnedWord.WAITING
        }
    }

    /** The highest eaten or burned number of the WHOLE answer: 100 % of a bar, so a length means the same in every week. */
    fun barMax(h: TargetHistory): Double = h.days.maxOfOrNull { maxOf(it.intakeKcal ?: 0.0, it.burnedKcal ?: 0.0) } ?: 0.0

    private fun pct(v: Double?, max: Double): Float? = if (v == null) null else if (max <= 0.0) 0f else minOf(100.0, v / max * 100.0).toFloat()

    private fun upperFirst(text: String): String = text.replaceFirstChar { it.uppercase() }

    /** "Maandag 7 december" (a part that starts a spoken sentence gets its capital). */
    fun longDate(date: String, lang: Lang): String = upperFirst(formatWeekdayLong(date, lang)) + " " + formatDayMonth(date, lang)

    /** "ma 7": the date column. */
    fun shortDate(date: String, lang: Lang): String = formatWeekdayShort(date, lang) + " " + (CalendarDate.parse(date)?.day ?: "")

    /** ADR 0022 F40.3: a day that says "niet volledig" or "niets opgeschreven" has a door to Eten, only while Eten is on, never today. */
    fun door(d: TargetHistoryDay, isToday: Boolean, foodOn: Boolean): Boolean =
        foodOn && wordKind(d, isToday).let { it == BurnedWord.INCOMPLETE || it == BurnedWord.NO_FOOD }

    /** A day opens with what [BurnedLog.canOpen] names, or with its door. */
    fun canOpen(d: TargetHistoryDay, isToday: Boolean, foodOn: Boolean): Boolean = BurnedLog.canOpen(d, isToday) || door(d, isToday, foodOn)

    fun dayView(lang: Lang, d: TargetHistoryDay, isToday: Boolean, max: Double, saving: LogSaving? = null, foodOn: Boolean = false): BurnedDay {
        val burned = d.burnedKcal
        val balance = d.balanceKcal
        val resting = d.burnedRestingKcal
        val active = d.burnedActiveKcal
        val kind = wordKind(d, isToday)
        val word = when (kind) {
            BurnedWord.UNDER, BurnedWord.OVER -> FoodText.w(lang, if (kind == BurnedWord.UNDER) "burned.row.under" else "burned.row.over", "kcal" to FoodText.n(abs(balance ?: 0.0), lang))
            BurnedWord.INCOMPLETE -> lang.food["target.history.lane"]
            BurnedWord.TODAY -> lang.food["burned.row.today"]
            BurnedWord.NONE -> lang.food["burned.row.none"]
            BurnedWord.EVEN -> lang.food["burned.row.even"]
            BurnedWord.NO_FOOD -> lang.food["burned.row.noFood"]
            BurnedWord.NO_GARMIN -> lang.food["burned.row.noGarmin"]
            BurnedWord.WAITING -> lang.food["burned.row.waiting"]
        }
        val first = when {
            balance == null -> null
            balance == 0.0 -> lang.food["burned.day.equal"]
            else -> FoodText.w(lang, if (balance < 0) "burned.day.under" else "burned.day.over", "kcal" to FoodText.n(abs(balance), lang))
        }
        val eatenText = d.intakeKcal?.let { FoodText.w(lang, "burned.eaten", "kcal" to FoodText.n(it, lang)) }
        val burnedText = burned?.let { FoodText.w(lang, "burned.burned", "kcal" to FoodText.n(it, lang)) }
        val figures = listOfNotNull(eatenText, burnedText).mapIndexed { i, t -> if (i == 0) upperFirst(t) else t }.joinToString(", ")
        val tail = first ?: "${upperFirst(word)}."
        return BurnedDay(
            date = d.date,
            kind = kind,
            shortDate = shortDate(d.date, lang),
            word = word,
            strong = kind == BurnedWord.EVEN || kind == BurnedWord.UNDER || kind == BurnedWord.OVER,
            eaten = d.intakeKcal?.let { FoodText.n(it, lang) } ?: DASH,
            burned = burned?.let { FoodText.n(it, lang) } ?: DASH,
            eatenPct = pct(d.intakeKcal, max),
            burnedPct = pct(burned, max),
            eatenOpen = kind == BurnedWord.TODAY || kind == BurnedWord.INCOMPLETE,
            burnedOpen = kind == BurnedWord.TODAY || kind == BurnedWord.WAITING,
            canOpen = canOpen(d, isToday, foodOn),
            door = door(d, isToday, foodOn),
            hasBurned = burned != null,
            log = BurnedLog.view(lang, d, isToday, saving),
            first = first,
            parts = if (resting != null && active != null) FoodText.w(lang, "food.kcal", "n" to FoodText.n(resting, lang)) to FoodText.w(lang, "food.kcal", "n" to FoodText.n(active, lang)) else null,
            eatenText = eatenText,
            burnedText = burnedText,
            spoken = FoodText.plain(listOf("${longDate(d.date, lang)}.", if (figures.isEmpty()) "" else "$figures.", tail).filter { it.isNotEmpty() }.joinToString(" ")),
        )
    }

    /** Design 5: at AX5 (body text of 50 pt or more) every part of a stacked row has its own line. [bodyScale] = body scale over the default 17. */
    fun partsOwnLine(bodyScale: Float): Boolean = bodyScale >= 50f / 17f

    /** Every date of the answer as the date column writes it: the column is measured over ALL of them, never over the week on screen (R1). */
    fun dateTexts(h: TargetHistory, lang: Lang): List<String> = h.days.map { shortDate(it.date, lang) }

    /** One single word of the row words and whether it is drawn in the strong style (15/21 640 ink) or in the footnote style. */
    data class WordSource(val text: String, val strong: Boolean)

    /**
     * Every single word (split on spaces) the word column can ever hold in this language, with its style: `burned.row.even` is strong; today,
     * noFood, noGarmin, waiting, none and `target.history.lane` are footnote. The two words that carry a number (under, over) wrap between the
     * number and the word and are not in it. Never the words of the week on screen (R1).
     */
    fun wordTokens(lang: Lang): List<WordSource> {
        val strong = listOf(lang.food["burned.row.even"]).map { it to true }
        val soft = listOf("burned.row.today", "burned.row.noFood", "burned.row.noGarmin", "burned.row.waiting", "burned.row.none", "target.history.lane").map { lang.food[it] to false }
        return (strong + soft).flatMap { (text, isStrong) -> text.split(' ').filter { it.isNotEmpty() }.map { WordSource(it, isStrong) } }.distinct()
    }

    /**
     * The word column, in dp: 96 always, 144 from a section width of 480 dp (iPad: every word on one line), and wider when the widest single word
     * ([widestWordDp], measured at this text size over [wordTokens]) needs more; never the width of the week's words (R1, R6).
     */
    fun wordColumn(sectionWidthDp: Float, widestWordDp: Float = 0f): Float = maxOf(if (sectionWidthDp >= WORD_WIDE_FROM) 144f else 96f, widestWordDp)

    private const val WORD_WIDE_FROM = 480f

    /** Spacing of a stacked row and of an open day, in dp (design 5 R10; "Other accessibility sizes" 4, AX5 16). */
    data class StackGaps(
        /** Between the wrapped parts of a row (the date and word, the eaten and burned parts), and between the date/word row and them. */
        val betweenParts: Int,
        /** Above the first line of an open day. */
        val openTop: Int,
        /** Between the pairs (label + number) of an open day. */
        val betweenPairs: Int,
        /** Inside a part (two lines at AX5) the line height is this times the text size; null = the style's own. */
        val partLineHeight: Float?,
    )

    fun stackGaps(ownLine: Boolean): StackGaps =
        if (ownLine) StackGaps(betweenParts = 16, openTop = 12, betweenPairs = 16, partLineHeight = 1.15f)
        else StackGaps(betweenParts = 4, openTop = 8, betweenPairs = 12, partLineHeight = null)
}

/**
 * What the page keeps for the section (design 4 state table): `week` (its Monday) and `open` (dates), never an index. Kept in the page,
 * above the error page; leaving the page drops it; a mode without a Garmin clears it.
 */
data class BurnedState(val week: String? = null, val open: Set<String> = emptySet()) {
    /** The first answer lands: the week is set once (the default week); after that only ‹ › moves it. */
    fun landed(h: TargetHistory): BurnedState = if (week != null || h.days.isEmpty()) this else copy(week = Burned.defaultMonday(h.days))

    /**
     * The read that opening the page started landed (design 4 R3): the week is set again from that answer, unless this visit moved it
     * (a tap on ‹ ›, a tap on a day: [touched]) or keyboard focus is inside the section. [before] = the answer the store held when that read
     * started; the same instance means the read failed (the loader keeps what it had) and the week stays.
     */
    fun opened(h: TargetHistory, before: TargetHistory?, touched: Boolean, focusInside: Boolean): BurnedState =
        if (h === before || touched || focusInside) this else copy(week = Burned.defaultMonday(h.days) ?: week)

    /** ‹ or ›: another week, every day closed. */
    fun go(monday: String): BurnedState = BurnedState(monday, emptySet())

    /** A tap on a day: that day toggles; no other day moves. */
    fun toggle(date: String): BurnedState = copy(open = if (date in open) open - date else open + date)

    /**
     * A re-read took what let a day open from it (`burnedKcal` and its line of design 8, or with [foodOn] the door to a day that does not
     * count): it closes (and stays closed if it comes back). Same rule as the row's.
     */
    fun pruned(h: TargetHistory, foodOn: Boolean = false): BurnedState {
        val last = Burned.lastDate(h)
        val keep = open.filter { date -> h.days.any { it.date == date && Burned.canOpen(it, it.date == last, foodOn) } }.toSet()
        return if (keep.size == open.size) this else copy(open = keep)
    }

    /** The mode becomes "no Garmin": the next time the section shows it is a new visit. */
    fun cleared(): BurnedState = BurnedState()
}
