# Workout response view: shaping notes

## Scope
Level 3 / Roadmap 1.3. Each workout gets a page that answers "how did my body respond?". It covers the 48 h after
the session (night 1 and 2, morning 1 and 2), judged against personal baselines. Below that come the HR over time,
the intensity facts, and a comparison with the last ~10 sessions of the same type. A `/workouts` list with a type
filter, and links from the day's dashboard.

## Decisions (user, 2026-11-19)
- **Main answer:** the body's response first; intensity details below.
- **Window:** up to 48 h (night 1, morning 1, night 2, morning 2).
- **Overlap:** another workout inside the window is shown and flagged ("you also did Strength on Wed"), never hidden.
- **Comparison:** same `type_key`, last ~10 sessions, with a small trend.
- **Navigation:** a `/workouts` list and links from the day's dashboard.
- **Visuals:** none; extend the Morning edition look (360 / 1440 / 3440).
- **Constraints:** no new Garmin endpoint, since all data is already synced. The retro 006 usage rules apply
  (architect opus, leads sonnet, 1-hour subagent cache).

## Context
- **Visuals:** none.
- **References:** see `references.md`.
- **Product alignment:** mission and roadmap 1.3 (yoga and basketball response, "am I getting fitter").
- **Real data:** 91 activities: running 33, strength 28, basketball 12, padel 8, yoga 5, and a few others.
  89 of them have an HR series.

## Standards applied
- module-boundaries, rest-api, time-and-clock, kotlin-style: the new core service and REST endpoints.
- api-layer, ui-states, design-anti-patterns: the new pages.
- test-levels, delegation, verification: how the work is built and proved.
