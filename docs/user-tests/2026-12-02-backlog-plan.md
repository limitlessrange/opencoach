# Backlog plan (PO, 2026-12-02)

Checked against `main` 72bdff11 (no unmerged work branches). Sources: persona decisions §4, `docs/next-levels.md`
("Now", ADR 0019, level-1 sections), push PO doc §5.

**Counts (58 items):** BUILD 29 · DROP 12 · USER-SIDE 8 · OWNER 5 (3 questions) · DONE 2 · BLOCKED 2.

**Owner decisions (2026-12-02):** the backlog is emptied before any new work is picked up. Q1 = a
(keep the calendar day; only the night words become sleep words, in batch 1; B13 and Z1 close after that). Q2 = a (no
structured health field; the doctor line and the no-medical-advice rule stay; B14 and N15 closed). Q3 = a (exercise
names stay English; B16 closed). The DROP list stands unless the owner objects.

**Push PO §5 "later":** not backlog (new features). Only the two also logged as open v1 gaps count: the coach reads
the feel (N5), the faster poll (N7); APNs is N1. The other "later" items are parked ideas; rejected ones stay rejected.

## 1. Items

| Id | Item | Class | Evidence / size |
|---|---|---|---|
| B8 | Own products per 100 g + fixed-meal editor with amounts/macros | BUILD L | `FoodSource` has no own source (`FoodModels.kt:10`); `FixedMealPages.kt` shows no grams/kcal. backend+app+web, migration |
| B9 | Unsent describe/estimate text survives a process kill | BUILD S/M | Draft is memory only (`FoodStores.kt:690-718`); app + web |
| B10 | Load/volume trend (km per week) + pace/duration in Trainingen | BUILD M | Partly there: acute/chronic chart on the load page (`Pages.kt:308`, `DetailCharts.tsx:165`); list rows show km + bpm only (`WorkoutList.tsx:144`), `durationSeconds` already in the DTO |
| B11 | "Verplaats naar…" in Week → propose_change card | BUILD M | `MOVED` status exists, no move action in Week; app + web |
| B12 | One voice on Vandaag (verdict vs open coach card) | BUILD S | Partly done: the call uses check-in energy (`CallAssembler.kt:28`), note follows the chat (ADR 0027 N3). Count real disagreements first |
| B13 | Shift work: day cut-off, "slaap" not "nacht" | OWNER | ADR 0022 calendar day (R-7). Q1 |
| B14 | Structured health field (conditions, medication) | OWNER | Medical/privacy scope. Q2 |
| B15 | `alcoholG` as its own nutrient | BUILD M | No `alcohol_g` anywhere; ADR 0022 F16 "later" |
| B16 | Dutch exercise names | OWNER | ADR 0016 glossary (R-6). Q3 |
| B17 | Spot flow: "Mijn … doet pijn" entry, Opslaan state, "Dezelfde vraag" words | BUILD S | Words unchanged (`V3Dict.kt:556`, `status.ts:434`); design review |
| B19 | Strength: pinned lifts, last 5 sessions, e1RM | BUILD M | No e1RM/pin in core or clients; per-set data exists (V10) |
| B20 | Walking progress line | BUILD S | Not built; same data as B10 |
| B21 | "gem." on Dagdoel chart figures, one goal vocabulary | BUILD S | `FoodDict.kt:276-277` "doel {kcal}"/"verbrand {kcal}" unlabelled |
| B22 | "Drankjes" quick items | DROP | F16 estimates beer/wine; F20 "Eerder toegevoegd +" and "Ook vandaag" make a repeat drink one tap |
| B23 | Owner report 2026-12-03: the app's "Je herstel loopt achter. Je kunt gewoon trainen." reads as a contradiction, and "Vooral door HRV onder je normaal" cannot be tapped | BUILD S | BEHIND = all three recovery metrics off or one far off (`RecoveryRules.kt:43`, HRV below Garmin's low line or > 2 SD under the 28-day mean); lead copy `status.ts:70` / `V3Dict.kt:338`. Fix: under a NORMAL or GO call name the metric instead ("Je HRV was vannacht flink lager dan normaal.") with "houd het rustig als het zwaar voelt"; the "Vooral door" line (and the lead) open Herstel at the night's metric. Design anti-pattern "copy that contradicts the call" (retro 020). Goes first in batch 5 |
| B24 | Owner report 2026-12-04: the "Eerder toegevoegd" filter seemed not to work: the "Maaltijd: Avondeten" picker above "Eerder toegevoegd" reads as a filter, but the list shows every recent item in the same order | BUILD S | The picker only chooses the meal the "+" adds to (ADR 0022 F20.4; app `FoodAdd.kt:351-376`, `FoodStores.kt:1060-1138`; web `SearchPane.tsx:414-450`); recent items carry no meal (`FoodService.recent`, `FoodDto.kt:273`). Owner decision "Meal first": the meal's items first, a thin line, the rest; nothing disappears; the "+" still adds to the picked meal. backend (additive `slots`) + app + web |
| B25 | Owner report 2026-12-04: the coach did not take a morning run into account, or at least said nothing about it: the 10:14 note said "Vandaag staat er geen training op de planning…" after a morning run | BUILD S | The note is rewritten only after a chat message (ADR 0027 N3, `DailyNoteService.kt:93-98`); a run that syncs after the note (20-min poll, ADR 0001 A1) never makes it stale, and the prompt never asks to mention a workout done today. backend only, migration |
| N1 | Native app push (APNs) | BLOCKED | Paid Apple Developer Program; owner: later |
| N2 | "Zet op beginscherm" + NL iOS 26 words on a device | USER-SIDE | U2 |
| N3 | Service worker only unit-tested | USER-SIDE | Covered by the real test push in U2 |
| N4 | AX5 "binnengekomen"/"Trainingscijfers" break mid-word | BUILD S | With N18 |
| N5 | The coach reads the feel | BUILD S/M | No feel in `ChatTools.kt`/`CoachContext.kt`; optin.sends list must name it (R-1) |
| N6 | Due-spot row under the feel block | BUILD S | `notifications.md:137`; absent in both `FeelBlock`s |
| N7 | Faster activity poll for T1 | BUILD S | `frequent-cron` every 2 h (`application.yml:69`), so T1 lands up to 2 h late; ADR 0001 amendment |
| N8 | Fixed-meal Dagen picker adopts the weigh-day grid (D80 R-3) | BUILD S | app + web |
| N9 | Stub weigh-day seed | BUILD S | tools/stub |
| N10 | Simulator/device check of weigh-day screens | BUILD S | Simulator pass by the designer; device part in U6 |
| N12 | `TodayRedesignUITests` never run on a simulator | BUILD S | Run + fix |
| N13 | App cannot hide "Aankomen" on an older server | DROP | One server, Dockwatch updates it within ~15 min of main |
| N14 | garmin-stub LONG-day/REST-day scenario (B5 §10) | BUILD S | garmin-stub |
| N15 | Carb-guide diabetes lock | OWNER | Waits for B14 (`b5-carb-target.md:21`). Q2 |
| N16 | Focus after undo / "+" tested in the store only | BUILD S | Compose UI test |
| N17 | Settings pages without "Opnieuw" | BUILD S | Partly done: Koppelingen (`LinksPages.kt:101`), Account, Coach have it; Trainingen still not (`WorkoutPages.kt:89,122`); check Settings main |
| N18 | Skia breaks "krachttraining", Dagdoel labels at AX5 (Next #3) | BUILD S/M | No soft hyphens in `mobile/shared` |
| N19 | Real-device check of the Foto button | USER-SIDE | U1 |
| N20 | `GcTextField` help read twice by VoiceOver? | USER-SIDE | U3 |
| N21 | Real photo + "4 plakjes" run (Next #1) | USER-SIDE | U1 |
| N22 | Proxy allows ≥ 5 MB bodies (Next #2) | USER-SIDE | U1 |
| N23 | Loader same-text reload (Next #4) | DROP | Harmless for users (doc says so); test is deterministic now |
| N24 | Lint against raw U+00A0 (Next #5) | BUILD S | 10 sources still contain one (e.g. `TodayScreen.kt`, `V3Dict.kt`) |
| N25 | Watch app (Connect IQ) | BLOCKED | Needs the owner's Garmin developer account; also new scope |
| N26 | Quality waves 2 and 3 | DROP | Open-ended, no finish line; each batch review fixes structure/tests it touches |
| N27 | Real Gemini run of consult + daily note | USER-SIDE | U4 |
| N28 | Shard `scenarios-app` CI job | DROP | Condition not met: `verify` 16.5 min is longest, `scenarios-app` 10.3 (run 46961644658) |
| N29 | ⌘-chord UI tests one per simulator boot | DROP | Workaround script exists; harness-only, no user effect |
| N30 | Calendar key uses the username | DROP | No rename exists (`AdminUsersController.kt`: create/disable/delete/password) |
| N31 | EventKit bridge first real run | USER-SIDE | U5 |
| N32 | Kotlin compiler OOM on CI | DONE | 0 compiler failures in the last 40 backend runs; the 3 failures were test flakes, TOO_LARGE fixed in cfed3ec5 |
| N33 | Elevator-pitch video | DROP | Parked by the owner; revive on request |
| Z1 | Per-user time zone (U7) | OWNER | With B13. Q1 |
| Z2 | Separate LOGIN role (RLS as a boundary, U3) | BUILD M | backend + `deploy/`; user step U7 |
| Z3 | Drop the `user_id` staging default (U15) | BUILD S | Defaults still in V13-V22; stub seeds must name `user_id` |
| Z4 | Startup sweep of orphan key dirs | BUILD S | No sweep in `app/` |
| Z5 | U17: unparseable body on unknown id → 404 | BUILD S | Settle order in ADR 0019 |
| Z6 | `@NoOwnerScope` on MockMvc classes, cleanup wiring test | BUILD S | 47 test files use `OwnerScopeExtension`, 9 `@NoOwnerScope` |
| Z7 | U18 wiring test, re-created key source, DELETE race 500 | BUILD S | backend |
| L1 | Tune Garmin rate limits | DONE | No 429 in the 180-day backfill or since; backoff + process-wide pause exist (`application.yml:54-57`, ADR 0031 A8) |
| L2 | How far back activity history goes | DROP | Product window is 180 days; nothing reads beyond it |
| L3 | `ActivityEnricher` save errors not counted | DROP | No trigger in two weeks of real syncs; revisit on a real `last_error` |
| L4 | `failStaleRuns` startup window | DROP | Tiny window, next restart cleans up |
| L5 | `@DeprecatedConfigurationProperty` for the renamed property | DROP | README row documents it; old name is not in `deploy/` |
| B26 | Owner, new feature 2026-12-04: a way for people to give feedback that arrives as a GitHub issue | BUILD M | Instellingen › Feedback geven (both clients, app ⚙ long press), `POST /api/feedback` → an issue with label `feedback` in the owner's repo (fine-grained token, Issues only), username + page + version, optional screenshot kept on the server for 30 days and linked (owner decisions 2026-12-04); ADR 0032, V45; user step U9. Row placed last to stay clear of batch 6's rows |

Side finding: `StubContractTest` failed once on CI ("header parser received no bytes", run 46629433460); classify per
`verification.md` in batch 1.

## 2. Owner questions

**Q1 (B13, Z1). Shift work and the day boundary.** Today a day is the calendar day in the sync zone (ADR 0022).
a) Keep it; only change the night words ("Je slaap", not "Je nacht") (S, words). b) A per-user day cut-off ("mijn dag
begint om 04:00") for food and the check-in (M, ADR 0022 amendment). c) Per-user time zone + cut-off + the main sleep
of the last 24 h (L, 14 injection points). **Recommend a:** no current user works shifts; Ahmed is a persona. The
words go into batch 1.

**Q2 (B14, N15). A health field.** a) No structured field: keep the doctor line with every carb number and the coach's
no-medical-advice rule; close B14 and the lock (0). b) One tick in the carb-guide opt-in, "Ik gebruik insuline of
bloedsuikerverlagende medicatie", which turns the guide off; stored as a profile flag, never sent to the model (S).
c) Conditions and medication as fields the coach reads (M; sends health data to Gemini, new consent line). **Recommend
a**, and b only when you invite someone with diabetes.

**Q3 (B16). Exercise names.** a) Keep English (they match the watch and Garmin Connect; the steps are Dutch already);
close B16. b) A Dutch subtitle under the English name for the 131 exercises (M, ADR 0016 amendment). c) Dutch names
only (breaks the match with the watch). **Recommend a.**

