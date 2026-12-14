package dev.garmincoach.mobile.ui.screens.today

import dev.garmincoach.mobile.api.WeightDirection
import dev.garmincoach.mobile.api.WeightResponse
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.CompositionText
import dev.garmincoach.mobile.text.PlanText
import dev.garmincoach.mobile.ui.i18n.redesign
import kotlin.math.abs

/** The Gewicht readout's two footnote lines and its spoken label (ADR 0024 section 4.5, D78 section 3). */
internal data class WeightLines(val line: String?, val line2: String?, val spoken: String?, val goalLine: Boolean, val tileLine2: String? = null)

/** Vandaag by goal (D78): the order rule and the goal line. Pure functions of the data, so the states are unit tested. */
internal object TodayGoal {
    /** U+00A0 written by its code, never as a raw (invisible) character (N24). */
    private val NBSP: Char = Char(0xA0)

    /** LOSE or GAIN = goal order; HOLD, not chosen and unknown = day order (the direction as `FoodText.profileDirection` read it). */
    fun goalOrder(direction: WeightDirection?): Boolean = direction == WeightDirection.LOSE || direction == WeightDirection.GAIN

    /** The goal reached: LOSE at or below it, GAIN at or above it, or within 0,1 kg; a goal on the far side counts as reached (D77). */
    fun reached(reference: Double, goal: Double, direction: WeightDirection): Boolean = when {
        abs(reference - goal) < 0.1 -> true
        direction == WeightDirection.LOSE -> reference <= goal
        else -> reference >= goal
    }

    private fun kg(value: Double, lang: Lang) = formatNumber(abs(value), lang, 1)

    /** A number never leaves its unit: the kg after [number] joins it with a no-break space. */
    private fun glue(text: String, vararg numbers: String): String = numbers.fold(text) { acc, n -> acc.replace("$n kg", "$n${NBSP}kg") }

    /**
     * The readout's lines. [direction] LOSE/GAIN is goal order: the first line is the goal line (when the goal is set) and the trend
     * moves to the second; otherwise the trend alone is the first line, as before. Null for a person without a weigh-in (the caller
     * shows `weight.none`).
     */
    fun lines(r: WeightResponse, direction: WeightDirection?, lang: Lang): WeightLines? {
        val latest = r.latestKg ?: return null
        val view = PlanText.weight(r, lang)
        val trend = view.trend
        val goal = r.goalKg
        val head = view.head ?: view.spoken.orEmpty()
        if (!goalOrder(direction) || goal == null || direction == null) {
            // Day order (and a goal order without a goal weight): the trend as today, no goal sentence in the spoken label either.
            return WeightLines(trend, null, listOfNotNull(head, trend).joinToString(" "), goalLine = false)
        }
        // The weight the tile shows (owner 2026-12-12: "94,1 kg, nog 4,9 kg tot 90,0 kg" from the 7-day average did not add up).
        val reference = latest
        val goalText = formatNumber(goal, lang, 1)
        val atGoal = reached(reference, goal, direction)
        val diff = kg(reference - goal, lang)
        val line = if (atGoal) lang.redesign["today.goal.reached"] else glue(lang.redesign.w("today.goal.toGo", "kg" to diff, "goal" to goalText), diff, goalText)
        val spokenGoal = if (atGoal) PlanText.w(lang, "weight.atGoal", "goal" to goalText) else glue(PlanText.w(lang, "weight.toGoal", "kg" to diff, "goal" to goalText), diff, goalText)
        // The tile's second line is the short form ("daalt 0,4 kg per week", CompositionText.change, the same words as the composition block);
        // the long sentence (`trend`) stays in the spoken label and in the page.
        return WeightLines(line, trend, listOfNotNull(head, spokenGoal, trend).joinToString(" "), goalLine = true, tileLine2 = CompositionText.change(r.changePerWeekKg, lang) ?: trend)
    }
}
