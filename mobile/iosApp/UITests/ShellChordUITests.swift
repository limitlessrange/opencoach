import XCTest

/// The shell tests that need ⌘ chords (R11, ADR 0024 §4.2, §4.4), against the fixture server (`node tools/fixture-server.mjs --port 18399
/// --scenario accepted`). They live in their own class because a headless simulator stops delivering ⌘ chords to the app on the same boot once
/// a test has typed into a text field (the on-screen keyboard takes over; seen on main and on this branch alike), and the suite runs classes in
/// name order: `ShellChordUITests` runs before `ShellSpikeUITests`, whose tests type. The tests are the ones that were in `ShellSpikeUITests`,
/// unchanged apart from ⌘J now selecting Verloop's Dagboek segment. Each passes as the first test after a simulator boot (and the later ones in a
/// session may not): run them with `scripts/run-chord-tests.sh <simulator-udid>`, which boots the simulator before every one.
final class ShellChordUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-serverUrl", ProcessInfo.processInfo.environment["GC_SERVER"] ?? "http://127.0.0.1:18399", "-lang", "nl", "-uiTestToday", "2026-12-01", "-uiTestMinute", "720"]
        app.launch()
    }

    private func shot(_ name: String) {
        let png = XCUIScreen.main.screenshot().pngRepresentation
        let a = XCTAttachment(data: png, uniformTypeIdentifier: "public.png")
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let dir = ProcessInfo.processInfo.environment["GC_SHOTS"] {
            try? png.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
        }
    }

    private func any(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    private var isPad: Bool { UIDevice.current.userInterfaceIdiom == .pad }

    private var backButton: XCUIElement { app.navigationBars.buttons.matching(identifier: "BackButton").firstMatch }

    private func waitForToday() {
        XCTAssertTrue(any("Gereedheid").waitForExistence(timeout: 30), "Vandaag loaded")
    }

    /// ADR 0024 §4.2: ⌘1–5 follow the tab order (⌘2 = Coach, ⌘5 = Verloop).
    func testCommandNumbersFollowTheFiveTabs() throws {
        try XCTSkipIf(isPad, "iPad shows the tab bar in the bar; the titles are the compact-width path")
        waitForToday()
        app.typeKey("2", modifierFlags: .command)
        XCTAssertTrue(app.navigationBars.staticTexts["Coach"].waitForExistence(timeout: 5), "⌘2 selected Coach")
        app.typeKey("5", modifierFlags: .command)
        XCTAssertTrue(app.navigationBars.staticTexts["Verloop"].waitForExistence(timeout: 5), "⌘5 selected Verloop")
        app.typeKey("1", modifierFlags: .command)
        XCTAssertTrue(app.navigationBars.staticTexts["Vandaag"].waitForExistence(timeout: 5), "⌘1 selected Vandaag")
    }

    /// R11 + ADR 0024 §4.4: ⌘J selects Verloop's Dagboek segment (nothing is pushed); ⌘N opens the add sheet.
    func testKeyboardCommands() {
        waitForToday()
        app.typeKey("j", modifierFlags: .command)
        sleep(2)
        shot("b-cmd-j")
        XCTAssertTrue(app.navigationBars.staticTexts["Verloop"].waitForExistence(timeout: 5), "⌘J selected the Verloop root")
        let lichaamChip = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "Lichaam")).firstMatch
        XCTAssertTrue(lichaamChip.waitForExistence(timeout: 10), "...on its Dagboek segment (the Dagboek | Lichaam scope chips)")
        XCTAssertFalse(backButton.exists, "Dagboek is a segment of the Verloop root, not a pushed page")
        sleep(1)
        shot("b-journal-pushed")
        app.typeKey("n", modifierFlags: .command)
        XCTAssertTrue(app.navigationBars.buttons["Klaar"].waitForExistence(timeout: 5), "⌘N opened the add sheet")
        shot("b-cmd-n-add-sheet")
        app.navigationBars.buttons["Klaar"].tap()
    }

    /// ADR 0024 §4.2: the second use of the Vandaag line (Coach tab already created, then left) focuses the composer again. On the iPhone the
    /// app is relaunched with `-initialScroll` (debug launch argument, px; `GC_COACH_LINE_SCROLL` overrides the default) so the line is in view.
    func testTheVandaagLineFocusesTheComposerOnTheSecondUseToo() throws {
        if !isPad {
            app.terminate()
            app.launchArguments += ["-initialScroll", ProcessInfo.processInfo.environment["GC_COACH_LINE_SCROLL"] ?? "1500"]
            app.launch()
        }
        waitForToday()
        let line = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Vraag je coach")).firstMatch
        // Compose exposes only what is on screen: swipe up until the line is there and hittable (at most 6 swipes), then fail, never skip.
        _ = line.waitForExistence(timeout: 20)
        for _ in 0..<6 where !(line.exists && line.isHittable) {
            app.swipeUp()
            sleep(1)
        }
        shot("coach-line-start")
        XCTAssertTrue(line.exists && line.isHittable, "the line is in view after scrolling (GC_COACH_LINE_SCROLL sets the start offset)")
        func composerFocused(_ round: String) {
            let composer = app.textViews.firstMatch.exists ? app.textViews.firstMatch : app.textFields.firstMatch
            XCTAssertTrue(composer.waitForExistence(timeout: 10), "the composer (\(round))")
            let focused = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hasKeyboardFocus == true"), object: composer)
            XCTAssertEqual(XCTWaiter().wait(for: [focused], timeout: 8), .completed, "the composer has the focus (\(round))")
        }
        line.tap()
        composerFocused("first use")
        shot("coach-line-first-use")
        app.typeKey("1", modifierFlags: .command)
        XCTAssertTrue(line.waitForExistence(timeout: 10) && line.isHittable, "back on Vandaag with the line in view")
        line.tap()
        composerFocused("second use")
        shot("coach-line-second-use")
    }
}
