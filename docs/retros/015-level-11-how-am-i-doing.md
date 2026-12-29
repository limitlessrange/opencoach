# Retro 015: Level 11, "how am I doing?" central (2026-11-23)

## What happened
- User: "still can't find out how I'm doing today … attract the beginner and the advanced athlete … if functionality is
  missing, build it." Main ran: 3 researchers (apps, beginner/advanced layers, audit) → 3 competing concepts with mocks →
  critic panel (A wins, grafts from B and C) → design v3 + ADR 0014 in parallel → backend, web and app builders in
  parallel against the contract → independent backend review → S28 counts-only check on a copy of the real DB → merge.
- Verification on merged main: backend 1,462 tests (1 env-gated skip), web 1,089, app shared 157 (+ iOS simulator 157
  on the branch) and UI 4; V9 applied to the real DB; `/api/status` 200 in 0.13 s on real data; all web routes 200 on LAN.

## Keep
- Contract fixtures generated from the real stub backend and checked by BOTH clients found 3 real rule bugs (learning
  domain leading, SUPPORTS reasons in "because", null-state lead with a missing night) before merge.
- Counts-only real-data gate (S28) on a throwaway DB copy, deleted afterwards (container AND anonymous volume).
- Builders commit in logical steps; worktrees kept work safe through mid-task contract changes.

## Change
- Design doc and ADR were edited concurrently after builders started; codes crossed twice. Next time: freeze both
  (one owner commits) BEFORE spawning builders; later changes only via main, as one delta message.
- Scenario tables in an ADR must be checked against the rules on more than one weekday before they are "expected"
  values (T3, T7, T8 did not hold as written).
- A test that moves a Clock backwards hung a JVM (client `awaitTurn`); builders must not move test clocks backwards, and
  the client bug is a follow-up.
- Anonymous volumes from `docker run` survive `docker rm -f`; remove them explicitly when they hold real-data copies.
