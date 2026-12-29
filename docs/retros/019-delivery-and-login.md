# Retro 019: delivery pipeline (ADR 0017) and login (ADR 0018); ADR 0019 accepted

2026-11-24. One main session (T3 Code, opus) acting as lead; implementers on sonnet, reviewers and designer on opus.
Analysis by `agentic-specialist` from the retro pack (scratchpad, not committed).

## Facts
- **ADR 0017:** the design was built three times on user input. A self-hosted runner + `deploy.sh` was "a little bit
  much for a home server"; the user runs Dockwatch, so the final design publishes public ghcr images; no backup
  ("overkill"). Merged as PR #1.
- **ADR 0018:**
  - Built by three parallel implementers (backend 2170 lines, web ~900, app 3 rounds), each followed by an opus code
    review.
  - Web and app got a design review.
  - Rulings R1-R14 were all added after acceptance.
- **ADR 0019** (multi-user data) was accepted after its Garmin terms risk was put to the user. The CLAUDE.md
  "multi-user" line was rewritten.
- **Verification** on the merged tree 93af6a6, all tasks re-run:
  - backend 805/124/216/584 (1 old skip);
  - web 1239;
  - app 491+11.
- **Integration:**
  - The server compose ran with locally built images and auth on, called through the web proxy.
  - Simulator: no-auth server opens, server change leads to login, the Keychain token survives a relaunch, logout
    ends the server session, and the design round was checked on the simulator.
- **Incident:** before the test guard existed, an early `AuthStartupTest` run likely made one real Garmin token
  exchange with the user's key. `SpringApplicationBuilder.properties()` lost to application.yml.
- **Usage:**
  - main 64% $eq, max context 559k: one `update-config` skill call alone added ~96k;
  - reviewer 10%, designer 10%, mobile 8%, backend 6%, frontend 2%;
  - total $eq 80, 1 h cache 100%.

## Findings (root cause)
- **W1:** a real Garmin call from a test. The rule was text only (tooling). Fixed with the hosts-file guard and
  `TestIsolationTest`; standardised (P1).
- **W2:** `@ConditionalOnProperty("true")` made auth fail open with `enabled=1` (technology + missing standard; P2).
- **W3:** the web proxy dropped `Retry-After`. The ADR and brief named only Set-Cookie, and the tests stub above the
  proxy (P3). The XFF miss is the same class on the request side (R13).
- **W4:** ADR gaps surfaced only during implementation: 14 rulings, at least 6 of them gap fixes (E2).
- **W5:** cross-client copy drift, because X2 was not applied: 4 differences and 2 lead copy commits (E3).
- **W6:** the worktree isolation guard refused 13 compound or file-writing shell commands across implementers. The rule
  "Edit/Write only" lives in just one agent file (P4, user paste).
- **W7:** the app's login screens were first rendered in round 3. The snapshot harness had no auth states, and design
  review came after code review (P8, P9).
- **W8:** main's context. Acting as lead costs ~245k even in a fresh session, so session hygiene alone cannot meet X1
  (E1, P10, P11).
- **W9:** a known flaky test (`TodayView.test.tsx`) was called "unrelated" a second time (P6).
- **W10:** harness contradictions:
  - CLAUDE.md "Never push" vs the user allowing pushes;
  - migrations.md single-tenant vs ADR 0019 (P5 user paste, P7).
- **W11:** the delivery design was built before the user's server setup was known (P12).
- **W12:** integration false negative: a Secure cookie over plain HTTP (P13).
- **W13:** retro 018 "Not verified": the tab-bar bottom inset on long pushed screens was not measured in this
  deliverable's simulator pass. Still open; it closes at the next app deliverable that pushes a long screen.

## Decisions
| # | Proposal | Decision |
|---|---|---|
| P1 | test-levels.md: name the test guard; no `SpringApplicationBuilder.properties()` | accepted, applied |
| P1b | next-levels: per-user key dir joins the guard in ADR 0019 | accepted, applied (+ flaky test before the first brief) |
| P2 | secrets.md: security controls never behind `@ConditionalOnProperty` | accepted, applied |
| P3 | api-layer.md: the proxy passes back every header a client reads, tested at the proxy | accepted, applied |
| P4 | CLAUDE.md: Edit/Write only, one plain command per Bash call in a worktree | accepted; **user paste** (main's edits to CLAUDE.md were blocked by the permission classifier). mobile-implementer.md keeps and extends its own line until then |
| P5 | CLAUDE.md "Never": push/PR only when asked; never force-push | accepted; **user paste** |
| P5b | settings.json deny: `git push --delete`, `-d`, `--mirror` | accepted (tightens only); **user paste**, not applied by main |
| P6 | verification.md: never "unrelated"; repeat flake fixed before the next brief | accepted, applied |
| P7 | migrations.md: user_id + RLS | accepted, **modified**: "single-tenant until ADR 0019 is built", so the standard does not contradict the current code |
| P8 | mobile-implementer.md: snapshot per new screen/state, look at one PNG per state | accepted, applied |
| P9 | delegation.md: design review on the same commit as code review, one combined fix list | accepted, applied |
| P10 | delegation.md: every code change reviewed, the lead's own fixes too | accepted, applied; the lead's commits d11d880, cf50368, 93af6a6 and a2cd035 were sent to a reviewer |
| P11 | delegation.md: main never loads `update-config`; give the user a JSON snippet | accepted, applied |
| P12 | shape-spec: check what already runs on the target host | accepted, applied |
| P13 | verification.md: COOKIESECURE=false for plain-HTTP integration | accepted, applied |

Previous experiments:
- **X1:** revised into E1.
- **X2:** kept as E3 (never applied this time).
- **X3:** kept as standard practice. The designer drove the simulator, but main still read images; next time the
  R-behaviour checks go into the designer's tap-through brief.

## Experiments (for ADR 0019)
- **E1: a lead subagent instead of main as lead.**
  - Main spawns `general-purpose` (sonnet) "Act as backend-lead", which spawns implementers and reviewers itself and
    writes rulings to the ADR. Main keeps user decisions, the gap review and the final integration, and reads only the
    lead's hand-back file. If nested spawning fails, fall back and record why.
  - Target: main max context < 200k and ≤ 25% $eq; 0 lost nested hand-backs.
- **E2: ADR gap review before the first brief.**
  - An opus reviewer checks ADR 0019 plus the code it touches for undefined behaviour, examples that contradict the
    prose, every hop an identity, header or `user_id` crosses, and the test-isolation impact.
  - Target: ≤ 4 rulings after the first brief; ≤ 1 "ADR gap" must-fix; ≤ 1 fix round per implementer.
- **E3: words table.**
  - ADR 0019 gets a "Words" section (NL + EN); clients copy it verbatim; the lead greps for byte-identical strings
    before design review.
  - Target: 0 cross-client wording findings, 0 lead copy commits.
