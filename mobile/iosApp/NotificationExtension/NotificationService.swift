import Foundation
import UserNotifications

// ADR 0050 A7: the notification extension (`com.limitlessrange.opencoach.notifications`). Swift and CryptoKit only: no Kotlin framework, no network.
// The relay's Apple message holds a general line (`aps`, "OpenCoach" and `push.generic`) and `e`, the Web Push body in base64. Here that body is opened with
// the keys of this phone (the push access group of the keychain), checked, and shown instead of the general line. Anything that fails, also a phone that
// was not unlocked since it started (the keychain is closed then), leaves Apple's own copy as it came. The decrypting, the checks, the one answer and the
// content shown are in `PushCore/` (logic-tested); this file only wires them to the system. Nothing is logged: not a key, a token or a payload.

final class NotificationService: UNNotificationServiceExtension {
    private let answer = OneAnswer()

    override func didReceive(_ request: UNNotificationRequest, withContentHandler contentHandler: @escaping (UNNotificationContent) -> Void) {
        let original = request.content
        answer.start(original: original, handler: contentHandler)

        guard let e = original.userInfo["e"] as? String,
              let keys = PushKeychain.read(),
              let message = PushMessage.open(base64: e, keys: keys),
              let content = PushShown.content(original: original, message: message) else {
            answer.deliver(original)
            return
        }
        answer.best = content

        // A newer notification of a type replaces the older one: the delivered ones with this tag go first, then this one is answered.
        let center = UNUserNotificationCenter.current()
        center.getDeliveredNotifications { [answer] delivered in
            let ids = PushReplace.identifiers(
                delivered: delivered.map { (id: $0.request.identifier, tag: $0.request.content.userInfo["tag"] as? String) },
                tag: message.tag
            )
            if !ids.isEmpty { center.removeDeliveredNotifications(withIdentifiers: ids) }
            answer.deliver(content)
        }
    }

    /// The system's time is nearly up: what is ready goes (the decrypted notification), else Apple's own copy.
    override func serviceExtensionTimeWillExpire() {
        answer.deliverBest()
    }
}
