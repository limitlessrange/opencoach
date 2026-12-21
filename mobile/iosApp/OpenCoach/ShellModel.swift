import Foundation

// The shell's plain model (no SwiftUI, no Kotlin): the routes, the tabs, the one sheet and the commands, and the coordinator that
// decides when a sheet may show. Compiled into the app and into the logic tests (`UnitTests/`), so the sheet rules are tested
// without a simulator UI (redesign R5, ADR 0024 §4.1).

struct Route: Hashable {
    let key: String
    let arg: String
}

/// ADR 0024 §4.2 (the coach is the heart of the app): Vandaag · Coach · Eten · Week · Verloop. The Coach root is the chat;
/// Trainingen is a segment of the Verloop root. Dagboek, Wat werkt and Instellingen are never tabs: they are pushed
/// (Instellingen: a sheet). ⌘1–5 follow this order. The raw values are the Compose route keys.
enum AppTab: String, CaseIterable, Identifiable {
    /// ADR 0034: `energy` is the sixth case but never sixth in the bar: Kotlin lists the order (`VisibleTabKeys`: second, or first as the start screen).
    case today, coach, food, week, days, energy
    var id: String { rawValue }
    var symbol: String {
        switch self {
        case .energy: "chart.line.downtrend.xyaxis"
        case .today: "mountain.2"
        case .coach: "bubble.left.and.text.bubble.right"
        case .food: "fork.knife"
        case .week: "calendar"
        case .days: "chart.line.uptrend.xyaxis"
        }
    }
}

extension AppTab {
    /// ADR 0033 section 3.3: the tabs on show for the keys Kotlin lists (`VisibleTabKeys`), in the fixed order Vandaag · Coach · [Eten] ·
    /// [Week] · Verloop. No keys (nothing known) or no key this app knows shows all five: never an empty tab bar.
    static func visible(_ keys: [String], compact: Bool = false) -> [AppTab] {
        // ADR 0034 sections 1.2 and 1.5: the order is Kotlin's (Energie second, or first as the start screen), not the enum's.
        var tabs = keys.compactMap { AppTab(rawValue: $0) }
        // Six tabs (Energie, Eten and Week all on) do not fit a phone: Week leaves the bar and is reached from Vandaag's Gepland row.
        if compact && tabs.count > 5 { tabs.removeAll { $0 == .week } }
        return tabs.isEmpty ? fiveTabs : tabs
    }

    /// The default tab bar: Vandaag · Coach · Eten · Week · Verloop.
    static let fiveTabs: [AppTab] = [.today, .coach, .food, .week, .days]

    /// The tab to show: [current], unless its function went off; then Vandaag. While a sheet is up (the Functies page is in the settings
    /// sheet) the choice waits: Vandaag is selected as the sheet closes.
    static func resolved(_ current: AppTab, visible: [AppTab], sheetUp: Bool) -> AppTab {
        visible.contains(current) || sheetUp ? current : .today
    }
}

extension Route {
    /// ADR 0033 E59: when the visible set changes, a stack keeps the pages below the first route whose function is off (`isOff` is Kotlin's
    /// `RouteIsOff`): that page and everything pushed over it close, so the person lands on the nearest page that remains (Vandaag when
    /// nothing does).
    static func pruned(_ stack: [Route], isOff: (String) -> Bool) -> [Route] {
        guard let first = stack.firstIndex(where: { isOff($0.key) }) else { return stack }
        return Array(stack[..<first])
    }

    /// ADR 0033 section 3.3 "Hidden routes": a door or deep link to a function that is off opens Vandaag and no page.
    func opensVandaag(isOff: (String) -> Bool) -> Bool { isOff(key) }

    /// The tab `navigate` lands on instead of the route (and with no page pushed): Vandaag for a route to a function that is off, else nil.
    func landing(isOff: (String) -> Bool) -> AppTab? { opensVandaag(isOff: isOff) ? .today : nil }
}

extension ShellCommand {
    /// ADR 0033 section 3.3: the `+` (and its long press) and ⌘N add food, so they go with Eten; every other command stays.
    func isAvailable(foodOn: Bool) -> Bool { self == .addFood ? foodOn : true }
}

/// What a page's request for a route does in the shell (ADR 0024 §4.2): a coach door never pushes a second chat, it selects the
/// Coach tab; the tab roots Vandaag's summary rows ask for are selected; "alle van dit type" in the Verloop stack lands on its
/// Trainingen segment; anything else pushes in the stack that asked.
enum RouteDecision: Equatable {
    /// Select that tab at its root. [focusComposer]: the Coach tab's composer takes the focus (the Vandaag line).
    case selectTab(AppTab, focusComposer: Bool)
    /// Pop the Verloop stack to its root and show its Trainingen segment.
    case verloopTrainingen
    /// ADR 0024 §4.4: every Dagboek door selects Verloop › Dagboek (the Verloop stack popped to its root); the argument is where the
    /// segment starts ("", "body" or "body:add").
    case verloopDagboek(String)
    case push

