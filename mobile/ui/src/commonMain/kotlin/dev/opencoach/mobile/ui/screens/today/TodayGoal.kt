package dev.opencoach.mobile.ui.screens.today

import dev.opencoach.mobile.api.WeightDirection
import dev.opencoach.mobile.api.WeightResponse
import dev.opencoach.mobile.format.formatNumber
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.CompositionText
import dev.opencoach.mobile.text.PlanText
import dev.opencoach.mobile.ui.i18n.redesign
import kotlin.math.abs

/**
 * The Gewicht readout's two footnote lines and its spoken label (ADR 0024 section 4.5, D78 section 3). [noTrendYet]: the tile's second line is
 * the long "geen trend" sentence instead of the short change (#298: it then stands apart from the goal line).
 */
internal data class WeightLines(
    val line: String?, val line2: String?, val spoken: String?, val goalLine: Boolean, val tileLine2: String? = null, val noTrendYet: Boolean = false,
)

/** Vandaag by goal (D78): the order rule and the goal line. Pure functions of the data, so the states are unit tested. */
internal object TodayGoal {
    /** U+00A0 written by its code, never as a raw (invisible) character (N24). */
    private val NBSP: Char = Char(0xA0)

    /** LOSE or GAIN = goal order; HOLD, not chosen and unknown = day order (the direction as `FoodText.profileDirection` read it). */
    fun goalOrder(direction: WeightDirection?): Boolean = direction == WeightDirection.LOSE || direction == WeightDirection.GAIN

    private fun kg(value: Double, lang: Lang) = formatNumber(abs(value), lang, 1)

    /** A number never leaves its unit: the kg after [number] joins it with a no-break space. */
    private fun glue(text: String, vararg numbers: String): String = numbers.fold(text) { acc, n -> acc.replace("$n kg", "$n${NBSP}kg") }

    /**
     * The readout's lines. [direction] LOSE/GAIN is goal order: the first line is the goal line (when the goal is set) and the trend
     * moves to the second; otherwise the trend alone is the first line, as before. Null for a person without a weigh-in (the caller
     * shows `weight.none`).
     */
    fun lines(r: WeightResponse, direction: WeightDirection?, lang: Lang): WeightLines? {
        if (r.latestKg == null) return null
        val view = PlanText.weight(r, lang)
        val trend = view.trend
        val goal = r.goalKg
        val toGoal = r.toGoalKg
        val reached = r.goalReached
        val head = view.head ?: view.spoken.orEmpty()
        if (!goalOrder(direction) || goal == null || toGoal == null || reached == null) {
            // Day order (and a goal order without a goal weight, or without one of the server's two keys, ADR 0048 R35): the trend as today,
            // no goal sentence in the spoken label either.
            return WeightLines(trend, null, listOfNotNull(head, trend).joinToString(" "), goalLine = false)
        }
        // ADR 0048 R35: the server judges and measures on the two numbers the tile shows; the shown line and the spoken label take the same two values.
        val goalText = formatNumber(goal, lang, 1)
        val diff = kg(toGoal, lang)
        val line = if (reached) lang.redesign["today.goal.reached"] else glue(lang.redesign.w("today.goal.toGo", "kg" to diff, "goal" to goalText), diff, goalText)
        val spokenGoal = if (reached) PlanText.w(lang, "weight.atGoal", "goal" to goalText) else glue(PlanText.w(lang, "weight.toGoal", "kg" to diff, "goal" to goalText), diff, goalText)
        // The tile's second line is the short form ("daalt 0,4 kg per week", CompositionText.change, the same words as the composition block);
        // the long sentence (`trend`) stays in the spoken label and in the page.
        val change = CompositionText.change(r.changePerWeekKg, lang)
        return WeightLines(
            line, trend, listOfNotNull(head, spokenGoal, trend).joinToString(" "), goalLine = true, tileLine2 = change ?: trend, noTrendYet = change == null,
        )
    }
}
