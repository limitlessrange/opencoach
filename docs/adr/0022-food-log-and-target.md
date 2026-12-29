# ADR 0022: Food log and adaptive calorie target (MyFitnessPal replacement)

- Status: accepted (2026-11-29, shaping answers in `agent-os/specs/2026-11-29-1600-food-log/shape.md`)
- Builds on ADR 0021 (coach, LanguageModel port, Mealie, planned meals, weight trend, coach profile, setup).
- Slice 2 of the week planner + coach work. The rules marked **S1/S2** are safety invariants in the sense of
  `agent-os/standards/testing/test-levels.md` "Safety invariants": one predicate, one function, every entry point,
  a property test with an independent oracle, written with the function.

## Context
MyFitnessPal became paid; the user wants GarminCoach to log food and set a daily target, so the coach can coach eating
and weight too. User decisions (2026-11-29):
1. Logging v1: "ate my planned meal" (Mealie), Open Food Facts search + barcode (barcode in the app), "describe it"
   estimates by the user's own language model, quick kcal entry.
2. Daily target **adaptive**: start from Garmin's burned calories; after enough logging, learn real expenditure from
   intake vs the weight trend.
3. Pace **0.5 kg/week**, with a hard safety floor.
4. **Import Garmin's food log** (MyFitnessPal may have synced there), read-only.
5. Mainline development again (commit + ff main, never push).

Facts checked (2026-11-29):
- Garmin: `GET /nutrition-service/food/logs/{date}` → `DailyNutritionSummaryDTO` (`dailyNutritionContent` calories/
  protein/carbs/fat, `mealDetails[].loggedFoods[]` with `foodMetaData.foodName`, `nutritionContent`, `servingQty`,
  `logCategory`, `mealDateTimeWithOffset`) (`docs/garmin/personal-api-schemas.txt:59-62, :831-960`). Daily summary kcal
  (`totalKilocalories`, `activeKilocalories`, `bmrKilocalories`) exists in the spec but is stored only in
  `daily_summary.raw` today (V1 has no columns).
- Open Food Facts (spike against the staging server, no personal data): product read
  `GET /api/v3/product/{code}.json?fields=…` → `status: "success"`, `result.id: "product_found"`, nutriments per 100 g
  `energy-kcal_100g`, `proteins_100g`, `carbohydrates_100g`, `fat_100g`; a miss returns `errors[]` with
  `product_not_found`. Full-text search is NOT in v2/v3: search-a-licious `GET https://search.openfoodfacts.org/search
  ?q=&langs=&page_size=&page=&fields=`. Limits (per IP, so per GarminCoach server): 15 product reads/min, 10
  searches/min, "don't use it for search-as-you-type". User-Agent `AppName/Version (contact)`. Data ODbL 1.0
  (contents DbCL), attribution to Open Food Facts with a link, share-alike, do not mix with other product data, "must
  not be used for medical purposes".
- Mealie recipe nutrition (`nutrition.calories`, `proteinContent`, `carbohydrateContent`, `fatContent`, strings): only
  calories are parsed today (`MealieClient.kt:122`); the rest sits in `mealie_recipe.raw`.
- Weight arrives in grams in reality (ADR 0021 R30, observed 2026-11-29); weight trend is in kg after that fix.

## 0. What leaves the server (amends ADR 0021 §0)
- Open Food Facts receives only barcodes and search text, with the generic User-Agent of §4; never a user id. The brand
  and product name that a description names count as search text (ADR 0029 P5). The server never sends the description
  itself; the name is the model's own short text, cut to length (the remaining risk is in P5.1).
- The user's language model receives only the food description of a `describe` request (plus the language), or, for
  "Laat de coach schatten" on a logged item (F32) or on an item of a fixed meal (F34), that item's name and amount (plus
  the language). Requires the coach opt-in and the user's own connection (ADR 0021 R16); no other context.
- The coach's `CoachContext` gains intake totals and the target (numbers only, no food names).

## 1. Sources of intake
| source | how | editable |
|---|---|---|
| `PLANNED` | one tap on a planned meal (ADR 0021): Mealie recipe nutrition × servings eaten (default 1) | yes |
| `MEALIE` | any Mealie recipe from the cache, servings | yes |
| `OFF` | Open Food Facts product (barcode or search), amount in g/ml or servings | yes |
| `ESTIMATE` | the user's model estimates items from a description; the user confirms/edits each item first | yes |
| `QUICK` | name optional, kcal (macros optional) | yes |
| `OWN` | the person's own product per 100 g or ml (F28), amount in g/ml or a portion; nutrition copied onto the entry | yes |
| `GARMIN` | imported Garmin food log items (read-only) | no (can be hidden) |

**Day intake rule:** a day's intake = the sum of its GarminCoach entries (all sources except GARMIN) when at least one
exists; otherwise the Garmin day totals (`dailyNutritionContent`). Never both (no double counting when the user logs
in two places). Hidden GARMIN items do not count.

## 2. Safety invariants
### S1 Nutrition validity (`NutritionValidator`, core, one function)
Predicate for every stored entry and every estimate item shown to the user:
`0 ≤ kcal ≤ 3000`; `protein, carbs, fat ≥ 0` (null = unknown, allowed); when all three macros are known,
`|4·protein + 4·carbs + 9·fat − kcal| ≤ max(20, 0.15·kcal)`; amount `> 0` and `≤ 3000` g/ml or `≤ 20` servings; name
`≤ 120` chars, no control characters. Entry points: POST/PATCH entries, estimate parsing, Garmin import (an invalid
Garmin item is stored hidden with `invalid=true`, never counted), Mealie/OFF conversion. Invalid →
400 `INVALID_NUTRITION` with `field`. Estimates are NEVER stored without an explicit user POST.

### S2 Target safety (`TargetCalculator`, core, one function; the API, the coach context and the planner call it)
Inputs: expenditure estimate `E` (§3), pace `p` kg/week ∈ {0, 0.25, 0.5, 0.75}, current weight `W` (7-day avg, else
latest), Garmin BMR mean `B` (null allowed), today's planned workout intensity.
- `deficit = min(p · 7700 / 7, 1000, 0.01 · W · 7700 / 7)`; `p = 0` or goal reached (avg7 ≤ goal) → deficit 0.
- `base = E − deficit`; training adjustment `t` = +100 EASY, +200 NORMAL, +300 HARD, 0 REST/none (from today's accepted
  plan; no plan → 0).
- `floor = max(1200, B ?: 0)`; `target = max(floor, round10(base + t))`; `floorApplied = (base + t) < floor`.
- Protein target `= round(1.8 · (goalKg ?: W))` g.
- No `E` (no Garmin kcal and no adaptive estimate) → target `null`, source `NONE` (UI explains, never guesses).
Property test (independent oracle): target ≥ floor; deficit ≤ each cap; target non-increasing in `p`; target ≥ E −
1000; protein > 0; null only when E is null.

## 3. Expenditure estimate (core `ExpenditureEstimator`, pure)
- **Garmin estimate** `E_g` = mean `totalKilocalories` of the last 7 complete Garmin days before today (≥ 4 days, else
  null).
- **Complete log day** (amended by F38: the person can also say it is complete, and a day that burned more than usual is held to the usual burn): not marked incomplete by the user, and intake ≥ 0.5 · that day's Garmin total kcal (or
  ≥ 1200 when Garmin kcal is missing). GARMIN-sourced days count when their totals meet the same rule.
- **Adaptive estimate** `E_a` (needs ≥ 14 complete days in the last 28 and a weight slope with grip `OK`, F24; the
  avg7-difference below is the original rule): `mean intake over complete days − 7700 · (avg7(end) − avg7(start)) / days(window)`, clamped to
  `[0.75 · E_g, 1.25 · E_g]` when `E_g` exists, then smoothed: `E_a(today) = 0.8 · E_a(yesterday) + 0.2 · measured`
  (stored daily in `food_target_day`).
- `E = E_a` when available (source `ADAPTIVE`), else `E_g` (source `GARMIN`), else null (`NONE`).

## 4. Integrations
- **Garmin food log**: new stream `FOOD_LOG(Kind.PER_DAY)` per `garmin/adding-an-endpoint.md`, backfill 120 days
  (own `minBackfillDays`, extend the planner rule to PER_DAY streams), then the usual overlap. Stores
  `garmin_food_day (user_id, calendar_date, kcal, protein, carbs, fat, raw)` and each `loggedFoods[]` as a `food_entry`
  with `source=GARMIN`, `external_id = logId` (natural key `(user_id, source, external_id)`). DTOs generated from the
  official spec; a real-shape difference is an observed deviation only. How often a run fetches it: ADR 0001 A2.1-A2.4
  (once a day while a user has had no Garmin food for 30 days; every run otherwise; a manual run always).
- **Daily summary kcal**: new columns `total_kcal`, `active_kcal`, `bmr_kcal` on `daily_summary` (new migration),
  mapped from the generated DTO the client already uses (verify the V2 DTO field names; if they are only in
  `UserDailySummaryDto`, map from that, no hand-written DTO). Old rows: backfill from `raw` in the migration.
- **Open Food Facts** (`app/food/OpenFoodFactsClient`, JDK HttpClient via `OutboundHttp`, 10 s): product read on
  `https://world.openfoodfacts.org/api/v3/product/{code}.json?fields=code,product_name,product_name_nl,product_name_en,
  brands,serving_size,serving_quantity,nutriments`; search on `https://search.openfoodfacts.org/search?q=&langs=nl,en
  &page_size=20&fields=…`. Server-wide token buckets **below** OFF's per-IP limits (product 12/min, search 8/min, shared
  by all users); over the limit → 429 `FOOD_RATE_LIMIT` (never call OFF). Search only on explicit submit, min 3 chars.
  User-Agent `GarminCoach/<version> (<garmincoach.food.off-contact>)`, contact configured by the admin (README); unset →
  `GarminCoach/<version> (self-hosted)`. Products cached in `food_product` (OFF data only, never mixed with other
  sources; refreshed after 30 days on use); recent products per user come from their entries, no API call.
  Attribution in the clients wherever OFF data is shown: §10 `off.attribution` with a link to the product page.
  No OFF writes.
- **Mealie**: parse `proteinContent`, `carbohydrateContent`, `fatContent` like calories (number or numeric string,
  else null) into new `mealie_recipe` columns.
- **Estimate**: `ModelRequest(purpose = ESTIMATE_FOOD)` (new enum value) with a strict JSON schema
  `{items:[{name, amount, unit: g|ml|serving, kcal, protein, carbs, fat}]}` (max 10 items), 30 s timeout, parsed with
  `MiniJson`, every item through S1; invalid items are dropped and counted. Daily limit 30 per user
  (`garmincoach.food.daily-estimate-limit`).

## 5. Coach integration
`CoachContext` gains `nutrition: {targetKcal, proteinTargetG, todayIntakeKcal, todayProteinG, avg7IntakeKcal,
avg7TargetKcal, completeDays7, source}` (numbers only). The week planner keeps meals as in ADR 0021 (portion sizing to
the target is a later slice). Profile gains `weightPaceKgPerWeek` (0 | 0.25 | 0.5 | 0.75, default 0.5), editable in
Settings › Coach and by `update_profile` in the intake.

## 6. Schema (new Flyway files; V19 is ADR 0021's weight fix)
`V20__daily_summary_kcal.sql`, `V21__food.sql` (F1: `food_entry`, `garmin_food_day`), `V22__food_log.sql` (F2:
`food_product` (global, no user data, no RLS), `food_day` (`incomplete` flag), `food_target_day` (stored `E_a`, `E_g`,
target, source per day), `mealie_recipe` macro columns, `coach_profile.weight_pace_kg_per_week`). User tables: `user_id` + RLS + grants +
cascade (ALL_DATA_TABLES, R10/R14 of ADR 0021).

## 7. REST contract (fixed; both clients copy it)
**`GET /api/food?date=2026-11-30`** (default today) → 200
```json
{ "date": "2026-11-30",
  "target": { "kcal": 2250, "proteinG": 144, "source": "GARMIN", "expenditureKcal": 2600, "deficitKcal": 550,
              "trainingAdjustKcal": 200, "floorApplied": false },
  "totals": { "kcal": 1430, "proteinG": 96, "carbsG": 150, "fatG": 48 },
  "remaining": { "kcal": 820, "proteinG": 48 },
  "intakeSource": "GARMINCOACH",
  "incomplete": false,
  "entries": [ { "id": 31, "slot": "LUNCH", "source": "OFF", "name": "Volkoren brood", "amount": 70, "unit": "g",
                 "kcal": 170, "proteinG": 7.2, "carbsG": 28.0, "fatG": 2.1, "productCode": "8710400000000",
                 "editable": true, "hidden": false } ],
  "plannedMeals": [ { "plannedMealId": 40, "slot": "DINNER", "recipeName": "Linzensoep", "kcalPerServing": 420,
                      "proteinPerServingG": 22, "logged": false } ],
  "offAttribution": true }
```
`target` null when source NONE; `intakeSource` GARMINCOACH | GARMIN | NONE (§1 rule); macros null = unknown; `hidden`
GARMIN items are listed with `hidden: true` and not counted.
- `POST /api/food/entries {date, slot, source, name, amount, unit, kcal, proteinG, carbsG, fatG, productCode?,
  recipeId?, plannedMealId?, servings?}` → 201 entry | 400 `INVALID_NUTRITION` (+`field`) | 400 `INVALID_SOURCE`
  (GARMIN never via POST). For `PLANNED`/`MEALIE` the server computes nutrition from the recipe × servings (client
  values ignored). `PATCH /api/food/entries/{id}` (same fields; GARMIN only `hidden`) → 200 | 400 | 404
  `ENTRY_NOT_FOUND`. `DELETE` → 204.
- `PUT /api/food/days/{date} {incomplete | complete}` → 204 (`complete`: F38).
- `PUT /api/food/days/{date}/skips {plannedMealId | fixedMealId, skipped}` → 204 | 400 `INVALID_PARAMETER` | 400
  `INVALID_DATE` | 404 `MEAL_NOT_FOUND`; each `plannedMeals` item carries `skipped` (F35).
- `POST /api/food/days/{date}/copy {from, slot}` → 201 `{ "entries": [entry…] }` | 409 `COPY_STALE` | 400 `INVALID_DATE` /
  `INVALID_PARAMETER` (F20).
- `GET /api/food/products/barcode/{code}` → 200 product | 404 `PRODUCT_NOT_FOUND` | 429 `FOOD_RATE_LIMIT` | 502
  `FOOD_SOURCE_UNAVAILABLE`. Product: `{ "code", "name", "brand", "per100": {"kcal", "proteinG", "carbsG", "fatG"},
  "servingG": 30|null, "servingLabel": "1 stuk (30 g)"|null, "unit": "g"|"ml" }`.
- `GET /api/food/products?q=` (3..80 chars) → `{ "products": [product…] }` (max 20) | 400 `QUERY_TOO_SHORT` | 429 |
  502. `GET /api/food/recent?limit=20` → recent distinct items of this user (no API call); each item carries `slots`,
  the meals it was logged in (F29).
- `POST /api/food/estimate {text (3..500), language}` → `{ "items": [ {name, amount, unit, kcal, proteinG, carbsG,
  fatG} ], "dropped": 0 }` | 409 `COACH_DISABLED` | 503 `COACH_UNAVAILABLE` | 429 `ESTIMATE_DAILY_LIMIT` | 502
  `ESTIMATE_FAILED` | 503 `MODEL_BUSY` (the model and its backup were busy or too slow, ADR 0021 R39). Nothing is
  stored.
- `POST /api/food/entries/{id}/estimate-macros {language}` → 200 `{proteinG, carbsG, fatG, alcoholG, filled: [...]}`, the
  unknown macros of one QUICK or ESTIMATE entry estimated to fit its kcal; nothing is stored (F32) | 404
  `ENTRY_NOT_FOUND` | 409 `MACROS_KNOWN` | 422 `MACROS_NOT_ESTIMATED` | the errors of `/estimate` above.
- `POST /api/food/estimate-macros {language, item: {name, amount, unit, kcal, proteinG, carbsG, fatG, alcoholG}}` → 200 the
  shape above for an item the client holds (a fixed-meal item, F34); stateless, nothing is stored | 400 `INVALID_NUTRITION`
  (+`field`) | 400 `INVALID_PARAMETER` | 409 `MACROS_KNOWN` | 422 `MACROS_NOT_ESTIMATED` | the errors of `/estimate` above.
- `GET /api/food/target/history?weeks=8` → `{ "days": [ {date, intakeKcal|null, complete, weightAvg7Kg|null,
  expenditureKcal|null, source, targetKcal|null} ] }`.
- `GET/PUT /api/coach/profile` gain `weightPaceKgPerWeek`.

## 8. Clients (both; design v4)
Vandaag "Eten" row (kcal left of target, protein); a day food page (slots, totals, remaining, planned meals with one
tap, hidden Garmin items, incomplete toggle); an add flow with Gepland / Zoeken / Barcode (app only: VisionKit
`DataScannerViewController` through the Swift shell, result passed to the product lookup) / Beschrijf / Snel; a target
page explaining expenditure, source, deficit, floor and the 8-week history. Placement and words: the designer decides
and drafts §10 before the clients start (delegation.md: words frozen; one batched re-copy per round; no client extras).

## 9. Stub and tests
garmin-stub: Garmin food log fixtures (some days with items, some empty), daily summary kcal, `/off/api/v3/product/{code}`
(found / not found) and `/off-search/search` routes; backend-stub points OFF at them; `FakeLanguageModel` answers
ESTIMATE_FOOD deterministically (incl. one invalid item). Tests: S1 and S2 property tests with independent oracles;
ExpenditureEstimator cases (too few days, clamp, smoothing, weight change); day-intake rule; OFF adapter WireMock
(found, not found, 429, 5xx, timeout, rate limiter refusing before calling); Garmin food log fixtures through the
contract test; RLS/cross-user for every new table and endpoint; data minimisation for ESTIMATE_FOOD (only the text).

