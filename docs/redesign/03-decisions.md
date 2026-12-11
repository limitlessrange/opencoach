# Redesign decisions (phase 4, lead designer = architect, 2026-11-29)

Inputs: proposals 01–05 and reviews 01–05 in this folder. Where the team disagreed, the call and the reason are below.
Every decision keeps the architecture (SwiftUI shell + Compose content + untouched `mobile/shared`), the API and all
functionality. "Must" = implemented tonight; "Nice" = only if time remains, else listed in the report.

## Structure and navigation
- **R1 Tabs (Must): Vandaag · Eten · Week · Trainingen · Verloop.** Unanimous after review. Food is the most frequent
  job and gets a tab; Trainingen stays because it is used per session; a Coach tab was rejected (chat is weekly, the
  coach's output is inline). Dagboek leaves the tab bar.
- **R2 Toolbar on every tab root (Must): Coach · Instellingen (`gearshape`) · `+` (Eten toevoegen)**, each a `Label`
  with a word. `+` opens the food add sheet. Long-press menu (Nice): food methods only (Gepland, Zoeken, Scan,
  Beschrijven, Snel) — UXR review: a button announced as "Eten toevoegen" must not hide Dagboek or Plek toevoegen.
  Every menu item also exists in content (VoiceOver reach of `Menu(primaryAction:)` is unverified). The Eten root also
  keeps its own ink "Eten toevoegen" button for thumb reach.
- **R3 Titles (Must): `.toolbarTitleDisplayMode(.inlineLarge)`, system font, opaque `bg` bar.** Compose scrolling is
  not a `UIScrollView`, so a `.large` title would never collapse (05, confirmed by 02/04). Archivo in the bar dropped.
  If iOS 26 glass ignores the bar background, Compose content starts below the bar.
- **R4 No tab switch that carries a selection (Must).** Vandaag's Eten and Week summary rows may switch to that tab's
  ROOT (the tab is the home of that content; one stack per subject keeps the shell's lifecycle hooks single). Every
  other door pushes in the current stack: the Sunday draft door pushes `week:next`, a workout pushes `workout:<id>`,
  the check-in's journal link pushes `journal`. Removes the five cross-tab jumps (inventory P9).
- **R5 Sheets (Must): one sheet at a time through one `activeSheet` enum** in the shell (replaces the six flags and
  the 0.6 s sheet-swap timer). Follow-ups inside a sheet push in that sheet's stack (opt-in, Taalmodel form).
- **R6 Forms (Must): settings forms open as contextual form sheets**, read pages push. Chosen over "forms pushed in
  any stack" (02) because `FormRegistry` holds one active form (`shared/state/Forms.kt`) — one sheet at a time keeps
  that true without touching shared (05, 03). Rep range and server address become form pages in a sheet (no
  Compose-drawn sheet, no inline edit).
- **R7 Native back everywhere (Must):** the hand-drawn "‹" links (Trainingen detail, Day detail duplicate back, Wat
  werkt evidence, body zoom) become native routes. Food steps use the native back (chevron, `.toolbarRole(.editor)`
  so the title never reads "Toevoegen" beside the "Toevoegen" commit). Stores those pages need are lifted out of the
  composition into `mobile/ui` holders (presentation layer; no shared change).
- **R8 Settings root (Must):** [Aan de slag, while steps are open] · Account (Ingelogd als, Server, Wachtwoord,
  Uitloggen, Overal uitloggen) · Coach (Coach, Taalmodel) · Koppelingen (Garmin-sleutel, Agenda's — phone calendars
  first, Mealie) · Gegevens · Taal · Beheer (admin only) · Over. Max depth 3. "Beheer" is the only new word.
- **R9 iPad (Must: works as today with the new tabs; Nice: `.sidebarAdaptable` with sidebar-only Dagboek, Wat werkt,
  Coach, Instellingen).** Existing Compose list-detail panes stay.
- **R10 Keyboard (Must):** Compose `onFocusBehavior = DoNothing` + `imePadding()` on every scroll container with a
  field (one strategy, no double gap).
- **R11 ⌘ shortcuts (Must: `.commands` with ⌘N add food, ⌘J journal, ⌘1–5 tabs). Home Screen quick actions: Nice**
  (need a scene delegate and must wait for login).

## Vandaag
- **R12 Order (Must):** date line · verdict (stair word, headline; the deck sentence is the first to drop below the
  fold) · today's plan (WorkoutRow collapsed + the current planned meal with an inline "Gegeten") · Eten | Gewicht
  readouts side by side · ONE prompt slot. `TodayFoldTest` is rewritten to pin these four answers (not deleted).
- **R13 Prompt slot order (Must):** missing/expired Garmin key (blocked card) → check-in → one coach proposal → Sunday
  draft → Aan de slag. The check-in keeps its Dagboek links visible when collapsed.
- **R14 First run (Must): the Aan de slag card in the prompt slot**, not an auto-opened sheet (01 + 03 converged; an
  auto-sheet nags after every re-login). The web keeps its after-login offer (divergence noted).
- **R15 Inline "Gegeten" (Must)**, no undo: the result line carries "Aanpassen", which opens that entry's editor
  (delete from there). Undo/one-tap re-add need store changes (E1/E2) — not done; shared stays untouched.

## Weight
- **R16 Gewicht page (Must):** the Gewicht readout pushes a page composed from existing parts: wide `WeightRow`, the
  pace sentence with "Tempo aanpassen" (pace form sheet), the 8-week history, a link to Je dagdoel. Chosen over
  "push Dagdoel" (03) because "is my weight on track" is its own job (01, 02); no new data.

## Visual system and components
- **R17 v4 stays** (single ink, no valence, Archivo, chart grammar, hairlines, inline results).
- **R18 Material 3 as the engine (Must):** `GcTheme` builds a full M3 `ColorScheme`, `Typography` and `Shapes` from
  the v4 tokens. Typography is built from the scaled `GcType` roles (`gcMaterialTypography`, all 15 slots) — this
  fixes the Dynamic Type bug both 04 and 05 found. Ripple off, no tonal tint, 44 pt minimum targets, `outline = edge`
  (hairline fails 1.4.11 as a control border). jvmTest at AX5 fails when any slot is unscaled.
- **R19 Components (Must):** the 27 look-alikes consolidate into the 04 set: `GcButton` (Primary/Secondary/Plain =
  M3 Button/OutlinedButton/TextButton), `GcSegmented` (M3 `SegmentedButton`; not experimental in material3 1.9.0 per
  `javap`, 04 review; fallback the existing Track if AX5 heights fail), `GcListItem` (M3 slot names, iOS heights
  44/56 and a fixed › column — M3 `ListItem`'s 56/72/88 pt would add ~190 pt to a food day), `GcTextField`
  (M3 DecorationBox over BasicTextField, label above), `GcSearchField`, `GcToggleRow` (M3 Switch/Checkbox),
  `GcFilterChips`, `GcStepper`, `GcDayPager`, `GcLede`, `ResultLine` (with action slot), `SetApartAction`,
  `Readout`, `PromptCard`, `GcButtonRow`. Unused icons removed. Try removing the module-wide experimental opt-in.
- **R20 Asset-catalog colours (Nice):** five sets (bg, surface, ink2, ink3, edge) with High Contrast variants + a
  parity test against `Colors.kt`. If skipped, the shell passes `bg` from Kotlin for the opaque bar.
- **R21 Previews:** `@Preview` composables for new and changed screens if Compose Multiplatform's stable preview
  annotation is available without an experimental dependency; otherwise the JVM snapshot tests are the previews
  (documented in the report).

## Words, scope, process
- **R22 Words:** existing ADR rows are reused and never changed (the web copies them). Genuinely new strings go into
  `docs/adr/0024-app-redesign.md` §Words (app-only) with an app parity test.
- **R23 Phone calendars (ADR 0023) app UI: moved OUT of the redesign (amended after phase 5).** Its app client (DTO
  fields, PUT/DELETE, installId, words dictionary) does not exist in `mobile/shared` yet (redesign.md §10 X1/X2), and the
  brief keeps shared untouched. It is a feature, not a redesign: it follows as its own deliverable on top of this
  branch, placed where the new IA says (Koppelingen › Agenda's, phone calendars first). The redesign leaves that slot
  ready (the Agenda's page lists ICS feeds as today).
- **R24 Web:** not changed tonight; divergences (tabs, first run, toolbar) are listed for a later web deliverable.
- **R25 Implementation order:** (A) theme/tokens + shared components → (B) shell navigation (tabs, toolbar, titles,
  sheets, forms, routes, keyboard, shortcuts) → (C) screens: Vandaag + Gewicht, Eten, Week/Trainingen/Verloop/
  Dagboek, Settings → (D) phone calendars. Build + all tests after each step; review per step; commit per step.
