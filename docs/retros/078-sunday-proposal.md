# Retro 078: help with planning, the question and the Sunday proposal

Scope: #246 (design), #332 (step 1), #333 (step 2), 2026-12-26 afternoon to 2026-12-27, server, web and app. ADR 0051, V70 and V71. What was built: `docs/next-levels.md` "Help with planning".
Commits: `git log --oneline 4c3536a5f..d4cb0f108` (the Energie commits #336 in between are retro 077's).

## Facts
- About 330 $eq: the app's builders 106, the lead 43 (3 summaries), the reviewers 41, the web's builders 57, the server's 44, the rest 39. 30 summaries in 7 builders.
- Three reads of the ADR before the build, 17 review rounds on code, 6 of the design. No corrections by the owner.
- Opus builders against the rule of `delegation.md`: step 2's server and web and the last app rounds, chosen by the lead without writing down why. Now on trial, see P4.

## Findings and decisions
1. **A finished review lay 41 minutes while the app was built with the same faults.** The lead had started the app builder and the web's review in one turn, both in the foreground. Five of the web's findings came back in the app's
   review. In step 2 the findings went to the running builder at once, and none came back. **Accepted P1** (`delegation.md`).
2. **Nobody had written down what counts as a visit.** Two reviewers had to work it out from the Swift shell; the first app version guessed "a front read has landed" from a counter. Five musts. **Accepted P2** (`ui-states.md`).
3. **What the builder itself called unfinished went to review.** Four findings of the app's first round stood in its hand-back. And step 1 went to main without a look on iOS, although all four hand-backs said so. **Accepted P3** (`delegation.md`).
4. **The app's message cost 59.5 $eq, the web's 33.5, for the same table.** One case, not a clean comparison: the web had the app's findings, the last builder had a reviewed example. **Accepted P4 as a trial** (`delegation.md`, BD2).
5. **The full check was red after 24 minutes on a list.** `FocusRuleTest` names every place that may take the focus; the new card was not in it, and the class stood in nobody's run. The code was right. **Accepted P6, the lead's own** (`mobile-implementer.md`,
   the fast gates).
6. **Disk and memory.** The full check waited for 15 GiB. What took the room was the lead's own: 3 GB of old pictures and four idle build processes of 9.4 GB, mostly in swap. **P5 (a shorter idle time) goes to #349**: build inputs, so with the next full check.
7. The limit of 8 points per fix brief was not kept (up to 29 points in one round; "the context compaction lost the review's finding numbers"). The rule exists, no new text; measured by BD3.
8. What worked: the reads before the build found that "Niet deze week" could throw away a plan already taken; the brief that allowed a rewrite in the shape of the reviewed web hook solved three musts in one round.

Rejected: one client first, then the other (puts a whole build and review in line; P1 is cheaper), a map of visits in every brief (P2 holds it once), "before pictures first" (the rule stands already).

## Experiments
- BB1 (faults only iOS shows, found after the review brief; target 0): missed, 3, all found by reading the shell. The two walks found none, but came after the reviews. Goes on; counts also whether the walk came before.
- BB3 (places with the same cause found after its fix commit; 0 with, at most 5 without a walking test): 0 and about 6. CLOSED, the rule stays; BD1 fits orders in time better.
- P4 of retro 076 (minutes lost to a frozen simulator; at most 5): 0 in two walks. CLOSED, the rule stays.
- BC1 (words found wrong after the first client commit; 0 must, at most 1): 2 musts and about 6 shoulds, plus #348. No test of the rule: it landed after both clients were built. Goes on.
- BC2 (gates green with their rule taken out; target 0): 1. Goes on, for the same reason.
- **BD1** (P1, P2): findings in the second client's first review that the first one's review already had, and musts about visits or reads. Baseline 6 and 6, target at most 1 and at most 1.
- **BD2** (P4): $eq and musts up to the clean review of a client component with racing reads. Baseline 59.5 and 13, target at most 40 and at most 3. Missed twice = back to sonnet.
- **BD3** (7): points per fix brief, later messages included, and summaries per builder. Baseline 29 and 4.3, target at most 8 and at most 1.5.

## The full check
First run red on `FocusRuleTest` (finding 5), all other areas green. Green on d4cb0f108: backend 6,615 tests (2 skipped, the measuring aid `StatusDistributionCheck`), the app 8,531 (JVM and iOS), none failed; the web's own tests, lint and build.

## In the simulator
Both steps in an iPhone 17 simulator (iOS 27.3) against a real server with made-up data: the question on Vandaag (seen, no, change, yes) and in the setup; the Sunday message (take, undo, not this week, look again, in Week, never again, put
back), light, and dark with the largest text. The database was right after every tap. One contradiction in words: #348.

## Not verified
All in #350: VoiceOver by ear, ⌘R and focus on an iPad with a keyboard, the Monday run in a running server, app 0.2.0 against the new server, `.env.example`.
