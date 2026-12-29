package dev.opencoach.mobile.ui.platform

/**
 * A sentence said by the screen reader without moving focus. Compose iOS 1.12.2 DOES announce a live region when its label or value changes
 * (`Accessibility.ios.kt`, tag v1.12.2, `lastLiveRegionAnnouncement`; the names are in the klib we link too), so the `liveRegion` of a page would be
 * heard. A sentence a screen needs heard is still posted here, as `FeedbackCapture.swift` does, because our own announcement is queued behind what the
 * reader is saying and is held back while the page is hidden. The region it replaces carries no `liveRegion` on iOS, so nothing is said twice. On the JVM
 * nothing is posted and the region stays. [forceNative] lets the JVM tests behave as iOS does: what is posted lands in [posted].
 */
object Announce {
    var forceNative: Boolean = false
    val posted: MutableList<String> = mutableListOf()

    /** True where the platform posts announcements itself: the live region is then left off. */
    val native: Boolean get() = forceNative || announcesNatively

    fun say(text: String) {
        if (text.isEmpty()) return
        if (forceNative) posted += text else postAnnouncement(text)
    }
}

internal expect val announcesNatively: Boolean

internal expect fun postAnnouncement(text: String)
