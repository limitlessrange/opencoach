package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.screens.gallery.ComponentGallery
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Roles, states and labels of the shared components (R19), and the 44 pt target of every control of the gallery at the default size and AX5. */
@OptIn(ExperimentalTestApi::class)
class ComponentSemanticsTest {
    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)

    @Test
    fun `a segmented control is one radio group where only a new choice selects`() = runDesktopComposeUiTest(393, 852) {
        val chosen = mutableListOf<Int>()
        setContent { GcTheme(darkOverride = false) { GcSegmented(listOf("Leeg", "Moe", "Oké"), 1, { chosen += it }, question = "Hoe voel je je?", style = SegmentStyle.Answer) } }
        waitForIdle()
        assertEquals(3, onAllNodes(radio).fetchSemanticsNodes().size)
        assertEquals(1, onAllNodes(radio and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).fetchSemanticsNodes().size)
        onNodeWithText("Hoe voel je je?").assertExists()
        // Re-tapping the chosen segment does nothing (D3); another segment selects once.
        onAllNodes(radio and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))[0].performClick()
        assertEquals(emptyList(), chosen)
        onAllNodes(radio and SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))[0].performClick()
        assertEquals(listOf(0), chosen)
    }

    /**
     * Design pass S6: a Plain button in a column of text starts its label at the column's edge, like the text above it (M3 TextButton's
     * 10 pt padding left it inset); its press shape reaches into the gutter instead. At a row's end (a header's aside) it keeps its
     * padding.
     */
    @Test
    fun `a Plain button in a text column lines its label up with the text`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false) {
                Column(Modifier.padding(start = 20.dp)) {
                    Text("Je gewicht daalt.", modifier = Modifier.testTag("text"))
                    GcButton("Tempo aanpassen", {})
                    GcButton("Primair", {}, kind = ActionKind.Primary)
                }
            }
        }
        waitForIdle()
        val text = onNodeWithTag("text").fetchSemanticsNode().positionInRoot.x / density.density
        val label = onAllNodes(hasText("Tempo aanpassen"), useUnmergedTree = true).fetchSemanticsNodes().last().positionInRoot.x / density.density
        assertEquals(text, label, 0.5f, "the Plain label starts where the text does")
        val primary = onAllNodes(hasText("Primair"), useUnmergedTree = true).fetchSemanticsNodes().last().positionInRoot.x / density.density
        assertTrue(primary > text + 10f, "a Primary capsule keeps its inner padding ($primary vs $text)")
    }

    @Test
    fun `a toggle row is one switch node with an on off state and toggles on a tap of the row`() = runDesktopComposeUiTest(393, 852) {
        var on by mutableStateOf(false)
        setContent { GcTheme(darkOverride = false) { GcToggleRow("Coach", on, { on = it }, supporting = "De coach denkt mee.") } }
        waitForIdle()
        val node = onNodeWithContentDescription("Coach. De coach denkt mee.")
        assertEquals(ToggleableState.Off, node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState))
        assertEquals(Role.Switch, node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        node.performClick()
        waitForIdle()
        assertTrue(on)
        assertEquals(ToggleableState.On, onNodeWithContentDescription("Coach. De coach denkt mee.").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ToggleableState))
    }

    // #89: a stepper is ONE adjustable node (name, value, range, setProgress, the two actions); the buttons and the drawn value leave the tree.
    private fun androidx.compose.ui.test.ComposeUiTest.stepperNode() = onNodeWithContentDescription("Minuten").fetchSemanticsNode()

    @Test
    fun `a stepper is one adjustable node with name value range and set progress and no node of its buttons`() = runDesktopComposeUiTest(393, 852) {
        setContent { GcTheme(darkOverride = false) { GcStepper("Minuten", "120", {}, {}) } }
        waitForIdle()
        val cfg = stepperNode().config
        assertEquals("120", cfg.getOrNull(SemanticsProperties.StateDescription))
        val range = cfg.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        assertEquals(0f..2f, range?.range)
        assertEquals(2, range?.steps)
        assertTrue(cfg.getOrNull(androidx.compose.ui.semantics.SemanticsActions.SetProgress) != null, "an adjustable control has SetProgress")
        // The default (merged) tree is the spoken one: clearAndSetSemantics leaves the children out of it (they stay in the unmerged tree).
        onNodeWithContentDescription("Minuten verhogen").assertDoesNotExist()
        onNodeWithContentDescription("Minuten verlagen").assertDoesNotExist()
        assertEquals(1, onAllNodes(hasContentDescription("Minuten") or SemanticsMatcher("speaks 120") { n -> n.config.getOrNull(SemanticsProperties.StateDescription) == "120" }).fetchSemanticsNodes().size, "one stop")
        assertEquals(null, cfg.getOrNull(SemanticsProperties.LiveRegion), "no live region: iOS says the new value itself")
    }

    @Test
    fun `a swipe moves one step in the direction of the target and at a limit nothing moves`() = runDesktopComposeUiTest(393, 852) {
        var downs = 0
        var ups = 0
        setContent { GcTheme(darkOverride = false) { GcStepper("Minuten", "120", { downs++ }, null) } } // the upper end: no increment
        waitForIdle()
        val set = androidx.compose.ui.semantics.SemanticsActions.SetProgress
        onNodeWithContentDescription("Minuten").performSemanticsAction(set) { it(2f) } // up at the upper end
        onNodeWithContentDescription("Minuten").performSemanticsAction(set) { it(0f) } // down
        onNodeWithContentDescription("Minuten").performSemanticsAction(set) { it(-37.5f) } // any target below is one step
        assertEquals(0, ups)
        assertEquals(2, downs, "down twice moved twice, up at the end moved nothing")
        assertEquals(2f, stepperNode().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current)
    }

    @Test
    fun `a stepper keeps its two custom actions named with the ADR 0024 words in English too`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false) {
                CompositionLocalProvider(LocalLang provides Lang.EN) { GcStepper("Minutes", "60", {}, {}) }
            }
        }
        waitForIdle()
        val actions = onNodeWithContentDescription("Minutes").fetchSemanticsNode().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Minutes, decrease", "Minutes, increase"), actions.map { it.label })
    }

    @Test
    fun `a list row with a trailing control keeps its headline readable at AX5`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                Column {
                    GcListSection {
                        GcListItem("Gepland: Linzensoep", supporting = "1 portie, 420 kcal", trailing = { GcButton("Gegeten", {}, kind = ActionKind.Secondary) })
                    }
                    // The longest word of the headline on its own, in the headline's style: the yardstick.
                    Text("Linzensoep", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("word"))
                }
            }
        }
        waitForIdle()
        val headline = onNodeWithText("Gepland: Linzensoep", useUnmergedTree = true).fetchSemanticsNode().size.width
        val word = onNodeWithTag("word").fetchSemanticsNode().size.width
        assertTrue(headline >= word, "the headline column ($headline px) is narrower than its longest word ($word px): the word breaks")
    }

    @Test
    fun `at AX5 a button's inline chevron is not spoken`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) { GcButton("Alle cijfers", {}, chevron = true) }
        }
        waitForIdle()
        val spoken = onNodeWithText("Alle cijfers", useUnmergedTree = true).fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
        assertEquals("Alle cijfers", spoken, "the › is decoration (C3 review), so the spoken text is the label alone")
    }

    @Test
    fun `a busy button ignores taps and a ready one fires once`() = runDesktopComposeUiTest(393, 852) {
        var taps = 0
        var busy by mutableStateOf(true)
        setContent { GcTheme(darkOverride = false) { GcButton("Opslaan", { taps++ }, kind = ActionKind.Primary, busy = busy) } }
        waitForIdle()
        onNodeWithText("Opslaan").performClick()
        assertEquals(0, taps)
        busy = false
        waitForIdle()
        onNodeWithText("Opslaan").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun `a tappable list row is one button spoken as its parts and a plain row is merged`() = runDesktopComposeUiTest(393, 852) {
        var opened = 0
        setContent {
            GcTheme(darkOverride = false) {
                GcListSection {
                    GcListItem("Garmin-sleutel", value = "ingesteld", onClick = { opened++ })
                    GcListItem("Laatst opgehaald", value = "22 nov")
                }
            }
        }
        waitForIdle()
        val row = onNodeWithContentDescription("Garmin-sleutel, ingesteld")
        assertEquals(Role.Button, row.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        row.performClick()
        assertEquals(1, opened)
        assertEquals(1, onAllNodesWithContentDescription("Garmin-sleutel, ingesteld").fetchSemanticsNodes().size)
    }

    private fun everyControlIs44(a11y: PlatformA11y?) = runDesktopComposeUiTest(393, 852) {
        setContent { GcTheme(darkOverride = false, a11yOverride = a11y) { ComponentGallery() } }
        // No sleeping: wait until the gallery is composed with its controls, then until it is idle.
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasClickAction()).fetchSemanticsNodes().size > 20 }
        waitForIdle()
        val small = onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { n ->
            n.size.width / density.density < 43.9f || n.size.height / density.density < 43.9f
        }.map { n -> "${n.config.getOrNull(SemanticsProperties.ContentDescription) ?: n.config.getOrNull(SemanticsProperties.Text)}: ${n.size.width / density.density} x ${n.size.height / density.density}" }
        assertEquals(emptyList(), small, "controls under 44 x 44 pt")
        assertTrue(onAllNodes(hasClickAction()).fetchSemanticsNodes().size > 20, "the gallery has its controls")
    }

    @Test
    fun `every control of the gallery is at least 44 pt at the default text size`() = everyControlIs44(null)

    @Test
    fun `every control of the gallery is at least 44 pt at AX5`() = everyControlIs44(PlatformA11y.Ax5)
}
