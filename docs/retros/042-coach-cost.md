# Retro 042: what the coach costs per month (ADR 0043)

## Facts
- Owner, 2026-12-13: "bij de koppeling van een ai model ook een gemiddelde kosten aantal zien voor het gebruiken van de
  coach". Answers: measured + estimate; built-in price table + own price; per month in euro. On the ADR draft: own price
  in dollars, the table also covers OpenAI and Claude, measured from the first call (no 7-day wait).
- One session, one agent at a time. ADR by an opus architect (8423ced1, amended once); F0 words, stub ENV price and usage
  seed (lead, 23a77f4c); B1 + fix round (backend-implementer); W1 (frontend-implementer); M1 + design fix round
  (mobile-implementer). Reviews: opus reviewer on B1, sonnet re-check of the B1 fix, sonnet on W1 and M1; ui-ux-designer
  on the web (fixed 2 must-fixes itself) and on the app (PNG review, 1 must-fix). Lead rulings C13-C18.
- Range 026f0468..1d202513 before the retro: 119 files, +5138/-67.
- Verification by the lead: backend `build test --rerun` green on 214f37f3 (5326 tests, 0 failures, 2 skipped; third
  run, see finding 1-2); web lint, typecheck, 237 files / 4239 tests, `next build` green on 05ba83b8 (later web commits
  fe59f1b3/29693190: lint, typecheck and the three model test files, 112 tests); mobile full build incl. iOS green on
  877b85ae (4551 tests). Stub smoke test (project `oc-cost`): V58 applied, ENV estimate € 1,28, seed → MEASURED 14 days
  € 0,55, estimate endpoint € 0,36 for `claude-haiku-5-5`; stack and volume removed.
- Usage $eq 55 (retro 040: 69): main 28 %, backend 18 %, mobile 16 %, architect 13 %, opus reviewer 8 %, designer 8 %,
  frontend 6 %, sonnet reviewer 3 %. Max context: main 284k, backend 266k, mobile 265k (one compaction each, ~14 min in).

## Not verified (with the event that closes it)
- Review of the lead's own fixes fe59f1b3, 29693190, 877b85ae, 1d202513: DONE after the retro (sonnet reviewer, 0
  must-fix; the stale-answer test's revert is in `revert.log`; the redundant `askKey` dependency is a nit).
- CI on the branch and on main; merge to main: closes at the push through `tools/ci-wait.sh` (owner asked to commit and
  build; the merge is offered, not done).
- iPhone installs (also open from retros 038-040): closes when the owner makes the devices available.
- VoiceOver live region of the app estimate on a device (M1 design SF3, changed to title + amount only).
- C14: the typical-use table against the owner's measured month: closes after 30 days of use (next-levels).
- Retro 040's open items: the web radio-dot re-shot and the owner's NOVA photo test were not touched here (still open).

## Previous experiments (retro 040)
- X1 (unruled write paths + client differences + fact corrections; target ≤ 1): 5, not met. Write paths 0 (the §7 table
  worked); 1 fact correction (C13: "several keys matching is impossible by construction" was false); 4 "differs" rows in
  the app design review, one caused by C18's "styled as the Soort title". Retired; its parts move to the delegation.md
  value rule below.
- X2 (reviews reporting "not shown to run"; target 0): 1 of 4 (the second test class in one file). Replaced by E1.
- X3 (fresh agent per fix round): not exercised; both fix rounds resumed the implementer and passed in one round. Reverted.

## Findings and decisions
1. SourceHygieneTest failed only in the lead's full run (`localhost` as cost-check input). Builders run only their own
   classes; source-scan guards read their files too. **Proposed to the owner (P1, `.claude/agents/backend-implementer.md`
   and `test-writer.md` are harness config): add `--tests '*HygieneTest'` and class names from `git status` + each file's
   `class …Test` lines to the final run.**
2. A log assertion passed alone and failed in the suite: six test classes set `org.springframework.web=DEBUG`, which
   outlives its context. **Accepted (P2): test-levels.md rule for log assertions.**
3. `CoachEnvironmentOwnerOnlyTest` (second class in `CoachEnvironmentEndToEndTest.kt`) never ran. Covered by P1 (owner).
4. The lead committed in the same call as a typecheck that exited 2. **Accepted (P3): verification.md, the logged run is
   the call's last command; read the exit before a commit.**
5. The F0 seed SQL first ran at the smoke test (untyped NULL in a UNION). **Accepted (P4): verification.md, a new seed is
   run by a Testcontainers test in the same task, by the backend builder.**
6. New web classes had no CSS; the app had a wrapper that dropped the page's spacing. **Accepted: three entries in
   design-anti-patterns.md. Proposed to the owner (P5, frontend-implementer.md): Files changed lists every new class with
   its rule or `unstyled:`.**
7. Existing tests that count a screen's requests or inputs broke on the estimate on open. **Accepted (P6a): delegation.md
   brief rule.**
8. C18 ruled "as the Soort title", which means different values per client. **Accepted (P6b): a both-clients design
   ruling names the values.**
9. The raw-character Edit again (an Arabic digit). **Proposed to the owner (P8, CLAUDE.md): widen the U+00A0/U+00AD rule
   to any non-ASCII character a test needs.**
10. Builders created files with `cat > … <<` (B1 13, M1 9, W1 2), and only W1 reported it; CLAUDE.md's reason ("the
    classifier denies them") no longer holds. **Proposed to the owner (P7): deny `Bash(cat >*)`, `Bash(cat >>*)`,
    `Bash(cat <<*)` in `.claude/settings.json` and update the CLAUDE.md sentence. Not applied by the lead: settings and
    CLAUDE.md change only on the owner's word.**
11. Smaller, no new text: the W1 brief paraphrased the contract against ADR §7 (delegation.md already says paste it); the
    architect's "impossible by construction" had no command behind it (already required).

## Experiments (next deliverable)
- E1: count the lead's full-verification first runs that fail on something a builder could have run (another class in a
  file, a hygiene/guard class, a log/order leak, a typecheck), plus "not shown to run" review findings and seed failures
  at the smoke test. Baseline 5, target ≤ 1.
- E2 (only if the owner applies P7): Bash `cat > … <<` file writes in builder transcripts, baseline 24, target 0; and
  hand-backs reporting a blocked command without a Write/Edit alternative, target 0.
- E3: brief core+adapter and persistence+web as two backend agents in sequence (fix rounds keep resuming the builder).
  Measure max context and compactions per builder; baseline 266k/265k with one compaction each; target < 220k, 0.
