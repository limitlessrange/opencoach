# Retro 022: Week planner + coach, slice 1 (ADR 0021, 2026-11-29)

## What happened
- User request: a week planner and "I really need the garmin coach to be a coach". Shaped with AskUserQuestion: outside
  LLM accepted (LLM plans, rules guard), ICS feeds, coach plans into Mealie, weight from Garmin, food log later (slice
  2), web + app. Mid-level instructions: "Im not home. Can you start without? … easily exchangeable (local, Gemini or
  Claude)", "You can do mainline development", "set the secrets in the ui … first time setup", "Own key, I'm not paying
  for anybody else". All done (status list in the pack).
- Main acted as architect and lead, no teammate leads. Rulings R1–R29 and design D33–D51 during the level. 10 commits,
  276 files, +36.4k lines; main fast-forwarded to 5cd1f5cc (not pushed).
- Final verification: backend core 1103, garmin-client 135, stub 241, app 1014 (2 skipped); web 1625 + lint/typecheck/
  build; app shared 803, ui 65 + iOS build; simulator passes on iPhone 17 and iPad Pro 11"; stub stack smoke through the
  web proxy (draft MODEL via the fake model, 4 meals into stub Mealie, chat turn, weight, 6 pages 200).
- Usage: 277 $eq (sonnet 59 %, opus 41 %); backend-implementer 32 % with 759k context; main 10 % at 534k; 0 idle re-writes.

## Findings (agentic-specialist, evidence in .claude/handbacks/)
- W1 guardrail validity took five review rounds (R24 → R25 → R26 → R27 → P6): checks were patched per counterexample;
  the property test came late and used `Guardrails.check` as its own oracle. Root cause: no standard for safety
  invariants; the ADR did not say over which state, when and for which item proposals are validated.
- W2 the words table moved after the clients started (R16.7 by user choice; R21/R22 codes from a backend review; R20.4
  extras later moved by R24.8); parity tests went red three times (true reds).
- W3 shared working tree + uncommitted rulings: reviewers saw the ADR (and grams/kg) change under them; commits were
  blocked until the user allowed mainline development.
- W4 resumed implementers grew to 759k / 726k / 643k context; retro 020 E1's "fresh agent per fix round" was not followed.
- W5 scripted edits (sed/perl/python/node) were denied by the classifier ~9 times; agents kept trying.
- W6 no shared screenshot mock or fixture server: rebuilt 4–5 times; a real-clock mock hid states; mobile/README.md names a
  missing fixture server.
- W7 the "lost" A4 hand-back was in `.prev.md`; the review brief did not point there.
- W8 briefs too large or mixing a fix round with a new task; app round 1 built the settings sheet in Compose despite
  D19/README, which led to the A1 restructure and the N1 dead band.
- W9 CLAUDE.md verification lines had drifted from verification.md (mobile -Xmx6g, backend ~3 min).
- Went well: parity tests, reviewers judging implementers' risks (retro 021 F1), measured security findings (RRULE OOM,
  SSRF, key sent to a changed host, opt-out lost update), one voice for rulings, no false greens.

## Previous experiments
- Retro 021 F1 (pass residual risks to the reviewer): graduated into delegation.md (P6 below). F2/F3: dropped (no
  evidence this level). Retro 021 E1 (lead subagent for large levels): not used here; main ran the level alone.
- Retro 020 E1 (fresh agents for fix rounds): not followed, targets missed ~3x; made mechanical by P4. E2 (flaky sweep
  first): not run; the verification.md rule covers it; the possibly-flaky entries are back in next-levels "Now".
  E3 (designer budget): $eq share met (16 %); image target dropped (crops and rebuilt mocks; X3 addresses it).

## Proposals: accepted (applied in this commit)
- P1 test-levels.md "Safety invariants" (one predicate over the whole state, one validator at every entry point, a
  property test with soundness + liveness and an independent oracle, written with the function); index.yml updated;
  brief template `Contract:` names such guarantees.
- P2 delegation.md: ask once for commit permission; commit rulings/words before announcing; brief and review the ADR SHA
  in a detached worktree; separate worktrees for two agents in one module.
- P3 delegation.md: words changes after client start in one batched re-copy per review round; no client-only extras.
- P4 delegation.md: resume an implementer for at most one fix round of its own task.
- P5 CLAUDE.md: no edit scripts (classifier); mobile-implementer.md duplicate line removed; reviewer.md: never run a
  revert check, judge the implementer's evidence.
- P6 delegation.md: `.prev.md` hand-backs; review briefs list every hand-back and quote the implementer's risks.
- P7 delegation.md: one ADR task or one screen group per brief.
- P9 CLAUDE.md: backend ~3 min, mobile command with -Xmx6g.
- P10 delegation.md: superseding rulings rewrite the text in place.

## Proposals: rejected or deferred
- P8 (rewrite CLAUDE.md Roles to "main is architect and lead by default"): deferred to the user; it changes the
  documented team setup, and the user has not chosen between the two setups.
- P11 (fixture server, screenshot `--eval/--measure`, words generator): deferred to the next deliverable's first task
  (recorded in docs/next-levels.md); building it now is outside this level's scope.

## Not verified (closing event)
- ADR 0021 §13 real-data check: Mealie version/entryType/calories, one real ICS feed, weight unit kg on a real sync, one
  real draft with the user's Gemini key; `docker compose --profile app` smoke with a real key (user home).
- iPad 11" portrait top tab bar hides Dagboek (iPad layout decision).

## Experiments for the next level
- X1 context cap: P4 plus (if supported) `autoCompactWindow` on the implementer agents; measure maxctx per implementer
  < 300k and $eq per 10k changed lines < 76 with 0 "forgot earlier fix" findings. Frontmatter change not applied yet:
  verify support first.
- X2 invariant-first on slice 2's guarded output (LLM kcal estimate bounds, daily target): ≤ 2 review rounds on that
  component, 0 counterexample must-fixes after round 1.
- X3 UI tooling (P11) before the first client brief: 0 self-assessments about rebuilding mocks; ≤ 2 design rounds per
  client; designer ≤ 80 images; a words re-copy is one command plus a green parity test.
