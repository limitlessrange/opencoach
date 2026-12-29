# Retro 070: P5, "good, but not pretty", in three groups

Scope: small faults on Vandaag, Gewicht, Eten, the check-in, the shell and the coach, web and app, 2026-12-24 10:35 to about 14:00. What was built:
`docs/next-levels.md`. Rulings changed: ADR 0024 §4.3, 0033 §12.5 and §14, 0048 R27, 0021 §10 (one word pair), v5 §13.1 and §13.5.

## Facts
- 16 issues built, 5 closed after a look at the code of today (#177, #179, #186, #203, #207): one in four was already gone or ruled.
- The owner was asked two things, with a proposal each, and said yes to both (#175, #223).
- The lead built everything itself. About 81 $eq: lead 77% (6 summaries, 367k at most), reviewer 11%, designer 10%, retro 2%. About 5 $eq per issue; 11 in retro 066.
- Every fix round has an undo check; every undone line was caught by a test.

## Findings and decisions
1. **"What you save after midnight stays in view" took three readings.** The lead looked for the callers of the re-read; the writes that never called it, and the answer that
   lands after the person left, were found by reviews (7 faults on one page). The check-in, which has its table of states, had none. **Accepted P1** (`reviewer.md`: the brief lists every
   write of the page and a test per event) and **P2** (`ui-states.md`: an issue that adds a rule to an existing component writes the rows it touches).
2. **A longer line took four lines beside its link.** The lead had made the picture and not compared it with the old one. **Accepted P4** (`delegation.md`): who builds looks at a
   longer text beside the old one at the narrowest width before the review. It was used at once: the longer "Pas het plan aan" squeezed "Hou het plan" to three lines at 320 points, seen before
   the review.
3. **The note "no review names this commit" listed commits that a review had read as a range.** **Accepted P5** (`verify.sh`, with cases; `reviewer.md`: the first line of a hand-back is the range).
4. **The text about teammate leads has not been used since retro 010.** P3 (delete it) is **deferred to #288**: about 600 words in two files, a commit of its own. The exact lines are there.
5. A revert check overwrote the green result file a reviewer wanted to read. No rule: the lead runs the green test again after it, as `reviewer.md` already asks for a run on the committed tree.

## Experiments
- AQ2 (tests red in the full check that a targeted run could show): 0 in the full check. CLOSED, target met. The lead's own whole run per client found two before it.
- AR2 (the app part to a builder when an issue has backend and both clients): not exercised. CLOSED, AV2 replaces it.
- AS1 ("not shown to run" musts): 1, and true (the type check had no log). CLOSED: the reviewer catches it and the web log now holds all exit codes.
- AT1 (state faults that reviews find per component that saves): 7 on Eten in three readings, 0 on the check-in. CHANGED to AV1.
- AU1 (heavy jobs on a missing, old or "busy" check): 0. CLOSED, target met.
- AU2 (product commits on main that no review names, target 0): KEPT, now without false notes (P5).
- **AV1** (P1, P2): state faults first found in a second or later reading, per component that saves. Baseline 7, target 0. Also note how many the first review finds.
- **AV2:** one screen group of the next batch of small issues goes to a web and an app builder side by side; the lead builds another group. Compare $eq per issue, elapsed time, review
  rounds and summaries. Baseline 5 $eq and 6 summaries per batch. Keep the cut only at 5 $eq per issue or less without an extra round.

## The full check
Green at the first try: the server at 0cefee71f (10 min; nothing of it changed after), web, words, the repository's own checks and the app (16.5 min) at 6496d5950. One earlier run
was stopped by the lead, to take in the owner's two answers. The last commit changes one line of `verify.sh`, its case and this text.

## Not verified
- Nothing of this batch was seen on a phone; it comes with the next app build.
- Pictures that do not exist yet, and a test and a picture that fail under load only: #315. Other finds: #311 (P1, the week's status words overlap at 200 % text), #312, #313, #314, #316, #317.
- Still open from before: #108, #303, the keyboard ring on a real iPad, the speed check in `tools/release.sh`, the shorter hint on an iPhone (#126).
