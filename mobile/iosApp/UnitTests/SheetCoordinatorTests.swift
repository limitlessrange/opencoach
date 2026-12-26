import XCTest

/// Redesign R5 + ADR 0024 §4.1: the one-sheet coordinator of the shell (`OpenCoach/ShellModel.swift`), as logic tests (no app,
/// no simulator UI). The step-B review found the race these pin: a request during a sheet's dismiss animation.
final class SheetCoordinatorTests: XCTestCase {
    func testASheetShowsAtOnceWhenNothingIsUp() {
        var c = SheetCoordinator()
        XCTAssertTrue(c.present(.settings("")))
        XCTAssertEqual(c.active, .settings(""))
        XCTAssertEqual(c.shown, .settings(""))
    }

    func testARequestDuringTheDismissAnimationWaitsForTheOldSheet() {
        var c = SheetCoordinator()
        c.present(.settings(""))
        // Klaar: the binding is nil at once, the sheet is still animating away (its onDismiss has not run).
        c.close()
        XCTAssertFalse(c.present(.foodAdd("2026-12-01")), "must wait: the old sheet is still going")
        XCTAssertNil(c.active)
        let (closed, next) = c.dismissed()
        XCTAssertEqual(closed, .settings(""), "the old sheet's cleanup runs for the old sheet, not for the new one")
        XCTAssertEqual(next, .sheet(.foodAdd("2026-12-01")))
        XCTAssertTrue(c.present(.foodAdd("2026-12-01")), "shown once the old sheet is gone")
    }

    func testARequestWhileASheetIsUpAsksItToGoFirst() {
        var c = SheetCoordinator()
        c.present(.foodAdd("2026-12-01"))
        XCTAssertFalse(c.present(.foodEdit("26")))
        XCTAssertNil(c.active, "the add sheet is asked to go")
        XCTAssertEqual(c.dismissed().next, .sheet(.foodEdit("26")))
    }

    // ADR 0022 D97 2: the save form is a sheet of its own (one at a time like the others).
    func testTheSaveMealSheetShowsAloneAndWaitsForAnotherSheet() {
        var c = SheetCoordinator()
        XCTAssertTrue(c.present(.mealSave("2026-12-01")))
        XCTAssertEqual(c.active, .mealSave("2026-12-01"))
        XCTAssertFalse(c.present(.mealSave("2026-12-01")), "the same sheet twice is a no-op")
        XCTAssertFalse(c.present(.foodEdit("26")))
        XCTAssertNil(c.active, "the save sheet is asked to go")
        let (closed, next) = c.dismissed()
        XCTAssertEqual(closed, .mealSave("2026-12-01"), "its cleanup runs for the save sheet")
        XCTAssertEqual(next, .sheet(.foodEdit("26")))
    }

    func testTheSaveMealSheetHasItsOwnIdPerDay() {
        XCTAssertEqual(ShellSheet.mealSave("2026-12-01").id, "mealSave:2026-12-01")
        XCTAssertNotEqual(ShellSheet.mealSave("2026-12-01").id, ShellSheet.mealSave("2026-12-02").id)
    }

    func testACommandOverACleanSaveSheetWaitsAndOverADirtyOneIsIgnored() {
        var c = SheetCoordinator()
        c.present(.mealSave("2026-12-01"))
        XCTAssertNil(c.command(.tab(.week), dirty: true))
        XCTAssertNotNil(c.active, "a typed name is never dismissed by a command")
        XCTAssertNil(c.command(.tab(.week), dirty: false))
        XCTAssertNil(c.active)
        XCTAssertEqual(c.dismissed().next, .command(.tab(.week)))
    }

    func testTheSameSheetTwiceIsANoOp() {
        var c = SheetCoordinator()
        c.present(.settings(""))
        XCTAssertFalse(c.present(.settings("")))
        XCTAssertEqual(c.active, .settings(""), "still up")
        XCTAssertNil(c.pending)
    }

