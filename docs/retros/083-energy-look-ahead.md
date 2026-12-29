# Retro 083: Energie looks ahead

Scope: #340, server, web and app, 2026-12-28, ADR 0034 §22; beside it the proposal for looking back (#241, design only). Commits: `git log --oneline b72990ca3..bb74adcb1`.

## Facts
Rules and words 15:51, brief 16:45, last client 17:47, reviewed and fixed 17:52, one full check 17:53-18:14 (server 6906 tests, app 9245, web 6484, none red; 2 skipped, both the manual `StatusDistributionCheck`). 46 $eq, a part of it for #241.

| Time | What |
|---|---|
| to 15:53 | proposal with pictures; a count on real days with the owner's yes; then the rules and words, signed by the designer |
| 16:40-16:44 | main merged; a reviewer reads the rules before the server's brief: 9 points sharpened |
| 16:44-17:08 | server built and reviewed |
| 17:05-17:47 | web and app beside each other; the Mac ran on battery for about 20 minutes, no end time lost |
| 17:47-17:52 | one code review and one design review over both clients; the lead's fixes; their re-check at 17:54 |

## Findings
1. **Reading the rules before the brief, and counting on real days before the rules, saved the rounds.** No must-fix in the code. The gate gave 72.8 to 76.7 percent against 73 to 76 in the design, with nothing tuned.
2. **Both client builders typed the new words by hand in the generated block**, the app in the wrong place. The rule that the lead commits those rows first existed, 250 lines below the brief template. The same kind of miss as finding 1 of retro 082.
3. The app could show the sentence at or under the limit. The lead's brief wrote out the cases of the ADR and dropped one. The server never sends that state, so nobody could meet it.
4. At large text the sentence and its neighbours ran together in the app: the sign-off had judged the space from code. The review saw it on the pictures.
5. The server's brief did not say that the app's strict fixture test stays red until the app part, so the reviewer called it a must-fix. The rule to name such a test exists.
6. The lead's own web test (`bb74adcb1`) went to its re-check without a log. It ran in the full check, and both cases go red without the Dutch half of the pattern.
7. Commit `7cc665a4d` says `test:` but also has 8 added lines of main code (the shared nearest rank). Its re-check read them and found them equal.
8. The design review looked at every picture and found an older fault that people meet: "Rusthartslag lager" where it is higher (#370, P1).
9. Two heredocs refused (a designer, the server's builder), not done another way.

## Decided and applied (the lead)
- `delegation.md`: the lead's commit with the word rows in both clients stands in the brief template beside the designer's sign-off, else the client brief is not sent. The older sentence further down went out.

Rejected: nothing. No rule for findings 3 to 7: one case each, or the rule exists. The design nit that no picture shows the sentence above a full chart is dropped: no line of the chart changed.

## Experiments
- **BF4** (yeses taken back because the question left out a fact, target 0): 0. Goes on until the owner has used the sentence: the first one of a day is right about half the time, and the report says so once more.
- **BG1** (minutes waiting for disk space or a simulator, at most 3): 0. First time met since the margin of 25 GiB, goes on once more.
- **BG3** (design musts about a state no picture showed before the first brief, target 0): 0, but one should of that kind (finding 4). Goes on once more, shoulds counted beside it.
- **BH1** (faults around a save found after the first review): no save here, not exercised.
- **BH2** (briefs that change a save or words without a table or sign-off, target 0): 0 of 2 for words, no save. Goes on until a deliverable with a save.
- **BH3** (lead fix commits with more than 10 added lines of main code, target 0): 0 of 3 (8, 2 and 10). Goes on once more.
- **BI1**, new: client builders' commits that change lines in the generated words block. Baseline 2 of 2, target 0.

## Not verified, with what closes it
- VoiceOver on a phone, the new sentence too: the owner listens in the next TestFlight build.
- The look in the iOS simulator: not done, no Swift, focus or keyboard changed.
- The `--profile app` stack was not started; no migration here, the nightly run builds the images.
- Still open from before: #365, #367, #368.
