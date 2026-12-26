package dev.opencoach.mobile.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp

/**
 * Where the share sheet points at on an iPad (a popover needs a source): the place of the button that asked, in points of the window, set by
 * [shareAnchor]. Null until it was laid out. On iPhone and off iOS it is unused.
 */
class ShareAnchor {
    internal var rect: DpRect? = null
}

/** Keeps the place of this button in [anchor]. No native view: one laid over the button was drawn as a white box over it (seen in the simulator). */
@Composable
internal fun Modifier.shareAnchor(anchor: ShareAnchor): Modifier {
    val density = LocalDensity.current.density
    return onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        anchor.rect = DpRect((b.left / density).dp, (b.top / density).dp, (b.right / density).dp, (b.bottom / density).dp)
    }
}

/**
 * The system share sheet for the finished file at [path] (ADR 0049 section 1.4: the top view controller, an iPad popover anchored to the
 * button). [onClosed] runs exactly once when the sheet is gone, or when it could not be shown at all (then with `completed` false); `completed` is
 * true when the system says the share went through. The caller deletes the file at once when it did not complete, and later when it did.
 */
internal expect fun shareFile(path: String, anchor: ShareAnchor, onClosed: (Boolean) -> Unit)

/** What the page calls to share; tests put a fake here. */
internal val LocalFileSharer = staticCompositionLocalOf<(String, ShareAnchor, (Boolean) -> Unit) -> Unit> { ::shareFile }
