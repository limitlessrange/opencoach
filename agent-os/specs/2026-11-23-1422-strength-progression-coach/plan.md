# Strength progression coach — plan

## Context

The user trains strength with Garmin workouts on the watch (e.g. dumbbell bench press 18 kg). When they finally lift
20 kg they have to notice it themselves and edit the workout by hand. They asked for automatic updates, but the Garmin
Personal API is read-only (0 write endpoints; Training API program closed), so GarminCoach cannot change the watch
workout. Agreed direction: GarminCoach becomes a **coach that tells you when and what to change**.

Data is already there: all 28 local `strength_training` activities carry `summarizedExerciseSets` (per exercise: sets,
total reps, `maxWeight` in grams, volume) in `activity.summary_raw` — unmapped today. The planned weights come from a
new read-only endpoint `GET /activity-service/activity/{id}/workouts` (`WorkoutStepDTO.exerciseWeightValue`,
`durationType/Value`, `exerciseCategory/Name`), already in the upstream spec.

So-what sentence: *"GarminCoach tells you when to add weight, and which Garmin workout still has the old number."*

## Decisions (from shaping)

- Advice only; nothing is written to Garmin. No LLM; computed on read in `core` (like episodes, ADR 0009).
- Scope v1: (1) "update your Garmin workout" advice (planned step weight < what you should lift next),
  (2) "time to add weight" double progression (every set at the top of the rep range at the planned weight →
  next weight = + step), (3) per-exercise progress page (top weight + volume, two small multiples, ink).
- Rep range + step: from the Garmin workout step when one ran (`durationType=REPS`), else default 3 × 8–12, +2 kg;
  editable per exercise in GarminCoach.
- Advice actions: **Done** / **Dismiss** (tap = saved, D2/D3; revert + "Niet opgeslagen · Opnieuw" on failure).
  "Update workout" advice also **auto-resolves** when a later session's planned weight equals the suggestion.
- Placement: "Kracht" page pushed from Trainingen (web `/workouts/strength`, app route from WorkoutsScreen) +
  one line on Vandaag when advice is open. Five tabs unchanged.
- Web + iPhone app in the same level. Visuals: none; ui-ux-designer designs within v4 "Steen en inkt".
- Deferred: recovery-aware hold/deload (HRV/readiness), plateau advice, exercise-swap suggestions.

## Task 1: Save spec documentation

Create `agent-os/specs/2026-11-23-1422-strength-progression-coach/` with:
- **plan.md** — this plan
- **shape.md** — scope, decisions above, context (no visuals; references; product alignment: mission "used to adjust
  workouts", roadmap "Personal API is read-only, nothing pushed to the watch"; "so what" lead)
- **standards.md** — full text of: global/module-boundaries, backend/kotlin-style, backend/rest-api,
  backend/time-and-clock, database/migrations, database/raw-plus-parsed, garmin/adding-an-endpoint, garmin/sync-model,
  testing/garmin-fixtures, testing/test-levels, frontend/api-layer, frontend/ui-states, frontend/design-anti-patterns;
  pointer to `docs/design/v4/system.md` + `decisions.md` (D2, D3, D6, D7, D12, D23, D24, D26, §4, §6, §10)
- **references.md** — check-in (V6, `CheckinController`, `CheckInPanel.tsx:50-114`), journal moments dismiss
  (`JournalController`, `dismissMoment` `lib/api.ts:1009`, `TodayStore.dismissMoment` `Stores.kt:171`), detail fetch
  enrichment (`ActivityEnricher.kt:26-72`, V2), route backfill (`RouteBackfill.kt`, V7) for FIT re-decoding,
  `JdbcWorkoutQueries.kt`, charts (`DetailCharts.tsx` `LoadMultiples:162`, `RangeControl` in `DomainView.tsx:68`;
  mobile `DetailV4.kt` `LoadSmallMultiples:373`)

## Task 2: ADR 0015 — strength progression coach (architect)

`docs/adr/0015-strength-progression-coach.md` with rulings (K1…):
- Exercise identity = Garmin `category` + `subCategory` (fallback category); labels: NL/EN table for common
  exercises, humanised enum otherwise.
- Units: `maxWeight` grams (observed), `exerciseWeightValue` kg — verify against the first real sync before ruling final.
- Double-progression rule on aggregate sets: "all sets at top" = `maxWeight ≥ planned` ∧ `volume == reps × maxWeight`
  (every rep at top weight) ∧ `reps / sets ≥ repHigh`. Per-set FIT `SetMesg` decoding is a spike (Task 3) and replaces
  the aggregate rule only if real FIT files contain set messages.
- "Lifted heavier than planned" → suggestion = lifted weight (no step on top).
- Advice id = stable hash(kind, exercise, source activity); state DONE/DISMISSED stored; resolved advice hidden.
- REST contract (fixed): `GET /api/strength` (open advice + exercise list with last top weight, sessions, trend),
  `GET /api/strength/exercises/{key}?range=` (series), `PUT /api/strength/exercises/{key}/settings`
  (repLow, repHigh, stepKg), `PUT /api/strength/advice/{id}/done|dismiss`, `DELETE /api/strength/advice/{id}` (undo).
  Shared JSON fixtures in `docs/adr/0015-fixtures/` (pattern of ADR 0014) consumed by backend, web and mobile tests.

## Task 3: Backend (backend-lead → backend-implementer, reviewer)

1. Endpoint per `adding-an-endpoint`: client method `activityWorkouts(id)` in `GarminPersonalApiClient.kt` (next to
   `activityDetail`, via `fetchList`), fixture + `FixtureContractTest` case, `GarminPersonalApiClientTest`, app fixture
   copy + `GarminStubs.FIXTURE_ENDPOINTS`, `ContractSpec` endpoint.
2. `V10__strength.sql`: `activity.workouts_status/attempts/error` (PENDING only for `strength_training`, backfilled for
   existing rows like V2; pending index extended); `activity_workout_step` (parsed + raw jsonb, natural key
   activity_id + workout index + step index); `exercise_set_summary` (parsed from `summary_raw`, backfilled in the
   migration); `strength_exercise_setting`; `strength_advice_state`.
3. Sync: `PendingActivity.needsWorkouts`, third `fetch(...)` in `ActivityEnricher`, `GarminDataSource.activityWorkouts`,
   repository save/mark/record; mapping in `GarminClientDataSource`; summary upsert also writes exercise set rows.
4. Spike: `SetMesgListener` on 2–3 locally stored FIT files (`activity_file.fit`) — record result in the ADR.
5. Core `strength/`: `StrengthCoach` (pure, Clock-injected) computing advice + exercise series from ports
   `StrengthQueries` (reads) and `StrengthRepository` (settings, advice state); unit tests with fakes per rule.
6. App: `JdbcStrengthQueries`, `JdbcStrengthRepository`, `StrengthConfiguration`, `StrengthController` +
   `StrengthResponse`; Testcontainers tests + `StrengthJsonShapeTest` against ADR fixtures; Today line field
   (contract addition announced by the architect).
7. Stub: `summarizedExerciseSets` on stub strength sessions, workouts route in `StubServer`, scenario "bench hits
   target" (planned 18 kg, lifted 3 × 12 at 18 → advice 20 kg; later session lifted 20 with workout still 18 →
   update-workout advice), `StubContractTest` + scenario test.

