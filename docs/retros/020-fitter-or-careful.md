# Retro 020: Fitter or careful (ADR 0020, 2026-11-24)

## What happened
- Roadmap Later 2, approved "I like it. Go"; fresh session (X1). One lead (main), no teammates.
- Shaping spike with consent (live DB, read-only, counts only, rolled back). All 28 strength sessions carry a Garmin
  load, so no load is derived from sets. Fitness age has 5 rows (SNAPSHOT stream), so it is context only. 4 preference
  questions came after the spike; 0 reversals after "Go".
- Foundation 9eb3ef9 + designer words/placement (D27–D32, 1fe1a82). Backend 61064d4/52041e0, reviewed (opus, 0
  must-fix) → W9–W14 → 33671db. The clients started only after the backend fixtures were green (retro 018 P1).
- Real-data check on a pg_restore copy: WATCH 10/19 judgeable weeks. 5 rule variants were counted; the user chose
  "load + a body sign" (W15: WATCH 6/19) and kept FITTER at 2 signs. Backend eaeefba; 1 fixture re-copy per client.
- Web 0f15c74/42d7826/129db6b/90d4c10; app 4e80326/81133b4/46f3938. Reviews (opus): web 0 must-fix (vacuous VO2-tail
  test, parity filter, skipIf, back link → W16); app 1 must-fix (receipt counted WEEK_CAREFUL → W17). Designer +
  simulator (X3): web fixes b3c9ddf/0e88b3f, W18. The iPad "not tappable" MUST was an agent-device landscape tap
  offset. The designer's own viewport breakpoint was replaced by content-width thresholds 940/640 on both clients.
- Final verification on the branch tip: backend core 882, garmin-client 124, stub 227, app 518 (+2 env-gated skips);
  web 1282 + lint/typecheck/build; mobile shared 241+240, ui 13+3, snapshots 9 (46f3938); xcodebuild OK (designer).
- Usage: $eq 101. Designer 29%, backend 19%, reviewer 17%, main 14% (maxctx 318k), mobile 14%, frontend 6%,
  Explore 0%. Opus 60%. 100% 1 h writes, 0 idle re-writes.

- Merge: main had moved (deploy pipeline PR #1, faster backend tests) and took ADR number 0017 first; this
  deliverable was renumbered mechanically (first to 0018, then to 0020 when origin/main also had ADR 0018 login, ADR
  0019 multi-user data and its own retro 019; this retro became 020) (82 files, fixture dirs and test paths) before the merge.

## Previous experiments (retro 018)
- X1, one session per deliverable: main 14% of $eq (target met); maxctx 318k vs < 250k (missed). Kept and graduated
  into delegation.md (P3) with fix rounds by reference; E1 below continues the context target.
- X2, words table in the foundation: 0 wording questions from implementers; words fixed before the clients started.
  5 cross-client differences, 2 of them composed/spoken templates outside the table. Graduated (P9: templates in the
  table, parity tests that never skip).
- X3, designer drives the simulator: main read 0 images (met). One false MUST from a tool offset. Graduated with a
  control-tap rule (P6).
- Retro 018 "Not verified": the tab-bar bottom inset on long pushed screens is closed (iPhone, ~36 pt above the glass
  bar). V11 on the user's real DB stays open until the user restarts their backend from main.

## Findings and decisions
- W1: a new reason code broke existing consumers (receipt, Kracht lede, after-session because-line) that the ADR did not
  list. → P1 accepted (delegation.md: grep every consumer of a code set; briefs list them).
- W2: a known calibration (W6) ran after the clients started. → P2 accepted.
- W3: main's review briefs narrowed verification against reviewer.md. → P4 accepted (reviewer runs every touched
  module's tests; the full build is the lead's).
- W4: the first web round had no revert check, and a vacuous test shipped. → P5 accepted (frontend/mobile agents).
- W5/W6: a tool artefact was reported as a MUST, and the designer could not remove its own stack (ask rule). → P6
  accepted (ui-ux-designer.md control tap, portrait, `down` without `-v`).
- W7: the real-data copy and dump outlived the work. Removed at retro time (`gc-week-copy`, `gc.dump`). → P7 accepted
  (verification.md Integration row; designer ports; mobile cold-build timing).
- W8/W9: main at 318k; resumed agents grew to 340–424k. → P3 accepted; E1.
- W10: "possibly flaky" entries pile up (SpotHelp.test.tsx is the 4th web entry). → E2.
- W11: shell edits went wrong again (BSD sed in backend, line-number sed by main, inline python by mobile). → P8
  (deny `sed -i` in `.claude/settings.json`, CLAUDE.md line) needs the user's approval as a settings change: see
  "User decisions".
- W12: the last app round (46f3938, app-wide SectionLabel change, thresholds) had no simulator re-check. This is
  recorded under Not verified; no new rule.
- P10 accepted, partly: two new anti-patterns (copy contradicting the call; viewport breakpoint beside a sidebar) and
  two amended bullets (generic skeleton; per-row auto columns). The negated-medical-disclaimer entry is rejected
  because the glossary already covers it.
- P11 accepted (garmin-fixtures.md: scenario fixture day, stub clock order).

## User decisions
- 2026-11-24: consent to counts-only queries; the 4 shaping answers; W15 (WATCH needs a body sign) and FITTER kept
  at 2 signs after the real-data check.
- P8 approved by the user 2026-11-24: `Bash(sed -i:*)` in `.claude/settings.json` deny,
  CLAUDE.md line "file edits: Edit/Write only".

## Not verified (closing event)
- App dark mode, AX sizes, early-watch / LEARNING / error states on the simulator, and 46f3938's app-wide SectionLabel
  inline aside (e.g. "Per dag · sport · gereedheid") → the next app deliverable's simulator pass.
- iPad content width under the native shell vs the 940 threshold (iPad 13" portrait) → same.
- `docker compose --profile app up` with the user's key, and V11 + ADR 0020 on the real DB → when the user restarts
  their stack from main (`tools/run-local.sh --rebuild`).

## Experiments
- E1: fresh agents for fix rounds, briefed by reference (hand-back path + item numbers, rulings@sha); never resume an
  implementer or designer past its first hand-back. Target: every role's maxctx < 250k; $eq per 10k changed lines
  below 101/~30k; 0 reopened must-fixes.
- E2: the first task of the next deliverable is a test-writer run of each "possibly flaky" web file 30× (load
  recorded), with the root cause fixed per verification.md. Target: 0 "possibly flaky" entries in "Now" at done.
- E3: designer screenshot budget: dark mode at one width per changed route unless tokens change; mock states at 360
  and 1440 light only. Target: ≤ 40 images, designer ≤ 20% of $eq, 0 dark-only defects found later.
