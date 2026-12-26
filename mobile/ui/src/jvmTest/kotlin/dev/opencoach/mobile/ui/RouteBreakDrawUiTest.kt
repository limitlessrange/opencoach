package dev.opencoach.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.Route
import dev.opencoach.mobile.api.RoutePoint
import dev.opencoach.mobile.ui.screens.workouts.RouteLine
import dev.opencoach.mobile.ui.theme.GcTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * ADR 0046 section 2.4: the line of a drawn route is broken where the server cut it (a gap in `t`); the pixels in the gap are the background, the
 * pixels of the stretches on both sides are line. Part of `jvmTest`.
 */
@OptIn(ExperimentalTestApi::class)
class RouteBreakDrawUiTest {
    private fun point(x: Double, t: Double) = RoutePoint(x = x, y = 50.0, t = t)

    private class Shot(val map: PixelMap) {
        val midY = map.height / 2
        val background: Color = map[map.width / 2, 8] // not the corner: its rounding is see-through
        private val scale = minOf((map.width - 24f) / 100f, (map.height - 24f) / 100f)
        private val ox = (map.width - 100f * scale) / 2

        /** The pixel on the line's height at `x` metres. */
        fun at(metres: Double): Color = map[(ox + metres.toFloat() * scale).toInt(), midY]
    }

    private fun draw(points: List<RoutePoint>, check: (Shot) -> Unit) = runDesktopComposeUiTest(393, 400) {
        setContent {
            GcTheme(darkOverride = false) {
                Box(Modifier.testTag("route-box")) { RouteLine(Route(points.size, 100.0, 100.0, points), "route", 200.dp) }
            }
        }
        waitForIdle()
        check(Shot(onNodeWithTag("route-box").captureToImage().toPixelMap()))
    }

    @Test
    fun `a gap in t leaves the middle of the route undrawn and both sides drawn`() =
        draw(listOf(point(0.0, 0.0), point(10.0, 5.0), point(90.0, 150.0), point(100.0, 155.0))) { s ->
            assertEquals(s.background, s.at(50.0), "no line across the gap")
            assertNotEquals(s.background, s.at(5.0), "the first stretch is drawn")
            assertNotEquals(s.background, s.at(95.0), "the last stretch is drawn")
        }

    @Test
    fun `without a gap the same points are one line through the middle`() =
        draw(listOf(point(0.0, 0.0), point(10.0, 5.0), point(90.0, 10.0), point(100.0, 15.0))) { s ->
            assertNotEquals(s.background, s.at(50.0), "the line runs through the middle")
        }
}
