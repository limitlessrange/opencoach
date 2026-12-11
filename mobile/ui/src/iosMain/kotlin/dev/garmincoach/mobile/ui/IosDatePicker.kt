package dev.garmincoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import dev.garmincoach.mobile.ui.screens.settings.DateBounds
import dev.garmincoach.mobile.ui.theme.Gc
import platform.Foundation.NSLocale
import platform.Foundation.localeIdentifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIDatePicker
import platform.UIKit.UIDatePickerMode
import platform.UIKit.UIDatePickerStyle
import platform.UIKit.accessibilityLabel
import platform.darwin.NSObject

/** An ISO date "2027-02-12" as an NSDate (local noon, so no time zone moves it to another day). */
private fun toNsDate(iso: String): NSDate? {
    val parts = iso.split("-").mapNotNull { it.toLongOrNull() }
    if (parts.size != 3) return null
    val c = NSDateComponents().apply { year = parts[0]; month = parts[1]; day = parts[2]; hour = 12 }
    return NSCalendar.currentCalendar.dateFromComponents(c)
}

private fun toIso(date: NSDate): String {
    val c = NSCalendar.currentCalendar.components(NSCalendarUnitYear or NSCalendarUnitMonth or NSCalendarUnitDay, fromDate = date)
    return "${c.year.toString().padStart(4, '0')}-${c.month.toString().padStart(2, '0')}-${c.day.toString().padStart(2, '0')}"
}

@OptIn(BetaInteropApi::class)
private class DateTarget(var onChange: (String) -> Unit) : NSObject() {
    @ObjCAction
    fun changed(sender: UIDatePicker) {
        onChange(toIso(sender.date))
    }
}

/**
 * The native `UIDatePicker` (compact style: a tappable date that opens the calendar) for the Verloopdatum row (D51, D52):
 * a real picker, never an "yyyy-mm-dd" field. The date is a local calendar day.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun IosDatePicker(value: String, onChange: (String) -> Unit, label: String, bounds: DateBounds? = null) {
    val target = remember { DateTarget(onChange) }
    target.onChange = onChange
    // The app has its own language switch: the picker follows it, not the device's region ("27 feb 2027", MA/DI).
    val lang = LocalLang.current.code
    UIKitView(
        factory = {
            UIDatePicker().apply {
                datePickerMode = UIDatePickerMode.UIDatePickerModeDate
                preferredDatePickerStyle = UIDatePickerStyle.UIDatePickerStyleCompact
                locale = NSLocale(localeIdentifier = lang)
                accessibilityLabel = label
                addTarget(target, NSSelectorFromString("changed:"), UIControlEventValueChanged)
            }
        },
        // Room for the longest date and for large Dynamic Type; the native picker is reachable by VoiceOver (isNativeAccessibilityEnabled).
        modifier = Modifier.size(width = 176.dp, height = if (Gc.a11y.accessibilitySize) 56.dp else 44.dp),
        update = { picker ->
            if (picker.locale?.localeIdentifier != lang) picker.locale = NSLocale(localeIdentifier = lang)
            // A10: a manual entry's picker offers today and the 31 days before only (the calendar greys the rest).
            picker.minimumDate = bounds?.min?.let(::toNsDate)
            picker.maximumDate = bounds?.max?.let(::toNsDate)
            toNsDate(value)?.let { if (toIso(picker.date) != value) picker.date = it }
        },
        properties = UIKitInteropProperties(isInteractive = true, isNativeAccessibilityEnabled = true),
    )
}
