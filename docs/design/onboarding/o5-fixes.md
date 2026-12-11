# O5 fix list (lead, 2026-12-06)

From the O5 web review (`.claude/handbacks/reviewer-a6bdcc77ba40b6022.md`, code and PNGs). Lead rulings **E61-E63** (ADR
0033, commit 407de42b) are binding. New contract fixtures come from the backend (`docs/adr/0033-fixtures/`
`sync-status-backfill-*.json`, `status-first-sync.json`, `home-first-sync.json`, `onboarding-step-*.json`,
`functions-pending-unanswered.json`, `sync-post-*.json`); copy them byte-for-byte and drop the `$merge` and the
hand-made `POST_sync.json`. Every fix gets a test that fails without it (revert check, reported). Resource rules of
CLAUDE.md "Machine resources" apply.

## Web

- W1 (E62, review MUST 1) the strip's live region holds only the state sentence, written once per state change; test
  that a known-state re-render with daysIn 40 → 47 leaves the status text unchanged.
- W2 (E63, MUST 2) the preview iframe is mounted only at ≥ 900 px (test: no iframe below); the flow pushes its functions
  view and sync status into it (no GET after a switch, no own poll); no ink capsule in the preview.
- W3 (MUST 3) scenarios: `onboarding-pending` GET_status/GET_home from `status-checkin-none.json`; `onboarding-functions`
  and `onboarding-waiting` from `status-first-sync.json` / `home-first-sync.json`; strip shots from the backfill files
  (180 days). Re-shoot step 2 at 1440 and add one shot per strip state at 360 and Vandaag during the first sync (with
  `today.first` and `today.coachReading`) at 360 and 1440 (the gate must let a CONNECTED show:false scenario reach
  Vandaag with backfill active).
- W4 (E62) `strip.failed` uses Vandaag's sync failure words (or key-state words), never `lastRun.error`; test.
- W5 (E63) onboarding reads/writes: one counter; a read sent before the newest step write or finish never applies; a
  PUT/finish 200 with `show: false` closes the flow; test the focus-read race.
- W6 step 3 in flow mode: Primary first, then the Plain button (`.ob-actions` layout), same place as other steps.
- W7 focus after an accepted key → `garmin.next` (or the result line, tabIndex -1); after "Zet aan" → `coach.meet`.
- W8 step 3 starts from `view.coach.on` (resume shows `coach.onDone` + Kennismaken).
- W9 (E61) Vandaag re-reads status/home when `daysWithData` changes or `active` turns false; "Alles binnen" remembered
  per session across mounts; failed sync-status reads back off 10 s, 30 s, then stop; the flow's strip gets `onRetried`.
- W10 (E63) the `fn.example` Gepland row in the preview (D94 l.1564).
- W11 tests: PasswordForm → `/welkom` when show and → `next` when not; the `useFirstSync` active → inactive transition
  shows "Alles binnen" on Vandaag and a fresh mount does not.
- W12 `tools/stub/onboarding-seed.sql` (plan O5 item 3): reset the stub owner's two rows so the stub stack shows the
  flow; `-v done=1` restores. Do not run the stub stack.
