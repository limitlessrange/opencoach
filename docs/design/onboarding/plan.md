# Onboarding, functions and the no-Garmin v1: build plan

- Status: **plan for the lead** (architect, 2026-12-05). Rulings: **ADR 0033** (`docs/adr/0033-onboarding-and-functions.md`,
  Proposed). Design: `proposal.md` (§2-§9, §14) and `voorstel.html`; owner answers `proposal.md` §12.1.
- Five batches. Each ends on `main` in a state that can ship on its own: backend batches are additive and invisible to
  today's clients (existing users are all on, completed); client batches only show what the backend already serves.
- Schema: `V46__onboarding_and_functions.sql` (O1), `V47__manual_entries.sql` (O2). The last applied migration is
  `V45__feedback.sql`; check again before O1 (`ls backend/app/src/main/resources/db/migration`).
- Words: ADR 0033 §12 (139 rows, dictionary `onboarding`) and §13 (62 rows, dictionary `nogarmin`), plus three rows
  F30 appended to ADR 0022 §10 (food). The consent parts of §12.4 compose exactly to today's `optin.sends` in NL and EN
  (checked 2026-12-05); a parity test keeps that true.
- Never in any batch: the real Garmin API in a test or script (WireMock only); a second writer or any reader of the
  Garmin key (ADR 0002); a weaker ADR 0002 §6 filter or CORS headers; a write call to Garmin; body data (height, birth
  year, sex, activity) in a model request, push, feedback, log line or exception message.

## Before O1 (lead, docs only)
1. The owner or lead accepts ADR 0033 (Status: Accepted, date). No owner question blocks it (see the end of this file).
2. The lead appends one dated amendment line per ADR listed in ADR 0033 §11 (0009, 0014, 0018, 0019 U21, 0021 R46, 0022
   F30 incl. the three §10 rows, 0024, 0025 A23, 0027 N5, 0031 §12), each pointing at the ADR 0033 section. Commit,
   then brief.
3. Design step (`ui-ux-designer`, docs only, may run while O1/O2 are built): design decisions **D92** (no-Garmin screens:
   Vandaag check-in first, Gewicht entry, Trainingen "Zelf ingevoerd" and its sheet, the startdoel form), **D93**
   (Instellingen › Functies, hidden routes, the consent card with "Staat uit"), **D94** (the flow: Welkom, steps 1-3,
   the week strip, the live tab bar and the wide preview) in `docs/design/v4/decisions.md`, and the sign-off of ADR 0033
   §12/§13 words (any change goes back to the architect as a ruling; words are frozen before O3). New glossary entry
   **functie / functies** in `docs/design/glossary-nl.md`. Proposed anti-patterns of `proposal.md` §13 go to
   `agent-os/standards/frontend/design-anti-patterns.md` through the lead.

## O1 · Backend: functions, onboarding state, first-sync progress, the server respects the switches
Visible result: none for today's clients (existing users are completed and all on). Unlocks O4 and O5.

**Lead foundation commit** (before the parallel spawns, `delegation.md` "Parallel implementers"): core types
`GarminMode`, `ActiveFunctions`, `OnboardingStep`, ports `GarminModes`, `FunctionsRepository`, `OnboardingRepository`,
`FunctionEvidence` with in-memory fakes; the V46 file per ADR 0033 §8; `DataTables.kt` `ONBOARDING_TABLES`.

**backend-implementer A: state and REST**
1. V46 per §8 incl. the backfill (existing users: completed EXISTING, all on). `AuthBootstrap` gives the users it creates
   the same rows (§2.1); `UserAdminService.create` writes nothing.
2. Core `OnboardingService` (step, finish, idempotent) and `FunctionsService` (`fix` once, `set`, the `why` table of
   §3.6, the defaults of §3.2), `GarminModes` adapter in `app` (key state + answer, §1), evidence queries (§3.2).
3. REST per §9: `GET/PUT /api/onboarding`, `POST /api/onboarding/finish`, `GET /api/functions`,
   `PUT /api/functions/{week|food|weight}`, `PUT /api/functions/garmin`; `GET /api/sync/status` `backfill` (§4).
