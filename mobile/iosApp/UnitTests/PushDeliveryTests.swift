import UserNotifications
import XCTest

/// ADR 0050 A7: the extension answers ONCE (`OneAnswer`) and shows exactly the checked title and body with only `url` and `tag` in `userInfo` (`PushShown`).
final class PushDeliveryTests: XCTestCase {
    private func original(_ title: String = "OpenCoach") -> UNNotificationContent {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = "Je hebt een nieuwe melding."
        content.userInfo = ["e": "ciphertext", "aps": ["alert": "x"]]
        return content
    }

    private func decrypted(_ title: String = "Gewicht") -> UNNotificationContent {
        let content = UNMutableNotificationContent()
        content.title = title
        return content
    }

    func testTheTimeLimitAfterTheCallbackChangesNothing() {
        let answer = OneAnswer()
        var given: [String] = []
        answer.start(original: original(), handler: { given.append($0.title) })
        answer.deliver(decrypted("klaar"))
        answer.deliverBest()
        XCTAssertEqual(given, ["klaar"])
    }

    func testTheCallbackAfterTheTimeLimitChangesNothing() {
        let answer = OneAnswer()
        var given: [String] = []
        answer.start(original: original(), handler: { given.append($0.title) })
        answer.deliverBest()
        answer.deliver(decrypted("te laat"))
        XCTAssertEqual(given, ["OpenCoach"], "the time limit gave Apple's own copy, nothing is given twice")
    }

    func testTheTimeLimitGivesTheDecryptedContentWhenItIsReady() {
        let answer = OneAnswer()
        var given: [String] = []
        answer.start(original: original(), handler: { given.append($0.title) })
        answer.best = decrypted("klaar")
        answer.deliverBest()
        answer.deliverBest()
        XCTAssertEqual(given, ["klaar"])
    }

    func testStartResetsEverythingOfAnEarlierNotification() {
        let answer = OneAnswer()
        var first: [String] = []
        var second: [String] = []
        answer.start(original: original("eerste"), handler: { first.append($0.title) })
        answer.best = decrypted("klaar van de eerste")
        answer.deliver(decrypted("antwoord"))
        answer.start(original: original("tweede"), handler: { second.append($0.title) })
        XCTAssertNil(answer.best, "the earlier ready content is gone")
        answer.deliverBest()
        XCTAssertEqual(second, ["tweede"], "Apple's copy of the new one, never the earlier decrypted one")
        XCTAssertEqual(first, ["antwoord"])
        answer.deliver(decrypted("nog een"))
        XCTAssertEqual(second, ["tweede"], "the new handler answered once")
    }

    func testNothingIsGivenBeforeStart() {
        let answer = OneAnswer()
        answer.deliverBest()
        answer.deliver(decrypted())
    }

    func testTheShownContentHasExactlyTheUrlAndTheTagInUserInfo() throws {
        let message = PushMessage(title: "Nieuwe training", body: "Hoe ging het?", url: "/workouts/12?feel=1", tag: "workout")
        let content = try XCTUnwrap(PushShown.content(original: original(), message: message))
        XCTAssertEqual(content.title, "Nieuwe training")
        XCTAssertEqual(content.body, "Hoe ging het?")
        XCTAssertEqual(Set(content.userInfo.keys.compactMap { $0 as? String }), ["url", "tag"], "the encrypted body and aps are dropped")
        XCTAssertEqual(content.userInfo["url"] as? String, "/workouts/12?feel=1")
        XCTAssertEqual(content.userInfo["tag"] as? String, "workout")
    }

    func testWithoutAUrlOrTagTheirKeysAreAbsentNotEmpty() throws {
        let noUrl = try XCTUnwrap(PushShown.content(original: original(), message: PushMessage(title: "a", body: "b", url: nil, tag: "t")))
        XCTAssertEqual(Set(noUrl.userInfo.keys.compactMap { $0 as? String }), ["tag"])
        let noTag = try XCTUnwrap(PushShown.content(original: original(), message: PushMessage(title: "a", body: "b", url: "/gewicht", tag: nil)))
        XCTAssertEqual(Set(noTag.userInfo.keys.compactMap { $0 as? String }), ["url"])
        let neither = try XCTUnwrap(PushShown.content(original: original(), message: PushMessage(title: "a", body: "b", url: nil, tag: nil)))
        XCTAssertTrue(neither.userInfo.isEmpty)
    }

    func testTheOriginalContentIsNotChanged() throws {
        let source = original()
        _ = PushShown.content(original: source, message: PushMessage(title: "a", body: "b", url: "/gewicht", tag: "t"))
        XCTAssertEqual(source.title, "OpenCoach")
        XCTAssertNotNil(source.userInfo["e"])
    }
}
