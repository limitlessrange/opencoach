# Level 5: The "experience" home: body map, follow-ups, last workout, today's call

## Context
The user and other Garmin users saw Level 4: all the information is there, but where is the dashboard, and what does
it all mean? The current Today page is a long metric report with no conclusion (it could say "Ready, a day to go hard"
next to a very short night and several sore areas). The user's vision: an *experience* home with a simple body picture
whose muscle groups you tap when something hurts, a question about it the next day, a nice card about the last
workout, and one sentence that says what it all means. The current page is "amazing" but belongs one click deeper as
day-to-day details. This pulls roadmap "Later" 1 (stiffness/pain "what loosens you up") and 3 ("Today's call")
forward.

Shaping decisions (user, 2026-11-20):
- **Home = new page at `/`**; the current dashboard moves to **"Day details"** (e.g. `/day`), unchanged apart from
  the route/nav. Workouts and What works stay.
- **Home contains:** (1) the body map + follow-up questions, (2) a last-workout card (what you did + how your body
  responded, ADR 0007), (3) a one-line call, (4) a pain insight.
- **Body map:** front + back view, ~30 muscle groups with left/right (e.g. left calf, right hamstring, lower back,
  neck, left shoulder). Tap a part → choose **stiff / sore / pain** and **mild / moderate / bad**. Large enough tap
  targets on a phone; keyboard and screen-reader accessible (list fallback).
- **Follow-up next day:** "Yesterday your lower back was sore (after basketball). Today?" → Better / Same / Worse /
  Gone. Repeats daily until Gone; each part has a history.
- **Learning which workouts help or hurt (both):** automatic matching of a part's better/worse with the previous
  day's workouts, plus an optional tag in the follow-up ("I think this came from / helped: basketball"). Example the
  user wants to see: "Lower back is worse the day after basketball, and better the day after a hip workout (4 of 5
  times): strengthening hips may help." Shown with N, "in your data", minimum N, never a diagnosis (guardrails in
  `docs/product/usp-and-next.md`).
- **One-line call:** deterministic templates (no LLM) combining readiness, the check-in/body log, last night's sleep
  vs. baseline, recent load and the last workout; it must not contradict visible strain signs; 2–3 "because" reasons.
- **Existing Level 4 check-in** (energy, soreness, 10 areas) is folded into the body log; existing rows are migrated
  by the architect's mapping rule (few rows exist).
- **Design process:** the designer builds **3 directions** as clickable prototypes on stub data; the user (and the
  other Garmin users) pick one before the team builds.
- **Budget:** design round ≤ $25eq; build ≤ $120eq, Opus ≤ 60%, main ≤ 15%. Retro 006–008 rules apply (incl. no
  `gradlew --stop`).

## Task 1: Save spec documentation
`agent-os/specs/2026-11-20-<HHMM>-experience-home/` with plan.md, shape.md, standards.md (Level 4 list +
frontend/design-anti-patterns already in it), references.md. Update roadmap (Level 5 = this; pain tracker and
Today's call pulled forward) and `docs/next-levels.md` "Now". Commit.

## Task 2: Design round (main spawns ONE `ui-ux-designer`, opus)
- Input: spec folder, `docs/design/direction.md`, Level 4 direction, the user's quotes above.
- Output: `docs/design/level5/` with 3 directions, each a static clickable prototype page in `frontend/` behind a
  `/prototype/<a|b|c>` route on stub-shaped mock data (no backend change): home with body map (tap → kind +
  severity), a follow-up question, last-workout card, one-line call, pain insight, and the link to Day details.
  Screenshots 360 / 1440 / 3440 light + dark for each.
- Body drawing: own simple SVG (no copyrighted anatomy art), ~30 named paths with L/R ids.
- Main shows the user the screenshots; the user picks (or mixes). Decision recorded in `docs/design/level5/choice.md`.

## Task 3: Build team (after the pick): architect (opus), backend-lead (sonnet), frontend-lead (sonnet)
- **Architect, ADR 0009:** body-part catalogue (ids, L/R, front/back), body-log model (part, kind, severity, date),
  follow-up answers (better/same/worse/gone, optional workout tag), migration of the V6 check-in rows, pain-insight
  definition (previous-day workout type → next-day change per part; minimum N; auto vs. tagged counts), today's-call
  templates and rules, REST contract (`/api/home`, body-log GET/PUT for today, follow-ups), stub scenarios (an open
  complaint, a follow-up due, an insight with enough data, one not enough).
- **Backend lead:** V7 migration, core services (no Spring) reusing `InsightsService`, `WorkoutResponseService`,
  `DashboardService`; JDBC + controllers; tests (core fakes, Testcontainers, e2e, stub).
- **Frontend lead:** build the chosen direction as the real home; move the current dashboard to Day details;
  remove the prototype routes; designer final review on stub screenshots.

## Task 4: Integrate, verify, retro 009
Same as Level 4: leads merge with the checklist; architect final review + full verification + stub smoke; main
rebuilds and restarts the user's backend jar (applies V7) and reloads :3000; retro 009 against the budget.

## References
- Level 4: ADR 0008, `core/.../insights/`, check-in (V6 `morning_checkin`, `components/dashboard/YourMorning.tsx`)
- Level 3: ADR 0007, `core/.../workout/WorkoutResponseService.kt`, `frontend/app/workouts/*`
- Dashboard: ADR 0004, `core/.../dashboard/DashboardService.kt`, `frontend/components/dashboard/*`
- Design: `docs/design/direction.md`, `docs/design/level4-direction.md`; product guardrails `docs/product/usp-and-next.md`

## Verification
- Design round: 3 prototypes render at 360 / 1440 / 3440 light/dark without overflow; body map works by tap and
  keyboard; user's pick recorded.
- Build: backend `./gradlew build --rerun-tasks`; frontend lint/typecheck/test/build; stub: log a part, next day a
  follow-up appears (stub clock), insight shows N or "not enough data yet"; Day details still shows the full Level 4
  page; real data: V7 applies, existing check-in migrated, home renders.
