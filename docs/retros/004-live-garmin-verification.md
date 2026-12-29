# Retro 004: Live verification of the Garmin sync (D5 to green)

- Date: 2026-11-19
- Lead: architect (opus)
- Short retro. The team-lead's notes and the lead's notes were folded together, with no specialist run.

## Facts
- We needed four live iterations, each with the user's real key, run by the team-lead:

  | # | Commit | Result | Next step |
  |---|---|---|---|
  | 1 | ffcb80d | 9/10 streams OK. DAILY_HEART_RATE failed: `startTimestampGMT` was a string. | D5 for that one field, plus a WARN shape log with no values. |
  | 2 | 3bf4cce | Failed on the sibling field `endTimestampGMT`. The shape log showed all four timestamps as strings. | D5 extended to all four timestamps (a4f2d51). |
  | 3 | a4f2d51 | Failed on null cells in `heartRateValues` (`[number\|null]`). | D6, two `nullable` ops; the outer one works around Kotlin StrictNullChecks (702efcb). |
  | 4 | 702efcb | **SUCCEEDED, 10/10 streams.** No "Cannot map" lines. The shape check found only known items. | Closed. |

- The real-API verification that had been open since Level 1 is **closed**.
- In the same rounds, three places were found where Garmin values could leak through exception messages. All three were fixed: the mapping error, the date-parse error, and the HTTP status body.

## What went wrong, and the rules now in the harness
1. **E5 failed.** A teammate lead is not woken by a background wait; the notification only arrives at its next turn. The team-lead had to nudge the lead three times about idling.
   - Now: the main session runs a 3-minute stall guard on `.claude/handbacks/`, which is the safety net. The lead still runs its own wait first. (`process/delegation.md`)
2. **Same-class issues were fixed one spot at a time.** The reviewer named one leak; there were three.
   - Now: any must-fix of a class (leak, injection, missing check) gets a repo-wide grep by both the fixer and the reviewer. (`process/delegation.md`)
3. **Nulls inside arrays were missed.** When I read the shape line I compared types only, and skipped `[number|null]`. That cost one live iteration.
   - The shape checker does flag null elements, but only for stored rows, and a failing stream stores none.
   - Rule: when reading a shape line, check every `|null` and every array element type, not only the field types. (Added to `garmin/spec-deviations.md` below.)
4. **One field per live run is expensive.** Iterations 1 and 2 could have been one, if a values-free shape log had existed before the first live run.
   - Now: the shape log ships with the client (ADR 0003 §2a). Any new stream gets its full shape on its first failure.
5. **A library quirk turned up through probing.** The default `StrictNullChecks` in Jackson 3.1.7 Kotlin decides nested-list nullability at the outer type argument.
   - Small scratch probes (since deleted) found the cause in minutes. Our values-free exception message no longer shows Jackson's own text, so a quick probe is the way to diagnose it. That trade-off is accepted.

## Experiments
| # | Result |
|---|---|
| E2'' (rulings on facts cite their source) | 0 rulings reversed in these iterations. Every patch decision cited the spec property or the shape line. **Keep.** |
| E4 (parallel background implementers) | Not tested. Carried to Level 2. |
| E5 | **Failed.** Replaced by the main session's stall guard (see 1). |

## Still open
- A visual browser check of the UI (connection card): to be done when the user next looks at it.
- How far back activity history goes, and Garmin's rate limits: no 429 was seen. Revisit if the backfill window is raised.
