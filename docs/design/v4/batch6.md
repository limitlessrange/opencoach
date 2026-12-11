# Backlog batch 6 brief: the owner's real use of 2026-12-04 (meal first in "Eerder toegevoegd", the note sees the morning run)

- Status: **binding brief** (architect, 2026-12-04). Backlog plan §4 batch 6: **B24** and **B25**, both from the
  owner's real use on 2026-12-04. Owner directive: empty the backlog; each item in its smallest sound form.
- Rulings (the source; this file only lists who does what and where):
  - **B24** "Eerder toegevoegd" puts the picked meal's items first: ADR 0022 **F29** (+ the §7 REST line); design
    **D87**; `docs/design/v4/food-same.md` §4 "Meal first". Owner decision "Meal first" (asked and answered).
  - **B25** the daily note goes stale when a workout of its date (or its feel) arrives after it, and mentions a workout
    done today: ADR 0027 **N4** (amends N3 and §6); ADR 0021 §2 `history` line (`relative`).
- **Schema:** `V44__activity_first_synced_at.sql` (N4 c). B24 has none. Batch 7 starts at V45.
- **REST:** additive. `GET /api/food/recent` items gain `slots` (F29.1). B25 has no REST change. The clients decode an
  absent `slots` as empty (an older server looks as before), so the order of shipping does not matter; they ship
  together anyway.
- **Words: none.** No row is added to or changed in a table a parity test parses (ADR 0022 §10:
  `foodWordsParity.test.tsx`, `FoodWordsParityTest`; ADR 0027 §8). The group break of B24 has no label (F29.7); the
  B25 text is an English model instruction (N4 f), not a word of the app.

## Order and parallelism

Three builders in parallel, each in its own worktree; the clients build against the fixture server (the contract is
fixed above), so they do not wait for the backend.
- **Backend:** B25 (V44) → B24 (no migration), each its own commit.
- **Web and app:** B24 only, one commit each.
- **Fixtures** (`tools/fixtures/`): the **web builder** adds them (one owner); the app builder uses them.
- **Real-shaped data.** Both client builders check the new order against `tools/fixtures/_base/GET_food_recent.json`
  (below), not only against hand-made unit-test objects; screenshots for the design review come from it.
- **Merge order** at integration: backend, web, app; then one full verification on the merged tree.

## Backend (`backend/`, backend-implementer)

Read first: `agent-os/standards/` (persistence, testing, multi-user), ADR 0019 (RLS, `user_id` in every statement),
ADR 0027 N1-N4, ADR 0022 F20 and F29.

**B25 (ADR 0027 N4).**
1. `V44__activity_first_synced_at.sql` per N4 c (comment header in the V9/V43 style: what, why, no backfill).
2. `app/.../persistence/JdbcActivityRepository.kt:33-85` `upsertSummaries`: `first_synced_at` in the INSERT column list
   and VALUES (`:syncedAt`), NOT in the DO UPDATE SET list (`:44-59`).
3. `core/.../port/WorkoutQueries.kt` (next to `startingOnLocalDate`, `:35-36`): `latestChangeOn(userId, date, from,
   toExclusive): Instant?` with its KDoc per N4 d. `app/.../persistence/JdbcWorkoutQueries.kt` (next to `:70-77`): the
   one statement of N4 d. Fakes: `core/src/test/.../workout/WorkoutFakes.kt` (`FakeWorkoutQueries`: a settable
   map date → instant), `app/src/test/.../web/WorkoutTestFakes.kt`, and the implementation in
   `core/src/test/.../planner/OccurrenceMatchTest.kt`.
4. `core/.../planner/DailyNoteService.kt`: constructor `workouts: WorkoutQueries` after `messages` (`:48-60`);
   `stale` (`:93-98`) per N4 b (interval, then message, then `workouts.latestChangeOn(userId, stored.date, from, to)
   > stored.writtenAt`, reusing the `from`/`to` instants it already computes); `DailyNotePrompts` (`:175-217`): the
   `TODAY_DONE_RULE` constant verbatim from N4 f, appended after `DONE_RULE` (`:207`), and the MORNING line (`:199`)
   verbatim from N4 f. Wiring: `app/.../config/CoachConfiguration.kt:198-211`. The KDoc of the class (`:37-47`) names
   N4.
5. `core/.../planner/CoachContext.kt:91-95`: each `last14Days` entry gains `"relative"` from
   `DayWords.relative(h.date, s.today)` when non-null (only "today" and "yesterday" can occur), placed after `date`.
