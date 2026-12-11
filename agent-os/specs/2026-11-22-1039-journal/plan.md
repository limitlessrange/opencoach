# Level 7: Journal (massage, sauna, alcohol, stress …) and its effect on you

## Context
The user asked that things like a sports massage be trackable too, since they say something about high or low
stress, a bit like Whoop does. GarminCoach's "What works" engine (ADR 0008)
already compares next-morning recovery with the personal baseline, but only for Garmin workouts. Level 7 adds a
journal of non-watch events and runs them through the same honest effect logic, plus the body-part link from
ADR 0009 and same-day stress/Body Battery.

Decisions (user, 2026-11-21):
- **Standard list (no own items in this level):**
  - Recovery care: sports massage, sauna, stretching/mobility, physio, foam rolling, cold shower/ice bath.
  - Lifestyle: alcohol, late caffeine (after 14:00), late heavy meal, screen in bed.
  - Stress & mood: stressful day, travel, ill or getting ill.
- **When:** today and yesterday (tap during the day, or "Yesterday you did …?" in the morning check-in). Today's
  massage must still count.
- **Body parts:** optional for massage, physio and foam rolling (tap on the body map) → enables "lower back better
  the day after a massage on the lower back".
- **Effects:** same rules as ADR 0008/0009: next-morning HRV, resting HR, sleep, Body Battery vs. 7-day baseline in
  personal-SD units, minimum N (yes and no days), N shown, "in your data", no medical claims; plus same-day
  stress / Body Battery recharge after the event where Garmin has the data; body-part patterns per ADR 0009.
- **UI:** within `docs/design/system.md` (Level 6): logging is one compact row/sheet in the check-in and on Today,
  page-length budgets hold; journal cards appear on What works; one honest summary line when data is lacking.
- **Auto-discovery (user choice: the app detects, the person labels):** the app finds notable moments and asks the user to label them
  with one tap; it never decides on its own. Sources found in the real data (aggregate counts, ~127 days):
  Garmin's own Body Battery events in `body_battery.raw->bodyBatteryActivityEvent` (RECOVERY 79, STRESS 10, NAP 13,
  ACTIVITY 53, SLEEP 127; each with start, duration, BB impact) plus the intraday heart rate in
  `daily_heart_rate.raw->heartRateValues` (~540 samples/day) for context ("HR 12 bpm below your usual for that hour").
  The Personal API has NO intraday stress series and only ~6 Body Battery points/day, so detection is event-based,
  not a continuous stress curve. RECOVERY/NAP moments → "Very relaxed 15:10–16:00 (+12 Body Battery). Massage? Nap?
  Sauna? Something else?"; STRESS moments → "Stressful moment 09:30? Work? Travel? Ill?". Confirmed labels become
  journal entries (source AUTO_CONFIRMED); dismissed ones are remembered. Deterministic, local; thresholds in the ADR.
- **No LLM** (user): keep "no Garmin data leaves the machine"; revisit for free-text logging later.
- **Team: same as before**, with unique names: `arch-l7` (opus), `be-l7` (sonnet), `fe-l7` (sonnet) + one
  `ui-ux-designer` review. Budget ≤ $90eq, Opus ≤ 55%, main ≤ 10%.
- **Process fixes from retro 010:** leads poll `.claude/handbacks/` themselves in bounded foreground loops (their
  subagents' hand-backs arrive at main); repeats carry content, not references; no serial approval gates beyond
  contract → build → final review.

## Task 1: Save spec documentation
`agent-os/specs/2026-11-21-<HHMM>-journal/` (plan, shape, standards = Level 5 list, references). Roadmap +
`docs/next-levels.md` "Now". Commit.

## Task 2: Spawn arch-l7, be-l7, fe-l7 (one message, exact names in every brief)

## Task 3: arch-l7: ADR 0010 + contract
Journal item catalogue (ids, group, body-part capable), `journal_entry` table (V8: date, item, optional time,
optional parts, source), today/yesterday rule from `Clock` + zone, effect definitions reusing `InsightsService`
(TYPE-like cards per item; min N yes/no days; overlap with workouts noted), same-day stress/BB metric, body-part
patterns reuse ADR 0009 logic with journal items as "previous-day events", detected-moment model (from BB events + HR context; which
event types, minimum duration/impact, label options per type, dismissal), REST (`/api/journal/{today|yesterday}`
GET/PUT, `/api/journal/moments` + label/dismiss, additive fields on `/api/home` and `/api/insights`), stub scenarios
(massage with parts, alcohol with enough data, one item below N, a RECOVERY and a STRESS event to label). Check
whether the BB event fields are already parsed or only in `raw` (spec → generated DTO → adapter, per CLAUDE.md).
Announce to both leads.

## Task 4: be-l7: V8, core + app + stub, tests (core fakes, Testcontainers, e2e). Main applies V8 by restarting the jar.

## Task 5: fe-l7: journal row/sheet on Today and in the check-in (today/yesterday toggle, groups, optional parts
via the body map), journal cards on What works; designer review on stub screenshots 360/390/1440 light+dark;
budgets from `system.md` hold.

## Task 6: arch-l7 final review, full verification, stub smoke, docs; main restarts the jar (V8) and reloads :3000;
retro 011 (short).

## References
- ADR 0008 + `backend/core/.../insights/` (effect engine), ADR 0009 + body log / pain patterns, ADR 0004 baselines
- `frontend/components/home/CheckInPanel.tsx`, `frontend/components/insights/*`, `docs/design/system.md`
- Stub: ADR 0006, `tools/stub/body-log-seed.sql`

## Verification
- Backend `./gradlew build --rerun-tasks`; frontend lint/typecheck/test/build at the merge SHA.
- Stub: a detected RECOVERY moment appears as a one-tap question, labelling it creates a journal entry, dismissing it
  hides it; log a massage with parts for yesterday and today; journal cards show N / "not enough data yet"; Today at 390
  stays within its 1,690 px budget and first screen ≤ 640 px.
- Real data: V8 applies, today's massage can be logged, `/api/home` and `/api/insights` 200.
