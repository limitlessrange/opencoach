# References for Level 4: What works for you + morning check-in

## Per-session response (aggregate this, don't re-implement)

- **Location:** `backend/core/src/main/kotlin/dev/garmincoach/core/workout/{WorkoutResponseService,WorkoutRules,WorkoutModels}.kt`
- **Relevance:** morning 1/2 response per session, overlap detection, comparison (ADR 0007).
- **Key patterns:** window and morning definitions, W-rulings in ADR 0007 § Rulings.

## Baselines, SD margins, readiness

- **Location:** `backend/core/src/main/kotlin/dev/garmincoach/core/dashboard/{Dashboard,DashboardService}.kt`,
  `backend/app/src/main/kotlin/dev/garmincoach/app/persistence/JdbcDashboardInputs.kt`
- **Relevance:** 7-day baseline, 28-day SD (P1, ≥14 days), R22 fallback, readiness bands (ADR 0004).

## Web layer and persistence

- **Location:** `backend/app/src/main/kotlin/dev/garmincoach/app/web/{WorkoutController,WorkoutResponse,DashboardResponse,DataController}.kt`,
  `backend/app/src/main/kotlin/dev/garmincoach/app/persistence/{JdbcOverviewQueries,JdbcActivityRepository}.kt`
- **Relevance:** controller + DTO pattern, additive dashboard fields, plain SQL reads, upsert writes.
- Key PUT pattern and §6 Host/Origin/JSON filter: ADR 0002.

## Stub

- **Location:** `backend/garmin-stub/` (ADR 0006)
- **Relevance:** seed effects per card kind, an insufficient type, the both-NOT_YET state.

## Frontend

- **Location:** `frontend/components/dashboard/*`, `frontend/app/workouts/*`, `frontend/lib/{api,format}.ts`
- **Relevance:** Morning edition components, shared verdict helper from Level 3, typed API layer.
- Design: `docs/design/direction.md` (A + wide screens, §7.1 rulings).

## Product

- `docs/product/usp-and-next.md` §3 (#1, #2), §4 and Guardrails; `agent-os/product/{mission,roadmap}.md`.