## 3. User-side (only the owner)

- **U1 (N19, N21, N22):** iPhone app › Eten › Foto: photograph a dish, then a jar. Add a pack of kalkoenfilet, set
  "4 plakjes", save; the next time it should offer 1 plakje with the remembered grams. If a photo fails with "413" or
  "te groot": NPM › the proxy host › Advanced › `client_max_body_size 5m;` › Save. Note any pause before the picker.
- **U2 (N2, N3):** Safari on the iPhone › GarminCoach › Deel › Zet op beginscherm. Open it from the home screen ›
  Instellingen › Meldingen › turn on, allow, send the test push; check that it arrives and opens Instellingen, and
  that the Dutch iOS 26 words read right. After your next workout, tap "Ging goed" on the push.
- **U3 (N20):** VoiceOver on › Eten › Toevoegen › a field with help text: the help must be read once.
- **U4 (N27):** Ask the coach "Mijn knie doet pijn bij het hardlopen" and "Maak een krachttraining van 30 minuten";
  check that tomorrow's Vandaag has a coach note. Report errors or slow answers.
- **U5 (N31):** Instellingen › Koppelingen › phone calendars: turn on, allow Calendar access, tick calendars; busy
  times must appear in Week.
- **U6 (N10):** on a weigh day Week shows "Wegen · 's ochtends", after weighing "✓ gewogen".
- **U7 (Z2, after batch 2):** add the new database role variable to `backend.env` on the server and pull the new
  `deploy/compose.yml` (the lead writes the exact lines in `deploy/README.md`).
