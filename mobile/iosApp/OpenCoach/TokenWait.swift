import Foundation

// ADR 0050 A2: the device token comes from Apple through the app delegate, some time after `registerForRemoteNotifications`, or never (no network,
// a build without the push right, a simulator without APNs). The shared store gives an attempt 20 seconds from the person's answer to iOS, so `token`
// must answer ONCE per call and by itself before that: with the hex, or "" when iOS said nothing within [PushLimits.tokenSeconds]. Two calls at once both get
// the one token. Pure and main-thread only;
// compiled into the app and the logic tests.

enum PushLimits {
    /// Under the store's 20 seconds, so a silent iOS ends as "did not work" and never as a store that gave up first.
    static let tokenSeconds: TimeInterval = 12
}

final class TokenWait {
    typealias Schedule = (TimeInterval, @escaping () -> Void) -> Void

    /// Everyone who waits, by the number of their `begin`: each has a time limit of its own.
    private var waiting: [Int: (String) -> Void] = [:]
    private var counter = 0
    private let seconds: TimeInterval
    private let schedule: Schedule

    init(seconds: TimeInterval = PushLimits.tokenSeconds, schedule: @escaping Schedule = { delay, work in DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: work) }) {
        self.seconds = seconds
        self.schedule = schedule
    }

    /// A new wait: [onResult] is called once, by [resolve] or by this wait's own time limit, whichever comes first. A wait that is still open stays open: the
    /// token Apple gives is for both.
    func begin(_ onResult: @escaping (String) -> Void) {
        counter += 1
        let mine = counter
        waiting[mine] = onResult
        schedule(seconds) { [weak self] in
            guard let self, let done = self.waiting.removeValue(forKey: mine) else { return }
            done("")
        }
    }

    /// Apple's answer (the token as hex, or "" for a failure) to everyone who waits, in the order they began; a no-op when nobody waits.
    func resolve(_ token: String) {
        let all = waiting.sorted { $0.key < $1.key }.map { $0.value }
        waiting = [:]
        for done in all { done(token) }
    }
}