4. Tests: I3 core property test (`FunctionsServiceTest`: a switch never changes without a `set`, evidence changes only the
   `why`); `OnboardingServiceTest` (resume, finish idempotent, step after finish ignored); app `OnboardingEndToEndTest`,
   `FunctionsEndToEndTest` (fix moments, 409 GARMIN_CONNECTED, 400s, check order), `SyncBackfillProgressTest` (newest
   first, daysIn = min of SLEEP/HRV, new watch: daysWithData < 14), V46 migration test (an existing user with a password
   is completed and all on; a user still on an initial password without data gets nothing). Contract fixtures from the
   strict shape tests into `docs/adr/0033-fixtures/` (onboarding views, functions views for CONNECTED with evidence,
   WAITING, PENDING, NONE; sync status with backfill).

**backend-implementer B: the server respects the switches and the mode** (starts on the foundation commit)
1. `PlannerContexts.context` and `CoachContext.toMap`: §3.3 key omissions per function, `functionsOff`, mode keys; the
   prompt rules (chat, planner, note).
2. `ChatTools.specs` / `HubTools` / `BuilderTools`: tools not offered; the dispatcher refuses an off tool (`TOOL_OFF`);
   `show_link` routes; `update_profile` field refusals.
3. `coachSends` / `coachOff` composition (§3.4) as a core function used by `GET /api/functions`.
4. `NotificationPlanner.active`: T2/T5/T1/T4 held per §3.3; `GET /api/notifications/settings` `hidden`.
5. Week planner: Sunday draft skipped (`CoachScheduler`), no adjust proposals with Weekplan off; no meal planning or
   Mealie writes with Eten off; S2 training adjustment 0 with Weekplan off.
6. `SetupService` steps per §3.3; `GET /api/coach/note` answers NONE while the backfill is not complete (N5).
7. Tests: I4 `CoachContextFunctionsTest` (8 subsets × 3 modes, key oracle written in the test, tool specs, no off key in
   the serialized request), the I5 additions to the `NotificationPlanner` property test, `SetupService` cases, planner
   cases (no draft, no meals), the note-waits case. All-on must leave every existing context test unchanged.

**test-writer** (after A and B merge into the lead branch, own worktree): `CrossUserIsolationTest` for every O1 endpoint
and field (onboarding, functions, the Garmin answer, sync status `backfill`, notification settings `hidden`), the app
row-count test of I3 (toggle each switch off and on: every
table of `DataTables.kt` keeps its count), compatibility: `GET /api/home` and `/api/status` unchanged for an all-on
CONNECTED user (byte-for-byte against a pre-change capture).

**Acceptance.** ADR 0033 §2.1, §3, §4, §9 (O1 endpoints) hold; I3, I4, I5 property tests exist, ran and pass, with a
revert check each (remove the filter or the guard → the test fails; quoted in the hand-back); failure modes tested per
§9's error list and check order; no client file changed.
**Verify with:** `cd backend && ./gradlew build test --rerun --console=plain` (counts from
`*/build/test-results/{test,scenarioTest}/*.xml`; Docker down = "app tests did not run").
**Review:** `reviewer` with `model: opus` (migration, REST contract, > 400 lines). No design review (no UI).
**Owner on the iPhone afterwards:** nothing should change. Vandaag, Eten, Week, the coach and the morning note look as
the day before; Instellingen has no new row yet.

## O2 · Backend: the no-Garmin v1 on the server
Visible result: none for today's clients. Reachable through the API by any user without a key (PENDING). Unlocks O3.

**Lead foundation commit:** V47 per §8 (three tables, the `food_target_day` source check incl. BODY after checking the
constraint name), `MANUAL_TABLES` in `DataTables.kt`, core ports (`ManualWeights`, `ManualWorkouts`, `BodyProfiles`) with
fakes, `ExpenditureSource.BODY`, `WeightReading.source`, the three F30 rows in ADR 0022 §10 (if not done before O1).

**backend-implementer A: the check-in call and manual weight**
1. `CallInput.checkinOnly`, `Call.basis`, `TodayCall.decide` per §5.2; `CallAssembler` sets it from `GarminModes`;
   `CallResponse.basis`; the coach context's `todaysCall.basis`.
2. Manual weight per §5.3: `PUT/DELETE /api/weight/manual/{date}`, `WeightQueries` union, `dailyValues` precedence,
   `GET /api/weight` `canEnter` and point `source`; Week `weighIn: DONE` from either source; T2 default.
