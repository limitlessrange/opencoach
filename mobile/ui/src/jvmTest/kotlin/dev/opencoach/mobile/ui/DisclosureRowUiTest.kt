package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.DISCLOSURE_ARROW_TAG
import dev.opencoach.mobile.ui.components.DisclosureArrowAtFirstLine
import dev.opencoach.mobile.ui.components.DisclosureRow
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #323 (design review S4, code review C5/C6): the arrow of a block that opens stands level with the FIRST line of its text, whether the text is one line
 * (centred in the row's minimum height) or wraps, at AX1 and AX5. Synthetic words only.
 */
@OptIn(ExperimentalTestApi::class)
class DisclosureRowUiTest {
    private fun check(a11y: PlatformA11y, width: Int, text: String, expectLines: (Int) -> Boolean) = runDesktopComposeUiTest(480, 1600) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    Box(Modifier.width(width.dp)) {
                        DisclosureRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("row")) {
                            Text(text, style = Gc.type.subhead, modifier = Modifier.weight(1f))
                            DisclosureArrowAtFirstLine(false, Gc.type.subhead)
                        }
                    }
                }
            }
        }
        waitForIdle()
        val node = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().first()
        val out = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        val layout = out.single()
        assertTrue(expectLines(layout.lineCount), "lines: ${layout.lineCount}")
        val firstLineMid = node.boundsInRoot.top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
        val arrow = onNodeWithTag(DISCLOSURE_ARROW_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val arrowMid = (arrow.top + arrow.bottom) / 2f
        // A one-line text stays in the middle of the row's minimum height (the arrow follows it, not the other way round).
        if (layout.lineCount == 1) {
            val row = onNodeWithTag("row", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val textMid = node.boundsInRoot.top + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
            assertTrue(abs(textMid - (row.top + row.bottom) / 2f) <= 2.5f * density.density, "one line stays centred in the row: text mid $textMid, row $row")
        }
        // 2.5: an arrow taller than its line cannot go above the row's top (tickTop clamps at 0), so it stands up to 2 pt low; it was 4 to 6.5 pt (#323 S4).
        assertTrue(abs(arrowMid - firstLineMid) <= 2.5f * density.density, "arrow mid $arrowMid, first line mid $firstLineMid (arrow $arrow, text ${node.boundsInRoot}, line 0 ${layout.getLineTop(0)}..${layout.getLineBottom(0)})")
    }

    @Test
    fun `the arrow is level with a one-line text at AX1 and AX5`() {
        check(PlatformA11y.Ax1, 393, "Garmin") { it == 1 }
        check(PlatformA11y.Ax5, 393, "Garmin") { it == 1 }
    }

    @Test
    fun `the arrow stands at the first line of a text that wraps at AX1 and AX5`() {
        check(PlatformA11y.Ax1, 200, "Niet meegeteld door Garmin vandaag") { it > 1 }
        check(PlatformA11y.Ax5, 320, "Niet meegeteld door Garmin vandaag") { it > 1 }
    }
}
