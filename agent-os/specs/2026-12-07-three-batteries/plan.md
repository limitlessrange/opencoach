# Lichaam, Gevoel, Hoofd: build plan

Contract and rules: `docs/adr/0035-three-batteries.md` (ADR 0035, status Proposed). Items approved by the owner
2026-12-07 (`shape.md` v2). Batch codes: **BT** = "three batteries" batch (not the persona backlog's B-codes). The ADR's
open questions Q1-Q2 use their defaults; none blocks a batch. Start only after the lead has the owner's go to spawn
builders, commit on the branch and push it for CI (`process/delegation.md` "Rules").

## Ground rules for every batch
- **One builder at a time, at most two agents** (CLAUDE.md "Machine resources"). The designer (BT1) may run next to the
  backend builder (BT2); it reads code and takes screenshots one at a time, it never builds. Reviewers read, never build.
- **Heavy jobs:** a builder runs only the test classes it added or changed (`--tests …`, `--max-workers=2`), never the
  full build; first `ps -eo command | grep -E '[G]radleWrapperMain|[G]radleWorkerMain|[x]codebuild |[n]ext build'` in a
  separate call. The lead runs the full verification once per milestone, serially, on the merged tree.
- **Per batch:** brief (seven sections, ADR SHA named) → builder → `reviewer` (opus for BT2: migration + REST contract;
  opus for BT3: the effect engine) → `ui-ux-designer` review for BT4 and BT5 → must-fixes resolved → merge.
- **Never:** a real Garmin call (none is needed here), an edit of an applied migration (V51's `fatigue_check` stays as it
  is), a word that is not in ADR 0035 §7 or ADR 0034 §12, a hand-made or `$merge`d fixture, the method's name or "Drie
  Batterijen" anywhere a user can see it.
- **Fixtures:** produced only by the backend's STRICT shape tests; clients copy byte for byte (ADR 0035 §9). A fixture
  change reaches the clients in ONE batched re-copy round after the backend review is closed.
- **Migration:** `V53__energy_batteries.sql` is reserved for BT2.

## Milestones
| Milestone | Batches | Then |
|---|---|---|
| M1 The new check on the web | BT1, BT2, BT3, BT4 | full backend + frontend verification, CI on the branch, main through `publish`, deploy, the owner tells the Energie users about the new terms (Q1) before the deploy, iPhone PWA check, retro |
| M2 Native parity | BT5 | mobile verification, CI, owner installs the app, ADR 0035 status note "built", retro |

BT2, BT3 and BT4 reach main **together** (ADR 0035 §9): the 410 on the old check and consent `energie-2` must never be live
without the web that handles them.

## Batches

### BT0 Foundation (lead, after BT1's words sign-off)
**Goal:** both clients start with green words parity. **Files:** `frontend/lib/i18n/{nl,en}/batteries.ts` (with the
`// BEGIN/END GENERATED words` markers, registered in `frontend/lib/i18n/index.ts` as `batteries`),
`mobile/shared/src/commonMain/kotlin/dev/garmincoach/mobile/i18n/BatteriesDict.kt` (two marker blocks, NL then EN), then
`node tools/words.mjs docs/adr/0035-three-batteries.md --section 7 --web frontend/lib/i18n --web-file batteries --app
<BatteriesDict.kt>`; parity tests `frontend/tests/batteriesWordsParity.test.ts` and
`mobile/shared/src/jvmTest/kotlin/dev/garmincoach/mobile/BatteriesWordsParityTest.kt` (parse "### 7. Words" to "### 8. ",
at least 96 rows, fail never skip, `decodeAdrCell`). Each client's one pattern-sentence lookup (energy words, then
batteries words) is named in the BT4/BT5 briefs. **Heavy job:** none (`npx vitest run tests/batteriesWordsParity.test.ts`,
`./gradlew :shared:jvmTest --tests '*BatteriesWordsParityTest'`, one at a time).

