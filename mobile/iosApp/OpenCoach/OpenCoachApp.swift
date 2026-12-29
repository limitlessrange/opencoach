import SwiftUI
import SafariServices
import OpenCoachKit

// The native shell (design v4 §9 P1; ADR 0012 amendment 2026-11-23; redesign step B, ADR 0024, docs/redesign.md §6): a
// SwiftUI TabView (.sidebarAdaptable) with one NavigationStack per tab; every screen is a Compose ComposeUIViewController.
// State lives in the Kotlin AppHost, so a tab switch or a pop never loses it. AccentColor (asset catalog) = Volt `accent-text`
// (v5 §3) in four variants; .tint(AccentColor) everywhere, so nothing draws system blue (D11).

/// "Gooi weg" asked for: the draft plan and whether an accepted plan stays (it picks the consequence line).
struct DiscardAsk: Identifiable {
    let id: Int64
    let keep: Bool
}

// Route, AppTab, ShellSheet, ShellCommand and the one-sheet SheetCoordinator live in ShellModel.swift (logic-tested).

/// The bridge from the Scene's `.commands` to the Shell (a new value per press, so the same command twice still arrives), and the
/// shell's words the menu titles use: the Shell refreshes them after a Taal change, so the menu follows without a relaunch.
final class ShellBus: ObservableObject {
    @Published var command: (ShellCommand, UUID)?
    @Published var words: [String: String] = ScreenViewControllerKt.ShellWords()
    /// ADR 0033 section 3.3: the tabs on show (⌘1-n follow them) and whether Eten is on (the `+`, its long press and ⌘N go with it). The last
    /// answer stays while a re-read runs; all on after a failed read and on a first launch.
    @Published var keys: [String] = ScreenViewControllerKt.VisibleTabKeys()
    /// The tabs at regular width, in Kotlin's order (ADR 0034: Energie second, or first as the start screen). A phone's bar is `Shell.tabs`.
    var visible: [AppTab] { AppTab.visible(keys) }
    /// The tabs the Shell's bar shows right now (a compact window drops Week with six): ⌘1-n follow these, so a shortcut never names a tab that is not there.
    @Published var barTabs: [AppTab]?
    var shortcutTabs: [AppTab] { barTabs ?? visible }
    /// ADR 0034 section 1.5: "Grote letters en veel contrast" (Dynamic Type from AX1 in the native bars; Compose follows the same flag).
    @Published var largeText = false
    /// ADR 0034 section 17: "Licht of donker" ("SYSTEM", "DARK", "LIGHT") and "Kleur" ("VOLT", "FLARE", "PULSE"); the cached values at start,
    /// then the shared store's answer.
    @Published var colourMode = ScreenViewControllerKt.CurrentColourMode()
    @Published var accent = ScreenViewControllerKt.CurrentAccent()
    /// SYSTEM follows the phone (nil); DARK and LIGHT force the scheme of every window, Compose pages included.
    var colourScheme: ColorScheme? {
        switch colourMode {
        case "DARK": return .dark
        case "LIGHT": return .light
        default: return nil
        }
    }
    /// The shell's tint: every accent (Volt too: the `AccentColor` asset does not know the app's own switch) takes its `accentText` from the shared colours
    /// for the current appearance (dark/light, Increase Contrast or "Grote letters en veel contrast"), so no hex lives in Swift (#92).
    var tint: Color {
        let name = accent
        let large = largeText
        return Color(uiColor: UIColor { traits in
            uiColor(argb: ScreenViewControllerKt.AccentTextArgb(accent: name, dark: traits.userInterfaceStyle == .dark, highContrast: traits.accessibilityContrast == .high || large))
        })
    }
    /// ADR 0034 section 1.3: "energy" once after the first display answer when Energie is the start screen; the Shell takes it.
    @Published var launchTab: String?
    @Published var foodOn: Bool = ScreenViewControllerKt.FoodOn()
    /// Gewicht has no tab: a pushed Gewicht page closes when this goes false (E59), though `visible` does not change.
    @Published var weightOn: Bool = true
    /// ADR 0033 section 9: whether the first-run cover is open and at which step (the shared store's answer; false after a logout, as the new
    /// stores have no flow).
    @Published var onboardingShow = false
    @Published var onboardingStep = "welcome"
    private var observations: [AuthObservation] = []
    init() {
        observations = [
            ScreenViewControllerKt.ObserveOnboarding { [weak self] show, step in
                self?.onboardingShow = show.boolValue
                self?.onboardingStep = step
            },
            ScreenViewControllerKt.ObserveVisibleTabs { [weak self] keys in self?.keys = keys },
            ScreenViewControllerKt.ObserveLargeText { [weak self] on in self?.largeText = on.boolValue },
            ScreenViewControllerKt.ObserveAppearance { [weak self] mode, accent in
                self?.colourMode = mode
                self?.accent = accent
            },
            ScreenViewControllerKt.ObserveLaunchTab { [weak self] tab in self?.launchTab = tab },
            ScreenViewControllerKt.ObserveFoodOn { [weak self] on in self?.foodOn = on.boolValue },
            ScreenViewControllerKt.ObserveWeightOn { [weak self] on in self?.weightOn = on.boolValue },
        ]
    }
    func send(_ c: ShellCommand) { command = (c, UUID()) }
}

/** The three domain pages share one switcher in the navigation bar (D23). */
private let domains = RouteDecision.domains

/// #92 (p1-app-rulings): the shell's colours are the page's: Kotlin owns the values (`ShellBgArgb`, `ShellSurfaceArgb`, `AccentTextArgb`, from the four
/// palettes of `Colors.kt`), Swift only picks the palette: dark or light from the trait, high contrast from the system's Increase Contrast OR the
/// app's "Grote letters en veel contrast" (`largeText`), as Compose's `PlatformA11y.withLargeText` does. No hex lives here.
private func uiColor(argb: Int64) -> UIColor {
    UIColor(red: CGFloat((argb >> 16) & 0xFF) / 255, green: CGFloat((argb >> 8) & 0xFF) / 255, blue: CGFloat(argb & 0xFF) / 255, alpha: 1)
}

/// The canvas (`bg`), behind Compose's first frame and as the opaque bar background (R3).
func shellBg(largeText: Bool) -> UIColor {
    UIColor { traits in
        uiColor(argb: ScreenViewControllerKt.ShellBgArgb(dark: traits.userInterfaceStyle == .dark, highContrast: traits.accessibilityContrast == .high || largeText))
    }
}

/// The panel (`surface`) of a native list on the canvas.
func shellSurface(largeText: Bool) -> UIColor {
    UIColor { traits in
        uiColor(argb: ScreenViewControllerKt.ShellSurfaceArgb(dark: traits.userInterfaceStyle == .dark, highContrast: traits.accessibilityContrast == .high || largeText))
    }
}

@main
struct OpenCoachApp: App {
    /// ADR 0050: Apple's device token and the notification center's delegate (taps, banners with the app open).
    @UIApplicationDelegateAdaptor(PushAppDelegate.self) private var pushDelegate
    @StateObject private var bus = ShellBus()
    private var words: [String: String] { bus.words }

    var body: some Scene {
        WindowGroup {
            Group {
                #if DEBUG
                if ProcessInfo.processInfo.arguments.contains("-composeChrome") {
                    // The Compose chrome (P1b fallback), kept for comparison and the JVM snapshots (Debug builds only).
                    ComposeRoot().ignoresSafeArea()
                } else {
                    Root()
                }
                #else
                Root()
                #endif
            }
            .environmentObject(bus)
            // ADR 0034 section 17: the person's colour mode and accent, from the first frame (cached) on; the login screens follow too.
            .preferredColorScheme(bus.colourScheme)
            .tint(bus.tint)
            .onAppear { StartClock.report() }
        }
        // R11 (ADR 0024 §2): the keyboard commands in the menu bar and the ⌘-hold overlay, titled with existing words.
        .commands {
            CommandGroup(replacing: .newItem) {
                if bus.foodOn { Button(words["foodAdd"] ?? "") { bus.send(.addFood) }.keyboardShortcut("n", modifiers: .command) }
                Button(words["journal"] ?? "") { bus.send(.journal) }.keyboardShortcut("j", modifiers: .command)
            }
            CommandGroup(replacing: .appSettings) {
                Button(words["settings"] ?? "") { bus.send(.settings) }.keyboardShortcut(",", modifiers: .command)
            }
            CommandGroup(before: .toolbar) {
                ForEach(Array(bus.shortcutTabs.enumerated()), id: \.offset) { i, t in
                    Button(words[t.rawValue] ?? t.rawValue) { bus.send(.tab(t)) }
                        .keyboardShortcut(KeyEquivalent(Character("\(i + 1)")), modifiers: .command)
                }
                Button(words["fetchNow"] ?? "") { bus.send(.fetch) }.keyboardShortcut("r", modifiers: .command)
            }
        }
    }
}

/// ADR 0018: the session check decides between nothing yet, the login screen and the app. The Shell is created anew
/// after every login, so one user's state never shows for the next.
struct Root: View {
    @State private var auth = "checking"
    @State private var observation: AuthObservation?
    /// ADR 0050 A6: a tap on a notification that comes while nobody is logged in is dropped, never kept for a later login.
    @ObservedObject private var taps = PushTapInbox.shared

    private func dropTapWhenLoggedOut() {
        guard let tap = taps.current() else { return }
        if PushTapRules.step(auth: auth, onboarding: false, sheetBusy: false, dirty: false) == .drop { taps.finish(tap) }
    }

    var body: some View {
        Group {
            switch auth {
            case "ready": Shell()
            case "login":
                ComposeScreen(route: Route(key: "login", arg: ""), onNavigate: { _ in }, onBack: {}, onSettings: {})
                    .ignoresSafeArea()
            case "mustchange":
                // ADR 0019 U9, R32: the first-login password form (Uitloggen | title | Opslaan), no link and no data calls.
                MustChangeView()
            default:
                // R12: a quiet checking state (spinner and one line), never a blank screen.
                CheckingView()
            }
        }
        .onAppear {
            guard observation == nil else { return }
            // ADR 0050 A4: before the login check, not in the Shell: a login the server refuses at a cold start must find the bridge to forget the keys,
            // the registration and the lock screen, and `AppForeground` (the start check) must find it too.
            ScreenViewControllerKt.SetDevicePush(push: DevicePushImpl.shared)
            observation = ScreenViewControllerKt.ObserveAuth { state in auth = state }
            ScreenViewControllerKt.StartAuth()
        }
        .onChange(of: auth) { _, _ in dropTapWhenLoggedOut() }
        .onChange(of: taps.pending) { _, _ in dropTapWhenLoggedOut() }
        .onDisappear {
            observation?.cancel()
            observation = nil
        }
    }
}

/// The title of a form's bar (design pass S5, #194.1): one headline line when it fits; else two centred lines at the subheadline size (HIG: a long
/// title may wrap in an inline bar), shrinking a little more only when even that does not fit. It never truncates.
struct BarTitle: View {
    let text: String

