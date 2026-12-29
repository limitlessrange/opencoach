# Strength progression coach — Shaping Notes

## Scope

The user trains strength with Garmin workouts on the watch (e.g. dumbbell bench press 18 kg). When they finally lift
20 kg they must notice it themselves and edit the Garmin workout by hand. They asked for automatic updates. The
Garmin Personal API is read-only (no POST/PUT/DELETE apart from the token exchange; the business Training API that
can push workouts is closed to new applications), so GarminCoach cannot change the watch workout. Agreed direction:
GarminCoach is a coach that tells you **when** and **what** to change.

So what: *"GarminCoach tells you when to add weight, and which Garmin workout still has the old number."*

v1:
1. **Update-your-Garmin-workout advice**: the planned step weight in the Garmin workout you ran is lower than what you
   should lift next.
2. **Time-to-add-weight advice** (double progression): every set at the top of the rep range at the planned weight →
   next weight = + step.
3. **Per-exercise progress page**: top weight and volume over time (two small multiples, ink).

## Decisions

- Advice only; nothing written to Garmin; no LLM; computed on read in `core`.
- Rep range and step: from the Garmin workout step when one ran (`durationType = REPS`), else default 3 × 8–12 with
  +2 kg, editable per exercise in GarminCoach.
- Lifted heavier than planned → the suggestion is what you lifted.
- Advice has Done / Dismiss (tap = saved, D2/D3); "update workout" advice auto-resolves when a later session's planned
  weight reaches the suggestion. The user first picked "automatic with undo", which became "advice + Done/Dismiss" once
  it was clear nothing can change on the watch.
- Placement: a "Kracht" page pushed from Trainingen + one line on Vandaag when advice is open. Five tabs unchanged.
- Web + iPhone app in the same level.
- Deferred: recovery-aware hold/deload (HRV/readiness), plateau advice, exercise swaps.

## Context

- **Visuals:** none; ui-ux-designer designs within v4 "Steen en inkt".
- **Data observed (local DB, 2026-11-23):** 28 of 28 `strength_training` activities carry `summarizedExerciseSets`
  in `activity.summary_raw` (e.g. `{category: DEADLIFT, subCategory: ROMANIAN_DEADLIFT, sets: 3, reps: 30,
  maxWeight: 30000, volume: 900000}` → grams). 3 of 5 yoga activities carry them too. Planned weights need the new
  read-only endpoint `GET /activity-service/activity/{id}/workouts` (already in the upstream spec).
- **References:** see `references.md`.
- **Product alignment:** mission "check-ins ... used to adjust workouts"; roadmap "Personal API is read-only, nothing is
  pushed to the watch"; every level leads with a "so what" sentence.

## Standards Applied

- global/module-boundaries — new core use case + ports, adapters in app, DTOs never cross into core
- backend/kotlin-style, backend/rest-api, backend/time-and-clock — new controller, contract in ADR 0015, Clock
- database/migrations, database/raw-plus-parsed — V10, parsed columns + raw jsonb for workout steps and sets
- garmin/adding-an-endpoint, garmin/sync-model, testing/garmin-fixtures — the workouts endpoint as an enrichment
- testing/test-levels — core fakes, WireMock, Testcontainers
- frontend/api-layer, frontend/ui-states, frontend/design-anti-patterns — web page; v4 design docs for both clients
