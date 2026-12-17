# Retro 051: a UX team, and its first result on Vandaag (2026-12-16)

Scope: BL-206 and BL-209; 6fb4ebc2, 7ce3abfa, 46a12da4, 33047065..bb321b1a and the commits of this retro. The team, one audit, and its five plan
items for web and app in one day. Server and contract unchanged.

## Facts
- Web: 2 parts, 3 fix rounds and one line by the lead. App: 2 parts, 2 fix rounds, one small round by the lead.
- Must-fixes found by review: 15. Eight were about one thing, the order of taps, saves and reads in the check-in card; four more were the
  look of that same card. The last re-check found no must, three shoulds (one fixed, two are BL-233).
- The check after the fix by `ux-lead` found what two design reviews, two code reviews and a green test had missed: in the app one open meal
  beside the session pushed the reason, and mostly the advice itself, out of the hero while the mini charts stayed.
- Usage, whole session until 22:00: $eq 158 before this retro; app builder 31 %, web builder 25 %, lead 13 %, `ux-lead` and evaluators 8 %.

## Findings and decisions
1. The rules of the check-in card came in three goes. The brief described a look ("one tap, right feedback"); the last rule, "the newest
   knowledge wins", had stood in `ui-states.md` since retro 025 in other words. The table of retro 050 stood in a file no designer or client
   builder is told to read. ACCEPTED P1: it moves to `ui-states.md`, wider (timers, answers in another order, who owns the answers), and a brief for
   such a component is not sent without it (`delegation.md`).
2. The fold test asked whether the five words fit, never what had given way. The order of giving way was ruled on calculated heights.
   ACCEPTED P3: a "fits" test names what is still there (`ui-states.md`, `reviewer.md`).
3. The lead let `ux-lead` write two documents while the gate ran; the gate refused a green server run, 6 minutes lost. Third time
   (049, 050). PROPOSED to the owner (P2, the P1 of retro 049): `tools/verify.sh` looks per check at that check's own files, before and after.
   ACCEPTED by the owner, built in 800a491d and 0aa0e216 by another session.
4. Is the UX team worth it? Yes: three problems of severity 3 and the fold fault for 8 % of the cost. ACCEPTED P4: an audit starts from the
   pictures and scenarios that exist, at most 25 pictures; a plan item that changes what is saved is its own batch.
5. Two rounds had no independent re-check until the retro said so (rule of retro 048). Done before main. No new rule.
6. PROPOSED to the owner (P5): the stop hook in `.claude/settings.json` does not know `ux-lead` and `ux-evaluator` yet.
   ACCEPTED by the owner on 2026-12-17, added in the commit of this line.
7. About 40 minutes of waits for disk and load. The question of 049 and 050 stands: may `docker builder prune` run below 15 GiB?
   Yes (owner): CLAUDE.md "Machine resources".

## Experiments
- AA1 (nightly run): no new night. Kept.
- AB1 (case table first): exercised, 72 cases before the code; after the first review no must on those rules. Target met, closed. Its one gap was an
  input "not measured": list those combinations first.
- AC1: not started, runs with P2 (refused runs are now 3).
- AD1: reached this branch after the last ruling. Closed, AE1 replaces it.
- AD2 (musts brought in by a fix, target 0): 4 here, 0 in the last re-check. Kept.
- AE1, table first: the next saving component starts with the table. Measure: musts about order, ownership or a false "saved". Baseline 8, target at most 1.
- AE2, saving item apart: measure the fix rounds of the other items. Baseline 3 web and 3 app, target 1.
- AE3, the check-in audit (T2) from what exists: $eq of `ux-lead` plus evaluators up to the plan, and pictures opened. Baseline 12 and no evaluator
  complete; target at most 8 and all opened.

## Verification
- `tools/verify.sh` green on bb321b1a: server 6 min, web 54 s (4556 tests), words 20 s, app 14 min (2165 shared and 1035 UI tests on the JVM, 2091 and 6 on
  the iOS simulator). The web part ran again after the last line of code.
- Every fix of the last round has a test that failed without it.

## Not verified
- The app on a real phone: at the install after main.
- The Swift UI tests compiled, they did not run. Swift itself did not change.
- What the coach writes itself about "normaal"; real people (the five-second question in the audit).
