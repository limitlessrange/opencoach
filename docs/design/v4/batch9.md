# Backlog batch 9 brief: the owner's real use (Eten in the order of use, fewer useless Garmin calls, the phone calendar that stalled, the feel where the owner already is)

- Status: **binding brief** (architect, 2026-12-06). Source: `docs/private/2026-12-06-usage-analysis.md` (production
  counts, read-only, with consent). The owner chose these four items "to start with"; the week planner (analysis item 13,
  `week_plan` / `planned_workout` / `coach_proposal`) is NOT in this batch and nothing here rules on it.
- Rulings (the source; this file only lists who does what, where and in which order):
  - **U-1 Eten follows real use:** ADR 0022 **F31** (method order, default method, the fixed meal first in its slot) and
    **F32** ("Laat de coach schatten" for a logged item with unknown macros, incl. the build gate F32.5a); design
    **D95**, **D96**; review rulings **F31.2 (a)-(d)**, **F32.5 (a)-(e)**, **F32.8** and **F33.1-F33.6** (focus,
    the web macro line at 320, make-this-fixed hidden next to an unlogged fixed meal, two web CSS nits).
  - **U-3 Fewer useless Garmin calls:** ADR 0001 **A2** (the quiet food log once a day; the startup skip), pointer in
    ADR 0022 §4.
  - **U-4 Phone calendar push stalled:** ADR 0023 **R4** (the fix: a source survives a change of the server address),
    **R5** (a refused push leaves a trace, codes only), **R6** ("laatst bijgewerkt" exists, no new UI), **R7** (web
    `feedErrorWord` maps the new code), **R8** (app: the stale tail only on an OK source); ADR 0021 **R47** (one feed
    word). Cause ranking: §U-4 below.
  - **U-5 The feel where the owner is:** ADR 0027 **N6** (the note asks once), ADR 0025 **A24** (the `FEEL` card),
    ADR 0031 **A12** (pointer).
- **Schema:** one migration, `V48__coach_note_feel_ask.sql` (N6.4; next free number if 48 is taken when built). U-1,
  U-3, U-4 need none.
- **REST:** one new endpoint, `POST /api/food/entries/{id}/estimate-macros` (F32.2, example payload there). A refused
  device push now also sets its source `FAILED` / `PUSH_REJECTED` (R5; no shape change). Everything else unchanged
  (`/api/sync/status` included, A2.6).
- **Words** (all composed with existing separators; signed off by the designer 2026-12-06 after M1-M5,
  `.claude/handbacks/ui-ux-designer-ade821172f456eca2.md`; delegation.md Words rule):
  - four client rows, ADR 0022 §10: `food.entry.estimated` (M1 text), `food.entry.estimateFailed` (M2: the editor shows
    it for `ESTIMATE_FAILED`, F32.5), `error.MACROS_NOT_ESTIMATED`, `error.MACROS_KNOWN` (S1 text) (F32; the link and its
    busy text reuse `food.search.estimate` and `estimate.working`); both clients' ADR 0022 §10 parity tests count four
    new rows;
  - client row, ADR 0021 §10: `feed.error.PUSH_REJECTED` (R47), shown inside the existing `feed.FAILED` template
    `{error} · we gebruiken de laatst opgehaalde tijden`;
  - server rows, ADR 0025 A24: `action.FEEL.title` (`Hoe ging het? · {kind}, {day}`: " · " between the question and the
    workout, ", " before the day), `action.FEEL.line.GOOD`, `action.FEEL.line.HARD` (must equal `feel.GOOD` /
    `feel.HARD` of `notifications.md` §6.2), `action.FEEL.workout`, `action.FEEL.confirm`, `action.FEEL.done`;
  - F31, A2, R4, N6: no word (the note's question is the model's own text).
  - The client parity tests parse ADR 0021 §10 and ADR 0022 §10 and fail on a missing row, so `usage/b9` (these docs)
    never goes to main on its own: it merges with W, A-eten and A-cal's re-copies (and B-coach's server rows).
- **Owner state reproduced (delegation.md "An item from the owner's real use")**, shapes and counts only, never values:

