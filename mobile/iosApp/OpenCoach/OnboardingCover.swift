import SwiftUI
import OpenCoachKit

/// ADR 0033 section 9 (design D94): the first-run flow as a full-screen cover over the shell. Welkom is the root of its own stack; Stap 1-3 are
/// pushed, one Compose step each (`ScreenViewController` route `onboarding`, arg = the step key). The shared `OnboardingStore` is the truth:
/// forward buttons in the steps ask it (it writes the step, then moves); the native back (the bar's button or the edge swipe) pops the page and
/// asks it to show and write the step before. There is no close button; Later (Welkom) and Klaar (step 3) finish the flow in the store, which
/// closes this cover. The pure rules (stack for a step, what a pop means) are `OnboardingFlow` in `ShellModel.swift`, tested without a simulator.
///
/// Step 3's "Koppel een model" pushes the Taalmodel form (with its own Annuleren / Opslaan bar) and its model list on this stack, and Garmin's
/// token page opens in an in-app Safari view, as in Instellingen.
struct OnboardingCover: View {
    let words: [String: String]
    /// The step the shared store says (`ObserveOnboarding`).
    let step: String
    /// The shell's tint (ADR 0034 section 17: Volt, Flare or Pulse).
    let tint: Color
    /// #92: the bar's canvas follows Increase Contrast and the app's large-text switch.
    @EnvironmentObject private var bus: ShellBus
    @State private var path: [String] = []
    @State private var safari: SafariItem?
    @State private var saving = false
    @State private var canSave = false
    @State private var formDirty = false
    @State private var confirmDiscard = false
    @State private var observations: [AuthObservation] = []

    var body: some View {
        NavigationStack(path: $path) {
            page("welcome")
                .navigationDestination(for: String.self) { page($0) }
        }
        .tint(tint)
        .sheet(item: $safari) { item in SafariView(url: item.url).ignoresSafeArea() }
        .onAppear {
            path = OnboardingFlow.stack(for: step, keeping: [])
            if observations.isEmpty {
                observations = [
                    ScreenViewControllerKt.ObserveSaving { s in saving = s.boolValue },
                    ScreenViewControllerKt.ObserveFormCanSave { c in canSave = c.boolValue },
                    ScreenViewControllerKt.ObserveFormDirty { d in formDirty = d.boolValue },
                ]
            }
        }
        .onDisappear {
            for o in observations { o.cancel() }
            observations = []
        }
        // The store moved (a forward button, a resume, a read from another device): the stack follows.
        .onChange(of: step) { _, new in
            let next = OnboardingFlow.stack(for: new, keeping: path)
            if next != path { path = next }
        }
        // A native back: the store shows and writes the step the stack now shows (nothing is written when it already is that step).
        .onChange(of: path) { old, new in
            if OnboardingFlow.isPop(from: old, to: new) {
                ScreenViewControllerKt.OnboardingMoveTo(step: OnboardingFlow.step(of: new))
            }
        }
    }

    private func navigate(_ next: Route) {
        switch next.key {
        case "settings-coach-model", "settings-coach-model-pick":
            if path.last != next.key { path.append(next.key) }
        case "safari":
            // Only the key pages of Garmin (step 1) and Perplexity (the Taalmodel form over step 3).
            if let url = ExternalPages.url(next.arg) { safari = SafariItem(url: url) }
        default:
            break
        }
    }

    @ViewBuilder
    private func page(_ key: String) -> some View {
        if key == "settings-coach-model-pick" {
            ModelPickerPage(words: words, close: { _ = path.popLast() })
                .navigationTitle(words[key] ?? "")
                .navigationBarTitleDisplayMode(.inline)
        } else if key == "settings-coach-model" {
            modelForm(key)
        } else {
            ComposeScreen(route: OnboardingFlow.route(key), onNavigate: navigate, onBack: {}, onSettings: {})
                .ignoresSafeArea()
                .navigationBarTitleDisplayMode(.inline)
                .toolbarBackground(Color(uiColor: shellBg(largeText: bus.largeText)), for: .navigationBar)
                .toolbarBackground(.visible, for: .navigationBar)
        }
    }

    /// The Taalmodel form over step 3: Annuleren | title | Opslaan, the form grammar of Instellingen. A saved model is read by the coach
    /// store (`FormSheetSaved`), so step 3 shows it as linked when the form closes.
    private func modelForm(_ key: String) -> some View {
        let title = ScreenViewControllerKt.ShellTitle(route: key, arg: "") ?? words[key] ?? ""
        let leave: () -> Void = { _ = path.popLast() }
        return ComposeScreen(route: Route(key: key, arg: ""), onNavigate: navigate, onBack: leave, onSettings: {})
            .ignoresSafeArea()
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .navigationBarBackButtonHidden(true)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    // A10: a form with typed changes asks before it is thrown away (as every form of Instellingen does).
                    Button(words["cancel"] ?? "") { if formDirty { confirmDiscard = true } else { leave() } }
                        .disabled(saving)
                        .confirmationDialog(words["formDiscardTitle"] ?? "", isPresented: $confirmDiscard, titleVisibility: .visible) {
                            Button(words["formDiscard"] ?? "", role: .destructive) { leave() }
                            Button(words["formKeepEditing"] ?? "", role: .cancel) {}
                        }
                }
                ToolbarItem(placement: .confirmationAction) {
                    if saving {
                        ProgressView().accessibilityLabel(words["saving"] ?? "").accessibilityValue("")
                    } else {
                        Button(words["save"] ?? "") {
                            ScreenViewControllerKt.FormSave(onDone: {
                                leave()
                                ScreenViewControllerKt.FormSheetSaved()
                            })
                        }
                        .fontWeight(.semibold)
                        .disabled(!canSave)
                    }
                }
            }
    }
}
