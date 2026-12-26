import CryptoKit
import XCTest

/// ADR 0050 A3, A7: what the extension checks before it shows a decrypted message, the base64 of `e`, the keys as one keychain value and the replacement by tag.
final class PushMessageTests: XCTestCase {
    private func parse(_ json: String) -> PushMessage? { PushMessage.parse(Data(json.utf8)) }

    func testAMessageWithATitleAndABodyIsShown() {
        XCTAssertEqual(
            parse(#"{"type":"weighIn","title":"Wegen?","body":"Even op de weegschaal.","url":"/gewicht","tag":"weighIn","actions":[{"action":"x","title":"y"}],"activityId":5}"#),
            PushMessage(title: "Wegen?", body: "Even op de weegschaal.", url: "/gewicht", tag: "weighIn")
        )
    }

    func testTitleAndBodyAreCountedInCharactersAndTheLimitsAre200And500() {
        let title200 = String(repeating: "é", count: 200)
        let body500 = String(repeating: "😀", count: 500)
        XCTAssertNotNil(parse(#"{"title":"\#(title200)","body":"\#(body500)"}"#), "exactly at the limits, in characters and not bytes")
        XCTAssertNil(parse(#"{"title":"\#(title200)x","body":"b"}"#), "201 in the title")
        XCTAssertNil(parse(#"{"title":"t","body":"\#(body500)x"}"#), "501 in the body")
        XCTAssertEqual(PushMessage.maxTitle, 200)
        XCTAssertEqual(PushMessage.maxBody, 500)
    }

    func testAMissingOrNotTextTitleOrBodyIsNil() {
        for json in [
            #"{"body":"b"}"#, #"{"title":"t"}"#, #"{}"#,
            #"{"title":1,"body":"b"}"#, #"{"title":"t","body":2}"#, #"{"title":true,"body":"b"}"#, #"{"title":null,"body":"b"}"#,
            #"{"title":["t"],"body":"b"}"#, #"{"title":"t","body":{"a":1}}"#, #"{"title":"","body":"b"}"#, #"{"title":"t","body":""}"#,
            #"["title","body"]"#, #""just text""#, "not json", "", #"{"title":"t","body":"b""#,
        ] {
            XCTAssertNil(parse(json), json)
        }
        XCTAssertNil(PushMessage.parse(Data([0xFF, 0xFE, 0x00])))
    }

    func testAnUnlistedUrlIsDroppedButTheMessageStays() {
        for url in ["https://example.com", "/unknown", "/settings/../x", "/workouts/abc", "javascript:alert(1)", ""] {
            let message = parse(#"{"title":"t","body":"b","url":"\#(url)"}"#)
            XCTAssertEqual(message?.title, "t", url)
            XCTAssertNil(message?.url, url)
        }
        XCTAssertNil(parse(#"{"title":"t","body":"b","url":5}"#)?.url)
        XCTAssertNil(parse(#"{"title":"t","body":"b"}"#)?.url)
    }

    func testATagThatIsNotShortTextIsDropped() {
        XCTAssertEqual(parse(#"{"title":"t","body":"b","tag":"workout"}"#)?.tag, "workout")
        XCTAssertNil(parse(#"{"title":"t","body":"b","tag":7}"#)?.tag)
        XCTAssertNil(parse(#"{"title":"t","body":"b","tag":""}"#)?.tag)
        XCTAssertNil(parse(#"{"title":"t","body":"b","tag":"\#(String(repeating: "a", count: 65))"}"#)?.tag)
        XCTAssertEqual(parse(#"{"title":"t","body":"b","tag":"\#(String(repeating: "a", count: 64))"}"#)?.tag?.count, 64)
    }

    func testBase64ThatIsNotBase64IsNil() throws {
        let keys = PushFixture.rfcKeys()
        let good = try PushFixture.serverFixtureBase64()
        XCTAssertNotNil(PushMessage.open(base64: good, keys: keys))
        for text in ["", "!!!!", "abc$def", " " + good, good + "\n", String(good.dropLast()) + "*", "a", "ab=cd", "====", String(good.prefix(11))] {
            XCTAssertNil(PushMessage.open(base64: text, keys: keys), text)
        }
        XCTAssertNil(PushBase64.decode("abcde"), "a length of 1 mod 4")
    }

    func testBase64AcceptsBothAlphabetsWithAndWithoutPadding() {
        let bytes = Data([0xFB, 0xFF, 0xFE, 0x01])
        for text in ["+//+AQ==", "+__-AQ==", "+//+AQ", "-__-AQ"] {
            XCTAssertEqual(PushBase64.decode(text).map { Array($0) }, [0xFB, 0xFF, 0xFE, 0x01], text)
        }
        XCTAssertEqual(PushBase64.urlEncode(bytes), "-__-AQ")
    }

    func testADeviceTokenIsLowerCaseHex() {
        XCTAssertEqual(PushHex.string(Data([0x00, 0x0A, 0xAB, 0xFF, 0x10])), "000aabff10")
        XCTAssertEqual(PushHex.string(Data()), "")
        XCTAssertEqual(PushHex.string(Data(repeating: 0xAB, count: 32)), String(repeating: "ab", count: 32))
    }

    func testTheKeysAreOneBlobOf48BytesAndComeBackIdentical() throws {
        let made = PushKeyMaterial.make()
        XCTAssertEqual(made.blob.count, 48)
        let back = try XCTUnwrap(PushKeyMaterial.from(blob: made.blob))
        XCTAssertEqual(back.p256dh, made.p256dh)
        XCTAssertEqual(back.authText, made.authText)
        XCTAssertEqual(PushBase64.decode(made.p256dh)?.count, 65, "the uncompressed point")
        XCTAssertEqual(PushBase64.decode(made.authText)?.count, 16)
        XCTAssertNotEqual(PushKeyMaterial.make().p256dh, made.p256dh, "a new pair every time")
        XCTAssertNotEqual(PushKeyMaterial.make().authText, made.authText)
        for bad in [Data(), made.blob.dropLast(), made.blob + Data([0]), Data(count: 48)] {
            XCTAssertNil(PushKeyMaterial.from(blob: bad))
        }
    }

    func testTheRfcPhoneGivesTheRfcPublicKey() {
        XCTAssertEqual(PushFixture.rfcKeys().p256dh, "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4")
        XCTAssertEqual(PushFixture.rfcKeys().authText, PushFixture.authSecret)
    }

    func testTheKeychainGroupComesFromInfoPlistAndNeverFromAnUnfilledText() {
        XCTAssertEqual(PushKeychain.group(in: ["OpenCoachPushGroup": "TEAM1.com.example.push"]), "TEAM1.com.example.push")
        XCTAssertNil(PushKeychain.group(in: ["OpenCoachPushGroup": "$(AppIdentifierPrefix)com.example.push"]))
        XCTAssertNil(PushKeychain.group(in: ["OpenCoachPushGroup": ""]))
        XCTAssertNil(PushKeychain.group(in: [:]))
        XCTAssertNil(PushKeychain.group(in: nil))
        XCTAssertNil(PushKeychain.group(in: ["OpenCoachPushGroup": 5]))
    }

    func testANewerNotificationOfATypeReplacesTheDeliveredOnesWithTheSameTag() {
        let delivered: [(id: String, tag: String?)] = [("a", "workout"), ("b", "weighIn"), ("c", "workout"), ("d", nil), ("e", "test")]
        XCTAssertEqual(PushReplace.identifiers(delivered: delivered, tag: "workout"), ["a", "c"])
        XCTAssertEqual(PushReplace.identifiers(delivered: delivered, tag: "test"), ["e"])
        XCTAssertEqual(PushReplace.identifiers(delivered: delivered, tag: "none"), [])
        XCTAssertEqual(PushReplace.identifiers(delivered: delivered, tag: nil), [], "no tag replaces nothing, the untagged ones included")
        XCTAssertEqual(PushReplace.identifiers(delivered: [], tag: "workout"), [])
    }
}
