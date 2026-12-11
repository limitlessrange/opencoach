package dev.garmincoach.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.garmincoach.mobile.ui.theme.Gc
import dev.garmincoach.mobile.ui.theme.GcTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A focused field draws a heavier border (1.5 pt against 1 pt: WCAG 2.4.7, visible without colour for a hardware keyboard). Measured on
 * the field's own pixels at 2x: down the field's middle column, the rows from the top edge that differ clearly from the field's fill are
 * the border; there are more of them once the field has focus. No sleeps (the test clock settles focus) and no fixed x column or grey
 * level: the column is the field's centre and the reference is the fill sampled in the same picture.
 */
@OptIn(ExperimentalTestApi::class)
class FieldFocusTest {
    private fun topBorderPx(focusOnStart: Boolean): Int {
        var rows = 0
        runDesktopComposeUiTest(400, 300) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) {
                    GcTheme(darkOverride = false) {
                        Box(Modifier.fillMaxSize().background(Gc.colors.surface).padding(20.dp)) {
                            GcTextField("Naam", MutableStateFlow(""), {}, focusOnStart = focusOnStart)
                        }
                    }
                }
            }
            waitForIdle()
            val pixels = onNodeWithContentDescription("Naam").captureToImage().toPixelMap()
            val x = pixels.width / 2
            val fill = pixels[x, pixels.height / 2]
            fun differs(y: Int): Boolean {
                val p = pixels[x, y]
                return abs(p.red - fill.red) + abs(p.green - fill.green) + abs(p.blue - fill.blue) > 0.25f
            }
            var y = 0
            while (y < pixels.height && !differs(y)) y++
            while (y + rows < pixels.height && differs(y + rows)) rows++
        }
        return rows
    }

    @Test
    fun `a focused field draws a heavier border than an idle one`() {
        val idle = topBorderPx(focusOnStart = false)
        val focused = topBorderPx(focusOnStart = true)
        assertTrue(idle in 1..3, "the idle border is about 1 pt (2 px) thick, was $idle px")
        assertTrue(focused > idle, "focus thickens the border: idle $idle px, focused $focused px")
    }
}
