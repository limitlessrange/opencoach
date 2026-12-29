# Retro 003: Generated Garmin DTOs (ADR 0003)

- Date: 2026-11-19
- Lead: architect (opus)
- Analysis: `agentic-specialist` (opus)

The team-lead called this "retro 002", but that number was already taken by the key-via-UI retro, so this is 003.

## Facts
- **Trigger:** the first live sync with the user's real key ended PARTIAL. Four streams failed to map. Two of the
  stored errors were `ConnectDate` from a string and "Expected a JSON array" for fitness age. The other two failures
  were null arrays/maps reported by the team-lead.
- **User principle:**
  - trust the spec and generate the DTOs;
  - fix only deviations that have been observed, minimally, and record them.
- **Built:**
  - openapi-generator 7.27.0, Kotlin models only, generated into `build/`. Handwritten DTOs deleted.
  - Deviations D1–D4 are applied at generation time: an RFC 6902 patch plus a single `typeMappings` entry. They are
    listed in `garmin/spec-deviations.md`.
  - Generator naming workaround: the spec's `UUID` schema is renamed to `ConnectUuid`.
  - Contract tests use exact JSON pointers. Each one proves its deviation fixture fails against the upstream spec and
    passes against the effective spec.
  - `tools/garmin-shape-check.sh` checks stored real data against the spec.
- **Evidence the lead gathered before writing the ADR:** a shape check of all stored raw payloads (paths and counts
  only; the export was deleted). It found D1, date-times without an offset in 30+ fields, and D2, sleep timestamps as
  epoch milliseconds in 180 of 180 rows. Either one would have broken SLEEP and other working streams as soon as the
  DTOs were generated.
- **After the change:** the same check against the effective spec shows only fields not in the spec, which are
  ignored, and Body Battery number cells, which are typed `Any` and covered by a test.
- **Delegations** (hand-backs came back as files, 0 recoveries):
  - implementer, 3 passes (sonnet);
  - reviewer (opus): 1 must fix, a D3 test that passed for the wrong reason;
  - specialist (opus).
- **Verification:** `./gradlew clean build --rerun-tasks`, 22/22 tasks executed, 310 tests passed (garmin-client 97,
  core 52, app 161). The reviewer also built from a clean scratch copy. **Not verified:** the live sync with the
  generated DTOs. The team-lead runs it after delivery. That is the closing event for the four original failures.

## Why Level 1 had handwritten DTOs, and what should have caught the problem
- ADR 0001 §2 and the lead's L1 brief chose "typed DTO with only the fields we use", for a small surface and to avoid
  a generator/Jackson 3 risk.
- That choice didn't cause the breakage. Both L1 bugs followed the spec. Generated DTOs would have failed on even
  more streams (D1, D2).
- What was missing was any test of the assumption "spec = reality":
  1. **Circular evidence.** `FixtureContractTest` checks fixtures written from the same spec, so it proves spec
     conformance, not reality. `testing/garmin-fixtures.md` even said "realistic values".
  2. **A known risk with no trigger.** `docs/next-levels.md` and retro 002 listed "real API not verified" with no event
     that would close it. ADR 0002 (key via UI) made real data possible, but nothing tied the check to it.
  3. **No standing real-data check.** The checker that caught D1 and D2 was ad hoc and thrown away.

## Other findings
- **Lead issued wrong rulings.** The lead ruled D5 ("SummarizedActivityDTO.activityUUID string is a deviation") and
  "use `modelNameMappings`" without opening the property in the spec. Upstream already says `string(uuid)`, and the
  mapping can't separate the two uses. Both rulings came from a grep of the lossy `personal-api-schemas.txt`. The
  implementer refuted them, at the cost of several generator runs.
- **Lead went idle twice** while hand-backs were already saved as files. A teammate lead gets no completion wake-up,
  and the poll rule written mid-deliverable can't cover a 27-minute run.
- **Hand-back history lost on resume.** `save-handback.sh` overwrote the file when the same agent was resumed.
- **Reviewer nit left unresolved:** a sentence inserted mid-bullet in `backend-implementer.md`.

## Experiments from retro 002
| # | Result | Decision |
|---|---|---|
| E2' rulings in the Contract line | "Brief lacked" items stayed at 3. ADR-silent choices went 8 → 5. Two rulings were **wrong**, and wrong rulings cost more than missing ones. | Changed into E2'' (P1): rulings on facts must cite the spec line read or the command run. |
| E4 parallel background implementers | Not tested (single implementer). | Carried forward. |