- W13 nits: `welcome.lede` body ink; `welcome.time` foot ink2; "Terug" Plain ink 600 on the caption edge; key/expiry
  labels flush with the fact labels; `router.replace` after finish; one GET /api/functions on /welkom load (use the
  shell's store); the step-3 consent card without the raised panel (the page is the card, D94).

## Web round 2 (design review `.claude/handbacks/ui-ux-designer-abd1f4c889a5ce024.md`; all accepted by the lead)

- V1 (MUST 1) no FetchNow / its hint while `firstSync`; the check-in ask keeps the ink during the first sync; in the
  preview the ask draws as the outline capsule (no ink), `.v3-btn` hidden there. Both clients (class rule).
- V2 (MUST 2) `t.noSync` only for mode PENDING (never for CONNECTED or NONE).
- V3 (MUST 3) "Wat we al kennen": `NOT_IN_YET` = empty bar + `t.notInYet` ("Komt met je slaap"); accepted as a
  behaviour change for every NOT_IN_YET morning. Both clients.
- V4 (MUST 4, E62) `strip.failed`: key INVALID/EXPIRED → the key words + Plain `strip.connect` (flow: step 1 key form;
  Vandaag: `/settings#garmin`); other failures → `status.fetch.failed` + Plain `strip.retry`. Both clients.
- V5 (S1) steps 2-3: Terug, then the strip, then the caption (Terug in one place on every step). Both clients.
- V6 (S2) the Vandaag strip without a second gutter; V7 (S3) TopLine shows the date only while the strip is on Vandaag;
  V8 (S4) no strip inside the preview; V9 (S5) the preview neither plays nor consumes the D17 entrance (no
  `gc-verdict-day` write); V10 (S6) `.ob-flow .ch-optin-dl` takes the `.ob-facts` geometry.
- V11 fixtures: `first-sync`, `onboarding-functions`, `onboarding-waiting` use `sync-status-backfill-progress-learning.json`;
  onboarding scenarios get a coach profile with `weightDirection: null`; new `first-sync-coach` (functions-all-on, note
  NONE); first-sync scenarios get an Eten without a target and no strength advice (N3) — profile/food/strength files
  derived from existing contract fixtures, named in the README.
- V12 nits: `fn.example` caption 12/14 ink3, `.v3-fit-cap` to status.css; ticks filled = max(1, round(…)) once
  `daysIn > 0` (lead accepts the D94 amendment).
- V13 shots after the fixes (light; dark only where named), one run at a time, settle ≥ 400 ms before shooting: step2 at
  1440 and 3440; step2 PENDING 1440; vandaag-first 360/1440 (+ dark 360); first-sync-coach 360/1440; strip-failed 360;
  step 1 key 360; step 3 consent and coach-on result 360/1440; step 2 dark 360.
- Deferred: CONNECTED, never synced, first sync not active (e.g. 503 DISABLED) shows nothing on Vandaag (ADR §4 limits
  the strip to `active`).

## App (review `.claude/handbacks/reviewer-a64de009d6672fd1b.md`; lead ruling E64)

- A1 (MUST) step 1 keeps the Ja/Nee track above every sub-state except CONNECTED, selected from `garminAnswer`; UI test
  Nee → Ja shows the key form and sends `{"answer":"YES"}`.
- A2 (MUST) the step h1 uses `Gc.type.lede`.
- A3 (MUST) Welkom: a plain ruled list, no numerals.
- A4 (MUST) the iPad sidebar is the app's real sidebar (visible tabs without Instellingen, real icons and labels,
  hidden from VoiceOver), growing and shrinking with the switches; no stepper.
- A5 (MUST, E61) one first-sync poll job owned by FirstSyncStore (`start()` no-op while active), running only while a
  screen showing the strip is visible (like PlanStore.setVisible); restarted from `AppForeground` for CONNECTED after
  the backoff stopped; test: two starts → one GET per interval.
- A6 (MUST) tests that prove the claims: the E63 counter test opens the flow first and asserts `show` stays true; a UI
  test types a key → exactly one `PUT /api/garmin/key`, then exactly one `POST /api/sync`, field empty, `garmin.ok`
  shown, still step 1. Name the failing test for each revert.
- A7 the web round 2 items V1, V3, V4, V5 apply to the app (no FetchNow/pending body or its ink while `firstHeadline`;
  NOT_IN_YET = empty bar + `t.notInYet`; strip.failed key words + `strip.connect` / `status.fetch.failed` + retry;
  steps 2-3: back, strip, caption).
- A8 the step-2 iPad preview: the readouts' real empty words, `nog.ask` for NONE/PENDING (or render TodayRoot read-only
  from the flow's stores; designer re-checks after the reshoot); step 2 draws `fn.always`; the strip above the caption.
- A9 (E64) a failed foreground read keeps an open cover; update the test.
- A10 the model form in the cover asks before discarding a dirty form (Shell's `formDirty` + confirmationDialog).
- A11 snapshots use `sync-status-backfill-progress-learning` (180 days) and a profile without a direction; reshoot.
- A12 nits: expiry label no mid-word break at AX5 and key label flush; error haptic + `fn.retry` on failed Ja/Nee and
  direction writes; `landing` set before the write; `keySaved()` not on `FormOutcome.LEAVE`; one `/api/functions` read
  per flow, not per step; `integrationsNoModel` derived from `integrationsOff`; preview bar 0.5 pt `hair`.
- The simulator walk of the cover (back/edge swipe writes, Coach tab landing, model form, Safari sheet, logout) is done
  by the lead after this round, with the T3 device tools.

## Deferred

- Moving `backfill.active` onto `/api/home` (E61, ADR §14).