    var body: some View {
        ViewThatFits(in: .horizontal) {
            Text(text).font(.headline).lineLimit(1)
            Text(text).font(.subheadline.weight(.semibold)).lineLimit(2).multilineTextAlignment(.center)
                .minimumScaleFactor(0.8).fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}

/// R12: the checking state before a login. Its "server too old" screen has one link, which opens in the in-app Safari sheet as every
/// other external link does (#172).
struct CheckingView: View {
    @State private var safari: SafariItem?

    var body: some View {
        ComposeScreen(route: Route(key: "checking", arg: ""), onNavigate: navigate, onBack: {}, onSettings: {})
            .ignoresSafeArea()
            .sheet(item: $safari) { item in SafariView(url: item.url).ignoresSafeArea() }
    }

    private func navigate(_ next: Route) {
        switch next.key {
        case "safari":
            if let url = ExternalPages.url(next.arg) { safari = SafariItem(url: url) }
        default:
            break
        }
    }
}

/// ADR 0019 U9 + ADR 0021 R32: "choose your own password" as a form page in the app's own grammar: the bar's cancel is
/// "Uitloggen" (the only way out besides saving), Opslaan commits; a ProgressView takes its slot while the request runs.
struct MustChangeView: View {
    @EnvironmentObject private var bus: ShellBus
    @State private var words: [String: String] = ScreenViewControllerKt.ShellWords()
    @State private var saving = false
    @State private var observation: AuthObservation?

    var body: some View {
        NavigationStack {
            ComposeScreen(route: Route(key: "mustchange", arg: ""), onNavigate: { _ in }, onBack: {}, onSettings: {})
                .ignoresSafeArea()
                .navigationTitle(words["firstLoginTitle"] ?? "")
                .navigationBarTitleDisplayMode(.inline)
                .toolbarBackground(Color(uiColor: shellBg(largeText: bus.largeText)), for: .navigationBar)
                .toolbarBackground(.visible, for: .navigationBar)
                .toolbar {
                    ToolbarItem(placement: .principal) { BarTitle(text: words["firstLoginTitle"] ?? "") }
                    ToolbarItem(placement: .cancellationAction) {
                        Button(words["logOut"] ?? "") { ScreenViewControllerKt.AuthLogout() }.disabled(saving)
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        if saving {
                            ProgressView().accessibilityLabel(words["saving"] ?? "").accessibilityValue("")
                        } else {
                            Button(words["save"] ?? "") { ScreenViewControllerKt.FormSave(onDone: {}) }.fontWeight(.semibold)
                        }
                    }
                }
        }
        .tint(bus.tint)
        .onAppear {
            if observation == nil { observation = ScreenViewControllerKt.ObserveSaving { s in saving = s.boolValue } }
        }
        .onDisappear {
            observation?.cancel()
            observation = nil
        }
    }
}

/// The calls and answers a settings page can ask of the shell besides pushing: a native confirmation, Garmin's own page.
struct ConfirmAsk: Identifiable {
    let id = UUID()
    let title: String
    let verb: String
    /// The consequence, when the title names the item ("Werk verwijderen?").
    let message: String?
}

struct SafariItem: Identifiable {
    let id = UUID()
    let url: URL
}

/// A key page (`ExternalPages`) in an in-app Safari view over the sheet; "Gereed" returns to the same form (R32, D52).
struct SafariView: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> SFSafariViewController { SFSafariViewController(url: url) }
    func updateUIViewController(_ controller: SFSafariViewController, context: Context) {}
}

/// ADR 0021 R34: the model list of the Taalmodel form. Rows are the provider's ids (the current one checked), the last row is
/// "Ander model…"; a picked row sets the value on the form under this page (Opslaan does the PUT). The page is pushed only once the
/// form has the list (D66): loading and failures happen in place on the form's Model field. The colours are the app's tokens
/// (`bg` behind, `surface` rows), not the system grouped greys.
struct ModelPickerPage: View {
    let words: [String: String]
    let close: () -> Void
    @State private var state: ModelPickState?
    @State private var observation: AuthObservation?
    @State private var query = ""

    @EnvironmentObject private var bus: ShellBus
    /// #92: the page's `surface` of the four palettes (the #161816 here was from an older design).
    private var surface: Color { Color(uiColor: shellSurface(largeText: bus.largeText)) }

    var body: some View {
        let shown = (ScreenViewControllerKt.ModelPickerVisible(query: query) as [String])
        List {
            if state?.backup == true {
                // ADR 0021 R39.5: the Reservemodel list starts with "Geen" (no backup); checked while the row is empty.
                Button {
                    ScreenViewControllerKt.ModelPickerNone()
                    close()
                } label: {
                    HStack {
                        Text(words["model.fallbackNone"] ?? "")
                        Spacer()
                        if state?.current.isEmpty == true { Image(systemName: "checkmark") }
                    }
                }
                .foregroundStyle(.primary)
                .accessibilityAddTraits(state?.current.isEmpty == true ? .isSelected : [])
                .listRowBackground(surface)
            }
            ForEach(shown, id: \.self) { id in
                Button {
                    ScreenViewControllerKt.ModelPickerPick(id: id)
                    close()
                } label: {
                    HStack {
                        Text(id)
                        Spacer()
                        if id == state?.current { Image(systemName: "checkmark") }
                    }
                }
                .foregroundStyle(.primary)
                .accessibilityAddTraits(id == state?.current ? .isSelected : [])
                .listRowBackground(surface)
            }
            Button(words["model.other"] ?? "") {
                ScreenViewControllerKt.ModelPickerOther(query: query)
                close()
            }
            .foregroundStyle(.primary)
            .listRowBackground(surface)
        }
        .scrollContentBackground(.hidden)
        .background(Color(uiColor: shellBg(largeText: bus.largeText)))
        .searchable(text: $query, prompt: words["model.search"] ?? "")
        .onAppear {
            if observation == nil { observation = ScreenViewControllerKt.ObserveModelPicker { s in state = s } }
        }
        .onDisappear {
            observation?.cancel()
            observation = nil
            ScreenViewControllerKt.ModelPickerLeft()
        }
    }
}

/// The add flow's pushed steps (the store decides when one is on screen; native back = cancel).
private let foodSteps = FoodStack.steps

struct Shell: View {
    @EnvironmentObject private var bus: ShellBus
    @State private var tab: AppTab = Shell.startTab()
    @State private var paths: [AppTab: [Route]] = [:]
    @State private var words: [String: String] = ScreenViewControllerKt.ShellWords()
    /// R6: the routes that are forms (one list, in Kotlin): a contextual form sheet from a tab stack, a push inside a sheet.
    private let formRoutes: Set<String> = Set(ScreenViewControllerKt.ShellFormRoutes() as [String])
    // R5: one sheet at a time (the coordinator: what shows, what is still going, what waits) and the sheet's stack.
    @State private var sheets = SheetCoordinator()
    @State private var sheetPath: [Route] = []
    /// A contextual profile form was saved (its dismissal then keeps the "Opgeslagen." notice).
    @State private var formSaved = false
    /// The `+` menu's Scan: the scanner starts once the add sheet is up.
    @State private var scanOnAppear = false
    /// R3: titles a page hands over once its data is there (a workout's name), by route.
    @State private var titles: [Route: String] = [:]
    @State private var formDirty = false
    @State private var dirtyObservation: AuthObservation?
    @State private var discard: DiscardAsk?
    @State private var savingObservation: AuthObservation?
    @State private var saving = false
    @State private var confirmAsk: ConfirmAsk?
    @State private var safari: SafariItem?
    @State private var canSave = false
    /// The route whose "discard this form?" question is open (one binding per route, `discardBinding`).
    @State private var discardAsk: Route?
    @State private var canSaveObservation: AuthObservation?
    /// ADR 0032 §11.5: whether the feedback info allows the ⚙ long-press item (observed, not read once), and whether the form shows its sent line.
    @State private var feedbackAvailable = false
    @State private var feedbackAvailableObservation: AuthObservation?
    @State private var feedbackSent = false
    @State private var feedbackSentObservation: AuthObservation?
    /// ADR 0032 §12.3: whether the shared store offers a screenshot (the bar shows exactly then).
    @State private var feedbackCaptureObservation: AuthObservation?
    @State private var foodStepObservation: AuthObservation?
    /// ADR 0022 D97: the add sheet's stack follows Kotlin's step and its meal pages; the save form is a sheet while the store holds one and the day is not wide.
    @State private var foodStep = "root"
    @State private var mealKeys: [String] = []
    /// The meal keys the stack was last set to (a pop that leaves fewer of them is the person's: Kotlin is told).
    @State private var mealApplied: [String] = []
    @State private var mealsBusy = false
    @State private var mealsDocked = false
    @State private var mealSaveOpen = ""
    /// The save sheet closes because the day went wide (or the form closed itself): the form is not dropped then.
    @State private var mealSaveKeep = false
    @State private var mealObservations: [AuthObservation] = []
    @State private var commitLabel = ""
    @State private var commitObservation: AuthObservation?
    @State private var started = false
    /// ADR 0024 §4.2: the Vandaag line asked for the Coach composer's focus; it is handed to Compose only once the Coach tab is on
    /// screen (a Coach ComposeView that already exists is hidden until then and would take the request without being able to focus).
    @State private var coachFocusPending = false
    /// ADR 0050 A6: a tap on a notification waits here until the shell may open its page (`PushTapRules`); [pushAsk] is the url of one that asks first (a form is open).
    @ObservedObject private var taps = PushTapInbox.shared
    @State private var pushAsk: PushAsk?
    /// The tap whose page Kotlin has not answered yet (the functions are not read), with where the person was when it began; and whether a recheck is already planned.
    @State private var pushAsking: PushTapAsking?
    @State private var pushRecheck = false
    /// A tap opened a page in this Shell: the start screen Energie no longer applies (it is the person's choice of page that wins).
    @State private var pushOpened = false
    private static let scanner = ScannerImpl()
    /// ADR 0029: the camera and the photo library behind the "Foto" buttons (Beschrijven and the Coach composer).
    private static let photoPicker = PhotoPickerImpl()
    /// ADR 0023: EventKit behind the shared "Agenda's op deze iPhone" section; it also forwards `EKEventStoreChanged`.
    private static let deviceCalendars = DeviceCalendarsImpl()
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.scenePhase) private var scenePhase
    /// ADR 0024 §4.1: on regular width (iPad) the toolbar trio has no spacer and the order `+` · Coach · Instellingen.
    @Environment(\.horizontalSizeClass) private var sizeClass

    /// #90: the domain switcher stands in the page, not in the bar (`DomainSwitcher.inPage`).
    private var domainSwitcherInPage: Bool {
        DomainSwitcher.inPage(compact: sizeClass == .compact, accessibilitySize: typeSize.isAccessibilitySize, largeText: bus.largeText)
    }

    /// `-initialTab` (README): a tab key; the pages that left the tab bar start on Vandaag with that page pushed.
    private static func startTab() -> AppTab {
        #if !DEBUG
        return .today // the debug start arguments work in Debug builds only (README)
        #else
        let t = UserDefaults.standard.string(forKey: "initialTab") ?? ""
        // `workouts` (Trainingen) is a segment of Verloop now (ADR 0024 §4.2); the segment itself follows the same argument in Kotlin.
        // Dagboek is Verloop's third segment (ADR 0024 §4.4): its debug start tabs `journal` and `body` start there too.
        if t == "workouts" || t == "journal" || t == "body" { return .days }
        return AppTab(rawValue: t) ?? .today
        #endif
    }

    /// The tab bar: Kotlin's keys in its order; on a phone-width window Week leaves it when Energie, Eten and Week would make six (ADR 0034 section 1.2).
    /// #93: also in a regular window under 1000 pt (iPad portrait, Split View, Stage Manager): five at most, so no tab hides behind a chevron.
    private var tabs: [AppTab] { AppTab.visible(bus.keys, compact: AppTab.fiveAtMost(compact: sizeClass == .compact, width: windowWidth)) }
    @State private var windowWidth: CGFloat = 0

