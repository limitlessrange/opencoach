# References for Fitter or careful

## Backend
- `backend/core/.../core/status/PerformingRules.kt` — S3 rolling weeks and normal week; constants + table tests pattern.
- `backend/core/.../core/status/ThenVsNow.kt` — S16 means with the 0.5 × sd margin rule; `VerloopWeeks` (S16a,
  recovered/judged mornings per ISO week from the batched dashboards).
- `backend/core/.../core/status/StatusService.kt:241,308-339` — performing, `vo2Series` (GENERIC before CYCLING),
  `vo2Max` change12w (S22/S16b), `fitnessAge`. One `Instant.now(clock)` per request.
- `backend/core/.../core/status/RecoveryRules.kt` — per-morning recovery state (S4).
- `backend/core/.../core/call/TodayCall.kt` — caps (`SAFE_MAX_LOAD_RATIO` 1.3), cap priority, `select`;
  `CallModels.kt` ReasonCode / CallReason; `CallAssembler.kt` shared by `/api/home` and `/api/status`.
- `backend/core/.../core/status/VerdictLead.kt` — S8 lead table.
- `backend/core/.../core/strength/StrengthCoach.kt:167-200` — `adviceOf`, `held()` HOLD with PART_PAIN/PART_SORE;
  `StrengthService.kt` inputs; `StrengthModels.kt:56-57` enums.
- `backend/app/.../web/StatusResponse.kt`, `StrengthResponse.kt`, call reason DTOs; `config/StatusConfiguration.kt`.
- `backend/app/src/test/.../status/StatusScenariosTest.kt` — scenario fixtures written with
  `GARMINCOACH_WRITE_FIXTURES=1`; `web/*JsonShapeTest.kt` — STRICT shape tests.

## Web
- `frontend/components/status/Answers.tsx:196-211` (Presteren answer on Today), `AllNumbersView.tsx:128` (PresterenCard,
  Vo2Card), `VerloopView.tsx:167` (week rows), `app/presteren/page.tsx`, `lib/api.ts:1056-1296` (status types),
  `lib/i18n/{nl,en}/status.ts`, `tests/status/backendFixtures.test.tsx`.

## App
- `mobile/ui/.../screens/today/Pages.kt:340` `PerformingSection`; `screens/today/DetailV4.kt:434` Vo2Card;
  `screens/days/VerloopScreen.kt:232` week rows; `mobile/iosApp/GarminCoach/GarminCoachApp.swift` `Route`;
  `mobile/shared/.../api/StatusDto.kt`; `i18n/V3Dict.kt`, `V4Dict.kt`.

## ADRs
0004 (load ratio R6/R7), 0009 §5 (call), 0011 (ranges, U6 trends), 0013 (history), 0014 (status S3/S4/S8/S16/S22/S28),
0015 (strength advice, K3), 0016 (HOLD, P-rulings).
