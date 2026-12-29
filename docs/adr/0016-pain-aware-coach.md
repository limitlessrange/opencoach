# ADR 0016: Pain-aware coach (stretches and exercises for the spots you log; hold back weight where it hurts)

- Status: accepted (main as architect, 2026-11-23).
- Owners: architect (this ADR, contract, curated data, `tools/library/`); backend (core `bodycoach/`, adapters,
  migration, stub); web and app (all copy, NL + EN).
- Spec: `agent-os/specs/2026-11-23-1621-pain-aware-coach/` (shape.md has the user's words and the spike numbers).
  Builds on ADR 0009 (body log, episodes), ADR 0010 (journal), ADR 0014 §3 (spot page), ADR 0015 (strength advice).

## Context
The user logs stiff, sore and painful spots on the body map and now gets weight advice from the strength coach. They
asked for "specific workouts, or stretch exercises" from "a great workout library", for both stretching and strength.
So what: *GarminCoach tells you what to stretch or strengthen for the spots you log, and holds back extra weight where
it hurts.* Garmin stays read-only: suggestions live in GarminCoach; the user adds an exercise to a Garmin workout.

Principles carried over: codes, ids and numbers from the backend, copy in the clients (exercise names and steps are
curated DATA, not copy: see §1); computed on read, deterministic, no LLM at runtime; one clock read per request;
"in your data, never a diagnosis" (ADR 0009). Additive only, except the amendments in §6.

## 1. The library (curated, bundled)
- Source: free-exercise-db (github.com/yuhonas/free-exercise-db), Unlicense; upstream wrkout/exercises.json,
  Unlicense. Pinned to one upstream commit SHA recorded in the set file. **Photo provenance is not stated** by either
  repo; the user chose to bundle them for this personal app (risk accepted 2026-11-23; revisit before any sharing).
- `tools/library/import.py` (reproducible, network only at import time) reads the pinned upstream and writes:
  - `docs/adr/0016-exercise-set.json`: the curated set (target 120–160 exercises), each
    `{id, name, role: STRETCH|MOBILITY|STRENGTH, gentle, rank, level, equipment, force, mechanic, primaryMuscles,
    secondaryMuscles, instructions: {en: [...], nl: [...]}, photos: n, garmin: "CATEGORY.NAME" | null,
    avoidParts: [base ids]}`.
    `id` = upstream id; `name` English (glossary: exercise names stay English); `instructions.nl` is a curated Dutch
    translation reviewed by the designer; `rank` = curated order within a muscle group (lower first).
  - photos re-encoded to ≤ 480 px long side JPEG, into `backend/app/src/main/resources/library/photos/<id>/<n>.jpg`
    (target ≤ 15 MB total).
  - a copy of the set file at `backend/app/src/main/resources/library/exercise-set.json` (a test asserts equality).
- Curation rules: stretches and mobility with images + instructions and home equipment (body only, bands, foam roll,
  exercise ball, other, none); strength: per muscle group up to 6, beginner/intermediate, body only, bands, dumbbell,
  kettlebells or cable. `gentle` = a low-load stretch/mobility move suitable with mild pain (curated, designer-reviewed).
  `avoidParts` = ADR 0009 base ids the exercise is never suggested for (e.g. kneeling moves for `knee`,
  `back-of-knee`; curated, designer-reviewed; `[]` by default).
  `garmin` = the matching Garmin FIT exercise (`WARM_UP.*` for most stretches), only when the match is exact in meaning.
- Mappings: `docs/adr/0016-mappings.json` (`partMuscles` for all 37 ADR 0009 base ids, `jointParts`,
  `garminCategoryMuscles`, `garminNameMuscles` overrides). Backend copy + equality test.

## 2. Rules (core `bodycoach/BodyCoach`, pure)
Input: today's open spots (`HealingRules.spots`, ADR 0014 S13 order), all body-log rows of the last 42 days, the
curated set, mappings, today's done marks, today's strength sets (ADR 0015), the strength analysis.
- **Mode per spot**: STIFF or SORE (any severity) → `STRETCH`; PAIN MILD → `GENTLE`; PAIN MODERATE or BAD → `REST`.
- **Exercises per spot** (candidates: the set's exercises whose `primaryMuscles` ∩ `partMuscles(base)` ≠ ∅ and whose
  `avoidParts` contains neither this spot's base id nor the base id of ANY open spot that holds weight (PAIN any, or
  SORE MODERATE/BAD); e.g. no kneeling stretch for the lower back while a knee hurts):
  - STRETCH: 2 × role STRETCH + 1 × role MOBILITY; if the part is **recurring** also 2 × role STRENGTH.
  - GENTLE: up to 2 with `gentle = true` (STRETCH or MOBILITY).
  - REST: none.
  - Stricter mode on shared muscles (P7): for every OTHER open spot whose `partMuscles` overlap the candidate's
    `primaryMuscles` ∪ `secondaryMuscles`, the strictest of those spots' modes applies: REST → the candidate is
    dropped; GENTLE → only `gentle` candidates stay. (Many stretches say "repeat on the other side": a right hamstring
    in REST must not be stretched via the left one.)
  - Cross-spot safety: a STRENGTH candidate is dropped when its `primaryMuscles` ∪ `secondaryMuscles` overlaps
    `partMuscles` of ANY open spot that holds weight (PAIN any, or SORE MODERATE/BAD; see Hold back).
  - Counts are maxima: the library is thin for some groups (curation 2026-11-23: no traps stretch at all; biceps,
    triceps, glutes, neck without MOBILITY). Fewer candidates → fewer rows, never a filler from another muscle group.
  - Order: primary muscle equals the part's FIRST mapped muscle first, then `level` (beginner first), then `rank`,
    then `id`. No exercise twice in one spot. Deterministic.
