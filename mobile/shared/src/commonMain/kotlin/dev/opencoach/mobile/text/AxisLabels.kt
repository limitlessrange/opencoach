package dev.opencoach.mobile.text

/**
 * Which labels of a chart's axis are drawn (#323, design review S5): a label that stands closer than [MIN_GAP] points to the one drawn before it is left
 * out, so "0 min" and "15 min" never overlap when the labels are large. The first label always stays; the order is the axis' (left to right).
 */
object AxisLabels {
    /** The least room, in points, between the end of one axis label and the start of the next. */
    const val MIN_GAP = 8f

    /** A label on the axis: where its text starts and how wide it is, both in points. */
    data class Span(val left: Float, val width: Float) {
        val right: Float get() = left + width
    }

    /** For each of [spans], in order: whether it is drawn. A left out label does not count as "the one before" for the next. */
    fun shown(spans: List<Span>, minGap: Float = MIN_GAP): List<Boolean> {
        var lastRight = Float.NEGATIVE_INFINITY
        return spans.map { s ->
            val keep = s.left - lastRight >= minGap
            if (keep) lastRight = s.right
            keep
        }
    }
}
