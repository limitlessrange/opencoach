# References for Level 7: Journal

- Effect engine: ADR 0008, `backend/core/src/main/kotlin/dev/garmincoach/core/insights/`.
- Body log, follow-ups, pain patterns, today's call: ADR 0009, `backend/core/.../body/` and `.../home/` (see ADR for paths).
- Baselines and SD margins: ADR 0004, `backend/core/.../dashboard/DashboardService.kt`.
- Body Battery events: Garmin spec `BodyBatteryDailyReportDTO.bodyBatteryActivityEvent` (`docs/garmin/personal-api-schemas.txt`), stored in `body_battery.raw`; intraday HR in `daily_heart_rate.raw`.
- Frontend: `frontend/components/home/CheckInPanel.tsx`, `frontend/components/insights/*`, `frontend/components/body/*`; design system `docs/design/system.md`.
- Stub: ADR 0006, `tools/stub/body-log-seed.sql`.
