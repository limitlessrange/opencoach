# Level 6: UI/UX overhaul: one calm, phone-first dashboard

## Context
After Level 5 the user said the dashboard had become overcrowded: the information is good, but UI/UX specialists
should make it a pleasant dashboard; smaller is fine, but now it is unusable, even on a big screen, and it will mostly be
viewed on smaller screens. Main's screenshot of the real home (1440 px) is 5,734 px
tall: 10 separate follow-up questions each with its own Save, an 11-row "Marked" list, the call only after all that,
a large route box, and ~30 "Patterns" rows that mostly say "not enough data yet (1 of 5)". Every level added a
section; nobody owned the whole. Level 6 adds no features: it redesigns the information architecture and look of the
whole app, phone-first.

Decisions (user, 2026-11-21):
- **Scope: the whole app** — Home, Day details, Workouts (list + detail), What works, Settings — as one consistent
  phone-first system (shared cards, navigation, type scale, spacing). Smaller is fine; usable on phone first,
  then tablet, desktop and ultrawide.
- **First phone screen (no scrolling, 390×844):** today's call, the body map (compact, with today's spots; tap opens
  it large to edit) and the last workout (compact: name, key numbers, mini route; tap for the full page).
- **Follow-ups** are not on the first screen but must stay quick: one grouped card/sheet for all open spots
  (e.g. "Same for all" + per-spot exceptions, one save), never one block per spot.
- **Patterns:** show only patterns with data; all "not enough data yet" collapse into one progress line.
- **Process: a UI/UX team, one direction, 2 user review rounds** (wireframes, then final look) before building.
- **No new features, no Garmin/API semantics changes.** Backend changes only if a screen truly needs a
  different shape (e.g. grouped patterns); the frontend can group first.
- **Budget:** ≤ $100eq, Opus ≤ 55%, main ≤ 10%. Retro 006–009 rules apply, incl. unique teammate names and the
  compose/`gradlew --stop` bans.

## Task 1: Save spec documentation
`agent-os/specs/2026-11-21-<HHMM>-ui-ux-overhaul/` with plan.md, shape.md (quotes + decisions + the 5,734 px
diagnosis), standards.md (frontend/api-layer, ui-states, design-anti-patterns, testing/test-levels,
process/delegation, verification, retrospective), references.md, visuals/ (main's current 390 and 1440 screenshots of
the stub, not real data). Roadmap + `docs/next-levels.md` "Now". Commit.

## Task 2: Spawn the UI/UX team (unique names)
- **`design-l6`** (ui-ux-designer, opus): design lead and level owner. Owns the information architecture, the
  phone-first layout system and `docs/design/` (new `docs/design/system.md` replacing the per-level direction files
  as the single source), anti-pattern entries, and the retro.
- **`visual-l6`** (ui-ux-designer, sonnet): visual design of cards, type scale, colour, body-map compact state,
  route thumbnail, dark mode.
- **`critic-l6`** (ui-ux-designer, sonnet): UX critic; checks every screen at 360/390/768/1440/3440 against
  heuristics (first-screen content, tap targets ≥ 44 px, scroll length budget, one primary action per card,
  wording), reports issues as a numbered list. Read-only on code.
- **`fe-l6`** (frontend-lead, sonnet): builds after round 2, briefs `frontend-implementer`s, gets `reviewer` + a
  `critic-l6` pass, merges with the checklist.
Only `design-l6` reports to main, at milestones, ≤ 10 lines.

## Task 3: Review round 1: wireframes (user)
`design-l6` + `critic-l6` produce low-fi wireframes for every page at 390 and 1440 (static pages or PNGs from the
stub), with a page-length budget (e.g. home ≤ 2 phone screens) and what moved where (nothing is deleted: details go
one tap deeper). Main shows the user; feedback recorded in `docs/design/level6/round1.md`.

## Task 4: Review round 2: final look (user)
`visual-l6` applies the look to the approved wireframes as a clickable stub build on a team port; screenshots
390/1440/3440 light + dark. Main shows the user; feedback in `round2.md`.

## Task 5: Build, verify, retro 010
- `fe-l6` builds the approved design across all pages; shared components replace per-page ones; existing data
  and API stay. Tests updated (behaviour, not markup).
- `critic-l6` final pass on the merged stub build; `design-l6` signs off.
- Verify: `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` at the merge SHA (load
  < 12); backend build only if backend changed. Main reloads :3000 (and restarts the backend jar only if it changed).
- Retro 010 by `design-l6` with `tools/usage-report.py --since <start>`.

## References
- Current pages: `frontend/app/{page.tsx,day,workouts,insights,settings}`, `frontend/components/{home,dashboard,insights,body}/*`
- Design docs: `docs/design/{direction.md,level4-direction.md,level5/*}`, `agent-os/standards/frontend/design-anti-patterns.md`
- Contracts (unchanged): ADR 0004, 0007, 0008, 0009; stub ADR 0006 + `tools/stub/body-log-seed.sql`
- Screenshot tool: `tools/screenshot.mjs`

## Verification
- Home at 390×844: call, compact body map and last workout visible without scrolling; follow-ups in one card with
  one save; home ≤ ~2 phone screens on the stub seed with 11 open spots.
- Every page: no horizontal overflow at 360/390/768/1440/3440 light + dark; tap targets ≥ 44 px; `critic-l6` list
  closed or explicitly deferred.
- Frontend lint/typecheck/test/build green at the merge SHA; real data on :3000 renders after main's reload.
