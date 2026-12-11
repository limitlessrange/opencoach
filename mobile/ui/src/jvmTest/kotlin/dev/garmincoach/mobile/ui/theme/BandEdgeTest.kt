package dev.garmincoach.mobile.ui.theme

import dev.garmincoach.mobile.ui.components.bandEdge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** v5 §6.4: the edges of "je normaal" are 1 pt dashed in the metric hue; solid (and 2 pt) in Increase Contrast; never the neutral `edge`. */
class BandEdgeTest {
    @Test
    fun `the band edge is dashed one point in the metric hue`() {
        listOf(GcColors.Dark, GcColors.Light).forEach { c ->
            listOf(c.hrv, c.load, c.sleep, c.rhr, c.bb).forEach { hue ->
                val e = bandEdge(c, hue)
                assertEquals(hue, e.color, "the edge takes the metric hue")
                assertNotEquals(c.edge, e.color, "not the neutral edge")
                assertEquals(1f, e.widthDp)
                assertEquals(true, e.dashed)
            }
        }
    }

    @Test
    fun `the band edge is solid and heavier in Increase Contrast`() {
        listOf(GcColors.DarkIc, GcColors.LightIc).forEach { c ->
            val e = bandEdge(c, c.hrv)
            assertEquals(c.hrv, e.color)
            assertEquals(2f, e.widthDp)
            assertEquals(false, e.dashed)
        }
    }
}
