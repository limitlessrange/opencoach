# Level 11: "How am I doing?" at the centre (design v3, app + web)

## User feedback (2026-11-23, after Level 10)
"The UI/UX Team made a great improvement. We can be proud already. But it still does not feel like a whole. I'm not
attracted to the app, still can't find out how I'm doing today. That should be central. Let them research more. It
should attract the beginner and the advanced athlete. Athletes will probably go in more details, but the beginner
should also understand how they are performing, healing and other stuff. If functionality is missing, that should be
built in."

## Goal
Open the app → within 3 seconds anyone knows **how they are doing today** (one clear state + what to do), and
can see **performing** (fitness/training trend), **healing** (recovery, sore spots) and **sleep/stress** at a glance.
Beginners understand it without jargon; advanced athletes can drill into the numbers. The app feels like one
coherent, attractive product (app + web share it).

## Phases
1. **Research (parallel):** (a) "today at a glance" and emotional pull in leading apps (WHOOP, Oura, Garmin Morning
   Report/Training Readiness, Apple Fitness/Vitals, Fitbit, Polar, Coros, Athlytic, Bevel, Gentler Streak,
   TrainingPeaks, Strava, Runna); (b) beginner vs. advanced: progressive disclosure, explanation, onboarding,
   habit/return without dark patterns; (c) audit of the current app and web as a whole (coherence, hierarchy, what
   a user cannot answer today) + a gap list of data/functionality we have vs. need.
2. **Concepts:** three designers, competing concepts with mocks (HTML at phone + iPad/desktop), a critic panel picks
   and grafts; result = `docs/design/v3/system.md` (binding) — no generic "AI-looking" UI.
3. **Missing functionality:** an ADR for any new backend/contract (e.g. a daily status summary, a performing/fitness
   trend, healing progress), built contract-first.
4. **Build:** app (KMP/Compose) + web, reviewed against v3, screenshots, real-data check, retro.

## Constraints
Stub data for design work; no LLM and no data leaves the machine; NL first + EN; associations, not medical claims;
existing standards and verification (CLAUDE.md).
