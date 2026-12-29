# Level 5: the "experience" home — Shaping Notes

## Scope

A new home at `/` that feels like an experience and says what it all means, with the current dashboard one click
deeper as "Day details". User feedback (2026-11-20, after showing Level 4 to other Garmin users): all the
information is there, but where is the dashboard and what does it all mean? And: a simple picture of a body with
detailed selectable body and muscle parts; tap the part that hurts and get a question about it the next day; a nice
card about the last run or workout; it should be an experience, with today's detailed page kept for day-to-day info.
Example of the insight wanted: pain in one area the day after one kind of sport, relieved by a strengthening workout,
suggesting that area needs more strength work.

## Decisions (user, 2026-11-20)

- Home contains: body map + follow-ups, last-workout card, one-line call, pain insight. Current dashboard →
  Day details (unchanged otherwise).
- Body map: front + back, ~30 muscle groups with left/right. Tap → stiff / sore / pain and mild / moderate / bad.
- Follow-up next day: Better / Same / Worse / Gone, repeats until Gone; optional "came from / helped: <workout>" tag.
- Learning: automatic matching with the previous day's workouts AND the user's tag; show N, "in your data", minimum
  N, no diagnosis.
- One-line call: deterministic templates, never contradicting visible strain signs, 2–3 reasons.
- Level 4 check-in (energy, soreness, 10 areas) is folded into the body log; existing rows migrated.
- Design: 3 clickable prototype directions on mock/stub data; the user (with other Garmin users) picks first.
- Budget: design ≤ $25eq; build ≤ $120eq, Opus ≤ 60%, main ≤ 15%.

- Design pick: **A "Check-up" as is** (see `choice.md`).
- **Run map**: route line from the FIT GPS track, no map tiles, fully local (see `choice.md`).

## Context

- **Visuals:** none provided; the designer draws an own simple SVG body (no copyrighted anatomy art).
- **References:** `references.md`.
- **Product alignment:** USP pillars 1–3 (`agent-os/product/mission.md`); roadmap Level 5; guardrails in
  `docs/product/usp-and-next.md`.

## Standards Applied

Same list as Level 4 (`standards.md`): module boundaries, REST, time/clock, Kotlin style, migrations (V7), frontend
api-layer/ui-states/design-anti-patterns, test levels, delegation, verification (incl. no `gradlew --stop`), retro.
