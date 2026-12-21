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
    fun `the chart axis grows to its widest word and a gap`() {
        assertEquals(106f, SpotLayout.axisWidth(100f))
        assertEquals(52f + 1f, SpotLayout.axisWidth(47f))
    }
}
