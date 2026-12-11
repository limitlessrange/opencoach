# Retro 002: Entering the Garmin key in the UI (ADR 0002)

- Date: 2026-11-18
- Lead: architect (opus)
- Analysis: `agentic-specialist` (opus)

## Facts
- **Delivered:**
  - Key-file store: atomic write, file 0600, directory 0700. The environment variable takes precedence.
  - The key is checked with a token exchange before it is saved.
  - The key is write-only: no API response ever returns it.
  - New endpoints: `GET /api/garmin/connection`, `PUT` and `DELETE /api/garmin/key`.
  - A Host/Origin/JSON filter on all of `/api/**`.
  - V3 migration with connection metadata.
  - Docker key volume.
  - UI card covering all states, plus the proxy forwarding the `Origin` and `X-Forwarded-Host` headers.
- **Delegations:** 4, all in the foreground, and every brief named `Lead: architect`. Briefs were 330–560 words.
  - backend, sonnet, worktree
  - frontend, sonnet, worktree
  - reviewer, opus
  - fix pass, sonnet
- **Review:** 1 must fix and 4 should fix, all resolved in 40ee924. The must fix was a key leak: a key containing U+200B (zero-width space) made the JDK throw `IllegalArgumentException("invalid header value: ApiKey …")`, and that message was written to the ERROR log. The fix pass's mutation-checked tests and smoke scenario 3 re-verified it.
- **Verification (real):**
  - Backend (`--rerun-tasks`, 17/17 tasks executed): 88 + 52 + 157 = 297 tests. Frontend: 50 tests, plus lint, typecheck, build and `docker build`.
  - Full-stack smoke test with a WireMock container standing in for Garmin, through the Next.js proxy: 12/12 scenarios passed, including the file permissions, a restart, and 0 key strings in the logs.
  - Not verified: the UI in a browser, and the real Garmin API. (Real API: CLOSED 2026-11-19, see retro 004. The
    proxy and the connection card were used against real data by the team-lead; a visual browser check is still open.)
- **Incidents:**
  - The lead's own ADR commit silently dropped the ADR, because `*api-key*` in `.gitignore` matched the file name.
  - The lead briefly added `!docs/**`, which weakened the secret guard. The reviewer caught it and it was removed.
  - A smoke test ran into processes the lead didn't start: a `bootRun` on :8080, a `next dev` on :3000, and a shared Postgres container.
- **User corrections:** none.

## Experiments from retro 001
| # | Result | Decision |
|---|---|---|
| E1 hook-saved hand-backs | 5/5 spawns produced a saved file. Recoveries 0 (Level 1: ~9). Wrong-recipient pointers 0. `SubagentHandback` delivery still failed every time. | **Keep.** The control test is still open: the team-lead's `explorer-a1b7d2ac…` spawn exists, but whether it delivered has not been reported (see E1'). |
| E2 pointer briefs ≤ 600 words, first spawn sent alone | 0 rejections (Level 1: 4). The 5 "brief lacked" items came from the gitignore bug (2) and missing rulings (3), not from brief length. | **Keep.** Add rulings to the Contract line (E2'). |
| E3 mutation check per fix | "Test doesn't prove its claim" findings: 0 (Level 1: 4). Round-1 must fix: 1 (Level 1: 3). | **Keep. Graduated** to a permanent rule (already in the standards). No longer an experiment. |

## Findings and root causes
| # | What | Root cause |
|---|---|---|
| b1 | The ADR never reached the worktrees; the `!docs/**` fix weakened the secret guard; the README linked to the old ADR name. | Missing standard: worktrees see only committed files, and secret patterns in `.gitignore` weren't protected. |
| b2 | ADR-silent rulings were left to the implementers: state precedence, the order of the 409/400 checks, how much internal signatures may change, UI wording. | Brief: the Contract line didn't ask for rulings. |
| b3 | The smoke test hit processes and a shared Postgres the lead didn't start. A `down -v` would have deleted that Postgres volume. | Missing standard and tooling. |
| b4 | Project agent types aren't offered to a teammate lead, so the lead used `general-purpose` with "act as". The frontmatter `tools` then don't apply, and one implementer skipped its "Read first" list. | Tooling, with the practice undocumented. |
| b5 | The leak test passed with ASCII keys only, so it missed the exception path. | Missing standard. |
| b6 | Minor slowdowns: the worktree command guard refused compound commands, a KDoc containing `/api/**` opened a nested comment, stale test XML during mutation runs. | Tooling. Each was seen only once, so no change. |

## Proposals: all accepted and applied
| # | Change | File |
|---|---|---|
| P1 | Before spawning into worktrees, `git show --stat HEAD` must list every file the brief says to read. | `process/delegation.md` |
| P2 | Leak tests must include a key the HTTP client rejects (U+200B). Secret patterns in `.gitignore` get no `!` exceptions: rename the file instead. | `global/secrets.md` |
| P3 | The brief's Contract line includes rulings on edge cases the ADR leaves open, and how much internal change is allowed. | `process/delegation.md` |
| P4 | A teammate lead spawns `general-purpose` with "Act as `<agent>` … incl. Read first and Hand-back". After a read-only role, the lead checks that `git status` is unchanged. | `process/delegation.md` |
| P5a | Smoke-test preflight (`lsof` on :8080/:3000 and `docker compose ps`). Don't stop what you didn't start, tear down only your own services, and never `down -v`. | `process/verification.md` |
| P5b | `ask` permission for `docker compose … down -v/--volumes` and `docker volume rm`. This adds a prompt and weakens nothing. | `.claude/settings.json` |

Rejected: none.

Consistency check: CLAUDE.md is unchanged, because it already points to these standards. No new standards files, so `index.yml` is unchanged. `settings.json` is valid, and its deny list is unchanged.

## Experiments for the next deliverable
| # | Hypothesis | Measure | Rule |
|---|---|---|---|
| E1' | `SubagentHandback` delivery fails only when the spawner is a teammate. | The team-lead reports whether its control spawn delivered. Saved files stay at 100% and recoveries at 0. | If the team-lead's spawn also failed, drop the "teammate" wording in `delegation.md` and keep the file-first rule. |
| E2' | Putting rulings in the Contract line removes "brief lacked a ruling" items. | Count of ruling or signature-permission items under "brief lacked" (now 3), and ADR-silent choices under Open issues (now 8). | Keep if both drop. Revert if briefs grow past 600 words without that drop. |
| E4 | With the saved file as the delivery channel, independent worktree implementers can run in parallel in the background. | Wall time from first spawn to merge (now ~25 min of serial agent time). Recoveries and merge conflicts, target 0. | Go back to foreground if any hand-back is missing or a recovery is needed. Review stays in the foreground. |

## Addendum: E1' result (from the team-lead)
- **Confirmed:** `SubagentHandback` is teammate-specific. A spawn made by the main session delivered on its first attempt.
- Hand-backs from agents spawned by the architect (a teammate) went to the MAIN session, for example ad54bcb… and a6c8544…. They never reached the architect. When the tool reported "spawner no longer running", that was the relay failing; the reports weren't lost.
- **Decision:** keep the file-first rule (save hook + the lead reads `.claude/handbacks/`), plus `Lead: <name>` and a pointer sent by SendMessage to the lead's name. Main may receive copies of hand-backs from agents a teammate spawned. Main doesn't act on them; it relays one only if the saved file is missing.
- The team-lead reports the endless SubagentHandback retry loop to the Claude Code team.
