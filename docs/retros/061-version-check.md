# Retro 061: the version check, BL-005 (2026-12-20)

Scope: ADR 0044 §4, the server's version and api level in `GET /api/auth/session` and the app's "Werk je server bij" screen
below its minimum (now api 0, so nobody is turned away yet). On main 28eb05fe. Branch `feat/server-version`.

## Facts
- Lead ruling in ADR 0044 §4 first (998d5c5e), then backend (green the first time, 3 min) and app (9.5 min), code review (opus,
  a REST contract) and design review in parallel, rulings, one fix round, one re-check (all fixed, nothing broken).
- The fix round took about 30 h of wall clock: the Mac slept and was loaded up to 26 on 12 cores; a background snapshot run
  was killed by its time limit while asleep.
- The full check was refused once on battery (exit 75, right after `--machine` had said "free" with a battery warning); on
  power: public 10 s, words 37 s, web 58 s, backend 6m16, app 15m35, all green for 28eb05fe, pushed.
- Usage since the start: $eq 22 (mobile builder 46 %, lead 40 %, reviewers 9 %, designer 4 %, backend builder 2 %).
- BL-314 was numbered by this branch and by another session at the same time; the other renumbered its row to BL-317.

## Findings and decisions
1. Two builders wrote with a heredoc despite the CLAUDE.md "Never" line (one created `ServerApi.kt` that way and rewrote it
   with Write; one ran an empty `cat > /dev/null <<EOF`). The text rule has failed in seven retros; `sed -i` stopped once it
   became a deny rule (retro 020). Proposal P1: deny `Bash(cat >*)`, `Bash(cat <<*)`, `Bash(tee *)` in
   `.claude/settings.json`. **Accepted by the owner (2026-12-20) and applied in 3e6de110; a harmless `tee` was refused right after.**
2. The lead ruled in-app Safari for the update link from the design review, whose author had said "I did not trace it". The
   iOS shell's pre-login route drops `safari` routes and `github.com` is not one of its hosts; the point could not be built,
   the lead re-ruled to the system browser (BL-316). Root cause: the existing "cites the gate that makes it reachable" clause
   only spoke of a caller's condition. **Accepted P3**: `delegation.md` Contract now says "sends, shows or opens", names the
   route that handles it, and asks an "every caller" list to come from a grep run now.
3. Two code-review musts were gaps in the ruling: it said "every session check" but listed four of five (the demo button
   logged in before the check), and it was silent on an invalid address (the screen then said "cannot reach" about a server
   that had answered). The builder had raised both; the lead had leaned to accept them without ruling. Covered by P3 (the
   grep for "every"); the invalid-address case falls under the existing Acceptance line on failure modes.
4. `verify.sh --machine` said "free" on battery while `--wait` refuses on battery (75). Retro 053 chose a warning; this is the
   second long sleep. **Accepted P2**: `--machine` refuses on battery with 75, so the CLAUDE.md wait loop waits and then hands
   back; `verify-test.sh` case changed and run: every case as expected.
5. The AuthState `when` on iOS lives in mobile-ui's iosMain; the agent file named only the shared compile. **Accepted P4**:
   `mobile-implementer.md` names both iOS compiles when `iosMain` or a sealed type changes.
6. The id clash (BL-314/BL-317) came from two sessions numbering at the same time; BL-313 would not catch it. No rule: the
   renumber cost one commit.

## Experiments
- AJ1 (heavy runs on a busy machine): 0. Met. Kept one more deliverable (two builders only); starts on battery count in AM2.
- AK1 (summaries in the lead's session): 0 during the deliverable. Met. CLOSED; the rule stays.
- AK2 (read counts after the first hand-back): not exercised in 060 or 061. RETIRED.
- AL1 (cells added after the first brief): not exercised (nothing saves). Kept.
- AL2 (fixture asks / lines without a picture): 0 and 0, met with one UI builder. Kept one more time.
- AL3 (spawns on a lagging branch / renumbered rows): 1 renumber, missed; its cause is not what BL-313 catches. Kept until BL-313.
- AM1 (after P1, if the owner accepts it): heredoc, `cat >` or `tee` writes that ran, from hand-backs and the lead's calls.
  Baseline 2, target 0 (refused attempts counted apart).
- AM2 (after P2): runs killed or stalled by sleep, and `--wait` refused right after a `--machine` "free". Baseline 1 and 1,
  target 0 and 0.
- AM3 (after P3): review musts that are ruling gaps (an unlisted caller or path) plus re-rulings because a route cannot do
  what was ruled. Baseline 2 + 1, target at most 1.

## Not verified
- `docker compose --profile app up` smoke test: not run.
- The update screen on a device: not reachable while the minimum is 0; closes when the minimum is first raised (after BL-314).
- "Never the build sha" in `server.version`: by reading `AuthController.kt`, not by a test (tests set no build sha).
- The link's accessibility role: not asserted (tests click by offset); with BL-316.
