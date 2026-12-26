package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.screens.settings.DateBounds
import dev.opencoach.mobile.ui.screens.settings.StepperDate
import dev.opencoach.mobile.ui.screens.settings.TimeStepper
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import dev.opencoach.mobile.ui.screens.food.Stepper as ServingsStepper
import dev.opencoach.mobile.ui.screens.settings.Stepper as CoachStepper
import dev.opencoach.mobile.ui.screens.strength.Stepper as StrengthStepper

/**
 * #89 (p1-app-rulings): the other steppers are one adjustable control too: the Coach settings' time and number steppers, the recipe's servings, the
 * strength settings and the date stepper. A swipe (SetProgress) moves one step in the direction of the target, the value is spoken, the range is real
 * where the control has one, a limit is the end of the range and a swipe past it moves nothing. Synthetic values only.
 */
@OptIn(ExperimentalTestApi::class)
class AdjustableSteppersTest {
    private fun ComposeUiTest.show(a11y: dev.opencoach.mobile.ui.theme.PlatformA11y? = null, content: @androidx.compose.runtime.Composable () -> Unit) {
        setContent { GcTheme(darkOverride = false, a11yOverride = a11y) { CompositionLocalProvider(LocalLang provides Lang.NL) { content() } } }
        waitForIdle()
    }

