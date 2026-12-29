# GarminCoach app redesign (iPhone + iPad)

> **Update 2026-11-30 (ADR 0024 §4.2, "the coach is the heart"):** the Coach is the second tab (Vandaag · Coach ·
> Eten · Week · Verloop), the toolbar is `[Instellingen] [+]` (iPad: `+` · Instellingen), Trainingen is a segment of
> Verloop and Vandaag has a "Vraag je coach" line. §4.5, §6.1, §6.2 and §6.4 are updated; wherever another section,
> screen mock-up, word map or checklist row still says "toolbar trio", "Coach · Instellingen · +" or "Trainingen
> tab", §4.2 wins (the checklist's `testFiveTabsWithTheToolbarTrio` is now `testFiveTabsWithTheToolbarPair`).

- Phase 5 design document, 2026-11-29. Binding: [`docs/redesign/03-decisions.md`](redesign/03-decisions.md) (R1–R25).
  Where a proposal or review disagrees with a decision, the decision wins.
- ADR: [`docs/adr/0024-app-redesign.md`](adr/0024-app-redesign.md) (the rules it amends and the new words).
- Inputs: [brief](redesign/00-brief.md), [inventory](redesign/01-inventory.md), [research](redesign/02-research.md),
  proposals 01–05 and reviews 01–05 in `docs/redesign/`.
- Abbreviations: **Inv** = 01-inventory, **Res** = 02-research, **P01…P05** = proposals, **Rv01…Rv05** = reviews,
  **R#** = decision in 03-decisions, **[verify]** = only the simulator can confirm it, **Nice** = only if time remains.
- Step letters (R25): **A** theme/tokens + shared components · **B** shell navigation · **C** screens · **D** phone
  calendars.

---

## 1. Summary and goals

The app grew from a Garmin dashboard into a coach (food, weight, workouts, how you feel, calendar). This redesign
reorders the app around those jobs. It keeps the architecture, the data, the words and the v4 look.

**What changes**

| # | Change | Decision |
|---|---|---|
| 1 | Tabs **Vandaag · Eten · Week · Trainingen · Verloop**. Dagboek leaves the tab bar | R1 |
| 2 | Same toolbar on every tab root: **Coach · Instellingen · `+`** (`+` = food add sheet) | R2 |
| 3 | Native bar on tab roots: `.inlineLarge`, system font, opaque `bg` | R3 |
| 4 | No tab switch that carries a selection. Details push in the current stack | R4 |
| 5 | One sheet at a time (`activeSheet` enum). Settings forms open as contextual form sheets | R5, R6 |
| 6 | Native back everywhere; hand-drawn "‹" links become routes | R7 |
| 7 | Settings regrouped: Account · Coach · Koppelingen · Gegevens · Taal · Beheer · Over | R8 |
| 8 | Vandaag answers four questions above the fold: today's plan, kcal left, weight, one prompt | R12, R13 |
| 9 | First run = an "Aan de slag" card in Vandaag's prompt slot | R14 |
| 10 | Inline "Gegeten" for the planned meal on Vandaag (no undo; "Aanpassen" instead) | R15 |
| 11 | New Gewicht page from existing parts | R16 |
| 12 | Material 3 becomes the engine behind the v4 tokens; 27 look-alike components become one set | R17–R19 |
| 13 | Phone calendars (ADR 0023): place reserved in Koppelingen › Agenda's; the feature itself is a separate deliverable (R23 amended) | R23 |

**Goals** (success criteria from P01 §5 as amended by Rv01 §3 and Rv03 §1)

| # | Goal | Before | Target |
|---|---|---|---|
| S1 | Taps to the food methods | 2 from Vandaag | 1 from every tab root |
| S2 | Barcode log of one item, from any tab root | 5–7 | ≤ 4 (`+` · scan · Toevoegen · Klaar) |
| S3 | Log the planned meal | 4 | 1 from Vandaag |
| S4 | Three breakfast items | 10–12 | ≤ 7 with Beschrijven; 8 with recents |
| S5 | Back where I started after logging | Klaar + back | Klaar returns to the origin |
| S6 | Plan, kcal left, weight, prompt visible without scrolling (default text size) | 0 of 4 | 4 of 4 (`TodayFoldTest`) |
| S7 | Today's workout detail | 1 + tab switch | 2, pushed in Vandaag (expand · link) |
| S8 | Cross-tab jumps that carry a selection | 5 | 0 |
| S9 | Morning check-in | 2 + scroll | 1–2, energy track above the fold |
| S10 | Accept the Sunday draft from launch | 2–3 | 2 |
| S11 | "On track for my weight?" | 2–3 screens | 1 screen (Gewicht) |
| S12 | Coach chat from any tab root | 1–2, place varies | 1, same place |
| S13 | Invited athlete: login → key saved | gear-hunt | guided from Vandaag (blocked card) |
| S14 | Pushed pages with a wrong or empty title | ≥ 7 | 0 |
| S15 | Features reachable (Inv §2) | 100 % | 100 % (§6) |
| S16 | Dynamic Type, VoiceOver, targets | partly | AX5 readable (may scroll), 44 pt, WCAG 2.2 AA both themes |

**Fixed constraints** (brief): SwiftUI shell + Compose content stays; `mobile/shared` untouched (exceptions in §10);
no API or backend change; existing word rows never change; no new third-party UI dependency; iOS conventions; the web
follows later.

---

## 2. Feature inventory

Condensed from Inv §2 (where, taps) and Inv §3 (frequency). Taps = from a cold launch on Vandaag, iPhone; ↓ = scroll.
IDs are used again in §6 and §12.

