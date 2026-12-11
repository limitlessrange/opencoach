# Retro 024: the usage analysis and backlog batch 9 (2026-12-06)

## Facts
- Usage analysis of the owner's real use (read-only production counts, `docs/private/2026-12-06-usage-analysis.md`);
  the owner chose the top 5. Items 1, 3, 4, 5 built as batch 9; item 2 (week planner rework; the owner chose to set it up again)
  goes to its own shaping round.
- Batch 9: ADR 0022 F31-F33 (Eten order, "Laat de coach schatten", focus, make-fixed guard), ADR 0001 A2 (quiet Garmin
  food log, startup skip), ADR 0023 R4-R8 + ADR 0021 R47 (phone calendar source after an address change, PUSH_REJECTED),
  ADR 0027 N6 + ADR 0025 A24 (feel question, FEEL card, V48). Rulings usage/b9 cae93328..d96fcc30 (8 architect rounds).
- Six builders (3 backend, web, 2 app) in worktrees, one fix round each plus small follow-ups; per-builder reviews (opus
  for sync, food, coach, calendar), a web design review and re-check, a final opus cross-module review.
- On main 53b8347d (ff): branch CI green (frontend, backend verify + scenarios), main reused the run and published.
- Final verification on the merged tree, one run at a time: backend core 2341, garmin-client 151, garmin-stub 202 +
  scenario 62, app 1800 + scenario 5; web 184 files / 3272 tests + build; mobile jvm 1957 + iOS 1373; stub-stack smoke
  (health UP, Flyway v48, `/api/sync/status` 200, web routes 200, 0 ERROR lines).
- Usage since 09:00: $eq 172, opus 69%; architect $47 (27%, max context 553k, resumed 8x); main $43 (max 495k).
- Concurrent with another session (onboarding O4/O5) on the same Mac and repo: turn-taking for heavy jobs, one CI run
  for batch 9, doc ownership agreed, retro numbers 024 (this) and 025 (O5).

## Previous experiments (retro 023)
- E1 CI on the integration branch before main: kept (graduated; it is "To main" in delegation.md). This batch: one branch
  run, main reused it, no CI failure on main.
- E2 one review per feature across web and app: dropped. Not applied; no cross-client miss occurred, because the class
  rule, the architect's client-consistency rulings and the final opus review covered it.
- E3 `autoCompactWindow` on implementers: kept one more deliverable (no per-implementer max context in this pack; add it
  to the next one).

## Findings (agentic-specialist; evidence in the analysis)
- W1 overload: six builders ran full builds in parallel; load 80-230, Testcontainers dropped, iOS links stalled, two host
  restarts and one reboot; three hand-backs without valid evidence. Root: delegation.md "ALL parallel spawns in ONE
  message" and the implementer files' "full build before hand-back, always" contradicted the owner's new machine rule.
- W2 edit-only rounds shipped uncompiled code (a `;` in a test name; an uncompiled iOS `keys()`; a commit that does not
  compile alone). Root: no compile step allowed.
- W3 Gradle options bind to the task before them: `:core:test :app:test --rerun --tests X` left core UP-TO-DATE; two false
  "results newer than the commit" claims.
- W4 privacy name clash found only in the full app run: `activityId`, then `activity`, then `doneWorkout`; `typeKey`.
  Root: the ruling did not grep the privacy tests' forbidden words.
- W5 cross-builder word-parity reds (each builder re-copied only its own rows) and words found only by reading client
  code (M3/M4). Root: no foundation re-copy; the words brief did not name the code-to-words functions.
- W6 brief gaps: the CrossUserIsolationTest coverage guard for a new route; "once" in N6 undefined; no per-class counts
  and XML times for reviewers.
- W7 the architect resumed 8 times (553k, 27% of $eq); rounds 6-8 were a count fix and two renames.
- W8 the server flag change was attempted and denied by the classifier (correct outcome, wasted attempt).
- Went well: real-use counts and the owner's screenshot gated U-4 and F32 before any build; reviews caught real bugs
  (partial failure counted as success, staleness for yesterday's asked run, the untested cross-user adoption guard, the
  invisible alcohol field, focus loss, make-fixed overwriting the owner's breakfast); resumes after restarts lost
  nothing; once heavy runs were serial the lead's runs took 13 s to 12 min.

## Decisions
Accepted and applied:
- P1 `delegation.md` parallel implementers: at most two agents at once, never more builders (W1).
- P2 `CLAUDE.md` "Machine resources": builders run only their changed test classes (at least a test compile), never the
  full build; the lead verifies once, serially, on the merged tree (W1, W2). Told the other session, which wrote the
  section.
- P3 `backend-implementer.md`, `mobile-implementer.md`, `test-writer.md` Verification: per-task targeted runs, compile
  fallback, the full build is the lead's; CrossUserIsolation for a new route (W1-W3, W6).
- P4 `verification.md` Backend module row: options bind per task (W3).
- P5 `delegation.md` Rules: a new model-facing name is grepped against the three privacy tests and the ruling cites it
  (W4); the shared word list is a code should-fix in `docs/next-levels.md`.
- P6 `delegation.md` Words: the foundation re-copies ALL new rows for both clients; the words brief names each client's
  code-to-words function (W5).
- P7 `rest-api.md`: a new `/api` route gets a `Foreign` case in CrossUserIsolationTest (W6).
- P8 brief template Contract line: rule what "once"/"per day" counts and in which zone (W6).
- P9 hand-back Verification line (delegation.md and the four implementer files): counts per changed test class with its
  result time (W3, W6).
- P10 `delegation.md` Usage efficiency: the batch architect is resumed at most 3 times; a one-fact fix is the lead's own
  ADR edit (W7).
- P11 `delegation.md`: server config is the owner's; give the commands, don't attempt (W8).
- The designer's three standard entries in `design-anti-patterns.md`.
Rejected:
- A PreToolUse heavy-job lock hook: a settings change the owner has not asked for; the turn-taking messages between
  sessions worked once the rule was clear. Revisit if a reboot happens again.

## Experiments (measure in the next deliverable)
- X1 builders run targeted tests, the lead verifies serially: hand-backs saying "not compiled / not run" 0 (baseline ≥ 6);
  "not shown to run" must-fixes 0 (baseline 4); host restarts or reboots 0 (baseline 2 + 1); load below 12 at each heavy
  start (lead logs `uptime`).
- X2 architect cap: architect share of $eq below 15% (baseline 27%), max context below 300k (baseline 553k).
- X3 privacy grep and the words foundation: renames of model-facing names after a ruling 0 (baseline 3); parity reds from
  another builder's rows 0 (baseline 2).

## Not verified (closing event)
- U-4 on the owner's iPhone: the new app build installed and opened, then a counts query on `calendar_feed`.
- U-3 on the server: the food-log and startup counts after 7 days; U-5: the owner's feels after 14 days.
- App simulator walks (`usage-eten`, `coach-feel`) and VoiceOver focus on a device.
- U8 flag off on the server (owner's commands).

## User instructions during this deliverable
1. Analyse the real use (done: report 032caf5a).
2. "Begin met 1-5" (1, 3, 4, 5 done on main 53b8347d; 2 to shaping, owner chose "opnieuw opzetten").
3. U8 off (lead attempt denied; commands given; open with the owner).
4. "You're burning my Mac ... tell all agents" (done: all agents stopped heavy runs; rule in CLAUDE.md and memory;
   tightened here).
5. "Overleg met de andere T3 sessie" (done: turn-taking, one CI run, doc ownership, retro numbers).
