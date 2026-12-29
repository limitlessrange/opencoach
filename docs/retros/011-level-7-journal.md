# Retro 011: Level 7 Journal (ADR 0010)

Short retro, written by main: the architect was stopped before its own retro because the close-out took too long
(the user noted it took long again).

## Delivered
- ADR 0010 (rulings J1-J14), V8 (`journal_entry`, `journal_moment`, `body_battery_event` backfilled from raw).
- 13 journal items for today/yesterday, optional body parts, WITH/WITHOUT effect cards on What works,
  journal items in the pain patterns, one-tap moments from Garmin Body Battery events.
- Merges: 05ca691, 96db734 (backend); eec6fdf, 30c45f5, aba71e8 (frontend). Real DB on V8; user's backend
  restarted on aba71e8: /api/home, /api/journal, /api/insights 200.

## Deferred
- What works is over its phone budget (1,761 at 390, 1,805 at 360 vs 1,690): accepted exception in
  `docs/design/system.md`; revisit when more journal cards appear.
- Moment title wraps to two lines at 360.

## What went wrong
- Close-out again took hours: the architect's final review and retro ran long after both leads had merged, and
  the lead hand-off loop (be/fe resumed by arch messages after being stopped) repeated retro 009's name issue.
- **Rule for next level:** once both leads merged and verification is green on main, main closes the level
  (restart, smoke, short retro) instead of waiting on a separate architect pass. The architect's final review is
  time-boxed (one pass, findings go to "Deferred").
