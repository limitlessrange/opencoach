package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.DomainBand
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcStepper
import dev.opencoach.mobile.ui.components.GcToggleRow
import dev.opencoach.mobile.ui.components.Numeral
import dev.opencoach.mobile.ui.components.PeriodAndKey
import dev.opencoach.mobile.ui.screens.workouts.SPORT_BAR_TAG
import dev.opencoach.mobile.ui.components.Segmented
import dev.opencoach.mobile.ui.components.Text
import dev.opencoach.mobile.ui.components.TileDomain
import dev.opencoach.mobile.ui.components.UPDATED_SIGN_TAG
import dev.opencoach.mobile.ui.components.UpdatedButton
import dev.opencoach.mobile.ui.screens.workouts.SportBar
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcColors
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The small visible points of rulings 2026-12-25 that a single component shows. */
@OptIn(ExperimentalTestApi::class)
class SmallPointsUiTest {
    private var colors: GcColors? = null
    private var body: TextStyle? = null
    private var chartKey: TextStyle? = null

    private fun ComposeUiTest.host(a11y: PlatformA11y? = null, content: @Composable () -> Unit) {
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
                colors = Gc.colors
                body = Gc.type.body
                chartKey = Gc.type.chartKey
                CompositionLocalProvider(LocalLang provides Lang.NL) { content() }
            }
        }
        waitForIdle()
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
        return out.first()
    }

    private fun ComposeUiTest.styleOf(text: String) = onNodeWithText(text, substring = true, useUnmergedTree = true).layout().layoutInput.style

    private fun ComposeUiTest.sizeOf(text: String): TextUnit = styleOf(text).fontSize

    /** #220: a text verb is `accent-text`, a destructive one `ink`, one on a domain's tint `ink`. */
    @Test
    fun `text verbs are accent text and destructive ones and those on a tint are ink`() = runDesktopComposeUiTest(393, 600) {
        host {
            Column {
                GcButton("Opnieuw", {})
                GcButton("Verwijderen", {}, destructive = true)
                DomainBand(TileDomain.FOOD, null, "Lede") { GcButton("Bekijk", {}) }
            }
        }
        assertEquals(colors?.accentText, styleOf("Opnieuw").color)
        assertEquals(colors?.ink, styleOf("Verwijderen").color)
        assertEquals(colors?.ink, styleOf("Bekijk").color)
    }

    /** #330 14c. */
    @Test
    fun `at AX5 a plain verb is as large as body and an outlined one stays at its cap`() = runDesktopComposeUiTest(393, 900) {
        host(PlatformA11y.Ax5) { Column { GcButton("Opnieuw", {}); GcButton("Instellen", {}, kind = ActionKind.Secondary) } }
        assertEquals(body?.fontSize, sizeOf("Opnieuw"))
        assertTrue(sizeOf("Instellen").value < sizeOf("Opnieuw").value, "the shaped button keeps its cap")
    }

    /** #330 14a. */
    @Test
    fun `at AX5 the period under a chart is as large as its key`() = runDesktopComposeUiTest(393, 600) {
        host(PlatformA11y.Ax5) { PeriodAndKey("14 nov – 20 nov") { Text("Sleutel", style = Gc.type.chartKey) } }
        assertEquals(chartKey?.fontSize, sizeOf("14 nov"))
    }

    /** #330 14b. */
    @Test
    fun `stacked choices stand one a row on the leading edge`() = runDesktopComposeUiTest(393, 900) {
        host(PlatformA11y.Ax5) { Box(Modifier.width(320.dp)) { Segmented(listOf("Presteren", "Eten", "Gewicht"), 0, {}, startWhenStacked = true) } }
        val bounds = listOf("Presteren", "Eten", "Gewicht").map { onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        assertEquals(1, bounds.map { it.left }.distinct().size, "one leading edge: $bounds")
        bounds.zipWithNext().forEach { (a, b) -> assertTrue(b.top >= a.bottom, "one a row: $bounds") }
    }

    /** #330 14d. */
    @Test
    fun `at an accessibility size a stepper's controls stand on the leading edge`() = runDesktopComposeUiTest(393, 900) {
        host(PlatformA11y.Ax3) { GcStepper("Porties", "2", {}, {}, Modifier.testTag("stepper")) }
        val box = onNodeWithTag("stepper", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val buttons = onAllNodes(androidx.compose.ui.test.hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(buttons.isNotEmpty(), "the buttons are there")
        assertEquals(box.left, buttons.minOf { it.boundsInRoot.left }, "the minus starts where the label does")
    }

    /** #330 14f: "27 laag". */
    @Test
    fun `at an accessibility size a unit that is a word takes the number's size`() = runDesktopComposeUiTest(393, 600) {
        host(PlatformA11y.Ax3) { Column { Numeral("27", "laag", Gc.type.bodyStrong, unitIsWord = true); Numeral("52", "ms", Gc.type.bodyStrong) } }
        fun unitSize(text: String) = onNodeWithText(text, substring = true, useUnmergedTree = true).layout().layoutInput.text.spanStyles.single().item.fontSize
        assertEquals(sizeOf("27"), unitSize("laag"))
        assertTrue(unitSize("ms").value < sizeOf("52").value, "a measure stays small")
    }

    /** #330 14f. */
    @Test
    fun `at an accessibility size the update sign stands at the first line`() = runDesktopComposeUiTest(393, 900) {
        host(PlatformA11y.Ax5) { Box(Modifier.width(320.dp)) { UpdatedButton("Bijgewerkt 21:38 voor de hele week", false, {}) } }
        val text = onNodeWithText("Bijgewerkt", substring = true, useUnmergedTree = true)
        val layout = text.layout()
        assertTrue(layout.lineCount > 1, "the readout wraps")
        val sign = onNodeWithTag(UPDATED_SIGN_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val top = text.fetchSemanticsNode().boundsInRoot.top
        assertTrue(sign.center.y < top + layout.getLineBottom(0), "the sign is in the first line: $sign, line ends at ${top + layout.getLineBottom(0)}")
    }

    /** #330 14f: no empty line above a switch that stands under its lines. */
    @Test
    fun `at an accessibility size only the line that holds is laid out`() = runDesktopComposeUiTest(393, 900) {
        host(PlatformA11y.Ax3) {
            androidx.compose.foundation.layout.Column {
                // The same switch twice, the second with a short line for "off": no room is kept for the longer one, so both are as high.
                Box(Modifier.testTag("long")) { GcToggleRow("Eten", true, {}, supporting = "Aan", supportingOff = "Uit, en dat is een veel langere regel dan de andere") }
                Box(Modifier.testTag("short")) { GcToggleRow("Eten", true, {}, supporting = "Aan", supportingOff = "Uit") }
            }
        }
        val long = onNodeWithTag("long").fetchSemanticsNode().boundsInRoot.height
        assertEquals(onNodeWithTag("short").fetchSemanticsNode().boundsInRoot.height, long, 1f)
    }

    /** #330 14e: the sport bar is as high as the name's line, and grows with it. */
    @Test
    fun `the sport bar is one line of the name high`() = runDesktopComposeUiTest(393, 600) {
        var line = 0f
        setContent {
            GcTheme(regular = false, darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                val drawn = androidx.compose.ui.text.rememberTextMeasurer().measure("0\n0", Gc.type.body)
                line = drawn.getLineBottom(0) - drawn.getLineTop(0)
                SportBar(Gc.type.body)
            }
        }
        waitForIdle()
        val bar = onNodeWithTag(SPORT_BAR_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(line, bar.height, 1f)
        assertTrue(bar.width > 4f, "4 wide at the usual size, wider at AX5: ${bar.width}")
    }
}
