package dev.opencoach.mobile.text

import kotlin.math.roundToInt

/**
 * #81 (p1-app-rulings): the drawn tick (the check-in's "✓") grows with the text it stands beside. At normal sizes it is 12 x 12 with
 * the gap it had; at an accessibility size it is 0.9 times the font size of that text, rounded to a whole point, with 8 between tick
 * and word. Pure, so the table of the ruling is a test and not a screenshot.
 */
object TickSize {
    const val NORMAL = 12
    const val LARGE_GAP = 8
    private const val RATIO = 0.9f

    fun points(fontSize: Float, large: Boolean): Int = if (!large || fontSize <= 0f) NORMAL else (RATIO * fontSize).roundToInt()

    /** The gap between tick and word: [normal] (6 beside a line, 3 inside a segment) at normal sizes, 8 at large text. */
    fun gap(large: Boolean, normal: Int): Int = if (large) LARGE_GAP else normal
}
