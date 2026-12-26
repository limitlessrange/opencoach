package dev.opencoach.mobile.text

import dev.opencoach.mobile.api.CompositionCourse
import dev.opencoach.mobile.api.CompositionVerdict
import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.format.formatDayShort
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.composition
import kotlin.math.abs

/**
 * The "Vet en spieren" block of Gewicht (ADR 0036 sections 7-9), all text composed: [head] is its own heading node, [sentence] + [fat] +
 * [muscle] are read as one node with [spoken], [foot] is readable text and not spoken. A null change leaves the change part out.
 */
data class CompositionView(val head: String, val sentence: String, val fat: String, val muscle: String, val foot: String, val spoken: String, val water: String? = null)

/** ADR 0036 section 9: code to words. Pure functions of the data, the direction the page already reads and the language. */
object CompositionText {
    private val NBSP: Char = Char(0xA0) // U+00A0 by its code, never as a raw (invisible) character

    private val KNOWN_COURSES = setOf(CompositionCourse.FITS, CompositionCourse.PARTLY, CompositionCourse.DIFFERS)
    private val KNOWN_VERDICTS = setOf(
        CompositionVerdict.GAIN_MOSTLY_LEAN, CompositionVerdict.GAIN_MIXED, CompositionVerdict.GAIN_MOSTLY_FAT, CompositionVerdict.LOSS_MOSTLY_FAT,
        CompositionVerdict.LOSS_MIXED, CompositionVerdict.LOSS_MOSTLY_LEAN, CompositionVerdict.STEADY, CompositionVerdict.STEADY_FAT_DOWN,
        CompositionVerdict.STEADY_FAT_UP, CompositionVerdict.UNCLEAR,
    )

    /** The change rule of section 8: null = no change part, |x| < 0.1 = steady, below zero = down with |x|, else up. */
    fun change(x: Double?, lang: Lang): String? = when {
        x == null -> null
        abs(x) < 0.1 -> lang.composition["composition.change.steady"]
        x < 0 -> join(lang.composition.fill("composition.change.down", "kg" to kg(x, lang)))
        else -> join(lang.composition.fill("composition.change.up", "kg" to kg(x, lang)))
    }

    /** Null when the response has no composition or the app does not know its verdict. */
    fun view(r: WeightResponse, direction: WeightDirection?, lang: Lang): CompositionView? {
        val c = r.composition ?: return null
        if (c.verdict !in KNOWN_VERDICTS) return null
        val t = lang.composition
        // ADR 0036 D10: with nothing measured of the water, the steady sentence does not say that it holds steady
        val verdict = t[if (c.verdict == CompositionVerdict.STEADY && c.waterPct == null) "composition.verdict.STEADY_NO_WATER" else "composition.verdict.${c.verdict}"]
        val known = direction != null && direction != WeightDirection.UNKNOWN
        // ADR 0036 section 5: an unknown verdict or course code draws no block; the known set is explicit, not a dictionary probe.
        if (c.course != null && c.course !in KNOWN_COURSES) return null
        val course = if (known && c.course != null) t["composition.course.${c.course}.$direction"] else null
        val sentence = if (course == null) verdict else "$verdict $course"
        val fat = join(t.fill("composition.fat", "kg" to formatNumber(c.fatKg, lang, 1), "pct" to formatNumber(c.fatPct, lang, 1)))
        val muscle = join(t.fill("composition.muscle", "kg" to formatNumber(c.muscleKg, lang, 1)))
        val fatChange = change(c.fatChangePerWeekKg, lang)
        val muscleChange = change(c.muscleChangePerWeekKg, lang)
        // ADR 0037 C13: the water line is `{water}` alone, only when the latest composition day has one; it joins the spoken text.
        val water = c.waterPct?.let { t.fill("composition.water", "pct" to formatNumber(it, lang, 1)) }
        val note = t["composition.note"]
        val foot = if (c.latestDate != r.latestDate) "${t.fill("composition.measured", "date" to formatDayShort(c.latestDate, lang))} $note" else note
        return CompositionView(
            head = t["composition.head"],
            sentence = sentence,
            fat = line(fat, fatChange),
            muscle = line(muscle, muscleChange),
            foot = foot,
            spoken = "$sentence ${spoken(fat, fatChange)} ${spoken(muscle, muscleChange)}" + (if (water == null) "" else " $water.") + chartChanges(r, lang),
            water = water,
        )
    }

    /** `{part}` + no-break space + "· " + `{change}`, so a wrapped line never starts with the dot; the part alone without a change. */
    private fun line(part: String, change: String?): String = if (change == null) part else "$part$NBSP· $change"

    /** ADR 0038 E9: per drawn chart in order ` {title} {change}.` with the long day; the plots, dates and legend are not spoken. */
    private fun chartChanges(r: WeightResponse, lang: Lang): String = CompositionChart.charts(r, lang).joinToString("") { " ${it.title} ${it.changeSpoken}." }

    private fun spoken(part: String, change: String?): String = if (change == null) "$part." else "$part, $change."

    private fun kg(x: Double, lang: Lang) = formatNumber(abs(x), lang, 1)

    /** "{kg} kg" never breaks between the number and the unit. */
    private fun join(s: String): String = s.replace(Regex("""(\d) kg"""), "$1${NBSP}kg")
}
