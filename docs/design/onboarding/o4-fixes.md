# O4 fix list (lead, 2026-12-06)

One combined list from the O4 reviews: web code review (R-W), web design review (D-W), app code review (R-A), app design
review (D-A). Rulings **E50-E58** (ADR 0033, commit cb127a15) are binding; §12 words are re-copied (commit ffce556f,
149 rows: new §12.2 `fn.notify.*`, §12.4 `optin.part.GOALS.beforeLast`, §12.5 the Weekplan-off coach texts). New
contract fixtures: `docs/adr/0033-fixtures/functions-all-on.json` (coach on) and `functions-all-on-coach-off.json`.
First step for every builder: `git merge onboarding/proposal` into your branch (it holds the rulings, words, fixtures
and main's CI changes). Every fix gets a test that fails without it (do a revert check and report it). Full review
texts: `.claude/handbacks/reviewer-a2f93fe5ac08e64f5.md` (R-W), `.claude/handbacks/ui-ux-designer-a3c647f2b24de6a83.md`
(D-W) and the app review files named in the app section.

## Both clients

- B1 (E58) a Functies write's 200 body goes into the shared store; no follow-up GET for the done line; every functions
  request is numbered and only a newer response applies; a GET sent before a write never overwrites it; only the newest
  save of a switch clears its optimistic value; a failed write changes nothing and sends one GET. Test: two PUTs with
  deferred responses and a GET answering between them (R-W M2).
- B2 the 409 GARMIN_CONNECTED line on `fn.noGarminAnswer` stays visible after the re-read turns the mode CONNECTED (a
  page-level result line, not inside the Garmin block). Test with a re-read that answers CONNECTED (R-W M3).
- B3 a failed background re-read keeps the page (load error only when there was never a view); focus and the done line
  survive (R-W S1).
- B4 `GET /api/functions` gets a timeout (10 s); on timeout all on (R-W S2).
- B5 focus returns to the row's switch after a successful Retry (R-W S3).
- B6 (E50) Weekplan off: the §12.5 rows replace `settings.coachNote.off`, `model.removeNote` (hint and confirm),
  `chat.offBody`, `optin.lead`, `setup.lede`; web `setup.continue` becomes `coach.toToday` to Vandaag.
- B7 (E51) Instellingen › Coach "Wat de coach van je weet": rows and form fields of an off function hidden per E51;
  saving sends hidden fields' stored values unchanged (test the PUT body).
- B8 (E52) Meldingen: `fn.settings.notify` only on Functies; Meldingen shows `fn.notify.hidden` /
  `fn.notify.hidden.garmin` per E52 (always under Soorten when a kind is hidden); the Details line composed as
  `fn.notify.details` from visible kinds (equals `notify.details.sub` with both; the toggle goes with neither).
- B9 (E53) PENDING Garmin block: no lead line.
- B10 (E54) the composed consent list uses `optin.part.GOALS.beforeLast` when GOALS is right before the last part;
  parity test gains that case.
- B11 (E57 app part / web part below) sign-out and change of user reset the functions store; nothing of the previous
  user's set is drawn.
- B12 the switch-row name is weight 600 on Functies (and flow step 2 later), not on Meldingen (D-W M3).
- B13 a hairline above "De coach" (D-W S1).
- B14 consent card at AX/200 %: each label stands over its value when the value cannot get its width; no overflow
  (D-W M2; web fix in D-W M2, app per D93 l.1507).
- B15 during an in-flight save the old reason line is hidden (D-W N2).
- B16 fixtures: `_base` byte-copies `functions-all-on.json` (web: drop the `$merge`/`$extends` on functions-found);
  `coach-off` scenario uses `functions-all-on-coach-off.json`; a `functions-waiting` scenario from
  `functions-waiting.json`.

## Web only

- W1 (R-W M1) save the test run: `npm test` output to a log file in your worktree and the counts in the hand-back.
- W2 (D-W M1) hidden-route page takes the column and offset of the page it replaces (no centring at 3440, no 6 px shift
  at 1440).
- W3 (E55) `id="garmin"` on the key card; `fn.connectGarmin` and the two "no sync" links (`TodayView.tsx`,
  `DailyDashboard.tsx`) go to `/settings#garmin`, scroll to the card once rendered, focus its heading.
- W4 (E57) one `gc-fn` cookie (three 0/1 characters, attributes as `gc-lang`); the root layout seeds the store from it
  for the server render and hydration; the localStorage key is removed on load; logout, logout-all and the login page
  clear the cookie and reset the store.
- W5 nits (R-W): `useToday.ts:27` answers the mode from the last fresh view (no second GET); remove unused `disabled`
  (Toggle) and `mode` (FunctionsSnapshot); `isView` checks `garmin`, `coachSends`, `coachOff` values (unknown parts
  dropped, never "undefined"); stray `await loadFunctions()` in Consent.test; `indexOf` order test fails on -1; spacing
  at `FunctionsSettings.tsx:61`, `lib/functions.ts:83`. Functies skeleton (lede band, three 76 px bands, one 48 px)
  (D-W N1); a little space above the Garmin block (D-W N3).

## App only

Review texts: `.claude/handbacks/reviewer-a019618ce48124de8.md` (R-A) and `.claude/handbacks/ui-ux-designer-a86ac4e9f3e5bcec3.md`
(D-A). Lead rulings E59 (pushed pages of an off function close) and E60 (unknown `coachSends` code → full
`optin.sends`), commit 7cea3d36, are binding.

- A1 (R-A M1) the SwiftUI shell follows the CURRENT store after every login/logout/user or server change:
  `ObserveVisibleTabs` / `ObserveFoodOn` (and anything else the `ShellBus` observes from `iosHost.stores`) go through
  `auth.generation` (`flatMapLatest`); a Kotlin test bumps the generation and asserts the observed keys follow the new
  store. This is also B11 for the app.
- A2 (R-A M2 = B2) the GARMIN_CONNECTED line survives the re-read (draw it outside the NONE/PENDING block); the test's
  re-read answers a CONNECTED fixture.
- A3 (R-A 3 = B1) cross-switch write order per E58 (a request counter; an older PUT answer never overwrites a newer
  one; a GET sent before a write never applies); test with two switches and out-of-order answers, and with a GET in
  flight during a PUT.
- A4 (R-A 4, 5 = B3, B5) keep the last view on a failed re-read; FocusRequester on the retried row (save Retry) and on
  the first switch (load Retry).
- A5 (E59) on a visible-set change drop every stack route with `RouteIsOff` (SwiftUI `paths`; Compose `weightOpen`,
  `foodPage` and kin); tests in Kotlin and Swift.
- A6 (E60) unknown `coachSends` code → full `optin.sends`; unknown `coachOff` codes dropped; test.
- A7 (D-A M1, M2 = B12) on Functies rows (`supportingOff != null`) the name is `Gc.type.bodyStrong`; the consequence
  and reason lines `Gc.type.subheadRegular` (15/21), the reserved height measured at that size. Other GcToggleRow
  callers unchanged.
- A8 (D-A S1, R-A 12) a row being saved is never disabled-looking: keep `enabled = true`; the store already ignores a
  second tap on a pending switch.
- A9 (D-A S3) one text inset for the Functies page's free text and the Plain button (16 dp at normal sizes, 0 at AX);
  "Ik" never clipped at AX5.
- A10 (D-A N2) air (`s8`) between stacked consent pairs at AX.
- A11 (R-A 8) tests: Meldingen PUT carries the hidden types' stored values and no `hidden`; a malformed 200 → all on;
  use `adr33-notifications-hidden-none` (NONE dividers) and `adr33-functions-none-known`; Swift tests for the `+`/⌘N
  hiding and `RouteIsOff` in `navigate`.
- A12 (R-A 9, D-A N4) snapshots: re-render SettingsSnapshotTest, NotifySnapshotTest and PlanSnapshotTest and report
  every changed PNG (root and the AX opt-in sheet are expected; anything else is a finding); add Functies shots
  `page-waiting`, `page-none-known`, `pending`, `done`, `failed`, `se-320`, `ipad`, and Meldingen with hidden rows.
- A13 (D-A N5 = B16) align the coach fixture with functions: `_base` functions = `functions-all-on.json` (coach on).
- A14 (R-A 10 → E52) Meldingen: `fn.notify.hidden` / `fn.notify.hidden.garmin` when a kind is hidden (your conditional
  rule matches E52 with the new words), `fn.settings.notify` only on Functies.
- Accepted as is (record only): the Compose chrome's startdoel door leaves Settings (R-A 13); `supportingOff` opt-in
  (R-A 15); no explicit GET timeout on iOS beyond the engine's 60 s (R-A 11) — but B4 asks 10 s: apply it if the
  existing client has a per-request timeout hook, else report.

## Deferred (next-levels)

- `chat.empty` and `chat.intro.body` mention parts that can be off (architect, open after E50).
- Web: `garmin.fact.revoke` and `nogarmin.later` say "Instellingen › Koppelingen" until the key card moves (ADR §14).
- (Corrected 2026-12-06: the 200 % coach-page overflow was the consent card's `.ch-optin-row`, fixed in web round 3;
  `fieldset.ui-seg` does not overflow.)
- Proposed anti-pattern (D-W): a state page that swaps in for a real page must take its exact column and offset.
