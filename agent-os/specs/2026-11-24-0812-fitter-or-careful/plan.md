# Plan: "Fitter or careful, with evidence" (roadmap Later 2, ADR 0020)

## Context
Roadmap "Later" item 2, approved by the user on 2026-11-24. The goal is one weekly verdict
sentence: **getting fitter / stable / watch yourself**, with the evidence behind it. It is built from data that is
already synced (VO2max, resting-HR and HRV trends, fitness age, acute vs chronic load including strength). It feeds
today's call (roadmap item 3) and the strength coach (the recovery-aware hold that ADR 0015 K3 deferred). It replaces
the earlier "separate trend-charts page" idea. This runs in a fresh session per retro 018 X1 (target: main maxctx under
250k and at most 20% of $eq).

### Spike (shape-spec constraint check, live DB, read-only, counts only, rolled back, user consent 2026-11-24)
| Input | Rows | ISO weeks | Span |
|---|---|---|---|
| VO2max GENERIC | 35 (22 distinct) | 21 | 2026-05-23 → 11-22 (CYCLING 0) |
| Fitness age | 5 (2 distinct) | 2 | 2026-11-19 → 11-23 (`FITNESS_AGE` is a SNAPSHOT stream: no backfill) |
| HRV / resting HR | 185 / 185 | 28 | 2026-05-23 → 11-23 |
| Activities | 93, of which 91 have a Garmin load | 26 | only 2 yoga sessions without a load |
| Strength sessions | 28, **all 28 with `training_load` > 0** | | |

Consequences:
- Strength is already in Garmin's `training_load`, so the ADR 0004 acute/chronic load includes it. No load is
  computed from sets and no new Garmin endpoint is needed.
- Fitness age is **context only** until a snapshot exists about 84 days back. The rule ships now and switches on by
  itself around 2027-02. A fitness-age history backfill would rest on an unverified API assumption, so it is not
  built (ADR 0003 / memory "trust upstream spec").
- No Flyway migration: the verdict is computed on read from stored data, like ADR 0014.

### User decisions (AskUserQuestion, 2026-11-24)
1. Cadence: **settled week + early warning**. The verdict judges the last full Mon–Sun week and changes on Monday.
   "Watch yourself" may appear midweek when the rolling 7 days already meet the WATCH rule. FITTER only settles weekly.
