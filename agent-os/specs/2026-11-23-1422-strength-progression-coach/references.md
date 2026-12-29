# References for the strength progression coach

## User-written state (Done / Dismiss, settings)
- **Check-in** — V6, `core/checkin/`, `CheckinRepository`, `JdbcCheckinRepository`, `CheckinController` (GET/PUT).
  Web `components/status/CheckInPanel.tsx:50-114` (tap = saved, revert + "Niet opgeslagen · Opnieuw").
  App `TodayStore.answer()` `mobile/shared/.../state/Stores.kt:120-135`.
- **Journal moments dismiss/label** — `JournalController` PUT `/moments/{id}/dismiss`; web `dismissMoment`
  `frontend/lib/api.ts:1009`, `components/journal/JournalPrompts.tsx:87`; app `TodayStore.dismissMoment` `Stores.kt:171`.

## Per-activity enrichment (the workouts fetch)
- `core/sync/ActivityEnricher.kt:26-72` (generic `fetch(...)` with UNAVAILABLE / FAILED / abort rules),
  `PendingActivity` + `ActivityRepository` in `core/port/Repositories.kt:43-69`, `JdbcActivityRepository.kt:84-145`,
  V2 (`detail_status` columns, backfill, pending index).
- Re-decoding stored FIT files without Garmin: `core/sync/RouteBackfill.kt`, V7 `route_status`,
  `FitRouteDecoderAdapter.kt` (for the SetMesg spike).

## Reads and charts
- `app/persistence/JdbcWorkoutQueries.kt` + `WorkoutQueries` port (activity reads for a feature).
- Web: `components/status/DetailCharts.tsx` `LoadMultiples` (:162), `RangeLine` (:26); `RangeControl` in
  `components/status/DomainView.tsx:68` (extract to share); `components/useKeyedRead.ts`; `components/ui/AppShell.tsx`.
- App: `ui/.../screens/today/DetailV4.kt` `LoadSmallMultiples` (:373); `screens/workouts/WorkoutsScreen.kt`;
  routes `ui/src/iosMain/.../ScreenViewController.kt:61-69`.

## Contract fixtures shared by backend, web and app
- `docs/adr/0014-fixtures/` → `frontend/tests/fixtures/adr0014`, `frontend/tests/status/backendFixtures.test.tsx`,
  `mobile/shared/src/commonTest/.../AdrFixturesTest.kt`.