    /// The `journal` arguments that are Dagboek's roots; a body region (`body:<region>[|<part>]`) is a page pushed on top.
    /// Kotlin's `VerloopHolder.isDagboekRoot` is the same rule (a Kotlin test pins its cases).
    static func isDagboekRoot(_ arg: String) -> Bool { arg.isEmpty || arg == "body" || arg == "body:add" }

    /// [onTodayRoot]: the request comes from Vandaag's own root page (not a page pushed on it).
    /// [weekInBar]: false when Week left a phone's bar (ADR 0034 section 1.2): a door to Week then pushes it in the stack that asked.
    static func of(_ next: Route, from tab: AppTab, onTodayRoot: Bool, weekInBar: Bool = true) -> RouteDecision {
        if next.key == "week" && !weekInBar { return .push }
        if next.key == "coach" { return .selectTab(.coach, focusComposer: next.arg == "focus") }
        // ADR 0024 §4.4: the check-in's link, Vandaag's doors, ⌘J and the coach's `journal` link from every tab.
        if next.key == "journal" && isDagboekRoot(next.arg) { return .verloopDagboek(next.arg) }
        // ADR 0025 §3, §7: the coach's link buttons (they come from the Coach tab): a tab's key selects that tab at its root (`food` may
        // carry a date: Eten on that day), "workouts" lands on Verloop's Trainingen; weight, a workout, journal and strength push here.
        if tab == .coach, let other = AppTab(rawValue: next.key), other != .coach, next.arg.isEmpty || other == .food {
            return .selectTab(other, focusComposer: false)
        }
        if next.key == "workouts" && (tab == .days || tab == .coach) { return .verloopTrainingen }
        if let other = AppTab(rawValue: next.key), next.arg.isEmpty, onTodayRoot, other == .food || other == .week {
            return .selectTab(other, focusComposer: false)
        }
        return .push
    }
}

/// Redesign R5: the one sheet on screen. A request while another sheet is up waits for its onDismiss (no timers).
enum ShellSheet: Identifiable, Equatable {
    /// The Settings sheet, opened at its root ("") or at a path of pages ("coach/coach-model").
    case settings(String)
    /// The add flow on a date (ADR 0022 D56).
    case foodAdd(String)
    /// The entry editor of an entry id (D58).
    case foodEdit(String)
    /// R6: a contextual form sheet (a settings form, the profile form, the rep range) opened from a tab stack.
    case form(Route)
    /// The coach opt-in from a tab stack (D42); inside a sheet it is a push instead.
    case optIn
    /// ADR 0022 D97 2: the save form of "Bewaar maaltijd" on a day (the date), from the day page's verb. Never on a wide window (it is drawn in place then).
    case mealSave(String)

    var id: String {
        switch self {
        case .settings: "settings"
        case .foodAdd(let d): "foodAdd:\(d)"
        case .foodEdit(let e): "foodEdit:\(e)"
        case .mealSave(let d): "mealSave:\(d)"
        case .form(let r): "form:\(r.key):\(r.arg)"
        case .optIn: "optIn"
        }
    }
}

/// R11: what a menu command asks of the shell (the commands live on the Scene, the state in the Shell).
enum ShellCommand: Equatable {
    case tab(AppTab)
    case addFood
    case journal
    case fetch
    case settings
}

/**
 * R5 + ADR 0024 §4.1: one sheet at a time.
 *
 * - [active] is what the `.sheet(item:)` binding shows. It is nil while no sheet is asked, and already nil while the old sheet
 *   still animates away, so it never decides alone whether a new sheet may show.
 * - [shown] is the sheet on screen until its `onDismiss` ran; cleanup (SettingsClosed, FoodAddClosed, …) is done by this one.
 * - [pending] waits for [shown] to be gone: a sheet asked by a page, or a command.
 *
 * A sheet shows at once only when nothing is up AND nothing is still going (`active == nil && shown == nil`); else it waits and
 * the current sheet is asked to go (step-B review: a request during the dismiss animation used to show at once, so the old
 * sheet's onDismiss cleaned up the new one). A command never dismisses a sheet with unsaved edits: it is ignored then; a clean
 * sheet is asked to go and the command runs after it.
 */
struct SheetCoordinator {
    var active: ShellSheet?
    private(set) var shown: ShellSheet?
    private(set) var pending: Pending?

    enum Pending: Equatable {
        case sheet(ShellSheet)
        case command(ShellCommand)
    }

    /// True while a sheet is on screen or still going away.
    var busy: Bool { active != nil || shown != nil }