    /// ADR 0034 section 1.3: the app opens on Energie when it is the start screen: once, unless the person already chose another tab.
    private func applyLaunchTab() {
        guard bus.launchTab == "energy", tabs.contains(.energy) else { return }
        // ADR 0050 A6: a tap on a notification (waiting, or already opened) chose its own page: the start screen is used up without taking it away.
        let tapHandled = pushOpened || taps.current() != nil
        if LaunchTabRules.switchesToEnergy(tab: tab, sheetUp: sheets.active != nil, todayPathEmpty: (paths[.today] ?? []).isEmpty, tapHandled: tapHandled) { tab = .energy }
        bus.launchTab = nil
        ScreenViewControllerKt.TakeLaunchTab()
    }

    // Two bodies: with the push modifiers on the same chain the type checker gave up (`shell` is the old body, unchanged).
    var body: some View {
        shell
            // ADR 0050 A6: a tap on a notification (also the one that started the app): opened when the rules say so; the first-run flow closing is such a moment.
            .onChange(of: taps.pending, initial: true) { _, _ in handlePushTap() }
            // The flow closing: its landing tab first (not when a tap waits: that page wins), then the tap, in this order only.
            .onChange(of: bus.onboardingShow) { old, shown in
                let answer = shown ? "" : ScreenViewControllerKt.OnboardingLanding()
                if old && !shown, let landing = OnboardingFlow.landing(answer, tapWaiting: taps.current() != nil) { tab = landing }
                if !shown { handlePushTap() }
            }
            // A form that was saving has finished: a tap that waited for it goes on.
            .onChange(of: saving) { _, now in if !now { handlePushTap() } }
    }

