package dev.opencoach.mobile

import dev.opencoach.mobile.text.TickSize
import kotlin.test.Test
import kotlin.test.assertEquals

/** #81: the tick is 12 at normal sizes and 0.9 times the font size, rounded, at large text; 8 between tick and word there. */
class TickSizeTest {
    @Test
    fun `at normal sizes the tick is 12 whatever the font size`() {
        assertEquals(12, TickSize.points(13f, large = false))
        assertEquals(12, TickSize.points(40f, large = false))
    }

    @Test
    fun `at large text the tick is nine tenths of the font size rounded to a whole point`() {
        assertEquals(21, TickSize.points(23.4f, large = true))
        assertEquals(40, TickSize.points(44.4f, large = true))
        assertEquals(36, TickSize.points(40f, large = true))
        assertEquals(12, TickSize.points(0f, large = true))
    }

    @Test
    fun `the gap is eight at large text and what it was before at normal sizes`() {
        assertEquals(8, TickSize.gap(large = true, normal = 6))
        assertEquals(8, TickSize.gap(large = true, normal = 3))
        assertEquals(6, TickSize.gap(large = false, normal = 6))
        assertEquals(3, TickSize.gap(large = false, normal = 3))
    }
}