- **U8 (B12, after batch 3):** turn on the one-voice check for 14 days of real use (`GARMINCOACH_ONE_VOICE_CHECK=true`
  in `backend.env`, `up -d`), then run the count query from `deploy/README.md` and send the output; then turn it off.
  ADR 0021 R43. **Started 2026-12-03** by the lead at the owner's request (server on V39, flag on); readout
  2026-12-17.
- **U9 (B26, after batch 7 is on `main`):** on GitHub create a fine-grained token (*Settings › Developer settings ›
  Personal access tokens › Fine-grained tokens › Generate new token*; repository access *Only select repositories* ›
  `<owner>/<repo>`; *Repository permissions › Issues: Read and write*, nothing else; expiry one year) and the
  label `feedback`; copy the new `deploy/compose.yml` to the server; add `GARMINCOACH_FEEDBACK_GITHUB_TOKEN` to
  `backend.env` with the `read -rs` line from `deploy/README.md` "Feedback as a GitHub issue"; `pull` + `up -d`; check
  the log says `Feedback to GitHub: on`; send "Test" with a screenshot from the app and check the issue, its label and
  the screenshot link; close it. Renew the token before it expires.

## 4. Batches (smallest and most certain first)

**Batch 1: polish and harness (no contract change; app, web, stub, tools).** N4 + N18 (AX5 breaks: soft hyphens in
the words or a smaller AX5 step, one ruling for both), N24 (U+00A0 lint, then replace the 10), N17 (Opnieuw on
Trainingen and Settings main), N16 (Compose focus tests), N12 + N10 (run `TodayRedesignUITests` and the weigh-day
screens on a simulator), N8 (Dagen picker on the weigh-day grid), N9 + N14 (stub weigh-day seed, LONG/REST scenario),
B21 ("gem." and one goal word: dagdoel/streefgewicht), B17 (spot entry and Opslaan; design review), the Q1-a sleep
words if chosen, and classify the `StubContractTest` flake. ADR 0022/0016 word rows only; architect rules alone.

