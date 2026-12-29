# Retro 080: the short check and the evening reminder

Scope: the first half of #245, server, web and app, 2026-12-27 and 28. ADR 0035 §11, V74. Commits: `git log --oneline 64a45fa45..3c73331c8`.

## Facts
The owner's yes at 20:51, main at 00:20: **209 minutes** (#339: 412). About 106 $eq (#338 and #339: 172).

| Time | What |
|---|---|
| 20:54-21:20 | server and its review |
| 21:20-21:36 / 21:53 | web / app, beside each other |
| 21:36-22:31 | reviews and one fix round each (server, web, app) |
| 22:31-23:34 | app re-check, first look in the simulator, second app round; 50 minutes of it nothing could be compiled |
| 23:34-23:43 | last re-check, second look in the simulator |
| 23:43-00:19 | three full checks: one red in the backend, one red in the app, one green |

## Findings
1. **The lead's own open simulator session blocked the app builder for 50 minutes**, about 41 of them after the lead was done with it. The rule stood in two standards and the lead's notes said it too; reminders did not help. The builder's `--wait`
   rounds told nobody.
2. **Two red full checks, about 16 minutes.** Backend: the route's test list named a base class and its three subclasses never ran (an older day fixture without `askReminderAt`). App: the last run of the fix round used a chosen list of classes, and the
   rule about arrows was not in it. The first build had run everything.
3. **A lost yes was seen and accepted.** ADR §11.7 said that a page sends every switch with its quiet hours; the table reader, the server's review and its re-check called that covered or a known limit. The app's reviewer showed the order that loses a
   yes. The web had the same fault.
4. **Only the simulator showed that a hidden tab's page does not run on iOS.** Energie went on reading behind Vandaag, and a tap on the reminder opened no check. The tests called the store by hand and skipped the wiring that failed. Watching
   five minutes turned the guess into a cause.
5. A fix on a fix (`afterAdopts`) was replaced by one simple rule from the reviewer: no save sends the switch unless the person moved it.
6. The lead's own three runs after small fixes had no log on disk; the reviewer had to say so twice. The rule exists.

## Decided and applied (the lead)
- `tools/verify.sh`: a simulator session is named as such, and `--machine --wait` stops at once instead of waiting for it. With a case in `verify-test.sh`, green.
- `verification.md`: close the simulator the moment the look ends, before a builder gets a round (free within ten seconds, was "some minutes").
- `backend-implementer.md`: a base class in the route's list means every class that extends it.
- `reviewer.md`: an order that loses a yes or what a person entered is a finding, never a known limit.
- `ui-states.md`: a hidden tab on iOS does not run; every other place that writes a fact leaves it out unless the person moved it.
- ADR 0035 §11.7: the sentence of finding 3.
- #358: Vandaag probably has the fault of finding 4 too (read, not seen).

## Asked of the owner, not applied
The app's builder ends every round with all of the app's quick tests (about 2.5 minutes) instead of a chosen list. The owner's rule of 2026-12-06 says targeted tests, so it needs their yes. It would replace four exceptions in
`mobile-implementer.md` that each came from a red full check.

Rejected: letting builds start beside an open simulator (its memory was not measured, and what is heavy is the owner's rule).

## Experiments
- **BE1** (at most 270 minutes from yes to main, a reviewed server waits at most 10): 209 and 0. CLOSED, the way of working stays.
- **BE2** (at most 25 minutes of revert checks, at most 3 tests that cannot fail): about 9, and 3. Met; the rule stays. The count of tests that cannot fail goes on.
- **BE3** (at least 50 minutes both clients at once, at most 4 findings in both): 18, and 4. The web took 16 minutes in all, so 50 was out of reach. CLOSED: building side by side stays, the target in minutes goes.
- **BF1**: minutes a builder waits for a simulator session. Baseline 50, target at most 2.
- **BF2**: full checks red on a test class that existed before the round. Baseline 2 of 3, target 0.
- **BF3**: points a review called a known limit that later became a must. Baseline 1, target 0.

## Not verified, with what closes it
- A real reminder from the owner's server at 20:00: the first evening after the server runs this and someone said yes.
- VoiceOver after the reminder question goes: the owner listens in the next TestFlight build.
- The `--profile app` stack was not started for this deliverable; V74 ran in the Testcontainers tests, and the nightly run builds the images.
- #357, #358, #359. Of retro 079, untouched: #350, #354, #355, #356.

## Afterwards (2026-12-28, 09:40)
The owner took the short list back the next morning: the nine statements follow a method, and fewer questions is not better. The reminder stays (ADR 0035 §11.17). No server had run the short list yet.

- **What went wrong:** the design argued from a small count and from what is less work. It never said that three fixed sentences leave the method the nine come from, although
  ADR 0035 §1 names that basis. The lead knew the basis and did not put it in the question, so the owner said yes without that fact. None of the reviews could see it: they check the build against the design.
- **Applied:** `delegation.md`, a design that leaves a method says so in the question to the owner.
- **BF4**: yeses taken back because the question left out a fact the lead had. Baseline 1, target 0.
