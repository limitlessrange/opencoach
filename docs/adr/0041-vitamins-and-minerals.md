# ADR 0041: Vitamins and minerals

Status: accepted (architect, 2026-12-13)

## Context
The owner (2026-12-13): "Vitamines en mineralen toevoegen aan de voeding waar je foto van maakt in de app". Answers:
(1) estimate them per item, STORE them with the logged entry, show a DAILY TOTAL with % of a daily reference intake, on
the web and in the app (ADR 0028: the web follows the app); (2) a broad set of about 20; (3) every estimate source
(photo, Beschrijven text, the coach's `log_food`) and Open Food Facts products where OFF has the values, one rule.

What exists (read 2026-12-13):
- An estimate item is `{name, amount, unit, kcal, protein, carbs, fat, alcohol, portion, count}` (+ `product` on a photo):
  `EstimatedItem` `core/food/FoodEstimateService.kt:39-54`, parser `item()` `:293-317`, OFF product items
  `fromProduct()` `:272-291`, strict schemas `SCHEMA` `:480-483` and `PHOTO_SCHEMA` `:453-458`, spelled-out shapes
  `SHAPE` `:461`, `PHOTO_SHAPE` `:412`, at most 10 items `:336`. Paths below are under `backend/` unless they start with a
  top-level directory; `core/` = `core/src/main/kotlin/dev/opencoach/core/`, `app/` = `app/src/main/kotlin/dev/opencoach/app/`.
- S1 (`core/food/NutritionValidator.kt:99-140`) checks name, amount, kcal, macros, alcohol and the 4/4/9/7 balance.
- The coach's `log_food` reads items in `core/planner/ChatTools.kt:604-624` (schema `:818`, `ALCOHOL_G` `:737`); a FOOD_LOG
  card is saved through `FoodService.add` with source ESTIMATE (`core/coach/CoachActionService.kt:184-192`).
- `food_entry` stores one column per value (`app/src/main/resources/db/migration/V21__food.sql:10-37`, `alcohol_g` from
  `V40__alcohol.sql:6`); `portion_nutrition jsonb` holds ONE portion's values for count edits (`V33__food_portions.sql:4-12`,
  `core/food/FoodEntries.kt:10-23`); `food_portion_memory` holds sizes only (`V33:18-27`).
- `food_product` (global, OFF only) has per-100 columns and the untouched OFF node in `raw` (`V22__food_log.sql:9-22`);
  the cache read already selects `raw` (`app/persistence/JdbcFoodRepository.kt:191`). The OFF fetch asks for all of
  `nutriments` (`app/food/OpenFoodFactsClient.kt:154`) and maps four macros + alcohol (`:97-109`).
- Day totals: `DayIntakeRule` sums known values, GARMIN days have none of the extras (`core/food/DayIntake.kt:65-76`).
  REST DTOs: `app/web/FoodResponse.kt` (totals `:89`, entry `:95-126`, day `:139-153`, estimate `:318-343`, per-100 `:25`);
  request body `app/web/FoodController.kt:41-66`.
- ADR 0022 F27 added alcohol the same way (data, S1, sources, estimate, REST, clients, coach, tests): this ADR follows it.
- Garmin food items carry `nutritionContent` with calories, carbs, protein, fat only in our contract fixture
  (`garmin-client/src/test/resources/fixtures/food-log.json:14`), mapped at `app/garmin/GarminClientDataSource.kt:359-371`.
  The flattened spec (`garmin-client/build/garmin/personal-api-schemas.txt`) is not built in this worktree: **not checked**.

## Decision

### 1. The set, units and reference intakes
One core enum `Micro` (order = display order), each with a fixed unit, a reference, a kind and a per-item plausibility
bound. Wire ids are camelCase without unit; wire units are `g`, `mg`, `ug` (ASCII; clients show `µg`).