    private var shell: some View {
        TabView(selection: $tab) {
            ForEach(tabs) { t in
                Tab(words[t.rawValue] ?? t.rawValue, systemImage: t.symbol, value: t) {
                    NavigationStack(path: binding(t)) {
                        screen(Route(key: t.rawValue, arg: ""), tab: t, root: true)
                            .navigationDestination(for: Route.self) { r in screen(r, tab: t, root: false) }
                    }
                }
            }
        }
        .tabViewStyle(.sidebarAdaptable)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { windowWidth = $0 }
        .tint(bus.tint)
        .onAppear {
            ScreenViewControllerKt.TodayAppeared()
            if dirtyObservation == nil {
                dirtyObservation = ScreenViewControllerKt.ObserveFormDirty { dirty in formDirty = dirty.boolValue }
            }
            if savingObservation == nil {
                savingObservation = ScreenViewControllerKt.ObserveSaving { s in saving = s.boolValue }
            }
            if canSaveObservation == nil {
                canSaveObservation = ScreenViewControllerKt.ObserveFormCanSave { c in canSave = c.boolValue }
            }
            if feedbackAvailableObservation == nil {
                feedbackAvailableObservation = ScreenViewControllerKt.ObserveFeedbackAvailable { a in feedbackAvailable = a.boolValue }
            }
            if feedbackSentObservation == nil {
                feedbackSentObservation = ScreenViewControllerKt.ObserveFeedbackSent { s in feedbackSent = s.boolValue }
            }
            if feedbackCaptureObservation == nil {
                feedbackCaptureObservation = ScreenViewControllerKt.ObserveFeedbackCapture { offered in
                    if offered.boolValue {
                        FeedbackCaptureBarController.shared.show(
                            words: ScreenViewControllerKt.ShellWords(),
                            tint: bus.tint,
                            onNotNow: { ScreenViewControllerKt.FeedbackCaptureDrop() },
                            onAccept: { openFeedbackWithCapture() }
                        )
                    } else {
                        FeedbackCaptureBarController.shared.hide()
                    }
                }
            }
            if commitObservation == nil {
                commitObservation = ScreenViewControllerKt.ObserveFormCommit { label in commitLabel = label }
            }
            if foodStepObservation == nil {
                // The shared store decides when an add step is on screen; the add sheet's stack follows it (native back = cancel).
                // A step that changes while one is shown (the own form saved into the amount step, a scan found or did not find the product) is
                // replaced in place so the bar's title follows (`FoodStack.apply`); the path still holds a food step, so FoodStepCancel does not fire.
                foodStepObservation = ScreenViewControllerKt.ObserveFoodStep { step in
                    foodStep = step
                    syncFoodStack()
                }
            }
            if mealObservations.isEmpty {
                mealObservations = [
                    ScreenViewControllerKt.ObserveMealStack { keys in mealKeys = FoodStack.keys(keys); syncFoodStack() },
                    ScreenViewControllerKt.ObserveMealsBusy { busy in mealsBusy = busy.boolValue },
                    ScreenViewControllerKt.ObserveMealsDocked { docked in mealsDocked = docked.boolValue; syncFoodStack(); syncMealSave() },
                    ScreenViewControllerKt.ObserveMealSave { date in mealSaveOpen = date; syncMealSave() },
                ]
            }
            // ADR 0022: the VisionKit scanner for the add flow.
            ScreenViewControllerKt.SetBarcodeScanner(scanner: Self.scanner)
            // ADR 0029: the camera and the photo library for food from a photo.
            ScreenViewControllerKt.SetPhotoPicker(picker: Self.photoPicker)
            // ADR 0032 §2: the feedback form sends `CFBundleShortVersionString (CFBundleVersion)`, e.g. "0.1.0 (1)".
            let bundle = Bundle.main.infoDictionary
            let shortVersion = bundle?["CFBundleShortVersionString"] as? String ?? ""
            let buildNumber = bundle?["CFBundleVersion"] as? String ?? ""
            // An empty short version sends none ("" never becomes " (1)"); the store sends it only when it matches the server's pattern.
            ScreenViewControllerKt.SetAppVersion(version: shortVersion.isEmpty ? "" : (buildNumber.isEmpty ? shortVersion : "\(shortVersion) (\(buildNumber))"))
            // ADR 0023: the phone's calendars (EventKit).
            ScreenViewControllerKt.SetDeviceCalendars(calendars: Self.deviceCalendars)
            if !started {
                started = true
                // Launch is a push trigger too (section 4); the foreground hook only fires on a later change of the scene phase.
                ScreenViewControllerKt.AppForeground()
                startDebugPages()
            }
        }
        .onDisappear {
            for o in [commitObservation, canSaveObservation, dirtyObservation, savingObservation, foodStepObservation, feedbackAvailableObservation, feedbackSentObservation, feedbackCaptureObservation] { o?.cancel() }
            for o in mealObservations { o.cancel() }
            mealObservations = []
            // ADR 0032 §12.3: a logout (the Shell goes) drops the bar and with it the capture.
            ScreenViewControllerKt.FeedbackCaptureDrop()
            FeedbackCaptureBarController.shared.hide()
            feedbackCaptureObservation = nil
            feedbackAvailableObservation = nil
            feedbackSentObservation = nil
            commitObservation = nil
            canSaveObservation = nil
            dirtyObservation = nil
            savingObservation = nil
            foodStepObservation = nil
        }
        // Back in the foreground: Vandaag, Week and the coach state are read again.
        .onChange(of: scenePhase) { _, phase in
            if phase == .active { ScreenViewControllerKt.AppForeground() }
            // ADR 0032 §12.3: going to the background drops the offered screenshot.
            if phase == .background { ScreenViewControllerKt.FeedbackCaptureDrop() }
        }
        // ADR 0032 §12: the person took a screenshot with the phone's buttons.
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.userDidTakeScreenshotNotification)) { _ in screenshotTaken() }
        // C6: Vandaag counts a visit on tab selection (not on a pop: the check-in must not collapse, D5); its Eten readout is
        // read again whenever Vandaag is on top again; the Eten root re-reads on selection.
        .onChange(of: tab) { _, new in
            // ADR 0035 section 11.12: choosing the Energie tab starts a new visit (the reminder question asks again); a sheet, the lock and Gisteren never end one.
            if new == .energy { ScreenViewControllerKt.EnergyChosen() }
            if new == .today {
                ScreenViewControllerKt.TodayAppeared()
                if (paths[.today] ?? []).isEmpty { ScreenViewControllerKt.FoodRowAppeared() }
            }
            if new == .food && (paths[.food] ?? []).isEmpty { ScreenViewControllerKt.FoodTabSelected() }
            // ADR 0024 §4.2: the chat is a tab now (it used to be read again on every push): the conversation is read again on selection.
            if new == .coach {
                ScreenViewControllerKt.CoachTabSelected()
                if coachFocusPending {
                    coachFocusPending = false
                    // After the tab transition has put the Coach page on screen.
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(400))
                        if tab == .coach { ScreenViewControllerKt.CoachFocusComposer() }
                    }
                }
            } else {
                coachFocusPending = false
            }
        }
        .onChange(of: paths[.today]?.count ?? 0) { _, n in if n == 0 { ScreenViewControllerKt.FoodRowAppeared() } }
        // ADR 0033 section 3.3: the function of the current tab went off: Vandaag (while the settings sheet is up, as it closes).
        .onChange(of: tabs, initial: true) { _, new in bus.barTabs = new; selectVisibleTab(); applyLaunchTab() }
        .onChange(of: bus.launchTab) { _, _ in applyLaunchTab() }
        // ADR 0034 section 1.5: "Grote letters en veel contrast" raises the native bars to at least AX1 (the system's larger setting still wins).
        .dynamicTypeSize((bus.largeText ? DynamicTypeSize.accessibility1 : DynamicTypeSize.xSmall)...)
        // E59: Gewicht has no tab, so its own switch (a foreground read from another device) prunes the stacks too.
        .onChange(of: bus.weightOn) { _, _ in selectVisibleTab() }
        // ADR 0021: Week polls a draft only while it is on screen (its root or a pushed week, no sheet over it).
        .onChange(of: weekVisible, initial: true) { _, v in ScreenViewControllerKt.WeekVisible(visible: v) }
        .onChange(of: todayVisible, initial: true) { _, v in ScreenViewControllerKt.TodayVisible(visible: v) }
        // #90: one answer for the bar and for the page, so the domain switcher is in exactly one of them.
        .onChange(of: domainSwitcherInPage, initial: true) { _, v in ScreenViewControllerKt.DomainSwitcherInPage(inPage: v) }
        // ADR 0034 section 11.2 (E11b): the Energie poll runs only while that screen is on show (a read at once when it comes back).
        .onChange(of: energyVisible, initial: true) { _, v in ScreenViewControllerKt.EnergyVisible(visible: v) }
        .onChange(of: energyYesterdayVisible, initial: true) { _, v in ScreenViewControllerKt.EnergyYesterdayVisible(visible: v) }
        .onChange(of: energyWeekVisible, initial: true) { _, v in ScreenViewControllerKt.EnergyWeekVisible(visible: v) }
        .sheet(item: $sheets.active, onDismiss: sheetDismissed) { s in sheetContent(s) }
        // ADR 0033 section 9 (D94): the first-run flow is a full-screen cover over the shell. The shared store decides whether it is open (a read
        // at start and on every foreground; Later, Klaar and a flow finished elsewhere close it); there is no close button.
        .fullScreenCover(isPresented: Binding(get: { bus.onboardingShow }, set: { _ in })) {
            OnboardingCover(words: words, step: bus.onboardingStep, tint: bus.tint)
        }
        // Discarding a draft asks through the native action sheet (D12, D38).
        .confirmationDialog(
            words["discardConfirm"] ?? "",
            isPresented: discardShown,
            titleVisibility: .visible,
            presenting: discard
        ) { ask in
            Button(words["discard"] ?? "", role: .destructive) { ScreenViewControllerKt.DiscardPlan(planId: ask.id) }
            Button(words["cancel"] ?? "", role: .cancel) {}
        } message: { ask in
            Text(ask.keep ? (words["discardNoteKeep"] ?? "") : (words["discardNoteNone"] ?? ""))
        }
        // A destructive verb on a settings page pushed in a tab stack (Garmin key, Mealie, a feed) asks natively (D52). While a
        // sheet is up, the sheet's own dialog asks instead.
        .background { confirmDialog(cancel: words["cancel"] ?? "", active: sheets.active == nil) }
        // ⌘[ back (D19; ADR 0024 §2 amended): a hidden shortcut, no menu item (there is no "back" word); the bar's back is the visible control.
        .background(backShortcut)
        .onChange(of: bus.command?.1) { _, _ in if let c = bus.command?.0 { run(c) } }
    }

    // Split out of `body`: with the two push modifiers added the type checker gave up on the whole chain.
    private var discardShown: Binding<Bool> {
        Binding(get: { discard != nil }, set: { if !$0 { discard = nil } })
    }

    // ---- ADR 0050 A6: taps on notifications ----

    /// One round for the tap in the inbox, by the same rules every time (a sheet opened, a form saving, the first-run flow, the functions not read yet):
    /// the tap leaves the inbox only when it is opened, asked about, ignored or dropped. Anything that may change the answer calls this again.
    private func handlePushTap() {
        guard let tap = taps.current() else { pushAsking = nil; return }
        if PushTapRules.wentElsewhere(pushAsking, tap: tap, screen: currentScreen) {
            taps.finish(tap)
            pushAsking = nil
            return
        }
        var settingsUp = false
        if case .settings = sheets.active { settingsUp = true }
        switch PushTapRules.step(auth: "ready", onboarding: bus.onboardingShow, sheetBusy: sheets.busy, dirty: formDirty, saving: saving, settingsUp: settingsUp, url: tap.url) {
        case .wait, .drop:
            return
        case .ignore:
            taps.finish(tap)
        case .open:
            askKotlin(tap)
        case .openAfterSheet:
            // The tap stays in the inbox; the sheet goes and the command asks again.
            if let now = sheets.command(.pushTap(tap.url), dirty: false) { perform(now) }
        case .askFirst:
            taps.finish(tap)
            pushAsk = PushAsk(url: tap.url, codes: PushTapRules.codesOnScreen(sheetTop: sheetPath.last?.key, dirty: formDirty))
        }
    }

    /// The page of the tap (Kotlin maps it: the list, a function that is off, Vandaag for anything else). While the functions are not read yet the tap stays and
    /// this asks again every half second; after `PushTapRules.waitSeconds` it opens what the app holds. A person who went elsewhere meanwhile is respected.
    private func askKotlin(_ tap: PushTapInbox.Tap) {
        let round = PushTapRules.round(pushAsking, tap: tap, now: Date(), screen: currentScreen)
        pushAsking = round.asking
        let page = PushTapPage(token: ScreenViewControllerKt.PushTapTarget(url: tap.url, giveUp: round.giveUp))
        if page == .wait {
            scheduleRecheck()
            return
        }
        taps.finish(tap)
        pushAsking = nil
        showPushPage(page)
    }

    private var currentScreen: String {
        PushTapRules.screen(tab: tab, depths: AppTab.allCases.map { (paths[$0] ?? []).count }, sheetBusy: sheets.busy)
    }

    private func scheduleRecheck() {
        guard !pushRecheck else { return }
        pushRecheck = true
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(500))
            pushRecheck = false
            handlePushTap()
        }
    }

    private func showPushPage(_ page: PushTapPage) {
        // The tap's page is the person's choice: the start screen (Energie) is used up here, without taking the page away.
        pushOpened = true
        applyLaunchTab()
        switch page {
        case .today, .wait:
            setPath(.today, [])
            tab = .today
        case .weight:
            // Gewicht has no tab: it is pushed on Vandaag, like Vandaag's own readout does.
            setPath(.today, [])
            tab = .today
            push(Route(key: "weight", arg: ""), in: .today)
        case .dagboekBody:
            showDagboek("body")
        case .settings:
            perform(.settings)
        case .energy:
            if tabs.contains(.energy) {
                setPath(.energy, [])
                tab = .energy
            } else {
                showPushPage(.today)
            }
        case .energyCheck:
            // ADR 0035 section 11.9 and 11.13: the tap is reported before the tab is chosen, and it starts the visit. A tab that changes reports its own choice right
            // after; Kotlin knows that one is the tap's.
            if tabs.contains(.energy) {
                ScreenViewControllerKt.EnergyCheckTapped(choiceFollows: tab != .energy)
                setPath(.energy, [])
                tab = .energy
            } else {
                showPushPage(.today)
            }
        case .workouts:
            ScreenViewControllerKt.VerloopSelectWorkouts()
            setPath(.days, [])
            tab = .days
        case .verloop:
            setPath(.days, [])
            tab = .days
        case .workout(let id):
            // The workout is pushed on Verloop; "Hoe ging het?" stands directly under its title, so `?feel=1` needs no scroll.
            setPath(.days, [])
            tab = .days
            push(Route(key: "workout", arg: String(id)), in: .days)
        }
    }

    // ---- R11 commands ----

    /// ADR 0024 §4.1: a command never dismisses a dirty form sheet (ignored); over a clean sheet it waits until that sheet is gone.
    /// ⌘R only reads again, so it runs under any sheet.
    private func run(_ c: ShellCommand) {
        if c == .fetch {
            ScreenViewControllerKt.FetchNow()
            return
        }
        var same = false
        // ⌘N goes with Eten (the menu item is not drawn without it; a command that was already queued is dropped here).
        guard c.isAvailable(foodOn: bus.foodOn) else { return }
        if c == .addFood, case .foodAdd = sheets.active { same = true }
        if c == .settings, case .settings = sheets.active { same = true }
        if let now = sheets.command(c, dirty: formDirty, same: same) { perform(now) }
    }

    private func perform(_ c: ShellCommand) {
        switch c {
        case .tab(let t): tab = t
        case .addFood: openAdd(method: nil)
        // ADR 0024 §4.4: ⌘J selects Verloop › Dagboek from every tab.
        case .journal: showDagboek("")
        case .fetch: ScreenViewControllerKt.FetchNow()
        case .settings:
            rememberPageBehindSettings()
            present(.settings(""))
        case .pushTap(let url):
            // The sheet has gone: the tap that waited (or the one "Gooi weg" took out of the inbox) goes through the rules again.
            if let back = PushTapRules.resume(current: taps.current(), url: url) { taps.offer(back) }
            handlePushTap()
        }
    }

    private var backShortcut: some View {
        Button("") { if !sheets.busy { pop(tab) } }
            .keyboardShortcut("[", modifiers: .command)
            .opacity(0)
            .accessibilityHidden(true)
    }

    // ---- R5: one sheet at a time ----

    /// A sheet asked for: shown now when no sheet is up or still going (its stack starts at its start page), else it waits for
    /// that sheet's onDismiss (step-B review: the dismiss-animation race).
    private func present(_ s: ShellSheet) {
        if sheets.present(s) {
            sheetPath = initialSheetPath(s)
            mealApplied = []
            formSaved = false
            // The add flow may already show pages (the day was wide and went narrow with a meal page open): the stack starts on them, nothing typed is lost.
            // The "+" sheet is the active sheet: the docked panel of a wide day stays at its root behind it (one flow, shown once; review M1).
            if case .foodAdd = s {
                ScreenViewControllerKt.FoodAddSheetActive(on: true)
                syncFoodStack()
            }
        }
    }

    /// ADR 0022 D97: the add sheet's stack equals Kotlin's pages (the step, or the meal pages that stand before it), on a wide day too.
    private func syncFoodStack() {
        guard case .foodAdd = sheets.active else { return }
        let pages = FoodStack.pages(step: foodStep, meals: mealKeys)
        mealApplied = FoodStack.mealKeys(of: pages)
        let next = FoodStack.apply(sheetPath, pages: pages)
        if next != sheetPath { sheetPath = next }
    }

    /// The save form is a sheet while the store holds one and the day is not wide; a form that closed itself (saved) or a day that went wide closes the
    /// sheet without dropping the form (a form dropped by Annuleren or a swipe is told to Kotlin, which then closes it).
    private func syncMealSave() {
        if let date = MealSaveRules.sheetDate(open: mealSaveOpen, docked: mealsDocked) {
            if case .mealSave = sheets.active { return }
            present(.mealSave(date))
        } else if case .mealSave = sheets.active {
            mealSaveKeep = true
            closeSheet()
        }
    }

    private func initialSheetPath(_ s: ShellSheet) -> [Route] {
        if case .settings(let start) = s, !start.isEmpty { return settingsRoutes(start) }
        return []
    }

    /// Keeps the selected tab among the visible ones (`AppTab.resolved`); a tab that went off while a sheet was up goes as the sheet closes.
    private func selectVisibleTab() {
        // ADR 0033 E59: in the same step, a pushed page whose function is off closes (Gewicht, an Eten page), with everything over it.
        for t in AppTab.allCases {
            let stack = paths[t] ?? []
            let kept = Route.pruned(stack, isOff: { ScreenViewControllerKt.RouteIsOff(route: $0) })
            if kept.count != stack.count { setPath(t, kept) }
        }
        let next = AppTab.resolved(tab, visible: tabs, sheetUp: sheets.active != nil || sheets.shown != nil)
        if next != tab {
            setPath(tab, [])
            tab = next
        }
    }

    private func sheetDismissed() {
        let (closed, next) = sheets.dismissed()
        defer { selectVisibleTab() }
        // ADR 0032 §12.8: a sheet that held the feedback form closed (Klaar, a swipe, a save): leaving the form clears its draft (§11.5).
        // The sheetPath is still the closed sheet's here (it is reset below).
        if ScreenshotRules.closingLeavesFeedbackForm(closed: closed, path: sheetPath) { ScreenViewControllerKt.FeedbackLeft() }
        discardAsk = nil
        switch closed {
        case .settings:
            // A Taal change: the shell's words and the menu's command titles follow (step-B review nit).
            words = ScreenViewControllerKt.ShellWords()
            bus.words = words
            // R32: what the sheet changed is read again (the chat re-reads the coach state, Week its plan).
            ScreenViewControllerKt.SettingsClosed()
        case .form(let r):
            if r.key == "settings-coach-edit" && !formSaved { ScreenViewControllerKt.CoachFormCancel() }
            // C6: a contextual form sheet changed a setting: the same re-read as closing Settings. After a successful save the
            // page under it keeps its "Opgeslagen." (ADR 0024 §4.1).
            if formSaved { ScreenViewControllerKt.FormSheetSaved() } else { ScreenViewControllerKt.SettingsClosed() }
        case .foodAdd:
            ScreenViewControllerKt.FoodAddClosed()
        case .foodEdit:
            ScreenViewControllerKt.FoodEditClosed()
        case .mealSave:
            // A swipe-down or Annuleren: the form goes. A close the shell asked for (saved, or the day went wide) leaves it alone.
            if mealSaveKeep { mealSaveKeep = false } else { ScreenViewControllerKt.MealSaveClosed() }
        case .optIn, .none:
            break
        }
        sheetPath = []
        scanOnAppear = false
        switch next {
        case .sheet(.mealSave) where MealSaveRules.sheetDate(open: mealSaveOpen, docked: mealsDocked) == nil: break
        case .sheet(let s): present(s)
        case .command(let c): perform(c)
        case .none: break
        }
        // ADR 0050 A6: the sheet went another way (a save that closes it, Klaar) while the tap's question stood: the question is gone and the tap goes on.
        if let url = PushAsk.take(&pushAsk) {
            taps.offer(url)
            handlePushTap()
        }
    }

    private func closeSheet() { sheets.close() }

    @ViewBuilder
    private func sheetContent(_ s: ShellSheet) -> some View {
        switch s {
        case .settings: settingsSheet
        case .foodAdd(let date): foodAddSheet(date)
        case .foodEdit(let entry): foodEditSheet(entry)
        case .mealSave(let date): mealSaveSheet(date)
        case .form(let r): formSheet(r)
        case .optIn: optInSheet
        }
    }

    /// "coach/coach-model" = the pages [settings-coach, settings-coach-model]; "links" (the old single page) = Agenda's.
    private func settingsRoutes(_ arg: String) -> [Route] {
        arg.split(separator: "/").map { part in
            let bits = part.split(separator: ":", maxSplits: 1)
            let page = bits[0] == "links" ? "calendars" : String(bits[0])
            return Route(key: "settings-" + page, arg: bits.count > 1 ? String(bits[1]) : "")
        }
    }

    /// A route asked for from a page inside the sheet on screen: everything pushes in this sheet's stack (opt-in, the Taalmodel
    /// form, settings pages); a confirmation is a dialog, Garmin's page a Safari view, another sheet waits for this one.
    private func sheetNavigate(_ next: Route) {
        switch next.key {
        case "safari":
            // Only the key pages of Garmin (R32) and Perplexity (R48).
            if let url = ExternalPages.url(next.arg) { safari = SafariItem(url: url) }
        case "confirm":
            askConfirm(confirmFrom(next.arg))
        case "optin", "settings-coach-optin":
            sheetPath.append(Route(key: "optin", arg: ""))
        case "coach":
            // ADR 0026 §4: a workout page inside the Settings sheet asks the coach: the sheet closes and the Coach tab is selected, its
            // composer holding the text the page handed to the chat store (the same as a coach door from a tab stack, ADR 0024 §4.2).
            closeSheet()
            setPath(.coach, [])
            if tab == .coach {
                // Already on the Coach tab: no tab change follows to take a pending focus request, so the same two calls run now.
                ScreenViewControllerKt.CoachTabSelected()
                if next.arg == "focus" {
                    // After the sheet has gone from the screen.
                    Task { @MainActor in
                        try? await Task.sleep(for: .milliseconds(400))
                        if tab == .coach { ScreenViewControllerKt.CoachFocusComposer() }
                    }
                }
            } else {
                coachFocusPending = next.arg == "focus"
                tab = .coach
            }
        case "settings":
            let routes = settingsRoutes(next.arg)
            if let last = routes.last {
                // In the add sheet (or a form sheet) only the asked form; in the Settings sheet the whole path.
                if case .settings = sheets.active { sheetPath.append(contentsOf: routes) } else { sheetPath.append(last) }
            }
        case "food-add":
            present(.foodAdd(next.arg.isEmpty ? ScreenViewControllerKt.FoodAddDate(onFoodTab: false) : next.arg))
        case "food-edit":
            present(.foodEdit(next.arg))
        default:
            sheetPath.append(next)
        }
    }

    private func confirmFrom(_ arg: String) -> ConfirmAsk? {
        let parts = arg.components(separatedBy: "\u{1F}")
        guard parts.count >= 2 else { return nil }
        return ConfirmAsk(title: parts[0], verb: parts[1], message: parts.count > 2 && !parts[2].isEmpty ? parts[2] : nil)
    }

    /// A confirmation dialog is about to show: the screenshot bar never covers one (ADR 0032 §12.8).
    private func askConfirm(_ ask: ConfirmAsk?) {
        if ask != nil { ScreenViewControllerKt.FeedbackCaptureDrop() }
        confirmAsk = ask
    }

    /// The "discard this form?" question of [r]'s own Annuleren; the bar goes first, as for any dialog.
    private func askDiscard(_ r: Route) {
        ScreenViewControllerKt.FeedbackCaptureDrop()
        discardAsk = r
    }

    private func discardBinding(_ r: Route) -> Binding<Bool> {
        Binding(get: { discardAsk == r }, set: { if !$0 && discardAsk == r { discardAsk = nil } })
    }

    private func confirmDialog(cancel: String, active: Bool = true) -> some View {
        Color.clear.confirmationDialog(
            confirmAsk?.title ?? "",
            isPresented: Binding(get: { active && confirmAsk != nil }, set: { if !$0 { confirmAsk = nil } }),
            titleVisibility: .visible,
            presenting: confirmAsk
        ) { ask in
            Button(ask.verb, role: .destructive) { ScreenViewControllerKt.ConfirmAccepted() }
            Button(cancel, role: .cancel) { ScreenViewControllerKt.ConfirmDismissed() }
        } message: { ask in
            if let note = ask.message { Text(note) }
        }
    }

    /// The modifiers every sheet shares: its own dialogs, Safari over it, the ink tint.
    private func sheetChrome<V: View>(_ content: V, cancel: String) -> some View {
        content
            .sheet(item: $safari) { item in SafariView(url: item.url).ignoresSafeArea() }
            .background { confirmDialog(cancel: cancel) }
            .background { pushAskDialog }
            .tint(bus.tint)
    }

    /// ADR 0050 A6: a tap on a notification while a form with unsaved edits is open asks first, as any other way out does (the sheet's own dialog, like
    /// `confirmDialog`: a dialog of the page behind the sheet would not show). The words are the form's own (Tweede stap with its codes on screen has its
    /// own page words), and "Gooi weg" does what that form's own way out does before the sheet closes and the page opens; "Blijf bewerken" drops the tap.
    private var pushAskDialog: some View {
        Color.clear.confirmationDialog(
            words[pushAsk?.titleKey ?? "formDiscardTitle"] ?? "",
            isPresented: Binding(get: { pushAsk != nil }, set: { if !$0 { pushAsk = nil } }),
            titleVisibility: .visible,
            presenting: pushAsk
        ) { ask in
            Button(words[ask.discardKey] ?? "", role: .destructive) {
                pushAsk = nil
                // The profile form pushed inside Settings cancels as its own Annuleren does (as a sheet of its own it is cancelled when that sheet goes).
                if PushTapRules.cancelsCoachForm(path: sheetPath) { ScreenViewControllerKt.CoachFormCancel() }
                if let now = sheets.command(.pushTap(ask.url), dirty: false) { perform(now) }
            }
            Button(words[ask.stayKey] ?? "", role: .cancel) {}
        }
    }

    /// Settings (D21, R8): Instellingen · Klaar; its pages and forms push in this sheet's stack; it cannot be dragged away while a
    /// form has unsaved edits.
    private var settingsSheet: some View {
        sheetChrome(
            NavigationStack(path: $sheetPath) {
                ComposeScreen(route: Route(key: "settings", arg: ""), onNavigate: sheetNavigate, onBack: {}, onSettings: {})
                    // All edges, like the tab screens: Compose pads by the safe area itself (no dead band under the bar, N1).
                    .ignoresSafeArea()
                    .navigationTitle(words["settings"] ?? "")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button(words["done"] ?? "") { closeSheet() }.fontWeight(.semibold)
                        }
                    }
                    .navigationDestination(for: Route.self) { r in sheetPage(r) }
            }
            .presentationDetents([.large])
            .presentationSizing(.form)
            .interactiveDismissDisabled(formDirty),
            cancel: words["cancel"] ?? ""
        )
    }

    /// R6: a form opened from a tab stack is the root of its own sheet (Annuleren · title · Opslaan); its follow-ups (the fixed
    /// session, the model list) push inside it.
    private func formSheet(_ r: Route) -> some View {
        sheetChrome(
            NavigationStack(path: $sheetPath) {
                formPage(r, root: true)
                    .navigationDestination(for: Route.self) { p in sheetPage(p) }
            }
            .presentationDetents([.large])
            .presentationSizing(.form)
            .interactiveDismissDisabled(formDirty),
            cancel: words["cancel"] ?? ""
        )
    }

    /// A page pushed inside a sheet.
    @ViewBuilder
    private func sheetPage(_ r: Route) -> some View {
        if r.key == "settings-coach-model-pick" {
            // R34: the provider's models as a native searchable list; the Taalmodel form stays under it.
            ModelPickerPage(words: words, close: { _ = sheetPath.popLast() })
                .navigationTitle(words[r.key] ?? "")
                .navigationBarTitleDisplayMode(.inline)
        } else if r.key == "optin" {
            optInPage(root: false)
        } else if foodSteps.contains(r.key) {
            foodStepPage(r)
        } else if FoodStack.mealPages.contains(r.key) {
            mealPage(r)
        } else if formRoutes.contains(r.key) {
            formPage(r, root: false)
        } else {
            // ADR 0049 §3.6 (#47): Tweede stap holds its page while the ten recovery codes are on screen (the page registers its hold with the form
            // registry, so `formDirty` is true exactly then). The back button is hidden, which also turns off the edge swipe; the sheet cannot be swiped
            // away (`interactiveDismissDisabled(formDirty)` of the settings sheet); our own back button asks `second.codesLeave` first.
            let held = PushTapRules.codesOnScreen(sheetTop: r.key, dirty: formDirty)
            ComposeScreen(route: r, onNavigate: sheetNavigate, onBack: { _ = sheetPath.popLast() }, onSettings: {}, onTitle: { t in titles[r] = t })
                .ignoresSafeArea()
                .navigationTitle(title(r))
                .navigationBarTitleDisplayMode(.inline)
                .navigationBarBackButtonHidden(held)
                .toolbar {
                    if held {
                        ToolbarItem(placement: .cancellationAction) {
                            // While "Aanzetten" or "Nieuwe herstelcodes" runs the page reports `saving`: the button waits, without a question.
                            Button(words["secondBack"] ?? "") { askDiscard(r) }
                                .disabled(saving)
                                .confirmationDialog(words["secondCodesLeave"] ?? "", isPresented: discardBinding(r), titleVisibility: .visible) {
                                    Button(words["secondCodesDone"] ?? "", role: .destructive) { _ = sheetPath.popLast() }
                                    Button(words["secondCodesStay"] ?? "", role: .cancel) {}
                                }
                        }
                    }
                }
        }
    }

    /// R32, D52: one form grammar for every form: Annuleren (asks when dirty) | title | Opslaan (semibold), a ProgressView in
    /// Opslaan's slot while the request runs. The page itself has no button. [root] = the root of a contextual form sheet
    /// (leaving closes the sheet), else a page pushed in a sheet (leaving pops it).
    private func formPage(_ r: Route, root: Bool) -> some View {
        // ADR 0032 §11.5: leaving the feedback form in any way (Weggooien, Annuleren, Klaar after a 204) clears its draft.
        let feedbackForm = r.key == "settings-feedback"
        let leave: () -> Void = {
            if feedbackForm { ScreenViewControllerKt.FeedbackLeft() }
            if root { closeSheet() } else { _ = sheetPath.popLast() }
        }
        let coachForm = r.key == "settings-coach-edit"
        let cancel: () -> Void = {
            if coachForm { ScreenViewControllerKt.CoachFormCancel() }
            leave()
        }
        return ComposeScreen(route: r, onNavigate: sheetNavigate, onBack: leave, onSettings: {})
            .ignoresSafeArea()
            .navigationTitle(title(r))
            .navigationBarTitleDisplayMode(.inline)
            .navigationBarBackButtonHidden(true)
            .toolbar {
                // Design pass S5: the title never truncates ("Wat de coach van j…" between the glass capsules of Annuleren /
                // Opslaan). One headline line when it fits; else it wraps onto two centred lines at the subheadline size (HIG:
                // a long title may wrap in an inline bar), shrinking a little more only when even that does not fit.
                ToolbarItem(placement: .principal) { BarTitle(text: title(r)) }
                ToolbarItem(placement: .cancellationAction) {
                    Button(words["cancel"] ?? "") {
                        if formDirty { askDiscard(r) } else { cancel() }
                    }
                    .disabled(saving)
                    // The question is asked from Annuleren itself (on iPad its popover points at the button). One binding per route
                    // (`discardBinding`): forms can stack in one sheet (the feedback form over another form, ADR 0032 §12), and a shared
                    // flag would show the question on every page's button at once.
                    .confirmationDialog(words["formDiscardTitle"] ?? "", isPresented: discardBinding(r), titleVisibility: .visible) {
                        Button(words["formDiscard"] ?? "", role: .destructive) { cancel() }
                        Button(words["formKeepEditing"] ?? "", role: .cancel) {}
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    if feedbackForm && feedbackSent {
                        // §9: after a 204 the native bar offers Klaar to leave (a disabled Versturen would lead nowhere).
                        Button(words["done"] ?? "") { leave() }.fontWeight(.semibold)
                    } else if saving {
                        ProgressView().accessibilityLabel((r.key == "settings-feedback" ? words["feedbackSending"] : words["saving"]) ?? "").accessibilityValue("")
                    } else {
                        Button(r.key == "settings-users-add" ? (words["usersAddSubmit"] ?? "") : r.key == "settings-feedback" ? (words["feedbackSend"] ?? "") : (words["save"] ?? "")) {
                            let done: () -> Void = { formSaved = true; leave() }
                            // The profile form is the coach store's own draft; every other form is the registered one (FormRegistry).
                            if coachForm { ScreenViewControllerKt.CoachFormSave(onDone: done) } else { ScreenViewControllerKt.FormSave(onDone: done) }
                        }
                        .fontWeight(.semibold)
                        .disabled(!coachForm && !canSave)
                        .keyboardShortcut("s", modifiers: .command)
                    }
                }
            }
    }

    // ---- ADR 0022: the add flow and the entry editor ----

    /// The toolbar's `+` and ⌘N (R2, R11): the add sheet on today, or on the Eten tab's shown day from the Eten root; a
    /// [method] from the long-press menu opens on that pane.
    private func openAdd(method: String?) {
        // ADR 0033 section 3.3: the `+` goes with Eten (this is also ⌘N and a stale menu).
        guard ShellCommand.addFood.isAvailable(foodOn: bus.foodOn) else { return }
        let date = ScreenViewControllerKt.FoodAddDate(onFoodTab: tab == .food && (paths[.food] ?? []).isEmpty)
        if let m = method {
            ScreenViewControllerKt.FoodAddOpen(date: date, method: m)
            scanOnAppear = m == "SCAN"
        }
        present(.foodAdd(date))
    }

    /// D56: a .large sheet with Klaar and no Annuleren (each add commits on its own); the steps push in its stack.
    private func foodAddSheet(_ date: String) -> some View {
        sheetChrome(
            NavigationStack(path: $sheetPath) {
                ComposeScreen(route: Route(key: "food-add", arg: date), onNavigate: sheetNavigate, onBack: {}, onSettings: {})
                    .ignoresSafeArea()
                    .navigationTitle(ScreenViewControllerKt.ShellTitle(route: "food-add", arg: date) ?? "")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button(words["foodDone"] ?? "") { closeSheet() }.fontWeight(.semibold)
                        }
                    }
                    .navigationDestination(for: Route.self) { r in sheetPage(r) }
            }
            .presentationDetents([.large])
            // A changed own-product form is not swiped away (Annuleren asks first).
            // A changed own-product form, and a changed feedback form pushed on this sheet (ADR 0032 §12.8), are not swiped away.
            // D97: nor while a write of the meal pages runs, nor a change page with unsaved changes (Annuleren asks first).
            .interactiveDismissDisabled(
                (formDirty && sheetPath.last?.key == "food-own") || ScreenshotRules.blocksSwipe(formDirty: formDirty, sheetTop: sheetPath.last)
                    || mealsBusy || (formDirty && sheetPath.last?.key == "food-meal-change")
            )
            .onAppear {
                if scanOnAppear {
                    scanOnAppear = false
                    ScreenViewControllerKt.FoodAddScan()
                }
            }
            .onChange(of: sheetPath) { old, new in
                // Native back (or an edge swipe) from a step is "cancel": the store goes back to the pane.
                if old.contains(where: { foodSteps.contains($0.key) }) && !new.contains(where: { foodSteps.contains($0.key) }) {
                    ScreenViewControllerKt.FoodStepCancel()
                }
                // Native back from a meal page: the store goes back to the pages that remain and answers with the ones it still shows
                // (a write that runs, or the change page's question, keeps a page: it is put back).
                if let target = FoodStack.popTarget(path: new, applied: mealApplied) {
                    mealKeys = FoodStack.keys(ScreenViewControllerKt.FoodStepsChanged(keys: target.joined(separator: ",")))
                    syncFoodStack()
                }
            },
            cancel: words["cancel"] ?? ""
        )
    }

    /// The amount step, the recipe step and the estimate confirm: a fixed word as the title (never the product name), the
    /// commit in the bar. R7: the native back chevron with `.toolbarRole(.editor)`, so the back never reads "Toevoegen" beside
    /// the "Toevoegen" commit; native back is still cancel (the stack's change tells the shared store).
    private func foodStepPage(_ r: Route) -> some View {
        // The own-product form has Annuleren (no native back: that also switches off the edge swipe); a form with changes asks first.
        let own = r.key == "food-own"
        return ComposeScreen(route: r, onNavigate: sheetNavigate, onBack: { _ = sheetPath.popLast() }, onSettings: {})
            .ignoresSafeArea()
            .navigationTitle(words[r.key] ?? "")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarRole(.editor)
            .navigationBarBackButtonHidden(own)
            .toolbar {
                if own {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(words["foodCancel"] ?? "") { if formDirty { askDiscard(r) } else { _ = sheetPath.popLast() } }
                            .disabled(saving)
                            .confirmationDialog(words["formDiscardTitle"] ?? "", isPresented: discardBinding(r), titleVisibility: .visible) {
                                Button(words["formDiscard"] ?? "", role: .destructive) { _ = sheetPath.popLast() }
                                Button(words["formKeepEditing"] ?? "", role: .cancel) {}
                            }
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    if saving {
                        ProgressView().accessibilityLabel(words["saving"] ?? "").accessibilityValue("")
                    } else if !commitLabel.isEmpty {
                        // The scan's product step (loading, not found, failed) has no form: no commit until the amount step replaces it.
                        Button(commitLabel) { ScreenViewControllerKt.FormSave(onDone: {}) }.fontWeight(.semibold)
                    }
                }
            }
    }

    /// D97 3-5: a page of "Mijn maaltijden" in the add sheet's stack. The list and the log step have the native back (hidden while a write runs, which also
    /// switches off the edge swipe); the log step's commit is the form's (Toevoegen). The change page has Annuleren | Opslaan and no back: with unsaved
    /// changes Annuleren asks first, "Weggooien" drops them, and there is no edge swipe (D97 5).
    private func mealPage(_ r: Route) -> some View {
        let change = r.key == "food-meal-change"
        return ComposeScreen(route: r, onNavigate: sheetNavigate, onBack: { _ = sheetPath.popLast() }, onSettings: {})
            .ignoresSafeArea()
            .navigationTitle(words[r.key] ?? "")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarRole(.editor)
            .navigationBarBackButtonHidden(change || mealsBusy)
            .toolbar {
                if change {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(words["foodCancel"] ?? "") { if formDirty { askDiscard(r) } else { _ = sheetPath.popLast() } }
                            .disabled(saving)
                            .confirmationDialog(words["formDiscardTitle"] ?? "", isPresented: discardBinding(r), titleVisibility: .visible) {
                                Button(words["formDiscard"] ?? "", role: .destructive) { ScreenViewControllerKt.MealChangeDiscard() }
                                Button(words["formKeepEditing"] ?? "", role: .cancel) {}
                            }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        if saving {
                            ProgressView().accessibilityLabel(words["saving"] ?? "").accessibilityValue("")
                        } else {
                            Button(words["foodSave"] ?? "") { ScreenViewControllerKt.FormSave(onDone: {}) }.fontWeight(.semibold)
                        }
                    }
                } else if r.key == "food-meal" {
                    ToolbarItem(placement: .confirmationAction) {
                        if saving {
                            ProgressView().accessibilityLabel(words["saving"] ?? "").accessibilityValue("")
                        } else if !commitLabel.isEmpty {
                            Button(commitLabel) { ScreenViewControllerKt.FormSave(onDone: {}) }.fontWeight(.semibold)
                        }
                    }
                }
            }
    }

    /// D97 2: the save form of "Bewaar maaltijd" as a sheet with the entry editor's chrome: Annuleren | title | Opslaan. With a typed name or a changed tick
    /// Annuleren asks first and the sheet cannot be swiped away; it cannot while the save runs either. The store closes the form when it is saved.
    private func mealSaveSheet(_ date: String) -> some View {
        let r = Route(key: "food-meal-save", arg: date)
        return sheetChrome(
            NavigationStack {
                ComposeScreen(route: r, onNavigate: sheetNavigate, onBack: { ScreenViewControllerKt.MealSaveClosed() }, onSettings: {})
                    .ignoresSafeArea()
                    .navigationTitle(words[r.key] ?? "")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(words["foodCancel"] ?? "") { if formDirty { askDiscard(r) } else { ScreenViewControllerKt.MealSaveClosed() } }
                                .disabled(saving)
                                .confirmationDialog(words["formDiscardTitle"] ?? "", isPresented: discardBinding(r), titleVisibility: .visible) {
                                    Button(words["formDiscard"] ?? "", role: .destructive) { ScreenViewControllerKt.MealSaveClosed() }
                                    Button(words["formKeepEditing"] ?? "", role: .cancel) {}
                                }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            if saving {
                                ProgressView().accessibilityLabel(words["saving"] ?? "").accessibilityValue("")
                            } else {
                                Button(words["foodSave"] ?? "") { ScreenViewControllerKt.FormSave(onDone: {}) }.fontWeight(.semibold)
                            }
                        }
                    }
            }
            .presentationDetents([.large])
            .interactiveDismissDisabled(formDirty || saving),
            cancel: words["foodCancel"] ?? ""
        )
    }

    /// D58: Annuleren | Aanpassen | Opslaan; Verwijderen asks through a native action sheet. A dirty sheet cannot be swiped away.
    private func foodEditSheet(_ entry: String) -> some View {
        sheetChrome(
            NavigationStack {
                ComposeScreen(route: Route(key: "food-edit", arg: entry), onNavigate: sheetNavigate, onBack: { closeSheet() }, onSettings: {})
                    .ignoresSafeArea()
                    .navigationTitle(words["food-edit"] ?? "")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button(words["foodCancel"] ?? "") { if formDirty { askDiscard(Route(key: "food-edit", arg: entry)) } else { closeSheet() } }
                                .disabled(saving)
                                .confirmationDialog(words["formDiscardTitle"] ?? "", isPresented: discardBinding(Route(key: "food-edit", arg: entry)), titleVisibility: .visible) {
                                    Button(words["formDiscard"] ?? "", role: .destructive) { closeSheet() }
                                    Button(words["formKeepEditing"] ?? "", role: .cancel) {}
                                }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            if saving {
                                ProgressView().accessibilityLabel(words["saving"] ?? "").accessibilityValue("")
                            } else {
                                Button(words["foodSave"] ?? "") { ScreenViewControllerKt.FormSave(onDone: { closeSheet() }) }.fontWeight(.semibold)
                            }
                        }
                    }
            }
            .presentationDetents([.large])
            .interactiveDismissDisabled(formDirty),
            cancel: words["foodCancel"] ?? ""
        )
    }

    /// The opt-in (D42): Annuleren | Coach aanzetten | Zet aan. Zet aan closes (or pops) only after the write succeeded.
    private func optInPage(root: Bool) -> some View {
        let leave: () -> Void = { if root { closeSheet() } else { _ = sheetPath.popLast() } }
        return ComposeScreen(route: Route(key: "optin", arg: ""), onNavigate: { _ in }, onBack: {}, onSettings: {})
            .ignoresSafeArea()
            .navigationTitle(words["optin"] ?? "")
            .navigationBarTitleDisplayMode(.inline)
            .navigationBarBackButtonHidden(!root)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(words["cancel"] ?? "") { leave() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(words["optinConfirm"] ?? "") { ScreenViewControllerKt.OptInConfirm(onDone: { leave() }) }
                        .fontWeight(.semibold)
                        .disabled(saving)
                }
            }
    }

    /// The opt-in from a tab stack: a .medium sheet (.large at accessibility sizes).
    private var optInSheet: some View {
        NavigationStack { optInPage(root: true) }
            .presentationDetents(typeSize.isAccessibilitySize ? [.large] : [.medium, .large])
            .background { pushAskDialog }
            .tint(bus.tint)
    }

    // ---- tab stacks ----

    /// R4 + R6: what a page in a tab stack asks for. Settings read pages push here; forms open a contextual form sheet; only
    /// Vandaag's root may switch to the Eten or Week root (its summary rows), and every coach door selects the Coach tab
    /// (`RouteDecision`, ADR 0024 §4.2); every other door pushes in this stack.
    private func navigate(_ next: Route, from r: Route, tab t: AppTab) {
        // ADR 0033 section 3.3 "Hidden routes": a door or deep link to a function that is off opens Vandaag, no page.
        if let landing = next.landing(isOff: { ScreenViewControllerKt.RouteIsOff(route: $0) }) {
            setPath(landing, [])
            tab = landing
            return
        }
        // ADR 0032 §1: a settings door from a page opens the sheet over that page (its key only; the feedback form sends it as `page`).
        if next.key == "settings" || next.key == "settings-sheet" { ScreenViewControllerKt.FeedbackOver(routeKey: r.key, arg: r.arg) }
        switch next.key {
        case "settings":
            openSettings(next.arg, tab: t)
        case "optin", "settings-coach-optin":
            present(.optIn)
        case "settings-sheet":
            // ADR 0025 §7: the coach's "Coach-instellingen" link: the Settings sheet opened at that page (never a push in the chat's stack).
            present(.settings(next.arg))
        case "food-add":
            present(.foodAdd(next.arg.isEmpty ? ScreenViewControllerKt.FoodAddDate(onFoodTab: t == .food) : next.arg))
        case "food-edit":
            present(.foodEdit(next.arg))
        case "discard":
            let parts = next.arg.split(separator: "|")
            if let id = parts.first.flatMap({ Int64($0) }) { discard = DiscardAsk(id: id, keep: parts.count > 1 && parts[1] == "keep") }
        case "confirm":
            askConfirm(confirmFrom(next.arg))
        default:
            if formRoutes.contains(next.key) {
                present(.form(next))
                return
            }
            switch RouteDecision.of(next, from: t, onTodayRoot: t == .today && r.key == "today" && r.arg.isEmpty, weekInBar: tabs.contains(.week), top: r) {
            case .replaceTop:
                // #90: the in-page switcher replaces the domain page (the bar's picker did the same), no extra back step.
                guard var p = paths[t], !p.isEmpty else { push(next, in: t); return }
                p[p.count - 1] = next
                var tx = Transaction()
                tx.disablesAnimations = true
                withTransaction(tx) { paths[t] = p }
            case .selectTab(let other, let focus):
                // ADR 0025 §7: the coach's `food:<date>` link: the Eten tab on that day.
                if other == .food && !next.arg.isEmpty { ScreenViewControllerKt.FoodShowDay(date: next.arg) }
                // The tab is the home of that content: its ROOT, never a selection (R4). The coach is the Coach tab (ADR 0024
                // §4.2): every coach door selects it instead of pushing a second chat; the Vandaag line also focuses its composer.
                setPath(other, [])
                if focus { coachFocusPending = true }
                tab = other
            case .verloopTrainingen:
                // "alle van dit type" on a workout pushed in the Verloop stack: back to its root, on the (now filtered) Trainingen
                // segment. From any other stack the list is pushed there instead (step-B review).
                ScreenViewControllerKt.VerloopSelectWorkouts()
                setPath(.days, [])
                tab = .days
            case .verloopDagboek(let start):
                // ADR 0024 §4.4: Dagboek is Verloop's third segment; its root, never a push (a body region still pushes).
                showDagboek(start)
            case .push:
                push(next, in: t)
            }
        }
    }

    /// ADR 0024 §4.4: Verloop's Dagboek segment, starting at [start] ("", "body" or "body:add"); the Verloop stack is popped to its root.
    private func showDagboek(_ start: String) {
        ScreenViewControllerKt.VerloopSelectDagboek(arg: start)
        setPath(.days, [])
        tab = .days
    }

    private func push(_ r: Route, in t: AppTab) {
        paths[t, default: []].append(r)
    }

    /// Every change of a tab stack that can drop pages goes through here (the bar's back and edge swipe via the binding, ⌘[,
    /// Vandaag's root switch, "alle van dit type"). C6: a settings read page that left a tab stack is like closing Settings.
    private func setPath(_ t: AppTab, _ new: [Route]) {
        let old = paths[t] ?? []
        paths[t] = new
        if new.count < old.count && old.dropFirst(new.count).contains(where: { $0.key.hasPrefix("settings-") }) {
            ScreenViewControllerKt.SettingsClosed()
        }
    }

    private func pop(_ t: AppTab) {
        let old = paths[t] ?? []
        if !old.isEmpty { setPath(t, Array(old.dropLast())) }
    }

    /// A `settings` request from a tab stack: "" = the Settings sheet; a read page pushes in this stack (D49: the Week's doors
    /// push the coach page / Agenda's); a form opens as a contextual form sheet (R6).
    private func openSettings(_ arg: String, tab t: AppTab) {
        if arg.isEmpty {
            present(.settings(""))
            return
        }
        let routes = settingsRoutes(arg)
        guard let last = routes.last else { return }
        if formRoutes.contains(last.key) { present(.form(last)) }
        else if last.key == "settings-coach-optin" { present(.optIn) }
        else { paths[t, default: []].append(contentsOf: routes) }
    }

    /// The bar's title of a route: what the page handed over, else Kotlin's per-route title, else the route's shell word.
    private func title(_ r: Route) -> String {
        if let t = titles[r] { return t }
        if let t = ScreenViewControllerKt.ShellTitle(route: r.key, arg: r.arg) { return t }
        return words[r.key] ?? ""
    }

    /// ADR 0021: Week is visible while its root or a pushed week is on top of the selected tab's stack and no sheet covers it.
    /// A5 (E61): Vandaag's first-sync poll runs only while Vandaag is the screen on show: its tab selected, nothing pushed, no sheet, no cover.
    private var todayVisible: Bool {
        guard sheets.active == nil, !bus.onboardingShow else { return false }
        return tab == .today && (paths[.today] ?? []).isEmpty
    }

    /// ADR 0034 section 11.2 (E11b): the Energie day polls every 5 minutes only while it is the screen on show: its tab selected, nothing pushed
    /// (Gisteren, the patterns page), no sheet, no cover, the app active. The tab root stays composed under everything else, so Kotlin needs the word.
    private var energyVisible: Bool {
        guard sheets.active == nil, !bus.onboardingShow, scenePhase == .active else { return false }
        return tab == .energy && (paths[.energy] ?? []).isEmpty
    }

    /// "Gisteren" (a page pushed over the Energie tab) is the screen on show: its tab selected, it on top of the stack, no sheet, no cover, the app active.
    /// A tab change or the app going away hides it, so a question's line and its undo there go (ADR 0034 section 20.14 "The app going away").
    private var energyYesterdayVisible: Bool {
        guard sheets.active == nil, !bus.onboardingShow, scenePhase == .active else { return false }
        return tab == .energy && (paths[.energy] ?? []).last?.key == "energy-yesterday"
    }

    /// "Terugkijken" (a page pushed over the Energie tab) is the screen on show: its tab selected, it on top of the stack, no sheet, no cover, the app active.
    /// Its composition does not run behind another tab, so Kotlin gets this word straight at the store.
    private var energyWeekVisible: Bool {
        guard sheets.active == nil, !bus.onboardingShow, scenePhase == .active else { return false }
        return tab == .energy && (paths[.energy] ?? []).last?.key == "energy-week"
    }

    private var weekVisible: Bool {
        guard sheets.active == nil else { return false }
        let top = (paths[tab] ?? []).last
        if tab == .week && top == nil { return true }
        return top?.key == "week"
    }

    /// Debug start (`-initialTab`, `-initialDetail`; README): the page pushed on its tab, or the Settings sheet at a page.
    private func startDebugPages() {
        #if DEBUG
        let initialTab = UserDefaults.standard.string(forKey: "initialTab") ?? ""
        let detail = UserDefaults.standard.string(forKey: "initialDetail") ?? ""
        switch initialTab {
        case "settings": present(.settings(detail))
        // ADR 0024 §4.4: the debug start tabs `journal` and `body` are Verloop's Dagboek segment (the tab and the segment start via `startTab`
        // and `PageHolders`); a pushed Dagboek page (a body region) is still `-initialDetail journal:body:<region>`.
        case "insights": push(Route(key: initialTab, arg: detail), in: tab)
        case "journal": if !RouteDecision.isDagboekRoot(detail) { push(Route(key: "journal", arg: detail), in: .days) }
        case "coach": break // the Coach tab (startTab)
        case "body": break
        case "gallery": break
        default:
            if !detail.isEmpty {
                let route = initialRoute(detail, tab: tab, initialTab: initialTab)
                // `-initialDetail journal` (a pushed Dagboek before ADR 0024 §4.4) is Verloop's Dagboek segment now.
                if route.key == "journal" && RouteDecision.isDagboekRoot(route.arg) { showDagboek(route.arg) } else { push(route, in: tab) }
            }
        }
        #endif
    }

    private func initialRoute(_ detail: String, tab t: AppTab, initialTab: String) -> Route {
        let key = String(detail.split(separator: ":", maxSplits: 1).first ?? "")
        let rest = detail.contains(":") ? String(detail.split(separator: ":", maxSplits: 1)[1]) : ""
        let pages: Set<String> = ["journal", "insights", "insight", "workout", "workout-template", "day", "strength", "strength-exercise", "exercise", "food-target", "week", "days", "weight", "energy-yesterday", "energy-patterns", "energy-week"]
        if pages.contains(key) || key.hasPrefix("settings-") { return Route(key: key, arg: rest) }
        // `-initialTab workouts -initialDetail <id>`: that workout, pushed on Verloop (ADR 0024 §4.2).
        if initialTab == "workouts", Int64(detail) != nil { return Route(key: "workout", arg: detail) }
        return Route(key: t.rawValue, arg: detail)
    }

    private func binding(_ t: AppTab) -> Binding<[Route]> {
        Binding(get: { paths[t] ?? [] }, set: { new in setPath(t, new) })
    }

    /// R2 (ADR 0024 §1.2, §4.2): Instellingen · `+` on every tab root (the Coach item left: the chat is the Coach tab), each a
    /// labelled item (VoiceOver reads the word). ADR 0024 §4.1: on regular width (iPad) both must be visible, never in the system
    /// "•••" overflow: one item holds `+` · Instellingen.
    @ToolbarContentBuilder
    private func rootToolbar(_ t: AppTab) -> some ToolbarContent {
        if sizeClass == .regular {
            // iPadOS 26 puts the tab bar in the middle of the bar and collapses trailing items one by one into "•••" when they do
            // not fit (measured on the iPad Pro 11 in portrait: only `+` stayed; leading items all went into "•••"). One item that
            // holds the labelled buttons is laid out as one slot, in the ruled order.
            ToolbarItem(placement: .topBarTrailing) {
                HStack(spacing: 4) {
                    // Inside a custom item a Menu(primaryAction:) opened its menu on tap (iPad simulator): a button with the
                    // same food methods as its long-press menu keeps tap = add sheet.
                    if bus.foodOn {
                        Button { openAdd(method: nil) } label: { Label(words["foodAdd"] ?? "", systemImage: "plus") }
                            .contextMenu { addMethods }
                    }
                    settingsButton(t)
                }
                .labelStyle(.iconOnly)
            }
        } else {
            ToolbarItem(placement: .topBarTrailing) { settingsButton(t) }
            if bus.foodOn { ToolbarItem(placement: .topBarTrailing) { addMenu } }
        }
    }

    /// ADR 0032 §1: the tab root's Instellingen button. The sheet opens over the root, so the feedback form sends its key (`today`, `week`, ...).
    /// A long press offers "Feedback geven" (the same grammar as the `+` long press), only when the server said feedback is on.
    private func settingsButton(_ t: AppTab) -> some View {
        Button {
            ScreenViewControllerKt.FeedbackOver(routeKey: t.rawValue, arg: "")
            present(.settings(""))
        } label: { Label(words["settings"] ?? "", systemImage: "gearshape") }
        .contextMenu {
            if feedbackAvailable {
                Button(words["feedbackTitle"] ?? "") {
                    ScreenViewControllerKt.FeedbackOver(routeKey: t.rawValue, arg: "")
                    present(.settings("feedback"))
                }
            }
        }
    }

    /// ADR 0032 §1: remembers the route the settings sheet is opened over (the top of the selected tab's stack, else its root). Only the
    /// route key travels on; Kotlin drops every argument except a Vandaag domain.
    private func rememberPageBehindSettings() {
        let top = (paths[tab] ?? []).last ?? Route(key: tab.rawValue, arg: "")
        ScreenViewControllerKt.FeedbackOver(routeKey: top.key, arg: top.arg)
    }

    // ---- ADR 0032 §12: a screenshot offers feedback ----

    /// The screen the person is looking at, as a route: the top of the open sheet's stack (or the sheet's root) while a sheet is up, else the
    /// top of the selected tab's stack. Nil while a sheet that cannot hold the form is up (the entry editor, the opt-in: they have no stack
    /// of their own to push the form on) or is going away: the screenshot is then ignored.
    private func routeOnScreen() -> Route? {
        ScreenshotRules.screen(
            sheet: sheets.active,
            sheetBusy: sheets.busy,
            sheetTop: sheetPath.last,
            tabTop: (paths[tab] ?? []).last ?? Route(key: tab.rawValue, arg: "")
        )
    }

    /// The rules of ADR 0032 §12.1 and §12.8 that the shell owns, asked before drawing, after encoding and at the tap: the app is active
    /// (`UIApplication.applicationState`, not the SwiftUI phase, which lags), past onboarding, on a screen that counts and not the form.
    private func screenshotCounts() -> Route? {
        let route = routeOnScreen()
        let active = UIApplication.shared.applicationState == .active
        return ScreenshotRules.counts(appActive: active, onboarding: bus.onboardingShow, screen: route) ? route : nil
    }

    /// The system says a screenshot was taken. The rules of §12.1 are checked here (logged in: this Shell exists; past onboarding; the app is
    /// active; a screen that can hold the form) and in Kotlin (`available && screenshots`, the form not on top) BEFORE anything is drawn.
    private func screenshotTaken() {
        guard screenshotCounts() != nil else { return }
        guard ScreenViewControllerKt.FeedbackCaptureWanted(formOnTop: false) else { return }
        // Drawn now, before the bar is on screen, so the bar is never in the picture.
        guard let image = FeedbackCapture.snapshot() else { return }
        let autoHide = !UIAccessibility.isVoiceOverRunning
        // ADR 0029's encoder (≤ 1280 px, JPEG 0.8), off the main thread; the bytes go to Kotlin in memory and nowhere else.
        DispatchQueue.global(qos: .userInitiated).async {
            guard let data = photoJPEG(image) else { return }
            let base64 = data.base64EncodedString()
            DispatchQueue.main.async {
                // Asked again (§12.8): the app may have left the foreground, the screen may now be one that is ignored or the form itself, or
                // the info may have changed while the picture was being encoded. The page is the screen as it is now.
                guard let now = screenshotCounts() else { return }
                _ = ScreenViewControllerKt.FeedbackCaptureOffer(data: base64, routeKey: now.key, arg: now.arg, formOnTop: false, autoHide: autoHide)
            }
        }
    }

    /// "Feedback geven" on the bar. The store attaches the capture and sets the page of the picture; the form then opens like the ⚙ long press
    /// does (no sheet up: the settings sheet on its feedback page) or is pushed on the open sheet's stack, so Back and Klaar return to where
    /// the person was.
    private func openFeedbackWithCapture() {
        // §12.8: the screen is checked again. One that is ignored now (entry editor, opt-in, a closing sheet) or the form itself: drop, open nothing.
        guard screenshotCounts() != nil else {
            ScreenViewControllerKt.FeedbackCaptureDrop()
            return
        }
        guard ScreenViewControllerKt.FeedbackCaptureAccept() else { return }
        if sheets.active != nil {
            sheetNavigate(Route(key: "settings", arg: "feedback"))
        } else {
            present(.settings("feedback"))
        }
    }

    /// Nice (R2): a long press offers the food methods only; each also exists in the add sheet itself.
    @ViewBuilder
    private var addMethods: some View {
        Button(words["foodPlanned"] ?? "") { openAdd(method: "PLANNED") }
        Button(words["foodSearch"] ?? "") { openAdd(method: "SEARCH") }
        if ScreenViewControllerKt.FoodScanSupported() {
            Button(words["foodScanTitle"] ?? "") { openAdd(method: "SCAN") }
        }
        Button(words["foodDescribe"] ?? "") { openAdd(method: "DESCRIBE") }
        Button(words["foodQuick"] ?? "") { openAdd(method: "QUICK") }
    }

    private var addMenu: some View {
        Menu {
            addMethods
        } label: {
            Label(words["foodAdd"] ?? "", systemImage: "plus")
        } primaryAction: {
            openAdd(method: nil)
        }
    }

    @ViewBuilder
    private func screen(_ r: Route, tab t: AppTab, root: Bool) -> some View {
        // ADR 0014 S9a: `herstel:hrv` is the Herstel page opened at one card; the switcher uses the part before ":".
        let domainKey = String(r.arg.split(separator: ":", maxSplits: 1, omittingEmptySubsequences: false).first ?? "")
        let isDomain = r.key == "today" && domains.contains(domainKey)
        let page = ComposeScreen(
            route: r,
            onNavigate: { next in navigate(next, from: r, tab: t) },
            onBack: { pop(t) },
            onSettings: {
                // ADR 0032 §1: the sheet opens over this page.
                ScreenViewControllerKt.FeedbackOver(routeKey: r.key, arg: r.arg)
                present(.settings(""))
            },
            onTitle: { title in if titles[r] != title { titles[r] = title } }
        )
        .id(r)
        // Content runs edge to edge; Compose pads its scroll content by the safe area, so it starts under the bar and never
        // slides under it (R3).
        .ignoresSafeArea()
        // R3: an opaque `bg` bar on every page.
        .toolbarBackground(Color(uiColor: shellBg(largeText: bus.largeText)), for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        if root {
            // R3: an .inlineLarge system-font title (Compose scrolling is not a UIScrollView, so a .large title would never
            // collapse) and the toolbar trio (R2).
            page
                .navigationTitle(words[t.rawValue] ?? "")
                .toolbarTitleDisplayMode(.inlineLarge)
                .toolbar { rootToolbar(t) }
        } else {
            page
                .navigationTitle(title(r))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    if isDomain && !domainSwitcherInPage {
                        // D23: the domain switcher in the principal slot (iPad, normal text; #90: elsewhere the page draws its own, the bar has the title); switching replaces the page, back returns where it came from.
                        ToolbarItem(placement: .principal) {
                            Picker(words["domainPicker"] ?? "", selection: Binding(
                                get: { domainKey },
                                set: { new in
                                    guard var p = paths[t], !p.isEmpty else { return }
                                    p[p.count - 1] = Route(key: "today", arg: new)
                                    var tx = Transaction()
                                    tx.disablesAnimations = true
                                    withTransaction(tx) { paths[t] = p }
                                }
                            )) {
                                ForEach(domains, id: \.self) { d in Text(words[d] ?? d).tag(d) }
                            }
                            .pickerStyle(.segmented)
                            .frame(maxWidth: 360)
                            .accessibilityLabel(words["domainPicker"] ?? "")
                        }
                    }
                }
        }
    }
}

