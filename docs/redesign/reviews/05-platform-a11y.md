# Review 05: platform and accessibility, on proposals 01-04

Reviewer: platform and accessibility specialist, 2026-11-29 (phase 4). Basis: my proposal 05 and the code.
**[verify]** means only the simulator can settle it.

**API baseline.** `mobile/iosApp/project.yml` sets `deploymentTarget: iOS "26.0"`, so no `#available` checks are needed
for: `Menu(primaryAction:)`, `UIApplicationShortcutItem` (iOS 15); `.toolbarTitleDisplayMode(.inlineLarge)`,
`.sensoryFeedback` (17); `Tab`, `TabSection`, `.tabPlacement(.sidebarOnly)`, `.defaultVisibility(_:for:)`,
`.presentationSizing` (18); `ToolbarSpacer`, `.tabViewBottomAccessory`, `.tabBarMinimizeBehavior` (26).

**Correction for 03 §1 F1 and §3.1.** The `DismissAttempt` proxy is gone. A dirty sheet uses `interactiveDismissDisabled`
and Annuleren asks, so "swipe = Annuleren, dirty → action sheet (exists)" is no longer true: a swipe just snaps back.
Nothing is lost, which meets the HIG intent. Asking on swipe again is nice-to-have (§6).

## 1. Proposal 01 (UX research)

Keep S1-S16, the depth budget and test task 12. **S16:** AX2 is the WCAG 1.4.4 bar (200 %), AX5 the HIG goal (may
scroll); VoiceOver order title → toolbar → first read → prompt; no Compose-drawn back or modal. **S6** is default size only.

## 2. Proposal 02 (IA)

**Toolbar trio on every root (`+`, Coach, gear): support.** The same set in the same place is WCAG 3.2.6, so take it over
03's "Coach only on Vandaag and Week". Conditions:
- **VoiceOver:** each item is a `Label(word, systemImage:)`, never a bare `Image` (reuse `food.add`, `chat.title`,
  `nav.settings`).
- **`Menu(primaryAction:)` on `+`:** whether VoiceOver reaches the menu is **[verify]**. That is acceptable only because
  every menu item also exists in content; keep that as a hard rule.
- **AX5:** bar items don't grow with Dynamic Type, but the system gives them the Large Content Viewer. They work as is.
- **Width:** three items fit next to an `.inlineLarge` "Trainingen" in 353 pt. Group as `[Coach] · [+ ⚙]` with
  `ToolbarSpacer`. Use `gearshape`, not 04's `slider.horizontal.3` (that means "filter" in iOS).

**Large titles.** Compose scrolling is not a `UIScrollView`, so a native `.large` title can never collapse and would
stay ~52 pt tall. Use `.toolbarTitleDisplayMode(.inlineLarge)`: a large leading title that needs no scroll tracking.

**iPad sidebar via `Tab(...).tabPlacement(.sidebarOnly)`.** Available. Five tabs plus four sidebar-only items, no section
header (no new word). Points to check:
1. The selection enum must include the sidebar-only values. If the window narrows to compact while one is selected, what
   SwiftUI shows is **[verify]**; fall back to `.today`.
