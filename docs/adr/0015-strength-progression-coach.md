# ADR 0015: Strength progression coach (when to add weight, which Garmin workout to update)

- Status: accepted (main as architect, 2026-11-23).
- Owners: architect (this ADR, REST contract); backend (core `strength/`, garmin-client FIT decoder, app adapters,
  V10, stub); web (`frontend/`) and the app (`mobile/`): all copy, NL + EN.
- Spec: `agent-os/specs/2026-11-23-1422-strength-progression-coach/` (shape.md has the user's words).
  Design: `docs/design/v4/system.md` + `decisions.md` (binding for both clients).

## Context
The user plans strength work as Garmin workouts on the watch (e.g. "Kracht Blok 1 - Dag B": dumbbell bench press
18 kg × 12). When they finally lift 20 kg they must notice it themselves and edit the Garmin workout by hand. The
Personal API is read-only (no write endpoint; the business Training API is closed), so GarminCoach cannot change the
watch workout. It tells the user **when to add weight** and **which Garmin workout still has the old number**.

Principles carried over from ADR 0014: codes and numbers, never sentences (copy is the clients'); computed on read,
deterministic, no LLM; `Clock` read once per request; dates local to `garmincoach.sync.zone`; every rule lives in the
backend, once. **Additive only**: no existing endpoint, field or enum changes.

## Evidence (spike on the user's local DB, 2026-11-23, read-only; FIT SDK 21.222.0)
- 28 `strength_training` activities, all with a stored FIT file (`activity_file.fit`).
- **Every FIT file carries per-set data**: FIT `set` messages with `set_type` (ACTIVE=1 / REST=0), `category[]`,
  `category_subtype[]`, `repetitions`, `weight` (kg, SDK-scaled), `duration`, `start_time`, `wkt_step_index`.
- **24 of 28 carry the Garmin workout that was run**: `workout` (`wkt_name`, e.g. "Kracht Blok 1 - Dag B") and
  `workout_step` messages (`duration_type` REPS + `duration_reps` = target reps, `exercise_category`, `exercise_name`,
  `exercise_weight` kg = planned weight; `REPEAT_UNTIL_STEPS_CMPLT` steps carry the round count). Sets link to steps
  via `wkt_step_index`. The 4 free sessions have sets without step links.
- Example ("Vrijdag - Lower Body"): step 12 = category 8 name 23, REPS 10, planned 40 kg; three ACTIVE sets of 10 reps
  at 30 kg linked to step 12. Step 8 and 9 are the same exercise (left/right) in one round.
- Free sessions: `category[]` holds up to three candidates (Garmin's auto-detect); `65534` = unknown.
- `summarizedExerciseSets` in `activity.summary_raw` only has totals per exercise. Not used.

**Consequence: no new Garmin endpoint.** The planned `GET /activity-service/activity/{id}/workouts` is not needed;
everything comes from FIT files we already download (ADR 0009 §6 re-decoding precedent: `RouteBackfill`).

## Decisions

### 1. Decoding (garmin-client, no Spring)
`dev.opencoach.garmin.fit.FitStrengthDecoder.decode(fit: ByteArray): FitStrength` with
`FitStrength(workoutName: String?, steps: List<FitWorkoutStep>, sets: List<FitSet>)`:
- `FitWorkoutStep(index, durationType: String?, targetReps: Int?, category: String?, exerciseName: String?,
  weightKg: Double?, rounds: Int)`: `rounds` = the repeat count of the enclosing `REPEAT_UNTIL_STEPS_CMPLT` step
  (1 when not inside a repeat). Category and name as SDK enum NAMES (`BENCH_PRESS`, `DUMBBELL_BENCH_PRESS`); the name
  is looked up in the per-category SDK name class; unknown → null.
- `FitSet(seq, startTime: Instant?, category: String?, exerciseName: String?, reps: Int?, weightKg: Double?,
  durationSeconds: Double?, stepIndex: Int?)`: ACTIVE sets only, `seq` 0-based in file order. Category = the FIRST
  element of `category[]` (65534/invalid → null); name = the first element of `category_subtype[]` (65535 → null).
- A file with no `set` messages decodes to empty lists (not an error). A corrupt file throws.

### 2. Storage: V10 (the only migration)
```sql
ALTER TABLE activity ADD COLUMN strength_status text NOT NULL DEFAULT 'PENDING'
    CHECK (strength_status IN ('PENDING', 'DONE', 'NONE', 'FAILED'));
UPDATE activity SET strength_status = 'NONE' WHERE file_status IN ('UNAVAILABLE', 'FAILED');
CREATE TABLE strength_workout_step (
  activity_id bigint NOT NULL REFERENCES activity (activity_id) ON DELETE CASCADE,
  step_index integer NOT NULL, workout_name text, duration_type text, target_reps integer,
  category text, exercise_name text, weight_kg numeric(6,2), rounds integer NOT NULL DEFAULT 1,
  PRIMARY KEY (activity_id, step_index));
CREATE TABLE strength_set (
  activity_id bigint NOT NULL REFERENCES activity (activity_id) ON DELETE CASCADE,
  seq integer NOT NULL, start_time timestamptz, category text, exercise_name text,
  reps integer, weight_kg numeric(6,2), duration_seconds real, step_index integer,
  PRIMARY KEY (activity_id, seq));
CREATE TABLE strength_exercise_setting (
  exercise_key text PRIMARY KEY, rep_low smallint NOT NULL, rep_high smallint NOT NULL,
  sets smallint NOT NULL, step_kg numeric(4,2) NOT NULL, updated_at timestamptz NOT NULL);
CREATE TABLE strength_advice_state (
  advice_id text PRIMARY KEY, state text NOT NULL CHECK (state IN ('DONE', 'DISMISSED')),
  decided_at timestamptz NOT NULL);
```
- The FIT bytes are the raw record (raw-plus-parsed: they stay in `activity_file`, re-decodable); no jsonb copy.
- Saving is REPLACE per activity (delete steps + sets, insert, set `strength_status` DONE, one transaction).
  No sets and no steps → `NONE`. Decode error → `FAILED` (never retried, like routes).

### 3. Sync: `StrengthBackfill` (core `sync/`, mirrors `RouteBackfill`)
Runs after the stream loop next to the route backfill, no Garmin call: `pendingStrengthIds(limit)` =
`strength_status = 'PENDING' AND file_status = 'DONE'`, newest first, at most `maxStrengthDecodesPerRun`
(default 200, so the first run covers the whole history). Ports `StrengthBackfillRepository` + `fun interface
StrengthDecoder` (core types `StrengthSession(workoutName, steps, sets)`); adapter `FitStrengthDecoderAdapter` in
`app/garmin`. Interruption checked per item. Only the activity id is logged.

### 4. Rules (core `strength/StrengthCoach`, pure)
- **Exercise key** = `CATEGORY` or `CATEGORY.NAME` (SDK names, e.g. `BENCH_PRESS.DUMBBELL_BENCH_PRESS`). Sets
  without a category are ignored. Steps without a category are not exercises.
- **Session exercise** = the ACTIVE sets of one activity with one key. Only sets with `reps ≥ 1` and
  `weight_kg > 0` count for weight rules (bodyweight exercises: progress only, no advice in v1).
  - `topKg` = max weight; `workingSets` = sets at `topKg`; `volumeKg` = Σ reps × weight (all sets of the key);
    `reps` = Σ reps; `sets` = count.
- **Plan of a session exercise** (when its sets link to steps): `plannedKg` = max `weight_kg` of the linked steps;
  `targetReps` = max `target_reps` of the linked REPS steps; `targetSets` = Σ `rounds` of the linked steps.
- **Rep range and sets used** (K2): saved setting > the Garmin workout > default. Default `repLow 8, repHigh 12,
  sets 3, stepKg 2.0`. From the workout: `repHigh = targetReps`, `sets = targetSets`.
- **Target reached** = `count(workingSets) ≥ sets` ∧ every working set has `reps ≥ repHigh`.
- **Next weight** `nextKg` = `topKg + stepKg` when target reached, else `topKg`. Rounded HALF_UP to 0.25 kg.
- Advice uses only the **latest session** of each exercise, and only if it is ≤ 42 days before today.
  - Session ran a Garmin workout with `plannedKg` for this key and `nextKg > plannedKg` → **`UPDATE_WORKOUT`**
    `{workoutName, fromKg: plannedKg, toKg: nextKg, reason: TARGET_REACHED | LIFTED_HEAVIER}`
    (TARGET_REACHED wins when both hold).
  - Session without a plan for this key and target reached → **`ADD_WEIGHT`** `{fromKg: topKg, toKg: nextKg,
    reason: TARGET_REACHED}`.
  - Planned heavier than lifted: no advice in v1 (the progress page shows the planned line).
- **Advice id** = `KIND:exerciseKey:activityId` (stable; a newer session makes a new id, so a done workout edit
  "auto-resolves": the next session's `plannedKg` equals `nextKg` and no advice is made). Advice with a stored
  DONE/DISMISSED state is not returned as open.
- Order: `decidedAt`-free advice by session date desc, then exercise key.

### 5. REST contract (fixed)
`GET /api/strength`
```json
{ "advice": [
    { "id": "UPDATE_WORKOUT:BENCH_PRESS.DUMBBELL_BENCH_PRESS:24801123073", "kind": "UPDATE_WORKOUT",
      "reason": "TARGET_REACHED", "exerciseKey": "BENCH_PRESS.DUMBBELL_BENCH_PRESS",
      "category": "BENCH_PRESS", "exerciseName": "DUMBBELL_BENCH_PRESS", "workoutName": "Kracht Blok 1 - Dag B",
      "sessionDate": "2026-11-14", "activityId": 24801123073, "fromKg": 18.0, "toKg": 20.0,
      "evidence": { "sets": 3, "repsPerSet": [12, 12, 12], "weightKg": 18.0, "repHigh": 12 } } ],
  "exercises": [
    { "exerciseKey": "BENCH_PRESS.DUMBBELL_BENCH_PRESS", "category": "BENCH_PRESS",
      "exerciseName": "DUMBBELL_BENCH_PRESS", "sessions": 9, "lastDate": "2026-11-14", "topKg": 18.0,
      "plannedKg": 18.0, "nextKg": 20.0, "trend": "UP", "openAdvice": true } ] }
```
- `exercises` sorted by `lastDate` desc; `trend` ∈ `UP | FLAT | DOWN | NOT_ENOUGH` (topKg of the latest session vs
  the median of the 4 before it; fewer than 3 sessions → NOT_ENOUGH). `plannedKg`, `nextKg`, `topKg` nullable
  (bodyweight). Empty history → `{"advice": [], "exercises": []}` (200).
- Vandaag shows its one line from this endpoint (`advice.length > 0`); `/api/status` is unchanged.

`GET /api/strength/exercises/{key}?days=N` with N ∈ {90, 182, 365} (default 182; else 400 problem+json, like ADR
0013); unknown key → 404 problem+json `code: "UNKNOWN_EXERCISE"`.
```json
{ "exerciseKey": "BENCH_PRESS.DUMBBELL_BENCH_PRESS", "category": "BENCH_PRESS",
  "exerciseName": "DUMBBELL_BENCH_PRESS", "from": "2026-05-26", "to": "2026-11-23",
  "settings": { "repLow": 8, "repHigh": 12, "sets": 3, "stepKg": 2.0, "source": "WORKOUT" },
  "sessions": [ { "date": "2026-11-14", "activityId": 24801123073, "workoutName": "Kracht Blok 1 - Dag B",
                  "topKg": 18.0, "plannedKg": 18.0, "volumeKg": 648.0, "sets": 3, "reps": 36,
                  "repsPerSet": [12, 12, 12], "targetReached": true } ],
  "advice": [ /* open advice of this exercise, same shape as above */ ] }
```
`settings.source` ∈ `SAVED | WORKOUT | DEFAULT`. `sessions` ascending by date.

`PUT /api/strength/exercises/{key}/settings` body `{"repLow": 8, "repHigh": 12, "sets": 3, "stepKg": 2.5}` →
200 with the exercise response above (`days` default). Validation (400 problem+json `code: "INVALID_SETTINGS"`):
`1 ≤ repLow ≤ repHigh ≤ 50`, `1 ≤ sets ≤ 10`, `stepKg` ∈ [0.25, 20] in steps of 0.25. Unknown key → 404.
`DELETE /api/strength/exercises/{key}/settings` → back to workout/default; 200 with the exercise response.

`PUT /api/strength/advice/{id}/done` and `PUT /api/strength/advice/{id}/dismiss` → 200 with the `GET /api/strength`
body. Idempotent; the latest call wins. An id that is not open advice → 404 `code: "NO_ADVICE"`.
`DELETE /api/strength/advice/{id}` (undo) → 200 with the `GET /api/strength` body; no state → still 200.
All writes go through the existing `/api` Host/Origin/JSON filter (ADR 0002 §6) unchanged.

Shared fixtures: `docs/adr/0015-fixtures/` (`strength-overview.json`, `strength-empty.json`,
`strength-exercise.json`), produced by the backend JSON-shape test and read by web and app tests (ADR 0014 pattern).

### 6. Clients (both)
- "Kracht" page pushed from Trainingen (web `/workouts/strength`, `/workouts/strength/[key]`; app route
  `strength` / `strength-exercise` from WorkoutsScreen). Five tabs unchanged. Vandaag: one line when advice is open,
  navigating to the page.
- Advice row: Done (outline) and Dismiss (text), tap = saved (D2/D3), failure reverts with "Niet opgeslagen ·
  Opnieuw"; no toast. Exercise rows end with ›. Progress page: top weight and volume as two small multiples in ink
  (no dual axis, §6), planned weight as a dashed reference line, range control (D24) with 3 m / 6 m / 1 j.
- Exercise labels: client tables NL + EN for the categories/names in the stub and the user's data; unknown codes are
  humanised (`DUMBBELL_BENCH_PRESS` → "Dumbbell bench press").

### 7. Stub (ADR 0006)
Stub strength FIT files get `workout`, `workout_step` and `set` messages: "Kracht Blok 1 - Dag B" with dumbbell bench
press planned 18 kg × 12 (3 rounds) and two more exercises. Scenario: the last two sessions hit 3 × 12 at 18 kg →
`UPDATE_WORKOUT 18 → 20 (TARGET_REACHED)`; one free session (no workout) with goblet squat 3 × 12 at 16 kg →
`ADD_WEIGHT 16 → 18`. StubContractTest stays green.

### 8. Test plan
- garmin-client: decoder tests on generated FIT files (sets, steps, repeat rounds, unknown category, no sets, corrupt).
- core: `StrengthCoachTest` per rule above (fakes, fixed Clock): each advice kind/reason, setting precedence K2, the
  42-day cutoff, bodyweight, planned-heavier, done/dismissed hidden, trend; `StrengthBackfillTest`.
- app: V10 migration test, JDBC repositories (Testcontainers), controller tests incl. 400/404 codes, Origin filter on
  the writes, `StrengthJsonShapeTest` writing/asserting the ADR fixtures, an end-to-end sync over a WireMock FIT.
- web/app: fixture tests, tap = saved + revert, NL copy, empty state.

## Rulings
- K1: Units are kg only in v1 (FIT `weight` is kg). `weightDisplayUnit` / pounds are out of scope.
- K2: Precedence saved setting > Garmin workout > default (user, 2026-11-23: "Garmin workout, else default").
- K3: Advice only; nothing written to Garmin. Deferred: recovery-aware hold/deload, plateau advice, planned-heavier
  advice, exercise swaps.
- K4 (backend build, accepted): from the workout `repHigh = targetReps`, `sets = Σ rounds`, `repLow = min(8, repHigh)`,
  `stepKg = 2.0`; `source = WORKOUT` only when the plan has `targetReps`, else DEFAULT. A saved setting applies to every
  historic session's `targetReached`; without one each session uses its own workout. The exercise response's
  `settings` are those of the latest session.
- K5: `plannedKg` = max weight > 0 of the steps the key's sets link to (no category matching of steps). Session
  `sets`/`repsPerSet` cover all ACTIVE sets of the key; `evidence.sets`/`repsPerSet` only the working sets at `topKg`.
  `workoutName` is set only when the sets link to steps; ADD_WEIGHT always has `workoutName: null`.
- K6: `trend` is NOT_ENOUGH under 3 sessions, when the latest `topKg` is null, or when none of the 4 previous sessions
  has a weight; previous sessions without weight are skipped in the median.
- K7: `PUT …/settings` validates the body (400 INVALID_SETTINGS, incl. malformed/missing body) before the key (404).
  `done`/`dismiss` answer 404 NO_ADVICE only for an id that is not candidate advice at all; decided advice stays
  decidable (idempotent).
- K8: session date = `start_time_local::date`, falling back to `start_time` in the sync zone; neither → skipped.
- K9: clients show no undo control in v1 (D3: save on tap, no timed undo); `DELETE /api/strength/advice/{id}` stays
  in the contract for a later "Verborgen voorstellen" list.
- K11 (review): warm-up steps don't count. For `targetReps` and `targetSets` only the linked steps whose `weight_kg`
  equals `plannedKg` count (a lighter step of the same exercise is a warm-up). With no `plannedKg` all linked steps
  count. A plan whose linked steps carry no weight (`plannedKg` null) is "no plan" for the advice kind (ADD_WEIGHT),
  but its `targetReps`/`targetSets` still apply as WORKOUT settings.
- K12 (review): one `today` per request: `decide` and the overview it returns use the same clock read.
- K13 (real-data check, 2026-11-23): LIFTED_HEAVIER needs every working set at `topKg` to reach `repLow`; otherwise
  `nextKg` for the advice rule is `plannedKg` (no advice). Example: planned 17.5 kg,
  sets of 10 and 6 reps at 20 kg suggested "update to 20 kg". The `exercises[].nextKg` follows the same rule.
- K10: a file that becomes UNAVAILABLE/FAILED also sets `strength_status = 'NONE'` (mirrors `route_status`).

## Consequences
- No change to the Garmin client's HTTP surface, the spec, deviations or fixtures. One FIT decoder more.
- Every existing activity is decoded once after V10 (CPU only, ~28 strength + other files; non-strength files end NONE).

## Amendment 2026-11-24 (ADR 0020 §5)
- K3 recovery-aware hold, first part: while the effective weekly verdict is WATCH every ADD_WEIGHT / UPDATE_WORKOUT
  becomes HOLD with reason `WEEK_CAREFUL` (`part` null). Deload and plateau advice stay deferred.

## Amendment 2026-12-03 (backlog B19, persona Lars: pinned lifts, the last five sessions, the estimated max; architect)

Brief `docs/design/v4/batch5.md`; design D86. Everything is computed on read from the stored sets (V10); the only new
state is the pin.

- **K14 Estimated max (e1RM).** For one set: ACTIVE, `weight_kg > 0` and `1 ≤ reps ≤ 12` (Epley overshoots beyond
  12; a set outside that range has no estimate). Estimate = `weight` when `reps == 1`, else `weight × (1 + reps / 30)`
  (Epley), rounded to the nearest 0.5 kg. A session's `e1rmKg` = the highest estimate among its sets of that exercise
  (warm-ups are lighter, so they never win; K11 needs no change); null when no set qualifies (bodyweight, all > 12
  reps). Its **best set** = the set that gave it (ties: heavier, then the earlier `seq`); a session without an estimate
  has as best set its heaviest set (null kg for bodyweight) with that set's reps. The estimate is information, never
  input to an advice rule (K1-K13 unchanged).
- **K15 Pins.** New Flyway `V43__strength_pin.sql`: `strength_pin (user_id bigint NOT NULL REFERENCES app_user (id) ON
  DELETE CASCADE, exercise_key text NOT NULL, pinned_at timestamptz NOT NULL, PRIMARY KEY (user_id, exercise_key))`,
  RLS `user_isolation` and the grant exactly as V41 (`food_own_product`), no `user_id` default (ADR 0019 U19). At most
  **5** pins per user (core rule; the sixth → 409 `PIN_LIMIT`). Pinning needs the key to have at least one session
  (else 404 `UNKNOWN_EXERCISE`, as today); a pin whose exercise later has no sessions is kept but not shown. Port
  `StrengthPinRepository` (`pins(userId): List<Pin>` in `pinned_at` order, `pin`, `unpin`, `count`; every call names the
  user) in `core/.../port/StrengthPorts.kt`; adapter `JdbcStrengthPinRepository` (plain SQL, `user_id` in every
  statement).
- **K16 Contract (additive).**
  - `GET /api/strength` `exercises[]` + `pinned: boolean`, `e1rmKg: number | null` (the latest session's), `recent:
    [{ "date", "activityId", "kg": number | null, "reps": int, "e1rmKg": number | null }]` = the best set of each of
    the **last 5 sessions** of that exercise, oldest first, over all stored sessions (not the 182-day window); filled
    only for pinned exercises, `[]` otherwise. Order: pinned first by `pinned_at` ascending, then the rest as before
    (`lastDate` desc).
  - `GET /api/strength/exercises/{key}` + `pinned: boolean`; `sessions[]` + `e1rmKg`.
  - `PUT /api/strength/exercises/{key}/pin` → 200 the exercise response (idempotent) | 404 `UNKNOWN_EXERCISE` | 409
    `PIN_LIMIT`. `DELETE /api/strength/exercises/{key}/pin` → 200 the exercise response (idempotent; also when not
    pinned) | 404 `UNKNOWN_EXERCISE`. No body; through the `/api` Host/Origin/JSON filter unchanged.
  - `StrengthJsonShapeTest` rewrites `docs/adr/0015-fixtures/` (overview with one pinned exercise carrying five
    `recent`, exercise with `e1rmKg` per session); the clients' copies (`frontend/tests/fixtures/adr0015/`,
    `mobile/shared/src/commonTest/fixtures/adr-strength-*.json`) follow.
- **K17 Clients and words.** Kracht (web `components/strength/StrengthView.tsx`, app `screens/strength/StrengthScreen.kt`):
  a section `pinned.title` above the exercise list, only when something is pinned; a pinned row = name · `e1rm.value` ·
  the `recent` line (each `{kg} kg × {reps}`, "Eigen gewicht × {reps}" without kg, joined by " · ", oldest to newest,
  spoken via `recent.spoken`) · ›; a pinned exercise is not repeated under Oefeningen. Exercise page: a switch row
  `pin.toggle` (save on tap, D2; a failure reverts with the existing `advice.notSaved` · `advice.retry`; 409 shows
  `pin.limit` under the row and leaves it off); each session row appends " · " + `e1rm.value` when non-null; one line
  `e1rm.explain` under the sessions heading, at most once and only when a shown session carries an estimate (design
  review 2026-12-03). No chart change. Words (no parity test parses a strength table; both
  clients' strength copy tests assert these strings verbatim, NL and EN; glossary §Kracht gains the rows):

  | key | NL | EN |
  |---|---|---|
  | pinned.title | Vastgezet | Pinned |
  | pin.toggle | Vastzetten bovenaan Kracht | Pin to the top of Strength |
  | pin.limit | Je kunt 5 oefeningen vastzetten. Maak er eerst een los. | You can pin 5 exercises. Unpin one first. |
  | e1rm.value | geschat max {kg} kg | est. max {kg} kg |
  | e1rm.explain | Geschat max: wat je volgens je beste set één keer zou kunnen tillen. | Estimated max: what your best set suggests you could lift once. |
  | recent.spoken | Laatste {n} trainingen: {list}. | Last {n} workouts: {list}. |
  | recent.spokenOne | Laatste training: {list}. | Last workout: {list}. |
- **K18 Tests (behaviour names).** core `StrengthCoachTest`/`E1rmTest`: `the estimate is Epley rounded to half a
  kilo`, `a single rep is the weight itself`, `a set above twelve reps or without weight has no estimate`, `a
  session's estimate is its best set`, `recent holds the best set of the last five sessions oldest first`, `recent
  ignores the day window`, `pinned exercises come first in pin order and are not repeated`; `StrengthPinServiceTest`:
  `the sixth pin is refused`, `pinning twice and unpinning an unpinned exercise are fine`, `an exercise without
  sessions cannot be pinned`. app: `StrengthPinMigrationTest` (`a deleted user's pins are gone`, `the key is unique
  per user`), the controller codes (404, 409 `PIN_LIMIT`), the Origin filter on both writes, `CrossUserIsolationTest`
  (another user's pins are neither read nor changed), the test table registry (`DataTables.kt`) gains `strength_pin`.
- **K19 Review rulings (lead, 2026-12-03).** (1) Only visible pins count toward the five: a pin whose exercise has no
  session any more (kept but hidden, K15) takes no place, and DELETE removes a stored pin whether or not its exercise
  still has sessions (never 404 for a stored pin). Test: `a pin without sessions does not take a place and can be
  removed`. (2) The count-then-insert race (two simultaneous PUTs at four can make six) is accepted: the worst case is
  six visible pins until one is removed; no integrity or privacy effect.

## Amendment 2026-12-05 (ADR 0033 §5.5)
- Unchanged rules. Manual workouts (users without a Garmin) have no sets: a manual strength session counts as a session
  (Trainingen, Verloop, the coach's history, the usual week) but never feeds progression, pins or the estimated max.
  Per-set entry by hand is a later item (ADR 0033 §14).

## Amendment 2026-12-26 (issue #252): put a decided suggestion back
The later list of K9 is built. `GET /api/strength` and every body like it (`done`, `dismiss`, `DELETE`) gain
`decided: [{decision: DONE | DISMISSED, advice: <the shape of an open suggestion>}]`: the suggestions that are still
candidates and have a decision, in the order of the candidates, at most 10; `[]` when there are none, never null. A decided
suggestion the rules no longer make is not in it: putting it back would show advice that no longer applies.

Kracht ends the part with the suggestions with a closed disclosure `strength.decided.toggle`; there is no row when the list is
empty or the field is missing. Opened, each block shows the three lines of the suggestion, `strength.decided.<decision>`
and one text button `strength.decided.putBack`, which calls the existing `DELETE /api/strength/advice/{id}`. The
suggestion is then open again and takes the focus. A failed call keeps the block with the failure line of a suggestion
under it. Vandaag and the coach do not change. This replaces "clients show no undo control in v1" (K9).

| key | NL | EN |
|---|---|---|
| strength.decided.toggle | Gedaan of genegeerd ({n}) | Done or dismissed ({n}) |
| strength.decided.DONE | Je tikte op Gedaan | You tapped Done |
| strength.decided.UPDATED | Je tikte op Aangepast | You tapped Updated |
| strength.decided.DISMISSED | Je tikte op Negeren | You tapped Dismiss |
| strength.decided.putBack | Terugzetten | Put back |
| strength.decided.putBackFor | Terugzetten: {exercise} | Put back: {exercise} |

`UPDATED` is the word for `DONE` on an `UPDATE_WORKOUT` suggestion, whose button reads "Aangepast" (#202).
