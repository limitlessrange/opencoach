import Foundation
import Security

// ADR 0050 A3: this phone's push keys in the keychain. ONE generic-password item under a service of its own, in the push access group that the app and the
// notification extension share (the login token is not in it), readable after the first unlock and never copied to another device. The group's text
// comes from Info.plist (`OpenCoachPushGroup`, `$(AppIdentifierPrefix)…`), because the team is not known in code. Every call names the group; without
// one nothing is read or written. Nothing here logs.

enum PushKeychain {
    /// The item's own service: not the login's (`dev.garmincoach.app.session`, a storage key).
    static let service = "dev.opencoach.app.push"
    static let account = "keys"
    static let groupKey = "OpenCoachPushGroup"

    /// The group of this bundle's Info.plist once the build has filled it in; nil when it is missing, empty or still holds an unfilled `$(`.
    static func group(in info: [String: Any]? = Bundle.main.infoDictionary) -> String? {
        guard let text = info?[groupKey] as? String, !text.isEmpty, !text.contains("$(") else { return nil }
        return text
    }

    private static func query(group: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrAccessGroup as String: group,
        ]
    }

    /// Replaces the stored keys; false when there is no group or the keychain refused.
    @discardableResult
    static func write(_ keys: PushKeyMaterial, group: String? = group()) -> Bool {
        guard let group else { return false }
        SecItemDelete(query(group: group) as CFDictionary)
        var item = query(group: group)
        item[kSecValueData as String] = keys.blob
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        item[kSecAttrSynchronizable as String] = false
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    /// The stored keys; nil when there are none, the group is unknown, or the phone was not unlocked since it started.
    static func read(group: String? = group()) -> PushKeyMaterial? {
        guard let group else { return nil }
        var request = query(group: group)
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        guard SecItemCopyMatching(request as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return nil }
        return PushKeyMaterial.from(blob: data)
    }

    static func delete(group: String? = group()) {
        guard let group else { return }
        SecItemDelete(query(group: group) as CFDictionary)
    }
}
