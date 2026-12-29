# Retro 017: strength coach (ADR 0015, 2026-11-23)

## What happened
- User: after reaching a heavier bench press, the Garmin workouts had to be updated by hand; they should update
  automatically. The Personal API is read-only, so after asking whether the Garmin API could adjust workouts at all,
  the user reframed it: the coach should guide, saying when to change a workout or add weight.
- Single-lead setup (main as architect). /shape-spec → spec `agent-os/specs/2026-11-23-1422-strength-progression-coach/`.
  After "Go", a 10-minute FIT spike showed stored FIT files already carry the run workout and every set (28/28 sets,
  24/28 workouts), so the planned `/workouts` endpoint was dropped. ADR 0015 + three contract fixtures first, then
  backend, web and mobile implementers in parallel in ONE worktree on disjoint dirs (0 conflicts).
- Reviews: reviewer (opus) 0 must-fix, 7 should-fix (all fixed, K11/K12); designer 3 web must-fix (CSS prefix
  collision, overflow at 360, misalignment at 3440), web/app parity, glossary "Kracht". Real-data check on a pg_dump
  copy (Garmin on a dead port) found K13 in one minute that every green test missed.
- Verification (commit 93b2850): backend `build --rerun-tasks` core 732, garmin-client 124, app 470 (+1 skipped),
  stub 215; web 1158 + lint/typecheck/build; mobile `build --rerun-tasks` 375 + xcodebuild simulator OK; stub smoke
  under `-p gc-strength` (exact §7 advice, Done/undo/settings via the proxy, foreign Origin 403, no overflow).
- Usage (`tools/usage-report.py`, run correctly by the specialist): $eq 47, opus 69%; designer 32%, main 19%,
  backend 14%, built-in Explore on opus 11%, mobile 10%, frontend 7%, reviewer 5%; 100% 1 h cache writes, 0 idle
  re-writes.

## Not verified (closing event)
- Tapping through the new SwiftUI routes in a simulator (compile + JVM snapshots only) → next deliverable with app
  work, via T3 device tools (E3).
- V10 on the user's real DB → when the user restarts their backend from main.
- Consent: the FIT spike and the real-data check read the user's local DB (read-only; the check on a copy, counts and
  advice only, copy removed). The approved plan named a real-data check; the spike itself was not asked for
  explicitly. Shape-spec now requires consent for such spikes (P5).

## Findings (agentic-specialist) and decisions
- W1 designer test name with "," broke the iOS compile; no mobile row in verification.md / CLAUDE.md. → P1, P2, P3
  accepted.
- W2 UI checks against verification.md (`next dev` prescribed by main, piped screenshot runs, `pkill -f`). → P2
  (general no-pkill / no-pipe rules lifted out of table cells), P3c accepted.
- W3 mobile work via general-purpose wrote files with heredocs and piped builds. → P1 `mobile-implementer` accepted.
- W4 plan reversals after "Go" (moot "automatic, can undo" question; endpoint dropped). → P5 accepted (shape-spec:
  constraint check + spike before preferences).
- W5 built-in Explore ran on opus and could not hand back. → P4 accepted: `explorer.md` is now named `Explore`
  (haiku), overriding the built-in.
- W6 usage report silently printed 0 on a wrong path. → P6 accepted (fails loudly; retrospective.md path fixed).
- W7 ADR gaps found by implementers (K4–K10): no new rule; the brief template already asks for open-edge rulings.
- W8 fetch mocks by call order; W9 CSS prefix collision. → P7 accepted (test-levels, ui-states) + 3 designer
  anti-pattern entries (the prefix entry went into ui-states instead).
- P1c (`.claude/settings.json` SubagentStop matcher: add `mobile-implementer`, `ui-ux-designer`; drop `explorer`):
  NOT applied by main. It is a settings change proposed by an agent; left for the user to decide.

## Previous experiments (retro 016)
- "Main verifies one Xcode MCP Synthesize call before briefing": reverted; superseded by T3 device tools (E3).
- `df -h /` gate: graduated into the verification.md "Mobile" row.

## Experiments
- E1: project `Explore` on haiku. Target: Explore ≤ 3% of $eq, meta `isBuiltIn:false`, 0 ToolSearch calls for
  SubagentHandback, 0 plan changes caused by missed code (else try sonnet).
- E2: spike during shaping. Target: 0 plan/ADR reversals after "Go" and 0 user questions made moot later
  (this deliverable: 1 + 1).
- E3: simulator tap-through via T3 device tools (main runs `device_list`/`device_open` once, then briefs with hostId
  and device id). Target: 0 simulator items under "Not verified".
