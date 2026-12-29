package dev.opencoach.mobile.ui

import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.graphics.RectangleShape
import dev.opencoach.mobile.ui.components.ClickFocus
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcListItem
import dev.opencoach.mobile.ui.components.GcSegmented
import dev.opencoach.mobile.ui.components.clickFocus
import dev.opencoach.mobile.ui.theme.GcTheme
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The rule of #145: a `clickable` takes no focus while the last input was a touch, so the app asks a button or a row through
 * [ClickFocus], never through a bare [androidx.compose.ui.focus.FocusRequester].
 */
@OptIn(ExperimentalTestApi::class)
class FocusRuleTest {
    // ---- the source: every place that names a focus target has chosen ----

    /**
     * Every `requestFocus()` and `focusRequester(` in the app: the file, the name asked or attached, how often. Only a field, or a text or box
     * that carries its own `focusable()`, stands here (they take the focus after a touch too). A button, a row or a segment does NOT: give it a
     * [ClickFocus] (`Modifier.clickFocus`, `request()`).
     */
    private val asked = mapOf(
        "components/ClickFocus.kt" to mapOf("requester" to 1), // the helper itself
        "components/GcFields.kt" to mapOf("requester" to 3), // text fields
        "screens/energy/BatteryCard.kt" to mapOf("heading" to 1, "line" to 1, "progress" to 1), // the heading and the flow's progress line, both focusable(), and the small block's line (after an answer); when the small block goes focus goes to "Wat is dit?" (a ClickFocus)
        "screens/energy/EnergyDayScreen.kt" to mapOf("listFocus" to 4), // the list's heading, focusable(): asked in four places (a check's result, a question's answer, the question's sheet closing: the fallback of an opener or row that is gone, and a focused row that a read takes away)
        "screens/energy/EnergyWeekScreen.kt" to mapOf("period" to 1, "target" to 1), // the period's heading, focusable(): a step whose button is gone (period), and a read that takes the focused button away or "Wat is dit?" (target, the page stays where it was)
        "screens/energy/EnergySheets.kt" to mapOf("heading" to 1, "focus" to 1), // the sheet's title and the time picker's box, focusable()
        "screens/food/EntryEditor.kt" to mapOf("errorFocus" to 1), // the macros' problem line, focusable()
        "screens/food/FoodAdd.kt" to mapOf("resultFocus" to 1, "titleFocus" to 1, "requesters" to 1), // two focusable() texts, the macro fields
        "screens/food/FoodDay.kt" to mapOf("headFocus" to 1), // a slot's heading, focusable() while asked
        "screens/food/FoodSame.kt" to mapOf("focus" to 1), // focusable() stands before the click
        "screens/food/PortionParts.kt" to mapOf("field" to 2), // the amount field
        "screens/food/SavedMealsAdd.kt" to mapOf("focus" to 2, "changedFocus" to 1, "titleFocus" to 1), // focusable() texts and headings
        "screens/food/SavedMealsChange.kt" to mapOf("focus" to 1, "headingFocus" to 1, "itemsFocus" to 1), // a line and two headings, focusable()
        "screens/food/SavedMealsSave.kt" to mapOf("focus" to 2), // two focusable() lines
        "screens/plan/CoachChatScreen.kt" to mapOf("focus" to 1), // the chat's text field
        "screens/settings/EnergyPages.kt" to mapOf("requester" to 1), // a heading, focusable()
        "screens/settings/FeedbackPages.kt" to mapOf("focus" to 1), // a heading, focusable()
        "screens/settings/FixedMealPages.kt" to mapOf("estimatedFocus" to 1, "problemFocus" to 1), // two focusable() lines
        "screens/settings/NotificationPages.kt" to mapOf("focus" to 1), // a sentence, focusable()
        "screens/settings/RetentionPage.kt" to mapOf("focus" to 2), // two focusable() cards
        "screens/settings/SavedFocus.kt" to mapOf("requester" to 1), // `own = true`: a heading or a fact, focusable() while asked
        "screens/today/BurnedEaten.kt" to mapOf("headingFocus" to 3), // the section's heading, focusable()
        "screens/today/PlanningCard.kt" to mapOf("lineFocus" to 1), // the result line that replaces the question, focusable()
        "screens/today/WeekMessageCard.kt" to mapOf("lineFocus" to 1), // the result line that replaces the proposal, focusable()
    )

    /** The names attached with `focusRequester(`, by the same rule. */
    private val attached = mapOf(
        "components/ClickFocus.kt" to mapOf("requester" to 1),
        "components/GcFields.kt" to mapOf("requester" to 2),
        "screens/energy/BatteryCard.kt" to mapOf("heading" to 1, "progress" to 1),
        "screens/energy/BatterySmallBlock.kt" to mapOf("focus" to 1), // the line of "Niet nu" or "Nooit meer tonen", focusable(): focus goes to it after the answer
        "screens/energy/EnergyDayScreen.kt" to mapOf("listFocus" to 1),
        "screens/energy/EnergyWeekScreen.kt" to mapOf("period" to 1), // the period's heading, focusable()
        "screens/energy/EnergySheets.kt" to mapOf("heading" to 2, "focus" to 1),
        "screens/food/EntryEditor.kt" to mapOf("errorFocus" to 1),
        "screens/food/FoodAdd.kt" to mapOf("resultFocus" to 1, "titleFocus" to 1, "requesters" to 1),
        "screens/food/FoodDay.kt" to mapOf("headFocus" to 1),
        "screens/food/FoodSame.kt" to mapOf("focus" to 1),
        "screens/food/FoodTarget.kt" to mapOf("headingFocus" to 1), // a heading, focusable()
        "screens/food/PortionParts.kt" to mapOf("field" to 1),
        "screens/food/SavedMealsAdd.kt" to mapOf("focus" to 2, "changedFocus" to 1, "titleFocus" to 1),
        "screens/food/SavedMealsChange.kt" to mapOf("focus" to 1, "headingFocus" to 1, "itemsFocus" to 1),
        "screens/food/SavedMealsSave.kt" to mapOf("focus" to 2),
        "screens/plan/CoachChatScreen.kt" to mapOf("focus" to 1),
        "screens/settings/EnergyPages.kt" to mapOf("requester" to 1),
        "screens/settings/FeedbackPages.kt" to mapOf("focus" to 1),
        "screens/settings/FixedMealPages.kt" to mapOf("estimatedFocus" to 1, "problemFocus" to 1),
        "screens/settings/NotificationPages.kt" to mapOf("focus" to 1),
        "screens/settings/RetentionPage.kt" to mapOf("focus" to 2),
        "screens/settings/SavedFocus.kt" to mapOf("requester" to 1),
        "screens/today/BurnedEaten.kt" to mapOf("focus" to 1),
        "screens/today/PlanningCard.kt" to mapOf("lineFocus" to 1),
        "screens/today/WeekMessageCard.kt" to mapOf("focus" to 1), // MessageResultLine's text, focusable()
    )

