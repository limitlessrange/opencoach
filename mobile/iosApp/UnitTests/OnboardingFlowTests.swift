import XCTest

/// ADR 0033 section 9 (D94): the presentation logic of the first-run cover (`GarminCoach/ShellModel.swift`, `OnboardingFlow`) as logic tests.
final class OnboardingFlowTests: XCTestCase {
    func testWelkomIsTheRootAndEachLaterStepIsPushedInOrder() {
        XCTAssertEqual(OnboardingFlow.pushed(for: "welcome"), [])
        XCTAssertEqual(OnboardingFlow.pushed(for: "garmin"), ["garmin"])
        XCTAssertEqual(OnboardingFlow.pushed(for: "functions"), ["garmin", "functions"])
        XCTAssertEqual(OnboardingFlow.pushed(for: "coach"), ["garmin", "functions", "coach"])
    }

    func testAResumeOpensTheStackAtTheStoredStep() {
        for step in OnboardingFlow.steps {
            let stack = OnboardingFlow.stack(for: step, keeping: [])
            XCTAssertEqual(OnboardingFlow.step(of: stack), step, "the stack for \(step) shows \(step)")
        }
    }

    func testAnUnknownStepIsWelkom() {
        XCTAssertEqual(OnboardingFlow.known("later"), "welcome")
        XCTAssertEqual(OnboardingFlow.pushed(for: "nonsense"), [])
        XCTAssertEqual(OnboardingFlow.step(of: []), "welcome")
    }

    func testANativeBackIsAPopAndAStoreMoveIsNot() {
        XCTAssertTrue(OnboardingFlow.isPop(from: ["garmin", "functions"], to: ["garmin"]))
        XCTAssertTrue(OnboardingFlow.isPop(from: ["garmin"], to: []))
        XCTAssertFalse(OnboardingFlow.isPop(from: ["garmin"], to: ["garmin", "functions"]), "a push")
        XCTAssertFalse(OnboardingFlow.isPop(from: ["garmin"], to: ["garmin"]), "no change")
    }

    func testAPopToAStepIsWhatTheStoreIsToldToWrite() {
        let after = ["garmin"]
        XCTAssertTrue(OnboardingFlow.isPop(from: ["garmin", "functions"], to: after))
        XCTAssertEqual(OnboardingFlow.step(of: after), "garmin")
    }

    func testTheModelPagesStayOnlyOverStep3() {
        let open = ["garmin", "functions", "coach", "settings-coach-model", "settings-coach-model-pick"]
        XCTAssertEqual(OnboardingFlow.stack(for: "coach", keeping: open), open)
        XCTAssertEqual(OnboardingFlow.stack(for: "functions", keeping: open), ["garmin", "functions"], "a step that moved away drops them")
        XCTAssertEqual(OnboardingFlow.stack(for: "welcome", keeping: open), [])
    }

    func testPoppingTheModelListLeavesStep3ShownSoNothingIsWritten() {
        let before = ["garmin", "functions", "coach", "settings-coach-model"]
        let after = ["garmin", "functions", "coach"]
        XCTAssertTrue(OnboardingFlow.isPop(from: before, to: after))
        XCTAssertEqual(OnboardingFlow.step(of: before), OnboardingFlow.step(of: after))
    }

    func testStepPagesHostOnboardingAndModelPagesAreSettingsRoutes() {
        XCTAssertEqual(OnboardingFlow.route("functions"), Route(key: "onboarding", arg: "functions"))
        XCTAssertEqual(OnboardingFlow.route("settings-coach-model"), Route(key: "settings-coach-model", arg: ""))
    }

    func testTheFlowLandsOnTheCoachOnlyWhenKotlinSaysSo() {
        XCTAssertEqual(OnboardingFlow.landing("coach"), .coach)
        XCTAssertEqual(OnboardingFlow.landing("today"), .today)
        XCTAssertEqual(OnboardingFlow.landing(""), .today)
    }
}
