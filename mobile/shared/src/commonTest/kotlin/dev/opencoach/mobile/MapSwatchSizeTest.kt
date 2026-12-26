package dev.opencoach.mobile

import dev.opencoach.mobile.text.MapSwatchSize
import kotlin.test.Test
import kotlin.test.assertEquals

class MapSwatchSizeTest {
    @Test
    fun `the swatch is 16 at the default size whatever the font`() {
        assertEquals(16f, MapSwatchSize.dp(11f, largeText = false))
        assertEquals(16f, MapSwatchSize.dp(17f, largeText = false))
    }

    @Test
    fun `at large text the swatch is 0 point 9 times the font size rounded to a whole point`() {
        assertEquals(40f, MapSwatchSize.dp(44f, largeText = true))
        assertEquals(48f, MapSwatchSize.dp(53f, largeText = true))
        assertEquals(30f, MapSwatchSize.dp(33f, largeText = true))
        assertEquals(21f, MapSwatchSize.dp(23.5f, largeText = true))
    }
}
