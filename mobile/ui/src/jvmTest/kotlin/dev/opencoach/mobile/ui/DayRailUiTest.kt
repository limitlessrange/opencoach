package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.BodySeverity
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.text.DayRailBracket
import dev.opencoach.mobile.text.HealCell
import dev.opencoach.mobile.ui.CheckinHarness.tagged
import dev.opencoach.mobile.ui.screens.today.DayRail
import dev.opencoach.mobile.ui.screens.today.TodayTags
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design v5 section 13.2 (p1-app-rulings #91): the day rail has no grey block and no dashed start; "meestal weg" is a bracket of 1 pt over the
 * usual days with its words above it, ending at the bracket's right end, one line; a gap of 2 above and below the bracket.
 */
@OptIn(ExperimentalTestApi::class)
class DayRailUiTest {
    /** Days 1..6, today day 3, usual [lo]..[hi] (1-based). */
    private fun cells(lo: Int, hi: Int) = (1..6).map { d ->
        HealCell(if (d < 3) BodySeverity.MILD else null, d == 3, d == 3, "dag $d", d in lo..hi)
    }

    private fun rail(lo: Int, hi: Int, label: String = "meestal weg", ax5: Boolean = false, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(393, 300) {
            setContent {
                GcTheme(a11yOverride = if (ax5) PlatformA11y.Ax5 else null) {
                    CompositionLocalProvider(LocalLang provides Lang.NL) {
                        Box(Modifier.fillMaxSize().background(Gc.colors.bg).padding(start = 12.dp, top = 12.dp)) { DayRail(cells(lo, hi), label) }
                    }
                }
            }
            waitForIdle()
            check()
        }

    private fun androidx.compose.ui.test.ComposeUiTest.density() = tagged(TodayTags.RAIL_BRACKET).single().layoutInfo.density.density

    @Test
    fun `the usual days have no fill and no dashed start`() = rail(4, 6) {
        val px = onRoot().captureToImage().toPixelMap()
        val bg = px[2, 2]
        // The corners of cells 4..6 (usual) and the former dashed edge column: all the page's colour, none of the rail's cells has a fill.
        for (i in 3..5) {
            val b = tagged(TodayTags.RAIL_CELL + i).single().boundsInRoot
            listOf(b.left + 1, b.right - 2).forEach { x ->
                listOf(b.top + 1, b.bottom - 2).forEach { y -> assertEquals(bg, px[x.toInt(), y.toInt()], "cell ${i + 1} corner ($x,$y) is the page colour") }
            }
        }
        val first = tagged(TodayTags.RAIL_CELL + 3).single().boundsInRoot
        for (y in first.top.toInt() + 1 until first.bottom.toInt() - 1) {
            assertEquals(bg, px[first.left.toInt(), y], "no dashed line at the left edge of the first usual cell (y $y)")
        }
    }

    @Test
    fun `the bracket spans the usual cells inset by 2 and a single day is 12 wide`() {
        rail(4, 6) {
            val b = tagged(TodayTags.RAIL_BRACKET).single().boundsInRoot
            val d = density()
            val origin = tagged(TodayTags.RAIL_CELL + 0).single().boundsInRoot.left
            val span = DayRailBracket.span(3, 5)
            assertEquals(origin + span.first * d, b.left, 1.5f * d, "left end")
            assertEquals((span.second - span.first) * d, b.width, 1.5f * d, "width")
        }
        rail(5, 5) {
            val b = tagged(TodayTags.RAIL_BRACKET).single().boundsInRoot
            assertEquals(12f * density(), b.width, 1.5f * density(), "one usual day: 12 wide")
        }
    }

    @Test
    fun `the words end at the bracket's right end and stand above it with a gap of 2`() = rail(4, 6) {
        val w = tagged(TodayTags.RAIL_WORDS).single().boundsInRoot
        val b = tagged(TodayTags.RAIL_BRACKET).single().boundsInRoot
        val c = tagged(TodayTags.RAIL_CELL + 3).single().boundsInRoot
        val d = density()
        assertEquals(b.right, w.right, 1.5f * d, "the words end where the bracket ends")
        assertEquals(2f * d, b.top - w.bottom, 2f * d, "2 between the words and the bracket")
        assertEquals(2f * d, c.top - b.bottom, 1.5f * d, "2 between the bracket and the cells")
        assertTrue(w.bottom <= b.top && b.bottom <= c.top, "words, bracket, cells in that order")
    }

    @Test
    fun `words wider than the rail so far start at the rail's left edge`() = rail(1, 1, label = "meestal weg binnen een dag of twee") {
        val w = tagged(TodayTags.RAIL_WORDS).single().boundsInRoot
        val first = tagged(TodayTags.RAIL_CELL + 0).single().boundsInRoot
        assertEquals(first.left, w.left, 1.5f, "starts at the left edge")
        assertTrue(w.right > tagged(TodayTags.RAIL_BRACKET).single().boundsInRoot.right, "it runs past the bracket's right end")
    }

    @Test
    fun `at the largest text size the words stay on one line above the bracket`() = rail(4, 6, ax5 = true) {
        val w = tagged(TodayTags.RAIL_WORDS).single().boundsInRoot
        val b = tagged(TodayTags.RAIL_BRACKET).single().boundsInRoot
        assertTrue(w.bottom <= b.top + 0.5f, "words above the bracket")
        assertTrue(w.height < 3 * 20f * density(), "one line (height ${w.height})")
        assertTrue(w.left >= tagged(TodayTags.RAIL_CELL + 0).single().boundsInRoot.left - 1f, "never left of the rail")
    }
}