    private fun ComposeUiTest.rectOf(description: String) =
        onNodeWithContentDescription(description, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    @Test
    fun `at an accessibility size the stepper label has the whole line and the controls stand under it`() = runDesktopComposeUiTest(320, 600) {
        show(dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5) { dev.opencoach.mobile.ui.components.GcStepper("Van", "10:00", {}, {}) }
        val label = onNodeWithText("Van", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val minus = rectOf("Van verlagen")
        assertTrue(label.bottom <= minus.top + 1f, "the label ${label.bottom} is above the controls ${minus.top}")
        assertTrue(label.width >= 100f, "the label has the line: ${label.width}")
    }

    @Test
    fun `at the default size the stepper label and its controls share one row`() = runDesktopComposeUiTest(393, 400) {
        show { dev.opencoach.mobile.ui.components.GcStepper("Van", "10:00", {}, {}) }
        val label = onNodeWithText("Van", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val minus = rectOf("Van verlagen")
        assertTrue(label.top < minus.bottom && minus.top < label.bottom, "one row: label $label controls $minus")
    }

    private fun SemanticsNodeInteraction.swipe(toward: Float) = performSemanticsAction(SemanticsActions.SetProgress) { it(toward) }
    private fun SemanticsNodeInteraction.state() = fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun SemanticsNodeInteraction.range() = fetchSemanticsNode().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun `the time stepper of the Coach settings is one control that moves a quarter hour`() = runDesktopComposeUiTest(393, 400) {
        val set = mutableListOf<String>()
        show { TimeStepper("Vroegste start", "19:30") { set += it } }
        val node = onNodeWithContentDescription("Vroegste start")
        assertEquals("19 uur 30", node.state(), "spoken with NotifyText.spokenTime, the drawn value stays 19:30")
        node.swipe(2f)
        node.swipe(0f)
        assertEquals(listOf("19:45", "19:15"), set)
    }

    @Test
    fun `the English time stepper speaks the time as it is drawn`() = runDesktopComposeUiTest(393, 400) {
        setContent { GcTheme(darkOverride = false) { CompositionLocalProvider(LocalLang provides Lang.EN) { TimeStepper("Earliest start", "19:30") {} } } }
        waitForIdle()
        assertEquals("19:30", onNodeWithContentDescription("Earliest start").state())
    }

    private fun ComposeUiTest.assertStacked(label: String, minus: String) {
        val l = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val m = rectOf(minus)
        assertTrue(l.bottom <= m.top + 1f, "the label ($label) ${l.bottom} is above the controls ${m.top}")
        assertTrue(l.width >= 150f, "the label has the line: ${l.width}")
    }

    @Test
    fun `at an accessibility size the Coach stepper label has the whole line and the controls stand under it`() = runDesktopComposeUiTest(375, 800) {
        show(dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5) { CoachStepper("Pauze", "15 min", {}, {}) }
        assertStacked("Pauze", "−")
    }

    @Test
    fun `at an accessibility size the Servings stepper label has the whole line and the controls stand under it`() = runDesktopComposeUiTest(375, 800) {
        show(dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5) { ServingsStepper("Porties", "4", true, {}, {}) }
        // The label's own node is cleared (the control speaks it), so the control's top against the buttons' top tells the label line is above them.
        val control = rectOf("Porties")
        val minus = rectOf("Porties −")
        assertTrue(minus.top - control.top >= 40f, "the buttons stand under a label line: control ${control.top} buttons ${minus.top}")
        assertTrue(minus.bottom <= control.bottom + 1f && control.height >= 90f, "two lines: $control")
    }

    @Test
    fun `at an accessibility size the Strength stepper label has the whole line and the controls stand under it`() = runDesktopComposeUiTest(375, 800) {
        show(dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5) { StrengthStepper("Reeksen", "3", true, true, {}, {}) }
        val l = onNodeWithText("Reeksen", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val value = onNodeWithText("3", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(l.bottom <= value.top + 1f, "the label ${l.bottom} is above the value ${value.top}")
        assertTrue(l.width >= 150f, "the label has the line: ${l.width}")
    }

    @Test
    fun `at the default size the Coach stepper label and controls share one row`() = runDesktopComposeUiTest(393, 400) {
        show { CoachStepper("Pauze", "15 min", {}, {}) }
        val l = onNodeWithText("Pauze", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val m = rectOf("−")
        assertTrue(l.top < m.bottom && m.top < l.bottom, "one row: $l $m")
    }

    @Test
    fun `the number stepper of the Coach settings steps with the swipe and its buttons stay out of the spoken tree`() = runDesktopComposeUiTest(393, 400) {
        val log = mutableListOf<String>()
        show { CoachStepper("Pauze", "15 min", { log += "min" }, { log += "plus" }) }
        val node = onNodeWithContentDescription("Pauze")
        assertEquals("15 min", node.state())
        node.swipe(2f)
        node.swipe(0f)
        assertEquals(listOf("plus", "min"), log)
        assertTrue(onAllNodesWithContentDescriptionCount("−") == 0, "the − button is not a node of its own on the merged tree")
    }

    private fun ComposeUiTest.onAllNodesWithContentDescriptionCount(d: String) =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(d)).fetchSemanticsNodes().size

    @Test
    fun `the servings stepper has the real range of 0 comma 5 to 20 and a swipe steps by half`() = runDesktopComposeUiTest(393, 400) {
        val log = mutableListOf<String>()
        show { ServingsStepper("Porties", "4", true, { log += "min" }, { log += "plus" }) }
        val node = onNodeWithContentDescription("Porties")
        val range = assertNotNull(node.range())
        assertEquals(0.5f..20f, range.range)
        assertEquals(4f, range.current)
        node.swipe(5f)
        node.swipe(1f)
        assertEquals(listOf("plus", "min"), log)
    }

    @Test
    fun `the servings stepper is disabled while a save runs and a swipe moves nothing`() = runDesktopComposeUiTest(393, 400) {
        val log = mutableListOf<String>()
        show { ServingsStepper("Porties", "4", false, { log += "min" }, { log += "plus" }) }
        val node = onNodeWithContentDescription("Porties")
        assertTrue(node.fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))
        node.swipe(9f)
        assertEquals(emptyList(), log)
    }

    @Test
    fun `the strength stepper at its lower limit moves only up and says it is at the start`() = runDesktopComposeUiTest(393, 400) {
        val log = mutableListOf<String>()
        show { StrengthStepper("Reeksen", "3", false, true, { log += "down" }, { log += "up" }) }
        val node = onNodeWithContentDescription("Reeksen")
        assertEquals(0f, node.range()?.current)
        node.swipe(0f)
        assertEquals(emptyList(), log, "a swipe down past the limit moves nothing")
        node.swipe(2f)
        assertEquals(listOf("up"), log)
    }

    @Test
    fun `the strength stepper at its upper limit moves only down`() = runDesktopComposeUiTest(393, 400) {
        val log = mutableListOf<String>()
        show { StrengthStepper("Reeksen", "6", true, false, { log += "down" }, { log += "up" }) }
        val node = onNodeWithContentDescription("Reeksen")
        assertEquals(2f, node.range()?.current)
        node.swipe(2f)
        assertEquals(emptyList(), log)
        node.swipe(0f)
        assertEquals(listOf("down"), log)
    }

    @Test
    fun `the date stepper is one control that steps a day and stops at its bounds`() = runDesktopComposeUiTest(393, 400) {
        val set = mutableListOf<String>()
        show { StepperDate("2026-12-01", { set += it }, "Datum", DateBounds("2026-12-01", "2026-12-31")) }
        val node = onNodeWithContentDescription("Datum")
        assertNotNull(node.state())
        assertEquals(0f, node.range()?.current, "at the first day allowed")
        node.swipe(0f)
        assertEquals(emptyList(), set, "a swipe back past the bound moves nothing")
        node.swipe(2f)
        assertEquals(listOf("2026-12-02"), set)
    }
}
