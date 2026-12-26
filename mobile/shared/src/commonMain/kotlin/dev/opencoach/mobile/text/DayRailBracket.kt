package dev.opencoach.mobile.text

/**
 * Design v5 p1-app-rulings #91: the day rail of the check-in card has no grey field behind "meestal weg": the usual days are bracketed above the
 * cells. The bracket runs over the first to the last usual cell and starts and ends [INSET] inside the outer cells, so for a single day it is
 * still 12 wide. All numbers in dp.
 */
object DayRailBracket {
    /** The width of a day cell of the rail. */
    const val CELL = 16f

    /** How far inside the outer usual cells the bracket starts and ends. */
    const val INSET = 2f

    /** The strokes at both ends of the bracket, down. */
    const val END = 4f

    /** The gap between the words and the bracket, and between the bracket and the circles. */
    const val GAP = 2f

    /** The left and right end of the bracket, from the rail's left edge, for usual cells [first] to [last] (indexes, inclusive). */
    fun span(first: Int, last: Int): Pair<Float, Float> = first * CELL + INSET to (last + 1) * CELL - INSET

    /**
     * Where the words "meestal weg" start: their right edge is the bracket's right edge; when they are wider than the rail so far they start at
     * the rail's left edge (0). [bracketRight] and [wordsWidth] in the same unit.
     */
    fun wordsStart(bracketRight: Float, wordsWidth: Float): Float = maxOf(0f, bracketRight - wordsWidth)
}
