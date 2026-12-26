package dev.opencoach.mobile

import dev.opencoach.mobile.text.DayRailBracket
import kotlin.test.Test
import kotlin.test.assertEquals

class DayRailBracketTest {
    @Test
    fun `the bracket starts and ends 2 inside the outer usual cells`() {
        assertEquals(50f to 94f, DayRailBracket.span(3, 5))
        assertEquals(2f to 14f, DayRailBracket.span(0, 0))
    }

    @Test
    fun `a single usual day is still 12 wide`() {
        val (l, r) = DayRailBracket.span(4, 4)
        assertEquals(12f, r - l)
    }

    @Test
    fun `the words end at the bracket and start at the rail's left edge when they are wider`() {
        assertEquals(30f, DayRailBracket.wordsStart(94f, 64f))
        assertEquals(0f, DayRailBracket.wordsStart(94f, 120f))
        assertEquals(0f, DayRailBracket.wordsStart(94f, 94f))
    }
}
