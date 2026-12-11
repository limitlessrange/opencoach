# App redesign — morning report (2026-11-30)

Branch **`redesign/ui-ux`** (not merged into `main`; nothing pushed). 16 commits (one per phase/step, plus rulings and
review fixes), from `0236b3b7` to the last commit on the branch. Base: `main` at `d094aabc` (food log app screens). The whole record lives in
`docs/redesign/` (brief, inventory, research, proposals, reviews, decisions, before/after), `docs/redesign.md` (the
design document + feature checklist) and `docs/adr/0024-app-redesign.md` (amended rules, rulings, new words).

## 1. What changed and why

The app had grown from a Garmin dashboard into a coach (weight, meals, workouts, how you feel, calendar), but its
structure still led with the dashboard: Vandaag opened on the Garmin readiness verdict, logging food took 2–4 taps,
weight was not on Vandaag, five doors jumped between tabs and lost the back stack, settings were one 18-page sheet,
and the coach chat had no fixed home (`docs/redesign/01-inventory.md` §5).

| Area | Before | After | Why (decision) |
|---|---|---|---|
| Tabs | Vandaag · Week · Trainingen · Verloop · Dagboek | **Vandaag · Eten · Week · Trainingen · Verloop**; Dagboek is pushed (check-in links, doors, ⌘J) | food is the most frequent job (R1) |
| Global actions | gear drawn in Compose on some roots; chat 2 taps; food add 2 taps | native toolbar on every root: **Coach · Instellingen · `+` (Eten toevoegen)**, labelled for VoiceOver; long-press `+` = food methods | 1 tap to log food and to reach the coach (R2) |
| Titles | roots hid the bar; five header patterns | native `.inlineLarge` titles, system font, opaque bar | Compose scroll can't collapse a large title (R3) |
| Navigation | 5 cross-tab jumps; hand-drawn "‹" links (no edge swipe) | doors push in the current stack (`workout:<id>`, `week:next`, `journal`, `insight:<id>`); native back + edge swipe everywhere; only Vandaag's Eten/Week rows switch to that tab's root | back works as on iOS (R4, R7) |
| Sheets & forms | six sheet flags + a 0.6 s swap timer; Compose-drawn rep-range sheet; inline server edit | one `SheetCoordinator` (Swift, logic-tested), one sheet at a time; settings forms as contextual form sheets; follow-ups push inside a sheet | predictable, keeps the single-form registry valid (R5, R6) |
| Vandaag | verdict first; plan, food and proposals lower; no weight | date · verdict · **today's plan** (workout + planned meal with inline **Gegeten**) · **Eten \| Gewicht** readouts · **one prompt slot** (missing key → check-in → proposal → Sunday draft → Aan de slag) | the four daily answers above the fold (R12–R15) |
| Weight | foot of Week + Presteren detail | **Gewicht page** (readout on Vandaag → push): weight trend, pace + "Tempo aanpassen", 8-week history, Je dagdoel | "is my weight on track" is its own job (R16) |
| Settings | one 18-page sheet | Account · Coach · Koppelingen (Garmin-sleutel, Agenda's, Mealie) · Gegevens · Taal · Beheer (admin) · Over; max depth 3 | find things, same grammar everywhere (R8) |
| Visual system | v4 look, Material 3 barely used, M3 text ignored Dynamic Type | v4 look kept (single ink, no valence, Archivo, chart grammar); **Material 3 as the engine** (ColorScheme/Typography/Shapes from v4 tokens; ripple off; 44 pt minimum; `outline = edge`) | standard parts without an Android look; fixes a Dynamic Type bug (R17, R18) |
| Components | 27 look-alikes (6 text fields, 6 text buttons, 3 filled buttons, 5 row types, 4 steppers) | 15 shared components (GcButton, GcSegmented, GcListItem, GcTextField, GcSearchField, GcToggleRow, GcFilterChips, GcStepper, GcDayPager, GcLede, ResultLine, SetApartAction, Readout, PromptCard, GcButtonRow) + gallery + `@Preview` | consistency, accessibility in one place (R19) |
| Keyboard / iPad / shortcuts | double keyboard gap risk; gear hidden on iPad | one keyboard strategy (no double gap); iPad toolbar trio always visible; `.commands` ⌘N ⌘J ⌘1–5 ⌘R ⌘, | platform feel (R9–R11) |

Measured by the success criteria of `docs/redesign/proposals/01-ux-research.md`: food methods 1 tap from every root
(was 2), planned meal 1 tap on Vandaag (was 3–4), coach 1 tap (was 2), weight visible without scrolling (was 1 tap +
2 scrolls), 0 tab jumps that carry a selection (was 5). Five occasional paths got one tap slower (redesign.md §6.7).

## 2. Process (phases 1–7)

1. **Inventory** (`docs/redesign/01-inventory.md`): architecture, 75 features with frequency, jobs-to-be-done, flows,
   problems with file:line evidence, component inventory.
2. **Research** (`02-research.md`): Oura, WHOOP, Garmin Connect, Runna, MacroFactor, MyFitnessPal; Material 3, Apple
   HIG, WCAG 2.2, adaptive layouts, Compose-on-iOS notes. Every claim sourced.
3. **Design team** (`proposals/01–05`): UX researcher, information architect, interaction designer, UI designer,
   platform & accessibility specialist, in parallel.
4. **Design review** (`reviews/01–05`): each critiqued the other four; the lead decided (`03-decisions.md` R1–R25).
5. **Design document** `docs/redesign.md` + `docs/adr/0024-app-redesign.md`.
6. **Implementation** in steps, each built, tested, reviewed by an independent reviewer and committed:
   A theme + components (`00b30145`) → B navigation (`6b39b10d`) → C1 Vandaag + Gewicht (`8a560985`) → C2 other tabs,
   settings, review fixes (`22245b5b`) → final-review fixes (`a0a367cd`) → a final design pass with before/after
   (`fb7bf896`, `docs/redesign/04-before-after.md`) → C3 design-pass fixes (`5a10bf24`). Review findings were fixed
   in the next step; rulings made along the way are in ADR 0024 §4.1.
7. This report.

## 3. Components: reused, replaced, removed

- **Reused as they were (fit the new design):** the v4 tokens/colours/type roles, chart components (Readiness,
  weight mini, history chart), `WorkoutRow`, `WeightRow`, `ProposalCard` (restyled buttons), the food add flow screens
  and editor (restyled), the native scanner, `IosDatePicker`, the setup flow.
- **Replaced by the consolidated set (M3 underneath):** InkButton, PillButton, GhostButton, TextVerb, ArrowLink,
  InkVerb, DangerVerb, VerbRow → `GcButton`/`SetApartAction`; FormTextField/FormField/FoodInput/SearchField →
  `GcTextField`/`GcSearchField`; CheckRow → `GcToggleRow`; Lede variants → `GcLede`; both ChevronRows, NavRow →
  `GcListItem`; SegmentedField and the Dagboek scope switch → `GcSegmented`; SectionLabel → `GcSectionHeader`;
  RepRangeSheet (Compose-drawn) → a form page in a native sheet; LargeTitle/RoundIconButton/gear headers → the native bar.
- **Removed (proven unused):** FoodRow, WeekCoachGroup, Section, Muted, Gap, FieldLine, the old Lede,
  `archivoTypography`, unused icons (Today, WhatWorks, Brand, Body), the `DismissAttempt` sheet-delegate proxy (relied
  on SwiftUI internals), the module-wide experimental Material 3 opt-in (not needed).
- **Kept on purpose (old component, listed for a later pass):** `Segmented` (~20 uses with compact/wrap behaviour
  GcSegmented lacks), `Track` (workout status), Chip/ChipFlow (multi-select + dashed variant), the Kracht stepper and the
  profile/time steppers, KvRow, Panel (45 uses), DoorList, Polite (21), PickRow, CommitCapsule, LabelValue, the login
  fields, the Compose chrome (it only hosts the JVM snapshots).
- **Dependency added:** `org.jetbrains.compose.ui:ui-tooling-preview` 1.12.2 (JetBrains, same version as Compose,
  stable, design-time annotations) — because you asked for `@Preview` composables. No other dependency.

## 4. Before/after per screen

See **`docs/redesign/04-before-after.md`** (per screen: what changed, why, verdict, image paths) and the images it
lists first. Short version:

| Screen | Before | After |
|---|---|---|
| Vandaag | verdict, three answers, then plan/food/proposals | plan + Eten \| Gewicht + one prompt above the fold; answers below |
| Gewicht | — (Week foot) | new page |
| Eten | a pushed page from a Vandaag row | tab root with day pager, Je dagdoel, own "Eten toevoegen"; scan button in the add sheet's method row |
| Week | weight row at the foot; Settings-sheet doors | no weight row; doors push in Week (coach page, Agenda's/Mealie) |
| Trainingen | in-place detail swap with a drawn back link | grouped list, filter chips, native workout push |
| Verloop | Wat werkt door as a custom row | list row; day detail native push |
| Dagboek | a tab | pushed page, scope switch as `GcSegmented`, title follows the scope |
| Instellingen | one long sheet | grouped root + Account, Coach, Koppelingen pages, form sheets |
| iPad | gear visible, some items hidden | trio always visible; Vandaag in two columns from 820 pt (portrait too); panes as before |
| Coach on/off | label-less Uit │ Aan segments | a real Switch that only turns on after the opt-in |

## 5. Incomplete, not migrated, known issues

- **Phone calendars app UI (ADR 0023) — deferred on purpose.** It needs an app API client in `mobile/shared`, which
  the brief keeps untouched (redesign.md §10.2). Its place is reserved in Koppelingen › Agenda's. Next deliverable.
- **Checklist:** `docs/redesign.md` §12 ticks only what a test or a simulator walk proved (22 of 84 lines). The final
  review found every feature reachable and nothing lost; the open lines are "reachable, not yet walked on a device".
- **Login and first-login password screens** (AU2/AU3) still use the old field components.
- **iPad:** the sidebar-only items (Nice) are not built; the root's large title is not shown under iPadOS 26's
  tab-in-bar; the toolbar trio is one grouped item (accepted deviation, ADR 0024 §4.1).
- **Not tested on a device or simulator:** the `+` long-press menu, ⌘1–5, ⌘R, ⌘,, a Taal switch, the camera scan
  button (the simulator has no scanner), VoiceOver with a real screen reader (only the accessibility tree), Home
  Screen quick actions (not built, Nice).
- **Small carry-overs that need `mobile/shared` (left alone):** a pushed `week:next` also moves the Week root to next
  week; "Gegeten" on Vandaag resets the Eten tab's day; the Eten readout splits `FoodText.rowValue` at " · ".
- **Accessibility text sizes (after C3):** hyphenation does nothing on iOS/Skia, so long words are kept whole by
  layout: at AX sizes grouped lists draw flat (no inset box) and a row's › follows its last word. On the iPhone SE at
  AX5 one very long word ("Pompoensoep", 346 pt) still exceeds the 335 pt column. Card titles (e.g. "Even checken")
  still grow past the headline at AX5; labels and buttons now cap at AX3.
- **Design-pass nits not done:** N2, N4–N8, N10, N11 in `docs/redesign/04-before-after.md` (e.g. the ink rule under
  the bar, titles that repeat the tab name), and empty space under the verdict on iPad landscape.
- **JVM snapshots** render a Compose stand-in for the chrome (now without the old gear/"Coach ›"), not the native
  bar; the native shell is proven by the XCUITests and simulator shots. The harness now waits until a page's skeleton
  has left the scene (never writes a skeleton); about once in five runs a scene doesn't redraw and is retried (max 3,
  then the task fails loudly) — root cause unknown.
- **Flaky test watch:** `WeekRouteTest` "…at iPad width" timed out once on a cold full run (timeout raised to 30 s);
  on the iPad `ShellSpikeUITests.testCommandsRespectTheSheetOnScreen` failed once because the software keyboard
  didn't take the typed character (passed alone).
- **M1 (checked, not a bug):** the Eten readout updates after "Gegeten" (test with a stateful fixture: 820 → 615 kcal
  left); the old screenshot showed the stateless fixture server.
- **Disk:** the Mac had ~7 GiB free at the end of the night; the full snapshot suite and DerivedData are large.

## 6. Open questions for you

1. **Security (pre-existing, not changed):** Compose 1.12 marks every secret field (Garmin key, model key, Mealie
   token, calendar URL) as a password field on iOS. Please check on your phone whether iOS offers to *save* the key
   in Passwords when you enter it. If it does, I'd switch those fields to a non-secure ASCII keyboard with masking
   (ADR 0024 §4.1).
2. **Merge:** review the branch on your phone first (I can install it the same way as before). Merge into `main`
   when you're happy; the web then needs a follow-up to match tabs, Vandaag order, Gewicht and Settings grouping
   (redesign.md §13).
3. **Dagboek:** it left the tab bar (reached via the check-in, doors and ⌘J). If you use it daily, a 4-tab variant
   with Dagboek back is the documented fallback (proposal 02 §9).
4. **Phone calendars:** shall I build them next, on top of this branch?

## 7. Suggested next steps

1. Install the branch on your iPhone and run the 12-task usability script in
   `docs/redesign/proposals/01-ux-research.md` (screen-record it); it replaces the guessed usage frequencies.
2. Decide question 1 (key fields) and question 3 (Dagboek).
3. Phone calendars on the new structure (ADR 0023; needs the shared client, X1/X2).
4. A small pass on the kept look-alikes (Segmented, Chip, steppers, Panel) and the login fields.
5. The web follow-up (redesign.md §13).
6. Run the iPad XCUITest suite once more in full (only one test was re-run after its last fix).

## 8. Verification (last full runs, real counts)

- `cd mobile && ./gradlew build --rerun-tasks -Xmx6g` (final tree, after the C3 review fix that keeps the inline ›
  out of VoiceOver): BUILD SUCCESSFUL — shared jvmTest 593, shared iosSimulatorArm64Test 583, ui jvmTest 97, ui
  iosSimulatorArm64Test 5; 0 failures, 0 errors, 0 skipped. Each C3 fix and the review fix was revert-checked (its
  test fails without it).
- Snapshots: full suite on the C2 tree 139/0; on the C3 tree the touched classes (TodayRedesign 13, FoodFixRound 5,
  ComponentGallery 1, Plan 39, Food 9, RedesignShell 4) all 0 failures (the full suite was not re-run: disk space).
- `xcodegen && xcodebuild … -sdk iphonesimulator build`: BUILD SUCCEEDED; `build-for-testing` after the final fixes:
  TEST BUILD SUCCEEDED.
- XCUITest against the synthetic fixture server (C3 tree): iPhone 17 — ShellSpikeUITests 12/0,
  TodayRedesignUITests 4/0; iPad Pro 11 — TodayRedesignUITests 3 + fold skipped, ShellSpikeUITests 10 + 1 skipped +
  1 keyboard-typing flake (passed alone). C2 tree: iPhone SE (3rd gen) fold metrics pass; Swift logic tests
  (`ShellLogic`, SheetCoordinatorTests) 9/0.
- `git diff main...redesign/ui-ux --stat -- mobile/shared backend frontend` is empty: presentation only, no API change.
