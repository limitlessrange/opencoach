# Retro 039: Vitamins and minerals on food (ADR 0041)

## Facts
- Owner, 2026-12-13: "Vitamines en mineralen toevoegen aan de voeding waar je foto van maakt in de app". Answers to the
  scoping questions: store per item and show a daily total with % of a reference; the broad set; every estimate source
  plus Open Food Facts; vitamin D 5 µg (EU label), fibre 30 g (Gezondheidsraad); fixed meals in v1. Disk: the owner
  allowed `docker builder prune` (15 GB) and later "build anyway" at 14 GiB for the last mobile build.
- One session, lead = main. ADR by an opus architect (docs only), then B1a core and B1b app (backend-implementer),
  A1 app (mobile-implementer), W1 web (frontend-implementer); reviews by reviewer (B1, A1, W1) and ui-ux-designer (A1,
  then web next to the app). Branch t3/meal-vitamins-minerals, 1909f275..HEAD.
- Rework: B1 one fix round (6 items); A1 one combined code + design round and one small follow-up; W1 one code round,
  the design-review nits applied by the lead (e5428ef2, reviewed only by tests and a PNG check: see "Went wrong" 9).
  ADR amended 6 times from reviews.
- Verification by the lead: backend `build test --rerun` run 1 FAILED 3 (BodyTargetEndToEndTest: the ADR 0033 day
  fixtures lacked `micros`), regenerated (49d28074), run 2 green: 5044 tests + 67 scenario. Mobile full build (incl. iOS)
  green on d41c3972 (4342 tests); final run on e5428ef2 below. Web lint, typecheck, 4088 tests and `next build` green on
  e5428ef2. xcodebuild + a simulator walk (T3 device tools, fixture server): day section and estimate item block OK.
  Web screenshots 360/1440/3440 light/dark, OVERLAP n=0 everywhere.
- OFF V14 check on two public products: keys and g units confirmed for 8 of 21 nutrients (ADR 0041 V14 note).
- Usage $eq 69: main opus 32 %, mobile 23 %, backend 19 %, frontend 11 %, architect 7 %, designer 5 %, reviewer 4 %.
  Max context: main 330k, mobile and frontend 267k (compaction in A1).

## Not verified (with the event that closes it)
- CI on the branch and on main: closes at the push through `tools/ci-wait.sh`.
- Owner's real photo test with the real model on the iPhone: closes at the owner's trial.
- Install on both household iPhones: closes at the install after main (also open from retro 038).
- OFF `vitamin-a`, `vitamin-pp`, `vitamin-b9`/`folates` in a real product: closes at the first real product that carries one.
- Retro 038's `tools/ci-wait.sh` exit 3 (offline) path: still open.

## Previous experiments (retro 038)
- E1 (CI waits only through `tools/ci-wait.sh` + runner preflight): not exercised yet (no push before this retro).
  Kept, carried as E1.
- E2 (findings a review makes about consumers, hidden rows or re-selects the brief did not name; target 0): failed, at
  least 3 (the ADR 0033 fixture reader, recent re-add, the two-column breakpoint) plus the write-path findings.
  Replaced by P1 + P3 (a write-path table in the ADR and a corrected fixture-reader grep), measured as the new E2.
- E3 (builder hand-backs "not run" for disk, Docker or ps; target 0): met, 0 of 9. Kept as a rule; GiB per brief is no
  longer recorded. The two owner questions at 14 GiB go to P9.

## Findings (agentic-specialist) and decisions
Went well: the B1a/B1b split; revert discipline in all three clients (backend 18 rows, app 20, web 23); reviewers found
the real defects with a scenario; the design review moved the section below the meals and the web copied it with no
must-fix; byte-identical fixture copies; 0 builder hand-backs blocked.

Went wrong, and what was decided:
1. "Micros follow the kcal" and the write paths of the new field were not in the ADR: 6 review findings, 6 amendments.
   Accepted **P1**: a new field on an existing record gets an ADR table of every create/copy/re-send path and the
   invariant with its siblings (delegation.md).
2. W1 missed the opened-text guard the A1 fix round had added. Accepted **P2**: a guard a fix round adds becomes a
   ruling line before the other client's brief; a reference to the other client names its latest commit.
3. The app builder's commit swept the web builder's staged files into 2ca5d094 (shared index; the web builder staged
   files for its mutation script). History not rewritten; the content is right. Accepted **P4** (CLAUDE.md: `git commit
   -m <msg> -- <paths>`) and **P5** (both client agent files: restore mutations from a scratch copy, check with `cmp`,
   never stage or `git checkout`).
4. Full backend run 1 failed: the fixture-reader grep used an optional key (`droppedNames`) and left out `backend`.
   Accepted **P3** (delegation.md: grep a key every copy carries, include `backend/*/src/test`, then grep the dir).
5. A1 brief said FoodDict; the parity test forbids extra keys. No new text: the existing "foundation commits
   `tools/words.mjs`" rule was not followed. Next UI deliverable: a words foundation commit before the client briefs.
6. `.overlaps.txt` documented as always written. Accepted **P6** (verification.md: only when an overlap is found).
7. `tools/screenshot.mjs` exited 0 when `--wait-for` never matched. Accepted **P7**: it now exits 1 with a
   `WAIT-FOR never matched` line (tested: a missing selector exits 1, a present one 0).
8. All three reviews ran on sonnet although each diff was > 400 lines (delegation.md asks opus). Accepted **P8**: the
   CLAUDE.md table now states the same rule as the standard.
9. Lead applied the W1 design nits (e5428ef2) without a reviewer pass (delegation.md: every code change gets one; a
   lead fix ≤ 10 lines). The change was ~30 lines across two clients; its tests and one mutation ran, and a PNG was read.
   Noted, not repeated: next time a builder does it, or a reviewer reads the lead's commit before main.
10. The NotDrawn snapshot failure was re-run away without a FLAKY note. Recorded in next-levels.md. No new text.
11. Two owner questions at 14 GiB. Accepted **P9**: the up-front question also lists the Docker build cache.
12. `sed -i` tried twice by builders; the deny caught it. No change.
13. Client builders hit 267k (A1 compaction): each covered 4 screen groups. No new text (delegation.md "one screen
    group per app brief" exists); measured as E3.

Rejected: none.

## Experiments (next deliverable)
- E1 (carried): CI waits only through `tools/ci-wait.sh` plus the preflight. Measure at the push: minutes to tell the
  owner about an offline runner (<= 10); hand-made watch loops (0).
- E2: review findings (any severity) naming a create/copy/re-send path or a fixture reader the ADR or brief did not
  rule. Baseline 7; target <= 1.
- E3: one screen group per client brief. Measure max context per builder (`tools/usage-report.py`) and compactions in
  hand-backs. Baseline 267k and 1; target < 200k and 0.
