import XCTest

/// #90 (p1-app-rulings): the one condition that moves the domain switcher from the navigation bar into the page (`OpenCoach/ShellModel.swift`).
final class DomainSwitcherTests: XCTestCase {
    func testAnIPadWithNormalTextKeepsTheNativePicker() {
        XCTAssertFalse(DomainSwitcher.inPage(compact: false, accessibilitySize: false, largeText: false))
    }

    func testAPhoneHasTheSwitcherInThePage() {
        XCTAssertTrue(DomainSwitcher.inPage(compact: true, accessibilitySize: false, largeText: false))
    }

    func testAnAccessibilitySizeMovesItIntoThePageOnAnIPadToo() {
        XCTAssertTrue(DomainSwitcher.inPage(compact: false, accessibilitySize: true, largeText: false))
    }

    func testTheLargeTextSwitchMovesItIntoThePageOnAnIPadToo() {
        XCTAssertTrue(DomainSwitcher.inPage(compact: false, accessibilitySize: false, largeText: true))
    }
}
