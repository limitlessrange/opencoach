package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0031 ruling 5 (design D79): at an accessibility text size `GcToggleRow` puts the switch under the text (beside it the text column is
 * a few characters wide and "binnengekomen" breaks inside the word); at ordinary sizes the switch stays beside it.
 */
@OptIn(ExperimentalTestApi::class)
class ToggleRowAx5Test {
    private val headline = "Training binnengekomen"
    private val supporting = "Als er een nieuwe training binnenkomt, met de vraag hoe het ging."

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun androidx.compose.ui.test.ComposeUiTest.text(t: String) =
        onNode(hasText(t), useUnmergedTree = true).bounds()

    @Test
    fun `at AX5 the switch sits under the text and the text keeps the full width`() = runDesktopComposeUiTest(393, 1600) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Box(Modifier.width(361.dp).testTag("row")) { GcToggleRow(headline, true, {}, supporting = supporting) }
            }
        }
        waitForIdle()
        val row = onNodeWithTag("row").bounds()
        val head = text(headline)
        val sub = text(supporting)
        assertTrue(head.width > row.width * 0.9f, "the headline keeps the row's width: ${head.width} of ${row.width}")
        assertTrue(sub.width > row.width * 0.9f, "the supporting line keeps the row's width: ${sub.width} of ${row.width}")
        assertTrue(row.bottom - sub.bottom >= 24f * density.density, "the switch is under the text: row ends ${row.bottom}, text ends ${sub.bottom}")
    }

    @Test
    fun `at AX3 no word of the headline is broken inside`() = runDesktopComposeUiTest(393, 1600) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax3) {
                Box(Modifier.width(361.dp)) { GcToggleRow(headline, true, {}, supporting = supporting) }
            }
        }
        waitForIdle()
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        assertTrue(onNode(hasText(headline), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        val words = headline.split(' ')
        val lines = (0 until layouts.single().lineCount).map { layouts.single().layoutInput.text.text.substring(layouts.single().getLineStart(it), layouts.single().getLineEnd(it)).trim() }
        assertEquals(words, lines.flatMap { it.split(' ') }, "each word whole: $lines")
    }

    /**
     * D81 §4 (N4), #77: in a column too narrow for "binnengekomen" at AX5 the word breaks only at its curated point (binnen·gekomen, a drawn
     * "-" at display time), and the text read out stays the dictionary string.
     */
    @Test
    fun `at AX5 binnengekomen breaks only at its curated point and is read whole`() = runDesktopComposeUiTest(393, 1600) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Box(Modifier.width(250.dp)) { GcToggleRow(headline, true, {}, supporting = supporting) }
            }
        }
        waitForIdle()
        val drawn = dev.opencoach.mobile.text.TextFit.DRAWN // the sign itself and the soft hyphen (#77)
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        // Found by the dictionary string: the semantics text carries no soft hyphen.
        assertTrue(onNode(hasText(headline), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        val l = layouts.single()
        val lines = (0 until l.lineCount).map { l.layoutInput.text.text.substring(l.getLineStart(it), l.getLineEnd(it)) }
        assertEquals(listOf("Training", "binnen$drawn", "gekomen"), lines.map { it.trim() }, "binnen·gekomen: $lines")
    }

    @Test
    fun `at an ordinary size the switch stays beside the text`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false) { Box(Modifier.width(361.dp).testTag("row")) { GcToggleRow(headline, true, {}, supporting = supporting) } }
        }
        waitForIdle()
        val row = onNodeWithTag("row").bounds()
        val head = text(headline)
        assertTrue(head.width < row.width - 40f * density.density, "the switch takes its column beside the text: ${head.width} of ${row.width}")
    }
}
