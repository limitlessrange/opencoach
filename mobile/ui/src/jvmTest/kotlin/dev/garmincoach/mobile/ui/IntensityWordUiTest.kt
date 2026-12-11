package dev.garmincoach.mobile.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import dev.garmincoach.mobile.api.PlanIntensity
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.ui.screens.plan.IntensityLine
import dev.garmincoach.mobile.ui.theme.GcColors
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals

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
    fun `the intensity word is ink in light and dark and not the load hue`() {
        assertEquals(GcColors.Light.ink, wordColour(dark = false))
        assertEquals(GcColors.Dark.ink, wordColour(dark = true))
    }
}
