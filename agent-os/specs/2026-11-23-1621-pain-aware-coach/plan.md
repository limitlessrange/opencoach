# Pain-aware coach with an exercise + stretch library — plan

## Context

After the strength coach (ADR 0015) the user asked whether the workout coach could see which areas need
improvement based on pain or discomfort, then for specific workouts or stretch exercises from a good workout library,
and chose both (strength + stretches). So what: *"GarminCoach tells
you what to stretch or strengthen for the spots you log, and holds back extra weight where it hurts."*

Constraint and spike results (shape-spec step, retro 017 P5):
- Garmin stays read-only: suggestions live in GarminCoach; the user adds an exercise to a Garmin workout themselves.
- Library = **free-exercise-db** (public domain, Unlicense; upstream wrkout/exercises.json also Unlicense): 876
  exercises (584 strength, 123 stretching, 61 plyometrics, …), 17 muscle groups, instructions, 2 photos each.
  **Photo provenance unstated** (user chose: bundle them; recorded as a risk). Photos total 1,746 files / 98.7 MB.
- Library ↔ Garmin names: automatic match only ~168/876 (19%), 17/123 stretches; Garmin has its own stretch names
  (`WarmUpExerciseName`: STRETCH_CALF, STRETCH_CAT_COW, …). → Garmin link only for a **curated set**.
- Body map: 70 parts in 10 regions with anatomical ids (hamstring-inner, glute-medius, upper-trapezius, …) → a small
  curated part → muscle table works. No exercise ↔ body-part mapping exists yet.
- Real data (counts only, with consent): body log started 2026-11-21: 5 entries on 2 days (glute-medius, it-band,
  lower-back); no journal entries. "Recurring" cannot be calibrated yet → v1 works from **open episodes**; the
  recurring threshold is a rule to re-check after ~6 weeks.

## Decisions (user, 2026-11-23)
- Photos bundled with the app (offline).
- "Careful with pain": STIFF/SORE → stretches + mobility; PAIN MILD → gentle mobility only + "see a physio if it
  lasts"; PAIN MODERATE/BAD → no exercises, "rest it, see a physio", and strength advice for that area is held back.
- Placement: body-part page (Herstel → spot) and a "Voor je lichaam" section on the Kracht page. No Vandaag line, no
  library browser in v1.
- Web + iPhone app.

## Approach (to be fixed in ADR 0016)
- **Curated set, not the whole library.** ~120–160 exercises: all suitable stretches + gentle mobility + a strength
  subset per muscle group, each with `libraryId`, muscles, `gentle` flag, equipment, and (where it exists) its Garmin
  `CATEGORY.NAME`. Stored as `docs/adr/0016-exercise-set.json` (parity file, like `0009-body-parts.json`), photos
  re-encoded to ≤ 480 px JPEG (~12 MB in git instead of 99 MB), upstream commit SHA pinned. Import script
  `tools/library/import.py` (reproducible; reads the pinned upstream, writes the set + photos).
- **Tables** in `docs/adr/0016-mappings.json`: body part (base id) → muscles; Garmin strength category → muscles (for
  hold-back; covers every category in ADR 0015 data and the stub).
- **Rules (core `bodycoach/`, pure, on read)** from open episodes (`BodyService` / `HealingRules.spots`):
  - per part: STIFF/SORE → 2–3 stretches (+1 mobility) for its muscles, beginner + body-only/band/foam-roll first;
    PAIN MILD → gentle only + physio line when the episode is ≥ 14 days; PAIN MODERATE/BAD → none + rest/physio line.
  - recurring (both sides of a part, ≥ 2 episodes or ≥ 7 episode-days in 42 days, no open moderate/bad pain) → also
    2 strength exercises "often used to support" (never a diagnosis).
  - **hold-back**: a strength exercise whose muscles overlap a part with open PAIN (any) or SORE MODERATE/BAD → its
    ADD_WEIGHT/UPDATE_WORKOUT advice becomes `HOLD` ("stay at 30 kg, lower back is sore") — additive advice kind in
    ADR 0015's contract (amendment).
  - deterministic choice and order (no randomness); copy is the clients'.
- **Done**: on a stretch → today's journal `STRETCHING` entry with that body part (extends ADR 0010 parts to
  STRETCHING) so the existing WITH/WITHOUT effect cards measure it; on a strength exercise → suggestion state DONE for
  today; a mapped exercise found in a synced strength session counts as done automatically.
- **REST (additive)**: `GET /api/body/suggestions` (all open parts with suggestions + held strength advice),
  `GET /api/exercises/{id}` (instructions, muscles, Garmin name, photo URLs), `GET /api/exercises/{id}/photos/{n}`,
  `PUT`/`DELETE /api/exercises/{id}/done?part=`. Shared fixtures `docs/adr/0016-fixtures/`.
- **Clients**: spot page section "Wat helpt" (exercise rows › → exercise page with photos, steps, "In Garmin: …",
  Gedaan); Kracht "Voor je lichaam" + HOLD rows. Physio line per ruling; never alarming copy.

## Task 1: Save spec documentation
`agent-os/specs/2026-11-23-1621-pain-aware-coach/`: plan.md (this), shape.md (user words, decisions, spike
numbers), standards.md (module-boundaries, kotlin-style, rest-api, time-and-clock, migrations, raw-plus-parsed,
test-levels, api-layer, ui-states, design-anti-patterns; v4 design + glossary-nl), references.md (BodyService,
BodyEpisodes, HealingRules, PainPatterns, StrengthCoach `adviceOf`/`openFilter`, JournalService, SpotView/SpotPage,
StrengthView/StrengthScreen, 0009-body-parts.json, ADR 0015 fixtures pattern).

## Task 2: ADR 0016 + curated data (main as architect)
ADR with rules/rulings, contract + fixtures, ADR 0015 amendment (HOLD), ADR 0010 amendment (STRETCHING parts). Import
script + curated set + mappings; curation reviewed by the ui-ux-designer (exercise choice per part, gentle flags,
wording) before code starts. Library licence + photo-provenance risk recorded.

## Task 3: Backend (backend-implementer, reviewer opus)
Library port + classpath adapter (set JSON + photos), core `bodycoach/` rules, HOLD in StrengthCoach, journal
STRETCHING parts, migration only if suggestion-done state needs a table (`V11`), controller + JSON-shape test vs
fixtures, stub scenario (stiff hamstring, sore lower back + Romanian deadlift advice → HOLD, mild knee pain).

## Task 4: Web (frontend-implementer) and Task 5: App (mobile-implementer), in parallel after Task 2
Spot page section, exercise page, Kracht section + HOLD row, NL/EN copy via glossary, fixture tests, tap = saved.

## Task 6: Review, real-data check, smoke, retro (main)
Design review (web + app, incl. simulator tap-through via T3 device tools: E3), reviewer, real-data check on a DB
copy (with consent), stub smoke under `-p gc-<role>`, README/next-levels, retro 018 (evaluate E1–E3).

## Verification
- Backend `cd backend && ./gradlew build --rerun-tasks --console=plain`; web lint/typecheck/test/build; mobile
  `cd mobile && ./gradlew build --rerun-tasks --console=plain` + xcodebuild; counts from test XML.
- Stub: stiff hamstring shows 2–3 stretches with photos; sore lower back turns the RDL advice into HOLD; moderate pain
  shows only the rest/physio line; Done on a stretch writes a journal STRETCHING entry with the part.
- Simulator: open spot → exercise → Gedaan via T3 device tools.
- Repo size: photos ≤ 15 MB committed.