- **Recurring** (per base part, both sides together): ≥ 2 episodes (open + closed) starting in the last 42 days, or
  ≥ 7 distinct entry days in the last 42 days. Threshold to re-check after ~6 weeks of real data (K-later).
- **physio** = mode REST, or (kind PAIN and (flags ∩ {BAD_PAIN, PERSISTENT, WORSENING} ≠ ∅ or the episode is ≥ 14
  days old)), or (a `jointParts` part with PAIN of any severity).
- **Hold back** (strength, ADR 0015 amendment): for each exercise key with weight advice candidates, `muscles(key)` =
  `garminNameMuscles[key]` else `garminCategoryMuscles[category]`. If it overlaps `partMuscles` of an open spot with
  PAIN (any) or SORE MODERATE/BAD, that exercise's ADD_WEIGHT / UPDATE_WORKOUT advice becomes **HOLD** (`reason`
  PART_PAIN | PART_SORE, `part` = the worst such spot by ADR 0014 S13 order, `fromKg = toKg = topKg`) and
  `exercises[].nextKg = topKg`. Bodyweight / no advice → nothing to hold. HOLD advice can be Done/Dismissed like others.
- **doneToday** per (exercise, part): a done mark today, or (strength role with `garmin` key) a set of that key in
  today's strength sessions.

## 3. Storage: V11
```sql
CREATE TABLE exercise_done (
  calendar_date date NOT NULL, exercise_id text NOT NULL, part text NOT NULL,
  created_journal boolean NOT NULL DEFAULT false,   -- this done mark created today's STRETCHING entry
  created_at timestamptz NOT NULL,
  PRIMARY KEY (calendar_date, exercise_id, part));
```
No library tables: the set is read from the classpath at startup (immutable data).

## 4. Done writes the journal (ADR 0010 amendment)
- `JournalItem.STRETCHING` gets `bodyParts = true` (`docs/adr/0010-journal-items.json` updated; the catalogue test
  follows). The journal UI then offers parts for stretching like for massage.
- `PUT /api/exercises/{id}/done` body `{"part": "<ADR 0009 id>"}`: one transaction: upsert `exercise_done`; if the
  exercise role is STRETCH or MOBILITY, upsert today's STRETCHING journal entry and add the part (existing parts
  kept). `DELETE /api/exercises/{id}/done?part=<id>`: remove the done row; if no other STRETCH/MOBILITY done row for
  that part remains today, remove the part from today's STRETCHING entry; delete the entry when its parts become empty
  AND a done row of today has `created_journal = true` (an entry the user made by hand stays).
- So the existing WITH/WITHOUT effect cards (ADR 0010) measure stretching without new statistics.

## 5. REST contract (fixed)
`GET /api/body/suggestions`
```json
{ "date": "2026-11-23",
  "spots": [
    { "part": "hamstring-inner-left", "kind": "STIFF", "severity": "MILD", "since": "2026-11-22",
      "mode": "STRETCH", "physio": false, "recurring": false,
      "exercises": [
        { "id": "Hamstring_Stretch", "role": "STRETCH", "name": "Hamstring Stretch", "level": "beginner",
          "equipment": "body only", "primaryMuscles": ["hamstrings"], "garmin": "WARM_UP.STANDING_HAMSTRING_STRETCH",
          "photo": "/api/exercises/Hamstring_Stretch/photos/0", "doneToday": false } ] } ],
  "held": [
    { "adviceId": "HOLD:DEADLIFT.ROMANIAN_DEADLIFT:24801123073", "exerciseKey": "DEADLIFT.ROMANIAN_DEADLIFT",
      "part": "lower-back", "kind": "SORE", "severity": "MODERATE", "stayKg": 30.0 } ] }
```
Empty → `{"date": "...", "spots": [], "held": []}`. `spots` in ADR 0014 S13 order; REST spots have `exercises: []`.

