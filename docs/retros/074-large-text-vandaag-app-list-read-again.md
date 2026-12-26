# Retro 074: large text on Vandaag and in the app, a list that is read again

Scope: 2026-12-24 and 25, web and app. What was built: `docs/next-levels.md`. No ADR changed; one decision of the owner (the three efforts) stands in `design/v5/system.md`.

## Facts
- 6 issues built and closed: #321, #283, #322, #171, #285, #218. Five filed: #323 (app) and #324 (web), what the design review left; #325 (iPad, first frame); #326 (React
  warning); #327 (bold text that stops growing).
- 68 $eq before this analysis, 11 per issue (retro 073: 17). The lead built everything itself and used 75 %; design reviews 14 %, code reviews 10 %. Five summaries.
- Round 1: no must in the code, three in the design. Round 2 and 3: no must, four should. This analysis then named three more places with the same fault.

## Findings and decisions
1. **One cause, fixed place by place.** A bold text role in the app stops growing before its plain twin. The design review found it on Verloop, its re-check at Slaap, the lead in the stress
   row, this analysis on Week, in the fuel block and in "Wat meetelt". The fix on Week then made yesterday larger than today, which the next re-check saw. All are fixed; about 107 functions mix the two roles, most unchecked. **Accepted P1** (`delegation.md`): fix a shared cause
   where it stands, or grep and list every user of it before the re-check. The cause itself is #327: the cap was a design ruling and has a test, so it needs a ruling first.
2. **Opened is not seen.** Five faults stood in pictures the lead had opened: it looked for cut words, not for which text is the larger one, where a mark stands and what stands in a column of one
   word. **Accepted P2** (`design-anti-patterns.md`) and **P3** (`mobile-implementer.md`): those three questions for every picture at the largest size.
3. **Photo runs that failed were not named.** Three runs ended with exit 1 on a wrong `--expect`; the design brief did not say so. **Accepted P4** (`delegation.md`): the brief names them, with
   the reason, and names the unread rows of a picture that was opened in part.
4. **No pictures of the app from before.** They were made after the first build. In round 2 a comparison file by file caught in seconds that the check above "Gepland" had moved at the usual
   size, before a review saw it. Part of **P3**: the snapshot first, on the untouched code.
5. **A throwaway test in the repo.** It drew one picture; its removal was refused, because the whole command could not be read by the safety check. It stays until the owner deletes it, and the
   full check, which wants a clean tree, ran in a second worktree. Part of **P3**: a snapshot test that stays. Three more calls were refused for a stray `sed -i` or `cat >` in them; the stray
   part did nothing and was dropped.
6. **A page nobody had photographed.** Fixing "Wat meetelt" needed the first picture of that page at the largest size. It showed two more faults: "Vorige week" in a column of one letter beside
   "voorzichtig", and a mark between two lines. Both fixed; the picture stays in the snapshots.
7. **A test that failed once in seven runs was right.** "A re-read that began before a save does not undo it" (retention, app) went red once. No accident: the app coming to the front during a
   save could put the old choice back, since the page was built (2026-12-22), and the site did the same. Fixed in both, each with a test that is red without the fix. A red test that passes alone is read before it is
   called load.
8. What worked: small issues in one hand; a revert check per rule, every one red as expected; the reviewer that reads the diff only (the third round took one minute).

## Experiments
- AY1 (findings the photo tool printed that the brief neither fixes nor names, target 0): missed, 3 (finding 3). False WORDS lines 0 of 20: that half is closed. The rest goes on in AZ3.
- AY2 (design findings in a picture neither opened nor named as unopened, target 0): 0 for must and should, 3 small ones on a strict count. CLOSED, the rule stays; the leak is now "opened, not
  seen": AZ2.
- AY3 (new states after round 1 in a component that follows a list's end): not exercised, dropped until such a component is touched.
- **AZ1** (P1): places with the same cause as an earlier finding, found after the commit that fixed it. Baseline 6, target 0.
- **AZ2** (P3): review findings on size order, the place of a mark or a column of one word, in a part of a picture the lead had opened. Baseline 5, target at most 1.
- **AZ3** (P4): photo runs with exit 1 that the design brief does not name (baseline 3), and findings in a picture or part neither opened nor named (baseline 3). Target 0 for both.

## The full check
Green on 2af2fc9b4, in a second, clean worktree: web 1 min, app 16 min with the iOS targets (4797 tests on the JVM, 2904 in the simulator, none failed); the backend, which did not change after
it, on bc34fc638 (10 min). The first run was stopped before its app part, because this analysis had found more to fix. After it only this text and the standards changed. The last fix had its
own code and design re-check, no must.

## Not verified
- Nothing was seen on a real phone. VoiceOver's announcement of #218 was not heard. One dark picture of the app (Week, largest text); the web in dark only before the fix round. Safari was not tried.
- An iPad of 1000 points or wider: #325.
- Waiting for the owner: two taste questions, in the report of this session.
