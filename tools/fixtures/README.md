# Fixture scenarios (tools/fixture-server.mjs)

Synthetic data only. One folder per scenario; `_base/` is shared by all of them. A file in a scenario folder replaces the
`_base` file with the same name.

Energie (ADR 0034, E8a): `_base` has Energie OFF (`GET_functions` with `energy{on:false,consent:NONE}` and `onCountAll`, display, energy
consent and settings, `types.energyLow` with `hidden:["energyLow"]`); its writes answer fixed bodies (`PUT_functions_energy` = Energie on,
`PUT_display` = the neutral view: large text off, start screen Vandaag). The fixture server cannot echo a merged state (a PUT with no
fixture file would echo only the partial body, which is not a display view), so a write in a shot always answers the scenario's
fixed body: tapping large text in `_base` stays off, and the start screen answers its fixed value. Shots of large text use
`energy-large`. Scenarios `energy-consent` (Energie off, consent OUTDATED: the sheet shows `energy.consent.changed`),
`energy-med` (Energie on, medication Ja, limit 30, `energyLow` on, `PUT_display` answers start screen ENERGY) and `energy-large` (Energie on, large text
on, start screen ENERGY, `PUT_display` answers large text off); all take the week of `accepted`. Shaped from ADR 0034 §9; replaced by backend shape-test output in E5.

Energie day (E8b): the day files are the backend's contract fixtures from `docs/adr/0034-fixtures/`, copied byte for byte (never edited), made for
2026-12-07 13:55Z. Run the fixture server with `now` pinned to 2026-12-01 (`/__set?scenario=<name>&now=2026-12-01T12:00:00Z`) so the server
shifts no date and the screen's own clock (the real "today") matches the fixture day. Scenarios, all Energie on (the `energy-med` setup files): `energy-day`
(`energy-day-ok-mixed`: medication yes, the two heart rows grey; `GET_energy_day.date=5.json` = `energy-day-yesterday`, because `?date=2026-12-06` is 5 days from
the pinned 2026-12-01), `energy-fine` (`-ok-fine`, no check answered), `energy-stale` (`-stale`), `energy-no-garmin` (`-no-garmin`), `energy-new`
(`-no-data-yet`). `_base` has `GET_energy_day.json` (= ok-mixed), `GET_energy_day.date=5.json` and `GET_energy_categories.json` (= `energy-categories`).
Writes (moments, check, categories) echo the request body; a moment echo has no `date` (the screen needs it), so in the fixture server a log tap ends as "Niet vastgelegd" (no fixture name matches a uuid path); shots of the result line use the vitest fixtures.