| id | unit | reference | kind | max per item | OFF key (`nutriments.<key>_100g`, in g) |
|---|---|---|---|---|---|
| fibre | g | 30 | GOAL | 100 | fiber |
| vitaminA | ug | 800 | GOAL | 30000 | vitamin-a |
| vitaminB1 | mg | 1.1 | GOAL | 50 | vitamin-b1 |
| vitaminB2 | mg | 1.4 | GOAL | 50 | vitamin-b2 |
| vitaminB3 | mg | 16 | GOAL | 200 | vitamin-pp |
| vitaminB6 | mg | 1.4 | GOAL | 50 | vitamin-b6 |
| vitaminB9 | ug | 200 | GOAL | 5000 | vitamin-b9, else folates |
| vitaminB12 | ug | 2.5 | GOAL | 500 | vitamin-b12 |
| vitaminC | mg | 80 | GOAL | 3000 | vitamin-c |
| vitaminD | ug | 5 | GOAL | 250 | vitamin-d |
| vitaminE | mg | 12 | GOAL | 300 | vitamin-e |
| vitaminK | ug | 75 | GOAL | 3000 | vitamin-k |
| calcium | mg | 800 | GOAL | 5000 | calcium |
| iron | mg | 14 | GOAL | 100 | iron |
| magnesium | mg | 375 | GOAL | 2000 | magnesium |
| phosphorus | mg | 700 | GOAL | 5000 | phosphorus |
| potassium | mg | 2000 | GOAL | 10000 | potassium |
| zinc | mg | 10 | GOAL | 100 | zinc |
| iodine | ug | 150 | GOAL | 5000 | iodine |
| selenium | ug | 55 | GOAL | 2000 | selenium |
| salt | g | 6 | MAX | 50 | salt, else sodium x 2.5 |

- **Reference source: EU Regulation (EU) No 1169/2011, Annex XIII** (Part A point 1 for vitamins and minerals, Part B for
  salt). Why: one adult value per nutrient, no sex/age split, and it is what Dutch and EU food labels print as "% RI",
  so the % in the app matches the % on a pack. Its vitamin D (5 µg) is below the Dutch advice (10 µg, Gezondheidsraad);
  accepted for v1 (one source; open question O1). Sex/age-specific values: out of scope.
- **Fibre joins (architect ruling):** it is nutritionally adjacent, OFF and the model know it well, and the owner's
  father's use (ADR 0034) benefits. Annex XIII has no fibre value, so its reference is **30 g**, the lower end of the
  Gezondheidsraad's 30-40 g per day for adults (Richtlijn voor de vezelconsumptie, 2006). Fibre is NOT in S1's energy
  balance (EU label carbs exclude fibre; its ~2 kcal/g sits inside the 15 % tolerance of `NutritionValidator.kt:118`).
- **Salt, not sodium:** the nutrient is salt in g (what labels and the RI use). OFF `salt_100g`, else `sodium_100g` x 2.5
  (1169/2011 Annex I point 11). Sodium is never shown. Salt is kind **MAX** (a ceiling); every other is **GOAL**.
- Values verified against my reading of Annex XIII, the Gezondheidsraad advice and OFF's nutrient keys, NOT fetched in
  this session: **the backend batch verifies** the 21 references against EUR-Lex 32011R1169 Annex XIII and the OFF keys
  and units against OFF's nutrient taxonomy and one real cached product `raw`; a difference is fixed in the table above
  by the lead (ruling V14), never worked around in code.

### 2. Domain model (core)
- `enum class Micro(val wire: String, val unit: MicroUnit, val reference: Double, val kind: ReferenceKind, val max: Double)`;
  `enum class MicroUnit(val wire: String) { G("g"), MG("mg"), UG("ug") }`; `enum class ReferenceKind { GOAL, MAX }`.
- `data class Micros(val values: Map<Micro, Double>)`: ONLY known values; a missing key = unknown, never 0; a known 0 is
  a real 0. `Micros.NONE`, `scaled(ratio)`, `plus(other)` (union; per key sum), `isEmpty`. Immutable.
- `MicroBounds.clean(raw: Map<String, Any?>): Micros` (core, pure, the ONE entry for every source): unknown id ignored,
  duplicate id: first wins, value must be a finite number `0 ≤ v ≤ Micro.max`, else that ONE nutrient becomes unknown.
  The item is never rejected for a micronutrient (ruling V3), and no `INVALID_NUTRITION` field is added.
- `EstimatedItem`, `FoodEntry`, `EntryCommand`, `IntakeEntry`, `PortionNutrition` and `Per100` gain `micros: Micros`
  (default `NONE`). `DayIntake` gains `micros: MicroDay?` = `{counted, withAny, nutrients: [{micro, amount?, known}]}`.

### 3. Sources (one rule: estimate where the model can, label values where OFF has them, else unknown)
| source | micros |
|---|---|
| ESTIMATE (text, photo, coach `log_food`) | the model's values through `MicroBounds.clean` |
| ESTIMATE item resolved to an OFF product (ADR 0029 P1 b) | per nutrient: OFF per-100 x amount / 100 where OFF has it, else the model's value |
| OFF (Zoeken, barcode) | the SERVER computes `per100.micros x amount / 100` from the cached `food_product` by `productCode`; client values ignored; no cached row = none |
| PLANNED from a fixed meal (owner 2026-12-13, V15) | the fixed meal item's `micros` (stored with the item), copied into the entry; scaled like the item |
| QUICK, OWN, MEALIE, PLANNED from a Mealie recipe, GARMIN | none (unknown) in v1 |

