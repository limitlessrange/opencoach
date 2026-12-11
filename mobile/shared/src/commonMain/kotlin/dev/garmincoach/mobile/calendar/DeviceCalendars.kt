package dev.garmincoach.mobile.calendar

/** Calendar permission as the bridge reports it (ADR 0023 section 7): only full access can read; denied, restricted and write-only are DENIED. */
enum class CalendarAccess { FULL, NOT_DETERMINED, DENIED }

/** One calendar of the device. [account] is the source's title as iOS shows it (iCloud, Gmail, ...); the Birthdays calendar is never listed. */
data class DeviceCalendarInfo(val id: String, val title: String, val account: String, val subscription: Boolean)

/** EventKit's `EKEventAvailability`. */
enum class EventAvailability { BUSY, FREE, TENTATIVE, UNAVAILABLE, NOT_SUPPORTED }

/**
 * One event as the platform reads it, with nothing the server must never see (no title, place, notes, attendees, calendar). A timed
 * event has [startEpoch] and [endEpoch] (seconds) and the [offsetSeconds] of its zone at the start; an all-day one has [firstDate] and
 * [lastDate] (inclusive, "yyyy-MM-dd"). [declined]: the user's own participant status is declined.
 */
data class DeviceEvent(
    val allDay: Boolean,
    val availability: EventAvailability,
    val cancelled: Boolean = false,
    val declined: Boolean = false,
    val startEpoch: Long = 0,
    val endEpoch: Long = 0,
    val offsetSeconds: Int = 0,
    val firstDate: String? = null,
    val lastDate: String? = null,
    /** ADR 0023 section 9: the `PlannedKind` name the title named ([SportWords.classify], called by the bridge); never the title. Timed events only. */
    val sport: String? = null,
)

/**
 * The phone's calendars as the shared code sees them (ADR 0023). The iOS shell implements it with EventKit (Swift, `DeviceCalendars.swift`);
 * tests use a fake. [supported] false (the JVM harness) hides the whole section.
 */
interface DeviceCalendars {
    val supported: Boolean
    /** The localized device model the source is labelled with ("iPhone", "iPad"). */
    val deviceLabel: String
    fun access(): CalendarAccess
    /** Asks for full access once (the iOS alert) and calls [onResult] with whether it was granted. */
    fun requestAccess(onResult: (Boolean) -> Unit)
    fun calendars(): List<DeviceCalendarInfo>
    /** The events of [calendarIds] overlapping `[from 00:00, to + 1 day 00:00)` in the device's zone; [from] and [to] are "yyyy-MM-dd". */
    fun events(calendarIds: List<String>, from: String, to: String): List<DeviceEvent>
    /** Opens the system settings page of the app ("Toegang geven"). */
    fun openSettings()
}

/** The calendars of a platform without any (the JVM harness). */
object NoDeviceCalendars : DeviceCalendars {
    override val supported: Boolean = false
    override val deviceLabel: String = "iPhone"
    override fun access(): CalendarAccess = CalendarAccess.NOT_DETERMINED
    override fun requestAccess(onResult: (Boolean) -> Unit) = onResult(false)
    override fun calendars(): List<DeviceCalendarInfo> = emptyList()
    override fun events(calendarIds: List<String>, from: String, to: String): List<DeviceEvent> = emptyList()
    override fun openSettings() {}
}

/** What the stores hold: the shell sets [target] once it has the real thing (like the scanner slot). */
class DeviceCalendarsSlot : DeviceCalendars {
    var target: DeviceCalendars = NoDeviceCalendars
    override val supported: Boolean get() = target.supported
    override val deviceLabel: String get() = target.deviceLabel
    override fun access(): CalendarAccess = target.access()
    override fun requestAccess(onResult: (Boolean) -> Unit) = target.requestAccess(onResult)
    override fun calendars(): List<DeviceCalendarInfo> = target.calendars()
    override fun events(calendarIds: List<String>, from: String, to: String): List<DeviceEvent> = target.events(calendarIds, from, to)
    override fun openSettings() = target.openSettings()
}
