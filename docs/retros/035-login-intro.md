# Retro 035: login with the big mark and a one-time entry animation, web and app, 2026-12-10

## Facts
- **Trigger:** ADR 0039 phase 1 left one item: the app login still showed the old cairn and an ink button. The owner
  said "Yes" to doing that next.
  - The small fix was built, reviewed and approved (83982d11, 12c5cf65).
  - Mid-review the owner said the login was "boring". A lead HTML mock-up (big mark, sweep-on intro, cut-off ghost
    mark) got "Veeet!".
  - The spec is `docs/design/brand/login.md`.
- **Builds:** web (frontend-implementer) and app (mobile-implementer) in parallel in one worktree.
  - Then one code review per client, one design review for both, and one fix round per client.
  - The lead fixed the web path test and the dark canvas of the first-login password screen, which the first design
    review found.
- **Verification on the merged tree** (200ea8d1 plus the docs):
  - Mobile full build: 99 tasks executed, 0 failures. Tests: shared JVM 1727, UI JVM 808, shared iOS 1679, UI iOS 6.
  - Web: lint, typecheck, 3991 tests and the build.

## What went well
- **A mock-up before building.** One inline HTML page (light and dark, replayable) turned "fancy animations maybe"
  into an approved spec in one round, before any client code was written.
- **The reviews found the real bug.** Both reviewers independently found that a fast session check cut the intro
  short. The JVM snapshots cannot show it: they render the final state, and a test had swapped screens only after
  2 s.

## What went wrong, with evidence
1. **The spec did not know how the app shows auth on a device.** login.md said "the mark is already there" when going
   from checking to login. On iOS those are two separate `ComposeScreen`s, and a home server answers in 50 to 500 ms,
   so the login usually appeared mid-intro and the mark snapped to its end. The iOS route also did not provide the
   host's state; it used the composition local's default.
   - Fix: the intro's start time is held by the host and continues across screens.
   - The device notes are now in login.md.
2. **Two agents in one worktree swept each other's files.** The web agent's commit (2903cd41) took in the mobile
   agent's staged new file and deletion. The history is right, but the commit message is not.
3. **A filtered test run erased the passing record.** The lead's revert run (`--tests '*MustChangeScreenTest'`)
   replaced the result XMLs, so the app reviewer found only a failing XML. A filtered run after the full-class run
   needs saying, and the full run must come last.
4. **The first brief cited the web sidebar's mark size (18 px), not the login's (24 px).** The design review caught
   it.

## Changes (applied in this commit, or recorded)
- login.md "How the app shows it on a device" (applied in 77b2167a).
- `tools/screenshot.mjs` skips the children of fixed elements in the overflow list (77b2167a).
- **Proposals for `process/delegation.md`**, not applied (the lead's own harness change waits for a pattern):
  - Parallel builders in one worktree get their own worktrees, or are told to `git add` only their paths in the same
    call as the commit.
  - Review briefs name the passing run's log as the test record, not the XMLs.
- **Open items** are in `docs/next-levels.md` (ADR 0039 section):
  - the phone check of the intro and the keyboard;
  - /password plays the intro twice on the web;
  - the app's first-login screen has no brand block;
  - logged-out fixtures.