`GET /api/body/suggestions/{part}` (full ADR 0009 id) → `{ "part", "open": true, "spot": <spot object>, "held": [...] }`
(held filtered to that part); no open spot → `{ "part": ..., "open": false, "spot": null, "held": [] }`; unknown part →
400 `INVALID_PART`.

`GET /api/exercises/{id}`
```json
{ "id": "Hamstring_Stretch", "name": "Hamstring Stretch", "role": "STRETCH", "gentle": true, "level": "beginner",
  "equipment": "body only", "force": "static", "mechanic": null,
  "primaryMuscles": ["hamstrings"], "secondaryMuscles": ["calves"],
  "instructions": { "en": ["..."], "nl": ["..."] },
  "photos": ["/api/exercises/Hamstring_Stretch/photos/0", "/api/exercises/Hamstring_Stretch/photos/1"],
  "garmin": "WARM_UP.STANDING_HAMSTRING_STRETCH",
  "source": { "library": "free-exercise-db", "commit": "<sha>" } }
```
Unknown id → 404 `UNKNOWN_EXERCISE`. `GET /api/exercises/{id}/photos/{n}` → `image/jpeg`,
`Cache-Control: public, max-age=31536000, immutable`; unknown → 404.

`PUT /api/exercises/{id}/done` body `{"part": "..."}` → 200 with `GET /api/body/suggestions/{part}` body. 400
`INVALID_PART` (missing/unknown part), 404 `UNKNOWN_EXERCISE`. Idempotent. `DELETE /api/exercises/{id}/done?part=` →
200 same body; nothing to delete → 200. All writes through the unchanged `/api` Host/Origin/JSON filter.

Shared fixtures `docs/adr/0016-fixtures/`: `suggestions.json` (STRETCH incl. recurring with STRENGTH, GENTLE with
physio, REST, one held), `suggestions-empty.json`, `suggestions-part.json`, `exercise.json`, `strength-hold.json`
(ADR 0015 overview with a HOLD advice).

## 6. Amendments
- **ADR 0015 §5**: advice `kind` adds `HOLD`; `reason` adds `PART_PAIN | PART_SORE`; every advice object gains
  `part: string | null` (null for non-HOLD). Clients treat unknown kinds leniently (existing rule).
  `docs/adr/0015-fixtures/*.json` now carry `"part": null` on every advice (2026-11-23); every copy follows.
- **ADR 0010 §1**: STRETCHING `bodyParts: true` (§4).