### BT1 Design (ui-ux-designer, opus) — M1, may run next to BT2
**Goal:** the screens before any client work: the card in its three states (not started, partial, complete), the step
screen (statement, five answers, Vorige / Sluiten / Sla over / Volgende, progress), the tenth screen (over-limit), the
failure state, the yesterday variants, the old-day line, the explanation sheet, the consent sheet with `energie-2`, the
card's place before and after 16:00. Phone 390 and 360, desktop 1440, light/dark, large text on/off.
**Output:** `docs/design/energy/batteries.md` (+ mocks and shots in the same folder) and, if words are missing, a dated
amendment of ADR 0035 §7 (rows only) that the lead commits; the designer signs off §7 (or states "no new words").
Acceptance: ADR 0034 §11.2 rules; one statement per screen without scrolling at 390 with large text; answers marked by
shape, not colour; the bars meet 3:1, text 7:1.
**Heavy job:** none (mocks and fixture-server shots one at a time; stop the server after).

### BT2 Backend: schema, the daily mix, writes, day, consent, wipe, the old check retired — M1
**Goal:** answers are stored per statement for today and yesterday, the day response carries the date's nine statements
with answers and scores, the old check endpoints answer 410, consent is `energie-2`, the wipe deletes the new rows.
**Modules:** core (`core/energy/Batteries.kt`: `Battery`, `BatteryItem` with part, anchor, group, `retired`;
`BatteryRotation.itemsFor`; `BatteryScore.of`; `BatteryService` with Clock + zone, the consent gate and the
today-or-yesterday rule as `FatigueCheckService.editableDate`; `BatteryRepository` port in `core/port/EnergyPorts.kt`;
`EnergyQueries` read of a date's answers; `EnergyDayService` assembles `batteries` per ADR §5.3;
`EnergyConsent.CURRENT_VERSION = "energie-2"`), app (`JdbcBatteryRepository`, the wipe's `ENERGY_DELETES` gains the two
tables children first (`JdbcEnergyRepositories.kt:88-116`), controller for `PUT /api/energy/batteries/{date}`, the 410 on
`PUT/DELETE /api/energy/check/{date}` (`EnergyLogController.kt:80-90`), `EnergyResponse.kt` DTOs, `DataTables.kt`
`ENERGY_TABLES` gains both tables).
**Migration:** `V53__energy_batteries.sql` (ADR §5.1; named CHECKs; RLS; grants).
**Tests (behaviour names):**
- core: EB9 property test (`the daily mix gives nine distinct statements with the anchor first`, `any three days in a
  row ask each pool statement once`, `the same date always gives the same statements`, `a part's score needs two of three
  answers and rounds half up`); `a save for a date before yesterday is refused`; `a statement that is not on that date's
  list is refused`; `an answer outside 0 to 4 is refused`; `null clears one statement and keeps the others`; `clearing
  the last answer with no over-limit answer removes the day`; `the day shows no card on a date with an old check and no
  answers`; `a past date with answers is not editable`; `saving without the current consent is refused`; EB11 words test
  `no word names the earlier method or a battery` (`BatteryWordsTest`, parses ADR 0035 §7); `PushWordsTest` never-list
  gains the §7.1 words (ADR §4.3: check each against the current renderings first; report any left out).
- app (`@PersistenceTest` / end-to-end): `V53 refuses an unknown statement key and an answer of 5`; `saving the same
  answer twice stores one row`; `a save is all or nothing`; `the dates follow the sync zone across midnight` (extend
  `EnergyLogZoneEndToEndTest`); `the old check endpoints answer 410 and change nothing` (EB10); `the wipe deletes the
  battery rows and keeps Garmin data` (EB3, `CrossUserIsolationTest` wipe test: seed `fatigue_check` by SQL, since its PUT
  is now 410, and batteries through the new PUT); isolation `Foreign` + `Mutation` cases for the new PUT and the check
  cases changed to 410 (`CrossUserIsolationTest.kt:550-551`, `:939-942`); the DEBUG log test gains a battery save
  (`EnergyLogEndToEndTest.kt:441-468`); new `EnergyBatteriesEndToEndTest` writes the `docs/adr/0035-fixtures/` day, PUT,
  error, 410 and consent files (STRICT; ADR §9 list).
