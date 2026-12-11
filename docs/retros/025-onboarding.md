# Retro 025: onboarding and functions (ADR 0033, O1-O5, 2026-12-05 → 2026-12-06)

## Facts
- Scope: per-person functions (Weekplan, Eten, Gewicht), the no-Garmin v1 (check-in advice, manual weight, body-data
  calorie start, manual workouts), Instellingen › Functies with hiding and the composed consent card, and the first-login
  flow with the first-sync strip, on server, web and app. ADR 0033 rulings E1-E64 (E50-E58 by one architect run for O4,
  E59-E64 by the lead); design D92-D94.
- O1-O3 on main 766e3b89; O4 on main fba05424 (published); O5 merged on `onboarding/proposal`, pushed with this retro in
  one CI run (GitHub Actions minutes are nearly used up).
- Rounds per client task: O3 web 3 / app 3; O4 web 3 / app 3; O5 web 4 / app 2. Backend contract fixtures came in three
  test-writer runs ($4 total), all after client round 1 had started.
- Final verification on the merged tree, serially: mobile full build green (9 min 25 s), xcodebuild app build green,
  ShellLogic 37 tests green; the O5 fixtures' backend build green (core 2282, garmin-client 151, garmin-stub 202 + 62,
  app 1785 + 5); web targeted suites green per round (the full `npm test` + build runs in CI). Stub-stack walk on the
  iPhone 17 simulator and the web: every step write, native back, the Eten switch growing the preview tab bar, finish →
  Coach tab with the coach's opening, no flow after finishing, resume at the stored step, and the web resuming the app's
  step.
- Not verified yet: CI for O5 (this push), the owner's iPhone install (device was unreachable), VoiceOver on a device.
- User corrections: "Door"; "Start with 05"; "You're burning my mac. I don't have unlimited resources (ram, cpu)" + "Tell
  this to all agents" (after O4 ran two builders, two reviewers, a designer with servers, a mobile build, an xcodebuild
  and a backend Testcontainers run while another session ran six builders; the Mac rebooted, two agent runs were killed).
  Answered with CLAUDE.md "Machine resources" (7b9e29c8), memory `mac-resource-limits.md`, turn-taking with the other
  session, and retro 024's tightening (builders never run the full build).
- Usage since 2026-12-05 (this session): $eq 620, opus 74 %; designer $90 (15 %, 335 images), main $83 (max context
  562k), opus reviewer $74, opus implementers $157 (25 %), architect $52 (max 523k, before the cap).

## Previous experiments
- Retro 024 X1 (targeted builders, the lead verifies serially): keep. 0 host restarts after the rule; 3 "Swift not
  compiled" hand-backs, a gap the rule opened (P2/P3 below).
- Retro 024 X2 (architect cap): met (one fresh O4 architect run, 195k, 8 % share). Rule stays.
- Retro 024 X3 (privacy grep, words foundation): words met (one batched re-copy, 0 parity failures); privacy not
  exercised. One more deliverable.
- Retro 023 E3 (`autoCompactWindow` on implementers): graduated with P7/P9 (peaks 264-267k; compaction lost revert
  evidence twice, now kept in revert.log).

## Findings (agentic-specialist)
Went well: the cross-client class rule (the app review found the generation bug and the vanishing 409 line from the web
findings); one combined fix list per batch against committed rulings; reviewers audited instead of rebuilding; revert
checks caught vacuous tests; backend shape-test fixtures were cheap and exact; no host restart after the machine rule.

Went wrong (root cause):
1. Swift reached review uncompiled three times (tooling + missing standard: Gradle never compiles Swift, ShellLogic only
   ShellModel.swift).
2. frontend-implementer and ui-ux-designer still prescribed the full test/build after retro 024 (standard drift).
3. Missing contract fixtures and a stateless fixture server for a flow: hand-derived PUT answers, a synthetic verdict in
   preview shots, a walk that needed the stub stack (missing standard).
4. Tests passing on impossible states (409 then PENDING; a counter test with the flow never open) (missing standard).
5. The same read/write/poll defects in both batches and clients, each re-ruled in the ADR (E58, E61-E64) (missing
   standard).
6. The preview collapsing into the sidebar from ~1650 px, found in round 3 (no 1920 shot for an embedding route).
7. A misattributed overflow recorded as a deferral (designer method).
8. Revert evidence lost to compaction or done in a batch (context + missing standard).
9. O5 web's design review came after the code fix round (process under the two-agent cap).
10. Opus implementers without a gain (model choice; delegation.md's "Spawn it with opus" read as the implementer).
11. Compound `cd && git`, git in loops and heredocs refused in ≥ 10 hand-backs (tooling).
12. Pipes in briefs and runs despite verification.md (brief template).
13. Reviewers re-arguing log age against the commit time (standard wording).
14. The simulator walk had no owner (standard).
15. The main session ran since 2026-11-29 with 9 compactions (process; the owner's call, no edit).

## Decisions
Accepted and applied:
- P1 frontend-implementer Verification: lint, typecheck, `vitest related --run` (fallback: the test files and their
  directories), output to files; build/shots only when asked; the full run is the lead's.
- P2 mobile-implementer: Swift changed → one xcodebuild + ShellLogic if allowed, else "Swift NOT compiled" first.
- P3 delegation.md: the lead compiles uncompiled Swift before the review brief and names the logs.
- P4 delegation.md: a fixture inventory (states + write responses) before a client batch's first brief.
- P5 verification.md: new/embedding routes shot at 360/1440/1920/3440 in round 1; multi-step write flows walked on the
  stub stack with a seed; the simulator walk is the lead's.
- P6 ui-states.md "Reads, writes and polls" (web and app), in mobile-implementer's Read first.
- P7 both implementers: revert.log per fix; follow-up mocks must be reachable states.
- P8 delegation.md: "Spawn the reviewer with opus"; implementers run on their agent file's model.
- P9 delegation.md: resume an implementer for the fix rounds of its own task.
- P10 delegation.md: the design + code review pair takes both agent slots.
- P11 brief template "Verify with": the file form, the allowed heavy job, who walks the flow.
- P12 CLAUDE.md "Machine resources": duplicate bullet removed; briefs name the allowed heavy job.
- P13 CLAUDE.md: `git -C <dir>`, never `cd && git`, loops or heredocs.
- P14 reviewer.md: results newer than the diff's newest file mtime with a clean tree at the reviewed SHA.
- P15 ui-ux-designer.md: hide-and-remeasure before naming an overflow cause; targeted verification only.

Rejected: none. Finding 15 (one long main session) is left to the owner.

## Experiments
- X1 fixture inventory and flow walks (P4, P5): test-writer fixture runs after a client round started 3 → 0;
  hand-derived or `$merge` fixture files 28+ → 0; fixture-caused review findings 2 → 0.
- X2 client standard and realistic mocks (P6, P7): must/should-fixes on request order, polls, live regions or
  impossible-state tests 9 → fewer; new ADR rulings restating a client concurrency rule 5 → 0; missing revert checks in
  final hand-backs ≥ 10 → 0.
- X3 rounds and model (P1-P3, P8, P10): review rounds per client task mean 3.0 → ≤ 2.0; Swift compile errors reaching a
  review 1 → 0; opus implementer share 25 % → 0 %; host restarts 0.
