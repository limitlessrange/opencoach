package dev.garmincoach.mobile.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.garmincoach.mobile.ui.screens.food.CountStepper
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** ADR 0030 PO2: the count stepper at AX5: 44 pt buttons that do not overlap the count, "100" whole, and one accessible control. */
@OptIn(ExperimentalTestApi::class)
class PortionStepperAx5Test {
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    @Test
    fun `at AX5 the stepper buttons keep 44 pt and the count 100 is shown whole without overlap`() = runDesktopComposeUiTest(393, 852) {
        val steps = mutableListOf<Int>()
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                CountStepper("plakjes kalkoenfilet", MutableStateFlow("100"), "plakjes", true, {}, { steps += it })
            }
        }
        waitForIdle()
        val less = onNodeWithContentDescription("plakjes kalkoenfilet verlagen", useUnmergedTree = true).bounds()
        val more = onNodeWithContentDescription("plakjes kalkoenfilet verhogen", useUnmergedTree = true).bounds()
        val count = onNodeWithText("100", useUnmergedTree = true).bounds()
        val pt = density.density
        assertTrue(less.width / pt >= 43.9f && less.height / pt >= 43.9f, "minus is ${less.width / pt} x ${less.height / pt} pt")
        assertTrue(more.width / pt >= 43.9f && more.height / pt >= 43.9f, "plus is ${more.width / pt} x ${more.height / pt} pt")
        assertTrue(!less.overlaps(count) && !more.overlaps(count) && !less.overlaps(more), "minus $less count $count plus $more overlap")
        assertTrue(count.width > 0f && count.left >= less.right && count.right <= more.left, "100 sits between the buttons: $count")
        // "100" is laid out in full: one line, no overflow of the field's width
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val node = onNodeWithText("100", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true)
        val layout = results.single()
        assertEquals("100", layout.layoutInput.text.text)
        assertEquals(1, layout.lineCount)
        assertTrue(!layout.didOverflowWidth, "100 overflows its field")
    }

    @Test
    fun `the stepper is one control with the count spoken and increase and decrease actions`() = runDesktopComposeUiTest(393, 852) {
        val steps = mutableListOf<Int>()
        setContent {
            GcTheme(darkOverride = false) { CountStepper("plakjes kalkoenfilet", MutableStateFlow("4"), "plakjes", true, {}, { steps += it }) }
        }
        waitForIdle()
        val node = onNodeWithContentDescription("plakjes kalkoenfilet").fetchSemanticsNode()
        assertEquals("4 plakjes", node.config.getOrNull(SemanticsProperties.StateDescription))
        val actions = node.config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("plakjes kalkoenfilet verlagen", "plakjes kalkoenfilet verhogen"), actions.map { it.label })
        actions[0].action()
        actions[1].action()
        assertEquals(listOf(-1, 1), steps)
    }
}