- OFF mapping (`OpenFoodFactsClient`, app): read `<key>_100g` only (never `_value`/`_unit`), a JSON number; OFF stores it in
  g, so x 1e3 for mg, x 1e6 for µg; a value above 100 g per 100 g, negative or not a number = unknown; then the
  per-item bound applies after scaling to the amount. `Per100.micros` is derived from `raw` by the SAME pure function when a
  cached row is read (`JdbcFoodRepository.products`), so every cached product has micros at once (ruling V5).
- Fallback keys (`salt` else `sodium` x 2.5; `vitamin-b9` else `folates`): the second key is read only when the first is
  absent or JSON null; a first key that is present but unusable (string, negative, > 100 g) makes that nutrient unknown
  (lead, 2026-12-13, from B1b: a broken label value is not silently replaced by a derived one).
- Garmin: unknown (ruling V9).

### 4. Schema: `V56__micronutrients.sql` (next after V55; verify V56 is free on main at merge)
```sql
ALTER TABLE food_entry ADD COLUMN micros jsonb NULL
    CONSTRAINT food_entry_micros_object CHECK (micros IS NULL OR jsonb_typeof(micros) = 'object');
```
- `food_entry.micros`: `{"vitaminC": 120, "salt": 0.2}`, wire ids, the entry's own amount, known keys only; NULL = none
  known (an empty object is never written). Existing rows stay NULL. RLS and grants unchanged (a column added to a table
  keeps both, as V40).
- `food_entry.portion_nutrition` gains an optional `micros` key (ONE portion; absent = none), no migration (V40 precedent).
- `food_product`: no new column; micros are read from `raw` (ruling V5). `food_own_product`, `own_snapshot`,
  `food_portion_memory`: unchanged.
