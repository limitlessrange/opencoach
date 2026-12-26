import XCTest

/// Which pages the "safari" route opens (`OpenCoach/ShellModel.swift`, `ExternalPages`). The URLs are the Kotlin constants
/// `GARMIN_TOKEN_URL`, `PERPLEXITY_CONSOLE_URL` and the five `SECURITY_GUIDE_*_URL` (ADR 0046 section 5): a link whose host is missing here does nothing when tapped.
final class ExternalPagesTests: XCTestCase {
    func testTheKeyPagesOpen() {
        for page in ["https://connect.garmin.com/app/settings/personalApiToken", "https://console.perplexity.ai"] {
            XCTAssertEqual(ExternalPages.url(page)?.absoluteString, page)
        }
    }

    func testTheSecurityGuidesOpen() {
        let readme = "https://github.com/limitlessrange/opencoach/blob/main/deploy/README.md"
        for anchor in ["#encrypt-the-servers-disk", "#one-time-setup", "#the-apps-rights-in-the-database", "#backups", "#day-to-day"] {
            XCTAssertEqual(ExternalPages.url(readme + anchor)?.absoluteString, readme + anchor)
        }
        XCTAssertNil(ExternalPages.url("http://github.com/limitlessrange/opencoach"), "https only")
        XCTAssertNil(ExternalPages.url("https://github.com.example.com/limitlessrange/opencoach"))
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
