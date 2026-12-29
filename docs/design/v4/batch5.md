# Backlog batch 5 brief: sport depth (the behind lead and a tappable reason, km per sport, moving a session, pinned lifts)

- Status: **binding brief** (architect, 2026-12-03). Backlog plan §4 batch 5, in this order: **B23** (owner's real-use
  report, first), **B10 + B20**, **B11**, **B19**. Owner directive: empty the backlog; each item in its smallest sound
  form.
- Rulings (the source; this file only lists who does what and where):
  - **B23** the BEHIND lead under a call that allows training, and the because line as a link: ADR 0014 **S8c**,
    **S9a** (amendment 2026-12-03); words in `docs/design/v3/system.md` §9.2; design **D83**.
  - **B10 + B20** km and load per sport on Verloop (the walking line is the Wandelen line), duration and pace in
    Trainingen: ADR 0014 **S16c**; `v3/system.md` §7 WeekRow; design **D84**; glossary rows "tempo", "{n} keer".
  - **B11** "Verplaats naar…" as a USER proposal: ADR 0021 **R44** (+ §4.2 note, §9 route, 5 rows in §10); design
    **D85**.
  - **B19** pinned lifts, the last five sessions, the estimated max: ADR 0015 **K14-K18** (amendment 2026-12-03);
    design **D86**; glossary rows "geschat max", "Vastzetten".
- **Schema:** `V42__proposal_move.sql` (R44.1), `V43__strength_pin.sql` (K15). B23 and B10 have none. Batch 6 starts
  at V44.
- **REST:** additive. New: `POST /api/week/workouts/{id}/move`, `PUT/DELETE /api/strength/exercises/{key}/pin`. New
  fields: `weeks[].sports` (status), `proposals[].change.date` + trigger `USER` (week), `exercises[].pinned`,
  `.e1rmKg`, `.recent` (strength overview), `pinned` and `sessions[].e1rmKg` (strength exercise). New codes: 409
  `PROPOSAL_OPEN`, 422 `MOVE_NOT_VALID`, 409 `PIN_LIMIT`. B23 has no REST change (the clients pick the template from
  `recovery.metrics[].farOff`, already served). **Backend and both clients ship together** (R44.6: an old app draws a
  USER card without its new day).
- **Words.** Only B11's rows sit in a table a parity test parses (ADR 0021 §10: `weekWordsParity.test.tsx`,
  `PlanWordsParityTest`; red on this branch until each client's words commit). The status (B23, B10 Verloop),
  Trainingen and Kracht words have no parsed table: their source is the table cited below, and each client's copy
  test asserts every new string verbatim in NL and EN (web `tests/status/copy.test.ts`, a workouts and a strength copy
  test; app `StatusTextTest.kt`, `WorkoutText`/`Strength` text tests). New words, all items:

