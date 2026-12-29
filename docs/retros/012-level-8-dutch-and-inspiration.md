# Retro 012: Level 8 Dutch + dashboard inspiration (ADR 0011)

Short retro by main, which closed the level itself (retro 011 rule).

## Delivered
- Dutch (default) + English with a Settings switch: typed dictionaries `frontend/lib/i18n/{nl,en}`, cookie `gc-lang`,
  `Intl` nl-NL/en-GB, glossary `docs/design/glossary-nl.md` (bc65444, cfa59fa).
- Research `docs/design/inspiration.md` (WHOOP, Oura, Garmin, Apple, Strava, Polar, Gentler Streak, Athlytic/Bevel,
  Visible); picked ideas in the spec's `ideas.md`; style direction A "Field almanac".
- ADR 0011 (U1-U8): ranges per readiness factor (band rows, `--c-band-usual`), trends in words, REST_PAID_OFF,
  warming-up, sleep feedback in words; effect words + N rule and "Wat is dit?" explainers (6e70786, 7039aa4, 0ccc1e2).
- Tests: backend 1281 (was 1200), frontend 954 (was 894). Real data: ranges, trends and sleep feedback present.

## Deferred
- Day is ~1,931 px at 390 (exception was ~1,790): trim or move trends/explainers deeper.
- Band row nits: load scale shorter at 360, tick/fill gap, scale only ~110 px at 1440.
- `ranges.first {}` in `DashboardResponse.toResponse` throws if a factor has no range (non-empty by construction).
- rest-paid-off stub scenario and the trends/sleep-feedback screens are covered by unit tests, not screenshots.
- Inspiration ideas 2, 3, 4, 7, 11, 12, 14 (`docs/design/inspiration.md` section 3).

## What went wrong
- Leads stalled again: be-l8 sat "running" with no commits or builds after its review; main took over and finished
  in ~5 min. fe-l8 merged before main's must-fix relay arrived. Subagents still can't reach their lead (hand-backs
  land at main), so every review needs a relay.
- **Rule for next level:** main does the lead role for small/medium levels (brief implementers + reviewer directly,
  no lead layer); leads only when two areas truly run in parallel for hours. A lead silent > 15 min with no commit
  or build is stopped and taken over.