## Proposals (all accepted and applied)
| # | Change | Where |
|---|---|---|
| P1 | Rulings on facts, in briefs and in resume messages, cite the spec line read or the command run, or are phrased as "verify X; if so do Y, else report". | `process/delegation.md` |
| P2 | Mark the lookup file as names only (`$refs` show as `?`), with types taken from the JSON spec; fix its stale header. | `CLAUDE.md`, `docs/garmin/personal-api-schemas.txt` |
| P3 | No idle waiting. After a foreground spawn returns, read its hand-back file immediately. For resumed or background agents, `touch .req-<id>` and run a `run_in_background` wait that wakes the lead when the hand-back file is newer. | `process/delegation.md` |
| P4 | Each "Not verified" item names the event that will close it. The next retro checks the items whose event has happened. | `process/retrospective.md` |
| P5 | A "Garmin real data" verification row: run `tools/garmin-shape-check.sh` after each live sync and after any spec, patch or endpoint change. Fixtures use synthesized values and are checked against the effective spec. | `process/verification.md`, `testing/garmin-fixtures.md`, `tools/` |
| P5b | Fix the mid-bullet sentence in the reviewer nit. | `.claude/agents/backend-implementer.md` |
| P6 | The save hook keeps the previous hand-back as `<name>.<ts>.prev.md` when an agent is resumed. | `.claude/hooks/save-handback.sh` |

Lead decision, accepted: the shape checker stays in the repo (`tools/garmin-shape-check.sh` plus `tools/garmin_shape_check.py`), rather than being rebuilt each time.

Rejected: none. Not changed: late pointer messages (the hand-back file is the source of truth) and settings.

## Not verified, and the event that closes each item
- **Generated DTOs on live data. CLOSED 2026-11-19** (retro 004): 702efcb SUCCEEDED, 10/10 streams.
  Originally: closes after the team-lead's next live sync, followed by `tools/garmin-shape-check.sh`.
  Expected outcome: the four original failures are gone, and any new deviation shows up as a PARTIAL run naming its
  field.
- **The UI in a browser.** Closes at the team-lead/user's next look at the connection card.

## Experiments for the next deliverable
| # | Hypothesis | Measure | Rule |
|---|---|---|---|
| E2'' | Rulings on facts that cite their source stop wrong rulings. | Rulings an implementer has to reverse (now 2); "brief lacked" items (now 3). | Keep if reversals are 0 and "brief lacked" items are 3 or fewer. |
| E5 | The exit of a background wait reliably wakes a teammate lead. | Number of "you've been idle" prompts (now 2, target 0); time from the hand-back file's timestamp to the lead's next action. | If the lead isn't woken, or a permission prompt blocks the wait, ask main to relay a ping. |
| E4 | Parallel background worktree implementers save wall time, now that P3 gives a wake-up path. | Wall time; recoveries and merge conflicts (target 0). | Go back to foreground if any hand-back is missing. |

## Addendum: D5 follow-up (2026-11-19)
- The live run on ffcb80d had 9/10 streams OK. A new deviation, D5 (`DailyHeartRateDTO.startTimestampGMT` returned as
  a string), was registered for that one field only. A stream that never succeeds stores no raw data, so the shape
  check couldn't see it; a values-free WARN shape log on mapping failure closes that gap (ADR 0003 §2a).
- The reviewer found that the exception still carried Jackson's value-quoting message into `last_error`. The same
  class of leak was in 2 more places (the date-parse wrapper and the HttpStatus body). One was found by the
  implementer and left alone because it was outside the brief; the other was found by the lead's grep. All 3 are
  fixed with sentinel tests and mutation checks (3bf4cce). New rule: a must-fix of a class gets a repo-wide grep.
- **E5 failed.** The exit of the `run_in_background` wait did not wake the teammate lead. Its notification arrived
  only at the lead's next turn, after the team-lead's "you're idle" prompt (the 3rd such prompt). The rule is
  replaced: wait in the foreground with bounded loops, and never end the turn while a hand-back is outstanding.
- Follow-up: the main session now runs a 3-minute hand-back stall guard that nudges an idle teammate lead. That is
  the wake-up mechanism now (it replaces E5). Recorded in `process/delegation.md`.
