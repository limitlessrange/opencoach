# Retro 082: the faults found after steps 1 and 2 of Energie

Scope: #354, #355, #357, #358, #359 and #337, server, web and app, 2026-12-28. ADR 0008 amendment #337, ADR 0034 §20.14. Commits: `git log --oneline 50d7a2a90..cc01aa73b`.

## Facts
Start 13:10, all built and re-checked 16:16, one full check 16:14-16:34 (server 6950 tests, app 9227, web 6467, none red). 113 $eq for six issues (#353 alone: 35).

| Time | What |
|---|---|
| 13:24-13:52 | rulings; web and app of the five faults beside each other; first reviews |
| 13:43-15:13 | #337: ruling with simulation, server, fixtures, a night of its own in the synthetic stack |
| 14:57-16:09 | #337 on web and app, the design look, its fixes |
| 13:49-16:12 | #355: four rounds after the first |

## Findings
1. **#355 was built on a sentence, without a table.** "The writes of one moment go one after the other" says nothing about an undo of a delete, a sheet that is closed, a late line, or an answer and an edit that both fail. Every later round was one of
   those, and `ui-states.md` already names them. The rule that such a brief is not sent without a table existed; the lead passed it over, and the older table of #339 said "as every moment now", which is not a cell.
2. **The reviewer saw the hole early and wrote it where nobody acts on it**: the list of writes stood in the self-assessment at 13:35, and "a save that fails is said nowhere" was a nit at 13:47 and a ruling at 15:21.
3. **The lead patched the web case by case**, four commits of 17 to 52 lines of main code where 10 is the most. The app was told to follow the web while the web still missed cases, so it went round once more. The first of these rounds had no saved test log.
4. **Disk space again**: the server's builder stopped four times, about 35 minutes. He was resumed at 16 and 19 GiB, and one round used 10. Solved with the owner's yes: 26 GB of caches and simulators.
5. The app's evidence of a not clear card explained a drawing that was not there. No designer had signed the words before the build.
6. The server's builder tried `sed -i` and `tee` in its own scratch script. Refused, not done another way, told to the owner; since then the ban stands in the lead's briefs.
7. Two of the app's own tests could not fail; its builder found both by taking the change out.

## Decided and applied (the lead)
- `frontend-implementer.md`, `mobile-implementer.md`: a brief about a save without a table, or with new words without the designer's sign-off, is handed back at once. The lead reads a long file and passed these two over; now somebody else checks.
- `reviewer.md`: the list goes in the hand-back; a save that fails with nobody told is at least a should-fix.
- `delegation.md`: a second finding on the same save or read rule ends the single fixes and asks for the table; below 25 GiB the lead clears space before a builder that compiles. One sentence that the agent files already say went out.

Rejected: nothing of the specialist's four proposals.

## Experiments
- **BE2** (tests that cannot fail, at most 3): 2 found by reviewers. CLOSED, the rule stays.
- **BF2** (full checks red on a test class that existed before the round, target 0): 0 of 1, green at once in 20 minutes (16:14-16:34). Second time met. CLOSED, the rule stays.
- **BF4** (yeses taken back because the question left out a fact, target 0): 0. The refusal on #362 was a no, not a yes taken back. Goes on once more.
- **BG1** (minutes waiting for disk space or a simulator, at most 3): about 35. Missed, goes on with the margin of 25 GiB.
- **BG2** (tests red in a log without a fix or an issue at the push, target 0): 0. CLOSED, the rule stays.
- **BG3** (design musts about a state no picture showed before the first brief, target 0): 1. Missed, goes on.
- **BH1**: faults around a save first found after the first review, per component. Baseline about 10, target at most 2 (AV1 of retro 070 again).
- **BH2**: briefs that change a save or words and name no table or sign-off. Baseline 3 of 3, target 0.
- **BH3**: lead fix commits with more than 10 added lines of main code. Baseline 4, target 0.

## Not verified, with what closes it
- VoiceOver on a phone (#354): the owner listens in the next TestFlight build. Where VoiceOver goes after a moment's sheet closes: #368.
- Seen by the lead in the simulator: a question's line and undo gone after a tab change (#358), "Wat werkt" with clear, fixed-day and not clear cards. The other changes in how the app saves were tested, not seen there.
- "Je lichaamslog" by chance: #365. The web's legend: #367.
- The `--profile app` stack was not started; no migration in this one, the nightly run builds the images.
