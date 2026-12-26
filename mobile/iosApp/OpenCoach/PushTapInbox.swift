import Combine
import Foundation

// ADR 0050 A6: a tap on a notification can arrive before the app is ready (a closed app is being started, the login check still runs). The app delegate
// puts it here; the shell takes it when the rules in `PushTapRules` (ShellModel.swift) say it may open. One tap at a time (a newer replaces an older one),
// and a tap nobody took within [lifetime] is dropped, so a server that never answers does not open a page minutes later. Pure; compiled into the app and
// the logic tests.

final class PushTapInbox: ObservableObject {
    static let shared = PushTapInbox()

    struct Tap: Equatable {
        let url: String
        let at: Date
    }

    /// Longer than the Energie/Gewicht wait of the shell (`PushTapRules.waitSeconds`) and the login check of a slow network.
    static let lifetime: TimeInterval = 30

    @Published private(set) var pending: Tap?
    private let now: () -> Date

    init(now: @escaping () -> Date = Date.init) {
        self.now = now
    }

    /// A tap: [url] is the one the extension kept (nil = none, which opens Vandaag). Always set on the main queue, whatever thread the system called from
    /// (the view observes `pending`).
    func offer(_ url: String?) {
        let tap = Tap(url: url ?? "", at: now())
        if Thread.isMainThread {
            pending = tap
        } else {
            DispatchQueue.main.async { [weak self] in self?.pending = tap }
        }
    }

    /// The waiting tap; one older than [lifetime] is dropped and answers nil.
    func current() -> Tap? {
        guard let tap = pending else { return nil }
        if now().timeIntervalSince(tap.at) > Self.lifetime {
            pending = nil
            return nil
        }
        return tap
    }

    /// The tap is handled (opened, asked about, or dropped): it is gone, unless a newer one came meanwhile.
    func finish(_ tap: Tap) {
        if pending == tap { pending = nil }
    }
}
