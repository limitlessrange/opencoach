# Redesign phase 1: inventory of the iPhone/iPad app (as built, 2026-11-29)

Scope: `mobile/` incl. the uncommitted food-log screens (F6). Read-only survey; no code changed. Paths are relative to
`mobile/` unless they start with `docs/` or `agent-os/`. Abbreviations: **Swift** = `iosApp/GarminCoach/GarminCoachApp.swift`,
**SVC** = `ui/src/iosMain/kotlin/dev/garmincoach/mobile/ui/ScreenViewController.kt`, `ui/…` = `ui/src/commonMain/kotlin/dev/garmincoach/mobile/ui/…`,
`shared/…` = `shared/src/commonMain/kotlin/dev/garmincoach/mobile/…`.

---

## 1. UI architecture as it is

### 1.1 Layers

| Layer | Where | Tech | What it owns |
|---|---|---|---|
| Native shell | Swift (782 lines), `iosApp/GarminCoach/BarcodeScanner.swift` (145) | SwiftUI, iOS 26 (`project.yml` deploymentTarget 26.0) | Auth gate, `TabView(.sidebarAdaptable)`, one `NavigationStack` per tab, every sheet, every toolbar button of a form, confirmation dialogs, the model picker list, Safari view, VisionKit scanner, ⌘ shortcuts |
| Bridge | SVC (448 lines, 33 top-level funcs; Swift calls 34 distinct `ScreenViewControllerKt.*` symbols) | Kotlin/Native exported funcs | `ScreenViewController(route,arg,…)` factory (SVC:75-156), observe/command functions (SVC:162-410), shell words/titles (SVC:387-448) |
| Screens | `ui/screens/*` (19 packages, ~16k lines) | Compose Multiplatform 1.12.2 on `foundation` | Every pixel inside the bars: all pages, all forms' fields, cards, charts |
| Design system | `ui/theme/*`, `ui/components/*`, `ui/icons/GcIcons.kt` | Compose, custom tokens ("Steen en inkt", `docs/design/v4/system.md`) | Tokens, type scale, 60+ bespoke composables |
| Compose chrome (fallback) | `ui/App.kt` (273), `ui/components/Navigation.kt` `GcScaffold` | Compose | The P1b chrome: Compose tab bar/sidebar + Settings overlay. Used by the JVM snapshots (`ui/src/jvmTest/.../snapshot/Snapshots.kt:116` renders `App(...)`) and `-composeChrome` (Swift:44-46). NOT what users see |
| State + logic | `shared/state/*` (3.6k lines), `shared/text/*` (4.7k), `shared/i18n/*` (5.8k), `shared/api/*` | KMP common, no Compose | Stores (`Loader`/`LoadState`), forms, all user-facing words and sentence building, REST client |

Nothing is Android: targets are iosArm64, iosSimulatorArm64, jvm (ADR 0012 §1).

### 1.2 Who draws what

| Element | SwiftUI | Compose |
|---|---|---|
| Tab bar / iPad sidebar | `TabView` + `Tab(..., systemImage:)` SF Symbols (Swift:21-34, 256-266) | — (Compose chrome only: `GcScaffold`) |
| Navigation bar | Hidden on tab roots (Swift:645-647, 676); inline title + back on every pushed page (Swift:677-679) | Tab roots draw their own header (date line / eyebrow / `LargeTitle`) and gear button |
| Domain switcher (Presteren/Herstel/Slaap) | Segmented `Picker` in `.principal` (Swift:681-699) | — |
| Sheets | Settings (Swift:300-350), food add (354-357, 492-525), food edit (359, 552-597), opt-in (361, 599-617), Safari (326) | Content of every sheet page |
| Form bar (Annuleren · title · Opslaan, ProgressView while saving) | `settingsFormRoutes` (Swift:216-219, 419-454), profile form (455-472), food steps (528-550), food edit (563-574), first-login (103-117) | Fields, inline errors; the page registers its form in `FormRegistry` (`shared/state/Forms.kt:124`) |
| Destructive confirm | `confirmationDialog` (Swift:328-340, 363-373, 585-595) via route `confirm` (SVC:97) | Compose chrome draws `ConfirmCard` (`ui/screens/settings/Forms.kt:304`) |
| Model picker | Native `List` + `.searchable` `ModelPickerPage` (Swift:166-213) | Duplicate `ModelPickPage` for the Compose chrome (`CoachSettings.kt:399`) |
| Barcode scanner | `DataScannerViewController` (`BarcodeScanner.swift`) behind `SwiftBarcodeScanner` (SVC:277-308) | Scan button in the search pane (`FoodAdd.kt:188`) |
| Date picker | — | `IosDatePicker` UIKit wrapper via `LocalDatePicker` (SVC:99; `ui/src/iosMain/.../IosDatePicker.kt`) |
| Pull to refresh | — | `CairnPullBox` (M3 `PullToRefreshBox`, `ui/components/V4.kt:175`) |

### 1.3 Navigation model

- **Route = `(key, arg)` strings** (`struct Route`, Swift:16-19). A Compose page calls `NativeNav.navigate(key,arg)` (`ui/Common.kt:47-55`); the shell decides (Swift:654-669):
  `settings` → opens the settings sheet with a pre-built path (`"coach/coach-model"` → `[settings-coach, settings-coach-model]`, Swift:379-384);
  `optin` / `food-add` / `food-edit` → sheets; `discard` / `confirm` → dialogs; a **tab key with empty arg switches tab** (Swift:668); everything else is **pushed in the current tab's stack**.