## 7. Clients (both)
- Spot page (ADR 0014 §3): section "Wat helpt" under the healing content: mode line (STRETCH: "Rek en beweeg dit
  gebied"; GENTLE: "Rustig bewegen, niets forceren"; REST: "Laat dit rusten"), physio line when `physio`, exercise rows
  (name, role, small photo, ›; "gedaan" mark when `doneToday`), Gedaan per row (tap = saved, D2/D3). Recurring adds a
  "Sterker maken" sub-list. Held strength advice for this part as one line linking to Kracht.
- Exercise page: photos (both, side by side or swipe), steps in the UI language (`instructions.nl`/`en`), muscles,
  equipment, "In Garmin: <humanised name>" when `garmin`, Gedaan for the part it was opened from.
- Kracht: "Voor je lichaam" section (open spots with mode + count, rows › to the spot page); HOLD advice rows
  ("Blijf op 30 kg: onderrug is gevoelig"), worded by the glossary. Never alarming copy; never "diagnosis" words.

## 8. Stub (ADR 0006)
Fixture scenario (= `docs/adr/0016-fixtures/suggestions.json`, pinned by the backend JSON-shape test on a fake body
log): lower back SORE MODERATE (STRETCH), right inner hamstring STIFF MILD (STRETCH), left middle trapezius STIFF
MILD with an earlier closed episode (recurring → STRENGTH), left knee PAIN MILD (GENTLE, physio: joint; holds the Romanian deadlift, P9), right
gastrocnemius PAIN BAD (REST, physio). The stub's newest strength session has Romanian deadlift 3 × 12 at 30 kg.
Live stub stack: `tools/stub/body-log-seed.sql` (lower back SORE MODERATE = H2) then `tools/stub/coach-seed.sql`
(hamstring, trapezius, knee). With the full stub history the left knee holds both the Romanian deadlift and the goblet
squat (P9: PAIN before SORE; hamstrings/quadriceps overlap). REST is covered by tests only (the main seed's gastrocnemius-right is STIFF).

## 9. Test plan
core: every rule in §2 (modes, counts, order, recurring thresholds, physio cases, hold overlap via name override and
category, doneToday via mark and via Garmin set); library/mapping parity tests; app: V11, done/undo journal semantics
(§4 incl. the hand-made entry case), photos endpoint + cache header, JSON-shape vs fixtures, 400/404 codes, Origin
filter on writes, stub scenario; web/app: fixture tests, tap = saved + revert, NL copy, REST/physio states.

## Rulings
- P1: suggestions are general exercise information from the user's own logs, never a diagnosis or treatment; the
  physio line is the only "medical" sentence and says "laat het nakijken als het blijft" (glossary decides wording).
- P2: no randomness and no rotation in v1; the same spot gets the same exercises until the data changes.
- P3: the library is data owned by `tools/library/` + this ADR; runtime never calls the network.
- P5 (build): `held` lists only OPEN HOLD advice. "Last 42 days" = `since ≥ today − 42`; episodes are walked over all
  rows, the window filters `since` and entry days; entry days count any row (rating or answer). Undoing the mark that
  created the journal entry moves `created_journal` to a remaining STRETCH/MOBILITY mark of that day. PUT/DELETE check
  the part (400 INVALID_PART, also for an unreadable body) before the exercise (404). `strength-hold.json` corrected
  2026-11-23 (goblet squat is held too; ADR 0015 order, no HOLD-first rule).
- P6 (clients): the held line shows in every mode incl. REST (useful: "stay at 30 kg"). Equipment `null` reads "Zonder
  materiaal" / "No equipment". HOLD advice keeps Gedaan/Negeren. "Wat helpt" sits right under today's question on the
  spot page (both clients). The existing "Wat bij jou samenvalt" physio sentence stays.
- P7 (review 2026-11-23): stricter mode on shared muscles, §2. `suggestions.json` / `suggestions-part.json`
  regenerated (the right hamstring keeps 1 row; the knee gets Standing_Hip_Flexors + Hamstring_Stretch).
- P8 (review): a held exercise never shows a heavier next weight: whenever `holdFor(key)` applies, the strength
  summary's `nextKg = topKg`, also without an advice candidate (e.g. planned 35 kg, lifted 30 kg, sore back).
- P9 (review): HOLD names the worst loading spot: kind PAIN before SORE, then severity (BAD > MODERATE), then ADR
  0014 S13 order; `reason` follows that spot. In the fixture scenario the left knee (PAIN MILD; hamstrings) holds the
  Romanian deadlift, so `suggestions-part.json` (lower back) has `held: []` (fixtures updated 2026-11-23).
- P10 (review): undo deletes the STRETCHING entry only if it is the very entry the creator mark created (an entry
  the user deleted and re-made by hand is never removed).
- P11 (design review 2026-11-23, supersedes the equipment part of P6): `equipment: null` means "not stated" upstream →
  no Materiaal line; `other` → "Zie de stappen"; `body only` → "Eigen gewicht". Gedaan per row on the spot page and
  on the exercise page (directly under the photos), as a toggle: tapping a done mark undoes it (DELETE). Held weights
  for a spot are ONE row to Kracht. Muscle/equipment words: one table in both clients (`glossary-nl.md`).
  Deferred: curated equipment notes for ids whose steps need a strap/wall/chair (Hamstring_Stretch, Seated_Calf_Stretch,
  Standing_Gastrocnemius_Calf_Stretch, Calf_Stretch_*_Against_Wall, One_Arm_Against_Wall, Chair_Lower_Back_Stretch,
  Spinal_Stretch, Ankle_Circles, Scapular_Pull-Up).
- P4 (curation + designer review 2026-11-23): 131 exercises at upstream `f00c92c7dcf1216a928a52c3706c7ce8e2f71ed5`,
  42 gentle, 64 with a Garmin key, 29 with avoidParts, 262 photos (7.4 MiB). Loose Garmin matches are null
  (Inchworm ≠ WALKOUT). Photo bytes are not byte-reproducible across `sips` runs: tests check presence and count,
  never photo hashes. Upstream muscle lists under-report lower-back load for some rows/kickbacks; mitigated by rank
  and avoidParts (no curated extra-muscles field in v1).

## Amendment 2026-11-24 (ADR 0020 §5)
- HOLD `reason` adds `WEEK_CAREFUL` (`part` null). A PART_PAIN / PART_SORE hold wins over it for the same exercise.