- Changed fixtures and their readers (name every one in the brief): `EnergyDayEndToEndTest` regenerates the eight
  `docs/adr/0034-fixtures/energy-day-*.json` (`batteries`, `consentVersion: "energie-2"`). Readers, re-copied in ONE round
  after review: `frontend/tests/energy/dayFixtures.ts` (→ `day.test.tsx`, `insights.test.tsx`, `patterns.test.tsx`),
  `tools/fixtures/{energy-day,energy-fine,energy-stale,energy-no-garmin,energy-new,energy-insights,energy-insights-learning,
  energy-insights-large}/GET_energy_day*.json`, `mobile/shared/src/commonTest/fixtures/adr34-energy-day-*.json` (→
  `EnergyUiTest`, `EnergyDaySnapshotTest`; the snapshots must stay unchanged while the app ignores `batteries`).
- Tests that hard-code `energie-1` (switch to the constant or the new value): core `EnergyFunctionTest`,
  `EnergyDayServiceTest`; app `NotificationEndToEndTest`, `EnergyWipeAtomicityEndToEndTest`, `EnergyPatternsEndToEndTest`.
  Tests reading `ALL_DATA_TABLES`/`ENERGY_TABLES` to run: `MultiUserSchemaTest`, `SqlUserIdHygieneTest`,
  `MultiUserMigrationTest`, `DropUserIdDefaultsMigrationTest`, `BootstrapOnboardingRowsTest`, `FunctionsEndToEndTest`,
  `CoachEnvironmentEndToEndTest`, `CoachMultiUserEndToEndTest`, `CrossUserIsolationTest`.
**Heavy job:** `:core:test --tests …`, then the app classes above (Testcontainers), one at a time.

### BT3 Backend: insights per part — M1 (after BT2 is reviewed)
**Goal:** "Wat je ziet in je gegevens" compares items with each part's score next day and same day; old fatigue cards
fade out on their own; battery days count as logging days.
**Modules:** core (`EnergyMetric` new order and six values, ADR §6.1; `PatternsWorld` gains the three score series; the
over-limit series from the day rows, else `fatigue_check`; logging days per §6.2), app (`JdbcEnergyQueries` reads the
answers for 56 days and the first logging day across the three tables, `:100`, `:130`), patterns fixture.
**Migration:** none.
**Tests:**
- core: EB7 property test extended (battery days are logging days; WITH/WITHOUT disjoint subsets of the base days; equal to
  the engine on the same sets); EB7 liveness `eight visit days with Lichaam 25 the next day and 23 other days with 75 give
  a clear worse BODY_NEXT card`; `a retiring fatigue card disappears once its checks leave the window`; `over-limit comes
  from the battery day when both exist`; `a battery metric uses the fixed margin 25 until the 28-day spread is valid`;
  `the effect engine's existing cards are unchanged` (ADR 0008/0010 tests run unchanged); `EnergyInsightWordsTest` reads
  ADR 0035 §7.7 too (no word of cause).
- app: `EnergyPatternsEndToEndTest` writes `docs/adr/0035-fixtures/battery-patterns-ok.json` (STRICT) and keeps
  `docs/adr/0034-fixtures/energy-patterns-*.json` byte-identical (verify; a change is reported, not accepted silently).
  Readers of the patterns fixtures: `frontend/tests/energy/patterns.test.tsx`, `insights.test.tsx`,
  `tools/fixtures/_base/GET_energy_patterns.json`, `mobile/shared/src/commonTest/fixtures/adr34-energy-patterns-*.json`.
**Heavy job:** `:core:test --tests …`, then the two app classes.

