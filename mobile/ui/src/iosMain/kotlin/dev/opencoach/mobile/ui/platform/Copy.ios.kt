package dev.opencoach.mobile.ui.platform

import dev.opencoach.mobile.text.SecondText
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.UIKit.UIPasteboard
import platform.UIKit.UIPasteboardOptionExpirationDate
import platform.UIKit.UIPasteboardOptionLocalOnly

/** The key and the codes go on this device's pasteboard only (no Universal Clipboard) and leave it after [SecondText.CLIPBOARD_SECONDS]. */
internal actual fun copyToClipboard(text: String) {
    UIPasteboard.generalPasteboard.setItems(
        listOf(mapOf("public.utf8-plain-text" to text)),
        options = mapOf(
            UIPasteboardOptionLocalOnly to true,
            UIPasteboardOptionExpirationDate to NSDate.dateWithTimeIntervalSinceNow(SecondText.CLIPBOARD_SECONDS.toDouble()),
        ),
    )
}