| Item | Web key · app key | NL | EN | Source |
|---|---|---|---|---|
| B23 | `status.lead.behindFar.HRV` · `V3Dict.recoveryBehindFar[HRV]` | Je HRV ligt vandaag flink onder je normaal. | Your HRV is well below your normal today. | system.md §9.2 |
| B23 | `status.lead.behindFar.RESTING_HR` · `recoveryBehindFar[RESTING_HR]` | Je rusthartslag ligt vandaag flink boven je normaal. | Your resting heart rate is well above your normal today. | §9.2 |
| B23 | `status.lead.behindFar.BODY_BATTERY_AT_WAKE` · `recoveryBehindFar[BODY_BATTERY_AT_WAKE]` | Je Body Battery ligt vandaag flink onder je normaal. | Your Body Battery is well below your normal today. | §9.2 |
| B23 | `status.lead.behindAll` · `recoveryBehindAll` | HRV, rusthartslag en Body Battery liggen vandaag alle drie buiten je normaal. | HRV, resting heart rate and Body Battery are all outside your normal today. | §9.2 |
| B23 | `status.act.behindPlanned` · `actBehindPlanned` | Train zoals gepland; houd het rustig als het zwaar voelt. | Train as planned; keep it easy if it feels hard. | §9.2 |
| B23 | `status.act.behindNoPlan` · `actBehindNoPlan` | Je kunt gewoon trainen; houd het rustig als het zwaar voelt. | You can train as usual; keep it easy if it feels hard. | §9.2 |
| B23 | `status.because.opens(page)` · `becauseOpens(page)` | Opent {page}. | Opens {page}. | §9.2 Because link |
| B10 | `status.verloop.sport(...)` · `verloopSport` | {Sport} {n} keer[ · {km} km][ · belasting {load}] | {Sport} {n} times (1: "once")[ · {km} km][ · load {load}] | system.md §7 WeekRow |
| B10 | `status.verloop.moreSports(n)` · `verloopMoreSports` | +{n} andere | +{n} more | §7 WeekRow |
| B10 | `workouts.list.pace(pace)` · `workoutsScreen.pace` | {pace} /km | {pace} /km | D84, glossary |
| B10 | `workouts.list.paceSpoken(pace)` · `workoutsScreen.paceSpoken` | tempo {pace} per kilometer | pace {pace} per kilometre | D84, glossary |
| B11 | `item.move` | Verplaats naar… | Move to… | ADR 0021 §10 (parsed) |
| B11 | `item.moveSpoken` | Verplaats {name} naar een andere dag | Move {name} to another day | §10 |
| B11 | `move.title` | Naar welke dag? | To which day? | §10 |
| B11 | `proposal.moveTitle` | Verplaatsen? | Move it? | §10 |
| B11 | `error.MOVE_NOT_VALID` | Dat past niet in je week. Kies een andere dag. | That doesn't fit your week. Pick another day. | §10 |
| B19 | `strength.pinned.title` · `StrengthDict` | Vastgezet | Pinned | ADR 0015 K17 |
| B19 | `strength.pin.toggle` | Vastzetten bovenaan Kracht | Pin to the top of Strength | K17 |
| B19 | `strength.pin.limit` | Je kunt 5 oefeningen vastzetten. Maak er eerst een los. | You can pin 5 exercises. Unpin one first. | K17 |
| B19 | `strength.e1rm.value(kg)` | geschat max {kg} kg | est. max {kg} kg | K17 |
| B19 | `strength.e1rm.explain` | Geschat max: wat je volgens je beste set één keer zou kunnen tillen. | Estimated max: what your best set suggests you could lift once. | K17 |
| B19 | `strength.recent.spoken(n, list)` | Laatste {n} trainingen: {list}. | Last {n} workouts: {list}. | K17 |

  Changed: none. Retired: none. "Je herstel loopt achter." stays (BEHIND under EASY/REST). Numbers via the existing
  formatters (`Intl` / `formatNumber`): km one decimal, load whole, kg one decimal only when not whole ("92,5").

## Order and parallelism

Three builders in parallel, each in its own worktree; the clients build against the fixture server (the contract is
fixed above), so they do not wait for the backend.
- **Backend:** B10 (no migration) → B11 (V42) → B19 (V43), each its own commit. B23 has no backend part.
- **Web and app:** B23 → B10/B20 → B11 → B19, each its own commit (words with the item that uses them).
- **Fixtures** (`tools/fixtures/`): the **web builder** adds them (one owner, no conflicts); the app builder uses them.
- **Real-shaped data.** Both client builders check every new view against the `tools/fixtures` scenarios below
  (synthetic but shaped like real data: stub captures, real type keys `running`/`walking`/`hiking`/
  `strength_training`, real-sized numbers), not only against hand-made unit-test objects; screenshots for the design
  review come from those scenarios. Unit tests may build their own objects, but those follow the contract above field
  for field. At integration the backend's regenerated ADR fixtures (`docs/adr/0014-fixtures/`, `0015-fixtures/`)
  replace the clients' copies and the client tests re-run.