### BT4 Web — M1 (after BT2 and BT3 are reviewed, fixtures in, BT0 done)
**Goal:** a person answers the nine statements and the over-limit question one screen at a time on the PWA, sees three
rows on the Energie screen, old days show "Moeheid: …", the consent shows `energie-2`, insights show the new sentences.
**Modules:** frontend (`components/energy/`: a new card + full-screen step dialog replacing `CheckCard.tsx` in
`EnergyDayView.tsx`; `lib/api.ts` types for `batteries`, `putBatteries`, `ENERGY_METRICS` gains the six values
(`api.ts:2657`); `EnergySheet.tsx` `CONSENT_VERSION = "energie-2"` and `battery.consent.what`; the wipe confirm uses
`battery.wipe.what`; `battery.noGarmin`, `battery.patterns.empty`; the pattern-sentence lookup of BT0), fixture scenarios
`tools/fixtures/{battery-new,battery-partial,battery-complete,battery-old-check,battery-insights}` copied from
`docs/adr/0035-fixtures/` (+ the re-copied 0034 files and `GET_energy_consent.json` from `energy-consent-current.json`).
**Tests (Vitest):** `the card starts the check at the first statement`; `one tap saves only that statement and moves on`;
`an arrow key never saves`; `a failed save stays on the screen and says not saved`; `closing keeps what was answered and
the card offers to continue at the first open statement`; `skip stores nothing and moves on`; `back shows the stored
answer selected`; `tapping the stored answer moves on without a request`; `the tenth screen asks about the limit`;
`a date error closes the flow and reloads the day`; `the complete card shows three rows with numbers and too-few-answers
words`; `yesterday uses the yesterday statements`; `an old day shows Moeheid and no card`; `the card moves up after
16:00 until complete`; `new pattern metrics have a sentence`; words parity (both energy and batteries); the reads/writes
rules (a GET during a PUT, responses out of order).
**Heavy job:** `npm run lint && npm run typecheck && npm test` (no `npm run build`: the lead runs it at M1).
**Review:** `reviewer` + `ui-ux-designer` (shots of the five scenarios at 390 with and without large text).
**M1 close (lead):** full backend verification (`./gradlew build test --rerun`) then the frontend's full command incl.
`npm run build`, serially; integration check of the real web against the real backend (`docker compose --profile stub`);
CI on the branch, main through `publish`; deploy; ADR 0034 amendments of ADR 0035 §10 appended; retro.

### BT5 App parity (mobile-implementer) — M2
**Goal:** the same card, steps, rows, old-day line, consent and insights in the iPhone/iPad app (settings parity).
**Modules:** mobile (`shared`: `EnergyDayDto.kt` `batteries`, `EnergyMetric` gains the six values (`:211`), the PUT in
`GarminCoachApi`, `EnergyStore` flow state; **`EnergyStore.agree()` posts a built-in `"energie-2"`**, not the server's
version (`EnergyStore.kt:189-190`, ADR §4.1); `BatteriesDict.kt`; `ui/screens/energy/` card and step screen), fixtures
`mobile/shared/src/commonTest/fixtures/adr35-*.json` copied from `docs/adr/0035-fixtures/`.
**Tests:** store tests mirroring BT4's behaviour names; `agreeing posts the version this app was built for`;
`EnergyStoreTest`, `EnergyFlowUiTest`, `EnergySnapshotTest` move from `energie-1`; JVM snapshots of every card state and
a step screen at AX sizes and with large text; `BatteriesWordsParityTest`.
**Heavy job:** `./gradlew :shared:jvmTest :ui:jvmTest --tests …` while building; the Swift compile check before review;
the lead runs the full mobile verification at M2 (`./gradlew build --rerun-tasks`, iOS targets included), alone.

## Not in this plan (owner decides later)
A moment saying which part it charges or drains; a short version (anchors only); importing scores from the earlier app; a
push for the check.

## Defaults applied (ADR 0035 open questions; none blocks)
Q1 everyone with Energie agrees again to `energie-2` · Q2 the yesterday statements as in ADR 0035 §7.3.
