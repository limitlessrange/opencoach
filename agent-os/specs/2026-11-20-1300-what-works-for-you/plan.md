# Level 4: What works for you + morning check-in

## Context
The user feels GarminCoach is "a prettier Garmin Connect page" and lacks a wow. Product research
(`docs/product/usp-and-next.md`, USP in `agent-os/product/mission.md`) ranked #1 "What works for you" (personal
effect cards from existing history; works on day one) and #2 the morning check-in (start collecting data now). The
roadmap (`agent-os/product/roadmap.md` "Next") makes them Level 4. Level 3 (ADR 0007) already computes, per session,
morning 1/2 response vs. baselines; Level 4 aggregates it.

Shaping decisions (user, 2026-11-20):
- **Placement:** top 3 cards as a strip on the daily dashboard (the "so what"), plus an `/insights` page with all
  cards, including "not enough data yet (3 of 5)" ones. A card links to the sessions behind it (ADR 0007 pages).
- **Comparison:** the next-morning value vs. *your baseline* (7-day average), sized in units of your 28-day SD
  (ADR 0004 P1/R22), same yardstick as dashboard and Level 3. Show N. Minimum ~5 sessions.
- **Card kinds (all four):**
  1. per session type ("Yoga → HRV +6 ms next morning, +0.9 SD, 14 sessions");
  2. recovery duration ("Basketball → back to normal after 2 nights"), from morning 1 + 2;
  3. time of day (morning vs. evening split of a type), only when both groups reach minimum N;
  4. back-to-back days ("two basketball days in a row → sleep −8").
- **Check-in:** energy 1–5, soreness 1–5, stiff/sore area chips (neck, shoulders, upper back, lower back, hips,
  knees, ankles, …; architect fixes the list). Today only, editable all day, no back-fill. Prompt on the dashboard
  until done. Local DB write (new V6 table), never a Garmin write.
- **You vs. Garmin:** today's pair in one line ("You 4/5, readiness 58: you feel better than Garmin thinks") plus a
  14-day two-row strip (your rating vs. readiness). Agreement stats later (~20 entries).
- **Guardrails:** associations, "in your data", N shown; no medical claims; below minimum N say so, never guess.
- **Visuals:** none; Morning edition look (360 / 1440 / 3440, light/dark).
- **Budget (retro 007):** ≤ $110eq, Opus ≤ 62%, main ≤ 20%. Retro 006/007 usage rules apply.

## Task 1: Save spec documentation
Create `agent-os/specs/2026-11-20-<HHMM>-what-works-for-you/` with `plan.md` (this plan), `shape.md` (decisions
above), `standards.md` (full text of: global/module-boundaries, backend/rest-api, backend/time-and-clock,
backend/kotlin-style, database/migrations, frontend/api-layer, frontend/ui-states, frontend/design-anti-patterns,
testing/test-levels, process/delegation, process/verification, process/retrospective) and `references.md`. Add the
spec path to `docs/next-levels.md` "Now". Commit.

## Task 2: Spawn a fresh team
Main spawns **architect (opus)**, **backend-lead (sonnet)**, **frontend-lead (sonnet)**. Brief = spec folder +
`docs/next-levels.md` "Now"; no history in messages. Only the architect reports to main, at milestones, ≤ 10 lines.

## Task 3: Architect: ADR 0008 + REST contract (contract-first)
- Effect definition per card kind: metrics (next-morning HRV, resting HR, sleep score, sleep duration, readiness),
  delta vs. 7-day baseline in SD units (P1, R22 fallback), minimum N, how overlap (ADR 0007) is handled (exclude or
  flag), time-of-day boundary in `garmincoach.sync.zone`, "back to normal" rule, back-to-back definition, ranking
  (effect size, then N), how many on the dashboard (3).
- Effect wording templates (deterministic, no LLM), "not enough data yet (n of m)".
- Check-in: V6 table (one row per calendar date, natural key date, upsert), area enum, "today" from `Clock` + zone,
  reject other dates.
- Endpoints (proposal, architect decides):
  - `GET /api/insights` (all cards incl. insufficient ones);
  - `GET /api/checkin/today`, `PUT /api/checkin/today` (JSON, within the ADR 0002 §6 filter);
  - additive fields on `/api/dashboard`: `insights` (top 3), `checkin` (today or null), `youVsGarmin` (14 days).
- Stub (ADR 0006): seeded effects for each card kind, a type below minimum N, and the both-NOT_YET state (retro 007
  open item). Contract nullability fixtures (retro 007).
- Announce to both leads; then parallel.

## Task 4: Backend lead (sonnet)
- **core:** `InsightsService` (no Spring) aggregating `WorkoutResponseService` results
  (`core/.../workout/`), reusing baseline/SD logic from `core/dashboard/DashboardService.kt`. A check-in model +
  repository port in `core/port/`.
- **app:** `V6__morning_checkin.sql`, JDBC repository (upsert), reads via `OverviewQueries`, controller + web DTOs
  next to `DataController`/`DashboardResponse`. Compute on read (cache only if measured slow).
- **Tests:** core unit tests with fakes per card kind incl. minimum-N, SD fallback, overlap, time-of-day boundary,
  back-to-back; app Testcontainers for JSON shape, check-in upsert, other-date rejection, Host/Origin filter on PUT;
  `@SpringBootTest` e2e; stub scenario tests.
- Main applies V6 to the real DB by restarting the user's backend.

## Task 5: Frontend lead (sonnet) + ui-ux-designer (opus, one direction pass + final review)
- Dashboard: check-in card (prompt → three taps → saved, editable), you-vs-Garmin line + 14-day strip, top-3
  insight strip with link to `/insights`.
- `frontend/app/insights/page.tsx`: all cards grouped by kind, insufficient ones muted with "n of m".
- Reuse `components/dashboard/*`, `lib/format.ts`, the shared verdict helper from Level 3; types in `lib/api.ts`.
- Accessible chip/1–5 controls (keyboard, labels); ui-states for loading/error/saving.

## Task 6: Integrate, verify, retro 008
- Leads merge their own reviewed work (merge checklist from retro 007). Architect final review on the merged tree.
- Main restarts the user's backend (V6 applies) and checks `/insights` on real data (counts only in logs).
- Retro 008 with `tools/usage-report.py --since <level start>` against the budget; end teammates.

## References
- `backend/core/src/main/kotlin/dev/garmincoach/core/dashboard/{Dashboard,DashboardService}.kt`
- Level 3 workout response: `core/.../workout/` (WorkoutResponseService), `app/web/` workout controller + DTOs
- `app/persistence/{JdbcOverviewQueries,JdbcDashboardInputs,JdbcActivityRepository}.kt`
- `frontend/components/dashboard/*`, `frontend/app/workouts/*`, `frontend/lib/{api,format}.ts`
- `docs/design/direction.md`; ADRs 0002 (§6 filter), 0004, 0006, 0007; `docs/product/usp-and-next.md` §3–4

## Verification
- Backend: `cd backend && ./gradlew build --rerun-tasks --console=plain`, counts from the test XML.
- Frontend: `npm run lint && npm run typecheck && npm test && npm run build` (W5 load rule).
- Stub stack :13001: dashboard strip + check-in flow (save, edit, reload), `/insights` shows every card kind and an
  insufficient card; screenshots 360 / 1440 / 3440 light/dark without overflow; both-NOT_YET state on screen.
- Real data (main): backend restart applies V6; `/insights` renders; a check-in saves and shows in you-vs-Garmin.
