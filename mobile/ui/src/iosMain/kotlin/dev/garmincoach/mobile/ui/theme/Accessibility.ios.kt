package dev.garmincoach.mobile.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityBoldTextStatusDidChangeNotification
import platform.UIKit.UIAccessibilityDarkerSystemColorsEnabled
import platform.UIKit.UIAccessibilityIsBoldTextEnabled
import platform.UIKit.UIAccessibilityIsReduceTransparencyEnabled
import platform.UIKit.UIAccessibilityReduceTransparencyStatusDidChangeNotification
import platform.UIKit.UIAccessibilityDarkerSystemColorsStatusDidChangeNotification
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification
import platform.UIKit.UIApplication
import platform.UIKit.UIContentSizeCategoryDidChangeNotification
import platform.UIKit.UIContentSizeCategoryIsAccessibilityCategory
import platform.UIKit.UIFontMetrics
import platform.UIKit.UIFontTextStyleBody
import platform.UIKit.UIFontTextStyleCaption1
import platform.UIKit.UIFontTextStyleCaption2
import platform.UIKit.UIFontTextStyleFootnote
import platform.UIKit.UIFontTextStyleHeadline
import platform.UIKit.UIFontTextStyleLargeTitle
import platform.UIKit.UIFontTextStyleSubheadline
import platform.UIKit.UIFontTextStyleTitle1
import platform.UIKit.UIFontTextStyleTitle2

private fun styleOf(key: TextStyleKey) = when (key) {
    TextStyleKey.LargeTitle -> UIFontTextStyleLargeTitle
    TextStyleKey.Title1 -> UIFontTextStyleTitle1
    TextStyleKey.Title2 -> UIFontTextStyleTitle2
    TextStyleKey.Headline -> UIFontTextStyleHeadline
    TextStyleKey.Body -> UIFontTextStyleBody
    TextStyleKey.Subheadline -> UIFontTextStyleSubheadline
    TextStyleKey.Footnote -> UIFontTextStyleFootnote
    TextStyleKey.Caption1 -> UIFontTextStyleCaption1
    TextStyleKey.Caption2 -> UIFontTextStyleCaption2
}

/** UIFontMetrics(forTextStyle:).scaledValue(for: 100) / 100: the system's own Dynamic Type curve per style. */
private fun readA11y(): PlatformA11y {
    val category = UIApplication.sharedApplication.preferredContentSizeCategory
    val scales = TextStyleKey.entries.associateWith { key ->
        (UIFontMetrics.metricsForTextStyle(styleOf(key)).scaledValueForValue(100.0) / 100.0).toFloat()
    }
    return PlatformA11y(
        reduceMotion = UIAccessibilityIsReduceMotionEnabled(),
        increaseContrast = UIAccessibilityDarkerSystemColorsEnabled(),
        accessibilitySize = UIContentSizeCategoryIsAccessibilityCategory(category),
        boldText = UIAccessibilityIsBoldTextEnabled(),
        reduceTransparency = UIAccessibilityIsReduceTransparencyEnabled(),
        scale = { scales.getValue(it) },
    )
}

@Composable
actual fun rememberPlatformA11y(): PlatformA11y {
    var a11y by remember { mutableStateOf(readA11y()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observers = listOf(
            UIContentSizeCategoryDidChangeNotification,
            UIAccessibilityReduceMotionStatusDidChangeNotification,
            UIAccessibilityDarkerSystemColorsStatusDidChangeNotification,
            UIAccessibilityBoldTextStatusDidChangeNotification,
            UIAccessibilityReduceTransparencyStatusDidChangeNotification,
        ).map { name -> center.addObserverForName(name, null, NSOperationQueue.mainQueue) { _ -> a11y = readA11y() } }
        onDispose { observers.forEach(center::removeObserver) }
    }
    return a11y
}