## Task 4: Web (frontend-lead → frontend-implementer, ui-ux-designer review)

`app/workouts/strength/page.tsx` + `[key]/page.tsx`; `components/strength/` (advice cards with outline Done/Dismiss,
exercise rows ›, settings sheet for rep range/step, progress page with two small multiples + extracted
`RangeControl`); door from WorkoutList; Vandaag line; `lib/api.ts` types; `lib/i18n/{nl,en}/strength.ts`; Vitest tests
incl. fetch-stub revert path, ADR fixture test, Dutch copy test; designer screenshots via `tools/screenshot.mjs`.

## Task 5: iPhone app (mobile, ui-ux-designer review)

`Dto.kt` + `GarminCoachApi.kt` calls; `StrengthStore` in `AppStores` (ActionStatus, 1.2 s re-read);
`screens/strength/` (list + exercise detail with `LoadSmallMultiples` pattern); routes in `ScreenViewController.kt`;
`StrengthDict` NL/EN; snapshot fixtures + path cases; `AdrFixturesTest`; simulator shots via device tools.

## Task 6: Integrate, review, close out (architect)

Final reviewer pass on the merged tree, smoke on the stub stack, README/next-levels update, deferred items recorded,
retro (`agentic-specialist`) → `docs/retros/NNN-strength-coach.md`.

## Verification

- Backend: `cd backend && ./gradlew build --rerun-tasks --console=plain`; counts from `*/build/test-results/test/*.xml`
  (Docker running for app tests).
- Frontend: `cd frontend && npm run lint && npm run typecheck && npm test && npm run build`.
- Mobile: `./gradlew :shared:allTests :mobile-ui:snapshots`, XCUITest against the stub.
- E2E: stub stack (`docker compose --profile stub up -d --build …` → :13001): Trainingen → Kracht shows "add weight
  18 → 20 kg" and "update Push A 18 → 20 kg"; Done/Dismiss persist across reload; Vandaag line appears/disappears.
- Real data (read-only, local DB): advice computed for the 28 existing sessions looks plausible to the user.

## Amendment (2026-11-23, after the FIT spike)
The stored FIT files already carry the Garmin workout that was run (`workout`, `workout_step` with planned reps and
kg) and every set (`set`: reps, kg, `wkt_step_index`): 28/28 sessions have sets, 24/28 a workout. So Task 3 item 1
(new `/workouts` endpoint) is dropped; instead a `FitStrengthDecoder` + `StrengthBackfill` (route-backfill pattern)
fill V10 tables. Exact rules and the REST contract: `docs/adr/0015-strength-progression-coach.md`, fixtures in
`docs/adr/0015-fixtures/`.