| Item | Scenario | Before (today's code) | After |
|---|---|---|---|
| U-1 F31 | `tools/fixtures/usage-eten` (a fixed breakfast of 3 items unlogged under a logged QUICK coffee; lunch 4 ESTIMATE items; 2 items with protein null, one QUICK, one ESTIMATE; coach on, model linked) | fixed row under the coffee | fixed row first in Ontbijt |
| U-1 F31 | `tools/fixtures/usage-eten-done` (`$extends` usage-eten, the fixed meal logged, no planned meal left) | add flow opens on Zoeken | opens on Beschrijven |
| U-1 F32 | `usage-eten` + `POST_food_entries_N_estimate-macros.json` (200 with `filled`) | no link in the editor | link, fields filled, line shown |
| U-3 | backend e2e seed: all streams backfill complete, 0 Garmin food rows, food log answering empty days, `newest_synced_date` = today (stated in the test), last completed run 10 min before a restart | 12 food-log requests in 3 runs; a full run at restart | 4 requests (in real use the day's first fetch is 5, newest = yesterday; the natural-flow test proves 5); no call, no `sync_run` row |
| U-4 R4 | app commonTest double: install id under `"http://old.local:8080\|user:a"`, current key `"https://new.example\|user:a"`, server list holds that id, `stale: true`, last push 6 days ago | no PUT, section OFF | PUT, section ON |
| U-4 R5 | backend test: a live source, a push the validator refuses | 400, nothing stored | 400, source FAILED / PUSH_REJECTED |
| U-5 | backend e2e seed: coach on, two workouts without a feel inside the window (a ride yesterday, a run today); FakeLanguageModel | note never asks; feel stays empty | morning note asks about today's run; "ging goed" → FEEL card → GOOD stored; the rewrite does not ask; the afternoon note does not ask about yesterday's ride (one question per local day, ADR 0027 N6.1); a feel stored for an asked ride of yesterday makes the note stale (N6.5) |
| U-5 | `tools/fixtures/coach-feel` (a READY note that asks; a coach message with an OPEN FEEL card) | (renders as a generic card) | the same; a design glance only |

## Order and parallelism

0. **Gates (lead, before the briefs).** G1: F32.5a's counts-only query with the owner's consent (Owner question Q2); if
   it fails the gate, brief F32 out and report. G2: the designer signs off the words above (and the "no words" of F31,
   A2, R4, N6). G3: the owner's answers to Q1-Q6 or acceptance of the recommendations (none blocks G1-G2; Q2 blocks F32
   only). G4: `git log --oneline main..onboarding/o4-web main..onboarding/o4-app`; if O4 has merged, every worktree
   starts from that main (§ "File overlaps with O4").
1. **Builders, in parallel, each in its own worktree** made by the lead from the commit of this brief (or main after O4),
   explicit SHAs (`delegation.md` worktree rules). Disjoint files:
   - **B-sync** (`backend-implementer`): ADR 0001 A2. Files: `core/.../sync/` (`StreamCadence.kt` new, `SyncService.kt`,
     `SyncSettings.kt`), `core/.../port/Repositories.kt` (`SyncRunRepository.latestCompleted`,
     `WellnessRepository.latestGarminFoodDate`), their Jdbc adapters, `app/.../scheduling/SyncScheduler.kt`,
     `app/.../config/GarminCoachProperties.kt`, `application.yml`, tests.
   - **B-food** (`backend-implementer`): ADR 0022 F32 (server) and ADR 0023 R5. Files: `core/.../food/` (`MacroFill.kt`
     new, a `FoodMacroEstimate` use case next to `FoodEstimateService`), `app/.../web/FoodController.kt`,
     `app/.../integrations/IntegrationsService.kt`, `JdbcIntegrationRepository.kt`, `app/.../web/ApiExceptionHandler.kt`
     (the two new codes), tests.
   - **B-coach** (`backend-implementer`): ADR 0027 N6 + V48 and ADR 0025 A24. Files: `core/.../planner/` (`FeelAsk.kt`
     new, `DailyNoteService.kt` incl. `DailyNotePrompts`, `CoachChatService.kt` (prompt lines `:600`, `:611`),
     `HubTools.kt` / `ChatTools.kt`), `core/.../coach/` (`CoachActions.kt`, `CoachActionService.kt`,
     `CoachActionWords.kt`, `ActionCards.kt` or `HubCards.kt`), `core/.../port/DailyNotes.kt`,
     `app/.../persistence/JdbcDailyNoteRepository.kt`, `CoachConfiguration.kt` wiring, `V48`, tests.
   - **W** (`frontend-implementer`): F31 + F32 web, R47 re-copy, ADR 0023 R7 (`planWeek.ts` `feedErrorWord`), the three
     fixture scenarios and a FEEL card render test.
   - **A-eten** (`mobile-implementer`): F31 + F32 app.
   - **A-cal** (`mobile-implementer`): ADR 0023 R4, R8 (`DevicePages.kt` `deviceStatusLine`) and the R47 re-copy
     (`PlanDict`).
   B-sync is the only builder of sync scheduling; B-food and B-coach never edit `core/.../sync/` or `SyncScheduler.kt`.
   A-eten and A-cal are two worktrees of `mobile/` (same module, two agents: delegation.md) with disjoint files (FoodDict
   / food stores and screens vs `DeviceCalendarStore.kt`, `AppSettings.kt`, `PlatformStore.ios.kt`, `DevicePages.kt`,
   `PlanDict`).
2. **Reviews.** Backend: one `reviewer` with `model: opus` per builder (sync scheduling, a migration, a REST contract:
   delegation.md opus rule), or one opus review over the three when the lead batches them; each brief names its builder's
   worktree and hand-back paths. Web: `reviewer` sonnet. App: A-cal with `model: opus` (R4.4 is a privacy invariant),
   A-eten sonnet. Design review (`ui-ux-designer`) for D95/D96 on web and app against `usage-eten` and
   `usage-eten-done`, before/after; a glance at `coach-feel` on both clients. One combined fix list per client.
3. **Merge order:** B-sync, B-food, B-coach, W, A-cal, A-eten. Server and clients ship together for F32 (a client on an
   older server: the POST answers 404 without a `code`; the client then removes the link silently, no words). Then one
   full verification on the merged tree (all rows below), CI on the integration branch and main through `publish`
   (delegation.md "To main"), the stack smoke.
4. **After the deploy (lead, counts only, owner's consent):** `SELECT kind, status, error_code, last_fetched_at::date
   FROM calendar_feed` moves to the day of the first app open (U-4); `SELECT trigger, count(*) FROM sync_run WHERE
   started_at > <deploy> GROUP BY 1` and the backend log's `Synced FOOD_LOG` lines show the drop (U-3); in 14 days the
   owner's `activity_feel` count for workouts since the deploy (U-5). Recorded in `docs/next-levels.md`.

## B-sync (`backend/`), ADR 0001 A2

Read first: ADR 0001 §5 and A1, **A2** (its fact list cites every line); ADR 0033 §2 evidence, §3.3, I3
(`0033:122-123`, `:135`, `:393-397`); `agent-os/standards/garmin/sync-model.md`, `personal-api-client.md`,
`testing/test-levels.md`; `SyncService.kt`, `SyncPlanner.kt`, `SyncScheduler.kt`.
Build A2.1-A2.9 exactly; the tests of A2.10, names verbatim. Revert evidence: with `StreamCadence.due` returning true
always, the end-to-end food-log count test fails (12 ≠ 4); with the startup check removed, the restart test fails.
**Acceptance:** A2.10 green; a SCHEDULED or MANUAL path never reads the startup rule (asserted); `SyncPlanner` unchanged;
no client, REST or schema change; the INFO line format as A2.6 (output capture).
**Out of scope:** DAILY_HEART_RATE and STRESS cadence (analysis item 21), the night syncs (item 22), "bijgewerkt om …" on
the refresh button (item 5), the sleep log noise (item 23).

## B-food (`backend/`), ADR 0022 F32 and ADR 0023 R5

Read first: ADR 0022 §0, §2 S1, §7, F9, F12, F16, F18, **F32**; ADR 0023 §5, R1-R3, **R5**; `FoodEstimateService.kt:103-140`,
`FoodService.kt:120-169`, `NutritionValidator.kt:90-139`, `IntegrationsService.kt:107-125`,
`JdbcIntegrationRepository.kt:85-206`; `agent-os/standards/backend/rest-api.md`, `testing/test-levels.md` "Safety
invariants" (F32.4 is a property test with an independent oracle).
**Acceptance:** F32.7 and R5.6 tests green with the names given; `MacroFill` property test ≥ 1000 cases; with the s-band
check removed `an estimate that explains less than half or more than twice the known kcal is refused` fails; with the R5
marking removed its first test fails; the model fake records exactly `"{name}, {amount} {unit}"` / `"{name}, 1 portie"`.
**Out of scope:** OFF / OWN / PLANNED entries (F32.1), any client, the ICS feed path.

## B-coach (`backend/`), ADR 0027 N6 + V48 and ADR 0025 A24

Read first: ADR 0027 §1-§6, N3, N4, **N6**; ADR 0025 §2, §5-§7, A5, A6, A11, A12, A22, A23, **A24**; ADR 0021 R42; ADR 0031
§6, §10.2, A3.4; `DailyNoteService.kt` (`:104-145`, `:193-229`), `CoachChatService.kt:595-615`,
`NotificationService.kt:290-317`, `PlannerContexts.kt:110-125`, `DailyNotes.kt`; `agent-os/standards/database/migrations.md`.
**Acceptance:** N6.8 and A24.7 tests green with the names given; V48 applies on a copy of a V47 schema with rows and adds
only the nullable column; the six A24 rows pass the server words parity test; the note prompt and the chat note line are
asserted verbatim; the end-to-end test shows the note asking exactly once across MORNING and AFTERNOON.
**Out of scope:** any client; the push planner (T1 unchanged, A12); the week planner.

## Web (`frontend/`, frontend-implementer)

Read first: D56, D91, **D95**, **D96**; ADR 0022 F17.3-F17.6, F18, F20, F29, **F31**, **F32**; ADR 0021 **R47**; ADR 0025
A24.6; `agent-os/standards/frontend/` (api-layer, ui-states, design-anti-patterns); `tools/fixtures/README.md`.
1. **F31.** `AddPanel.tsx:189` default and `:217-222` order per F31.1-2 (describe availability from
   `useDescribeAvailable`, `DescribePane.tsx:29-33`); `FoodView.tsx:391-417` draws `g.planned` before `g.entries`
   (F31.3). Tests per F31.5 (AddPanel and FoodView tests).
2. **F32.** `lib/api.ts`: `estimateMacros(id, language)` next to `estimateFood` (`api.ts:2721-2764`), the response type,
   the 404-without-code case; `Entries.tsx` `EntryEditor` (`:107`): the link, busy text, fill of `filled` fields not typed
   in since open, the result line, errors (F32.5-6: `ESTIMATE_FAILED` shows `food.entry.estimateFailed`). Tests per
   F32.7 (clients) plus `a failed estimate in the editor shows "De coach kon dit nu niet schatten. Probeer het opnieuw."`.
3. **R47 + R7.** `node tools/words.mjs` re-copies ADR 0021 §10 and ADR 0022 §10 (four new F32 rows); both parity tests
   green. `lib/planWeek.ts:319-327` `feedErrorWord` maps `PUSH_REJECTED` (ADR 0023 R7) with R7's test.
3a. **Review fix round (one round, ADR 0022 F31.2, F32.5, F33.1, F33.3, F33.4, F33.5):** the three-state availability,
   the editor's error groups, focus around the link, the macro line split at 320, make-this-fixed hidden next to an
   unlogged fixed meal, the two CSS nits; re-shoot every food route at 320, 360 and 1440.
4. **Fixtures** (`tools/fixtures/`, README under a "Backlog batch 9" heading): `usage-eten`, `usage-eten-done`, `coach-feel`
   as in the table above; synthetic names; the coffee QUICK has protein null, one lunch ESTIMATE has protein null.
   A coach card test renders the `coach-feel` FEEL card (title, one line, Opslaan / Niet nu) through the generic card.
**Acceptance (web):** the tests above green and failing on the pre-change code (quote one revert per item); screenshots
of `/food` and `/food/add` for `usage-eten` and `usage-eten-done` at 360 and 1440, light and dark, plus `/food/add` at 320
(D91 still holds with the new order: exit 0).
**Verify with** (verbatim): `cd frontend && npm run lint && npm run typecheck && npm test && npm run build`; UI layout:
`node tools/screenshot.mjs <url> --widths 360,1440,3440 --schemes light,dark --out <dir>` (here `--widths 320,360,1440`
for the changed routes; serve with the stub stack or `next build && next start`, never `next dev`).
**Out of scope:** `mobile/`, `backend/`, Vandaag, the coach screens, settings (O4's files, below).

## App A-eten (`mobile/`, mobile-implementer)

Read first: D56, D91, **D95**, **D96**; ADR 0022 F17, F18, F20, F26, F29, **F31**, **F32**; `mobile/README.md`.
1. **F31.** `FoodStores.kt`: `methods()` (`:639`) returns `PLANNED` (when present), `DESCRIBE`, `SEARCH`, `QUICK` explicitly
   (do not rely on the enum order; `AddMethod` `:44` may stay); `effectiveMethod()` (`:652-654`) and `open()` (`:697`)
   default per F31.2 (`!coachOff() && !modelUnlinked()`). `FoodDay.kt:367-388`: `g.planned` rows before the entries
   (F31.3). The method control (`GcChoices.kt`) is NOT edited (O4 changed it; the order comes from the list).
2. **F32.** `GarminCoachApi.kt`: `estimateMacros(id, language)` next to `/api/food/estimate` (`:511`), the estimate
   timeout; `EditForm` (`FoodForms.kt:604`) and `EntryEditorContent` (`EntryEditor.kt:90`): link, busy, fill, line,
   errors (F32.5-6: `ESTIMATE_FAILED` shows `food.entry.estimateFailed`); FoodDict re-copy of the four ADR 0022 §10
   rows.
2a. **Review fix round (one round, ADR 0022 F31.2 (d), F32.5, F33.1, F33.4):** `effectiveMethod()` falls back to the
   default, the editor's error groups (ENTRY_NOT_FOUND through the gone path), focus around the link (VoiceOver and
   keyboard), make-this-fixed hidden next to an unlogged fixed meal. F33.3 and F33.5 do not apply to the app.
3. Tests per F31.5 and F32.7 in `FoodAddStoreTest` / `FoodMethodSwitchTest` / a new `FoodMacroEstimateTest` (commonTest)
   and a UI test; snapshots of the day page (`usage-eten` shape) and the editor after a fill, default and AX5.
**Acceptance (app):** tests green, red on the pre-change code (quote the reverts); snapshots reviewed by the designer; a
simulator walk (T3 device tools) of `fixture-server --scenario usage-eten-done` (add flow opens on Beschrijven) and
`usage-eten` (fixed row first; editor link on the coffee), else "Not verified".

## App A-cal (`mobile/`, mobile-implementer)

Read first: ADR 0023 §4, §5, §7, R1, **R4**, **R5**, **R6**, **R8**; ADR 0021 **R47**; `DeviceCalendarStore.kt` (all),
`AppHost.kt:60-75`, `AppSettings.kt:10-19`, `PlatformStore.ios.kt`, `DevicePages.kt`, `LinksPages.kt:120-160`.
Files: `DeviceCalendarStore.kt`, `AppSettings.kt`, `PlatformStore.ios.kt` (and any other `KeyValueStore` actual),
`DevicePages.kt` (not an O4 file: `git diff --stat main onboarding/o4-app`, 2026-12-06), `PlanDict`, tests.
1. `KeyValueStore.keys()` (R4.1) in the interface, `InMemoryStore`, the iOS store and any other actual.
2. `DeviceCalendarStore`: candidates, the once-per-process-and-key read, adoption with the unticked copy, the forced
   push, R4.4's never-list; the Koppelingen page's loaded list also adopts (no second GET).
3. PlanDict re-copy for R47 (`feed.error.PUSH_REJECTED` reaches `PlanText.feedError`, `PlanText.kt:634-639`).
4. R8: `DevicePages.kt:48-53` `deviceStatusLine` adds the stale tail only when the status is OK, with R8's test.
5. Tests per R4.5 and R8, names verbatim; the owner-state double of the table above.
**Acceptance (app):** R4.5 and R8 green, each first test red on the pre-change code; no Swift change (if one turns out to
be needed, stop and report); no new word beyond R47.

**Verify with** (both app builders, verbatim, Mobile row): First `df -h /`: under 15 GiB free, prune your own
`mobile/ui/build` and DerivedData or report. Kotlin/Native leaves `included*`, `cstubs*`, `protocols*`,
`native_compiler_runInProcess_report*` in `$TMPDIR` (~158 MB per iOS link; 26 GB in retro 023): the lead deletes those
older than 60 min while no mobile build runs, never with `./gradlew --stop`. `cd mobile && ./gradlew build --rerun-tasks
--console=plain -Dorg.gradle.jvmargs=-Xmx6g` (5–6 min warm; a cold build passes 600 s: `run_in_background`, output to a
file, wait in the foreground, retro 020; the iOS framework link runs out of the default 2 GiB heap; jvm +
`iosSimulatorArm64Test`; `:shared:jvmTest` alone is not a pass: Kotlin/Native rejects test names the JVM accepts, e.g.
with `,`, retro 017). Swift shell or route change: `xcodegen` + `xcodebuild … build` as in `mobile/README.md`; then tap
through the changed flow in the simulator against the stub via T3 device tools (`device_list`/`device_open`, launch args
to the stub), else list it under "Not verified" (retro 018: 3 issues found that tests missed).

**Verify with** (every backend builder, verbatim): `cd backend && ./gradlew build test --rerun --console=plain`:
`--rerun` forces every `test` task, compilation is reused when up to date (`--rerun-tasks` also redoes codegen and all
compiles: slower, no extra evidence); per module while iterating `./gradlew :core:test --rerun` / `:garmin-client:test
--rerun` / `:app:test --rerun`. Counts from `*/build/test-results/{test,scenarioTest}/*.xml`. Docker down = "app tests
did not run", never green.

**Stack smoke** (lead, after the merge, verbatim): First `lsof -nP -iTCP:8080,3000 -sTCP:LISTEN` + `docker compose ps`:
if something you did not start is there, don't stop it; report the smoke blocked. Then `docker compose --profile app up
-d --build`, `curl localhost:8080/actuator/health`, `/api/sync/status`; tear down only your services, never `down -v`.
(The owner's local database is behind; V48 would apply to it: owner's call, as in batch 8, else an own `-p gc-smoke`
stub stack.)

## §U-4 Why the phone stopped pushing: causes ranked, and how to confirm each

Facts: the owner's one DEVICE source, `last_fetched_at` 2026-11-30 21:21 UTC (22:21 local), status OK, 0 rows in
`calendar_device_removed`; the app opened daily since. The push is silent by design: every early return in `push()`
(`DeviceCalendarStore.kt:171-198`) and every caught failure leaves no trace.

| # | Cause | Code | Fits the data | How to confirm |
|---|---|---|---|---|
| 1 | **The install id sits under the old server address.** The key is `"{address}\|{identity}"` (`AppHost.kt:74`); a new address finds no id and `push()` returns at `:174`, forever, without a call | `AppHost.kt:74`; `DeviceCalendarStore.kt:57`, `:85`, `:174` | Yes: the address changed the next morning (35d47475, 2026-12-01 09:49, `<name>.local`) and again with the move to the home server (2026-12-02, ADR 0017 D1). Two changes, either one is enough | iPhone: Instellingen › Koppelingen › Agenda's shows "Agenda's gebruiken" in "Agenda's op deze iPhone" and, under "Andere agenda's", "Agenda's op je iPhone · bijgewerkt 30 nov, 22:21 · open de app op je iPhone". Test: R4.5's first test (red today). After the fix: the first app open moves `last_fetched_at` |
| 2 | The app's preferences were wiped (delete and reinstall of a build, 2026-11-30 late or 2026-12-01) | same return at `:174` | Possible: same screen as 1 | Same screen as 1, and after R4 ships the section stays OFF: then the owner removes the old row and turns "Agenda's gebruiken" on again |
| 3 | Calendar access is no longer full (iOS update, or "Alleen toevoegen") | `:175` (`bridge.access() != FULL`), `DeviceCalendars.swift:31-38` | Possible, less likely (no iOS change recorded) | The section shows "GarminCoach mag je agenda's niet lezen…" with "Toegang geven"; iOS Instellingen › Apps › GarminCoach › Agenda's ≠ Volledige toegang |
| 4 | The server refuses every push (400 `INVALID_INTERVALS`, a 5xx) | swallowed at `:191-194`; validation `DevicePush.kt:44-72` | Not found in code: `BusyRules` (`BusyRules.kt:24-70`) sends a 21-day window, clips inside `[from − 1, to + 2)`, ≤ 2000 intervals, kinds all in `PlannedKind` (`SportWords.kt:13-27` vs `PlanModels.kt:38-50`), label "iPhone"; duplicate keys are `ON CONFLICT` (`JdbcIntegrationRepository.kt:145-156`) | Today none (the backend logs no paths). After R5: the source turns FAILED `PUSH_REJECTED` and a WARN line names the field |
| 5 | A push that never finishes keeps `pushing = true` for the process | `:175`, reset only in `finally` `:194-196` | Unlikely: every network failure becomes an `ApiException` (`GarminCoachApi.kt:636-659`) and the Darwin engine ends a request at its timeout | After 1 is fixed: force-quit and reopen; if a push lands only then, this is it |
| — | Excluded | 410 `DEVICE_REMOVED` comes only from `calendar_device_removed` (`IntegrationsService.kt:115`; 0 rows); a lost session shows the login; the triggers fire on launch and foreground (`GarminCoachApp.swift:355-358`, `:373`) and on `EKEventStoreChanged` (`DeviceCalendars.swift:20-21`) | | |

Fix where provable (a): R4 (cause 1, and the move of 2026-12-02 makes it certain for every day since). (b): R6, no new
UI. (c): R5, server-side codes and one log line; nothing on the phone.

## File overlaps with O4 (in progress elsewhere: `onboarding/o4-web` 9b7976c4, `onboarding/o4-app` daf57890, both on 467e0364)

| File | O4 | Batch 9 | How to avoid |
|---|---|---|---|
| `frontend/lib/api.ts` | +78 (functions, consent) | W: one function + one type in the food section (`:2721-2764`) | additive hunk far from O4's; whichever merges second rebases |
| `tools/fixtures/README.md` | +22 (functions scenarios) | W: a "Backlog batch 9" heading at the end | append only |
| `mobile/shared/.../api/GarminCoachApi.kt` | 6 lines (functions endpoints) | A-eten: one method near `:511` | additive, different region |
| `mobile/ui/.../components/GcChoices.kt` | 40 lines | none: A-eten changes the method order in the store only | do not edit |
| `mobile/shared/.../state/Stores.kt` | 8 lines | none (`DeviceCalendarStore` already gets `prefs` and `api`, `Stores.kt:511-514`) | do not edit |
| `frontend/components/status/TodayView.tsx`, `mobile/ui/.../today/TodayScreen.kt`, `TodayParts.kt` | O4 hides parts | none (N6 has no client change) | do not edit |
| Settings (`SettingsGroups.tsx`, `settings/page.tsx`, `SettingsScreen.kt`, `SettingsPages.kt`, `CoachSettings.kt`, `NotificationPages.kt`), `AppShell.tsx`, `ScreenViewController.kt`, `GarminCoachApp.swift` | O4 | none (R6: no new UI; R4 has no Swift change) | do not edit; a needed edit = stop and report |
| `backend/.../FunctionsClientFixturesTest.kt`, `docs/adr/0033-fixtures/` | O4 | none | — |
| ADR 0033 | O4's source | none edited; A2 cites I3 and §3.3 and keeps them | — |

The lead runs `git log --oneline main..onboarding/o4-web main..onboarding/o4-app` before each brief and before each
merge; if O4 merged, the builder rebases its worktree onto that main before its review (explicit SHAs). O4's words
(`onboardingWordsParity`) and batch 9's words are in different tables; the `node tools/words.mjs` re-copy of R47 / F32
touches only ADR 0021 §10 and ADR 0022 §10 targets.

## Owner questions (each with a recommendation; the rest is ruled)

- **Q1 (U-1, D95): one fixed method order, or an order that learns per person?** (a) fixed `Gepland · Beschrijven ·
  Zoeken · Snel` for everyone (ruled); (b) the person's most used method first, recomputed weekly. **Recommendation: (a)**:
  the control does not move under the thumb, and 8 days of one person is too little to learn from.
- **Q2 (U-1, F32.5a): may the lead run one counts-only query on the server** (`SELECT source, count(*) FROM food_entry
  WHERE user_id = 1 AND protein_g IS NULL AND NOT hidden GROUP BY 1`, read-only, as the analysis did)? If QUICK +
  ESTIMATE are less than half of the 11, choose: (a) also let the fixed-meal editor ask the coach for an item's
  macros (a later batch); (b) drop F32. **Recommendation: yes to the query; then (a) only if most gaps are fixed-meal items.**
- **Q3 (U-3, A2): thresholds.** Startup skip when the last completed run is under 30 minutes old; the food log once a day
  after 30 days without Garmin food; "Sync nu" always fetches it. Alternative: never fetch the food log for a user who
  never had Garmin food (saves the daily 4 too, but a person who starts logging in Garmin Connect is never seen).
  **Recommendation: as ruled.**
- **Q4 (U-4): look at the iPhone now, before the fix.** Instellingen › Koppelingen › Agenda's: (A) "Agenda's gebruiken"
  plus an old "Agenda's op je iPhone" row under "Andere agenda's" → cause 1 or 2; (B) "GarminCoach mag je agenda's niet
  lezen" → cause 3 (give full access; no fix needed); (C) the section ON with "bijwerken lukt nu niet" → cause 4 or 5.
  Not blocking: R4 is right either way. **Recommendation: answer A/B/C in one word; do NOT tap "Agenda's gebruiken" before
  the fix ships** (it would make a second source and R4 could not show its effect).
- **Q5 (U-4 b): should the Koppelingen overview row ("Agenda's") also say when a phone source is stale?** **Recommendation:
  no**: the Agenda's page shows "bijgewerkt …" and the stale words already; after R4 the own source is right again.
- **Q6 (U-5, A24/N6): how to answer the question.** (a) reply in the chat; the coach prepares a FEEL card; one tap (ruled;
  no client change); (b) two one-tap buttons "Ging goed" / "Zwaar" under the note on Vandaag (a note REST field and a
  change in both clients); (c) also ask in the chat's opening. **Recommendation: (a) now, count the owner's feels for 2
  weeks, then decide on (b); not (c)** (once per workout, in one place).

**Owner answers (2026-12-06, via the lead):** Q1 (a) fixed order (recommendation accepted). Q2: query run by the lead
(read-only, counts only): items with protein null = ESTIMATE 4, QUICK 1, PLANNED (fixed meal) 6; with carbs/fat null =
ESTIMATE 8, QUICK 1, PLANNED 6. Owner chose "F32 now for QUICK + ESTIMATE, and later the fixed-meal editor asks the
coach for an item's macros" (Q2 (a)): F32 is built in this batch (gate G1 passed by owner decision); the fixed-meal
variant goes to `docs/next-levels.md` as a next-batch item. Q3: as ruled (30 min, 30 days, "Sync nu" always). Q4: answered
later the same day with an iPhone screenshot (11:19): (A), "Agenda's gebruiken" in "Agenda's op deze iPhone" and under
"Andere agenda's" the row "Agenda's op je iPhone · bijgewerkt 30 nov, 22:21 · open de app op je iPhone": cause 1 or 2,
R4 stands. The same screenshot shows an empty square drawn before "bijgewerkt" in that meta line (A-cal investigates). Q5: no (recommendation). Q6 (a): chat + FEEL card; count feels after 14 days, then decide
on buttons.

## Design review (ui-ux-designer)

On the builders' commits: web `/food` and `/food/add` for `usage-eten` and `usage-eten-done` at 320, 360 and 1440 (light
and dark), the editor of the coffee before and after "Laat de coach schatten"; app the Eten day (`usage-eten`) and the add
sheet (`usage-eten-done`) at default and AX5, the editor after a fill; `coach-feel` on both (the FEEL card as a generic
card). Check the anti-pattern list; a word change goes back to the architect.

## Architect at integration

`docs/user-tests/2026-12-02-backlog-plan.md` §5 status; `docs/next-levels.md`: the four items leave the open list, the
after-deploy counts of step 4 are recorded with their dates, and the measurements (U-5 feels after 14 days; the food-log
and startup counts after 7 days) are added as open items. Retro: due (batch 8 asked for one within two batches).

## Acceptance per item

- **U-1:** with no planned meal waiting and the coach on, Eten › Toevoegen opens on Beschrijven, the methods read
  Gepland · Beschrijven · Zoeken · Snel, and an unlogged fixed meal is the first row of its slot, on web and app; an
  eligible item's editor fills its empty macros from the coach and stores them only on Opslaan.
- **U-3:** a quiet user's food log costs 5 requests a day instead of about 4 per run; a restart within 30 minutes of a completed
  run makes no Garmin call and no `sync_run` row; MANUAL and SCHEDULED behave as before (except A2.2 for SCHEDULED).
- **U-4:** after the owner's next app open the DEVICE source's `last_fetched_at` is that day (R4); a refused push shows
  "bijwerken mislukt" on the source (R5).
- **U-5:** the note asks about a workout of today or yesterday without a feel exactly once; the chat's FEEL card stores
  only the label; a stored feel ends the asking.

Lead: named by the lead in each spawn brief (never `main`).
