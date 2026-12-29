# Energie: build plan

Contract and rules: `docs/adr/0034-energy-balance.md` (ADR 0034). Owner go given 2026-12-06 (the owner asked for it to be
built as a Whoop replacement for energy level): the lead runs these batches tonight, one after another, without a
further go. The ADR's open questions Q1-Q7 use their defaults; none blocks a batch.

## Ground rules for every batch
- **One builder at a time, at most two agents** (CLAUDE.md "Machine resources"). The designer (E7) may run next to a
  backend builder; it reads code and takes screenshots one at a time, it never builds. Reviewers read, they never build.
- **Heavy jobs:** a builder runs only the test classes it added or changed (`--tests …`, `--max-workers=2`), never the
  full build. Before any heavy job: `ps` for gradle / java / xcodebuild from any session; wait if one runs. The lead runs
  the full verification once per milestone, serially, on the merged tree (CLAUDE.md "Verification").
- **Per batch:** brief (`process/delegation.md`, naming the heavy job allowed) → builder → `reviewer` (opus for E1, E3,
  E6, E9: they touch Garmin calls, the push planner or the effect engine) → `ui-ux-designer` review for every UI batch
  → must-fixes resolved → merge. Every new `/api` route gets its `CrossUserIsolationTest` case in the same batch.
- **Never:** a real Garmin call (WireMock and the stub only), reading the key, editing an applied migration, words that
  are not in ADR 0034 §12 (the designer adds rows to §12 by a dated amendment first).
- Migrations: V49-V52 are reserved as below. E1b takes the next free number when it runs.

## Milestones
| Milestone | Batches | Then |
|---|---|---|
| M1 The curve is live | E1 | deploy; the lead reads the count line (feasibility answer); E1b only if chunks works |
| M2 Web MVP | E2-E8b | full backend + frontend verification, CI to main, deploy, iPhone check by the first users, retro |
| M3 Whoop part on the web | E9-E10 | full verification, CI, deploy, iPhone check |
| M4 Native parity | E11 | mobile verification, CI, deploy, retro of the whole spec, ADR 0034 status note |

## Batches

### E1 The curve (backend + stub) — M1
**Goal:** every Body Battery report asks Garmin for a finer curve (`chunks=96`), logs how many points came back (counts
only), and every daily summary of today records Body Battery's latest value as our own timestamped sample.
**Modules:** garmin-client (param on `bodyBatteryReports`), app (`GarminClientDataSource` count line and `latestValue`
mapping, `SyncProperties`/config `garmincoach.sync.body-battery-chunks`), core (`DailySummary.bodyBatteryLatest`,
`ProgressSnapshot`, `ProgressRecorder` equality), stub (`chunks` curve, `latestValue` = last point), fixtures.
**Migration:** `V49__body_battery_latest.sql` (ADR §9).
**Tests (behaviour names):**
- garmin-client: `the Body Battery report sends chunks when configured`; `the Body Battery report sends no chunks when
  it is 0`; `a chunked Body Battery fixture passes the contract test` (`FixtureContractTest`).
- app (WireMock / adapter): `a chunked report keeps each interval's low and high as separate samples`; `the report
  count line carries counts only` (log capture: no level, no date, no key); `today's summary maps bodyBattery.latestValue`.
- app (`@PersistenceTest`): `V49 adds a nullable body_battery_latest`; `a snapshot with only a changed latest value is
  recorded`; `an unchanged latest value is not a new snapshot`; `a re-synced chunked day replaces the day's samples`.
- core: `Body Battery at wake picks the nearest of many points` (ADR 0004 rule unchanged, denser input).
- stub: `with chunks the stub returns up to two points per interval up to now`; `without chunks the stub output is
  unchanged` (existing scenario and determinism gates stay green); `today's latestValue equals the curve's last point`.
- Slaap chart clients: none in this batch (contract unchanged); noted for E8b/E11 snapshot of a 192-point day.
**Heavy job:** `:garmin-client:test`, `:core:test --tests …`, `:garmin-stub:test --tests …`, then the touched app test
classes (Testcontainers). One at a time.
**After merge:** lead deploys (main + CI + Dockwatch) and reads the backend log: `Body Battery report: chunks=96, …
points per day …` and `bodyBatteryLatest present|absent`. Record the counts (no values) in the retro pack.

