# Level 6 review round 2: final look

- Date: 2026-11-21. Owner: design-l6; visual design visual-l6 (sonnet); critique critic-l6 (sonnet, 2 passes).
- Artefact: `frontend/app/look/*` (clickable, stub-shaped mock, nothing saved), merged on `design/l6` (886ac94 via
  852420d; an earlier parallel attempt f4e9d4b was reverted in 20a52e3).

## Critique and fixes
- critic-l6 pass 1 (wireframes, 25 items) → design-l6 rulings: first phone screen <= 640 px, reasons unnumbered,
  one action on the call, row-level answers >= 44 px, honest Save label, 768 = 2 columns + top bar, workouts row =
  one link, copy fixes. Rejected: sticky Save (form is ~1.3 screens).
- critic-l6 pass 2 (/look, 17 items): every must closed (first screen 710 → 628 px measured; stat row baseline;
  "‹ Today" >= 44 px). Deferred to the build: live Save label, Escape in the part picker, focus moves, route direction
  hint on the workout page.
- Accepted deviations: native `<select>` per spot (native picker on iOS), own figure drawing (`Figure.tsx`) from the
  BodyMap shapes for the compact state, check-in "Show all" page 1,210 px vs 1,100 (all 10 rows + one exception open).
- Verification at a6260f3: lint, typecheck, 774/774 tests, build green; no overflow at 360/390/768/1440/3440 light+dark.

## User feedback (via main, 2026-11-21)
- **Approved as is: "build it".**
