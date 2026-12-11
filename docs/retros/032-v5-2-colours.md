# Retro 032: V5-2 "Floodlight" colours, web and app, 2026-12-08

## Facts
- Deliverable: the owner, 2026-12-07: v4 too grey, asked for sporty and bright. After V5-1 (another session) and an external
  Gemini audit, the V5-2 delta (`docs/design/v5/system.md`, `audit-2026-12-08.md`, owner decisions O1-O4): emerald for
  "goed", gold Body Battery, the volt accent only on controls, colour mode and accent per user (`/api/display`, backend,
  web, app with a cold-start cache), Today with the verdict first in a fixed order, two columns on wide screens,
  segmented controls, one tile scale, a floating phone dock, empty pages.
- Mid-deliverable: Gemini round 3 on the built V5-2 (the lead made the prompt and 10 shots; the owner pasted the
  answer). Owner: parity first, then land, and a thin grey edge for Secondary (1 pt `edge`, disabled `hair`).
- Commits b010f83d..88a2e9c0 on `t3/look-and-feel-color-research`, fast-forwarded to main (30f832cd..88a2e9c0);
  188 files, +8845 -1387 outside `docs/design`. Two waiting sessions held main and heavy builds until "landed".
- Flow: web steps 1-3 (with backend step 1), merge of main (charts), app steps 1, 2a, 2b, then a parity round and a
  visual-check round on both. 6 reviewer and 6 designer hand-backs, 5 web, 4 app, 1 backend builder hand-backs.
- Verification on the final tree, serial: backend (unchanged since 066dafba) app 1983, scenario 5, core 2589,
  garmin-client 155, garmin-stub 215; web lint, typecheck, 221 files and 3956 tests, `next build`; mobile `build
  --rerun-tasks --max-workers=1` shared jvm 1714, shared iosSim 1666, ui jvm 742, ui iosSim 6, snapshots 90; xcodebuild
  simulator; all 0 failures. Smoke with the `stub` profile on other ports (the `app` profile's 3000/8080 were taken
  by an unrelated project): health 200, frontend 200, `/api/display` answers. Owner's iPhone installed and launched.
- Usage ($eq 157; opus 45%, sonnet 55%): mobile-implementer 48 (31%, max context 267k), main 38 (366k),
  frontend-implementer 34, ui-ux-designer 33 (164 images, 350k), reviewer 4, backend-implementer 1.
- Analysis: `agentic-specialist`; wall time about 6 h (09:42 to 15:34) plus CI.

## Retro 031 experiments
- B1 (consumer grep): keep, extended by P2. Target 0, measured at least 3 (GcSegmented callers, the food.css
  `wk-link` reset, the web/app parity gap). The rule covered the foundation stage; these came from builders mid-task.
- B2 (formats and edges): keep, graduated. 0 findings ("7 u 50" vs "6 u 21" was fixture data); weak evidence.
- B3 (usage table): keep. This retro cites it (the M2a scope at 267k; the designer's 164 images at 350k).

## What went well
- Owner decisions (O1-O4, parity first, the grey edge) went in as given; Gemini rejections are recorded with reasons.
- Serial full verification on the final tree; revert checks and the hand-back hook held (no placeholder hand-backs).
- Designers flagged the parity gaps early ("Web, outside my scope, noted for parity").

## What went wrong (root cause)
1. The web fell behind the app: web steps 1-3 were done before the app started; app design reviews added tiles, the
   dock and the Gepland row, and nothing turned them into web tasks (sequencing; no hand-back field). Two extra rounds.
2. Shared-control changes broke other screens' tests: GcSegmented broke NoGarminFix2UiTest (the builder ran only its
   own classes); `vitest related` missed 2 largeTextTokens failures (tests read CSS by path) (tooling).
3. Disk full (709 MB) during the snapshot run; the `df` check lived only in the full mobile build row (missing standard).
4. The phone install failed first ("requires a development team"); the recipe was nowhere a session finds it.
5. About 6 h with no time estimate for the owner (who asked whether it would take hours again); the app step 2a brief was too big
   (14 red tests); one full build stopped by the lead; the disk incident (brief size; process).
