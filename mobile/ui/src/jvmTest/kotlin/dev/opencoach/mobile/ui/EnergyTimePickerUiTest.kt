package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyMoment
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.i18n.energy
import dev.opencoach.mobile.text.EnergyChart
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.screens.energy.DayTags
import dev.opencoach.mobile.ui.screens.energy.MOMENT_PICK_TAG
import dev.opencoach.mobile.ui.screens.energy.MomentSheet
import dev.opencoach.mobile.ui.screens.settings.LocalTimePicker
import dev.opencoach.mobile.ui.screens.settings.TimePicker
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** #242 (ADR 0034 section 18): the moment's time is the platform's picker; here a stand-in that shows what it was given. */
@OptIn(ExperimentalTestApi::class)
class EnergyTimePickerUiTest {
    private val picker: TimePicker = { value, _, label -> Box(Modifier.size(120.dp, 56.dp).testTag(PICKER)) { Text("$label=$value") } }
    private val words = Lang.NL.energy

    private fun androidx.compose.ui.test.ComposeUiTest.sheet(moment: EnergyMoment?, saved: MutableList<String>) {
        setContent {
            GcTheme(regular = false, darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.NL, LocalTimePicker provides picker) {
                    MomentSheet("Moment", moment, "2026-12-01", { at, _ -> saved += at }, null, {})
                }
            }
        }
        waitForIdle()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.count(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `a new moment of yesterday has no time until one is picked and saving before says why`() = runDesktopComposeUiTest(393, 1600) {
        val saved = mutableListOf<String>()
        sheet(null, saved)
        assertEquals(1, count(MOMENT_PICK_TAG))
        assertEquals(0, count(PICKER), "no time yet")
        onNodeWithTag(MOMENT_PICK_TAG).assertContentDescriptionEquals("${words["energy.moment.time"]} ${words["energy.moment.pickTime"]}")
        onNodeWithTag(DayTags.MOMENT_SAVE).performScrollTo().performClick()
        waitForIdle()
        onNodeWithText(words["energy.moment.error.time"]).assertExists()
        assertEquals(emptyList(), saved)
        onNodeWithTag(MOMENT_PICK_TAG).performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("${words["energy.moment.time"]}=12:00", useUnmergedTree = true).assertExists()
        assertEquals(0, count(MOMENT_PICK_TAG))
        onNodeWithText(words["energy.moment.error.time"]).assertDoesNotExist()
        onNode(androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasTestTag(PICKER)) and androidx.compose.ui.test.isFocused(), useUnmergedTree = true).assertExists("the picker has the focus")
        onNodeWithTag(DayTags.MOMENT_SAVE).performScrollTo().performClick()
        waitForIdle()
        assertEquals(listOf(EnergyChart.composeAt("2026-12-01", "12:00")), saved)
    }

    /** The compact picker grows with Dynamic Type, so its box does: "12:00" is whole at AX5, and it fits a 320 pt phone's sheet. */
    @Test
    fun `the picker's box follows the text size`() {
        fun width(a11y: dev.opencoach.mobile.ui.theme.PlatformA11y?): androidx.compose.ui.unit.Dp {
            var found = 0.dp
            runDesktopComposeUiTest(320, 600) {
                setContent { GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) { found = dev.opencoach.mobile.ui.screens.energy.momentPickerSize().width } }
                waitForIdle()
            }
            return found
        }
        assertEquals(120.dp, width(null))
        val ax5 = width(dev.opencoach.mobile.ui.theme.PlatformA11y.Ax5)
        kotlin.test.assertTrue(ax5 >= 200.dp && ax5 <= 288.dp, "$ax5")
    }

    @Test
    fun `an existing moment opens with its own time in the picker`() = runDesktopComposeUiTest(393, 1600) {
        val at = "2026-12-01T12:07:00Z"
        sheet(EnergyMoment("m1", category = EnergyCategory.REST, at = at, minutes = 30), mutableListOf())
        onNodeWithText("${words["energy.moment.time"]}=${EnergyChart.hhmm(at)}", useUnmergedTree = true).assertExists()
        assertEquals(0, count(MOMENT_PICK_TAG))
    }

    private companion object {
        const val PICKER = "test.timePicker"
    }
}