    private fun found(call: Regex): Map<String, Map<String, Int>> {
        val root = listOf(File("src/commonMain/kotlin"), File("ui/src/commonMain/kotlin")).firstOrNull { it.isDirectory } ?: fail("ui sources not found from ${File(".").absolutePath}")
        val base = File(root, "dev/opencoach/mobile/ui")
        return base.walkTopDown().filter { it.extension == "kt" }.mapNotNull { f ->
            val names = f.readLines().filterNot { val t = it.trimStart(); t.startsWith("*") || t.startsWith("/") || t.startsWith("import ") }
                .flatMap { line -> call.findAll(line).map { it.groupValues[1] } }
            if (names.isEmpty()) null else f.relativeTo(base).invariantSeparatorsPath to names.groupingBy { it }.eachCount()
        }.toMap()
    }

    private fun check(expected: Map<String, Map<String, Int>>, actual: Map<String, Map<String, Int>>, what: String) {
        val wrong = (expected.keys + actual.keys).sorted().filter { expected[it] != actual[it] }
        assertTrue(
            wrong.isEmpty(),
            "$what changed. A button, row or segment takes a ClickFocus (`Modifier.clickFocus`, `request()`); a field or a focusable() " +
                "heading goes in the list with its reason:\n" + wrong.joinToString("\n") { "$it: listed ${expected[it]}, found ${actual[it]}" },
        )
    }

    @Test
    fun `no requestFocus on a clickable without the helper`() =
        check(asked, found(Regex("""([A-Za-z_]\w*)(?:\[[^\]]*])?\??\.requestFocus\(\)""")), "requestFocus()")

    @Test
    fun `no focus requester on a clickable without the helper`() =
        check(attached, found(Regex("""\bfocusRequester\(\s*([A-Za-z_]\w*)""")), "focusRequester(")

    // ---- behaviour, with the phone's rule on the part ----

    /**
     * The desktop lets a `clickable` take the focus in every input mode, so the phone's rule (none after a touch) is laid on the part
     * here, nearer to the click than the helper, where the platform's default stands.
     */
    private fun phone(focus: ClickFocus): Modifier = Modifier.clickFocus(focus).focusProperties { canFocus = false }.testTag("part")

    private fun landsOnlyWhenAsked(part: @Composable (ClickFocus) -> Unit) = runDesktopComposeUiTest {
        val click = ClickFocus()
        var focus: FocusManager? = null
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalFocusManager provides LocalFocusManager.current) {
                    focus = LocalFocusManager.current
                    part(click)
                }
            }
        }
        waitForIdle()
        // The rule stands: the bare requester is refused.
        runOnIdle { assertEquals(false, click.requester.requestFocus()) }
        runOnIdle { assertTrue(click.request(), "the helper's request lands") }
        onNodeWithTag("part").assertIsFocused()
        runOnIdle { requireNotNull(focus).clearFocus(force = true) }
        onNodeWithTag("part").assertIsNotFocused()
        // Closed again: no extra Tab stop stays.
        runOnIdle { assertEquals(false, click.requester.requestFocus()) }
    }

    @Test
    fun `a button takes the asked focus`() = landsOnlyWhenAsked { GcButton("Opslaan", {}, phone(it)) }

    @Test
    fun `a list row takes the asked focus`() = landsOnlyWhenAsked { GcListItem("Wachtwoord", phone(it), onClick = {}) }

    /** The segment's node: a Material segmented button, as [GcSegmented] draws it (the rule cannot be laid inside that control). */
    @Test
    fun `a segment takes the asked focus`() = landsOnlyWhenAsked {
        SingleChoiceSegmentedButtonRow {
            SegmentedButton(selected = true, onClick = {}, shape = RectangleShape, modifier = phone(it)) { Text("Goed") }
        }
    }

    @Test
    fun `the chosen segment and the first one of GcSegmented are what is asked`() = runDesktopComposeUiTest {
        val chosen = ClickFocus()
        val first = ClickFocus()
        setContent {
            GcTheme(regular = false, darkOverride = false) { GcSegmented(listOf("Slecht", "Gewoon", "Goed"), 2, {}, selectedFocus = chosen, firstFocus = first) }
        }
        waitForIdle()
        runOnIdle { assertTrue(chosen.request()) }
        onNodeWithText("Goed").assertIsFocused()
        runOnIdle { assertTrue(first.request()) }
        onNodeWithText("Slecht").assertIsFocused()
    }
}
