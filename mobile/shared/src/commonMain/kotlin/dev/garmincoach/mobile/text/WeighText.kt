package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.WeighInState
import dev.garmincoach.mobile.api.Weekday
import dev.garmincoach.mobile.format.CalendarDate
import dev.garmincoach.mobile.format.formatWeekdayLong
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.weigh

/** The Week line of a weigh day (design D80 section 3): [label] 560 ink2 ("Wegen"), [rest] 400 ink after " · ", and the spoken form. */
data class WeighLine(val label: String, val rest: String, val spoken: String)

/** Weigh days (ADR 0022 F25, design D80): the picker's pure rules, the value lines and the Week line. */
object WeighText {
    /** U+00A0 written by its code, never as a raw (invisible) character (N24). */
    val NBSP: Char = Char(0xA0)

    /** Between the label and the state of the Week line: " · " with a no-break space before the dot, so an AX wrap falls after it (D80 section 3). */
    val SEP = "$NBSP· "

    /** ISO weekdays 1-7, each once, in week order (the server's own form: distinct and sorted). */
    fun normalize(days: Collection<Int>): List<Int> = days.filter { it in 1..7 }.distinct().sorted()

    /** One toggle of the picker: [iso] in when out, out when in. */
    fun toggle(days: List<Int>, iso: Int): List<Int> = normalize(if (iso in days) days - iso else days + iso)

    // 2026-11-30 is a Monday: the date only picks the weekday word.
    private fun dateOf(iso: Int): String = CalendarDate(2026, 11, 30).plusDays(iso - 1L).toString()

    /** The cell label: the short name with a capital ("Ma", "Mon"). */
    fun cell(iso: Int, lang: Lang): String = FoodText.upperFirst(formatWeekdayShort(dateOf(iso), lang))

    /** The long weekday a screen reader speaks for a toggle ("maandag"). */
    fun longName(iso: Int, lang: Lang): String = formatWeekdayLong(dateOf(iso), lang)

    /**
     * The value of the door and the read row (D80 section 1): the short names as in `fixedMeal.line`, ", " between, `fixedMeal.everyDay` for
     * all seven, capitalised at the start ("Ma, wo, vr"); `profile.weighDays.none` when empty.
     */
    fun value(days: List<Int>, lang: Lang): String {
        val set = normalize(days)
        if (set.isEmpty()) return lang.weigh["profile.weighDays.none"]
        return FoodText.upperFirst(FixedMealText.daysText(set.map { Weekday(it) }, lang))
    }

    /** `week.weigh.planned` / `week.weigh.done` for [state]; UNKNOWN reads as planned (the day is a weigh day). */
    private fun stateWord(state: WeighInState, lang: Lang): String =
        lang.weigh[if (state == WeighInState.DONE) "week.weigh.done" else "week.weigh.planned"].replace("✓ ", "✓$NBSP")

    /**
     * The Week line (D80 section 3): label and rest (the state), and its spoken form (done reads `week.weigh.spokenDone`: "vinkje" is not said).
     * Null for a day that is not a weigh day.
     */
    fun weekLine(state: WeighInState?, lang: Lang): WeighLine? {
        state ?: return null
        val w = lang.weigh
        val label = w["week.weigh"]
        val rest = stateWord(state, lang)
        val spoken = if (state == WeighInState.DONE) w["week.weigh.spokenDone"] else w.w("week.weigh.line", "weigh" to label, "state" to w["week.weigh.planned"])
        return WeighLine(label, rest, spoken)
    }

    /** The profile form's note under the picker. */
    fun note(lang: Lang): String = lang.weigh["profile.weighDays.note"]
}
