package dev.garmincoach.mobile.ui

import dev.garmincoach.mobile.calendar.CalendarAccess
import dev.garmincoach.mobile.calendar.DeviceCalendarInfo
import dev.garmincoach.mobile.calendar.DeviceCalendars
import dev.garmincoach.mobile.calendar.DeviceEvent
import dev.garmincoach.mobile.calendar.EventAvailability

/** The phone's calendars for the JVM tests and snapshots: synthetic calendars, one busy timed event, one busy all-day one. */
class FakeDeviceCalendars(
    var access: CalendarAccess = CalendarAccess.FULL,
    /** What the system alert answers when the permission was never asked. */
    var grant: Boolean = true,
    override val deviceLabel: String = "iPhone",
) : DeviceCalendars {
    override val supported = true
    var settingsOpened = 0
    val calendarList = listOf(
        DeviceCalendarInfo("home", "Thuis", "iCloud", subscription = false),
        DeviceCalendarInfo("work", "Werk", "iCloud", subscription = false),
        DeviceCalendarInfo("mail", "sam@example.com", "Gmail", subscription = false),
        DeviceCalendarInfo("holidays", "Feestdagen in Nederland", "Subscribed Calendars", subscription = true),
    )
    override fun access() = access
    override fun requestAccess(onResult: (Boolean) -> Unit) {
        access = if (grant) CalendarAccess.FULL else CalendarAccess.DENIED
        onResult(grant)
    }
    override fun calendars() = calendarList
    override fun events(calendarIds: List<String>, from: String, to: String): List<DeviceEvent> = listOf(
        DeviceEvent(allDay = false, availability = EventAvailability.BUSY, startEpoch = 1_764_576_000, endEpoch = 1_764_579_600, offsetSeconds = 3600),
        DeviceEvent(allDay = true, availability = EventAvailability.BUSY, firstDate = "2026-12-05", lastDate = "2026-12-05"),
    )
    override fun openSettings() { settingsOpened++ }
}