- **Merge order** at integration: backend, web, app; then one full verification on the merged tree.

## Backend (`backend/`, backend-implementer)

Read first: `agent-os/standards/` (persistence, testing, multi-user), ADR 0019 (RLS, no `user_id` default), the
rulings above.

**B10 + B20 (ADR 0014 S16c).**
1. `core/.../port/StatusQueries.kt:20-32` `StatusSession` + `distanceMeters: Double?`; `app/.../persistence/
   JdbcStatusQueries.kt:60-90` selects `a.distance_meters`.
2. `core/.../status/StatusModels.kt:258-268` `VerloopWeek` + `sports: List<VerloopSport> = emptyList()`; new
   `VerloopSport(typeKey: String?, sessions: Int, distanceMeters: Int?, load: Double?)`.
3. `core/.../status/ThenVsNow.kt:112-144` `VerloopWeeks.weeks` takes the sessions (the caller
   `StatusService.kt:154` already holds them, `:71`) and fills `sports` per S16c.2 (local start date, `≤ today`).
4. `app/.../web/StatusResponse.kt:170-175` `VerloopWeekResponse` + `sports`; mapping `:339`.
5. Tests: the S16c.5 list; `StatusScenariosTest` regenerates `docs/adr/0014-fixtures/` with `sports`; the status
   query-count test stays green (no new query).

**B11 (ADR 0021 R44).**
1. `V42__proposal_move.sql` per R44.1 (V18's constraint name `coach_proposal_trigger_id_check`; comment header in the
   V41 style).
2. `core/.../planner/PlanModels.kt:129` `ProposalTrigger` + `USER`; `:134-140` `ProposalChange` + `date`;
   `PlannerError` + `PROPOSAL_OPEN`, `MOVE_NOT_VALID`; `app/.../web/ApiExceptionHandler.kt:95-97` maps them to 409 and
   422.
3. `AdjustTriggers.kt:46` (USER branch), `:57-69` (`apply` with the date, R44.2); `Words.kt:40, :48` (USER: empty).
4. `ProposalValidator.kt:21-27` `allowDate` (R44.4). The move service (in `WeekPlannerService` or a small
   `MoveService` in `core/.../planner/`): the R44.3 order and checks; it reads the clock once.
5. `ProposalService.kt:34`, `AdjustService.kt:72`, `WeekViewService.kt:134`: USER lasts its local day like CHAT.
   `ProposalService.accept` passes `allowDate = trigger == USER` to the validator.
6. `app/.../persistence/JdbcWeekPlanRepository.kt`: insert (`:368-371`) and read the `change_date`; `acceptProposal`
   (`:396-425`) per R44.5 (both dates locked, `plan_date` written, MOVED on a date or start change).
7. `app/.../web/WeekController.kt` (after the PATCH at `:85-99`): `POST /api/week/workouts/{id}/move` with body
   `MoveRequest(date: LocalDate)`; `WeekResponse.kt:114` `ProposalChangeResponse` + `date`, mapping `:144`.
8. Tests: the R44.9 list.