    /// A sheet asked for. Returns true when it shows now (the caller then sets up that sheet's stack); false when it waits for
    /// the current sheet (or is the sheet already up).
    @discardableResult
    mutating func present(_ s: ShellSheet) -> Bool {
        if !busy {
            shown = s
            active = s
            return true
        }
        if active == s { return false }
        pending = .sheet(s)
        active = nil
        return false
    }

    /// A menu command (⌘N, ⌘,, ⌘J, ⌘1–5). Returns the command when it runs now (no sheet), nil when it was ignored (the sheet
    /// has unsaved edits, [dirty]) or waits for the sheet to go. [same] = the command would show the sheet that is already up
    /// (⌘N over the add sheet): nothing happens.
    mutating func command(_ c: ShellCommand, dirty: Bool, same: Bool = false) -> ShellCommand? {
        if !busy { return c }
        if dirty || same { return nil }
        pending = .command(c)
        active = nil
        return nil
    }

    /// Closes the sheet on screen (Klaar, Annuleren, a save that closes).
    mutating func close() { active = nil }

    /// The sheet's onDismiss: which sheet went (for its cleanup) and what waited for it (run it now).
    mutating func dismissed() -> (closed: ShellSheet?, next: Pending?) {
        let closed = shown
        let next = pending
        shown = nil
        pending = nil
        return (closed, next)
    }
}

// MARK: - ADR 0022 D97: the add sheet's stack of food pages

/// The add sheet's pushed food pages: the steps (amount, recipe, estimate, scan, own) and the three pages of "Mijn maaltijden" (`food-meals`,
/// `food-meal`, `food-meal-change`). Kotlin is the truth: the store decides which pages exist (`foodStep` and the meal stack's keys), the native stack
/// follows it, and a native pop (the bar's back, the edge swipe) is told to Kotlin, which answers with the pages it still shows.
enum FoodStack {
    static let steps: Set<String> = ["food-amount", "food-recipe", "food-estimate", "food-scan", "food-own"]
    static let mealPages: Set<String> = ["food-meals", "food-meal", "food-meal-change"]

    static func isFoodPage(_ key: String) -> Bool { steps.contains(key) || mealPages.contains(key) }

    /// The meal stack's keys as Kotlin sends them (`meals,meal`), "" = none.
    static func keys(_ text: String) -> [String] { text.isEmpty ? [] : text.split(separator: ",").map(String.init) }

    /// The meal keys (`meals`, `meal`, `meal-change`) of [pages], a list of route keys.
    static func mealKeys(of pages: [String]) -> [String] {
        pages.filter { mealPages.contains($0) }.map { String($0.dropFirst("food-".count)) }
    }

    /// The route keys the stack should hold for the add flow: the meal pages when there are some (a late estimate waits behind them), else the pushed step.
    /// The add sheet pushes the meal pages whether the day is wide or not (a wide day's docked panel stays at its root while the sheet is open; review M1).
    static func pages(step: String, meals: [String]) -> [String] {
        if !meals.isEmpty { return meals.map { "food-" + $0 } }
        return step == "root" ? [] : ["food-" + step]
    }

    /// [path] with its leading run of food pages replaced by [pages] (a page asked for on top of them, the feedback form, stays on top).
    static func apply(_ path: [Route], pages: [String]) -> [Route] {
        let rest = path.drop(while: { isFoodPage($0.key) })
        return pages.map { Route(key: $0, arg: "") } + rest
    }

    /// A native pop: [path] now holds fewer meal pages than the stack last applied ([applied], their keys), the same pages from the bottom. The keys that
    /// remain are what Kotlin goes back to; nil = no pop (Kotlin moved the pages itself, or the window went wide and the pages were dropped).
    static func popTarget(path: [Route], applied: [String]) -> [String]? {
        let now = mealKeys(of: path.map(\.key))
        guard now.count < applied.count, Array(applied.prefix(now.count)) == now else { return nil }
        return now
    }
}

/// Whether the save form of "Bewaar maaltijd" is a sheet: only when the store holds an open form ([open] = its date, "" = none) and the day page does
/// not draw it in place (from 940 pt it does, in the day's column).
enum MealSaveRules {
    static func sheetDate(open: String, docked: Bool) -> String? { open.isEmpty || docked ? nil : open }
}

// MARK: - The "safari" route

/// The external pages a Compose page may open in the in-app Safari view (route key "safari"), for the sheets and the onboarding cover.
/// A new link constant in Kotlin needs its host here, else the tap does nothing.
enum ExternalPages {
    /// Garmin's token page (ADR 0021 R32) and Perplexity's key console (R48).
    static let hosts: Set<String> = ["connect.garmin.com", "console.perplexity.ai"]

    /// The page to open for a "safari" route's argument: https on exactly one of [hosts] and no userinfo, else nil.
    static func url(_ arg: String) -> URL? {
        guard let url = URL(string: arg), url.scheme == "https", url.user == nil, let host = url.host, hosts.contains(host) else { return nil }
        return url
    }
}

