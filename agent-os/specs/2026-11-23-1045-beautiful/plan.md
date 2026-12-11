# Level 12: from functional to beautiful (design v4, app + web)

## User feedback (2026-11-23, after Level 11, with an iPad screenshot of the real Today)
"Much better. But let the UX/UI team use this for further improvements. Let your best (team of) UX agents look at the
app. It looks fine and functional right now, but I would love to take it next level and make it a BEAUTIFUL app. Make
sure the team goes into discussion on what button should be where, which buttons should be next to each other and what
colours should be used where."

## Goal
Keep v3's information architecture (verdict + three answers, two layers, ADR 0014 contract) and make the product
beautiful: composition, rhythm, colour roles, typography, controls and their placement/grouping, motion, iconography —
on iPhone, iPad and web. No new data needed unless the team proves it (then an ADR amendment).

## Process
1. **Proposals (parallel, 4 specialists):** visual/brand designer (colour, type, surfaces, identity), interaction designer
   (every control: where, grouping, primary vs secondary, reach, tab/sidebar), data-viz designer (charts, marks,
   colour-as-data), platform designer (Apple HIG 2026 / iPadOS, web parity, accessibility). Each audits the real
   app (stub shots + the user's iPad screenshot, structure only) and proposes concrete changes.
2. **Debate:** each specialist reads the other three proposals and writes agreements, objections and counter-proposals,
   explicitly on control placement/grouping and colour roles.
3. **Decision:** a design lead resolves every disagreement in a decision log (option, arguments, decision, why),
   writes `docs/design/v4/system.md` (delta on v3) and a final mock with shots.
4. **Build:** app + web in parallel; screenshots compared with the mock; review; install.
