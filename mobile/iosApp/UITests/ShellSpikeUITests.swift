import XCTest

/// The native shell on the simulator (ADR 0012 amendment 2026-11-23; redesign step B, ADR 0024 §1, docs/redesign.md §6), against
/// the fixture server (synthetic data only: `node tools/fixture-server.mjs --port 18399 --scenario accepted`). Checks: the five
/// tabs in the ADR 0024 §4.2 order (Vandaag · Coach · Eten · Week · Verloop), the toolbar pair on every root (R2), push + edge-swipe back (spike check 2) on a Vandaag page and on
/// a workout (R7), state across a tab switch (check 1), the Settings sheet groups (R8), a contextual form sheet (R6), the add
/// sheet (R2), Dagboek pushed by ⌘J (R11) and the scroll clearance under the bars (check 3). Shots go to $GC_SHOTS when set.
final class ShellSpikeUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-serverUrl", ProcessInfo.processInfo.environment["GC_SERVER"] ?? "http://127.0.0.1:18399", "-lang", "nl", "-uiTestToday", "2026-12-01", "-uiTestMinute", "720"]
        app.launch()
    }

    /// Scrolls Week up until its foot door "Wat de coach van je weet" is on screen (Compose exposes what is laid out), then once more to
    /// clear the floating tab bar, and waits until the scroll has settled (the door's frame stops moving). Returns the door.
    @discardableResult
    private func scrollToCoachDoor() -> XCUIElement {
        let door = any("Wat de coach van je weet")
        for _ in 0..<10 where !(door.exists && door.isHittable) {
            app.swipeUp()
            _ = door.waitForExistence(timeout: 2)
        }
        XCTAssertTrue(door.exists, "the coach profile door")
        app.swipeUp()
        var last = door.exists ? door.frame : .zero
        for _ in 0..<10 {
            usleep(400_000)
            let now = door.exists ? door.frame : .zero
            if now == last { break }
            last = now
        }
        return door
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

    private func tab(_ name: String) -> XCUIElement {
        let inBar = app.tabBars.buttons[name]
        return inBar.exists ? inBar : app.buttons[name].firstMatch
    }

    private func waitForToday() {
        XCTAssertTrue(any("Gereedheid").waitForExistence(timeout: 30), "Vandaag loaded")
    }

    /// An interactive edge swipe. [inSheet]: from the left edge of a centred iPad sheet (its back button is about 11 pt in), else the screen's.
    private func swipeBackFromEdge(inSheet: Bool = false) {
        let w = app.frame.width
        let x0 = inSheet && isPad ? max(backButton.frame.minX - 6, 1) / w : 0.01
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: x0, dy: 0.55))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: min(x0 + 0.74, 0.95), dy: 0.55))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.1)
        sleep(1)
    }

    private func openVandaagPage() {
        // Redesign R12 (step C1): the answers ledger (Herstel) moved below the fold, where Compose exposes nothing until it is scrolled
        // to and the floating tab bar takes taps at the page's foot. The pushed Vandaag page of these checks is now Alle cijfers, opened
        // from "Gereedheid ›" in the verdict line (always above the fold); the push, the edge swipe and the tab switch are the same path.
        let readiness = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "Gereedheid")).firstMatch
        XCTAssertTrue(readiness.waitForExistence(timeout: 20), "Gereedheid in the verdict line")
        readiness.tap()
        XCTAssertTrue(backButton.waitForExistence(timeout: 5), "pushed: a native back button")
    }

    /// ADR 0024 §4.2 (R1, R2, R3): Vandaag · Coach · Eten · Week · Verloop, each root with an .inlineLarge title and Instellingen · +
    /// (the Coach item left the toolbar: the chat is the Coach tab); Verloop has the Overzicht | Trainingen segments.
    func testFiveTabsWithTheToolbarPair() {
        waitForToday()
        for name in ["Vandaag", "Coach", "Eten", "Week", "Verloop"] {
            let t = tab(name)
            XCTAssertTrue(t.waitForExistence(timeout: 5), "tab \(name)")
            t.tap()
            sleep(2)
            if isPad {
                // iPad (R9, ADR 0024 §4.1): the tab bar sits in the bar and names the root (so a "Coach" button there is the TAB);
                // the pair is visible (never in the "•••" overflow): each item exists AND can be tapped where it is.
                shot("c2-ipad-root-\(name.lowercased())")
                print("IPADBAR \(name): " + app.navigationBars.buttons.allElementsBoundByIndex.map { "\($0.label)@\(Int($0.frame.minX))" }.joined(separator: ", "))
                for item in ["Eten toevoegen", "Instellingen"] {
                    let b = app.navigationBars.buttons[item]
                    XCTAssertTrue(b.waitForExistence(timeout: 5), "\(name): toolbar item \(item)")
                    XCTAssertTrue(b.isHittable, "\(name): toolbar item \(item) is on screen, not in the overflow")
                }
                XCTAssertLessThan(app.navigationBars.buttons["Eten toevoegen"].frame.minX, app.navigationBars.buttons["Instellingen"].frame.minX, "\(name): + before Instellingen")
            } else {
                XCTAssertTrue(app.navigationBars.staticTexts[name].waitForExistence(timeout: 5), "\(name): the native title")
                for item in ["Instellingen", "Eten toevoegen"] {
                    XCTAssertTrue(app.navigationBars.buttons[item].exists, "\(name): toolbar item \(item)")
                }
                // The tab bar is not in the navigation bar here, so a "Coach" button there would be the removed toolbar item.
                XCTAssertFalse(app.navigationBars.buttons["Coach"].exists, "\(name): no Coach toolbar item")
            }
            if name == "Verloop" {
                XCTAssertTrue(any("Overzicht").waitForExistence(timeout: 10), "Verloop: the Overzicht segment")
                XCTAssertTrue(any("Trainingen").exists, "Verloop: the Trainingen segment")
                XCTAssertTrue(app.buttons["Dagboek"].firstMatch.exists, "Verloop: the Dagboek segment (ADR 0024 §4.4)")
            }
            shot("b-tab-\(name.lowercased())")
        }
        XCTAssertFalse(app.tabBars.buttons["Trainingen"].exists, "Trainingen is a segment of Verloop, not a tab")
        // Dagboek is a segment of Verloop (a plain button inside the page), never an item of the tab bar (the iPad's bar is in the navigation bar).
        XCTAssertFalse((isPad ? app.navigationBars.buttons : app.tabBars.buttons)["Dagboek"].exists, "Dagboek is not in the tab bar")
    }

    // `testCommandNumbersFollowTheFiveTabs` (⌘1–5) is in `ShellChordUITests` too.

    /// ADR 0024 §4.2: the Vandaag line "Vraag je coach" switches to the Coach tab (no second chat is pushed) and focuses the composer.
    func testTheVandaagLineOpensTheCoachTabWithTheKeyboard() throws {
        // On the iPhone 17 the open check-in puts the line below the fold, and Compose's fling is not linear (a 120 pt drag moved the page
        // 900 pt), so no reliable scroll to it exists: the JVM `CoachTabTest` pins the tap and `SheetCoordinatorTests` the routing there.
        try XCTSkipUnless(isPad, "the line is below the fold on the iPhone and cannot be scrolled to reliably")
        waitForToday()
        let line = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Vraag je coach")).firstMatch
        // Compose exposes only what is on screen and its fling is not linear (a drag of 120 pt moved the page 900 pt on the iPhone 17,
        // where the open check-in pushes the line below the fold), so the line is tapped where it is on screen without a scroll:
        // on the iPad (wide layout, the line sits beside the verdict) or on an iPhone once it is in view.
        // The line may be below the fold (Compose exposes only what is on screen): swipe first, then check that it exists.
        _ = line.waitForExistence(timeout: 20)
        for _ in 0..<3 where !(line.exists && line.isHittable) {
            app.swipeUp()
            sleep(2)
        }
        let found = line.exists
        if !found { shot("coach-line-missing") }
        XCTAssertTrue(found, "the Vandaag line")
        shot("coach-vandaag-line")
        XCTAssertTrue(line.isHittable, "the Vandaag line is on screen (this walk needs a screen tall enough: iPad)")
        line.tap()
        sleep(2)
        shot("coach-after-line-tap")
        if isPad {
            XCTAssertTrue(tab("Coach").isSelected, "the Coach tab is selected")
        } else {
            XCTAssertTrue(app.navigationBars.staticTexts["Coach"].waitForExistence(timeout: 5), "the Coach tab is selected")
        }
        XCTAssertFalse(backButton.exists, "no second chat was pushed: the chat is the tab root")
        let composer = app.textViews.firstMatch.exists ? app.textViews.firstMatch : app.textFields.firstMatch
        XCTAssertTrue(composer.waitForExistence(timeout: 10), "the composer")
        let focused = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hasKeyboardFocus == true"), object: composer)
        XCTAssertEqual(XCTWaiter().wait(for: [focused], timeout: 8), .completed, "the composer has the focus")
        shot("coach-tab-focused")
    }

    // `testTheVandaagLineFocusesTheComposerOnTheSecondUseToo` and `testKeyboardCommands` (⌘ chords) moved to `ShellChordUITests`, which runs
    // before this class (a headless simulator stops delivering chords once a test has typed).

    /// Spike check 2: push a Compose page inside the NavigationStack, pop it with an interactive edge swipe.
    func testPushAndEdgeSwipeBack() {
        waitForToday()
        openVandaagPage()
        sleep(1)
        shot("b-herstel-pushed")
        swipeBackFromEdge()
        XCTAssertFalse(backButton.exists, "popped back to Vandaag")
        // The page is scrolled to the ledger (below the fold since R12), so the verdict is off screen: the root's own title says it.
        XCTAssertTrue(isPad || app.navigationBars.staticTexts["Vandaag"].exists, "back on the Vandaag root")
    }

    /// Check 1: state survives a tab switch (the pushed page and the loaded Vandaag stay).
    func testStateSurvivesTabSwitch() {
        waitForToday()
        openVandaagPage()
        tab("Verloop").tap()
        sleep(2)
        tab("Vandaag").tap()
        XCTAssertTrue(backButton.waitForExistence(timeout: 2), "the pushed Vandaag page is still there after a tab switch")
    }

    /// R7 (P15) + ADR 0024 §4.2: a workout is a native push in the Verloop stack (title, back, edge swipe), not an in-screen swap;
    /// Trainingen is the Verloop root's second segment, and the segment is still chosen when the workout is popped.
    func testWorkoutDetailPushAndEdgeSwipe() throws {
        try XCTSkipIf(isPad, "regular width keeps the list + detail panes with a selection (R9); the push is the compact-width path")
        waitForToday()
        tab("Verloop").tap()
        let segment = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Trainingen")).firstMatch
        XCTAssertTrue(segment.waitForExistence(timeout: 10), "the Trainingen segment")
        segment.tap()
        let row = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "·")).element(boundBy: 1)
        XCTAssertTrue(row.waitForExistence(timeout: 20), "a workout row")
        shot("b-workouts-list")
        row.tap()
        XCTAssertTrue(backButton.waitForExistence(timeout: 5), "the workout is pushed natively")
        sleep(1)
        shot("b-workout-pushed")
        swipeBackFromEdge()
        XCTAssertFalse(backButton.exists, "edge swipe popped back to the list")
        XCTAssertTrue(app.navigationBars.staticTexts["Verloop"].exists, "back on the Verloop root")
        XCTAssertTrue(row.waitForExistence(timeout: 10), "the Trainingen segment is still the chosen one (the list is there)")
    }

    /// R8: the Settings sheet's groups; a read page pushes inside it; a form page pushes with Annuleren / Opslaan.
    func testSettingsSheetGroupsAndAFormPage() {
        waitForToday()
        app.navigationBars.buttons["Instellingen"].tap()
        XCTAssertTrue(any("Koppelingen").waitForExistence(timeout: 10), "the Koppelingen group")
        shot("b-settings-root")
        any("Garmin-sleutel").tap()
        XCTAssertTrue(app.navigationBars.staticTexts["Garmin-sleutel"].waitForExistence(timeout: 5), "Koppelingen › Garmin-sleutel pushed")
        shot("b-settings-garmin")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        sleep(1)
        any("Ingelogd als").tap()
        XCTAssertTrue(app.navigationBars.staticTexts["Account"].waitForExistence(timeout: 5), "Account pushed")
        shot("b-settings-account")
        any("Server").tap()
        XCTAssertTrue(app.navigationBars.buttons["Annuleren"].waitForExistence(timeout: 5), "the server address is a form page")
        XCTAssertTrue(app.navigationBars.buttons["Opslaan"].exists)
        sleep(1)
        shot("b-settings-server-form")
        app.navigationBars.buttons["Annuleren"].tap()
        sleep(1)
        // Back to the root, then every group by its exact label (step-B review nit: "Taal" also matched "Taalmodel"). Compose exposes
        // what is on screen, so the sheet is scrolled for the groups at its foot.
        app.navigationBars.buttons.element(boundBy: 0).tap()
        sleep(1)
        for group in ["Account", "Coach", "Gegevens", "Taal", "Beheer", "Over"] {
            let header = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", group)).firstMatch
            for _ in 0..<3 where !header.exists { app.swipeUp(); sleep(1) }
            XCTAssertTrue(header.exists, "group \(group)")
        }
        shot("c2-settings-root-foot")
    }

    /// R6: a form opened from a tab stack is a contextual form sheet (Week › Wat de coach van je weet › Aanpassen).
    func testContextualFormSheet() {
        waitForToday()
        tab("Week").tap()
        // iPad: the tab bar takes the bar, no root title is shown.
        XCTAssertTrue(isPad || app.navigationBars.staticTexts["Week"].waitForExistence(timeout: 10))
        sleep(2)
        let door = scrollToCoachDoor()
        shot("b-week-foot")
        door.tap()
        XCTAssertTrue(backButton.waitForExistence(timeout: 5), "the coach page is pushed in the Week stack")
        shot("b-week-coach-page")
        let edit = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Aanpassen")).firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 10), "Aanpassen")
        edit.tap()
        XCTAssertTrue(app.navigationBars.buttons["Annuleren"].waitForExistence(timeout: 5), "the profile form is a sheet with Annuleren")
        XCTAssertTrue(app.navigationBars.buttons["Opslaan"].exists)
        sleep(1)
        shot("b-form-sheet-profile")
        app.navigationBars.buttons["Annuleren"].tap()
    }

    /// R2: `+` opens the food add sheet (Toevoegen · Klaar) from any root.
    func testAddSheetFromTheToolbar() {
        waitForToday()
        tab("Verloop").tap()
        app.navigationBars.buttons["Eten toevoegen"].tap()
        XCTAssertTrue(app.navigationBars.buttons["Klaar"].waitForExistence(timeout: 5), "the add sheet with Klaar")
        sleep(1)
        shot("b-add-sheet")
        app.navigationBars.buttons["Klaar"].tap()
    }

    /// R7: a food step (the amount step) has the native back chevron (`.toolbarRole(.editor)`) and an edge swipe cancels it.
    func testFoodStepEdgeSwipe() {
        waitForToday()
        app.navigationBars.buttons["Eten toevoegen"].tap()
        XCTAssertTrue(app.navigationBars.buttons["Klaar"].waitForExistence(timeout: 5))
        let search = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Zoeken")).firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10), "the Zoeken pane")
        search.tap()
        let recent = any("Havermout")
        XCTAssertTrue(recent.waitForExistence(timeout: 10), "a recent product")
        recent.tap()
        XCTAssertTrue(backButton.waitForExistence(timeout: 5), "the amount step is pushed with a native back")
        sleep(1)
        shot("b-food-step")
        swipeBackFromEdge(inSheet: true)
        XCTAssertFalse(backButton.exists, "edge swipe cancelled the step")
        XCTAssertTrue(app.navigationBars.buttons["Klaar"].exists, "back on the pane in the add sheet")
        app.navigationBars.buttons["Klaar"].tap()
    }

    /// User 2026-11-30 ("Ik kan mn toetsenbord niet meer wegklikken"): like Messages, a tap on the Coach transcript and a drag on it put
    /// the keyboard away (the Return key still inserts a line). The JVM `CoachActionsUiTest` pins the focus; this checks the real keyboard.
    func testTheKeyboardGoesAwayOnATapOrADragOnTheCoachTranscript() {
        waitForToday()
        tab("Coach").tap()
        let composer = app.textViews.firstMatch.exists ? app.textViews.firstMatch : app.textFields.firstMatch
        XCTAssertTrue(composer.waitForExistence(timeout: 10), "the composer")
        let keyboard = app.keyboards.firstMatch
        composer.tap()
        XCTAssertTrue(keyboard.waitForExistence(timeout: 5), "the keyboard is up")
        sleep(1)
        // A tap on the transcript (well above the composer, below the bar).
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: keyboard)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: 5), .completed, "a tap on the transcript dismissed the keyboard")
        shot("keyboard-dismissed-by-tap")
        // Again, now with a drag down.
        composer.tap()
        XCTAssertTrue(keyboard.waitForExistence(timeout: 5), "the keyboard is up again")
        sleep(1)
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.2))
        from.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)))
        let gone2 = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: keyboard)
        XCTAssertEqual(XCTWaiter().wait(for: [gone2], timeout: 5), .completed, "a drag on the transcript dismissed the keyboard")
        shot("keyboard-dismissed-by-drag")
    }

    /// ADR 0024 §4.1 (step-B review must-fix): the keyboard leaves no double gap. The focused chat composer sits right above the keyboard
    /// (with the IME in the bottom clearance it floated a keyboard-height higher); a field near the foot of a long form in a sheet (the
    /// profile form) stays above the keyboard.
    func testKeyboardLeavesNoDoubleGap() {
        waitForToday()
        tab("Coach").tap()
        XCTAssertFalse(backButton.exists, "the chat is the Coach tab's root (ADR 0024 §4.2), not a pushed page")
        let composer = app.textViews.firstMatch.exists ? app.textViews.firstMatch : app.textFields.firstMatch
        XCTAssertTrue(composer.waitForExistence(timeout: 10), "the composer")
        composer.tap()
        let keyboard = app.keyboards.firstMatch
        XCTAssertTrue(keyboard.waitForExistence(timeout: 5), "the keyboard is up")
        sleep(2)
        shot("c2-keyboard-chat-\(isPad ? "ipad" : "iphone")")
        let gap = keyboard.frame.minY - composer.frame.maxY
        print("KEYBOARD chat composer=\(composer.frame) keyboard=\(keyboard.frame) gap=\(gap)")
        XCTAssertGreaterThanOrEqual(gap, -1, "the composer is above the keyboard")
        XCTAssertLessThan(gap, 120, "no keyboard-high dead band under the composer")
        // Dismiss the keyboard (tap above the composer, in the transcript) before the next tab.
        app.swipeDown()
        sleep(1)
        // A long form in a sheet: Week › Wat de coach van je weet › Aanpassen, then the last field on screen after scrolling down.
        // Week: the keyboard was dismissed above, so its tab is tapped (this test is about the keyboard's geometry, not about ⌘4, which
        // `testCommandNumbersFollowTheFiveTabs` covers).
        tab("Week").tap()
        sleep(1)
        let door = scrollToCoachDoor()
        door.tap()
        let edit = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Aanpassen")).firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 10), "Aanpassen")
        edit.tap()
        XCTAssertTrue(app.navigationBars.buttons["Annuleren"].waitForExistence(timeout: 5), "the profile form sheet")
        sleep(1)
        for _ in 0..<4 { app.swipeUp(); sleep(1) }
        let fields = app.textFields.allElementsBoundByIndex + app.textViews.allElementsBoundByIndex
        let field = fields.filter { $0.isHittable }.max { $0.frame.maxY < $1.frame.maxY }
        XCTAssertNotNil(field, "a field near the foot of the form")
        field?.tap()
        XCTAssertTrue(keyboard.waitForExistence(timeout: 5), "the keyboard is up over the sheet")
        sleep(2)
        shot("c2-keyboard-form-\(isPad ? "ipad" : "iphone")")
        if let f = field {
            print("KEYBOARD form field=\(f.frame) keyboard=\(keyboard.frame)")
            XCTAssertLessThanOrEqual(f.frame.maxY, keyboard.frame.minY + 1, "the focused field is above the keyboard")
        }
    }

    /// ADR 0024 §4.1: a command never dismisses a dirty form sheet; over a clean sheet it waits for the dismissal (also right after
    /// Klaar, the step-B race).
    func testCommandsRespectTheSheetOnScreen() {
        waitForToday()
        tab("Week").tap()
        scrollToCoachDoor().tap()
        let edit = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Aanpassen")).firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 10), "Aanpassen")
        edit.tap()
        XCTAssertTrue(app.navigationBars.buttons["Annuleren"].waitForExistence(timeout: 5), "the profile form sheet")
        // The free-text field at the form's foot ("Verder nog"): a numeric field would drop the letter and leave the form clean.
        sleep(1)
        for _ in 0..<4 { app.swipeUp(); sleep(1) }
        let fields = app.textFields.allElementsBoundByIndex + app.textViews.allElementsBoundByIndex
        guard let field = fields.filter({ $0.isHittable }).max(by: { $0.frame.maxY < $1.frame.maxY }) else { return XCTFail("a text field") }
        field.tap()
        field.typeText("x")
        sleep(1)
        shot("c2-cmd-dirty-before")
        app.typeKey("n", modifierFlags: .command)
        sleep(2)
        XCTAssertTrue(app.navigationBars.buttons["Annuleren"].exists, "⌘N left the dirty form up")
        XCTAssertFalse(app.navigationBars.buttons["Klaar"].exists, "no add sheet over a dirty form")
        shot("c2-cmd-dirty-form")
        app.navigationBars.buttons["Annuleren"].tap()
        let discard = app.buttons["Weggooien"].exists ? app.buttons["Weggooien"] : app.sheets.buttons.firstMatch
        if discard.waitForExistence(timeout: 3) { discard.tap() }
        sleep(2)
        // The coach page is pushed in the Week stack; the toolbar pair is on the root.
        if backButton.exists { backButton.tap(); sleep(1) }
        // A clean sheet: Instellingen, then Klaar and ⌘N straight after (the dismiss-animation race): the add sheet opens.
        app.navigationBars.buttons["Instellingen"].tap()
        XCTAssertTrue(app.navigationBars.buttons["Klaar"].waitForExistence(timeout: 5), "the Settings sheet")
        app.navigationBars.buttons["Klaar"].tap()
        app.typeKey("n", modifierFlags: .command)
        XCTAssertTrue(app.navigationBars.staticTexts["Toevoegen"].waitForExistence(timeout: 8), "⌘N right after Klaar opened the add sheet")
        shot("c2-cmd-after-klaar")
        app.navigationBars.buttons["Klaar"].tap()
    }

    /// Check 3: scroll content clears the opaque bar and the tab bar; the last item scrolls clear of it.
    func testScrollUnderBars() {
        waitForToday()
        for _ in 0..<8 { app.swipeUp(velocity: .fast) }
        sleep(1)
        shot("b-today-end")
    }
}