### E1b Re-fetch the Body Battery history (backend; conditional) — after M1
**Run only when** the count line shows more than 6 points per full day. Otherwise skip, keep own samples, and record
"chunks gave no finer curve" in `docs/next-levels.md`; a 4xx on `chunks` → set `body-battery-chunks=0` on the server and
register the observed deviation (`spec-deviations.md` + patch + fixture).
**Goal:** one migration deletes each user's `BODY_BATTERY` row in `sync_state` (ADR §3.2) so the next run backfills it
with chunks.
**Modules:** app (migration only). **Migration:** next free number at that time.
**Tests:** `the re-fetch migration removes only BODY_BATTERY sync state rows`; `a run after it backfills Body Battery
newest first and keeps the other streams' coverage` (WireMock); check that the startup-skip rule (ADR 0001 A2.5) simply
runs one full sync after the deploy.
**Heavy job:** the two app test classes.

### E2 Function switch, consent, medication, display, wipe (backend) — M2
**Goal:** Energie exists as a fourth switch that cannot be turned on without consent; the medication answer, the
threshold, "Grote letters en veel contrast" and the start screen are stored per user; "Wis mijn energiegegevens"
deletes exactly the Energie rows.
**Modules:** core (`FunctionName.ENERGY`, `ActiveFunctions.energy`, `FunctionsService` consent gate, `EnergySettings`
service, `DisplayService`, wipe use case, ports), app (`JdbcFunctionsRepository`, new repositories, controllers
`/api/functions/energy`, `/api/display`, `/api/energy/consent`, `/api/energy/settings`, `DELETE /api/energy`, the
`gc-display` cookie on display responses), `DataTables.kt` `ENERGY_TABLES`.
**Migration:** `V50__energy_function.sql`.
**Tests:**
- core: `Energie is off by default for every mode`; `switching Energie on without the current consent is refused`;
  `switching Energie off never needs consent`; `the start screen is Vandaag while Energie is off and comes back when it
  is on`; `a consent for another version is a mismatch`; `a second consent keeps the first acceptedAt` (property test
  extension of ADR 0033 I3: switches never flip, nothing is deleted by a `set`).
- app: `V50 gives existing users Energie off`; `GET /api/functions shows energy and onCountAll and keeps onCount`;
  `PUT /api/display sets the gc-display cookie`; `startScreen ENERGY while Energie is off is 409`; `the wipe deletes
  exactly the Energie rows and keeps Garmin data` (EB3, all `DataTables`, two users); `the wipe turns Energie off and
  resets an Energie start screen`; `every Energie write without consent is 409` (EB5); `CrossUserIsolationTest` cases.
**Heavy job:** `:core:test --tests …`, then the app classes above.

### E3 The 15-minute energy pull (backend) — M2
**Goal:** for users with Energie on and a current consent, today's summary is fetched about every 15 minutes in
daytime and today's Body Battery report when the latest value changed, inside every ADR 0001 A1 rule.
**Modules:** core (`SyncService.refreshBodyBatteryToday`, the pause check for these snapshots, `SnapshotOutcome`
carries "Body Battery changed"), app (`SyncScheduler.snapshotFor` chooses the max age; reads functions + consent; config
`garmincoach.sync.energy-pull.{max-age,from,until}`; push evaluation after a refresh with a new point).
**Migration:** none.
**Tests:**
- core: `an Energie user gets at most two Garmin calls per 15 minutes in the window` (EB4, a simulated day); `outside
  the window only the hourly snapshot runs`; `no call while light calls are paused`; `a held refresh calls nothing and
  is no attempt`; `the report is fetched only when the latest value changed or for the first snapshot of the day`; `a
  rate-limited refresh starts the shared pause`; `a refresh writes no sync run and no sync state`; `a rejected key in a
  refresh is marked as in a run`.