**Batch 2: multi-user hardening (backend, deploy; parallel with batch 1).** Z3-Z7 first (staging default migration
plus stub seeds, key-dir sweep, U17 order in ADR 0019, `@NoOwnerScope` and wiring tests, U18 fixes), then Z2 (a
non-owner LOGIN role so RLS binds; compose + README, then U7). ADR 0019 amendment by the architect; no REST change
except U17's error code.

**Batch 3: feel and push follow-through (backend, app, web).** N5 (a read tool or context line with the last
workouts' feel; the opt-in "what goes" list names it, per R-1), N6 (due-spot row under the feel block), N7 (an
activities-only poll, e.g. every 20-30 min in daytime, inside the existing backoff and pause; ADR 0001 + 0031
amendment), B12 (an env-gated, counts-only check of days where the verdict and an open adjust card disagree; build the
"Waarom" line only if it finds any).

**Batch 4: food (backend with migrations, app, web).** B9 (text-only draft on the device, never the photo; record the
ADR 0029 reading), B15 (`alcohol_g`, estimate prompt, totals; ADR 0022 F-next), B8 (per-user own products per 100 g
in their own RLS table, so `food_product` stays OFF-only; "Eigen product" from "We kennen dit product nog niet" and
search; fixed-meal editor shows grams and macros). Largest batch; B8 last.

