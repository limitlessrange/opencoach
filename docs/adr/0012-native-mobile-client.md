# ADR 0012: Native iPhone/iPad client (Kotlin Multiplatform + Compose Multiplatform)

- Status: accepted (main as architect, 2026-11-22). User: "Can we also go to Kotlin multi platform? iOS and iPad
  apps would be nice." then "Multi platform" (option B: KMP + Compose Multiplatform, the web app stays).

## Decision
1. **Layout:** a separate Gradle build `mobile/` (own `settings.gradle.kts`, own wrapper; versions as
   `~/Developer/inkwell` uses them: Kotlin 2.4.21, Compose Multiplatform 1.12.2, Ktor 3.6.1, coroutines 1.11.0,
   serialization 1.13.0). Modules: `shared` (commonMain: REST client, DTO mirrors, state holders, i18n NL/EN,
   formatting; NO Compose), `ui` (Compose Multiplatform screens + design tokens), `iosApp` (thin Xcode shell,
   XcodeGen `project.yml`, universal iPhone + iPad). Targets: iosArm64, iosSimulatorArm64, jvm (for fast tests).
   The backend build and `core` are NOT touched by the mobile build (no shared module with the backend: the REST
   contract is the boundary, exactly as for the web frontend).
2. **Contract:** the app consumes the existing REST API (ADRs 0004-0011, section 6 of each) unchanged. DTO mirrors
   live in `shared`; unknown JSON fields are ignored, unknown codes render nothing (as the web does).
3. **Security (ADR 0002 section 6 stays in force):** the app talks to the backend directly
   (`http://<server>:8080`). Host must be an allowed host (the user's LAN address via
   `GARMINCOACH_SECURITY_ALLOWEDHOSTS`, as for the phone browser). State-changing requests carry
   `Origin: app://garmincoach`, which is added to the DEFAULT allowed origins. A web page can never send this
   origin (browsers set Origin from the page's scheme+host and never `app:`), so CSRF and DNS-rebinding protection
   are unchanged. The JSON-body rule is unchanged. ~~**The Garmin key is NOT entered in the app**: the one writer stays
   the web Settings page (ADR 0002); the app links there.~~ Amended 2026-11-29 by ADR 0021 R32: the app has the same
   settings forms as the web, incl. the Garmin key; the one WRITER is still `PUT /api/garmin/key` (ADR 0002), which
   the app calls like the web does; secrets are never stored on the device.
4. **Networking on iOS:** plain HTTP to the local network only: `NSAppTransportSecurity/NSAllowsLocalNetworking`,
   `NSLocalNetworkUsageDescription` (Dutch + English). Server address is set on first launch (default for the
   simulator `http://localhost:8080`), stored in `NSUserDefaults`. No data is cached on disk beyond what the OS
   does; no analytics, no third-party SDKs; nothing leaves the user's network.
5. **Language:** NL default, EN switch in the app's settings (same wording as `frontend/lib/i18n`, glossary
   `docs/design/glossary-nl.md`).
6. **Design:** the v2 design system from the design team (`docs/design/v2/`), not the web's Level 6 look.
7. **Verification:** `cd mobile && ./gradlew build` (jvm + iOS simulator tests), `xcodebuild` for the simulator,
   screenshots from the booted simulator against the STUB backend (`-p gc-mobile` stack); never real data in
   fixtures. Installing on a device is the user's step (Xcode, own Apple ID). `allWarningsAsErrors` stays on for
   every task: Compose MP 1.12.2's POM pulls both `org.jetbrains.androidx.*` (lifecycle 2.9.6, savedstate,
   navigationevent, compose annotation/collection-internal) and Google's KMP `androidx.*` artifacts, whose klibs share a
   unique_name; `mobile/ui/build.gradle.kts` substitutes each JetBrains duplicate with the androidx artifact Compose
   already uses (and the UI project is `:mobile-ui`, not `:ui`, for the same reason). Remove the substitution once
   Compose fixes its POM.

## Amendment 2026-11-23 (Level 12, design v4 D-shell): native SwiftUI shell, behind a spike
Design v4 (`docs/design/v4/decisions.md`, shell decision) asks for system chrome: a SwiftUI `TabView`
(`.sidebarAdaptable`) with one `NavigationStack` per tab, every screen still rendered by Compose
(`ComposeUIViewController` per screen), giving Liquid Glass bars, a real iPad sidebar, edge-swipe back and ⌘ shortcuts.
- **Allowed, behind a 1-day spike** as the first Level 12 app task, with the platform designer's five go/no-go checks
  (`docs/design/v4/debate-platform.md` (d)): (1) app stores move out of the Compose tree and survive tab switches;
  (2) push/pop of a Compose detail screen inside a SwiftUI NavigationStack with edge-swipe back; (3) Compose scroll
  content under a glass tab bar without clipping or double insets; (4) `-Werror`/`allWarningsAsErrors` and the iOS
  simulator tests stay green; (5) cold start ≤ the current app + 150 ms on the simulator.
- **All five pass** → build v4 in the shell. **Any fails** → keep Compose chrome with the v4 fallback (opaque stone
  capsule bar / Compose sidebar, no fake glass); the spike branch is dropped and the result is recorded here.
- Unchanged: the shared module, the REST contract, the origin, LAN-only HTTP, no Garmin key in the app (amended
  2026-11-29 by ADR 0021 R32: the app enters the key through the same single writer).
- **Result (2026-11-23): GO.** All five checks passed as XCUITests on the iPhone 17 simulator (iOS 26.3,
  `mobile/iosApp/UITests/ShellSpikeUITests.swift`), again on the finished v4 build; cold start median 358 ms vs 333 ms
  (+25 ms, measured to first SwiftUI appearance). Evidence: `docs/design/v4/shell-spike.md`. v4 is built in the shell.