3. Tests: I2 `TodayCallCheckinOnlyPropertyTest` (oracle table in the test; Garmin-basis results equal the pre-change
   function on the existing cases); `ManualWeightEndToEndTest` (409 when connected, 400 kg/date, one per day, Garmin wins
   on its day, delete always works, the trend/slope see manual weigh-ins); fixtures `docs/adr/0033-fixtures/` (status
   with basis CHECKIN in each §5.2 row, weight with manual points).

**backend-implementer B: body data and the calorie start**
1. `BodyEstimate` (pure) per §5.4; `ExpenditureEstimator` (order, clamp, seed, kept fallback) and `TargetCalculator`
   (`B` fallback for the floor), `TargetService` wiring, `targetNeeds`.
2. `GET/PUT/DELETE /api/food/body` with `BODY_INVALID` / `BODY_UNDER_18`; redacting `toString`.
3. Tests: I1 `BodyEstimatePropertyTest` + the extended S2 property test + `ExpenditureEstimatorBodyTest` (hand-over without
   a jump, clamp to ±25 % of `E_b`, a Garmin `E_g` takes over after 4 of 7 days), `BodyTargetEndToEndTest` (no body →
   `targetNeeds: BODY`, stale weight → `WEIGHT`, under 18, delete), the I4 addition "no body value in any outbound
   request" (captured model request + logs); fixtures (food with a BODY target, `targetNeeds` BODY and WEIGHT).

**backend-implementer C: manual workouts**
1. `POST/PUT/DELETE/GET /api/workouts/manual` per §5.5 and §9 (409 when connected, the `planItem` link in one
   transaction with the existing status paths, the revert on delete).
2. Feeds: Verloop `weeks[].sports` counts and distance; coach `history.last14Days` and `get_activities` rows with
   `source: MANUAL` and no id; the fallback planner's usual week.
3. Tests: `ManualWorkoutEndToEndTest` (validation per field, another user's id is 404, plan row and occurrence links,
   delete reverts a still-DONE item and leaves a re-planned one alone, `GET /api/workouts/{id}` never resolves a manual
   id), I7 (no write method reaches the Garmin WireMock; a sync never touches the manual tables), a Verloop count test, a
   coach-history test; fixtures (manual list, Verloop week with a manual run).

**test-writer:** `CrossUserIsolationTest` for every O2 endpoint and table; V47 migration test (the BODY source accepted,
old rows intact).

**Acceptance.** ADR 0033 §5.2-§5.5 and the O2 part of §9 hold; I1, I2, I7 exist, ran and pass, each with a revert check;
every consumer of `ExpenditureSource` in `backend/` handles BODY; the web and app consumers are listed for O3 (§5.4).
**Verify with:** as O1. **Review:** `reviewer` `model: opus` (migration, safety invariants, contract). No design review.
**Owner on the iPhone afterwards:** nothing should change for the owner's account (still CONNECTED, call basis GARMIN).

## O3 · Clients: the no-Garmin screens (web + app)
Visible result: a user without a key gets a day advice from the check-in, can enter weight and workouts, and gets a
starting food target. Reachable by any keyless user (PENDING); the "Zonder Garmin" top line appears once a user's answer
is NO (settable from O4).

Start condition: O2 on `main`, D92 and the §13 words signed off, `docs/adr/0033-fixtures/` committed. Words via
`node tools/words.mjs docs/adr/0033-onboarding-and-functions.md --section 13 --web frontend/lib/i18n --web-file nogarmin
--app mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/i18n/NoGarminDict.kt` (add the two marker lines once),
then the ADR 0022 §10 run for the three F30 rows.

**frontend-implementer (web)**
1. Vandaag per §5.1/§5.2: `call.basis` CHECKIN headlines (`nog.ask.*`, `nog.good.*`, existing level words +
   `nog.honest`); mode NONE chrome (top line, no banner, no domain answers or doors, no Wat werkt door); PENDING keeps
   the banner.
2. Gewicht: entry field (`canEnter`), delete per point, `nog.weight.*`, `nog.weight.fromGarmin` after connecting.
3. Trainingen: the "Zelf ingevoerd" group, the entry/edit sheet, delete with confirm; Week and Vandaag "Gedaan" open the
   sheet prefilled for mode ≠ CONNECTED, "Alleen afvinken" keeps the PATCH; Verloop's `nog.verloop` line for NONE.
