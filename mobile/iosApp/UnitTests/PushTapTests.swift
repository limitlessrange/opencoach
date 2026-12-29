import Combine
import XCTest

/// ADR 0050 A6: when a tap on a notification may open its page (`PushTapRules`, ShellModel.swift), what Kotlin's answer means (`PushTapPage`), and the inbox
/// the app delegate puts the tap in (`PushTapInbox`).
final class PushTapTests: XCTestCase {
    func testWhileTheLoginCheckRunsTheTapWaits() {
        XCTAssertEqual(PushTapRules.step(auth: "checking", onboarding: false, sheetBusy: false, dirty: false), .wait)
        XCTAssertEqual(PushTapRules.step(auth: "checking", onboarding: false, sheetBusy: true, dirty: true), .wait)
    }

    func testWithoutALoginTheTapIsDropped() {
        for auth in ["login", "mustchange", "", "anything"] {
            XCTAssertEqual(PushTapRules.step(auth: auth, onboarding: false, sheetBusy: false, dirty: false), .drop, auth)
        }
    }

    func testWhenReadyTheTapOpensAtOnce() {
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: false, dirty: false), .open)
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: false, dirty: true), .open, "a dirty flag without a sheet is stale")
    }

    func testTheFirstRunFlowMakesTheTapWait() {
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: true, sheetBusy: false, dirty: false), .wait)
    }

    func testACleanSheetGoesFirstAndAFormWithEditsAsksFirst() {
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: false), .openAfterSheet)
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: true), .askFirst)
    }

    // MARK: - S1: a form that is saving, the question's words and clean-up

    func testWhileAFormIsSavingTheTapWaitsAndWhenItEndsItGoesOn() {
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: true, saving: true), .wait, "also with edits")
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: false, saving: true), .wait)
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: true, saving: false), .askFirst, "saving over: asked again by the same rules")
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: false, saving: false), .openAfterSheet)
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: false, dirty: true, saving: true), .open, "no sheet: nothing is saving here")
    }

    func testTheQuestionUsesTheFormsOwnWords() {
        let plain = PushAsk(url: "/gewicht", codes: false)
        XCTAssertEqual([plain.titleKey, plain.discardKey, plain.stayKey], ["formDiscardTitle", "formDiscard", "formKeepEditing"])
        let codes = PushAsk(url: "/gewicht", codes: true)
        XCTAssertEqual([codes.titleKey, codes.discardKey, codes.stayKey], ["secondCodesLeave", "secondCodesDone", "secondCodesStay"])
    }

    func testTheRecoveryCodesAreOnScreenOnlyOnTweedeStapWhileItIsHeld() {
        XCTAssertTrue(PushTapRules.codesOnScreen(sheetTop: "settings-second-step", dirty: true))
        XCTAssertFalse(PushTapRules.codesOnScreen(sheetTop: "settings-second-step", dirty: false))
        XCTAssertFalse(PushTapRules.codesOnScreen(sheetTop: "settings-coach-edit", dirty: true))
        XCTAssertFalse(PushTapRules.codesOnScreen(sheetTop: nil, dirty: true))
    }

    func testGooiWegOverTheProfileFormInSettingsCancelsItLikeItsOwnAnnuleren() {
        let path = [Route(key: "settings-coach", arg: ""), Route(key: "settings-coach-edit", arg: "")]
        XCTAssertTrue(PushTapRules.cancelsCoachForm(path: path))
        XCTAssertFalse(PushTapRules.cancelsCoachForm(path: [Route(key: "settings-coach", arg: "")]), "a saved form left the path")
        XCTAssertFalse(PushTapRules.cancelsCoachForm(path: []))
    }

    // MARK: - S2: the question cannot stay behind

    func testAQuestionThatStandsWhenTheSheetGoesIsClearedAndItsTapGoesOn() {
        var ask: PushAsk? = PushAsk(url: "/verloop", codes: false)
        XCTAssertEqual(PushAsk.take(&ask), "/verloop")
        XCTAssertNil(ask)
        XCTAssertNil(PushAsk.take(&ask), "nothing to take the second time")
    }

    // MARK: - S3: the tap stays, the rules ask again, a newer tap wins

    private func tap(_ url: String, at seconds: TimeInterval = 0) -> PushTapInbox.Tap {
        PushTapInbox.Tap(url: url, at: Date(timeIntervalSince1970: 1_000_000 + seconds))
    }

    func testTheAskingOfKotlinKeepsItsStartAndGivesUpAfterTheWaitSeconds() {
        let t = tap("/energie")
        let start = Date(timeIntervalSince1970: 2_000_000)
        let first = PushTapRules.round(nil, tap: t, now: start, screen: "today|0|false")
        XCTAssertFalse(first.giveUp)
        let later = PushTapRules.round(first.asking, tap: t, now: start.addingTimeInterval(PushTapRules.waitSeconds - 0.5), screen: "today|0|false")
        XCTAssertFalse(later.giveUp)
        XCTAssertEqual(later.asking.since, start, "the wait counts from the first round, not from the tap's arrival")
        let over = PushTapRules.round(first.asking, tap: t, now: start.addingTimeInterval(PushTapRules.waitSeconds), screen: "today|0|false")
        XCTAssertTrue(over.giveUp)
    }

    func testANewerTapBeginsItsOwnAskingAndNeverInheritsTheOldOnesTime() {
        let start = Date(timeIntervalSince1970: 2_000_000)
        let old = PushTapRules.round(nil, tap: tap("/energie"), now: start, screen: "today|0|false")
        let newer = tap("/gewicht", at: 5)
        let round = PushTapRules.round(old.asking, tap: newer, now: start.addingTimeInterval(PushTapRules.waitSeconds + 1), screen: "today|0|false")
        XCTAssertFalse(round.giveUp, "the newer tap has not waited yet")
        XCTAssertEqual(round.asking.tap, newer)
        XCTAssertEqual(round.asking.since, start.addingTimeInterval(PushTapRules.waitSeconds + 1))
        XCTAssertFalse(PushTapRules.wentElsewhere(old.asking, tap: newer, screen: "days|0|false"), "a newer tap is not 'elsewhere'")
    }

    func testAPersonWhoMovedWhileTheTapWaitedIsLeftAlone() {
        let t = tap("/energie")
        let asking = PushTapRules.round(nil, tap: t, now: Date(), screen: PushTapRules.screen(tab: .today, depths: [0, 0, 0, 0, 0, 0], sheetBusy: false)).asking
        XCTAssertFalse(PushTapRules.wentElsewhere(asking, tap: t, screen: PushTapRules.screen(tab: .today, depths: [0, 0, 0, 0, 0, 0], sheetBusy: false)))
        XCTAssertTrue(PushTapRules.wentElsewhere(asking, tap: t, screen: PushTapRules.screen(tab: .food, depths: [0, 0, 0, 0, 0, 0], sheetBusy: false)), "another tab")
        XCTAssertTrue(PushTapRules.wentElsewhere(asking, tap: t, screen: PushTapRules.screen(tab: .today, depths: [1, 0, 0, 0, 0, 0], sheetBusy: false)), "a page pushed")
        XCTAssertTrue(PushTapRules.wentElsewhere(asking, tap: t, screen: PushTapRules.screen(tab: .today, depths: [0, 0, 0, 0, 0, 0], sheetBusy: true)), "a sheet opened")
        XCTAssertFalse(PushTapRules.wentElsewhere(nil, tap: t, screen: "anything"), "no asking yet: nothing to compare")
    }

    func testACommandAfterTheSheetPutsBackOnlyATapThatIsMissing() {
        XCTAssertEqual(PushTapRules.resume(current: nil, url: "/gewicht"), "/gewicht", "Gooi weg took it out of the inbox")
        XCTAssertNil(PushTapRules.resume(current: tap("/verloop"), url: "/gewicht"), "a newer tap waits there: it wins")
    }

    // MARK: - S4: the page already open

    func testTheSettingsPageOverTheOpenSettingsSheetDoesNothing() {
        for dirty in [false, true] {
            for saving in [false, true] {
                XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: dirty, saving: saving, settingsUp: true, url: "/settings"), .ignore, "dirty \(dirty) saving \(saving)")
            }
        }
    }

    func testAnotherPageOverTheSettingsSheetStillFollowsTheRules() {
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: false, settingsUp: true, url: "/gewicht"), .openAfterSheet)
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: true, settingsUp: true, url: "/gewicht"), .askFirst)
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: true, dirty: false, settingsUp: false, url: "/settings"), .openAfterSheet, "another sheet is up, not Settings")
        XCTAssertEqual(PushTapRules.step(auth: "ready", onboarding: false, sheetBusy: false, dirty: false, settingsUp: false, url: "/settings"), .open)
    }

    // MARK: - N3 and N4: the tap's page wins from the landing tab

    func testAfterTheFirstRunFlowAWaitingTapWinsFromTheLandingTab() {
        XCTAssertNil(OnboardingFlow.landing("coach", tapWaiting: true))
        XCTAssertNil(OnboardingFlow.landing("", tapWaiting: true))
        XCTAssertEqual(OnboardingFlow.landing("coach", tapWaiting: false), .coach)
        XCTAssertEqual(OnboardingFlow.landing("", tapWaiting: false), .today)
    }

    func testTheStartScreenEnergieNeverTakesAwayThePageOfATap() {
        XCTAssertTrue(LaunchTabRules.switchesToEnergy(tab: .today, sheetUp: false, todayPathEmpty: true, tapHandled: false))
        XCTAssertFalse(LaunchTabRules.switchesToEnergy(tab: .today, sheetUp: false, todayPathEmpty: true, tapHandled: true))
        XCTAssertFalse(LaunchTabRules.switchesToEnergy(tab: .days, sheetUp: false, todayPathEmpty: true, tapHandled: false), "the person is elsewhere")
        XCTAssertFalse(LaunchTabRules.switchesToEnergy(tab: .today, sheetUp: true, todayPathEmpty: true, tapHandled: false))
        XCTAssertFalse(LaunchTabRules.switchesToEnergy(tab: .today, sheetUp: false, todayPathEmpty: false, tapHandled: false))
    }

    func testTheTapWaitsForTheFunctionsLessLongThanItLives() {
        XCTAssertLessThan(PushTapRules.waitSeconds, PushTapInbox.lifetime)
    }

    func testKotlinsAnswerIsAPage() {
        XCTAssertEqual(PushTapPage(token: "weight"), .weight)
        XCTAssertEqual(PushTapPage(token: "journal:body"), .dagboekBody)
        XCTAssertEqual(PushTapPage(token: "settings"), .settings)
        XCTAssertEqual(PushTapPage(token: "energy"), .energy)
        XCTAssertEqual(PushTapPage(token: "energy:check"), .energyCheck)
        XCTAssertEqual(PushTapPage(token: "workouts"), .workouts)
        XCTAssertEqual(PushTapPage(token: "days"), .verloop)
        XCTAssertEqual(PushTapPage(token: "workout:123"), .workout(123))
        XCTAssertEqual(PushTapPage(token: "wait"), .wait)
        XCTAssertEqual(PushTapPage(token: "today"), .today)
    }

    func testAnAnswerThisAppDoesNotKnowIsVandaag() {
        for token in ["", "unknown", "workout:", "workout:abc", "workout:-", "workout:1x", "Weight", "journal", "workout"] {
            XCTAssertEqual(PushTapPage(token: token), .today, token)
        }
    }

    // MARK: - the inbox

    private final class Time {
        var now = Date(timeIntervalSince1970: 1_000_000)
    }

    func testATapStaysUntilItIsFinishedAndANewerOneReplacesIt() throws {
        let time = Time()
        let inbox = PushTapInbox(now: { time.now })
        XCTAssertNil(inbox.current())
        inbox.offer("/gewicht")
        XCTAssertEqual(inbox.current()?.url, "/gewicht")
        let first = try XCTUnwrap(inbox.current())
        inbox.offer("/verloop")
        inbox.finish(first)
        XCTAssertEqual(inbox.current()?.url, "/verloop", "finishing the old tap does not drop the newer one")
        inbox.finish(try XCTUnwrap(inbox.current()))
        XCTAssertNil(inbox.current())
    }

    func testATapFromAnotherThreadArrivesOnTheMainQueue() {
        let inbox = PushTapInbox()
        let delivered = expectation(description: "pending changed")
        var onMain: [Bool] = []
        let watch = inbox.$pending.dropFirst().sink { tap in
            onMain.append(Thread.isMainThread)
            if tap != nil { delivered.fulfill() }
        }
        DispatchQueue.global().async { inbox.offer("/gewicht") }
        wait(for: [delivered], timeout: 5)
        XCTAssertEqual(onMain, [true], "the observer of `pending` hears it on the main queue only")
        XCTAssertEqual(inbox.current()?.url, "/gewicht")
        watch.cancel()
    }

    func testATapWithoutAUrlIsKeptAsEmptyAndOpensVandaag() {
        let inbox = PushTapInbox()
        inbox.offer(nil)
        XCTAssertEqual(inbox.current()?.url, "")
    }

    func testATapNobodyTookIsDroppedAfterItsLifetime() {
        let time = Time()
        let inbox = PushTapInbox(now: { time.now })
        inbox.offer("/energie")
        time.now = time.now.addingTimeInterval(PushTapInbox.lifetime - 1)
        XCTAssertNotNil(inbox.current())
        time.now = time.now.addingTimeInterval(2)
        XCTAssertNil(inbox.current())
        XCTAssertNil(inbox.pending, "and it is gone, not just hidden")
    }
}