2. Placement: **Presteren + own page**. One sentence at the top of the Presteren answer on Today, with › to a
   "Fitter of voorzichtig" page (evidence rows, fitness age as context, the last weeks' verdicts). Verloop week rows
   get the verdict word too.
3. Strength: **hold all increases**. While the effective verdict is WATCH, every ADD_WEIGHT / UPDATE_WORKOUT becomes
   HOLD with the new reason `WEEK_CAREFUL` (reuses ADR 0016 HOLD; a pain hold keeps its PART_* reason and spot).
4. Today's call: **reason + cap on WATCH**. WATCH adds `WEEK_CAREFUL` (LIMITS, caps at NORMAL, never GO). A settled
   FITTER adds `WEEK_FITTER` (SUPPORTS only, never raises the level). STABLE adds nothing.

## Rules draft (finalised in ADR 0020 at Task 2; thresholds are constants, tested at, below and above each edge)
`S` is the Sunday that ends the judged week. The early-warning evaluation uses `S = today` (rolling).
Six evidence rows, always in this order:
| Signal | now / then | direction | push |
|---|---|---|---|
| VO2_MAX | latest ≤ S vs newest within 28 d around S−84 (ADR 0014 S22/S16b, GENERIC else CYCLING) | UP/DOWN at ≥ 1.0 | UP → FITTER; DOWN blocks FITTER |
| FITNESS_AGE | latest ≤ S vs ≈ S−84; `then` null until history exists → context | DOWN/UP at ≥ 1.0 y | DOWN → FITTER; UP blocks FITTER |
| RESTING_HR | mean [S−27, S] vs [S−55, S−28], ≥ 14 values per side | at ≥ 0.5 × sd (S16 margin rule) | DOWN → FITTER, UP → CAREFUL |
| HRV | same windows (last-night avg) | same | UP → FITTER, DOWN → CAREFUL |
| LOAD | ADR 0004 acute7d / chronic28dWeekly at S (includes strength); `sessionsWithoutLoad` noted | — | > 1.3 → CAREFUL; ≥ 1.5 → strong |
| RECOVERY | recovered / judged mornings in [S−6, S] (ADR 0014 S4, as in Verloop S16a) | — | judged ≥ 4 and recovered·2 < judged → CAREFUL |

Verdict, first match: availability LEARNING (`need` 56 DAYS before S) or fewer than 3 of RESTING_HR / HRV / LOAD /
RECOVERY judged → `verdict: null`. **WATCH** when the load ratio is ≥ 1.5, or there are ≥ 2 CAREFUL pushes.
**FITTER** when there are ≥ 2 FITTER pushes, 0 CAREFUL pushes and no VO2/fitness-age row on the bad side.
Otherwise **STABLE**. Early warning: the rolling evaluation is WATCH and the settled week is not → `early` is served.
The effective verdict (WATCH if settled or early) feeds the call and the strength coach. The thresholds get
calibrated in the real-data check (Task 7), as was done for ADR 0014 S28.

## Contract sketch (additive, ADR 0020 §REST; no new endpoint)
- `GET /api/status` → `performing.week`:
  `{ verdict: FITTER|STABLE|WATCH|null, availability, from, to, evidence[6] {signal, now, then, unit, direction, push},
  early: null | { verdict: "WATCH", asOf, evidence[6] } }`. `weeks[]` (Verloop S16a) gains `fitness`
  (the settled verdict for past weeks; for the current week, WATCH when an early warning is active, else null).
- Call reasons (ADR 0009 §7, served verbatim on `/api/home` and `/api/status`): `WEEK_CAREFUL { effect LIMITS,
  cap NORMAL, early, signals[≤2] }` in cap priority after LOAD_HIGH; `WEEK_FITTER { effect SUPPORTS, signals[≤2] }`.
  ADR 0014 S8 lead table: WEEK_CAREFUL → PERFORMING.
- `GET /api/strength*`: advice `reason` adds `WEEK_CAREFUL` (`part` null). The advice id stays `HOLD:<key>:<activityId>`.
- Words table (X2) in the ADR + `docs/design/glossary-nl.md`: every new NL/EN string (verdict sentences, signal
  names, early-warning line, call reason templates, the HOLD reason, the page title, the empty/learning states).
  Clients copy them verbatim.

## Tasks
1. **Save spec documentation**: `agent-os/specs/2026-11-24-HHMM-fitter-or-careful/` with plan.md (this plan),
   shape.md (scope, the spike, the 4 decisions), standards.md (full text of the standards below), references.md,
   no visuals (none provided). Branch `t3/fitter-or-careful`.
2. **Foundation (main + designer)**: ADR 0020 (rules, contract, rulings, words table, scenario table), amendments to
   ADR 0009 §5.3/5.4/§7, ADR 0014 §3/S8/S16a and ADR 0015 K3 / ADR 0016 HOLD reasons. Glossary entries. The
   ui-ux-designer places the sentence and the page inside design v4 "Steen en inkt" (D1–D26, Today fold budget
   393 × 852) and signs off the words table. Commit the foundation.
3. **Backend (backend-implementer, sonnet)**: core `dev.garmincoach.core.fitness`: a pure `WeekVerdictRules`
   (table-driven edge tests) and `WeekVerdictService` (Clock-injected; reuses `StatusQueries.vo2Max/fitnessAge`,
   `DashboardService.dashboards(dates)` batch, `RecoveryRules`, ADR 0004 load). It is wired into `StatusService`
   (performing.week, Verloop fitness), `CallAssembler` / `TodayCall` (new reasons + cap), `VerdictLead`, and
   `StrengthService` → `StrengthCoach.held()` (WEEK_CAREFUL hold). App: DTOs in `StatusResponse.kt`, call reason
   DTOs, `StrengthResponse.kt`, wiring in `config/`. Stub scenarios for FITTER, STABLE, WATCH, early WATCH, LEARNING
   and a strength HOLD under WATCH. Fixtures are written by `StatusScenariosTest` (`GARMINCOACH_WRITE_FIXTURES=1`)
   into `docs/adr/0020-fixtures/`, plus a STRICT shape test for the new blocks (retro 018 P1: fixtures come from the
   backend; clients re-copy them once, batched, after it is green). Reviewer (opus: call logic changes) → fix loop.
4. **Web (frontend-implementer)**, after Task 3 is green: the Presteren sentence (`components/status/Answers.tsx`
   PERFORMING group), a new route `app/presteren/fitter/` (or as the designer places it) with evidence rows and week
   history, Verloop `fitness` word (`VerloopView.tsx`), call reason templates, the strength HOLD reason text, NL/EN
   i18n (`lib/i18n/{nl,en}/status.ts`), types (`lib/api.ts`), backend-fixture tests (`tests/status/backendFixtures`).
5. **App (mobile-implementer)**, in parallel with Task 4: `PerformingSection` sentence (`screens/today/Pages.kt`), a
   new pushed screen + SwiftUI `Route` (`GarminCoachApp.swift`), Verloop week word (`VerloopScreen.kt`), call reason
   + HOLD texts, `StatusDto.kt`, `V3Dict`/`V4Dict` NL/EN, fixture tests and JVM snapshots.
6. **Design review + simulator tap-through (ui-ux-designer, X3)**: web screenshots against the stub
   (`next start` build, P4), and iPhone simulator via T3 device tools (main passes hostId + device id). Cross-client
   string/behaviour parity per X2. Fix loop.
7. **Real-data check** on a pg_dump copy in a throwaway container (never the live DB): the verdict distribution over
   about 26 settled weeks (FITTER/STABLE/WATCH/null), the early-warning count, WATCH weeks against load-ratio peaks,
   strength holds under WATCH, and plausibility. Calibrate thresholds if needed (record as an ADR ruling, like S28).
8. **Integration + retro 020**: full verification on the merged tree, a `tools/run-local.sh`-style smoke on the stub
   profile, docs (`docs/next-levels.md` "Now", roadmap item 2 → Done, item 3 note, README if needed), deferred list,
   retro pack → agentic-specialist → `docs/retros/020-fitter-or-careful.md` with the harness changes, X1/X2/X3
   evaluated. Merge into local `main` as earlier levels did (no push).

## Standards (standards.md)
backend/kotlin-style, backend/rest-api, backend/time-and-clock, global/module-boundaries, testing/test-levels,
frontend/api-layer, frontend/ui-states, frontend/design-anti-patterns, process/delegation, process/verification,
process/retrospective. (No database/migrations: no schema change. No garmin/*: no new endpoint.)

## References (references.md)
`core/status/PerformingRules.kt`, `ThenVsNow.kt` (S16 margin rule, VerloopWeeks), `StatusService.kt:313/333`
(vo2Max/fitnessAge views), `call/TodayCall.kt` (caps, `SAFE_MAX_LOAD_RATIO`), `call/CallAssembler.kt`,
`strength/StrengthCoach.kt:189` `held()`, `app/web/StatusResponse.kt`, `app/status/StatusScenariosTest.kt`,
frontend `components/status/{Answers,AllNumbersView,VerloopView}.tsx`, mobile `screens/today/Pages.kt:340`,
`days/VerloopScreen.kt`, `iosApp/GarminCoach/GarminCoachApp.swift`.

## Verification
- Backend: `cd backend && ./gradlew build --rerun-tasks --console=plain > <scratch>/backend.log 2>&1` (Docker up).
  Counts come from `*/build/test-results/test/*.xml`, with no pipes (P2).
- Web: `cd frontend && npm run lint && npm run typecheck && npm test && npm run build`, written to a file.
- Mobile: `cd mobile && ./gradlew build --rerun-tasks --console=plain` (iOS targets) + the xcodebuild that compiles
  the shell.
- Stub stack (`docker compose --profile stub …`, -> :13001) shows each scenario. Simulator tap-through: Today →
  Presteren sentence → evidence page; Kracht with a WEEK_CAREFUL hold; Verloop week words.
- Real-data check on the DB copy (Task 7). The done report lists every user instruction with its status.
