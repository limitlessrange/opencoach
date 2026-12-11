# Retro 018: pain-aware coach (ADR 0016, 2026-11-23)

## What happened
- User: "Is it possible for the workout coach to see what areas can need improvement based on pain/discomfort?" →
  "specific workouts, or stretch exercises … from a great workout library" → "I want it all."
- Shaping with the retro 017 spike rule: constraint check, library licence/counts, FIT-name matching (19%), body-map
  structure, photo size, real-data counts after consent. 0 reversals after "Start".
- Foundation 8a4e122: ADR 0016, curated set (131 exercises from free-exercise-db @f00c92c, Dutch steps, gentle flags,
  29 avoidParts, 64 Garmin keys, 7.4 MiB photos), mappings, fixtures, `tools/library/`. Designer curation review.
- Implementation cc9d475: backend, web, app in parallel (first `mobile-implementer` run). Reviewer (opus): 2 must-fix
  (stretching a REST leg via "repeat on the other side" → P7; vacuous transaction test) + should-fixes (P8–P10).
  Main tapped through the app in the iPhone 17 simulator via T3 device tools (found 3 UI issues), ran the real-data check
  on a pg_dump copy (3 spots, plausible picks, back extension + split squat held), design review fixed 5 issues (P11).
- Verification: backend core 805, garmin-client 124, stub 216, app 507 (+1 skip); web 1195 + lint/typecheck/build;
  mobile shared 207+207, ui 6+3 (`-Xmx6g`), xcodebuild OK.
- Usage: $eq 57; main 30% (maxctx 456k), designer 27%, backend 15%, mobile 13%, reviewer 6%, frontend 5%,
  general-purpose 4%, Explore 1%; opus 62%; 100% 1 h writes, 0 idle re-writes.

## Previous experiments (retro 017)
- E1 project `Explore` on haiku: kept (1% of $eq, `isBuiltIn:false`, haiku, 0 missed-code plan changes). New: an agent
  named `Explore` gets no SubagentHandback → explorer.md hand-back section rewritten (P3).
- E2 spike during shaping: target met (0/0); already in shape-spec.md.
- E3 simulator tap-through via T3 device tools: target met, graduated into the verification.md Mobile row (P5).

## Findings and decisions
- W1 three fixture re-copy rounds in web + app; two ran ahead of the backend shape test; main hand-wrote a rule-outcome
  fixture. → P1 accepted (delegation.md: rule-outcome fixtures come from the backend STRICT shape test; one batched
  client re-copy after it is green).
- W2 a web failure lost its name to `| tail`; a TodayView failure was called "unrelated". → P2 accepted (no pipes for
  test/build runs; write to a file). Both recorded as possibly flaky in docs/next-levels.md.
- W3 Explore cannot hand back. → P3 accepted (explorer.md, delegation.md).
- W4 designer shot a stale stub frontend build. → P4 accepted (ui-ux-designer.md: build + `next start` against the stub
  backend).
- W5 ~15 strings and Gedaan/undo drifted between web and app. → X2.
- W6 main at 456k context carried two deliverables in one session. → X1.
- W7 mobile used inline python 3× in round 1 despite the rule; complied afterwards. No change.
- User decisions, approved by the user 2026-11-23 and applied: `.claude/settings.json` SubagentStop matcher (add `mobile-implementer`,
  `ui-ux-designer`; drop `explorer`, `Explore`); X3 (device tools in the designer agent's `tools:`).

## Not verified (closing event)
- V11 on the user's real DB → when the user restarts their backend from main.
- Tab-bar bottom inset on long pushed screens (app) → next app deliverable's simulator pass.

## Experiments
- X1: one session per deliverable for main. Target: main maxctx < 250k and ≤ 20% of $eq.
- X2: words table in the foundation (every new NL/EN string + state behaviours in glossary/ADR; clients copy verbatim).
  Target: 0 cross-client string/behaviour differences in design review, 0 client wording-ruling questions.
- X3 (user approved 2026-11-23): designer runs the simulator tap-through with T3 device tools (main passes hostId and
  device id). Target: main reads 0 images; if the tools do not resolve in the subagent, revert and keep E3 with main.
