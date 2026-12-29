# Retro 034: V5-3 "Floodlight & Cobalt" colours, web and app, 2026-12-09 (with OpenCoach rename phase 1)

## Facts
- Deliverable: spec `docs/design/v5/v5-3-floodlight-cobalt.md` with `tools/palette/check.py` as the single source of
  values. Steps:
  - Step 1: canvas.
  - Step 2: day ladder.
  - Step 1b: §2.5 Ink & volt, after the owner found the green very extreme on white.
  - Step 3: data tones.

  Each step was built on web and app, and each had a design review and a code review. Earlier on the branch: OpenCoach
  rename phase 1 (1e3078c6) and the mark fix 8cd09dc9 (`--accent` had turned volt in light). ADR 0040 (retro 033)
  landed on main in between and was merged in.
- Commits 9d31717e..55ac4006: 30 without merges, 156 files, +3743 -538. Main is 55ac4006.
- Verification:
  - Backend: 5009 tests, 0 failures, 2 skipped.
  - Web: lint, typecheck, 3966 tests and the build.
  - Mobile full build: 4152 tests, and 4186 on the merged tree, 0 failures; the iOS frameworks link.
  - CI is green on the branch and on main. Main reused the branch run, and publish succeeded for backend and frontend.
  - Installed on both iPhones. The launch was blocked because the phones were locked.

## Retro 033 experiments
- D1 (fixture-copy findings for a new key): unmeasured, because there was no new key. Keep.
- D2 (environment losses): 0 after the retro 033 commit (15:59). One Docker/node_modules loss came before it (designer,
  09:02). Keep, but the evidence is weak.
- D3 (fixed inset, note on the wrong side of a divider): 0. Keep for one more deliverable, then graduate.

## Went well
- The consumer table with file:line in the spec made the builders fast. Review compared the check.py output by script.
- Every hand-back had revert checks. One builder found that its hex mutation was vacuous and replaced it.
- The design reviews found three real problems:
  - the web Energie Primary was still ink with a white label;
  - same-tone Wat werkt rows;
  - data words that read as links. These led to two anti-pattern entries.
- The ps/df gate held: no overload and no disk-full run.

## Went wrong (root causes)
1. Three of four code reviews had no builder log paths, so the lead re-ran the web tests. Root cause: missing standard.
   The rule sat inside the hand-back template.
2. The §2.5 consumer table copied D71's Primary list and missed `.en-primary`. 8cd09dc9 was the same class of
   mistake. The list lives in five places. Root cause: missing standard; the grep followed a role list, not the
   token's readers.
3. Briefs did not name the guard tests (the 42-token count, the hex guard, the 2/2/4/4 block split, the tab edge
   tests), nor the states no fixture renders (an unclear Wat werkt TYPE card, a missing BB factor). Root cause: brief.
4. Briefs retyped or narrowed agent-file commands. A single trailing `--rerun` left `:shared:jvmTest` UP-TO-DATE, and
   a "no full suite" skipped the CSS-reading tests after two `.css` changes. Root cause: brief.
5. The designer's screenshot example used 127.0.0.1 against its own rule and had no `--wait-for`. That cost two rounds
   of loading-state shots. Root cause: tooling docs.
6. Builders waited about 80, 20 and 30 min on other worktrees' heavy jobs. Disk sat at 12-15 GiB, and the lead pruned
   its own build output three times. Root cause: technology (one shared Mac).
7. A mobile builder died on ENOTFOUND without a hand-back. It was resumed by SendMessage and finished. Root cause:
   tooling.
8. screenshot.mjs cannot emulate :active, :focus-visible or prefers-contrast. Root cause: tooling; recorded in
   next-levels.

## Proposals: all accepted
- P1 `delegation.md`: a review brief copies the builders' log paths and XML dirs, or it is not sent. The half-sentence
  in the hand-back template moved to the review-brief rule.
- P2 `delegation.md`: a change to what a token or role draws greps the token's readers, never a role list. Companion
  edits:
  - `.en-primary` added to `tools/screenshot.mjs` and to D71;
  - a test-writer task in next-levels: one exported Primary selector list.
- P3 `mobile-implementer.md`: put `--rerun` after each task, with the full command written out. `delegation.md`:
  briefs are never narrower than the agent file.
- P4 `delegation.md`: for a token or palette change, the foundation lists the guard tests that read the token files
  and the acceptance states no fixture renders.
- P5 `ui-ux-designer.md` example: `localhost` plus `--wait-for`. `verification.md` UI-layout row: `--wait-for` is
  required.
- P6 `CLAUDE.md` machine gate: `ps -eo etime,command`, and hand-backs name their waits (minutes and the matched
  command).
- P7 `delegation.md`: a spawn that ends on an API or network error is resumed by agent ID, never re-spawned.

Reason for accepting all seven: each one names a concrete failure from this deliverable, and each costs one sentence.

## Experiments (next deliverable)
- E1: "not shown to run" findings, plus builder runs that left a test task UP-TO-DATE or skipped a required suite.
  Target 4 -> 0.
- E2: consumers, guard tests or fixture states that a self-assessment says "the brief lacked". Target 7 -> ≤ 1.
- E3: screenshot re-rounds caused by the recipe, 1 -> 0. Also record the minutes waited on the gate (baseline: at
  least 130).

## Not verified (closing event)
- The launch on both iPhones: the phones were locked. The app is installed and starts fresh on the next open.
- From retro 032: the owner's reading of "Nog niet te zien hoe vet en spieren veranderen", and one timing of a full
  `:mobile-ui:jvmTest` and `npx vitest run`.
- Owner calls from the step 3 review:
  - the density of lime in dark on a Goed day;
  - the lime zone bars on Workout detail.
- Owner action from phase 1: make the ghcr packages `opencoach-backend` / `opencoach-frontend` public. Then the
  server compose switches to them.
