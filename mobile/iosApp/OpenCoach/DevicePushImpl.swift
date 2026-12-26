import CryptoKit
import Foundation
import OpenCoachKit
import UIKit
import UserNotifications

// ADR 0050 A2 to A8: the phone's side of notifications behind the plain Kotlin interface `SwiftDevicePush` (ScreenViewController.kt): the iOS permission,
// the device token from Apple, this phone's keys (CryptoKit, the keychain: PushCore/PushKeychain.swift) and what a tap or a notification in the
// foreground does. The shared code decides when to ask and what to send; this file only talks to the system. A key, a token or a payload is never
// printed or logged. Every callback to Kotlin runs once, on the main thread.

final class DevicePushImpl: NSObject, SwiftDevicePush {
    static let shared = DevicePushImpl()

    private let wait = TokenWait()
    private let center = UNUserNotificationCenter.current()

    /// ADR 0050 A3: false in a build made with OPENCOACH_PUSH = NO (no push right, no shared keychain group): the app says "not in this build".
    func supported() -> Bool {
        (Bundle.main.object(forInfoDictionaryKey: "OpenCoachPush") as? String) == "YES"
    }

    func deviceLabel() -> String {
        UIDevice.current.userInterfaceIdiom == .pad ? "iPad" : "iPhone"
    }

    func permission(onResult: @escaping (String) -> Void) {
        center.getNotificationSettings { settings in
            let answer: String
            switch settings.authorizationStatus {
            case .notDetermined: answer = "notDetermined"
            case .denied: answer = "refused"
            // provisional and ephemeral deliver too.
            default: answer = "allowed"
            }
            DispatchQueue.main.async { onResult(answer) }
        }
    }

    func requestPermission(onResult: @escaping (String) -> Void) {
        // No badge: the icon never carries a number (A10).
        center.requestAuthorization(options: [.alert, .sound]) { granted, _ in
            DispatchQueue.main.async { onResult(granted ? "1" : "0") }
        }
    }

    /// Registers with Apple. Answers once: the token as lower-case hex, or "" (iOS failed, or said nothing within `PushLimits.tokenSeconds`).
    func token(onResult: @escaping (String) -> Void) {
        onMain { [self] in
            guard supported() else { onResult(""); return }
            wait.begin(onResult)
            UIApplication.shared.registerForRemoteNotifications()
        }
    }

    func makeKeys() -> [String] {
        guard supported() else { return [] }
        let keys = PushKeyMaterial.make()
        guard PushKeychain.write(keys) else { return [] }
        return [keys.p256dh, keys.authText]
    }

    func keys() -> [String] {
        guard supported(), let keys = PushKeychain.read() else { return [] }
        return [keys.p256dh, keys.authText]
    }

    /// Leaving (A4): the keys go at once, then iOS is told to stop and the lock screen is cleared. A build without the push right has no keys and no token
    /// to give up, but an earlier build of the app may have left notifications on the lock screen, so those go in every build.
    func forget() {
        let push = supported()
        if push { PushKeychain.delete() }
        onMain { [self] in
            if push {
                wait.resolve("")
                UIApplication.shared.unregisterForRemoteNotifications()
            }
            center.removeAllDeliveredNotifications()
            center.removeAllPendingNotificationRequests()
        }
    }

    func openSettings() {
        onMain {
            // This app's own notification page (iOS 16 and later), else its page of the Settings app.
            if let url = URL(string: UIApplication.openNotificationSettingsURLString) ?? URL(string: UIApplication.openSettingsURLString) {
                UIApplication.shared.open(url)
            }
        }
    }

    // MARK: - what the app delegate hears

    func registered(_ token: Data) { wait.resolve(PushHex.string(token)) }

    func registrationFailed() { wait.resolve("") }

    private func onMain(_ work: @escaping () -> Void) {
        if Thread.isMainThread { work() } else { DispatchQueue.main.async(execute: work) }
    }
}

/// ADR 0050 A3, A6, A8: the app delegate of the SwiftUI app. Apple tells it the device token; it is also the notification center's delegate, set before
/// the launch ends so a tap that starts a closed app is not missed.
final class PushAppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        DevicePushImpl.shared.registered(deviceToken)
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        DevicePushImpl.shared.registrationFailed()
    }

    /// A8: with the app open the notification shows as a banner too (and in the list, with its sound).
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list, .sound])
    }

    /// A6: a tap. The url is the one the extension kept (only a listed one); the shell and Kotlin decide the page.
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler completionHandler: @escaping () -> Void) {
        if response.actionIdentifier == UNNotificationDefaultActionIdentifier {
            PushTapInbox.shared.offer(response.notification.request.content.userInfo["url"] as? String)
        }
        completionHandler()
    }
}
