package dev.opencoach.mobile.text

import kotlin.math.max

/** Layout decisions of the spot page's chart (BL-260): the numbers are the screen's, the choice is made here. */
object SpotLayout {
    /** The least width of the severity axis column, in dp (the width of "ernstig" at the default size, plus room). */
    const val MIN_AXIS = 52f

    /** What the axis column keeps free beside its widest label, in dp. */
    const val AXIS_GAP = 6f

    /**
     * The width of the chart's severity axis column in dp: its widest label (measured, one line) and a gap, never under [MIN_AXIS]. A
     * fixed 52 dp broke "ernstig" inside the word at the largest text size.
     */
    fun axisWidth(widestLabel: Float): Float = max(MIN_AXIS, widestLabel + AXIS_GAP)

    /**
     * Where day [day] (1 = the first) stands on a plot [width] wide with [last] days: in the middle of its own cell, under which its number
     * is drawn (design v5 p1-app-rulings #78). The sign of day 1 and of the last day then stay inside the plot.
     */
    fun dayX(day: Int, last: Int, width: Float): Float = (day - 0.5f) * width / last

    /** The band "meestal weg" from [low] to [high] as whole cells: its left and right edge on a plot [width] wide. */
    fun usualBand(low: Int, high: Int, last: Int, width: Float): Pair<Float, Float> = (low - 1) * width / last to high * width / last
}
