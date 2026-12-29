# References for Level 6: UI/UX overhaul

- **Pages:** `frontend/app/page.tsx` (home), `frontend/app/day/`, `frontend/app/workouts/`, `frontend/app/insights/`, `frontend/app/settings/`.
- **Components:** `frontend/components/{home,dashboard,insights,body}/*`, `frontend/lib/{api,format,verdict,bodyParts}.ts`.
- **Design docs to consolidate into `docs/design/system.md`:** `docs/design/direction.md`, `docs/design/level4-direction.md`, `docs/design/level5/*`; anti-patterns in `agent-os/standards/frontend/design-anti-patterns.md`.
- **Data contracts (unchanged):** ADR 0004 (dashboard), 0007 (workouts), 0008 (insights, check-in), 0009 (home, body log, call, route).
- **Stub data:** ADR 0006, `tools/stub/body-log-seed.sql` (11 open spots, follow-ups due, patterns).
- **Tools:** `tools/screenshot.mjs`.
