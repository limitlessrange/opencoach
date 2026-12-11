# Retro 008: Level 4, What works for you + morning check-in

- Date: 2026-11-20
- Scope: ADR 0008 (rulings I1-I15), spec `agent-os/specs/2026-11-20-1300-what-works-for-you/`
- Team: architect (opus), backend-lead (sonnet), frontend-lead (sonnet); fresh per deliverable (E11)
- Range: 4a0f2f6 (ADR) .. this commit. Code merges: 536b768 (backend), bdd80ff (frontend), f2b91d3 (final-review
  fix round). About 70 files, 7k insertions; done about 1 h after the ADR.

## Facts
- Verification (architect, detached worktree at the merge SHA):
  - backend `./gradlew build --rerun-tasks` at f2b91d3: 814 tests (core 260, client 105, app 300, stub 149),
    0 failures, 28/28 tasks executed;
  - frontend at bdd80ff: lint, typecheck, 26 files / 601 tests, build; load 2.09 on 12 cores.
- Stub :13001 (fresh volume):
  - all 4 card kinds OK (incl. RECOVERY `MORNING_2` and `NOT_WITHIN_2`), `TYPE:hiking` NOT_ENOUGH_DATA (3 of 5);
  - today's walk renders both mornings `NOT_YET` (closes the retro 007 "Not verified" item);
  - check-in PUT 200 (duplicates collapsed, enum order), 400 `INVALID_CHECKIN`, 403 without an allowed Origin;
  - `/` and `/insights` at 360/1440/3440 light+dark: exit 0, nothing overflowing.
- Reviews:
  - module reviews: 5 backend, 1 frontend, plus 2 designer passes;
  - final review: opus on core (1 must-fix I11, 4 should-fixes, all fixed or deferred with reasons) and sonnet on
    app/stub/frontend (0 must, 0 should).
- Not verified:
  - `docker compose --profile app` smoke: blocked by rule, because the user's :8080/:3000 were running. The stub
    stack stood in.
  - Real-data `/insights` with V6 applied. Closing event: main restarts the user's backend.

## Findings
1. **I11 must-fix** (RECOVERY could say "back to normal" from a missing morning-2 value).
   - Root cause: ADR 0008 did not name which metrics `recoveredBy` checks.
   - It slipped through twice: the 1,080-line core diff got a sonnet reviewer despite the > 400-line rule, and the
     lead accepted the edge as a should-fix.
2. **I12**: the ADR example showed `sessions[].startTimeLocal` non-null, but the column is nullable. This is an
   ADR-side nullability gap, upstream of the E14 rule.
3. **Frontend must-fix**: `lib/insights.ts` recomputed CLEAR and picked its own recovery metric. The brief did not say
   "render what the backend derived".
4. **Two concurrent stub stacks clashed on ports.** backend-lead's smoke hit frontend-lead's stack and wrote one
   synthetic check-in into it.
5. **Merge checklist step 1 ran too early** (frontend): I10 landed between the check and the merge. No impact.
6. **Lead→architect SendMessage never reached the architect during the level.** Hand-offs and one question
   (PUT/agreement → I14) arrived only as files. Delivery timing during foreground loops is unknown → E15.
7. **Tooling**:
   - `usage-report.py --since` without an offset crashed (fixed);
   - `screenshot.mjs` gives no culprit for text overflowing a table cell (deferred);
   - `next dev` loads no data in headless Chrome;
   - the `docker-compose.yml` header listed stale stub ports (fixed).
8. **Went well**:
   - contract-first parallel work: 3 backend implementers in one message, the API layer merged before the UI
     branches, 0 conflicts, 0 follow-up merges;
   - every hand-off quotes `rev-parse` at the merge SHA;
   - 0 stalls, 0 nudges;
   - every ADR null branch has a fixture and a test;
   - the opus final review caught I11 from the ADR alone.

## Experiments (retro 007)
| # | Result | Decision |
|---|---|---|
| E9 leads on sonnet | 1 must-fix traced to a lead (I11, shared with the ADR gap); the merge checklist was complete except a step-1 timing slip; leads cost $3 each | **Graduated**, tightened by P5/P6 |
| E12 merge checklist | 0 follow-up merges; 3/3 merges quote `rev-parse`; no ack wait > 10 min | **Graduated** (+ P5) |
| E13 foreground waits | 0 stalls, 0 needless nudges | **Graduated** |
| E14 nullability rule | 0 nullability/enum must-fixes; 100% null branches have fixtures | **Graduated**; the ADR-side gap moves to rest-api.md (P2) |

