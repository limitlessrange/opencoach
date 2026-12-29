# Backlog batch 8 brief: four leftovers of batches 5-7 (the mark and its word, the caution with its lead, narrow web, the HARD-day guard test)

- Status: **binding brief** (architect, 2026-12-04). Backlog plan §4 batch 8. Owner directive: empty the backlog, no new
  features; each item in its smallest sound form. All four are open items of `docs/next-levels.md:117-120`.
- Rulings (the source; this file only lists who does what and where):
  - **I1** a mark stays on the line of its word (app AX5; the web is affected too and is fixed): design **D89**.
  - **I2** on a check-in morning the S8c.3 caution stays in the headline with its BEHIND lead (app; web not affected):
    ADR 0024 **§4.6**, design **D90**.
  - **I3** narrow web: Zoeken's four methods wrap 2 + 2, the search hint ends in "…" (web and app), Trainingen rows take
    two lines below a 17.5rem list: design **D91**.
  - **I4** the week-level HARD-day guard (R44.10.3) gets two tests that fail without it: ADR 0021 **R45**.
- **Schema:** none. **REST:** none.
- **Words: none.** No row is added to or changed in a parsed table; ADR 0022 §10 `food.search.placeholder`
  (`0022:295`) stays. Before the clients start, the lead has the designer sign off the "no words" of D89-D91
  (`delegation.md` Words rule).
- **Fixtures:** one new scenario, `behind-note` (I2, ADR 0024 §4.6.5), added by the web builder.

## Order and parallelism

Three builders in parallel, each in its own worktree (made by the lead from the commit of this brief); no shared file:
- **Backend** (`test-writer`): I4.
- **Web** (`frontend-implementer`): I1 web, I3 web, the `behind-note` fixture; one commit per item.
- **App** (`mobile-implementer`): I1 app, I2, I3 app (the search hint); one commit per item. It reads `behind-note` from
  the web builder's commit only for the simulator walk; its jvm tests use their own double (below).
- Reviews: code review per client (one reviewer may take web and app I1 together, E2), design review for I1-I3.
  Merge order: backend, web, app; then one full verification on the merged tree.

## Backend (`backend/`, test-writer)

Read first: ADR 0021 R44 (`:1174-1241`) and **R45**; `agent-os/standards/` testing; `core/.../planner/ProposalValidator.kt`;
`core/src/test/.../planner/MoveServiceTest.kt`, `PlannerFakes.kt` (`workout` `:58`, `signals` `:91`).
1. In `MoveServiceTest`, validator section (after `:203`): the two tests of R45.1, names verbatim, the week and moves
   as written there; the first also asserts `refused(PlannerError.MOVE_NOT_VALID) { w.moveService.move(...) }` and that
   no proposal is stored.
2. Revert evidence per R45.2: delete `ProposalValidator.kt:43` in the working tree, run `./gradlew :core:test --rerun`,
   keep the log, restore the line, run again. Never commit the deletion.

**Acceptance.** Both tests exist, ran and are green; with the guard removed both "refused" assertions fail (quoted in
the hand-back) and both controls pass; no production file in the diff.

**Verify with** (`verification.md`, verbatim): `cd backend && ./gradlew build test --rerun --console=plain`: `--rerun`
forces every `test` task, compilation is reused when up to date (`--rerun-tasks` also redoes codegen and all compiles:
slower, no extra evidence); for the revert loop `./gradlew :core:test --rerun`. Counts from
`*/build/test-results/{test,scenarioTest}/*.xml`.

**Out of scope:** any production code, `app/` tests, other ADRs.

## Web (`frontend/`, frontend-implementer)

Read first: D89, D91, ADR 0024 §4.6 (items 4-5 only); `agent-os/standards/` frontend; `tools/fixtures/README.md`.

**I1 (D89).**
1. `components/status/Glyphs.tsx:8-18` `RichText`: a `mark` or `sev` part followed by a string or `b` part renders
   `<span className="mk-join">` + the mark + the next part's first word (to its first space; the whole part when it
   has none), keeping `<b>` for a bold part; the rest of that part follows outside the span. A mark with nothing after
   it renders as today.
2. `app/ui.css` next to `.mk` (`:80-85`): `.mk-join { white-space: nowrap; }`.
3. Tests (a RichText test next to `tests/status/behindLead.test.tsx`): the B23 line renders the mark and `<b>HRV</b>` inside
   one `.mk-join`, then `<b> onder je normaal</b>`; a two-mover line joins both marks; a one-word part is joined whole;
   the paragraph's `textContent` and the link's `aria-label` are unchanged ("Vooral door HRV onder je normaal." /
   "… Opent Herstel.").
