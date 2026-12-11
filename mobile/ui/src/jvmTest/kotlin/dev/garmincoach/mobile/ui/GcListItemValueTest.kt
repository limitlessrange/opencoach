package dev.garmincoach.mobile.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import dev.garmincoach.mobile.ui.components.GcListItem
import dev.garmincoach.mobile.ui.theme.GcTheme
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
}
