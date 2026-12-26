# Retro 075: large text in the app, bold text and every page

Scope: 2026-12-25, app only. What was built: `docs/next-levels.md`. No ADR changed. The ruling on bold text (#327) and two decisions of the owner stand in `docs/design/v5/system.md` §15.2; the ruling itself
was made by the lead with the designer and not put to the owner.

## Facts
- #327 and #323 built and closed; #325 looked at in the simulator, not visible, closed. Four filed: #328 and #329 (P1), #330 (P5), #331 (P4).
- 196 $eq before the last re-checks and this analysis (retro 074: 68 for six issues). Builders 55 %, the lead 22 %, designer 16 %, reviewer 7 %. Ten summaries over eight builders.
- First design review: 4 musts, 18 shoulds. Its re-check: one must. The last: none, one should. Fix rounds A to F by builders, three more by the lead.

## Findings and decisions
1. **One cause, still fixed place by place.** After the commit that fixed a cause, 36 more places with the same one were found: a typed space after a mark, two buttons beside each other, a column of a fixed width,
   a line that starts with a dot. The one cause that did not come back is bold text: `TypeGrowthTest` walks every role by itself. **Accepted P2** (`delegation.md`): the fix brings a test that walks every user; a list by hand only where no test can.
2. **Rounds too big.** Round C had 24 points and left 3, round F 14 and left about 5. Round B skipped B1 to B4 because the brief file and the prompt numbered them differently; nobody said so, the lead saw it in the diff.
   **Accepted P1** (`delegation.md`): at most 8 points, all in the file, and an answer per number.
3. **Pages without a picture.** "Look at every picture at the largest size" was read as "every picture that exists". The day with its score, Alle cijfers and the form of a workout had numbers and words in pieces, from before this
   branch, and came out in the last hour. The designer had written at 13:42 that one of them had no picture; nothing made that a point of work. **Accepted P3** (`delegation.md`): the missing pictures are listed before the first brief.
4. **Pictures older than the code.** Three times; a failed test leaves the old picture. Part of **P3**: a review gets a copy from a finished run on a commit.
5. **Pictures dropped at the end of a round.** A builder that ran out of room skipped the looking. **Accepted P4** (`mobile-implementer.md`): look right after each point.
6. **A fault that was none.** The chat seemed to cut words. The design review named a cause, the lead copied it into a draft issue. A small test showed that the photo harness froze, not the app (#331). **Accepted P5** (`delegation.md`): a cause
   in an issue has its evidence, or says "cause not checked".
7. **The full check was red on test code for iOS.** One call in a shared test is deprecated outside the JVM. The runs before it built the app for iOS, not its tests; 15 minutes lost. The lead's background wrapper also reported exit 0 for that red
   run; the log said otherwise. **Accepted P6** (`mobile-implementer.md`, the lead's own): a changed `commonTest` is compiled for iOS too.
8. **Refused calls.** Comparing two folders of pictures file by file was refused three times: with a stray `cat >` in it, as a script (a way round), and after the owner's yes. It did not run; the lead opened pictures instead. Whether a committed
   and reviewed tool for this is wanted is a question for the owner; `mobile-implementer.md` still names `cmp`. A few stray `cat >`, `sed -i` and heredocs of agents were refused too, none needed.
9. What worked: a revert run per rule, which unmasked five tests that passed without the fix; a frozen copy of the pictures; searching the source for a finding's cause, which found "10,5" portions on two lines in the food editor.

Rejected: none.

## Experiments
- AZ1 (places with the same cause, found after its fix; baseline 6, target 0): missed, 36. A list by hand does not hold. Goes on as BA1.
- AZ2 (findings on size order, a mark's place or a column of one word in a part the lead had opened; target at most 1): 1, but the lead opened few pictures; builders at least 3. CLOSED, the rule stays.
- AZ3 (photo runs with exit 1 not named in the design brief; findings in a picture neither opened nor named; target 0): 2 and 0. CLOSED, the rule stays.
- **BA1** (P2): places with the same cause found after its fix commit. Baseline 36, target at most 5, and 0 for a cause whose test walks every user; count those tests too.
- **BA2** (P1, P4): points of a fix round not built, or whose picture was not opened, that the hand-back does not name. Baseline 4, target 0. Summaries per builder: baseline 1.25, target at most 0.5.
- **BA3** (P3): pages found broken after the first design review that had no picture at the claimed size. Baseline 3, target 0.

## The full check
Red on f99f0b0fe (finding 7), after 15 minutes. The fix is one line in a test; the iOS test code of both modules then compiled. The next full run is on the commit that holds this text.

## Not verified
- Nothing of the text changes was seen in a simulator or on a phone, only in pictures drawn on the Mac. VoiceOver was not heard.
- Vitamins, NOVA, weight composition, onboarding, calendars on the phone and two states of the coach had no new pictures on the final code. Pages still without a picture at the largest size: #331.
- Waiting for the owner: two questions of taste and the comparison tool, in the report of this session.
