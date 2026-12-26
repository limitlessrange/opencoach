package dev.opencoach.mobile.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.screens.food.CountStepper
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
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
    fun `a stepper that may not change is disabled and a swipe moves nothing`() = runDesktopComposeUiTest(393, 852) {
        val steps = mutableListOf<Int>()
        setContent {
            GcTheme(darkOverride = false) { CountStepper("plakjes kalkoenfilet", MutableStateFlow("4"), "plakjes", false, {}, { steps += it }) }
        }
        waitForIdle()
        val node = onNodeWithContentDescription("plakjes kalkoenfilet").fetchSemanticsNode()
        assertTrue(node.config.contains(SemanticsProperties.Disabled), "disabled() while a save runs")
        onNodeWithContentDescription("plakjes kalkoenfilet").performSemanticsAction(SemanticsActions.SetProgress) { it(9f) }
        assertEquals(emptyList(), steps)
    }

    @Test
    fun `the portions stepper is one stop with no node for minus plus or the field and a double tap focuses the field`() = runDesktopComposeUiTest(393, 852) {
        val steps = mutableListOf<Int>()
        setContent {
            GcTheme(darkOverride = false) { CountStepper("plakjes kalkoenfilet", MutableStateFlow("4"), "plakjes", true, {}, { steps += it }) }
        }
        waitForIdle()
        // The merged tree is what VoiceOver walks: one node, none of the three children.
        assertEquals(0, onAllNodesWithContentDescription("plakjes kalkoenfilet verlagen").fetchSemanticsNodes().size, "no minus node")
        assertEquals(0, onAllNodesWithContentDescription("plakjes kalkoenfilet verhogen").fetchSemanticsNodes().size, "no plus node")
        assertEquals(0, onAllNodes(androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().size, "no field node")
        val node = onNodeWithContentDescription("plakjes kalkoenfilet").fetchSemanticsNode()
        assertTrue(node.config.contains(SemanticsActions.OnClick), "the double tap has an action")
        assertEquals("Aantal typen", node.config[SemanticsActions.OnClick].label, "and VoiceOver says what it does")
        onNodeWithContentDescription("plakjes kalkoenfilet").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onAllNodes(androidx.compose.ui.test.hasSetTextAction(), useUnmergedTree = true).onFirst().assertIsFocused()
        // The finger still taps the buttons.
        onNodeWithContentDescription("plakjes kalkoenfilet verhogen", useUnmergedTree = true).performClick()
        onNodeWithContentDescription("plakjes kalkoenfilet verlagen", useUnmergedTree = true).performClick()
        assertEquals(listOf(1, -1), steps)
    }

    @Test
    fun `a typed count above the range is swiped against its clamped value`() = runDesktopComposeUiTest(393, 852) {
        val steps = mutableListOf<Int>()
        setContent {
            GcTheme(darkOverride = false) { CountStepper("plakjes kalkoenfilet", MutableStateFlow("150"), "plakjes", true, {}, { steps += it }) }
        }
        waitForIdle()
        onNodeWithContentDescription("plakjes kalkoenfilet").performSemanticsAction(SemanticsActions.SetProgress) { it(100.5f) }
        assertEquals(listOf(1), steps, "100.5 is above the clamped 100: up")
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
        // #89: adjustable too: the count in its range, and a swipe (SetProgress) moves one step in the direction of the target.
        val range = node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        assertEquals(4f, range?.current)
        assertEquals(0.5f..100f, range?.range)
        steps.clear()
        onNodeWithContentDescription("plakjes kalkoenfilet").performSemanticsAction(SemanticsActions.SetProgress) { it(4.0001f) }
        onNodeWithContentDescription("plakjes kalkoenfilet").performSemanticsAction(SemanticsActions.SetProgress) { it(-5f) }
        onNodeWithContentDescription("plakjes kalkoenfilet").performSemanticsAction(SemanticsActions.SetProgress) { it(4f) } // the same value: nothing
        assertEquals(listOf(1, -1), steps)
    }
}