struct ComposeScreen: UIViewControllerRepresentable {
    let route: Route
    let onNavigate: (Route) -> Void
    let onBack: () -> Void
    let onSettings: () -> Void
    var onTitle: (String) -> Void = { _ in }
    /// #92: the canvas follows Increase Contrast and the app's own large-text switch, also on a page that is already open.
    @EnvironmentObject private var bus: ShellBus

    func makeUIViewController(context: Context) -> UIViewController {
        let vc = ScreenViewControllerKt.ScreenViewController(
            route: route.key,
            arg: route.arg,
            onNavigate: { key, arg in onNavigate(Route(key: key, arg: arg)) },
            onBack: onBack,
            onSettings: onSettings,
            onTitle: onTitle
        )
        // The stone canvas behind Compose's first frame (no white flash under the bars).
        vc.view.backgroundColor = shellBg(largeText: bus.largeText)
        return vc
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {
        controller.view.backgroundColor = shellBg(largeText: bus.largeText)
    }
}

/// Spike check 5: milliseconds from process start to the run loop after the first root appearance (unified log).
enum StartClock {
    static func report() {
        DispatchQueue.main.async {
            var info = kinfo_proc()
            var size = MemoryLayout<kinfo_proc>.stride
            var mib: [Int32] = [CTL_KERN, KERN_PROC, KERN_PROC_PID, getpid()]
            guard sysctl(&mib, 4, &info, &size, nil, 0) == 0 else { return }
            let start = info.kp_proc.p_starttime
            let started = Double(start.tv_sec) + Double(start.tv_usec) / 1_000_000
            let ms = (Date().timeIntervalSince1970 - started) * 1000
            NSLog("gc-start-ms %d", Int(ms))
        }
    }
}

struct ComposeRoot: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        // ADR 0050 A4: the same bridge as `Root` sets, before this chrome starts its own login check.
        ScreenViewControllerKt.SetDevicePush(push: DevicePushImpl.shared)
        return MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