**Batch 5: sport depth (backend, app, web).** B23 first (owner's real-use report, small: the BEHIND lead under a
normal call and a tappable "Vooral door" line). Then B10 + B20 (weekly km and load per sport on Verloop, walking line,
pace/duration in Trainingen), B11 ("Verplaats naar…" via propose_change), B19 (pinned lifts, last 5 sessions, e1RM
from stored sets). ADR 0013/0014/0015/0021 amendments; architect alone, no conflict found.

**Batch 6: the owner's real use of 2026-12-04 (backend, app, web).** B24 (meal first in "Eerder toegevoegd": the
recent items carry the meals they were logged in, the clients put the picked meal's items first under a thin break;
owner decision "Meal first") and B25 (the daily note goes stale when a workout of its date or its feel arrives after
it, and mentions a workout done today; V44). ADR 0022 and 0027 amendments; architect alone, no conflict found.

**Batch 7: in-app feedback as a GitHub issue (backend with V45, web, app, deploy; owner's new feature 2026-12-04).**
B26 only. ADR 0032 (doors, what is sent and never, the screenshot on the server, GitHub call and failures, the issue
template, REST, V45, 20 + 4 words), ADR 0019 U20 (the one admin screenshot read), D88; brief
`docs/design/v4/batch7.md`. Backend and clients may ship apart (the entry hides on any non-200); the web no later than
the backend (the screenshot link opens a web page). Then U9. Architect alone; the owner's decisions are in (username
in the issue; optional screenshot kept on the server behind an admin link, confirmed 2026-12-04; 5 per day, confirmed).