4. Real-browser check against `node tools/fixture-server.mjs` scenario `behind-normal` with `next build && next start`:
   `tools/screenshot.mjs --eval` sweeping the `.v3-because` width from 100 to 400 px finds no width where the mark and
   the first letter of its word sit on different lines (report the sweep; before the change it finds some).

**I3 (D91).** First reproduce: at 320 px with `tools/screenshot.mjs` on the stub stack (`/food/add`, `/workouts`), and at
200 px for `/workouts`. If the stub day has no planned meal (three methods), also check against fixture-server
scenario `vandaag` (a planned meal in every slot, `tools/fixtures/README.md:9`). Verify at 320 px with
tools/screenshot.mjs on the stub stack; if reproduced fix per ruling, else report.
1. Methods: `AddPanel.tsx:257-270` adds the class `fa-method-4` when `hasPlanned` (four options); `food.css`: `.fa-panel
   { container-type: inline-size; }` and, in `@container (max-width: <N>)`, `.fa-method-4.wk-seg > div {
   grid-template-columns: repeat(2, minmax(0, 1fr)); grid-auto-flow: row; }`. N = the smallest panel width at which
   the four labels fit one row in their checked weight, measured with `--eval` (track `scrollWidth <= clientWidth`),
   rounded up to 0.5rem, the measurement in a CSS comment.
2. Search hint: `food.css:202` `.fa-searchbox input` gains `text-overflow: ellipsis`. No words change.
3. Trainingen: `workout-list.css`: `.ui-wlist { container-type: inline-size; }`; in `@container (max-width: 17.49rem)`:
   `.ui-wl-head, .ui-wlist li a { grid-template-columns: minmax(0, 1fr) 4rem 2.5rem; column-gap: var(--sp-2); }`, the
   name cell and the head's first label `grid-column: 1 / -1`, the second and third cells `grid-column: 2` and `3`.
4. Tests: `WorkoutList.test.tsx` / a SearchPane test only for markup they can see (the `fa-method-4` class with four
   methods, none with three). Layout evidence is the screenshot run: exit 0 (no overflow) at 200 and 320 px for
   `/workouts`, 320 px for `/food/add` with four methods; `.ui-n` cells `scrollWidth <= clientWidth` at 200 px.

**Fixture (`tools/fixtures/`, update `README.md` under a "Backlog batch 8" heading).** `behind-note/`: `GET_status.json`,
`GET_week.json`, `GET_history.json` each `{"$extends": "behind-normal/<file>"}`; `GET_coach_note.json` a READY MORNING
note of about 100 characters (three lines at 402 pt) that agrees with a low HRV, synthetic.

**Acceptance (web).** The tests above green; the screenshot runs as stated; no change to Vandaag's layout other than
the joined mark.

**Verify with** (verbatim): `cd frontend && npm run lint && npm run typecheck && npm test && npm run build`; UI layout:
`node tools/screenshot.mjs <url> --widths 360,1440,3440 --schemes light,dark --out <dir>` (here also `--widths 200,320`
for the changed routes; serve with the stub stack or `next build && next start`, never `next dev`).

**Out of scope:** `mobile/`, `backend/`, words files, Vandaag's fold (I2 does not touch the web).

## App (`mobile/`, mobile-implementer)

Read first: D89, D90, D91, ADR 0024 §4.6, ADR 0014 S8c; `mobile/README.md`; the mobile-implementer fast gates.

