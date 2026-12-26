package dev.opencoach.mobile

import dev.opencoach.mobile.text.SpotLayout
import kotlin.test.Test
import kotlin.test.assertEquals

class SpotLayoutTest {
    @Test
    fun `the chart axis keeps 52 dp while its words are short`() {
        assertEquals(52f, SpotLayout.axisWidth(30f))
        assertEquals(52f, SpotLayout.axisWidth(46f))
    }

    @Test
    fun `a day stands in the middle of its own cell`() {
        assertEquals(10f, SpotLayout.dayX(1, 7, 140f))
        assertEquals(130f, SpotLayout.dayX(7, 7, 140f))
        assertEquals(70f, SpotLayout.dayX(4, 7, 140f))
    }

    @Test
    fun `the usual band is whole cells from the left of the first to the right of the last`() {
        assertEquals(60f to 120f, SpotLayout.usualBand(4, 6, 7, 140f))
        assertEquals(0f to 140f, SpotLayout.usualBand(1, 7, 7, 140f))
    }

    @Test
    fun `the chart axis grows to its widest word and a gap`() {
        assertEquals(106f, SpotLayout.axisWidth(100f))
        assertEquals(52f + 1f, SpotLayout.axisWidth(47f))
    }
}
