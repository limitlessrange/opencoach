package dev.opencoach.mobile.ui

import dev.opencoach.mobile.ui.screens.settings.SavedFocus
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController

/**
 * An empty child of a page's Compose controller: UIKit forwards it the page's appearance, which Compose does not tell. [shown] is
 * true from `viewDidAppear` (the push or pop has ended) until the page starts to leave. A wish for a row's focus that is still
 * there when its sheet is dismissed goes with the sheet (#145).
 */
@OptIn(ExperimentalForeignApi::class)
private class PageProbe(private val shown: MutableStateFlow<Boolean>) : UIViewController(nibName = null, bundle = null) {
    override fun viewDidAppear(animated: Boolean) {
        super.viewDidAppear(animated)
        shown.value = true
    }

    override fun viewWillDisappear(animated: Boolean) {
        super.viewWillDisappear(animated)
        shown.value = false
    }

    override fun viewDidDisappear(animated: Boolean) {
        super.viewDidDisappear(animated)
        if (generateSequence<UIViewController>(this) { it.parentViewController }.any { it.isBeingDismissed() }) SavedFocus.drop()
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun UIViewController.watchShown(shown: MutableStateFlow<Boolean>) {
    val probe = PageProbe(shown)
    addChildViewController(probe)
    probe.view.setFrame(CGRectMake(0.0, 0.0, 0.0, 0.0))
    probe.view.setHidden(true)
    view.addSubview(probe.view)
    probe.didMoveToParentViewController(this)
}
