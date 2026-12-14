# Cleanup batch 1 (opruimklus): rulings and briefs

Architect, 2026-12-14, on main 77997af5 (worktree branch `t3/launch-beta-then-live`). Docs only. Source items:
`docs/next-levels.md:38-46` (ADR 0043), `:52-58` (ADR 0022 F35), `:67-75` (ADR 0042), `:87-89` (ADR 0041). Every
file:line below was read in this session; every path is from `git ls-files`. Gradle projects: backend `:app`,
`:garmin-client`, `:garmin-stub`; mobile `:shared`, `:mobile-ui` (`mobile/settings.gradle.kts:22`).

Status words: **IN** = in a brief below; **LEAD** = the lead does it (cross-cutting file or ADR); **OUT** = backlog
(reason given); **CLOSED** = checked, nothing to change.

## Lead work before the briefs go out (ADR rows are the lead's; delegation.md "Out of scope")
- L1 (item 4) ADR 0043 §4 C8, `docs/adr/0043-coach-cost-estimate.md:175-176`: after "ESTIMATE ... only for a linked
  connection with NO usage row" add "or with none of the current main/backup model's rows inside the window (all
  older than 30 days)". The code already does this (`CoachCostService.kt:74`); the ADR text does not.
- L2 (items 17, 18) ADR 0022 F35.5b/c, `docs/adr/0022-food-log-and-target.md:1666-1681`: (b) "In a slot that holds only
  skipped meals the copy row (F20.4) comes under the skipped line(s)." (c) "A plan meal with neither `plannedMealId` nor
  `fixedMealId` (malformed) sends no PUT; its row shows the failure line."
- L3 (item 11) ADR 0042, a line N23 after N22 (`docs/adr/0042-nova-processing.md:349-351`): "Disabled radios (a save in
  flight) draw at 0.6 opacity in both clients. Web forced-colors: the checked mark keeps ring and dot in `Highlight`."
- These edits are outside the word tables that `costWordsParity`, `foodWordsParity`, `novaWordsParity` and
  `mobile/shared/build.gradle.kts` parse (`git grep -l` of the three ADR files over `frontend/tests mobile backend tools`).
- L4 (item 13) and L5 (item 21) below.

---

## ADR 0043 (coach cost)

### 1. `forConnection` reads 90 days of rows per GET/PUT — OUT
Fact: `CoachCostService.kt:68` reads `usage.since(userId, today - 89 days)`; called from `CoachConnectionService.kt:148,157`.
Typical use (ADR 0043 table, `:158-164`) is about 354 calls a month, so about 1,060 small rows per user per 90 days.
Ruling: OUT (performance only matters when volume grows; no user sees it). Backlog: aggregate in SQL if a user's rows pass ~10k.

