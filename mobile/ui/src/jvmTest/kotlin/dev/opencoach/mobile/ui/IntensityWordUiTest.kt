package dev.opencoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import dev.opencoach.mobile.api.PlanIntensity
import dev.opencoach.mobile.api.PlannedWorkout
import dev.opencoach.mobile.i18n.Lang
import dev.opencoach.mobile.ui.components.LocalTextLayoutProbe
import dev.opencoach.mobile.ui.screens.plan.IntensityLine
import dev.opencoach.mobile.ui.theme.GcColors
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V5-3 §2.4: the plan intensity word ("Zwaar") is ink at weight 600; only the stair glyph carries the `load` hue, so a
 * lime data word never reads as a link beside accent-text links. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class IntensityWordUiTest {
    private fun wordColour(dark: Boolean): androidx.compose.ui.graphics.Color? {
        var colour: androidx.compose.ui.graphics.Color? = null
        runDesktopComposeUiTest(402, 200) {
        setContent {
            GcTheme(regular = false, darkOverride = dark) {
                CompositionLocalProvider(LocalLang provides Lang.NL) {
                    IntensityLine(PlannedWorkout(id = 1, intensity = PlanIntensity.HARD, start = "18:00", minutes = 90))
                }
            }
        }
        val text = onAllNodesWithText("Zwaar", substring = true).fetchSemanticsNodes().first().config.getOrNull(SemanticsProperties.Text)?.first()
        val span = text?.spanStyles?.first { text.text.substring(it.start, it.end).trim() == "Zwaar" }?.item
        colour = span?.color
        assertEquals(FontWeight(600), span?.fontWeight)
        }
        return colour
    }

    @Test
    fun `at every width of a narrow phone no line of the session starts with the dot`() {
        (180..340 step 4).forEach { width ->
            runDesktopComposeUiTest(width, 900) {
                setContent { Session(null) }
                val out = mutableListOf<TextLayoutResult>()
                onAllNodesWithText("Zwaar", substring = true).fetchSemanticsNodes().first().config[SemanticsActions.GetTextLayoutResult].action?.invoke(out)
                val l = out.single()
                val lines = (0 until l.lineCount).map { l.layoutInput.text.text.substring(l.getLineStart(it), l.getLineEnd(it)) }
                assertTrue(lines.none { it.trim().startsWith("·") }, "$width: $lines")
            }
        }
    }

    @Test
    fun `at an accessibility size the parts of the session stand under each other without dots and are spoken as one line`() {
        // 200 wide is about what a 320 pt phone leaves this line at AX5
        listOf(200, 260, 340).forEach { width ->
            val drawn = mutableMapOf<String, TextLayoutResult>()
            runDesktopComposeUiTest(width, 900) {
                setContent { CompositionLocalProvider(LocalTextLayoutProbe provides { name, layout -> drawn[name] = layout }) { Session(PlatformA11y.Ax5) } }
                waitForIdle()
                assertEquals(1, onAllNodesWithContentDescription("Zwaar · 90 min · vaste training").fetchSemanticsNodes().size)
            }
            assertEquals(listOf("Zwaar", "90 min", "vaste training"), (0..2).map { drawn.getValue("intensity:$it").layoutInput.text.text.replace(Char(0xA0), ' ') }, "$width")
            assertEquals(1, drawn.getValue("intensity:0").lineCount, "$width: the word stays whole")
        }
    }

    @androidx.compose.runtime.Composable
    private fun Session(a11y: PlatformA11y?) = GcTheme(regular = false, darkOverride = false, a11yOverride = a11y) {
        CompositionLocalProvider(LocalLang provides Lang.NL) {
            IntensityLine(PlannedWorkout(id = 1, intensity = PlanIntensity.HARD, start = "18:00", minutes = 90, fixed = true))
        }
    }

    @Test
    fun `the intensity word is ink in light and dark and not the load hue`() {
        assertEquals(GcColors.Light.ink, wordColour(dark = false))
        assertEquals(GcColors.Dark.ink, wordColour(dark = true))
    }
}
