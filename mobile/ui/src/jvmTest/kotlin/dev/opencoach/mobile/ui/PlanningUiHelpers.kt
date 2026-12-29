package dev.opencoach.mobile.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import kotlin.math.abs

/**
 * Drags the page until the node lies completely inside the visible page, clear of the floating tab bar (its top at a fifth of the height, its foot
 * above 60 percent): the real position is read back after each drag, never assumed.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.bringCompletelyIn(tag: String) {
    val height = onRoot().fetchSemanticsNode().size.height.toFloat()
    val width = onRoot().fetchSemanticsNode().size.width.toFloat()
    repeat(8) {
        val b = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val delta = b.center.y - height * 0.4f
        if (b.top >= height * 0.2f && b.bottom <= height * 0.6f && abs(delta) < height * 0.2f) return
        val from = if (delta > 0) height * 0.7f else height * 0.3f
        onRoot().performTouchInput { swipe(Offset(width / 2, from), Offset(width / 2, from - delta.coerceIn(-height * 0.25f, height * 0.25f))) }
        waitForIdle()
    }
}

/** Drags the page until the node's own top (not clipped) lies at [targetY] within a few pixels; the position is read back after each drag. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.dragTopTo(tag: String, targetY: Float) {
    val width = onRoot().fetchSemanticsNode().size.width.toFloat()
    val height = onRoot().fetchSemanticsNode().size.height.toFloat()
    repeat(12) {
        val y = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        val delta = y - targetY
        if (abs(delta) <= 3f) return
        val d = delta.coerceIn(-height * 0.3f, height * 0.3f)
        val from = if (d > 0) height * 0.7f else height * 0.3f
        onRoot().performTouchInput { swipe(Offset(width / 2, from), Offset(width / 2, from - d)) }
        waitForIdle()
    }
}

/** The page scrolled by the mouse wheel: [clicks] > 0 moves the content up (reads on down), negative back to the top. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.wheel(clicks: Float) {
    onRoot().performMouseInput { scroll(clicks) }
    waitForIdle()
}
