# Retro 014: Level 10, web app in design v2 (2026-11-23)

Short retro (main-led, one frontend builder, one backend fix).

## What happened
- One frontend builder (opus, worktree) restyled the whole web app in ~36 min of work, 8 logical commits; lint,
  typecheck, 1006 tests and build green; 19 screenshots against the stub.
- A session restart (for the Xcode MCP) stopped the builder, the user's backend and the web server. The builder had
  only one uncommitted file; resumed with SendMessage. Main restarted both servers.
- The user's iPad screenshot surfaced two real issues: the STRESS stream failing since the morning (Garmin null
  durations, D7, fixed by a backend builder with fixture, contract test and mutation check) and a bare "—" for
  values Garmin had not delivered yet (fixed in app and web).
- App installed on the user's iPad through the Xcode MCP; signing used the user's Personal Team in the generated
  (git-ignored) project.

## Keep
- Builders commit in logical steps: the restart lost nothing.
- Main checks shots and real-data behaviour itself before merging (caught the missing "not in yet" state on web).

## Change
- After any Claude Code restart, main first restarts the user's backend and frontend (they are session tasks).
- The deviations standard should say that nullable-only deviations (D6, D7) cannot fail the upstream validator;
  their proof is the client test (Jackson strict nulls). Not applied yet (architect-owned standard).
- Briefs for UI ports list known contract gaps up front (e.g. effect dots), so builders do not search for them.
