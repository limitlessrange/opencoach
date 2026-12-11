# Redesign brief (user request 2026-11-29, lead: architect)

The user asked for a UI/UX redesign AND implementation of the iPhone/iPad app, done autonomously overnight (no
questions; every assumption and trade-off documented). Branch `redesign/ui-ux`.

## Goal
The app grew from a Garmin dashboard into a coach (weight, meals, workouts, how you feel, calendar). Redesign
structure, navigation and flows from today's functionality, not from how the current UI is organised. Not a rebuild:
reuse well-built composables that fit; prefer standard components (Material 3 for Compose content, Apple HIG
conventions for the iOS shell) over custom ones; custom only when nothing standard fits; keep what works.

## Fixed constraints (from the user and the repo)
1. **Architecture stays** (01-inventory §1): KMP `mobile/shared` (API, stores, forms, text) + Compose Multiplatform
   `mobile/ui` (screen content) hosted in a SwiftUI shell `mobile/iosApp` (TabView, NavigationStack per tab, sheets,
   form bars, dialogs, scanner). No migration between UI approaches. Targets: iOS (arm64 + simulator) + JVM (snapshot
   tests only). There is no Android target; none is added.
2. **Business logic in `mobile/shared` stays untouched** (stores, API, forms, text formatting). Presentation layer only:
   `mobile/ui` and `mobile/iosApp`. If a screen truly needs a new derived value, compute it in `mobile/ui`; a change in
   shared is a last resort and must be listed as an exception.
3. **No API, data model or backend change.** All existing functionality stays reachable and working (01-inventory §2
   is the checklist).
4. **Words.** Client strings live in ADR words tables copied verbatim by web and app with parity tests (0019, 0020,
   0021 §10, 0022 §10, 0023 §8). Reuse existing keys wherever possible. Changing or removing an existing row would
   break the web, so don't. Genuinely new strings go into ONE new table, ADR 0024 "App redesign" §Words (app-only,
   NL + EN, glossary `docs/design/glossary-nl.md`), with its own app parity test.
5. **Dependencies.** No new third-party UI dependencies unless strongly justified; never alpha/experimental libraries.
   Compose Material 3 is already a dependency (barely used).
6. **Platform feel.** iOS conventions for navigation (native back, edge swipe, tab bar, sheets with detents), Dynamic
   Type up to AX5, safe areas, VoiceOver, 44 pt targets, WCAG 2.2 AA. iPad: adaptive (sidebar / split where it helps).
7. **Web.** The web client shares the v4 design system and the words. This redesign is app-first; the web follows in a
   later deliverable. Say where a decision would force the web to diverge.
8. **Safety rules** from CLAUDE.md stay: secrets write-only, never stored on device, R32 every setting editable in the
   app, no Garmin writes.

## Inputs
- `docs/redesign/01-inventory.md` (features, frequency, JTBD, problems, component inventory, constraints)
- `docs/redesign/02-research.md` (6 comparable apps, M3, HIG, WCAG 2.2, Compose-on-iOS notes)
- Current design system: `docs/design/v4/system.md`, `decisions.md`, `week-coach.md`, `food.md`
- Code: `mobile/ui/src/commonMain`, `mobile/ui/src/iosMain/.../ScreenViewController.kt`, `mobile/iosApp/GarminCoach/*.swift`
- Not built yet but designed and accepted: phone calendars app UI (ADR 0023, `week-coach.md` §11.3) — place it in the
  new IA.

## Process
Phase 3: five specialists write proposals in `docs/redesign/proposals/`. Phase 4: each critiques the others; the lead
decides. Phase 5: `docs/redesign.md`. Phase 6: implementation (tokens/components → navigation → screens), building
and testing after each step. Phase 7: `docs/REDESIGN_REPORT.md`.
