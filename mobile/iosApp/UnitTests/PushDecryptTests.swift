import CryptoKit
import XCTest

/// ADR 0050 A7: the extension's decrypting (`PushCore/PushDecrypt.swift`) against the RFC 8291 Appendix A vector, a body in the server's shape padded to 2048,
/// and every way a body can be wrong: each is nil, never a crash.
final class PushDecryptTests: XCTestCase {
    private let rfc = PushFixture.rfcKeys()

    private func open(_ body: Data, keys: PushKeyMaterial? = nil) -> Data? {
        let k = keys ?? rfc
        return WebPushDecrypt.open(body, privateKey: k.privateKey, authSecret: k.auth)
    }

    func testTheRfc8291AppendixAVectorOpens() throws {
        let body = PushFixture.data(PushFixture.section5Body)
        XCTAssertEqual(body.count, 144)
        let plain = try XCTUnwrap(open(body))
        XCTAssertEqual(String(data: plain, encoding: .utf8), PushFixture.watermelon)
    }

    func testABodyPaddedTo2048AsTheServerMakesItOpens() throws {
        let body = PushFixture.data(try PushFixture.serverFixtureBase64())
        XCTAssertEqual(body.count, 86 + 2048 + 16, "the server's body size (ADR 0050 P2)")
        let plain = try XCTUnwrap(open(body))
        XCTAssertEqual(String(data: plain, encoding: .utf8), PushFixture.fixturePayload)
    }

    func testTheWholeWayFromTheBase64OfTheAppleMessageGivesTheMessage() throws {
        let message = try XCTUnwrap(PushMessage.open(base64: try PushFixture.serverFixtureBase64(), keys: rfc))
        XCTAssertEqual(message, PushMessage(title: "Training binnen", body: "Hoe ging het?", url: "/workouts/7?feel=1", tag: "workout"))
    }

    func testABodyMadeHereRoundTripsAtEveryLengthIncludingTheLongestMessage() throws {
        let phone = PushKeyMaterial.make()
        for length in [0, 1, 100, 1000, 2047] {
            let message = Data(repeating: 0x61, count: length)
            let body = PushFixture.body(record: PushFixture.padded(message), for: phone.privateKey.publicKey, auth: phone.auth)
            XCTAssertEqual(body.count, 2150)
            XCTAssertEqual(open(body, keys: phone), message, "length \(length)")
        }
    }

    func testAnotherPhonesKeyOrSecretIsNil() throws {
        let body = PushFixture.data(PushFixture.section5Body)
        XCTAssertNil(open(body, keys: PushKeyMaterial.make()))
        XCTAssertNil(open(body, keys: PushKeyMaterial(privateKey: rfc.privateKey, auth: Data(count: 16))))
        XCTAssertNil(open(body, keys: PushKeyMaterial(privateKey: rfc.privateKey, auth: rfc.auth.dropLast())), "a secret of 15 bytes")
        XCTAssertNil(open(body, keys: PushKeyMaterial(privateKey: rfc.privateKey, auth: Data())))
    }

    func testACutBodyIsNilAtEveryLength() {
        let body = PushFixture.data(PushFixture.section5Body)
        for length in 0..<body.count {
            XCTAssertNil(open(body.prefix(length)), "cut to \(length)")
        }
        XCTAssertNotNil(open(body))
    }

    func testEveryChangedByteIsNilExceptTheRecordSize() {
        let body = PushFixture.data(PushFixture.section5Body)
        for index in 0..<body.count where !(16...19).contains(index) {
            var changed = body
            changed[index] ^= 0x01
            XCTAssertNil(open(changed), "byte \(index) changed")
        }
    }

    func testARecordSizeShorterThanTheRecordIsNilAndOneThatStillFitsOpens() {
        let body = PushFixture.data(PushFixture.section5Body)
        for size: UInt32 in [0, 17, 57] {
            var changed = body
            changed.replaceSubrange(16..<20, with: [UInt8(size >> 24), UInt8((size >> 16) & 0xFF), UInt8((size >> 8) & 0xFF), UInt8(size & 0xFF)])
            XCTAssertNil(open(changed), "record size \(size)")
        }
        // rs is not part of the keys (RFC 8188): the record is 58 bytes, so 58 and more still open.
        var exact = body
        exact.replaceSubrange(16..<20, with: [0, 0, 0, 58])
        XCTAssertNotNil(open(exact))
    }

    func testTwoRecordsAreNil() {
        let body = PushFixture.data(PushFixture.section5Body)
        let record = body.suffix(58)
        var twice = body.prefix(86) + record + record
        twice.replaceSubrange(16..<20, with: [0, 0, 0, 58])
        XCTAssertNil(open(twice), "a second record behind one of 58 bytes")
        let phone = PushKeyMaterial.make()
        let first = PushFixture.body(record: PushFixture.padded(Data("x".utf8), to: 100), for: phone.privateKey.publicKey, auth: phone.auth, rs: 116)
        XCTAssertNil(open(first + Data(count: 116), keys: phone), "a whole second record after a first")
    }

    func testAHeaderWhoseKeyLengthIsNot65IsNil() {
        let body = PushFixture.data(PushFixture.section5Body)
        for length: UInt8 in [0, 1, 32, 64, 66, 255] {
            var changed = body
            changed[20] = length
            XCTAssertNil(open(changed), "key length \(length)")
        }
        let phone = PushKeyMaterial.make()
        let short = PushFixture.body(record: PushFixture.padded(Data("x".utf8)), for: phone.privateKey.publicKey, auth: phone.auth, idLength: 64)
        XCTAssertNil(open(short, keys: phone))
    }

    func testARecordWithoutTheFinalDelimiterIsNil() {
        let phone = PushKeyMaterial.make()
        let message = Data("hello".utf8)
        for record in [message + Data(count: 50), message + Data([1]) + Data(count: 50), message + Data([3]) + Data(count: 50), Data(count: 40), message] {
            let body = PushFixture.body(record: record, for: phone.privateKey.publicKey, auth: phone.auth)
            XCTAssertNil(open(body, keys: phone))
        }
        XCTAssertEqual(open(PushFixture.body(record: message + Data([2]), for: phone.privateKey.publicKey, auth: phone.auth), keys: phone), message, "the same body with its delimiter")
    }

    func testASenderKeyThatIsNotAPointOnTheCurveIsNil() {
        var body = PushFixture.data(PushFixture.section5Body)
        body.replaceSubrange(21..<86, with: Data(repeating: 0x04, count: 65))
        XCTAssertNil(open(body))
        XCTAssertNil(open(Data(repeating: 0, count: 200)))
    }
}
