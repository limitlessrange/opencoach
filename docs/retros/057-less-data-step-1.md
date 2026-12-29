# Retro 057: ADR 0046 step 1, "safe without thinking" (BL-243 to BL-249)

Deliverable: ADR 0046 §1.1 to §1.7, built 2026-12-17/18 by one lead session, on main from `b2496544` (the ADR) to
`fda6b233` (BL-249). Analysis by `agentic-specialist`; this file records the facts, the findings and what was decided.

## Facts
- Order: ADR 0046 accepted -> BL-243/246/247 (ports on 127.0.0.1, read-only containers, honest `SECURITY.md`) -> BL-244
  encrypted backup (`deploy/backup.sh`, `tools/backup-test.sh`) -> BL-245 supply chain (pins, image scan, attestations,
  Dependabot) -> BL-248 the server without the owner's password (`backend/start.sh`) -> BL-249 the Veiligheid page.
- Dependabot #12/#13 tested on `ci/newer-actions` (green, `gradle/actions` held at v5: v6 asks to accept Gradle's terms,
  the owner's call); waiting for the owner's word on the push (auto mode refused it once).
- BL-249: architect ruling (opus) -> backend + web builders in parallel -> app builder -> web design review (2 must-fixes:
  lost settings gap; "Actie nodig" read like "In orde") -> the same look carried to the app from its PNG -> code reviews
  (opus: backend/web/deploy; sonnet: app) -> fixes -> full check #1 red (3 × `AppArchitectureTest`) -> ports -> #2 green
  -> main.
- Review rounds: opus must-fix in the lead's own `tools/backup-test.sh` case (the backup with the table renamed replaced
  the good one; every later restore check would have used it) and "design fix not shown to run"; should-fixes all fixed
  (backup read guarded, 5-minute-ahead rule in the ADR, login role OK tested on the real pool, 403 only on
  `ADMIN_REQUIRED` in the app, loading bands, a negative reach test). Re-check per fix commit: none by a reviewer for
  319af204, 16a3ff3d, 666e71a1, fda6b233; the full check ran on all of them.
- Machine: builders waited 27 and 36 min on another session's run; two runs started on a busy Mac because `|` and `;`
  swallowed exit 75.
- Usage since 2026-12-17: $70 eq, main $45 (64%), max main context 366k.

## Previous experiments (retro 056)
- AE2, AF2, AG1: not exercised again; parked in BL-263 (AE2, AG1) and BL-238 (AF2) and no longer carried.
- AG2 (the check sees jobs, not shells): met, closed.
- AH1 (one re-check rule): missed; kept, and the pack now lists the re-check per fix commit (retrospective.md).
- AI1 (cell list with reverts): not exercised on its subject (the page saves nothing); 2 tests that prove nothing
  (web: the no-admin row test passes without the gate; app: the ring has no test, seen only in the snapshot). Kept.
- AI2 (a lead's fix follows the agent file): closed; its gap for `tools/`, `deploy/`, `.github/` is now in delegation.md.
- Not verified in 056, closed: the first nightly publish (night 17 to 18): backend and frontend `success` at 461a6a88.

## Findings (root cause)
1. A new backend package never met the architecture guards: the brief put SQL in the service, the builder's run left
   `AppArchitectureTest` out (missing standard).
2. A `@Tag("scenario")` test was briefed as a plain one (missing standard).
3. Exit 75 swallowed by `|` and `;` (tooling; the rule named the wrong reason).
4. Parallel builders wrote the same scratch log name (missing standard).
5. Mutations batched, one after the final run (the agent files disagreed).
6. The lead's own test went to review unrun (discipline at 366k context, and a gap for lead-owned paths).
7. A design fix ran 3 test files without a log (the designer's file paraphrased the web builder's commands).
8. "Unknown to the client" vs the server's `UNKNOWN` mixed in the brief (brief paraphrased the ADR; no rule).
9. No fixture scenario for the new endpoint; the designer built a scratch copy (existing rule skipped).

## Decisions
Accepted and applied:
- P1 `backend-implementer.md`: `global/module-boundaries.md` always; `*ArchitectureTest` in every targeted run; scenario
  classes under `:app:scenarioTest`; ONE mutation per run before the final run (P5).
- P2 `reviewer.md`: `*ArchitectureTest` of a module with a new main class must have a result.
- P3, text only, `CLAUDE.md`: the check is never behind `|`, `;` or `&&`; the job starts in the next call. Rejected the
  `verify.sh --machine -- <cmd>` mode for now: every session uses that script; a change there needs its own test round.
- P4 `verification.md`: `<scratch>` is a folder per agent type.
- P5 `mobile-implementer.md`: ONE mutation per run.
- P6 `delegation.md`: lead-owned paths run their verification.md row before the review brief, which names the log.
- P7 `ui-ux-designer.md`: the web builder's Verification as written.
- P8 `frontend/api-layer.md`: an unknown enum value decodes to its own case, never to a server value.
- P9 `retrospective.md`: the pack lists the re-check per fix commit.
- P10: parked experiments, see above.
Rejected:
- AJ3 (brief lead-owned build work to a general-purpose builder): CLAUDE.md gives those files to the lead on purpose;
  the cost is better cut by a fresh session per deliverable, which retrospective.md already asks.

## Experiments
- AJ1: heavy runs started on a busy machine, from hand-backs and logs. Baseline 2; target 0.
- AJ2: full-check reds from a guard or scenario test no builder ran. Baseline 1 per deliverable (056, 057); target 0.

## Open
- BL-301, BL-302 (design should-fixes), BL-303 (app admin rows with the login off).
- Not verified: the app's `settings-security` route on a device (no xcodebuild; phones only for hotfixes) - closes with
  the next TestFlight build; `docker compose --profile app up` for BL-249 not run (the e2e and backup-test ran the image
  path) - closes with the owner's server after the next publish.