**Batch 8: leftovers of batches 5-7 (backend tests, web, app; no schema, REST or words).** I1 the mark that breaks from
its word at AX5 (and on the web), I2 the B23 caution that the fold moved below the check-in, I3 narrow web (Zoeken
methods and hint at 320 px, Trainingen at 200 px; the app's hint too), I4 a failing-without-it test for the HARD-day
guard of a move. Design D89-D91, ADR 0024 §4.6, ADR 0021 R45; brief `docs/design/v4/batch8.md`. Architect alone.

**Batch 9: the owner's real use of 2026-11-29 to 12-06 (backend with V48, web, app; usage analysis
`docs/private/2026-12-06-usage-analysis.md`, owner's choice "start with these").** U-1 Eten in the order of use and
"Laat de coach schatten" for an item with unknown macros, U-3 the food log once a day while empty and no full sync right
after a restart, U-4 the phone calendar that stopped pushing (its source is found again after an address change; a
refused push leaves a code), U-5 the daily note asks once how a recent workout went and a chat reply becomes a FEEL
card. The week planner (analysis item 13) is not in it. Brief `docs/design/v4/batch9.md`. Architect alone; O4 overlaps
listed there.

## 5. Status

- **Batch 2: done** (2026-12-02, ADR 0019 U19, V38). U7 done on the server by the lead with the owner's OK: the
  `garmincoach_login` role is live; the password was generated on the server and never shown.
- **Batch 1: done** (2026-12-03, D81, main 21935546). Opus review: 2 must-fix (app "Opnieuw" resent the stored answer
  instead of the failed one; a committed vitest cache) and 3 should-fix (second new-spot entry on the app's Vandaag, a
  stale sheet error on Lichaam, the untested sheet failure path), all fixed with tests. The `StubContractTest` flake is
  classified (a connection reset before the first response byte) and handled by one bounded retry (`RetryingHttp`).
  Still open from batch 1: N12 + N10, the simulator runs (`TodayRedesignUITests`, the weigh-day screens), which go
  with batch 3's app check.
- **Batch 3: done** (2026-12-03), built in parallel (backend, web, app), two opus reviews. Backend review: 2 must-fix
  (with the scheduler pool of 4 a cron round met a light tick and was lost for 2 h → now deferred to the tick's end;
  a user id in the one-voice log line) and 4 should-fix (page-one inserts lost on a page-two 429; the poll spent the
  enrichment attempts of a fresh workout in 40 min → it enriches only its own inserts; the R42.7 test; a failed web
  re-read kept a stale row), ruled in ADR 0001 A1.11 and fixed with tests. App review: 0 must-fix, 4 should-fix (rows
  changed while looking; vacuous "no row" tests; two Compose-chrome slips), fixed with revert-checked tests. Flake to
  watch: one full backend run had 13 `GarminClientDataSourceTest` failures that did not repeat (messages not kept).
  B12 stays open until U8 (the 14-day count). N12 + N10 done on the iPhone 17 simulator (iOS 26.3) after the merge:
  `ShellLogic` 21 tests green (with the new `SheetCoordinatorTests` case), `TodayRedesignUITests` 4/4 green against
  `fixture-server --scenario vandaag`; the `weigh-days` scenario shows "Wegen · ✓ gewogen" (spoken "Wegen: gewogen")
  on the done day and "Wegen · 's ochtends" on the planned one. The device part stays U6.
- **Batch 3 rulings** (2026-12-03, architect, branch `backlog/b3`): brief `docs/design/v4/batch3.md`. N5 =
  ADR 0021 R42 + ADR 0025 A22 (the context and `get_activities` carry the feel label, never the note; `optin.sends`
  names it); N6 = notifications.md §3.1, D82 (Vandaag's spot row under the feel block in A/B, today's or yesterday's
  workout, no new-spot row; app door `spot:<part>`); N7 = ADR 0001 A1 + ADR 0031 A9 (activity list every 20 min,
  06:00-23:00, on the 5-minute light tick, shared rate-limit pause, no `sync_run`); B12 = ADR 0021 R43 (env-gated
  count in `coach_proposal.one_voice`, V39; the "Waarom" line only if U8 finds a disagreeing day). No REST change.
  N12 + N10 go with the app check.
- **Batch 4: done** (2026-12-03): B9, B15, B8 in backend, web and app; V40, V41. Code review backend+web: 1 must-fix
  (web: a 404 on an own product lost its words) and 2 should-fix (a typed 6-7 digit own barcode went to the OFF text
  search; recent OWN item after a unit change) plus a lead ruling (a bad OFF alcohol is dropped, not refused). App
  review: 1 must-fix ("Product aanpassen" from a recent own item erased its barcode — the web had it too) and 5
  should-fix (accent fold, rounded amounts, VoiceOver labels, iOS sheet titles, no Annuleren/discard). Design review:
  3 must-fix (required Naam said "Mag leeg blijven"; same-named amount fields; "g · 338 kcal") and 9 should-fix (one
  item shape, separators, verb order, 2×2 macros, group head, hairline, title, unit suffix, Naam lines), plus two new
  anti-patterns. All fixed with tests. Full verification green (one Testcontainers Ryuk hiccup, re-run green). Server
  and app must ship together.
- **Batch 4 rulings** (2026-12-03, architect, branch `backlog/b4`): brief `docs/design/v4/batch4.md`. B9 =
  ADR 0022 F26 + ADR 0029 P3 (only the describe text and its date on the device, one record per device with its owner,
  3 hours, cleared with the in-memory draft and on logout; never the photo or the estimate; no words). B15 = ADR 0022
  F27 (`alcohol_g`, S1 balance 4/4/9/7, OFF `alcohol_100g` is % vol × 0.789, estimate schema and prompts, totals,
  shown only above 0, never to the coach; V40). B8 = ADR 0022 F28 + ADR 0030 PO3 (`food_own_product` per user with
  RLS, source `OWN`, own-first barcode lookup, nutrition and a snapshot copied onto the entry, CRUD in the add flow,
  fixed-meal editor lists items with amounts and macros and scales an edited amount; V41). REST additive; backend and
  both clients ship together. 2 changed and 24 new §10 word rows.
- **Batch 5: done** (2026-12-03): B23, B10+B20, B11, B19 in backend, web and app; V42, V43. Reviews: backend 0
  must-fix / 5 should-fix (fixed sessions cannot move, accept locks the move's days, week HARD-day count, one-voice
  skips USER, hidden pins), web 2 must-fix (fixed session offered as movable; Herstel refocus on range change) / 4
  should-fix, app 0 / 2, design 1 must-fix (app part split "Eigen | gewicht") / ~10 should-fix with 5 rulings (Kracht
  order, sport-line style, capitals, explain line, web Trainingen without start time). All fixed with tests; full
  verification green; simulator walk: the B23 lead, the because link to Herstel at the HRV card fully in view, Back,
  the day list. Open items in docs/next-levels.md. B12 waits for U8 (readout 2026-12-17). **The backlog's BUILD items
  are now all done.**
- **Batch 5 rulings** (2026-12-03, architect, branch `backlog/b5`): brief `docs/design/v4/batch5.md`. B23 =
  ADR 0014 S8c + S9a, D83 (under a NORMAL or GO call a BEHIND lead names the first far-off metric, "Je HRV ligt
  vandaag flink onder je normaal.", or all three; the advice carries the caution, "Je kunt gewoon trainen; houd het
  rustig als het zwaar voelt."; EASY/REST keep "Je herstel loopt achter."; the because line is one link to its first
  mover's page, Herstel opening at that metric; client-only, no REST change). B10 + B20 = ADR 0014 S16c, D84
  (`weeks[].sports`: sessions, km and load per type on Verloop's week rows; the walking line is the Wandelen line;
  duration and pace in the Trainingen rows). B11 = ADR 0021 R44, D85 (`POST /api/week/workouts/{id}/move` makes an
  OPEN `USER` proposal with a date; the existing card applies it as MOVED; V42). B19 = ADR 0015 K14-K18, D86 (Epley
  estimate "geschat max" from stored sets, up to 5 pins per user in `strength_pin`, the last 5 best sets of a pinned
  lift; V43). REST additive; backend and both clients ship together. 5 new ADR 0021 §10 rows (parsed), 7 status, 4
  Verloop/Trainingen and 6 Kracht words in their tables; design review required for all four.
- **Batch 7: done** (2026-12-04): B26, feedback as a GitHub issue (ADR 0032, V45, ADR 0019 U20, D88). Security review
  of backend + web: 0 must-fix, 5 should-fix (Client cell as a code span, proxy headers for the admin screenshot, reuse
  TransactionRunner, a concurrency test for the daily limit, a safe remembered page) plus nits; app review: 1 must-fix
  ("Weggooien" did not discard: leaving the form now clears it) and 4 should-fix. Rulings in ADR 0032 §11. Full
  verification green incl. the Swift compile. Waits for U9 (the owner's GitHub token); until then the entry is hidden.
- **Batch 6: done** (2026-12-04): B24 (recent items carry their meals; "meal first" with the label "Andere
  maaltijden", which the design review added: an unlabelled gap could not say which group, and with nothing at the
  picked meal the list did not change at all) and B25 (the daily note goes stale when a run or its feel arrives after
  it; V44 `activity.first_synced_at`; the note names a workout done today). Code review 0 must-fix; rulings in ADR
  0027 N4 (g2) (a removed feel does not rewrite the note, accepted). Full verification green.
- **Batch 6 rulings** (2026-12-04, architect, branch `backlog/b6`): brief `docs/design/v4/batch6.md`. B24 = ADR 0022
  F29, D87 (`GET /api/food/recent` items gain `slots`, the meals they were logged in among the 300 scanned entries;
  both clients order the list as the picked meal's items, a group break of a 12 pt gap and the `hair` line that is
  drawn but never focused or read, then the rest, each in the server's order; the picker re-sorts without a request;
  a "+" never re-sorts; busy and failure states follow the item; no picked meal or an empty group: the server's order;
  no word). B25 = ADR 0027 N4 + ADR 0021 §2 (a stored note is also stale when an activity of its date reached the
  server, `activity.first_synced_at` from V44 set on insert only, or its feel was saved after `written_at`; still one
  rewrite per 10 minutes; the history entries of today and yesterday carry `relative`; the note's instruction gains
  `TODAY_DONE_RULE` and a morning line that names a workout already done; no REST, client or word change; end-to-end
  test: morning note, the poll stores a run, one rewrite whose context holds the run). REST additive; no words.
- **Batch 8 rulings** (2026-12-04, architect, branch `backlog/b8`): brief `docs/design/v4/batch8.md`. I1 = D89 (Skia
  makes an inline placeholder its own word, so the app draws each mark into a no-break U+00A0 slot after layout; the
  web, which breaks after the inline-block mark too, wraps the mark and its first word in one no-wrap span; reading
  unchanged). I2 = ADR 0024 §4.6, D90 (when sentence 2 is the S8c.3 caution the app keeps it in the headline at every
  fold step; the check-in Primary must stay above the tab bar, else an owner decision; web not affected; new fixture
  `behind-note`). I3 = D91 (the four Zoeken methods wrap 2 + 2 below their one-row width, the search hint ends in "…"
  on both clients, Trainingen rows take two lines below a 17.5rem list; app methods not affected). I4 = ADR 0021 R45
  (two core tests that only the guard can fail, with revert evidence). No schema, REST or words.
- **Batch 8: done** (2026-12-05): I1 (the mark stays with its word, web and app), I3 (Zoeken methods 2 + 2 and 4 × 1 at
  the narrowest, the search hint ends in "…" on both clients, Trainingen rows on two lines below a 20rem list), I4 (two
  R45 tests; with the guard removed both fail). I2 built and measured, then withdrawn by the owner (2026-12-05): the
  caution kept in the headline pushed the check-in's Primary below the tab bar (SE 105 pt, iPhone 17 with the note 254
  pt), so R12 stays (ADR 0024 §4.6). Code review (opus, web + app + test in one review): 0 code must-fix, 4 should-fix
  and nits, fixed; design review: 0 must-fix, 2 should-fix (Trainingen at 320 px fixed via D91 ruling b; the AX5
  optical inset of a line-leading mark deferred). Full verification green on the merged tree (backend 4005 + 67 scenario
  tests at 753f67cc, no backend change after it; frontend 2914 and mobile 2978 at aa1b12df); CI green on `backlog/b8` and on main through publish (cb4b0634).
  Stack smoke (2026-12-05, main afb813fa) on an own stub stack `-p gc-smoke`, not `--profile app`: the owner's local
  database is at V33 and the app profile would apply V34-V45 to it (owner's call). Health UP, `/api/sync/status` 200,
  web `/`, `/workouts`, `/food`, `/week` 200, Flyway at V45, 0 ERROR lines; stack removed.
  Retro due after at most two more batches (first batch since retro 023).
- **Batch 9 rulings** (2026-12-06, architect, branch `usage/b9`): brief `docs/design/v4/batch9.md`. U-1 = ADR 0022 F31
  (methods `Gepland · Beschrijven · Zoeken · Snel`, Beschrijven the default when no meal waits and describing works, the
  unlogged fixed meal first in its slot) + F32 (`POST /api/food/entries/{id}/estimate-macros`: the coach splits the KNOWN
  kcal over the empty macros of a QUICK or ESTIMATE item, one pure `MacroFill` with a property test; nothing stored until
  Opslaan; build gate F32.5a), D95, D96. U-3 = ADR 0001 A2 (a quiet food log, no Garmin food in 30 days, is fetched by
  the first scheduled run of a local day only; a manual run always; a STARTUP round skips a user whose last completed run
  is under 30 min old and whose backfills are complete, with no `sync_run` row). U-4 = ADR 0023 R4 (the install id was
  kept under the old server address, `AppHost.kt:74`; the store adopts its own source when the server lists its id), R5
  (a refused push marks the source FAILED `PUSH_REJECTED`, one WARN line), R6 (no new UI), ADR 0021 R47 (one word).
  U-5 = ADR 0027 N6 (the note asks once about the newest workout of today or yesterday without a feel; V48) + ADR 0025
  A24 (`set_feel` → FEEL card, label only) + ADR 0031 A12. REST additive; 4 client and 6 server word rows; six owner
  questions in the brief.
- **Batch 9: done** (2026-12-06, main 53b8347d): U-1 (Eten opens on Beschrijven, the fixed meal first in its slot, "Laat
  de coach schatten" for an item with unknown macros), U-3 (the empty Garmin food log once a day, no full sync after a
  quick restart), U-4 (the phone finds its calendar source again after a server address change; a refused push shows
  "bijwerken mislukt") and U-5 (the note asks once a day how a recent workout went; a chat reply becomes a FEEL card) are
  on main; verification green on the merged tree (backend core 2341, garmin-client 151, garmin-stub 202 + scenario 62,
  app 1800 + scenario 5; web 3272; mobile jvm 1957 + iOS 1373) and CI green on the branch and on main through publish.
  Open: the owner turns the U8 flag off and installs and opens the new app build (U-4 check), counts after 7 days (U-3)
  and 14 days (U-5), the week planner rework (separate shaping), the fixed-meal macro estimate, and the deferred items
  in `docs/next-levels.md` "Batch 9".