// MARK: - ADR 0032 section 12: a screenshot offers feedback (the shell's rules as pure functions)

enum ScreenshotRules {
    /// The route key of the feedback form (settings page `feedback`).
    static let feedbackForm = "settings-feedback"

    /// The screen a screenshot would show, as the route whose key becomes the issue's `page` (section 12.2). nil = ignore the screenshot
    /// (section 12.7): the entry editor and the opt-in sheet have no stack to push the form on, and a sheet that is closing is not a screen.
    /// [sheet] is the sheet the binding shows (nil = none asked), [sheetBusy] one still on screen or going away, [sheetTop] the top of its
    /// stack, [tabTop] the top of the selected tab's stack (its root when empty).
    static func screen(sheet: ShellSheet?, sheetBusy: Bool, sheetTop: Route?, tabTop: Route) -> Route? {
        guard let sheet else { return sheetBusy ? nil : tabTop }
        switch sheet {
        case .foodEdit, .optIn, .mealSave: return nil
        case .settings: return sheetTop ?? Route(key: "settings", arg: "")
        case .foodAdd: return sheetTop ?? Route(key: "food-add", arg: "")
        case .form(let r): return sheetTop ?? r
        }
    }

    /// Whether a capture counts (section 12.1) and whether "Feedback geven" may still open (section 12.8): the app is active, past onboarding,
    /// the screen is one that counts and it is not the feedback form itself. The same answer is asked before drawing, after encoding and at the tap.
    static func counts(appActive: Bool, onboarding: Bool, screen: Route?) -> Bool {
        guard appActive, !onboarding, let screen else { return false }
        return screen.key != feedbackForm
    }

    /// A sheet that closed (by Klaar, a swipe or a save) held the feedback form: leaving it clears its draft (section 11.5, 12.8).
    static func closingLeavesFeedbackForm(closed: ShellSheet?, path: [Route]) -> Bool {
        if path.contains(where: { $0.key == feedbackForm }) { return true }
        if case .form(let r)? = closed { return r.key == feedbackForm }
        return false
    }

    /// A dirty feedback form blocks the swipe on any sheet that can hold it (section 12.8).
    static func blocksSwipe(formDirty: Bool, sheetTop: Route?) -> Bool {
        formDirty && sheetTop?.key == feedbackForm
    }
}

// MARK: - ADR 0033 section 9 (D94): the first-run flow's cover

/// The presentation logic of the onboarding cover: the stack of steps for the step the shared store says, what a native back means, where the
/// flow lands. The shared store (`OnboardingStore`) is the truth for whether the cover is open and at which step; the stack follows it.
enum OnboardingFlow {
    /// Welkom is the root of the cover's stack; the other steps are pushed in this order.
    static let steps = ["welcome", "garmin", "functions", "coach"]
    /// Pages the cover pushes above the coach step: the Taalmodel form of "Koppel een model" and its list of models.
    static let modelPages = ["settings-coach-model", "settings-coach-model-pick"]

    static func isStep(_ key: String) -> Bool { steps.contains(key) }

    /// A step key this app knows, else Welkom (an unknown step is Welkom).
    static func known(_ key: String) -> String { isStep(key) ? key : "welcome" }

    /// The pushed steps above the root for [step]: Welkom none, Stap 1 [garmin], Stap 3 [garmin, functions, coach].
    static func pushed(for step: String) -> [String] {
        let i = steps.firstIndex(of: known(step)) ?? 0
        return Array(steps.dropFirst().prefix(i))
    }

    /// The stack for the store's [step]: the steps, plus the model pages the person has open above step 3 (any other step drops them).
    static func stack(for step: String, keeping current: [String]) -> [String] {
        let base = pushed(for: step)
        return known(step) == "coach" ? base + current.filter { modelPages.contains($0) } : base
    }

    /// The step a stack shows: its last step page (Welkom when none is pushed). A native back that pops this page asks the store for it.
    static func step(of stack: [String]) -> String {
        stack.last(where: { isStep($0) }) ?? "welcome"
    }

    /// True when [new] is [old] with one or more pages popped (a native back or the edge swipe), not a change the store made.
    static func isPop(from old: [String], to new: [String]) -> Bool {
        new.count < old.count && Array(old.prefix(new.count)) == new
    }

    /// The Compose route of a page in the stack: a step page hosts `onboarding` with the step key; the model pages are the settings routes.
    static func route(_ page: String) -> Route {
        isStep(page) ? Route(key: "onboarding", arg: page) : Route(key: page, arg: "")
    }

    /// Where the flow lands when it closes: the Coach tab when Kotlin says "coach" (step 3 finished with the coach switched on), else Vandaag.
    static func landing(_ answer: String) -> AppTab { answer == "coach" ? .coach : .today }
}
