import Foundation
import UserNotifications

// ADR 0050 A7: what the extension hands to the system, as plain classes (no extension context): the one answer a service extension may give and the content
// it shows. Compiled into the extension, the app and the logic tests. Nothing here logs: a payload, a key or a token is never printed.

/// The handler may be called once only, from the system's call, the delivered-list callback or the time limit: whichever is first wins, whatever comes after
/// changes nothing. `start` begins a notification and forgets everything of an earlier one (the system may reuse the instance).
final class OneAnswer {
    private let lock = NSLock()
    private var handler: ((UNNotificationContent) -> Void)?
    private var original: UNNotificationContent?
    private var ready: UNNotificationContent?

    /// The decrypted content, once there is one: what the time limit delivers instead of Apple's own copy.
    var best: UNNotificationContent? {
        get { lock.lock(); defer { lock.unlock() }; return ready }
        set { lock.lock(); ready = newValue; lock.unlock() }
    }

    func start(original: UNNotificationContent, handler: @escaping (UNNotificationContent) -> Void) {
        lock.lock()
        self.original = original
        self.handler = handler
        ready = nil
        lock.unlock()
    }

    /// Answers with [content] unless something answered before.
    func deliver(_ content: UNNotificationContent) {
        lock.lock()
        let send = handler
        handler = nil
        lock.unlock()
        send?(content)
    }

    /// The time limit: the decrypted content when it is ready, else Apple's own copy; nothing when an answer was given.
    func deliverBest() {
        lock.lock()
        let content = ready ?? original
        lock.unlock()
        if let content { deliver(content) }
    }
}

enum PushShown {
    /// A copy of [original] (Apple's general line) with the checked title and body and only what a tap and a replacement need in `userInfo`: the listed `url`
    /// and the `tag`, nothing else (the encrypted body is dropped). nil when the system's content cannot be copied.
    static func content(original: UNNotificationContent, message: PushMessage) -> UNNotificationContent? {
        guard let content = original.mutableCopy() as? UNMutableNotificationContent else { return nil }
        content.title = message.title
        content.body = message.body
        var info: [AnyHashable: Any] = [:]
        if let url = message.url { info["url"] = url }
        if let tag = message.tag { info["tag"] = tag }
        content.userInfo = info
        return content
    }
}
