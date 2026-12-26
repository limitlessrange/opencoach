package dev.opencoach.mobile.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.text.SpotLayout
import dev.opencoach.mobile.ui.CheckinHarness.read
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.journal.SpotPage
import dev.opencoach.mobile.ui.screens.journal.SpotTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The ADR's open episode of the ankle, moved so that today (2026-12-01 in the harness) is day 6, with a usual range of 4 to 6. */
internal fun sixDayHealing(): String = read("adr-healing-gastrocnemius-right")
    .replace("2026-11-19", "2026-11-26").replace("2026-11-20", "2026-11-27").replace("2026-11-21", "2026-11-28").replace("2026-11-22", "2026-11-29")
    .replace("\"day\" : 4", "\"day\" : 6").replace("\"low\" : 5", "\"low\" : 4")

/**
 * Design v5 p1-app-rulings #78: on the healing curve day d stands in the middle of its own cell, as its number does. The numbers under the
 * plot are laid out by cells; the plot draws its signs with `SpotLayout.dayX`: the two must be the same place. Synthetic fixture of :shared
 * (the ADR healing answer, moved to six days with a usual range of 4 to 6).
 */
@OptIn(ExperimentalTestApi::class)
class SpotHealCurveUiTest {
    private val ankle = "gastrocnemius-right"

    private fun healing(): String = sixDayHealing()

    private fun check(width: Int, ax5: Boolean) = runDesktopComposeUiTest(width, if (ax5) 6000 else 2400) {
        val routes = mutableMapOf("/api/healing/$ankle" to healing())
        setContent {
            PageHost(routes, mutableListOf(), emptyMap(), {}, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> SpotPage(h.stores.today, ankle, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.PLOT).isNotEmpty() && tagged(SpotTags.DAY + 1).isNotEmpty() }
        waitForIdle()
        val plot = tagged(SpotTags.PLOT).first().boundsInRoot
        val days = generateSequence(1) { it + 1 }.takeWhile { tagged(SpotTags.DAY + it).isNotEmpty() }.toList()
        assertTrue(days.size >= 7, "the curve has at least 7 days: $days")
        // 1 pt, plus the whole pixels the cells' integer widths can add up to (the harness draws 1 px to the point; a phone has 3).
        val density =tagged(SpotTags.PLOT).first().layoutInfo.density.density
        days.forEach { d ->
            val cell = tagged(SpotTags.DAY + d).first().boundsInRoot
            val x = plot.left + SpotLayout.dayX(d, days.size, plot.width)
            assertEquals(x, (cell.left + cell.right) / 2f, 1f * density + 3f, "day $d: the sign stands over the middle of its number (width $width, ax5 $ax5)")
        }
    }

    @Test
    fun `a day sign stands over the middle of its number at the default size`() = check(393, ax5 = false)

    @Test
    fun `a day sign stands over the middle of its number at AX5`() = check(393, ax5 = true)

    @Test
    fun `a day sign stands over the middle of its number on an iPad width`() = check(834, ax5 = false)

    /** Design review (app-46, item 9): the key and the axis line share a line at the default size and stand on two at AX5; the key is a swatch, not a typed glyph. */
    private fun keyAndAxis(ax5: Boolean, body: (key: androidx.compose.ui.geometry.Rect, axis: androidx.compose.ui.geometry.Rect) -> Unit) = runDesktopComposeUiTest(393, if (ax5) 6000 else 2400) {
        val routes = mutableMapOf("/api/healing/$ankle" to healing())
        setContent {
            PageHost(routes, mutableListOf(), emptyMap(), {}, a11y = if (ax5) PlatformA11y.Ax5 else null) { h -> SpotPage(h.stores.today, ankle, {}) }
        }
        waitUntil(timeoutMillis = 10_000) { tagged(SpotTags.CURVE_AXIS).isNotEmpty() && tagged(SpotTags.CURVE_KEY).isNotEmpty() }
        waitForIdle()
        assertTrue(onAllNodes(androidx.compose.ui.test.hasText("▭", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(), "no typed glyph")
        body(tagged(SpotTags.CURVE_KEY).first().boundsInRoot, tagged(SpotTags.CURVE_AXIS).first().boundsInRoot)
    }

    @Test
    fun `the key and the axis line share a line at the default size`() = keyAndAxis(ax5 = false) { key, axis ->
        assertTrue(axis.top < key.bottom, "same line: key $key axis $axis")
    }

    @Test
    fun `the key stands over the axis line at AX5`() = keyAndAxis(ax5 = true) { key, axis ->
        assertTrue(axis.top >= key.bottom, "two lines: key $key axis $axis")
    }
}