6. Tests: the N4 h list. The core ones in `DailyNoteServiceTest` (the fixture at `:76-93` gains the workout fake) and
   the context one in `CoachFeelContextTest` (or a `CoachHistoryRelativeTest` next to it). App: `JdbcActivityRepositoryTest`,
   `JdbcWorkoutQueriesTest`, a `ActivityFirstSyncedMigrationTest` like `StrengthPinMigrationTest`, and the new
   `app/src/test/.../coach/CoachNoteFollowsTheRunEndToEndTest.kt`: setup as `ActivityPollEndToEndTest` (WireMock as
   Garmin, `MutableClock`, `scheduler.snapshotRun()`, `garmincoach.sync.zone=UTC`) plus `CoachNoteEndToEndTest`'s
   `SwitchableModels`, coach profile and `coachExecutor` idle. Script: 08:30 the coach is on and the model answers
   "Vandaag staat er geen training op de planning."; GET note → WRITING → idle → READY with that text and no run in
   the request's context. The search now returns a run that started 07:00 the same day; 10:20 the tick stores it
   (`first_synced_at` = 10:20). 10:21 GET → WRITING; idle; GET → READY with the second answer; the model saw exactly
   two DAILY_NOTE requests and the second one's system text holds the run (`"type":"running"` and `"relative":"today"`
   in `last14Days`) and `TODAY_DONE_RULE`; a further GET at 10:40 with nothing new makes no model call. Use a
   synthetic activity body like `ActivityPollEndToEndTest.newRun` (never real data).
7. `DataMinimisationEndToEndTest` stays green unchanged (no new field leaves the server; check that its "no Garmin raw
   field" list would catch `first_synced_at` if it ever appeared, and add the column name to it if it is a list of
   names).

**B24 (ADR 0022 F29).**
1. `core/.../food/FoodEntries.kt:160-179` `RecentItem` + `slots: Set<FoodSlot> = emptySet()`.
2. `core/.../food/FoodService.kt:180-209` `recent` per F29.2: a slot set per key, filled from every scanned entry that
   passes the same filters as the item (fixed-meal entries skipped, OWN only with the live product and its unit,
   PLANNED under its MEALIE key); after `limit` distinct items no new key is added, the scan goes on only to fill the
   kept keys' slots (the `break` at `:206` goes). The items keep their first-seen (newest) values and order.
3. `app/.../web/FoodResponse.kt:185-202` `RecentItemResponse` + `slots: List<String>` (enum order), mapping `:233-234`.
4. Tests: the F29.8 core and app list (`FoodServiceTest`, `OwnProductEntriesTest`, `FoodEndToEndTest`).

**Acceptance (backend).** `cd backend && ./gradlew build test --rerun --console=plain` green, counts from
`*/build/test-results/{test,scenarioTest}/*.xml`; every named test exists and ran; no Garmin call from tests (WireMock
only); no new log line with a user id, date, activity id or food name; `allWarningsAsErrors` untouched.

## Web (`frontend/`, frontend-implementer)

**B24 (F29, D87).**
1. `lib/api.ts:2495-2513` `FoodRecentItem` + `slots?: FoodSlot[]` (absent = `[]`).
2. `lib/food.ts` (next to `recentInput`, `:239`): a pure `mealFirst(items: FoodRecentItem[], slot: FoodSlot | null):
   { item: FoodRecentItem; index: number; breakBefore: boolean }[]` per F29.3 (`index` = the position in the server's
   list; `breakBefore` true only on the first item of group B when both groups have items; unknown slot strings
   ignored).
3. `components/food/SearchPane.tsx:420-449`: render `mealFirst(recent, plusSlot)`; `plus(r, index)`, `plusBusy`,
   `plusError` and the `<li>` key use the server `index` (F29.4); the first B `<li>` gets `className="fa-rest"`. The
   picker's `onChange` (`:419`) stays as it is: the re-sort follows from `plusSlot`, with no request.
4. `components/food/food.css:207-208`: `.fa-rows > li.fa-rest { margin-top: 12px; }` (the `li + li` hairline already
   draws the line; nothing else).
5. Tests: `tests/food/lib.test.ts` the pure cases of F29.8 (`mealFirst`); a new `tests/food/RecentMealFirst.test.tsx`
   (or in `FoodSame.test.tsx`): the re-sort without a request (count the `/api/food/recent` calls), the "+" after a
   re-sort posts the item it sits on with the picked slot, the spinner and the failure line follow that item, the
   break adds no list item and no focusable or named element and the DOM order is the visual order, an older answer
   without `slots` renders as before; 200 % at 320 CSS px without horizontal scroll.

