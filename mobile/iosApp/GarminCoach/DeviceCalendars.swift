import EventKit
import Foundation
import GarminCoachKit
import UIKit

// ADR 0023: the phone's calendars. EventKit (full read access, iOS 17 `requestFullAccessToEvents`) behind the plain Kotlin interface
// `SwiftDeviceCalendars` (ScreenViewController.kt): the shared code decides which events count and what is sent (`BusyRules`); this file only
// reads. Nothing but busy-relevant fields leaves it (plus, ADR 0023 section 9, the sport kind the title names; the title is classified in
// memory and dropped): never a title, location, note, attendee, URL or calendar name (a calendar's title and
// account are for the checklist on this device only). Records are strings of fields joined by U+001F.

final class DeviceCalendarsImpl: NSObject, SwiftDeviceCalendars {
    private let store = EKEventStore()
    private let sep = "\u{1F}"
    private var changeObserver: NSObjectProtocol?

    override init() {
        super.init()
        // `EKEventStoreChanged` while running (section 4): the shared store debounces to one push per 60 s.
        changeObserver = NotificationCenter.default.addObserver(forName: .EKEventStoreChanged, object: store, queue: .main) { _ in
            ScreenViewControllerKt.DeviceCalendarStoreChanged()
        }
    }

    deinit { if let changeObserver { NotificationCenter.default.removeObserver(changeObserver) } }

    func deviceLabel() -> String {
        UIDevice.current.userInterfaceIdiom == .pad ? "iPad" : "iPhone"
    }

    func access() -> String {
        switch EKEventStore.authorizationStatus(for: .event) {
        case .fullAccess: return "full"
        case .notDetermined: return "notDetermined"
        // denied, restricted and write-only cannot read: the same line and the same way out (iOS Settings).
        default: return "denied"
        }
    }

    func requestAccess(onResult: @escaping (String) -> Void) {
        store.requestFullAccessToEvents { granted, _ in
            DispatchQueue.main.async { onResult(granted ? "1" : "0") }
        }
    }

    func calendars() -> [String] {
        guard EKEventStore.authorizationStatus(for: .event) == .fullAccess else { return [] }
        return store.calendars(for: .event)
            // The Birthdays calendar is never offered (section 3).
            .filter { $0.type != .birthday }
            .map { [$0.calendarIdentifier, $0.title, $0.source?.title ?? "", $0.type == .subscription ? "1" : "0"].joined(separator: sep) }
    }

    func events(calendarIds: [String], from: String, to: String) -> [String] {
        guard EKEventStore.authorizationStatus(for: .event) == .fullAccess, !calendarIds.isEmpty else { return [] }
        let chosen = store.calendars(for: .event).filter { calendarIds.contains($0.calendarIdentifier) }
        guard !chosen.isEmpty, let first = day(from), let last = day(to), let end = Calendar.current.date(byAdding: .day, value: 1, to: last) else { return [] }
        let predicate = store.predicateForEvents(withStart: first, end: end, calendars: chosen)
        return store.events(matching: predicate).map(record)
    }

    func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }

    // MARK: - records

    /// Only the fields section 3 needs: whether it is all-day, its availability, cancelled, the user's own declined, the time, and (section 9) the sport kind.
    private func record(_ e: EKEvent) -> String {
        let declined = e.attendees?.first(where: { $0.isCurrentUser })?.participantStatus == .declined
        var firstDate = ""
        var lastDate = ""
        if e.isAllDay {
            firstDate = dayString(e.startDate)
            // An all-day event ends at the start of the day after its last day.
            lastDate = e.endDate > e.startDate ? dayString(e.endDate.addingTimeInterval(-1)) : firstDate
        }
        let offset = TimeZone.current.secondsFromGMT(for: e.startDate)
        // ADR 0023 section 9: the title is read here, in memory, only to classify it; the record keeps the kind (or ""), never the title.
        // All-day events get none.
        let sport = e.isAllDay ? "" : (ScreenViewControllerKt.ClassifySport(title: e.title) ?? "")
        return [
            e.isAllDay ? "1" : "0", availability(e.availability), e.status == .canceled ? "1" : "0", declined ? "1" : "0",
            String(Int(e.startDate.timeIntervalSince1970)), String(Int(e.endDate.timeIntervalSince1970)), String(offset), firstDate, lastDate, sport,
        ].joined(separator: sep)
    }

    private func availability(_ a: EKEventAvailability) -> String {
        switch a {
        case .busy: return "busy"
        case .free: return "free"
        case .tentative: return "tentative"
        case .unavailable: return "unavailable"
        default: return "notSupported"
        }
    }

    private var formatter: DateFormatter {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.calendar = Calendar(identifier: .gregorian)
        f.timeZone = .current
        f.dateFormat = "yyyy-MM-dd"
        return f
    }

    private func day(_ text: String) -> Date? { formatter.date(from: text) }
    private func dayString(_ date: Date) -> String { formatter.string(from: date) }
}
