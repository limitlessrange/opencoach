import CryptoKit
import Foundation

// ADR 0050 A3, A6, A7: what the notification extension does with the Apple message, as pure functions (no UIKit): the keys as one keychain value, the
// base64 of `e`, the payload's checks and the list of urls that may reach a tap. Compiled into the extension, the app and the logic tests.
// Nothing here logs: a payload, a key or a token is never printed.

/// Base64 as the relay and the server write it: standard or URL-safe, padded or not. Anything else (a stray character, whitespace) is nil.
enum PushBase64 {
    static func decode(_ text: String) -> Data? {
        guard !text.isEmpty else { return nil }
        var s = text.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while s.hasSuffix("=") { s.removeLast() }
        guard !s.contains("=") else { return nil }
        // A length of 1 mod 4 is never valid base64.
        guard s.count % 4 != 1 else { return nil }
        s += String(repeating: "=", count: (4 - s.count % 4) % 4)
        return Data(base64Encoded: s)
    }

    /// Base64url without padding (RFC 7515 section 2): the form of a Web Push key.
    static func urlEncode(_ data: Data) -> String {
        data.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }
}

/// A device token as lower-case hex (ADR 0050: "a device token is lower-case hex").
enum PushHex {
    static func string(_ data: Data) -> String { data.map { String(format: "%02x", $0) }.joined() }
}

/// This phone's pair and secret as ONE keychain value (ADR 0050 A3): the P-256 private scalar (32 bytes) then the auth secret (16 bytes).
struct PushKeyMaterial {
    let privateKey: P256.KeyAgreement.PrivateKey
    let auth: Data

    static let scalarBytes = 32

    /// Makes a new pair and 16 random bytes (CryptoKit's random key of 128 bits is the system's secure random).
    static func make() -> PushKeyMaterial {
        let auth = SymmetricKey(size: .bits128).withUnsafeBytes { Data($0) }
        return PushKeyMaterial(privateKey: P256.KeyAgreement.PrivateKey(), auth: auth)
    }

    var blob: Data { privateKey.rawRepresentation + auth }

    /// The uncompressed public point, base64url: the subscription's `p256dh`.
    var p256dh: String { PushBase64.urlEncode(privateKey.publicKey.x963Representation) }

    /// The auth secret, base64url: the subscription's `auth`.
    var authText: String { PushBase64.urlEncode(auth) }

    /// The material of a stored [blob]; nil unless it is exactly 48 bytes with a valid scalar.
    static func from(blob: Data) -> PushKeyMaterial? {
        guard blob.count == scalarBytes + WebPushDecrypt.authBytes else { return nil }
        let bytes = Data(blob)
        guard let key = try? P256.KeyAgreement.PrivateKey(rawRepresentation: bytes.prefix(scalarBytes)) else { return nil }
        return PushKeyMaterial(privateKey: key, auth: bytes.suffix(WebPushDecrypt.authBytes))
    }
}

/// ADR 0050 A6: the urls that may reach a tap. The extension puts a payload's `url` in the notification only when it is listed; the app maps the list to its
/// pages in Kotlin (`PushTaps`), with the same list. `PushUrlsTests` and `PushUrlsDriftTest` compare both lists with what `PushWords.kt` can produce.
enum PushUrls {
    static let plain: [String] = ["/gewicht", "/body", "/settings", "/energie", "/energie?check=1", "/workouts", "/verloop"]
    private static let workout = "/workouts/"
    private static let feel = "?feel=1"
    private static let maxDigits = 18

    /// [url] itself when it is on the list (a plain url, or `/workouts/<digits>` with or without `?feel=1`), else nil.
    static func allowed(_ url: String?) -> String? {
        guard let url else { return nil }
        if plain.contains(url) { return url }
        guard url.hasPrefix(workout) else { return nil }
        var rest = String(url.dropFirst(workout.count))
        if rest.hasSuffix(feel) { rest = String(rest.dropLast(feel.count)) }
        // ASCII digits only (a full-width digit is not a number here), at most 18 so it fits a 64-bit id.
        guard !rest.isEmpty, rest.unicodeScalars.count <= maxDigits, rest.unicodeScalars.allSatisfy({ $0.value >= 0x30 && $0.value <= 0x39 }) else { return nil }
        return url
    }
}

/// What the extension shows: a checked title and body, the listed url (or nil) and the tag that makes a newer one replace an older one (ADR 0050 A7).
struct PushMessage: Equatable {
    let title: String
    let body: String
    let url: String?
    let tag: String?

    static let maxTitle = 200
    static let maxBody = 500
    static let maxTag = 64

    /// The message in a decrypted [plaintext] (the payload JSON); nil when it is not an object with a text title within 200 characters and a text body
    /// within 500 (empty ones count as missing). A `url` that is not listed, and a `tag` that is not short text, are dropped; the message stays.
    static func parse(_ plaintext: Data) -> PushMessage? {
        guard let object = (try? JSONSerialization.jsonObject(with: plaintext)) as? [String: Any],
              let title = object["title"] as? String, let body = object["body"] as? String,
              !title.isEmpty, !body.isEmpty, title.count <= maxTitle, body.count <= maxBody else { return nil }
        let tag = (object["tag"] as? String).flatMap { !$0.isEmpty && $0.count <= maxTag ? $0 : nil }
        return PushMessage(title: title, body: body, url: PushUrls.allowed(object["url"] as? String), tag: tag)
    }

    /// The whole way: the Apple message's `e` (base64 of the Web Push body) to a message. nil = anything failed; the caller then shows Apple's own copy.
    static func open(base64 e: String, keys: PushKeyMaterial) -> PushMessage? {
        guard let body = PushBase64.decode(e),
              let plaintext = WebPushDecrypt.open(body, privateKey: keys.privateKey, authSecret: keys.auth) else { return nil }
        return parse(plaintext)
    }
}

/// ADR 0050 A7: a newer notification of a type replaces the older one: the delivered ones with the same tag go.
enum PushReplace {
    /// The identifiers among [delivered] (id, tag) that carry [tag]; none without a tag.
    static func identifiers(delivered: [(id: String, tag: String?)], tag: String?) -> [String] {
        guard let tag else { return [] }
        return delivered.filter { $0.tag == tag }.map { $0.id }
    }
}
