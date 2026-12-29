package dev.opencoach.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import dev.opencoach.mobile.ui.components.LocalGcPanel
import dev.opencoach.mobile.ui.components.gcIconSize
import dev.opencoach.mobile.ui.screens.settings.DateBounds
import dev.opencoach.mobile.ui.screens.settings.LocalPickerAtEnd
import dev.opencoach.mobile.ui.theme.Gc
import platform.Foundation.NSLocale
import platform.Foundation.localeIdentifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import dev.opencoach.mobile.i18n.Lang
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIColor
import platform.UIKit.UIControlContentHorizontalAlignmentLeading
import platform.UIKit.UIControlContentHorizontalAlignmentTrailing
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

/** "14:07" as that time of day on a fixed date (only the hour and minute are read back, so no time zone moves it). */
private fun timeToNsDate(time: String): NSDate? {
    val parts = time.split(":").mapNotNull { it.toLongOrNull() }
    if (parts.size != 2) return null
    val c = NSDateComponents().apply { year = 2001; month = 1; day = 15; hour = parts[0]; minute = parts[1] }
    return NSCalendar.currentCalendar.dateFromComponents(c)
}

private fun toTime(date: NSDate): String {
    val c = NSCalendar.currentCalendar.components(NSCalendarUnitHour or NSCalendarUnitMinute, fromDate = date)
    return "${c.hour.toString().padStart(2, '0')}:${c.minute.toString().padStart(2, '0')}"
}

@OptIn(BetaInteropApi::class)
private class TimeTarget(var onChange: (String) -> Unit) : NSObject() {
    @ObjCAction
    fun changed(sender: UIDatePicker) {
        onChange(toTime(sender.date))
    }
}

/**
 * The native time picker of an Energie moment (#242, ADR 0034 section 18): compact style (a tappable time that opens the wheels), every
 * minute, a 24-hour clock in both languages, at least 56 pt high as Energie's targets.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun IosTimePicker(value: String, onChange: (String) -> Unit, label: String) {
    val target = remember { TimeTarget(onChange) }
    target.onChange = onChange
    val locale = if (LocalLang.current == Lang.NL) "nl_NL" else "en_GB"
    val ground = pickerGround()
    UIKitView(
        factory = {
            UIDatePicker().apply {
                datePickerMode = UIDatePickerMode.UIDatePickerModeTime
                preferredDatePickerStyle = UIDatePickerStyle.UIDatePickerStyleCompact
                minuteInterval = 1
                this.locale = NSLocale(localeIdentifier = locale)
                contentHorizontalAlignment = UIControlContentHorizontalAlignmentLeading
                accessibilityLabel = label
                addTarget(target, NSSelectorFromString("changed:"), UIControlEventValueChanged)
            }
        },
        modifier = Modifier.size(dev.opencoach.mobile.ui.screens.energy.momentPickerSize()),
        update = { picker ->
            if (picker.locale?.localeIdentifier != locale) picker.locale = NSLocale(localeIdentifier = locale)
            picker.backgroundColor = ground
            timeToNsDate(value)?.let { if (toTime(picker.date) != value) picker.date = it }
        },
        properties = UIKitInteropProperties(isInteractive = true, isNativeAccessibilityEnabled = true),
    )
}

/**
 * The colour a picker stands on. A native view is seen through a hole in the page, and without a ground of its own that hole is the
 * system's white or black box. (Laid over the page instead it has no box, but then it scrolls out over the bar.)
 */
@Composable
private fun pickerGround(): UIColor {
    val on = if (LocalGcPanel.current != null) Gc.colors.surface else Gc.colors.bg
    return UIColor(red = on.red.toDouble(), green = on.green.toDouble(), blue = on.blue.toDouble(), alpha = 1.0)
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
    val atEnd = LocalPickerAtEnd.current
    val ground = pickerGround()
    UIKitView(
        factory = {
            UIDatePicker().apply {
                datePickerMode = UIDatePickerMode.UIDatePickerModeDate
                preferredDatePickerStyle = UIDatePickerStyle.UIDatePickerStyleCompact
                locale = NSLocale(localeIdentifier = lang)
                contentHorizontalAlignment = if (atEnd) UIControlContentHorizontalAlignmentTrailing else UIControlContentHorizontalAlignmentLeading
                accessibilityLabel = label
                addTarget(target, NSSelectorFromString("changed:"), UIControlEventValueChanged)
            }
        },
        // Room for the longest date; at an accessibility size the picker stands under its label and takes the whole width ("01-05…" at AX5).
        // The native picker is reachable by VoiceOver (isNativeAccessibilityEnabled).
        modifier = if (Gc.a11y.accessibilitySize) Modifier.fillMaxWidth().height(maxOf(56.dp, gcIconSize(44.dp))) else Modifier.size(width = 176.dp, height = 44.dp),
        update = { picker ->
            if (picker.locale?.localeIdentifier != lang) picker.locale = NSLocale(localeIdentifier = lang)
            // A10: a manual entry's picker offers today and the 31 days before only (the calendar greys the rest).
            picker.minimumDate = bounds?.min?.let(::toNsDate)
            picker.maximumDate = bounds?.max?.let(::toNsDate)
            picker.backgroundColor = ground
            toNsDate(value)?.let { if (toIso(picker.date) != value) picker.date = it }
        },
        properties = UIKitInteropProperties(isInteractive = true, isNativeAccessibilityEnabled = true),
    )
}
