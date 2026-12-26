import CryptoKit
import Foundation
import XCTest

/// Shared by the push tests: the RFC 8291 Appendix A phone, a body maker that follows the server's `WebPushCrypto.kt` (with CryptoKit's own HKDF, so
/// it does not share the decrypting code's by-hand derivation), and the fixture the real server code made.
enum PushFixture {
    // RFC 8291 section 5 and Appendix A (the same values `WebPushCryptoTest.kt` pins on the server side).
    static let uaPrivate = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94"
    static let authSecret = "BTBZMqHH6r4Tts7J_aSIgg"
    static let section5Body =
        "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27ml" +
        "mlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPT" +
        "pK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN"
    static let watermelon = "When I grow up, I want to be a watermelon"

    static func data(_ text: String) -> Data { PushBase64.decode(text) ?? Data() }

    static func rfcKeys() -> PushKeyMaterial {
        let key = try! P256.KeyAgreement.PrivateKey(rawRepresentation: data(uaPrivate))
        return PushKeyMaterial(privateKey: key, auth: data(authSecret))
    }

    /// A body in the server's shape for [phone]: header (random salt, rs, 65-byte key) and ONE record whose plaintext is [record] as it stands
    /// (the caller adds the delimiter and the padding).
    static func body(record: Data, for phone: P256.KeyAgreement.PublicKey, auth: Data, rs: UInt32 = 4096, idLength: UInt8 = 65) -> Data {
        let server = P256.KeyAgreement.PrivateKey()
        let serverPublic = server.publicKey.x963Representation
        let salt = SymmetricKey(size: .bits128).withUnsafeBytes { Data($0) }
        let secret = try! server.sharedSecretFromKeyAgreement(with: phone)
        let keyInfo = Data("WebPush: info".utf8) + Data([0]) + phone.x963Representation + serverPublic
        let ikm = secret.hkdfDerivedSymmetricKey(using: SHA256.self, salt: auth, sharedInfo: keyInfo, outputByteCount: 32)
        let cek = HKDF<SHA256>.deriveKey(inputKeyMaterial: ikm, salt: salt, info: Data("Content-Encoding: aes128gcm".utf8) + Data([0]), outputByteCount: 16)
        let nonceBytes = HKDF<SHA256>.deriveKey(inputKeyMaterial: ikm, salt: salt, info: Data("Content-Encoding: nonce".utf8) + Data([0]), outputByteCount: 12)
        let nonce = try! AES.GCM.Nonce(data: nonceBytes.withUnsafeBytes { Data($0) })
        let sealed = try! AES.GCM.seal(record, using: cek, nonce: nonce)
        var header = salt
        header.append(contentsOf: [UInt8(rs >> 24), UInt8((rs >> 16) & 0xFF), UInt8((rs >> 8) & 0xFF), UInt8(rs & 0xFF), idLength])
        return header + serverPublic + sealed.ciphertext + sealed.tag
    }

    /// The server's record plaintext: the message, 0x02, zeros up to [size] bytes (`WebPushCrypto.PADDED_PLAINTEXT` = 2048).
    static func padded(_ message: Data, to size: Int = 2048) -> Data {
        message + Data([2]) + Data(count: size - message.count - 1)
    }

    /// The body `WebPushCrypto.kt` made for the RFC phone (see `Fixtures/server-body-padded-2048.b64`): 2150 bytes, base64.
    static func serverFixtureBase64() throws -> String {
        let path = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("Fixtures/server-body-padded-2048.b64")
        return try String(contentsOf: path, encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static let fixturePayload = #"{"type":"workout","title":"Training binnen","body":"Hoe ging het?","url":"/workouts/7?feel=1","tag":"workout"}"#
}