### 2. `ModelUsageReads.firstRecordedAt` unused in main code — IN (backend)
Fact: declared `CoachCostService.kt:40-41`, implemented `JdbcModelUsageRepository.kt:48-52`; only tests call it:
`CoachCostServiceTest.kt:25` (fake), `CoachUsageMigrationTest.kt:116,121`. `git grep firstRecordedAt -- docs` hits only next-levels.
Ruling: remove the interface method, the implementation and the fake's override. In `CoachUsageMigrationTest.kt`
delete line 116 (line 115 already proves A's rows are invisible as B) and change line 121 to
`usage.since(UserId(b), now.minusSeconds(60))` is empty, `describedAs("without a scope")`. `rs.instantOrNull` stays (used by
other repositories, e.g. `JdbcBodyLogRepository.kt:33`).
Test: `CoachUsageMigrationTest` and `CoachCostServiceTest` green; `git grep firstRecordedAt -- backend` empty. A removal has no
revert check.

### 3. SourceHygieneTest: the llama allowance shares the Origin rule's `lineAllowedIn` — IN (backend)
Fact: `backend/app/src/test/kotlin/dev/garmincoach/app/SourceHygieneTest.kt:21-31` has one `lineAllowed` regex and one `lineAllowedIn` set per rule; the
localhost rule (`:40-56`) allows `origin|"llama3\.1:8b"` in all three files, so a llama line would pass in
`ApiSecurityFilterTest.kt` / `WebTestSupport.kt` and an Origin line in `CoachConnectionEndToEndTest.kt`. Real hits today:
`ApiSecurityFilterTest.kt:136,142`, `WebTestSupport.kt:4` (Origin) and `CoachConnectionEndToEndTest.kt:811,843` (llama).
The copies in `backend/garmin-client/src/test/kotlin/dev/garmincoach/garmin/SourceHygieneTest.kt` and
`backend/garmin-stub/src/test/kotlin/dev/garmincoach/stub/SourceHygieneTest.kt` have the
same `Rule` shape (`:21-31`, "keep in sync", app copy `:15-18`) and use no line allowance.
Ruling: replace `lineAllowed`/`lineAllowedIn` by `lineAllowances: List<LineAllowance>` with
`LineAllowance(why: String, line: Regex, paths: Set<String>)`; `allows` = path in `allowedPaths` or any allowance whose
`paths` holds the path and whose `line` matches. App localhost rule: allowance "Origin-header values" =
`Regex("origin", IGNORE_CASE)` in `ApiSecurityFilterTest.kt` + `WebTestSupport.kt`; allowance "ADR 0043 local model,
costed never called" = `Regex(""""llama3\.1:8b"""")` in `CoachConnectionEndToEndTest.kt` only. Same class shape in the
two other copies (empty allowances).
Test: a second test in the app class, `each line allowance covers only its own files`: `allows` is false for a llama
line in `ApiSecurityFilterTest.kt` and for an Origin line in `CoachConnectionEndToEndTest.kt`, true for each real pair.
Revert check: one merged allowance over the three files -> the two `false` assertions fail.

### 4. Missing test: only current-model rows older than 30 days -> ESTIMATE — IN (backend), after L1
Fact: `CoachCostService.kt:70-74`: `first` = oldest kept row; `days` capped at 30; the window filter can leave no row,
then `if (rows.isEmpty()) return estimateCost(main)` (`:74`). No test reaches `:74` (test names `CoachCostServiceTest.kt:42-302`).
Ruling: keep ESTIMATE (as coded and as the B1 re-check worded it; L1 aligns the ADR).
Test (`CoachCostServiceTest`): `only rows of the current model older than the 30-day window give the estimate`: main
model rows at `2026-11-01T09:00:00Z` and `2026-11-10T09:00:00Z` plus one `gemini-3.1-flash-lite` row today (not the main, no
backup) -> basis ESTIMATE, days null, calls null, `eurPerMonth` 1.28 (the estimate of `:47`). Revert check: delete `:74` ->
MEASURED with 0 calls -> fails.

### 5. "$" unit before the price fields, explain disclosure — OUT
Design calls (W1 design should-fix, "if the notes still feel long", "at the next user test"). Backlog for the designer.

### 6. App: TABLE price -> both price placeholders; `form-user-price` snapshot — IN (mobile)
Fact: `CostUi.kt:78` `table = CostText.placeholderCost(live, opening, model)`; placeholders `:88` (input) and `:95`
(output); rule `CostText.kt:96-98` (live TABLE wins). `CostUiTest.kt` has no placeholder test (names `:76-237`). The form
fires the estimate on open (`answer` routes, `CostUiTest.kt:160`; `estimate-response.json` = TABLE 0.25 / 1.50, while the saved
`connection-measured` is TABLE 0.30 / 2.50). `CostSnapshotTest.kt:59` shoots `form-user-price` on
`connection-estimate` (USER 0.35 / 2.80, € 1.47) but answers the POST with `estimate-response` (TABLE € 0.94).
Ruling: (a) new `CostUiTest` test `the live TABLE price is the placeholder of both price fields`: `form(answer)`, wait
for `ESTIMATE_AMOUNT`, then a text node "0,25" lies inside `PRICE_IN`'s bounds and "1,5" inside `PRICE_OUT`'s (bounds, since
the price note may repeat the numbers). (b) `form-user-price` answers the POST with `{"cost": <the cost object of
adr43-connection-estimate>}` (cut as `CostUiTest.kt:212` does).
Revert check: `placeholder = null` at `CostUi.kt:95` -> (a) fails. (b) is a fixture of a snapshot (no assertion): the
reviewer reads the PNG (€ 1,47 and the user-price note).

### 7. App: debug start routes ship in Release — IN (mobile)
Fact: launch arguments reach the app through NSUserDefaults (`PlatformStore.ios.kt:5`). Swift reads `initialTab` /
`initialDetail` in `GarminCoachApp.swift:353-360` (`startTab`) and `:1151-1171` (`startDebugPages`, called once at `:450`):
`-initialTab settings -initialDetail coach/coach-model!estimate` presents the settings sheet with that token;
`SettingsPages.kt:34-39` splits `!state` off as `debug` (consumed e.g. `CoachSettings.kt:352-366`: error, saving, estimate,
priceerror, ...); `EntryEditor.kt:111-115,241-243` (`!confirm`, `!fill`) and `NovaParts.kt:117,215` (`!nova`) read the
pushed route's arg. `-composeChrome` (`GarminCoachApp.swift:100`) swaps the shell. `project.yml` defines no configs, so
XcodeGen's defaults apply (Debug/Release). The JVM snapshots pass tokens straight to Kotlin (`CostSnapshotTest.kt:59`), not
through Swift. Only a developer can pass launch arguments (Xcode, `simctl`, `devicectl`).
Ruling: gate in Swift only. `startDebugPages()` body inside `#if DEBUG ... #endif`; `startTab()` returns `.today` in a
non-DEBUG build; the `-composeChrome` branch only `#if DEBUG` (else `Root()`). First check (light, no build): `xcodegen`,
then `xcodebuild -project GarminCoach.xcodeproj -scheme GarminCoach -configuration Debug -showBuildSettings` shows `DEBUG`
in `SWIFT_ACTIVE_COMPILATION_CONDITIONS` and `-configuration Release` does not; if not, report (do not edit
`project.yml` without the lead). `mobile/README.md:44-49`: say these arguments work in Debug builds only. Kotlin-side reads
(`initialScroll`, `uiTestToday`, the Verloop segment from `initialTab`; `AppSettings.kt:66-96`) stay: UI tests (Debug)
need them, and they open no debug state (backlog if the owner wants them gated too).
Test: no automated test can see a Release-only branch. Evidence: the two `showBuildSettings` lines and
`xcrun swiftc -parse` of `GarminCoachApp.swift` (syntax only), logged. The lead's next Debug `xcodebuild` (phone install)
and the owner's next Archive compile both branches.

## ADR 0042 (NOVA)

### 8. App tests for N21 points that hold but are untested, and disabled-while-saving — IN (mobile)
Fact (code holds, tests missing): bar fill `c.ink3` `NovaParts.kt:108`; share number `FontWeight(640)`, ink, `:93`; NONE
sentence through `Foot` (13 pt, ink2) `:91`, `FoodParts.kt:121-126`; radios `enabled = !busy` `EntryEditor.kt:188` and
`enabled = !saving` `FixedMealPages.kt:202`, applied `NovaParts.kt:267`. `NovaUiTest` names (`:94-253`) cover none of these.
Tests (new, `NovaUiTest` / `NovaEditUiTest`):
- `the bar fill is ink3`: partial day, `captureToImage` of `NOVA_DAY_BAR_FILL`, > 20 pixels equal `GcColors.Light.ink3`
  (pattern `NovaEditUiTest.kt:288-302`). Revert: `background(c.accentText)` -> fails.
- `the share number is weighted 640 in ink`: line 0 of the partial day has exactly one 640 span, over "24 %" (with its
  no-break space), colour ink (pattern `NovaUiTest.kt:190-196`). Revert: `FontWeight(600)` -> fails.
- `the none sentence is a foot line`: none-known day, line 0's text layout style has the font size of `NOVA_DAY_SOURCE`
  (also a `Foot`) and colour `GcColors.Light.ink2`. Revert: NONE line drawn like the share line -> fails.
- `the radios are disabled while a save is in flight` (entry editor; fixed meal editor too): hold the write with a
  `gates` entry of `Snapshots.fixtureClient` (`Snapshots.kt:328-329`), start the save as the bar's Opslaan does, then every
  option node has `SemanticsProperties.Disabled` and the selected mark has 0 exact accent pixels (item 11's dimming).
  Revert: `enabled = true` at `EntryEditor.kt:188` -> fails.

### 9. App N22: `knownPercent: Int?`, PARTIAL without it reads as NONE — IN (mobile)
Fact: `FoodDto.kt:187` `knownPercent: Int = 0` (absent decodes as 0); `Nova.kt:175` turns only a missing `percent` into
NONE, so a PARTIAL block without `knownPercent` says "NOVA-groep bekend voor 0 %". The web does N22
(`frontend/lib/nova.ts:176-179`: PARTIAL needs a finite `knownPercent`; FULL does not).
Ruling: `knownPercent: Int? = null`; in `Nova.dayView` a PARTIAL block with `knownPercent == null` reads as NONE (same
branch as `:175`); FULL ignores it, as the web. `NovaTest.kt:51,55,59` keep compiling (`assertEquals` infers `Int?`).
Test (`NovaTest`): `a partial share without knownPercent is not shown as zero known`: the partial fixture with
`"knownPercent": 86` removed, and with it set to null -> state NONE, lines = the none sentence (pattern `:164-169`); the full
fixture without it stays FULL. Revert: back to `Int = 0` -> fails.

### 10. App AX5 hyphen test can pass without testing anything — IN (mobile)
Fact: `NovaEditUiTest.kt:337-345` asserts no mid-word break per option label and explain row, via `midWordBreaks`
(`:311-324`), which only inspects line ends. `rememberAxBreaks` (`AxBreaks.kt:35-41`) inserts the curated soft hyphens only
for a word wider than its line. If a word fits (or the text is one line) nothing is broken and the assertion holds trivially:
the test cannot fail, so it does not prove the curated points work. Retro 040 (`:40`) records the AX5 mid-word findings that
this test is meant to guard.
Ruling: a precondition per guarded text: for option 2 ("2 · Keukeningrediënt") and explain row index 3 (the fourth row,
"4 Ultrabewerkt: ..."), the laid-out text holds a soft hyphen (`Char(0xAD)`, never typed raw: CLAUDE.md) and has more
than one line, asserted BEFORE the no-mid-word assertion. If at 393 × AX5 either text has no soft hyphen, report the
measured widths; do not change the width on your own. Hand-back lists, for all 4 options and 4 rows, whether a soft hyphen
was inserted.
Revert checks: run once at width 2000 -> the precondition fails; remove the keuken·ingrediënt point from the curated list ->
the mid-word assertion fails.

### 11. Nits — IN (app part mobile, web part frontend)
- Web forced-colors mark. Fact: `food.css:412` draws the checked dot with `background-color` + `background-clip`; forced
  colors replace background colours, so checked and unchecked differ only by weight; `git grep forced-colors -- frontend`
  is empty. Ruling: after `food.css:414` add `@media (forced-colors: active) { .fd-novaopt input:checked + label::before {
  forced-color-adjust: none; border-color: Highlight; background-color: Highlight; } }` (after, so
  `NovaWrite.test.tsx:361`'s first match stays the main rule). Test: `NovaWrite.test.tsx` asserts that block. Revert: drop it -> fails.
- `Entries.tsx:497` comment says "after the nutrition fields" but the field sits after `SlotPicker` (`:496`, N21): comment
  becomes "after the nutrition fields and the slot picker (N21), before the vitamins and minerals". No test.
- App disabled radios not dimmed. Fact: `NovaParts.kt:265-279` draws the same while `enabled` is false; web
  `food.css:413` `opacity: 0.6`. Ruling (L3): the option row's content at `alpha(0.6f)` while disabled, the web's value.
  Test: item 8's disabled test (0 exact accent pixels while held). Revert: remove the alpha -> fails.
- Comment "keys are opening indices": the review's `SettingsForms.kt:767` is now `:845-850` (`setNova`, reading
  `opening.items.getOrNull(key)` at `:848`); keys come from `mapIndexed` at `:831`. Ruling: a comment at `:848` that a row's
  key is its index in `opening.items`, kept after a removal. No test.

### 12. "A pick keeps focus on the picked option" (VoiceOver) — OUT
Fact: the JVM test pins what it can: the picked option keeps its node (`NovaEditUiTest.kt:123`). VoiceOver focus is the
device's. OUT: a device check at the owner's next VoiceOver pass.

### 13. `tools/fixtures/fixed-meal` items have no `nova` — LEAD (L4)
Fact: `tools/fixtures/fixed-meal/GET_coach_profile.json` has 2 meals, 4 items, none with `nova`. `tools/` is the lead's
(CLAUDE.md roles). Readers: none (`WebFoodFixturesTest.kt:52` reads only `food-*` dirs; `git grep "fixed-meal"` over
`frontend/tests` hits only words and component tests that build their own data).
Ruling: add `nova` to three items, realistic and covering the sources: Magere kwark `{"group": 1, "source": "OFF"}`,
Havermout `{"group": 1, "source": "ESTIMATE"}`, Halfvolle melk `{"group": 1, "source": "USER"}`; Blauwe bessen none
(shows Onbekend). Check: `node tools/fixture-server.mjs --scenario fixed-meal` serves them.

### 14. Web radio dot changed to `background-clip`: one 360 re-shot — IN (frontend)
Fact: retro 040 `:25` leaves it open; the rule is `food.css:412`. Ruling: the frontend implementer takes the one shot after
item 11's CSS edit (same rule block): entry editor of an entry with a group, scenario `food-nova`, 360, light and dark,
per verification.md row "UI layout". The web reviewer reads the PNGs (implementers do not judge PNGs).

## ADR 0041 (vitamins)

### 15. Item rows use a client copy of the §1 units/references — OUT
Contract change (the server would have to send units/references per item). Backlog with the next §1 change.

### 16. Possibly flaky `MicrosSnapshotTest` day-none (NotDrawn once) — OUT (one observation in the mobile brief)
Fact: `MicrosSnapshotTest.kt:34`; `Snapshots.kt:118-133` already renders a NotDrawn shot up to three times (since
5a10bf24), so the failure meant three fresh scenes in a row never showed `MICROS_DAY` (`:179-185`). Retro 039 `:66`: re-run
away without a FLAKY note. verification.md `:43-44`: a recorded maybe-flaky test that fails AGAIN is fixed by a test-writer
before the next deliverable; a re-run is not verification.
Ruling: no loop now. The mobile brief's final snapshot run includes this one test once. Pass: stays recorded (OUT). Fail:
report FLAKY with the XML kept; the lead commissions a test-writer before the next deliverable.

## ADR 0022 F35 ("Niet gegeten")

### 17. `plannedMealId ?: 0L` (app) and `?? 0` (web) — IN (mobile, frontend), after L2
Fact: app `GarminCoachApi.kt:569-574` sends `plannedMealId ?: 0L` when `fixedMealId` is null; web `PlannedRow.tsx:86`
sends `plannedMealId ?? 0`. F35.3 (`0022:1642-1647`): the server answers 400 for neither id. The link is not gated on an
id (web `PlannedRow.tsx:153`), so a malformed meal would send a PUT with id 0. App errors are caught as `ApiException`
only (`FoodStores.kt:411`): a plain `error()` would escape the coroutine.
Ruling: app: `meal.plannedMealId ?: throw ApiException(ApiException.Kind.INVALID_RESPONSE)` (kind exists, `GarminCoachApi.kt:65`)
-> `setSkipped` shows the row's failure line, no request. Web: build the target first; with neither id throw
`new ApiError("plan meal without id", null)` inside the `try` (`PlannedRow.tsx:85`) -> `setSkipFailed`, no request.
Tests: app `FoodSkipTest` `a plan meal without any id sends no PUT and shows the failure line` (`puts()` empty, key in the
failed-skip set; harness `:31`). Web `FoodSkip.test.tsx` same name (no PUT in the fetch calls, the `food.saveFailed` line).
Revert: restore `?: 0L` / `?? 0` -> a PUT is sent -> fails.

### 18. Copy row vs skipped line order — IN (mobile changes; web gets a test), after L2
Fact: app `FoodDay.kt:403` draws the copy row BEFORE the planned/skipped rows (`:405-416`) and `FoodSkipUiTest.kt:250-256`
asserts that; web `FoodView.tsx:395-400` draws planned/skipped rows first, then the copy row. F35.5b (`0022:1666`): the
skipped line stands "in the place of its planned row (F31.3's first-row position)"; F31.3 (`:1309-1312`): that row is
"the FIRST row of its slot, under the slot head and its result line". D75 (`docs/design/v4/food-same.md:33-50`) predates
skips and is silent.
Ruling: skipped line(s) first, copy row under them. The web is right; the app moves `:403` below the planned loop.
Tests: app `FoodSkipUiTest.kt:250-256` renamed `... offers the copy row under it` with `line.top < copy.top`; web
`FoodSame.test.tsx:123` adds: the Terugzetten button precedes the Ook vandaag button in document order. Revert: swap back
-> each fails. Re-render `FoodSkipSnapshotTest`.

### 19. App: focusable slot heading, a needless VoiceOver stop? — CLOSED (no change)
Fact: `FoodDay.kt:385,388`: `focusRequester().focusable().clearAndSetSemantics(heading + description)` sit on ONE layout
node, so they form one semantics node; the heading was already a VoiceOver element. `FoodSkipUiTest.kt:245` finds focus
and the description on the same node. No extra VoiceOver stop. Left: with a hardware keyboard (iPad, Full Keyboard
Access) each slot heading is a Tab stop, while the web makes its heading focusable only at the 404 moment
(`PlannedRow.tsx:93-96`). Backlog item for the designer, not this batch.

### 20. Web `FoodPlannedMeal.skipped?` optional — IN (frontend)
Fact: `frontend/lib/api.ts:3396-3397` `skipped?: boolean` "absent = false"; F35.3 (`0022:1647`): always present. TypeScript
literals of the type: `frontend/tests/food/fixtures.ts:58` (`planned()`), `frontend/tests/food/lib.test.ts:166-167`. Readers:
`PlannedRow.tsx:105` (`=== true`), `frontend/lib/food.ts:181`. JSON fixtures are untyped.
Ruling: `skipped: boolean` with the doc "always sent (F35.3)"; `planned()` gets `skipped: false`; the two literals too;
`PlannedRow.tsx:105` reads `meal.skipped`. `npm run typecheck` lists any other literal. Test: typecheck is the gate (no
runtime change, no revert check).

## Tooling

### 21. `backend/buildSrc/.gradle/` is tracked — LEAD (L5)
Fact (`git ls-files backend/buildSrc/.gradle`, this session): `9.8.2/executionHistory/executionHistory.bin`,
`9.8.2/executionHistory/executionHistory.lock`, `buildOutputCleanup/buildOutputCleanup.lock`,
`buildOutputCleanup/cache.properties`, `buildOutputCleanup/outputFiles.bin`. `.gitignore:3` already lists
`backend/buildSrc/.gradle/` (`git check-ignore -v`), so only the untrack is needed: `git rm -r --cached backend/buildSrc/.gradle`,
then commit that path.

---

## Brief B — backend-implementer (items 2, 3, 4)

Goal: remove the unused `ModelUsageReads.firstRecordedAt`, give each SourceHygieneTest line allowance its own files, and pin
the "only rows older than 30 days -> ESTIMATE" branch with a test. No behaviour change in main code.

Read first: `docs/proposals/cleanup-1-rulings.md` items 2, 3, 4 (the rulings are the contract); ADR 0043 §4 C8
(`docs/adr/0043-coach-cost-estimate.md:171-177`, with the lead's L1 clause); `agent-os/standards/testing/` per index.yml;
CLAUDE.md "Machine resources".

Contract:
- FIXED: `CoachCostService.forConnection`/`estimate` signatures and results; `ModelUsageReads.since`; the REST body.
- Item 2: drop `firstRecordedAt` from `CoachCostService.kt:40-41`, `JdbcModelUsageRepository.kt:48-52`,
  `CoachCostServiceTest.kt:25`; `CoachUsageMigrationTest.kt` line 116 deleted, line 121 asserts `since(...)` is empty without a scope.
- Item 3: `LineAllowance(why, line, paths)` list on `Rule`, two allowances on the app localhost rule (Origin: the two
  security files; llama: `CoachConnectionEndToEndTest.kt` only); same `Rule` shape in the garmin-client and garmin-stub copies.
- Item 4: ESTIMATE when no current-model row falls in the window; the test of the rulings file, € 1.28.

Acceptance:
- `git grep firstRecordedAt -- backend` prints nothing.
- New test `each line allowance covers only its own files` passes; its revert check (one merged allowance) fails, logged.
- New test `only rows of the current model older than the 30-day window give the estimate` passes; revert check (delete
  `CoachCostService.kt:74`) fails, logged.
- All three SourceHygieneTest classes green.

Verify with: your agent file's Verification, classes `CoachCostServiceTest`, `CoachUsageMigrationTest`,
`SourceHygieneTest` (in `:app`, `:garmin-client`, `:garmin-stub`). Heavy job allowed: that one targeted run, which starts a
Testcontainers Postgres for `CoachUsageMigrationTest` (Docker must run; `ps` and `df -h /` first, per CLAUDE.md). No full build.

Out of scope: any main-code change beyond the removal; the ADR text (L1 is the lead's); `docs/`, `tools/`, mobile,
frontend. Tests touching the removed method (`git grep firstRecordedAt`): `CoachCostServiceTest.kt:25`,
`CoachUsageMigrationTest.kt:116,121`; nothing else. No user-visible text or fixture changes.

Lead: `lead`

## Brief M — mobile-implementer (items 6, 7, 8, 9, 10, 11 app part, 16 observation, 17 app, 18 app)

Goal: close the app's deferred should-fixes of ADRs 0043, 0042 and 0022 F35: two cost tests, the Release gate of the debug
start routes, the NOVA tests and N22, the copy-row order, and an explicit failure for a malformed plan meal.

Read first: `docs/proposals/cleanup-1-rulings.md` items 6-11, 16-18 (each item's Ruling is the contract, its Test the
acceptance); ADR 0042 N21-N23 (`docs/adr/0042-nova-processing.md:344-351` + L3); ADR 0022 F35.5 (`0022:1652-1685` + L2);
`mobile/README.md:38-50`; CLAUDE.md "Machine resources".

Contract:
- FIXED: REST bodies, words (no dictionary change), every `!state` token and the JVM snapshot paths (they bypass Swift).
- Item 7: Swift `#if DEBUG` gates at `GarminCoachApp.swift:100`, `:353-360`, `:1152-1171`; the `showBuildSettings` check
  before editing; `project.yml` unchanged unless the lead says so; README says Debug only.
- Item 9: `NovaDayDto.knownPercent: Int? = null`; PARTIAL without it = NONE; FULL unaffected.
- Item 11: option rows `alpha(0.6f)` while disabled; the comment at `SettingsForms.kt:848`.
- Item 17: `ApiException(Kind.INVALID_RESPONSE)` in `setFoodMealSkipped`; no request; the row's existing failure line.
- Item 18: skipped line(s) first, copy row under them (`FoodDay.kt:403` moves below `:405-416`).

Acceptance: every test named under items 6, 8, 9, 10, 17, 18 exists and passes; every revert check listed there fails
and is logged (task id per row); item 10's precondition holds at 393 × AX5 or you report the widths; item 7's two
`showBuildSettings` lines and the `swiftc -parse` result are in the hand-back.

Verify with: your agent file's Verification (gates, changed classes, final snapshot run), classes `CostUiTest`,
`NovaUiTest`, `NovaEditUiTest`, `FoodSkipUiTest` (`:mobile-ui`), `NovaTest`, `FoodSkipTest` (`:shared`); snapshots
`CostSnapshotTest`, `FoodSkipSnapshotTest` and once `MicrosSnapshotTest` `the Eten day section when no logged item has
micros` (item 16: a NotDrawn is reported FLAKY, XML kept). Light, allowed: `xcodegen`, `xcodebuild -showBuildSettings`,
`xcrun swiftc -parse`. Heavy: the targeted Gradle runs only (`ps` and `df -h /` first); no full mobile build, no
`xcodebuild build`/`test`.

Out of scope: `mobile/shared/src/commonTest/fixtures` (no fixture changes; item 6 builds its answer in the test), Kotlin-side
launch-argument reads, the slot heading (item 19 closed), web and backend. Tests asserting what changes:
`FoodSkipUiTest.kt:250-256` (old order: you change it), `NovaTest.kt:51,55,59` (`knownPercent`, compile only),
`CostSnapshotTest.kt:59` (`form-user-price` answer). Tests counting a screen's requests: item 17 sends fewer, none more.

Lead: `lead`

## Brief W — frontend-implementer (items 11 web part, 14, 17 web, 18 web test, 20)

Goal: tidy the web's NOVA radio (forced-colors mark, a comment), make the "Niet gegeten" type and fallback strict, pin the
ruled row order, and take the one 360 shot of the entry editor.

Read first: `docs/proposals/cleanup-1-rulings.md` items 11, 14, 17, 18, 20; ADR 0022 F35.3 and F35.5
(`docs/adr/0022-food-log-and-target.md:1642-1685`, with L2); ADR 0042 N21-N23 (`0042:344-351`, with L3);
`agent-os/standards/process/verification.md` row "UI layout"; CLAUDE.md "Machine resources".

Contract:
- FIXED: REST bodies, words, `putFoodSkip`'s signature (`frontend/lib/api.ts:3614-3617`).
- Item 11: the `@media (forced-colors: active)` block after `food.css:414`, exactly the ruled declarations; the comment at
  `Entries.tsx:497`.
- Item 17: `PlannedRow.tsx` builds the target before the call; neither id -> `ApiError` thrown inside the `try`, the
  existing failure line, no request.
- Item 20: `FoodPlannedMeal.skipped: boolean`; `planned()` in `frontend/tests/food/fixtures.ts:58` and
  `frontend/tests/food/lib.test.ts:166-167` gain `skipped: false`; `PlannedRow.tsx:105` reads `meal.skipped`.
- Item 18: no component change (the web order is the ruled one); the test only.

Acceptance:
- `NovaWrite.test.tsx` asserts the forced-colors block; revert (drop it) fails, logged.
- `FoodSkip.test.tsx` `a plan meal without any id sends no PUT and shows the failure line`; revert (`?? 0`) fails, logged.
- `FoodSame.test.tsx:123` asserts Terugzetten before Ook vandaag in document order; revert (swap `FoodView.tsx:396-400`)
  fails, logged.
- Typecheck green with `skipped` required.
- Item 14: PNGs of the entry editor with a NOVA group at 360, light and dark (scenario `food-nova`), paths and the
  `OVERLAP` lines in the hand-back; the reviewer reads them.

Verify with: your agent file's Verification, files `frontend/components/food/PlannedRow.tsx`,
`frontend/components/food/Entries.tsx`, `frontend/components/food/food.css`, `frontend/lib/api.ts`,
`frontend/tests/food/FoodSkip.test.tsx`, `frontend/tests/food/FoodSame.test.tsx`, `frontend/tests/food/NovaWrite.test.tsx`;
a `.css` changed, so the final run is the full `npx vitest run`. Heavy job allowed: the one `tools/screenshot.mjs` run of
item 14 (with `next dev` and `node tools/fixture-server.mjs --scenario food-nova`; `ps` first; stop both after). No
`npm run build`.

Out of scope: `tools/` (item 13 is the lead's), any other CSS rule, mobile, backend. Tests reading `food.css` (all run in the
full run): `FoodNova`, `FoodSame`, `NovaWrite`, `OwnProductsLayout`, `RecentMealFirst`, `largeTextTokens`, `v5Polish`,
`componentLook` (`git ls-files frontend/tests | xargs grep -l food.css`); `NovaWrite.test.tsx:361` takes the first
`input:checked + label::before` rule, so the block goes after `:414`. Literals of `FoodPlannedMeal`: the two above.

Lead: `lead`

---

## IN/OUT table

| # | Item | Status | Reason |
|---|---|---|---|
| 1 | `forConnection` reads 90 days per GET/PUT | OUT | ~1,060 rows per user per 90 days; perf only when volume grows |
| 2 | remove `firstRecordedAt` | IN (B) | unused in main code; 3 test call sites |
| 3 | own allowance for the llama line | IN (B) | test-only refactor, plus a self-test |
| 4 | test: old current-model rows -> ESTIMATE | IN (B) + LEAD L1 | branch `CoachCostService.kt:74` untested; ADR text lags the code |
| 5 | "$" unit, explain disclosure | OUT | design calls |
| 6 | placeholder UI test, `form-user-price` answer | IN (M) | test + snapshot fixture |
| 7 | debug start routes in Release | IN (M) | Swift `#if DEBUG` gates; Kotlin reads stay (backlog) |
| 8 | N21 tests + disabled while saving | IN (M) | tests only |
| 9 | app N22 `knownPercent: Int?` | IN (M) | align with web |
| 10 | AX5 hyphen test is vacuous | IN (M) | add a soft-hyphen + multi-line precondition |
| 11 | nits (forced-colors, comments, dimming) | IN (M, W) + LEAD L3 | small; dimming at 0.6 as the web |
| 12 | "a pick keeps focus" | OUT | VoiceOver device check |
| 13 | `fixed-meal` fixture without `nova` | LEAD L4 | `tools/` is the lead's; no test reads it |
| 14 | 360 re-shot of the web entry editor | IN (W) | shot by the implementer, read by the reviewer |
| 15 | client copy of §1 units/references | OUT | REST contract change |
| 16 | `MicrosSnapshotTest` day-none flaky? | OUT (+1 observation in M) | no reproduction; FLAKY procedure if it fails again |
| 17 | `?: 0L` / `?? 0` | IN (M, W) + LEAD L2 | explicit failure line, no request |
| 18 | copy row vs skipped line order | IN (M; W test) + LEAD L2 | F35.5b + F31.3: skipped first; app moves |
| 19 | focusable slot heading | CLOSED | one semantics node, no extra VoiceOver stop; keyboard Tab stop to backlog |
| 20 | web `skipped` required | IN (W) | server always sends it (F35.3) |
| 21 | tracked `backend/buildSrc/.gradle/` | LEAD L5 | 5 files; `.gitignore:3` already ignores; untrack only |