## Proposals (agentic-specialist) and decisions
| # | Change | Decision |
|---|---|---|
| P1 | api-layer.md: the UI renders backend-derived values and never re-derives a backend rule | Accepted |
| P2 | rest-api.md: each endpoint's contract lives in its ADR (ADR 0001 §6 = Level 1 only); derived fields name their inputs and sample rule; nullable-column fields are null in an example or have a stated fallback | Accepted (also retires the "ADR 0001 §6 stops at level 1" deferral) |
| P3 | reviewer.md: an output that can claim what the data does not show is a must-fix, even where the ADR is silent | Accepted |
| P4 | verification.md: one compose project and fixed port set per role for concurrent stacks, `lsof` first; docker-compose.yml header ports | Accepted |
| P5 | delegation.md: re-run the step-1 `git log` as the last command before `git merge` | Accepted |
| P6 | delegation.md: "> 400 changed lines incl. tests (`git diff --shortstat`)" → opus reviewer | Accepted |
| P7 | usage-report.py: a naive `--since` = local time | Accepted (verified: runs) |
| P8 | screenshot.mjs: walk text nodes when the overflow list is empty | Deferred to next-levels: the exit code is already right; untested sketch |
| P9 | verification.md: screenshots on the stub or `next build && next start`, never `next dev`; never pipe the command | Accepted |
| P10 | design-anti-patterns.md: the designer's 3 entries (opacity-dimmed items, mood faces/stars, "AI insight" framing) | Accepted |
| P11 | index.yml: "seven-part brief template" | Accepted |
| P12 | direction.md "binding rules" index | Rejected: no measured cost behind it |

## New experiments (Level 5)
| # | Hypothesis | Check | Rule |
|---|---|---|---|
| E15 | Lead→architect files (hand-off, `-merging.md`, `-Q<n>.md`, plus a one-line SendMessage pointer) are not lost while the architect waits in foreground loops | Lead questions that first surface in a final hand-off: 0. Q/ack file mtime → ruling commit ≤ 10 min. Missed "hold merge": 0 | Revert to SendMessage-only if files add a stall |
| E16 | P1+P2+P3 remove the contract-semantics must-fix class | Must-fixes where the ADR omits a derived field's inputs or a nullable fallback, or where the frontend re-derives a backend rule: 0. Should-fixes upgraded to must-fix at final review: 0 | |
| E17 | Per-role compose projects and ports remove cross-stack hits | Hits on a stack the agent did not start: 0. `lsof` quoted in every lead smoke section: 100% | |

## Usage (`tools/usage-report.py --since 2026-11-20T12:00`, at retro close)
Total $47eq (target ≤ $110), opus 50% (≤ 62%). The pack was measured at $44eq, opus 46%, before the retro itself.

| Measure | Result | Target |
|---|---|---|
| main share / context | 8% / 131k | ≤ 20% / ≤ 200k |
| max teammate context | 188k (backend-lead) | ≤ 200k |
| idle re-writes | 0 M | ≤ 2 M |
| PNGs read by main, architect or leads | 0 (designer: 8) | ≤ 3 |
| lead stalls needing a nudge | 0 | 0 |

Per role at the pack:

| Role | Model | $eq | Share |
|---|---|---|---|
| backend-implementer | sonnet | 9 | 21% |
| architect | opus | 6 | 14% |
| ui-ux-designer | opus | 6 | 13% |
| reviewer | opus | 5 | 11% |
| frontend-implementer | sonnet | 4 | 10% |
| main | opus | 4 | 8% |
| reviewer | sonnet | 4 | 8% |
| backend-lead | sonnet | 3 | 8% |
| frontend-lead | sonnet | 3 | 7% |

**Level 5 targets:** ≤ $110eq for comparable scope; opus ≤ 55%; max teammate context ≤ 200k (watch backend-lead).

## Note for the architect
The ADR author's checklist is now in rest-api.md (P2). When copying a field from an earlier ADR, copy its
nullability too (I12 came from ADR 0007's nullable `startTimeLocal`).

## Addendum (main)

- The user's `:app:bootRun` backend was killed twice (~13:40, ~13:45) during lead cleanup, most likely by `./gradlew --stop` stopping the shared daemon. Main now runs the user's backend as `java -jar` from a copied jar. Rule added to `agent-os/standards/process/verification.md`.
