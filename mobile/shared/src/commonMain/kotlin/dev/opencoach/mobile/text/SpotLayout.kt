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
}