    func testACommandNeverDismissesADirtySheet() {
        var c = SheetCoordinator()
        c.present(.form(Route(key: "settings-coach-edit", arg: "")))
        for cmd in [ShellCommand.addFood, .settings, .journal, .tab(.week)] {
            XCTAssertNil(c.command(cmd, dirty: true), "\(cmd) is ignored")
            XCTAssertEqual(c.active, .form(Route(key: "settings-coach-edit", arg: "")), "the dirty form stays up")
            XCTAssertNil(c.pending)
        }
    }

    func testACommandOverACleanSheetRunsAfterTheDismissal() {
        var c = SheetCoordinator()
        c.present(.settings(""))
        XCTAssertNil(c.command(.journal, dirty: false), "not now: the sheet goes first")
        XCTAssertNil(c.active)
        let (closed, next) = c.dismissed()
        XCTAssertEqual(closed, .settings(""))
        XCTAssertEqual(next, .command(.journal))
    }

    func testACommandDuringTheDismissAnimationAlsoWaits() {
        var c = SheetCoordinator()
        c.present(.settings(""))
        c.close()
        XCTAssertNil(c.command(.addFood, dirty: false))
        XCTAssertEqual(c.dismissed().next, .command(.addFood))
    }

    func testACommandWithoutASheetRunsAtOnce() {
        var c = SheetCoordinator()
        XCTAssertEqual(c.command(.tab(.days), dirty: false), .tab(.days))
        XCTAssertEqual(c.command(.addFood, dirty: true), .addFood, "dirty only matters for a sheet on screen")
    }

    // ---- ADR 0024 §4.2: the coach is the heart (the Coach tab) ----

    func testTheFiveTabsAreVandaagCoachEtenWeekVerloopInOrder() {
        XCTAssertEqual(AppTab.fiveTabs.map(\.rawValue), ["today", "coach", "food", "week", "days"], "⌘1–5 follow this order")
        XCTAssertEqual(AppTab.allCases.count, 6, "Energie (ADR 0034) is the sixth case; Kotlin lists where it stands in the bar")
        XCTAssertEqual(AppTab.coach.symbol, "bubble.left.and.text.bubble.right")
        XCTAssertNil(AppTab(rawValue: "workouts"), "Trainingen is a segment of Verloop, not a tab")
    }

    func testEveryCoachDoorSelectsTheCoachTabAndNeverPushesASecondChat() {
        for tab in AppTab.allCases {
            for onTodayRoot in [true, false] {
                XCTAssertEqual(RouteDecision.of(Route(key: "coach", arg: ""), from: tab, onTodayRoot: onTodayRoot), .selectTab(.coach, focusComposer: false), "a coach door from \(tab)")
            }
        }
    }

    func testTheVandaagLineAsksForTheComposerFocus() {
        XCTAssertEqual(RouteDecision.of(Route(key: "coach", arg: "focus"), from: .today, onTodayRoot: true), .selectTab(.coach, focusComposer: true))
    }

    func testTheCoachShortcutSelectsTheTabAtOnceAndWaitsBehindACleanSheet() {
        var c = SheetCoordinator()
        XCTAssertEqual(c.command(.tab(.coach), dirty: false), .tab(.coach), "⌘2 runs at once without a sheet")
        c.present(.settings(""))
        XCTAssertNil(c.command(.tab(.coach), dirty: false), "behind a clean sheet it waits")
        XCTAssertEqual(c.dismissed().next, .command(.tab(.coach)), "and runs once the sheet is gone")
        c.present(.form(Route(key: "settings-coach-edit", arg: "")))
        XCTAssertNil(c.command(.tab(.coach), dirty: true), "a dirty form is never dismissed")
        XCTAssertNil(c.pending)
    }

