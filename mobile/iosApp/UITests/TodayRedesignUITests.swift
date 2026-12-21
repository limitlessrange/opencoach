import XCTest

/// Redesign step C1 on the simulator (ADR 0024 §1.5–1.6, docs/redesign.md §4.1–4.3, §4.6, §8.1–8.2), against the fixture server with
/// synthetic data only: `node tools/fixture-server.mjs --port 18399 --scenario vandaag` (a planned meal for every slot, so the clock
/// of the run always has one). Walks: Vandaag → Gegeten → Aanpassen (the entry's editor sheet); Vandaag → Gewicht (push) → Tempo
/// aanpassen (the profile form as a contextual form sheet) → Opslaan keeps "Opgeslagen." (step C2); the check-in's Dagboek link (push).
/// `testFoldMetrics` prints the bar and tab bar frames the JVM fold test uses and asserts the check-in card's five energy words
/// ("Leeg" .. "Vol", one row, no Primary button since BL-206) end 8 pt above the tab bar (v5 §13.4; the iPhone SE is accepted at
/// most 20 pt low). Shots go to $GC_SHOTS when set.
///
/// Limit of the stateless fixture server (step-C1 review): every planned meal is `logged: false` but its PLANNED entry already exists,
/// so Gegeten → Aanpassen would pass even if the POST did nothing. The POST itself is pinned on the JVM (`TodayRedesignTest`, the
/// request path; `FoodStoreTest` in :shared, the payload).
final class TodayRedesignUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-serverUrl", ProcessInfo.processInfo.environment["GC_SERVER"] ?? "http://127.0.0.1:18399", "-lang", "nl", "-initialTab", "today", "-uiTestToday", "2026-12-01", "-uiTestMinute", "720"]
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

    private func starting(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch
    }

    private func button(_ text: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch
    }

    private var backButton: XCUIElement { app.navigationBars.buttons.matching(identifier: "BackButton").firstMatch }

    private func waitForToday() {
        XCTAssertTrue(starting("Gereedheid").waitForExistence(timeout: 30), "Vandaag loaded")
        sleep(2)
    }

    /// Scrolls the Compose page up until [element] is on screen (Compose only exposes what is laid out on screen), then waits until the
    /// scroll has settled (its frame stops moving), so a tap lands on it and not where it was a moment ago.
    private func scrollTo(_ element: XCUIElement, tries: Int = 6) {
        var n = 0
        while !(element.exists && element.isHittable) && n < tries {
            app.swipeUp(velocity: .slow)
            sleep(1)
            n += 1
        }
        var last = element.exists ? element.frame : .zero
        for _ in 0..<10 {
            usleep(300_000)
            let now = element.exists ? element.frame : .zero
            if now == last { break }
            last = now
        }
    }

    /// The first on-screen button whose label is exactly [text] (the check-in's "Dagboek" link, not the door further down).
    private func hittableButton(_ text: String) -> XCUIElement {
        let all = app.buttons.matching(NSPredicate(format: "label == %@", text))
        for i in 0..<all.count where all.element(boundBy: i).isHittable { return all.element(boundBy: i) }
        return all.firstMatch
    }

    /// The numbers behind `TodayFoldTest`: the bottom of the `.inlineLarge` navigation bar and the top of the tab bar, and where the
    /// four answers sit on this device.
    func testFoldMetrics() throws {
        // The fold rule is the phones' (the iPad's tab bar sits in the navigation bar; there is no bottom tab bar to measure).
        try XCTSkipIf(UIDevice.current.userInterfaceIdiom == .pad, "phone metric")
        waitForToday()
        let bar = app.navigationBars.firstMatch.frame
        let tabs = app.tabBars.firstMatch.frame
        print("FOLD screen=\(app.frame.size) navBar=\(bar) navBarBottom=\(bar.maxY) tabBar=\(tabs) tabBarTop=\(tabs.minY)")
        for label in ["Gereedheid", "Gepland", "Eten", "Gewicht", "Even checken", "Hoe voel je je", "Leeg", "Top", "De coach stelt voor", "Aan de slag"] {
            let e = starting(label)
            if e.exists { print("FOLD \(label): \(e.frame) bottom=\(e.frame.maxY)") }
        }
        // BL-206 (v5 §13.5): the five words stand open, so the energy track ("Leeg" .. "Vol") ends 8 pt above the tab bar.
        let empty = starting("Leeg")
        // Compose exposes only on-screen nodes, so a missing word means it left the screen: that must fail, never pass.
        XCTAssertTrue(empty.exists, "the energy track is on screen (the vandaag scenario always has the check-in open)")
        if app.frame.height < 700 {
            // v5 §13.4: on the iPhone SE the words end at 578 and 592 of 576 on the fullest day: accepted (lead, 2026-12-16);
            // they stay visible (the node exists) and end less than 20 pt under the tab bar's top.
            XCTAssertLessThanOrEqual(empty.frame.maxY, tabs.minY + 20, "SE: the energy words stay visible, at most 20 pt low")
        } else {
            XCTAssertLessThanOrEqual(empty.frame.maxY, tabs.minY - 8, "the energy words are above the tab bar")
        }
        shot("c2-fold-\(Int(app.frame.height))")
    }

    /// R15: Gegeten logs the current planned meal; its result line offers Aanpassen, which opens that entry's editor sheet.
    func testGegetenThenAanpassenOpensTheEntryEditor() {
        waitForToday()
        let eat = button("Gegeten:")
        XCTAssertTrue(eat.waitForExistence(timeout: 10), "the planned meal row with Gegeten")
        shot("c1-today")
        eat.tap()
        let adjust = button("Aanpassen")
        XCTAssertTrue(adjust.waitForExistence(timeout: 15), "the result line offers Aanpassen")
        shot("c1-eaten")
        adjust.tap()
        XCTAssertTrue(app.navigationBars["Aanpassen"].waitForExistence(timeout: 10), "the entry editor sheet")
        sleep(1)
        shot("c1-editor")
        app.navigationBars["Aanpassen"].buttons.firstMatch.tap()
    }

    /// R16: the Gewicht readout pushes the Gewicht page; the "Afvallen of aankomen" row opens the profile form as a contextual form sheet.
    func testGewichtPushesItsPageAndTempoOpensTheFormSheet() {
        waitForToday()
        let readout = button("Gewicht")
        XCTAssertTrue(readout.waitForExistence(timeout: 10), "the Gewicht readout")
        readout.tap()
        XCTAssertTrue(backButton.waitForExistence(timeout: 5), "pushed: a native back button")
        XCTAssertTrue(app.navigationBars.staticTexts["Gewicht"].waitForExistence(timeout: 5), "the page title Gewicht")
        sleep(2)
        shot("c1-weight")
        // ADR 0022 F23: the one door is the `profile.pace` row "Afvallen of aankomen" ("Tempo aanpassen" is gone).
        let pace = button("Afvallen of aankomen")
        scrollTo(pace)
        XCTAssertTrue(pace.waitForExistence(timeout: 5), "Afvallen of aankomen")
        pace.tap()
        XCTAssertTrue(app.buttons["Annuleren"].waitForExistence(timeout: 10), "the profile form sheet with Annuleren")
        sleep(1)
        shot("c1-pace-sheet")
        // Design pass S5: the form opens at the direction control (in the sheet's upper half), not at "Wat je wilt bereiken" (D81 G12).
        let paceField = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Afvallen of aankomen")).firstMatch
        XCTAssertTrue(paceField.waitForExistence(timeout: 5), "Afvallen of aankomen is on screen")
        XCTAssertLessThan(paceField.frame.minY, app.frame.height / 2, "Afvallen of aankomen sits in the sheet's upper half: \(paceField.frame)")
        app.buttons["Annuleren"].tap()
        sleep(1)
        XCTAssertTrue(app.navigationBars.staticTexts["Gewicht"].waitForExistence(timeout: 5), "back on the Gewicht page")
        // ADR 0024 §4.1 (step-C1 review): after Opslaan the sheet goes and the page keeps "Opgeslagen." (the fixture server echoes the PUT).
        pace.tap()
        XCTAssertTrue(app.buttons["Opslaan"].waitForExistence(timeout: 10), "the profile form sheet with Opslaan")
        app.buttons["Opslaan"].tap()
        XCTAssertTrue(app.navigationBars.staticTexts["Gewicht"].waitForExistence(timeout: 10), "the sheet closed after the save")
        let saved = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Opgeslagen.")).firstMatch
        XCTAssertTrue(saved.waitForExistence(timeout: 10), "the page says Opgeslagen.")
        shot("c2-weight-saved")
    }

    /// ADR 0024 §4.4 (was R4 + §4.2: a push in Vandaag's stack): the check-in's Dagboek link selects Verloop › Dagboek.
    func testTheCheckInDagboekLinkPushesDagboek() {
        waitForToday()
        // BL-206 (v5 §13.5): the five words stand open on the card; the open card has no Dagboek link of its own, the door lower on Vandaag is it.
        XCTAssertTrue(starting("Leeg").waitForExistence(timeout: 10), "the energy track stands open")
        scrollTo(button("Dagboek"))
        let link = hittableButton("Dagboek")
        XCTAssertTrue(link.waitForExistence(timeout: 10), "the Dagboek link of the check-in")
        shot("c1-checkin")
        link.tap()
        // ADR 0024 §4.4: the link selects Verloop's Dagboek segment (the Verloop tab), it no longer pushes in Vandaag's stack.
        // The bar is Verloop's; the Dagboek root (its Dagboek | Lichaam scope control) is the selected segment.
        XCTAssertTrue(app.navigationBars.staticTexts["Verloop"].waitForExistence(timeout: 5), "the Verloop root's title")
        XCTAssertTrue(starting("Lichaam").waitForExistence(timeout: 10), "the Dagboek root's scope chips: Dagboek | Lichaam")
        XCTAssertFalse(backButton.exists, "a segment of the Verloop root: no native back button")
        sleep(2)
        shot("c1-dagboek")
        // iPad: the tab bar is in the navigation bar, its tabs are plain buttons there.
        let verloop = app.tabBars.buttons["Verloop"].exists ? app.tabBars.buttons["Verloop"] : app.buttons["Verloop"].firstMatch
        XCTAssertTrue(verloop.isSelected, "on the Verloop tab")
    }
}
