package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.screens.settings.FIXED_LINE_TAG
import dev.opencoach.mobile.ui.screens.settings.FIXED_REMOVE_TAG
import dev.opencoach.mobile.ui.screens.settings.FixedSessionRow
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #89 review: the fixed-session row stacks its button under the text at an accessibility size (beside it the text had a few letters a line). */
@OptIn(ExperimentalTestApi::class)
class FixedSessionRowUiTest {
    private fun androidx.compose.ui.test.ComposeUiTest.row(a11y: PlatformA11y?): Pair<androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect> {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                Box(Modifier.width(361.dp)) { FixedSessionRow("Maandag 18:00 Hardlopen Duurloop 60 min", "Verwijder") { } }
            }
        }
        waitForIdle()
        val line = onNodeWithTag(FIXED_LINE_TAG).fetchSemanticsNode().boundsInRoot
        val remove = onNodeWithTag(FIXED_REMOVE_TAG).fetchSemanticsNode().boundsInRoot
        return line to remove
    }

    @Test
    fun `at the default size the button stands beside the text`() = runDesktopComposeUiTest(393, 852) {
        val (line, remove) = row(null)
        assertTrue(remove.left >= line.right - 1f && remove.top < line.bottom, "one row: text $line button $remove")
    }

    @Test
    fun `at AX5 the button stands under the text and the text has the full row`() = runDesktopComposeUiTest(393, 1600) {
        val (line, remove) = row(PlatformA11y.Ax5)
        assertTrue(remove.top >= line.bottom - 1f, "the button is under the text: text $line button $remove")
        assertTrue(line.width > 250f, "the text has the row, not a few letters: ${line.width}")
        // S8: the verb is a left-aligned row's verb: on the text's own left edge, not at the right end of the row under it.
        assertEquals(line.left, remove.left, 1f, "Verwijder stands at the row's left edge: text $line button $remove")
    }
}