**I1 (D89).**
1. Test first (ui jvmTest, e.g. `RichTextMarkJoinTest`): lay out the B23 because line and a two-mover line in
   `Gc.type.body` at default size and at AX5, widths 120-402 dp; assert the mark's slot and the next character share a
   line (`getLineForOffset`). Keep a test that the old placeholder build (`TextMeasurer.measure(..., placeholders =
   ...)`) DOES split at some width (it keeps D89's reason checked); quote that width in the hand-back.
2. `ui/.../components/V3.kt:137-160` `RichText` per D89 "App": no `appendInlineContent`; a `Char(0xA0)` slot with
   `letterSpacing` per marked piece; `onTextLayout` keeps the result; `drawBehind` draws each mark in its slot's
   `getBoundingBox`; `MarkGlyph`'s drawing (`:100-119`) moves into one `DrawScope` function used by both. The slot is
   never in `Piece.text` or `plain()`. All 13 callers keep their signature.
3. Snapshots: re-record the B23 Vandaag (`B5SnapshotTest`, default and AX5) and any snapshot whose marks moved; the
   designer reviews the diffs.

**I2 (ADR 0024 §4.6).**
1. `shared/.../text/StatusText.kt`: `VerdictModel` (`:64-80`) + `cautionDeck: Boolean`, set in `verdict` (`:470-512`)
   exactly when `sentence2` took the `:295` branch; commonTest in `StatusTextTest`: true for NORMAL and GO BEHIND (planned
   and not), false under EASY, with the night pending, in the evening.
2. `ui/.../screens/today/TodayScreen.kt:405` `deck = wide || level < 1 || model.verdict.cautionDeck`; `:489` draws only
   when `!cautionDeck`, and gets a test tag (`TodayTags.DECK_BELOW`, `TodayParts.kt:90`).
3. `BehindNormal.kt`: a check-in-open variant (`verdict.checkin` done false, energy null).
4. `TodayFoldTest`: the check-in morning on the iPhone SE (no note) and iPhone 17 (with the note): the deck is in the
   headline (no `DECK_BELOW` node) and the §4.3.3 Primary assertion holds. If it fails, stop and report the numbers
   (§4.6.2); do not trade it yourself. The existing `status` story keeps `DECK_BELOW` on the SE (R12 unchanged).
5. Snapshots before/after: the check-in morning on the SE and on the iPhone 17 with the note (light and dark).

**I3 app (D91).** `ui/.../components/GcFields.kt:312`: the placeholder `Text` gets `overflow = TextOverflow.Ellipsis`; a
snapshot of Zoeken at AX5 shows "Zoek een …" ending in "…". `GcSegmented` is not changed (D91: not affected).

**Acceptance (app).** The tests above green, the revert-checked I1 test red on the placeholder build, snapshots
reviewed; a simulator check (T3 device tools) of `fixture-server --scenario behind-normal` on an iPhone SE and
`behind-note` on an iPhone 17 at AX5 and default: mark with its word, caution in the headline; else "Not verified".

**Verify with** (verbatim, Mobile row): First `df -h /`: under 15 GiB free, prune your own `mobile/ui/build` and
DerivedData or report. Kotlin/Native leaves `included*`, `cstubs*`, `protocols*`, `native_compiler_runInProcess_report*`
in `$TMPDIR` (~158 MB per iOS link; 26 GB in retro 023): the lead deletes those older than 60 min while no mobile build
runs, never with `./gradlew --stop`. `cd mobile && ./gradlew build --rerun-tasks --console=plain
-Dorg.gradle.jvmargs=-Xmx6g` (5–6 min warm; a cold build passes 600 s: `run_in_background`, output to a file, wait in
the foreground, retro 020; the iOS framework link runs out of the default 2 GiB heap; jvm + `iosSimulatorArm64Test`;
`:shared:jvmTest` alone is not a pass: Kotlin/Native rejects test names the JVM accepts, e.g. with `,`, retro 017).

**Out of scope:** `GcButtons.kt:104` and `GarminPages.kt:163` (same placeholder class, recorded, not changed); words;
Swift; `frontend/`, `backend/`, `tools/fixtures/` (the web builder owns them).

## Design review (ui-ux-designer, required for I1-I3)

On the builders' commits: web `behind-normal` Vandaag at 320 px and 390 px (the joined mark), `/food/add` with four
methods at 320 px and 1440 px, `/workouts` at 200, 320 and 1440 px; app B23 Vandaag default and AX5, the check-in morning
before/after on the SE and iPhone 17 (`behind-note`), Zoeken at AX5. Check the anti-pattern list; a word change goes
back to the architect.

## Architect at integration

`docs/user-tests/2026-12-02-backlog-plan.md` §5 status; `docs/next-levels.md`: the four items leave the open list, and
the `GcButton` "›" / Garmin "↗" placeholder breaks are added as one open item; the retro.

## Acceptance per item

- **I1:** at AX5 the app never ends a line with a mark whose word starts the next; the web the same at any width; the
  marks look and read as before.
- **I2:** on a check-in morning with `behind-normal`, the app's headline reads "Je HRV ligt vandaag flink onder je
  normaal." directly followed by "Je kunt gewoon trainen; houd het rustig als het zwaar voelt." on the SE and the iPhone
  17, and "Vertel het de coach" stays above the tab bar (or the builder's report decides it).
- **I3:** at 320 px Zoeken shows all four methods whole (2 + 2 when needed) and the hint ends in "…"; `/workouts` has
  no horizontal scroll at 200 px and no cut number.
- **I4:** the two R45 tests pass, and fail with the guard removed.

Lead: named by the lead in each spawn brief (never `main`).
