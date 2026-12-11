# Level 6: UI/UX overhaul — Shaping Notes

## Scope

Redesign the information architecture and look of the whole app, phone-first. No new features.

User (2026-11-21): the dashboard has become overcrowded; the information is good, but UI/UX specialists should make
it a pleasant dashboard. Smaller is fine, but now it is unusable, even on a big screen, and it will mostly be viewed on
smaller screens.

## Diagnosis (main, home on real data at 1440 px)

- The page is 5,734 px tall.
- 10 separate follow-up questions, each with its own Better/Same/Worse/Gone row and Save button.
- An 11-row "Marked" list under the body map, plus a link to all 70 parts.
- The call ("Move today, but keep it easy.") only appears after all of that.
- The route box is large; the morning-after table repeats Day-details detail.
- ~30 "Patterns" rows, almost all "not enough data yet (1 of 5)".
- Root cause: each level added a section; no one owned the whole page or a page-length budget.

## Decisions (user)

- Whole app: Home, Day details, Workouts (list + detail), What works, Settings, as one system.
- First phone screen (390×844, no scroll): today's call, compact body map (tap → large editor), compact last
  workout (tap → full page).
- Follow-ups: one grouped card/sheet, one save; not on the first screen.
- Patterns: only those with data; "not enough data" collapses into one progress line.
- Process: UI/UX team (design lead, visual designer, UX critic) + frontend lead; one direction; two user review
  rounds (wireframes, final look).
- Budget ≤ $100eq, Opus ≤ 55%, main ≤ 10%.

## Context

- **Visuals:** the team takes its own stub screenshots of the current state (no real data in the repo).
- **References:** `references.md`.
- **Product alignment:** the USP "so what" rule (`agent-os/product/mission.md`): lead with meaning, details one tap deeper.
