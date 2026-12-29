package dev.opencoach.mobile.ui.platform

import platform.Foundation.NSAttributedString
import platform.Foundation.create
import platform.UIKit.UIAccessibilityAnnouncementNotification
import platform.UIKit.UIAccessibilityPostNotification
import platform.UIKit.UIAccessibilitySpeechAttributeQueueAnnouncement

internal actual val announcesNatively: Boolean = true

/** Polite to VoiceOver, as `FeedbackCapture.swift` does it: queued behind what is being read, no interruption, no focus move. */
@OptIn(kotlinx.cinterop.BetaInteropApi::class)
internal actual fun postAnnouncement(text: String) {
    val queued = NSAttributedString.create(string = text, attributes = mapOf<Any?, Any?>(UIAccessibilitySpeechAttributeQueueAnnouncement to true))
    UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, queued)
}