2. The gear checks `horizontalSizeClass`: regular selects the Settings item, compact opens the sheet.
3. Leaving the Settings item must fire `SettingsClosed` (today only the sheet's `onDismiss` does, C6).
4. A sidebar Coach is a second view controller on the same `ChatStore`, which is fine.

Nice-to-have tonight: the gear on every root already fixes P13.

**"Forms pushed in any stack": reject for forms.** `AppHost.forms` (`FormRegistry`) is one slot, and the bar's Opslaan
saves whatever registered last. A form left open in Week by a tab switch, plus a second one in Eten, means two live forms
for one slot. Pushed forms also keep the tab bar up during a modal task. Use 03's contextual form sheet (one form at a
time). Non-form `settings-*` pages (coach page, Agenda's) may push anywhere.

**Native pushes (must-have):** `workout:<id>` (P15), `journal`, the Wat werkt evidence (`InsightsScreen.kt:94`) and the
body zoom (`BodyPage.kt:177`). Delete the duplicate Day back link (`DayDetail.kt:119`).

## 3. Proposal 03 (interaction)

**`activeSheet` enum: endorse, must-have.**
- One `.sheet(item:)` on `Shell`. A request that arrives while a sheet is up is presented from `onDismiss`. No timer.
- Exceptions: Safari, the scanner cover, `confirmationDialog`, permission alerts. The opt-in is a push inside the sheet.
- Keep `interactiveDismissDisabled(formDirty)` on every form sheet.
- Food-add stays `.large` for the keyboard panes (02's `.medium` is wrong there). Show the grabber only on
  `[.medium, .large]` sheets, and use `.large` only at AX sizes.

**Home Screen quick actions: nice-to-have, not tonight.**
- Needs a scene delegate via `@UIApplicationDelegateAdaptor` (`performActionFor` plus the cold-start `shortcutItem`).
- Hold the action until `Root` is `ready` (login, mustchange). Titles go in both `InfoPlist.strings` and ADR 0024.
- Fix the flow: a sheet can't be presented under a full-screen cover, so "camera over Vandaag, the sheet appears under
  it" can't work. Open the food-add sheet, then scan from it (today's path).

**⌘N: must-have, and cheap.** Move every shortcut from the invisible `Button("")`s into `.commands { CommandMenu }` with
words. They then show in the iPadOS 26 menu bar and the ⌘-hold overlay. ⌘N is free (single scene). Esc already maps to
`.cancellationAction`.

**Other points.** §3.6: whether the VoiceOver cursor follows `FocusRequester` is **[verify]**; fall back to `announce()`.
§3.7: Compose has no interactive keyboard dismiss; clear focus on the first scroll. Keep: Undo with no timeout (2.2.1),
the state matrix, validate on submit, the Track saved on tap, permission asked in context.

## 4. Proposal 04 (UI)

**M3 behind GcTheme: endorse.** `LocalRippleConfiguration provides null`, `LocalMinimumInteractiveComponentSize = 44.dp`,
capsules `heightIn(min = 44.dp)` (M3 buttons default to 40), `outline = edge`, `outlineVariant = hair`. That fixes my
`hair` finding, including the Dagboek `ScopeSwitch` once it becomes `GcSegmented(Switch)` with a 1 pt edge.

**Typography from GcType: confirmed, it closes my Dynamic Type finding for every M3 component.** M3 components read
`MaterialTheme.typography`, which then holds the scaled roles. Conditions:
- Map all 15 slots (unused ones too), and no wrapper sets `fontSize`.
- Still outside it: the `17.sp` wordmark (a logotype, fine), the `14.sp` placeholder (`GarminPages.kt:147`) and fixed-dp
  icons (scale them with their text role).
- **[verify] at AX5:** `FilterChip`/`SegmentedButton` heights must be minimums, not fixed. If they clip, use the restyled
  `Chip`/`Track`.

**Archivo in the native nav bar vs my `.inlineLarge`: keep the system font in bars (nice-to-have at most).** Liquid Glass
legibility is tuned for SF. Which `UINavigationBarAppearance` attribute `.inlineLarge` reads is undocumented
**[verify]**. A custom font needs `UIAppFonts` plus `UIFontMetrics.scaledFont`. The Compose verdict and lede below the
bar already carry the voice. If tried: Archivo 680/760 via `UIFontMetrics(forTextStyle:).scaledFont(for:)`, dropped if
`.inlineLarge` ignores it.

**Reject the native segmented `Picker` for the add methods.** Native segments never wrap ("Beschrijven" truncates at AX
sizes), and it needs a two-way bridge to `FoodAddStore`.

**Native draft bottom toolbar: nice-to-have** (`TabView` behaviour on iOS 26 **[verify]**; needs `LocalBottomClearance`).
**Keep:** the colorsets with IC variants plus the parity test, `GcStepper` (−/+ labels must name the field), `Readout`
stacking at AX, `PlatformA11y.Ax5`.

## 5. Must-have tonight (platform/a11y)

1. `Typography` from `GcType` (all slots), ripple off, 44 pt minimum, `outline = edge`, before any M3 component.
2. Native bar on roots: `.inlineLarge` title, labelled Coach · `+` · gear placed the same on every root, `ShellTitle` on
   every push (P17).
3. Native pushes replace the in-screen swaps (Trainingen detail, Wat werkt evidence, body zoom). Delete `DayDetail`'s
   `BackLink`. Restore the native back on the food steps.
4. `activeSheet` coordinator. Contextual forms are sheets, never pushes in tab stacks (`FormRegistry`).
5. Keyboard: `onFocusBehavior = DoNothing`, plus `imePadding` on FormPage, Login, chat composer, food search, entry editor.
6. `.commands` with ⌘1-5, ⌘N, ⌘R, ⌘, and ⌘[.
7. `jvmTest`: rewrite `TabTest` and `TodayFoldTest`, add `TargetSizeTest` and `LabelsTest`. Then one simulator pass:
   VoiceOver on Vandaag and the add sheet, AX5 on the four key screens, dark + Increase Contrast.

## 6. Nice-to-have (after the night)

iPad sidebar-only items, `Menu(primaryAction:)`, quick actions, Archivo bar titles, native draft toolbar; asking on swipe
for dirty sheets (once, in the coordinator); `announce()`, `voiceOverRunning`, chart data tables behind drag-scrub (2.5.7),
`Ax5OverflowTest`, `ContrastTest`; ⌘Return send, clear focus on scroll, scanner `isGuidanceEnabled`.