- **Screen factory** (SVC:102-151): `today` (arg `""|presteren|herstel|slaap|cijfers|week|heal:<part>`), `food` (arg date), `food-target`, `food-add`, `food-amount|food-recipe|food-estimate`, `food-edit`, `week`, `coach`, `days`, `day` (fallthrough → `DaysScreen`), `workouts`, `insights`, `journal`, `settings`, `settings-<page>` (`ui/screens/settings/SettingsPages.kt:40-58`), `settings-coach-edit`, `settings-coach-fixed`, `optin`, `login`, `checking`, `mustchange`, `strength`, `strength-exercise`, `exercise`.
- **Each route is a new `ComposeUIViewController`** with its own `GcTheme`, `BoxWithConstraints` (regular ≥ 700 pt), and CompositionLocals (SVC:81-101). `.ignoresSafeArea()` + Compose pads top/horizontal by the safe area and the bottom by `LocalBottomClearance` (SVC:88-101, Swift:674-675).
- **Sub-navigation inside one Compose screen still exists**: Today's `TodaySub` (`ui/screens/today/TodayScreen.kt:123-158`) is pushed natively under the shell (`open` → `nav.navigate("today", key)`, :195), but Trainingen's phone detail replaces the list inside the same screen (`WorkoutsScreen.kt:116-118`), Dagboek switches journal/body with a scope control (`JournalScreen.kt:65-75`), the coach page swaps read/edit/opt-in internally under the Compose chrome (`CoachSettings.kt:204-216`).
- **Launch** always lands on Vandaag (Swift:222; `initialTab` is a debug launch argument). Auth gate: `Root` switches `checking | login | mustchange | ready` from `ObserveAuth` (Swift:58-88, SVC:170-181); `Shell()` is rebuilt after every login.
- **Keyboard (iPad)**: ⌘1-5 tabs, ⌘R fetch, ⌘, settings, ⌘[ back (Swift:621-632).

### 1.4 Where state lives

| State | Owner | Lifetime |
|---|---|---|
| All data + mutations | `AppStores` (`shared/state/Stores.kt:260-296`: plan, coach, food, foodAdd, chat, today, days, workouts, insights, journal, sync, garmin, admin, strength, body) | Per server URL + login generation (`ui/AppHost.kt:55-64`); process-wide `iosHost` (`ui/src/iosMain/.../MainViewController.kt`) |
| Session, server, language | `AuthStore`, `AppSettings` (NSUserDefaults; token in Keychain) | Process |
| Form on screen (for bar Save/Cancel) | `AppHost.forms: FormRegistry` (`ui/AppHost.kt:45`) | While the page is up |
| Pending destructive action | `AppHost.pendingConfirm` (`ui/AppHost.kt:48`) | One dialog |
| Nav paths, sheet flags, words snapshot | Swift `@State` in `Shell` (Swift:221-253) | View lifetime |
| Some screen state | Compose `remember`: `DagboekStore`, `BodyStore` (`JournalScreen.kt:62-63`), `WorkoutPager` (`WorkoutsScreen.kt:79`), `DaysBrowser` (`DaysScreen.kt:27`) | Lost when that view controller is recreated (contrary to D19 "stores out of the composition") |
| Lifecycle hooks the shell drives | `TodayAppeared` (check-in collapse D5), `WeekVisible` (3 s draft polling), `AppForeground`, `FoodRowAppeared`, `FoodAddClosed`, `SettingsClosed` (reloads coach/plan/chat) | SVC:184-208, 327-381; called from Swift:269, 296-299, 300-305, 352-356 |

### 1.5 States (shared pattern)

`Loader<T>` → `LoadState.Loading | Data(value, refreshing) | Error(ApiException)` (`shared/state/State.kt:14-59`). Generic rendering: `Loaded()` = static skeleton (`SkeletonPanels`) or `ErrorState` with retry (`ui/Common.kt:84-91`). Offline = `ApiException.Kind.NETWORK` → "unreachable" sentence + Opnieuw; **no on-disk cache** (ADR 0012 §4), stale data stays on screen during a refresh only. Results are inline lines, never toasts (system §4).

---

## 2. Feature list

Taps = from a cold launch on Vandaag, counting taps only (scrolling noted as "↓"). "Sheet" = Settings sheet opened with the gear (Vandaag top line, `TodayScreen.kt:333`).

### 2.1 Auth and first run

| Feature | Where | Store / API | Taps | States |
|---|---|---|---|---|
| Session check | `checking` (`LoginScreen.kt:236` `CheckingScreen`) | `AuthStore` / `GET /api/auth/session` | 0 | spinner after 250 ms |
| Login (server, user, password) | `login` (`LoginScreen.kt:79`) | `POST /api/auth/login` | 0 (form) | inline error line |
| First-login password | `MustChangeView` (Swift:92-128) + `FirstLoginScreen` (`AccountPages.kt:119`) | `PasswordForm` / `PUT /api/auth/password` | 0 (forced) | saving, field errors; only exit = Uitloggen |
| First-time setup "Aan de slag" | Sheet › Week en coach › Aan de slag (`CoachSettings.kt:133-137, 472-512`) | `CoachStore.setup` / `GET /api/setup`, `POST /api/setup/dismiss` | 2 | row only while a step is open; **never shown automatically after login** |

### 2.2 Vandaag tab (root `today`)

| Feature | Where | Store / API | Taps | States |
|---|---|---|---|---|
| Date + "Bijgewerkt 07:12 ↻" (sync status + refresh) | top line (`TodayScreen.kt:329-336`) | `TodayStore.fetchNow` / `POST /api/sync` | 0 / 1 | fetching; pull to refresh too |
| Verdict (stair word, headline + deck, because) | `VerdictHeader` (:339) | `GET /api/status` | 0 | pending night: "Advies volgt" + Nu ophalen (ink); learning |
| Answers: Presteren, Herstel (+ spot rows), Slaap & stress, week row "Je wordt fitter" | `AnswersPhone` (:445), `WeekRowPhone` (:474), `SpotRows` (:516); wide `Ledger` (:584) | status | 0 | fold rule: all three words above the tab bar (`TodayFoldTest`) |
| Fits list: Past / Liever niet | `FitsList` (`components/V3.kt:405`) | status | 0 (↓) | hidden while pending |
| Gepland row (today's planned workout) | `PlannedRow` (`plan/TodayPlan.kt:41`) | `PlanStore.thisWeek` / `GET /api/week` | 0 (↓); tap → **switches to Week tab** | absent without an accepted plan |
| Eten row (kcal left, protein to go) | `FoodRow` (`food/FoodRow.kt:32`) | `FoodStore` row / `GET /api/food` | 0 (↓); 1 → Eten | always present ("Nog niets vandaag") |
| Check-in "Even checken": energy (5-step track), spot follow-ups, moment line | `CheckInPanel` (:647-775) | `TodayStore.answerEnergy/answerSpot` / `PUT /api/checkin/today`, `PUT /api/body/today/{part}/follow-up` | 1 per answer (↓) | saved / failed + retry; collapses on next visit (D5); moment row → **Dagboek tab** (:766) |
| Proposal cards (today/tomorrow, max 2) | `TodayProposals` (`TodayPlan.kt:63`) | `PlanStore.acceptProposal/keepProposal` / `POST /api/coach/proposals/{id}/accept|dismiss` | 1 (Doe maar / Laat staan) | result line; "Nog N voorstellen ›" → Week |
| Bij jou gezien (effect card) + doors | `SeenForYou` (:843), `DoorList` (:254-259) | status, `GET /api/insights` | 1 (↓) | doors: draft waiting ›, Kracht (when advice open) ›, Wat werkt ›, Alle cijfers › |
| Domain pages Presteren / Herstel / Slaap | push `today/presteren…` (`DetailV4.kt:84`) | `GET /api/history?days=` | 1; switch +1 | range 7 d/4 w/3 m/1 j; Presteren has the **weight card** (`DetailV4.kt:185`) |
| Alle cijfers en de methode | push `today/cijfers` (`Pages.kt:97`) | `GET /api/dashboard` | 1 (Gereedheid › or door) | |
| Fitter of voorzichtig (weekly verdict) | push `today/week` (`WeekPage.kt:82`) | status | 1 | error page (`WeekPage.kt:69`) |
| Spot page (sore/stiff part) | push `today/heal:<part>` (`SpotPage.kt:70`) | `GET /api/healing/{part}` | 1 | |
| Wat helpt + exercise (Gedaan) | `WhatHelpsSection`, push `exercise` (`coach/Coach.kt:93, 221`) | `BodyCoachStore` / `/api/body/suggestions/{part}`, `/api/exercises/{id}` | 2; Gedaan 3 | photos |
| Wat werkt (insights) | push `insights` (`InsightsScreen.kt:64`) | `InsightsStore` / `GET /api/insights` | 1 (↓) | empty "nog niet genoeg" |

### 2.3 Eten (pushed from Vandaag; ADR 0022)

| Feature | Where | Store / API | Taps | States |
|---|---|---|---|---|
| Day page: lede, meter, macro line, slot sections, Garmin items, incomplete checkbox, OFF attribution | push `food[:date]` (`FoodDay.kt:83-227`) | `FoodStore.day` / `GET /api/food?date=` | 1 | skeleton; NETWORK error; `food.loadError`; Garmin as intake source; wide ≥ 940: add flow docked (`FoodDay.kt:110-128`) |
| Other day | ‹ › stepper (`FoodDay.kt:132-153`) | same | 2 | next hidden on today |
| Add flow sheet (Gepland / Zoeken / Beschrijven / Snel) | "Eten toevoegen" `InkButton` (`FoodDay.kt:206`) → sheet `food-add` (Swift:492-525; `FoodAdd.kt:77-115`) | `FoodAddStore` | 2 | sheet stays open after an add; result line |
| Eat planned meal | Gepland pane (`FoodAdd.kt:117-175`) | `POST /api/food/entries` (PLANNED) | 3 | default pane when the day has planned meals (`shared/state/FoodStores.kt:366-373`); no kcal → routed to Snel |
| Search Open Food Facts + recent + Mealie recipes | Zoeken pane (`FoodAdd.kt:176-270`) | `GET /api/food/products?q=`, `/recent`, `/recipes` | 3-4 + type + pick → amount step (pushed `food-amount`/`food-recipe`) + commit = 5-6 | rate limit, source unavailable, empty |
| Barcode scan | scan button (`FoodAdd.kt:188`) → VisionKit | `GET /api/food/products/barcode/{code}` | 3-4, + commit = 5 | camera denied → settings link; not found |
| Describe (LLM estimate) + confirm | Beschrijven pane (`FoodAdd.kt:271-322`) → `food-estimate` step (`FoodAdd.kt:458-535`) | `POST /api/food/estimate` then one POST per item | 3 + type + Schat in + Toevoegen = 5 | coach off → opt-in sheet over the sheet; no model → closes sheet, opens Settings after 0.6 s (Swift:481-490) |
| Quick kcal | Snel pane (`FoodAdd.kt:324-347`) | POST (QUICK) | 3 + fields + slot + commit | field errors (`INVALID_NUTRITION.field`) |
| Edit / delete entry | tap entry → sheet `food-edit` (Swift:552-597; `EntryEditor.kt:56`) | `PATCH`/`DELETE /api/food/entries/{id}` | 2; save 3; delete 4 (+confirm) | dirty guard, swipe-down asks |
| Hide Garmin item | Garmin group (`FoodDay.kt:342-415`) | `PATCH … {hidden}` | 2 | |
| Incomplete day | `CheckRow` (`FoodDay.kt:213-220`) | `PUT /api/food/days/{date}` | 2 | failed + retry |
| Dagdoel (target page: ledger, learn, pace door, 8-week chart) | push `food-target` (`FoodTarget.kt:75`) | `GET /api/food`, `/api/food/target/history?weeks=8` | 2 | source NONE / floor applied |
| Change pace | Dagdoel › Tempo → Settings sheet at the profile form (SVC:106) | `PUT /api/coach/profile` (`weightPaceKgPerWeek`) | 3 (+ save) | crosses into Settings |

### 2.4 Week tab (root `week`; ADR 0021)

| Feature | Where | Store / API | Taps | States |
|---|---|---|---|---|
| Eyebrow, Coach ›, gear | `PlanScreen.kt:168-173` | | 1 | |
| Lede (plan focus) | `Lede` (:262) | `GET /api/week` | 1 | generating ("De coach maakt je week…", 3 s polling while visible), failed + retry, none |
| Make / remake plan | `PillButton week.make` (:178), `TextVerb week.remake` (:219, :226) | `POST /api/week/draft` | 2 | 409 DRAFT_EXISTS, PAST_WEEK line |
| Deze week / Volgende week | `Segmented` (:186) | `PlanStore.select` | 2 | "Volgende week staat klaar ›" row |
| Days: day strip (busy), workouts (intensity, time, why, status), meals | `Phone`/`Ledger` (:324-499), `WorkoutRow`/`DayStrip` (`PlanParts.kt:163, 86`) | week | 1 (↓) | past days collapsed (phone); no plan + no calendar → no day list (D49) |
| Mark workout Gedaan / Overgeslagen | disclosure ⌄ → `StatusTrack` (`PlanParts.kt:210`) | `PATCH /api/week/workouts/{id}` | 3 | |
| Open the matched activity | workout row → **switches to Trainingen tab** with the detail (SVC:117) | `WorkoutsStore.open` | 3 | |
| Draft decision bar: Neem dit plan / Gooi weg | `DraftBar` (:526-550), sticky bottom | `POST /api/week/plans/{id}/accept|discard` | 2; discard 3 (native dialog) | accepted line; Mealie sync line + retry (`MealieLine` :281) |
| Proposal cards | `ProposalCard` (`PlanParts.kt:239`) | as 2.2 | 2 | |
| Weight row (latest, 7-day avg, trend, mini) | `WeightRow` (`plan/WeightRow.kt:49`) at the page foot (:215, :223) | `PlanStore.weight` / `GET /api/weight` | 1 (↓↓) | empty → em dash |
| Doors: Coachprofiel ›, Koppelingen › | `Doors` (:501-522) → open the **Settings sheet** | | 2 | "Geen agenda gekoppeld · Koppelingen ›" line (:204-209) |
| Coach chat (transcript, composer, proposals inline, intake) | push `coach` (`CoachChatScreen.kt:72`) from Week eyebrow or a proposal card's "Bespreek…" (in Today's stack) | `ChatStore` / `GET/POST /api/coach/messages` | 2 (or 1 from a Today card) | typing, failed + Opnieuw, daily limit, coach off (opt-in button), not configured (→ Settings Taalmodel) |
| Coach opt-in (consent) | sheet `optin` (Swift:599-617; `CoachSettings.kt:163`) | `CoachStore.setEnabled` / `PUT /api/coach/profile` | chat: 3-4; settings: 3-4 | stays open on failure |
| Kracht door | Week → `strength` push | | 2 | |

### 2.5 Verloop tab (root `days`)

| Feature | Where | Store / API | Taps |
|---|---|---|---|
| Lede, "Jij nu, en 4 weken geleden" slope rows, Per week (with fitter word), Per dag | `VerloopScreen.kt:87` | `GET /api/status`, `/api/history?days=7` | 1 |
| Day details (readiness receipt, explained chart, 14 nights, sleep, so far) | push `day` (`DaysScreen.kt:25`, `DayDetail.kt:77`); iPad: 320 pt list + detail inside the pushed page | `DaysBrowser` / `GET /api/dashboard?date=` | 2; prev/next 3 |
| Wat werkt door | end of page (`VerloopScreen.kt:129-130`) | | 2 (↓) |

### 2.6 Trainingen tab (root `workouts`)

| Feature | Where | Store / API | Taps |
|---|---|---|---|
| List grouped by week, paging, filter by type | `WorkoutsScreen.kt:77-260` | `WorkoutPager` / `GET /api/workouts` | 1 |
| Workout detail (recap, stats, route, HR + zones, mornings after, comparison) | iPhone: replaces the list in the same screen with a Compose "‹ Trainingen" (:116-118, :275-279); iPad: list + detail | `WorkoutsStore.detail` / `GET /api/workouts/{id}` | 2 |
| Kracht (advice Gedaan/Negeren, exercises) | Strength door → push `strength` (`StrengthScreen.kt:55`) | `StrengthStore` / `/api/strength…` | 2 |
| Kracht exercise (charts, sessions, rep-range) | push `strength-exercise` (`StrengthExerciseScreen.kt:79`); rep range = **Compose-drawn sheet** (:287-310) | `PUT/DELETE /api/strength/exercises/{key}/settings` | 3; edit 4 |
| Voor je lichaam (open spots) | `BodyForYouSection` (`coach/Coach.kt:287`) → spot page pushed as `today/heal:` in the Trainingen stack (SVC:140) | | 3 |

### 2.7 Dagboek tab (root `journal`)

| Feature | Where | Store / API | Taps |
|---|---|---|---|
| Journal: Vandaag/Gisteren, open moments (label/dismiss), 13 items in 3 groups, Hoe vaak, note | `DagboekPage.kt:78` | `JournalStore`, `DagboekStore` / `GET/PUT/DELETE /api/journal…` | 1; log 2 |
| Lichaam (body map, add spot: region → part → kind → severity, follow-ups, marked spots, patterns) | scope control → `BodyPage.kt` | `BodyStore` / `PUT/DELETE /api/body/today/{part}` | 2; add spot 5-7 |
| "Alle patronen" / frequency rows → Wat werkt | `BodyPage.kt:311`, `DagboekPage.kt:303` | | 3 |

### 2.8 Settings sheet (gear on Vandaag, Week, Verloop, Dagboek, Wat werkt; ⌘,)

Root groups in order (`SettingsScreen.kt:134-141`): Taal · Gegevens · Week en coach · Server · Account · Garmin-sleutel · Over · Sleutel verwijderen.

| Feature | Route | Store / API | Taps |
|---|---|---|---|
| Language NL/EN | root `Segmented` (:169-178) | `AppSettings.setLang` | 2 |
| Last fetched + Nu ophalen | root (:273-312) | `SyncStore` / `GET /api/sync/status`, `POST /api/sync` | 1 to see, 2 |
| Server address (inline edit with its own Annuleren/Opslaan) | root (:181-250) | `AppSettings.setServerUrl` → re-auth | 2 + save |
| Coach on/off, Taalmodel status, profile read, model unlink | `settings-coach` (`CoachSettings.kt:192-258`) | `CoachStore` / `/api/integrations`, `/api/coach/connection`, `/api/coach/profile` | 2 |
| Coach profile form (goal, weight goal + date, pace, sessions/week, times, buffer, meal slots, dislikes, notes, fixed sessions) | `settings-coach-edit`, `settings-coach-fixed` (`CoachSettings.kt:556-693, 744`) | `PUT /api/coach/profile` | 3; fixed session 4 |
| Taalmodel form (Soort presets, Adres, API-sleutel, Model picker) | `settings-coach-model` (`CoachSettings.kt:290`) → native list `settings-coach-model-pick` (Swift:166-213) | `ModelForm` / `PUT /api/coach/connection`, `POST …/models` | 3; pick 4-5; save 5-6 |
| Koppelingen: calendar feeds (list, remove), Mealie status, unlink | `settings-links` (`LinksPages.kt:66`) | `/api/integrations` | 2 |
| Add ICS calendar | `settings-links-feed` (`LinksPages.kt:171`) | `POST /api/integrations/calendar/feeds` | 3 |
| Mealie connect / replace token | `settings-links-mealie` (`LinksPages.kt:192`) | `PUT /api/integrations/mealie` | 3 |
| Mealie server address (ADMIN) | `settings-mealie-server` (`LinksPages.kt:215`) | `PUT /api/admin/mealie` | 3 |
| Device calendars (EventKit, ADR 0023) | — **not built** (no EventKit code, no `NSCalendarsFullAccessUsageDescription` in `Info.plist`) | `PUT /api/integrations/calendar/devices/{installId}` (contract, ADR 0023 §5) | — |
| Account: Ingelogd als, Wachtwoord wijzigen, Uitloggen, Overal uitloggen | `AccountGroup` (`AccountPages.kt:60`), `settings-password` (:94) | `AuthStore` / `/api/auth/*` | 2; change 2 + save |
| Gebruikers (ADMIN): list, add, user page, disable, reset password, delete | `settings-users`, `-users-add`, `-user:<id>`, `-user-password:<id>` (`AccountPages.kt:139-291`) | `AdminStore` / `/api/admin/users*` | 2; add 3; user 3; reset 4; delete 4 + confirm |
| Garmin key: state, replace (form + Garmin's page in Safari), remove | `GarminGroup` (`GarminPages.kt:60`), `settings-garmin-key` (:107), `GarminRemove` (:96) | `GarminStore` / `GET /api/garmin/connection`, `PUT/DELETE /api/garmin/key` | 2; save 3; remove 2 + confirm |
| Over (font licence, privacy) | root (:331-341) | — | 1 (↓) |
| Component gallery (debug) | `-initialTab gallery`, Compose chrome only (`App.kt:150, 218`) | — | n/a |

---

## 3. Usage frequency estimate

No analytics exist. Basis: the product goal moved from "explain my Garmin data" (`agent-os/product/mission.md`) to a coach for weight, meals, workouts, how-you-feel and calendar. User's words: "I have a lot of problems getting grip on my weight, meals and activities. I need help. … Check how im feeling. Integrate my calendar … I really need the garmin coach to be a coach." (`agent-os/specs/2026-11-29-1032-week-planner-coach/shape.md:4-7`); "MyFitnessPal became paid" (ADR 0022 Context); "The goal of this app has drastically changed. So the way the user uses the app has changed." (`agent-os/product/roadmap.md`, "Next after slice 2"). Design reasoning in D33 ("a plan is opened every day"; Wat werkt "is the slowest surface") and D53 ("you log during the day and check the number in the morning").

| Frequency | Features | Reasoning |
|---|---|---|
| **Several times a day** | Food add (all methods; barcode, planned meal, recent), Eten row "kcal left" | MyFitnessPal replacement: every meal/snack; D56 says the sheet stays open because "breakfast is three items" |
| **Daily (morning)** | Open Vandaag; check-in energy + spot follow-ups; today's plan (Gepland); proposal decision; refresh/sync status | Check-in "10 seconds" (mission); proposals triggered after check-in (T3) |
| **Daily (glance)** | Weight trend (weigh-in daily on a Garmin scale, ADR 0021 §7); Eten day page; mark workout done (auto-matched, manual rarely) | Weight is the user's stated problem, yet it is not on Vandaag (§5) |
| **Per workout (3-5×/week)** | Workout detail, mornings after; Kracht advice Gedaan (strength days) | ADR 0007 / 0015 per session |
| **Weekly** | Week draft review + accept (Sunday 18:00 draft, ADR 0021 §3.4); next week; coach chat (a few turns); Dagdoel + history; Fitter of voorzichtig; Wat werkt; Verloop | Plan cycle is weekly; D33 calls Wat werkt weekly |
| **Episodic** | Spot page / exercises (while sore), body map add, journal items (sauna, alcohol, massage), day details, domain pages, Alle cijfers | Event-driven |
| **Setup-once** | Server, login, first-login password, Garmin key, Taalmodel + picker, coach opt-in, intake/profile, Mealie token, calendars (ICS / device), language, Aan de slag | R15.4/R16.6 list them as setup steps |
| **Rare** | Profile edits (goal, pace), key rotation (key expiry shown), password change, logout, Overal uitloggen, admin users / Mealie server, Nu ophalen (sync is scheduled), Over | Admin is invite-only (ADR 0018/0019) |

---

## 4. Jobs-to-be-done and main flows

| # | Job (when … I want … so I can …) | Features today |
|---|---|---|
| J1 | Each morning, tell me how I am and what to do today | Verdict, answers, Gepland, proposals, check-in |
| J2 | Through the day, log what I eat with minimal effort and see what's left | Eten row, add sheet (planned/search/barcode/describe/quick), day page |
| J3 | Plan my week around my calendar, fixed sessions and meals | Week tab, draft/accept, Mealie meals, calendars, coach profile |
| J4 | Tell the coach how I feel and get the plan adjusted | Check-in, spots, proposals, chat |
| J5 | See whether I'm on track for my weight goal | Weight row (Week foot, Presteren card), Dagdoel + 8-week chart, profile weight goal |
| J6 | Understand how my body responds and what works for me | Trainingen detail, Wat werkt, Verloop, domain pages, Fitter of voorzichtig, Dagboek effects |
| J7 | Look after a sore spot and keep strength progressing safely | Spot page, Wat helpt/exercises, body map, Kracht |
| J8 | Set it up once and keep connections healthy | Settings sheet, Aan de slag, Garmin key, Taalmodel, Mealie, calendars, admin |

Main flows as built (iPhone):

| Flow | Steps (taps) | Crosses |
|---|---|---|
| F1 Morning (J1, J4) | Launch → read verdict (0) → ↓ check-in energy (1) → spot follow-ups (1 each) → ↓↓ proposal "Doe maar" (1) → ↑ Gepland row (1) → **jumps to Week tab** | Today → Week tab |
| F2 Log a meal (J2) | Launch → ↓ Eten row (1) → "Eten toevoegen" (2) → [Zoeken (3)] → scan (3-4) → camera → amount step → Toevoegen (5) → Klaar (6) → back to Vandaag (7) | Today stack + sheet |
| F3 Ate the planned dinner (J2, J3) | Eten (1) → Toevoegen (2) → Gepland row "Gegeten" (3) → Klaar (4) | — |
| F4 Sunday plan (J3) | Week tab (1) → read draft days (↓) → Neem dit plan (2); or Vandaag door "Je weekvoorstel staat klaar ›" (1, ↓↓) → Week (2) → accept (3) | Today → Week tab |
| F5 Ask the coach (J4) | Week (1) → Coach › (2) → type → send; off → "Coach aanzetten" → opt-in sheet → answers → Zet aan; not configured → "Taalmodel koppelen" → Settings sheet at the form | Week → Settings sheet |
| F6 Weight check (J5) | Week (1) → ↓↓ to the page foot; or Vandaag → Presteren (1) → ↓↓ weight card; target: Eten (1) → Je dagdoel (2) | 3 places, none on Vandaag |
| F7 After a workout (J6) | Trainingen (1) → workout (2, in-screen swap, Compose back) → "alle van dit type" (3) | — |
| F8 Sore knee (J7) | Vandaag spot row (1) → spot page → exercise (2) → Gedaan (3); new spot: Dagboek (1) → Lichaam (2) → Plek toevoegen → region → part → kind → severity (≈7) | Today vs Dagboek |
| F9 First run (J8) | Login → (first-login password) → Vandaag with no guidance → gear (1) → Garmin-sleutel (2) → paste → Opslaan (3) → Week en coach › Aan de slag (2) → each step | All in the sheet |

---

## 5. Problems (evidence)

### 5.1 IA still reflects the Garmin dashboard

| # | Problem | Evidence |
|---|---|---|
| P1 | Vandaag leads with Garmin readiness (verdict + three domain answers); the coach's daily items (Gepland, Eten, proposals) sit below the answers, and the check-in sits between Eten and the proposals. The fold is test-pinned to the three Garmin answer words. | Order in `TodayScreen.kt:302-320`; `TodayFoldTest.kt:25-40`; D40/D54 "the fold does not move" (`docs/design/v4/decisions.md:505, 743`) |
| P2 | Weight, the user's stated problem, is not on Vandaag; it lives at the foot of Week and as a card on the Presteren detail page. | `PlanScreen.kt:215, 223`; `DetailV4.kt:185` |
| P3 | Three of five tabs are retrospective Garmin views (Verloop, Trainingen, Dagboek-as-analysis); food has no tab and is two levels deep for the most frequent action of the day. | Tabs `Swift:23`, `App.kt:62-64`; D53 rejected a tab only because of the 5-tab limit |
| P4 | "Wat werkt" is reachable from 5 places (Vandaag door, Bij jou gezien card, Verloop end, Dagboek frequency rows, Lichaam "Alle patronen"). | `TodayScreen.kt:258, 852`; `VerloopScreen.kt:129-130`; `DagboekPage.kt:303`; `BodyPage.kt:311` |
| P5 | "How you feel" is split: energy + follow-ups on Vandaag, body map + journal on Dagboek (behind a scope control), spot pages pushed from Vandaag/Kracht. | `CheckInPanel` `TodayScreen.kt:647`; `JournalScreen.kt:65-75` |
| P6 | Coach configuration (goals, weight goal, pace, sessions, meal slots) is "Settings" (sheet › Week en coach › Coach › Wijzigen = 3-4 taps), yet it is the core of the product; Week and Dagdoel reach it by opening the Settings sheet. | `CoachSettings.kt:236-238`; `PlanScreen.kt:514-516`; SVC:106 |
| P7 | Setup content on a daily surface: Week shows "Koppelingen ›" and "Coachprofiel ›" doors and a "Geen agenda gekoppeld" line. | `PlanScreen.kt:204-209, 501-522` |
| P8 | No first-run guidance in the app: "Aan de slag" is only a Settings row while steps are open; a new user lands on an empty Garmin verdict. Missing Garmin key has no state outside Settings. | `CoachSettings.kt:133-137`; garmin connection only read in `GarminPages.kt` |

### 5.2 Hard to reach, awkward cross-tab flows

| # | Problem | Evidence |
|---|---|---|
| P9 | Doors that switch tab instead of pushing lose context and the back stack: Gepland → Week tab, draft door → Week tab, check-in moment → Dagboek tab, "In Verloop" → Verloop tab, Week workout → Trainingen tab (and selects it there). | `Swift:668`; `TodayScreen.kt:278-315, 766`; `TodayPlan.kt:99-101`; `DetailV4.kt:207`, `WeekPage.kt:94`; SVC:117 |
| P10 | Food add from Vandaag is Eten row → InkButton → sheet (2 taps before choosing a method); barcode 3-4; no add entry on Vandaag itself. | `FoodDay.kt:206`; `FoodAdd.kt:188` |
| P11 | The coach chat is pushed in whichever stack opened it (Vandaag or Week), so it has no fixed home; a not-configured model in the food sheet closes the sheet and opens Settings after a 0.6 s timer. | `SVC:121`; `TodayPlan.kt:79`; `Swift:481-490` |
| P12 | Settings is a single sheet holding ~18 pages incl. admin user management, model connection, calendars and the coach profile; deep stacks inside a modal. | `SettingsPages.kt:40-58`; `Swift:216-219` |
| P13 | Gear placement differs per tab and is missing on Trainingen; on iPad the native sidebar has no Settings item (only gear / ⌘,). | Today top line `TodayScreen.kt:333`, Week eyebrow `PlanScreen.kt:172`, Verloop `VerloopScreen.kt:116`, Dagboek/Wat werkt in `LargeTitle` (`JournalScreen.kt:82`, `InsightsScreen.kt:105`), Trainingen none (`WorkoutsScreen.kt:143-150`) |

### 5.3 Bolted on, duplicated, inconsistent

| # | Problem | Evidence |
|---|---|---|
| P14 | Two chromes: the real SwiftUI shell and the Compose chrome `App.kt` that only snapshots and `-composeChrome` use; every new route must be wired twice (e.g. `FoodChromeHost`, `SettingsScreen` internal stack, Kotlin `ModelPickPage` vs Swift `ModelPickerPage`). | `App.kt:110-273`; `FoodChrome.kt:38`; `SettingsScreen.kt:116-128`; `CoachSettings.kt:399` vs `Swift:166` |
| P15 | Mixed navigation grammar: Trainingen detail is an in-screen swap with a Compose "‹ Trainingen" (no native back/edge swipe) while everything else pushes natively. | `WorkoutsScreen.kt:116-118, 275-279` |
| P16 | Mixed form grammar: the Kracht rep-range editor is a Compose-drawn bottom "sheet"; the server address edits inline with its own Annuleren/Opslaan; every other form is a pushed page with native bar buttons (D52). | `StrengthExerciseScreen.kt:287-310`; `SettingsScreen.kt:181-250`; `Swift:419-454` |
| P17 | Pushed-page titles: every `today/*` sub-page (spot, Alle cijfers, Fitter of voorzichtig) gets the nav title "Vandaag"; `strength`, `strength-exercise`, `exercise`, `day` have no shell word, so an empty bar sits above a Compose `LargeTitle`. | `Swift:679`; `ShellWords` keys SVC:417-447; `StrengthScreen.kt:72` |
| P18 | Tab-root headers are five different patterns (date line; eyebrow + Coach ›; top line; `LargeTitle`; `LargeTitle` + scope control) because tab roots hide the native bar. | `Swift:676`; files in P13 |
| P19 | "Week" means two things: the Week tab and the "Fitter of voorzichtig" page (`TodaySub.Week`, debug key `week`, file `WeekPage.kt`). | `TodayScreen.kt:126-127, 137`; `WeekPage.kt:82` |
| P20 | Same-purpose components re-implemented per feature (see §6): 3 steppers, 2 `ChevronRow`, 2 `SheetBar`, 3 `Lede`, 6 `BasicTextField` wrappers, 6 text-verb buttons, 3 filled buttons. | `Basics.kt:130` vs `Forms.kt:239`; `EntryEditor.kt:181`, `CoachSettings.kt:732`, `StrengthExerciseScreen.kt:336`; `SettingsScreen.kt:148` vs `FoodChrome.kt:95` |
| P21 | Dead or debug code in the shipped UI: `DaysStore` unused (`Stores.kt:188`), `Section`/`Muted`/`Gap` 0 call sites, icons `Today`/`WhatWorks`/`Brand`/`Body` unused, `GalleryScreen` only in the Compose chrome; component and dictionary files named after design versions (`V3.kt`, `V4.kt`, `V2Dict`…`V4Dict`). | grep counts in §6 |
| P22 | Some screen stores are created in the composition (Dagboek, Body, Workout pager, Days browser), so their state resets when the view controller is recreated. | `JournalScreen.kt:62-63`; `WorkoutsScreen.kt:79`; `DaysScreen.kt:27` |

---

## 6. Component inventory

Call sites = occurrences of `Name(` outside its definition in `ui/` (files in brackets). Decisions: **K** keep · **R** restyle/refactor · **M3** replace with a Material 3 Compose component · **P** replace with a platform (SwiftUI/UIKit) component in the shell · **X** remove.

**Material 3 already used:** `Text` (49 files), `Icon` (11), `PullToRefreshBox` + `rememberPullToRefreshState` (inside `CairnPullBox`), `MaterialTheme` with a token-mapped `ColorScheme` + `Typography` (`theme/GcTheme.kt:98-113`, "Material is only a fallback"). No M3 buttons, text fields, lists, cards, chips, segmented buttons, dialogs, sheets, progress indicators. All inputs are `BasicTextField` wrappers (6 files).

### 6.1 Foundation and theme

| Item | Where | Uses | Notes | Decision |
|---|---|---|---|---|
| `GcTheme`, `Gc.colors/type/spacing/shapes/motion/a11y` | `theme/GcTheme.kt` | every screen | Clean token object; fontScale = 1 because UIFontMetrics scales (`GcTheme.kt:105`) | K (re-token in the new direction) |
| `GcColors` (bg, surface, surface2, hair, band, edge, bandBg, edgeBg, ink, ink2, ink3 + 5 metric hues; light/dark/IC) | `theme/Colors.kt` | all | No accent by design (D11) | R (token values per new direction) |
| `GcType` 25 roles (score … answerWord, num) | `theme/Type.kt` | all | Archivo static instances incl. wdth cuts; `TypeInstancesTest` pins weights | R (fewer roles) |
| `PlatformA11y` (Dynamic Type, Reduce Motion, Increase Contrast) | `theme/Accessibility*.kt` | theme | iOS actual reads UIFontMetrics | K |
| `Haptics` | `platform/Haptics.kt` | ~10 | expect/actual | K |
| `GcIcons` (14 vectors) | `icons/GcIcons.kt` | Settings 6, ChevronRight 9, Scan 1, others 0-2 | Shell uses SF Symbols already; Today/WhatWorks/Brand/Body unused | R: keep Cairn + Scan; **P** SF Symbols for UI glyphs via the shell; X unused |
| `Page`, `Loaded`, `LocalLang/Regular/BottomClearance/NativeNav` | `Common.kt` | Page 36 [22], Loaded 6 | Core page scaffold + LoadState switch | K |
| `Section`, `Muted` | `Common.kt:72, 80` | 0 | dead | X |

### 6.2 Components (`ui/components/`)

| Component | Uses | Quality / note | Decision |
|---|---|---|---|
| `gcClickable` / `pressable` | 83 [33] / 4 | Our ripple-free press state | K |
| `Panel` | 59 [23] | Rounded `surface` box | K→R (becomes the grouped-list section) |
| `Hairline`, `DashedRule` | 118 [31], 4 | | K |
| `SectionHeader`, `SectionLabel` | 38 [11], 20 [6] | Two header components, overlapping roles | R (merge) |
| `LargeTitle` | 12 [9] | Draws a title under a hidden native bar | **P** native `.navigationTitle` large title on tab roots (fixes P17/P18) |
| `RoundIconButton` | 5 [6] | Gear circle on each tab root | **P** `ToolbarItem` in the shell |
| `InkButton`, `PillButton`, `CommitCapsule` (food) | 4 [5], 13 [9], 7 [3] | Three filled-capsule buttons | R into one; or **M3** `Button`/`OutlinedButton` themed |
| `GhostButton`, `InkVerb`, `TextVerb` (plan), `Verb` (food), `VerbRow`, `DangerVerb` (settings) | 9, 2, 10, 17, 7, 3 | Six text-button variants | R into one `TextAction` (or **M3** `TextButton`) |
| `ChevronRow` (Basics) + `ChevronRow` (settings `Forms.kt:239`) + `NavRow` (CoachSettings) + `PickRow` (food) + `Door`/`DoorList` | 17, —, —, 3, 1/6 | Five "row that navigates" variants | R into one list row (**M3** `ListItem` if Material is adopted) |
| `Segmented` | 24 [14] | Custom; also used as small settings switch (Coach Aan/Uit) | R; **M3** `SingleChoiceSegmentedButtonRow` possible; on/off cases → **P/M3** `Switch` |
| `Track` (check-in 5-step) | 3 [3] | Signature control, tap = save | K |
| `Chip`, `ChipFlow` | 10 [5], 2 | Wat werkt filters | **M3** `FilterChip` + `FlowRow` |
| `Spinner` | 18 [11] | | **M3** `CircularProgressIndicator` (or K) |
| `CairnPullBox`, `CairnIndicator` | 5 [6] | M3 PullToRefreshBox with brand indicator | K |
| `UpdatedButton` ("Bijgewerkt ↻") | 2 | Freshness = refresh control (D16) | K |
| `SkeletonPanels`, `ErrorState`, `EmptyState`, `WarmingUp`, `StaleBanner` | 11, 12, 6, 2, 1 (gallery only) | Consistent states | K; StaleBanner X unless offline cache arrives |
| `Numeral`, `KvRow`, `TwoColumns`, `Lede` (+2 private copies) | 8, 13, 10, 9 | | K; R the private `Lede` copies |
| `RichText`, `Note`, `SourcePill` | 11, 4, 2 | | K |
| `StairGlyph`, `StairWord`, `MarkGlyph`, `MetricMark`, `SeverityMark` | 4, 1, 19, 12, 2 | Identity marks (shape + hue) | K |
| Charts: `MiniTrend`, `MiniBandChart`, `HealMini`, `BandStrip`, `BandRow`, `ExplainedChart`, `SlotBar`, `EffectStrip`, `TrendSquares`, `FrequencyStrip`, `WatZieJe` | 6, 1, 1, 6, 3, 2, 1, 1, 1, 1, 8 | Bespoke, accessible chart grammar (system §6) | K (re-place, not rebuild) |
| `FitsList`, `LearningRows` | 2, 1 | Today label/value list (now carries Gepland + Eten) | R |
| `BackLink` | 11 [10] | No-op under the native shell (`V3.kt:486`) | X after the Compose chrome goes |
| `GcScaffold`, `NavItem`, `TabBar`, `TabBarClearance` | 1 (App.kt) | P1b fallback chrome | X with the Compose chrome (keep a snapshot host) |

### 6.3 Shared screen parts worth promoting or merging

| Part | Where | Uses | Decision |
|---|---|---|---|
| `FormPage`, `FormTextField`, `FieldLine`, `FieldHelp`, `GroupNote`, `LoadFailedPage`, `SegmentedField`, `DateRow` | `screens/settings/Forms.kt` | 9, 18, 4, 6, 13, 4, 2, 1 | K, promote to components; one text field for the app |
| `FormField` (CoachSettings:695), `FoodInput`, `FoodTextArea`, `SearchField` (FoodParts), login fields, chat `Composer` | 6 files with `BasicTextField` | | R into `FormTextField` (+ search variant); or **M3** `OutlinedTextField`; secrets rules (R32) must survive |
| `Stepper`/`TimeStepper` (CoachSettings), `Stepper` (EntryEditor), `Stepper` (StrengthExercise), `StepperButton` (FoodDay), `StepButton` ×3 | | 9 | R into one; times → **P** `IosDatePicker` (exists) |
| `SubBar`, `FormBar`, `SheetBar` ×2 | settings, food | 7, 5 | X under the shell (bars are native); keep only for a snapshot host |
| `LabelValue`, `StateSquare`, `Group` | `SettingsScreen.kt:161, 255, 346` | 14, 5, 10 | K, promote |
| `ConfirmCard` / `Confirmer` | `Forms.kt:286-322` | 6 | K (bridge to native dialog) |
| `ProposalCard`, `WorkoutRow`, `DayStrip`, `IntensityLine`, `ArrowLink` | `screens/plan/PlanParts.kt` | 3, 3, 2, —, 7 | K (ArrowLink → merge into text action) |
| `WeightRow` | `screens/plan/WeightRow.kt` | 3 | K, move to components (it belongs on Vandaag) |
| `MeterBar`, `FoodLede`, `SlotPicker`, `CheckRow`, `Attribution`, `Foot`, `Polite` | `screens/food/FoodParts.kt` | 1, 2, 5, 1, 5, 18, 28 | K; `CheckRow` → **M3** `Checkbox` row or K; Foot/Polite → type roles |
| `DataTable` | `WorkoutDetail.kt:367` | 2 | K, promote |
| `RepRangeSheet` | `StrengthExerciseScreen.kt:287` | 1 | **P** native `.sheet` page with toolbar like other forms |
| `ModelPickPage` (Kotlin) | `CoachSettings.kt:399` | Compose chrome only | X (native `ModelPickerPage` is the real one) |

### 6.4 Swift shell pieces

| Piece | Swift lines | Note | Decision |
|---|---|---|---|
| `Root` auth switch | 58-88 | Clean | K |
| `MustChangeView` | 92-128 | Native bar + Compose fields | K |
| `Shell` `TabView(.sidebarAdaptable)` + per-tab `NavigationStack` | 221-266 | Liquid Glass, sidebar on iPad | K (tab set changes with the IA) |
| `screen()` routing + nav-bar hiding on roots | 649-701 | Hidden bars cause P17/P18 | R (show native large titles + toolbar items) |
| Settings sheet stack + `settingsDestination`/`settingsFormDestination` | 300-350, 402-476 | Generic form grammar (good) | K, R placement |
| Food add sheet + step pages, food edit sheet, `DismissAttempt` | 354-359, 492-597, 750-782 | Step stack mirrors the shared store (`ObserveFoodStep`) | K |
| Opt-in sheet | 599-617 | `.medium`/`.large` | K |
| `confirmationDialog`s (discard, confirmAsk, form discard) | 328-345, 363-373, 437-440, 580-595 | Native, consistent | K |
| `ModelPickerPage` (List + searchable) | 166-213 | Hard-coded colours duplicated from tokens (173-174) | K, R colours from one place |
| `SafariView` | 156-160 | Garmin token page only | K |
| Domain switcher `Picker(.segmented)` in `.principal` | 681-699 | | K |
| `shortcuts` | 621-632 | Invisible buttons | K (or `.commands`) |
| `ComposeScreen` bridge, `ComposeRoot`, `StartClock` | 704-748 | Background colour duplicated (719) | K |
| `ScannerImpl` | `BarcodeScanner.swift` | VisionKit | K |
| `foodNavigate` 0.6 s sheet swap | 481-490 | Timer hack | R (one sheet coordinator) |

---

## 7. Constraints

| # | Constraint | Evidence / consequence |
|---|---|---|
| C1 | **Logic and words live in `shared`**: stores (`state/`), sentence building (`text/`, e.g. `StatusText`, `PlanText`, `FoodText`), dictionaries (`i18n/`). Screens only lay out what `text/*` returns. | A redesign can freely change layout, navigation, components and **which** texts appear where; changing **wording**, order of a sentence's parts, or adding copy means editing `shared/text|i18n` and, for frozen tables, the ADR |
| C2 | **Words are frozen in ADR tables and parity tests parse them** (fail, never skip): `AppWordsParityTest` (ADR 0019 words, 50 rows), `WeekWordsParityTest` (ADR 0020 §7), `PlanWordsParityTest` (ADR 0021 §10, 284 rows), `FoodWordsParityTest` (ADR 0022 §10, 222 rows, plus "no key the table lacks"), `FormWordsParityTest` (web `frontend/lib/i18n/*.ts`). ADR 0023 §8 (20 rows) is frozen for the unbuilt app part. | `shared/src/jvmTest/.../*ParityTest.kt`; `shared/build.gradle.kts:67-77`. New or changed words = ADR amendment through the architect + a designer sign-off; the web copies the same tables |
| C3 | **Placement is written into ADRs**: tabs Vandaag·Week·Verloop·Trainingen·Dagboek (ADR 0021 R3, D33), chat = pushed never tab/sheet (D34), Eten = pushed from a Vandaag row (ADR 0022 §8, D53), every setting in the app (R32), device calendars in Koppelingen (ADR 0023 §7). | Changing the IA needs ADR amendments; `TabTest` asserts the five tab labels/order and that `insights`/`coach` are not tabs (`ui/src/commonTest/.../TabTest.kt:11-22`) |
| C4 | **Tests that pin UI** (run in `build`): `TodayFoldTest` (answer words ≥ 8 pt above the tab bar at 393×852), `TabTest`, `WeekRouteTest`, `MustChangeScreenTest`, `AppHostTest`, `TypeInstancesTest`; XCUITests `ShellSpikeUITests` (push + edge-swipe, state survives tab switch, scroll under glass). `*SnapshotTest` only render PNGs (excluded from `jvmTest`, no golden compare; `ui/build.gradle.kts:83-95`). | Fold test and TabTest must be rewritten with the new IA, not deleted (CLAUDE.md: never disable a test to get green) |
| C5 | **Snapshots render the Compose chrome**, not the SwiftUI shell (`Snapshots.kt:116`). | Removing `App.kt` needs a replacement snapshot host per route |
| C6 | **Shell ↔ store lifecycle hooks** (C1 of behaviour): check-in collapse on a new Vandaag visit, Week polls only while visible, Eten row re-read when Vandaag is on top again, Settings close re-reads coach/plan, food step stack follows `FoodAddStore.step`, bar Save via `FormRegistry`. | SVC:184-208, 310-351, 371-381; Swift:269, 296-299, 352, 512-524. Moving a screen means moving its hook |
| C7 | **5 tabs max** on iPhone before "More" (D33); iPad `.sidebarAdaptable` mirrors the tabs. | Swift:22 comment |
| C8 | **Secrets in forms** (R32/D52): secure entry, never prefilled/stored/logged, cleared after each attempt, no `.password` content type on API keys, only Garmin's page may open (Safari). | `mobile/README.md` "Every setting in the app"; `SettingsFormsTest` |
| C9 | **No offline cache, LAN-only HTTP, no analytics/SDKs** (ADR 0012 §4). | "Offline" can only be an honest unreachable state |
| C10 | **One design direction for web AND app** (roadmap "Next after slice 2"; every D-decision binds both). | The web (`frontend/`) must follow the same IA |
| C11 | **Design rules in force until superseded**: no accent (ink only), one ink button per screen, no elevation (R19), results inline never toasts, destructive last + native confirm, no valence in food (D63), OFF attribution wherever OFF data shows (D60), chart grammar §6. | `docs/design/v4/system.md`, `decisions.md` |
| C12 | **Build rules**: `allWarningsAsErrors`, iOS 26 target, Compose MP 1.12.2 (Material 3 artifacts already on the classpath), XcodeGen project not committed. | ADR 0012 §1; `project.yml` |
| C13 | **Business rules that look like UI but live in shared**: add-method default (Gepland when planned meals exist, `FoodStores.kt:366-373`), proposal visibility (today/tomorrow, max 2, `TodayPlan.kt:73-75`), FALLBACK plans hide `why` (R18), coach-off/not-configured states. | Changing them is a shared/store change with tests, not presentation |

---

## Facts the design team needs

1. The app is a SwiftUI shell (tabs, stacks, sheets, bars, dialogs) around one Compose view controller per route. Every pixel inside the bars is Compose. Tab roots hide the native nav bar (Swift:676).
2. Navigation is string routes. A tab key with an empty arg **switches tab**; any other key **pushes** in the current tab's stack (Swift:668). Sheets: Settings, food add, food edit, opt-in.
3. All state is in process-wide stores (`AppStores`), so a redesign can move screens between tabs without losing data. Re-attach the lifecycle hooks (C6) when you do.
4. Words come from `shared/text` + `shared/i18n`, and about 600 rows are frozen in ADR tables with parity tests (C2). Keep the words, or plan ADR amendments plus a designer sign-off. The web copies the same words.
5. Tab set, chat placement, Eten placement and settings scope are written into ADRs 0021/0022/0023 and pinned by `TabTest` and `TodayFoldTest`. Changing the IA means amending them through the architect.
6. Most frequent action (food add, several times a day) costs 2 taps before choosing a method. Barcode costs 3-4.
7. Weight (the user's #1 problem) is not on Vandaag. It sits at the foot of Week and in the Presteren detail.
8. Vandaag still leads with the Garmin readiness verdict. Plan, food and proposals come after the three answers and the Fits list, and the check-in sits between Eten and the proposals.
9. No first-run guidance in the app: "Aan de slag" is a Settings row only. ADR 0023 device calendars have a frozen contract and words but **no app UI yet**. It is a natural part of any redesigned setup flow.
10. Settings is one sheet with ~18 pages, including the coach profile (core product), the language model, calendars, Mealie and admin users.
11. Five cross-tab jumps break back navigation (P9). The coach chat has no fixed home (P11).
12. There are two chromes (SwiftUI shell and Compose `App.kt`). Snapshots only cover the Compose one (C5).
13. Material 3 is barely used (Text, Icon, PullToRefresh, theme mapping). The design system is bespoke and token-driven. There are clear merge targets: 6 text-field wrappers, 6 text-button variants, 3 filled buttons, 5 navigating-row variants, 4+ steppers.
14. Patterns that are good and worth keeping: native form grammar (Annuleren · title · Opslaan, ProgressView, dirty guard), native confirmation dialogs, the check-in `Track`, the chart grammar and marks, inline result lines, `CairnPullBox`, consistent `LoadState` skeleton/error.
15. Breakpoints in use: regular ≥ 700 pt (theme, gutter 40), Today wide ≥ 820, Week ledger ≥ 860, food docked add ≥ 940, chat dock ≥ 1560 (never on current iPads).
16. No offline cache and no analytics. Frequency estimates in §3 are inferred, not measured. Validate them in the shaping round with the user ("how a day with GarminCoach looks now", roadmap).