**Fixtures (`tools/fixtures/`, the web builder owns them; update `tools/fixtures/README.md`).**
- `_base/GET_food_recent.json`: every item gains `slots`: Havermout `["BREAKFAST"]`, Halfvolle melk
  `["BREAKFAST", "DINNER"]`, Volkoren brood `["LUNCH"]`, Griekse yoghurt 10% `["BREAKFAST", "SNACK"]`, Energiebol
  `["SNACK"]`, Koekje `["SNACK"]`. So Avondeten gives one item, the break, five; Ontbijt three, the break, three; Lunch
  one, the break, five.
- The web and app fixture-decode tests (`WebFoodFixturesTest`, `FoodDecodeTest`) stay green; the app's commonTest
  `Fixtures.foodRecent` gains the same `slots`.

**Acceptance (web).** `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` green.

## App (`mobile/`, mobile-implementer)

**B24 (F29, D87).**
1. `shared/.../api/FoodDto.kt:273-294` `FoodRecentItem` + `slots: List<MealSlot> = emptyList()` (`MealSlot` is the
   lenient enum of `PlanDto.kt:52`; `UNKNOWN` never matches a picked meal).
2. `shared/.../text/FoodText.kt` (next to `recentLine`, `:541`): a pure `mealFirst(items, slot: MealSlot?):
   List<RecentRowSpec>` with `item`, `index` (server position) and `breakBefore`, the same cases as the web's.
3. `ui/.../screens/food/FoodAdd.kt:351-376` `RecentList`: iterate `FoodText.mealFirst(items, slot)` (the collected
   `recentSlot`, `:354`; it holds the clock's default from the open, `FoodStores.kt:675`); before a `breakBefore` row a
   `Spacer(Modifier.height(12.dp))` and `Hairline()` (`components/Basics.kt:67`; a Canvas, no semantics); `index in
   busy`, `index in failed`, `add.addRecent(index, i)` and `recentAddTag(index)` (`FoodSame.kt:61`) with the server
   index. `FoodStores.kt:1060-1138` needs no change beyond KDoc ("positions" = positions in the server's list).
4. Tests: commonTest the pure `mealFirst` cases (in `FoodTextTest.kt` or a new `RecentMealFirstTest.kt`);
   `FoodSameTest` (store): picking another meal makes no second `/api/food/recent` request (the `:421` pattern), and a
   "+" after a re-sort posts the item it sits on with the picked slot; ui jvmTest (`FoodSameUiTest`): the semantics
   tree has no node for the break and the rows' order in the tree equals the drawn order, the busy "+" stays on its
   item after a re-sort; JVM snapshots (`FoodSameSnapshotTest`) of Zoeken with the `_base` list on Avondeten and on
   Ontbijt (default and AX5, light and dark).

**Acceptance (app).** `cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g` green
(iOS targets included; not while another iOS build runs). No Swift change.

## Design review (ui-ux-designer, required for B24)

Before the leads merge, the designer reviews screenshots from `_base` (web 390 px and 200 %; app default and AX5, light
and dark): Zoeken before a search with Avondeten (one item, the break, five) and Ontbijt picked, and another day with no
meal picked (no break). Check that the break reads as a group break and not as one more row line (web: the gap; app:
the line), that it never looks like a heading without words, and the anti-pattern list. Placement and the gap's size
are the designer's to adjust; a label (a word) goes back to the architect (F29.7). B25 has no visual change.

## Architect at integration

- `docs/user-tests/2026-12-02-backlog-plan.md` §5 status; `docs/next-levels.md` (B24 and B25 leave the open list if
  they were added); the retro.

## Acceptance per item

- **B24:** with `_base`, the add flow's Zoeken on "Maaltijd: Avondeten" lists Halfvolle melk, then the break, then
  Havermout, Volkoren brood, Griekse yoghurt 10%, Energiebol, Koekje; switching to Ontbijt shows Havermout, Halfvolle
  melk, Griekse yoghurt 10%, the break, Volkoren brood, Energiebol, Koekje at once with no request; "+" on Havermout
  then adds it to Ontbijt ("Havermout toegevoegd bij ontbijt."); VoiceOver and the keyboard pass from the picker
  through the rows in that order without stopping on the break; another day with no meal picked shows the server's
  order without a break.
- **B25:** the end-to-end test above is green; in real use, a morning note written before a run reaches the server is
  rewritten at the first Vandaag load at least 10 minutes after the note and after the poll stored the run, and the new
  note mentions the run ("Je hebt vandaag al 45 minuten hardgelopen…", wording the model's), and its feel once given.
