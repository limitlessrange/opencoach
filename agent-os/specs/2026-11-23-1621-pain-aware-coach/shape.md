# Pain-aware coach — Shaping Notes

## Scope
User (2026-11-23): can the workout coach see which areas need improvement based on pain or discomfort? → ideally
with specific workouts or stretch exercises from a good workout library → both. So what: *GarminCoach tells you what to stretch or strengthen for the spots you
log, and holds back extra weight where it hurts.*

## Constraint check and spikes (retro 017 P5)
- Garmin Personal API is read-only: suggestions live in GarminCoach; the user adds exercises to Garmin workouts.
- free-exercise-db (github.com/yuhonas/free-exercise-db): Unlicense; upstream wrkout/exercises.json Unlicense.
  876 exercises: strength 584, stretching 123, plyometrics 61, powerlifting 38, olympic weightlifting 35, strongman 21,
  cardio 14. 17 muscle groups. 3 lack images, 5 lack instructions. Photos: 1,746 files, 98.7 MB. Photo provenance
  NOT stated anywhere (risk, accepted by the user for a personal app).
- Library ↔ Garmin FIT exercise names (FIT SDK 21.222.0, 3,692 names in 51 classes): exact 75, token-set 110,
  +58 near (Jaccard ≥ 0.75); stretches 17/123. Garmin stretches live in `WarmUpExerciseName` (STRETCH_CALF, …).
- Body map: 70 parts, 10 regions, 37 base ids (anatomical). No exercise ↔ part mapping exists.
- Real data (counts only, consent given): body_log since 2026-11-21, 5 entries / 2 days / 3 parts (glute-medius
  PAIN+SORE, it-band SORE+STIFF, lower-back PAIN); 0 journal entries.

## Decisions
- Bundle photos (offline), curated subset only, re-encoded ≤ 480 px.
- "Careful with pain": STIFF/SORE → stretches + mobility; PAIN MILD → gentle mobility only + physio line when it
  lasts; PAIN MODERATE/BAD → no exercises, rest/physio line, strength advice for the area held back.
- Placement: body-part page + "Voor je lichaam" on the Kracht page. No Vandaag line, no library browser in v1.
- Web + iPhone app.
- Deferred: push/pull and left/right balance, library browser, recurring-threshold calibration (after ~6 weeks).

## Context
- Visuals: none (designer within v4). References: references.md. Product: roadmap "Later 1" (mobility suggestions).