    func testEveryRouteThatUsedTheTrainingenTabStillLands() {
        // "alle van dit type" from a workout in the Verloop stack: back to Verloop's Trainingen segment; elsewhere the list is pushed there.
        XCTAssertEqual(RouteDecision.of(Route(key: "workouts", arg: ""), from: .days, onTodayRoot: false), .verloopTrainingen)
        for tab in [AppTab.today, .food, .week] {
            XCTAssertEqual(RouteDecision.of(Route(key: "workouts", arg: ""), from: tab, onTodayRoot: tab == .today), .push, "the list is pushed in \(tab)")
        }
        // ADR 0025: the coach's "Bekijk je trainingen" lands on Verloop's Trainingen.
        XCTAssertEqual(RouteDecision.of(Route(key: "workouts", arg: ""), from: .coach, onTodayRoot: false), .verloopTrainingen)
        // A workout (Week day, Vandaag, Verloop's list), Kracht and its exercise push in the stack that asked.
        for key in ["workout", "strength", "strength-exercise", "day", "insights"] {
            for tab in AppTab.allCases {
                XCTAssertEqual(RouteDecision.of(Route(key: key, arg: "99002077900"), from: tab, onTodayRoot: tab == .today), .push, "\(key) from \(tab)")
            }
        }
    }

    // ADR 0024 §4.4: every door that pushed Dagboek (the check-in's link, Vandaag's doors, ⌘J, the coach's `journal` link) selects Verloop's
    // Dagboek segment from every tab; only a body region (a page on top of it) still pushes.
    func testEveryDagboekDoorSelectsVerloopDagboek() {
        for tab in AppTab.allCases {
            for arg in ["", "body", "body:add"] {
                XCTAssertEqual(RouteDecision.of(Route(key: "journal", arg: arg), from: tab, onTodayRoot: tab == .today), .verloopDagboek(arg), "journal '\(arg)' from \(tab)")
            }
            for arg in ["body:borst", "body:borst|linkerschouder"] {
                XCTAssertEqual(RouteDecision.of(Route(key: "journal", arg: arg), from: tab, onTodayRoot: tab == .today), .push, "a region '\(arg)' pushes in \(tab)")
            }
        }
    }

    func testTheDagboekRootRuleIsTheSameAsKotlins() {
        // `VerloopHolder.isDagboekRoot` (Kotlin, CoachTabTest) pins the same cases.
        for root in ["", "body", "body:add"] { XCTAssertTrue(RouteDecision.isDagboekRoot(root), root) }
        for page in ["body:borst", "body:borst|linkerschouder", "x"] { XCTAssertFalse(RouteDecision.isDagboekRoot(page), page) }
    }

    func testVandaagSummaryRowsStillSelectEtenAndWeekRootsOnlyFromTheRoot() {
        XCTAssertEqual(RouteDecision.of(Route(key: "food", arg: ""), from: .today, onTodayRoot: true), .selectTab(.food, focusComposer: false))
        XCTAssertEqual(RouteDecision.of(Route(key: "week", arg: ""), from: .today, onTodayRoot: true), .selectTab(.week, focusComposer: false))
        XCTAssertEqual(RouteDecision.of(Route(key: "week", arg: ""), from: .today, onTodayRoot: false), .push, "a page pushed on Vandaag pushes the week")
        XCTAssertEqual(RouteDecision.of(Route(key: "week", arg: "next"), from: .today, onTodayRoot: true), .push, "an argument pushes (the draft door)")
    }

