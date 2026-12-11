# Level 3: Workout response view (Roadmap 1.3)

## Context
MVP feature 2 of GarminCoach: "how did my body respond to that yoga / basketball session?". Everything needed is
already synced: 91 activities (running 33, strength 28, basketball 12, padel 8, yoga 5, …), 89 of them with an HR
series; plus sleep, HRV, resting HR, Body Battery and the readiness/baseline engine from Level 2 (ADR 0004).
No new Garmin endpoint is needed.

Shaping decisions (user, 2026-11-19):
- **Page leads with "how did my body respond"**. Intensity details come below it.
- **Response window: up to 48 h.** Night 1 + morning 1 always; night 2 + morning 2 too. Each is compared with the
  personal baselines (7-day average, personal 28-day SD margins from P1).
- **Overlap: show it and flag it.** If another workout falls in the window, say so plainly ("you also did Strength
  on Wed"); don't hide data.
- **Comparison: same `type_key`, last ~10 sessions.** Avg/max HR, time in zones, training effect and the next-morning
  response, with a small trend.
- **Navigation:** a `/workouts` list (filter by type) and links from the day's dashboard to that day's workouts.
- **Visuals:** none; the designer extends the Morning edition look (incl. 360 / 1440 / 3440 widths).
- Usage rules from retro 006 apply (targets: ≤ $250eq, ≤ 250k context per teammate, ≤ 65% Opus).

## Task 1: Save spec documentation
Create `agent-os/specs/2026-11-19-1600-workout-response-view/` with `plan.md` (this plan), `shape.md` (the decisions
above), `standards.md` (full text of: global/module-boundaries, backend/rest-api, backend/time-and-clock,
backend/kotlin-style, frontend/api-layer, frontend/ui-states, frontend/design-anti-patterns, testing/test-levels,
process/delegation, process/verification) and `references.md` (below). No visuals. Add the spec path to the "Now"
section of `docs/next-levels.md`. Commit.

## Task 2: Spawn the Level 3 team (fresh, per retro 006)
Main spawns: **architect (opus)**, **backend-lead (sonnet)**, **frontend-lead (sonnet)**. The brief points to the spec
folder and `docs/next-levels.md` "Now"; no history in messages. Only the architect reports to main, at milestones.

## Task 3: Architect: ADR 0007 + REST contract (contract-first)
- Definitions:
  - window = activity end → morning 2 (calendar dates in `garmincoach.sync.zone`);
  - "night 1" = the sleep record whose calendar date is the day after the activity (or the same day for morning sessions);
  - overlap = any other activity whose start lies in the window.
- Recovery metrics:
  - `recovery_heart_rate` (Garmin) plus HR drop in the first 1–2 min after the end, from `activity_heart_rate_sample`
    (null when the series ends at the stop);
  - night HRV, sleep score, sleep duration and resting HR, judged against the baselines with the existing
    verdict/margin rules (ADR 0004 §5, P1/R22);
  - morning readiness score/band for morning 1 and 2.
- Endpoints:
  - `GET /api/workouts?type=&before=&limit=`: list, newest first;
  - `GET /api/workouts/{activityId}`: detail with the HR series downsampled (e.g. ≤ 300 points), zones,
    training effect, Body Battery difference, the response block and a `comparison` (last ≤ 10 of the same type).
- Day link: either add `workouts: [{id, type, name, start}]` to `/api/dashboard`, or use the list with a date filter.
  The architect decides.
- Stub (ADR 0006): make sure there are activities with HR samples, including one overlap case and a type with ≥ 10
  sessions. backend-lead owns the stub change.
- Announce the contract to both leads; then they work in parallel.

## Task 4: Backend lead (sonnet)
- **core:** a `WorkoutResponseService` (no Spring). Reuse `core/dashboard/DashboardService.kt` for the baselines and
  the readiness of mornings 1 and 2, instead of re-implementing the scoring. The read port is
  `core/port/OverviewQueries.kt`, plus the activity reads already in `core/port/Repositories.kt`.
- **app:**
  - JDBC reads in `app/persistence/JdbcOverviewQueries.kt` / `JdbcActivityRepository.kt` (plain SQL);
  - controller + response DTOs next to `app/web/DataController.kt` / `DashboardResponse.kt`
    (the web layer never exposes core types);
  - HR downsampling server-side.
- **Tests:**
  - core unit tests with fakes: window boundaries incl. a morning session, an evening session, a missing night, an
    overlap and the comparison limit;
  - app Testcontainers: the endpoint JSON shape;
  - stub scenario tests.
- No Flyway migration is expected; if one is needed, it's a new V6 and main applies it to the real DB.

## Task 5: Frontend lead (sonnet) + ui-ux-designer (opus, visible changes only)
- **Routes:**
  - `frontend/app/workouts/page.tsx`: a list with a type filter;
  - `frontend/app/workouts/[id]/page.tsx`: the detail page;
  - links from `components/dashboard/DailyDashboard.tsx` for that day's workouts.
- **Detail page order:**
  1. the response answer: night 1 / morning 1, then night 2 / morning 2 with the overlap note;
  2. the HR-over-time chart with zones;
  3. intensity facts;
  4. the comparison with a small trend.
- **Reuse:** `Sparkline.tsx`, `Bars.tsx`, `Metric.tsx`, `lib/format.ts` (`formatCode`) and the verdict/margin logic
  from the dashboard, extracted to a shared helper rather than duplicated. Types go in `lib/api.ts` from the ADR
  contract.
- The designer gets one direction pass and one final review on stub screenshots (360 / 1440 / 3440, light and dark).
  No three-direction prototype round: the Morning edition already exists.

## Task 6: Integrate, verify, retro 007
- Each lead merges its own reviewed work. The reviewer runs on sonnet by default, and on opus only for the
  core response logic.
- The architect runs the final review on the merged tree, then:
  - backend: `./gradlew build --rerun-tasks`;
  - frontend: lint, typecheck, test, build;
  - a stub smoke test on :13001.
- Main restarts the user's backend and opens screenshots of the real data (one workout of each of basketball, yoga
  and running).
- Retro 007:
  - `tools/usage-report.py` against the Level 3 targets;
  - verify that the 1-hour subagent cache took effect (`ephemeral_1h` share; E10);
  - end the teammates afterwards.

## References (for references.md)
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

## Verification (end-to-end)
- Backend: `cd backend && ./gradlew build --rerun-tasks --console=plain`, counts from the test-result XML.
  Frontend: `npm run lint && npm run typecheck && npm test && npm run build`.
- Stub stack (:13001):
  - `/workouts` lists sessions and the filter works;
  - a detail page shows the response, an overlap note and a comparison;
  - `tools/screenshot.mjs` at 360 / 1440 / 3440 shows no overflow.
- Real data (main only, counts only in logs): restart the backend, open a basketball and a yoga workout, and check
  the 48 h response renders and the overlap flag appears where there's a session the next day.