- app: `the scheduler uses 15 minutes for an Energie user and 55 for others` (two users, one tick); `a user without
  consent keeps the hourly snapshot`; `the push evaluation runs after a refresh with a new point and not without`;
  `the energy-pull properties bind and a max age under 10 minutes fails at startup`; end-to-end (WireMock): `a new
  Body Battery point between two ticks is stored without a sync run row`.
**Heavy job:** `:core:test --tests …`, then the scheduler and end-to-end app classes.

### E4 One-tap log and the daily check (backend) — M2
**Goal:** moments with fixed or own categories, own categories with a limit, and the 1-5 fatigue check with the
optional over-limit answer can be written, edited and deleted idempotently.
**Modules:** core (`EnergyMoment`, `EnergyCategory`, `FatigueCheck`, validation, ports), app (repositories,
`/api/energy/categories`, `/api/energy/moments/{uuid}`, `/api/energy/check/{date}`).
**Migration:** `V51__energy_log.sql`.
**Tests:**
- core: `a moment is accepted for today and yesterday only`; `a moment in the future beyond five minutes is refused`;
  `a moment has exactly one category`; `the sixth own category is refused`; `a used own category is archived, an unused
  one deleted`; `an archived own category is refused for new moments`; `a check level outside 1-5 is refused`.
- app: `putting the same moment twice stores one row`; `a moment's local date follows the sync zone across midnight
  and DST`; `own category names are unique per user case-insensitively among active ones`; `the check keeps one row per
  day and the last answer wins`; `V51 constraints refuse a moment with both or neither category`; isolation cases.
**Heavy job:** `:core:test --tests …`, then the app classes.

### E5 The day view (backend) — M2
**Goal:** `GET /api/energy/day` returns the merged curve, the current value and its age, the own-normal comparisons,
the moments, Garmin's events, the check and the night/day rows, with the four states.
**Modules:** core (`EnergyCurve.build`, `EnergyDayService`, `EnergyQueries` port), app (`JdbcEnergyQueries`,
`web/EnergyResponse.kt`, controller), contract fixtures `docs/adr/0034-fixtures/` from a strict shape test.
**Migration:** none.
**Tests:**
- core: `EnergyCurve` property test (EB2); `a fine Garmin curve is used with the newest own point appended`; `a coarse
  curve keeps the night from Garmin and the day from own samples`; `one point per quarter hour at most`; `usual at this
  time needs seven days and uses the 25th and 75th percentile`; `a value older than 60 minutes is stale`; `no Garmin
  gives NO_GARMIN with logs and check`; `missing consent reads nothing else`; `medication yes greys resting HR and HRV`.
- app: `the day view of a seeded day matches the contract fixture` (writes `docs/adr/0034-fixtures/*.json`);
  `dates outside the last 28 days are 400`; `the day view never shows another user's moments`.
**Heavy job:** `:core:test --tests …`, then the app classes.

### E6 The low-energy push T6 (backend) — M2
**Goal:** a push when a fresh value crosses below the person's threshold, at most once a day, never in quiet hours,
first in priority, honest about the time.
**Modules:** core (`PushType.ENERGY_LOW` first, `NotificationScope` energy, `PushCandidates.energyLow`, words, the
snapshot gains today's line), app (`notification_settings.type_energy_low`, `NotificationResponse` `types.energyLow`,
`hidden`, ledger type).
**Migration:** `V52__energy_low_push.sql`.
**Tests:**
- core: the ADR 0031 §2 property test gains EB1 (stale, no crossing, quiet hours, DST, once a day, scope); `T6 goes
  before T4 when both are due`; `a value that recovers and drops again gives no second push that day`; `waking up below
  the threshold gives no push`; `the body names the time and the level only with details on`; the never-list test
  covers T6 in both languages; the push words table parse includes §12.5.
- app: `V52 accepts ENERGY_LOW in the ledger`; `energyLow is hidden while Energie is off`; end-to-end (WireMock + fake
  push sender): `a dip seen by the energy pull sends one T6 in the same tick`.
**Heavy job:** `:core:test --tests …`, then the app classes.

