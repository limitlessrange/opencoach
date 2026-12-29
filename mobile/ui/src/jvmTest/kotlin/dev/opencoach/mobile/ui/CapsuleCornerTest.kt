package dev.opencoach.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.ui.components.ActionKind
import dev.opencoach.mobile.ui.components.Chip
import dev.opencoach.mobile.ui.components.GcButton
import dev.opencoach.mobile.ui.components.GcFilterChips
import dev.opencoach.mobile.ui.screens.food.CommitCapsule
import dev.opencoach.mobile.ui.theme.Gc
import dev.opencoach.mobile.ui.theme.GcTheme
import dev.opencoach.mobile.ui.theme.PlatformA11y
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * R18 at the largest text: the corner of a filled capsule with three lines is not larger than of the same capsule with one line, so it does
 * not run over the letters.
 */
@OptIn(ExperimentalTestApi::class)
class CapsuleCornerTest {
    private val long = "Rechter bovenste trapeziusspier bij de nek"

    private val controls: Map<String, @Composable (String) -> Unit> = mapOf(
        "chip" to { label -> Chip(label, selected = true) {} },
        "filter chip" to { label -> GcFilterChips(listOf(label), setOf(0), {}, "keuze") },
        "primary button" to { label -> GcButton(label, {}, kind = ActionKind.Primary) },
        "full width button" to { label -> GcButton(label, {}, kind = ActionKind.Primary, fill = true) },
        "commit capsule" to { label -> CommitCapsule(label, busy = false, onClick = {}) },
    )

    private fun apart(a: Color, b: Color): Float = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    @Test
    fun `a capsule of three lines keeps the corner of a capsule of one line`() {
        for ((name, control) in controls) runDesktopComposeUiTest(393, 1600) {
            setContent {
                GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                    Column(Modifier.fillMaxSize().background(Gc.colors.bg)) {
                        Box(Modifier.padding(8.dp).width(300.dp).testTag("one")) { control("Ja") }
                        Box(Modifier.padding(8.dp).width(300.dp).testTag("three")) { control(long) }
                    }
                }
            }
            waitForIdle()
            /** The height of the node and, one pixel in from its left edge, the first row the fill reaches. */
            fun measure(tag: String): Pair<Int, Int> {
                val px = onNodeWithTag(tag).captureToImage().toPixelMap()
                val fill = px[1, px.height / 2]
                return px.height to (0 until px.height).first { apart(px[1, it], fill) < 0.1f }
            }
            val (oneHeight, oneCorner) = measure("one")
            val (threeHeight, threeCorner) = measure("three")
            assertTrue(threeHeight > oneHeight * 1.6, "$name wraps: $oneHeight, $threeHeight")
            assertTrue(threeCorner <= oneCorner + 1, "$name: corner $threeCorner with more lines, $oneCorner with one (heights $threeHeight, $oneHeight)")
        }
    }
}
