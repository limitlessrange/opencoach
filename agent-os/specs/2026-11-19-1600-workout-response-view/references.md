# References for Workout response view
- Dashboard pipeline (baselines, readiness, verdict margins):
  - `backend/core/src/main/kotlin/dev/garmincoach/core/dashboard/{Dashboard,DashboardService}.kt`
  - `backend/app/src/main/kotlin/dev/garmincoach/app/persistence/JdbcDashboardInputs.kt`
  - `backend/app/src/main/kotlin/dev/garmincoach/app/web/DashboardResponse.kt`
- Activity model and storage:
  - `backend/core/src/main/kotlin/dev/garmincoach/core/model/Activity.kt`
  - `backend/core/src/main/kotlin/dev/garmincoach/core/sync/ActivityEnricher.kt` (detail/FIT/HR samples)
  - `backend/app/src/main/kotlin/dev/garmincoach/app/persistence/JdbcActivityRepository.kt`
  - columns `recovery_heart_rate`, `hr_time_in_zone_seconds`, `body_battery_difference`, `training_effect_label`,
    `detail_raw`
- Frontend:
  - `frontend/components/dashboard/{DailyDashboard,Sparkline,Bars,Metric,MetricGroups}.tsx`
  - `frontend/lib/{api,format}.ts`
  - `docs/design/direction.md` (A + wide-screen section)
- ADRs: 0004 (readiness, verdicts, P1/R22), 0005 (snapshots), 0006 (stub).

