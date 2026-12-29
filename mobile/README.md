# OpenCoach for iPhone and iPad

Kotlin Multiplatform + Compose Multiplatform client of the OpenCoach REST API (ADR 0012). Its own Gradle build;
it shares no code with `backend/` (the REST contract is the boundary).

- `shared/`: REST client (Ktor), DTO mirrors, state holders, i18n NL/EN (ported from `frontend/lib/i18n`), formatting. No Compose.
- `ui/` (Gradle project `:mobile-ui`; a project named `ui` would clash with Compose's own `ui` klib): design v3
  (`docs/design/v3/system.md`) on the design v2 theme in `ui/.../theme/` (tokens light/dark/Increase Contrast, Archivo static fonts, Dynamic Type via UIFontMetrics,
  Reduce Motion), the component library in `ui/.../components/`, own line icons in `ui/.../icons/`, and one package per
  screen in `ui/.../screens/<name>/`. Builds the iOS framework `OpenCoachKit`.
- Fonts: `ui/fonts/make-fonts.sh` makes the static Archivo instances from the variable font (SIL OFL 1.1, `ui/fonts/OFL.txt`).
- `iosApp/`: the native SwiftUI shell (design v4 §9 P1, ADR 0012 amendment; spike verdict in
  `docs/design/v4/shell-spike.md`). It has a `TabView(.sidebarAdaptable)` with one `NavigationStack` per tab, and every
  screen is a Compose `ScreenViewController(route, arg, …)` (`ui/src/iosMain`). The stores live in the process-wide
  `AppHost`, not in a composition. `AccentColor` = ink in four variants. Redesign step B (ADR 0024, `docs/redesign.md` §6):
  tabs Vandaag · Coach · Eten · Week · Verloop (ADR 0024 §4.2: the chat is the Coach tab, every coach door selects it;
  Trainingen is the second segment of Verloop, Overzicht the first); every tab root has an `.inlineLarge` title on an opaque
  bar and the toolbar Instellingen · `+` (long press: the food methods); Dagboek, Wat werkt, a workout (`workout:<id>`),
  an insight (`insight:<id>`) and a body region (`journal` arg `body:<region>`) are native pushes; one sheet at a time
  (`ShellSheet`: settings, food add, food edit, a contextual form, opt-in); settings forms open as form sheets
  (`ShellFormRoutes()`, incl. the server address and the rep range). The domain switcher sits in the navigation bar, and
  `.commands` give ⌘1–5, ⌘N (add food), ⌘J (Dagboek), ⌘R, ⌘, (⌘[ is a hidden shortcut). `-composeChrome` starts the old Compose chrome (the P1b
  fallback the JVM snapshots render). Generated with XcodeGen (`project.yml`); universal iPhone + iPad, bundle
  `com.limitlessrange.opencoach` (until 2026-12-14 `dev.garmincoach.app`: a different app on a phone). UI tests: `OpenCoachUITests` (push, edge-swipe back, tab switch, glass bar, keyboard, commands vs sheets).
  The ⌘-chord tests live in `ShellChordUITests`: a headless simulator (no Simulator.app) drops ⌘ chords after any text entry, so run
  them with `iosApp/scripts/run-chord-tests.sh <udid> [derived-data]` (a fresh boot per test; needs `node tools/fixture-server.mjs
  --scenario accepted` on :18399). A plain run of the whole UI target is only green where the simulator keeps its hardware keyboard.
  Phone calendars (ADR 0023): `OpenCoach/DeviceCalendars.swift` is the EventKit bridge (iOS 17+ full access,
  `NSCalendarsFullAccessUsageDescription` in Info.plist + `InfoPlist.strings`); only busy start/end leave the phone, kept per server +
  user by `DeviceCalendarStore`; the page is Instellingen › Koppelingen › Agenda's.
  Step C2 (ADR 0024 §4.1): the one-sheet rules live in `OpenCoach/ShellModel.swift` (`SheetCoordinator`: a sheet shows only when no
  sheet is up or still animating away, else it waits for `onDismiss`; a command never dismisses a dirty form sheet and waits behind a
  clean one), logic-tested by `OpenCoachTests` (`UnitTests/`, scheme `ShellLogic`: `xcodebuild test -scheme ShellLogic -destination
  '<simulator>'`, seconds, no Kotlin build). On regular width the toolbar is `+` · Instellingen as ONE item holding the two
  labelled buttons (the Coach is a tab since ADR 0024 §4.2) (iPadOS 26 puts the tab bar in the bar and folds separate items into "•••"; `+`'s methods are its context menu there). Every tab-stack change that drops pages goes through one `setPath` (back, edge swipe, ⌘[, Vandaag's root switch), so leaving a
  settings page always re-reads (`SettingsClosed`); a form sheet closed after a save keeps the page's "Opgeslagen." (`FormSheetSaved`).
  Keyboard: the bottom clearance (`bottomClearance` in `Common.kt`) leaves the IME out; the root `imePadding` alone moves the content.

```bash
cd mobile && ./gradlew build                       # jvm + iosSimulatorArm64 tests (macOS, JDK 21+)
cd mobile/iosApp && xcodegen                       # generates OpenCoach.xcodeproj (not committed)
xcodebuild -project OpenCoach.xcodeproj -scheme OpenCoach -sdk iphonesimulator \
  -destination 'platform=iOS Simulator,name=iPhone 17' build
# against a stub stack (ADR 0006), e.g. -p gc-mobile on STUB_BACKEND_PORT=18381:
xcrun simctl launch <udid> com.limitlessrange.opencoach -serverUrl http://localhost:18381 -initialTab days -lang en
# -initialTab, -initialDetail and -composeChrome work in Debug builds only (`#if DEBUG` in OpenCoachApp.swift); a Release build ignores them
# debug start tabs: today|coach|food|week|days (Verloop; workouts = Verloop on its Trainingen segment)|settings;
# journal|body|insights start on Vandaag with that page pushed; gallery = component library (Compose chrome); -initialScroll <px>
# a pushed start page: -initialDetail cijfers|week|presteren|herstel|slaap|heal:<part id> (Vandaag sub-pages), journal, insights,
#   workout:<id>, day:<date>, … (`-initialTab today -initialDetail journal`); with -initialTab settings: a settings page path
# accessibility checks: xcrun simctl ui <udid> appearance dark | content_size accessibility-extra-extra-large
```

## On your own iPhone or iPad (once, about 10 minutes)

1. Backend reachable on your Wi-Fi: start it with your Mac's address allowed (ADR 0012 §3), e.g.
   `OPENCOACH_SECURITY_ALLOWEDHOSTS='localhost,127.0.0.1,[::1],<mac-ip>'` and
   `OPENCOACH_SECURITY_ALLOWEDORIGINS='http://localhost:3000,http://127.0.0.1:3000,http://<mac-ip>:3000,app://garmincoach'`.
2. `cd mobile/iosApp && xcodegen && open OpenCoach.xcodeproj`.
3. Xcode → target OpenCoach → Signing & Capabilities → Team: your Apple ID ("Personal Team"). If the bundle id is
   taken (it is: the App Store app uses it), change `com.limitlessrange.opencoach` to something of your own. From the command line (agents):
   `xcodebuild … -destination 'id=<udid>' -allowProvisioningUpdates DEVELOPMENT_TEAM=<team id>`, then
   `xcrun devicectl device install app --device <udid> <OpenCoach.app>` and
   `xcrun devicectl device process launch --device <udid> com.limitlessrange.opencoach`. `project.yml` leaves the team empty;
   the team id comes from your own signed Xcode project and is never committed.
4. Connect the iPhone/iPad (or pick it over Wi-Fi), enable Developer Mode on the device when asked, press Run.
5. First launch: allow "Local network", then Instellingen → server `http://<mac-ip>:8080`.
   With a free Apple ID the app must be re-run from Xcode every 7 days; a paid developer account lifts that.
The Garmin key is entered in the app: Instellingen > Garmin-sleutel (ADR 0021 R32, below).

## Archive and upload (TestFlight, ADR 0044 §2-3)

The build number (`CFBundleVersion`) is set at build time to 10000 + the number of commits of the checkout
(`scripts/build-number.sh`, the "Set build number" phase; the builds up to about 3000 came from the old private repo); the `5` in `OpenCoach/Info.plist` is only the fallback and
is never raised by hand again. It only goes up when you archive from a **full clone at the tip of `main`**:
- not from a branch or worktree that lacks main's newest commits (fewer commits, a lower number than the last upload);
- not from a shallow clone (a Release build refuses one; `git fetch --unshallow`);
- a new upload needs a new commit: the same commit gives the same number, which App Store Connect refuses.

Xcode → Product → Archive; in the Organizer, the build column shows the number before you upload.
The app and the notification extension get the same build number and the same version string (one source: the app's
`OpenCoach/Info.plist`; `build-number.sh` runs for both).

From the command line the upload has a check in the middle (ADR 0050 A3), because the export is where the signature that Apple gets is made:
1. `xcodebuild archive` as before (Release, your team).
2. `xcodebuild -exportArchive -archivePath <archive> -exportPath <a new folder> -exportOptionsPlist <plist>` with `destination` = `export`
   (not `upload`): the folder then holds `OpenCoach.ipa`.
3. `mobile/iosApp/scripts/check-push-signing.sh <that folder> --distribution`. Anything but "checked: all good" stops here.
4. Upload from the same archive: step 2 again into another new folder, with `destination` = `upload` as the only difference in the plist
   (build 2566 went this way). Xcode signs again for it, so step 3 checked the same archive and options, not the uploaded file itself.
   Where Transporter is installed, upload the checked `.ipa` with that instead.

Steps 2 and 4 need an unlocked Mac: behind a locked screen Xcode cannot read its account and says `No Accounts` (2026-12-25). Agents follow the skill
`testflight` (`.claude/skills/testflight/`), which has the commands and the text for the testers (`docs/testflight.md`).

## Notifications on the phone (ADR 0050 §4, issue #37)

Three parts: the app (`OpenCoach/DevicePushImpl.swift`: permission, device token, keys), the extension
`OpenCoachNotifications` (bundle id `<app id>.notifications`; Swift and CryptoKit only, no Kotlin, no network: it decrypts
the message and shows it; on any failure Apple's own text "Je hebt een nieuwe melding." stays), and `PushCore/` (the
decryption and the checks, pure Swift, compiled into both and into the ShellLogic tests).
- Keys: one P-256 key and 16 random bytes in one keychain item (service `dev.opencoach.app.push`, in the push group,
  after first unlock, this device only). The login token stays in the app's own group, which is the FIRST group in the
  app's entitlements (the default for keychain calls without a group); the extension has only the push group, so it cannot read the login.
- A tap opens the page of the `url` in the message (`shared/.../push/PushTaps.kt`; the list of urls must equal what
  `PushWords` can produce: `PushUrlsDriftTest` on the Kotlin side and `PushUrlsTests` on the Swift side fail when it does not).
- Check a signed build: `scripts/check-push-signing.sh <target> [--distribution]`, the target being the `.app`, an `.ipa`, a folder
  holding one `.ipa` (an export) or an `.xcarchive`. It runs `codesign --verify --strict` on the app and the extension and reads their
  entitlements with `codesign -d --entitlements - --xml`; it fails on a signature that does not verify, anything but exactly two groups in the
  app (its own first, then the push group), more than one group in the extension, different versions or a missing flag. With `--distribution` it
  also needs `aps-environment` = `production` and `get-task-allow` absent or false in the app and the extension: that is the build that is uploaded, so run it
  on the export, not on the archive (Xcode signs again on export and turns the push environment to production; an archive still says `development`).
  With `--allow-no-push` it accepts a build made with `OPENCOACH_PUSH=NO`.
- The two "groups" are **keychain access groups** (`<team id>.<bundle id>` and `<team id>.<bundle id>.push`), not App Groups. They need no
  registration at Apple and no capability of their own: the provisioning profile of an app already allows the groups that start with its team's id.
  What does need Apple is the Push Notifications capability on the app's App ID and the App ID of the extension
  (`<bundle id>.notifications`); Xcode's automatic signing makes both.
- **Free Apple team** (no Push Notifications capability): build with `OPENCOACH_PUSH=NO`, for example
  `xcodebuild ... OPENCOACH_PUSH=NO OPENCOACH_BUNDLE_ID=<your own id>`, or set both in Xcode's build settings. The
  entitlements files are then empty, and the app says that notifications are not in this build. `OPENCOACH_PUSH` defaults to `YES`
  (needs a paid team with the Push Notifications capability and the extension's App ID).

## Snapshots on the JVM (no simulator, no Kotlin/Native link)

```bash
cd mobile && ./gradlew :mobile-ui:snapshots --tests '*V3*'                          # design v3: every Today state, Verloop,
                                                                                    # Cijfers, spot + domain pages -> docs/design/v3/app-shots
cd mobile && ./gradlew :mobile-ui:snapshots --tests '*Today*'                       # stub fixtures from :shared
cd mobile && ./gradlew :mobile-ui:snapshots --tests '*Today*' -Dgc.server=http://localhost:18381 -Dgc.lang=en   # live stub
```

Renders the real app (shell + screen, v2 theme, the bundled Archivo fonts) with Skia to
`ui/build/snapshots/<screen>/{iphone,iphone-long,ipad,ipad-long}-{light,dark}.png` and `iphone-long-ax3.png`
(393 × 852 / 1180 × 820 pt at 2×; "long" = the whole page). A new screen gets a test next to
`ui/src/jvmTest/.../snapshot/TodaySnapshotTest.kt`: `Snapshots.render("<screen>", "<start tab>")`. The snapshot tests
are not part of `jvmTest`/`build`. Without `-Dgc.server` the data is the stub fixtures in
`shared/src/commonTest/fixtures`; `gc.server` must be a stub stack, never real data. One builder needs about 4 GB
(Gradle 2 GB, Kotlin daemon 1.5 GB, test JVM 1 GB; `gradle.properties`); the full iOS `build` is for the integrator:
`./gradlew build -Dorg.gradle.jvmargs=-Xmx6g`.

JVM vs iOS (compared on Today with the iPhone 17 / iPad simulator shots): the same font files and Skia text shaping,
so glyphs, line breaks and layout match. Differences: no status bar, safe areas, home indicator or floating tab bar (content starts at
the top edge; "clear of the tab bar" or "comes to the top" is measured in the scrolling page, never the window, and the native
clearance in `ScreenViewController` only on a simulator: retro 060, BL-310); 2× instead of 3× pixels; AX3 uses the design mock's scale table (`PlatformA11y.Ax3`), not iOS's own
UIFontMetrics values, so AX line breaks can differ slightly; times are shown in the JVM's time zone; Increase Contrast
is not a default variant (pass `PlatformA11y(increaseContrast = true)` in a Variant-specific test if needed); no
touch, so a snapshot shows the first state only (use a start tab, or `-initialScroll`, on the simulator for more).

The server address is set in the app's Settings (default `http://localhost:8080`, stored in NSUserDefaults; launch
arguments override it for the simulator). On a phone the backend must allow the LAN host (`OPENCOACH_SECURITY_ALLOWEDHOSTS`); writes carry
`Origin: app://garmincoach`, which the backend allows by default. Fixtures in `shared/src/commonTest/fixtures` are
captured from the stub backend, never from real data.

## First-run flow (ADR 0033 section 9, design D94, batch O5)

A SwiftUI full-screen cover over the shell (`iosApp/OpenCoach/OnboardingCover.swift`) hosts one Compose step each (route `onboarding`, arg =
step key: `welcome`, `garmin`, `functions`, `coach`). The shared `OnboardingStore` is the truth: it is read at start and on every foreground
(`AppForeground`), `show: true` opens the cover at the stored step, `show: false` or a non-200 never opens or closes it. Forward buttons call
`go` (writes the step, then moves); a native back calls `OnboardingMoveTo`. The pure rules (stack for a step, what a pop means, the landing)
are `OnboardingFlow` in `ShellModel.swift` with logic tests in `iosApp/UnitTests/OnboardingFlowTests.swift`. The first-sync strip
(`WeekStrip`) is in steps 2-3 and on Vandaag, fed by `FirstSyncStore`. Snapshots: `./gradlew :mobile-ui:snapshots --tests '*OnboardingSnapshot*'`.

## Login (ADR 0018)

At start the app asks `GET /api/auth/session`. `authEnabled=false` (local/stub): no login, as before. Otherwise, without
an accepted session, the login screen opens (`ui/.../screens/login`: server address, username, password;
`POST /api/auth/login` with `client: "APP"` and the device name as label). The token lives only in the iOS Keychain
(`shared/.../auth/TokenStore.ios.kt`, after first unlock, this device only; memory on the JVM), goes out as
`Authorization: Bearer` on every request, and is deleted by a `401 UNAUTHENTICATED`, by Settings > Account > Uitloggen
(`POST /api/auth/logout`, the result is ignored) and by changing the server address. State: `state/AuthStore.kt`; every
new login builds fresh stores (`AppHost`), so one user's data never shows for the next. Words: `i18n/AuthDict.kt`.

Password change required (ADR 0019 U9): `user.mustChangePassword` in the session (missing = false), or a `403
PASSWORD_CHANGE_REQUIRED` on any call, moves `AuthStore` to `AuthState.PasswordChangeRequired`. The app then shows
`MustChangeScreen` (the ADR's text and "Uitloggen", no link; the shell key is `mustchange`), makes no data calls and
never retries; logout is the only way on. Words: `AuthDict.mustChange*`, kept equal to the ADR table by `AppWordsParityTest`.

## Workout builder (ADR 0026)

The person's own workouts, made with the coach: `shared/.../api/WorkoutBuilderDto.kt` + `OpenCoachApi` (`/api/workouts/templates`,
PATCH whole steps, DELETE; `/api/coach/focus`, close), `state/WorkoutStore.kt` (`AppStores.builder`; the `focus` / `workouts` refresh
tokens re-read it), `text/BuilderText.kt` (the dose format, one string on both clients), words in `i18n/BuilderDict.kt` (kept equal to the
ADR's second §6 table by `BuilderWordsParityTest`; `-Pgc.adr26=<path>` points it at another checkout until the ADR is on this branch).
The workout page is the pushed route `workout-template:<id>` (`screens/workouts/WorkoutTemplatePage.kt`: library steps with photos and
instructions, own steps with the coach's words, Gedaan for today's planned workout of it, "Vraag de coach" = the chat composer prefilled
through `ChatStore.prefill`, the Coach tab selected). It opens from a planned workout with a `workoutId` (Vandaag, Week) and from
Settings > Coach > Workouts (`screens/settings/WorkoutPages.kt`: list, editor page `settings-workout-edit:<id>`, and the Focus group).
A fixed session's `workoutId` survives the profile save (a null one is left out of the PUT: absent keeps the link).

## Design v3 data (ADR 0014)

Vandaag, Verloop and Alle cijfers read `GET /api/status` (+ `/api/home` for the chores); the spot page reads
`GET /api/healing/{part}`. Every word is client copy in `shared/.../i18n/V3Dict.kt` (NL + EN) and
`shared/.../text/StatusText.kt` / `StatusPagesText.kt`; the backend sends codes and numbers only. Fixtures:
`adr-*.json` are the backend's contract fixtures (copied from `docs/adr/0014-fixtures/`, stub scenarios T1–T8; the
same stub day as `home.json`, `dashboard.json`, `history-*.json`); `AdrFixturesTest` decodes them strictly and checks
that every scenario reads without raw codes. They drive the shots. `status*.json` / `healing*.json` are the client's
own copy-test fixtures (`shared/fixtures-v3/make-status-fixtures.py`, synthetic, the design mock's story) and cover
the states the backend set has no scenario for (night missing, rest day). `ui/.../snapshot/TodayFoldTest` (part of `jvmTest`) guards the
fold rule; since the redesign it pins the four answers of R12 (see "Vandaag and Gewicht" below).

## Design v5 "Floodlight" colours (V5-1)

Binding: `docs/design/v5/system.md` (a delta on v4). `theme/Colors.kt` is the only file with hex values (a test scans for
`Color(0x`): four immutable `GcColors` (dark, light, dark IC, light IC), the accent fields `accent`/`onAccent`/`accentText`/
`accentTint`, `day: DayColors` (four `DayTone`) and the domain hues plus tints (incl. `food`, `weight`). `band`, `bandBg`,
`edgeBg` are gone: neutral bands are `surface2` + `edge`, a metric's "je normaal" is its `<m>Tint`. Only Volt exists;
`GcColors.withAccent(AccentColors)` is the seam V5-2 uses to swap the four accent fields (a test pins that nothing else
changes). `dayTone(step)` colours the Today hero only (`VerdictHeader`); no call is a flat, neutral hero. The iOS
`AccentColor` asset is Volt `accent-text` in four appearances.

## Design v4 "Steen en inkt" (Level 12)

Binding: `docs/design/v4/system.md` and `decisions.md` (colours superseded by v5 above). Type is in `Type.kt` (static Archivo instances incl. wdth 86/90 display cuts,
`ui/fonts/make-fonts.sh`). Today's check-in (`TodayScreen.kt` `CheckInPanel`) is always open, has one `Track` per
question, saves each tap through the existing PUTs (`TodayStore.answerEnergy/answerSpot`, one debounced re-read), and
collapses on the next visit (`TodayStore.visit`). Haptics go through `ui/.../platform/Haptics`; pull to refresh is
`CairnPullBox`. Detail pages are in `screens/today/DetailV4.kt`, with a range control on `/api/history`.

```bash
cd mobile && ./gradlew :mobile-ui:snapshots --tests '*V4*'     # -> docs/design/v4/app-shots/<page>-<393|1180>-*.png
# simulator shots against the fixture server (synthetic data only; the same one the web uses, tools/fixtures/README.md):
node tools/fixture-server.mjs --port 18399 --scenario accepted   # accepted | draft-model | draft-fallback | generating | none | coach-off | not-configured
curl 'http://127.0.0.1:18399/__set?scenario=generating&now=2026-12-01T09:00:00'   # switch scenario, pin "today" (pin a Tuesday)
xcrun simctl launch <udid> com.limitlessrange.opencoach -serverUrl http://127.0.0.1:18399 -initialTab today -initialDetail herstel
```
(Before the redesign `TodayFoldTest` pinned the three answer words; see the next section for what it pins now.)

## Vandaag and Gewicht (redesign step C1, R12–R16, `docs/redesign.md` §8.1–8.2)

Vandaag (`screens/today/TodayScreen.kt`, parts in `TodayParts.kt`): date · verdict (stair word, headline) · today's plan (a grouped
"Gepland" section: the accepted plan's workouts as collapsed `WorkoutRow`s, and the current slot's unlogged planned meal with an outline
"Gegeten" that posts it through `FoodStore.eatPlanned`; the row then becomes a `ResultLine` with "Aanpassen", which opens that entry's
editor sheet, found by its planned meal id) · Eten | Gewicht `Readout`s (stacked at AX; Eten switches to the Eten tab root, Gewicht pushes
`weight`) · ONE prompt slot: blocked Garmin key (drawn in the verdict's place, "Instellen" opens the key form sheet) → the check-in (while
open; collapsed it is one line with Wijzig, and both forms keep "Dagboek ›", which pushes `journal`; a new spot has one entry, the row "Er doet iets pijn" of the card itself (BL-265, in every state of it); "Vraag je coach" is the first row of the doors card, and at large text the card stands directly under the advice)
→ one coach proposal (+ "Nog N voorstellen" to the Week root) → the Sunday draft (pushes the week) → Aan de slag (pushes `settings-setup`;
"Niet meer tonen" dismisses). Below the fold: the because line, the answers ledger, Past / Liever niet, Bij jou gezien and the doors
(Kracht, Fitter of voorzichtig, Alle cijfers, Dagboek). On a short screen (< 620 pt between the bar and the tab bar, `DECK_FOLD`) the
deck sentence moves under the prompt slot and the readouts drop their charts. Gewicht (`WeightPage.kt`, route `weight`): the wide weight
row, Streefgewicht and the "Afvallen of aankomen" row (both open the profile form as a contextual form sheet), "De laatste 8 weken" and "Je dagdoel ›".
Backlog batch 1 (D81 §3, B17): "Er doet iets pijn" (a row of the check-in card since BL-265, also without a spot) opens the body editor as a
contextual form sheet at the region picker (shell route `spot-add`, `screens/journal/SpotAddPage.kt`, `state/SpotAddForm.kt`; the bar's
Opslaan saves the rating for today and Vandaag reads its spots again). The spot page's question is the Vandaag track: a tap saves through
`TodayStore.answerSpot`, a failure reverts with "Niet opgeslagen · Opnieuw", today's answer stays selected. Behaviour: `SpotFlowTest`.

`TodayFoldTest` renders Vandaag as the native shell hosts it and asserts that the date, the stair word, the plan's first row, both
readout values and the prompt header end 8 pt above the tab bar on the iPhone 17 (bar bottom 116, tab bar top 791 of 874, measured by
`TodayRedesignUITests.testFoldMetrics`) and the iPhone SE (measured in step C2: 74 / 584 of 667); at AX5 it pins only their order. Behaviour:
`TodayRedesignTest`; shots: `./gradlew :mobile-ui:snapshots --tests '*TodayRedesign*'` (each prompt-slot state, blocked key, AX5, dark,
iPad, SE, Gewicht); previews: `screens/today/TodayPreviews.kt`. Simulator walk: `node tools/fixture-server.mjs --port 18399 --scenario
vandaag`, then the `TodayRedesignUITests` (Gegeten → Aanpassen, Gewicht → Afvallen of aankomen, Dagboek).

Step C2 (ADR 0024 §4.1): while the check-in holds the slot its energy track must end 8 pt above the tab bar. Vandaag measures it at the top
of the page and steps up until it fits (deck sentence out → readout charts and wide gaps out → compact: readout lines out, less air above
the track); not at accessibility sizes, where only the order is pinned. `TodayFoldTest` asserts the track on the iPhone 17 and the iPhone
SE with the SE measured on an "iPhone SE (3rd generation)" simulator (bar bottom 74, floating tab bar top 584); `testFoldMetrics` asserts it
on the device. The blocked-key card says `today.noKey` under "Garmin-sleutel"; while the verdict waits for the night ("Nu ophalen", ink) the
prompt card's action is outlined (D6).

## Eten, Week, Trainingen, Verloop, Dagboek, Instellingen (redesign step C2, `docs/redesign.md` §8.3–8.11)

Eten (tab root): the day pager, the lede, Je dagdoel ›, its own ink "Eten toevoegen", slots, Garmin groups, the incomplete checkbox. The add
sheet's methods are a `GcSegmented` with the scan button at the row's end on every pane (a scan from another pane opens Zoeken). Week: the
week switch, "Koppel je agenda … Agenda's ›" (pushes Agenda's), the doors Wat de coach van je weet (coach page) and Koppelingen (Agenda's, or
the Mealie page while its preview is `week.noMealie`); the failed-Mealie line's "Koppelingen ›" opens Mealie; the weight row left the foot
(WK10); the draft bar is a `GcButtonRow`. Trainingen: Kracht row, the type filter as `GcFilterChips`, weeks as grouped lists; "alle van dit
type" on a pushed workout asks the shell for `workouts` (back to Verloop › Trainingen from the Verloop stack, a pushed list elsewhere). Dagboek: the scope as
`GcSegmented`, the bar title follows the scope. Instellingen: every group is a `GcListSection` of `GcListItem`s; destructive verbs are
`SetApartAction`s. Behaviour: `WeekRedesignTest`, `FoodRedesignTest`, `TodayRedesignTest`; previews: `screens/RedesignPreviews.kt`.

## Design pass fixes (redesign step C3, `docs/redesign/04-before-after.md` §2)

- After "Gegeten" the Eten readout shows the new totals: `FoodStore.eatPlanned` re-reads the row the readout draws (`TodayRedesignTest`
  with a stateful fixture). The fixture server (`tools/fixture-server.mjs`) and the JVM fixtures are stateless, so a walk or a shot there
  keeps the old "Nog 820 kcal" after the tap; that is the fixture, not the app.
- Accessibility sizes: a grouped `GcListSection` draws flat and a row's › (and a Plain button's ›) follows the last word, so a row's text
  has the column's full width ("Pompoensoep", "Streefgewicht" fit at AX5 on 393 pt). Skia (the text engine on iOS and the JVM) does not
  hyphenate, so `Hyphens.Auto` would do nothing. `TodayFoldTest` checks every line break of Vandaag and Gewicht at AX5. Backlog batch 1
  (D81 §4), as of #77/#87 (ADR 0048): every screen draws its text through the app's own `Text` (`ui/.../components/Text.kt`; `TextLayerLintTest`
  fails on any other file that names Material's `Text`). At accessibility sizes a word too wide for its line gets four steps (the pure
  `shared/.../text/TextFit.kt`, `TextFitTest`): a curated point of `shared/.../text/SoftHyphens.kt` with a drawn "-" (U+002D then U+00AD, so
  Skia draws the sign); one step smaller, not below the AX3 body size; a cut with a "-" at a vowel-consonant point (never at fewer than three
  letters each side); the last letter that fits. The spoken text and `onNodeWithText` still see the original. `BreakText` /
  `rememberAxBreaks` (`AxBreaks.kt`) keep the points-only step for Text built elsewhere. A trailing " ›" or " ↗" is glued to the word
  before it with a no-break space at every size (#88). Nothing stored or in a dictionary carries U+00AD or a raw U+00A0 (`InvisibleCharsLintTest`); `TodayFoldTest`
  also checks Meldingen, Verloop, Dagdoel and the add panes at AX5 at 393 and 320 pt. The label roles
  (`subhead`, `footnoteStrong`, `caption`, `button`) stop growing at AX3, so a headline is never smaller than its labels; the head
  roles (`verdict`, `lede*`, `answerWord`, `largeTitle`, `call`, `title3`) grow on past AX3 to the size of `body` (`headCap`, #82: a head is
  never smaller than the text under it; `energyHead` is `energyText`'s size, told apart by its weight) (`MaterialTypographyTest`).
- Bundle H of the P1 rulings (`docs/design/v5/p1-app-rulings.md`), the rest:
  - **Tick (#81):** the drawn tick of the check-in grows with the text beside it at an accessibility size: 0.9 x the font size, rounded, gap 8
    (`shared/.../text/TickSize.kt`, `TickSizeTest`, `TickSizeTableTest`); at normal sizes 12 with its old gap. The body map's swatch (`MapSwatchSize`) takes the
    same 0.9 rule from `TickSize`, so one table rules both.
  - **Steppers (#89):** every stepper is one adjustable control for VoiceOver (`Modifier.stepper` in `GcChoices.kt`: value spoken, `ProgressBarRangeInfo`,
    `setProgress` reads only the direction, two custom actions for Switch Control, `disabled()` while a save runs); its − and + stay tap targets and are not
    nodes of their own on the merged tree (tests that tap them use the unmerged tree). `GcStepper` puts its label above the controls at an accessibility size.
    New stepper = the modifier, and a case in `AdjustableSteppersTest`.
  - **Domain switcher (#90):** exactly one, bar or page (`shared/.../text/DomainSwitcher.kt`). Swift decides (`DomainSwitcher.inPage` in `ShellModel.swift`: a
    compact window, an accessibility size or "Grote letters en veel contrast") and tells Kotlin the same answer (`DomainSwitcherInPage`).
  - **Shell colours (#92):** `ShellBgArgb`, `ShellSurfaceArgb` and `AccentTextArgb` give the shell the page's four palettes (dark x high contrast; high contrast =
    Increase Contrast or the app's large-text switch). No hex in Swift (`ShellColorsTest` reads the Swift sources); `LaunchBackground` has the four values.
- Vandaag's two columns start at an 820 pt window (iPad portrait 834). The draft card's verb is "Deze week" / "Volgende week".
  The "Afvallen of aankomen" row (Gewicht, Dagdoel) opens the profile form at the direction control (settings path `coach/coach-edit:pace`, shell route
  `settings-coach-edit` arg `pace`); a form sheet's title wraps onto two lines instead of truncating.
- Plain buttons in a text column are flush with it (`GcButton(flush)`, `LocalPlainFlush`; off at a row's end and for a stacked pair).
  `GcSegmented(compact = true)` sizes each segment to its label (the add sheet's methods + scan, the pace choice: one row at 393 pt).
  The coach page's on/off is a `GcToggleRow(Switch)`; on asks first (opt-in). In dark mode the chosen switch segment is ink-filled.
- The Compose chrome (the JVM snapshot host, `-composeChrome`) no longer draws the settings circle or the Week's "Coach ›": the native bar
  owns them, so the chrome has no Settings entry on iPhone any more. Eten day-page shots are written only once the day store answered AND
  the loading skeleton left the scene (`FOOD_DAY_SKELETON`; a scene that never draws it is rendered again, at most three times).

## Theme and shared components (redesign step A, `docs/redesign/03-decisions.md` R17-R21)

`GcTheme` builds a full Material 3 theme from the v4 tokens (`theme/MaterialMapping.kt`): `gcColorScheme` (every slot from
`GcColors`, `outline` = `edge`, no tonal tint), `gcMaterialTypography` (all 15 slots from the SCALED `GcType` roles, so
Dynamic Type reaches Material components; display roles stop growing at AX3) and `gcMaterialShapes`. Ripple is off and the
minimum interactive size is 44 pt. The shared components (`components/Gc*.kt`) are Material 3 in the v4 skin: `GcButton`,
`GcButtonRow`, `SetApartAction`, `GcSegmented`, `GcFilterChips`, `GcToggleRow`, `GcStepper`, `GcDayPager`, `GcTextField`,
`GcSearchField`, `GcListSection`/`GcListItem`/`GcSectionHeader`, `GcLede`, `ResultLine`, `Readout`, `PromptCard`. Screens
use these, not Material directly. `ComponentGallery` shows them all.

Previews (R21): every component has a `@Preview` in `components/GcPreviews.kt` (light, dark, AX5), using the stable
`ui-tooling-preview` of Compose Multiplatform (same version as Compose, design time only). Without an IDE, the snapshot
`./gradlew :mobile-ui:snapshots --tests '*ComponentGallery*'` renders the gallery to `ui/build/snapshots/component-gallery/`
(light, dark, AX5; iPhone and iPad widths; `slices/` are screen-high cuts). Tests: `MaterialTypographyTest` (AX5),
`ColorSchemeContrastTest` (all four palettes), `ComponentSemanticsTest` (roles, states, 44 pt targets).

## Every setting in the app (ADR 0021 R32, design D52, `docs/design/v4/week-coach.md` §16)

Nothing opens the browser except Garmin's own token page (an in-app `SFSafariViewController`, `settings-garmin-key`). Each
form is a page pushed in the settings sheet (`ui/.../screens/settings/*Pages.kt`, ids in `SettingsPages.kt`, shell routes
`settings-<id>`): Garmin key, calendar feed, Mealie token, the server's Mealie address (admin), the language model, Wachtwoord
wijzigen, Gebruikers (admin) and the first-login password. The SwiftUI bar owns Annuleren / Opslaan: the page on screen registers
its form (`shared/.../state/Forms.kt`, `FormRegistry`), the shell calls `FormSave`, and a dirty form asks before it is left.
Destructive verbs ask through a native `confirmationDialog` (`NativeNav.confirm`, route `confirm`).

Secrets (Garmin key, calendar link, Mealie token, model key, a start password) live only in the form object made by the page:
secure entry (`KeyboardType.Password`), no `.password` content type (except the real password fields), never prefilled, set to ""
after every request attempt (success or failure), never in a store snapshot, route argument, log, Keychain or UserDefaults.
Request bodies print `***` for them. Tests: `shared/.../SettingsFormsTest.kt`; shots: `SettingsFormsSnapshotTest`.
Simulator fixtures: `node tools/fixture-server.mjs --scenario accepted|no-key|settings-errors` (`tools/fixtures/README.md`).
