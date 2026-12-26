import CryptoKit
import Foundation

// ADR 0050 A7: the body of a Web Push message (RFC 8291) in the `aes128gcm` content coding (RFC 8188), ONE record, opened with this phone's own
// P-256 key and 16-byte secret. The server's `WebPushCrypto.kt` makes exactly this body; the Swift side is tested with the RFC 8291 Appendix A vector.
// No UIKit, no Kotlin, no network: it compiles into the notification extension and into the logic tests. Anything wrong (a key that is not a point,
// a changed byte, a header that is not 86 bytes, two records, no delimiter) is nil and never a crash; nothing is logged.

enum WebPushDecrypt {
    /// salt (16) + record size (4) + key length (1): the part of the header before the sender's key.
    private static let fixedHeader = 21
    private static let publicKeyBytes = 65
    private static let tagBytes = 16
    private static let saltBytes = 16
    /// RFC 8188 section 2.1: the record size is at least 18 (a tag and one byte).
    private static let minimumRecord: UInt32 = 18
    static let authBytes = 16

    /// The plaintext of [body] (the message without its padding), or nil when it does not open.
    static func open(_ body: Data, privateKey: P256.KeyAgreement.PrivateKey, authSecret: Data) -> Data? {
        let bytes = [UInt8](body)
        guard authSecret.count == authBytes, bytes.count >= fixedHeader else { return nil }
        let recordSize = bytes[16...19].reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
        // The sender's key is a 65-byte point: any other key length is not what the server makes.
        guard Int(bytes[20]) == publicKeyBytes, bytes.count >= fixedHeader + publicKeyBytes + tagBytes + 1 else { return nil }
        let senderKey = Data(bytes[fixedHeader..<(fixedHeader + publicKeyBytes)])
        let record = Data(bytes[(fixedHeader + publicKeyBytes)...])
        // One record only: a longer body would hold a second one (the first is [recordSize] long).
        guard recordSize >= minimumRecord, record.count <= Int(recordSize) else { return nil }

        guard let sender = try? P256.KeyAgreement.PublicKey(x963Representation: senderKey),
              let secret = try? privateKey.sharedSecretFromKeyAgreement(with: sender) else { return nil }
        let ecdh = secret.withUnsafeBytes { Data($0) }
        let phone = privateKey.publicKey.x963Representation

        let prkKey = hmac(key: authSecret, data: ecdh)
        let keyInfo = Data("WebPush: info".utf8) + Data([0]) + phone + senderKey
        let ikm = hmac(key: prkKey, data: keyInfo + Data([1]))
        let salt = Data(bytes[0..<saltBytes])
        let prk = hmac(key: salt, data: ikm)
        let cek = hmac(key: prk, data: Data("Content-Encoding: aes128gcm".utf8) + Data([0, 1])).prefix(16)
        let nonce = hmac(key: prk, data: Data("Content-Encoding: nonce".utf8) + Data([0, 1])).prefix(12)

        guard let gcmNonce = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.SealedBox(nonce: gcmNonce, ciphertext: record.dropLast(tagBytes), tag: record.suffix(tagBytes)),
              let padded = try? AES.GCM.open(box, using: SymmetricKey(data: cek)) else { return nil }
        // RFC 8188 section 2: the plaintext of the last record ends in 0x02 followed by zeros only.
        guard let delimiter = padded.lastIndex(where: { $0 != 0 }), padded[delimiter] == 2 else { return nil }
        return Data(padded[padded.startIndex..<delimiter])
    }

    private static func hmac(key: Data, data: Data) -> Data {
        Data(HMAC<SHA256>.authenticationCode(for: data, using: SymmetricKey(data: key)))
    }
}
