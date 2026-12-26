import XCTest

/// ADR 0032 section 12 (7, 8): the shell's rules for a screenshot (`OpenCoach/ShellModel.swift`, `ScreenshotRules`) as logic tests.
final class ScreenshotRulesTests: XCTestCase {
    private let tabTop = Route(key: "workout", arg: "42")
    private let feedback = Route(key: "settings-feedback", arg: "")

    func testNoSheetTheTopOfTheTabIsTheScreen() {
        XCTAssertEqual(ScreenshotRules.screen(sheet: nil, sheetBusy: false, sheetTop: nil, tabTop: tabTop), tabTop)
    }

    func testTheEntryEditorSheetIsIgnored() {
        XCTAssertNil(ScreenshotRules.screen(sheet: .foodEdit("7"), sheetBusy: true, sheetTop: nil, tabTop: tabTop))
    }

    func testTheSaveMealSheetIsIgnored() {
        XCTAssertNil(ScreenshotRules.screen(sheet: .mealSave("2026-12-01"), sheetBusy: true, sheetTop: nil, tabTop: tabTop))
        XCTAssertNil(ScreenshotRules.screen(sheet: .mealSave("2026-12-01"), sheetBusy: true, sheetTop: Route(key: "food-meal-save", arg: ""), tabTop: tabTop))
    }

    func testTheOptInSheetIsIgnored() {
        XCTAssertNil(ScreenshotRules.screen(sheet: .optIn, sheetBusy: true, sheetTop: nil, tabTop: tabTop))
    }

    func testASheetThatIsClosingIsIgnored() {
        XCTAssertNil(ScreenshotRules.screen(sheet: nil, sheetBusy: true, sheetTop: Route(key: "settings-coach", arg: ""), tabTop: tabTop))
    }

    func testTheTopOfTheSheetStackIsThePageElseTheSheetRoot() {
        let page = Route(key: "settings-coach", arg: "")
        XCTAssertEqual(ScreenshotRules.screen(sheet: .settings(""), sheetBusy: true, sheetTop: page, tabTop: tabTop), page)
        XCTAssertEqual(ScreenshotRules.screen(sheet: .settings(""), sheetBusy: true, sheetTop: nil, tabTop: tabTop)?.key, "settings")
        XCTAssertEqual(ScreenshotRules.screen(sheet: .foodAdd("2026-12-01"), sheetBusy: true, sheetTop: nil, tabTop: tabTop)?.key, "food-add")
        let form = Route(key: "settings-weight", arg: "")
        XCTAssertEqual(ScreenshotRules.screen(sheet: .form(form), sheetBusy: true, sheetTop: nil, tabTop: tabTop), form)
    }

    func testTheFeedbackFormOnTopDoesNotCount() {
        XCTAssertFalse(ScreenshotRules.counts(appActive: true, onboarding: false, screen: feedback))
    }

    func testTheSecondStepPageNeverCountsAndOtherSettingsPagesStillDo() {
        // ADR 0032 section 12 (#47): a page that shows a secret never offers its screenshot.
        let secret = Route(key: "settings-second-step", arg: "")
        XCTAssertFalse(ScreenshotRules.counts(appActive: true, onboarding: false, screen: secret))
        XCTAssertTrue(ScreenshotRules.counts(appActive: true, onboarding: false, screen: Route(key: "settings-devices", arg: "")))
        XCTAssertTrue(ScreenshotRules.counts(appActive: true, onboarding: false, screen: Route(key: "settings-account", arg: "")))
        // the page on top of the settings sheet is the screen a screenshot would show
        let top = ScreenshotRules.screen(sheet: .settings(""), sheetBusy: true, sheetTop: secret, tabTop: tabTop)
        XCTAssertFalse(ScreenshotRules.counts(appActive: true, onboarding: false, screen: top))
    }

    func testAnOrdinaryScreenCountsOnlyWhileActiveAndPastOnboarding() {
        XCTAssertTrue(ScreenshotRules.counts(appActive: true, onboarding: false, screen: tabTop))
        XCTAssertFalse(ScreenshotRules.counts(appActive: false, onboarding: false, screen: tabTop))
        XCTAssertFalse(ScreenshotRules.counts(appActive: true, onboarding: true, screen: tabTop))
        XCTAssertFalse(ScreenshotRules.counts(appActive: true, onboarding: false, screen: nil))
    }

    func testClosingASheetThatHeldTheFeedbackFormLeavesTheForm() {
        XCTAssertTrue(ScreenshotRules.closingLeavesFeedbackForm(closed: .settings("feedback"), path: [feedback]))
        XCTAssertTrue(ScreenshotRules.closingLeavesFeedbackForm(closed: .foodAdd("2026-12-01"), path: [Route(key: "food-own", arg: ""), feedback]))
        XCTAssertTrue(ScreenshotRules.closingLeavesFeedbackForm(closed: .form(feedback), path: []))
        XCTAssertFalse(ScreenshotRules.closingLeavesFeedbackForm(closed: .settings(""), path: [Route(key: "settings-coach", arg: "")]))
    }

    func testADirtyFeedbackFormBlocksTheSwipe() {
        XCTAssertTrue(ScreenshotRules.blocksSwipe(formDirty: true, sheetTop: feedback))
        XCTAssertFalse(ScreenshotRules.blocksSwipe(formDirty: false, sheetTop: feedback))
        XCTAssertFalse(ScreenshotRules.blocksSwipe(formDirty: true, sheetTop: tabTop))
    }
}
