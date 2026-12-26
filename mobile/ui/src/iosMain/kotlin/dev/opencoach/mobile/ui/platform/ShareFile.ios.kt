package dev.opencoach.mobile.ui.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UINavigationController
import platform.UIKit.UITabBarController
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIDevice
import platform.UIKit.popoverPresentationController

private fun keyWindow(): UIWindow? = UIApplication.sharedApplication.keyWindow
    ?: UIApplication.sharedApplication.windows.firstOrNull() as? UIWindow

private fun top(of: UIViewController): UIViewController {
    val presented = of.presentedViewController
    if (presented != null) return top(presented)
    if (of is UINavigationController) of.visibleViewController?.let { return top(it) }
    if (of is UITabBarController) of.selectedViewController?.let { return top(it) }
    return of
}

/** How long UIKit gets to show the sheet before we call a presentation it dropped (another sheet coming or going) a failure. */
private const val PRESENT_GRACE_NS = 2_000_000_000L

/**
 * The share sheet from the top view controller; on iPad a popover pointing at the button, or, when the button's place is not known,
 * to the centre of the top view (a popover without a source raises `NSGenericException`). [onClosed] runs exactly once: when the system says the
 * sheet is done (with whether the share completed), or with `false` when the sheet never came up (no window, or UIKit refused the presentation).
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun shareFile(path: String, anchor: ShareAnchor, onClosed: (Boolean) -> Unit) {
    var finished = false
    val done = { completed: Boolean ->
        if (!finished) {
            finished = true
            onClosed(completed)
        }
    }
    val root = keyWindow()?.rootViewController
    if (root == null) {
        done(false)
        return
    }
    val host = top(root)
    val sheet = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(path)), applicationActivities = null)
    sheet.completionWithItemsHandler = { _, completed, _, _ -> done(completed) }
    sheet.popoverPresentationController?.let { popover ->
        if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) {
            val view = host.view
            popover.sourceView = view
            popover.sourceRect = anchor.rect?.takeIf { view.window != null }?.let { r ->
                val inWindow = CGRectMake(r.left.value.toDouble(), r.top.value.toDouble(), (r.right - r.left).value.toDouble(), (r.bottom - r.top).value.toDouble())
                view.convertRect(inWindow, fromView = null as UIView?)
            } ?: view.bounds.useContents { CGRectMake(size.width / 2.0, size.height / 2.0, 0.0, 0.0) }
        }
    }
    var shown = false
    host.presentViewController(sheet, animated = true, completion = { shown = true })
    // UIKit drops a presentation that arrives while another is coming or going, and tells nobody: without this the page would wait for ever.
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, PRESENT_GRACE_NS), dispatch_get_main_queue()) {
        if (!shown && sheet.presentingViewController == null) done(false)
    }
}
