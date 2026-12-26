package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.SegmentStyle
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #323 and the owner's decisions of 2026-12-25: "Soort" (nine kinds, two a row) and the Verloop switch stand as "Hoe zwaar was het?" does:
 * what does not fit beside each other stands one a row on the leading edge, at every text size, never two and one; while it fits it stays as it was.
 * Measured boxes only. Synthetic words.
 */
@OptIn(ExperimentalTestApi::class)
class ChoicesStackUiTest {
    private val kinds = listOf("Hardlopen", "Fietsen", "Zwemmen", "Wandelen", "Krachttraining", "Yoga", "Hiit", "Roeien", "Anders")
    private val switch = listOf("Overzicht", "Trainingen", "Dagboek")

    private data class Shot(val options: List<Rect>, val words: List<Rect>)

    private fun draw(
        options: List<String>, width: Int, a11y: PlatformA11y?, selected: Int?, style: SegmentStyle, columns: Int?, start: Boolean = true,
        then: androidx.compose.ui.test.ComposeUiTest.(Shot) -> Unit,
    ) = runDesktopComposeUiTest(480, 2400) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    Box(Modifier.width(width.dp)) { GcSegmented(options, selected, {}, style = style, columns = columns, startWhenStacked = start, a11yLabel = "x") }
                }
            }
        }
        waitForIdle()
        val boxes = onAllNodes(isSelectable()).fetchSemanticsNodes().map { it.boundsInRoot }
        val words = options.map { onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot }
        then(Shot(boxes, words))
    }

    private fun Shot.rows() = options.map { it.top.toInt() }.distinct().size

    // ---- "Soort": columns = 2 ----

    @Test
    fun `Soort stays two a row while every word has room in its column at the usual size`() =
        draw(kinds, 393, null, 1, SegmentStyle.Answer, 2) { s ->
            assertEquals(5, s.rows(), "nine kinds, two a row: five rows")
            assertEquals(2, s.options.count { it.top == s.options.first().top }, "two beside each other")
        }

    @Test
    fun `Soort at the largest size is one block, one a row, on the left edge, and choosing moves nothing`() {
        var before: List<Rect> = emptyList()
        draw(kinds, 353, PlatformA11y.Ax5, null, SegmentStyle.Answer, 2) { s ->
            assertEquals(9, s.rows(), "one a row")
            val lefts = s.words.map { it.left }
            assertTrue(lefts.max() - lefts.min() < 1.5f, "one left edge: $lefts")
            assertTrue(lefts.min() < s.options.first().left + 32f, "left, not centred: ${s.words.first()} in ${s.options.first()}")
            before = s.options
        }
        draw(kinds, 353, PlatformA11y.Ax5, 3, SegmentStyle.Answer, 2) { s -> assertEquals(before, s.options, "a tap changes no row's place or size") }
    }

    @Test
    fun `Soort in a window too narrow for two words a row goes one a row from the left at the usual size too`() =
        draw(kinds, 220, null, null, SegmentStyle.Answer, 2) { s ->
            assertEquals(9, s.rows(), "never two and one")
            assertTrue(s.words.map { it.left }.let { it.max() - it.min() < 1.5f }, "one left edge: ${s.words}")
        }

    @Test
    fun `without startWhenStacked Soort that does not fit keeps the rows by the labels' widths`() =
        draw(kinds, 220, null, null, SegmentStyle.Answer, 2, start = false) { s -> assertTrue(s.rows() < 9, "not one a row: ${s.rows()}") }

    // ---- choosing moves nothing (design review C2, ruling 3): the real kinds at xxxl, AX1, AX3 and AX5 ----

    @Test
    fun `choosing any answer moves no word and no row, for Soort and the switch, at xxxl AX1 AX3 and AX5`() {
        val sizes = listOf(dev.opencoach.mobile.ui.snapshot.XxxLarge, PlatformA11y.Ax1, PlatformA11y.Ax3, PlatformA11y.Ax5)
        // 353 is a phone's list (393 less its margins); 288 is the narrowest phone's (320 less its margins), where the words are near their line's end.
        for (width in listOf(353, 288)) for (a in sizes) for ((options, style, cols) in listOf(Triple(kinds, SegmentStyle.Answer, 2), Triple(switch, SegmentStyle.Switch, null))) {
            var none: Shot? = null
            draw(options, width, a, null, style, cols) { none = it }
            for (i in options.indices) draw(options, width, a, i, style, cols) { s ->
                val base = none ?: error("no base")
                assertEquals(base.options, s.options, "$width $a $style option $i: every row keeps its place and height")
                for (k in options.indices) {
                    assertEquals(base.words[k].left, s.words[k].left, 0.5f, "$width $a $style option $i: word $k keeps its left edge")
                    // The height: the chosen word is bolder, so its width may differ a little; its number of lines may not.
                    assertEquals(base.words[k].height, s.words[k].height, 0.5f, "$width $a $style option $i: word $k keeps its lines")
                }
            }
        }
    }

    // ---- the Verloop switch ----

    @Test
    fun `the switch is one row while its three words fit and at the usual size on a phone`() =
        draw(switch, 353, null, 0, SegmentStyle.Switch, null) { s -> assertEquals(1, s.rows()) }

    @Test
    fun `the switch at the largest size stands one under the other from the left, one block`() {
        var before: List<Rect> = emptyList()
        draw(switch, 353, PlatformA11y.Ax5, 0, SegmentStyle.Switch, null) { s ->
            assertEquals(3, s.rows())
            val lefts = s.words.map { it.left }
            assertTrue(lefts.max() - lefts.min() < 1.5f, "one left edge: $lefts")
            assertTrue(lefts.min() < s.options.first().left + 32f, "left, not centred")
            before = s.options
        }
        draw(switch, 353, PlatformA11y.Ax5, 2, SegmentStyle.Switch, null) { s -> assertEquals(before, s.options, "a tap changes no row") }
    }

    @Test
    fun `the switch in a window too narrow for three words goes three rows from the left, never two and one`() =
        draw(switch, 200, null, 1, SegmentStyle.Switch, null) { s ->
            assertEquals(3, s.rows())
            assertTrue(s.words.map { it.left }.let { it.max() - it.min() < 1.5f }, "one left edge: ${s.words}")
        }

    @Test
    fun `a switch without startWhenStacked is centred as before at the largest size`() =
        draw(switch, 353, PlatformA11y.Ax5, 0, SegmentStyle.Switch, null, start = false) { s ->
            val lefts = s.words.map { it.left }
            assertTrue(lefts.max() - lefts.min() > 1.5f, "centred words differ in left edge: $lefts")
        }
}
