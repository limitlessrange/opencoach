# Shell spike (Level 12, ADR 0012 amendment 2026-11-23): verdict GO

- Date 2026-11-23, mobile-l12. Time spent: about 1.5 hours.
- Simulator: iPhone 17, iOS 26.3 (`F99FF6B9…`), Xcode 27.2. Data: a local fixture server serving
  `mobile/shared/src/commonTest/fixtures` (synthetic stub captures, scenario T4 `adr-t4-morning-healing`), so no backend,
  no Docker and no real data.
- Commits: `3db2c0b` (AppHost, which stays either way), `fa7b064` (its tests), `aedfcb3` (the spike shell), then the UI
  test target and start clock (the commit that adds this file).
- What was built: SwiftUI `TabView` with `.tabViewStyle(.sidebarAdaptable)`, five `Tab`s, one `NavigationStack(path:)`
  per tab with `Route(key, arg)`, and one `ComposeUIViewController` per screen (`ScreenViewController(route, arg,
  bottomInset, onNavigate, onBack, onSettings)` in `ui/src/iosMain`). The stores sit in a process-wide Kotlin `AppHost`,
  not in a composition. `LocalNativeNav` hands Compose's `open`/`back` to SwiftUI. Settings opens as a SwiftUI sheet.
  `-composeChrome` still starts the old Compose chrome, used only for the comparison in check 5.
- The checks are XCUITests in `mobile/iosApp/UITests/ShellSpikeUITests.swift` (target `GarminCoachUITests`), run with
  `xcodebuild … test` → `** TEST SUCCEEDED **`, 3/3 passed. Shots: `app-shots/spike/`.

| # | Check (ADR 0012 amendment) | Result | Evidence |
|---|---|---|---|
| 1 | App stores move out of the Compose tree and survive tab switches | **PASS** | `AppHost` (commonMain) owns the `AppStores`. `AppHostTest` (JVM): same stores for every screen, new stores per server. `testStateSurvivesTabSwitch`: push Herstel → tab Verloop → tab Vandaag, and the Herstel page is still pushed with its data and no reload (`spike-4-verloop.png`, `spike-5-back-on-vandaag.png`). |
| 2 | Push/pop of a Compose detail screen inside a SwiftUI NavigationStack, with edge-swipe back | **PASS** | `testPushAndEdgeSwipeBack`: tapping the Herstel row (a Compose semantics node, found through XCUI accessibility) pushes a Compose page with the native glass back button (`spike-2-herstel-pushed.png`). An interactive drag from the leading edge (x 1 % → 75 %, slow, across the HRV chart) pops it back to Today (`spike-3-after-swipe-back.png`). No blank frame in the shots. A frame-by-frame recording was not made. |
| 3 | Compose scroll content under a glass tab bar, without clipping or double insets | **PASS** | `spike-1-today.png`: the answers run under the system Liquid Glass tab bar and show through it. `spike-6-today-end.png`: after scrolling to the end, the last door ("Alle cijfers en de methode") clears the bar with room left. Compose pads its own scroll content (`bottomInset` 96), and SwiftUI `.ignoresSafeArea(edges: .bottom)` leaves no second inset. |
| 4 | `-Werror`/`allWarningsAsErrors` and the iOS simulator tests stay green | **PASS** | `./gradlew :shared:iosSimulatorArm64Test :shared:jvmTest :mobile-ui:jvmTest --rerun-tasks`: 157 iOS simulator tests, 157 shared JVM tests and 6 UI JVM tests, 0 failures. The new iosMain code compiles with `allWarningsAsErrors` on. The `could not open …-cache.a` lines are ld notes about the shared konan cache, the same as before the spike. |
| 5 | Cold start ≤ current app + 150 ms on the simulator | **PASS** | Same binary, `StartClock` logs ms from process start to the first root `onAppear` plus one run-loop turn (`gc-start-ms`, unified log). Compose chrome (`-composeChrome`): 836 (first cold start), 300, 281, 426, 333, 456 → median **333 ms** without the first. Shell: 444, 337, 372, 552, 333, 345 → median **358 ms**. Difference about **+25 ms**, well inside 150. Caveat: this measures to the first SwiftUI appearance, not to the first Compose frame; the visible content at 3 s was the same in both. |

Notes for the build (P1):
- The top safe area showed white above the Compose page, because the hosting background is not `bg`. The v4 build sets
  the background of every hosted controller to `bg`.
- In the pushed page, Compose's own "‹ Vandaag" back link stands next to the native back button. v4 drops it through
  `LocalNativeNav` (D23: the switcher goes in the bar).
- `.tint(Color("AccentColor"))` with AccentColor = ink in four variants: the selected tab draws in ink, not system blue.
- Tooling: the Xcode MCP device-interaction session was denied, so the gestures ran as XCUITest. That is reproducible
  and stays in the repo.

## After the spike: the v4 build in the shell

- The XCUITests re-ran on the v4 build and still pass 3/3, with the native domain switcher, the settings sheet, and safe-area padding done by Compose.
- **Fold, measured on the real bar:** on the iPhone 17 simulator (iOS 26.3, 1206 × 2622 at 3×) the top edge of the Liquid Glass tab bar capsule is at y = 2369–2373 px, which is **789.7 pt**. `TodayFoldTest.TAB_BAR_TOP` = **788 pt** (rounded down). With the `status` fixture (two spots, inline jargon) the Slaap word "Korte nacht" ends at **728 pt** (JVM layout + 62 pt status bar), so the slack is 60 pt against a rule of ≥ 8 pt. The v4 budget assumed a bar top of 756; the real bar sits 32 pt lower, so the verdict and the inline jargon line stay as they are.
- Simulator shots (iPhone 17 portrait, iPad Air 13" M3 portrait, light and dark, fixture server): `app-shots/sim/`.