Energie looking ahead (#340, ADR 0034 §22): `energy-ahead` (`energy-day-ahead`: "rond 17:00", outlook READY with `likeToday`), `energy-ahead-soon` (`-ahead-soon`: `lookAhead.at` null, "binnen een uur") and `energy-ahead-waiting` (`-ahead-waiting`: a time while the outlook is WAITING); the other files are those of `energy-fine`, the settings with the limit of the seed (25).

Energie insights (E10): `_base/GET_energy_patterns.json` is `energy-patterns-ok` (so every Energie scenario's door opens a page); scenarios `energy-insights` (`energy-day-ok-mixed` + `energy-patterns-ok`, medication yes, READY outlook), `energy-insights-unclear` and `-unclear-large` (the same day + `energy-patterns-unclear`: three items with no clear link yet, ADR 0034 §19), `energy-insights-none` (the same day, a hand-written patterns file: no card, nothing in progress, five names; what most people read first) and `energy-insights-learning` (`energy-day-learning` + `energy-patterns-learning`: LEARNING outlook, no cards). All copied byte for byte from `docs/adr/0034-fixtures/`; re-copy when the backend regenerates them.

Your watch and what you filled in (ADR 0034 §21, #353): the part "Je horloge en wat jij invulde" of `/energie/gegevens`. Scenarios `energy-measured` (two links, SLEEP and STRESS, and two names with no link),
`energy-measured-large` (the same, large text; 320 wide is the check for "Boodschappen" in the progress list), `energy-measured-count` (12 days of 30: the count and the squares) and `energy-measured-none`
(no link, medicine yes: three names and the line that stress does not count). Day, consent and settings come from `energy-insights` by `$extends`; the patterns are the backend's `energy-patterns-measured`,
`-measured-count` and `-measured-none`, copied byte for byte (listed in `fixture-copies.tsv`; `energy-measured-large` takes the same file as `energy-measured`). The zero state is `energy-insights` itself once its copy of `energy-patterns-ok` has `measured`.

Questions about a moment that stands out (ADR 0034 §20, #339): scenarios `energy-questions` (`GET_energy_day` = `energy-day-questions`, copied byte for byte: a NAP and a DOWN question, one asked moment; setting `questions` on),
`energy-questions-large` (the same day by `$extends`, large text, five own activities so the sheet shows no add tile) and `energy-questions-one` (the same day by `$extends` with one question and no moments; no line in `fixture-copies.tsv`). For pictures: `energy-questions-yesterday` ("Gisteren" with a NAP question, `GET_energy_day.date=5`), `energy-questions-off` (the setting `questions` off) and `energy-questions-answered` (the day after the answer to the first question: the new moment, the question gone; pair it with `energy-questions`' `PUT_energy_moments_aaaaaaaa-0000-4000-8000-000000000001.json` by stubbing `crypto.randomUUID` in the page, and switch scenario between the PUT and the re-read with `/__set`).
Pin `now` like Energie day (`/__set?scenario=<name>&now=2026-12-01T12:00:00Z`). A write answers the echo, so an answer does not change the screen in a shot.

Looking back in Energie, seven days and twelve weeks (ADR 0034 §23, #241): `GET_energy_week` is the backend's `energy-week-*` contract file, copied byte for byte (listed in `fixture-copies.tsv`); the other files come from `energy-fine` (`energy-no-garmin` for no Garmin); the settings carry the limit of the week (25). The dates in these files are the real ones (written for 2026-12-16, the day after "yesterday" 2026-12-15), so they need shift 0: pin `now=2026-12-01` (`/__set?scenario=<name>&now=2026-12-01T12:00:00Z`; any other day shifts every date and every weekday). The fixture server ignores `?end=`: a step back ("Eerder", "Later") is shown by switching the scenario first (`/__set?scenario=energy-week-earlier`), then reading again.
- `energy-week`: a full week to yesterday (2026-12-09 to 2026-12-15), `earlier` set, `later` null, three blocks of weeks; the lowests come at 16:30, 21:00, 20:30, 15:30, 17:00 and 22:00, one night starts lower than the dot, one day has no line, the last day has no BODY score.
- `energy-week-earlier`: the week 2026-12-02 to 2026-12-08 (`earlier` 2026-12-01 and `later` 2026-12-15 both set): a MIXED day (`firstOwnAt` set), a PART day (a hole, no dot), a NONE day, old check data.
- `energy-week-little`: one day with a lowest (FULL) and one PART day in the week, so the block means are null, `earlier` null.
- `energy-week-no-garmin`: no Garmin, all days NONE, three filled-in days, answers over the twelve weeks (BODY and FEELING three averages, MIND two).
- `energy-week-empty`: nothing at all, every day NONE.
- `energy-week-quiet`: nothing in the seven days, something in the twelve weeks and `earlier` set.
- `energy-week-long` (pictures only, `$extends` of `energy-week`, no line in `fixture-copies.tsv`): the same week with an own activity of 23 letters without a space ("Zondagmiddagwandelronde"), a day with eight activities (9 December) and that day without a Lichaam score.
- `energy-week-clock`: the page of 25 to 31 October 2026 (end 31 October): the day of 25 hours (24 October 22:00Z to 25 October 23:00Z) is FULL with its lowest at 23:30, `later` 2026-11-07. Needs `/__set?scenario=energy-week-clock` and, for the dates to stay put, shift 0 too.

Body composition on Gewicht (ADR 0036 §11): scenarios `weight-composition-gain-mixed` (a realistic case, profile LOSE from `food-capped`),
`weight-composition-gain-lean` (GAIN, from `food-gain`), `weight-composition-steady-fat-up` (HOLD, from `food-hold`) and `weight-composition-unclear` (LOSE).
`GET_weight.json` is copied byte for byte from `docs/adr/0036-fixtures/` (never edited); the profile file comes from the named food scenario.
A "before" shot uses `food-capped` (same LOSE profile, composition null); `_base` cannot be selected with `/__set`. The `no-garmin*` `GET_weight.json` files are `docs/adr/0033-fixtures/weight-manual-points.json`
(with `"composition" : null` since ADR 0036 W1); re-copy when the backend regenerates it.
Composition charts (ADR 0037 §5): scenarios `weight-charts-owner-sparse` (UNCLEAR, points only; profile LOSE with a goal that differs
from Garmin's, so the caption shows the profile goal), `weight-charts-dense` (LOSS_MOSTLY_FAT, both lines; profile without a goal, so Garmin's 80 counts) and
`weight-charts-no-water` (no Vocht chart or line). `GET_weight.json` is copied byte for byte from `docs/adr/0037-fixtures/`; the profile
is `food-capped`'s with only `weightGoalKg`/`weightGoalDate` changed to match the fixture's goal source.

Three batteries (ADR 0035, BT4): scenarios `battery-new` (`battery-day-new`: nothing answered, "Beginnen"), `battery-partial` (`battery-day-partial`: some answers
stored, "Verder"), `battery-complete` (`battery-day-complete`: three rows, "Aanpassen"), `battery-old-check` (`battery-day-old-check`: an old day shows "Moeheid: ...";
`GET_energy_day.date=5.json` answers yesterday's date) and `battery-insights` (the complete day + `battery-patterns-ok`: three cards, BODY_NEXT, MIND_SAME and the retiring
FATIGUE_NEXT). All Energie on (the `energy-med` setup files), copied byte for byte from `docs/adr/0035-fixtures/` (never edited), made for 2026-12-07: pin `now` like Energie day
(`/__set?scenario=<name>&now=2026-12-01T12:00:00Z`). A write answers the scenario's fixed body or the echo, so a tapped answer does not change the screen in a shot (the vitest tests hold the flows).
`_base/GET_energy_consent.json` is `energy-consent-none` (version energie-2, never agreed), matching `_base`'s consent NONE.

Something small at a very low score (ADR 0035 §12, #362): `battery-small-offered` (`battery-exercise-offered`, BODY 1 offered; with `PUT_energy_exercise_D` = `battery-exercise-put-200`),
`battery-small-opened` (`battery-exercise-opened`) and `battery-small-never-large` (`battery-exercise-never`, large text) are copies of `docs/adr/0035-fixtures/`; `battery-small-failed` and
`battery-small-failed-large` are the offered day whose PUT answers 500 (a tap on "Niet nu" shows "Niet opgeslagen."); `battery-small-not-now-failed-large` is `battery-exercise-not-now` (listed copy, large text) with the same 500 (a tap on "Nooit meer tonen" fails); `battery-small-over` (the offered day with `overLimit` true, so the over-limit line is
there) and `battery-small-mind-large` (MIND 1 "Even zonder geluid en scherm", the longest title; large text) are changed days under names that are not an original's. `GET_energy_settings` has `exercises` true.
The day is 2026-12-07: pin the server `now` to 2026-12-01 (no shift) and the page clock with `--now 2026-12-07T15:00:00Z`.

The evening reminder (ADR 0035 §11, #245): scenarios `battery-ask-new` (`battery-ask-new`: nothing answered, "Beginnen", the reminder question under "Wat is dit?"),
`battery-ask-partial` and `battery-ask-complete` (the same question under the rows) and `battery-ask-large` (large text). The day is 2026-12-28 and holds `askReminderAt`; `GET_notifications_settings` has `types.dayCheck` false,
`dayCheckAt` 20:00 and `reachesDevice` true (the Meldingen row after "Lage energie"). Day and consent are copies of `docs/adr/0035-fixtures/` (listed); the other files are
those of `battery-new`, with the new settings fields. `PUT /api/notifications/day-check` answers `_base/PUT_notifications_day-check.json` (= `notifications-day-check-on`, a copy). The fixture server answers a
fixed body, so a tap on "Ja, graag" shows the line only through that PUT's answer; the vitest tests hold the states.

Own data (ADR 0049 §1.3, #45): `_base` answers `GET_account` = `{delete: ALLOWED}`; `POST_account_export` and `POST_account_delete` answer
`401 INVALID_CREDENTIALS` (the failed state in a shot; the fixture server cannot give a ticket or a ZIP). Scenario `account-owner`: `GET_account` = `{delete: OWNER}`.

Devices and the second step (ADR 0049 §3, #47): `_base` answers `GET_auth_sessions` (four devices, the first is this one), `GET_auth_second-factor` = off,
`POST_auth_second-factor_setup` (the contract's `setup`) and `POST_auth_second-factor_confirm` (the ten recovery codes); the fixture server cannot hold state, so
the page after a tap shows what the scenario says. Scenario `second-on`: `GET_auth_second-factor` = on, 10 codes left. Scenarios `second-login` and `second-login-wrong`
(logged out): `POST_auth_login` answers `401 SECOND_FACTOR_REQUIRED` / `401 SECOND_FACTOR_INVALID` (a shot of the wrong code switches with `/__set` after the step is open).

How long to keep (ADR 0049 §2.5, #46): `_base` answers `GET_account_retention` = everything kept and `GET_account_retention_preview` = the contract's `preview` (412 days, 130 workouts, 210 messages; the
fixture server ignores the query, so both groups' rows are always there). The PUT has no file: the server echoes the body, whose `history` and `chats` are what the page reads.
Scenario `retention-none`: the preview of nothing to delete (every number 0), for the "...None" card.

The log state on Eten's own day page (ADR 0022 F40): `food-past-low` and `food-past-confirmed` (`GET_food` = the base day as 2026-11-30 with
`logStatus`; open `/food?date=2026-11-30`); `food-past` is the marked one. A lookup Open Food Facts did not answer (ADR 0029 P7): `food-lookup-failed`
(`POST_food_estimate` = `docs/adr/0029-fixtures/estimate-lookup-failed.json`, copied).

Vitamins and minerals (ADR 0041): scenarios `food-micros` (`GET_food` = `food-day-partial`: the partial state with "minstens", coverage and the unknown list;
`POST_food_estimate` = `estimate-photo`: items with micros for the estimate row) and `food-micros-none` (`food-day-none-known`). Copied byte for byte from
`docs/adr/0041-fixtures/` (never edited), day 2026-12-13; the backend's `FoodEndToEndTest` holds the day shape equal to `food-day-partial`.
Re-copied 2026-12-13 after ADR 0042 B1 added `"nova"` to the 0041 day files.

NOVA and the ultra-processed share (ADR 0042): scenarios `food-nova` (`GET_food` = `food-day-partial`: "minstens", coverage, OFF/ESTIMATE/USER chips;
`POST_food_estimate` = `estimate-photo`: items with `nova`), `food-nova-full` (`food-day-full`) and `food-nova-none` (`food-day-none-known`). Copied
byte for byte from `docs/adr/0042-fixtures/` (never edited), day 2026-12-13; `FoodEndToEndTest` holds the three day blocks equal to the server's.
Other scenarios' day bodies have no `nova` key: clients read a missing `nova` as null (no section, no chips), as for `micros`.

The products of an estimated item (ADR 0029 P6): scenario `food-products` (`POST_food_estimate` = `estimate-options`: a clear product, a doubt in
slices and an item without products). Copied byte for byte from `docs/adr/0029-fixtures/` (never edited); the backend's `PhotoEndToEndTest` holds it
equal to the server's answer.

Scenarios: `accepted` (week ACCEPTED, proposal T3 open, meals, busy), `draft-model`, `draft-fallback` (source FALLBACK,
reason FAILED), `generating`, `none`, `no-plan-items` (ADR 0025 A15: week NONE with day items that are occurrences: an extra run today 16:30 `ov:7`, today's fixed
basketball `fx:2026-12-01:19:30`, a SKIPPED fixed strength on Thursday; `acceptedToday` holds today's two; their `id` is the stable negative number of ADR 0025 A17), `coach-off` (enabled=false), `not-configured` (no model linked, setup open), `no-key` (no Garmin key),
`vandaag` (redesign step C1: `GET_food.json` has an unlogged planned meal for EVERY slot, so the app's Vandaag always shows the current
slot's meal with "Gegeten" whatever the clock of the run, and each planned meal has its PLANNED entry, so "Aanpassen" finds the entry after
the stateless re-read; the week is `accepted`'s; used by `mobile/iosApp/UITests/TodayRedesignUITests.swift`),
`settings-errors` (every settings write answers its error: 422 KEY_REJECTED, 400 INVALID_URL, 422 MEALIE_TOKEN_REJECTED, 502
COACH_UNREACHABLE, 401 INVALID_CREDENTIALS, 409 USERNAME_TAKEN; ADR 0021 R32 forms). `_base` answers the settings writes with
success (Garmin key, feeds, Mealie, model, password, users) and `POST /api/coach/connection/models` (ADR 0021 R34) with four model ids; `settings-errors` answers it 502 COACH_UNREACHABLE. `must-change`: the session says `mustChangePassword` (the app shows the
first-login password form, ADR 0021 R33); the fixtures are stateless, so after `PUT /api/auth/password` switch the scenario with
`curl 'http://127.0.0.1:18399/__set?scenario=accepted'` and the app's next session read opens it. `logged-out`: auth
on and no session (the ADR 0018 anonymous answer), so the web opens `/login` and the app its login screen; use it for
login screenshots (`docs/design/brand/login.md`); `/password` shots use `must-change`. `demo-login`: the same, plus
the demo server's `demo` block (ADR 0044 §5.1 D3, a made-up password), for the web's demo notice and button. The screenshot tool's fresh browser
profile always plays the intro, so add `--eval 'new Promise(r=>setTimeout(r,2200))'` to shoot the final state.

`_base/GET_workouts_N.json` (one workout, `GET /api/workouts/{id}`, any id) is the app's `workout-detail.json` (the stub walk, a stub
capture) and `_base/GET_strength_exercises_BENCH_PRESS.DUMBBELL_BENCH_PRESS.json` (`GET /api/strength/exercises/{key}`) is the app's
`adr-strength-exercise.json` (ADR 0015 contract fixture), so the redesign step C2 simulator walk can push a workout and open Kracht ›
exercise › rep range instead of `NOT_MOCKED` (the rep range's `PUT .../settings` uses the echo default).

`_base/GET_journal.json` (Dagboek, `GET /api/journal`) is the app's `journal.json` fixture (a stub capture) with its dates moved to
the fixture "today" (2026-12-01) and yesterday (one moment per day), so the Dagboek page pushed from Vandaag shows content instead of `NOT_MOCKED`.

`GET_coach_note.json` (ADR 0027, the daily coach note): `_base` answers `{"status":"NONE"}` (no card); `vandaag` and
`accepted` answer a READY morning note, so Vandaag shows the card on top.

## File names

`<METHOD>_<path without /api, "/" as "_">[.week=<ISO week>].json`, for example `GET_week.json`, `GET_coach_messages.json`,
`GET_week.week=2026-W50.json` (only for `?week=2026-W50`; wins over the plain file), `POST_week_plans_N_accept.json`
(`N` = any numeric id segment; note a `_base/GET_week.week=...` file also wins over a scenario's plain `GET_week.json` for that week, so put a `.week=` file in the scenario folder to override it; a file with the real id wins). Writes without a file are echoed (see the server header).

**Date segments and `?date=`.** A `YYYY-MM-DD` path segment matches `D` in a file name the way a numeric id matches `N`
(`POST_food_days_D_copy.json` answers `POST /api/food/days/<any date>/copy`; a literal-date file such as
`POST_food_days_2026-12-01_copy.json` still wins). `?date=YYYY-MM-DD` on a GET selects `<name>.date=<offset>.json` when it exists,
the offset being the day distance from the server's "today" (the pinned `now`): `GET_food.date=-1.json` answers
`GET /api/food?date=<yesterday>`, `.date=0` today, `.date=1` tomorrow. Order: `.date=` variant, `.week=` variant, plain file;
without a variant the plain file answers (the old behaviour). Variants are authored for 2026-12-01 and shifted like every
response, so they follow a pinned `now`.

## Content

- A plain JSON body (status 200), or an envelope `{ "$status": 202, "$body": {...}, "$headers": {...} }` (204 = no body).
- `{ "$extends": "<folder>/<file>.json", "$merge": { ...top-level keys to replace } }` builds on another fixture.
- Authored for Tuesday 2026-12-01 ("today"). Dates are shifted when the server's "now" is pinned (`/__set?now=`), see the
  header of `fixture-server.mjs`. Missing route = 404 `NOT_MOCKED` (also logged), so a page that needs a new GET shows up in
  the log. The week fixtures follow ADR 0021 section 9; keep them contract-exact.

Switch while running: `curl -fsS 'http://127.0.0.1:18399/__set?scenario=generating&now=2026-12-01T09:00:00'`. `-f` exits 22 on a
refused scenario (e.g. `_base`), which otherwise leaves the old scenario active (retro 029: a lost shot set). Pin `now` to the
fixture day (2026-12-01), never the real date.

## Food log and daily target (ADR 0022, docs/design/v4/food.md section 15)

`_base` carries the `food-day` content so every scenario still draws the Vandaag "Eten" row: `GET_food.json` (target GARMIN
2250/144, 10 counted entries over Ontbijt/Lunch/Tussendoor, 2 Garmin items not counted + 1 hidden + 1 invalid (id 204, kcal null; the hidden group says "2 verborgen onderdelen"), an unlogged planned
DINNER and a planned SNACK without kcal), `GET_food_target_history.json` (GARMIN, 56 days, 9 complete in the last 28, weight
86,1 to 84,2 with 3 missing days, 6 incomplete days), `GET_food_recent.json` (B24, F29: every item has `slots`: Havermout BREAKFAST, Halfvolle melk BREAKFAST+DINNER, Volkoren
brood LUNCH, Griekse yoghurt BREAKFAST+SNACK, Energiebol and Koekje SNACK; "meal first" gives Avondeten 1+5, Ontbijt 3+3,
Lunch 1+5), `GET_food_products.json` (8 products: one
without kcal, one with a serving, one ml), `GET_food_products_barcode_N.json`, `GET_food_recipes.json` (F1.1),
`POST_food_estimate.json` (3 items, `dropped: 1`); `GET_coach_profile.json` has `weightPaceKgPerWeek: 0.5`. The server
ignores `?q=` and `?weeks=`, and `?date=` unless a `.date=` variant exists (see File names). `POST_food_entries.json` (201, one QUICK entry with an `id`) and
`PATCH_food_entries_N.json` (200, the OFF entry 31) answer with a full F5.1 entry, so clients that decode the answer work;
`DELETE` and `PUT_food_days_<date>` use the echo default. Stateless: a re-read shows the old day.

Scenarios: `food-day` (= base), `food-empty`, `food-garmin` (intake from Garmin, 4 items), `food-over` (-190 / -30,5; entries sum to 2440),
`food-past` (`date` 2026-11-30, `incomplete: true`: "yesterday"), `food-target-adaptive` (ADAPTIVE 2560, 22 complete days),
`food-target-noisy` (ADR 0022 F24: `target.weightGrip` NOISY, 9 weigh-ins; the base carries `weightGrip` OK), `food-target-none` (`target: null`, 3 entries, 5 complete days, no weight at the window start), `food-floor` (1700 - 550 + 0,
`floorApplied`, 1450), `food-rate-limit` (products and barcode 429 FOOD_RATE_LIMIT), `food-not-found` (barcode 404
PRODUCT_NOT_FOUND, no products, no recipes), `food-source-down` (502 FOOD_SOURCE_UNAVAILABLE), `food-estimate-off` (409
COACH_DISABLED, profile `enabled: false`), `food-estimate-unlinked` (coach on, `GET_coach_connection` provider `none`, estimate 503 COACH_UNAVAILABLE), `food-estimate-limit` (429 ESTIMATE_DAILY_LIMIT), `food-estimate-failed` (502
ESTIMATE_FAILED), `food-error` (`GET_food` 500), and `not-configured` also answers the estimate 503 COACH_UNAVAILABLE.

Copy rows (ADR 0022 F20, `docs/design/v4/food-same.md`): `food-same` has an empty today (no entries, no planned meals) and a
`GET_food.date=-1.json` yesterday (2026-11-30) with counted entries in Ontbijt (OFF Havermout + ESTIMATE Banaan) and Lunch
(ESTIMATE Boterham met kaas), so the "Gisteren ... Ook vandaag" rows show for the slots that have started (Ontbijt always, Lunch
from 10:30 on the client clock). `POST_food_days_D_copy.json` (base) answers the copy with two Ontbijt entries.

Own products and alcohol (ADR 0022 F27, F28; `docs/design/v4/batch4.md`): `_base/GET_food_own-products.json` answers `{ "products": [] }` for every
scenario. `food-own` has three own products (`GET_food_own-products`: "Speltbrood van de bakker" in g with macros, "Granola van mijn zus" in g
with barcode `8712345678906`, "Kombucha" in ml with alcohol 0,4), a day (`GET_food`) with one OWN entry (Lunch, 80 g of the spelt bread) and
one ESTIMATE "Pils" (Avondeten, 500 ml, protein 2,5, carbs 18, fat 0, alcohol 19,7) so the dinner footnote and the day line show alcohol,
`GET_food_products_barcode_N` (the granola as `source: "OWN"`, found without asking Open Food Facts) and `POST_food_own-products` (201, the
created product, `ownProductId` 4). `PUT`/`DELETE` of an own product use the echo default. `food-not-found` keeps its files (the add flow
offers "Eigen product toevoegen" on its not-found barcode). `fixed-meal` already carries items with amounts and macros (an absent
`alcoholG` reads as null).

Photo (ADR 0029 section 5): `food-estimate-photo` answers the estimate with one item that has `product` (`{code, name, brand}`, from Open Food
Facts), one with `product: null`, and `assumption` (one clause); `coach-photo` has a USER message with `photo: true` (stored text `[foto] ...`)
followed by a coach reply with a FOOD_LOG card.

Natural portions (ADR 0030): `_base/GET_food_portions.json` is `GET /api/food/portions` (the fixed list, NL/EN singular and plural);
`food-estimate-portions` answers the estimate with a "4 plakjes kalkoenfilet" item (`portion {name, grams, ml}`, `count`, amount =
count x grams), "2 boterhammen" and one plain item with `portion: null, count: null`.

## Spot page `/body/[part]` (ADR 0028 item 19)

`_base/GET_healing_knee-left.json` (`GET /api/healing/{part}`: an open PAIN episode on day 10 with the 10-day curve, 8 reports,
2 past episodes, the usual duration and one running pattern) and `_base/GET_body_suggestions_knee-left.json`
(`GET /api/body/suggestions/{part}`: two exercises, one done today, one held strength advice) are the whole spot page, so
`/body/knee-left` renders against the fixture server in every scenario. The part id is part of the file name (not a numeric `N`
segment), so another part answers `NOT_MOCKED`; copy the two files under that part's name to add one. Shapes follow
`HealingResponse` / `PartSuggestions` (backend `web/StatusResponse.kt`, `frontend/lib/api.ts`).

## Design shot run: D6 line (`tools/screenshot.mjs`)

Every `screenshot.mjs` run prints, after each JSON line, `D6 <route> <width> <scheme> primary=<n>`: the number of visible ink
Primary buttons (D71: `.ui-btn`, `.wk-primary`, `.v3-btn`, `.bm-primary`). D6 allows at most one per view; more prints `OVER`
with the button names, and `--strict-d6` turns it into exit 1. The JSON line carries `d6Primary` and `d6Buttons`.

## Calendars from the phone (ADR 0023)

`_base/GET_integrations.json` holds 4 calendar sources: the 2 ICS feeds plus 2 DEVICE sources (`kind`, `installId`,
`stale`): an iPhone updated recently and a stale iPad (`stale: true`), so every scenario shows both device row states.

`feel` / `feel-saved` (ADR 0031, D79): `GET /api/workouts/{id}` is a run on 2026-11-29 (inside the 7-day feel window of the fixture "today") with `feel: null` / a stored HARD feel with a note. `_base` answers the notification routes (settings, two devices, VAPID key, test, pause).

`weigh-days` (ADR 0022 F25, D80): the `accepted` week with `weighIn` on three days (Mon 30 Nov `PLANNED` = a missed past day, Tue 1 Dec `DONE`, Fri 4 Dec `PLANNED`, the other days `null`), `GET /api/coach/profile` with `weighDays: [1, 2, 5]`, and `GET /api/notifications/settings` in plan mode (`weighDays: [1,2,5]`, no `weighDay`).

## Backlog batch 5 (docs/design/v4/batch5.md)

`behind-normal` (B23, ADR 0014 S8c/S9a): `GET /api/status` is `_base`'s with call NORMAL (OK, readiness 83), lead `{RECOVERY, BEHIND}`,
`recovery.state` BEHIND, HRV 38 ms `BELOW` with `off` and `farOff` true, resting heart rate and Body Battery in range, and
`verdict.because` = `[SIGN_WORSE HRV]`; `GET /api/week` is the `none` week (no planned session today, so the advice is the
no-plan caution). Vandaag reads "Je HRV ligt vandaag flink onder je normaal." (the headline names the far HRV, so S31 shows no
hero reason line: the only mover is the one the headline names) and the why card's because line ("Vooral door lagere HRV", S32 words)
links to `/herstel#herstel-hrv`.

## Vandaag plan and reason line (ADR 0014 S29-S32, BL-206 web part 1)

Four scenarios, all with `_base`'s date 2026-12-01 and the `accepted` week (today: basketball HARD 19:30 `PLANNED`, id 81, plus one
OPEN proposal that Vandaag shows as a card; "Hou het plan" dismisses it and the row sign stays):
- `vandaag-careful-heavy` (U1 + U3): call EASY (step 2, base NORMAL), `because` = lower HRV (BELOW, off) and resting heart rate 55
  (`IN_RANGE` with sign WORSE, the 7-day case), lead `{RECOVERY, IN_PROGRESS}` without a session, so the headline names nothing:
  the hero shows "Door lagere HRV en hogere rusthartslag ›" (link to `/herstel#herstel-hrv`), the why card has no "Vooral door",
  and the basketball row ends "Zwaarder dan je advies" with the stair filled to step 2. The `GET /api/status` writes the whole `verdict`
  and `recovery` (`$merge` replaces top-level keys only).
- `vandaag-normal-heavy` (U2): call NORMAL (step 3), one mover (HRV 50, the headline does not name it), HARD session planned:
  sentence 2 reads "Je kunt gewoon trainen." (not "Train zoals gepland."), and the row carries "Zwaarder dan je advies" with the stair
  filled to step 3 (HARD is step 4, above the call).
- `vandaag-good-spot` (U1): call GO (step 4), no mover, `fits.avoid` = basketball `PATTERN` on `knee-left` (the base's open spot,
  MILD): the basketball row ends "Liever niet: je linkerknie" with that spot's severity mark.
- `vandaag-two-sessions` (U1): the careful day with two sessions today (`acceptedToday`: yoga EASY 08:00, basketball HARD 19:30):
  two rows, two links, only the basketball row carries the sign.

## Vandaag check-in card and failed refresh (v5 §13.5, ADR 0024 §4.3, v4 D16; BL-206 web part 2)

All with the `accepted` week (plan row and coach note as in part 1) and `_base`'s date 2026-12-01; the check-in states are the card's first views:
- `vandaag-spots-due` (U5): check-in open (`done: false`) and three sore spots due (knee-left, gastrocnemius-right, front-deltoid-right: in
  `recovery.spots` and in `GET /api/home` `body.followUps`): the five words, none selected, "Telt mee in je advies" and "Nog 3 zere plekken ›".
  `GET /api/status` writes the whole `recovery` (`$merge` replaces top-level keys); the writes echo (a tap shows "✓ Opgeslagen").
- `energy-moment-now` (#355): `energy-day` with one visit logged 15 minutes before "now" (13:30Z, now 13:45Z), for the marker beside the "now" dot; pin now to 2026-12-07T13:55.
- `battery-large` (#157): `battery-complete` with large text on (`GET_display`), for pictures of the battery card at large text.
- `weight-empty` (#157): Gewicht without a single weigh-in (`points: []`, no latest weight; the profile goal stays), and a two-week target history without weights (`GET_food_target_history.json`). By hand.
- `workouts-manual-connected` (#157): a connected Garmin (`_base`) that also has two workouts written by hand (`GET /api/workouts/manual`,
  30 and 28 Nov): the group "Zelf ingevoerd" under the Garmin rows on `/workouts`. By hand.
- The history of `_base` (`GET_history.json`, 28 days, and `GET_insights.json` `asOf`) runs to 30 Nov, the day before its status date (#141).
- `vandaag-large` (#169): `vandaag-spots-due` with large text on (`GET_display`), for the pictures of Vandaag with an open check-in at large text.
- `vandaag-spots-due-stored` (U5): the same three spots, energy already stored (`checkin {done: true, energy: 4}`): "Fris" selected, "✓ Opgeslagen" beside the link.
- `vandaag-evening` / `vandaag-evening-answered` (U5): phase EVENING (now 20:40Z); check-in open, and answered (collapsed "Meegenomen" + Wijzig): the journal
  row is the card's last row in both, under "Er doet iets pijn".
- `vandaag-night-pending` / `vandaag-night-missing` (U5): `verdict.provisional` true; night PENDING (05:48Z, built on `first-sync`'s status with the learning phase
  over) and MISSING (13:00Z, recovery and sleep `NO_DATA`): "Geeft een voorlopig advies", after a tap "✓ Opgeslagen · je advies is voorlopig"; "Nu ophalen" is the only Primary.
- `vandaag-save-fails` (U5): the spots-due state with `PUT /api/checkin/today` and the three `PUT /api/body/today/{part}/follow-up` answering 500:
  a tap on a word gives "‘Moe’ is niet opgeslagen · Opnieuw" under the words (the word deselected, the spots link stays); a tap in an opened spot gives it under its own track.
- `vandaag-spots-one-fails` (BL-264): the three due spots of `vandaag-spots-due`, only `PUT /api/body/today/knee-left/follow-up` answers 500 (the other two echo, after
  `--write-delay`): a tap in the all-spots row ends with "Bij 1 plek niet opgeslagen", the knee's own line says "‘Zelfde’ is niet opgeslagen · Opnieuw". Three spots stored: `vandaag-spots-due`
  itself (every write echoes); all three failing: `vandaag-save-fails`.
- `vandaag-spot-day1` (BL-263/BL-295): `vandaag-spots-due` plus a fourth spot reported for the first time today (`wrist-left`, `since` = today, day 1; not in
  `GET /api/home` `followUps`): the link says "Nog 3 zere plekken" (never 4) and the pain row says "Vandaag gemeld: ...".
- `spot-closed` (BL-263): `/body/knee-left` after "Weg": `GET /api/healing/knee-left` has `open` null with three earlier times and `GET /api/status` holds
  today's answer GONE; the page shows "Op dit moment niet open." + "Eerdere keren zie je hieronder.", the question with "Weg" selected and "✓ Opgeslagen ...".
- `spot-refused` (BL-263): `PUT /api/body/today/knee-left/follow-up` answers 409 `NO_FOLLOW_UP`: a tap on the spot page ends in "Deze plek staat niet meer open,
  je antwoord is niet opgeslagen." with no "Opnieuw". (A failed save on that page: `vandaag-save-fails`, 500.)
- `body-three-marks` (retro 072): `/body` with a mild (left lower calf), a moderate (left knee) and a bad (right knee) spot, all marked today: every look a mark has, for a change to the map.
- `no-garmin-spots-due` (design review round 2): `no-garmin` (call without Garmin, no level: title "Even checken", an empty status line) plus the three due sore spots of
  `vandaag-spots-due` (`GET /api/home`), so the spots stand open from the start. Its `GET_status.json` carries the same three spots
  in `recovery.spots` (#167), so each row has its day and healing word. Every file `$extends` one of those two scenarios; synthetic.
- `vandaag-sync-fails` (U6): `POST /api/sync` answers 500; `vandaag-sync-disabled`: 503 with a reason (`DISABLED`). Tapping "Bijgewerkt 07:12" reads
  "Ophalen lukte niet · Bijgewerkt 07:12" (the same on Verloop); a fixture with `lastSyncedAt` null would read only "Ophalen lukte niet" (the vitest test holds it).

B10/B20 (ADR 0014 S16c): `_base/GET_status.json` `weeks[].sports` for all 8 weeks, in the contract's order (sessions desc, distance desc,
type key): the current week walking 3 (5 200 m, load null), running 2 (14 200 m, load 210), strength_training 1 (no distance, load 45);
the week of 19 Oct has four types (the "+1 andere" case); the week of 26 Oct is `[]`. `_base/GET_workouts.json` already has runs, walks and hikes with
distance and duration (Trainingen shows duration and, for those types, the pace) and rides (no pace).

B11 (ADR 0021 R44): `accepted/POST_week_workouts_N_move.json` answers `POST /api/week/workouts/{id}/move` (any id) with the accepted week
plus an OPEN `USER` proposal (id 8, `source FALLBACK`, `why ""`, `change.date` 2026-12-04 for Wednesday's strength, so the card reads
"Verplaatsen?" with "vr 4 dec ... in plaats van morgen"); stateless, so a re-read shows no card. `move-refused` is `accepted`'s week
with the move answering 422 `MOVE_NOT_VALID` ("Dat past niet in je week. Kies een andere dag.").

B19 (ADR 0015 K14-K17): `_base/GET_strength.json` has two pinned exercises first (bench press: `e1rmKg` 25, five `recent` sets oldest to newest incl.
one heavy 20 kg x 6; push-up: bodyweight, `kg` null, `e1rmKg` null) before the rest (`pinned: false`, `recent: []`).
`_base/GET_strength_exercises_BENCH_PRESS.DUMBBELL_BENCH_PRESS.json` is `pinned: true` with `e1rmKg` per session (the 7 Nov session is the heavy
one: 20 kg x 6, 6, 5). `PUT_` / `DELETE_strength_exercises_BENCH_PRESS.DUMBBELL_BENCH_PRESS_pin.json` answer the exercise with `pinned`
true / false (stateless: a re-read shows the base again). `strength-pin-limit`: the bench press is not pinned and the PUT answers 409 `PIN_LIMIT`.
`strength-decided` (ADR 0015, 2026-12-26): one open suggestion and two decided ones (the bench press DONE, the dumbbell row DISMISSED) under the
closed disclosure "Gedaan of genegeerd (2)".

## Backlog batch 7: feedback as a GitHub issue (ADR 0032, docs/design/v4/batch7.md)

`_base/GET_feedback.json` answers `{available: true, screenshots: true, dailyLimit: 5}` (the Instellingen row shows, the picker and its
warning show) and `_base/POST_feedback.json` answers 204. Scenarios: `feedback-limit` (POST 429 `FEEDBACK_DAILY_LIMIT`), `feedback-failed`
(POST 502 `FEEDBACK_FAILED`), `feedback-off` (GET `available: false, screenshots: false`: no row). There is no fixture for
`GET /api/admin/feedback/{userId}/{id}/screenshot` (the server answers JSON only): the web viewer is tested with a mocked fetch, and 404
`NOT_MOCKED` shows its "gone" state.

## Backlog batch 8 (docs/design/v4/batch8.md, ADR 0024 §4.6.5)

`behind-note` (I2): `behind-normal`'s status, week and history (`$extends`; a check-in morning, call NORMAL, lead RECOVERY BEHIND,
HRV far off, check-in not done, no planned session) plus `GET_coach_note.json`, a READY MORNING note of about 100 characters (104;
its line count on a phone is not measured) that agrees with the low HRV; synthetic. On an iPhone 17 the note is what makes the check-in cost a step on Vandaag.

## Onboarding: without a Garmin (ADR 0033 sections 5, 10)

Three scenarios for the no-Garmin screens. Every file is COPIED from `docs/adr/0033-fixtures/` (the backend's strict shape
tests produce them), never hand-made; only the empty `GET_workouts.json` (`{"workouts":[],"types":[],"nextBefore":null}`: no Garmin
activities) is written here. All of them answer `GET /api/functions` as `functions-none.json` (`garmin: NONE`, Eten, Gewicht and
Weekplan on, coach off), `GET /api/weight` as `weight-manual-points.json` (`canEnter: true`; three MANUAL points and one GARMIN point)
and `GET /api/workouts/manual` as `manual-workouts-list.json` (a run, a walk linked to plan item 103, a third entry).

- `no-garmin`: `GET_status.json` = `status-checkin-none.json` (call `INSUFFICIENT_DATA`, basis CHECKIN, no check-in yet: the headline asks
  "Hoe voel je je vandaag?"), `GET_food.json` = `food-target-needs-body.json` (`target: null`, `targetNeeds: BODY`: Eten offers
  "Startdoel instellen").
- `no-garmin-good`: `GET_status.json` = `status-checkin-energy4.json` (energy 4, NORMAL, basis CHECKIN: "Je voelt je goed." and the
  foot line), the Eten file of `no-garmin`.
- `no-garmin-food`: `status-checkin-energy4.json`, `GET_food.json` = `food-body-target.json` (target source `BODY`, 2140 kcal) and
  `GET_food_body.json` = `food-body.json` (the saved body data: the form is prefilled). `GET_food_target_history.json` is the base's
  (GARMIN days), so its history rows do not match the BODY target of today. Its `GET_food.json` adds `"floorBasis": "BODY"` (E35,
  §9) by hand, written per §9's example, until the backend's `food-body-target.json` carries it.

O3 fix round (docs/design/onboarding/o3-fixes.md), copied from the ADR fixtures unless noted:

- `no-garmin-empty` (design W-S3): a NONE person with NO Garmin history, for Gewicht, Eten and Verloop. `GET_status.json` =
  `status-checkin-energy4.json` with the current week's `sports` set by hand to `verloop-week-manual-run.json`'s (a run of 5,2 km and a
  strength session: Verloop's Per week lines); `GET_weight.json` = `weight-manual-points.json` without its GARMIN point (MANUAL only);
  `GET_food.json` = `food-body-target.json` + `floorBasis: BODY` (by hand); `GET_food_target_history.json` hand-written: 44 days of
  `source: NONE` (nothing known) and then 12 days of the BODY target (2140 kcal, estimate 2138), weights only from the manual points;
  `GET_workouts.json` empty (no Garmin activities); `GET_food_body.json` and `GET_workouts_manual.json` as in `no-garmin-food`.
- `no-garmin-easy` / `no-garmin-pain`: `status-checkin-energy1.json` (EASY, "Je voelt je leeg.") / `status-checkin-pain-bad.json`
  (REST + COMPLAINT, the rest note and the "Liever niet" row); the rest `$extends` `no-garmin` / `no-garmin-food`.
- `no-garmin-pending`: `functions-pending.json` (the key is saved, no sync yet) and `status-checkin-energy4.json`; the rest
  `$extends` `no-garmin` / `no-garmin-food`.

O3 fix round 2 (docs/design/onboarding/o3-fixes-2.md C7, ADR 0033 E49): `no-garmin-food` has its own `GET_coach_profile.json`, the
base's with `weightDirection: null` and `weightPaceKgPerWeek: 0` (the realistic new-user state, matching `food-body-target.json`'s
direction null, not the base's LOSE); `no-garmin-empty`, `no-garmin-easy`, `no-garmin-pain` and `no-garmin-pending` `$extends` it.

The files are authored for 2026-12-05 (the ADR run), the server's `FIXTURE_TODAY` is 2026-12-01: keep the server's own clock at its
default (no shift) and pin the BROWSER clock, for example `node tools/screenshot.mjs <url> --now 2026-12-05T10:00`.
Writes without a file are echoed (a manual weight, workout or body PUT answers with the body that was sent). The fixtures are
stateless: after `PUT /api/functions/food {"on": false}` the shell's re-read answers the scenario's own file again.

## Onboarding: Functies and hiding (ADR 0033 section 3.3-3.5, 9; O4)

`_base` answers `GET /api/onboarding` as `onboarding-done.json` (`show: false`) and `GET /api/functions` as everything on, CONNECTED,
coach on (`onCount` 4, all twelve `coachSends`, `coachOff` empty): `_base/GET_functions.json` is `functions-all-on.json` copied byte for
byte (no `$extends`/`$merge` on another scenario). `coach-off/GET_functions.json` is `functions-all-on-coach-off.json` (everything on, coach
off, so the Functies coach row says "Uit"). Every existing walk is unchanged. All of these files are COPIED byte for byte from
`docs/adr/0033-fixtures/`:

- `functions-off`: `functions-off.json` (Weekplan and Eten off, Gewicht on, coach off: `onCount` 1, `coachOff` WEEK and FOOD),
  `GET_notifications_settings.json` = `notifications-hidden.json` (`hidden`: weighIn, week), and the coach-off profile, integrations and
  week, so Instellingen › Coach and the chat show the consent card with "Staat uit" and `optin.offNoPlan`.
- `functions-found`: `functions-found.json` (Eten off with `FOUND` 12, Gewicht off with `WEIGHT_NONE`).
- `functions-none-known`: `functions-none-known.json` (Eten and Gewicht off, `FOOD_NONE` and `WEIGHT_NONE`).
- `functions-waiting`: `functions-waiting.json` (CONNECTED, Eten and Gewicht off with `WAITING`, coach off).
- `functions-pending`: `functions-pending.json` (key saved, no sync yet: the Garmin block with "Ik heb geen Garmin").
- `functions-none`: `functions-none.json` (NONE, everything on: the Garmin block and the startdoel door).
- `notifications-hidden-none`: `functions-none.json` and `notifications-hidden-none.json` (`hidden`: workout, garmin).

The `functions-*` scenarios and `notifications-hidden-none` also answer the four function writes, so the Functies page can walk its
done line (since E58 a write's 200 body must be the whole view, and the server's echo default is not): `PUT_functions_week.json`,
`PUT_functions_food.json` and `PUT_functions_weight.json` (the route `PUT /api/functions/{week,food,weight}`; the function name is
part of the file name, not an `N` segment) and `PUT_functions_garmin.json`. Source: each is that scenario's own ADR view (the
`docs/adr/0033-fixtures/functions-*.json` its `GET_functions.json` copies) with the one function flipped (`on` the other way, `why`
null, `onCount` plus or minus 1, `coachSends` and `coachOff` recomputed by the section 3.3/3.4 rules), HAND-DERIVED because the ADR has
no per-write fixtures; `PUT_functions_garmin.json` is `functions-none.json` copied byte for byte. Stateless like the rest: the
answer is the same whatever `on` the body holds, and a re-read answers the scenario's `GET_functions.json` again.

## Onboarding: the flow at /welkom (ADR 0033 section 2, 4; D94; O5)

`_base` answers `GET /api/onboarding` as `show: false` (an existing user never sees `/welkom`). These four scenarios answer `show: true`
and the first-sync strip (`GET /api/sync/status` with `backfill` 5 of 10 days in, 2 with data, normal needs 14, active). Every
`GET_onboarding.json` and `GET_sync_status.json` is `docs/adr/0033-fixtures/{onboarding-*,sync-status-backfill}.json` copied byte for
byte; the `GET_functions.json` and `PUT_functions_*.json` are the existing `functions-*` scenario files, copied byte for byte. Walk
them at `/welkom` (the fixture server is stateless: the step written by `PUT /api/onboarding` is not remembered, a reload answers the
scenario's step again).

- `onboarding-new`: `onboarding-new.json` (step WELCOME) and `functions-pending-unanswered.json` (byte copy, no `$merge`), so step 1
  shows the Ja / Nee track. The write `PUT /api/functions/garmin` answers `functions-pending` (the Ja path: facts and key form);
  `PUT /api/garmin/key` is `_base`'s; `POST_sync.json` is `sync-post-started.json` (byte copy: the plain body, so the server answers 200).
- `onboarding-functions`: `onboarding-functions.json` (step FUNCTIONS) with `functions-connected-evidence` (Gewicht off, WAITING), the
  strip in step 2, and `GET_status.json` / `GET_home.json` = `status-first-sync.json` / `home-first-sync.json` (Vandaag in the preview).
- `onboarding-waiting`: `onboarding-functions.json` with `functions-waiting` (Eten and Gewicht off, WAITING, coach off), its four
  function writes and the same first-sync status and home.
- `onboarding-pending`: `onboarding-functions.json` with `functions-pending` (key saved, no sync) and its four function writes: step 2
  without Garmin and the `strip.noKey` line (no `GET_sync_status.json`, so `_base`'s finished sync answers it); `GET_status.json` is
  `status-checkin-none.json` (the check-in basis; `GET /api/home` stays `_base`'s, the ADR has no home for it).
- `first-sync`: a CONNECTED `show: false` user in the first sync (what the gate lets reach Vandaag while backfill is active):
  `status-first-sync`, `home-first-sync`, `sync-status-backfill` (5 of 10 days in), the connected-evidence functions. Shoot `/` for
  `today.first` and `today.coachReading`.
- `first-sync-coach` (O5 round 2 V11): `first-sync` with `functions-all-on.json` (byte copy, coach on) and the coach note NONE (`_base`'s;
  the note waits while the sync is active, ADR N5): the proof for `today.coachReading`.
- O5 round 2 V11: `first-sync`, `onboarding-functions` and `onboarding-waiting` answer `sync-status-backfill-progress-learning.json`
  (byte copy; 180 days, 39 in, so a strip with ticks). Every onboarding scenario and `first-sync*` has a DERIVED `GET_coach_profile.json`
  (`$extends` `_base`, `$merge` `weightDirection: null`: nothing chosen on step 2). `first-sync*`, `onboarding-functions`,
  `onboarding-waiting` and `onboarding-pending` have DERIVED `GET_food.json` (`_base` with no target, no entries, no planned meals:
  Eten shows its real empty words) and `GET_strength.json` (`_base` with `advice: []`: no Kracht proposals).
- O5 round 3: every `onboarding-strip-*` has the same derived coach profile (no direction). `onboarding-strip-failed-invalid` is
  `onboarding-strip-failed` with `GET_garmin_connection.json` = `_base` with `state: "INVALID"` (DERIVED: the ADR has no refused-key
  connection fixture): the failed strip shows the key words and Connect.
- `onboarding-strip-{failed,progress-start,progress-learning,progress-known,rest,done,short,short-one}`: step FUNCTIONS with
  `GET_sync_status.json` = the matching `sync-status-backfill-*.json` (180 days of history), one scenario per strip state.

## Backlog batch 9 (docs/design/v4/batch9.md; ADR 0022 F31, F32; ADR 0025 A24)

A realistic case in shapes and counts only, synthetic names. Authored for 2026-12-01, coach on and a model linked (the base's).

- `usage-eten`: a fixed breakfast of 3 items (`fixedMealId` `6f1c0a52-...-0000000000a1`, 422 kcal) not logged yet, under a logged QUICK
  coffee (`Koffie met melk`, 40 kcal, protein null); lunch has 4 ESTIMATE items, one of them (`Boterham met pindakaas`) with protein
  null. So the fixed row stands FIRST in Ontbijt (F31.3), the add flow opens on Gepland, and the editor of the coffee and of that
  lunch item offers "Laat de coach schatten" (F32). `POST_food_entries_N_estimate-macros.json` answers 200 with protein 2.5 filled
  (`filled: ["proteinG"]`, carbs 3 and fat 2 as the entry's own; 4 x 2.5 + 12 + 18 = 40 kcal); one answer for every id. The profile carries
  the fixed meal. Nothing is stored: the day does not change after Opslaan (stateless fixtures).
- `usage-eten-done`: `$extends` `usage-eten`; the fixed meal is logged (3 PLANNED lines with the `fixedMealId`) and no planned meal is
  left (its `plannedMeals` row says `logged: true`), so the add flow opens on Beschrijven (F31.2).
- `note-feel` (ADR 0027 N8): `_base`'s Vandaag with a READY note that asks how a workout went (`feelAsk`), so the two answers stand under it. The
  PUT is the server's echo, so a tap shows "Opgeslagen: ...".
- `coach-feel` (ADR 0025 A24, ADR 0027 N6; a design glance and `frontend/tests/week/CoachFeelCard.test.tsx`): a READY morning note
  that asks about yesterday's run, and a coach message with an OPEN `FEEL` card (title, the one line `Ging goed`, `Opslaan` / `Niet nu`,
  refresh `today`).

## Backlog batch 10 (docs/design/v4/batch10.md; ADR 0022 F34)

A realistic case in shapes and counts only, synthetic names. Settings › Coach › Vaste maaltijden, coach on and a model linked (the base's).

- `fixed-meal-gap`: `_base` plus usage-eten's fixed breakfast (`6f1c0a52-...-0000000000a1`, 3 items), with `Banaan` kcal-only (105 kcal, protein, carbs
  and fat null), as a fixed-meal item without macros. Open the breakfast: the marker "alleen calorieën" joins Banaan's line and
  "Laat de coach schatten" stands under it. `POST_food_estimate-macros.json` (F34.2, the stateless item route) answers 200
  `{proteinG 1.2, carbsG 24.3, fatG 0.4, alcoholG null, filled [proteinG, carbsG, fatG]}` (4 x 1.2 + 4 x 24.3 + 9 x 0.4 = 105.6), one
  answer for every item. Nothing is stored until Opslaan (stateless fixtures: the profile does not change).
- `fixed-meal-gap-refused`: `$extends` `fixed-meal-gap` (the profile); the POST answers 422 `MACROS_NOT_ESTIMATED`: the link goes and
  "De coach kon dit niet goed schatten." shows under the item (`food.fixedItems.notEstimated`).

## Coach cost (ADR 0043 §7; design review shots docs/design/v5/coach-cost/)

Settings › Coach › Taalmodel, the "Kosten" row. Each folder replaces only `GET_coach_connection.json`, copied from `docs/adr/0043-fixtures/`.

- `cost-measured`: MEASURED over 18 days (`connection-measured.json`); `POST_coach_connection_estimate.json` answers the link form's live
  estimate (`estimate-response.json`).
- `cost-measured-first-day`: MEASURED over 1 day (`connection-measured-first-day.json`).
- `cost-estimate`, `cost-unknown-price`, `cost-local`: linked without a recorded call / unknown price / a local model.
- `cost-env`: hand-written, the measured state with `managedBy: ENV`, `priceSource: ENV`, 14 days, 0.30 / 2.50 (the stub ENV of §8).
- `cost-price-rise`: `gemini-3.8-flash` with a known price rise (`connection-price-rise.json`, #225): the line under the price line.

## Saved meals (ADR 0022 F36; docs/design/v4/saved-meals.md D97 §9)

Hand-written, synthetic, authored for 2026-12-01 (the fixture "today"; nothing shifts). Scenario `saved-meals` replaces `GET_food.json` and adds the
meal routes; the rest is `_base`.

- `GET_food.json` (`$extends` `_base`, entries replaced): a breakfast with an OFF item in grams (`Havermout`), a counted portion (`Banaan`, 1 stuk),
  a QUICK item (`Koffie met melk`) and one entry without kcal (`Onbekende muesli`: named as "left out" in the save form); a lunch of two OFF items,
  so Ontbijt and Lunch both show "Bewaar maaltijd" beside "Maak dit je vaste ...".
- `GET_food_meals.json`: 10 saved meals (the door says 10, so the list shows its filter): `Griekse yoghurt` of 1 item, `Grote salade met alles erin` of
  9 items, a 60-character name (`Pasta met tomatensaus, courgette, champignons plus basilicum`) and `Linzensoep van mama` / `Crème brûlée` for the
  accent filter. A fixture dir without this file is an older server (404): no door, no verb, no group.
- `POST_food_days_D_meals.json` (201 `{entries}`, three lunch entries 911 to 913), `POST_food_meals.json` (201, the saved meal "Ontbijt"),
  `PUT_food_meals_N.json` (200, meal 1 unchanged). `DELETE /api/food/meals/{id}` has no file (the server answers 204). Stateless: the list
  does not change after a write.
- `saved-meals-taken`: `saved-meals` with `POST_food_meals.json` answering 409 `SAVED_MEAL_NAME_TAKEN` (the replace question; the
  fixtures are stateless, so "Vervangen" gets the same 409 again).
- `saved-meals-empty`: the same day with `{"meals": []}` (no door) and `POST /api/food/meals` answering 201: save a meal, with or without a
  panel used before, and see that nothing breaks without a door. Stateless, so the list read after the save is empty again (the door
  itself does not appear: the unit tests cover that).
- Meal 3 (`Grote salade met alles erin`) has `proteinG: null` and `carbsG: null` (F36.5: a macro is null when an item does not know it); its row and
  log step drop the unknown macros.

## Eaten next to burned on Gewicht (ADR 0022 F37; docs/design/v4/burned-eaten.md D98)

Scenario `burned-eaten`: `GET_food_target_history.json` is `docs/adr/0022-fixtures/food-target-history-burned.json` byte for byte (never edited; a vitest
test holds them equal), the rest is `_base`. Its today is Wednesday 2026-12-09 and the section takes the last day of the answer as today, so keep `now`
on 2026-12-01 (no shift) and pin the BROWSER clock to 2026-12-09. Route `/gewicht`. The running week opens; ‹ goes to the week of 30 November (every day
word), four times ‹ to the week of 9 November (the largest differences and a day with nothing).

"Is this day complete?" (F38, design section 8): scenario `burned-eaten-said` is `burned-eaten` with `GET_food_target_history.json` =
`docs/adr/0022-fixtures/food-target-history-said.json` byte for byte (a vitest test holds them equal). Running week (today Wed 9 Dec): Mon 7 Dec `LOW` with a
burned value (1.300 eaten, 4.085 burned, so the open day has resting, active, the reason and the button), Tue 8 Dec `CONFIRMED` ("Er ontbreekt nog iets").
The week before: Thu 3 Dec `MARKED`, Fri 4 Dec `LOW` without a burned value (it opens with only the reason and the button), Sat 5 Dec burned and no intake (no line).
Start: `node tools/fixture-server.mjs --scenario burned-eaten-said` (no `now`), open `/gewicht` with the browser clock pinned to 2026-12-09.
The PUT answers the echo default (200 with the body), so a tap shows the saving and then a read of the same answer: the stateless server cannot show the result, and the picture of SAVE_FAILED needs a scenario whose `PUT_food_days_D.json` answers an error.

## Help with planning (ADR 0051 step 1; docs/design/ux/2026-12-26-week-planner-look.md)
`GET_functions.json` comes from `docs/adr/0051-fixtures` (`fixture-copies.tsv`). The question shows only on Friday to Sunday: pin the server and the browser clock to
2027-01-08, and open `localhost`, not `127.0.0.1` (`next dev` does not hydrate there).
- Vandaag (`/`): `planning-ask` (the question; "Ja, graag" answers yes), `planning-ask-no` (the PUT answers no), `planning-ask-fails` (it answers 500), `planning-ask-large` ("Grote letters").
- `/welkom` step Functies: `planning-setup`, `planning-setup-no`, `planning-setup-fails`, `planning-setup-food` (Eten on, so the weight question stands under it).
- Instellingen › Functies: `planning-never` (off), `planning-never-on` (the tap turns it on), `planning-yes`, `planning-no`.
- Step 2, the message about the week on Vandaag: `week-message-open`, `-rules` (no coach, a sore spot), `-meals`, `-taken`, `-skipped`, `-empty`, `-fixed`, `-pause` (also Functies), `-monday`, `-night` ("Nu ophalen"),
  `-fails` (taking it answers 500), `-undo-fails` ("Toch niet" answers 500). The week comes from `week-message-*.json`, written for its real dates: leave the server on its own day (`now=2026-12-01`, no shift) and pin only
  the browser clock: 2027-01-10T18:30 (`-monday`: 2027-01-11T07:40). The server keeps nothing: after "Niet deze week" its next read is `OPEN` again, so the card comes back; for that line use `-skipped`.
