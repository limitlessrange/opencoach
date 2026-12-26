package dev.opencoach.mobile.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.snapshot.XxxLarge
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A long value beside a short headline (Eten › "Je dagdoel" · "op basis van wat je verbrandt volgens Garmin", 2026-12-02) took the
 * whole row and left the headline a column one letter wide. The value now gets at most 60 % of the row and wraps inside it.
 */
@OptIn(ExperimentalTestApi::class)
class GcListItemValueTest {
    private val headline = "Je dagdoel"
    private val value = "op basis van wat je verbrandt volgens Garmin"

    private fun androidx.compose.ui.test.ComposeUiTest.layoutOf(text: String): TextLayoutResult {
        val node = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().single()
        val out = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.single()
    }

    @Test
    fun `a long value beside a short headline wraps and leaves the headline on one line`() = runDesktopComposeUiTest(393, 300) {
        setContent { GcTheme(regular = false, darkOverride = false) { GcListItem(headline, value = value, onClick = null) } }
        waitForIdle()
        assertEquals(1, layoutOf(headline).lineCount, "the headline stays one line")
        val v = layoutOf(value)
        assertTrue(v.lineCount in 2..3, "the long value wraps inside its share (lines: ${v.lineCount})")
    }

    @Test
    fun `a short value stays on one line beside the headline`() = runDesktopComposeUiTest(393, 300) {
        setContent { GcTheme(regular = false, darkOverride = false) { GcListItem(headline, value = "2.250 kcal", onClick = null) } }
        waitForIdle()
        assertEquals(1, layoutOf(headline).lineCount)
        assertEquals(1, layoutOf("2.250 kcal").lineCount)
    }

    @Test
    fun `a value that is one long word takes more than its share when it fits and stands under the headline when it does not`() {
        val address = "coach.voorbeeld.example.org"
        for ((width, beside) in listOf(320 to true, 220 to false)) runDesktopComposeUiTest(width, 300) {
            setContent { GcTheme(regular = false, darkOverride = false) { GcListItem("Server", value = address, onClick = null) } }
            waitForIdle()
            assertEquals(1, layoutOf(address).lineCount, "$width: the address is whole")
            assertEquals(1, layoutOf("Server").lineCount)
            val top = { text: String -> onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().single().boundsInRoot }
            assertEquals(beside, top(address).top < top("Server").bottom, "$width: beside the headline")
        }
    }

    /** The rows of Gewicht (#303): at the largest normal text size "Streefgewicht" broke as "Streefgewi / cht". */
    @Test
    fun `at the largest normal text size no headline or value breaks inside a word`() {
        val rows = listOf("Streefgewicht" to "80,0 kg vóór 1 mei", "Afvallen of aankomen" to "Afvallen, 0,5 kg per week", "Weegdagen" to "Geen vaste dagen", headline to value)
        // 321, 303 and 248: the inside of a card on a phone of 393, 375 and 320 wide.
        for (width in listOf(321, 303, 248)) runDesktopComposeUiTest(width, 900) {
            setContent {
                GcTheme(regular = false, darkOverride = false, a11yOverride = XxxLarge) {
                    androidx.compose.foundation.layout.Column { rows.forEach { (h, v) -> GcListItem(h, value = v, onClick = {}) } }
                }
            }
            waitForIdle()
            for (text in rows.flatMap { listOf(it.first, it.second) }) {
                val l = layoutOf(text)
                val shown = l.layoutInput.text.text
                val lines = (0 until l.lineCount).map { shown.substring(l.getLineStart(it), l.getLineEnd(it)) }
                assertTrue(text.split(' ').all { w -> lines.any { w in it } }, "$width: every word of '$text' is whole on a line: $lines")
            }
        }
    }
}
