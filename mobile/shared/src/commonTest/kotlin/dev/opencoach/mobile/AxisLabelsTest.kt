package dev.opencoach.mobile

import dev.opencoach.mobile.text.AxisLabels
import dev.opencoach.mobile.text.AxisLabels.Span
import kotlin.test.Test
import kotlin.test.assertEquals

class AxisLabelsTest {
    @Test
    fun `labels with room between them are all drawn`() {
        assertEquals(listOf(true, true, true), AxisLabels.shown(listOf(Span(0f, 30f), Span(60f, 40f), Span(120f, 40f))))
    }

    @Test
    fun `a label closer than 8 points to the one before it is left out and the first stays`() {
        // "0 min" 0-40, "15 min" starts at 44: 4 apart, left out; "30 min" at 120 is far enough from the first.
        assertEquals(listOf(true, false, true), AxisLabels.shown(listOf(Span(0f, 40f), Span(44f, 50f), Span(120f, 50f))))
    }

    @Test
    fun `exactly 8 points apart is enough`() {
        assertEquals(listOf(true, true), AxisLabels.shown(listOf(Span(0f, 40f), Span(48f, 40f))))
    }

    @Test
    fun `a label that was left out does not push the next one away`() {
        // The second is left out (3 apart); the third is 10 from the FIRST, so it stays.
        assertEquals(listOf(true, false, true), AxisLabels.shown(listOf(Span(0f, 40f), Span(43f, 40f), Span(50f, 40f))))
    }

    @Test
    fun `no labels give no answers`() {
        assertEquals(emptyList(), AxisLabels.shown(emptyList()))
    }
}
