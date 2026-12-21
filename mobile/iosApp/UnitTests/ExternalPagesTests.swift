import XCTest

/// Which pages the "safari" route opens (`OpenCoach/ShellModel.swift`, `ExternalPages`). The URLs are the Kotlin constants
/// `GARMIN_TOKEN_URL` and `PERPLEXITY_CONSOLE_URL`: a link whose host is missing here does nothing when tapped.
final class ExternalPagesTests: XCTestCase {
    func testTheKeyPagesOpen() {
        for page in ["https://connect.garmin.com/app/settings/personalApiToken", "https://console.perplexity.ai"] {
            XCTAssertEqual(ExternalPages.url(page)?.absoluteString, page)
        }
    }

    func testAnythingElseDoesNotOpen() {
        for page in [
            "http://console.perplexity.ai", "https://console.perplexity.ai.example.com", "https://example.com/console.perplexity.ai",
            "https://console.perplexity.ai@example.com", "https://example.com", "",
            // R48.6.5: a backslash (URL(string:) turns it into userinfo) never makes another host pass, in either direction
            "https://console.perplexity.ai\\@example.com", "https://example.com\\@console.perplexity.ai", "https://user@console.perplexity.ai",
        ] {
            XCTAssertNil(ExternalPages.url(page), page)
        }
    }
}
