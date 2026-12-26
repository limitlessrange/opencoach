package dev.opencoach.mobile.ui.platform

import platform.Foundation.NSURL
import platform.UIKit.UIApplication

internal actual fun openLink(url: String, onResult: (Boolean) -> Unit) {
    val target = NSURL.URLWithString(url)
    if (target == null) {
        onResult(false)
        return
    }
    UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any?>(), completionHandler = { opened -> onResult(opened) })
}
