# Retro 040: NOVA group and the day's ultra-processed share (ADR 0042)

## Facts
- Owner, 2026-12-13 (chat screenshot): show per food item which NOVA group it is, and at day end how much ultra-processed
  food you had. Answers: share of the day's kcal from group 4; OFF + model estimate; a small label per item, editable;
  build right after ADR 0041. O1 the coach does not name it in v1; O2 0-kcal drinks stay outside the share.
- Same session as ADR 0041. ADR by an opus architect (740829b3); B1a core + B1b app (backend-implementer); F0 words and
  stub scenarios (lead); A1a/A1b + fix round + N21 move (mobile-implementer); W1a/W1b + fix round (frontend-implementer).
  Reviews: opus reviewer on B1 and on the fix rounds; sonnet reviewers on A1a, A1b, W1a, W1b; ui-ux-designer on the app
  and on the web. Lead rulings N13-N21 in five ADR commits.
- Range cbb849ef..HEAD: 16 commits before the retro, 116 files, +6271/-115.
- Verification by the lead on 770a59fb (backend unchanged since 5100a0ff): backend `build test --rerun` green
  (app 2036, core 2693, garmin-client 167, garmin-stub 217; scenario 5 + 62; 0 failures; run twice, at 5100a0ff and
  770a59fb); web lint, typecheck, 235 files / 4171 tests, `next build` green; mobile full build incl. iOS green
  (shared jvm 1821, shared ios 1769, ui jvm 852, ui ios 6, snapshots 7).
- OFF check (N5): v3 product and search-a-licious both return `nova_group` as an integer; the fallback merge was not built.
- Usage $eq 69: mobile 24 %, main 17 %, frontend 16 %, backend 15 %, architect 8 %, opus reviewer 7 %, designer 6 %,
  sonnet reviewer 4 %. Max context per role: mobile 238k, frontend 240k, backend 236k, main 264k; no compactions.

## Not verified (with the event that closes it)
- CI on the branch and on main: closes at the push through `tools/ci-wait.sh`.
- Review of the fix rounds 38672a9b, 82fd4050, 770a59fb and the lead's DataMinimisation line (5100a0ff): done by an
  opus reviewer before main, 0 must-fix; the lead widened the guard to the flat `"nova":3` shape; N22 and the app
  follow-ups went to next-levels.md.
- The web radio dot changed after the last shots: closes at one 360 re-shot of the entry editor.
- iPhone installs (CoreDeviceError 4016; also open from retros 038, 039): closes when the owner makes the devices available.
- The owner's photo test (a plate with a can of cola): closes at the owner's trial.

## Previous experiments (retro 039)
- E1 (CI waits only through `tools/ci-wait.sh`): used for the ADR 0041 merge, no hand-made loop; the offline path was
  not exercised. Kept as a rule, no longer an experiment. New gap: the 60-min background limit stopped one wait (P8).
- E2 (unruled write-path findings, target ≤ 1): 3 (fixed-meal pick-back, PLANNED re-add, quick-form prefill), from 7.
  Not met; the server table (retro 039 P1) worked: the B1 reviewer found no missed server path. Replaced by X1.
- E3 (one screen group per client brief, max context < 200k, 0 compactions): split done, 0 compactions; max context
  236-240k: missed. Replaced by X3.

## Findings and decisions
Went well: F0 words before the clients (parity never red; one word change reached both in one regenerated batch);
the OFF check first; retro 039 P2 worked (A1 findings became N17-N20 before the web briefs); revert discipline in every
builder (44 logged mutations); the AX5 design review (mid-word breaks, plus one the builder found in a PNG); fresh agents
for all three fix rounds, each green in one pass; machine limits held.

Went wrong, and what was decided:
1. B1b's filtered core run deleted the XMLs of five core classes B1a had changed (B1 must-fix "not shown to run").
   The lead's full run covered them. Accepted **P2a/P2b**: the final run names every test class changed since the
   ADR SHA, an earlier task's included; the app also re-renders snapshots after the last edit.
2. Two review briefs named no log; one reviewer then reported "Must fix: none". Accepted **P1** (reviewer.md: take
   the evidence from the hand-backs; a missing run is listed under Must fix).
3. N18 was ruled from a reviewer's misreading; the path was unreachable (`canQuickAdd`), corrected in 6070e5c2.
   Accepted **P3** (a ruling that a client path sends something cites the gate that makes it reachable; names in a
   brief or ADR are pasted from `git ls-files` / `settings.gradle.kts`, after `:ui`, `tools/overlap`, `CoachReadsTest`).
4. The clients placed the NOVA field differently (app before the slot picker, web after); reviewer and designer
   disagreed; N21 moved the app. Accepted **P4** (a visible choice a builder reports where the ADR is silent becomes a
   ruling before the other client's brief).
5. Re-pick and prefill paths were not in the write-path table. Accepted **P5** (the table also states re-picking the
   opening value per editor and whether a prefilled form is a re-send).
6. A design review's radial-gradient reached a brief; `look.test.ts` bans it. Accepted **P6**
   (design-anti-patterns.md: no `gradient(` in any stylesheet, a radio dot included).
7. Four client reviews ran on the unnamed default although diffs with tests were > 400 lines; their main code was
   219-337 lines and they found real defects. Accepted **P7**: the opus threshold counts main code, and the model is
   always passed explicitly (delegation.md, CLAUDE.md table).
8. A background CI wait hit the 60-min limit on a queued runner. Accepted **P8** (`timeout: 7200000`; at the limit
   check `gh run list`, then wait again).
9. The fix rounds and the lead's test line were not reviewed before the retro. The lead commissioned an opus review
   before main (no new text: delegation.md already requires it).
10. The fixed-meal stub scenario has no NOVA (three hand-backs). Lead work: recorded in next-levels.md.
11. Small slips (one heredoc append, a shared revert.log without task ids): no new text; builders prefix rows with
    their task id as B1a did.

Rejected: none. P7's alternative (opus as the reviewer default) not taken: the sonnet reviews found the real defects.

## Experiments (next deliverable)
- X1 (replaces E2): review findings naming an unruled create/copy/re-send/re-pick/prefill path, plus visible choices the
  two clients made differently, plus ADR commits that correct a ruling's fact. Baseline 5; target ≤ 1.
- X2: code reviews that report "not shown to run", stale PNGs or XMLs, or no log named. Baseline 3 of 6; target 0.
- X3 (replaces E3): a fresh agent per fix round, briefed by hand-back path and finding numbers. Measure compactions,
  second fix rounds and per-agent max context (`subagents/agent-<id>.jsonl`). Baseline 3 rounds, 0 compactions, 0
  repeats; target the same with every builder under 240k. If met, rewrite delegation.md's "resume an implementer for
  the fix rounds of its own task".
