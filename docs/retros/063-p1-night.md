# Retro 063: the P1 list in one night (#39 to #99)

Scope: all 61 issues labelled P1, from 2026-12-21 23:00 to 2026-12-22 about 11:00, by one lead session with its own agents
(owner: "Geef een andere agent de goal om p1 af te ronden vannacht"). Rulings in ADR 0048 (app and backend fixes), ADR 0049
(second step at login), ADR 0046 amended (#40, #41), `v5/p1-app-rulings.md`. What was built: `docs/next-levels.md`.

## Facts
- 57 issues were on main by 07:04 in two pushes, no revert; #47 (second step at login) followed as the last. #83 needs
  someone who listens with VoiceOver on a device. #40 and #41 delete stored data, so they are built and reviewed on their
  own branches and wait for the owner's yes.
- The owner raised the cap to four agents for this night only. Still one heavy job at a time.
- Eleven verify rounds went red: six on guard tests (three causes), two on the secret scan, three on tests that fail now and
  then (`DevicesTest`, `TodayNoteUiTest`, `NotificationSettings.test.tsx`; all three causes found and fixed).
- All builders together waited 812 minutes for the machine against 276 minutes of own Gradle; about 300 of those fell inside
  the lead's verify runs (about 117 minutes of clock). The worst hour was 06:00 to 07:00.
- Interruptions: laptop off 08:02 to 08:47; the owner's backend was down from about 03:00 (the nightly backup filled the
  disk) and was repaired on the owner's word. The lead had seen both runners offline at 07:05 and filed it as an owner item.

## Findings and decisions
1. **Guard tests not run.** SoftHyphenFitTest (four new words of #47 too wide at the largest text size), BatteryStoreTest, ReadEndpointQueriesTest, MultiUserMigrationTest and DropUserIdDefaultsMigrationTest
   were red on the merged tree: each builder ran a hand-picked list. **Accepted P1** (`backend-implementer.md`: the final run
   is all of core, the own classes and the guards that read every table, statement, route or class) **and P2**
   (`mobile-implementer.md`: all of shared). TextLayerLintTest only shows on a merged tree; the layout tests at 06:09 were
   the lead's own instruction not to repeat a hung run. No rule for those two.
2. **Rulings found in review.** One architect ruled five features from one brief of 940 words, and the first builder was
   briefed 11 minutes later. ADR 0046 and 0049 then got at least 8 commits that changed a ruling (lost codes, the front
   door inside a route, a group left behind in the export). The best review of the night judged the promise, not the code.
   **Accepted P3** (`test-levels.md` "Safety invariants" item 4, pointer in `delegation.md`): what is deleted, hidden, locked
   or kept is written as what must never happen, and the reviewer tries to break it before the first brief.
3. **Four agents.** Good while they wrote (23:00 to 01:00: 18 minutes waited in total), poor in fix rounds, where the third
   and fourth Gradle builder queued. The cap stays the owner's. Advice: count Gradle builders, not agents: at most two, plus
   one or two that need no Gradle (web, reviewer, designer, architect).
4. **Secret scan red twice** (01:07, 09:52) on made-up test secrets, after a wait for a free machine. **Accepted P5**
   (`delegation.md` "To main": the 10-second scan first) **and P4** (`tools/public-check.sh` printed the secret column; only
   `--redact` kept it unreadable; now file, rule and line).
5. **The server.** The runners and the owner's app share one disk; the public site answered 200 all along. **Accepted P10**
   (`delegation.md`: exit 3 also means "look whether the app there answers").
6. **Design.** Good news drawn as an error, a row that unfolds but looks like a door, gaps typed as spaces, a hint for
   something that is not on the screen. **Accepted P8** (`design-anti-patterns.md`) **and P9** (`ui-ux-designer.md`: say
   where the focus is). P8's line for `ui-states.md` ("only the page imports its css") was applied and taken out the same
   day: 95 components import their own css, so the rule was wrong (found by the guardrail retro, F-050).
7. **Waiting is noisy.** One wait command inside `verify.sh`: **P6 deferred to #287**, because it changes the script every
   push depends on and needs its own tests.
8. **The teammate setup** has not run since retro 010. **P7 deferred to #288**: it reverses a choice of retro 023.
9. 23 shell calls were denied, mostly empty heredocs and `sed -i` on `/dev/null`: a habit, no file changed. No rule. The lead
   also wrote one `cat >` to `/dev/null` that ran and changed nothing.
10. **Tests that fail now and then.** `DevicesTest` failed once in the night, was noted as a known flake and run again; hours
   later it stopped the push. All three had a plain cause (two answers on two threads; a swipe at the top that is also a pull
   to refresh; a focus event sent before the page listened) and showed only on a busy machine. `verification.md` already says so ("never re-run away"); the lead did not follow it. No new text.

## Experiments
- AM1 (shell writes that ran): none changed a file, seven builders. CLOSED; the rule stays.
- AM3 (review musts that are ruling gaps): exercised, at least 6. CLOSED, replaced by AO2.
- AN1 (session hygiene): no fair test, the owner asked for one session. CLOSED.
- AN2 (owner messages for a step the lead could do): 2, target 1. Kept, with P10.
- AN3 (tools code through a builder): not exercised. Kept once more, then retired.
- AO1 (P1, P2): verify rounds red on a class the guard set or `shared` holds, or on `SoftHyphenFitTest`. Baseline 4, target 0.
- AO2 (P3): ADR commits that change a ruling after the first build brief, for features that delete, hide or lock. Baseline at
  least 8 for five features, target at most 1 per feature.
- AO3: builder minutes waited per minute of own Gradle. Baseline 2.9 with four agents, target below 1 with two.

## Not verified
- #83: VoiceOver on a real device.
- #47 on a real device: the offer of iOS after a screenshot of the secret page, and the clipboard's time limit.
- The new final-run command of P1 was not timed as a whole.
- `docker compose --profile app up` smoke test: not run.
- CI: the first push of the night (a3d1bfac) is tested and published; the second push and #47 go out with the next nightly run.
