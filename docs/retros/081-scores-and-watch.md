# Retro 081: the scores against what the watch measured

Scope: #353, server, web and app, 2026-12-28. ADR 0034 §21 and §12.14. Commits: `git log --oneline 06130da73..ca5155b89`.

## Facts
The owner's yes at 11:39, main at 12:52: **73 minutes** (#245: 209, #339: 412). 35 $eq. One full check, green at once (20 minutes). One round of review and one of fixes per part.

| Time | What |
|---|---|
| 11:39-11:52 | ADR, words, server (built by the lead) |
| 11:52-11:58 / 12:19 | web / app, beside each other |
| 11:55-12:31 | reviews of server, web, app and both looks, with their fixes |
| 12:31-12:51 | full check on battery, with the owner's yes for #353 |

## Findings
1. **The page could say that it had compared, when it never could.** The lead's ADR asked for 10 days in the weeks around a score; who fills in three days a week never has them. The number was not in the design. Now 4, measured: no more false
   links, more found. The re-check then showed that the lead's new gate was green without comparing anything; it now counts what it compared.
2. **A state nobody had drawn was wrong.** With medicine and no link yet, "Dat kan maanden duren" stood under the line about the medicine. The design drew medicine and "no link" apart, never together. Found while the app was being built, so it cost
   the app no round.
3. **A red test was called a flake.** `questions.test.tsx` was red in a run of the web builder and in two of the lead, green in others. The reviewer judged "a timing flake"; the lead fixed one of its two tests, and this retro pointed at the other.
   Both waited one step for something that happens in an effect after it. Thirty runs beside each other did not show it, before or after the fix; whole runs do now and then. Fixed by waiting for the thing itself, two whole runs green.
4. **About 16 of the 73 minutes went to waiting for disk space**, by the app's builder and by the lead, while waiting does not free anything.
5. **At the largest text a fixed gap of 8 or 12 dp disappears in Compose**: two statements read as one paragraph. The lead had taken the 8 from the web.
6. **The lead gave the battery switch to both builders.** `verification.md` says the lead only, a rule of that same morning. The app's builder used it, for #353 only. Told to the owner.
7. Two calls of the lead were refused by the deny rules (a pointless `cat >`, a script with `tee`). Nothing needed them; nothing was done another way.

## Decided and applied (the lead)
- `tools/verify.sh`: `--machine --wait` stops at once when the disk is short and says who has to act; so does the full check, after the check of this retro itself waited ten minutes for disk space. Cases in `verify-test.sh`, green. `CLAUDE.md`: a builder hands that back halfway too.
- `reviewer.md`: a test that is red in any log of the work is a should-fix under its full name, also when a later run is green.
- `delegation.md`: before the first build brief the designer reads the optional lines beside every row of the state table.
- `mobile-implementer.md`: a fourth thing to look at in the largest text (finding 5); no comma in a test name.

Rejected: letting builders use the battery switch when the brief quotes the owner's yes. It widens a rule about the owner's machine, and one breach is no reason for it. The lead keeps to the rule.

Rejected from the reviews: a test for every place with the extra gap (one is tested, the others were seen in pictures); a higher floor than 200 compared values; hiding "Leg vast wat je doet" for who fills in scores but no activities (true advice, and in the approved picture).

## Experiments
- **BE2** (tests that cannot fail, at most 3): 5, all found by reviewers, three of them on the server. Missed; the server's rule of seeing a test red stays.
- **BF1** (waiting for a simulator session): not exercised. CLOSED, the script stops by itself; goes on in BG1.
- **BF2** (full checks red on a test class that existed before the round, target 0): 0 of 1. Met, goes on.
- **BF3** (a known limit that later became a must, target 0): 0. CLOSED, the rule stays.
- **BF4** (yeses taken back because the question left out a fact, target 0): 0 so far, goes on: this deliverable had no new design question.
- **BG1**: minutes anybody waits for disk space or a simulator. Baseline 16 (50 in retro 080), target at most 3.
- **BG2**: tests red in any log of the work without a fix of that same test or an issue at the push. Baseline 1, target 0.
- **BG3**: design musts about a state or a combination no picture showed before the first brief. Baseline 1, target 0.

## Not verified, with what closes it
- A link in somebody's real data: when the server runs this and somebody has 30 days. The count of filled-in days in late January 2027 needs its own yes of the owner.
- VoiceOver on a phone: the owner listens in the next TestFlight build.
- Other pages of the app at the largest text: #363.
- The `--profile app` stack was not started; no migration in this one, the nightly run builds the images.
- Of retro 080, untouched: #357, #358, #359, and the question about the app builder's quick tests.
