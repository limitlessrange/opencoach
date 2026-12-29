import XCTest

/// ADR 0050 A6: the urls that may reach a tap. The same list stands in Kotlin (`PushTaps.URLS`, `PushTapsTest`). `testEveryUrlPushWordsCanProduceIsOnTheList` reads the
/// backend's `PushWords.kt`: a new url there fails this test and its Kotlin twin `PushUrlsDriftTest` (the fix: add it to both lists and the page mapping, or decide
/// that the app opens Vandaag for it). It fails, never skips, when the file is missing.
final class PushUrlsTests: XCTestCase {
    private let everyListedUrl = ["/gewicht", "/body", "/settings", "/energie", "/energie?check=1", "/workouts", "/verloop", "/workouts/123", "/workouts/123?feel=1", "/workouts/0", "/workouts/7?feel=1"]

    func testEveryUrlOfTheListPasses() {
        for url in everyListedUrl { XCTAssertEqual(PushUrls.allowed(url), url) }
        XCTAssertEqual(PushUrls.plain, ["/gewicht", "/body", "/settings", "/energie", "/energie?check=1", "/workouts", "/verloop"], "the same order and words as Kotlin's PushTaps.URLS")
    }

    func testLookalikesAndMadeUpUrlsDoNotPass() {
        let lookalikes = [
            "https://opencoach.nl/gewicht", "http://example.com", "javascript:alert(1)", "opencoach://settings", "//gewicht",
            "/settings/../x", "/settings/", "/gewicht/", "/gewicht?x=1", "/gewicht#a", " /gewicht", "/gewicht ", "/GEWICHT", "/Settings",
            "/workouts/1?feel=1&x=2", "/workouts/1?feel=2", "/workouts/1?feel=1?feel=1", "/workouts/abc", "/workouts/", "/workouts/?feel=1",
            "/workouts/-1", "/workouts/+1", "/workouts/1.5", "/workouts/1/2", "/workouts/1 ", "/workouts/\u{FF11}\u{FF12}", "/workouts/\u{0661}",
            "/workouts/1234567890123456789", "/workouts?feel=1", "/workoutsx", "/energie?check=2", "/energie?check=1&x=1", "/energie?check=", "/unknown", "gewicht", "", "/",
        ]
        for url in lookalikes { XCTAssertNil(PushUrls.allowed(url), url) }
        XCTAssertNil(PushUrls.allowed(nil))
    }

    func testEveryUrlPushWordsCanProduceIsOnTheList() throws {
        // mobile/iosApp/UnitTests/PushUrlsTests.swift -> the repository root is four folders up.
        let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let file = root.appendingPathComponent("backend/core/src/main/kotlin/dev/opencoach/core/notify/PushWords.kt")
        let source = try String(contentsOf: file, encoding: .utf8)
        // A string that starts with a slash and a letter (a comment's `"training"/"workout"` has a lone slash between two strings).
        let literal = try NSRegularExpression(pattern: "\"(/[a-z][^\"]*)\"")
        let range = NSRange(source.startIndex..., in: source)
        var produced = Set<String>()
        for match in literal.matches(in: source, range: range) {
            if let r = Range(match.range(at: 1), in: source) { produced.insert(source[r].replacingOccurrences(of: "${single.id}", with: "1")) }
        }
        XCTAssertGreaterThanOrEqual(produced.count, 7, "found only \(produced)")
        for url in produced { XCTAssertEqual(PushUrls.allowed(url), url, "not on the list: \(url)") }
        XCTAssertEqual(produced, Set(PushUrls.plain + ["/workouts/1?feel=1"]), "a url the list does not know, or one that is no longer sent")
    }
}
