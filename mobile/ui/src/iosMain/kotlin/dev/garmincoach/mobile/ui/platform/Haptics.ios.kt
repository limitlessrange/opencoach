package dev.garmincoach.mobile.ui.platform

import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.UIKit.UISelectionFeedbackGenerator

private val selectionGen by lazy { UISelectionFeedbackGenerator() }
private val notificationGen by lazy { UINotificationFeedbackGenerator() }
private val lightGen by lazy { UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight) }

/** UIKit feedback generators (system.md §7). */
internal actual fun playHaptic(kind: Haptic) = when (kind) {
    Haptic.SELECTION -> selectionGen.selectionChanged()
    Haptic.SUCCESS -> notificationGen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
    Haptic.ERROR -> notificationGen.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeError)
    Haptic.LIGHT -> lightGen.impactOccurred()
}