- `coach_profile.fixed_meals` (jsonb): each item gains an optional `micros` object (same shape as an entry's, for the
  item's own amount; absent = none known), no migration (V15). Existing meals read as none known.
- Why one jsonb and not 21 columns (ruling V4): 21 values always read and written together, summed in core not SQL, never
  filtered per nutrient; 21 x 2 columns would be noise and each future nutrient a migration. These are parsed values (not
  a raw copy); core re-cleans them on read with `MicroBounds.clean`, so a bad stored key is ignored, not fatal.

### 5. Model prompts and schemas (`EstimatePrompts`, `ChatTools`)
- Per item a required `micros`: an ARRAY of known pairs, not 21 nullable keys (ruling V6: Gemini flash-lite output; a
  strict schema needs every key required, so 21 nulls x 10 items would cost ~700 tokens for nothing). Schema fragment for
  `SCHEMA` and `PHOTO_SCHEMA` (add `"micros"` to each item's `required`):
  `"micros":{"type":"array","maxItems":21,"items":{"type":"object","additionalProperties":false,"required":["id","amount"],"properties":{"id":{"type":"string","enum":[<the 21 wire ids>]},"amount":{"type":"number"}}}}`.
  `SHAPE`/`PHOTO_SHAPE` gain after `count`: `"micros": [{"id": "fibre" | "vitaminA" | … | "salt", "amount": number}]`.
- One sentence joins the four prompts (NL, EN), after the alcohol sentence:
  - NL: "Geef per onderdeel bij micros alleen de vezels, vitamines en mineralen die je redelijk kunt schatten, voor precies
    die hoeveelheid, in deze eenheden: fibre g, vitaminA µg, vitaminB1 mg, vitaminB2 mg, vitaminB3 mg, vitaminB6 mg,
    vitaminB9 µg, vitaminB12 µg, vitaminC mg, vitaminD µg, vitaminE mg, vitaminK µg, calcium mg, iron mg, magnesium mg,
    phosphorus mg, potassium mg, zinc mg, iodine µg, selenium µg, salt g; laat weg wat je niet weet (nooit 0 als je het
    niet weet), een lege lijst mag."
  - EN: "For each item put in micros only the fibre, vitamins and minerals you can reasonably estimate, for exactly that
    amount, in these units: <same list>; leave out what you do not know (never 0 when you do not know), an empty list is
    fine."
- Parser: `micros` missing, not a list, or a pair unreadable → that pair is skipped (never the item; unlike the macros at
  `FoodEstimateService.kt:302-305`, ruling V3). Pairs → `MicroBounds.clean`.
- Coach `log_food` (and `set_fixed_meal` since V17): each item gains an optional `micros` with the same array shape and the description
  "optional: fibre, vitamins and minerals for exactly that amount, only those you can reasonably estimate; units: <list>".
  `MACROS_REQUIRED` unchanged; micros never cause a refusal. The FOOD_LOG card item payload carries `micros` and
  `CoachActionService` passes it to `FoodService.add`. `edit_food_entry`: unchanged (V10).
- `FakeLanguageModel` ESTIMATE_FOOD answers include micros on one item, an out-of-bound one and an unknown id.

### 6. REST contract (additive, nullable; examples in `docs/adr/0041-fixtures/`)
- Estimate item (`POST /api/food/estimate`): `micros: {<id>: number}|null`, known values only, null when none
  (`estimate-photo.json`).
- Entry (every response that carries an entry: day, POST/PATCH 201/200, copy): `micros: {…}|null` (`entry.json`).
- `per100.micros: {…}|null` on products, OFF entries and recent items (per 100 g/ml).
- Recent item: `micros` for its amount (like `alcoholG`, ADR 0022 F27.5).
- `POST /api/food/entries`: `micros` accepted for source ESTIMATE only (`entry-post-estimate.json`), cleaned with
  `MicroBounds.clean` (out of bound → that key dropped, never 400); OFF: server-computed (§3); other sources: ignored.
- `PATCH /api/food/entries/{id}`: `micros` in the body is ignored. When `amount` changes and `unit` does not, the server
  scales the stored micros by new / old amount; a count edit scales from `portion_nutrition.micros` (ADR 0030); a unit
  change clears them. Copy (F20.2) keeps them.
- Day (`GET /api/food`): new `micros` (`food-day-partial.json`, `food-day-none-known.json`):
  `{counted, withAny, nutrients: [{id, unit, amount|null, known, reference, kind: GOAL|MAX, percent|null}]}`, always all 21
  in §1 order. `counted` = entries that count (intake source GARMINCOACH: not hidden, not invalid, not GARMIN);
  `withAny` = those with at least one known value; per nutrient `known` = entries knowing it, `amount` = the sum of the
  known values (2 decimals, null when `known` = 0), `percent` = round-half-up(100 x amount / reference), whole, null with
  amount. `micros` is null when the intake source is GARMIN or NONE.
- Nothing else changes; `totals`, `remaining`, the target and the week balance never include micros.

### 7. Showing a partial total honestly (unknown ≠ 0)
- A nutrient with `known < counted` is a LOWER BOUND: shown as `food.micros.atLeast` ("minstens 310 mg"), its bar drawn
  to the known value only. A nutrient with `known = counted` shows the plain value. `known = 0`: no bar; listed by name in
  one `food.micros.unknownList` line.
- The section's coverage line: `food.micros.coverageAll` when `withAny = counted`, else `food.micros.coverage`.
- GOAL nutrients never say "tekort"/"too little" (a lower bound cannot prove a shortfall) and use no warning colour;
  above 100 % the bar is full, no alarm. Salt (MAX) shows `food.micros.ofMax`; above 100 % the line adds
  `food.micros.aboveMax` in the calm neutral text colour, never red.
- States: **none** (`withAny = 0`): only `food.micros.none`, no bars; **partial**: bars + atLeast + coverage + unknown
  list; **full**: bars + `coverageAll`. A day with `counted = 0` (nothing of the person's own logged) shows no section at
  all (lead, 2026-12-13, review A1).

### 8. Clients (app first, the web follows, ADR 0028; layout is the designer's)
- **Estimate confirm list** (Beschrijven, photo): per item with micros, one collapsed row `food.micros.itemToggle`
  ("Vitamines en mineralen · 6 bekend"); open: the known nutrients of that item, name + amount + % of the reference. No
  row when the item has none. "Aanpassen": the item's micros follow the kcal (V8 amendment; lead, 2026-12-13,
  review A1): the client scales them by new kcal / the opened item's kcal (one helper, tested), so an amount edit that
  leaves the kcal untouched leaves the micros untouched, and a counted-portion edit (kcal follows the count) scales
  them; opened kcal 0 → scale by new / old amount; a unit change drops them. The POST carries those micros with the
  kcal and macros it shows.
- **Entry editor/detail**: the same collapsed block, read-only (micros are never typed by hand, V8). While the amount or
  the kcal in the editor differs from the stored entry, the block is hidden (the stored values no longer describe what
  is typed; the server scales on save, V8).
- Re-adding a recent item (Zoeken, "nog eens"): an ESTIMATE recent item sends its `micros` (cleaned, for the amount it
  is added with, following the kcal like Aanpassen); OFF is server-computed; other sources none (lead, 2026-12-13, review
  W1; both clients).
- A known 0 draws an empty track (no sliver); an untouched estimate field never scales micros (the opened text keeps the
  opened number; both clients, review W1).
- `POST /api/food/estimate-macros` (F34) bodies never carry `micros` (V10, V11): the client sends the item with
  `micros` null and keeps the item's micros for the save.
- Deferred (should-fix, review A1): item rows use a client copy of the §1 units and references (tested against the
  server fixture); a later change of §1 must update both clients' copies with the server.
- **Fixed meal editor** (V15): each item shows the same collapsed read-only block when it has micros. Items keep their
  `micros` on save: an item taken from an estimate keeps the estimate's, "Maak dit je vaste …" (F15.4) keeps each logged
  entry's, an amount edit scales them (the same helper as the estimate list), a unit change drops them; a hand-typed
  item has none. The editor never shows a micros total per meal (the day view is the one total).
- **Day view (Eten)**: a section `food.micros.title` AFTER the meal list (and the Garmin groups and the "Niet alles
  ingevuld" block), before the Open Food Facts credit; open, no disclosure (lead, 2026-12-13, design review A1: the kcal
  meter, "Je dagdoel" and the add row stay together as the first read). Order: title, coverage line, fibre (no
  heading), `food.micros.group.vitamins`, `food.micros.group.minerals` (salt last), then the foot: unknown list, then
  `food.micros.source`. Not on Vandaag, Week, Dagdoel or the coach cards.
- Look (both clients copy the app): bars thinner than the kcal meter (app 4 dp / web 4 px, track in surface2); GOAL bars
  in the food domain tone, the salt (MAX) bar in neutral ink, never red; a row is name + value on one line and the bar
  with `food.micros.pct` at its end ("45 %"); the spoken text keeps the full `food.micros.ofReference` sentence;
  "minstens" in regular weight, only the numbers bold; salt on an item row shows `food.micros.ofMax`, no percent; at
  wide widths (the two-column Eten layout) Vitamines and Mineralen sit side by side. Item blocks: collapsed by default,
  chevron icon (never a typed character), expanded/collapsed state for screen readers, label in regular weight.
- Number format: g one decimal; mg one decimal below 10, else whole; µg one decimal below 10, else whole; % whole.
- Words (both clients; NL / EN; verbatim; parity tests parse this table, from the line starting `- Words (both clients`):

| key | NL | EN |
|---|---|---|
| food.micros.title | Vitamines en mineralen | Vitamins and minerals |
| food.micros.group.vitamins | Vitamines | Vitamins |
| food.micros.group.minerals | Mineralen | Minerals |
| food.micros.itemToggle | Vitamines en mineralen · {n} bekend | Vitamins and minerals · {n} known |
| food.micros.coverage | Bekend van {known} van {total} items | Known for {known} of {total} items |
| food.micros.coverageAll | Bekend van alle {total} items | Known for all {total} items |
| food.micros.none | Nog geen vitamines en mineralen bekend voor deze dag. Ze komen mee als je eten met een foto of beschrijving logt, of een product dat ze vermeldt. | No vitamins and minerals known for this day yet. They come with food you log from a photo or a description, or a product that lists them. |
| food.micros.atLeast | minstens {value} | at least {value} |
| food.micros.ofReference | {pct} % van de dagwaarde | {pct} % of the daily value |
| food.micros.pct | {pct} % | {pct} % |
| food.micros.ofMax | {value} van max. {max} | {value} of max {max} |
| food.micros.aboveMax | boven de richtwaarde | above the guideline |
| food.micros.unknownList | Nog onbekend: {names} | Not known yet: {names} |
| food.micros.source | Dagwaarden: EU-referentie-inname van etiketten, vezels: Gezondheidsraad. Het zijn schattingen. | Daily values: EU reference intakes from food labels, fibre: Dutch Health Council. These are estimates. |
| food.micros.unit.g | g | g |
| food.micros.unit.mg | mg | mg |
| food.micros.unit.ug | µg | µg |
| food.micro.fibre | Vezels | Fibre |
| food.micro.vitaminA | Vitamine A | Vitamin A |
| food.micro.vitaminB1 | Vitamine B1 | Vitamin B1 |
| food.micro.vitaminB2 | Vitamine B2 | Vitamin B2 |
| food.micro.vitaminB3 | Vitamine B3 | Vitamin B3 |
| food.micro.vitaminB6 | Vitamine B6 | Vitamin B6 |
| food.micro.vitaminB9 | Foliumzuur | Folate |
| food.micro.vitaminB12 | Vitamine B12 | Vitamin B12 |
| food.micro.vitaminC | Vitamine C | Vitamin C |
| food.micro.vitaminD | Vitamine D | Vitamin D |
| food.micro.vitaminE | Vitamine E | Vitamin E |
| food.micro.vitaminK | Vitamine K | Vitamin K |
| food.micro.calcium | Calcium | Calcium |
| food.micro.iron | IJzer | Iron |
| food.micro.magnesium | Magnesium | Magnesium |
| food.micro.phosphorus | Fosfor | Phosphorus |
| food.micro.potassium | Kalium | Potassium |
| food.micro.zinc | Zink | Zinc |
| food.micro.iodine | Jodium | Iodine |
| food.micro.selenium | Seleen | Selenium |
| food.micro.salt | Zout | Salt |

### 9. Coach
v1: micronutrients never enter `CoachContext` (`core/planner/CoachContext.kt:151-153` stays macros only), `get_food_day`,
the daily note or the planner (ruling V11). The coach only WRITES them through `log_food`. A one-line summary
("vitamine D laag deze week") needs a week view and its own design; later.

## Out of scope (v1)
Sex/age-specific or personal references; upper limits (UL) other than salt; supplements; typing micros by hand (QUICK,
OWN product form, entry editor, fixed meal editor); micros for Mealie recipes and Garmin items; filling micros of an
existing fixed meal item through "Laat de coach schatten" (F34: it stays macros only); week/trend views and push;
coach advice on micros; sugars and saturated fat; a "micros" switch in Functies (ADR 0033: it is part of Eten).

## Consequences
- Every photo/text/coach estimate and every OFF product with label values now carries fibre, vitamins and minerals; the
  day shows a lower-bound-honest total with % of the EU label reference.
- Estimate replies grow by roughly 10-15 tokens per known nutrient (≤ ~2 k tokens for 10 rich items); a model that knows
  little simply sends empty lists. The request grows by ~150-250 tokens: the 21 ids are spelled out in the shape (for
  connections without structured output), the sentence and the schema enum.
- Product reads parse only `raw->'nutriments'` (selected in SQL), not the whole OFF node, on the day-load path.
- One jsonb column; no product backfill (derived from `raw`). Old entries stay unknown and say so.
- Partial days are common (QUICK, fixed meals, Garmin), so most days read "minstens"; that is the honest state.

## Rulings
- **V1:** 21 nutrients of §1 incl. fibre (architect); ids, units, order and bounds are the contract.
- **V2:** references: EU 1169/2011 Annex XIII for 20 nutrients, Gezondheidsraad 30 g for fibre; salt is MAX, the rest GOAL.
- **V3:** an implausible, negative or unreadable micronutrient becomes unknown; the item and the entry are kept. Why: micros
  are secondary information that feeds no safety rule (S2 uses kcal and protein only); losing a correct kcal entry over a
  wrong vitamin would be worse than one unknown row. No new `INVALID_NUTRITION` field.
- **V4:** `food_entry.micros jsonb` (object of known values), not columns; NULL = none known; never an empty object.
- **V5:** `food_product` per-100 micros are derived from `raw` on read and on fetch by one pure mapper; no column, no backfill.
- **V6:** the model returns micros as a list of `{id, amount}` pairs of known values only.
- **V7:** OFF wins over the model per nutrient for a product-resolved estimate item; the model fills the gaps.
- **V8:** micros are never edited by hand; POST accepts them for ESTIMATE only; PATCH ignores them and the server scales on
  amount/count edits, clears on a unit change; copy keeps them. Micros follow the kcal (lead, 2026-12-13, review B1): an
  amount edit scales them only when the PATCH also carries new nutrition (or the count path recomputes it); an amount
  edit that keeps the stored kcal keeps the stored micros. A copy that falls back to a QUICK entry (F20.2, fixed meal
  gone) drops them, as QUICK has none. Since ADR 0022 F39 (2026-12-20) a typed amount in the confirm step and the entry
  editor scales the kcal, so the micros scale with it; they stay only when the kcal is typed back.
- **V9:** Garmin food items: micros unknown (our fixture and mapping carry four macros only; spec not checked here). A
  Garmin micronutrient field, if the spec has one, is a later ADR on an observed need.
- **V10:** `edit_food_entry` and `estimate-macros` (F32/F34) do not touch micros. `set_fixed_meal` (coach tool) never
  carries micros (lead, 2026-12-13, review B1: the tool has no source that "already carried" them): micros a model sends
  there are ignored; only `log_food` parses them. A fixed meal gets micros through the editor (V15). The
  `set_fixed_meal` part is replaced by V17.
- **V11:** no micros in any coach input (data minimisation, as ADR 0022 F27.7).
- **V12:** the day `micros` block lists all 21 nutrients; `percent` is computed server-side; clients never sum micros.
- **V13:** partial totals show "minstens"; no deficit wording or warning colour for GOAL; salt above max: neutral text.
- **V14:** a reference value, OFF key or unit found different on verification is corrected in this ADR's §1 by the lead
  before the code ships, with a dated note here. 2026-12-13 (lead): OFF checked on two public products (Alpro soy
  yoghurt 5411188080213, Alpro almond drink 5411188112709): `calcium`, `fiber`, `salt`, `sodium`, `vitamin-d`,
  `vitamin-b12`, `vitamin-b2`, `iodine` `_100g` are in g (`<key>_unit` "g") and match the labels after x 1e3 / x 1e6;
  no change. Not observed: `vitamin-a`, `vitamin-pp`, `vitamin-b9`/`folates` (no product at hand carried them); the
  Annex XIII values were not re-fetched from EUR-Lex (they match the lead's reading).
- **V15 (owner, 2026-12-13, O3):** fixed meals carry micros in v1. A fixed meal item (`EstimatedItem` in
  `core/planner/FixedMeals.kt:21`) gains optional `micros`; `PUT /api/coach/profile` `fixedMeals[].items[].micros` is
  accepted and cleaned with `MicroBounds.clean` (out of bound → key dropped, never 400; not part of `isValid()`); GET
  returns it. Logging a fixed meal (PLANNED entry) writes the item's micros, scaled by the logged amount / the item's
  amount, into `food_entry.micros`; a PATCH then scales as V8. Fixed meals made before this ADR stay none known until
  they are re-made from logged entries or from an estimate.
- **V16 (lead, 2026-12-15):** asked "waarom staan de vitamines niet bij het ontbijt", the coach made up that the person
  has to send the values along. Its chat prompt (`ChatPrompts.MICROS_RULE`) now holds the fixed facts (one total per day
  below the meals, never per meal; which sources know them; not a setting), says that it cannot see them, and asks for
  micros on every `log_food` item as far as it can estimate them (the tool field stays optional, never a refusal). No
  stored value reaches the coach: V11 stands.
- **V17 (owner, 2026-12-15; replaces V10 for `set_fixed_meal`):** the owner's breakfast is a fixed meal and stayed
  without vitamins. `set_fixed_meal` items take the same optional `micros` as `log_food` (the model's estimate through
  `MicroBounds.clean`, never a refusal); the card and the profile already carried them (V15). An existing fixed meal gets
  them when the person asks the coach: it reads a logged day and prepares the same meal again with micros, as a card.
  For that `get_food_day` entries also give `carbsG` and `fatG` (else the coach would guess them anew and change the
  meal); micros, alcohol and NOVA stay out of it. The NOVA group of such a meal becomes the coach's estimate. Entries
  already logged do not change, except as V18 says.
- **V18 (owner, 2026-12-15):** a fixed meal made again with micros through the coach also fills them in on what is
  already logged of that meal **today**, with the same tap; the card says so (`action.FIXED_MEAL.fill`). `MicrosFill`
  (core/food) takes an entry of that slot without micros, from `ESTIMATE` or from a fixed meal (`PLANNED` with
  `fixedMealId`), whose name (case and accents ignored) and unit equal an item that has them: the item's micros × logged
  amount / item amount, through `MicroBounds.limit`, also in the stored nutrition of one portion. Calories, macros,
  amounts and NOVA stay; OFF, OWN, MEALIE, QUICK and GARMIN entries, entries that already have micros and other days are
  never touched. The card payload keeps the day (`fillDate`, absent = none); the tap reads each entry again under its row
  lock. The coach learns only THAT something is filled in (`fillsToday`), never a value: V11 stands.
- **V19 (lead, 2026-12-17; the owner's lunch logged by the coach had no vitamins and no NOVA group on any of its five
  items):** asking for them in the chat prompt (V16) is not enough, an optional tool field is left out. Before a
  `log_food` or `set_fixed_meal` card is made the server asks for what is missing in ONE separate call to the person's own
  model (`core/food/FoodFacts.kt`, purpose `ESTIMATE_FOOD`): the items without micros or without a NOVA group, as number,
  name, amount, unit and kcal, with a strict schema that requires both (as the estimate does). Only the gaps are filled,
  through `MicroBounds.clean` and `Nova.of`; what the chat gave, calories, macros and amounts stay. It is never a refusal:
  a failed or unreadable answer leaves the card without them, and it is then not asked again in that turn. At most 20 s,
  always leaving 30 s of the turn's deadline for the answer. It does not count for the daily estimate limit (the turn has
  its own). No value goes to the coach: V11 and 0042 N10 stand. Food logged before this change does not change.

## Verification
- Backend (`./gradlew build test --rerun`): `MicroBoundsTest` (unknown id, duplicate, negative, NaN, above max → unknown,
  0 kept); `NutritionValidatorTest` unchanged (fibre not in the balance); `FoodEstimateServiceTest` (pairs parsed, a bad
  pair skipped not the item, schemas and shapes contain `micros`, all four prompts contain the sentence, product item
  merge V7); `DayIntakeRuleTest` (counted/withAny/known, sums, percent rounding 38.75 → 39, GARMIN/NONE → null, hidden and
  invalid excluded); `FoodServiceTest`/`FoodCopyTest` (scale on amount, count, clear on unit, copy keeps);
  `CoachHubToolsTest` (log_food micros optional, never refused, card carries them); `OpenFoodFactsClientTest` (keys,
  g → mg/µg, `salt` else `sodium` x 2.5, `vitamin-b9` else `folates`, string/negative/>100 g → unknown, cached-row path);
  `MicronutrientsMigrationTest` (V56 column, CHECK rejects a non-object, old rows NULL); `FoodEstimateEndToEndTest`,
  `PhotoEndToEndTest`, `FoodEndToEndTest` (POST ESTIMATE round trip, OFF server-computed, day block equals
  `food-day-partial.json` shape); `CrossUserIsolationTest` unchanged and green; `DataMinimisationEndToEndTest`: no coach
  request carries a stored micronutrient value.
- Clients: words parity tests for §8; strict decode of every `0041-fixtures` file; snapshots of the three states and the
  estimate row collapsed/open; a real run on the owner's iPhone with a photo of a plate.

## Tasks (one heavy job at a time; builders run only their test classes, the lead the full verification)
**B1 backend** (`backend-implementer`; core + app + migration + stub): §1-§6 and §9. Files: `core/food/` new `Micros.kt`
(Micro, MicroUnit, ReferenceKind, Micros, MicroBounds, MicroDay), `FoodEstimateService.kt` (item, fromProduct, prompts,
schemas), `FoodEntries.kt`, `DayIntake.kt`, `FoodService.kt`, `FoodCopy.kt`, `FoodProduct.kt`, `core/planner/ChatTools.kt`,
`core/coach/CoachActionService.kt`, `core/planner/FixedMeals.kt` + the fixed-meal log path and profile mapping (V15); app `V56__micronutrients.sql`, `JdbcFoodRepository.kt`, `OpenFoodFactsClient.kt`,
`web/FoodResponse.kt`, `web/FoodController.kt`; `garmin-stub/.../OpenFoodFacts.kt` (one product with micro nutriments), both `FakeLanguageModel`s
(`core/src/testFixtures/.../coach/FakeLanguageModel.kt`, `app/.../coach/model/FakeLanguageModel.kt`). Shared fixtures to extend (nullable fields; grep sibling `droppedNames`/`offAttribution`):
`tools/fixtures/_base/GET_food.json`, `tools/fixtures/_base/POST_food_estimate.json` and the other
`tools/fixtures/*/GET_food.json` only if a client test needs it. Acceptance: §6 bodies equal the fixtures' shapes; the
Verification list above green. First step: the V14 checks (Annex XIII, OFF keys/units), reported in the hand-back.
**W1 web** (`frontend-implementer`, after B1 review): `frontend/lib/api.ts`, `frontend/lib/food.ts` (format + scale
helper), `frontend/lib/i18n/{nl,en}/food.ts`, `frontend/components/food/EstimateConfirm.tsx`, `Entries.tsx`,
`FoodView.tsx`; tests `frontend/tests/food/fixtures.ts`, `FoodDay.test.tsx`, a new `microsWordsParity.test.ts` (copy of
`photoWordsParity.test.ts:9-20`, reading this ADR), a decode test over `docs/adr/0041-fixtures/*.json`. Acceptance: three
states, lower bound wording, salt max line, estimate row toggle, amount edit scales, no micros on Vandaag; fixed meal
editor keeps, scales and shows item micros (V15).
**A1 app** (`mobile-implementer`, after B1 review, before or parallel-free with W1): `mobile/shared/.../api/FoodDto.kt`
(add `micros` BEFORE any shared fixture gains it: `FoodDecodeTest.kt:29` decodes strictly), `i18n/FoodDict.kt`,
`text/FoodText.kt`, `state/FoodForms.kt`, `mobile/ui/.../screens/food/FoodDay.kt`, `FoodAdd.kt`; tests `FoodDecodeTest`
(+ `0041-fixtures`), fixtures `mobile/shared/src/commonTest/fixtures/food-day.json`, `food-estimate.json`, a words parity
test, snapshots (`FoodUxFotoSnapshotTest` + a new `MicrosSnapshotTest`: none, partial, full, estimate row open).
Acceptance as W1; the designer reviews A1 first, W1 follows the approved app layout.

## Owner answers (2026-12-13)
- O1: vitamin D reference stays 5 µg (EU label).
- O2: fibre reference stays 30 g (Gezondheidsraad).
- O3: fixed meals carry micros in v1 (ruling V15; B1, W1 and A1 include it).
