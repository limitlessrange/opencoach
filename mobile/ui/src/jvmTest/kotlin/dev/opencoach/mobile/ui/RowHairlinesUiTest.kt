package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.HealLine
import dev.opencoach.mobile.text.HealingLineModel
import dev.opencoach.mobile.text.Mark
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcListSection
import dev.opencoach.mobile.ui.screens.today.SpotRows
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design v5 section 13.2 (p1-app-rulings #80): between the rows of a card a `hair` line of 1 pt, inset by the padding on both sides, between rows
 * only. Grouped lists (the doors card, settings): measured on the drawn pixels, the line is as far from the card's right edge as from its left.
 * Je lijf: a line above every spot row but the first and above the "more" row, none on top, none after the last. Synthetic rows.
 */
@OptIn(ExperimentalTestApi::class)
class RowHairlinesUiTest {
    private fun line(part: String) = HealLine(part, Mark.MILD, part, "PAIN", "dag 2", null, null, emptyList(), part)

    @Test
    fun `a grouped list draws its line from the inset to the inset on the other side`() = runDesktopComposeUiTest(393, 600) {
        setContent {
            GcTheme {
                Box(Modifier.fillMaxSize().background(Gc.colors.bg)) {
                    GcListSection { GcListItem("A"); GcListItem("B"); GcListItem("C") }
                }
            }
        }
        waitForIdle()
        val px = onRoot().captureToImage().toPixelMap()
        val mid = px.width / 2
        // A line: a row whose middle pixel differs from the rows 3 px above and below, which are the same as each other.
        val hit = (3 until px.height - 4).filter { y -> px[mid, y] != px[mid, y - 3] && px[mid, y - 3] == px[mid, y + 3] }
        val lines = hit.filter { it - 1 !in hit }
        assertEquals(2, lines.size, "two lines between three rows: $lines")
        lines.forEach { y ->
            val c = px[mid, y]
            val xs = (0 until px.width).filter { px[it, y] == c }
            val left = xs.first()
            val right = px.width - 1 - xs.last()
            assertTrue(kotlin.math.abs(left - right) <= 2, "the line is as far from the right edge as from the left: left $left, right $right")
            assertEquals(16, left, "the line starts one inset (16) from the card's left edge")
        }
    }

    private fun spots(h: HealingLineModel, ax5: Boolean = false, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(393, 1200) {
        setContent {
            GcTheme(a11yOverride = if (ax5) PlatformA11y.Ax5 else null) {
                CompositionLocalProvider(dev.opencoach.mobile.ui.LocalLang provides Lang.NL) { SpotRows(h, {}, rule = false) }
            }
        }
        waitForIdle()
        check()
    }

    @Test
    fun `Je lijf has a line above every row but the first and above the more row`() = spots(HealingLineModel(listOf(line("a"), line("b")), "en nog een", "c")) {
        assertEquals(0, tagged(TodayTags.SPOT_HAIR + 0).size, "none on top")
        assertEquals(1, tagged(TodayTags.SPOT_HAIR + 1).size, "above the second row")
        assertEquals(1, tagged(TodayTags.SPOT_HAIR + "more").size, "above the more row")
        assertEquals(0, tagged(TodayTags.SPOT_HAIR + 2).size, "none after the last")
        val l = tagged(TodayTags.SPOT_HAIR + 1).single().boundsInRoot
        val d = tagged(TodayTags.SPOT_HAIR + 1).single().layoutInfo.density.density
        assertEquals(16f * d, l.left, 1f, "inset 16 on the left")
        assertEquals(393f - 16f * d, l.right, 1f, "inset 16 on the right")
    }

    @Test
    fun `Je lijf with one spot and no more row has no line at all`() = spots(HealingLineModel(listOf(line("a")), null, null)) {
        assertTrue(tagged(TodayTags.SPOT_HAIR + 0).isEmpty() && tagged(TodayTags.SPOT_HAIR + 1).isEmpty() && tagged(TodayTags.SPOT_HAIR + "more").isEmpty(), "no line for a single row")
    }

    @Test
    fun `Je lijf draws its lines at the largest text size too`() = spots(HealingLineModel(listOf(line("a"), line("b")), "en nog een", "c"), ax5 = true) {
        assertEquals(1, tagged(TodayTags.SPOT_HAIR + 1).size)
        assertEquals(1, tagged(TodayTags.SPOT_HAIR + "more").size)
    }
}