### E7 Design (ui-ux-designer, opus) — M2, may run next to E2-E6
**Goal:** the screens and the remaining words before any client work, for the MVP **and** the insights, so one design
covers both: Energie day view (all states), chart, log grid sheet + undo, own-category form, consent sheet, medication
screen, check card, yesterday, Instellingen › Energie (threshold, medication, push switch, wipe with confirm),
Instellingen › Weergave, the Functies/flow rows, the Welkom large-text row; the outlook line and its detail, the marker
detail with the moment effect, "Wat je ziet in je gegevens". Plus a large-text pass over the existing screens with the
token set of ADR §1.5 (what breaks, the smallest fix per screen).
**Output:** `docs/design/energy/` (proposal, screenshots at 360 and 1440, light/dark, large text on/off) and a dated
amendment of ADR 0034 §12 with the added word rows (lead commits it). Follows `docs/design/direction.md` and
`design-anti-patterns.md`; the L5 rules of ADR §11.2 are acceptance criteria.
**Heavy job:** none (fixture server screenshots one at a time; stop the server after).

### E8a Web: shell, settings, consent (frontend) — M2
**Goal:** a person can turn Energie on (consent, medication), choose it as start screen and switch on large text; the
web follows the person's choices everywhere.
**Modules:** frontend (`AppShell` tabs and the compact six-tab rule, `manifest.ts` `start_url` `/?launch=1` and the root
redirect, `gc-display` cookie → `data-display`, the large-text tokens in `globals.css`, Instellingen › Weergave and ›
Energie, Functies row + consent sheet + medication, flow step 2 row and Welkom row, Meldingen `energyLow` row,
`lib/api.ts`, dictionaries `lib/i18n/{nl,en}/energy.ts` generated by `node tools/words.mjs docs/adr/0034-energy-balance.md
--section 12 …`, parity test `tests/energyWordsParity.test.ts`), fixture scenarios in `tools/fixtures/` (`_base` energy off;
`energy-consent`, `energy-med`, `energy-large`).
**Tests (Vitest):** `the Energie tab shows only when the function is on`; `the start screen opens Energie only on a
launch`; `the Vandaag tab always shows Vandaag`; `large text sets data-display on the first paint from the cookie`;
`switching Energie on opens the consent first`; `a refused switch shows the consent again`; `the wipe needs a second
step and shows what stays`; `six tabs on a narrow screen move Week to Vandaag's Gepland row`; reads/writes/polls rules
(deferred responses out of order, a GET during a PUT); words parity.
**Heavy job:** `npm run lint && npm run typecheck && npm test` (no `npm run build`: the lead runs it at M2).
**Review:** `reviewer` + `ui-ux-designer` (screenshots of the fixture scenarios).

### E8b Web: the Energie screen (frontend) — M2
**Goal:** the day at a glance: number with "rond 14:20" and the age, one comparison sentence, the simple chart with the
threshold and big markers, "Wat deed je?" with one-tap logging and undo, own categories, the check, yesterday, the
night/day rows, every state; polled every 5 minutes while visible.
**Modules:** frontend (`app/energie/`, `components/energy/`, `lib/api.ts`, format helpers for "rond {time}" and the
age), fixture scenarios `energy-day`, `energy-fine`, `energy-stale`, `energy-no-garmin`, `energy-new` (copied from
`docs/adr/0034-fixtures/`, never hand-made).
**Tests (Vitest):** `one tap stores a moment at now with a client id and offers undo for ten seconds`; `a retried tap
does not log twice`; `the chart draws one line, the threshold and one marker per moment`; `the chart has a text
alternative`; `a stale value shows the age and the stale line`; `no Garmin shows logging and the check only`; `the
check card moves up after 16:00`; `medication greys resting HR and HRV with the note`; `the poll stops when the screen
is hidden`; `a changing number is never announced`; the Slaap chart renders a 192-point day.
**Heavy job:** `npm run lint && npm run typecheck && npm test`.
**M2 close (lead):** full backend verification (`./gradlew build test --rerun`, ~4 min) then the frontend's full
command incl. `npm run build`, serially; CI on the branch, main through `publish`; deploy; `docker compose --profile
stub` smoke of `/energie`; the owner's iPhone check and a tester's PWA install (fresh "Zet op beginscherm" for the new
`start_url`); retro (`docs/retros/NNN-energy-mvp.md`).

