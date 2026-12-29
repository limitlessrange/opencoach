> **Update 2026-11-29 (after approval):** the user is away and the model must stay exchangeable ("local, Gemini or
> Claude", Gemini key first). The ADR (`docs/adr/0021-week-planner-coach.md`) therefore puts a provider-neutral
> `LanguageModel` port in core with an OpenAI-compatible adapter (Gemini + local servers), a `fake` adapter, and Claude
> later on its official SDK. The Task 2 spikes move to ADR 0021 §13 (real-data check at the end). The ADR supersedes the
> task details below where they differ.

# Week planner + real coach (slice 1 of 3)

## Context

The user asked for help getting a grip on weight, meals and activities, and for GarminCoach to be a real coach. Today GarminCoach explains the past and today (today's call, weekly verdict, strength
and pain-aware advice, check-in), but it never **plans ahead** and never talks back. The user wants a coach that plans
the week (workouts in the slots their calendar leaves free, meals through their Mealie), checks how they feel, adjusts
when life or the body says so, and helps with weight.

Shaping answers (2026-11-29):
- **Coach brain:** an outside LLM is OK ("Claude or Gemini"). Role: **the LLM plans, deterministic rules guard.**
  The existing signals are hard guardrails the LLM can't overrule. This reverses the roadmap's 2026-11-20 "no outside
  LLM" rule, so it gets its own ADR with the data-leaving decision written out (like ADR 0019 §0).
- **Calendar:** secret ICS feed URL(s), read-only, any provider (work + private).
- **Mealie:** the coach plans meals **into** Mealie's meal plan from the user's Mealie recipes.
- **Weight:** weighs in Garmin (the Personal API has `/weight-service/weight/range`, `/weight/all` and
  `/goal-service/goal/user/effective/weightgoal`, checked in `docs/garmin/personal-api-schemas.txt:39,114,119`).
  Food was logged in MyFitnessPal, which is now paid, so GarminCoach builds its own food log (slice 2).
- **First slice:** week plan + coach chat. Food log in slice 2. **Web + app**, design v4, no external visuals.

Spikes done: Garmin weight/goal endpoints are in the official spec. Mealie (v2+) API: long-lived API tokens from
`/user/profile/api-tokens`, meal plans under `/api/households/mealplans` (not `/api/groups/…`). The user's Mealie
version and whether their recipes carry nutrition are NOT verified yet → Task 2 spike.

## Slices

1. **This spec: Week planner + coach.** Weight from Garmin, ICS calendars, Mealie read + write, LLM-drafted week
   with guardrails, Sunday review, mid-week adjust, coach chat. Web + app.
2. **Food log** (next spec): "ate my planned meal" (Mealie recipe nutrition × portion), Open Food Facts search + barcode
   scan in the app, "describe it" estimates by the LLM, daily kcal + protein target (higher on training days) from the
   weight trend, goal and Garmin active calories. The coach then also coaches the eating.
3. **Later:** Gemini as a second provider behind the same port; planned workouts published as an ICS feed the user
   subscribes to; push reminders.

---

## Task 1: Save spec documentation

Create `agent-os/specs/2026-11-29-HHMM-week-planner-coach/` with `plan.md` (this plan), `shape.md` (scope, the
shaping answers above, decisions below), `standards.md` (full text of the standards listed under Standards),
`references.md` (the reference implementations below). No visuals.

## Task 2: Spikes (≤ 15 min each, read-only, counts only)

- **Mealie:** the user gives the Mealie URL + version; with their consent, call `GET /api/app/about` and
  `GET /api/recipes?perPage=…` with their token from a shell they control (agents never see the token): how many
  recipes, how many have `nutrition.calories`, which tags/categories exist, meal plan `entryType` values. Result goes
  into the ADR. If few recipes carry nutrition, slice 1 plans meals without kcal and slice 2 adds estimates.
- **Weight:** on a DB copy, no; this is a new stream. Use the stub + fixture from the official spec; the real-data
  check happens after sync like earlier levels (counts only: weigh-ins in the last 90 days).
- **ICS:** the user exports one feed URL; count events/recurring events in the next 14 days with a throwaway local
  script (no storing). Confirms ical4j handles their provider's RRULE/timezone output.

## Task 3: ADR 0021 "Week planner and LLM coach" (architect, user accepts)

Sections:
0. **Health data leaves the server (needs the user's explicit OK):** what goes to the LLM provider (a compact,
   computed summary: readiness/verdict words, load numbers, check-in answers, open pain spots by body-part name,
   weight trend, busy intervals without titles, recipe names), what never goes (Garmin JSON, keys, tokens, names
   of calendar events unless the user turns that on, other users' data). Opt-in per user, off by default; the admin
   sets the provider key in `backend.env` (`ANTHROPIC_API_KEY`), never in the DB or UI. Cost ballpark (Opus 5.5:
   ~$0.10–0.20 per week plan, cents per chat turn). Roadmap "Deprioritised" line rewritten.
1. **Provider port** `core/coach/port/CoachModel` (draft week, repair week, chat turn with tools); adapter
   `app/coach/ClaudeCoachModel` on the official Java SDK (`com.anthropic:anthropic-java`), model `claude-opus-5-5`
   (configurable), adaptive thinking, structured output for the week draft, server-side refusal fallback on, prompt
   caching on the stable system prompt + tool list. Messages API with our own loop (not Managed Agents): every tool
   reads our own DB, the planner is a code-controlled workflow, and session history stays in our Postgres.
   Gemini = a second adapter later. Tests and the stub use `FakeCoachModel`; `api.anthropic.com` joins
   `backend/gradle/test-hosts`.
2. **Guardrails** (core, deterministic, the LLM can't overrule): each day's planned intensity ≤ the cap from today's
   call / readiness (ADR 0004/0009) and the WATCH-week cap (ADR 0020); no exercise loading an open pain spot's
   `avoidParts` (ADR 0016); strength increases follow HOLD/HOLD_WEEK (ADR 0015); no two HARD days in a row; at least
   one rest day; every workout inside a free calendar slot incl. travel buffer; nothing within N hours of bedtime
   (from Garmin's sleep times). Violations go back to the model once or twice as repair input; whatever still
   violates is downgraded deterministically (HARD → EASY → REST) and marked as such.
2b. **Coach intake:** the first coach conversation is an intake: goals (weight target + date, training goal), fixed
   sessions (e.g. basketball practice), preferred workout times, sessions per week, meals per day, food dislikes.
   Stored as a per-user `coach_profile` the user can edit in Settings; it is user-entered, so it may go to the LLM.
3. **Plan lifecycle:** DRAFT (Sunday evening or on demand) → ACCEPTED (user) → items PLANNED / DONE (auto when a Garmin
   activity of the matching kind lands that day) / MOVED / SKIPPED. Mid-week: when the morning check-in, today's call
   or the calendar conflicts with today's or tomorrow's plan, the coach proposes a change (shown as a proposal with
   Accept/Keep), never a silent edit.
4. **Integrations + secrets:** ICS URLs and the Mealie token are credentials. Write-only API (like ADR 0002), never
   returned, logged or sent to the LLM; stored encrypted (AES-GCM, key `GARMINCOACH_SECRETS_KEY` in `backend.env`) in a
   per-user `integration` table, cascade on user delete. The Mealie base URL is per user (default from env, since the
   household shares one instance). Mealie writes: create/update/delete only meal plan entries GarminCoach created (we
   store their Mealie ids), done on Accept.
5. **Weight stream:** new Garmin stream `weight` (`/weight-service/weight/range`) + weight goal, per the
   adding-an-endpoint checklist; 7-day trend line; goal from Garmin, else set in Settings.
6. **REST contract** (both clients copy it): `GET /api/week?week=2026-W49`, `POST /api/week/draft`,
   `POST /api/week/{id}/accept`, `PATCH /api/week/items/{id}` (done/moved/skipped), `GET|POST /api/coach/proposals…`,
   `GET /api/coach/conversation`, `POST /api/coach/messages`, `PUT|DELETE /api/integrations/{calendar|mealie}`,
   `GET /api/integrations` (status only), `GET /api/weight`.
7. **Words** (NL/EN, frozen, parity tests in both clients, as in ADR 0020 §7).

## Task 4: Backend, Garmin weight stream (backend-implementer)

Spec → generate → `garmin-client` method → `GarminClientDataSource` mapping → port method → `weight_entry` +
`weight_goal` tables (new Flyway `V14__weight.sql`, `user_id` + RLS, raw jsonb) → sync stream → fixtures passing the
contract test → stub data. `GET /api/weight` via `OverviewQueries`.

## Task 5: Backend, integrations (backend-implementer)

`V15__integrations.sql` (encrypted credentials, Mealie entry ids, cached busy intervals). App adapters:
`app/calendar/IcsCalendarSource` (ical4j, RRULE + timezones, fetch timeout, only busy intervals reach core) and
`app/mealie/MealieClient` (recipes, meal plan CRUD for our own entries). Core ports `CalendarPort`, `MealPlanPort`.
WireMock tests for both; secrets tests (value never in responses/logs). Test-hosts guard extended.

## Task 6: Backend, planner core + guardrails (backend-implementer)

`core/planner/`: `WeekPlan`, `PlannedWorkout`, `PlannedMeal`, `FreeSlotFinder`, `PlanGuardrails`,
`WeekPlannerUseCase` (gather context → `CoachModel.draftWeek` → guardrails → repair ≤ 2 → deterministic downgrade →
store DRAFT), `AdjustUseCase` (check-in/call/calendar conflict → proposal), activity → DONE matching. Unit tests with
in-memory fakes and `FakeCoachModel`, incl. a model that keeps proposing a forbidden HARD day. `V16__week_plan.sql`.
Scheduler: Sunday 18:00 in the user's zone creates next week's DRAFT for opted-in users.

## Task 7: Backend, Claude adapter + coach chat (backend-implementer, reviewer on opus: risky diff)

`ClaudeCoachModel` (Java SDK, structured week draft, chat with tools `get_week`, `get_today`, `get_free_slots`,
`search_recipes`, `get_weight_trend`, `propose_change`; `propose_change` only creates a proposal that runs through the
guardrails). Conversation stored per user (`V17__coach_conversation.sql`). WireMock on the Messages endpoint for the
adapter test; no real API call in any test. Data-minimisation test: the request body never contains a Garmin raw
field, a token, an ICS URL or an event title.

## Task 8: Web (frontend-implementer + ui-ux-designer review)

Designer first decides placement (a 6th tab vs Week inside Vandaag/Trainingen; the app can't take a 6th tab without
"More"). Then the Week screen: 7 days, each with busy blocks (grey), planned workout (kind, intensity, time, why), meals, check-in
mark, done/skipped; draft banner with Accept; proposal card on Vandaag ("Je voelt je slecht, zullen we de intervallen
van vandaag vervangen door wandelen?"). Coach chat page. Settings → "Koppelingen" panel (calendar URLs, Mealie token,
coach opt-in with the §0 data sentence). Weight trend row on Presteren/Week. Words from ADR §7.

## Task 9: App (mobile-implementer + designer review)

Same screens in the KMP/Compose shell: Week tab, proposal card, chat, Koppelingen in settings. JVM snapshots +
simulator click-through via the device tools.

## Task 10: Stub, verification, docs, retro

Stub: weight fixtures, a Mealie stub endpoint set + an ICS fixture in `garmin-stub` (or a sibling stub), backend-stub
with `FakeCoachModel`. Full verification (below), compose smoke, README/ADR/`docs/next-levels.md`/roadmap updated,
retro 022.

---

## Standards

backend/kotlin-style, backend/rest-api, backend/time-and-clock, database/migrations, database/raw-plus-parsed,
garmin/adding-an-endpoint, garmin/sync-model, garmin/spec-deviations, global/module-boundaries, global/secrets,
frontend/api-layer, frontend/ui-states, frontend/design-anti-patterns, testing/test-levels, testing/garmin-fixtures,
process/delegation, process/verification, process/retrospective.

## References (to study per task)

- **Guardrail inputs (reuse, don't re-derive):** `core/call/TodayCall.kt` (`decide`, `CallLevel {REST, EASY, NORMAL,
  GO}` in `call/CallModels.kt:16`, WEEK_CAREFUL cap `TodayCall.kt:115`); `core/fitness/WeekVerdictService.kt` +
  `WeekModels.kt` (`WeekVerdicts`, `WeekCall`); `core/strength/StrengthCoach.kt` (HOLD / HOLD_WEEK, `HoldRule` in
  `StrengthModels.kt:128`); `core/bodycoach/BodyCoach.kt` + `BodyCoachService.kt` (open spots, STRETCH/GENTLE/REST,
  avoidParts); load ratio `core/dashboard/DashboardService.kt:170` with `TodayCall.SAFE_MAX_LOAD_RATIO`.
  Planned intensity maps 1:1 onto `CallLevel` (HARD = GO), so "today's item ≤ today's call" is a plain comparison.
- **Check-in:** `core/checkin/CheckIn.kt` is energy-only; soreness lives in the body log (ADR 0009). The planner reads
  both; no new check-in question in slice 1.
- **Per-user plumbing:** `app/persistence/UserScope.kt` + `web/UserScopeFilter.kt` + `RequestUser.kt`; RLS pattern
  `V13__multi_user.sql:56`. New tables copy it. Zone is still global (`GarminCoachProperties.kt:35`, U7 deferred), so
  the Sunday job runs in `garmincoach.sync.zone`.
- **Outbound HTTP:** only JDK `HttpClient` today (`garmin-client/.../GarminPersonalApiClient.kt:38`); Mealie and ICS
  adapters use the same, the Anthropic SDK brings its own client inside `app`.
- **Scheduling:** `app/scheduling/SyncScheduler.kt` (crons, single-thread executor, `SyncUsers`).
- **REST + reads:** controllers in `app/web/`, reads via `core/port/OverviewQueries.kt` / `JdbcOverviewQueries.kt`.
- **Web:** nav `frontend/components/ui/AppShell.tsx:13` (5 tabs), labels `lib/i18n/nl/common.ts`; settings
  `app/settings/page.tsx` + `components/StatusPanel.tsx` / `GarminConnectionCard.tsx` (write-only key form to copy for
  Koppelingen); `lib/api.ts`; check-in `components/home/CheckInPanel.tsx`; `/presteren/week` (ADR 0020) for week UI.
- **App:** `mobile/iosApp/GarminCoach/GarminCoachApp.swift:14` (`AppTab`, 5 tabs; a 6th tab puts iPhone into "More",
  so the designer must decide where Week lives), Compose screens `mobile/ui/.../screens/`, `GarminCoachApi.kt`,
  `Stores.kt` / `AppHost.kt`.
- **Design:** `docs/design/v4/system.md` (§5 placement per screen, §9 shell), `docs/design/glossary-nl.md`.

## Verification

- Backend: `cd backend && ./gradlew build test --rerun --console=plain` (Docker up; counts from test-results XML).
- Frontend: `cd frontend && npm run lint && npm run typecheck && npm test && npm run build`.
- Mobile: `cd mobile && ./gradlew build --rerun-tasks --console=plain`.
- Stub stack: `docker compose --profile stub up -d --build …` → draft a week (FakeCoachModel), accept, check the Mealie
  stub received the entries, report bad energy in the check-in → proposal appears.
- Real-data check (user's consent, counts only): one real draft with Claude on the user's account; guardrail
  violations repaired/downgraded count; Mealie entries visible in their Mealie.