**B19 (ADR 0015 K14-K18).**
1. `V43__strength_pin.sql` per K15 (copy V41's RLS/grant block; `afterMigrate.sql` grants every table already).
2. Core: the estimate and the best set in `core/.../strength/StrengthCoach.kt` (next to `topKg`/`volumeKg`, `:34-38`);
   `ExerciseSession` (`StrengthModels.kt:95-106`) + `e1rmKg`; `ExerciseSummary` (`:80-91`) + `pinned`, `e1rmKg`,
   `recent: List<RecentSet>`; `ExerciseDetail` (`:108-117`) + `pinned`. Port `StrengthPinRepository` in
   `core/.../port/StrengthPorts.kt`; the pin rules (limit 5, key must have a session) in `StrengthService`
   (`StrengthService.kt`; `recent` over all sessions, not the `:113-127` window). Overview order per K16.
3. App: `JdbcStrengthPinRepository` (plain SQL, `user_id` in every statement: `SqlUserIdHygieneTest`);
   `StrengthController.kt:25-52` the two pin routes; `StrengthResponse.kt:32-70` the new fields;
   `ApiExceptionHandler`: 409 `PIN_LIMIT`; `app/src/test/.../support/DataTables.kt` gains `strength_pin`.
4. Stub: nothing new (the stub's strength sessions, `garmin-stub/.../StrengthSessions.kt`, give the bench press five
   sessions; check it has ≥ 5 so `recent` is full in `backend-stub` once pinned).
5. Tests: the K18 list; `StrengthJsonShapeTest` rewrites `docs/adr/0015-fixtures/`.

**Acceptance (backend).** `cd backend && ./gradlew build test --rerun --console=plain` green, counts from
`*/build/test-results/{test,scenarioTest}/*.xml`; every named test exists and ran; no Garmin call from tests (WireMock
only); no new log line with a user id, date, exercise key or plan title; `allWarningsAsErrors` untouched.

## Web (`frontend/`, frontend-implementer)

**B23 (S8c, S9a).**
1. `lib/i18n/{nl,en}/status.ts` (`lead` :66-83, `act` :85-96, `because` :98-117): the B23 rows.
2. `lib/status.ts`: `sentence1` (`:180-226`) BEHIND branch (`:203`) per S8c.1-2; `sentence2` (`:229-250`): the
   behind act per S8c.3 where `act.NORMAL`, `act.GO` or `normalNoPlan` would be returned (`:248-249`), keyed on
   `hasPlan`. New pure helpers `becauseHref(s): string | null` and `becauseSpoken(t, s): string` (S9a table; the spot
   page title is the part label the spot page shows).
3. `components/status/VerdictHeader.tsx:196-200`: the because paragraph wraps its `RichText` in ONE `Link` (`href` =
   `becauseHref`, `aria-label` = `becauseSpoken`, trailing `<span aria-hidden> ›</span>` in `ink3`, ≥ 44 px target)
   when `becauseHref` is non-null; otherwise unchanged.
4. `components/status/DomainView.tsx:113-170` (RECOVERY cards, `m-${id}` sections at `:124`): `id="herstel-{id}"`,
   `tabIndex={-1}`; an effect after the cards render reads `location.hash` once, scrolls the card into view
   (`behavior: "auto"` under `prefers-reduced-motion: reduce`, else `"smooth"`) and focuses it.
5. Tests (`tests/status/copy.test.ts` and a DomainView test): the S8c.4 and S9a lists; 200 % at 320 CSS px without
   horizontal scroll for the verdict with the link.

**B10 + B20 (S16c, D84).**
1. `lib/api.ts:1372-1382` `VerloopWeek` + `sports: VerloopSport[]` (absent → `[]`).
2. `components/status/VerloopView.tsx:170-217` `Weeks`: under `v3-w3`, per row the sport lines (at most 3 + "+{n}
   andere"), the sport name from `formatTypeKey` (`lib/workouts.ts:17`, long names), km via `formatNumber(m / 1000,
   1)`, load whole; no line when `sports` is empty.
3. `components/workouts/WorkoutList.tsx:28, :148-166`: the when line gains " · {h:mm}" (the app's `rowMeta` format:
   a `formatHoursMinutes` in `lib/format.ts` if none exists); the Afstand cell gets a second line `workouts.list.pace`
   for the D84 pace types (a `PACE_TYPES` constant in `lib/workouts.ts` with an ADR comment; ≥ 100 m, pace ≤ 30:00,
   `formatPace` `:33-37`), with `aria-label` `paceSpoken`.
4. Tests: sport lines (order, cap, absent parts, empty week), the duration in the row, pace only for run/walk types
   and inside the bounds; 200 % at 320 px for Verloop and Trainingen.

**B11 (R44).**
1. `lib/api.ts`: `ProposalChange.date?: string | null`, trigger `"USER"`; `moveItem(id, date)` next to
   `patchItemStatus` (`:2051-2060`).
2. `lib/i18n/{nl,en}/week.ts`: the five §10 rows; `tests/weekWordsParity.test.tsx` green.
3. `lib/planWeek.ts`: `proposalTitle` (`:171`) USER → `proposal.moveTitle` first; `proposalWhy` (`:165-170`) USER →
   ""; `proposalLines` (`:138-161`) with `c.date`: the next line carries the new day, `instead` the old day. A pure
   `moveTargets(week, item, now)` (R44.7 day list) with unit tests.
4. `components/week/Day.tsx` `WorkoutRow` (`:97-201`): a movable row is expandable (`:132`); in the expanded block
   (`:161-197`) the `item.move` text button (label `item.moveSpoken`), opening a dialog titled `move.title` with the
   day rows; outcomes per R44.7. `ProposalCard.tsx` needs no change beyond the words helpers.
5. Tests: the action shows only for a movable row; the day list (no own day, today only before the start, nothing
   past the plan week); 200 → card with "Verplaatsen?" and the two days; 422 keeps the dialog with the line; 409
   reloads; accept/keep as before; focus returns to the row's button when the dialog closes; Esc closes.

**B19 (K14-K17).**
1. `lib/api.ts:1466-1520` strength types + the new fields; `pinExercise`/`unpinExercise`.
2. `lib/i18n/{nl,en}/strength.ts`: the B19 rows.
3. `components/strength/StrengthView.tsx:128-146`: the Vastgezet section above the list; pinned exercises leave the
   list. `components/strength/ExerciseView.tsx` + `LatestSessions.tsx`: the switch row (tap = saved, revert on
   failure, 409 → `pin.limit`), " · geschat max …" on session rows, the explain line.
4. Tests: pinned section order and its absence; the recent line (bodyweight, fewer than 5); the switch's save, revert
   and 409; 200 % at 320 px.

**Fixtures (`tools/fixtures/`, the web builder owns them this batch; update `tools/fixtures/README.md`).**
- B23: new scenario `behind-normal`: `GET_status.json` = `_base`'s with call NORMAL (OK, readiness 83), lead
  `{RECOVERY, BEHIND}`, `recovery.state` BEHIND, HRV `off`/`farOff` true (range BELOW), RHR and BB in range,
  `verdict.because` = `[SIGN_WORSE HRV]`; `GET_week.json` with no planned session today (so the act is
  `behindNoPlan`). The other branches are unit tests.
- B10/B20: `_base/GET_status.json` `weeks[].sports` for all 8 weeks: the current week running 2 (14 200 m, load
  210), walking 3 (5 200 m, load null), strength_training 1 (no distance, load 45); one earlier week with four types
  (the "+1 andere" case); one week `[]`. `_base/GET_workouts.json` keeps its walks and runs (check they have distance
  and duration; add one `hiking` row if none).
- B11: `accepted/POST_week_workouts_N_move.json` = the accepted week with an OPEN `USER` proposal (`source FALLBACK`,
  `why ""`, `change.date` two days ahead); new scenario `move-refused` (`GET_week.json` = `accepted`'s,
  `POST_week_workouts_N_move.json` = 422 `MOVE_NOT_VALID`).
- B19: `_base/GET_strength.json` with two pinned exercises (bench press with five `recent`, one 6-rep heavy set;
  one bodyweight exercise with `e1rmKg` null) before the rest; `_base/GET_strength_exercises_BENCH_PRESS.
  DUMBBELL_BENCH_PRESS.json` + `pinned` and `e1rmKg` per session; `PUT_` and `DELETE_strength_exercises_BENCH_PRESS.
  DUMBBELL_BENCH_PRESS_pin.json` answering the exercise; new scenario `strength-pin-limit` answering the PUT 409
  `PIN_LIMIT`.

**Acceptance (web).** `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` green.

## App (`mobile/`, mobile-implementer)

**B23 (S8c, S9a).**
1. `shared/.../i18n/V3Dict.kt` (NL `:338` area, EN `:657` area; the interface at `:55`, `:68`, `:80`): the B23 rows.
2. `shared/.../text/StatusText.kt`: `sentence1` (`:218-253`) BEHIND branch (`:235`) per S8c; `sentence2`
   (`:256-273`) the behind act where `t.actNormalNoPlan` / `t.act[level]` would be returned (`:270-271`); pure
   `becauseTarget(status): String?` (a `TodaySub` key per S9a) and `becauseSpoken(status, lang)`, with commonTest
   tests in `StatusTextTest.kt`.
3. `ui/.../screens/today/TodayScreen.kt`: `TodaySub.DomainPage` (`:154`) + `focus: String? = null`; `parse`/`key`
   (`:160-185`) handle `herstel:hrv|rhr|bb`; the because line (`:563` wide, `:604` phone) becomes one clickable node
   (role link, `contentDescription` = `becauseSpoken`, trailing " ›" in `ink3`, ≥ 44 pt), no longer hidden from
   accessibility, calling `open(TodaySub.parse(target))`; the state sentences stay plain text.
4. `ui/.../screens/today/DetailV4.kt:84` `DomainPageV4` takes the focus; the matching card (`:129-178`) gets a
   `BringIntoViewRequester`, asked once when the page is composed.
5. iOS shell: `ui/src/iosMain/.../ScreenViewController.kt:693` `ShellTitle` (`herstel:` → `domainRecovery`);
   `iosApp/GarminCoach/GarminCoachApp.swift:1029, :1062-1070` `isDomain` and the picker binding use the part before
   ":" (switching writes the plain domain). `ui/src/commonTest/.../TabTest.kt:41` gains `herstel:rhr`.
6. Tests: the S8c.4 and S9a lists (commonTest), a ui jvmTest that the because node has a link role and its label and
   that a tap opens `herstel:hrv`; JVM snapshots of the `behind-normal` Vandaag (default and AX5) and of
   `herstel:rhr` (V4SnapshotTest, the RHR card in view).

**B10 + B20.**
1. `shared/.../api/StatusDto.kt:411` `VerloopWeek` + `sports: List<VerloopSport> = emptyList()`.
2. `shared/.../text/StatusPagesText.kt:102-121` `weeks()` builds the sport lines (pure, tested);
   `ui/.../screens/days/VerloopScreen.kt:284` draws them under the counts (wraps at AX sizes, never a fixed width,
   C8).
3. `shared/.../text/WorkoutText.kt:89-96` `rowMeta` + the pace part for the D84 types (a shared `PACE_TYPES` and a
   `formatPace` in `shared/.../format/Format.kt` next to `formatDuration` `:44`, mirroring the web's); the row's
   `contentDescription` (`ui/.../screens/workouts/WorkoutsScreen.kt:275`) uses `paceSpoken`.
4. Tests: as the web's; snapshots of Verloop (default, AX5) and Trainingen with a run and a walk.

**B11.**
1. `shared/.../api/PlanDto.kt:360` `ProposalChange` + `date: String? = null`; `ProposalTrigger` + `USER`;
   `api/GarminCoachApi.kt:370` area `moveItem(id, date)`; `state/PlanStore.kt` `move(item, date)` (like
   `acceptProposal` `:231-247`: success replaces the week, 422 → a refusal state, 409 → reload).
2. `shared/.../i18n/PlanDict.kt` (NL and EN): the five rows; `PlanWordsParityTest` green.
3. `shared/.../text/PlanText.kt:370-371` `proposal()`: USER title, no why, both days; a pure `moveTargets` with tests.
4. `ui/.../screens/plan/PlanParts.kt:152` `WorkoutRow`: the action in the expanded block (`:196` area, next to the
   status track); a sheet (the app's existing sheet component) with the day rows; outcomes per R44.7.
5. Tests: the web's list (store and ui jvmTest); snapshots of the expanded row with the action, the day sheet and the
   USER card (default, AX5).

**B19.**
1. `shared/.../api/Dto.kt:740` area: the new strength fields (`pinned = false`, `e1rmKg = null`, `recent =
   emptyList()`); `GarminCoachApi.kt:222-232` the two pin calls; `state/StrengthStore.kt` pin/unpin with revert.
2. `shared/.../i18n/StrengthDict.kt`: the B19 rows.
3. `ui/.../screens/strength/StrengthScreen.kt:86-98`: the Vastgezet section above the exercises;
   `StrengthExerciseScreen.kt`: the `GcToggleRow` switch, " · geschat max" on session rows, the explain line.
4. Tests: the web's list; snapshots of Kracht with pins and the exercise page (default, AX5).

**Acceptance (app).** `cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g` green
(iOS targets included; not while another iOS build runs). The Swift change compiles in the iOS build; a simulator
check of the Herstel focus (push from the because line, Back, switch domains) with the device tools against
`fixture-server --scenario behind-normal`, reported in the hand-back.

## Design review (ui-ux-designer, required)

Before the leads merge, the designer reviews screenshots from the scenarios above (web 390 px and 200 %; app default
and AX5, light and dark) for:
- **B23:** Vandaag `behind-normal` (the lead, the act, the because link and its " ›", wide and phone placement) and
  the Herstel page opened at a metric; check the D83 words against the anti-pattern "copy that contradicts the call".
- **B10/B20:** Verloop's week rows with sport lines (incl. "+1 andere" and an empty week) and Trainingen rows with
  duration and pace.
- **B19:** Kracht with the Vastgezet section and the exercise page with the switch and the estimates.
- **B11** is a visual change too (the row action, the day list, the "Verplaatsen?" card): same review.
Placement within the rulings is the designer's to adjust; a word change goes back to the architect.

## Architect at integration

- `docs/user-tests/2026-12-02-backlog-plan.md` §5 status; `docs/next-levels.md` (B10, B11, B19, B20, B23 leave the
  open list); README: the strength section gains one line on pins and the estimate; the retro.

## Acceptance per item

- **B23:** with `behind-normal` Vandaag reads "Gewone dag" · "Je HRV ligt vandaag flink onder je normaal. Je kunt
  gewoon trainen; houd het rustig als het zwaar voelt." · "Vooral door ● HRV onder je normaal. ›"; the line is one link
  ("…Opent Herstel.") that opens Herstel with the HRV card in view and focused (web) / in view (app); under an EASY
  call the lead stays "Je herstel loopt achter."
- **B10/B20:** each Verloop week row lists its sports, e.g. "Wandelen 3 keer · 5,2 km" and "Hardlopen 2 keer ·
  14,2 km · belasting 210"; a Trainingen run row reads "za 21 nov · 0:43 · 7,5 km · 5:44 /km" (app) and the web row
  shows the same duration and pace; a ride shows no pace.
- **B11:** on a future planned session "Verplaats naar…" → "do 3 dec" → the card "Verplaatsen?" with the new and the
  old day → "Pas het plan aan" → the session is on Thursday, marked "verplaatst"; a day that breaks a guardrail answers "Dat
  past niet in je week. Kies een andere dag."
- **B19:** pinning bench press on its page puts it under "Vastgezet" on Kracht with "geschat max … kg" and its last
  five best sets; a sixth pin is refused with "Je kunt 5 oefeningen vastzetten. Maak er eerst een los."; the
  exercise page shows the estimate per session.