### E9 The Whoop part (backend) — M3
**Goal:** the morning outlook from the person's own baseline, the "what goes with what" cards over logs, journal items
and Garmin events, and each moment's effect on the curve (ADR §10).
**Modules:** core (`EnergyOutlook`, `EnergyPatterns` as a new caller of the ADR 0010 §3 engine, `MomentEffect`,
`EnergyQueries` reads for 56 days), app (`/api/energy/patterns`, `outlook` and `effect` in the day response, contract
fixtures). **Migration:** none.
**Tests:**
- core: EB7 property test (WITH/WITHOUT only from logging days, disjoint, 5/5 minimum, equal to the engine on the same
  sets); EB8 property test (monotone, medication-independent, LEARNING/WAITING); `the outlook leaves out HRV and resting
  HR with medication`; `the outlook shows no level before 14 nights`; `likeToday needs five mornings of the same
  level`; `a moment's effect needs a point on both sides`; `the usual drop needs seven days`; `Garmin naps count as an
  item without logging`; `an archived own category keeps its card`; `the effect engine's existing cards are unchanged`
  (the ADR 0008/0010 tests run unchanged); the cause-words test on §12.6.
- app: `the patterns of a seeded month match the contract fixture`; `patterns without consent read nothing`; isolation.
**Heavy job:** `:core:test --tests …`, then the app classes.

### E10 The Whoop part on the web (frontend) — M3
**Goal:** the outlook line and its detail, the marker detail with the moment effect, and "Wat je ziet in je gegevens"
with the "samenhang, geen oorzaak" note always visible and the progress lines.
**Modules:** frontend (`components/energy/`, `app/energie/gegevens/`, dictionaries regenerated, fixtures
`energy-insights`, `energy-insights-learning`).
**Tests (Vitest):** `the outlook line shows only when ready`; `the outlook detail lists the excluded signals with the
medication note`; `a marker opens its effect or the too-few-readings line`; `the patterns page always shows the
samenhang note`; `progress lines list at most five items`; words parity.
**Heavy job:** `npm run lint && npm run typecheck && npm test`.
**M3 close (lead):** full backend + frontend verification serially, CI, deploy, iPhone check.

### E11 Native app parity (mobile-implementer) — M4
**Goal:** every Energie screen, setting and word of E8a-E10 in the iPhone/iPad app (settings parity), with large text
through the app's type and colour tokens and Energie as a possible start tab. No push subscription (Web Push only).
**Modules:** mobile (`shared` DTOs and stores for `/api/display`, `/api/energy/*`, functions `energy`/`onCountAll`;
`ui` tabs incl. the compact six-tab rule, Energie screen, sheets, settings pages, `EnergyDict.kt` from §12 with
`EnergyWordsParityTest`, JVM snapshots incl. AX sizes and large text).
**Tests:** store tests mirroring E8a/E8b/E10 behaviour names; `the app opens on the Energie tab when it is the start
screen`; `large text raises the type to at least AX1 and turns on the contrast colours`; snapshots of every state.
**Heavy job:** `cd mobile && ./gradlew :shared:jvmTest :ui:jvmTest --tests …` while building; the Swift compile check
before review; the lead runs the full mobile verification at M4 (`./gradlew build --rerun-tasks`, iOS targets included),
alone on the machine.
**M4 close (lead):** CI, deploy, simulator walk on the fixture scenarios, ADR 0034 status note "built", README /
`docs/next-levels.md` (week report, family view, share link: owner decides later), retro of the whole spec.

## Not in this plan (owner decides later)
Week report, family view, share link (ADR §10.4). A Kracht switch (Q2). A push for the outlook or the check. APNs.

## Defaults applied tonight (ADR 0034 open questions; none blocks)
Q1 Week leaves the compact tab bar when six tabs would show · Q2 no Kracht switch · Q3 T6 shows the level only with
"details" on · Q4 the admin-access sentence stays in consent `energie-1` · Q5 the over-limit question is in the check ·
Q6 the Rust category is in · Q7 medication greys only the Energie screens.