4. Eten: target source BODY (the F30 words), `targetNeeds` doors (`nog.body.door`, `nog.body.needsWeight`), the body form
   page (`nog.body.*`) incl. its weight field writing through the manual-weight endpoint.
5. Fixture scenarios `no-garmin`, `no-garmin-good`, `no-garmin-food` (files copied from `docs/adr/0033-fixtures/`),
   README section "Onboarding". Parity test `tests/noGarminWordsParity.test.ts`; the F30 rows in the food parity test.
6. Tests: each §5.2 row renders its words; entry forms map every 400 `field` to its word; 409 hides the field; an unknown
   `source` reads as NONE.

**mobile-implementer (app):** the same six items in the app (shared stores and text, ui screens, `NoGarminDict`,
`NoGarminWordsParityTest`), JVM snapshots of each new screen at default size and AX5, light and dark.

**Acceptance.** Every §5.2 row on both clients with identical words; manual weight, workout and body form round-trips
against the fixture server and then against the real backend (lead's integration check); nothing changes for a
CONNECTED user (existing snapshots unchanged).
**Verify with:** web `cd frontend && npm run lint && npm run typecheck && npm test && npm run build`; UI
`node tools/screenshot.mjs <url> --widths 360,1440,3440 --schemes light,dark --out <dir>` (also 320 for the forms); app
`cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g`.
**Design review** (`ui-ux-designer`, one combined fix list with the code review): Vandaag NONE before and after the
check-in (energy 4, energy 1, a PAIN BAD spot), Gewicht with manual points and the entry field, Trainingen with the
group and the sheet (AX5, 320 px), the body form, the Eten target with source BODY; anti-pattern "a greyed-out score or an
empty tile for a user without the device".
**Owner on the iPhone afterwards:** in Beheer create a test user without a key and log in with it on the iPhone. Vandaag:
check in with energy 4 → "Je voelt je goed. Doe wat je van plan was." with "Zonder Garmin zeggen we niets over je
herstel of je slaap."; enter today's weight on Gewicht; enter a 30-minute run in Verloop › Trainingen; in Eten set the
startdoel (height, birth year, "Zeg ik liever niet", Vooral zittend) and see a dagdoel "geschat uit je lengte, leeftijd
en gewicht". The owner's own account looks unchanged.

## O4 · Clients: Instellingen › Functies, hiding, the consent card (web + app)
Visible result: every user (the owner too) gets Instellingen › Functies; "Uit" hides tabs and Vandaag parts; the coach
consent shows "Staat uit". A keyless user can say "Ik heb geen Garmin" (mode NONE).

Start condition: O1 and O3 on `main`, D93 and §12.2/§12.4 words signed off. Words via `node tools/words.mjs
docs/adr/0033-onboarding-and-functions.md --section 12 --web frontend/lib/i18n --web-file onboarding --app
mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/i18n/OnboardingDict.kt` (all of §12 at once; O5 uses the
rest).

**frontend-implementer (web)**
1. Shell (`AppShell.tsx`): reads `GET /api/functions` before drawing the sidebar; hides Eten/Week and the header `+`; re-
   reads on focus and after writes; a non-200 means all on.
2. Vandaag: hides the Gepland row and draft door, the Eten readout, the Gewicht readout and door per §3.3.
3. Hidden routes (`/food…`, `/week…`, `/gewicht`): the `fn.hidden.*` page.
4. Instellingen: the Functies group and page per §3.5 (switch rows with `why`, the coach row, the Garmin line and
   `fn.noGarminAnswer`, the `fn.bodyData` door, the notify footnote, save-failed handling).
5. Meldingen: rows in `hidden` are not shown. Coach page and consent card: the composed `coachSends`, "Staat uit",
   `optin.offNoPlan`.
6. Fixture scenario `functions-off`. Parity test `tests/onboardingWordsParity.test.ts` incl. "the twelve parts compose to
   ADR 0021's `optin.sends`".

**mobile-implementer (app):** the same in the app: the tab enum becomes the visible set (⌘1-n follow), the `+` and its
long press hidden with Eten off, `SettingsScreen` group and page, Meldingen, the consent card; `OnboardingWordsParityTest`;
snapshots of Functies (all on, Eten off with a FOUND line, NONE) at default and AX5.

**Acceptance.** Turning each function off and on hides and restores exactly ADR 0033 §3.3's client parts on both
clients; nothing is hidden for a non-200; the composed consent equals today's text with all on.
**Verify with:** as O3. **Design review:** Functies page (all four `why` states, NONE, PENDING), the tab bar and sidebar
with 3, 4 and 5 tabs (iPhone SE, iPad, web 360/1440/3440), Vandaag with Eten and Weekplan off, a hidden route, the
consent card with "Staat uit".
**Owner on the iPhone afterwards:** Instellingen › Functies shows "4 van 4 aan". Turn Eten off: the Eten tab and the `+`
go, Vandaag has no Eten row, and the coach, asked "wat heb ik vandaag gegeten?", says Eten staat uit and where to turn it
on. Turn Eten on: tab and history are back. On the test user of O3: "Ik heb geen Garmin" → Vandaag's top line ends in
"Zonder Garmin" and the banner is gone.

## O5 · Clients: the flow (web + app)
Visible result: a new user goes through Welkom and the three steps; existing users never see it.

Start condition: O4 on `main`, D94 signed off.

**frontend-implementer (web)**
1. `/welkom` per ADR 0033 §2 (steps, writes, step-1 sub-state, resume on focus, two columns ≥ 900 px with the live
   Vandaag preview); after login/password go to `/welkom` when `show`; remove the after-login `/setup` offer
   (`LoginForm.tsx` `SETUP_CHECK_KEY`).
2. Key success calls `POST /api/sync` once; the week strip (§4 states) in steps 2-3 and on Vandaag; `today.first` and
   `today.coachReading` per §4.
3. Fixture scenarios `onboarding-new`, `onboarding-functions`, `onboarding-waiting`, `onboarding-pending`;
   `tools/stub/onboarding-seed.sql` (resets the stub owner's two rows so the stub stack shows the flow; re-running with
   `-v done=1` restores them) — the brief grants this one `tools/stub/` file.
4. Tests: each step's writes and its failure line; resume at every step; finish from each exit; the strip's state table.

**mobile-implementer (app):** the full-screen cover in the SwiftUI shell over the Compose steps (iPad two columns), the
same writes and states, haptics per proposal §6, VoiceOver labels per §7 (the caption in the heading label, the preview
tab bar hidden with a polite announcement); snapshots of every step at default and AX5; a simulator walk against the
fixture server (T3 device tools).

**Acceptance.** A new user completes the flow on each client along both paths (Ja with key, Ja later, Nee); killing the
app at step 2 and opening the web resumes at step 2; an existing user never sees it; the owner's account is unaffected.
**Verify with:** as O3. **Design review:** every step on iPhone SE, iPhone 17, iPad and web 320/1440/3440, light and dark,
AX5 and Reduce Motion; the strip states; Vandaag during the first sync; anti-patterns of `proposal.md` §13.
**Owner on the iPhone afterwards:** in Beheer create a new user; log in on the iPhone: new password → Welkom → "Nee" →
"Zonder Garmin" → Functies (Weekplan aan, Eten and Gewicht uit) → De coach "Later" → Vandaag asks how you feel. A second
new user: "Ja" → "Later koppelen" → Functies says "Nog geen Garmin gekoppeld". Stop a third new user at step 2 on the
iPhone, open the web: same step. The owner's own login shows no flow.

## Integration and done (lead, after O5)
Real frontend against the real backend on the merged `main` (own ports), both no-Garmin paths and the Garmin path on the
stub stack (`docker compose --profile stub up -d --build garmin-stub postgres-stub backend-stub frontend-stub`, then
`tools/stub/onboarding-seed.sql`); `docker compose --profile app up` smoke test; CI green on the branch and on main
through `publish` (`delegation.md` "To main"); final cross-module review `model: opus`; `docs/next-levels.md` (the later
items of ADR 0033 §14, deferred should-fixes); README; ADR 0033 Rulings filled; retro `docs/retros/NNN-onboarding.md`.

## Owner questions
None blocks the work. Two choices are made in ADR 0033 that the owner may overrule later without rework of the rest:
1. **Manual weight and workouts close once a Garmin is connected** (entered data stays). *Why:* Garmin Connect has its
   own manual entry that syncs, and two sources for the same day would double up. *Alternative:* keep entry open for
   everyone, with Garmin winning per day.
2. **Manual strength sessions count as sessions, not in Kracht progression** (no per-set entry in v1). *Why:* per-set
   entry is a feature of its own (exercise picker, sets, kg). *Alternative:* a later batch "sets by hand".