## 10. Words (signed off 2026-11-29, `docs/design/v4/food.md`, D53–D65; clients copy verbatim + parity test)
Reused from ADR 0021 §10 (frozen there): `meal.*`, `meal.servings.*`, `meal.kcal`, `today.planned`, `chat.connect`,
`optin.title`, `provider.unknown`. Number + unit and sign + number take a no-break space; minus is U+2212; square
brackets = optional part with its separator; `{date}` = Intl short weekday + day + short month.
D81 amendment (2026-12-02, `docs/design/v4/polish-b1.md` §2 G1–G9): "gem." / "avg." on the chart's expenditure and
weight end labels only; *dagdoel* (kcal a day) replaces a bare "doel" except next to a kcal number; the unused
`target.history.target` row is retired (both dictionaries drop the key).
F27/F28 amendment (2026-12-03, backlog batch 4, `docs/design/v4/batch4.md`): `food.macros.line` and `food.amount.preview`
gain an optional `{alcohol}` part; rows added for alcohol (`food.part.alcohol`, `food.quick.alcohol`,
`error.INVALID_NUTRITION.alcohol`), own products (`food.own.*`, `food.entry.note.OWN`, the per-100 and barcode errors,
`error.BARCODE_TAKEN`, `error.OWN_PRODUCT_LIMIT`, `error.OWN_PRODUCT_NOT_FOUND`) and the fixed-meal items
(`food.fixedItems.*`; they live here, not in the F15.8 table, whose parity tests count exactly 12 rows).
F32 amendment (2026-12-06, backlog batch 9, `docs/design/v4/batch9.md`; designer sign-off M1, M2, S1): four rows added
(`food.entry.estimated`, `food.entry.estimateFailed`, `error.MACROS_NOT_ESTIMATED`, `error.MACROS_KNOWN`); the editor's
link reuses `food.search.estimate` and its busy line `estimate.working` (no new row for either). F31 adds no word.
F34 amendment (2026-12-07, backlog batch 10, `docs/design/v4/batch10.md`; designer sign-off G1-G3 pending): one row added,
`food.fixedItems.notEstimated` (the fixed-meal editor has no macro fields, so `error.MACROS_NOT_ESTIMATED`'s "Vul het zelf
in" cannot be done there); everything else F34 shows reuses existing rows (F34.6).
Search hint amendment (owner, 2026-12-24, #121; D91): one row added, `food.search.placeholder.short`, drawn by the app at the
accessibility text sizes only. The field's spoken name stays `food.search.placeholder`; the web does not draw the short row.

| key | NL | EN |
|---|---|---|
| food.title | Eten | Food |
| food.row.target | Doel {kcal} kcal | Target {kcal} kcal |
| food.row.left | Nog {kcal} kcal | {kcal} kcal left |
| food.row.atTarget | Op je dagdoel | On target |
| food.row.over | {kcal} kcal boven je doel | {kcal} kcal over your target |
| food.row.eaten | {kcal} kcal gegeten | {kcal} kcal eaten |
| food.row.nothing | Nog niets vandaag | Nothing yet today |
| food.row.proteinLeft | nog {g} g eiwit | {g} g protein to go |
| food.row.proteinDone | genoeg eiwit | enough protein |
| food.row.protein | {g} g eiwit | {g} g protein |
| food.row.line | {kcal}[ · {protein}][ · {carbs}] | {kcal}[ · {protein}][ · {carbs}] |
| food.row.carbs | {g} g koolhydraten | {g} g carbs |
| food.row.carbsLeft | nog {g} g koolhydraten | {g} g carbs to go |
| food.row.carbsDone | genoeg koolhydraten | enough carbs |
| food.macros.carbsOfTarget | koolhydraten {g} van {target} g | carbs {g} of {target} g |
| food.macros.carbsTarget | koolhydratendoel {g} g | carbs target {g} g |
| food.row.unavailable | niet geladen | not loaded |
| food.eyebrow.today | Eten · vandaag | Food · today |
| food.eyebrow.day | Eten · {date} | Food · {date} |
| food.prevDay | Vorige dag | Previous day |
| food.nextDay | Volgende dag | Next day |
| food.lede.start | {kcal} kcal | {kcal} kcal |
| food.lede.startTail | is je doel voor vandaag. | is your target for today. |
| food.lede.left | Nog {kcal} kcal | {kcal} kcal left |
| food.lede.leftTail | voor vandaag. | for today. |
| food.lede.over | {kcal} kcal boven je doel. | {kcal} kcal over your target. |
| food.lede.atTarget | Op je dagdoel. | On target. |
| food.lede.eatenTail | Je at {eaten} kcal. | You ate {eaten} kcal. |
| food.lede.eaten | {kcal} kcal gegeten. | {kcal} kcal eaten. |
| food.lede.pastTail | Je doel was {target} kcal. | Your target was {target} kcal. |
| food.lede.nothing | Nog niets bijgehouden. | Nothing logged yet. |
| food.lede.nothingPast | Niets bijgehouden. | Nothing logged. |
| food.meter.eaten | {kcal} gegeten | {kcal} eaten |
| food.meter.target | doel {kcal} | target {kcal} |
| food.meter.spoken | {eaten} van {target} kcal gegeten | {eaten} of {target} kcal eaten |
| food.macros.line | {protein}[ · {carbs}][ · {fat}][ · {alcohol}] | {protein}[ · {carbs}][ · {fat}][ · {alcohol}] |
| food.macros.proteinOfTarget | eiwit {g} van {target} g | protein {g} of {target} g |
| food.macros.proteinTarget | Eiwitdoel {g} g | Protein target {g} g |
| food.macros.unknown | Van sommige onderdelen kennen we eiwit, koolhydraten of vet niet, dus het kan meer zijn. | For some items protein, carbs or fat are unknown, so it may be more. |
| food.part.protein | eiwit {g} g | protein {g} g |
| food.part.carbs | koolhydraten {g} g | carbs {g} g |
| food.part.fat | vet {g} g | fat {g} g |
| food.part.alcohol | alcohol {g} g | alcohol {g} g |
| food.macro.protein | eiwit | protein |
| food.macro.carbs | koolhydraten | carbs |
| food.macro.fat | vet | fat |
| food.macros.or | of | or |
| food.macros.unknownNamed.one | Van {name} kennen we {macros} niet, dus je totalen kunnen hoger zijn. | We don't know the {macros} of {name}, so your totals may be higher. |
| food.macros.unknownNamed.other | Van {names} kennen we {macros} niet, dus je totalen kunnen hoger zijn. | We don't know the {macros} of {names}, so your totals may be higher. |
| food.macros.namesMore | {names} en {n} andere | {names} and {n} more |
| food.kcal | {n} kcal | {n} kcal |
| food.grams | {n} g | {n} g |
| food.ml | {n} ml | {n} ml |
| food.targetRow | Je dagdoel | Your daily target |
| food.targetRow.GARMIN | op basis van wat je verbrandt volgens Garmin | based on the calories Garmin says you burn |
| food.targetRow.ADAPTIVE | geleerd uit wat je at en woog | learned from what you ate and weighed |
| food.targetRow.NONE | nog niet te berekenen | can't be worked out yet |
| food.add | Eten toevoegen | Add food |
| food.add.title | Toevoegen | Add |
| food.add.titleDay | Toevoegen aan {date} | Add to {date} |
| food.addPhoto | Foto | Photo |
| food.addPhoto.spoken | Eten toevoegen met een foto | Add food with a photo |
| food.added | {name} toegevoegd bij {slot}. | {name} added to {slot}. |
| food.same.label | Gisteren | Yesterday |
| food.same.eat | Ook vandaag | Again today |
| food.same.spoken | Ook vandaag: {slot} zoals gisteren | Again today: {slot} as yesterday |
| food.undo | Ongedaan maken | Undo |
| food.undo.spoken | Ongedaan maken: {name} | Undo: {name} |
| food.recent.add | {name} toevoegen, {amount} | Add {name}, {amount} |
| food.done | Klaar | Done |
| food.cancel | Annuleren | Cancel |
| food.save | Opslaan | Save |
| food.retry | Probeer opnieuw | Try again |
| food.saveFailed | Niet opgeslagen | Not saved |
| food.saveRetry | Opnieuw | Retry |
| food.method.PLANNED | Gepland | Planned |
| food.method.SEARCH | Zoeken | Search |
| food.method.DESCRIBE | Beschrijven | Describe |
| food.method.QUICK | Snel | Quick |
| food.slot.label | Maaltijd | Meal |
| food.slot.pick | Kies | Choose |
| food.slot.missing | Kies bij welke maaltijd dit hoort. | Choose which meal this belongs to. |
| food.entry.unnamed | Snel ingevoerd | Quick entry |
| food.entry.note.ESTIMATE | schatting | estimate |
| food.entry.note.PLANNED | uit je weekplan | from your week plan |
| food.entry.note.MEALIE | recept uit Mealie | Mealie recipe |
| food.entry.note.GARMIN | uit Garmin Connect | from Garmin Connect |
| food.entry.note.OWN | eigen product | own product |
| food.entry.note.kcalOnly | alleen calorieën | calories only |
| food.entry.note.unknown | {macros} onbekend | {macros} unknown |
| food.planned.eat | Gegeten | Eaten |
| food.planned.line | {servings}[ · {kcal}] | {servings}[ · {kcal}] |
| food.planned.paneLine | {slot} · {servings}[ · {kcal}] | {slot} · {servings}[ · {kcal}] |
| food.planned.noKcal | geen calorieën in Mealie | no calories in Mealie |
| food.planned.paneNote | Uit je weekplan. Eén tik voegt 1 portie toe; je kunt het daarna aanpassen. | From your week plan. One tap adds 1 serving; you can change it afterwards. |
| food.planned.skip | Niet gegeten | Not eaten |
| food.planned.skipped | Niet gegeten | Not eaten |
| food.planned.unskip | Terugzetten | Put back |
| food.search.placeholder | Zoek een product of typ een barcode | Search for a product or type a barcode |
| food.search.placeholder.short | Naam of barcode | Name or barcode |
| food.search.submit | Zoek | Search |
| food.search.recent | Eerder toegevoegd | Added before |
| food.search.recentRest | Andere maaltijden | Other meals |
| food.search.per100 | {kcal} kcal per 100 {unit} | {kcal} kcal per 100 {unit} |
| food.search.resultLine | [{brand} · ]{per100} | [{brand} · ]{per100} |
| food.search.recentLine | [{brand} · ]{amount} · {kcal} | [{brand} · ]{amount} · {kcal} |
| food.search.noKcal | calorieën onbekend | calories unknown |
| food.search.none | Niets gevonden voor ‘{q}’. | Nothing found for ‘{q}’. |
| food.search.toQuick | Snel invoeren | Quick entry |
| food.search.noKcalGroup | Zonder calorieën ({n}) | Without calories ({n}) |
| food.search.allUnknown | Van deze producten kent Open Food Facts de calorieën niet. | Open Food Facts doesn't know the calories of these products. |
| food.search.estimate | Laat de coach schatten | Let the coach estimate |
| food.search.recipes | Recepten uit Mealie | Recipes from Mealie |
| food.notFound.byName | Zoek op naam | Search by name |
| food.offDown.recent | Je eerder toegevoegde producten werken wel. | Your recently added products still work. |
| food.scan | Scan barcode | Scan barcode |
| food.scan.hint | Richt je camera op de barcode. | Point your camera at the barcode. |
| food.scan.noCamera | Om te scannen heeft de app je camera nodig. | To scan, the app needs your camera. |
| food.scan.allow | Camera toestaan | Allow camera |
| food.barcode.looking | Product opzoeken… | Looking up the product… |
| food.barcode.slow | Open Food Facts reageert traag. We blijven het even proberen. | Open Food Facts is slow to answer. We'll keep trying for a moment. |
| food.barcode.notFound | We kennen dit product nog niet. | We don't know this product yet. |
| food.scan.again | Opnieuw scannen | Scan again |
| food.own.title | Eigen producten | Your own products |
| food.own.new | Eigen product toevoegen | Add your own product |
| food.own.formTitle | Eigen product | Own product |
| food.own.brand | Merk | Brand |
| food.own.barcode | Barcode | Barcode |
| food.own.unit | Gemeten in | Measured in |
| food.own.per100 | Per 100 {unit} | Per 100 {unit} |
| food.own.labelHint | Neem de waarden over van het etiket. Alleen de calorieën zijn nodig. | Copy the values from the label. Only the calories are needed. |
| food.own.saved | {name} staat nu bij je eigen producten. | {name} is now one of your own products. |
| food.own.edit | Product aanpassen | Edit product |
| food.own.deleteNote | Wat je er al mee hebt bijgehouden, blijft staan. | What you already logged with it stays as it is. |
| food.amount.title | Hoeveelheid | Amount |
| food.unit.g | g | g |
| food.unit.ml | ml | ml |
| food.unit.serving | portie | serving |
| food.amount.serving | 1 portie = {label} | 1 serving = {label} |
| food.amount.preview | {kcal}[ · {protein}][ · {carbs}][ · {fat}][ · {alcohol}] | {kcal}[ · {protein}][ · {carbs}][ · {fat}][ · {alcohol}] |
| food.amount.kcalMissing | Open Food Facts kent de calorieën van dit product niet. Vul ze in van het etiket. | Open Food Facts doesn't know this product's calories. Fill them in from the label. |
| food.amount.add | Toevoegen | Add |
| food.quick.name | Naam | Name |
| food.quick.nameHint | Mag leeg blijven | Optional |
| food.quick.kcal | Calorieën (kcal) | Calories (kcal) |
| food.quick.protein | Eiwit (g) | Protein (g) |
| food.quick.carbs | Koolhydraten (g) | Carbs (g) |
| food.quick.fat | Vet (g) | Fat (g) |
| food.quick.alcohol | Alcohol (g) | Alcohol (g) |
| food.quick.macrosHint | Eiwit, koolhydraten en vet mogen leeg blijven. | Protein, carbs and fat can stay empty. |
| food.edit.title | Aanpassen | Edit |
| food.edit.servings | Porties | Servings |
| food.edit.recipeNote | De calorieën komen uit het recept in Mealie. | The calories come from the recipe in Mealie. |
| food.edit.delete | Verwijderen | Delete |
| food.edit.deleteConfirm | {name} verwijderen? | Delete {name}? |
| food.edit.deleteNote | Het telt dan niet meer mee voor deze dag. | It then no longer counts for this day. |
| food.deleted | {name} verwijderd. | {name} deleted. |
| food.fixedItems.title | Onderdelen | Items |
| food.fixedItems.total | Samen: {preview} | Together: {preview} |
| food.fixedItems.remove | {name} weghalen | Remove {name} |
| food.fixedItems.notEstimated | De coach kon dit niet goed schatten. | The coach couldn't estimate this well. |
| food.garmin.source | Uit Garmin Connect. Voeg je hier iets toe, dan telt alleen wat je hier bijhoudt. | From Garmin Connect. Once you add something here, only what you log here counts. |
| food.garmin.notCounted | Ook in Garmin Connect | Also in Garmin Connect |
| food.garmin.notCountedCount | {n}, telt niet mee | {n}, not counted |
| food.garmin.notCountedNote | Je houdt deze dag hier bij, dus wat in Garmin Connect staat telt niet mee. Zo tellen we niets dubbel. | You log this day here, so what's in Garmin Connect doesn't count. That way nothing is counted twice. |
| food.garmin.hidden.one | 1 verborgen onderdeel | 1 hidden item |
| food.garmin.hidden.other | {n} verborgen onderdelen | {n} hidden items |
| food.garmin.hide | Verbergen | Hide |
| food.garmin.show | Tonen | Show |
| food.garmin.hideNote | Verborgen onderdelen tellen niet mee. | Hidden items don't count. |
| food.garmin.invalidNote | Dit onderdeel klopt niet en telt niet mee. | This item doesn't add up and doesn't count. |
| food.incomplete | Niet alles ingevuld | Not everything logged |
| food.incompleteNote | Kies dit als je niet alles hebt opgeschreven. Dan telt deze dag niet mee als we leren hoeveel je verbrandt. | Choose this if you didn't log everything. Then this day doesn't count when we learn how much you burn. |
| food.loadError | Je eten kon niet geladen worden. | Your food log couldn't be loaded. |
| off.attribution | Productgegevens: {source} ({license}) | Product data: {source} ({license}) |
| off.source | Open Food Facts | Open Food Facts |
| off.licenseName | ODbL | ODbL |
| off.note | Ingevoerd door de Open Food Facts-gemeenschap. Een indicatie: kijk op het etiket als het precies moet. | Entered by the Open Food Facts community. An indication: check the label when it needs to be exact. |
| off.privacy | Je zoekwoorden en barcodes gaan naar Open Food Facts, verder niets. | Your search words and barcodes go to Open Food Facts, nothing else. |
| estimate.label | Wat heb je gegeten? | What did you eat? |
| estimate.placeholder | Bijvoorbeeld: twee boterhammen met kaas en een appel | For example: two cheese sandwiches and an apple |
| estimate.submit | Schat in | Estimate |
| estimate.privacy | Je beschrijving gaat naar {provider} om te schatten. Noem je een merk, dan zoeken we dat product op bij Open Food Facts. Er gaat verder niets mee. | Your description goes to {provider} for the estimate. If you name a brand, we look that product up at Open Food Facts. Nothing else goes with it. |
| estimate.working | De coach schat in… | The coach is estimating… |
| estimate.count | {n} van 500 | {n} of 500 |
| estimate.tooShort | Schrijf minstens 3 tekens. | Write at least 3 characters. |
| estimate.confirmTitle | Schatting | Estimate |
| estimate.confirmHeading | Schatting van de coach | The coach's estimate |
| estimate.confirmLead | Kijk elk onderdeel na en pas aan wat niet klopt. Pas na Toevoegen staat het in je dag. | Check each item and change what's wrong. It's only in your day after Add. |
| estimate.edit | Aanpassen | Edit |
| estimate.remove | Weglaten | Leave out |
| estimate.add.one | 1 onderdeel toevoegen | Add 1 item |
| estimate.add.other | {n} onderdelen toevoegen | Add {n} items |
| estimate.addShort | {n} toevoegen | Add {n} |
| estimate.dropped.one | 1 onderdeel kon de coach niet goed schatten; dat is weggelaten. | The coach couldn't estimate 1 item properly; it was left out. |
| estimate.dropped.other | {n} onderdelen kon de coach niet goed schatten; die zijn weggelaten. | The coach couldn't estimate {n} items properly; they were left out. |
| estimate.droppedNamed.one | {name} kon de coach niet schatten; het staat er niet bij. | The coach couldn't estimate {name}; it isn't in the list. |
| estimate.droppedNamed.other | {names} kon de coach niet schatten; die staan er niet bij. | The coach couldn't estimate {names}; they aren't in the list. |
| estimate.namesAnd | en | and |
| estimate.addOwn | {name} zelf invullen | Add {name} yourself |
| estimate.addOwnPlain | Zelf invullen | Add it yourself |
| estimate.empty | Er is niets over om toe te voegen. | Nothing left to add. |
| estimate.again | Opnieuw beschrijven | Describe again |
| estimate.saved.one | 1 onderdeel toegevoegd bij {slot}. | 1 item added to {slot}. |
| estimate.saved.other | {n} onderdelen toegevoegd bij {slot}. | {n} items added to {slot}. |
| estimate.partial | {saved} van {total} toegevoegd. Bij de rest staat wat er niet klopt. | {saved} of {total} added. The rest shows what's wrong. |
| target.title | Dagdoel | Daily target |
| target.lede | {kcal} kcal | {kcal} kcal |
| target.ledeTail | is je doel voor vandaag. | is your target for today. |
| target.ledeNone | Nog geen dagdoel. | No daily target yet. |
| target.noneBody | Daarvoor moeten we weten wat je verbrandt: calorieën uit Garmin op minstens 4 van de laatste 7 dagen, of 14 volledig bijgehouden dagen met je gewicht erbij. Tot dan houden we bij wat je eet, zonder doel. | That needs the calories you burn: calories from Garmin on at least 4 of the last 7 days, or 14 fully logged days with your weight. Until then we log what you eat, without a target. |
| target.how | Wat je verbrandt, min wat je wilt afvallen, plus je training. | What you burn, minus what you want to lose, plus your training. |
| target.how.HOLD | Wat je verbrandt, plus je training. | What you burn, plus your training. |
| target.how.GAIN | Wat je verbrandt, plus wat je wilt aankomen, plus je training. | What you burn, plus what you want to gain, plus your training. |
| target.expenditure | Wat je verbrandt | Calories you burn |
| target.expenditure.GARMIN | gemiddelde van je laatste 7 dagen in Garmin | average of your last 7 days in Garmin |
| target.expenditure.ADAPTIVE | geschat uit wat je at en hoe je gewicht veranderde | estimated from what you ate and how your weight changed |
| target.deficit | Afvallen, {kg} kg per week | Losing {kg} kg a week |
| target.surplus | Aankomen, {kg} kg per week | Gaining {kg} kg a week |
| target.deficit.hold | Gewicht houden | Maintaining your weight |
| target.goalReached | Streefgewicht bereikt | Goal weight reached |
| target.direction.unset | tot je kiest: afvallen, houden of aankomen | until you choose: lose, maintain or gain |
| target.paceCap.WEIGHT | begrensd op {pct} % van je gewicht per week | capped at {pct}% of your weight a week |
| target.paceCap.KCAL | begrensd op {kcal} kcal per dag | capped at {kcal} kcal a day |
| target.training | Je training vandaag | Your training today |
| target.training.note | uit je weekplan | from your week plan |
| target.training.none | niets gepland, of rust | nothing planned, or rest |
| target.training.minutes | {n} min, gepland of gedaan | {n} min, planned or done |
| target.spread | Lange trainingen, over de week verdeeld | Long sessions, spread over the week |
| target.spread.note | zo klopt het over de hele week | so the whole week still adds up |
| target.carbs | Koolhydraten | Carbs |
| target.carbsNote.goal | {n} g per kilo van je streefgewicht op een {day} | {n} g per kilo of your goal weight on a {day} |
| target.carbsNote.weight | {n} g per kilo van je gewicht op een {day} | {n} g per kilo of your weight on a {day} |
| target.day.REST | rustdag | rest day |
| target.day.LIGHT | lichte trainingsdag | light training day |
| target.day.MODERATE | gewone trainingsdag | normal training day |
| target.day.HARD | zware trainingsdag | hard training day |
| target.day.LONG | dag met een lange training | day with a long session |
| target.carbsCapped | minder dan de {g} g voor deze dag, zodat het binnen je dagdoel past | less than the {g} g for this day, so it fits your daily target |
| target.carbsNoWeight | Daarvoor is je gewicht nodig. | This needs your weight. |
| target.carbsNoRoom | Je dagdoel laat vandaag te weinig ruimte voor een richtlijn. | Your daily target leaves too little room for a guideline today. |
| target.carbsOffer | Grammen per dag en rond lange trainingen | Grams a day and around long sessions |
| carbs.medical | Heb je diabetes of gebruik je medicijnen voor je bloedsuiker? Bespreek deze hoeveelheden dan eerst met je arts of diabetesverpleegkundige. | Do you have diabetes or take medication for your blood sugar? Then talk these amounts through with your doctor or diabetes nurse first. |
| fuel.title | Eten rond deze training | Food around this session |
| fuel.before | Ervoor: een maaltijd met ongeveer {g} g koolhydraten, 2 tot 3 uur voor de start. | Before: a meal with about {g} g carbs, 2 to 3 hours before you start. |
| fuel.during | Tijdens: {min} tot {max} g koolhydraten per uur, te beginnen in het eerste half uur. | During: {min} to {max} g carbs an hour, starting within the first half hour. |
| fuel.during.gut | Meer dan 60 g per uur alleen als je maag dat gewend is. | More than 60 g an hour only if your stomach is used to it. |
| fuel.after | Erna: binnen 2 uur een maaltijd met ongeveer {carbs} g koolhydraten en {protein} g eiwit. | After: within 2 hours a meal with about {carbs} g carbs and {protein} g protein. |
| fuel.note | Een richtlijn voor sporters, geen voorschrift. | A guideline for athletes, not a prescription. |
| profile.carbGuide | Koolhydraten voor je training | Carbs for your training |
| profile.carbGuideNote | Een dagrichtlijn in grammen die meegaat met je training, en tips voor eten rond trainingen van anderhalf uur of langer. Op zo'n dag krijg je ook meer calorieën, verdeeld over de week. Voor sporters, niet om je bloedsuiker te regelen. | A daily amount in grams that follows your training, and tips for food around sessions of 90 minutes or more. On those days your calorie target goes up too, balanced over the week. For athletes, not for managing blood sugar. |
| target.floor | Ondergrens | Minimum |
| target.floorRowNote | je dagdoel is opgehoogd tot je ondergrens | your target was raised to your minimum |
| target.minus | − {n} kcal | − {n} kcal |
| target.plus | + {n} kcal | + {n} kcal |
| target.sum | Dagdoel | Daily target |
| target.rounded | afgerond op 10 kcal | rounded to 10 kcal |
| target.protein | Eiwit | Protein |
| target.proteinNote.goal | 1,8 g per kilo van je streefgewicht | 1.8 g per kilo of your goal weight |
| target.proteinNote.weight | 1,8 g per kilo van je gewicht | 1.8 g per kilo of your weight |
| target.learn | Zo leert het | How it learns |
| target.learn.GARMIN | Na 14 volledig bijgehouden dagen in 4 weken leren we hoeveel je echt verbrandt uit wat je eet en hoe je gewicht verandert. Nu: {n} van 14. | After 14 fully logged days in 4 weeks we learn how much you really burn from what you eat and how your weight changes. Now: {n} of 14. |
| target.learn.ADAPTIVE | Geleerd uit {n} volledig bijgehouden dagen in de laatste 4 weken. Het past zich elke dag een beetje aan. | Learned from {n} fully logged days in the last 4 weeks. It adjusts a little every day. |
| target.learn.KEPT | Geleerd uit eerdere weken. Het blijft zo tot je gewicht weer genoeg houvast geeft. | Learned from earlier weeks. It stays put until your weight gives enough to go on again. |
| target.learn.complete | Een dag telt als volledig als je minstens de helft hebt opgeschreven van wat je die dag verbrandde of meestal verbrandt, of als je zelf aangeeft dat alles erin staat. Geef je aan dat er iets ontbreekt, dan telt hij niet mee. | A day counts as complete when you logged at least half of what you burned that day or usually burn, or when you say everything is in it. When you say something is missing, it doesn't count. |
| target.learn.weight | Daarvoor is ook je gewicht nodig, van je weegschaal of zelf ingevuld in Garmin Connect. Schommelt het veel, dan vragen we soms een extra weging. | Your weight is needed too, from your scale or entered in Garmin Connect. If it moves around a lot, we sometimes ask for an extra weigh-in. |
| target.grip.SPARSE | Nog te weinig wegingen om van te leren. Weeg je een keer per week. | Not enough weigh-ins to learn from yet. Weigh yourself once a week. |
| target.grip.SPARSE.SHORT | Je weegt nog te kort om van te leren. Weeg je een keer per week. | You haven't been weighing long enough to learn from. Weigh yourself once a week. |
| target.grip.NOISY | Je gewicht schommelt nu te veel om van te leren. Een paar keer extra wegen deze week helpt. | Your weight moves around too much to learn from right now. Weighing a few extra times this week helps. |
| target.floorNote | Lager dan je ondergrens gaat je dagdoel nooit: niet onder wat je in rust verbrandt volgens Garmin en nooit onder 1.200\u00A0kcal. | Your daily target never goes below your minimum: not below what Garmin says you burn at rest and never below 1,200\u00A0kcal. |
| target.paceLink | Afvallen of aankomen | Lose or gain |
| target.disclaimer | Je dagdoel is een schatting om op te sturen, geen voorschrift. | Your daily target is an estimate to steer by, not a prescription. |
| target.medical | Heb je een aandoening of gebruik je medicijnen, bijvoorbeeld voor diabetes? Overleg dan eerst met je huisarts hoe snel je afvalt. | Do you have a condition or take medication, for example for diabetes? Check with your doctor first how fast you lose weight. |
| target.medical.GAIN | Heb je een aandoening of gebruik je medicijnen, bijvoorbeeld voor diabetes? Overleg dan eerst met je huisarts hoe snel je aankomt. | Do you have a condition or take medication, for example for diabetes? Check with your doctor first how fast you gain weight. |
| target.loadError | Je dagdoel kon niet geladen worden. | Your daily target couldn't be loaded. |
| target.historyError | De laatste 8 weken konden niet geladen worden. | The last 8 weeks couldn't be loaded. |
| target.history | De laatste 8 weken | The last 8 weeks |
| target.history.expenditure | gem. verbrand {kcal} | avg. burned {kcal} |
| target.history.lane | niet volledig | not complete |
| target.history.keyIntake | gegeten, volledige dag | eaten, complete day |
| target.history.keyTarget | dagdoel | daily target |
| target.history.keyExpenditure | verbrand (gemiddelde) | burned (average) |
| target.history.keyExpenditure.BODY | wat je verbrandt (geschat) | what you burn (estimated) |
| target.history.expenditure.BODY | geschat {kcal} | estimated {kcal} |
| target.history.weight | gewicht (7-daggemiddelde) | weight (7-day average) |
| target.history.weightEnd | gem. {kg} kg | avg. {kg} kg |
| target.history.today | vandaag | today |
| target.history.few | Te weinig volledige dagen voor een grafiek. | Too few complete days for a chart. |
| target.history.weekSpoken | Week {n}: gemiddeld {intake} kcal gegeten, volledige dagen: {complete}, dagdoel gemiddeld {target} kcal. | Week {n}: on average {intake} kcal eaten, complete days: {complete}, daily target on average {target} kcal. |
| target.history.weekSpokenNone | Week {n}: geen volledige dagen. | Week {n}: no complete days. |
| food.week.under | De laatste 7 dagen at je {kcal} kcal minder dan je dagdoelen samen | Over the last 7 days you ate {kcal} kcal less than your targets added up |
| food.week.over | De laatste 7 dagen at je {kcal} kcal meer dan je dagdoelen samen | Over the last 7 days you ate {kcal} kcal more than your targets added up |
| food.week.even | De laatste 7 dagen at je ongeveer wat je dagdoelen samen waren | Over the last 7 days you ate about what your targets added up to |
| food.week.days | ({n} van de 7 dagen volledig ingevuld) | ({n} of the 7 days fully logged) |
| profile.pace | Afvallen of aankomen | Lose or gain |
| profile.direction.LOSE | Afvallen, {kg} kg per week | Lose {kg} kg a week |
| profile.direction.HOLD | Gewicht houden | Maintain weight |
| profile.direction.GAIN | Aankomen, {kg} kg per week | Gain {kg} kg a week |
| profile.direction.unset | Nog niet gekozen | Not chosen yet |
| profile.direction.short.LOSE | Afvallen | Lose |
| profile.direction.short.HOLD | Houden | Maintain |
| profile.direction.short.GAIN | Aankomen | Gain |
| profile.paceHow | Hoe snel | How fast |
| profile.pace.unit | kg per week | kg a week |
| profile.pace.spoken | {kg} kg per week | {kg} kg a week |
| profile.paceNote | Hoe snel je wilt afvallen. Je dagdoel gaat nooit onder je ondergrens. | How fast you want to lose weight. Your daily target never goes below your minimum. |
| profile.paceNote.HOLD | Je dagdoel is wat je verbrandt, plus je training. | Your daily target is what you burn, plus your training. |
| profile.paceNote.GAIN | Hoe snel je wilt aankomen. Rustig aankomen geeft minder vet erbij. Je dagdoel gaat nooit meer dan 500 kcal boven wat je verbrandt. | How fast you want to gain. Gaining slowly adds less fat. Your daily target never goes more than 500 kcal above what you burn. |
| profile.goalReached | Met {goal} kg als streefgewicht ben je daar al: je dagdoel blijft op wat je verbrandt. | With {goal} kg as your goal weight you're already there: your daily target stays at what you burn. |
| error.INVALID_NUTRITION | Dit klopt niet helemaal. Kijk de waarden na. | Something doesn't add up. Check the values. |
| error.INVALID_NUTRITION.kcal | Tussen 0 en 3.000 kcal per onderdeel. | Between 0 and 3,000 kcal per item. |
| error.INVALID_NUTRITION.macro | Kan niet negatief zijn. | Can't be negative. |
| error.INVALID_NUTRITION.macros | De calorieën passen niet bij eiwit, koolhydraten en vet. | The calories don't match the protein, carbs and fat. |
| error.INVALID_NUTRITION.amount | Meer dan 0 en hoogstens 3.000 g of ml. | More than 0 and at most 3,000 g or ml. |
| error.INVALID_NUTRITION.amountServing | Meer dan 0 en hoogstens 20 porties. | More than 0 and at most 20 servings. |
| error.INVALID_NUTRITION.name | Hoogstens 120 tekens. | At most 120 characters. |
| error.INVALID_NUTRITION.alcohol | Niet negatief, en niet meer dan de calorieën toelaten. | Not negative, and no more than the calories allow. |
| error.INVALID_NUTRITION.kcalPer100 | Tussen 0 en 900 kcal per 100 g of ml. | Between 0 and 900 kcal per 100 g or ml. |
| error.INVALID_NUTRITION.macroPer100 | Tussen 0 en 100 g per 100 g of ml. | Between 0 and 100 g per 100 g or ml. |
| error.INVALID_NUTRITION.barcode | Een barcode heeft 6 tot 14 cijfers. | A barcode has 6 to 14 digits. |
| error.INVALID_SOURCE | Dit kan hier niet worden toegevoegd. | This can't be added here. |
| error.ENTRY_NOT_FOUND | Dit staat niet meer in je dag. We laden hem opnieuw. | This is no longer in your day. Reloading it. |
| error.COPY_STALE | Dit is intussen veranderd; er is niets gekopieerd. | This changed in the meantime; nothing was copied. |
| error.PRODUCT_NOT_FOUND | Deze barcode staat niet in Open Food Facts. | This barcode isn't in Open Food Facts. |
| error.BARCODE_TAKEN | Je hebt al een eigen product met deze barcode. | You already have your own product with this barcode. |
| error.OWN_PRODUCT_LIMIT | Je hebt al 200 eigen producten. Verwijder er eerst een. | You already have 200 own products. Delete one first. |
| error.OWN_PRODUCT_NOT_FOUND | Dit product staat niet meer bij je eigen producten. | This product is no longer one of your own products. |
| error.FOOD_RATE_LIMIT | Open Food Facts krijgt even te veel vragen van deze server. Probeer het over een minuut opnieuw. | Open Food Facts is getting too many requests from this server. Try again in a minute. |
| error.FOOD_SOURCE_UNAVAILABLE | Open Food Facts is nu niet bereikbaar. | Open Food Facts can't be reached right now. |
| error.QUERY_TOO_SHORT | Typ minstens 3 tekens. | Type at least 3 characters. |
| error.COACH_DISABLED | Schatten doet de coach, en die staat uit. | Estimates come from the coach, and the coach is off. |
| error.COACH_UNAVAILABLE | Schatten doet de coach, en je hebt nog geen taalmodel gekoppeld. | Estimates come from the coach, and you haven't linked a language model yet. |
| error.ESTIMATE_DAILY_LIMIT | Je hebt vandaag het maximum aantal schattingen gehad. Morgen kan het weer; snel invoeren werkt wel. | You've had the maximum number of estimates today. You can again tomorrow; quick entry still works. |
| error.ESTIMATE_FAILED | De coach kon dit niet schatten. Probeer het opnieuw of beschrijf het anders. | The coach couldn't estimate this. Try again or describe it differently. |
| food.entry.estimated | De coach vulde aan wat ontbrak. Kijk het na en sla op. | The coach filled in what was missing. Check it and save. |
| food.entry.estimateFailed | De coach kon dit nu niet schatten. Probeer het opnieuw. | The coach couldn't estimate this right now. Try again. |
| error.MACROS_NOT_ESTIMATED | De coach kon dit niet goed schatten. Vul het zelf in als je het weet. | The coach couldn't estimate this well. Fill it in yourself if you know it. |
| error.MACROS_KNOWN | Eiwit, koolhydraten en vet van dit onderdeel zijn al bekend. | This item's protein, carbs and fat are already known. |
| food.targetRow.BODY | geschat uit je lengte, leeftijd en gewicht | estimated from your height, age and weight |
| target.expenditure.BODY | geschat uit je lengte, leeftijd, gewicht en hoe je beweegt | estimated from your height, age, weight and how you move |
| target.learn.BODY | Na 14 volledig bijgehouden dagen in 4 weken leren we hoeveel je echt verbrandt uit wat je eet en hoe je gewicht verandert. Nu: {n} van 14. | After 14 fully logged days in 4 weeks we learn how much you really burn from what you eat and how your weight changes. Now: {n} of 14. |
| target.learn.weight.manual | Daarvoor is ook je gewicht nodig: vul je weegmomenten in bij Gewicht. | Your weight is needed too: enter your weigh-ins under Weight. |
| target.floorNote.BODY | Lager dan je ondergrens gaat je dagdoel nooit: niet onder wat je in rust verbrandt, geschat uit je lengte, leeftijd en gewicht, en nooit onder 1.200\u00A0kcal. | Your daily target never goes below your minimum: not below what you burn at rest, estimated from your height, age and weight, and never below 1,200\u00A0kcal. |
| target.floorNote.NONE | Lager dan 1.200\u00A0kcal gaat je dagdoel nooit. | Your daily target never goes below 1,200\u00A0kcal. |
| food.meals.title | Mijn maaltijden | My meals |
| food.meals.save | Bewaar maaltijd | Save meal |
| food.meals.save.spoken | Bewaar maaltijd: {slot} | Save meal: {slot} |
| food.meals.nameHint | Bijvoorbeeld: havermout met banaan | For example: oatmeal with banana |
| food.meals.nameMissing | Geef de maaltijd een naam. | Give the meal a name. |
| food.meals.itemCount | Kies 1 tot 30 onderdelen. | Choose 1 to 30 items. |
| food.meals.leftOut | Zonder calorie\u00EBn, dus niet mee te bewaren: {names} | Without calories, so can't be saved: {names} |
| food.meals.replaceAsk | Je hebt al een maaltijd met deze naam. Wil je die vervangen door deze? | You already have a meal with this name. Replace it with this one? |
| food.meals.replace | Vervangen | Replace |
| food.meals.saved | {name} staat nu in Mijn maaltijden, bij Toevoegen. | {name} is now in My meals, under Add. |
| food.meals.rowLine | {kcal}[ \u00B7 {names}] | {kcal}[ \u00B7 {names}] |
| food.meals.filter | Zoek in je maaltijden | Search your meals |
| food.meals.loadError | Je maaltijden konden niet geladen worden. | Your meals couldn't be loaded. |
| food.meals.tooMuch | Met zoveel porties wordt een onderdeel te groot. Kies er minder. | With that many servings an item gets too large. Choose fewer. |
| food.meals.edit | Maaltijd aanpassen | Edit meal |
| food.meals.addHint | Iets erbij? Voeg 1 portie toe aan je dag, zet het eten erbij en bewaar de maaltijd onder dezelfde naam. | Want to add something? Add 1 serving to your day, add the food and save the meal under the same name. |
| food.meals.changed | {name} is aangepast. | {name} was changed. |
| food.meals.stale | Deze maaltijd is intussen veranderd; er is niets opgeslagen. Kijk de onderdelen na. | This meal changed in the meantime; nothing was saved. Check the items. |
| error.MEAL_STALE | Je dag is intussen veranderd; er is niets bewaard. Kijk de onderdelen na. | Your day changed in the meantime; nothing was saved. Check the items. |
| error.SAVED_MEAL_NAME_TAKEN | Je hebt al een maaltijd met deze naam. | You already have a meal with this name. |
| error.SAVED_MEAL_LIMIT | Je hebt al 100 maaltijden bewaard. Verwijder er eerst een in Mijn maaltijden. | You already have 100 saved meals. Delete one in My meals first. |
| error.SAVED_MEAL_NOT_FOUND | Deze maaltijd staat niet meer in Mijn maaltijden. | This meal is no longer in My meals. |
| burned.title | Gegeten en verbrand | Eaten and burned |
| burned.lastWeek | Vorige week | Last week |
| burned.prevWeek | Een week terug | One week back |
| burned.nextWeek | Een week verder | One week forward |
| burned.mean.under | {kcal} kcal minder | {kcal} kcal less |
| burned.mean.over | {kcal} kcal meer | {kcal} kcal more |
| burned.mean.tail | gegeten dan verbrand, gemiddeld per dag over de {n} dagen die meetellen | than you burned, on average per day over the {n} days that count |
| burned.mean.even | Ongeveer evenveel | About as much |
| burned.mean.evenTail | gegeten als verbrand, gemiddeld per dag over de {n} dagen die meetellen | as you burned, on average per day over the {n} days that count |
| burned.mean.few | Nog geen gemiddelde. Dagen die meetellen: {n} van de 4 die nodig zijn. | No average yet. Days that count: {n} of the 4 needed. |
| burned.key.eaten | gegeten | eaten |
| burned.key.burned | verbrand | burned |
| burned.key.unit | kcal | kcal |
| burned.eaten | gegeten {kcal} kcal | eaten {kcal} kcal |
| burned.burned | verbrand {kcal} kcal | burned {kcal} kcal |
| burned.row.under | {kcal} minder | {kcal} less |
| burned.row.over | {kcal} meer | {kcal} more |
| burned.row.even | ongeveer gelijk | about equal |
| burned.row.today | vandaag loopt nog | today isn't over yet |
| burned.row.noFood | niets opgeschreven | nothing logged |
| burned.row.noGarmin | niets van Garmin | nothing from Garmin |
| burned.row.waiting | wacht op Garmin | waiting for Garmin |
| burned.row.none | geen gegevens | no data |
| burned.day.under | {kcal} kcal minder gegeten dan verbrand. | You ate {kcal} kcal less than you burned. |
| burned.day.over | {kcal} kcal meer gegeten dan verbrand. | You ate {kcal} kcal more than you burned. |
| burned.day.equal | Evenveel gegeten als verbrand. | You ate as much as you burned. |
| burned.day.toFood | Naar deze dag in Eten | Go to this day in Food |
| burned.resting | Verbrand in rust | Burned at rest |
| burned.active | Verbrand door bewegen | Burned by moving |
| burned.day.noParts | Hoeveel daarvan in rust was, is voor deze dag niet bekend. | How much of that was at rest isn't known for this day. |
| burned.foot | Wat je verbrandt is een schatting van Garmin. Een dag telt mee als hij voorbij is, je eten volledig is en Garmin een waarde heeft. | What you burn is Garmin's estimate. A day counts when it's over, your food is complete and Garmin has a value. |
| burned.log.low | Je schreef {kcal} kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee. | You logged {kcal} kcal. That looks low for a whole day, so this day doesn't count. |
| burned.log.marked | Je gaf aan dat je niet alles hebt ingevuld, dus deze dag telt niet mee. | You said not everything is logged, so this day doesn't count. |
| burned.log.confirmed | Je gaf aan dat alles erin staat. | You said everything is logged. |
| burned.log.confirm | Ik heb alles ingevuld | I logged everything |
| burned.log.missing | Er ontbreekt nog iets | Something is missing |
| burned.log.saveFailed | Niet opgeslagen. | Not saved. |
| burned.log.readFailed | Opgeslagen, maar de cijfers zijn nog niet bijgewerkt. | Saved, but the numbers aren't updated yet. |

## 11. Order
F0 tools (retro 022 P11; in progress) · F1 Garmin: daily-summary kcal + FOOD_LOG stream · F2 food log core +
persistence + REST + OFF adapter · F3 ExpenditureEstimator + TargetCalculator (S2) + target history + coach context ·
F4 estimate (S1 through the model port) + Mealie macros · design sign-off (§8, §10) · F5 web · F6 app (+ barcode) ·
stub smoke + real-data check (Garmin food-log import count, target from real Garmin kcal) · docs · retro 023.

## Rulings
- **F1 (design sign-off gaps, 2026-11-29):**
  1. `GET /api/food/recipes?q=` (0..80 chars) → `{ "recipes": [ {recipeId, name, kcalPerServing|null,
     proteinPerServingG|null, carbsPerServingG|null, fatPerServingG|null} ] }` from the user's Mealie cache (max 20, no
     external call), so the MEALIE source has a client path (word `food.search.recipes`).
  2. `GET /api/food/recent?limit=20` → `{ "items": [ {name, brand|null, source, productCode|null, recipeId|null,
     amount, unit, kcal, proteinG|null, carbsG|null, fatG|null, per100|null} ] }`, distinct by (source, productCode |
     recipeId | name), newest first.
  3. `INVALID_NUTRITION.field` values: `kcal`, `protein`, `carbs`, `fat`, `macros` (the 4/4/9 consistency rule),
     `amount`, `name`.
  4. QUICK entries: the client sends `amount: 1, unit: "serving"`.
  5. OFF entries carry `per100: {kcal, proteinG, carbsG, fatG}` (from `food_product`) in GET/POST/PATCH responses;
     `PATCH` with a new `amount`/`unit` recomputes nutrition server-side for OFF (per 100 g/ml, or `servingG`) and for
     PLANNED/MEALIE (recipe × servings); client nutrition values are ignored for those sources.
  6. A planned meal or recipe without `kcalPerServing` cannot be POSTed as PLANNED/MEALIE (400 `INVALID_SOURCE`); the
     clients route it to Snel with the recipe name prefilled (food.md).
  7. Consent (amends ADR 0021 §0 and `optin.sends`): the summary also contains daily calorie and protein totals (never
     what was eaten); a describe text goes to the model only on an explicit "Schat in" with `estimate.privacy` shown.
     Users who already opted in are not asked again (aggregate numbers of an already-consented category; the describe
     text is a per-use explicit action).
- **F2 (F1 hand-back):** daily-summary kcal comes from the generated V2 DTO the client uses
  (`/usersummary-service/v2/dailysummaries`: `calories.burnedTotal`, `burnedActive`, `burnedResting` = BMR), not the
  V1 `totalKilocalories` names of §4. Garmin day totals have hidden/invalid Garmin items subtracted (Garmin's totals
  include them). Garmin meals map to slots by meal NAME (EN/NL words; unknown → SNACK); indices are not used.
  Intake source NONE when no GarminCoach entry exists and the Garmin intake computes to 0 kcal. Garmin item amount =
  `servingQty` servings. A food-log 404 fails the stream like any other (empty days are an empty
  body/log); an observed 404-for-empty-day becomes a deviation. Stream label `FOOD_LOG` gets words in the clients'
  sync-status tables (F5/F6).
- **F3 (F1 review):** the spec is explicit (`LoggedFoodDTO.servingQty`: "the given food in each event represents a
  single serving … This field is simply a multiplier to the nutrition content of that serving"), so per "trust the
  upstream spec": item nutrition = `nutritionContent` × `servingQty` (replaces F2's assumption); fixtures and the stub
  follow the spec; the §11 real-data check compares the summed items with `dailyNutritionContent` (an observed
  difference becomes a deviation). `food_entry.hidden` is ONLY the user's choice; `invalid` (S1) is separate; an item
  counts when `!hidden && !invalid` (no CHECK coupling them). S1 `field` values are exactly F1.3 (`macros` for the
  4/4/9 rule); `unit` is non-null after REST/adapter parsing (an unknown unit is rejected before S1 as
  `INVALID_NUTRITION` field `amount`). §6 split: V21 = F1 tables (already shipped in F1), V22 = F2 tables.
- **F4 (observed 2026-11-29, first real food-log sync):** `DailyNutritionSummaryDTO.dayStartTime/dayEndTime` arrive as
  strings (spec: `LocalTime` object); the stream failed on the first day (registry D10). Patch both to `string`; the
  adapter does not use them. A response without `dailyNutritionContent` and with empty `mealDetails` (observed, with
  `includeGoals=false`) is an empty day.
- **F5 (F2 hand-back, contract gaps):**
  1. Entry JSON (GET/POST/PATCH) = `id, date, slot, source, name, brand|null, amount, unit, kcal, proteinG, carbsG,
     fatG, productCode|null, recipeId|null, plannedMealId|null, per100|null, servingG|null, servingLabel|null,
     editable, hidden, invalid`. `hidden` is ONLY the user's flag (F3); `invalid` is S1's; an entry counts when
     `!hidden && !invalid`; clients show invalid GARMIN items like hidden ones with their own note.
  2. `q` longer than 80 chars on `/products` and `/recipes` → 400 `INVALID_PARAMETER` (clients cap input at 80, no
     word). `DELETE` of a GARMIN entry → 400 `INVALID_SOURCE` (only `hidden` via PATCH).
  3. POST of an OFF entry reads only the `food_product` cache (filled by barcode/search); an unknown code →
     `INVALID_SOURCE`. On OFF 5xx/timeout a cached product older than 30 days is served (stale beats an error); only a
     code never cached gives 502. `weightPaceKgPerWeek` on PUT profile is optional (omitted = keep). The chat
     `update_profile` whitelist gains `weightPaceKgPerWeek` in F3 (with the coach context).
- **F6 (F2 review):**
  1. POST PLANNED/MEALIE: servings = `servings ?: amount` (unit `serving` or null); both present and different →
     400 `INVALID_NUTRITION` field `amount`. Same rule as PATCH.
  2. S1 refinement (amends §2 S1): the 4/4/9 consistency rule (`macros`) applies to values a person or the model
     enters (QUICK, ESTIMATE, edits). For nutrition converted from a source (OFF product, Mealie recipe, Garmin item)
     where ONLY `macros` fails (alcohol, polyols, fibre), the entry is stored with its kcal and `proteinG/carbsG/fatG =
     null` (unknown) instead of being rejected; every other S1 rule still rejects. Named S1 test cases for beer and a
     polyol sweet; the property test's oracle covers the converted path.
  3. OFF 404 counts as `PRODUCT_NOT_FOUND` only when the body carries `product_not_found`; any other 404 (wrong base
     URL, proxy page) is UNAVAILABLE (so the stale fallback applies). Same-host redirects keep the configured scheme.
  4. User-Agent version = the app jar's `Implementation-Version` (set from the Gradle project version); the contact
     `GARMINCOACH_FOOD_OFFCONTACT` is documented in README and `deploy/backend.env.example` (if present).
     `products-per-minute` ≤ 15 and `searches-per-minute` ≤ 10 are validated (startup fails above OFF's limits).
  5. Accepted risk: since OFF entries read the global product cache (F5.3), a user can tell whether any user looked up
     a barcode before (201 vs `INVALID_SOURCE`). Invite-only server, product data only; recorded, not mitigated.
- **F7 (F3 hand-back):**
  1. Accepted: port `TargetQueries` (new file), `V23__food_target_detail.sql` (stored expenditure, protein target,
     deficit, training adjustment, floor flag per day, so a past day shows what was shown then).
  2. Direction of E_a is the formula's: the same intake with weight LOSS means a higher expenditure (the brief's
     "weight gain raises E_a" was wrong). Window: the 28 days before today (today excluded); Δ = avg7(today−1) −
     avg7(today−28) over 27 days; both avg7 needed, else source GARMIN. E_a smoothing uses the latest stored E_a of the
     14 days before today, else the measured value (since 2026-12-25 else `E_g`, else `E_b`: F30.3).
  3. No weight known (no avg7, no weigh-in): the deficit uses the pace and the 1000 cap only (the 1 % cap needs W);
     protein target null when there is neither a goal nor a weight (`proteinG: null` allowed in §7 and history).
     S2's property test: the 1 % cap is asserted when W is known.
  4. Persistence: today's target is computed on read and upserted into `food_target_day`; additionally after every
     completed sync run the target of today is persisted for each user (so history does not depend on opening the
     app). Past days without a stored row stay null in history and `GET /api/food?date=` (no retroactive
     recomputation). Floor = max(1200, ceil(mean BMR of the last 7 days with BMR)).
- **F8 (F3 review):** `remaining.proteinG` is null when the day has intake (`intakeSource != NONE`) but
  `totals.proteinG` is null (no entry states protein); with partial protein it is target − known protein and the
  clients show `food.macros.unknown`. `GET /api/food/target/history?weeks=` accepts 1..26 (default 8), else 400
  `INVALID_PARAMETER`. Recorded: with the allowed paces (max 0.75 → 825 kcal) the 1000 kcal cap does not bind today;
  it stays as a guard. A reported BMR of 0 is ignored like a missing one.
- **F9 (F4 hand-back):** the daily estimate limit counts successful estimates only (a slot is reserved before the
  call and returned on failure), kept in memory per user and local day (single-instance self-hosted; a restart
  restores the day's budget; it only protects the user's own model quota). Check order 400 → 409 → 503 → 429 → model
  call. A reply with every item invalid is 200 with `items: []` and `dropped`; more than 10 items → the first 10, the
  rest dropped. `POST /api/food/estimate` is allow-listed in CrossUserIsolationTest (stores nothing; per-user model and
  counter covered by FoodEstimateEndToEndTest).
- **F10 (F4 review):** the estimate system prompts (nl, en) spell out the exact JSON shape and keys (like the planner
  prompts), so a connection with `structuredOutput: false` still works (ADR 0021 §1); the schema drops `maxItems`
  (the parser caps at 10). Names with control characters are NOT repaired: S1 rejects them and the item is dropped
  and counted. §7 gains 400 `INVALID_PARAMETER` for the estimate: `text` is 3..500 code points after trimming,
  `language` is `nl` or `en` (clients count the same way and show `estimate.tooShort` / cap at 500). One source for
  the daily-limit default (`FoodProperties`). Tests: prompts contain every schema key; an end-to-end estimate with
  `structuredOutput: false` (no `response_format` sent, 200); the local day boundary in Europe/Amsterdam; the fake
  model's ESTIMATE_FOOD answer (nl and en, two items + `dropped: 1`) via CoachEnvironmentEndToEndTest.
- **F11 (F5 hand-back):** invalid GARMIN items sit with the hidden ones and carry `food.garmin.invalidNote` (no
  Verbergen/Tonen verb on them). `FoodEntry.kcal` may be null only for invalid GARMIN items (em dash). QUICK rows show
  no amount (1 serving is a placeholder, F1.4). Estimate commit: each item its own POST; it continues past a failed
  item (saved ones leave the list, failed ones stay open with `estimate.partial`). A recent OFF item last used in
  servings reopens the amount step in g/ml (the recent shape carries no `servingG`). Client deep links (`?date=`,
  `?edit=pace`) are client-only, not contract.
- **F12 (F5 review, 2026-11-29):**
  1. An OFF product without `per100.kcal` cannot be POSTed as OFF (the server computes OFF nutrition, F1.5; 400
     `INVALID_SOURCE`). The clients route it to Snel with the product name (and brand) prefilled, like F1.6 for
     recipes. Supersedes food.md §4.5 "fill in the calories" for OFF.
  2. Product unit on reopen (replaces F11's "reopens in g/ml"): a recent OFF item or an OFF entry whose `unit` is `g`
     or `ml` uses that unit (it is the product's: the server rejects a mismatch). One whose `unit` is `serving` first
     loads the product with `GET /api/food/products/barcode/{productCode}` (served from the cache, no OFF call within
     30 days) for its `unit`, `servingG`, `servingLabel`; on an error it shows that error's line and offers no guessed
     unit.
  3. PATCH of a QUICK/ESTIMATE entry: a body WITH `kcal` replaces all four nutrition values as sent (`proteinG`,
     `carbsG`, `fatG` null = unknown); a body without `kcal` leaves nutrition unchanged (e.g. a slot move). Clients
     send the four together. QUICK ignores `amount`/`unit` (F1.4), so the QUICK editor shows no amount field
     (food.md §6 amended).
  4. OFF attribution also shows under the recent list when it holds an OFF item (§4: wherever OFF data is shown).
- **F13 (F6 design review, 2026-11-29):** `target.history.weekSpoken` is reworded without a count noun ("volledige
  dagen: {complete}") so one day never reads "1 volledige dagen" (no plural keys needed). "Today" on the day page is
  the `date` that `GET /api/food` without `?date=` returns (the sync zone's today, like Vandaag), never the device
  clock; the device's local time only picks the default slot.
- **F15 (fixed meals; user 2026-11-30 "Als ik iedere dag iets eet, zou het ook in m'n week plan gezet kunnen worden
  toch?"):** a meal the person eats the same way on set weekdays is planned every such day and logged with one tap.
  1. Data (new Flyway `V27__fixed_meals.sql`, grants per ADR 0021 R14): `coach_profile.fixed_meals jsonb NOT NULL
     DEFAULT '[]'` = `[{ "id": "<uuid>", "slot": "BREAKFAST"|"LUNCH"|"DINNER"|"SNACK", "name": "…" (1..120),
     "weekdays": ["MONDAY", …] (1..7, DayOfWeek names like R17), "items": [{name, amount, unit, kcal, proteinG, carbsG,
     fatG}] (1..10, each S1-valid) }]`, max 10 meals, at most one per (slot, weekday). `food_entry.fixed_meal_id text NULL`.
  2. Profile API: `GET/PUT /api/coach/profile` carry `fixedMeals`; the server assigns `id` to a meal sent without one;
     an ABSENT `fixedMeals` in a PUT keeps the stored list (older clients never clear it; same rule as R39's
     `fallbackModel`); invalid → 400 `INVALID_PROFILE` with `field: "fixedMeals"`.
  3. Planning: a (date, slot) with a fixed meal on that weekday is never given a recipe (guardrail M1 gains "slot not
     taken by a fixed meal"; the fallback planner skips it too); the context lists the fixed meals (name, slot,
     weekdays, kcal) so the model plans around them. Existing plans are not rewritten; the food day and the week view
     merge fixed meals in at read time (items 4–5).
  4. Food day: `GET /api/food?date` `plannedMeals` also lists that weekday's fixed meals: `{ "plannedMealId": null,
     "fixedMealId": "<uuid>", "slot", "recipeName": <name>, "kcalPerServing": Σ kcal, "proteinPerServingG": Σ protein
     (null if any unknown), "logged" }`; `logged` = an entry of that day with that `fixedMealId` exists, OR the day is
     the meal's `madeFrom` date. A plan meal in the same slot that day is not listed (the fixed meal wins).
     `madeFrom` (server-set, read-only): when a NEW fixed meal is saved (any path: profile PUT, Eten's makeFromSlot,
     the coach card) and today's slot already holds entries and today is one of its weekdays, the server stores
     `madeFrom: <today>` on it, so the breakfast just logged and then made fixed is never offered to log twice.
     Editing a logged fixed-meal entry: like a PLANNED entry (servings × the meal's summed values); the stored items are
     the per-serving values.
  5. Week: `GET /api/week` day meals gain the fixed meals as `{ "fixed": true, "fixedMealId", "slot", "recipeName",
     "kcal" }` (`id`, `recipeId` null), so the Week page shows them per day; plan meals in that slot are hidden.
  6. *(Replaced by F21: one entry per item of the meal, not one summed entry.)*
     Logging: `POST /api/food/entries {date, slot, source: "PLANNED", fixedMealId}` → 201 one entry: name = the meal's
     name, amount 1, unit `serving`, nutrition = the sum of its items (client values ignored), `fixedMealId` set;
     unknown id → 400 `INVALID_SOURCE`. Entry JSON gains `fixedMealId|null`; its note is `food.entry.note.FIXED`.
  7. Making one: (a) the coach's card `FIXED_MEAL` (ADR 0025 R-A9); (b) on the Eten day page under a slot with entries
     the action `fixedMeal.makeFromSlot` makes those entries one fixed meal (name = the entries' names joined with
     " + ", max 120, the person can rename; weekdays every day) via the profile PUT; (c) Settings › Coach › Vaste
     maaltijden lists them (`fixedMeal.line`), opens one to change name, slot and days or remove it (items are changed
     by making it again from a logged day or through the coach; documented limit).
  8. Words (both clients, NL + EN; clients copy verbatim + parity test):

| Key | NL | EN |
|---|---|---|
| fixedMeal.title | Vaste maaltijden | Fixed meals |
| fixedMeal.line | {slot} · {name} · {kcal} kcal · {days} | {slot} · {name} · {kcal} kcal · {days} |
| fixedMeal.everyDay | elke dag | every day |
| fixedMeal.empty | Eet je iets elke dag hetzelfde? Maak het vast vanuit Eten, of vraag het de coach. | Eat the same thing every day? Make it fixed from Food, or ask the coach. |
| fixedMeal.edit | Vaste maaltijd | Fixed meal |
| fixedMeal.name | Naam | Name |
| fixedMeal.days | Dagen | Days |
| fixedMeal.remove | Vaste maaltijd verwijderen | Remove fixed meal |
| fixedMeal.makeFromSlot | Maak dit je vaste {slot} | Make this your fixed {slot} |
| fixedMeal.made | {Slot} staat nu als vaste maaltijd in je plan. | {Slot} is now a fixed meal in your plan. |
| fixedMeal.overlap | Op {days} vervangt dit {name}. | On {days} this replaces {name}. |
| food.entry.note.FIXED | vaste maaltijd | fixed meal |
`{slot}` = the `meal.*` word lower-cased mid-sentence, `{Slot}` the same word capitalised at the start (review:
"vaste ontbijt" is wrong Dutch, so no adjective is inflected against the slot word); `{days}` = `fixedMeal.everyDay`
for all seven, else the short weekday names in lower case (ma, di, …; EN Mon, Tue, …) joined with ", " — the same as
the server's card text; `{kcal}` in the client's number format.
  9. Review rulings (2026-11-30):
     - **`since`:** each fixed meal has a server-set read-only `since` date (the sync zone's today when the meal is
       new; kept for existing ids). It is merged into food days and week days, and hides plan meals, only on dates
       `>= since`; the past is never rewritten. `madeFrom` counts as logged only while that day's slot still holds a
       counted entry (deleting the entries brings Gegeten back).
     - **PUTs never wipe fixed meals by accident:** the general profile form (both clients) leaves `fixedMeals` out
       (absent keeps the list); only the fixed-meal actions send it, each after a fresh GET of the profile.
     - **Overlap in the Settings editor:** saving a meal whose days overlap another meal of the same slot takes only
       the overlapping days from that other meal (removing it when none are left), and the editor shows
       `fixedMeal.overlap` under the days before saving. The coach card (A9) and makeFromSlot follow the same rule.
     - **makeFromSlot** is hidden under a slot that holds an entry with a `fixedMealId`, or that shows an unlogged fixed
       meal of that day (a planned row with a `fixedMealId`; the second case added by F33.4, 2026-12-06).
     - **Refresh:** the FIXED_MEAL card's `refresh` is `["profile", "food", "week"]`; clients re-read the week view on
       `week`.
     - **Coach reads:** `get_week` / `get_day` hide plan meals in slots a fixed meal fills (as the Week view does).
     - Fixed meal names from the profile PUT are trimmed and cleaned like other text.
- **F16 (lead, 2026-12-01; a described drink was dropped as "kon de coach niet goed schatten"):** an
  item the model estimates (describe, photo, the coach's `log_food` items) is checked by S1 in a third mode,
  `ESTIMATED`. It is the same as `ENTERED`, except for one case. When the only failure is the energy balance and the
  kcal are ABOVE `4p + 4c + 9f`, the item is kept with its kcal and with protein, carbs and fat as null (unknown), as
  F6.2 does for converted products. Only alcohol (7 kcal/g, outside the 4/4/9 rule) explains kcal above the macros,
  as in a beer or a glass of wine. An estimate whose macros carry MORE energy than its kcal is still dropped: for a
  model estimate, nothing explains that direction. Entries typed by a person and fixed meals stay `ENTERED`. The
  card and the entry then show the kcal only. Storing alcohol as its own nutrient (`alcoholG`) would keep the
  carbs, but it needs a migration and both clients; it is left for later.
- **F17 (lead, 2026-12-02; user test with seven personas, product owner decisions UX2, UX3, UX5, UX6, UX8):**
  1. **A named item is never left out; a dropped item is named.** The estimate prompts (NL, EN, photo NL, photo EN) no
     longer tell the model to leave out what it cannot estimate. They say: never leave out food or drink the user
     names; give the best kcal estimate, and put protein, carbs or fat on null when unknown. `POST /api/food/estimate`
     gains `droppedNames: string[]` (additive, default empty): the names of the items that failed S1, cleaned like
     other text, at most 60 characters each and at most 10. `dropped` keeps its meaning. Clients name the items with
     `estimate.droppedNamed.one/other` (names joined with ", " and `estimate.namesAnd` before the last) and offer
     `estimate.addOwn` per name (at most 3), which opens Snel with the name filled in and the chosen meal kept; without
     names the old `estimate.dropped.*` line stays, with one `estimate.addOwnPlain` link to an empty Snel.
  2. **No medical advice; check with a doctor.** The chat prompt always carries a medical rule (consults on or off):
     no diagnosis, medication or dose advice; with a condition or medication mentioned (in the chat or in the profile
     notes), say once to check a calorie deficit, a faster pace or hard training with a doctor, and never push harder.
     Dagdoel shows `target.medical` under the pace row when the target has a deficit. The profile field "Verder nog"
     gets the hint `profile.notesHint` (ADR 0021 words).
  3. **Unsent input is kept (in memory).** Closing the add flow and opening it again on the same date within the same
     app session (and within 3 hours) keeps the describe text, the attached photo, an unconfirmed estimate and the
     chosen meal and method. A successful add, "Opnieuw beschrijven", removing the photo, another date or logging out
     clears it. Nothing is written to disk or the server, so ADR 0029 "photos never stored" holds. (Amended by F26:
     the describe text alone is now also kept on the device, so it survives a process kill; ADR 0029 P3.)
  4. **Photo from Eten in one tap.** Next to "Eten toevoegen" the Eten day shows a secondary "Foto" button
     (`food.addPhoto`, spoken `food.addPhoto.spoken`). It opens the add flow on Beschrijven and asks for the picture at
     once (camera, else the library). It is hidden when the describe method is unavailable (coach off, no model).
  5. **Plain words.** "Verbruik" becomes "wat je verbrandt" in every food word (section 10), "Niet alles bijgehouden"
     becomes "Niet alles ingevuld" with a clearer note, and `target.learn.weight` says to add the weight in Garmin
     Connect.
  6. **Review rulings (lead, 2026-12-02):**
     - **The photo leaves memory once the estimate is answered** (ADR 0029 "never kept after the request"): the kept
       draft holds the text, the estimate and the method, never the photo after its request. Both clients.
     - **"{name} zelf invullen" keeps the estimate.** It opens Snel with the name; after that Snel add (or Annuleren)
       the person is back on the kept Estimate step, with that name no longer in the dropped line. Only "N toevoegen",
       "Opnieuw beschrijven", another date or the 3 hours end the estimate.
     - **Names and a remainder:** when `dropped` is larger than the number of names, the named line is followed by the
       existing `estimate.dropped.one/other` line for the rest (n = dropped minus names). No new words.
     - **A successful add clears the meal and method too;** a reopen keeps meal and method only together with kept
       text, a photo request or an estimate (food.md 4.2: a guessed meal for later is fake data).
     - **"Foto" always starts on Beschrijven:** a kept unconfirmed estimate on that date is dropped (a new photo means
       a new estimate); kept text stays.
     - **Where "Foto" shows:** narrow layouts only, on both clients (the wide layouts show the add panel already), and
       only once the coach profile and connection are known to allow describing (hidden while loading).
- **F18 (lead, 2026-12-02; persona backlog B3; user searched "bier" and got a list of "calorieën onbekend"):**
  1. **Known calories first.** `FoodProductService.search` orders the source's results so products with a known kcal
     per 100 come first (their order kept), then those without; the 20-result cap applies after that ordering, so the
     unknown ones fall off first. No contract change (same response, another order).
  2. **Unknown ones collapsed.** Both clients show results without kcal below the others under a collapsed group
     `food.search.noKcalGroup` (closed by default, opens on tap). When NO result has a kcal, the results show open,
     with `food.search.allUnknown` above them.
  3. **The coach can estimate instead.** Under the results (when some or all lack kcal) and on the amount screen of a
     product without kcal (next to `food.amount.kcalMissing`), a link `food.search.estimate` opens Beschrijven with
     the search words (or the product name) filled in and the chosen meal kept. Hidden when describing is unavailable
     (coach off, no model), like "Foto" (F17.6). Build note: neither client shows an amount screen for a product
     without kcal (F12.1 opens Snel with its name), so the link lives under the results; the web's ProductStep link is
     kept for that case but is not reachable today.
- **F19 (lead, 2026-12-02; persona backlog B4, design D74 in `docs/design/v4/food-macros.md`):** macros per meal and
  named unknown macros, both clients, no contract or setting change.
  1. **Per meal:** under each slot head one footnote line with the slot's protein, carbs and fat (`food.part.*` joined
     by " · ", capitalised first word), the raw sums of the counted entries rounded once; a part is left out when no
     entry in the slot knows it; no line when none is known. Not inside the heading.
  2. **Per item:** a counted entry's second line adds `food.entry.note.kcalOnly` (no macro known) or
     `food.entry.note.unknown` ({macros} = the unknown ones, joined with ", " and `estimate.namesAnd`), joined to its
     existing note with " · ". The recipe editor (PLANNED, MEALIE) shows the `food.amount.preview` line scaled by the
     servings, like the product editor.
  3. **Named unknown macros:** the foot line `food.macros.unknown` is replaced in the UI by
     `food.macros.unknownNamed.one/.other`, naming up to three items (then `food.macros.namesMore`) and the unknown
     macros (`food.macro.*`; " en "/" and " for one item, `food.macros.or` for several). `food.macros.unknown` stays
     in the table, unused. Items are counted by UNIQUE name everywhere: a repeated name shows once, `.one` is used for
     one unique name, and `food.macros.namesMore` {n} is the number of unique names after the first three.
  4. Day total and the Vandaag row keep their content (the app's day macro numbers take the 640 weight per food.md
     §3.1); carbs join the Vandaag row only with a carb target (B5).
  5. Accessibility sizes: the macro lines put one part per line, no dangling " ·", a number never split from its
     unit (NBSP). Spoken: the slot heading unchanged, the macro line read after it.
- **F20 (lead, 2026-12-02; persona backlog B1, design D75 in `docs/design/v4/food-same.md`):** "Ook vandaag" copies
  yesterday's meal; "Eerder toegevoegd" gets a one-tap "+".
  1. **REST (new, additive):** `POST /api/food/days/{date}/copy` with body `{ "from": "YYYY-MM-DD", "slot": "BREAKFAST" |
     "LUNCH" | "DINNER" | "SNACK" }` copies the counted entries of `from`'s slot to `{date}`'s slot in ONE transaction and
     answers 201 `{ "entries": [ <F5.1 entry>… ] }` (the created entries, in order). 409 `COPY_STALE` when the target slot
     already has a counted entry, or `from` has nothing to copy; 400 `INVALID_DATE` for a bad date, a future target
     or `from` not before `{date}`; 400 for an unknown slot. Host/Origin/JSON filter and RLS as every food write.
     Copies of one user are serialised by a per-user transaction lock, so a second device's copy answers 409.
  2. **The copy rule (one core function):** an OFF, ESTIMATE or QUICK entry keeps its source, name, amount/unit,
     portion and count, product ref and its stored nutrition (no recompute, so the result equals the preview); a MEALIE
     entry keeps its recipe and servings; a PLANNED entry becomes MEALIE with the same recipe and servings; an entry with
     a `fixedMealId` keeps it while that fixed meal still exists, else it becomes QUICK with its name and nutrition.
     GARMIN, hidden and invalid entries are never copied. Copies do not teach portion memory again (ADR 0030 §4 is for
     confirmed portions; a copy is the same portion).
  3. **Undo** deletes the returned ids with the existing DELETE; a 404 counts as done. No timer (D3).
  4. **Clients (D75):** the "Gisteren … Ook vandaag" row in an empty slot of today when today's slot shows nothing, has
     no unlogged planned or fixed meal, yesterday's slot has a counted non-GARMIN entry, and the slot's time has started
     (Ontbijt always, Lunch from 10:30, Tussendoor from 15:00, Avondeten from 17:00); the preview reads
     `GET /api/food?date=<yesterday>` once per visit. "Eerder toegevoegd" rows get a round "+" that adds the item with
     its last amount through the existing POST to the chosen meal, with `food.added` + `food.undo`. Words in §10.
- **F21 (lead, 2026-12-02; the user reported that the coach logged a breakfast as one line, while separate items
  give better calories):** supersedes F15.6's single entry.
  1. **A fixed meal is logged item by item.** `POST /api/food/entries {date, slot, source: "PLANNED", fixedMealId}`
     creates ONE ENTRY PER ITEM of the meal, in the meal's item order, in one transaction: each with the item's name,
     amount, unit, kcal and macros (unknown stays null), source PLANNED and `fixedMealId` set; client nutrition is still
     ignored. The response stays 201 with ONE entry (the first created; shape unchanged) and gains nothing; clients
     re-read the day after it, and their result line keeps the fixed meal's name (`food.added` with the meal name).
     A meal counts as logged when any entry of the day carries its `fixedMealId` (unchanged); each line shows the
     note `food.entry.note.FIXED`, edits and deletes are per line. Entries logged before this ruling stay as they are.
  2. **The coach gives one item per food, with macros.** `set_fixed_meal` items follow the same rule as `log_food`
     items: protein, carbs and fat are required for an item above 0 kcal (`MACROS_REQUIRED`, with the existing second-
     time kcal-only fallback of ADR 0025 A15), and an item name that joins several foods (contains " + ") is refused
     with `SPLIT_ITEMS` ("give one item per food"), for `log_food` too. The meal's own name may still join them.
  3. The copy of F20 copies each line with its `fixedMealId` (unchanged rule, now several lines).
- **F22 (lead, 2026-12-02; persona backlog B5; Pieter, Emma, Ahmed):** a carb target and fuelling around long
  sessions, as proposed in `docs/proposals/b5-carb-target.md` (binding for this ruling: §2 training day, §3 the carb
  guide S3, §4 the long day, §5 fuelling, §6 safety, §7 contract, context and schema V34, §8 clients, §10 tests),
  with these lead amendments:
  1. **The long-day kcal change (§4) applies only with `carbGuide` ON.** With the guide off the kcal target is
     computed exactly as before for everyone (`tLong` and `spread` are 0), so nobody's daily target changes without
     choosing the guide. The S2 property tests prove both: off = the old formula; on = §4's properties.
  2. **One correction for everyone:** the training day is read from the same session list Vandaag and Week show
     (accepted plan, fixed sessions, one-offs, Garmin activities done today), so a fixed session counts in the training
     add when there is no accepted plan (until now `intensityOn` read only the accepted plan, which was a bug).
  3. The words are the §10 rows added with this ruling (both clients copy them verbatim into their food dictionaries,
     also `profile.carbGuide*` and `fuel.*`, which are used on Settings › Coach and Week).
  4. The fixed-session and one-off duration limit becomes 10-300 min for RUN, CYCLING, SWIM and WALK (other kinds stay
     10-120; model-placed workouts stay 10-120). This amends ADR 0021's profile limits.
  5. The A20 medical rule gets the carb clause of §6 (chat, daily note, planner).
  6. Not in B5 (§11): per-meal carb targets, a carb target for the coach-off clients beyond what the target endpoint
     gives, a diabetes lock (waits for the structured health field, B14).
  7. **Client placement is design D76** (`docs/design/v4/decisions.md`; it amends proposal §8): carb parts come from
     the text layer as parts, never by splitting a string; the carb part on Vandaag is left out once `remaining.kcal`
     ≤ 0 (carbs live inside the kcal budget, so "boven je doel · nog 90 g koolhydraten" would ask for more food); the
     doctor line sits under the Dagdoel panel, the offer is a door after "Tempo aanpassen"; the Week fuel block comes
     after the adjusted line, hidden on SKIPPED items and past days; Settings has a read row plus a form control saved
     with Opslaan; the fixed-session minutes step by 5 up to 120 and by 15 from 120 to 300. Words as in §10
     (design review 2026-12-02, eight rows changed or added).
- **F23 (lead, 2026-12-02; persona backlog B7; Lars, Emma):** the weight direction, as designed in
  `docs/design/v4/food-goal.md` (D77; binding: §1 goal model and S2 amendment, §2 where it is chosen, §3 the ledger
  per direction, §4 the 7-day line, §5 spoken/AX/parity, §7 backend proposal), with these lead notes:
  1. Existing users keep their target exactly: V35 sets LOSE with their stored pace, or HOLD at pace 0; S2 property
     tests prove LOSE/HOLD equal the old formula.
  2. New users start with the direction not chosen (computed as HOLD, no deficit) until they choose; the coach's
     intake asks and never assumes weight loss.
  3. GAIN is capped at 500 kcal/day and 0.5 % of body weight per week; the floor and the carb guide (F22) are
     unchanged; deficit and surplus are never both non-zero.
  4. The 7-day line is decided by the server (`weekBalance`), shown only on an over-target day or the morning after
     with at least 4 complete days, states the total either way and never suggests eating less to make up.
  5. Clients and backend ship together (an old client would show a GAIN ledger that does not add up).
  6. Build rulings (lead, backend hand-back): a user without a `coach_profile` row never chose anything and is a new
     user ("not chosen"), not an existing LOSE 0.5 (checked on the owner's server: the owner has a row and keeps
     their direction). An old client re-saving a pace equal to the stored one changes nothing (so it never turns "not chosen" into
     HOLD). `weekBalance.kcal` is signed (negative = under), rounded to 10; clients use `food.week.even` when |kcal| <
     100. `update_profile` refuses a pace > 0 while no direction is chosen: the coach sets `weightDirection` first.
- **F24 (lead, 2026-12-02; the owner asked that weekly weigh-ins, and more a week when the weight gives no grip,
  really count; ADR 0031 §8 R3):** the weight change in `E_a` comes from a trend line through the weigh-ins, not from
  two 7-day averages. `target.learn.weight` already promised "at least once a week" (since #281, 2026-12-24, only the
  `target.grip.SPARSE` lines say it: they stand right under it), but §3 needed 3 weigh-ins in a
  7-day window at both ends of the 28 days, so a weekly weigher never got an adaptive target.
  1. **Weight slope.** The weigh-ins of the 28-day window (one value per day: that day's latest reading) give the slope
     in kg/day by Theil-Sen (the median of the pairwise slopes; robust to one water-retention outlier). It needs at
     least 2 weigh-in days whose first and last are at least 14 days apart; else there is no slope. `measured` becomes
     `mean intake over complete days − 7700 · slope` (kg/day). Clamp, smoothing and the 14 complete days are unchanged.
  2. **Grip.** The slope's uncertainty `se = σ / sqrt(Σ (t − t̄)²)` (t in days), with `σ = max(0.6 kg, the residual
     standard deviation around the Theil-Sen line when there are ≥ 4 weigh-in days)`. Grip states: `SPARSE` (no slope:
     too few weigh-ins or under 14 days apart), `NOISY` (`7700 · se > 300` kcal/day), `OK` otherwise. Weekly weighing
     over 4 weeks (4-5 days, σ 0.6) is `OK`; a weight that jumps around is `NOISY` until more weigh-ins narrow it.
  3. **Only `OK` feeds `E_a`.** With `SPARSE` or `NOISY` the day's measured value is null: `E_a` keeps yesterday's
     stored value when there is one (no new learning, no jump), else the source falls back to Garmin as today. A daily
     weigher sees practically the same `E_a` as before (property test: for daily weigh-ins on a straight line plus small
     noise the new slope is within 0.01 kg/week of the old avg7 difference).
  4. **The weight screen's change per week** (`WeightTrend.changePerWeekKg`, ADR 0021 §7) uses the same slope × 7 over
     the last 28 days (null without a slope), so a weekly weigher sees a change too. `avg7Kg` and the points stay.
  5. **REST:** the target response gains `weightGrip: {state: OK/SPARSE/NOISY, weighIns: n}` (n = weigh-in days in
     the window). The clients show `target.grip.SPARSE` / `target.grip.NOISY` in "Zo leert het" (nothing for `OK`),
     and the changed `target.learn.weight` row above (§10).
  6. **Extra weigh-ins** are asked by the T2 push (ADR 0031 A5), never by a nag on Vandaag.
  7. **Build readings (accepted):** keep-previous (3) applies only with ≥ 14 complete days, else Garmin as before; a
     kept `E_a` is not re-clamped; the residual SD uses n − 2 degrees of freedom around the line through
     median(y − slope·t); the weight screen's 28 days include today, the estimator's are the 28 before today; a past
     day's grip is recomputed from the weigh-ins of its window (not stored); in A5 extra mode every T2 uses
     `bodyExtra` and the week limit counts all T2 of that ISO week (local dates). The "same as before for daily
     weighers" claim of (3) holds for small noise (±0.03 kg: within 0.01 kg/week); with a real body's ±0.5 kg swings the
     two methods differ by up to ~0.13 kg/week worst case (0.04 rms), which the 0.2 smoothing absorbs.
  8. **Review rulings (2026-12-02, opus review of 6e85d959; these amend 2, 3, 4 and ADR 0031 A5):**
     1. **NOISY means scatter that was seen.** `NOISY` only when there are ≥ 4 weigh-in days AND the residual SD is
        above the 0.6 kg floor AND `7700 · se > 300`. **`OK` needs ≥ 4 weigh-in days** (a weekly weigher has 4 in 28
        days) and `7700 · se ≤ 300`. Everything else (fewer than 4 days, under 14 days apart, or a floor-only se above
        300) is `SPARSE`, whose words already say "weigh once a week". A two-weekly weigher is therefore `SPARSE`, never
        `NOISY`, and gets no A5 extras.
     2. **A kept `E_a` expires.** It is kept (3) only within 28 days after the last day whose grip was `OK`; after that
        the source falls back to Garmin until the grip is `OK` again. While a kept `E_a` is shown (source ADAPTIVE,
        grip ≠ `OK`) the clients show `target.learn.KEPT` instead of `target.learn.ADAPTIVE`.
     3. **`changePerWeekKg`** (4) is null unless the grip of its window is `OK` (the weight screen and the coach
        context never show a trend built on too few weigh-ins).
     4. **A5 extras are additive and never on consecutive days:** an extra push has its own ledger subject
        `extra:<last weigh-in date>` (the regular weigh-day reminder of that gap still comes), and in extra mode no T2
        goes out on a local day after a day with a T2. The property-test oracle checks "no T2 on two consecutive local
        days in extra mode" with late-arriving weigh-ins in its worlds.
     5. Clients: the NOISY line only for `NOISY` exactly (unknown → nothing); `target.learn.weight` shows when the grip
        is not `OK` (replacing the old "avg7 missing at an end" trigger of design food.md:521). Word row
        `target.learn.KEPT` in §10.
  9. **Re-review rulings (2026-12-02, round 2 on c2ce1b86):**
     1. **The grip limit is 350 kcal/day, not 300** (in 2 and 8.1). With the 0.6 kg floor, 300 sat just above exact
        7-day spacing (0/7/14/21 → 295) and a weekly weigher who once weighed a day early (0/7/14/20 → 308) became
        `SPARSE`. At 350, four weigh-ins spanning ≥ 18 days are `OK` on the floor alone (0/7/14/18 → 336), 17 days or
        less is not (0/6/12/17 → 362). The extra uncertainty is absorbed by the 0.8/0.2 smoothing and the ±25 % clamp.
        Tests: 0/7/14/20 and 0/6/13/20 → OK; 0/6/12/17 → SPARSE.
     2. **NOISY on the weight screen** shows the existing `weight.noTrend` ("Nog te weinig weegmomenten voor een
        trend."), accepted: more weigh-ins are the remedy either way, and the A5 push and the target page say why.
        **Superseded by 10.**
     3. The property test counts how often the consecutive-day rule held back an otherwise due extra-mode T2 and
        asserts it is > 0 (non-vacuity, as the week-limit counter).
  10. **The weight screen says why there is no trend (owner, 2026-12-15; supersedes 9.2).** With enough weigh-ins
      it still said "Nog te weinig weegmomenten voor een trend."; the number of weigh-ins was not the problem.
      `GET /api/weight` gains `noTrend`, the first that holds for the window of `changePerWeekKg`, null exactly when
      the grip is `OK`:
      - `FEW`: fewer than 4 weigh-in days → `weight.noTrend` (unchanged).
      - `SHORT`: under 14 days apart, or `7700 · se > 350` with σ at the 0.6 kg floor, so the days alone cover too
        short a period → `weight.noTrend.SHORT`. This wins over scatter: without any scatter there would be no trend
        either. The words name the period, not the gaps: "te dicht bij elkaar" would tell a daily weigher to weigh less
        often, while daily weighing gets there first.
      - `NOISY`: the rest, so only the scatter is in the way → `weight.noTrend.NOISY`.

      It is the display reason only. The grip, its limits, the A5 extras and `weightGrip` do not change, so a window
      can be `NOISY` for the A5 push and `SHORT` here. `target.grip.SPARSE` on the target page still names the count in a
      `SHORT` window (BL-192). An unknown value or none (an older server) reads as
      `weight.noTrend`. Word rows in ADR 0021 §10.
- **F25 (lead, 2026-12-02; the owner asked for weighing in the week plan; design D80,
  `docs/design/v4/weigh-days.md`, binding with these rulings):**
  1. **Data.** The coach profile gains `weighDays` (a set of ISO weekdays 1-7, empty = no plan), edited in "Wat de
     coach van je weet" after the direction and pace, deep link `:weighDays`, with doors on Gewicht and on the
     Meldingen T2 page (D80 §1). Settings parity: app and web.
  2. **Week.** Each `GET /api/week` day gains `weighIn: PLANNED | DONE | null` (server-decided: PLANNED on a planned
     day, DONE when a Garmin weigh-in of that date exists, null otherwise; a weigh-in on an unplanned day is not shown
     in Week). Never a weight value. A missed past day stays PLANNED and looks the same (no miss state, no count).
  3. **D80 R-1 accepted:** `notification_settings.weigh_day` is retired; a migration turns a stored WEEKLY + day into
     `weighDays = [day]` (only when the profile has no `weighDays` yet). D80 R-2 (A5 extras only on unplanned days,
     the week limit counts planned pushes) and the T2 timing are ruled in ADR 0031 A6. D80 R-3 (the fixed-meal Dagen
     picker adopts the same grid) is a separate later polish item, not part of F25.
  4. The coach context gets `weighDays` as a plain fact (the coach may mention a weigh day, never a weight target in
     a push or on Week).
- **F26 (architect, 2026-12-03; backlog B9, Fatima; F17.3 said "a process kill still loses it"):** the unsent describe
  text survives a process kill. Amends F17.3's "Nothing is written to disk" for that text only; ADR 0029 P3 records
  the photo reading.
  1. **What is stored:** the describe text and its date, nothing else. Never the photo (no bytes, base64, file or
     path), never an estimate result or its edited rows, the search words, the Snel form, the chosen meal or the
     method. One record per device: `{"v": 1, "owner": "<owner>", "date": "YYYY-MM-DD", "at": <epoch ms of the last
     change>, "text": "…"}` (exactly these five keys).
  2. **Where:** app: the `KeyValueStore` of `AppSettings.keyValues` (NSUserDefaults on iOS, `InMemoryStore` on the JVM
     and in tests), key `food.draft`; the empty string means none (the store has no remove). Web: `localStorage` key
     `gc.food.draft`, removed with `removeItem`; every read and write in try/catch (private mode or blocked storage =
     nothing stored, and the in-memory F17.3 draft keeps working).
  3. **Whose:** `owner` is, in the app, `deviceScope()` (server address + `auth.identity()`, as the phone-calendar
     source of ADR 0023); on the web, the session's username, or `""` on a server without logins (`authEnabled:
     false`). While the owner is not known (app: null; web: the session not read yet) nothing is read or written. A
     record of another owner is deleted when read and never shown. The app and the web have one login at a time, so
     one record per device is enough and no per-user keys pile up.
  4. **Written and removed:** the record mirrors the in-memory kept text of F17.3. It is written on every change of the
     describe text that leaves it non-blank (after the code-point cap), with `at` = now. It is removed whenever the kept
     text is cleared or blank: a successful add that clears the draft (F17.3, F17.6), the person emptying the field,
     opening the flow on another date (F17.3: another date clears it), and "Uitloggen" or "Overal uitloggen" on either
     client. "Opnieuw beschrijven" and a photo estimate keep the text, so they keep the record. A session that merely
     expires is not a logout: the same owner may find their text again within the 3 hours.
  5. **Read:** once, when the add flow opens while the in-memory draft holds nothing (a fresh process or page). It is
     used only when the owner matches, `date` is the date the flow opens on, and now − `at` < 3 hours (F17.3's
     `DRAFT_KEPT_MS`, counted from the last change). Then the flow opens on Beschrijven with the text (the method
     follows kept text, F17.6) and the meal by the clock, as a new flow. Any other record is deleted at that read, so a
     day change never shows yesterday's text on today's flow and a record older than 3 hours is never shown.
  6. No server or REST change and no new words (the restored text is the person's own words in the field).
  7. **Privacy:** the text stays on the device until one of the removals in 4 or the 3 hours; it goes to the model
     only on an explicit "Schat in" (F1.7, unchanged). The device's own protection (iOS data protection, the browser
     profile) guards it; accepted, since it is only what the person typed.
  8. **Tests** (both clients): typed text survives a new store over the same storage (app: a new `FoodAddStore` on the
     same `InMemoryStore`; web: the draft module reloaded over the same storage) on the same date and opens Beschrijven;
     after a photo estimate the record has exactly the five keys (no photo, no estimate); a record older than 3 hours is
     not restored and is removed; another owner's record is not restored and is removed; opening on another date removes
     it; a successful add removes it; emptying the field removes it; logout removes it; with no owner known nothing is
     read or written; web: storage that throws leaves the in-memory draft working.
  9. **Amended 2026-12-26 (issue 233): another date no longer clears the draft, it waits for its own day.** On a wide screen the add
     panel stands beside the day and moves with it, so typed text was lost by looking at yesterday. The unsent input of the day the flow leaves
     (F17.3: text, photo not yet sent, estimate, meal and method) stays in memory with its date and comes back when the flow opens on that date
     within the 3 hours. One day waits, the newest wins; it is never shown on another day. The one record on the device (4, 5) follows:
     opening another date does not remove it, a record of another date is neither shown nor deleted at a read, and it holds the text of the
     day on show, else that of the waiting day. All other removals stand (an add, an emptied field, the 3 hours, logging out, another owner).
     An estimate that answers while another day is on show goes to the waiting day it was asked for, and its photo is gone as at every answer
     (ADR 0029): coming back asks no second time. A text of only spaces is no input. Nothing is written for a login that has ended.
- **F27 (architect, 2026-12-03; backlog B15, Ahmed; replaces the "left for later" of F16):** alcohol is its own
  nutrient, `alcoholG`, so a beer keeps its carbs.
  1. **Data** (`V40__alcohol.sql`): `food_entry.alcohol_g numeric NULL` (≥ 0); `food_product.alcohol_per_100 numeric
     NULL` (OFF data, item 3). The migration fills `food_product.alcohol_per_100` from the cached raw node: when
     `raw->'nutriments'->'alcohol_100g'` is a JSON number v with 0 < v ≤ 100, `round(v × 0.789, 1)`; anything else
     stays null (the 30-day refresh reads it). Existing entries keep `alcohol_g` null. No migration for jsonb: fixed-meal
     items (`coach_profile.fixed_meals`) and `food_entry.portion_nutrition` gain an optional `alcoholG` key (absent =
     null).
  2. **S1 (amends §2):** the candidate gains `alcoholG` (null = none known). After fat: `alcoholG` finite and ≥ 0, and
     `7 · alcoholG ≤ kcal + max(20, 0.15 · kcal)` (field `alcohol`). The energy balance (field `macros`) becomes
     `|4·protein + 4·carbs + 9·fat + 7·alcohol − kcal| ≤ max(20, 0.15·kcal)`, alcohol null counted as 0, still only
     when protein, carbs and fat are all known. F6.2 (CONVERTED) and F16 (ESTIMATED, kcal above the macros) stay; where
     they apply, `alcoholG` becomes null with the three macros (the four did not add up, so none is trusted). An
     estimate that states its alcohol no longer needs F16; one that does not still gets it. F1.3's `field` values gain
     `alcohol`. **Lead ruling (2026-12-03, review):** for origin CONVERTED (Open Food Facts data) an alcohol value that
     fails its own check (`7 · alcoholG > kcal + max(20, 0.15 · kcal)`, or not finite) is dropped to null and the entry
     is checked without it, so a product with a bad `alcohol_100g` stays loggable; a person's own input (QUICK, OWN,
     an edit) and an estimate are still refused with field `alcohol`.
  3. **Sources.** Open Food Facts: `nutriments.alcohol_100g` is in **% vol**, not grams (OFF nutrient taxonomy,
     `zz:alcohol` unit "% vol", checked 2026-12-03): `per100.alcoholG = round1(alcohol_100g × 0.789)` (ethanol
     0.789 g/ml) when 0 < value ≤ 100, else null; the same factor for a product in g (density about 1, accepted); an OFF
     entry's `alcoholG` = per100 × amount like the other values. ESTIMATE: the model's value (item 4). QUICK: the
     client's value (optional). PLANNED from a fixed meal: the item's value. OWN: the product's (F28). Garmin items,
     Mealie recipes and planned recipe meals have no alcohol field: null.
  4. **Estimate** (§4, F10, F17): `EstimatePrompts.SCHEMA` and `PHOTO_SCHEMA` gain a required, nullable `"alcohol":
     {"type": ["number","null"]}` per item; the spelled-out `SHAPE` and `PHOTO_SHAPE` gain `"alcohol": number or null`
     after fat. One sentence joins the four prompts. NL: "Bij een drank met alcohol geef je bij alcohol de grammen
     alcohol (een halve liter bier van 5 % is ongeveer 20 g) en geef je de koolhydraten apart; bij al het andere zet je
     alcohol op null." EN: "For a drink with alcohol, put the grams of alcohol in alcohol (half a litre of 5 % beer is
     about 20 g) and give the carbs separately; for everything else put alcohol on null." The parser reads `alcohol`
     like a macro. The coach's `log_food`, `set_fixed_meal` and `edit_food_entry` items take an optional `alcoholG`
     ("grams of alcohol for exactly that amount; only for a drink with alcohol, leave it out otherwise");
     `MACROS_REQUIRED` is unchanged; for `edit_food_entry` a new kcal replaces the five values (item 5).
  5. **REST (additive; nullable; absent = null):** entry `alcoholG`; `totals.alcoholG` = the sum of the counted
     entries' known values, null when none is known and for intake source GARMIN or NONE; `per100.alcoholG` on every
     product, entry and recent item; estimate items `alcoholG`; recent items `alcoholG`; fixed-meal items `alcoholG`
     (profile GET/PUT); POST/PATCH entries accept `alcoholG` for QUICK and ESTIMATE (ignored for computed sources, like
     the other values). F12.3 becomes: a PATCH body WITH `kcal` replaces the five values as sent (absent or null
     `alcoholG` = none); clients send the five together. The F20.2 copy keeps `alcohol_g`; count edits (ADR 0030 PO1 d)
     scale it from the stored per-portion values. `remaining` is unchanged.
  6. **Clients:** alcohol shows only when > 0, as `food.part.alcohol` after fat: in `food.amount.preview` (estimate
     rows, the product amount step, the entry editor, the fixed-meal items), in the slot footnote (F19.1) and in the
     day's `food.macros.line` (when `totals.alcoholG` > 0). Never on Vandaag, Dagdoel or Week. It is never an "unknown
     macro" (F19.3): null alcohol means none. Editors show the field `food.quick.alcohol` only when the item being edited
     has alcohol > 0 (estimate "Aanpassen", the QUICK/ESTIMATE entry editor); a new Snel entry has no alcohol field. Its
     error is `error.INVALID_NUTRITION.alcohol`. Shown with one decimal while the other grams stay whole (lead ruling,
     design review 2026-12-03), so a 0,4 g kombucha never reads "alcohol 0 g".
  7. **Coach (data minimisation, §0):** `CoachContext`, `get_food_day`, the daily note and the planner never carry
     alcohol grams, and `optin.sends` is unchanged. Alcohol intake is health-adjacent and has no coaching use defined
     yet; the journal's ALCOHOL item (ADR 0010) stays the coach's signal. Coaching on alcohol grams later needs its own
     consent line.
  8. **Tests:** S1 named cases: a 500 ml 5 % pils (kcal 215, protein 2.5, carbs 18, fat 0, alcohol 19.7) is valid
     ENTERED; the same without alcohol is still rejected ENTERED and kept kcal-only ESTIMATED; negative alcohol and
     `7 · alcohol` above kcal fail with `alcohol`. The S1 property test's independent oracle includes the alcohol term.
     OFF adapter: `alcohol_100g` 5.0 → 3.9 g per 100; a string, 0, 120 and a missing value → null. V40: a number is
     converted, a string stays null. Every schema and shape has `alcohol`, every prompt the sentence. An estimate
     end-to-end with a beer item keeps carbs and alcohol. Day totals sum alcohol and stay null without any. A PATCH with
     kcal and no `alcoholG` clears it. Copy keeps it. A count edit scales it. `DataMinimisationEndToEndTest`: no chat,
     note or draft request carries the alcohol grams of a stored beer. Fixed-meal item round trip with `alcoholG`.
     Clients: the part shows only above 0 in the preview, the footnote and the day line; the editor field only above 0.
- **F28 (architect, 2026-12-03; backlog B8, Lars, "a blocker for precise loggers"):** own products per 100 g or ml, and
  the fixed-meal editor shows and edits the amounts.
  1. **Data** (`V41__own_products.sql`). New user table `food_own_product`: `user_id` (→ `app_user` ON DELETE
     CASCADE), `id` (identity), `name`, `brand` (null), `barcode` (null, 6-14 digits), `unit` (g | ml), `kcal_per_100`
     (not null, 0-900), `protein_per_100`, `carbs_per_100`, `fat_per_100`, `alcohol_per_100` (null or 0-100),
     `created_at`, `updated_at`; primary key `(user_id, id)`; unique `(user_id, barcode)` where barcode is not null;
     RLS `user_isolation` and grants as V33; no default on `user_id` (ADR 0019 U19). `food_entry`: the source CHECK
     gains `OWN`; `own_product_id` (null) with a foreign key `(user_id, own_product_id)` → `food_own_product (user_id,
     id)` ON DELETE SET NULL (own_product_id) (Postgres ≥ 15; the stack runs 18); `own_snapshot jsonb` = `{unit,
     brand, per100: {kcal, proteinG, carbsG, fatG, alcoholG}}` as it was when the entry was made, required for OWN
     entries. `food_product` stays Open Food Facts only (§4, ODbL); `food_own_product` joins the user-table registry
     (cascade, RLS and cross-user tests).
  2. **Rules** (core, one validation function): name 1-120 code points, not blank, no control characters (cleaned like
     other text); brand null or at most 120, cleaned (field `brand`); barcode null or 6-14 digits (field `barcode`; no
     check digit, it is typed from the pack); unit g or ml; per 100: kcal required, 0-900 (field `kcal`); protein,
     carbs, fat, alcohol null or 0-100 (their own field); then S1 on `(name, amount 100, unit, kcal, protein, carbs,
     fat, alcohol)` with origin ENTERED, so the F27 energy balance holds (field `macros`). At most 200 own products per
     user (409 `OWN_PRODUCT_LIMIT`); a barcode another own product of the same user carries → 409 `BARCODE_TAKEN` (POST
     and PUT). No serving size: portions come from the person's memory or the built-in table (ADR 0030 PO3).
  3. **REST (new, additive):**
     - `GET /api/food/own-products` → 200 `{ "products": [product…] }`, all of the user's, by name (case-insensitive),
       then id.
     - `POST /api/food/own-products {name, brand?, barcode?, unit, per100: {kcal, proteinG?, carbsG?, fatG?,
       alcoholG?}}` → 201 product | 400 `INVALID_NUTRITION` (+`field`: name, brand, barcode, kcal, protein, carbs,
       fat, alcohol, macros; an unknown unit is field `amount`, F3) | 409 `BARCODE_TAKEN` | 409 `OWN_PRODUCT_LIMIT`.
     - `PUT /api/food/own-products/{id}` (same body, full replace) → 200 product | 400 | 404 `OWN_PRODUCT_NOT_FOUND` |
       409 `BARCODE_TAKEN`. `DELETE /api/food/own-products/{id}` → 204 | 404 `OWN_PRODUCT_NOT_FOUND`. Another user's id
       answers like an unknown one. Host/Origin/JSON filter as every food write.
     - The product JSON (every product response, OFF ones too) gains `source: "OFF" | "OWN"` and `ownProductId:
       number | null`. An own product: `code` = its barcode, else `"own:<id>"` (a client key, never sent anywhere);
       `brand`, `per100`, `unit` from the row; `servingG` and `servingLabel` null; `portion`/`count` from the person's
       memory under the food key `own:<id>`, else null.
     - Barcode lookup (`GET /api/food/products/barcode/{code}`): first the user's own product with that barcode (200,
       no OFF call, nothing cached), then the OFF cache and OFF as before. A barcode of an own product never reaches
       Open Food Facts.
     - `GET /api/food/products?q=` is unchanged (Open Food Facts only); the clients put matching own products above
       its results themselves (6a), so OFF's rate limits and errors keep their meaning.
     - Entries: `POST /api/food/entries {date, slot, source: "OWN", ownProductId, amount, unit, portion?, count?}` →
       201. The server computes the nutrition from the product's per 100 × amount (alcohol too), name = the product's
       name, client nutrition ignored (as OFF, F1.5); the unit must be the product's (`serving` or the other one → 400
       `INVALID_NUTRITION` field `amount`); S1 origin CONVERTED (rounding never rejects); an unknown or another user's
       `ownProductId` → 400 `INVALID_SOURCE`. The entry stores `own_product_id` and `own_snapshot`.
     - Entry JSON gains `ownProductId: number | null` (null after the product was deleted); an OWN entry has `per100`
       and `brand` from its snapshot and `productCode`, `servingG`, `servingLabel` null. PATCH of an OWN entry: a new
       amount, unit or count recomputes from the entry's own snapshot (never from the live product), portions as OFF;
       the name is not editable (as OFF). DELETE as any entry.
     - Recent (F1.2): OWN items are keyed `OWN|<ownProductId>` and listed only while the product exists, with the
       live product's name, brand and per100 and the entry's last amount, unit and portion; recent items gain
       `ownProductId`. A "+" logs through the live product. An item whose last unit is no longer the live product's
       unit (g changed to ml or back) is left out of recent (lead ruling, 2026-12-03 review: its "+" could only fail).
     - Copy (F20.2): an OWN entry is copied like an OFF one: stored nutrition, snapshot, `ownProductId` as stored
       (possibly null) and portion; no recompute.
  4. **An entry keeps its copy.** Changing or deleting an own product never changes an entry: nutrition and snapshot
     were copied when it was logged, and an entry of a deleted product still edits its amount from its snapshot. (An
     OFF entry recomputes from the shared cache on a PATCH; an own product is the person's numbers at that moment.)
  5. **ODbL.** An own product is never filled from Open Food Facts data (no name, brand or value of an OFF product or
     search result). The form is prefilled only with a barcode the lookup did not know, or with the person's own search
     words as the name. Own products are never offered or sent to OFF.
  6. **Clients** (both; the designer reviews the screenshots):
     - **a. Zoeken.** When the add flow opens, `GET /api/food/own-products` is read once (a failure shows no section).
       As the person types (at least 2 code points after trimming), the own products whose name or brand contains the
       text (case- and diacritics-insensitive) show first, under `food.own.title`, at most 5 rows, each like a search
       result (`food.search.resultLine`, no OFF attribution). A tap opens the amount step as for an OFF product (g/ml
       and portions), which posts `source: OWN`. No request per keystroke. After a submit the rows stay above the
       results, the `food.search.none` line or the problem line.
     - **b. "Eigen product toevoegen"** (`food.own.new`, a verb): under the search results, with `food.search.none`,
       with `error.PRODUCT_NOT_FOUND` of a typed barcode, and in the scan's not-found state (`food.barcode.notFound`).
       It opens the own-product form: from a not-found barcode with that barcode filled in, from a search with the
       search words as the name, else empty.
     - **c. The form** (`food.own.formTitle`): `food.quick.name`; `food.own.brand` and `food.own.barcode` (both with the
       hint `food.quick.nameHint`; the barcode with a digits keyboard); `food.own.unit` with the segments `food.unit.g`
       / `food.unit.ml` (default g); under `food.own.per100` ({unit} = the chosen unit word) the fields
       `food.quick.kcal` (required), `food.quick.protein`, `food.quick.carbs`, `food.quick.fat` and
       `food.quick.alcohol` (optional), with `food.own.labelHint` under them; `food.save` and `food.cancel`. Local checks
       mirror item 2. Server errors map: `kcal` → `error.INVALID_NUTRITION.kcalPer100`; `protein`, `carbs`, `fat`,
       `alcohol` → `error.INVALID_NUTRITION.macroPer100`; `macros` → `error.INVALID_NUTRITION.macros`; `name` and
       `brand` → `error.INVALID_NUTRITION.name`; `barcode` → `error.INVALID_NUTRITION.barcode`; the 409s →
       `error.BARCODE_TAKEN` / `error.OWN_PRODUCT_LIMIT`. After a save the amount step of the new product opens with
       `food.own.saved` as its polite line and the chosen meal kept, so the person logs it at once.
     - **d. Change or remove.** The amount step of an own product has the verb `food.own.edit`: the same form, filled in
       (PUT), which then also offers `food.edit.delete` → confirm `food.edit.deleteConfirm` with `food.own.deleteNote` →
       DELETE → back to Zoeken with the own list read again. A 404 shows `error.OWN_PRODUCT_NOT_FOUND` and re-reads the
       list. An OWN entry's editor has no such verb (the entry keeps its copy, item 4).
     - **e. Day and recent.** An OWN entry's note is `food.entry.note.OWN`; its editor is the product editor (amount,
       portion). "Eerder toegevoegd" shows OWN items with the one-tap "+" (F20.4). No OFF attribution for OWN rows.
     - **f. Settings parity:** own products are made, changed and removed in the add flow, the same in both clients;
       neither has a settings page for them.
  7. **The fixed-meal editor** (Settings › Coach › Vaste maaltijden › one meal; both clients) narrows F15.7c's limit:
     - **a.** Under the days, `food.fixedItems.title` lists the items in order. Per item: the name; then the amount
       (`food.grams` / `food.ml`, or `meal.servings.*` for unit serving) and `food.amount.preview` (kcal, protein,
       carbs, fat, alcohol; unknown parts left out), joined with " · ". Under the list one line `food.fixedItems.total`,
       {preview} = `food.amount.preview` of the summed items (a macro only when every item knows it, as
       `FixedMeal.proteinG`).
     - **b.** Each item's amount is an editable number in its own unit (accessible label: the item's name and
       `food.amount.title`). A change scales that item's kcal, protein, carbs, fat and alcohol linearly from the values
       it had when the editor opened (new ÷ opened amount; rounded to 0.1 on save), and its lines and the total update
       at once. Local bounds as S1 (`error.INVALID_NUTRITION.amount` / `.amountServing`).
     - **c.** Each item has the action `food.fixedItems.remove` ({name}); hidden while the meal has one item (removing
       the meal is `fixedMeal.remove`).
     - **d.** Opslaan sends the changed items through the existing profile PUT after a fresh GET (F15.9); the server
       checks each item as before (S1 ENTERED). Adding an item stays outside the editor: make the meal again from a
       logged day (`fixedMeal.makeFromSlot`) or ask the coach.
  8. **Tests** (by behaviour; per builder in the brief): migration (table, RLS, the SET NULL foreign key, the source
     CHECK with OWN, the snapshot requirement); own-product validation (every field, the energy balance, the limit, a
     taken barcode on POST and PUT); the four endpoints and the own-first barcode lookup in `CrossUserIsolationTest`
     (user B's lookup of A's barcode goes to Open Food Facts); an OWN entry's nutrition comes from the product and
     client values are ignored; changing and deleting the product leaves earlier entries unchanged (`ownProductId`
     null after a delete); a PATCH of an entry whose product is gone recomputes from its snapshot; recent lists a live
     OWN item and skips a deleted one; copy keeps an OWN entry; portion memory under `own:<id>`; `food_product` never
     receives an own product. Clients: own rows above the results without a request per keystroke; the not-found verb
     opens the form with the barcode; a save opens the amount step; change, delete and the 404; the fixed-meal items
     with amount scaling, the total and remove.
- **F29 (architect, 2026-12-04; backlog B24, owner's report that the "Eerder toegevoegd" filter seemed not to work; design D87;
  amends F20.4 and D75 §4):** "Eerder toegevoegd" puts the picked meal's items first. In the add flow's Zoeken pane the
  picker "Maaltijd: Avondeten" above the list only chose the meal the round "+" adds to (F20.4); the list showed every
  recent item in the same order whatever the meal, and the items carried no meal, so the owner read the picker as a
  filter that did not work. **Owner decision (asked and answered, 2026-12-04): "Meal first"**: the items the person
  had at the chosen meal come first; under a thin line the rest follows; nothing disappears; the "+" still adds to the
  chosen meal.
  1. **REST (additive).** Each item of `GET /api/food/recent` gains `"slots": ["BREAKFAST", "DINNER"]`: the meals in
     which the item was logged among the entries the list is built from (the newest `FoodService.RECENT_SCAN` = 300
     non-GARMIN entries, filtered exactly as the list is: no fixed-meal entries; an OWN item only from entries of the
     live product in its current unit; a PLANNED entry counts for its MEALIE item). Distinct, in day order BREAKFAST,
     LUNCH, DINNER, SNACK; never empty from this server. Which items are listed, their order (newest first) and
     `limit` are unchanged. Clients decode an absent `slots` as empty (an older server) and ignore an unknown value.
     Chosen over a per-meal count or a last date per meal: the set is the smallest field that sorts into two groups,
     and within a group the server's recency order already ranks.
  2. **Core.** `RecentItem` (`FoodEntries.kt:160-179`) + `slots: Set<FoodSlot>` (serialised in enum order).
     `FoodService.recent` (`FoodService.kt:180-209`) collects the slot of every scanned entry into the item of its key;
     after the `limit`-th distinct item it adds no new item but keeps scanning the rest of the 300 only to complete the
     slots of the items it kept (the `break` at `:206` goes; no extra query). `RecentItemResponse`
     (`FoodResponse.kt:185-202`) + `slots: List<String>`, mapping `:233-234`.
  3. **Order in the clients (one pure function each, the same cases).** Given the picked meal S (the picker's value:
     what the person picked, else the clock's default for today; none on another day until a pick, F20.4 unchanged):
     group A = the items whose `slots` contain S, in the server's order; group B = the other items, in the server's
     order; the list shows A, then B. A group break (D87: a 12 pt gap and the 1 pt `hair` line) stands above the first
     item of B only when A and B both have items. With no S, or when A or B is empty, the list is the server's order
     without a break (an older server without `slots` therefore looks as before).
  4. **The picker re-sorts.** Changing the meal re-sorts the loaded list at once: no request, no animation, focus stays
     on the picker, no announcement (the picker announces its own value). A row's "+" spinner, its failure line and its
     key follow the item, not its position: rows keep the index of the item in the server's list (web `plusBusy`,
     `plusError` and the `<li>` key, `SearchPane.tsx:84-86, :421-447`; app `recentBusy`, `recentFailed`,
     `addRecent(index, …)` and `recentAddTag(index)`, `FoodStores.kt:1069-1138`, `FoodAdd.kt:364-374`, `FoodSame.kt:61`). After a "+"
     nothing re-sorts (D75 §4 "the list does not move under the finger" stands; the added item's `slots` are not
     changed locally; the next open reads the list again).
  5. **Default meal when the flow opens:** unchanged (today: the clock, `slotByClock`; another day: none).
  6. **Accessibility.** The break is drawn, not an element: web a class on the first B `<li>` (`margin-top` + its
     border-top; no `<li>`, `<hr>` or `role="separator"` of its own), app a `Spacer` + `Hairline` without semantics. It
     takes no focus and is not read. The list stays one list, so the spoken order equals the visual order; every row's
     label is unchanged (`food.recent.add`, the row's "{name}, {line}"). At 200 % (web, 320 CSS px) and AX5 (app) the
     same.
  7. **Words: none.** The break has no label: the picker right above it already names the meal ("Maaltijd:
     Avondeten"), and a label would add a second sentence for one fact. If the design review finds the break unclear
     without a word, that goes back to the architect (a §10 row then).
     **Superseded by the design review (lead, 2026-12-04), 6 and 7 read:** the break carries the label
     `food.search.recentRest` "Andere maaltijden" / "Other meals" (§10): footnote, ink2, weight 500, 12 px/pt above,
     4 px/pt below, no extra line (web: it sits above the first B row's existing border-top; app: below A's last row's
     own Hairline, with no second Hairline — the app's rows already end in a line). It shows when a meal is picked,
     group B has items and the answer carries meals (at least one item with non-empty `slots`, so an older server is
     never labelled). When group A is empty the label sits at the top of the list, so picking a meal always shows its
     effect; when group B is empty there is no label. The label is plain text, read in order, not focusable (web: two
     lists with the text between them, or one list plus the text; the spoken order equals the visual order). The web
     list gets 8 px between the picker and the first row. The picker keeps `food.slot.label` "Maaltijd".
  8. **Tests (behaviour names).** core (`FoodServiceTest`): `recent items carry the meals they were logged in, in day
     order`; `an item's meals count every scanned entry of it, also after the limit-th item`; `the meals change neither
     which items are listed nor their order nor the limit`; `a planned entry gives its meal to its Mealie item and a
     fixed-meal entry gives none`; (`OwnProductEntriesTest`) `an own item's meals come only from entries in the
     product's current unit`. app (`FoodEndToEndTest`): `recent items answer their meals as slots`. Clients (the same
     cases): `the picked meal's items come first in the server's order, the rest after in the server's order`; `no
     picked meal, no slots or one empty group keeps the server's order without a break`; `changing the meal re-sorts
     without a request`; `the plus adds to the picked meal on the item it sits on after a re-sort, and its spinner and
     failure line follow that item`; `the break is not focusable and not read, and the reading order equals the visual
     order`; `an older server without slots shows the list as before`.
- **F30 (architect, 2026-12-05; ADR 0033 §5.3, §5.4, §3.3): a calorie start from body data, manual weigh-ins.**
  1. **Order of `E`:** `E_a`, else `E_g`, else `E_b` (new source **BODY**), else none. `E_b = min(5000, RMR · PAL)` with
     Mifflin-St Jeor `RMR = 10·W + 6.25·height − 5·age + s` (s +5 male, −161 female, −78 "zeg ik liever niet") and PAL
     1.3 / 1.5 / 1.7 (daily life without workouts); it needs `body_profile` (age 18-100) and a weigh-in in the last 30
     days. `E_b` is never used while `E_g` exists.
  2. **S2 floor:** `B` = the Garmin BMR mean, else `RMR` when body data and `W` exist; `floor = max(1200, ceil(B))`.
     Deficit and surplus caps, pace, direction, training adjustment and carb guide are unchanged.
  3. **§3 hand-over:** `E_a`'s clamp uses `E_g`, else `E_b` (±25 %); its smoothing seed is the previous stored `E_a`,
     else `E_g`, else `E_b` (2026-12-25, issue 222; until then none while `E_g` existed, so the first learned value could move
     the day target by up to 25 % at once); a kept `E_a` falls back to `E_g`, else `E_b`.
  4. Manual weigh-ins (ADR 0033 §5.3) count everywhere a weigh-in counts (`W`, the F24 slope and grip); on a date with a
     Garmin weigh-in the Garmin value wins. F25.2's `weighIn: DONE` reads "a weigh-in of that date", either source.
  5. With Weekplan off, today's plan items do not count: the training day (F22) is classified from the Garmin
     activities done today only (`TrainingDay.classify(emptyList(), activities)`), so `t`, tLong and the day class follow
     what was done; the prior-days long spread is unchanged (it reads done activities). (ADR 0033 E21 replaces "t = 0,
     no tLong".)
  6. `food_target_day.source` gains BODY (V47); `GET /api/food` gains `targetNeeds` (`BODY | WEIGHT | null`). §10 gains
     `food.targetRow.BODY`, `target.expenditure.BODY`, `target.learn.BODY`. Property test: ADR 0033 I1 (with the S2
     properties above).
  7. (ADR 0033 E35) The target gains `floorBasis` (`GARMIN | BODY | NONE`: which `B` set the floor, NONE = only the
     1200 kcal minimum). "Zo leert het" shows `target.floorNote` for GARMIN, `target.floorNote.BODY` for BODY,
     `target.floorNote.NONE` for NONE; and `target.learn.weight.manual` instead of `target.learn.weight` while the
     person has no Garmin key (weight is then entered in GarminCoach). §10 gains these three rows.
- **F31 (architect, 2026-12-06; backlog batch 9 U-1, usage analysis `docs/private/2026-12-06-usage-analysis.md` §3
  "Eten" and §5.1; design D95): Eten follows real use.** Measured: most items come by estimate
  (Beschrijven, Foto, coach card), then by the fixed meal (`source=PLANNED` + `fixed_meal_id`); Snel and search are rarely
  used. Read in the code: the add flow's methods are `Gepland · Zoeken ·
  Beschrijven · Snel` (web `AddPanel.tsx:217-222`, app `AddMethod` order `FoodStores.kt:44` and `methods()` `:639`) and,
  until the person picks, it opens on Gepland when the day has an unlogged planned or fixed meal, else on **Zoeken**
  (web `AddPanel.tsx:189`, app `effectiveMethod()` `FoodStores.kt:652-654` and `open()` `:697`). So for most of the day
  the flow opens on the method used least. On the day page an unlogged planned or fixed meal row stands
  AFTER the slot's logged entries (web `FoodView.tsx:391-417`, app `FoodDay.kt:367-388`).
  1. **Order of the methods (both clients):** `Gepland · Beschrijven · Zoeken · Snel` (Gepland only when the day has an
     unlogged planned or fixed meal, as today). The barcode stays in Zoeken's field and the app's scan button (D56). No
     method is removed or renamed.
  2. **Default method until the person picks one** (rewritten in place after the code reviews of d25f2bed and
     565b5759, 2026-12-06):
     (a) **The default:** Gepland when the day has an unlogged planned or fixed meal (unchanged); else **Beschrijven
     unless describing is KNOWN to be unavailable** (the coach known off, or no model known to be linked); else Zoeken.
     **Unknown counts as available**: while the coach reads have not answered, the default is Beschrijven (the app
     already does this: `coachOff()` and `modelUnlinked()` are true only when known; the web's add flow needs a
     three-state read (unknown / available / unavailable) for this rule instead of `useDescribeAvailable()`'s boolean,
     `DescribePane.tsx:29-33`, which keeps serving the "Foto" button and F18's link as it is).
     (b) **Interaction ends the default.** The default is recomputed only until the person interacts with the add flow:
     picks a method, types a character in any field of any pane (search, describe, Snel), adds a photo, taps a "+" or
     "Gegeten", or opens a step (web `chosen === null` and nothing typed; app `!userChose` and nothing typed). Kept input
     (F17.3, F26) and a "Foto" request (F17.4) count as interaction from the start. After interaction a late
     availability answer NEVER changes the method, never unmounts a pane and never clears typed text, on either client.
     (c) **A late answer before interaction** may change the pane once, from Beschrijven to Zoeken when describing turns
     out to be unavailable; focus does not move, nothing is announced. (The reverse flip, Zoeken to Beschrijven, cannot
     happen any more under (a).)
     (d) **A picked method that disappears** (Gepland picked, then no unlogged planned meal remains, e.g. after its
     "Gegeten"): the flow shows the default of (a) computed at that moment, on both clients (app `effectiveMethod()`,
     `FoodStores.kt:652-654`, falls back to it instead of SEARCH; web `AddPanel.tsx:191` already does). The person's
     pick still counts as interaction for (b).
     Tests (both clients, added to F31.5): `while the coach reads are unknown the add flow opens on Beschrijven`; `a late
     "coach off" before any interaction moves Beschrijven to Zoeken once`; `typed text in any pane, a pick or a photo is
     never replaced or cleared by a late availability answer`; `Gepland picked and logged falls back to Beschrijven when
     describing is available and to Zoeken when it is known unavailable`.
  3. **The fixed meal stands first in its slot (both clients, day page only):** an unlogged planned or fixed-meal row is
     drawn as the FIRST row of its slot, under the slot head and its result line, above the logged entries (it was
     last). Nothing else in the slot moves; "Maak dit je vaste …" (F15.7b) stays under the entries. "Ook vandaag" (F20.4)
     is unchanged: it is already the only row of an empty slot. The add flow's Gepland pane is unchanged.
  4. **Not changed:** D91 (four labels wrap 2 + 2 at narrow widths: same four labels, the measured widths hold), F18,
     F20, F29 (Zoeken's recent list and its "+"), the AX5 search hint, the Vandaag Eten row.
  5. **Tests (behaviour names; each fails on today's code).** Both clients: `the add methods read Gepland, Beschrijven,
     Zoeken, Snel`; `without an unlogged planned meal and with describing available the add flow opens on Beschrijven`;
     `with the coach off or no model linked it opens on Zoeken`; `an unlogged planned or fixed meal still opens Gepland`;
     `a picked method, typed text or a photo request is never replaced when the availability arrives`; `an unlogged fixed
     meal row is the first row of its slot, above the logged entries`. Fixture scenarios `usage-eten` and
     `usage-eten-done` (`docs/design/v4/batch9.md`).
- **F32 (architect, 2026-12-06; backlog batch 9 U-1, usage analysis §3 "Items zonder eiwit" 11 of 81 and §5.2; design
  D96): "Laat de coach schatten" for a logged item with unknown macros.** F18's link opens Beschrijven with words filled
  in and makes NEW entries after the confirm (`AddPanel.tsx:224-232`); used on a logged item it would log it twice, so it
  is not reused as is. Reused: the estimate port and its limits (`FoodEstimateService.estimate`,
  `FoodEstimateService.kt:103-125`: coach checks, the daily limit of 30 counting successful estimates (F9), the model
  call `ESTIMATE_FOOD` with its schema and S1 per item), the editor and its PATCH (F12.3), and the words
  `food.search.estimate` and `estimate.working`.
  1. **Which entries.** A counted entry (not GARMIN, not hidden, not invalid) of source `QUICK` or `ESTIMATE` with at
     least one of protein, carbs or fat null. Only these two sources keep their own nutrition on PATCH; OFF, OWN,
     PLANNED and MEALIE recompute it from the product, own product or recipe (`FoodService.patched`,
     `FoodService.kt:155-169`), so filling their entry would be undone at the next edit (their gaps are the product's or
     the fixed meal's, out of scope; the fixed meal's items: F34).
  2. **REST (new, additive).** `POST /api/food/entries/{id}/estimate-macros` body `{"language": "nl"}` → 200:
     ```json
     { "proteinG": 1.6, "carbsG": 17.9, "fatG": 0.0, "alcoholG": 19.8,
       "filled": ["proteinG", "carbsG", "fatG", "alcoholG"] }
     ```
     The four values are the entry's macros after the fill: a field not in `filled` is the entry's own value (possibly
     null); `filled` lists the fields the coach supplied, in the order protein, carbs, fat, alcohol. **Nothing is
     stored.** Errors: 404 `ENTRY_NOT_FOUND` (missing or another user's); 409 `MACROS_KNOWN` (not eligible by 1: wrong
     source, GARMIN, hidden, or nothing unknown); 409 `COACH_DISABLED`, 503 `COACH_UNAVAILABLE`, 429
     `ESTIMATE_DAILY_LIMIT`, 502 `ESTIMATE_FAILED`, 503 `MODEL_BUSY` as `/estimate`; 422 `MACROS_NOT_ESTIMATED` (rule 4
     refused the result); 400 `INVALID_PARAMETER` for a `language` other than `nl` or `en` (no model call, nothing
     counted). Check order: entry, eligibility, language, coach, limit, model, fill. Host/Origin/JSON filter and RLS as
     every food write.
  3. **What goes to the model (§0).** The text `"{name}, {amount} {unit}"` (amount as stored, written as a plain point
     decimal without trailing zeros and never in scientific notation: `330 ml`, `150.5 g`, `2 porties`; unit `g`,
     `ml`, or `portie`/`porties` (nl) / `serving`/`servings` (en)); a QUICK entry always sends `"{name}, 1 portie"` /
     `"{name}, 1 serving"` (its amount is the 1-serving placeholder, F1.4; rule 4 scales to its kcal anyway); plus the
     language. Nothing else: no kcal, no date, no other entry. The call is `FoodEstimateService.estimate(userId, text,
     language)` unchanged (its checks, its 3..500 text rule, the `ESTIMATE_FOOD` purpose, schema and prompt), so the
     daily limit counts it exactly as an `/estimate` (F9: an answered estimate counts, also when rule 4 then refuses the
     fill). An entry whose name is empty or blank after trimming, QUICK or ESTIMATE, is not eligible (409
     `MACROS_KNOWN`; the client never shows the link).
  4. **The fill (one core function `MacroFill.fill(entry, estimate)`, pure; property-tested).** Let K = the entry's
     kcal, the energy factors 4 (protein, carbs), 9 (fat), 7 (alcohol) of S1. The estimate counts only when it has at
     least one item and dropped none. Protein, carbs and fat are known in it when every item knows them, their value the
     sum over the items. Alcohol is read as S1 reads it (`NutritionValidator.kt:128`: a null alcohol carries no energy):
     the sum over the items with a null item counting 0 (as built, `MacroFill.kt:74`). The targets T = the entry's null protein, carbs, fat that the estimate knows, plus alcohol when the entry's is null
     and the estimate's is above 0. T empty → refused. Ek = the energy of the entry's known fields; Ef = the energy of T's
     estimated values.
     - If after the fill protein, carbs and fat are all known (S1's balance applies): R = K − Ek; Ef = 0 → T is filled
       with its zeros only when |R| ≤ max(20, 0.15·K), else refused; else s = R / Ef must lie in [0.5, 2] (else refused)
       and each T value becomes round1(value · s). The known kcal stays the truth; the coach supplies only the split.
     - Otherwise (a macro stays unknown): T is filled with the estimated values, round1, only when Ek + Ef ≤ K +
       max(20, 0.15·K), else refused.
     - A result that S1 (`NutritionValidator.check`, origin ENTERED) would reject is refused. Refused → 422
       `MACROS_NOT_ESTIMATED`.
     Property test (independent oracle): for any eligible entry and estimate, the result is refused or (a) kcal, name,
     amount, unit, portion and every known field are unchanged; (b) only null fields are set; (c) the filled entry
     passes S1 as ENTERED; (d) with all three macros known its energy is within S1's tolerance of K.
  5. **Clients (both, D96).** In the editor of an eligible entry (web `EntryEditor`, `Entries.tsx:107`; app
     `EntryEditorContent`, `EntryEditor.kt:90`, form `EditForm`, `FoodForms.kt:604`), when describing is available (as
     F18), a quiet link `food.search.estimate` under the macro fields. A tap sends the POST (the link shows
     `estimate.working` and is not tappable meanwhile; the fields stay editable); on 200 the fields named in `filled` get
     their values, the other fields keep what the person has in them, and the line `food.entry.estimated` appears under
     the fields (polite live region); the link is gone for this editor session. The person saves with the editor's
     existing Opslaan (PATCH, F12.3: kcal and all macros together, S1).
     **Errors** (rewritten in place after the code reviews of d25f2bed and 565b5759, 2026-12-06; the same on both
     clients). An error never changes a field or typed text; its words stand in the editor's error line (polite) and go
     with the next tap of the link or any successful answer.
     (a) **Retry: the link stays**, words `food.entry.estimateFailed`: `ESTIMATE_FAILED`, a network error, a timeout, a
     5xx without one of the codes below, and any code not named in (a)-(e) (a newer or older server). Never
     `error.ESTIMATE_FAILED` ("beschrijf het anders" cannot be done in the editor).
     (b) **Retry: the link stays**, words `error.MODEL_BUSY` (ADR 0021 §10, as Beschrijven shows it,
     `DescribePane.tsx:200`): `MODEL_BUSY`.
     (c) **No retry: the link goes**, words its own row: `MACROS_KNOWN`, `MACROS_NOT_ESTIMATED`, `COACH_DISABLED`,
     `COACH_UNAVAILABLE`, `ESTIMATE_DAILY_LIMIT` (`error.<code>`).
     (d) **`ENTRY_NOT_FOUND` (404 with that code): the editor's existing "gone" path**, as for a PATCH of a vanished
     entry: the editor closes, the day page says `error.ENTRY_NOT_FOUND` in the slot and reads the day again (web
     `onGone`, `FoodView.tsx:405-409`: right as built; app `EditForm`'s `gone` → `onGone`, `FoodForms.kt:127-129`,
     `:609-618`, instead of an error row in the open editor). Typed values go with the entry.
     (e) **A 404 without a `code`** (an older server without the route): the link goes silently, no words.
     Tests (both clients, added to F32.7): one per group (a)-(e), each asserting whether the link stays, which words
     show, and that the fields are unchanged; for (a) a network failure and an unknown code; for (d) that the editor
     closes and the day is read again.
  5a. **Build gate (counts only, owner's consent).** The usage analysis counted 11 entries without protein but not their
     source. Before F32 is built the lead reads `SELECT source, count(*) FROM food_entry WHERE user_id = 1 AND protein_g IS
     NULL AND NOT hidden GROUP BY 1` read-only on the server (the analysis's own procedure). If QUICK + ESTIMATE are at
     least half of them, build F32 as ruled; else stop and report (the gaps then sit in products or the fixed meal, and
     the owner decides; `docs/design/v4/batch9.md` Owner question Q2).
  6. **What it may overwrite, and undo.** Only fields that are empty in the entry; never kcal, name, amount, unit,
     portion, slot or a known macro; in the editor only the fields named in `filled`, and only while the person has not
     typed in them since the editor opened (a typed value wins and stays). Before Opslaan, Annuleren drops everything
     (nothing was stored). After Opslaan the item is an ordinary edited entry: the editor opens it again, and an emptied
     macro is unknown again (F12.3). No separate undo, and no record that the coach filled it (the ESTIMATE note
     "schatting" stays as it was; a QUICK entry keeps no note).
  7. **Tests (behaviour names; each fails on today's code).** core `MacroFillTest`: the property test of rule 4;
     `a beer of 215 kcal with protein, carbs and alcohol from the coach is split to fit 215`; `an estimate that explains
     less than half or more than twice the known kcal is refused`; `a partial fill never exceeds the kcal`; `a known macro
     is never changed`. core `FoodMacroEstimateTest` (fakes): `only QUICK and ESTIMATE entries with an unknown macro are
     eligible`; `the model gets only the name and amount, and one serving for QUICK`; `an answered estimate counts
     toward the daily limit also when the fill is refused, a failed model call does not`; `nothing is stored`. app `FoodEndToEndTest`: `estimate-macros answers the fill
     and stores nothing`, `another user's entry is 404`, the error codes of rule 2. Clients (same cases): `the link shows
     only for an eligible entry with describing available`; `a tap fills only the empty fields named in filled and shows
     the estimated line`; `a field typed in before the answer keeps the typed value`; `Annuleren after a fill leaves the
     entry unchanged`; `an error keeps the fields and shows its words`. Fixture scenario `usage-eten` holds an eligible
     QUICK and an eligible ESTIMATE entry with protein null.
  8. **B-food review gaps (2026-12-06, `reviewer-a8e053b33e9a91af3`), ruled in place above:** alcohol of a several-item
     estimate (rule 4), 400 `INVALID_PARAMETER` for the language and its place in the check order (rule 2), a blank
     ESTIMATE name (rule 3), the amount format sent to the model (rule 3). Tests (core): `a several-item estimate sums
     alcohol with a missing item as none`; `a language other than nl or en is 400 after the eligibility check and makes
     no model call`; `an ESTIMATE entry with a blank name is not eligible`; `the model text writes 330 ml, 150.5 g and 2
     porties` (no trailing zero, no exponent, also for 0.0001 g and 2500 g).
- **F33 (architect, 2026-12-06; backlog batch 9, web design review of d25f2bed `ui-ux-designer-a28e9f5a8cf018501` and the
  app code review of 565b5759; lead decisions).** Each item names both clients (class rule, delegation.md).
  1. **Focus around "Laat de coach schatten" (must-fix 1; amends F32.5 and D96).** Measured on the web: focus drops to
     `body` while busy (the button is `disabled`, `Entries.tsx:233` at d25f2bed) and again after the fill (the button
     unmounts, `fillLink === "gone"`, `:194`, `:231`): WCAG 2.4.3. Both clients:
     (a) **Busy:** the link stays mounted and focused; web `aria-disabled="true"` instead of `disabled`, the click ignored
     while busy (the repo's pattern, `JournalPrompts.tsx:123`, `JournalView.tsx:192`), its text `estimate.working`
     inside a polite live region so a screen reader hears it; app the `Verb` (`EntryEditor.kt:229` at 565b5759) keeps
     its node and accessibility focus while busy (no `enabled = false` that drops it; the tap is ignored instead), its
     label `estimate.working` announced politely (`liveRegion`).
     (b) **Success:** focus moves to the first field named in `filled` (protein, carbs, fat, alcohol in that order),
     which is what `food.entry.estimated` asks the person to check; web `.focus()` on that input, app a `FocusRequester`
     on that `FoodInput` (keyboard and VoiceOver focus). The `food.entry.estimated` line is still announced (polite).
     (c) **Error that keeps the link** (F32.5 (a), (b)): focus stays on the link; the error line is announced (polite).
     (d) **Error that removes the link** (F32.5 (c), (e) with words): focus moves to the editor's error line, made
     focusable for this (web `tabIndex={-1}` and `.focus()`, as the add flow's result line, `AddPanel.tsx:272`; app a
     focusable `Text` with a `FocusRequester`). F32.5 (e) without words and (d) `ENTRY_NOT_FOUND` follow their own path
     (the editor's existing gone handling sets focus as today).
     Tests (both clients): `the link keeps focus while busy and the busy text is announced`; `after a fill focus is on
     the first filled field`; `after an error that keeps the link focus stays on it`; `after an error that removes the
     link focus is on the error line`.
  2. **The cold-load switch (should-fix 2)** is covered by F31.2 (a)-(c): unknown counts as available, so the first frame
     is Beschrijven; only a "known unavailable" answer before any interaction moves it once to Zoeken, and a pane the
     person used is never replaced. No further ruling (no reserved-height placeholder).
  3. **`/food` overflows at 320 (should-fix 3; pre-existing since 6b98c8aa).** `nb()` (`frontend/lib/food.ts:22`) turns
     " · " into NBSP + "· ", and `FoodView.tsx:451-452` (d25f2bed) then splits the day's macro line on " · ", which no
     longer occurs, so the whole line becomes one no-wrap `fd-nw` span (314 px). Web: split after each NBSP + "·" (the
     dot stays at the end of the part before it, as `nb()` intends), each part one `fd-nw` span, parts joined by one
     ordinary space; the visible text and its spoken form are unchanged. It is the only `.split(" · ")` in
     `frontend/components`, `lib` and `app` (grep, 2026-12-06). Test: `the day's macro line renders one span per part
     and no span holds a separator in its middle`; screenshot `/food` `usage-eten` at 320 exits 0. App: **not
     affected**: the day's macro line is one `Text` that the layout wraps at its ordinary spaces (`DayMacros`,
     `FoodDay.kt:298-306`; `FoodText.macroLine`, `FoodText.kt:444-451`), and nothing splits it (a "·" starting a
     wrapped line there is the deferred S3 class, `docs/next-levels.md`).
  4. **"Maak dit je vaste ontbijt" next to an unlogged fixed meal (should-fix 4).** F15.9 hid makeFromSlot only under a
     slot with a logged fixed-meal entry; with the owner's fixed breakfast unlogged under a logged coffee (D95 now puts
     the fixed row first) one tap would replace the real fixed breakfast by "Koffie met melk" on every weekday, with no
     confirm (`withFixedMeal`). Smallest safe form: **hide it** also while the slot shows an unlogged fixed meal of that
     day (rewritten in place in F15.9). Not chosen: the overlap confirm (a second step for a tap that is almost never
     meant). Web: `MakeFixed` (`MakeFixed.tsx:20`) also returns null when the slot's `planned` rows hold a `fixedMealId`
     (`FoodView.tsx:420` at d25f2bed passes `g.planned`). App: `FixedMealText.makeable` (`FixedMealText.kt:60-64`)
     takes the slot's planned rows too and returns null in the same case (`FixedMealAction`, `FoodDay.kt:513-517` at
     565b5759). Tests (both clients): `make-this-fixed is hidden while the slot shows an unlogged fixed meal`; `it shows
     again for a slot with entries and no fixed meal`. Fixture `usage-eten` shows it hidden in Ontbijt.
  5. **Web CSS nits 5 and 6, this batch.** (a) `food.css`: `.ui-shell .wk-textbtn.fa-verb { padding: 0; }` (equal
     specificity with week.css's `.ui-shell .wk-textbtn` let week.css win, contrary to the comment at `food.css:203`); it
     touches every `.fa-verb` link, so every food route is shot again. (b) `.fd-editor .fa-foot2:empty { margin-top:
     calc(-1 * var(--sp-3)); }` (the empty status line added a second grid gap). App: **not affected** (Compose spacing,
     no shared CSS; the app review raised neither).
  6. **Deferred** (`docs/next-levels.md`): nit 7 (the Beschrijven pane at 1440: "Foto" as a lone heading, the label
     indent, 1120 px wide controls; pre-existing); nit 8 (on Vandaag the note's feel question and the "Even checken"
     body-spot card both ask to answer in the coach): not trivially ruled, because it is two features' priority on one
     screen; to judge with the 14-day feel count (Q6).
- **F34 (architect, 2026-12-07; backlog batch 10, owner Q2 (a) of `docs/design/v4/batch9.md`, chosen 2026-12-06 and again
  2026-12-07; brief `docs/design/v4/batch10.md`): "Laat de coach schatten" for an item of a fixed meal.** Of the owner's
  11 items with protein null, 6 are PLANNED lines logged from the fixed meal (batch9.md owner answers). Read in the code:
  logging a fixed meal copies each item into its own PLANNED entry (`fixedEntries`, `FoodService.kt:237-247`, F21.1); a
  PATCH of such an entry recomputes from the entry's OWN per-unit values (`recomputedRecipe`, `FoodService.kt:341-356`;
  `perServingOf`, `:427-431`), so macros a client sends are ignored, and a later change of the meal never reaches an
  entry already logged. The gap therefore sits in the meal's item: `FixedMeal.items: List<EstimatedItem>`
  (`FixedMeals.kt:16-48`), stored in `coach_profile.fixed_meals` and saved only through the profile PUT
  (`CoachProfileController.kt:186-190`, `:256-270`). The fixed-meal editor (F28.7; web `FixedMealEditor`,
  `FixedMealsGroup.tsx:25-156`; app `FixedMealForm`, `SettingsForms.kt:688-751`, and `FixedItemsSection`,
  `FixedMealPages.kt:145-197`) edits name, slot, days, each item's amount (scaling its values) and removes items; it has
  no macro fields, and its items have no id.
  1. **Which items.** An item of a fixed meal, as the editor holds it, with a name that is not blank after trimming, a kcal,
     and at least one of protein, carbs or fat null. Alcohol as F32.4: a null alcohol never makes an item eligible; it is
     filled only when the item's is null and the estimate's is above 0. An item has no source, hidden or invalid flag, so
     only these nutrition conditions apply.
  2. **REST (new, additive, stateless).** `POST /api/food/estimate-macros`, body:
     ```json
     { "language": "nl",
       "item": { "name": "Banaan", "amount": 1, "unit": "serving", "kcal": 105,
                 "proteinG": null, "carbsG": null, "fatG": null, "alcoholG": null } }
     ```
     → 200 with F32.2's shape and meaning, for the item: `{"proteinG": 1.2, "carbsG": 24.3, "fatG": 0.4, "alcoholG": null,
     "filled": ["proteinG", "carbsG", "fatG"]}`. **Nothing is stored**, and nothing of the person is read but what
     `/estimate` reads (coach profile `enabled`, the connection, the daily counter). Absent macro keys = null; `unit` is
     `g | ml | serving`. Errors: 400 `INVALID_PARAMETER` (`item` absent or null); 400 `INVALID_FORMAT` (body not JSON,
     or `item` or one of its fields of the wrong JSON type; the shared handler; B-food review 2026-12-07); 400
     `INVALID_NUTRITION` with `field` (`amount` or `unit` absent, or an unknown unit → `amount` as F3; `kcal` absent →
     `kcal`; these come before S1, so an absent kcal wins over S1's amount rule; then S1 origin ENTERED on the item, its
     field); 409 `MACROS_KNOWN` (not eligible by 1; a name that is absent, null or blank after trimming is not eligible); 400 `INVALID_PARAMETER` (a `language` other than `nl` or
     `en`); 409 `COACH_DISABLED`, 503 `COACH_UNAVAILABLE`, 429 `ESTIMATE_DAILY_LIMIT`, 502 `ESTIMATE_FAILED`, 503
     `MODEL_BUSY` as `/estimate`; 422 `MACROS_NOT_ESTIMATED`. Check order: body shape, S1, eligibility, language, coach,
     connection, limit, model, fill (F32.2's order with "the item is valid" in the place of "the entry exists"). No new
     code: `ApiExceptionHandler` already maps every one (`:204-230`, `:302`). Host/Origin/JSON filter as every `/api` write.
     **Why stateless and not "meal id + item index":** the items have no id and an index shifts when the editor removes
     an item before Opslaan; the editor's amount may be unsaved (F28.7b scales the values), so a stored-item route would
     estimate a different item than the one on screen and would need a "meal gone or changed" path (the fresh-GET rule
     of F15.9 exists for exactly that). The stateless route estimates what the person sees and is about to save; the
     save itself is the existing profile PUT, where S1 checks every item again (F15.2), so the server trusts nothing of
     the answer. It adds no reach: the model gets the text the person could type into Beschrijven, under the same opt-in,
     model and daily limit. It sits under `/api/food` next to `/estimate` (a food estimate that knows no meal), not under
     `/api/coach/profile` (which would suggest it reads or writes the profile).
  3. **Core (pure; F32.4 unchanged).** `MacroFill` takes the neutral input it needs: `NutritionCandidate`, S1's input for
     "one entry or estimate item" (`NutritionValidator.kt:6-19`). New `eligible(item: NutritionCandidate)` (rule 1),
     `describe(item: NutritionCandidate, language)` (rule 4) and `fill(item: NutritionCandidate, estimate)` (F32.4
     verbatim). The entry functions keep their signatures and delegate: `eligible(entry)` = F32.1's source, hidden and
     invalid checks AND `eligible` of the entry's nutrition; `describe(entry)` = one serving for QUICK (F32.3), else
     `describe` of the nutrition; `fill(entry, estimate)` = null unless `eligible(entry)`, else `fill` of the nutrition.
     No overload on `FixedMeal` (`core/food` does not import `core/planner`; `FixedMeals.kt` imports food, not the
     reverse). `FoodMacroEstimate` gains `estimateItem(userId, item: NutritionCandidate, language): MacroFilled`: S1
     ENTERED (`InvalidNutritionException(field)`), eligibility (`MACROS_KNOWN`), then
     `FoodEstimateService.estimate(userId, MacroFill.describe(item, language), language)` unchanged (language, coach,
     connection, limit, model; F9 counting: an answered estimate counts, also when the fill is then refused), then
     `MacroFill.fill` (`MACROS_NOT_ESTIMATED`).
  4. **What goes to the model (§0, amended in place).** The item's `"{name}, {amount} {unit}"` in F32.3's format, with
     the amount as sent (also in servings: `Havermout, 60 g`, `Banaan, 1 portie`, `Banaan, 2 porties` / `1 serving`,
     `2 servings`; QUICK's one-serving rule does not apply), plus the language. Never the kcal, a macro, alcohol, the
     meal's name, its other items, slot or days.
  5. **Entries already logged (the owner's 6 gaps).** Saving the meal changes the meal only. Entries logged from it,
     today or before, keep the values copied when they were logged (F21.1; F15.9 "the past is never rewritten"; as F28.4
     "an entry keeps its copy"), and F32 cannot fill them (F32.1, the PATCH ignores their macros, see above). The next log
     of the meal carries the filled macros. So the owner's 6 existing gaps stay: owner question Q1 in batch10.md
     (recommendation: leave them; a day's macros drive no target, `E` and the adaptive estimate read kcal only (§3), and
     the coach context carries today's protein only (§5)).
  6. **Clients (both; the fixed-meal editor of F28.7).**
     a. **Marker.** At the end of the line of each item with an unknown protein, carbs or fat (design sign-off
     2026-12-07, as the day page's F19.2: joined to the item's line with " · " and a no-break space before the dot, so a
     wrapped line never starts with "·"; app at AX sizes one part per line; never on its own line, where the lower-case
     words read as a stray fragment): `food.entry.note.kcalOnly` when all
     three are unknown, else `food.entry.note.unknown` with the missing macros, composed as the day page composes an
     entry's (web `entryMacroNote` / `missingMacros`, `frontend/lib/food.ts:283-303`; app `FoodText.macroNote`,
     `FoodText.kt:208-215`), as an item variant of each with the same words and joins. It shows whatever the coach's
     state: the preview leaves unknown parts out (F28.7a), so without it nothing says what is missing.
     b. **Link.** Under the item's line, the quiet link `food.search.estimate` (F32's `fa-verb` / `Verb` style; web: its
     own rules in `coach-settings.css`, since Settings never loads `food.css`: `--tap-min` height, no padding, `--fs-sub`,
     `justify-self: start`, the status/error line in the `--ink2` foot style). Order inside an item: name; amount and
     line with the marker; amount error; the link; the estimated or error line; `food.fixedItems.remove` last, `--sp-1`
     apart (design sign-off 2026-12-07). Shown when
     the item is eligible (1), describing is known to be available (as F18: coach on and a model linked; hidden while
     unknown; web `useDescribeAvailable`, `DescribePane.tsx:29-33`; app a probe built from `CoachStore.profile` and
     `CoachStore.connection`, `CoachStore.kt:49-51`, like `DescribeProbe`, `FoodForms.kt:612`), the item's amount passes
     the local check (F28.7b), and the meal is not being saved. Spoken name `{name}, {link}` and, busy, `{name},
     {estimate.working}` (", " as the amount field's label, `FixedMealsGroup.tsx:102`, `FixedMealPages.kt:172`).
     c. **Tap.** POST with the item as it reads now and as Opslaan would send it: the typed amount, kcal and macros scaled
     and rounded to 0.1 (web `roundItem(scaleItem(…))`, app `FixedMealItems.scaled`), an untouched item as opened.
     One request per editor at a time: while it runs every link of the editor ignores taps (web `aria-disabled`, app the
     tap ignored) and stays mounted and focusable (F33.1a); the busy link reads `estimate.working` (polite). Amounts,
     remove, name, slot, days, Opslaan and Annuleren stay usable.
     d. **Answer 200.** The fields named in `filled` are set on the item as it was sent; that item becomes the item's base
     for the F28.7b scaling, so a later amount change scales the filled values too; a field not in `filled` keeps its
     value. The item's line and `food.fixedItems.total` update; `food.entry.estimated` shows under the item; the link
     goes for this item in this editor session, and the marker goes or names what is still unknown. There are no macro
     fields, so F32.6's "a typed value wins" has no case here. The item counts as changed (web: sent through
     `roundItem`; app: `itemsDirty`), so Opslaan saves it with the profile PUT after a fresh GET (F15.9, F28.7d; S1
     ENTERED as ever); Annuleren drops it (nothing was stored). An answer that arrives after the item was removed, after
     Opslaan or Annuleren, or after the editor closed is dropped.
     e. **Focus (F33.1 adapted).** Busy: the link keeps focus. Success: focus moves to that item's `food.entry.estimated`
     line (web `tabIndex={-1}` and `.focus()`; app a focusable `Text` with a `FocusRequester`), which focus reads (not
     also a live region). An error that keeps the link: focus stays on it, the error line is polite. An error that removes
     the link: focus moves to that item's error line (focusable as above). A silent removal (f (e), or a 200 whose
     `filled` is empty): focus moves to that item's amount field (web review 2026-12-07, so focus never drops to the
     page). A request for an item removed meanwhile keeps the editor busy until its answer or timeout, then is dropped.
     f. **Errors (F32.5 adapted; per item, under its link).** An error never changes an amount or a value; its line goes
     with the next tap of that link or a success. (a) Retry, link stays, `food.entry.estimateFailed`: `ESTIMATE_FAILED`,
     `INVALID_PARAMETER`, a network error, a timeout, a 5xx without a code below, any code not named here. (b) Retry,
     link stays, `error.MODEL_BUSY`: `MODEL_BUSY`. (c) No retry, link goes, `error.<code>`: `MACROS_KNOWN`,
     `COACH_DISABLED`, `COACH_UNAVAILABLE`, `ESTIMATE_DAILY_LIMIT`. (c2) No retry, link goes,
     `food.fixedItems.notEstimated`: `MACROS_NOT_ESTIMATED` (`error.MACROS_NOT_ESTIMATED` says to fill it in yourself,
     which this editor cannot). (d) replaces F32.5 (d) (no entry can be gone): 400 `INVALID_NUTRITION` (the server's
     S1 disagrees with the local check): link goes, `error.INVALID_NUTRITION`. A meal removed meanwhile in another client
     shows at Opslaan as today. (e) 404 without a `code` (an older server): the link goes silently; the marker stays.
  7. **Words.** One new §10 row, `food.fixedItems.notEstimated`. Reused: `food.entry.note.kcalOnly`,
     `food.entry.note.unknown` (+ `food.macro.*`, `estimate.namesAnd`), `food.search.estimate`, `estimate.working`,
     `food.entry.estimated`, `food.entry.estimateFailed`, `error.MODEL_BUSY` (ADR 0021 §10), `error.MACROS_KNOWN`,
     `error.COACH_DISABLED`, `error.COACH_UNAVAILABLE`, `error.ESTIMATE_DAILY_LIMIT`, `error.INVALID_NUTRITION`. Designer
     sign-off before the clients start: G1 the new row; G2 the marker and the link in the editor, with the spoken
     `{name}, …` composition; G3 `error.ESTIMATE_DAILY_LIMIT`'s tail "snel invoeren werkt wel" in Settings
     (recommended: reuse, it stays true). **Signed off 2026-12-07** (`ui-ux-designer`): G1 and G3 as worded; G2's words
     and spoken names as worded, its placement as amended in 6a and 6b.
  8. **Privacy (§0; delegation.md model-facing names).** New REST names: `item` and, inside it, `name`, `amount`,
     `unit`, `kcal`, `proteinG`, `carbsG`, `fatG`, `alcoholG` (the names `FixedMealItemBody` already uses,
     `CoachProfileController.kt:51-61`). None is model-facing (the model gets only rule 4's text; no context key, tool
     parameter or prompt field changes), and none is in the forbidden lists (grep 2026-12-07:
     `HubToolsTest.PRIVACY_FORBIDDEN`, `HubToolsTest.kt:43-47`; `DataMinimisationEndToEndTest` `forbidden`, `:325-330`;
     `BodyDataPrivacyEndToEndTest` `fields`, `:137`; `alcoholG` is not `alcohol_g`).
  9. **Isolation.** The route stores nothing and reads only the caller's own coach profile, connection and counter, as
     `/estimate`: `CrossUserIsolationTest`'s `ALLOW_LIST` gains `"POST /api/food/estimate-macros"` with that reason, next
     to the `/estimate` row (`CrossUserIsolationTest.kt:1560`); the per-user model and counter stay covered by
     `FoodEstimateEndToEndTest`.
  10. **Tests (behaviour names; each fails on today's code).** core `MacroFillTest`: `an item with a name, a kcal and an
     unknown protein, carbs or fat is eligible, alcohol alone is not`; `an item fill equals the fill of an ESTIMATE entry
     with the same nutrition` (property test, ≥ 1000 cases, F32.4's independent oracle (a)-(d) over items); `the model
     text of an item writes its own amount` (`Havermout, 60 g`, `Banaan, 1 portie`, `Banaan, 2 servings`); every F32
     test unchanged and green. core `FoodMacroEstimateTest`: `an item that fails S1 is refused with its field and makes
     no model call`; `an item with every macro known or a blank name is MACROS_KNOWN and makes no model call`; `the model
     gets only the item's name and amount`; `an answered item estimate counts toward the daily limit also when the fill
     is refused, a failed model call does not`; `an item estimate stores nothing`. app `FoodEstimateEndToEndTest`:
     `estimate-macros for an item answers the fill and stores nothing` (`coach_profile.fixed_meals` and `food_entry`
     unchanged); `an item estimate sends the model only its name and amount` (exactly `Banaan, 1 portie`; no `105`);
     the codes of rule 2 (400 with `field`, 400 `INVALID_PARAMETER`, 409 `MACROS_KNOWN`, 409 `COACH_DISABLED`, 422).
     `CrossUserIsolationTest`: the coverage guard green with the allow-list row. Clients (the same cases): `the marker
     and the link show for an item with an unknown macro when describing is available`; `no link while describing is
     unknown or unavailable or the amount is invalid, the marker stays`; `a tap sends the item as it reads now, scaled
     and rounded`; `a fill sets only the filled fields and updates the line, the total and the estimated line`; `a filled
     item scales with a later amount change`; `Opslaan sends the filled item in the profile PUT and Annuleren sends
     nothing`; `an answer after the item was removed or the editor closed is dropped`; `one request at a time`; one per
     error group (a), (b), (c), (c2), (d), (e) (link stays or goes, the words, values unchanged); the four focus cases of
     6e. Fixtures: web `tools/fixtures/fixed-meal-gap` and `fixed-meal-gap-refused`, app `fixed-meals-profile-gap.json`
     and `adr22-item-macro-estimate.json` (batch10.md).
- **F35 (lead, 2026-12-13; owner report from the app's Eten page, a planned breakfast that was not eaten: "Ik kan niet zeggen:
  Niet gegeten of wegswipen"): a planned or fixed meal can be marked "Niet gegeten" for one day, and put back.** Today an
  unlogged plan meal (F1) or fixed meal (F15.4) stays as a `Gepland` row with `Gegeten` until it is logged; a meal that
  was not eaten can never leave the day.
  1. **Meaning.** A skip is per user, per date, per meal (a plan meal by `plannedMealId`, a fixed meal by
     `fixedMealId`). It changes no entry, no total, no target and no plan: it only says "this meal was not eaten that
     day". A logged meal is never skipped: `skipped` is true only while `logged` is false (logging a skipped meal from
     the add flow wins; the stored skip stays and is ignored). A plan that is replaced gives new `plannedMealId`s, so
     its old skips no longer match (nothing to clean up). Any date may be skipped (today, the past, and ahead, e.g. a
     dinner out tomorrow).
  2. **Schema (new Flyway file).** `food_meal_skip (user_id bigint NOT NULL -> app_user ON DELETE CASCADE, calendar_date
     date NOT NULL, planned_meal_id bigint NULL, fixed_meal_id text NULL, created_at timestamptz NOT NULL, CHECK
     (num_nonnulls(planned_meal_id, fixed_meal_id) = 1))`, unique `(user_id, calendar_date, planned_meal_id)` and
     `(user_id, calendar_date, fixed_meal_id)` (partial, where the id is not null), the `user_isolation` RLS policy and
     grants as V21. No foreign key to the plan meal (a replaced plan leaves harmless rows; the user cascade removes all).
  3. **REST.** `PUT /api/food/days/{date}/skips`, body `{ "plannedMealId": 40, "skipped": true }` or `{ "fixedMealId":
     "…", "skipped": false }` → 204, idempotent (skip twice = one row; put back without a skip = 204). 400
     `INVALID_PARAMETER`: neither or both ids, or `skipped` absent or null; 400 `INVALID_DATE`: an unparsable date
     (as `/copy`); 404 `MEAL_NOT_FOUND` (new code, `ApiExceptionHandler`): the meal is not among that date's
     `plannedMeals` for this user (another user's id gets the same 404). Host/Origin/JSON filter as every `/api` write.
     `GET /api/food` `plannedMeals[]` gains `"skipped": false|true` (always present). Core: `FoodService.day` reads the
     skips of the date through a repository port method; a new `setSkipped(userId, date, ref, skipped)` checks the meal
     against `day(...).plannedMeals` and writes or deletes the row.
  4. **Coach.** `CoachReads` leaves skipped meals out of `plannedMeals` (the coach does not ask about a meal the person
     said they did not eat). No model-facing name changes, no new key.
  5. **Clients (both). Day page (web `FoodView`, app `FoodDay` + `PlannedMealRow`).**
     a. An unlogged, unskipped planned row gets a quiet `food.planned.skip` link (the `Verb` / `fa-verb` style) on its
        own line under the row's second line, left-aligned; spoken `{food.planned.skip}: {recipeName}` (as `Gegeten`'s).
        Day page only: the add flow's `Gepland` pane (`pane = true`, web `variant="pane"`) gets neither the link nor the
        swipe. On the web the link sits inside `fd-planned-text`, under `fd-planned-line`, so the capsule column does not
        move. The link has a 44 pt / 44 px minimum height.
        `Gegeten` stays the row's one capsule. App only: swiping the row from trailing to leading edge (end-to-start)
        skips it too (Compose `SwipeToDismissBox`, end-to-start only, `enableDismissFromStartToEnd = false`; the
        background shows only while dragging: `surface2`, with `food.planned.skip` in the `Verb` style (ink, weight 600)
        at the trailing edge, no icon and no red, because nothing is deleted. The swipe triggers at about 40 % of the
        row's width. `confirmValueChange` starts the PUT and returns false, so the row snaps back and shows its busy
        state; it never leaves an empty background while the request runs. The swipe is off while the row is busy. It
        starts at the trailing edge, so it never competes with the shell's leading-edge back swipe.) The link stays the
        accessible path (no custom accessibility action duplicating it); no swipe on the web.
     b. A skipped meal shows in its slot, in the place of its planned row (F31.3's first-row position), as one quiet
        line: the term `food.planned.skipped` (where `today.planned` stood, same style), the recipe name in `ink2`, and a
        quiet `food.planned.unskip` link (the `Verb` / `fa-verb` style, 44 pt minimum) at the trailing edge, in the column
        where `Gegeten` stood, vertically centred like the capsule; a recipe name of several lines wraps in its own
        column (`BreakText`) and never runs under the link. The text part is spoken as one element,
        `{food.planned.skipped}: {recipeName}`; the link `{food.planned.unskip}: {recipeName}`. No kcal line, no capsule;
        the slot's kcal header is unchanged. At accessibility sizes the link goes under the text, left-aligned (as
        `Gegeten` does). In a slot that holds only skipped meals the copy row (F20.4) comes under the skipped line(s)
        (cleanup 1, 2026-12-14).
     c. Tap or swipe: PUT, the row's busy state as `Gegeten`'s (the link ignores taps while busy), then the day is read
        again. A failure keeps the row and shows `food.saveFailed · food.saveRetry` under it (the `Gegeten` failure
        line; retry repeats the same PUT). A plan meal with neither `plannedMealId` nor `fixedMealId` (malformed) sends no
        PUT; its row shows that failure line (cleanup 1, 2026-12-14). 404 `MEAL_NOT_FOUND` (the plan changed meanwhile): re-read the day, no line.
        Focus after a skip moves to the skipped line's `Terugzetten`; after a put-back to the planned row's `Gegeten`.
        A failed skip or put-back leaves focus on the control that was tapped; the failure line is polite (app as
        `Gegeten`'s; web `role="status"`, while the web `Gegeten` line stays `role="alert"`, unchanged). On pending rows
        the `Gegeten` capsule keeps its trailing column and is centred against the row's lines, link included. On a 404 re-read, where the row may be gone, focus goes to the slot's heading. A swipe moves
        accessibility focus only if it was already inside the row.
     d. Everywhere a client asks "is there a pending planned meal in this slot or now" (Vandaag's current planned meal,
        app `TodayParts` and web Today; F20's "a not-logged planned meal wins over the copy row"; F15.7 makeFromSlot), a
        skipped meal counts as not pending. The add flow's `Gepland` method still lists skipped meals (its list is
        "not logged"), so a skipped meal can still be logged from there; Vandaag gets no skip action.
  6. **Words.** Three new §10 rows: `food.planned.skip`, `food.planned.skipped`, `food.planned.unskip`. Reused:
     `today.planned`, `food.planned.eat`, `food.saveFailed`, `food.saveRetry`. **Signed off 2026-12-13** (`ui-ux-designer`):
     G1 the words as worded (food only: never "overgeslagen", which is the workout track's word); G2-G4 placement,
     swipe and focus as amended in 5a-5c.
  7. **Tests (behaviour names).** core `FoodServiceTest`: `a skipped plan meal reads skipped and not logged`; `a logged
     meal never reads skipped`; `skipping a meal that is not on that day is MEAL_NOT_FOUND`; `put back removes the
     skip`; `skipping twice keeps one skip`; `a skipped fixed meal reads skipped`. `CoachReads`: `skipped meals are left
     out of the coach's planned meals`. app: `FoodEndToEndTest` (or the food day e2e) PUT skip → GET shows
     `skipped: true`, PUT false → `skipped: false`; 400s and 404 as rule 3; `CrossUserIsolationTest` covers the new
     route and table (another user's meal id → 404, no row). Clients: `Niet gegeten sends the skip PUT and the day
     re-reads`; `a skipped meal shows Niet gegeten with Terugzetten and no Gegeten`; `Terugzetten sends skipped false`;
     `a failed skip keeps the row and says so`; `a skipped meal is not Vandaag's current planned meal`; `the add flow's
     Gepland still lists a skipped meal`; app: `a swipe end-to-start skips the meal`. Fixtures: the day fixtures gain
     `skipped` (false; one fixture with a skipped meal).
- **F36 (lead, 2026-12-16; GitHub issue 10: "bepaalde ontbijten, avondeten, recepten kunnen herhalen en ergens
  opslaan"; owner agreed the shape the same day): "Mijn maaltijden", a meal you save once and log again on any day.**
  "Ook vandaag" (F20) copies an earlier day without a name, a fixed meal (F15) belongs to weekdays, "Eerder toegevoegd"
  (F29) is one product at a time.
  1. **Meaning.** A saved meal is a name and 1 to 30 items, per user, with no meal of the day and no weekday. It holds a
     COPY of what was logged: later edits of the day do not change it, and changing or deleting it never changes a logged
     entry. One portion = the meal as saved. Nothing of it goes to the model, the planner or Mealie (owner asked,
     2026-12-16: a logged meal is no recipe, the planner picks from the Mealie recipes, Mealie is mostly shared with the
     household; a button "also in Mealie" is BL-204).
  2. **What an item keeps** (one core function; the F20.2 rule, but without loss). OFF, OWN, ESTIMATE, QUICK and MEALIE entries
     keep source, name, amount, unit, nutrition, product or recipe ref, own product link and snapshot, portion, count and
     portion nutrition, micros and NOVA. A PLANNED entry with a recipe becomes MEALIE. A PLANNED entry of a fixed meal, or
     without a recipe, becomes ESTIMATE with the same name, amount, unit, nutrition, micros and NOVA. GARMIN, hidden
     and invalid entries, and entries without kcal, cannot be saved.
  3. **Portions** p: more than 0, at most 20, at most 2 decimals. Logging multiplies amount, count, kcal, macros, alcohol and
     micros by p from the stored values and rounds only the result (kcal and grams as `round1`); portion nutrition (of ONE
     portion) and NOVA stay. A QUICK item keeps amount 1 serving; only its nutrition is multiplied. Each result passes S1 as
     CONVERTED (a copy is no new input), all of them before the first insert. A saved item whose recipe or own product is
     gone still logs (its stored numbers; the own product link is cleared by the foreign key). Nothing teaches the portion
     memory (as F20.2). Decimals (review, 2026-12-16): an amount is rounded to 2, a count to 4, so one portion keeps its
     size (0.25 stuk at half a portion is 0.125, not 0.13). A size change in the PUT stores the multiplied nutrition UNROUNDED
     and never drops a macro, so a size and back loses nothing; the answer and the logged entry are rounded, and only logging
     leaves out macros that S1 does not believe. Logged micros are held to their bounds (as an OFF entry). One accepted
     exception: a size so large that a nutrient passes its bound (ADR 0041) loses that one nutrient when the meal is read.
  4. **Schema (new Flyway file).** `food_saved_meal (user_id, id identity, name text 1..120, created_at, updated_at,
     last_used_at, PRIMARY KEY (user_id, id))`, unique `(user_id, lower(name))`; `food_saved_meal_item (user_id, id
     identity, meal_id, position int, <the food_entry columns an item keeps, same types and checks; source without
     PLANNED and GARMIN>, PRIMARY KEY (user_id, id), FOREIGN KEY (user_id, meal_id) ON DELETE CASCADE, own product
     foreign key ON DELETE SET NULL (own_product_id) as V41)`. Both: `user_id` -> app_user ON DELETE CASCADE,
     `user_isolation` RLS, grants as V41.
  5. **REST (new).** Meal JSON: `{ "id": 3, "name": "Havermout met banaan", "kcal": 412.0, "proteinG": 14.2|null,
     "carbsG": …|null, "fatG": …|null, "items": [item…] }`; totals are the sums of one portion, a macro is null when any item does
     not know it. Item JSON: `{ "id": 9, "source", "name", "brand": …|null, "amount", "unit", "portion": …|null,
     "count": …|null, "kcal", "proteinG", "carbsG", "fatG", "alcoholG" }`; `portion` and `count` as in the F5.1 entry.
     - `GET /api/food/meals` → 200 `{ "meals": [meal…] }`, last used first (saving counts as using), then id descending.
     - `POST /api/food/meals` `{ "name": "…", "entryIds": [41, 42], "replace": false }` → 201 meal. The items are those
       entries of this user, in the order given. Checks in order: 400 `INVALID_NUTRITION` field `name` (trimmed and cleaned as F28.2, 1 to 120 code points);
       400 `INVALID_PARAMETER` (no ids, more than 30, or an id twice); 409 `MEAL_STALE` when one id is unknown, another user's
       or cannot be saved (2); 409 `SAVED_MEAL_NAME_TAKEN` when a meal has the name (case-insensitive) and `replace` is not
       true; 409 `SAVED_MEAL_LIMIT` at 100 meals. `replace: true` with the name taken puts the new items in the existing
       meal (same id, the new spelling of the name; no limit check); without such a meal it creates one.
     - `PUT /api/food/meals/{id}` `{ "name": "…", "items": [ { "id": 9, "amount": 60.0 }, { "id": 10, "count": 2 },
       { "id": 11 } ] }` → 200 meal: the full list in order; an item left out is removed, at least one stays. An
       item gives `amount` or `count` (the latter only when it has a portion; a size change multiplies the item as rule 3 does),
       or neither = unchanged. Errors: name as POST; 404 `SAVED_MEAL_NOT_FOUND`; 400 `INVALID_PARAMETER` (empty list, an id twice or not of this
       meal or absent, both sizes, a size on a QUICK item, `count` without a portion; of ALL items before any size); 400
       `INVALID_NUTRITION` (S1, the size, a count above 100);
       409 `SAVED_MEAL_NAME_TAKEN` (another meal has the name). A food is added by logging the meal, adding the food and saving
       under the same name.
     - `DELETE /api/food/meals/{id}` → 204 | 404 `SAVED_MEAL_NOT_FOUND`.
     - `POST /api/food/days/{date}/meals` `{ "mealId": 3, "slot": "LUNCH", "portions": 1 }` → 201 `{ "entries": [F5.1
       entry…] }` in item order, one transaction; `last_used_at` = now. The slot may already hold entries. The same date rule as
       `POST /entries`. 400 `INVALID_DATE`, `INVALID_PARAMETER` (slot, portions; absent too), 404 `SAVED_MEAL_NOT_FOUND`, 400
       `INVALID_NUTRITION` (S1). Undo deletes the returned ids (F20.3).
     Host/Origin/JSON filter, RLS and demo refusals as every food write.
  6. **Clients (both).** Save from a meal with at least one entry that can be saved, on the day page; leaving items out is possible. The
     name field is empty at first (which saved meal an entry came from is not stored, so it is not guessed). A name that
     exists asks "replace?" in place. The add flow lists the saved meals; one opens a step with its items, the
     portions and the meal of the day, one Primary that logs it, and "change" (name, sizes, remove an item, delete the meal). After
     logging: `food.added` with the meal's name and `food.undo`. Placement, states, focus and words: `docs/design/v4/saved-meals.md` (D97).
     An older server answers 404 on `GET /api/food/meals`: the app shows no list and no save verb.
  7. **Tests (behaviour names).** core `SavedMealsTest`: `a saved meal keeps what each kind of entry holds` (one row per
     source of rule 2, micros and NOVA included); `a fixed meal's item is saved with its amount`; `changing the day later does not change the
     saved meal`; `half a portion halves everything but the nutrition of one portion`; `two portions and back does not
     drift`; `a saved recipe or own product that is gone still logs`; `one item over the limit logs nothing`; `the same
     name asks before it replaces`; `replacing keeps the id`; `logging teaches no portion`; `a resized item scales from its
     stored values`. app: `SavedMealsEndToEndTest` (every route, every error in its order), atomicity as
     `FoodCopyAtomicityTest`, `CrossUserIsolationTest` (another user's meal, entry and own product → 404 or `MEAL_STALE`, no row),
     a migration test (RLS, cascade, SET NULL), `MultiUserSchemaTest`.
- **F37 (lead, 2026-12-16; GitHub issue 11: "Detail overzicht met verbrand tov gegeten"; owner agreed the shape the same
  day): what you ate next to what you burned, per day.** The 8-week chart compares eaten with the target and draws what
  you burn only as an average (D81); Garmin's value of the single day is stored (`daily_summary`) but never shown.
  1. **Burned** of a day = Garmin's `total_kcal` (> 0, else unknown). **Resting** = its `bmr_kcal` (> 0, else unknown);
     **active** = burned minus resting, so the two always add up (not `active_kcal`). Resting unknown or above burned: both
     parts are null and burned stays. Whole kcal; burned and resting are rounded first, active is their difference.
  2. **Difference** of a day = eaten minus burned, from the two rounded numbers, so it is the difference of what is shown.
     Negative = ate less than burned. Only for a day before today that is complete (`ExpenditureEstimator.isComplete`,
     §3) and has a burned value; every other day has none. Today has burned and eaten (both still running) and no difference.
     **Yesterday waits for the watch** (design round, 2026-12-16): after midnight yesterday's stored value can still be the one of last
     evening's sync, so too low, and the difference would look final. Yesterday therefore gets its difference only when today's `daily_summary`
     has a measured heart rate (`min_heart_rate` not null): then the watch has uploaded after midnight. Without that it gets one a day
     later: a sync reads 3 days again (`SyncSettings.overlapDays`). A client tells this case by a complete day with both numbers and no difference.
  3. **Week** = ISO week, Monday to Sunday. Its mean = the mean of the differences of its days, rounded to 10 half away from zero (as
     `WeekBalance`), with the number of days it counts. Under 4 counted days (`WeekBalance.MIN_COUNTED_DAYS`) the mean is null: that says nothing
     about a week. The running week is listed too. A week that starts before the range is left out (half a week is no week).
  4. **Who.** Only mode CONNECTED (E42, E47 of ADR 0033: without a Garmin its burned calories are hidden). For every other mode
     the server sends null for the fields of rules 1 and 2 and an empty `weeks`. An estimate is never put in their place: `expenditureKcal` is a
     different thing (an average to steer by), and neither the target nor the learning changes.
  5. **REST.** `GET /api/food/target/history` gains, additive: per day `burnedKcal|null`, `burnedRestingKcal|null`,
     `burnedActiveKcal|null`, `balanceKcal|null` (whole numbers), and beside `days` `weeks: [ {from, countedDays,
     meanBalanceKcal|null} ]`, oldest first. `days` ends with the server's today, so a client takes the last day as today. Errors as they are. No migration, no new Garmin call. A client reads an absent field as null
     (an older server): no burned value in the whole answer = the part is not shown.
  6. **Clients (both).** On Gewicht: eaten and burned per day with the difference, the mean per week, and a tap on a day for resting and
     active. The server decides every difference and mean; a client never computes one. No judgement in colour or words (D63): eating less
     than you burn is not "good". Placement, states, focus and words: `docs/design/v4/burned-eaten.md` (D98).
  7. **Tests (behaviour names).** core: `a complete day has the difference of the numbers shown`; `an incomplete day shows both and no
     difference`; `today has no difference`; `yesterday has no difference until the watch uploaded today`; `a day before yesterday does not wait
     for the watch`; `a day without a Garmin value has no difference`; `resting and active add up to burned`;
     `resting above burned leaves both out`; `three counted days give no mean`; `four counted days give a mean rounded to ten, half away from
     zero`; `a week that starts before the range is left out`; `without a Garmin nothing burned is sent`; `the target and the learning stay
     the same`. app: the end-to-end test of the history (values, mode without a Garmin, another user's days), the read-endpoint query list.
- **F38 (lead, 2026-12-17; GitHub issue 11, found by the owner on a phone; owner agreed both points the same day): when a logged day is
  complete. Amends §3 "Complete log day".** An active day burned 4,085 kcal, so §3 asked for 2,043 eaten; a fully logged day of 1,760 read
  "niet volledig" and nothing could correct it. The check is a guess, and a hard training made it stricter.
  1. **The guess.** A day's intake is enough when it reaches half of the LOWER of: that day's Garmin total, and the usual burn. Usual
     burn of a day = the mean of the Garmin totals above 0 of the 28 days before it (not the day itself), known from 4 such days. Usual
     burn unknown: that day's total alone, as before. That day's total missing: 1200, as before. So every day that was complete
     stays complete; only days that burned more than usual can become complete.
  2. **The person's word wins.** `food_day` keeps two statements that exclude each other: "not everything logged" (`incomplete`, exists) and
     "everything logged" (`complete`, new). Complete = there is an intake, and (said complete, or not said incomplete and rule 1 holds).
     A day without any intake is never complete, whatever was said. A later change of the day's food leaves the statement as it is.
  3. **One place.** `ExpenditureEstimator.isComplete(DayFacts)` stays the only rule; `DayFacts` gains the usual burn and the statement,
     filled in `TargetService.factsRead`, which reads Garmin's totals from 28 days before its range. So a day has the same answer on every page
     and for every range. The learning (§3), the week line (F23), the coach's 7-day means (§5) and F37 all follow it.
  4. **Schema.** A new Flyway file: `food_day.complete boolean NOT NULL DEFAULT false`, with a check that `complete` and `incomplete` are not both true.
  5. **REST.** `PUT /api/food/days/{date}` takes exactly one of `incomplete` or `complete` (boolean) → 204; none or both → 400
     `INVALID_PARAMETER`. A true clears the other statement; a false clears only its own. `GET /api/food/target/history`: every day gains
     `logStatus`: `CONFIRMED` (said complete), `MARKED` (said incomplete), `ENOUGH` or `LOW` (the guess), null without an intake. `complete` stays
     and is true for `CONFIRMED` and `ENOUGH`. An absent field (older server) = null: no reason and no button.
  6. **Clients (both), in "Gegeten en verbrand" on Gewicht.** A day that says "niet volledig" opens, also without a Garmin value, and
     says why (`LOW`, `MARKED`) with one quiet button "Ik heb alles ingevuld" → `{complete: true}`. A `CONFIRMED` day before today opens too, and
     says so with "Er ontbreekt nog iets" → `{incomplete: true}`. Never on today. After the 204 the history is read again: the server
     decides the difference and the mean. A failed save and a failed read after a stored answer are two states with their own words.
     Other pages read when they open, as now; in the app a kept Eten day of that date is read again too. The tick on Eten stays as it
     is. Placement, states and focus: `docs/design/v4/burned-eaten.md` §8.
  7. **Words:** seven new `burned.log.*` rows and a new `target.learn.complete` in §10.
  8. **Tests (behaviour names).** core: `a hard training day does not ask for more food than a usual day`; `every day that was complete
     before stays complete` (property); `under four days with a Garmin total the day's own total counts`; `the day itself is not in its
     usual burn`; `said complete wins over the guess`; `said incomplete wins over the guess`; `a day without food is never complete`; `a day has the
     same answer for every range`. app: migration (default, check), both statements over HTTP, none or both 400, `logStatus` for
     all five cases, another user's day untouched.
  9. The same reason and button for a person without a Garmin, who does not see this section: F40.
- **F39 (lead, 2026-12-20; GitHub issue 26, a beta tester on Eten: "als ik iets aanpas in grammen wat niet klopt, rekent hij niet
  opnieuw"): a typed amount scales the nutrition. Extends F28.7b.** In the estimate confirm step ("Aanpassen" of an item without a
  counted portion) and in the entry editor of an entry whose nutrition is typed (not QUICK, OFF, OWN, a recipe or a counted portion,
  which keep their own amount rules), a typed amount sets kcal, protein, carbs, fat and alcohol to the base x (amount / base amount).
  1. **Base:** the values the item or entry opened with, unrounded; after the person (or the coach, F32) types a nutrition value, the
     fields at the amount then. A field whose text still reads as the scaled base keeps the unrounded value, so no edit compounds.
  2. An unknown value stays as it is; another unit than the base's scales nothing (grams do not convert to servings); an amount that
     is not a number above 0 changes nothing. The app clears the lines under the fields it rewrote.
  3. The PATCH and POST are unchanged (F12.3: the five values go together). The micros follow the kcal (ADR 0041 V8), so they scale
     with the amount now too, unless the person types the kcal back.
  4. Tests: app `AmountScaleTest`, web `AmountScale.test.ts`; `FoodMicrosEdit` and `NovaWrite` now expect the scaled values.
- **F40 (lead, 2026-12-25; GitHub issues 221 and 237): the state of a day's log stands on that day's own Eten page too. Replaces F38.9.**
  F38 put the reason and the button under "Gegeten en verbrand", which somebody without a Garmin never sees.
  1. **REST (additive).** `GET /api/food?date=` gains `logStatus`, the same rule and value as in the history (F38.3), read by
     `TargetService.logStatusOf`; null without an intake and for today and later. An absent key (older server) = null.
  2. **Clients (both), on Eten's page of a day before today, for everybody:** at the bottom, right above the tick "Niet alles ingevuld", the block
     "Gegeten en verbrand" already has. `LOW`: `burned.log.low` and `burned.log.confirm`; `CONFIRMED`: `burned.log.confirmed` and
     `burned.log.missing`; `MARKED`, `ENOUGH` and null: nothing (with `MARKED` the tick says it). States and words as F38.6: the server's answer
     wins, so a tap on the tick or on the button reads the day again and the other follows.
  3. **From "Gegeten en verbrand" to Eten.** A day that says "niet volledig" or "niets opgeschreven" opens and ends with the door
     `burned.day.toFood` to that day's page in Eten; Back returns to Gewicht with the day open. Only while Eten is on, never on today.
