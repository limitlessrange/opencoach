# Proposal 05: platform and accessibility (iOS shell, Compose content, WCAG 2.2 AA)

Author: platform and accessibility specialist, 2026-11-29. Input for phase 4. Brief constraints 1-8 are binding. Paths
as in 01-inventory (`Swift` = `iosApp/GarminCoach/GarminCoachApp.swift`, `SVC` = `ui/src/iosMain/.../ScreenViewController.kt`,
`ui/…` = `ui/src/commonMain/kotlin/dev/garmincoach/mobile/ui/…`). **[verify]** means the code suggests it, but only the
simulator can confirm it. Contrast ratios were computed from `theme/Colors.kt` with the WCAG 2.x formula.

## 0. What I found in the code (beyond 01-inventory)

1. **Dynamic Type works, but only through `Gc.type`.** `GcTheme` forces `Density(fontScale = 1f)` (`theme/GcTheme.kt`).
   Each role is scaled by `UIFontMetrics(forTextStyle:).scaledValue(for: 100)/100` (`theme/Accessibility.ios.kt`), which
   is re-read on `UIContentSizeCategoryDidChange`. So any text that does not come from a `Gc.type` role stays at 1×. That
   includes Material 3 defaults (`archivoTypography()` copies Material's unscaled sizes) and the hard-coded `17.sp` wordmark
   (`LoginScreen.kt:141`). **Consequence: adopting M3 `Button`/`ListItem`/`TextField` without remapping `Typography` to
   the scaled `GcType` roles breaks Dynamic Type.**
2. **Compose scroll is not a `UIScrollView`.** Native large titles therefore cannot collapse, the iOS 26 scroll-edge
   effect under the glass bars cannot track Compose content, and `.tabBarMinimizeBehavior` has nothing to observe
   **[verify]**. Don't design anything that depends on these.
3. **Hiding the back button turns off edge-swipe back.** The food steps hide it only to rename it
   (`Swift` `foodStepPage`: `navigationBarBackButtonHidden(true)` plus a hand-made `chevron.backward` Label). The settings
   forms hide it on purpose, because a form has Annuleren.
4. **There are duplicate and hand-drawn back links under the native shell.** `DayDetail.kt:119` has a private `BackLink`
   that ignores `LocalNativeNav`, so the Day page shows "‹ Verloop" **and** the native back. In-screen swaps also draw
   their own "‹": Trainingen detail (`WorkoutsScreen.kt:277`), Wat werkt evidence (`InsightsScreen.kt:94`) and the body
   zoom (`BodyPage.kt:177`). None of these get edge swipe, the VoiceOver escape gesture (two-finger Z) or a nav title.
5. **The keyboard has two strategies at once.** `ComposeUIViewController` keeps its default
   `onFocusBehavior = FocusableAboveKeyboard`, which pans the whole view. `FormPage` (`Forms.kt:111`) and `LoginScreen`
   also add `imePadding()`. Together these are a known cause of a double gap above the keyboard
   ([Kotlin Slack](https://slack-chats.kotlinlang.org/t/16018725/anyone-facing-extra-white-space-over-ime-keyboard-with-compo),
   [Slack](https://slack-chats.kotlinlang.org/t/16296072/how-do-you-prevent-compose-from-doing-stuff-when-the-keyboar)) **[verify]**.
   The chat composer has neither.
6. **Semantics are used a lot and mostly well.** There are 418 `semantics` calls, 99 `clearAndSetSemantics`,
   67 `mergeDescendants`, 51 `heading()`, 41 `liveRegion`, `selectableGroup` on `Track`, `customActions` on calendar feeds,
   and `error()` on fields. The gaps are listed in §4.

## 1. iOS conventions the redesign must follow

| Convention (HIG) | Rule for the redesign | Today (evidence) | Fix |
|---|---|---|---|
| Back and edge swipe | Every drill-down is a native push. Never draw a "‹" in Compose. Keep the native back on everything except forms | Duplicate back on Day (§0.4). In-screen swaps in Trainingen, Wat werkt and the body zoom. The food steps have a fake back (§0.3) | Push `workout`, `insight`, `body-region` as routes (the stores are already process-wide, so nothing is lost). Restore the native back on the food steps, so that edge swipe still means "cancel step" through the existing `foodPath.count` hook. Delete `BackLink`, `DomainBar` and the `ChatBar`/`SubBar` copies with the Compose chrome |
| Nav titles | Every page has a real title, short (one or two words), never a tab name on a sub-page | `today/*` pages are all titled "Vandaag". `strength`, `exercise` and `day` are empty (P17) | Use `ShellTitle(route,arg)` (it already exists for settings) for every push, falling back to `words[key]`. New titles go into the ADR 0024 table |
| Large titles at tab roots | Show the native bar at roots with **`.toolbarTitleDisplayMode(.inlineLarge)`** (iOS 17+): a large leading title that needs no scroll view, plus trailing toolbar items. Don't use `.large` (it can't collapse, §0.2) | Bar hidden at roots (`Swift` `isTabRoot`). Five different Compose headers (P18). Gear drawn in Compose (`RoundIconButton`) | Roots get title + `ToolbarItem`s (gear, and "+" if the IA has one). The Compose header keeps only the content line (date + "Bijgewerkt ↻"). The fold budget changes, so re-measure `TodayFoldTest.TAB_BAR_TOP` and the top inset **[verify]** |
| Toolbar actions | Actions go in toolbars, as SF Symbols with labels. The tab bar is for navigation only | Gear missing on Trainingen (P13); "Coach ›" is a Compose text link | Use one placement on all roots: trailing gear `gearshape`, plus the coach entry in the same spot everywhere (WCAG 3.2.6) |
| Sheets and detents | One sheet at a time. Cancel leading, Done/Save trailing. A grabber (`.presentationDragIndicator(.visible)`) when resizable. `[.medium,.large]` for short choosers, `.large` only at AX sizes (as the opt-in already does). Swipe-down on a dirty form asks | Settings and food-add are `.large` only. **Settings has `interactiveDismissDisabled(formDirty)` but no `DismissAttempt`**, so a swipe on a dirty settings form does nothing silently. Food edit asks. The food sheet → settings swap uses a 0.6 s timer (P11) | Wrap every form sheet in `DismissAttempt`. Add one sheet coordinator `enum ActiveSheet` with `onDismiss` chaining instead of the timer. Make `RepRangeSheet` (Compose-drawn, no modal trap for VoiceOver) a native `.sheet` with form bar. iPad: `.presentationSizing(.form)` for forms, `.page` for food-add |
| Action sheets / destructive | `confirmationDialog` with the verb `.destructive` and Annuleren `.cancel`, anchored to the button that opened it (popover on iPad) | Good (`confirm` route, D52) | Keep. Every new destructive verb uses it |
| Menus | Use a native `Menu` for an action with 2-6 choices (e.g. a log "+" menu, row overflow). Never rely on a long press alone | none | Put menus in the shell toolbar. Compose content gets no long-press-only actions (§4) |
| Tab bar | Five tabs at most, single-word labels, filled symbols (SwiftUI fills them in the bar), never hidden or disabled. An empty section explains itself | Five tabs, SF Symbols (`AppTab.symbol`) | Keep. If the IA adds a "+", it is a toolbar item or a `.tabViewBottomAccessory` (iOS 26), never a tab |
| iPad sidebar | `.sidebarAdaptable` (kept). Add **sidebar-only** items with `Tab(...).defaultVisibility(.hidden, for: .tabBar)` (iPadOS 18) for Settings and, if the IA wants it, Wat werkt. Group them with `TabSection`. At most two levels | No Settings in the sidebar (P13) | On iPad, Settings in the sidebar is a tab destination (the settings root page); on iPhone it stays a sheet. That is documented divergence, in the iOS idiom of Music/TV |
| iPad split | Pick layouts by width (`regular ≥ 700`, wider panes ≥ 860), never by device. iPadOS 26 windows can be any size: test ⅓ width (≈ 375 pt), ½ and full | Width-based already (`SVC` `BoxWithConstraints`) | Keep Compose list-detail inside one route. At compact width the detail is a native push (no in-screen swap) |
| Keyboard avoidance | One strategy: `configure { onFocusBehavior = OnFocusBehavior.DoNothing }` in `ScreenViewController`, then `imePadding()` on the screen's scroll container or its bottom composer only | Mixed (§0.5) | 1-line config plus `imePadding` on FormPage, Login, the chat composer, food search and the entry editor. Check that focused fields scroll into view (WCAG 2.4.11) |
| Safe areas | Content runs edge to edge under the glass. Compose pads top and horizontal by `safeDrawing` and the bottom by `LocalBottomClearance` | Correct (spike check 3). iPhone landscape is supported, so the horizontal cutout padding matters | Keep. If roots show the bar, the top inset grows. Bottom accessories (iOS 26) need their height added to the clearance **[verify]** |
| Haptics | Selection on a track/segment change, success on a commit, error on a failure, light at the pull threshold. Never on scroll or on every keystroke | `platform/Haptics` (expect/actual), around 10 sites | Keep. Native toolbar buttons get `.sensoryFeedback(.success, trigger:)` on save |
| SF Symbols | Native chrome (tabs, toolbar, menus, swipe and context actions, dialogs) uses SF Symbols only. Compose content keeps a small own set (`GcIcons`) drawn to match SF weight, and **scales the glyph with its text role** | GcIcons have fixed dp (18/22) | Icon size = base × `a11y.scale(style)`, clamped 1-2×. Don't host `UIImageView`s per icon in Compose (interop cost, a11y noise) |
| Keyboard shortcuts | `.commands { CommandMenu }` on the `WindowGroup`, so ⌘1-5, ⌘R, ⌘, and ⌘[ appear in the iPadOS 26 menu bar and the ⌘-hold overlay with names | Invisible `Button("")`s (`Swift` `shortcuts`): they work but are undiscoverable | Move them to `.commands`. The labels are existing tab and verb words |

## 2. What stays SwiftUI, what is Compose, and the platform pieces worth adding

**SwiftUI (native shell): owns what people recognise as iOS.** Auth gate, `TabView`/sidebar, one `NavigationStack` per
tab, every nav bar title and toolbar item (gear, coach entry, log "+", form Annuleren/Opslaan), every sheet and detent,
`confirmationDialog`, `Menu`, `.commands`, the model picker `List`+`.searchable`, Safari (Garmin token only), the
VisionKit scanner, and **the ADR 0023 phone calendars**: the EventKit permission (`requestFullAccessToEvents`,
`NSCalendarsFullAccessUsageDescription` in `Info.plist` plus both `InfoPlist.strings`) and the calendar pick list as a
native `List`, the same pattern as `ModelPickerPage`. The denied state becomes a blocked row with "open Settings", like the
camera-denied line. **Compose:** every pixel between the bars, the forms' fields, charts, the body map and the date
picker host.

| Piece to add | Kind | Cost | Why |
|---|---|---|---|
| `onFocusBehavior = DoNothing` + `imePadding` sites | config + 5 call sites | S | One keyboard strategy (§1) |
| `announce(text, assertive)` | `expect`/`actual`: `UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, …)`, a no-op on JVM | S (≈20 lines) | Inline results replace toasts (C11), so they must be spoken. Use it if `liveRegion` turns out not to reach VoiceOver on iOS (CMP docs do not list a mapping, [Compose iOS a11y](https://kotlinlang.org/docs/multiplatform/compose-ios-accessibility.html)) **[verify first]** |
| `PlatformA11y.voiceOverRunning` | 1 field + `UIAccessibilityVoiceOverStatusDidChangeNotification` | S | Shows the data table under drag-scrub charts by default when VoiceOver runs (§4 2.5.7) |
| `PlatformA11y.Ax5` (snapshots) | common constant from Apple's AX5 table (body 17→53, largeTitle 34→60, title1 28→58, title2 22→56, headline 53, subhead 15→49, footnote 13→44, caption1 12→43, caption2 11→40) | S | Next to the existing `Ax3`, for AX5 JVM checks (§5) |
| `IosDatePicker` time mode + intrinsic size | iosMain | S | Replaces `TimeStepper`. Today it is fixed at 176×44/56 dp, while the native picker grows with Dynamic Type, so it clips at AX3+ **[verify]** |
| `Typography` from `GcType` | common | S | Required before any M3 component is used (§0.1) |
| Shell title map, sheet coordinator, `DismissAttempt` on all form sheets, `.commands`, sidebar items | Swift | M | §1 |
| Calendars: EventKit read + push (ADR 0023) | Swift + a `SwiftCalendarSource` interface like `SwiftBarcodeScanner` | M | Already designed. Fits the existing bridge pattern |

**Not worth it now:** a native login (SwiftUI `SecureField` + `.textContentType`). Do it only if Compose AutoFill fails in
§5. Native `NavigationSplitView` per tab: two view controllers per pane, a lot of bridge work for little gain over
Compose list-detail. UIKit text input (experimental in CMP 1.11, brief rule 5).

**A future Android target (not designed now).** It would need: a Compose navigation host and chrome in place of the Swift
shell (`App.kt` is a starting point, via `NavigationSuiteScaffold`, `ModalBottomSheet`, `AlertDialog`); `androidMain`
actuals for `rememberPlatformA11y` (Android scales through `LocalDensity.fontScale` with non-linear scaling, so
`GcTheme`'s `fontScale = 1` + UIFontMetrics path must become platform-specific), `Haptics`, the date picker (M3
`DatePicker`), the barcode scanner (CameraX/ML Kit), and token storage (Keystore). What keeps that door open today: screens
never assume "the bar has Save" (`FormRegistry` is neutral), and routes stay `(key,arg)` strings. Keep both.

## 3. Dynamic Type

**Today's path (verified):** iOS content size → `UIFontMetrics` per text style (9 styles) → `PlatformA11y.scale` → `gcType()`
multiplies size **and** line height. The only caps are `score` (96) and `chart` (17). Compose `fontScale` is pinned to 1.
Bold Text maps 400→600 and 640→760 (the display cuts ignore it). `accessibilitySize` (AX1+) drives reflow at 31 sites.
Tab bar and nav bar text is native: it scales within the system caps and offers the Large Content Viewer on long press.
**Compliance bar:** WCAG 1.4.4 asks for 200 %, which is about AX2 (body 33 pt). HIG and the brief ask for AX5 (body 53 pt,
3.1×). At AX5 nothing may be cut off or overlap. Scrolling further is fine.

| Component | Rule at AX1-AX5 |
|---|---|
| All text | Only `Gc.type` roles. No `maxLines = 1` on content (today: Segmented compact, chart labels, food chrome title). No fixed `height` around text, only `heightIn(min = …)` |
| Display (verdict, lede, answer word, readout, page title) | Scale, but **cap at the AX3 size** so that the longest single Dutch compound still fits in 353 pt without breaking inside the word (`LineBreak.Heading` exists). Body text is never capped |
| Label/value rows (`KvRow`, `LabelValue`, `FitsList`, rows with a value) | Stack the value under the label. The chevron stays trailing, top-aligned |
| Segmented / `Track` | Wrap (already done). At AX3+ at most 2 segments per row, at AX5 one per row when a label is longer than ~8 characters |
| Button pairs (Doe maar / Laat staan, Neem dit plan / Gooi weg) | Stack vertically, primary first, full width. Text wraps |
| Steppers | The value goes above a −/+ pair. Every button is ≥ 44×44 |
| Stat grids / `TwoColumns` | One column at `accessibilitySize`, also on iPad |
| Charts | The plot keeps its height. Labels stay capped at 17 pt. The takeaway sentence (which scales) carries the meaning. Direct labels may not overlap: drop alternate tick labels first |
| Icons and marks | Scale with their text role (§1) |
| Text fields | Grow vertically. The server URL becomes multi-line (`maxLines = 3`). Secrets stay single-line |
| Sheets | `.large` only at AX sizes, for every medium-detent sheet |
| Body map | Stacked at AX (done). The chip list is the primary input at AX (it is the accessible path anyway) |
| Fold rule | Applies at default size only. At AX sizes only the order is checked, not the fold |

## 4. Accessibility checklist (WCAG 2.2 AA + HIG)

**Contrast (computed; text needs 4.5, large text and non-text 3.0).** Light: ink2/bg 7.20, ink3/bg 5.07, ink3/surface2
5.39, edge/surface 3.94, edge/bg 3.34, ink on surface (buttons) 18.5. Dark: ink3/surface2 5.59, edge/surface2 4.26. IC sets
≥ 7 everywhere except `hair`. Metric hues on bg: sleep 5.22, hrv 4.84, rhr 7.67, load 5.30, **bb 4.08 (light)**.
- Rule: **`hair` (1.18-1.47 normal, 2.5-3.7 IC) is decoration only.** It may never be the only boundary of a control or the
  only sign of a state. Fails today: the Dagboek `ScopeSwitch` selected segment (`JournalScreen.kt:99`), where the cues
  are a surface fill (1.09:1 vs surface2), a hair border (1.26) and ink vs ink2 text. Also the dashed vs plain `Chip`
  distinction (hair dashes). Fix: use one segmented style (the `Segmented` 0.5 dp `edge` outline, raised to 1 pt), and
  dashed chips in `edge`.
- `bb` light at 4.08: allowed as a mark or line (≥ 3), never as text. The same goes for any hue used as text on
  `bg`/`surface2`.
- New tokens from the visual proposal must come with this table recomputed for all four sets (`tokens.py` exists).

**Targets.** 44×44 pt is the floor (stricter than WCAG 2.5.8's 24 px). Exceptions found: `DagboekPage.kt:219` (36 pt wide
at AX) and `DagboekPage.kt:303` (`heightIn(min = 32.dp)` link). Enforce with the JVM test in §5.

**Focus order and keyboard.** The order follows reading order (top line → title → primary content → actions), so avoid
`zIndex`/`offset` tricks that reorder it. Sticky bars (the Week draft bar) come last in traversal, and the scroll content
must clear them so a focused item is never hidden (2.4.11). Native bar items come first because they are native. Full
Keyboard Access: every Compose control is focusable, and focus is visible without colour (the `FormTextField` heavier
edge is the pattern; apply it to rows and buttons too).

**VoiceOver in Compose (recipes for the component layer).**
| Element | Semantics |
|---|---|
| Navigating row (title, preview, chevron) | `clickable(role = Button)` + `semantics(mergeDescendants = true)`. The chevron has `contentDescription = null`. Use `clearAndSetSemantics` only when you replace the row with one full sentence |
| Section label, page title | `heading()` (VoiceOver rotor "Headings"). Exactly one page-title heading per page if the native title is absent |
| Segmented / Track | Container `selectableGroup()`, each segment `selectable(role = RadioButton)`. **Drop the container `contentDescription`**: it can become an extra stop or hide the segments **[verify]**. Put the question in the first segment's label instead. The "✓" glyph is decoration (`clearAndSetSemantics` on it; the state comes from `selected`) |
| Checkbox / switch rows | `toggleable(value, role = Checkbox/Switch)`, not a hand-set `toggleableState`. Verify it reads "on/off" **[verify]** |
| Charts | One merged description: title + takeaway (exists). Drag-scrub values (`DetailV4.kt:272`) need a non-drag path: a "show values" data table (`DataTable` pattern from WorkoutDetail), open by default when VoiceOver runs (2.5.7) |
| Body map | The figure is one labelled image. Picking happens through the region/part chips (exists). Keep that equivalence |
| Swipe or overflow actions | Every swipe action also exists as `customActions` and as a visible control (HIG: alternatives to gestures) |
| Results, errors, typing | `liveRegion` Polite for results and Assertive for blocking errors (41 sites), or `announce()` (§2) |
| Steppers | The label carries the field: "Sessies per week, minder" (the `CoachSettings.kt:736` "−"/"+" labels lack it; `Forms.kt:334` gets it right) |
| Modals | Only native sheets (VoiceOver gets a modal trap and the escape gesture). No Compose-drawn overlays |
| Scanner | Set `isGuidanceEnabled: true`, because VisionKit's spoken and visual hints help low-vision users. Search stays as the non-camera path |

**Motion.** `GcMotion.Reduced` zeroes our durations and `Spinner` goes static with a text line. Native push and sheet
transitions follow the system. M3 components animate on their own and ignore `GcMotion`, which is fine for small state
changes, but no M3 transition may slide or zoom content. No parallax and no auto-playing loops.

**Colour independence.** The design already pairs hue with shape (`MarkGlyph`, `SeverityMark`, ✓ on tracks). Rule: every
state and every series has a non-colour cue (text, shape, weight with an `edge` outline). So there is no need to watch
"Differentiate Without Color".

**3.3.7 Redundant Entry.** Server URL remembered (done). Food: amount prefilled from the last portion and recent items
first (the data is in the stores). Check-in: never asks what Garmin reported. A fixed session or profile form opens
prefilled. Login username: rely on AutoFill instead of storing it.

**3.3.8 Accessible Authentication.** Login and new-password fields set `ContentType.Username/Password/NewPassword`, and
paste is allowed everywhere (`FormTextField` doc). API keys use secure entry without a password content type (C8), paste
allowed, never prefilled. The one cognitive-test risk is password recall, which AutoFill or paste covers. **Verify that
AutoFill's key and QuickType bar actually appear on the Compose login field.** If they don't, paste still satisfies 3.3.8,
and a native SwiftUI login is the fallback (§2). Never block paste, never add a CAPTCHA, never force typing a key twice.

**3.2.6 Consistent Help.** The coach entry (the app's "help") sits in the same toolbar spot on every root.

**New strings.** Accessibility labels (domain picker label, "show values", stepper labels, sidebar Settings) are words too:
they go in the ADR 0024 table, NL + EN. Example: the domain `Picker("")` (`Swift`) has no label today.

## 5. Test plan

**Simulator (iPhone 17 + iPad Air 13", iOS/iPadOS 26.x, against `tools/fixture-server.mjs` scenarios).** Tap-test on iPad
in portrait (retro 020).
1. VoiceOver walk per root and per sheet: the first focus is the title. Order matches reading order. Every control has
   label + trait + value. Segments read "selected". Toggles read on/off. Results are announced. Two-finger Z backs out of
   pushes and sheets. Rotor headings work. Record the a11y node (ref, rect, hittable) for any failure.
2. Content size AX2 (the WCAG bar) and AX5 (`xcrun simctl ui <udid> content_size accessibility-extra-extra-extra-large`)
   on Vandaag, Eten, the food-add sheet, Week, a form and Settings: nothing cut off, rows stack, the date picker is not
   clipped, sheets are `.large`.
3. Dark, Increase Contrast and Bold Text, each with light/dark. Reduce Motion: no sliding, static spinner.
4. Keyboard: chat, food search, login and the server field. No double gap, the focused field is visible, the composer sits
   on the keyboard. iPad hardware keyboard: Full Keyboard Access tab order, ⌘ shortcuts listed in the menu bar.
5. Navigation: edge swipe on every push including the food steps. A dirty form swipe-down asks, in Settings and in food
   edit. iPad sidebar items, ⅓/½/full windows, landscape iPhone (cutout padding).
6. AutoFill on login (3.3.8). Camera denied → blocked line with Settings. Calendar permission denied → blocked row.

**JVM snapshots and tests: what they can prove.** Layout, wrapping and type at Ax3/Ax5 scales; colours in all four sets;
the presence of semantics. With `compose.uiTest` (already on the jvmTest classpath, used by `MustChangeScreenTest`),
add these to `jvmTest` (they run in `build`):
- `TargetSizeTest`: every node with a click action has bounds ≥ 44×44 pt, per root route at default and Ax5.
- `LabelsTest`: every clickable/selectable/toggleable node has a non-empty label (text or contentDescription), and every
  page has ≥ 1 heading.
- `Ax5OverflowTest`: no `Text` node reports `didOverflowWidth/Height` (via `GetTextLayoutResult`), and no line break falls
  inside a word, on each root at 393 pt with `PlatformA11y.Ax5`.
- `ContrastTest`: the token pairs in §4 for all four sets (replaces manual `tokens.py` runs for the app).
- Rewrite `TodayFoldTest` and `TabTest` for the new IA (never delete them).

**What they cannot prove:** the SwiftUI shell (snapshots render the Compose chrome, C5), the real UIFontMetrics curve (Ax3/Ax5
are tables), VoiceOver's actual reading and traits on iOS (the JVM tree is not the iOS bridge), live-region announcements,
AutoFill, keyboard insets, edge swipe, glass legibility, haptics. Those stay manual (above) plus the XCUITests in
`UITests/ShellSpikeUITests.swift`. Extend them with: edge swipe on a food step, dirty-sheet swipe asks, and the sidebar
Settings item.

## 6. Where this diverges from the web

iPad sidebar-only Settings, native menus and sheets, and `.inlineLarge` titles have no web equivalent. The web keeps its own
header. Shared and binding for both: the contrast rule on `hair`, the colour-independence rule, the stacked reflow rules
(the web at 200 % zoom), the a11y words in ADR 0024, and the consistent coach-entry placement.

Sources: [HIG Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility),
[HIG Sheets](https://developer.apple.com/design/human-interface-guidelines/sheets),
[HIG Tab bars](https://developer.apple.com/design/human-interface-guidelines/tab-bars),
[WCAG 2.2 new](https://www.w3.org/WAI/standards-guidelines/wcag/new-in-22/),
[Compose iOS accessibility](https://kotlinlang.org/docs/multiplatform/compose-ios-accessibility.html),
[Kotlin Slack: imePadding and DoNothing](https://slack-chats.kotlinlang.org/t/16018725/anyone-facing-extra-white-space-over-ime-keyboard-with-compo), 02-research §3.
