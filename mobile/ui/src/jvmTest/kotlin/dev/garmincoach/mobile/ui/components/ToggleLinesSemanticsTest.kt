package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Retro 032 addendum (M3): the two lines of a two-state toggle are both laid out (the height is the longer one) but only the one for the
 * current state is in the semantics tree, so VoiceOver reads one line and the overlap check sees one.
 */
@OptIn(ExperimentalTestApi::class)
class ToggleLinesSemanticsTest {
    private val on = "Je ziet je energie per dag."
    private val off = "Je ziet geen energie en er wordt niets bewaard, ook niet als je later weer aanzet."

    private fun androidx.compose.ui.test.ComposeUiTest.present(text: String) = onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `only the line of the current state is in the semantics tree`() = runDesktopComposeUiTest(393, 852) {
        val checked = mutableStateOf(true)
        setContent {
            GcTheme(darkOverride = false) {
                Box(Modifier.width(361.dp).testTag("row")) { GcToggleRow("Energie", checked.value, { checked.value = it }, supporting = on, supportingOff = off) }
            }
        }
        waitForIdle()
        val height = onNodeWithTag("row").fetchSemanticsNode().boundsInRoot.height
        assertTrue(present(on) && !present(off), "on: only the on line is announced")
        checked.value = false
        waitForIdle()
        assertTrue(present(off) && !present(on), "off: only the off line is announced")
        assertEquals(height, onNodeWithTag("row").fetchSemanticsNode().boundsInRoot.height, "the row keeps the height of the longer line")
    }
}
