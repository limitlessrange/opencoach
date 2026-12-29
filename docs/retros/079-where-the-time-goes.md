# Retro 079: where the time goes

Scope: #338 (four stress totals per fetch) and #339 (Energie asks about a moment that stands out), server, web and app, 2026-12-27. ADR 0005, ADR 0034 §20, V72 and V73. Commits: `git log --oneline 60909ebe3..72502fe7c`.
The owner's question, the same day: "Het duurt wel erg lang. [...] een retro om goed te bekijken waar de tijdswinst in kan zitten. Dit duurt nu bijna dagen voor mijn gevoel."

## Facts
One session, 09:45 to 17:28: 463 minutes, measured from git, the check logs and the start and end of every tool call. About 172 $eq.

| On the clock | Minutes |
|---|---|
| Building for the first time (server 65, web 28, app 102, #338 10) | 205 |
| Repairing, and tests the first round left out (web 50, app 60, server 10, the heart-rate dot out again 10) | 130 |
| Full checks and pushes (three rounds for the server alone, one at the end, one for #338) | 79 |
| Design and rules, 21 of them the designer waiting for the machine | 49 |

Lying across these:
- Seeing tests go red ("revert checks"): about 83 min, 193 of them. They made 6 weak tests stronger (order of requests 4, scroll 1, place 1) and found 2 that cannot be proven. No fault in the product.
- Pictures: about 39 min. Reviews: 38 min, of which about 12 on the clock; the rest ran beside a build. The owner's answers: half a minute on the clock.
- Heavy jobs filled about 35% of the day. In the web's 78 minutes no full check or app build ran, and the app waited.
- The app's full build, measured per task afterwards: 17 min 9 s, of which **10 min 32 s goes into linking two release frameworks**. No test uses them, and the TestFlight build links its own. The tests come after them, so a red run is only known after 15 to 16 minutes.
  Of the 58 kept runs 7 went red on a step (tests 6, compile 1), none on a release link. 19 runs were finished between 24 and 27 December: about 3 h 20 of linking.

Not measurable: writing tests against writing code, what the state table cost, the load from other sessions (one check of another session cost the designer 19 minutes).

## Findings
1. **The work stood in one line.** The rules said so: one builder after the other, web before app. The limit was never the Mac.
2. **Nobody built for 62 minutes while the server was checked** (12:03 to 13:05), 10 of them taking the dot out. The web's rules were read at 12:12 and its brief was ready at 12:14; the server's review was done. The push brought the owner nothing that day.
3. **A question got lost.** "Shall I leave the heart-rate dot out?" closed a long report and was repeated twice. The owner asked "Welke vraag?" and answered in 24 seconds. A check of 19 minutes was thrown away. The count that raised
   it needed only tables that existed before the server was built.
4. **A revert check per cell of the table, in both clients.** 69 lines in the web, 47 in one round of the app.
5. **The lead stood still** in foreground calls of 37, 21 and 43 minutes.
6. **Reviews are not where the time is.** They found the tap beside "Niets bijzonders" that saved nothing, one broken question that hid the whole day, a dot under another mark, and questions gone after a failed read. Fewer of them saves
   about 12 minutes.
7. The estimate of a better day: main at about 14:25 instead of 17:28, with the same reviews. It rests on one day; count on an hour of setbacks.

## Decided and applied (the lead)
- One push, after the last client; the clients' table and briefs are written while the server is built, and they start when its review is done, not after a full check (53 minutes with the next point).
- A count on data that exists comes before the build. A question to the owner stands alone, and no full check starts while the answer can change the code.
- Spawns in the background. One combined fix round per client after its last part (5 minutes). The look in the simulator once, on the finished app, before the push.
- Pictures go to the owner as soon as one client draws.
- Deleted: the trial with opus for client builders (BD2, never used: all client builders ran on sonnet and nobody wrote down why), and old evidence in `delegation.md`.

## Decided by the owner ("Ja, drie keer ja", 2026-12-27) and applied
1. Web and app built beside each other, plus one agent that only reads; pictures beside a build (about 86 minutes). One heavy job at a time stays. `CLAUDE.md`, `delegation.md`, `ux-lead.md`, `verify.sh` (a picture run no longer blocks a build).
2. Revert checks only where a fault loses, doubles or misplaces what somebody entered, or breaks consent, privacy or a guarantee, and for tests about place, scroll or waiting (about 30 minutes, 50 when web and app stay in line). The web's and the
   app's builder, the reviewer, `delegation.md`. The server's builder keeps its rule: 7 minutes here, and nearly all of it is about stored data.
3. The full check without the two release links. `verify.sh`, `verification.md`. Given up: a fault that only a release link has shows at the TestFlight build. Run once for real: green in 6 min 36 s
   (was 17 min 9 s), JVM and iOS tests both ran, 8,822 tests, none failed or skipped.

A reviewer read these changes: no must-fix; three of seven points taken over (which pictures count as light, what the reviewer asks per builder, a leftover "revert line"). Not taken over: a release link before each TestFlight build (its
archive links one anyway), and four about wording that other lines already settle.

Rejected: fewer reviews (finding 6); the web on main before the app (it needs the app's build too, and publishing is at night); shorter hand-backs for time (3 minutes at most). Not now: a smaller table of states (10 to 20 minutes, not measured; its
missing rows gave two musts here).

## Experiments
- BB1 (faults only iOS shows, after the review brief; target 0): 0 proven, 1 suspected (#354). CLOSED.
- BC1 (wrong words after the first client commit; 0 must, at most 1): 0. CLOSED, the rule stays.
- BC2 (gates green with their rule taken out; target 0): 3, all found by reviewers. Missed, goes on in BE2.
- BD1 (findings the second client repeats, musts about visits or reads; at most 1 and 1): 2 and 2, baseline 6 and 6. Just missed, goes on in BE3.
- BD2: not exercised. CLOSED, deleted.
- BD3 (points per fix brief at most 8, summaries per builder at most 1.5): about 24 and 1.6. Missed, CLOSED: one fix round per client replaces it.
- **BE1**: minutes from the owner's yes on a design to main, and minutes a reviewed server waits for a client builder. Baseline 412 and 62, target at most 270 (server, web and app) and at most 10.
- **BE2**: minutes of revert checks in the client builders, and tests that cannot fail found by a reviewer. Baseline 76 and 3, target at most 25 and at most 3. Back to the old rule when a fault in an answer or a consent reaches main
  that a revert check would have shown.
- **BE3**: minutes both clients are built at once, and findings that occur in both. Baseline 0 and 2, target at least 50 and at most 4, with no test failing from load.

## Reviews that were not done again
Every commit had the full check. Not read again by a reviewer: 8b3139a3b, 19bd2a3f7, 3d2c8847b, 25272b12d (web, after its review), 72502fe7c (the app's last round; walked through in the simulator), 6788c1c7f, 160a9f948, 409395c80 and afa52ab81
(server round, small or a pure removal).

## Not verified
#354 (VoiceOver on a phone), #355, #356 (among them: undo after an answer, not tried in the simulator), and retro 078's #350, untouched.