    // #90: the in-page switcher replaces the domain page; every other door from a domain page, and Vandaag's own rows, push.
    func testADomainPageAskingForAnotherDomainPageReplacesItself() {
        let slaap = Route(key: "today", arg: "slaap")
        for d in ["presteren", "herstel"] {
            XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: d), from: .today, onTodayRoot: false, top: slaap), .replaceTop, d)
        }
        XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: "herstel"), from: .today, onTodayRoot: false, top: Route(key: "today", arg: "slaap:focus")), .replaceTop, "the page on show may carry a focus")
    }

    func testOtherDoorsFromADomainPageAndVandaagsRowsPush() {
        let slaap = Route(key: "today", arg: "slaap")
        XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: "herstel:hrv"), from: .today, onTodayRoot: false, top: slaap), .push, "a focus door pushes")
        XCTAssertEqual(RouteDecision.of(Route(key: "week", arg: ""), from: .today, onTodayRoot: false, top: slaap), .push)
        XCTAssertEqual(RouteDecision.of(Route(key: "spot", arg: "x"), from: .today, onTodayRoot: false, top: slaap), .push)
        XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: "herstel"), from: .today, onTodayRoot: true, top: Route(key: "today", arg: "")), .push, "Vandaag's answer row pushes")
        XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: "herstel"), from: .today, onTodayRoot: false), .push, "no top route known pushes")
    }

    // ADR 0025 §3, §7: the coach's link buttons (Kotlin `CoachLinkRoutes` gives the keys and args used here).
    func testCoachLinksSelectTheTabOfTheirContentFromTheCoachTab() {
        XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: ""), from: .coach, onTodayRoot: false), .selectTab(.today, focusComposer: false))
        XCTAssertEqual(RouteDecision.of(Route(key: "food", arg: ""), from: .coach, onTodayRoot: false), .selectTab(.food, focusComposer: false))
        XCTAssertEqual(RouteDecision.of(Route(key: "food", arg: "2026-11-30"), from: .coach, onTodayRoot: false), .selectTab(.food, focusComposer: false), "Eten on a day")
        XCTAssertEqual(RouteDecision.of(Route(key: "week", arg: ""), from: .coach, onTodayRoot: false), .selectTab(.week, focusComposer: false))
        XCTAssertEqual(RouteDecision.of(Route(key: "days", arg: ""), from: .coach, onTodayRoot: false), .selectTab(.days, focusComposer: false))
    }

    func testCoachLinksToPagesPushInTheCoachStack() {
        for (key, arg) in [("weight", ""), ("workout", "99002077900"), ("strength", ""), ("journal", "body:borst")] {
            XCTAssertEqual(RouteDecision.of(Route(key: key, arg: arg), from: .coach, onTodayRoot: false), .push, "\(key) pushes in the Coach tab")
        }
        // The coach's `journal` link (ADR 0025 §3) selects Verloop's Dagboek (ADR 0024 §4.4).
        XCTAssertEqual(RouteDecision.of(Route(key: "journal", arg: ""), from: .coach, onTodayRoot: false), .verloopDagboek(""))
    }

    func testOtherTabsKeepTheirRulesForTabKeys() {
        // Only the Coach tab's links select tabs; a page pushed elsewhere keeps pushing (R4).
        XCTAssertEqual(RouteDecision.of(Route(key: "food", arg: "2026-11-30"), from: .week, onTodayRoot: false), .push)
        XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: "heal:knee"), from: .coach, onTodayRoot: false), .push, "a Vandaag page with an argument is not a link")
    }

    // D82: the workout detail's due-spot row opens `today/heal:<part>`; from Verloop (the workout) and Week it pushes the spot page in that stack.
    func testTheDueSpotDoorPushesTheSpotPageFromVerloopAndWeek() {
        for tab in [AppTab.days, .week] {
            XCTAssertEqual(RouteDecision.of(Route(key: "today", arg: "heal:lower-back"), from: tab, onTodayRoot: false), .push, "the spot page is pushed in \(tab)")
        }
    }

    func testACommandForTheSheetAlreadyUpDoesNothing() {
        var c = SheetCoordinator()
        c.present(.foodAdd("2026-12-01"))
        XCTAssertNil(c.command(.addFood, dirty: false, same: true))
        XCTAssertEqual(c.active, .foodAdd("2026-12-01"), "the add sheet stays")
        XCTAssertNil(c.pending)
    }

    // ADR 0033 section 3.3: the visible tab set, in the fixed order; ⌘1-n follow it; no placeholder.
    func testTheVisibleTabsFollowTheKeysInTheFixedOrder() {
        XCTAssertEqual(AppTab.visible(["today", "coach", "food", "week", "days"]), [.today, .coach, .food, .week, .days])
        XCTAssertEqual(AppTab.visible(["today", "coach", "week", "days"]), [.today, .coach, .week, .days], "Eten off")
        XCTAssertEqual(AppTab.visible(["today", "coach", "days"]), [.today, .coach, .days], "Eten and Week off")
        XCTAssertEqual(AppTab.visible(["today", "energy", "coach", "food", "week", "days"]), [.today, .energy, .coach, .food, .week, .days], "Energie second, in Kotlin's order")
        XCTAssertEqual(AppTab.visible(["energy", "today", "coach", "days"]), [.energy, .today, .coach, .days], "Energie first as the start screen")
        XCTAssertEqual(AppTab.visible(["today", "energy", "coach", "food", "week", "days"], compact: true), [.today, .energy, .coach, .food, .days], "six tabs on a phone: Week leaves the bar")
        XCTAssertEqual(AppTab.visible(["today", "energy", "coach", "week", "days"], compact: true), [.today, .energy, .coach, .week, .days], "five tabs: nothing leaves")
        XCTAssertEqual(RouteDecision.of(Route(key: "week", arg: ""), from: .today, onTodayRoot: true, weekInBar: false), .push, "Gepland pushes Week when the bar has none")
        XCTAssertEqual(RouteDecision.of(Route(key: "week", arg: ""), from: .today, onTodayRoot: true, weekInBar: true), .selectTab(.week, focusComposer: false))
    }

    // #93: five at most in a compact window and in a regular one under 1000 pt; six from 1000 pt; no tab leaves except Week.
    func testTheBarHoldsFiveUnder1000PointsAndSixFrom1000() {
        let six = ["today", "energy", "coach", "food", "week", "days"]
        let five: [AppTab] = [.today, .energy, .coach, .food, .days]
        func bar(compact: Bool, width: CGFloat) -> [AppTab] { AppTab.visible(six, compact: AppTab.fiveAtMost(compact: compact, width: width)) }
        XCTAssertEqual(bar(compact: true, width: 393), five, "iPhone: five, Week gone")
        XCTAssertEqual(bar(compact: true, width: 900), five, "compact wins over a wide window")
        XCTAssertEqual(bar(compact: false, width: 744), five, "iPad mini portrait: five")
        XCTAssertEqual(bar(compact: false, width: 834), five, "iPad 11 inch portrait: five (six hid one behind a chevron)")
        XCTAssertEqual(bar(compact: false, width: 999), five, "just under 1000: five")
        XCTAssertEqual(bar(compact: false, width: 1000), [.today, .energy, .coach, .food, .week, .days], "from 1000: all six")
        XCTAssertEqual(bar(compact: false, width: 0), five, "width not known yet counts as narrow")
        XCTAssertEqual(AppTab.visible(["today", "coach", "food", "week", "days"], compact: AppTab.fiveAtMost(compact: false, width: 744)), AppTab.fiveTabs, "five tabs: nothing leaves at 744")
    }

    func testNoKeysShowAllFiveTabsNeverAnEmptyBar() {
        XCTAssertEqual(AppTab.visible([]), AppTab.fiveTabs)
        XCTAssertEqual(AppTab.visible(["nonsense"]), AppTab.fiveTabs)
    }

    func testATabThatWentOffSelectsVandaagOnlyWhenNoSheetIsUp() {
        let three: [AppTab] = [.today, .coach, .days]
        XCTAssertEqual(AppTab.resolved(.food, visible: three, sheetUp: false), .today)
        XCTAssertEqual(AppTab.resolved(.food, visible: three, sheetUp: true), .food, "the settings sheet is still up: it waits for the close")
        XCTAssertEqual(AppTab.resolved(.coach, visible: three, sheetUp: false), .coach, "a visible tab stays")
    }

    // ADR 0033 E59: a pushed page of a function that went off closes, with everything pushed over it.
    func testAStackKeepsOnlyThePagesBelowTheFirstRouteOfAFunctionThatIsOff() {
        let off: (String) -> Bool = { $0 == "weight" || $0 == "food-target" }
        let stack = [Route(key: "today", arg: "heal:knee"), Route(key: "weight", arg: ""), Route(key: "food-target", arg: "")]
        XCTAssertEqual(Route.pruned(stack, isOff: off), [Route(key: "today", arg: "heal:knee")], "Gewicht and the target pushed from it close")
        XCTAssertEqual(Route.pruned([Route(key: "food-target", arg: "")], isOff: off), [], "nothing remains: the tab root shows")
        XCTAssertEqual(Route.pruned(stack, isOff: { _ in false }), stack, "with everything on no page closes")
    }

    func testAStackWithAnotherPushedPageOverTheOffRouteLosesThatPageToo() {
        let stack = [Route(key: "weight", arg: ""), Route(key: "journal", arg: "body:knee")]
        XCTAssertEqual(Route.pruned(stack, isOff: { $0 == "weight" }), [])
    }

    // ADR 0033 section 3.3: a door or deep link to a function that is off opens Vandaag, no page (`navigate`).
    func testADoorToAFunctionThatIsOffOpensVandaag() {
        let off: (String) -> Bool = { $0.hasPrefix("food") }
        XCTAssertTrue(Route(key: "food-add", arg: "2026-12-01").opensVandaag(isOff: off))
        XCTAssertTrue(Route(key: "food", arg: "").opensVandaag(isOff: off))
        XCTAssertFalse(Route(key: "weight", arg: "").opensVandaag(isOff: off), "Gewicht is on")
        XCTAssertFalse(Route(key: "food", arg: "").opensVandaag(isOff: { _ in false }))
        // The landing `navigate` uses: Vandaag for a hidden route, nil (the route proceeds) for the others.
        XCTAssertEqual(Route(key: "food-target", arg: "").landing(isOff: off), .today)
        XCTAssertNil(Route(key: "weight", arg: "").landing(isOff: off))
    }

    // ---- ADR 0022 D97: the add sheet's stack of food pages (the three pages of Mijn maaltijden and the steps) ----

    private func path(_ keys: String...) -> [Route] { keys.map { Route(key: $0, arg: "") } }

    func testTheMealPagesAreThreeRoutesOfTheStackAndTheStepsAreNot() {
        XCTAssertEqual(FoodStack.mealPages, ["food-meals", "food-meal", "food-meal-change"])
        XCTAssertTrue(FoodStack.isFoodPage("food-meal-change"))
        XCTAssertTrue(FoodStack.isFoodPage("food-amount"))
        XCTAssertFalse(FoodStack.isFoodPage("settings-feedback"))
        XCTAssertFalse(FoodStack.steps.contains("food-meals"), "a meal page is not a step: a back from it never cancels the step")
    }

    func testKotlinsKeysBecomeOnePageEach() {
        XCTAssertEqual(FoodStack.pages(step: "root", meals: FoodStack.keys("meals,meal")), ["food-meals", "food-meal"])
        XCTAssertEqual(FoodStack.pages(step: "root", meals: FoodStack.keys("meal")), ["food-meal"], "a meal from Zoeken has no list under it")
        XCTAssertEqual(FoodStack.pages(step: "root", meals: FoodStack.keys("meals,meal,meal-change")), ["food-meals", "food-meal", "food-meal-change"])
        XCTAssertEqual(FoodStack.pages(step: "root", meals: FoodStack.keys("")), [])
    }

    func testALateEstimateWaitsBehindTheMealPagesAndComesWhenTheyGo() {
        XCTAssertEqual(FoodStack.pages(step: "estimate", meals: ["meals"]), ["food-meals"])
        XCTAssertEqual(FoodStack.pages(step: "estimate", meals: []), ["food-estimate"])
    }

    /// Review M1: the add sheet pushes the meal pages on a wide day too (the door in its root must open something); only the save form and the panel are docked.
    func testTheAddSheetPushesTheMealPagesOnAWideDayToo() {
        XCTAssertEqual(FoodStack.pages(step: "root", meals: ["meals", "meal"]), ["food-meals", "food-meal"])
        XCTAssertEqual(FoodStack.pages(step: "amount", meals: []), ["food-amount"])
    }

    func testTheStackReplacesOnlyTheLeadingFoodPagesAndKeepsAFormOnTop() {
        let feedback = Route(key: "settings-feedback", arg: "")
        let now = path("food-meals", "food-meal") + [feedback]
        XCTAssertEqual(FoodStack.apply(now, pages: ["food-meals"]), path("food-meals") + [feedback])
        XCTAssertEqual(FoodStack.apply([], pages: ["food-meals"]), path("food-meals"))
        XCTAssertEqual(FoodStack.apply(path("food-meals", "food-meal"), pages: []), [])
        XCTAssertEqual(FoodStack.apply(path("food-estimate"), pages: ["food-amount"]), path("food-amount"), "a step is replaced in place")
    }

    func testAPopThatLeavesFewerMealPagesIsTheOnesAndTellsKotlinWhatRemains() {
        let applied = ["meals", "meal", "meal-change"]
        XCTAssertEqual(FoodStack.popTarget(path: path("food-meals", "food-meal"), applied: applied), ["meals", "meal"])
        XCTAssertEqual(FoodStack.popTarget(path: path("food-meals"), applied: ["meals", "meal"]), ["meals"])
        XCTAssertEqual(FoodStack.popTarget(path: [], applied: ["meals", "meal"]), [], "both pages popped at once")
        XCTAssertEqual(FoodStack.popTarget(path: [], applied: ["meal"]), [])
    }

    func testNoPopWhenKotlinOrAWideDayMovedThePages() {
        XCTAssertNil(FoodStack.popTarget(path: path("food-meals", "food-meal"), applied: ["meals", "meal"]), "same pages")
        XCTAssertNil(FoodStack.popTarget(path: path("food-meals", "food-meal"), applied: ["meals"]), "a push is not a pop")
        // the day went wide: the stack applied no meal page, so nothing the path holds can be a pop
        XCTAssertNil(FoodStack.popTarget(path: [], applied: []))
        // pages that are not the bottom of what was applied are not a pop of it
        XCTAssertNil(FoodStack.popTarget(path: path("food-meal"), applied: ["meals", "meal"]))
    }

    func testTheSaveFormIsASheetOnlyWhileTheStoreHoldsOneAndTheDayIsNotWide() {
        XCTAssertEqual(MealSaveRules.sheetDate(open: "2026-12-01", docked: false), "2026-12-01")
        XCTAssertNil(MealSaveRules.sheetDate(open: "2026-12-01", docked: true), "from 940 pt the form is drawn in place")
        XCTAssertNil(MealSaveRules.sheetDate(open: "", docked: false), "no form, no sheet")
        XCTAssertNil(MealSaveRules.sheetDate(open: "", docked: true))
    }

    // ADR 0033 section 3.3: the `+`, its long press and ⌘N are one command; it goes with Eten.
    func testTheAddCommandGoesWithEtenAndNoOtherCommandDoes() {
        XCTAssertFalse(ShellCommand.addFood.isAvailable(foodOn: false))
        XCTAssertTrue(ShellCommand.addFood.isAvailable(foodOn: true))
        for c in [ShellCommand.journal, .fetch, .settings, .tab(.week)] {
            XCTAssertTrue(c.isAvailable(foodOn: false), "\(c) stays with Eten off")
        }
    }
}