6. Designer briefs gave a clock cut-off and a wrong snapshot folder (brief).
7. A raw NBSP in `VerdictHeader.tsx:271`; the web has no NBSP lint (tooling).
8. Lead slips: background `Agent` calls where T3 asks for `delegate_task`; a wrong message to the charts session
   (corrected).

9. Found by the owner on his phone the next morning (2026-12-09): with the night pending, the Today headline, the
   pending sentence and "Nu ophalen" were drawn on top of each other (step 2a put the hero body in a `Box`). The
   committed `docs/design/v3/app-shots/today-wait-*` shots showed the overlap and no review opened them; no test pinned
   the vertical order. Fixed in 9d31717e (a `Column`, a layout test, re-rendered shots). Lesson for C1/C2: a design
   review of a changed screen covers its state shots too (pending, empty, coach-off), not only the default state.
10. Follow-up (the owner agreed to a screenshot check, 2026-12-09): ~2400 shots are too many to read, so both clients got a
    text-overlap detector (06bb5eb4: app snapshots write `<shot>.overlaps.txt`, `tools/screenshot.mjs` prints `OVERLAP`);
    both catch item 9 when it is put back. Sweep: 1976 app shots, 428 web shots. Real: cancel/title/save bars drawn on
    top of each other at AX5 on ~12 screens, the notify device title over its back label at the default size, the web
    date separator on the date's last letter at phone width; and invisible text still read by VoiceOver (toggle on/off
    lines, the check-in retry). Fixed in one round on both clients (GcBarRow, merged as 6a1ba8c5); review found the
    bar's reading order (heading last), fixed with a reading-order test. Detector false positives worked out on the
    way: sheets/popups have their own semantics owner, a centred label's box is wider than its glyphs, text under a
    full-screen flow, screen-reader-only spans. Machine: the Gradle daemon was killed from outside twice in a full run
    (16:36, 19:15; once in the iOS release link), each costing a re-run. The overlap line is now in verification.md
    "UI layout".

## Proposals: accepted / rejected
- P1 accepted (delegation.md UI/UX: a both-clients UI step is built on both before the next; one side-by-side design
  review; every "differs" row gets a ruling).
- P1b accepted (ui-ux-designer hand-back gets an `Other client:` line).
- P2 accepted (mobile-implementer: `ui/components/` or `ui/theme/` change means the whole `:mobile-ui:jvmTest`).
- P2b accepted (frontend-implementer: a `.css` or `components/ui/` change means a full `npx vitest run`; one mutation
  per revert run with the `git diff --quiet` check).
- P3 accepted (CLAUDE.md: `df -h /` next to the `ps` gate, ≥ 15 GiB; verification.md points there; delegation.md: main
  also asks about deleting finished worktrees' build folders).
- P4 accepted (mobile/README.md: the command-line install recipe without the team id; the team id and UDIDs in the
  lead's private memory only, since the repo goes public).
- P5 accepted (delegation.md Usage efficiency: an ETA plan up front, one line per step, one screen group per app brief).
- P6 accepted (delegation.md brief: design reviews name PNG folders and the run log, no clock cut-off).
- P7 deferred, not rejected: fixing the NBSP and turning on `no-irregular-whitespace` is a product change after main;
  recorded in `docs/next-levels.md`.

## Experiments (next deliverable)
- C1 (P1, P1b): rounds that only bring one client up to the other after an owner or Gemini review, 2 -> 0.
- C2 (P2, P2b): failures the lead's full build or suite finds that builders' runs missed, 2 -> 0.
- C3 (P3, P5): heavy jobs failed or stopped by disk or ordering, 2 -> 0; owner questions about duration, 2 -> 0;
  record wall time from first brief to main.

## Not verified (closing event)
- Install and launch on a family member's iPhone (unreachable on 2026-12-08; when it is reachable).
- Closed after the retro commit: CI on main for 88a2e9c0 green through `publish` (frontend verify + publish; backend
  verify, scenarios, publish).
- From retro 031: the owner's reading of "Nog niet te zien hoe vet en spieren veranderen" (ask on the phones).
- The specialist did not time a full `:mobile-ui:jvmTest` or `npx vitest run` against the machine limits; time both
  once in the next deliverable.