| ID | Feature | Frequency | Old location (taps) |
|---|---|---|---|
| AU1 | Session check | every launch | auth gate (0) |
| AU2 | Login (server, user, password) | setup-once | auth gate (0) |
| AU3 | First-login password | setup-once | MustChangeView (0, forced) |
| AU4 | Aan de slag (setup steps) | setup-once | Settings › Week en coach › Aan de slag (2) |
| VA1 | Date + "Bijgewerkt 07:12 ↻", pull to refresh | daily | Vandaag top line (0/1) |
| VA2 | Verdict (stair word, headline, deck, because; pending, learning) | daily | Vandaag (0) |
| VA3 | Answers Presteren / Herstel (+ spot rows) / Slaap, week row "Je wordt fitter" | daily | Vandaag (0) |
| VA4 | Fits list Past / Liever niet | daily | Vandaag (0↓) |
| VA5 | Gepland row (today's workout) | daily | Vandaag (0↓; tap = Week tab jump) |
| VA6 | Eten row (kcal left, protein) | several/day | Vandaag (0↓; 1 → Eten) |
| VA7 | Check-in: energy, spot follow-ups, moment line | daily | Vandaag (1 each ↓; moment = Dagboek tab jump) |
| VA8 | Coach proposals (today/tomorrow) + "Nog N voorstellen" | ~daily | Vandaag (1↓; more = Week jump) |
| VA9 | Bij jou gezien (effect card) | weekly | Vandaag (1↓) |
| VA10 | Doors: draft waiting, Kracht, Wat werkt, Alle cijfers, In Verloop | weekly | Vandaag (1↓) |
| VA11 | Domain pages Presteren / Herstel / Slaap (+ switcher, range, Presteren weight card) | episodic | push from Vandaag (1; switch +1) |
| VA12 | Alle cijfers en de methode | episodic | push (1) |
| VA13 | Fitter of voorzichtig | weekly | push (1) |
| VA14 | Spot page | episodic | push (1) |
| VA15 | Wat helpt + exercise (Gedaan) | episodic | push (2; Gedaan 3) |
| VA16 | Wat werkt + evidence | weekly | push (1↓; evidence = in-screen swap) |
| ET1 | Food day page (lede, meter, macros, slots, Garmin items, OFF attribution) | several/day | push from Vandaag (1) |
| ET2 | Other day (‹ ›) | weekly | Eten (2) |
| ET3 | Add flow sheet | several/day | Eten › Eten toevoegen (2) |
| ET4 | Eat planned meal | daily | sheet › Gepland (3) |
| ET5 | Search OFF + recent + Mealie recipes (+ amount / recipe step) | several/day | sheet › Zoeken (5–6) |
| ET6 | Barcode scan | several/day | sheet › Zoeken › scan (5) |
| ET7 | Beschrijven (LLM estimate) + confirm | daily | sheet › Beschrijven (5) |
| ET8 | Snel (quick kcal) | daily | sheet › Snel (3 + fields) |
| ET9 | Edit / delete entry | daily | Eten › entry sheet (2; save 3; delete 4 + confirm) |
| ET10 | Hide Garmin item | episodic | Eten (2) |
| ET11 | Incomplete day | daily | Eten (2) |
| ET12 | Dagdoel (ledger, learn, 8-week chart) | weekly | Eten › Je dagdoel (2) |
| ET13 | Change pace | rare | Dagdoel › Tempo ⇒ Settings sheet (3 + save) |
| WK1 | Week header: eyebrow, Coach ›, gear | weekly | Week root (1) |
| WK2 | Lede / generating / failed | weekly | Week (1) |
| WK3 | Make / remake plan | weekly | Week (2) |
| WK4 | Deze week / Volgende week | weekly | Week (2) |
| WK5 | Days: strip, workouts, meals | daily glance | Week (1↓) |
| WK6 | Mark workout Gedaan / Overgeslagen | rare | Week ⌄ (3) |
| WK7 | Open the matched activity | per workout | Week row ⇒ Trainingen tab jump (3) |
| WK8 | Draft bar Neem dit plan / Gooi weg + Mealie line | weekly | Week (2; discard 3) |
| WK9 | Proposal cards in Week | weekly | Week (2) |
| WK10 | Weight row | daily glance | Week foot (1↓↓) |
| WK11 | Doors Coachprofiel / Koppelingen, "Geen agenda gekoppeld" line | rare | Week ⇒ Settings sheet (2) |
| WK12 | Coach chat (transcript, composer, inline proposals, intake) | weekly | Week › Coach › (2) |
| WK13 | Coach opt-in (consent) | setup-once | sheet from chat or Settings (3–4) |
| WK14 | Kracht door in Week | per workout | Week push (2) |
| VL1 | Verloop root (lede, slopes, per week, per day) | weekly | tab (1) |
| VL2 | Day details (+ prev/next; iPad list + detail) | episodic | Verloop › day (2; prev/next 3) |
| VL3 | Wat werkt door at the end | weekly | Verloop (2↓) |
| TR1 | Workout list (weeks, paging, filter) | per workout | tab (1) |
| TR2 | Workout detail (recap, stats, route, HR, mornings after, comparison) | per workout | in-screen swap (2) |
| TR3 | Kracht (advice Gedaan / Negeren) | per workout | push (2) |
| TR4 | Kracht exercise + rep range | episodic | push (3); rep range = Compose sheet (4) |
| TR5 | Voor je lichaam | episodic | Trainingen › spot (3) |
| DB1 | Journal (Vandaag/Gisteren, moments, items, Hoe vaak, note) | episodic | tab (1; log 2) |
| DB2 | Lichaam (body map, add spot, follow-ups, marked, patterns, region zoom) | episodic | Dagboek › Lichaam (2; add 5–7) |
| DB3 | Alle patronen / frequency rows → Wat werkt | episodic | Dagboek / Lichaam (3) |
| ST1 | Language NL / EN | rare | Settings root (2) |
| ST2 | Last fetched + Nu ophalen | rare | Settings root (1/2) |
| ST3 | Server address | setup-once | Settings root, inline edit (2 + save) |
| ST4 | Coach on/off, Taalmodel status, profile read, model unlink | rare | Settings › Week en coach › Coach (2) |
| ST5 | Coach profile form + fixed session | rare | … › Wijzigen (3; fixed 4) |
| ST6 | Taalmodel form + model picker | setup-once | … › Taalmodel (3; pick 4–5; save 5–6) |
| ST7 | Calendar feeds list, remove | setup-once | Settings › Koppelingen (2) |
| ST8 | Add ICS calendar | setup-once | Koppelingen › Agenda toevoegen (3) |
| ST9 | Mealie connect / replace / unlink | setup-once | Koppelingen › Mealie (3) |
| ST10 | Mealie server (ADMIN) | setup-once | Koppelingen (3) |
| ST11 | Phone calendars (ADR 0023) | setup-once | **not built** |
| ST12 | Account: Ingelogd als, Wachtwoord wijzigen, Uitloggen, Overal uitloggen | rare | Settings root (2; change 2 + save) |
| ST13 | Gebruikers (ADMIN): list, add, user, disable, reset, delete | rare | Settings › Gebruikers (2; add 3; reset 4) |
| ST14 | Garmin key: state, replace (+ Safari), remove | rare | Settings root group (2; save 3; remove 2 + confirm) |
| ST15 | Over (font licence, privacy) | rare | Settings root (1↓) |
| ST16 | Component gallery (debug) | n/a | `-initialTab gallery`, Compose chrome |
| SH1 | Settings entry (gear, ⌘,) | rare | gear on 4 of 5 roots + Wat werkt; none on Trainingen |
| SH2 | Hardware keyboard: ⌘1–5, ⌘R, ⌘, , ⌘[ | iPad | invisible buttons |
| SH3 | iPad sidebar + list-detail panes | iPad | `.sidebarAdaptable`, Compose panes ≥ 700 |

Frequency basis: Inv §3 (inferred; no analytics). Validate with the test script in P01 §6.

---

## 3. Component inventory with decisions

**Decision key:** K keep · R restyle/merge · M3 themed Material 3 · P native shell (SwiftUI/UIKit) · X remove.
Material 3 1.9.0 is already a dependency. `javap` on the jar shows no `ExperimentalMaterial3Api` on any component used
below (Rv04 §1.3). Try removing the module-wide opt-in (`ui/build.gradle.kts:25`) under `allWarningsAsErrors`.

### 3.1 Foundation

| Today (Inv §6) | → | Decision |
|---|---|---|
| `GcTheme`, `Gc.colors/type/spacing/shapes/motion/a11y` | K + R | Also builds a full M3 `ColorScheme`, `Typography` (15 slots from scaled roles) and `Shapes` (§7). Ripple off, no tonal tint, 44 pt minimum |
| `GcColors` | K | v4 values unchanged (R17). `outline = edge` |
| `GcType` | R | Fewer roles (§7.3); `TypeInstancesTest` follows |
| `PlatformA11y` | K + R | Add `Ax5` preset (Apple AX5 table) next to `Ax3`; Nice: `voiceOverRunning` |
| `Haptics` | K | |
| `Page`, `Loaded`, `LocalLang/Regular/BottomClearance/NativeNav` | K | `Page` gains `maxWidth` (680 content, 580 forms) |
| `Section`, `Muted`, `Gap` | X | dead |
| `GcIcons` | R | Keep in-content glyphs: `ChevronRight/Left`, new `ChevronDown/Up`, `Scan`, `Search`, `Plus`, `Minus`, `ExternalLink`, `Cairn`. Remove `Today, WhatWorks, Brand, Body, Settings, Trend, Days, Workouts, Journal`. Glyph size = base × role scale, clamped 1–2× |

### 3.2 Components

| Today | Uses | → | Decision |
|---|---|---|---|
| `InkButton`, `PillButton(primary)`, `CommitCapsule` | 4, 13, 7 | M3 `Button` | `GcButton(Primary)`: ink capsule, **one per screen** (D6), min 44 (52 full-width commit) |
| `PillButton(primary=false)`, "Gegeten", "Pas het plan aan" | — | M3 `OutlinedButton` | `GcButton(Secondary)`: 1.5 pt ink border |
| `GhostButton`, `InkVerb`, `TextVerb`, `Verb`, `VerbRow`, `ArrowLink` | 9, 2, 10, 17, 7, 7 | M3 `TextButton` | `GcButton(Plain)`; `chevron` adds › |
| `DangerVerb`, set-apart `InkVerb` | 3 | R | `SetApartAction`: 24 pt gap + hairline + Plain + consequence note; native confirm (D12) |
| Button pairs (Pas het plan aan/Hou het plan, Neem dit plan/Gooi weg) | — | R | `GcButtonRow`: stacks full width at AX, primary first |
| `ChevronRow` ×2, `NavRow`, `PickRow`, `Door`, `DoorList`, `LabelValue`, `KvRow` | 17+ | R (M3 slot names) | `GcListItem`, iOS heights **44 / 56**, fixed › column (M3 `ListItem` 56/72/88 would add ~190 pt to a food day; Rv04 §1.4) |
| `Panel` | 59 | R | `GcListSection(Grouped)`: M3 `Surface(medium, surface, 0 elevation)` |
| `SectionHeader`, `SectionLabel` | 38, 20 | R | `GcSectionHeader`: sub 560 ink2, sentence case, optional mark / aside |
| `Segmented` as a view switch | 24 | M3 `SingleChoiceSegmentedButtonRow` | `GcSegmented(Switch)`: track surface2, selected surface + 1 pt edge, 36 visual / 44 hit |
| `Track` (check-in, workout status) | 3 | M3 `SegmentedButton` | `GcSegmented(Answer)`: edge 1 pt, selected ink + ✓, 48/56 pt; save on tap, re-tap = no-op + haptic (D1–D3). **Fallback: the existing `Track` if AX5 heights clip** (R19) |
| `Segmented` as on/off (Coach Aan/Uit) | 1 | M3 `Switch` | `GcToggleRow(Switch)`; Coach flips **only after consent** (Rv03 §3) |
| `CheckRow` | 1 | M3 `Checkbox` | `GcToggleRow(Checkbox)`, whole row `toggleable(Role.Checkbox)` |
| `Chip`, `ChipFlow` | 10, 2 | M3 `FilterChip` + `FlowRow` | `GcFilterChips`: selected ink + ✓; border edge. Fallback restyled `Chip` if AX5 clips |
| `FormTextField`, `FormField`, `FoodInput`, `FoodTextArea`, login fields, chat field | 6 files | M3 `OutlinedTextFieldDefaults.DecorationBox` over `BasicTextField` | `GcTextField`: label above (no floating label), suffix, help/error, secrets via `Secret` (C8) |
| `SearchField` | 1 | R | `GcSearchField`: leading search glyph, trailing slot (Zoek, scan) |
| `Stepper` ×3 | 9 | R | `GcStepper`: value + two 44 pt `OutlinedIconButton`s; at a bound the button keeps its space, hidden + unfocusable; labels name the field (new words §11) |
| `TimeStepper` | 1 | P | `GcTimeRow` opens `IosDatePicker` (time mode, intrinsic size) |
| `StepperButton` (food), `StepButton` (day detail) | 3 | R | `GcDayPager`: ‹ label ›; next hidden on today, space kept |
| `Lede` + 2 private copies, `FoodLede` | 9 | R | `GcLede` |
| `FieldLine`, `Polite`, saved/failed lines | 28+ | R | `ResultLine(text, action?)`: one polite live region; action = Opnieuw / Aanpassen |
| `WeightRow`, `FoodRow` | 3, 1 | R | `Readout` (pair on Vandaag, stacks at AX); `WeightRow` wide stays for Week-less use on Gewicht |
| `EmptyState`, `ErrorState`, `SkeletonPanels` | 6, 12, 11 | K (R inside) | `GcButton`s inside; `EmptyState` gains an optional action |
| — (new) | — | new | `PromptCard`: grouped section, title, body, one ink action, optional secondary, optional progress — blocked key, proposal, Sunday draft, Aan de slag |
| `LargeTitle` | 12 | P | native `.inlineLarge` title |
| `RoundIconButton` (gear) | 5 | P | `ToolbarItem` `Label(word, systemImage: "gearshape")` |
| `Spinner`, `MeterBar`, `WarmingUp` | 18, 1, 2 | K | M3 progress indicators read Android |
| `CairnPullBox`, `UpdatedButton`, `Numeral`, `RichText`, `Note`, `SourcePill`, `TwoColumns`, marks, stair, all charts, `ConfirmCard` (bridge) | — | K | chart grammar v4 §6 unchanged |
| `FitsList`, `LearningRows` | 2, 1 | R | rows via `GcListItem` |
| `ProposalCard`, `WorkoutRow`, `DayStrip`, `DataTable`, `SlotPicker`, `Attribution` | — | K | promote to `components/` |
| `StaleBanner` | 1 (gallery) | X | a stale state is a `ResultLine` |
| `BackLink`, `DomainBar`, `SubBar`, `FormBar`, `SheetBar` ×2 | 11, … | X | native bars and back |
| `RepRangeSheet` (Compose-drawn) | 1 | P | form page in a contextual form sheet (R6) |
| Server inline edit | 1 | P | form page pushed in the Settings sheet (R6) |
| Kotlin `ModelPickPage` | Compose chrome only | X | native `ModelPickerPage` stays |
| `GcScaffold`, `NavItem`, `TabBar` (`App.kt`) | 1 | R | kept **only as the JVM snapshot host** with the new tab set (C5); Nice: replace by a per-route snapshot host and delete |
| M3 `ModalBottomSheet`, `AlertDialog`, `DatePicker`, `TimePicker`, `TopAppBar`, `NavigationBar`, `Snackbar` | — | not used | the shell owns sheets, dialogs, bars; results are inline |

### 3.3 Swift shell pieces

| Piece | Decision |
|---|---|
| `Root` auth switch, `MustChangeView` | K |
| `TabView(.sidebarAdaptable)` + per-tab `NavigationStack` | K, new tab set (R1) |
| `screen()` routing + bar hiding on roots | R: show the bar on roots (`.inlineLarge`, opaque `bg`, toolbar trio) |
| Six sheet flags + 0.6 s timer (`foodNavigate`) | R: one `activeSheet: ShellSheet?` (R5) |
| Settings sheet stack + form modifier | K; the form modifier also serves the contextual form sheet |
| Food add sheet + step pages | K; native chevron back, `.toolbarRole(.editor)` (R7) |
| Food edit sheet, `DismissAttempt` | K; `interactiveDismissDisabled(dirty)` on every form sheet |
| Opt-in sheet | K (from a tab stack); push inside any sheet |
| `confirmationDialog`s | K |
| `ModelPickerPage` | K; colours from one place (asset colorsets, Nice R20; else passed from Kotlin) |
| `SafariView`, `ScannerImpl` | K; Nice: `isGuidanceEnabled` |
| Domain switcher `Picker(.segmented)` | K + a11y label (new word) |
| Invisible shortcut buttons | R: `.commands` (R11) |
| `ComposeScreen`, `ComposeRoot`, `StartClock` | K; one background colour source |
| — (new) | `SwiftCalendarSource` (EventKit) behind a Kotlin interface, like `SwiftBarcodeScanner` (R23) |
| — (new) | Device checklist as a native `List` (like `ModelPickerPage`) |

### 3.4 Target API (`mobile/ui` `components/`)

P04 §3.2 with the changes from Rv03 §3, Rv04 §2–3 and Rv05 §4. No wrapper sets `fontSize`; every text style comes
from `Gc.type` / `MaterialTheme.typography`.

```kotlin
enum class ActionKind { Primary, Secondary, Plain }
enum class ListStyle { Plain, Grouped }
enum class SegmentStyle { Answer, Switch }
enum class ToggleKind { Switch, Checkbox }
enum class Secret { None, Password, NewPassword, ApiKey } // ApiKey: secure, no password content type, never prefilled

@Composable fun GcButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    kind: ActionKind = ActionKind.Plain, busy: Boolean = false, fill: Boolean = false,
    chevron: Boolean = false, spoken: String? = null)                // busy: Spinner, same width
@Composable fun GcButtonRow(primary: @Composable () -> Unit, secondary: @Composable () -> Unit,
    modifier: Modifier = Modifier)                                   // stacks full width at AX, primary first
@Composable fun SetApartAction(verb: String, note: String?, onClick: () -> Unit)
@Composable fun GcListSection(modifier: Modifier = Modifier, style: ListStyle = ListStyle.Grouped,
    header: String? = null, aside: String? = null, onAside: (() -> Unit)? = null, footer: String? = null,
    content: @Composable ColumnScope.() -> Unit)
@Composable fun GcListItem(headline: String, modifier: Modifier = Modifier, supporting: String? = null,
    leading: (@Composable () -> Unit)? = null, value: String? = null, valueNumeric: Boolean = false,
    trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null, disclosure: Boolean? = null /* ⌄/⌃ */, spoken: String? = null)
@Composable fun GcSectionHeader(title: String, mark: Mark? = null, aside: String? = null,
    onAside: (() -> Unit)? = null)
@Composable fun GcSegmented(options: List<String>, selected: Int?, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, style: SegmentStyle = SegmentStyle.Switch,
    question: String? = null,                                        // drawn visibly above, heading(); no container label
    trailing: (@Composable RowScope.() -> Unit)? = null,             // e.g. the 44 pt scan button; wraps below at AX
    height: Dp = style.defaultHeight)                                // Answer 48 (energy 56) / Switch 36 visual
@Composable fun GcToggleRow(headline: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier, supporting: String? = null, kind: ToggleKind = ToggleKind.Switch)
@Composable fun GcFilterChips(options: List<String>, selected: Set<Int>, onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier, title: String? = null)            // title drawn visibly, like `question`
@Composable fun GcTextField(label: String, flow: StateFlow<String>, onChange: (String) -> Unit,
    modifier: Modifier = Modifier, error: String? = null, help: String? = null, placeholder: String? = null,
    suffix: String? = null, keyboard: KeyboardType = KeyboardType.Text, secret: Secret = Secret.None,
    contentType: ContentType? = null, lines: IntRange = 1..1, counterFrom: Int? = null,
    ime: ImeAction = ImeAction.Next, onDone: () -> Unit = {}, enabled: Boolean = true,
    focusOnStart: Boolean = false)
@Composable fun GcSearchField(flow: StateFlow<String>, onChange: (String) -> Unit, onSubmit: () -> Unit,
    placeholder: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null)
@Composable fun GcStepper(label: String, value: String, onDecrement: (() -> Unit)?, onIncrement: (() -> Unit)?,
    modifier: Modifier = Modifier, spokenValue: String = value)       // null = at the bound; labels = stepper.decrease/increase
@Composable fun GcTimeRow(label: String, value: String, onChange: (String) -> Unit)  // IosDatePicker, time mode
@Composable fun GcDayPager(label: String, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?,
    previousLabel: String, nextLabel: String)
@Composable fun GcLede(head: String, tail: String, modifier: Modifier = Modifier, narrow: Boolean = false)
@Composable fun Readout(label: String, value: String, unit: String?, line: String?, onOpen: () -> Unit,
    modifier: Modifier = Modifier, chart: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null, spoken: String? = null)
@Composable fun ResultLine(text: String, modifier: Modifier = Modifier, action: String? = null,
    onAction: (() -> Unit)? = null)                                  // Opnieuw / Aanpassen; polite live region
@Composable fun PromptCard(title: String, body: String?, action: String, onAction: () -> Unit,
    modifier: Modifier = Modifier, secondary: String? = null, onSecondary: (() -> Unit)? = null,
    progress: String? = null, busy: Boolean = false)
```

Accessibility built into the set (P05 §4): navigating rows `clickable(role = Button)` + merged; segments
`selectableGroup` + `selectable(RadioButton)`, ✓ glyph `clearAndSetSemantics`; toggles `toggleable(value, role)`;
section headers `heading()`; every clickable ≥ 44 × 44 (`LocalMinimumInteractiveComponentSize = 44.dp`).

---

## 4. User flows

Taps from a cold launch on Vandaag, iPhone 393; typing and camera not counted; Klaar counted where it closes a sheet.
`→` push, `⇢` sheet, `⇒` tab switch to a root.

### 4.1 Log a meal

**Entries:** toolbar `+` on every tab root (R2) · Vandaag plan block "Gegeten" (R15) · Eten tab ink "Eten
toevoegen" (one ink button; low thumb reach) · ⌘N (R11) · Nice: long-press `+` menu (food methods only) and Home
Screen quick actions (`food.add`, `food.scan`).

**Container:** the add sheet (`.large`; iPad `.page`; docked ≥ 940 on the Eten tab as today), title `food.add.title`
/ `food.add.titleDay`, Klaar trailing, no Annuleren (each add commits, D56). Method switch `GcSegmented(Switch)`
Gepland | Zoeken | Beschrijven | Snel **in content** with a 44 pt scan button trailing (wraps below at AX; Rv03 §3,
Rv05 §4). Gepland is the default pane when the day has planned meals (store rule, C13).

| Method | Steps | Taps before → after | States, feedback |
|---|---|---|---|
| Planned meal, Vandaag | Plan block meal row → **Gegeten** | 4 → **1** | busy: spinner in the button; done: `ResultLine(food.added, action = food.edit.title)` → "Aanpassen" opens that entry's editor (found by `plannedMealId` after the re-read). Failed: `action.notSaved` + `food.saveRetry`. No kcal in Mealie → opens the add sheet on Snel (store rule). No unlogged planned meal for the current slot → row absent |
| Planned meal, sheet | `+` → Gepland → Gegeten → Klaar | 4 → **3** | `food.planned.paneNote`; result line |
| Barcode | `+` → scan button → VisionKit (full screen, Annuleren, `food.scan.hint`) → lookup → amount step (pushed in the sheet) → Toevoegen → Klaar | 6 → **4** (S2) | `food.barcode.looking`; not found `error.PRODUCT_NOT_FOUND` + `food.notFound.byName` · `food.search.toQuick`; camera denied `food.scan.noCamera` + `food.scan.allow` (iOS Settings); 429/502 `error.FOOD_*` + `food.offDown.recent` |
| Recent | `+` → Zoeken → recent row → amount step (last amount) → Toevoegen → Klaar | 7 → **5** (4 when Zoeken is the opening pane) | recent section silently absent on failure |
| Search | `+` → Zoeken → type → Search key → result → Toevoegen → Klaar | 7 → **5** (4) | submit-only; `error.QUERY_TOO_SHORT`; `food.search.none` + Snel invoeren; Mealie recipes block |
| Beschrijven | `+` → Beschrijven → type → Schat in → confirm step (Weglaten / Aanpassen per item) → "n toevoegen" → Klaar | 6 → **5** | `estimate.working`; coach off → opt-in **pushed in the sheet**; no model → "Taalmodel koppelen" pushes the Taalmodel form **in the sheet** (no 0.6 s swap); `estimate.partial`; limit → Snel |
| Snel | `+` → Snel → fields (slot by clock) → Toevoegen → Klaar | 6 → **4** | field errors under the field |
| Edit / delete | Eten tab → entry ⇢ editor (Annuleren · `food.edit.title` · Opslaan) → Opslaan / Verwijderen → confirm | 2/3/4 → same | dirty: Annuleren asks (`form.discardTitle`), swipe blocked; `food.deleted` under the slot head |

Three breakfast items (S4): Beschrijven 5; three recents 8 (the store has no one-tap re-add; E1 not done, shared
untouched). The page under the sheet re-reads on dismiss (`FoodAddClosed`). Plate pattern (Res §4.4) rejected: it
would change `FoodAddStore` (brief §2).

### 4.2 Morning check-in

1. Vandaag prompt slot (priority 2, R13): "Even checken" (`v4.checkTitle`) with "Hoe voel je je?" and the energy
   `GcSegmented(Answer, 56)` — above the fold.
2. Tap = save (D2). Spot follow-ups expand **below** (never above, D5); 1 tap each. The part name is the only link
   (→ spot page).
3. "Dagboek ›" (`nav.journal`) and "Plek toevoegen ›" (`dagboek.addSpot`) sit inside the panel → push `journal` /
   `journal:body:add` in Vandaag's stack (no tab jump; P9).
4. Answered → one-line summary (`v4.takenNow`) that keeps both links; collapses on the next visit (D5). The slot then
   shows the next prompt; the summary line sits directly under the slot.
- Taps: 2 + scroll → **1–2, no scroll** (S9). Failure: revert + `v4.notSaved` · `v4.retry` + error haptic. Offline:
  panel hidden. Returning from the pushed Dagboek must not fire `TodayAppeared` (it would collapse the panel).

### 4.3 Today's workout

| Step | What | Taps |
|---|---|---|
| See | Plan block row (collapsed `WorkoutRow`): time, title, stair + intensity, minutes; header "Gepland" (`today.planned`) | 0 |
| Expand | Tap the row (disclosure ⌄): why line (hidden for FALLBACK, R18) + `GcSegmented(Answer, 44)` Gepland · Gedaan · Overgeslagen | 1 |
| Mark | Tap a status (save on tap, revert on failure) | 2 (was 3 + tab jump) |
| Detail | Matched: "Bekijk de training ›" (`workout.activity`) → push `workout:<id>` in Vandaag | 2 (was 1 + jump) |
| Strength | "Je gewichten staan in Kracht ›" (`workout.kracht`) → push `strength` | 2 |
| Adjust | No edit endpoint: the proposal in the prompt slot, or "Bespreek het met de coach" → chat | — |
| Week | Header aside "Je week ›" (`week.title`) ⇒ Week tab root (R4: a summary row whose subject is a tab) | 1 |

States: no accepted plan → `week.none` in the block; rest day → `intensity.REST`; week load error → block hidden,
rest of Vandaag unaffected.

### 4.4 Sunday draft and coach proposals

| Path | Steps | Taps |
|---|---|---|
| From Vandaag | Prompt slot (priority 4) `PromptCard(today.draftDoor)` → push `week:next` (calls `PlanStore.select(next)`; R4) → review days → DraftBar "Neem dit plan" → `draft.accepted` | **2** (S10) |
| From the Week tab | Week ⇒ "Je voorstel voor volgende week staat klaar ›" (`week.nextReady`) selects next → Neem dit plan | 3 |
| Discard | "Gooi weg" → native confirm `draft.discardConfirm` + `draft.discardNote.keep/none` | +1 + confirm |
| Proposal (Vandaag) | Prompt slot (priority 3): one `PromptCard(proposal.title)` + `GcButtonRow(proposal.accept │ proposal.keep)` + "Bespreek het met de coach ›"; more → `proposal.more.*` ⇒ Week root | 1 |
| Proposal (Week / chat) | under the workout / under the message | 2 |

States: GENERATING (`week.generating` + `week.generatingNote`, 3 s polling only while visible — `WeekVisible` also
counts the pushed `week:next`); FAILED (`week.failed` + `week.retry`); accept fails → `action.notSaved` above the bar;
409 → `proposal.closed` + re-read; accepted / kept replace the card in place (`proposal.accepted` / `proposal.kept`).
No undo (no endpoint).

### 4.5 Chat with the coach

- Entry (ADR 0024 §4.2, user 2026-11-30: the coach is the heart of the application): the chat is the **Coach tab**
  (`chat.title`), the second tab; it replaces the toolbar Coach item and the pushed `coach` page (D34 superseded: a tab,
  never a sheet). One conversation: every other door switches to the tab instead of pushing a second chat: "Bespreek het
  met de coach" on proposals, the Week door, the Vandaag line "Vraag je coach" (`chat.placeholderShort`; it also focuses
  the composer), ⌘2. A pushed `coach` route that remains for compatibility selects the tab.
- The tab root is the chat with title "Coach" (`.inlineLarge`) and toolbar `[Instellingen] [+]`. Opens at the bottom;
  composer sticky on the keyboard (`imePadding`, R10); "Stuur" (`chat.send`). The conversation is read again whenever the
  tab is selected again (the pushed page did this on every push).
- States: loading 3 static blocks; empty `chat.intro.*` / `chat.empty`; off → `chat.off` + `chat.offBody` + "Coach
  aanzetten" (`optin.title`) ⇢ opt-in sheet → "Zet aan" → composer live; not configured → `chat.notConfigured` +
  "Taalmodel koppelen" (`chat.connect`) ⇢ Taalmodel form sheet; limit `chat.limit`; send failed `chat.failed` +
  `chat.retry`; offline: history stays, composer shows the unreachable sentence.
- Taps: 2 from Week → **1 from any root** (S12); with the tab: **1 from anywhere** (⌘2 from the keyboard).

### 4.6 Weight

Weighing is not an app action: weight comes from the Garmin scale through sync (read-only API).

| Step | What | Taps |
|---|---|---|
| Glance | Vandaag readout "Gewicht" (`weight.title`): latest kg, trend line (`weight.down/up/steady`), ink mini, no hue | 0 (was 1↓↓) |
| Review | Readout → push `weight` (Gewicht page, R16) | 1 |
| Pace | "Tempo aanpassen" (`target.paceLink`) ⇢ profile form sheet → Opslaan → page re-reads → `profile.saved` | 3 (was 5) |
| Target | "Je dagdoel ›" (`food.targetRow`) → push `food-target` | 2 |

States: `weight.none`; < 3 points no mini (`weight.noTrend`); page errors `target.loadError` / `target.historyError`.

### 4.7 Edit a setting

| Path | Steps | Notes |
|---|---|---|
| Browse | Instellingen (gear, ⌘,) ⇢ Settings sheet → group row → page → form pushed **in the sheet** (Annuleren · title · Opslaan) → pop | D52 grammar unchanged inside the sheet |
| Contextual | From the page it belongs to ⇢ **contextual form sheet** (own `NavigationStack`; follow-ups push inside): pace (Gewicht, Dagdoel), profile (Week › coach page › Aanpassen), Taalmodel (chat, Beschrijven), Garmin key (blocked card), rep range (Kracht exercise), device checklist and ICS add (Agenda's opened in a tab stack) | Opslaan closes; page re-reads; `ResultLine` |
| Inline | Language segmented, coach switch, checkbox rows | save on tap; revert + `action.notSaved` |
| Coach switch | off → on: switch stays off, opt-in opens; Zet aan → PUT → on + `coach.onDone`. On → off: flips, saves, `coach.offDone` | VoiceOver value = store state, never "on" before the PUT |
| Dirty | `interactiveDismissDisabled(dirty)`; Annuleren asks `form.discardTitle` · `form.discard` · `form.keepEditing` | one form at a time keeps `FormRegistry` single (R6) |

Taps: language 2 (gear, segment); pace 5 → 3; server 2 + save → 3 + save; Garmin key rotate 3 + save.

### 4.8 First run (incl. phone calendars)

1. Login (server, user, password) → first-login password if forced (unchanged).
2. Vandaag. Missing / rejected / expired key → **blocked card** in the prompt slot (priority 1, R13), drawn where the
   verdict would be (there is no verdict without data): title `v4.keyGroup`, body `sync.noKeyNonOwner` /
   `garmin.invalidKey` / `garmin.expiredKey`, action "Instellen" (`setup.open`) ⇢ Garmin key form sheet →
   "Garmin Connect-instellingen" opens Safari → paste → Opslaan → card goes; `garmin.firstSync` offered inline.
   **2 taps** to "key saved" (S13).
3. When nothing above it is open: **Aan de slag card** (priority 5, R14): `PromptCard(setup.title, setup.lede,
   progress = setup.progress, action = setup.open, secondary = setup.dismiss)`. "Instellen" → push `settings-setup`
   in Vandaag. "Niet meer tonen" → `POST /api/setup/dismiss`; Settings keeps its row while steps are open.
4. Each step row opens its form as a contextual sheet: GARMIN_KEY, COACH_MODEL (+ native picker inside), COACH_ON
   (opt-in sheet), MEALIE_TOKEN, MEALIE_SERVER (admin). CALENDAR → **push `settings-calendars`** (Agenda's) in
   Vandaag (week-coach §11.3.3).
5. Agenda's › "Agenda's op deze iPhone" (`calendar.device.title`; iPad `.titleIpad`): "Agenda's gebruiken"
   (`calendar.device.turnOn`) → iOS permission alert (`calendar.device.usage`; no pre-screen of ours) → granted:
   checklist ⇢ contextual form sheet "Welke agenda's tellen mee?" (defaults ticked, subscriptions unticked) → Opslaan
   (waits for the PUT) → sheet closes → card ON (Status `feed.OK`). Denied: `calendar.device.denied` + "Toegang
   geven ⧉" (`calendar.device.allow`, iOS Settings; re-read on foreground continues the flow). ICS: "Agenda
   toevoegen ›" (`settings.calendarAdd`) further down.
6. Back → the step row shows "■ klaar" (`setup.done`). Nothing is required to use the app.

No auto-opened setup sheet (R14): it would nag after every re-login. The web keeps its after-login offer (§13).

---

## 5. Research summary

Full findings and sources: [`docs/redesign/02-research.md`](redesign/02-research.md).

- **Oura** (2025): five tabs cut to three by time horizon (Today, Vitals, My Health); Today reads like a front page
  with one daily highlight. → Vandaag answers a few questions, details one level down.
- **WHOOP**: coach in the tab bar; reported AI errors. → coach output inline, chat secondary, every proposal shows what
  it replaces and needs an explicit accept.
- **Garmin Connect**: a configurable dashboard of equal cards, criticised for overload. → no card wall.
- **Runna**: "move this once" in the week, "change the rules" in plan settings. → proposals in Week, profile on its own
  page.
- **MacroFactor**: fast logging, recents first, adaptive target as a weekly ritual, no shaming. → `+` everywhere,
  recents first, no valence (D63). Its Plate pattern was rejected (would change shared).
- **MyFitnessPal 2026 redesign**: big cards and hidden actions drew a backlash. → the diary stays a dense plain list.
- **HIG**: tabs navigate, never act (so `+` is a toolbar item); one sheet at a time; Cancel/Done; native back and edge
  swipe; 44 pt targets; Dynamic Type to AX5; sidebar-adaptable tab views on iPad.
- **Material 3**: a component engine that can be themed; `ListItem` heights (56/72/88) are too tall for iOS density.
- **WCAG 2.2**: 2.4.11 focus not obscured (sticky bars, keyboard), 2.5.7 dragging alternatives, 2.5.8 target size,
  3.2.6 consistent help (coach in one place), 3.3.7 redundant entry, 3.3.8 accessible authentication (paste,
  AutoFill).
- **States** (Res §3.4): skeleton on first load; empty = why + action; error = cause + retry; blocked (no key,
  no permission) is not a network error.
- **Compose on iOS**: Compose scroll is not a `UIScrollView` (no collapsing large titles, no scroll-edge glass);
  Dynamic Type reaches Compose only through our scaled roles; one keyboard strategy.

---

## 6. New information architecture

### 6.1 Tab bar (iPhone; iPad when the sidebar is collapsed)

| # | Tab | Key | Word | SF Symbol | Root |
|---|---|---|---|---|---|
| 1 | Vandaag / Today | `today` | `nav.today` | keep `mountain.2` | verdict, today's plan, Eten │ Gewicht, one prompt; below: answers, fits, effects, doors |
| 2 | Coach / Coach | `coach` | `chat.title` | `bubble.left.and.text.bubble.right` | the chat (`CoachChatScreen`, shared `ChatStore`): transcript, composer, proposals (ADR 0024 §4.2) |
| 3 | Eten / Food | `food` | `food.title` | `fork.knife` | food day page (today) |
| 4 | Week / Week | `week` | `nav.week` | `calendar` | plan, days, proposals, draft bar, coach profile door |
| 5 | Verloop / Over time | `days` | `nav.days` | `chart.line.uptrend.xyaxis` | segmented `verloop.overview` \| `nav.workouts`: Overzicht = slopes, per week, per day, Wat werkt door; Trainingen = Kracht row, filters, list by week, Voor je lichaam |

Trainingen is a segment of Verloop (`GcSegmented`, the Switch style of the Dagboek scope; each segment has its own scroll
position, the choice is remembered for the session, `-initialTab workouts` starts on it). Every route that opened the
Trainingen tab (`workout:<id>` from Week, Vandaag's doors, Kracht) still pushes in the current stack, or, from a workout
pushed in the Verloop stack, "alle van dit type" returns to Verloop › Trainingen with the filter. Never tabs: Dagboek, Wat
werkt, Instellingen. ⌘1–5 follow this order. iPad Nice (R9): the same five plus sidebar-only items Dagboek · Wat werkt ·
Instellingen (and optionally Trainingen) (`Tab(...).tabPlacement(.sidebarOnly)`, no section header). Launch always lands
on Vandaag.

### 6.2 Toolbar on every tab root

`Title (.inlineLarge, system font)                       [Instellingen] [+]` — trailing, fixed order, plain glass
items on an opaque `bg` bar (R2, R3; ADR 0024 §4.2: the Coach item left, the chat is a tab). Each item is a
`Label(word, systemImage:)`. iPad: one item holds `+` · Instellingen.

| Item | Word | Symbol | Tap | Long-press / ⌘ |
|---|---|---|---|---|
| Instellingen | `nav.settings` | `gearshape` | Settings sheet (iPad: form sheet; Nice: sidebar item) | ⌘, |
| Eten toevoegen | `food.add` | `plus` | food add sheet for today (Eten tab on another day: that day) | Nice: `Menu(primaryAction:)` with `food.method.PLANNED`, `.SEARCH`, `food.scan`, `.DESCRIBE`, `.QUICK` (all also in content). ⌘N |

Pushed pages show native back + title only; exceptions: the domain switcher (D23) and form bars.

### 6.3 Push, sheet, dialog

| Presentation | What |
|---|---|
| Push (current stack) | every read/detail page: Gewicht, domain pages, Alle cijfers, Fitter of voorzichtig, spot, exercise, Wat werkt + evidence (`insight:<id>`), Dagboek + Lichaam + region (`body:<region>`), Kracht + exercise, workout detail (`workout:<id>`), day details, Dagdoel, chat, `week:next`, coach page, Aan de slag, Agenda's |
| Sheet (one at a time, `activeSheet`) | `settings` · `foodAdd(date)` · `foodEdit(id)` · `form(route, arg)` (contextual form) · `optIn` |
| Push inside a sheet | Settings pages and forms; add-flow steps; opt-in and Taalmodel form inside the add sheet; fixed session inside the profile form sheet; model picker inside the Taalmodel form |
| Full screen | VisionKit scanner |
| System | Safari (Garmin token page only), iOS permission alerts, `confirmationDialog` for every destructive verb and form discard |

A sheet request while another sheet is up is presented from `onDismiss` (no timers).

### 6.4 Tab switches (R4)

| Door | Does |
|---|---|
| Vandaag Eten readout | ⇒ Eten tab root, day = today |
| Vandaag "Je week ›", "Nog N voorstellen in je week ›" | ⇒ Week tab root |
| Every coach door (proposal "Bespreek het met de coach", the Week door, ⌘2) | ⇒ Coach tab root (ADR 0024 §4.2; never a second chat) |
| Vandaag line "Vraag je coach" | ⇒ Coach tab root, composer focused |
| Everything else | pushes in the current stack (draft door → `week:next`; workout → `workout:<id>`; check-in links → `journal`) |

### 6.5 Sitemap

```
Launch → checking → login → [mustchange] → Shell
Shell  [toolbar on every root: Coach → chat · Instellingen ⇢ Settings · + ⇢ food add]
├─ 1 Vandaag
│   ├─ date · Bijgewerkt ↻ · verdict (Gereedheid › → Alle cijfers)
│   ├─ plan block: workout row (⌄ why + status; Bekijk de training → workout:<id>; Kracht → strength)
│   │              meal row (Gegeten → ResultLine · Aanpassen ⇢ food edit) · Je week ⇒ Week
│   ├─ Eten readout ⇒ Eten · Gewicht readout → Gewicht → (Tempo aanpassen ⇢ profile form) · Je dagdoel → Dagdoel
│   ├─ prompt slot (one): blocked key (Instellen ⇢ key form) | check-in (spot → spot page; Dagboek → journal;
│   │                     Plek toevoegen → journal:body:add) | proposal (Bespreek → chat; Nog N ⇒ Week)
│   │                     | draft (→ week:next) | Aan de slag (→ setup → step forms ⇢, Agenda's →)
│   ├─ answers ledger → Presteren | Herstel | Slaap (switcher) ; spot rows → spot → Wat helpt → exercise
│   ├─ week row → Fitter of voorzichtig · Fits list · Bij jou gezien → Wat werkt → insight:<id>
│   └─ doors: Kracht → strength · Fitter of voorzichtig · Alle cijfers · Dagboek → journal | Lichaam → body:<region>
├─ 2 Eten  (day page, ‹ ›, Eten toevoegen ⇢, entry ⇢ editor, Garmin items, incomplete, OFF attribution)
│   └─ Je dagdoel → Dagdoel → Tempo aanpassen ⇢ profile form
├─ 3 Week  (Deze/Volgende week, make/remake, days, status, proposals, Mealie line, DraftBar)
│   ├─ workout → workout:<id> · Kracht → strength · Bespreek → chat
│   ├─ Wat de coach van je weet → coach page (switch ⇢ opt-in; Aanpassen ⇢ profile form → fixed session)
│   └─ (no calendar) Agenda's → Agenda's page
├─ 4 Trainingen  (Kracht row, list, filter, paging)
│   ├─ workout:<id> · Kracht → strength-exercise (rep range ⇢ form) · Voor je lichaam → spot page
├─ 5 Verloop  (lede, slopes, per week, per day)
│   ├─ day → day details (prev/next) · Wat werkt → insight:<id>
└─ Instellingen (sheet; iPad Nice: sidebar page)
    ├─ [Aan de slag  3 van 6 ›] → setup
    ├─ <username> · Ingelogd als › → Account: Server › (form) · Wachtwoord wijzigen › (form) · Uitloggen · Overal uitloggen
    ├─ Coach: Coach › (coach page) · Taalmodel › (form → model picker)
    ├─ Koppelingen: Garmin-sleutel › (state · Sleutel vervangen › form + Safari · Sleutel verwijderen)
    │               Agenda's › (phone calendars → checklist; Andere agenda's; Agenda toevoegen › form)
    │               Mealie › (status · connect/replace form · ontkoppelen)
    ├─ Gegevens: Laatst opgehaald · Nu ophalen
    ├─ Taal: Nederlands │ English
    ├─ Beheer (admin): Gebruikers › (add form · user → reset form, disable, delete) · Mealie-server › (form)
    └─ Over: Lettertype · privacy footer
```

### 6.6 Routes that change

| Route | Old | New |
|---|---|---|
| `AppTab` | today, week, days, workouts, journal | today, food, week, workouts, days (iPad Nice: journal, insights, coach, settings sidebar-only) |
| `food` | push in Vandaag | tab root; `food:<date>` still sets the day |
| `workouts` + `open(id)` | tab switch with selection | push `workout:<id>` (regular width in the Trainingen stack: list-detail keeps the selection) |
| `journal` | tab root | push; arg `body`, `body:add`; `body:<region>` region zoom |
| `insights` evidence | in-screen swap | push `insight:<id>` |
| `weight` | — | new push route (Gewicht) |
| `week` with arg `next` | — | push in any stack; selects next week |
| `settings` with arg | opens the sheet at a page | read pages push in the caller's stack; forms open as `form(route, arg)` |
| `settings-links` | one page (feeds + Mealie) | split: `settings-garmin`, `settings-calendars`, `settings-mealie`; new `settings-account`, `settings-server`, `settings-links-device` |
| `today/<sub>` | titled "Vandaag" | own title per page (`ShellTitle`), push in any stack; keys unchanged |
| `-initialTab journal` | tab | `-initialTab today -initialDetail journal` (README) |
| Shortcuts | invisible buttons | `.commands`: ⌘1–5, ⌘N, ⌘J, ⌘R, ⌘,, ⌘[ |

Lifecycle hooks (C6): `TodayAppeared` on tab selection and foreground, **not** on a pop; `FoodRowAppeared` when
Vandaag reappears (pop or tab switch back); Eten root re-reads on selection; `WeekVisible` true for the Week root and
a pushed `week:next`; `SettingsClosed` on Settings sheet dismiss, contextual form sheet dismiss and when a settings
read page pops from a tab stack; `FoodAddClosed` unchanged.

### 6.7 Feature → new location (every feature of §2; nothing disappears)

Taps from a cold launch on Vandaag, iPhone. "+" = toolbar `+` on any root.

| ID | Feature | Old location | New location | Taps old → new |
|---|---|---|---|---|
| AU1 | Session check | auth gate | unchanged | 0 → 0 |
| AU2 | Login | auth gate | unchanged | 0 → 0 |
| AU3 | First-login password | MustChangeView | unchanged | 0 → 0 |
| AU4 | Aan de slag | Settings › Week en coach › Aan de slag | Vandaag prompt card (priority 5) → setup page; Settings root row | 2 → 0 to see, 1 to open |
| VA1 | Date + Bijgewerkt ↻ / pull | Vandaag top line | unchanged (first content line under the bar) | 0/1 → 0/1 |
| VA2 | Verdict | Vandaag | Vandaag, first read | 0 → 0 |
| VA3 | Answers, spot rows, week row | Vandaag above the fold | Vandaag below the fold (ledger) | 0 → 0↓ |
| VA4 | Fits list | Vandaag ↓ | Vandaag ↓ (Eten row leaves it) | 0↓ → 0↓ |
| VA5 | Gepland row | Vandaag ↓, ⇒ Week | Vandaag plan block, collapsed `WorkoutRow` | 0↓ → 0 |
| VA6 | Eten row | Vandaag ↓ → Eten | Vandaag `Readout` ⇒ Eten tab | 0↓/1 → 0/1 |
| VA7 | Check-in | Vandaag ↓; moment ⇒ Dagboek | Vandaag prompt slot (priority 2); links push Dagboek | 1↓ each → 1 each |
| VA8 | Proposals + Nog N | Vandaag ↓ (max 2); ⇒ Week | Vandaag prompt slot (one, priority 3); Nog N ⇒ Week root | 1↓ → 1 |
| VA9 | Bij jou gezien | Vandaag ↓ | Vandaag ↓ | 1↓ → 1↓ |
| VA10 | Doors | Vandaag ↓ | draft → prompt slot (priority 4); Kracht, Fitter of voorzichtig, Alle cijfers, Dagboek in the doors list; Wat werkt via Bij jou gezien + Verloop; In Verloop = the Verloop tab | 1↓ → 1 (draft) / 1↓ |
| VA11 | Domain pages | push from Vandaag | push from the answers ledger | 1 → 1↓ |
| VA12 | Alle cijfers | push | Gereedheid › in the verdict line; door | 1 → 1 |
| VA13 | Fitter of voorzichtig | push | week row / door, own title (P19) | 1 → 1↓ |
| VA14 | Spot page | push | spot row in the ledger; part name in the check-in | 1 → 1 / 1↓ |
| VA15 | Wat helpt + exercise | push | unchanged (also from Trainingen, Dagboek) | 2/3 → 2/3 (+↓) |
| VA16 | Wat werkt + evidence | push; evidence in-screen | push; evidence pushes `insight:<id>`; Nice iPad sidebar | 1↓ → 1↓ (card) / 2↓ (Verloop) |
| ET1 | Food day page | push from Vandaag | **Eten tab root** | 1 → 1, no scroll |
| ET2 | Other day | Eten ‹ › | `GcDayPager` | 2 → 2 |
| ET3 | Add flow sheet | Eten › Eten toevoegen | `+` on every root; Eten ink button; ⌘N | 2 → 1 |
| ET4 | Eat planned meal | sheet › Gepland | Vandaag inline "Gegeten"; sheet Gepland | 3 → 1 (Vandaag) / 2 |
| ET5 | Search / recent / Mealie | sheet › Zoeken | same; field auto-focused when Zoeken opens | 5–6 → 3–4 |
| ET6 | Barcode scan | sheet › Zoeken › scan | scan button in the method row (every pane) | 5 → 3 |
| ET7 | Beschrijven | sheet › Beschrijven | same; model missing → Taalmodel form in the sheet | 5 → 4 |
| ET8 | Snel | sheet › Snel | same | 3 + fields → 3 + fields |
| ET9 | Edit / delete entry | Eten → entry sheet | Eten tab → entry ⇢ editor; Vandaag "Aanpassen" after Gegeten | 2/3/4 → 2/3/4 |
| ET10 | Hide Garmin item | Eten | Eten tab | 2 → 2 |
| ET11 | Incomplete day | Eten | Eten tab (`GcToggleRow(Checkbox)`) | 2 → 2 |
| ET12 | Dagdoel | Eten → push | Eten tab → push; Gewicht → push | 2 → 2 |
| ET13 | Change pace | Dagdoel › Tempo ⇒ Settings sheet | Gewicht or Dagdoel › Tempo aanpassen ⇢ profile form sheet | 3 + save → 2 + save (Gewicht) |
| WK1 | Week header (Coach ›, gear) | Week root | toolbar on every root | 2 → 1 |
| WK2 | Lede / generating / failed | Week | Week | 1 → 1 |
| WK3 | Make / remake | Week | Week | 2 → 2 |
| WK4 | Deze / Volgende week | Week | Week (`GcSegmented(Switch)`) | 2 → 2 |
| WK5 | Days | Week | Week | 1↓ → 1↓ |
| WK6 | Mark Gedaan / Overgeslagen | Week ⌄ | Week ⌄; today's also on Vandaag | 3 → 3 (2 today) |
| WK7 | Open matched activity | Week ⇒ Trainingen | Week → `workout:<id>` (push) | 3 (jump) → 3 |
| WK8 | Draft bar | Week | Week (Compose `DraftBar` + `GcButtonRow`); Vandaag prompt → `week:next` | 2/3 → 2/3 |
| WK9 | Proposals in Week | Week | Week | 2 → 2 |
| WK10 | Weight row | Week foot; Presteren card | Vandaag Gewicht readout + **Gewicht page**; Presteren card stays; leaves the Week foot | 1↓↓ → 0 (page 1) |
| WK11 | Doors Coachprofiel / Koppelingen, no-calendar line | Week ⇒ Settings sheet | Week → "Wat de coach van je weet" (push); no-calendar line → Agenda's (push) | 2 → 2 |
| WK12 | Coach chat | Week › Coach › | toolbar Coach on every root; proposals | 2 → 1 |
| WK13 | Coach opt-in | sheet from chat or Settings | sheet from a tab stack; push inside a sheet | 3–4 → 3 |
| WK14 | Kracht door (Week) | Week push | Trainingen Kracht row; Vandaag door; Week strength row | 2 → 2 |
| VL1 | Verloop root | tab 3 | tab 5 | 1 → 1 |
| VL2 | Day details | Verloop → day (duplicate back) | native push only; `GcDayPager` | 2/3 → 2/3 |
| VL3 | Wat werkt door | Verloop end | unchanged | 2↓ → 2↓ |
| TR1 | Workout list | tab 4 | tab 4 (`GcFilterChips`) | 1 → 1 |
| TR2 | Workout detail | in-screen swap | native push `workout:<id>` (edge swipe) | 2 → 2 |
| TR3 | Kracht | push | Trainingen top row | 2 → 2 |
| TR4 | Kracht exercise + rep range | push; Compose sheet | push; rep range ⇢ form sheet | 3/4 → 3/4 + save |
| TR5 | Voor je lichaam | Trainingen → spot | unchanged | 3 → 3 |
| DB1 | Journal | Dagboek tab | push from the check-in links and the doors list; ⌘J; Nice iPad sidebar | 1/log 2 → 1–2/log 2–3 |
| DB2 | Lichaam, add spot, region zoom | Dagboek › Lichaam | "Plek toevoegen ›" → add spot directly; region pushes `body:<region>` | 2/add 5–7 → 2/add 5 |
| DB3 | Patterns → Wat werkt | Dagboek, Lichaam | unchanged | 3 → 3–4 |
| ST1 | Language | Settings root | Settings › Taal | 2 → 2 |
| ST2 | Last fetched + Nu ophalen | Settings root | Vandaag top line; Settings › Gegevens | 1/2 → 0/1 |
| ST3 | Server address | Settings root, inline | Settings › Account › Server (form) | 2 + save → 3 + save |
| ST4 | Coach on/off, model status, profile read | Settings › Week en coach › Coach | Settings › Coach; Week → Wat de coach van je weet | 2 → 2 |
| ST5 | Profile form + fixed session | … › Wijzigen | coach page › Aanpassen ⇢ form sheet → fixed session | 3/4 → 3/4 |
| ST6 | Taalmodel + picker | … › Coach › Taalmodel | Settings › Coach › Taalmodel; chat / Beschrijven in context | 3/4–5 → 2/3–4 |
| ST7 | Feeds list, remove | Settings › Koppelingen | Settings › Koppelingen › Agenda's (Andere agenda's) | 2 → 2 |
| ST8 | Add ICS | Koppelingen › Agenda toevoegen | Agenda's › Agenda toevoegen (form) | 3 → 3 |
| ST9 | Mealie | Koppelingen › Mealie | Settings › Koppelingen › Mealie | 3 → 2–3 |
| ST10 | Mealie server (admin) | Koppelingen | Settings › Beheer › Mealie-server | 3 → 2 |
| ST11 | Phone calendars | not built | Settings › Koppelingen › Agenda's › "Agenda's op deze iPhone" | — → 2 (+ turn on 3) |
| ST12 | Account | Settings root | Settings › identity row › Account | 2 → 2 (password 3 + save) |
| ST13 | Gebruikers | Settings › Gebruikers | Settings › Beheer › Gebruikers | 2/3/4 → 2/3/4 |
| ST14 | Garmin key | Settings root group | Settings › Koppelingen › Garmin-sleutel (remove inside); Vandaag blocked card | 2/3/2 + c → 2/3/3 + c (blocked: 1 + save) |
| ST15 | Over | Settings ↓ | Settings ↓ | 1↓ → 1↓ |
| ST16 | Component gallery | Compose chrome | debug launch argument in the snapshot host | n/a |
| SH1 | Settings entry | gear on 4 roots | toolbar on all 5 roots; ⌘, | 1 → 1 |
| SH2 | ⌘ shortcuts | invisible buttons | `.commands` + ⌘N, ⌘J | — |
| SH3 | iPad sidebar + panes | `.sidebarAdaptable` | same, new tabs; Nice: sidebar-only items | — |

Slower (all episodic or rare): Dagboek (+0–1), patterns (+0–1), server (+1), Garmin key remove (+1), domain pages and
Fitter of voorzichtig now need a scroll. Faster (daily or more): food add 2 → 1, barcode 5 → 3, planned meal 3 → 1,
chat 2 → 1, weight 1↓↓ → 0, kcal left 0↓ → 0, diary without a scroll.

---

## 7. Theme and tokens

v4 "Steen en inkt" stays (R17): stone neutrals, one ink, no accent, metric hues as identity only, Archivo with width
axis, tabular numerals, chart grammar, hairlines, no elevation, results inline. `GcTheme` stays the one entry and
feeds Material 3 (R18).

### 7.1 M3 ColorScheme (from `GcColors.of(dark, ic)`; no metric hue enters the scheme)

| M3 role(s) | Token | Read by |
|---|---|---|
| `primary` / `onPrimary` | ink / surface | Button, Switch, Checkbox, cursor |
| `secondaryContainer` / `onSecondaryContainer` | ink / surface | selected SegmentedButton, FilterChip |
| `primaryContainer`, `surfaceContainerHigh/Highest`, `surfaceVariant` | surface2 | field fill, switch track, pressed |
| `background` / `onBackground` | bg / ink | page |
| `surface`, `surfaceContainerLowest/Low/surfaceContainer` | surface | grouped sections, rows |
| `onSurface` / `onSurfaceVariant` | ink / ink2 | text / supporting |
| `outline` | **edge** (not hair: hair fails 1.4.11) | field, button, chip, checkbox borders |
| `outlineVariant` | hair | dividers, decoration only |
| `error` / `onError` / `errorContainer` | ink / surface / surface2 | errors are words + 2 pt ink border, never red |
| `secondary`, `tertiary`, `inverse*` | ink2 / ink / surface | not expected |
| `surfaceTint` / `scrim` | transparent / unused | kills tonal tint; dialogs are native |

Text selection: handle ink, background `bandBg`. Placeholder, › and captions use ink3 (not a role).

### 7.2 Contrast (WCAG 2.x, computed from `Colors.kt` on 2026-11-29; light / dark / light IC / dark IC)

| Pair | L | D | L IC | D IC | Need | Use |
|---|---|---|---|---|---|---|
| ink on bg | 15.70 | 17.11 | 16.74 | 20.62 | 4.5 | body |
| ink on surface | 18.51 | 15.55 | 20.62 | 18.41 | 4.5 | rows |
| ink on surface2 | 16.71 | 13.73 | 18.62 | 16.47 | 4.5 | fields |
| surface on ink | 18.51 | 15.55 | 20.62 | 18.41 | 4.5 | ink button label |
| ink2 on bg | 7.20 | 9.98 | 11.13 | 14.37 | 4.5 | supporting |
| ink2 on surface | 8.49 | 9.07 | 13.71 | 12.83 | 4.5 | supporting |
| ink2 on surface2 | 7.67 | 8.01 | 12.38 | 11.47 | 4.5 | help in fields |
| ink3 on bg | 5.07 | 6.97 | 8.13 | 11.76 | 4.5 | captions |
| ink3 on surface | 5.97 | 6.34 | 10.01 | 10.49 | 4.5 | ›, values |
| ink3 on surface2 | 5.39 | 5.59 | 9.04 | 9.39 | 4.5 | placeholder |
| edge on bg | 3.34 | 5.32 | 7.48 | 11.03 | 3.0 | control border (weakest pair: fields never sit bare on bg) |
| edge on surface | 3.94 | 4.83 | 9.21 | 9.85 | 3.0 | control border |
| edge on surface2 | 3.55 | 4.26 | 8.32 | 8.81 | 3.0 | control border |
| ink on bandBg | 13.42 | 11.49 | 14.25 | 13.92 | 4.5 | text selection |
| hair on surface | 1.39 | 1.33 | 3.11 | 3.33 | — | **decoration only** |
| hair on bg | 1.18 | 1.47 | 2.52 | 3.73 | — | **decoration only** |
| bb on bg | 4.08 | 13.08 | 5.53 | 17.31 | 3.0 | mark/line only, **never text** (light 4.08) |

Rules: `hair` is never the only edge of a control or the only sign of a state (fixes the Dagboek scope switch and the
dashed chips). Every state has a non-colour cue (text, shape, ✓, weight + edge). A jvm `ContrastTest` over these
pairs is Nice.

### 7.3 Typography (Archivo; Dynamic Type through `PlatformA11y.scale(TextStyleKey)` with `fontScale = 1`)

| Role | Size/line · weight | iOS style | Cap |
|---|---|---|---|
| `verdict` / `verdictDeck` | 33/35 (wide 48/50) · 760 w86 / 440 | LargeTitle | AX3 |
| `lede` / `ledeTail` | 28/32 (wide 36/40) · 760 w86 / 440 | Title1 | AX3 |
| `answerWord` | 25/29 (wide 30/34) · 720 w90 | Title2 | AX3 |
| `numLarge` (was `stat`) | 26/29 · 650, tabular | Title2 | AX3 |
| `title` (was `takeaway`) | 17/23 · 680 | Headline | none |
| `body` / `bodyStrong` | 17/24 (wide 18/26) · 400 / 640 | Body | none |
| `sub` / `subStrong` | 15/21 · 400 / 560 | Subheadline | none |
| `foot` / `footStrong` | 13/18 · 400 / 560 | Footnote | none |
| `caption` / `chart` | 12/14 · 560 | Caption1/2 | chart 17 pt |
| `num` | 15/21 · 640, `tnum, lnum` | Subheadline | none |
| `button` (new) | 17/22 · 640 | Body | none |

Dropped: `call`, `readout`, `tab`, `largeTitle`, `score`/`title3` (folded). Bold Text: 400→600, <640→680, ≥640→760.

**`gcMaterialTypography(type)`: all 15 M3 slots from scaled roles** (fixes the Dynamic Type bug in P04 §2 / P05 §0.1):
display L/M/S → `verdict` · headline L/M/S → `lede` · titleLarge/Medium → `title` · titleSmall → `subStrong` ·
bodyLarge/Medium/Small → `body` / `sub` / `foot` · labelLarge → `button` · labelMedium → `footStrong` · labelSmall →
`caption`. Test: at `Ax5` every slot is larger than at default size (a slot left at 1× fails the build).

### 7.4 Shapes, space, elevation, indication

- Shapes: `extraSmall` 7 (selected switch segment) · `small` 12 (fields) · `medium` 20 (grouped section, cards) ·
  `large`/`extraLarge` 22 · buttons and chips `CircleShape`.
- Space: 4 · 8 · 12 · 16 · 20 · 24 · 32 · 48 · 64. Gutter 20 (40 at ≥ 700). Inset 16. Rows 44 / 56. 24 before a
  destructive group. 32 between blocks below the fold. Measure ≤ 680 pt; forms ≤ 580 pt.
- Breakpoints (unchanged): regular ≥ 700 · Today wide ≥ 820 · Week ledger ≥ 860 · food docked add ≥ 940 · chat dock
  ≥ 1560.
- Elevation none: tonal/shadow 0, `surfaceTint` transparent; only native chrome floats.
- No ripple: `LocalRippleConfiguration provides null`; `LocalIndication provides GcPress` (surface2 on surface,
  surface on bg, 100 ms); buttons scale 0.97 (off under Reduce Motion); `LocalMinimumInteractiveComponentSize` 44.
- Motion: native push/sheet; inline expansions ≤ 200 ms, cross-fade under Reduce Motion; M3 state animations
  (≤ 150 ms, no travel) allowed; one verdict entrance per new day (D17).
- Shell: opaque `bg` bar (`.toolbarBackground(bg)` + visible), no hairline; tab bar keeps its glass. Nice (R20):
  asset colorsets `bg, surface, ink2, ink3, edge` with Any/Dark × High Contrast + a parity test against `Colors.kt`;
  without them the shell passes `bg` from Kotlin.

### 7.5 Dynamic Type rules (AX1–AX5; P05 §3)

| Element | Rule |
|---|---|
| All text | Only `Gc.type` / M3 slots. No `maxLines = 1` on content; `heightIn(min)` only, never fixed heights |
| Display roles | scale, cap at AX3 (longest Dutch compound fits 353 pt; `LineBreak.Heading`) |
| Label/value rows | value drops under the label; chevron top-aligned |
| Segmented | wrap: AX3+ max 2 per row, AX5 one per row when a label > ~8 chars; one `selectableGroup` |
| Button pairs | stack, primary first, full width |
| Readout pair | stacks |
| Steppers | value above a −/+ pair; 44 × 44 each |
| Stat grids | one column at `accessibilitySize`, iPad too |
| Charts | plot keeps its height; labels capped 17 pt; the takeaway sentence carries the meaning |
| Icons | base × role scale, clamped 1–2× |
| Text fields | grow vertically; server URL up to 3 lines; secrets single-line |
| Sheets | medium detents become `.large` at AX sizes |
| Fold | checked at the default size only; at AX sizes only the order |
| Compliance | AX2 = WCAG 1.4.4 (200 %); AX5 = HIG goal (may scroll, nothing cut off or overlapping) |

---

## 8. Screen-by-screen

State vocabulary: **loading** (static band blocks after 250 ms, no shimmer) · **empty** (why + action) · **error**
(cause + `retry`) · **offline/502** (the unreachable sentence + Probeer opnieuw) · **stale** (refresh failed while data
is shown: data stays + `ResultLine(unreachable, action = retry)` under the first line; Nice: needs the last `Data` kept
in `mobile/ui`) · **blocked** (no key, coach off, permission — never shown as a network error).

### 8.1 Vandaag (tab root)

```
│ Vandaag                         [Coach] [⚙] [+] │  .inlineLarge, opaque bg; + long-press (Nice): food methods only
Zondag 22 november · Bijgewerkt 07:12 ↻             UpdatedButton (K); pull = cairn (fetchNow)
▁▃ Rustige dag                     Gereedheid 57 ›  StairWord + GcButton(Plain, chevron) → Alle cijfers
Je herstel loopt achter.                            verdict 33/35 760 w86 (cap AX3)
Beweeg vandaag licht.                               verdictDeck: first to drop below the fold if short
┌ Gepland                             Je week › ┐   GcListSection(header today.planned, aside week.title ⇒ Week)
│ 19:30  Basketbal · ▃▅ Zwaar · 90 min        ⌄ │   GcListItem(disclosure), collapsed
│ Avondeten · Linzensoep · 420 kcal  (Gegeten)  │   meal.line + GcButton(Secondary, food.planned.eat)
└───────────────────────────────────────────────┘
Eten                   › │ Gewicht                ›  Readout ×2 (stacked at AX): ⇒ Eten tab │ → Gewicht
Nog 820 kcal             │ 84,2 kg   ◦◦•─•─◦ doel    numLarge; meter ink on band; weight mini ink, no hue
▬▬▬▬▬▬▬▭▭▭|  nog 52 g eiwit │ −0,4 kg per week
┌ Even checken           3 vragen · telt mee ┐       prompt slot (one item): here the open check-in
│ Hoe voel je je?                             │       GcSegmented(Answer, 56, question)
│ ⟮ Leeg │ Moe │ ✓ Oké │ Fris │ Top ⟯         │
── fold (393 × 852, default type) ─────────────
│ ◐ Onderrug › spierpijn · dag 2              │       follow-ups below, never above (D5)
│ ⟮ Beter │ Hetzelfde │ Slechter │ Weg ⟯      │
│ Dagboek ›   ·   Plek toevoegen ›            │       push journal / journal:body:add
└─────────────────────────────────────────────┘
▮ Presteren   Je bouwt op          ▂▃▅█  ›          answers ledger (K), 1.5 pt ink rule above
  Je wordt fitter.                             ›    week row → Fitter of voorzichtig
● Herstel     Achter               ─╲●   ›          spot rows under Herstel (D7)
■ Slaap & stress  Korte nacht      ╥╨    ›
Past  Yoga, een wandeling · Liever niet  Basketbal  FitsList via GcListItem (Eten row removed)
Bij jou gezien ── effect strip ──             ›     → Wat werkt
Kracht: 2 voorstellen ›                             GcListSection(Plain) doors
Fitter of voorzichtig ›  ·  Alle cijfers en de methode ›  ·  Dagboek ›
```

| Part | Words | Notes |
|---|---|---|
| Order (R12) | — | date · verdict · plan · readouts · prompt slot · (fold) · ledger · fits · effects · doors |
| Prompt slot (R13) | blocked: `v4.keyGroup` + `today.noKey` (ADR 0024 §6, the app's copy of ADR 0019 `sync.noKeyNonOwner`) / `garmin.invalidKey` / `garmin.expiredKey` + `setup.open` · check-in `v4.*` · proposal `proposal.*` · draft `today.draftDoor` + `draft.banner` · setup `setup.title`, `setup.lede`, `setup.progress`, `setup.open`, `setup.dismiss` | exactly one; proposals arriving after the check-in take the slot only after it collapses; nothing above jumps |
| Answered check-in | `v4.takenNow`, `nav.journal`, `dagboek.addSpot` | one line directly under the slot; collapses next visit |
| `TodayFoldTest` (rewritten) | — | at 393 × 852 default type, ≥ 8 pt above the tab bar: stair word, plan row, both readout values, prompt header. Re-measure the `.inlineLarge` bar + top inset first [verify]. Estimate (Rv04): content from ~114 pt; prompt head + energy track at ~524–650 of a ~756 budget |
| VoiceOver order | — | title → toolbar → date → verdict → plan → readouts → prompt → rest |

| State | Vandaag shows |
|---|---|
| Loading | header + band blocks per section |
| Pending night | `v3.adviceFollows` + Nu ophalen (ink) in the verdict place |
| Learning | `warmingLine` |
| Section errors | food readout "—" (spoken `food.row.unavailable`); plan block hidden; weight readout hidden — the rest stays |
| Status error | full-page error + retry; offline: unreachable sentence |
| Stale (Nice) | data + ResultLine under the date line |
| Blocked key | blocked card in the verdict place; plan block hidden; slot continues with the check-in |
| Coach off | no proposals, no "Bespreek" |

### 8.2 Gewicht (push `weight`; title `weight.title`) — new composition, existing parts (R16)

```
│ ‹ Vandaag            Gewicht                     │  native back + inline title
84,2 kg · gewogen 28 nov                            Readout wide (weight.latest)
Je gewicht daalt: 0,4 kg per week.                  weight.down / up / steady / atGoal
Nog 2,2 kg tot 82 kg.                               weight.toGoal
◦◦•─•─•◦─•─◦──── doel 82                            WeightRow chart (laatste 90 dagen, ink, doel tick)
Streefgewicht        82 kg vóór 1 mrt            ›  GcListItem: profile.weightGoal / profile.weightGoalLine ⇢ profile form
Afvaltempo           0,5 kg per week             ›  profile.pace / profile.pace.value (or .hold) ⇢ profile form
Tempo aanpassen                                     GcButton(Plain) target.paceLink ⇢ profile form sheet
De laatste 8 weken                                  target.history + chart (D62), weight small multiple
Je dagdoel           op basis van je verbruik    ›  food.targetRow + food.targetRow.* → Dagdoel
```
States: loading band 96 + chart 132; empty `weight.none` (no chart, rows stay); < 3 points `weight.noTrend`; history
error `target.historyError`; target error `target.loadError`; offline unreachable; no weight goal → the goal row and
`weight.toGoal` are hidden, the pace row stays (no new word). Pace form errors stay in the sheet; success =
`profile.saved` ResultLine on the page.

### 8.3 Eten (tab root)

```
│ Eten                            [Coach] [⚙] [+] │  + plain glass (the in-content button is the one ink action)
‹   vandaag · di 1 dec   ›                          GcDayPager (food.prevDay / food.nextDay); › hidden on today
Nog 820 kcal voor vandaag.                          GcLede (food.lede.*)
▬▬▬▬▬▬▬▬▬▬▬▬▬▬▭▭▭▭▭▭|  1.430 gegeten · doel 2.250  MeterBar + food.meter.*
Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g  food.macros.line (words, never a donut)
Je dagdoel             op basis van je verbruik  ›  GcListItem → Dagdoel
(          Eten toevoegen          )                GcButton(Primary, fill) food.add ⇢ add sheet
Ontbijt                                  422 kcal   GcSectionHeader(meal.*, aside numeric)
Havermout                      60 g      225 kcal   GcListItem(Plain) 56: supporting brand / food.entry.note.*
Huismerk                                            tap ⇢ editor sheet
Avondeten
Gepland  Linzensoep · 1 portie · 420 kcal (Gegeten) GcButton(Secondary) → ResultLine(food.added, Aanpassen)
Ook in Garmin Connect · 2, telt niet mee       ⌄    food.garmin.notCounted*; Verbergen / Tonen inside
☐ Niet alles bijgehouden                            GcToggleRow(Checkbox) food.incomplete + food.incompleteNote
Productgegevens: Open Food Facts (ODbL)             off.attribution (D60), link underlined
```
iPad ≥ 940: add flow docked (unchanged). States: loading band blocks; empty `food.lede.start` / `food.lede.nothing` /
`nothingPast` with the ink button; error `food.loadError` + pull; offline unreachable; Garmin as source
`food.garmin.source`; stepper keeps working when one day fails.

### 8.4 Food add sheet (`activeSheet = foodAdd(date)`)

```
│                 Toevoegen                 Klaar │  food.add.title / food.add.titleDay; Klaar = food.done
⟮ Gepland │ Zoeken │ Beschrijven │ Snel ⟯   (⌗)    GcSegmented(Switch, trailing = scan OutlinedIconButton, food.scan)
[Zoeken pane]  ⌕ Zoek een product of typ een barcode [Zoek]   GcSearchField
Eerder toegevoegd                                   food.search.recent; GcListItem rows → amount step
Recepten uit Mealie                                 food.search.recipes
```
| Pane / step | Content | States |
|---|---|---|
| Gepland | planned rows `food.planned.paneLine` + Gegeten; `food.planned.paneNote` | no kcal → Snel |
| Zoeken | search field (auto-focus when opening on Zoeken), recent, results, recipes, `off.privacy` | `error.QUERY_TOO_SHORT`, `food.search.none` + `food.search.toQuick`, `error.FOOD_RATE_LIMIT`, `error.FOOD_SOURCE_UNAVAILABLE` + `food.offDown.recent` |
| Scan | full-screen VisionKit, `food.scan.hint`, Annuleren | `food.barcode.looking`, `error.PRODUCT_NOT_FOUND`, `food.scan.noCamera` + `food.scan.allow` |
| Amount / recipe step (push; title `food.amount.title`) | unit segmented, `GcTextField` amount, `food.amount.preview`, slot picker, commit `food.amount.add` | `food.amount.kcalMissing`, `error.INVALID_NUTRITION.*` |
| Beschrijven | `estimate.label`, text area (`estimate.count`), `estimate.privacy`, Schat in | `estimate.working`, `estimate.tooShort`, `error.COACH_DISABLED` → opt-in push, `error.COACH_UNAVAILABLE` → Taalmodel form push, `error.ESTIMATE_*` |
| Estimate confirm (push; `estimate.confirmTitle`) | items with Aanpassen / Weglaten, `estimate.add.*` | `estimate.dropped.*`, `estimate.partial`, `estimate.empty` |
| Snel | `food.quick.*` fields, slot by clock, Toevoegen | field errors |

Back on steps: native chevron (`.toolbarRole(.editor)`, R7); edge swipe = cancel step (`foodPath.count` hook). Result
line + success haptic after each add; the sheet stays open (D56).

### 8.5 Other food sheets and pages

| Screen | Presentation | Content | States |
|---|---|---|---|
| Entry editor | sheet `foodEdit(id)`; Annuleren · `food.edit.title` · Opslaan | amount `GcStepper` / `GcTextField`, `food.edit.servings`, slot, `food.edit.recipeNote`; `SetApartAction(food.edit.delete)` + confirm `food.edit.deleteConfirm` / `deleteNote` | dirty guard; `error.ENTRY_NOT_FOUND` → close + re-read |
| Dagdoel | push `food-target` | ledger (`target.*`), learn, `target.paceLink` ⇢ profile form, 8-week chart, `target.disclaimer` | `target.ledeNone` + `target.noneBody`; floor row; `target.loadError`; `target.history.few` |

### 8.6 Week (tab root)

```
│ Week                            [Coach] [⚙] [+] │
Je plan voor 30 nov – 6 dec                         week.eyebrow.* (sub ink2)
Twee keer kracht, basketbal op dinsdag, …           GcLede (plan focus)
⟮ Deze week │ Volgende week ⟯                        GcSegmented(Switch) ≤ 280 pt
Je voorstel voor volgende week staat klaar     ›    week.nextReady (only while a draft waits)
Ma 30 nov · Kracht bovenlichaam   ✓ gedaan    ⌄     past day collapsed (week.earlier)
Vandaag · di 1 dec                ▁▃ Rustige dag    GcSectionHeader + StairWord aside
06 ──── 12 ──── 18 ── 22                            DayStrip (K)
19:30  Basketbal                             ⌃      GcListItem: workout.line; why (hidden for FALLBACK)
       ⟮ ✓ Gepland │ Gedaan │ Overgeslagen ⟯ 44     GcSegmented(Answer, 44)
       Bekijk de training ›                         → workout:<id> when matched
       ┌ De coach stelt voor · Gewoon · 60 min ┐    ProposalCard + GcButtonRow + Bespreek › → chat
       Avondeten · Pasta met spinazie · 2 porties   meal.line, foot ink2
Wat de coach van je weet                       ›    profile.title → coach page (push)
Koppel je agenda, dan plannen we …   Agenda's  ›    week.noCalendar + settings.calendar → Agenda's (only without sources)
▔▔ DraftBar (Compose, sticky, surface to the edge) ▔▔
[ Gooi weg ]                      ( Neem dit plan )  GcButtonRow; last in VoiceOver order; content clears it (2.4.11)
```
Removed from Week: the eyebrow "Coach ›" and gear (toolbar), the weight row (Vandaag + Gewicht), the Coachprofiel /
Koppelingen doors that opened the sheet. States: loading band blocks; none `week.none` / `week.noneNext` +
`week.noneBody.*` + "Maak een weekplan"; GENERATING `week.generating(Rules)` + `week.generatingNote`; FAILED
`week.failed` + retry; DRAFT eyebrow `draft.banner` / `draft.bannerNew` + DraftBar; `draft.fallback.*`; Mealie
`week.mealie.*`; `week.pastWeek`; error `week.loadError` + pull; offline unreachable.

### 8.7 Coach chat and opt-in

| Screen | Presentation | Content | States |
|---|---|---|---|
| Coach (`chat.title`) | push in the current stack; iPad ≥ 1560 dock unchanged | transcript (D41), proposals inline, `chat.proposalInPlan`, composer `chat.placeholder` / `chat.placeholderShort`, `chat.count`, Stuur | §4.5 |
| Opt-in (`optin.title`) | sheet from a tab stack (`.medium` + `.large`, grabber; `.large` at AX); push inside a sheet | `optin.lead`, Gaat mee / Nooit, `optin.off`; Annuleren · Zet aan | failure stays open with `action.notSaved` |

### 8.8 Trainingen, Kracht

| Screen | Presentation | Content | States |
|---|---|---|---|
| Trainingen (tab root) | root, toolbar trio (gear now on this root too) | Kracht row (`strength.todayTitle` / `doorTitle`) on top; `GcFilterChips` by type; list by week, paging; Voor je lichaam | empty `workouts.emptyTitle`; error + pull; iPad list + detail ≥ 700 |
| Workout detail | push `workout:<id>`; title = activity name as sent (fallback `nav.workouts`) | recap, stats (`DataTable`), route, HR + zones, mornings after, comparison, "alle van dit type" | `workouts.notFoundTitle` → back + re-read |
| Kracht | push `strength`; title `strength.title` | advice Gedaan / Negeren, exercises | empty `strength.emptyTitle` |
| Kracht exercise | push `strength-exercise`; title = exercise name (English, glossary) | charts, sessions, rep range row | — |
| Rep range | contextual form sheet; title `strength.sheetTitle` | Minimaal / Doel `GcStepper`s; reset | form errors; dirty guard |

### 8.9 Verloop and the insight pages

| Screen | Presentation | Content | States |
|---|---|---|---|
| Verloop (tab root) | root | lede, "Jij nu, en 4 weken geleden", Per week (fitter word), Per dag, Wat werkt door | `warmingLine`, `rowMissing`; blocked key card |
| Day details | push `day`; title = the date | readiness receipt, explained chart, 14 nights, sleep, so far; `GcDayPager` (`app.previousDay` / `app.nextDay`); duplicate `BackLink` deleted | page error + pull |
| Presteren / Herstel / Slaap | push `today/<domain>`; domain switcher `Picker(.segmented)` in `.principal` with a11y label `domain.pickerLabel` (new) | range `GcSegmented(Switch)` (D24), charts; Presteren keeps the weight card | per chart "nog niet genoeg" |
| Alle cijfers | push `today/cijfers`; title `v3.cijfersTitle` | dashboard + the method | error |
| Fitter of voorzichtig | push `today/week`; title `page.title` (ADR 0020; fixes the "Vandaag" title, P19) | ADR 0020 page | `error` |
| Spot page | push `today/heal:<part>`; title = part name | healing, Wat helpt, Kracht hold row | — |
| Exercise | push `exercise`; title = exercise name | steps, photos, Gedaan | — |
| Wat werkt | push `insights`; title `nav.insights` | cards, Zo lees je een kaart | empty `whatWorks.emptyTitle` |
| Insight evidence | push `insight:<id>` (was an in-screen swap) | Alle metingen table | — |

### 8.10 Dagboek and Lichaam

| Screen | Presentation | Content | States |
|---|---|---|---|
| Dagboek | push `journal`; title `nav.journal`; scope `GcSegmented(Switch)` Dagboek │ Lichaam (1 pt edge, fixes hair) | Vandaag/Gisteren, open moments, 13 items in 3 groups, Hoe vaak, note | empty words; `notSaved` inline |
| Lichaam | same page, scope Lichaam (`journal:body`) | body map, Plek toevoegen, follow-ups, Gemarkeerd, patterns | — |
| Body region | push `body:<region>`; title `dagboek.zoomTitle` (was in-screen swap) | parts of the region, chips (accessible path) | — |
| Add spot | `journal:body:add` | region → part → kind → severity | — |

Stores `DagboekStore`, `BodyStore`, `WorkoutPager`, `DaysBrowser` move from the composition into `mobile/ui` holders
so pushed details survive a recreated view controller (R7, P22).

### 8.11 Settings sheet (`activeSheet = settings`; `.large`; iPad form sheet 580; "Instellingen · Klaar")

```
┌ Aan de slag                        3 van 6 › ┐  setup.settingsRow + setup.progress (only while steps are open)
┌ anna · Ingelogd als                        › ┐  username + auth.loggedInAs → Account
Coach                                             settings.coach
┌ Coach                                  Aan › ┐  coach.on / coach.off / coach.unavailable → coach page
│ Taalmodel                 gemini-2.5-flash › │  model.title + model name → Taalmodel form
Koppelingen                                       settings.links
┌ Garmin-sleutel                ■ ingesteld › ┐  v4.keyGroup + settings.keyState (StateSquare = shape)
│ Agenda's                       2 agenda's › │  settings.calendar + settings.linksValue.calendars.*
│ Mealie                          Gekoppeld › │  settings.mealie + users.garmin.linked / settings.linksValue.none
Gegevens                                          v4.data
┌ Laatst opgehaald              22 nov, 22:11 ┐  v4.lastFetched (numeric value)
│ Nu ophalen                                  │  v4.fetchNow, GcButton(Plain) + ResultLine; v4.fetchNote footer
Taal                                              language.title
┌ ⟮ Nederlands │ English ⟯                    ┐  GcSegmented(Switch) full width
Beheer                                            settings.adminGroup (new; admin only)
┌ Gebruikers                               3 › ┐  users.title
│ Mealie-adres voor deze server              › │  setup.step.MEALIE_SERVER
Over                                              settings.about
┌ Lettertype          Archivo · SIL OFL 1.1     ┐  settings.font + settings.fontLicence; privacy footer
```
No destructive item on the root. Every row is a `GcListItem` (44 pt; value under the label at AX). Max depth 3.

| Page | Route / presentation | Content | States |
|---|---|---|---|
| Aan de slag | push `settings-setup` (sheet or Vandaag) | `setup.lede`, rows `setup.step.*` with `setup.done` / `setup.open`, `setup.dismiss`, `setup.continue` | all done: card and row gone |
| Account | push `settings-account`; title `auth.account` | Ingelogd als (value), Server ›, Wachtwoord wijzigen ›, Uitloggen, `SetApartAction(account.logoutAll, account.logoutAllNote)` | `account.logoutFailed` |
| Server | form; title `settings.server` | `settings.serverLabel`, field (≤ 3 lines), `serverHint`; Opslaan → re-auth | `serverInvalid`, `serverSaved` |
| Wachtwoord wijzigen | form; `account.changeTitle` | `account.*` fields, `account.hint` | `account.*` errors, `account.changed` |
| Coach page | push `settings-coach`; title `settings.coach` (Week entry titled `profile.title`) | `GcToggleRow(Switch)` coach, `settings.coachNote.*`, Taalmodel status, profile read (`profile.*` label/values), Aanpassen ⇢ form, `model.remove` set apart | `settings.loadError`; `model.env` read-only |
| Profile form | form `settings-coach-edit`; `profile.title` | goal, weight goal + date, `profile.pace` stepper, sessions/week stepper, `GcTimeRow` times, buffer, meal slots (checkbox rows), dislikes, notes, fixed sessions › | `profile.invalid`, `profile.weightGoalInvalid`, `profile.saved` |
| Fixed session | push inside the form; `profile.fixedAdd` | `profile.weekday/start/minutes/kind/intensity/sessionTitle` | — |
| Taalmodel | form `settings-coach-model`; `model.connect` / `model.change` | `model.kind` presets, `model.url`, `model.key` (ApiKey secret), Model › | `error.COACH_*`, `model.keyRequired`, `model.required`, `model.saved` |
| Model picker | native `List` + `.searchable` (`model.search`) | `model.loadingModels`, `model.other` | `model.noModels`, `model.keyFirst` |
| Garmin-sleutel | push `settings-garmin`; `v4.keyGroup` | state + expiry (`settings.expiresIn`), `v4.keyNote`, Sleutel vervangen ›, `SetApartAction(v4.keyRemove, garmin.removeNote)` + confirm `garmin.confirmText` | `garmin.invalidKey`, `garmin.expiredKey`, `garmin.managed` |
| Key form | form `settings-garmin-key` | `garmin.keyLabel` (ApiKey), `garmin.hint*` link → Safari, `garmin.expiryLabel` | `garmin.err.*`, `garmin.keySaved`, `garmin.firstSync` |
| Agenda's | push `settings-calendars`; `settings.calendar` | §8.12 | — |
| Device checklist | form `settings-links-device`; `calendar.device.pick` | native `List` grouped by account, checkbox rows, `calendar.device.allDayNote` | `calendar.device.none`, `err.TOO_MANY_DEVICES`, `action.notSaved` |
| ICS add | form `settings-links-feed`; `settings.calendarAdd` | `settings.calendarName/Url`, `settings.calendarHelp` | `error.INVALID_URL.feed`, `settings.calendarMax` |
| Mealie | push `settings-mealie`; `settings.mealie` | `model.status` + `mealie.status.*`, connect/replace ›, `SetApartAction(settings.mealieRemove, settings.mealieRemoveNote)` | `mealie.status.RELINK`, `settings.secretsMissing*` |
| Mealie token | form `settings-links-mealie`; `settings.mealieConnect` / `settings.mealieReplace` | `settings.mealieToken` (ApiKey), `settings.mealieHelp` | `error.MEALIE_*` |
| Gebruikers | push `settings-users`; `users.title` | list (`FormText` lines), Gebruiker toevoegen › | `users.extra.empty` |
| Add user | form `settings-users-add` | username, `users.add.password`, Aanmaken | `err.*`, `users.add.done` |
| User | push `settings-user:<id>`; title = username | role, status, disable/enable, Nieuw beginwachtwoord ›, delete set apart + confirm | `err.LAST_ADMIN`, `err.OWNER_PROTECTED` |
| Reset password | form `settings-user-password:<id>` | new initial password | `users.resetPasswordDone` |
| Mealie-server | form `settings-mealie-server` | `settings.mealieUrl` | `error.INVALID_URL.mealie` |

### 8.12 Agenda's (Koppelingen › Agenda's; push in the sheet or a tab stack; R23)

> **Deferred (R23 amended):** the "Agenda's op deze iPhone" part below is the target design for the separate
> phone-calendar deliverable. The redesign builds the page with the ICS feeds as today and leaves room above them.

```
│ ‹ Instellingen        Agenda's                   │
Agenda's op deze iPhone                             calendar.device.title (iPad: .titleIpad)
┌ (state rows) ─────────────────────────────────┐
│ OFF:     Agenda's gebruiken                   │   calendar.device.turnOn → iOS alert → checklist ⇢
│ DENIED:  GarminCoach mag je agenda's niet …   │   calendar.device.denied
│          Toegang geven                      ⧉ │   calendar.device.allow → iOS Settings
│ ON:      Status            ■ bijgewerkt 10:30 │   model.status + feed.OK (stale: □ + calendar.device.staleHere)
│          Welke agenda's tellen mee?  7 agenda's › │ calendar.device.pick ⇢ checklist
│          Niet meer gebruiken                  │   calendar.device.turnOff → confirm removeTitle/removeNote
└───────────────────────────────────────────────┘
Alleen je bezette tijden gaan naar de server, …     calendar.device.intro
Andere agenda's                                     calendar.device.others
┌ Agenda's op je iPad               Verwijderen ┐   calendar.device.rowLabel + feed.remove (removeNoteOther)
│ □ bijgewerkt 25 nov, 08:10 · open de app op je iPad │ feed.OK + calendar.device.stale
│ Werk                              Verwijderen │   ICS feeds (feed.*)
│ Agenda toevoegen                            › │   settings.calendarAdd ⇢ form (hidden at 5 feeds)
└───────────────────────────────────────────────┘
Plak de geheime iCal-link …                         settings.calendarHelp
```
Spec: `docs/design/v4/week-coach.md` §11.3 (states, permission flow, checklist, turning off), path amended by ADR 0024.
Three device sources and none of ours: card hidden, footnote `err.TOO_MANY_DEVICES`.

### 8.13 Auth

| Screen | Content | States |
|---|---|---|
| Checking | spinner after 250 ms | — |
| Login (`auth.title`) | server, username (`ContentType.Username`), password (`Password`), Inloggen | `auth.invalidCredentials`, unreachable, `auth.retry` |
| First-login password | native bar + `password.*` fields; only exit `app.mustChange.logout` | field errors, saving |

### 8.14 Dialogs and system UI

Every destructive verb uses `confirmationDialog` (title = the question naming the thing, message = consequence,
destructive verb, Annuleren; iPad anchored to the control): food entry delete, draft discard, feed remove, device
turn-off, Garmin key remove, Mealie unlink, model unlink, user delete/disable, Overal uitloggen, form discard
(`form.discardTitle`). Not for: coach off, Weglaten, status track, Hou het plan, unchecking a calendar.

---

## 9. Platform-specific differences

### 9.1 SwiftUI shell vs Compose content

| Shell (SwiftUI) | Compose (`mobile/ui`) |
|---|---|
| Auth gate, `TabView(.sidebarAdaptable)`, one `NavigationStack` per tab | every pixel between the bars: pages, fields, charts, cards, body map |
| Nav bar: `.inlineLarge` titles on roots, `.inline` on pushes, `ShellTitle` per route, opaque `bg` | content's first line (date + Bijgewerkt) instead of a Compose header |
| Toolbar trio, Nice `Menu(primaryAction:)` on `+` | `PromptCard`, readouts, inline Gegeten |
| `activeSheet` coordinator; sheets, detents, form bars (Annuleren/Opslaan, ProgressView), `interactiveDismissDisabled` | form fields register in `FormRegistry` |
| `confirmationDialog`, Safari, VisionKit scanner, EventKit permission + calendar list, model picker list | inline results, live regions |
| `.commands` (⌘1–5, ⌘N, ⌘J, ⌘R, ⌘,, ⌘[) | — |
| Lifecycle hooks into stores (C6) | stores read through `mobile/shared` |

Compose config: `onFocusBehavior = DoNothing` + `imePadding()` on every scroll container with a field (FormPage,
login, MustChange, chat composer, food search, Snel, Beschrijven, estimate editor, entry editor, profile form, fixed
session, rep range, server, Dagboek note) and bring-into-view on focus (R10).

### 9.2 iPhone vs iPad

| Topic | iPhone | iPad |
|---|---|---|
| Navigation | tab bar, five tabs | `.sidebarAdaptable` with the same five (Must); Nice: sidebar-only Dagboek, Wat werkt, Coach, Instellingen |
| Settings | sheet `.large` | form sheet 580 (Must); Nice: sidebar page (gear selects it in regular width; `SettingsClosed` on leaving) |
| Add food | sheet `.large` | `.page` sheet; Eten docked ≥ 940 |
| Forms | sheet `.large` | `.presentationSizing(.form)` |
| Layout | one column | width-based panes (≥ 700): Trainingen list + detail, Verloop days + detail, Today wide ≥ 820, Week ledger ≥ 860 |
| Detail at compact width (Split View ⅓) | native push | native push, never an in-screen swap |
| Dialogs | action sheet | popover anchored to the control |
| Keyboard | — | `.commands` in the menu bar and ⌘-hold overlay |
| Tap-testing | portrait | portrait (landscape taps land ~57–60 pt low in agent-device; retro 020) |

### 9.3 What a future Android target would need (not designed now; no Android target is added)

- A Compose navigation host and chrome replacing the Swift shell (`App.kt` is a start: `NavigationSuiteScaffold`,
  `ModalBottomSheet`, `AlertDialog`, M3 `TopAppBar` with the same toolbar trio).
- `androidMain` actuals: `rememberPlatformA11y` (Android scales via `LocalDensity.fontScale`, non-linear; the
  `fontScale = 1` + UIFontMetrics path becomes platform-specific), `Haptics`, date/time picker (M3), barcode scanner
  (CameraX / ML Kit), token storage (Keystore), calendar source (`CalendarContract`).
- What keeps the door open: screens never assume "the bar has Save" (`FormRegistry` is neutral), routes stay
  `(key, arg)` strings, the M3 theme already carries every token, ripple/indication are theme-level.

---

## 10. Decisions, trade-offs and assumptions

Binding calls R1–R25: [`docs/redesign/03-decisions.md`](redesign/03-decisions.md). ADR: `docs/adr/0024-app-redesign.md`.

### 10.1 Main trade-offs

| Choice | Over | Why |
|---|---|---|
| Eten tab (R1) | Trainingen inside Verloop; Coach tab | food is several times a day; Trainingen per session; chat is weekly |
| `+` in the toolbar (R2) | tab, FAB, bottom accessory | HIG: tabs navigate; FAB can cover focus (2.4.11); accessory can't minimise over Compose |
| `.inlineLarge` + opaque bar (R3) | `.large` + Archivo | Compose scroll can't collapse a large title; glass legibility tuned for SF |
| Contextual form sheets (R6) | forms pushed in any stack | `FormRegistry` holds one form; one sheet at a time keeps it true without a shared change |
| Card in the prompt slot (R14) | auto-opened setup sheet | an auto sheet nags after every re-login |
| No undo after Gegeten (R15) | Undo | the store does not expose the created id (E2); "Aanpassen" opens the editor instead |
| Gewicht page (R16) | push Dagdoel / Presteren card | "is my weight on track" is its own job; no new data |
| `GcListItem` 44/56 (R19) | M3 `ListItem` | M3 heights add ~190 pt to a food day |
| Compose `DraftBar` | native bottom toolbar | floating tab bar behaviour unverified; needs a bridge |
| Method switch in content | native `Picker` in the bar | native segments never wrap; "Beschrijven" truncates at AX |

### 10.2 Exceptions to "shared untouched"

**Lead's call (R23 amended):** both exceptions below belong to the phone-calendar feature, which is moved out of the
redesign into its own deliverable. The redesign itself makes NO change in `mobile/shared`. Until then, device sources
that the web or server knows appear in the app's Agenda's list like other feeds (the app's JSON ignores the new
fields `kind`, `stale`, `installId`; `GarminCoachApi.kt:29`).

| # | Change in `mobile/shared` | Why | Step |
|---|---|---|---|
| X1 | ADR 0023 app client: `CalendarFeed` gains `kind`, `stale`, `installId`; `PUT /api/integrations/calendar/devices/{installId}` and `DELETE` on the API + a store entry; `installId` in `AppSettings` | ADR 0023's app part was never built; the contract is frozen; the API client lives in shared | D |
| X2 | ADR 0023 §8 words dictionary + parity test (the frozen 20 rows) | words live in shared/i18n (C1) | D |

The ADR 0024 words go into a `mobile/ui` dictionary with its own parity test (app-only, presentation), so they need
no shared change.

### 10.3 Assumptions

| # | Assumption | If wrong |
|---|---|---|
| A1 | Frequencies are inferred (Inv §3, no analytics) | run the P01 §6 test script; adjust the fold |
| A2 | The blocked key card is drawn in the verdict's place, so the slot can still show the check-in | if confusing, make it slot-exclusive |
| A3 | The Eten readout's switch sets the Eten tab to today (the readout is about today) | keep the tab's last day |
| A4 | Vandaag's generic "Wat werkt ›" and "In Verloop ›" doors go (Wat werkt via Bij jou gezien and Verloop; Verloop is a tab) | add the Wat werkt door back to the doors list |
| A5 | A "Dagboek ›" door is added to the Vandaag doors list so Dagboek stays reachable when the check-in is hidden (offline, blocked) | — |
| A6 | Proposals on Vandaag: one in the slot (was up to two); the rest via "Nog N voorstellen" ⇒ Week | — |
| A7 | Pace is edited in the profile form (`settings-coach-edit`) opened as a sheet, scrolled to Afvaltempo [verify anchor] | a pace-only form page in `mobile/ui` |
| A8 | Workout detail title = activity name as sent; day details title = the date (no new words) | a fixed word in ADR 0024 |
| A9 | Mealie value on the Settings root reuses `users.garmin.linked` "Gekoppeld" / `settings.linksValue.none` | `mealie.status.*` |
| A10 | Blocked-card body reuses `sync.noKeyNonOwner` ("… vul de jouwe in bij Instellingen"), next to "Instellen" | a new row |
| A11 | Stale line, colorsets, sidebar-only items, `+` menu, quick actions, Archivo bar titles, `announce()`, chart data tables are Nice | listed in the report |
| A12 | The Compose chrome (`App.kt`) stays as the JVM snapshot host with the new tabs (C5); the gallery stays reachable by debug argument | per-route snapshot host later |
| A13 | `TodayAppeared` fires on tab selection and foreground, not on a pop (else returning from Dagboek collapses the check-in) | verify D5 behaviour |
| A14 | `.inlineLarge` bar + three items fit next to "Trainingen" at 353 pt; opaque `bg` is honoured under iOS 26 glass [verify] | Compose content starts below the bar (R3) |
| A15 | M3 `SegmentedButton` / `FilterChip` heights are minimums at AX5 [verify] | fall back to `Track` / `Chip` (R19) |
| A16 | `Menu(primaryAction:)` reach for VoiceOver is unverified; every item also exists in content | — |
| A17 | Compose Multiplatform `@Preview` (R21): use it only if the stable annotation needs no experimental dependency; else the JVM snapshots are the previews | — |

---

## 11. Words

Rule (R22, brief §4): reuse existing keys; never change an existing row. Genuinely new strings go into
`docs/adr/0024-app-redesign.md` §6 Words (app-only, NL + EN, parity test).

### 11.1 New strings (ADR 0024)

| Key | NL | EN | Where |
|---|---|---|---|
| `settings.adminGroup` | Beheer | Admin | Settings root group header (admin only) |
| `stepper.decrease` | {label} verlagen | {label}, decrease | `GcStepper` − button label |
| `stepper.increase` | {label} verhogen | {label}, increase | `GcStepper` + button label |
| `domain.pickerLabel` | Onderdeel | Section | a11y label of the Presteren / Herstel / Slaap switcher |

Four new strings. Considered and not added (an existing key covers it): Undo (dropped with E2), stale line
(unreachable sentence + retry), blocked key sentence (`sync.noKeyNonOwner`), weight scale hint (`weight.none`),
quick actions (`food.add`, `food.scan` copied into InfoPlist.strings), setup card lede (`setup.lede`).

### 11.2 Reused keys per screen (source table in brackets)

Tables: **19** = ADR 0019 words · **20** = ADR 0020 §7 · **21** = ADR 0021 §10 · **22** = ADR 0022 §10 · **23** =
ADR 0023 §8 · **dict** = structured app dictionaries in `mobile/shared/i18n` (`common.nav.*`, `v3.*`, `v4.*`,
`settings.*`, `auth.*`, `forms.*`, `dagboek.*`, `strength.*`, `workouts.*`, `whatWorks.*`, `week.*` (WeekDict)).

| UI text | Key |
|---|---|
| Tabs Vandaag · Eten · Week · Trainingen · Verloop | `common.nav.today` (dict) · `food.title` (22) · `nav.week` (21) · `common.nav.workouts` · `common.nav.days` (dict) |
| Toolbar Coach · Instellingen · Eten toevoegen | `chat.title` (21) · `common.nav.settings` (dict) · `food.add` (22) |
| Sidebar Dagboek · Wat werkt | `common.nav.journal` · `common.nav.insights` (dict) |
| `+` menu (Nice) | `food.method.PLANNED/SEARCH/DESCRIBE/QUICK`, `food.scan` (22) |
| Bijgewerkt 07:12 / Nu ophalen / Ophalen… | `common.synced`, `v4.refresh`, `v4.fetching` (dict) |
| Gereedheid › | `app.readiness` (dict) |
| Advies volgt | `v3.adviceFollows` (dict) |
| Plan block header / Je week › | `today.planned` · `week.title` (21) |
| Workout line / Bekijk de training / Kracht link | `workout.line`, `workout.activity`, `workout.kracht` (21) |
| No plan / rest | `week.none`, `intensity.REST` (21) |
| Meal row / Gegeten | `meal.line` (21) · `food.planned.eat` (22) |
| Gegeten result / Aanpassen | `food.added` · `food.edit.title` (22) |
| Eten readout | `food.title`, `food.row.left/atTarget/over/nothing/eaten`, `food.row.proteinLeft/Done`, `food.meter.spoken`, `food.row.unavailable` (22) |
| Gewicht readout | `weight.title`, `weight.latest`, `weight.down/up/steady/atGoal`, `weight.spoken`, `weight.goalRef` (21) |
| Check-in | `v4.checkTitle`, `v4.checkCount`, `v4.savedLine`, `v4.notSaved`, `v4.retry`, `v4.takenNow` (dict); answers `home.answer.*` (dict) |
| Check-in links | `common.nav.journal` · `dagboek.addSpot` (dict) |
| Proposal card | `proposal.title`, `proposal.item`, `proposal.instead`, `proposal.accept`, `proposal.keep`, `proposal.ask`, `proposal.accepted/kept/closed`, `proposal.more.one/other` (21) |
| Draft card | `today.draftDoor`, `draft.banner` (21) |
| Blocked key card | `v4.keyGroup` (dict) · `sync.noKeyNonOwner` (19) · `garmin.invalidKey`, `garmin.expiredKey` (forms dict) · `setup.open` (21) |
| Aan de slag card / page | `setup.title`, `setup.lede`, `setup.progress`, `setup.open`, `setup.dismiss`, `setup.step.*`, `setup.done`, `setup.continue`, `setup.settingsRow` (21) |
| Doors | `strength.todayTitle` (dict) · `page.title` "Fitter of voorzichtig" (20) · `v3.door` "Alle cijfers en de methode" · `v3.seenForYou` (dict) · `common.nav.journal` (dict) |
| Gewicht page | `weight.*` (21) · `profile.weightGoal`, `profile.weightGoalLine` (21) · `profile.pace`, `profile.pace.value/hold` (22) · `target.paceLink`, `target.history*`, `food.targetRow*` (22) · `profile.saved` (21) |
| Eten page / add flow | `food.*`, `off.*`, `estimate.*`, `error.*` (22) |
| Week page | `week.*`, `draft.*`, `status.*`, `busy.*`, `meal.*`, `adjusted.*` (21) · `profile.title` · `week.noCalendar` + `settings.calendar` (21) |
| Chat / opt-in | `chat.*`, `optin.*`, `provider.unknown` (21) |
| Trainingen / Kracht | `workouts.title/emptyTitle/notFoundTitle` · `strength.title/doorTitle/sheetTitle/less/more` (dict) |
| Pushed titles | `weight.title`, `target.title`, `chat.title`, `profile.title`, `settings.coach`, `settings.calendar`, `settings.mealie`, `model.title` (21/22) · `v3.cijfersTitle`, `page.title` (20), `nav.insights`, `nav.journal`, `strength.title` (dict) · domain words `v3.domainPerforming/Recovery/Sleep` (dict) |
| Settings root | `setup.settingsRow`, `setup.progress` (21) · `auth.loggedInAs`, `auth.account` (dict) · `settings.coach`, `coach.on/off/unavailable`, `model.title` (21) · `settings.links`, `settings.calendar`, `settings.linksValue.calendars.*`, `settings.linksValue.none`, `settings.mealie` (21) · `users.garmin.linked` (19) · `v4.keyGroup`, `settings.keyState` (dict) · `v4.data`, `v4.lastFetched`, `v4.fetchNow`, `v4.fetchNote` (dict) · `language.title/nl/en` (dict) · `users.title` (19) · `setup.step.MEALIE_SERVER` (21) · `settings.about`, `settings.font`, `settings.fontLicence`, `settings.privacy` (dict) · `common.nav.settings`, `v4.done` (dict) |
| Account | `auth.account`, `auth.loggedInAs`, `auth.logOut` (dict) · `settings.server`, `settings.serverLabel/Hint/Saved/Invalid` (dict) · `account.changeTitle`, `account.*`, `account.logoutAll`, `account.logoutAllNote` (forms dict) |
| Garmin-sleutel | `v4.keyGroup`, `v4.keyReplace`, `v4.keyNote`, `v4.keyRemove` (dict) · `garmin.*` (forms dict) · `settings.expiresIn` (dict) |
| Agenda's | `calendar.device.*`, `err.TOO_MANY_DEVICES` (23) · `feed.*`, `settings.calendarAdd/Name/Url/Help/Max`, `model.status`, `settings.linksIntro` (21) |
| Mealie | `settings.mealie*`, `mealie.status.*`, `error.MEALIE_*`, `error.INVALID_URL.mealie` (21) |
| Gebruikers | `users.*`, `err.*` (19) |
| Bars and dialogs | `v4.cancel`, `settings.serverSave`, `forms.form.saving`, `form.discardTitle`, `form.discard`, `form.keepEditing` (21), `food.done/cancel/save` (22), `draft.discardConfirm` (21) |
| Stepper (existing) | `strength.less/more` stay on Kracht; elsewhere `stepper.decrease/increase` (new) |

---

## 12. Implementation checklist

One line per feature of §6.7. Tick when built, tested and checked on the simulator. Step letters per R25.

> **Status after the final review (2026-11-30, lead):** ticks stay conservative: `[x]` = built AND proven by a test
> or a simulator walk. The final whole-branch review walked the route table, the shell and the Settings groups and
> found **every feature reachable; nothing lost** (only ST11 phone calendars is deferred by design). Open `[ ]`
> lines are therefore "reachable, and mostly rebuilt on the new components, but not yet walked on a device" — see
> `docs/REDESIGN_REPORT.md` §5 for what is genuinely unfinished (e.g. AU2/AU3 login fields still on the old
> components, look-alikes left by design).

> **Step C3 (design pass fixes, `docs/redesign/04-before-after.md` §2; no tick changed, notes only):**
> M1 the Eten readout follows the re-read after Gegeten (`TodayRedesignTest`, stateful fixture; the stale "Nog 820" in the
> C2 shots is the stateless fixture server). S1 AX5: grouped sections draw flat and a row's › follows its last word, so
> "Pompoensoep" / "Streefgewicht" fit (Skia does not hyphenate; `TodayFoldTest` checks every line break of Vandaag and
> Gewicht at AX5; Fits labels stack). S2 label roles (`subhead`, `footnoteStrong`, `caption`, `button`) cap at AX3
> (`MaterialTypographyTest`: headline ≥ label at every size). S3 Vandaag wide from an 820 pt WINDOW (iPad portrait 834 has
> two columns again). S4 the draft card's verb is `week.this` / `week.next`. S5 "Tempo aanpassen" opens the profile
> form at Afvaltempo (`coach-edit:pace`); the form sheet title wraps instead of truncating; the pace choice is one compact
> `GcSegmented`. S6 Plain buttons in a text column are flush with it. S7 the add sheet's methods + scan on one row at
> 393 pt (compact segments). S8 coach on/off is `GcToggleRow(Switch)` (opt-in first). S9 dark: the chosen switch segment
> is ink-filled (`ColorSchemeContrastTest`). S10 the Compose chrome draws no settings circle / "Coach ›"; Eten day shots
> wait until the store answered and the skeleton is gone.

**Foundation (no feature of its own; step A before any screen)**
- [x] `gcMaterialTypography` (15 slots), M3 `ColorScheme`/`Shapes`, ripple off, 44 pt minimum, `outline = edge` — step A (`MaterialTypographyTest`, `ColorSchemeContrastTest`, revert-checked)
- [x] Component set §3.4 + jvm tests (AX5 slot test, `TypeInstancesTest`, `TargetSizeTest`, `LabelsTest`) — step A (as `ComponentSemanticsTest` (44 pt at default + AX5, roles, states), `TextFieldSemanticsTest`, `FieldFocusTest`, gallery snapshots)
- [x] Remove the module-wide experimental opt-in (try) and dead code (`Section`, `Muted`, `Gap`, unused icons) — step A (opt-in removed in A; `Section`/`Muted`/`Gap` and the C2 look-alikes removed in C2)
- [x] ADR 0024 words dictionary in `mobile/ui` + parity test — step A (built in step B: `ui/i18n/RedesignDict.kt`, `RedesignWordsParityTest`)
- [x] `activeSheet` coordinator; contextual form sheet; `.inlineLarge` opaque bars; toolbar trio; `ShellTitle` per route — step B
- [x] Keyboard: `DoNothing` + `imePadding` sites (§9.1) — step B (partial: one root `imePadding` under `OnFocusBehavior.DoNothing` in `ScreenViewController` covers every site; checked on the simulator on the server form only) (step C2: the bottom clearance leaves the IME out (ADR 0024 §4.1, `bottomClearance`, `KeyboardClearanceTest`); `ShellSpikeUITests.testKeyboardLeavesNoDoubleGap` on the iPhone 17 and the iPad Pro 11: the focused chat composer sits right above the keyboard (gap 72 / 83 pt incl. the composer's own padding, was a keyboard height more) and the foot field of the profile form sheet stays above it)
- [x] `TabTest`, `TodayFoldTest` rewritten; `ShellSpikeUITests` indices + edge swipe on workout detail and food step — steps B, C (step B part done: `TabTest` and `ShellSpikeUITests` rewritten and green on iPhone 17, edge swipe on workout and food step; `TodayFoldTest` is step C; step C1: `TodayFoldTest` rewritten for the four answers on the iPhone 17 (measured bar 116 / tab bar 791) and the SE (estimated), order only at AX5; `ShellSpikeUITests` re-run green after it, its pushed Vandaag page is now Alle cijfers because the ledger left the fold) (step C2: `TodayFoldTest` also pins the open check-in's energy track ≤ tab bar top − 8 (ADR 0024 §4.1); the SE is now MEASURED on an "iPhone SE (3rd generation)" simulator, iOS 26.3: bar bottom 74, tab bar top 584 (the estimate said 618); `testFoldMetrics` asserts the track on the iPhone 17 and the SE)

**Features**
- [x] AU1 Session check — auth gate (unchanged) — step B
- [ ] AU2 Login — auth gate, `GcTextField` with content types — step C
- [ ] AU3 First-login password — MustChangeView, `GcTextField` — step C
- [ ] AU4 Aan de slag — Vandaag prompt card (priority 5) → setup page; Settings root row — step C (step C1 part: the card, its order in the slot, Instellen → `settings:setup` and Niet meer tonen → the dismiss POST in `TodayRedesignTest` + snapshot `today-redesign/setup`; not walked on the simulator)
- [x] VA1 Date + Bijgewerkt ↻ / pull — Vandaag first content line — step C (C1: first line under the bar on the iPhone 17 simulator; `TodayFoldTest`)
- [x] VA2 Verdict — Vandaag first read — step C (C1: stair word + headline above the fold; the deck drops under the slot below 620 pt, the because line always leads into the ledger)
- [ ] VA3 Answers, spot rows, week row — Vandaag below the fold (ledger) — step C (C1: rendered below the slot in every `today-redesign` shot, AX5 layout fixed; not walked)
- [ ] VA4 Fits list — Vandaag below the fold, Eten row removed — step C (C1: below the ledger, Eten row removed; snapshot only; still the v3 `FitsList`, not `GcListItem`: its rich text does not fit a String headline)
- [x] VA5 Gepland row — Vandaag plan block, collapsed `WorkoutRow` + status — step C (C1: on the simulator; `week.none` / rest step in snapshots)
- [ ] VA6 Eten row — Vandaag `Readout` ⇒ Eten tab — steps B, C (C1: the readout asks the Eten root, `TodayRedesignTest`; the switch itself is step B's shell rule, not walked)
- [x] VA7 Check-in — Vandaag prompt slot (priority 2), links push Dagboek — steps B, C (C1: Dagboek push walked on the simulator, `TodayRedesignUITests`; open and collapsed forms keep both links)
- [ ] VA8 Proposals + Nog N — Vandaag prompt slot (priority 3); Nog N ⇒ Week root — step C (C1: one card once the check-in collapsed, `TodayRedesignTest` + snapshot; not walked)
- [ ] VA9 Bij jou gezien — Vandaag below the fold — step C (C1: unchanged card below the fold; snapshot only)
- [ ] VA10 Doors — draft in the prompt slot; doors list (Kracht, Fitter of voorzichtig, Alle cijfers, Dagboek) — step C (C1: draft card pushes its week and the four doors as a plain `GcListSection`, `TodayRedesignTest` + snapshots; not walked)
- [ ] VA11 Domain pages + switcher (a11y label) — push from the ledger — steps B, C
- [ ] VA12 Alle cijfers — Gereedheid › and door, own title — steps B, C
- [ ] VA13 Fitter of voorzichtig — week row / door, own title — steps B, C
- [ ] VA14 Spot page — ledger spot row, check-in part name — step C
- [ ] VA15 Wat helpt + exercise — push (unchanged), own title — step B
- [ ] VA16 (step B part: evidence asks `insight:<id>`, `NativeRoutesTest`; not walked on the simulator) Wat werkt + evidence — push; evidence route `insight:<id>` — steps B, C
- [x] ET1 (step B part verified: Eten is tab 2, the day page its root) Food day page — Eten tab root — steps B, C (C2: the root's own ink "Eten toevoegen", the pager, Je dagdoel as a list row, the incomplete checkbox; `FoodRedesignTest` + the Eten tab on the iPhone 17 and iPad simulators)
- [ ] ET2 Other day — `GcDayPager` — step C
- [x] ET3 Add flow sheet — `+` on every root, Eten ink button, ⌘N — (step B part verified: `+` and ⌘N open the sheet on iPhone and iPad; the `+` long-press menu built, not tested) steps B, C (C2: the Eten ink button opens the sheet, `FoodRedesignTest`; `+` visible and working on all five roots on iPhone and iPad; ⌘N never dismisses a dirty form sheet and opens the sheet right after Klaar, `testCommandsRespectTheSheetOnScreen` on both; the long-press menu (Nice) still not tested; on iPad it is a context menu on the `+` button)
- [x] ET4 Eat planned meal — Vandaag inline Gegeten + Aanpassen; sheet Gepland — step C (C1: Vandaag Gegeten → result line → Aanpassen opens the entry editor sheet, walked on the simulator with `--scenario vandaag`; the sheet's Gepland pane is unchanged)
- [ ] ET5 Search / recent / Mealie — add sheet Zoeken (auto-focus) — step C
- [ ] ET6 Barcode scan — scan button in the method row (every pane) — step C (C2 partial: built as the method row's trailing button, a scan from another pane opens Zoeken, `FoodRedesignTest`; not on the simulator: it has no camera scanner, so the button is hidden there; one scan button only, the diagram of §8.4 has none beside the search field)
- [ ] ET7 Beschrijven — add sheet; opt-in and Taalmodel form pushed in the sheet — steps B, C
- [ ] ET8 Snel — add sheet — step C
- [ ] ET9 Edit / delete entry — editor sheet via `activeSheet` — steps B, C
- [ ] ET10 Hide Garmin item — Eten tab — step C
- [ ] ET11 Incomplete day — Eten tab, `GcToggleRow(Checkbox)` — step C
- [ ] ET12 Dagdoel — push from Eten and Gewicht — step C (C1: Gewicht's "Je dagdoel" asks `food-target`, `TodayRedesignTest`; not walked)
- [ ] ET13 Change pace — Gewicht / Dagdoel › Tempo aanpassen ⇢ profile form sheet — steps B, C (C1: from Gewicht walked on the simulator, the profile form opens as a contextual form sheet; Dagdoel's own door is C2)
- [x] WK1 Week header — toolbar trio on every root (Coach, gear) — step B
- [ ] WK2 Lede / generating / failed — Week — step C
- [ ] WK3 Make / remake — Week — step C
- [ ] WK4 Deze / Volgende week — Week, `GcSegmented(Switch)` — step C (C2 partial: built, ≤ 280 pt; snapshots; not switched on the simulator)
- [ ] WK5 Days — Week — step C
- [ ] WK6 Mark Gedaan / Overgeslagen — Week ⌄ and Vandaag plan block — step C
- [ ] WK7 Open matched activity — push `workout:<id>` in Week — step B
- [ ] WK8 (step B part: the draft door asks `week:next`, `NativeRoutesTest`) Draft bar — Week `DraftBar` + `GcButtonRow`; Vandaag → `week:next` — steps B, C
- [ ] WK9 Proposals in Week — Week — step C
- [x] WK10 Weight row — Vandaag readout + Gewicht page; leaves the Week foot — steps B, C (C1: readout + Gewicht page built, the push walked on the simulator; the Week foot still shows the row: Week is step C2) (C2: the row left the Week foot, `WeekRedesignTest` "the weight row left the Week foot" and the Week foot on the iPhone 17 simulator)
- [ ] WK11 (step B part verified: Wat de coach van je weet pushes the coach page in the Week stack) Doors / no-calendar line — Week → coach page, → Agenda's (pushes) — steps B, C (C2 partial: the Koppelingen door opens Mealie while its preview is `week.noMealie`, else Agenda's; the failed Mealie line opens Mealie; the no-calendar line says `settings.calendar` and opens Agenda's: `WeekRedesignTest`; only the coach door walked on the simulator)
- [ ] WK12 Coach chat — toolbar Coach on every root (push) — step B
- [ ] WK13 Coach opt-in — sheet from a tab stack, push inside a sheet — step B
- [ ] WK14 Kracht door — Trainingen top row; Vandaag door; Week strength link — step C
- [ ] VL1 (step B part verified: Verloop is tab 5) Verloop root — tab 5 — steps B, C
- [ ] VL2 Day details — native push, `BackLink` deleted, `DaysBrowser` lifted — steps B, C
- [ ] VL3 Wat werkt door — Verloop end — step C (C2 partial: a plain `GcListItem`; snapshot only)
- [ ] TR1 Workout list — Trainingen tab, `GcFilterChips`, `WorkoutPager` lifted — step C (C2 partial: weeks as grouped `GcListItem` lists, the type filter as `GcFilterChips` (shown while a type is chosen, as before; chips for every type were not built: whether a filtered answer still lists all types is unknown), "alle van dit type" from a workout pushed outside Trainingen pushes the list, `WeekRedesignTest`; the list walked on the iPhone 17 simulator, the filter not)
- [x] TR2 Workout detail — push `workout:<id>` — step B
- [ ] TR3 Kracht — Trainingen top row, own title — steps B, C
- [ ] TR4 (step B part: rep range is a form page, `strength-reprange` form sheet, `NativeRoutesTest` + snapshot; the fixture server has no exercise detail, so not walked) Kracht exercise + rep range — push; rep range ⇢ form sheet — steps B, C
- [ ] TR5 Voor je lichaam — Trainingen → spot page — step C
- [ ] DB1 (step B part verified: ⌘J pushes Dagboek; `DagboekStore` / `BodyStore` in `PageHolders`) Journal — push from check-in links, doors, ⌘J; `DagboekStore` lifted — steps B, C
- [ ] DB2 (step B part: a region chip asks `journal` `body:<region>`, `NativeRoutesTest`; `journal:body:add` opens the chips) Lichaam, add spot, region — `journal:body`, `journal:body:add`, `body:<region>`; `BodyStore` lifted — steps B, C
- [ ] DB3 Patterns → Wat werkt — in-context links — step C
- [ ] ST1 Language — Settings › Taal — step C
- [ ] ST2 Last fetched + Nu ophalen — Vandaag top line; Settings › Gegevens — step C
- [ ] ST3 (step B part verified: Account › Server is a form page with Annuleren · Opslaan, `RedesignFormsTest`) Server address — Settings › Account › Server (form) — steps B, C
- [ ] ST4 Coach on/off, model status, profile read — Settings › Coach; Week → coach page — steps B, C
- [ ] ST5 (step B part verified: the profile form opens as a contextual form sheet from the Week stack) Profile form + fixed session — form sheet (context) / sheet push (Settings) — steps B, C
- [ ] ST6 Taalmodel + picker — Settings › Coach › Taalmodel; in context from chat / Beschrijven — steps B, C
- [ ] ST7 Feeds list, remove — Settings › Koppelingen › Agenda's — steps C, D
- [ ] ST8 Add ICS — Agenda's › Agenda toevoegen (form) — steps C, D
- [ ] ST9 Mealie — Settings › Koppelingen › Mealie — step C (C2 partial: grouped list + `SetApartAction`; the `links-*` snapshot states now render this page; the Week's Mealie doors open it, `WeekRedesignTest`; not walked)
- [ ] ST10 Mealie server (admin) — Settings › Beheer › Mealie-server — step C
- [ ] ST11 Phone calendars — Settings › Koppelingen › Agenda's › Agenda's op deze iPhone — DEFERRED (R23 amended: a separate deliverable after the redesign; needs shared X1, X2)
- [x] ST12 Account — Settings › identity row › Account — step C (C2: Account as a grouped list, Uitloggen a plain verb, Overal uitloggen a `SetApartAction`; walked to Account › Server on the iPhone 17 simulator)
- [ ] ST13 Gebruikers — Settings › Beheer › Gebruikers — step C
- [ ] ST14 (step B part verified: Koppelingen › Garmin-sleutel page with the remove verb; step C1 part: the Vandaag blocked card for a missing / rejected / expired key opens `settings-garmin-key`, `TodayRedesignTest` + snapshots, not walked) Garmin key — Settings › Koppelingen › Garmin-sleutel; Vandaag blocked card — steps B, C
- [ ] ST15 Over — Settings root, last group — step C
- [x] ST16 Component gallery — debug argument in the snapshot host — step A (`ComponentGallery` + `ComponentGallerySnapshotTest`, light/dark/AX5 viewed)
- [ ] SH1 Settings entry — toolbar on all five roots; ⌘, — step B (partial: the toolbar item on all five roots and the sheet verified on the simulator; ⌘, built, not pressed in a test)
- [ ] SH2 ⌘ shortcuts — `.commands` incl. ⌘N, ⌘J — step B (⌘[ stays a hidden shortcut: there is no "back" word for a menu item) (final review: only ⌘N and ⌘J are pressed in a test; ⌘1–5, ⌘R and ⌘, are built but untested → unticked)
- [x] SH3 iPad sidebar + panes — new tabs (Must); sidebar-only items (Nice) (step B partial: the new tabs and the Trainingen panes checked on the iPad Pro 11 simulator; on iPad the root title is not shown and Instellingen / `+` go into the system overflow; sidebar-only items not built) — step B (C2, ADR 0024 §4.1: the trio `+` · Coach · Instellingen is visible on all five roots of the iPad Pro 11 (portrait), as ONE toolbar item holding the three labelled buttons: separate items collapsed into "•••" one by one, also without a spacer and also on the leading side; asserted (exists, hittable, order) by `testFiveTabsWithTheToolbarTrio`; the whole `ShellSpikeUITests` and `TodayRedesignUITests` ran on the iPad; sidebar-only items (Nice) still not built)

---

## 13. Divergences from the web

The web is not changed tonight (R24); it follows in a later deliverable. Until then:

| Topic | App (this redesign) | Web today | Web follow-up |
|---|---|---|---|
| Tabs / nav | Vandaag · Eten · Week · Trainingen · Verloop | Vandaag · Week · Verloop · Trainingen · Dagboek | promote `/food`, demote `/journal` to Vandaag links; ⌘1–5 parity |
| Global actions | toolbar Coach · Instellingen · `+` on every root | per-page links | header buttons with the same three words |
| Vandaag order | plan, readouts, one prompt above the fold | D40/D54 order (three answers first) | same order; fold rule at 360 |
| Food row | Eten readout + inline Gegeten | Fits list row (D54) | readout + Gegeten |
| Weight | readout + Gewicht page | Week foot + Presteren card | Gewicht page (`/gewicht` or similar) |
| First run | Aan de slag card in the prompt slot | offer after login (week-coach §15) | may keep its offer |
| Settings | Account · Coach · Koppelingen · Gegevens · Taal · Beheer · Over | `/settings/*` pages as built | regroup; "Beheer" needs the ADR 0024 word in the web dictionaries |
| Forms in context | contextual form sheets | inline forms (food.md §6) | — (platform idiom) |
| Components | M3 engine, capsule buttons, `outline = edge` | HTML controls on v4 tokens | capsules + edge borders on the web |
| Chrome | `.inlineLarge` system titles, opaque bar | own h1 | — |
| App-only | scanner, phone calendars (ADR 0023), ⌘N/⌘J, quick actions, haptics | — | — |
| Words | ADR 0024 table is app-only | — | copy the rows the web needs (Beheer, stepper labels) |
