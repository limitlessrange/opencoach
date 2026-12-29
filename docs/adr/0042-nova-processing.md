# ADR 0042: NOVA processing group and the day's ultra-processed share

Status: accepted (architect, 2026-12-13)

## Context
The owner (2026-12-13): show per food item which NOVA group it is, and at the end of the day how much ultra-processed
food (UPF) you had. Answers: (1) the day total is the share of the day's kcal from NOVA group 4, in %; (2) Open Food
Facts `nova_group` for scanned products, otherwise the model estimates the group (photo, Beschrijven, coach `log_food`)
and it is shown as an estimate; OFF wins over the model; (3) a small label per item in the day list and on the estimate
confirm, editable in the entry editor (user override); (4) built right after ADR 0041, same process.

**NOVA** (Monteiro et al.: "Ultra-processed foods: what they are and how to identify them", Public Health Nutrition
2019;22(5):936-941; FAO 2019 "Ultra-processed foods, diet quality, and health using the NOVA classification system";
cited from the architect's reading, not fetched in this session) sorts foods by the extent and purpose of processing:
1 unprocessed or minimally processed, 2 processed culinary ingredients, 3 processed foods, 4 ultra-processed food and
drink products. A dish freshly made from group 1 foods with group 2 ingredients counts as group 1. NOVA is a property of
the food, not of the quantity.

**OFF semantics:** `nova_group` is an integer 1..4 that OFF computes itself from the ingredient list and categories
(markers such as additives and industrial ingredients); it is absent when OFF cannot compute it (no ingredients).
Related fields (`nova_groups`, `nova_groups_tags` e.g. `en:4-ultra-processed-food-and-drink-products`,
`nova_groups_markers`) are not used. OFF's value is itself algorithmic; the owner ruled it wins.

What exists (read 2026-12-13; paths as ADR 0041: `core/` = `backend/core/src/main/kotlin/dev/opencoach/core/`,
`app/` = `backend/app/src/main/kotlin/dev/opencoach/app/`):
- OFF fetch asks `fields=code,product_name,product_name_nl,product_name_en,brands,serving_size,serving_quantity,nutriments`
  (`app/food/OpenFoodFactsClient.kt:157`, product `:41`, search-a-licious `:54`); `raw` is that node
  (`:98`). So **`nova_group` is NOT in any stored `food_product.raw` today**; it must be added to the fields. Cache read
  `app/persistence/JdbcFoodRepository.kt:200`; upsert overwrites `raw` (`:226-244`); 30-day refresh on use
  (`core/food/FoodProductService.kt:45-56,71`). An OFF entry POST reads the cache only (`core/food/FoodService.kt:273-279`).
- Estimate item `EstimatedItem` (`core/food/FoodEstimateService.kt:39-56`), parser `item()` `:299-323`, product merge
  `fromProduct()` `:274-297`, prompts/shapes/schemas `:432-519`. Entry records `core/food/FoodEntries.kt` (`FoodEntry`
  `:40`, `NewFoodEntry` `:95`, `EntryCommand` `:123`, `RecentItem` `:178`). Day rule `core/food/DayIntake.kt:69-90`.
- Coach: `log_food`/`set_fixed_meal` items `core/planner/ChatTools.kt:584-635`; card item map/parse
  `core/coach/CoachActions.kt:308-323,447-462`; apply `core/coach/CoachActionService.kt:181-222`; `get_food_day`
  `core/planner/CoachReads.kt:102-119` (entries: id, slot, name, amount, unit, kcal, proteinG).
- Latest migration: `V56__micronutrients.sql`.

## Decision

### 1. The value
- `enum class NovaSource { OFF, ESTIMATE, USER }`; `data class Nova(val group: Int, val source: NovaSource)` with
  `init { require(group in 1..4) }` (core `core/food/Nova.kt`). `Nova.of(group: Any?, source)` is the ONE cleaner for
  every source: an integral JSON number 1..4 (or the strings `"1"`..`"4"`, OFF) → `Nova`; anything else → null (unknown).
  A bad NOVA never refuses an item or an entry (as ADR 0041 V3) and adds no `INVALID_NUTRITION` field.
- Null = unknown, never "group 1". Group and source are always both set or both null.

### 2. Sources (one rule: OFF where OFF has it, else the model, else unknown; the person can always override)
| source | nova at create |
|---|---|
| ESTIMATE item from text, photo (model) | the model's group, source ESTIMATE |
| ESTIMATE item resolved to an OFF product (ADR 0029) | OFF's `nova_group` (source OFF) when the product has one, else the model's (ESTIMATE) |
| OFF entry (Zoeken, barcode, recent) | server: the cached product's `nova_group`, source OFF; client value ignored; none → null |
| PLANNED from a fixed meal | the fixed meal item's `nova`, copied as is |
| ESTIMATE / QUICK POST with a client `nova` (confirm list, coach card, recent re-add) | the client's `{group, source}`, cleaned (§1) |
| OWN, MEALIE, PLANNED from a recipe, GARMIN | null in v1 (the person may set it afterwards, except GARMIN) |

- OFF mapping (app, `OffNova`, pure, used on fetch AND on the cached-row read, like `OffMicros`): `PRODUCT_FIELDS`
  gains `nova_group`; read `raw.nova_group` through `Nova.of(.., OFF)`. `FoodProduct` gains `novaGroup: Int?`
  (core `core/food/FoodProduct.kt:21`); the cache read selects `(raw -> 'nova_group')::text AS nova_group`.
- **Stale cache (ruling N4):** `V57` marks every cached product without the key as stale
  (`UPDATE food_product SET fetched_at = fetched_at - interval '31 days' WHERE NOT (raw ? 'nova_group')`), so the next
  barcode or estimate lookup refetches it with the new fields (on use only, inside the existing OFF buckets). An OFF
  entry POSTed straight from a stale row (recent re-add) stays null until the person sets it.
- **Verification first (ruling N5, as ADR 0041 V14):** the backend batch's first step checks on two public products
  (one known group 4, e.g. a cola, one group 1, e.g. plain milk) that (a) v3 `/api/v3/product/<code>.json?fields=...,nova_group`
  returns `nova_group` as a JSON integer and (b) search-a-licious hits return it with `fields=`. If (b) fails: the upsert
  keeps the stored `raw->'nova_group'` when the new `raw` lacks it
  (`raw = CASE WHEN NOT (EXCLUDED.raw ? 'nova_group') AND food_product.raw ? 'nova_group' THEN EXCLUDED.raw || jsonb_build_object('nova_group', food_product.raw->'nova_group') ELSE EXCLUDED.raw END`),
  so a search never erases what a barcode fetch learned. The result is a dated note under N5 by the lead.

### 3. Schema: `V57__nova_group.sql` (next after V56; verify V57 is free on main at merge)
```sql
ALTER TABLE food_entry
    ADD COLUMN nova_group smallint NULL CONSTRAINT food_entry_nova_group_range CHECK (nova_group BETWEEN 1 AND 4),
    ADD COLUMN nova_source text NULL CONSTRAINT food_entry_nova_source_known CHECK (nova_source IN ('OFF', 'ESTIMATE', 'USER')),
    ADD CONSTRAINT food_entry_nova_pair CHECK ((nova_group IS NULL) = (nova_source IS NULL));
UPDATE food_product SET fetched_at = fetched_at - interval '31 days' WHERE NOT (raw ? 'nova_group');
```
- Two columns, not jsonb (ruling N3): one small integer with a fixed range is what a CHECK is for, and the day rule may
  later filter on it. Existing rows stay NULL; RLS and grants unchanged (columns added to a table keep both, as V56).
- `food_product`: no column (derived from `raw`, as ADR 0041 V5). `portion_nutrition`, `food_portion_memory`,
  `own_snapshot`, `food_own_product`: unchanged (NOVA is not per portion or per amount).
- `coach_profile.fixed_meals` (jsonb): each item gains an optional `"nova": {"group": 4, "source": "ESTIMATE"}`
  (absent = unknown), no migration; read through `Nova.of` (a bad stored value reads as unknown).

### 4. Model prompts and schemas (`EstimatePrompts`, `ChatTools`)
- Per item a required, nullable `nova` (ruling N6): schema fragment `"nova":{"type":["integer","null"]}` in `SCHEMA`
  and `PHOTO_SCHEMA` (add `"nova"` to each item's `required`, after `micros`); no `enum`/`minimum` (not every connection
  supports them on integers): the parser applies 1..4. `SHAPE`/`PHOTO_SHAPE` gain after micros: `"nova": 1 | 2 | 3 | 4 | null`.
  Cost: ~3 tokens per item.
- One sentence joins the four prompts (NL, EN), after the micros sentence:
  - NL: "Geef per onderdeel bij nova de NOVA-groep van het eten: 1 onbewerkt of weinig bewerkt (groente, fruit, vlees,
    vis, eieren, melk, rijst; ook een zelfgemaakt gerecht daarvan met olie, boter of zout), 2 keukeningrediënt (olie,
    boter, suiker, zout), 3 bewerkt (kaas, vers brood, groente in blik, gezouten noten) of 4 ultrabewerkt (frisdrank,
    chips, koek, snoep, gezoete ontbijtgranen, kant-en-klaarmaaltijden); null als je het niet weet."
  - EN: "For each item put in nova the NOVA group of the food: 1 unprocessed or minimally processed (vegetables, fruit,
    meat, fish, eggs, milk, rice; also a home-made dish of those with oil, butter or salt), 2 culinary ingredient (oil,
    butter, sugar, salt), 3 processed (cheese, fresh bread, canned vegetables, salted nuts) or 4 ultra-processed (soft
    drinks, crisps, biscuits, sweets, sweetened breakfast cereals, ready meals); null when you do not know."
- Parser: missing, not an integer 1..4 → null, never the item (§1). `fromProduct` (V7 analogue, ruling N2): the
  product's `novaGroup` wins as `Nova(g, OFF)`, else the item's model value.
- Coach `log_food` AND `set_fixed_meal` (ruling N9): each item gains an optional `"nova": {"type": ["integer","null"]}`
  with the description "optional: the NOVA group 1-4 of the food (4 = ultra-processed), null when unsure". Never a
  refusal. The card item map writes `"nova": {"group", "source"}`; the card parse reads it through `Nova.of`. Model
  values get source ESTIMATE. `edit_food_entry`: no `nova` (unchanged).
- Model-facing name `nova` grepped against the forbidden words of `BodyDataPrivacyEndToEndTest`,
  `DataMinimisationEndToEndTest` (`:329-337`) and `ManualEntriesLogPrivacyEndToEndTest` (2026-12-13): no hit.
- `FakeLanguageModel` (both) ESTIMATE_FOOD answers: one item with `nova: 4`, one with `nova: 7` (→ null), one without.

### 5. Write paths (delegation.md "A new field on an existing record"; invariant below)
**Invariant (ruling N7): NOVA describes the food, not the quantity. It never scales and never changes on an amount,
count, portion, unit, kcal, macro, name, slot or date edit; it changes only through an explicit choice of the person
(PATCH `nova`, fixed meal editor) or a coach `set_fixed_meal` rewrite. Group and source travel together.**

| # | path | file (server `grep -rn 'EstimatedItem(\|FoodEntry(\|NewFoodEntry(\|EntryCommand(\|\.copy(' core/src/main`) | nova |
|---|---|---|---|
| 1 | estimate item (text, photo) | `FoodEstimateService.item()` `:299` | model, ESTIMATE |
| 2 | estimate item → OFF product | `fromProduct()` `:274` | OFF if known, else model |
| 3 | portion memory on an estimate/coach item | `FoodPortions.kt:51` (`item.copy`) | kept |
| 4 | POST ESTIMATE | `FoodService.estimateEntry` `:301` | client, cleaned |
| 5 | POST QUICK | `quickEntry` `:292` | client, cleaned (only a recent re-add sends one) |
| 6 | POST OFF | `productEntry`/`fromProduct` `:273,:451` | server from cache |
| 7 | POST OWN, MEALIE, PLANNED recipe | `fromOwn` `:479`, `fromRecipe` `:442` | null |
| 8 | POST PLANNED fixed meal | `fixedEntries` `:237` | item's, as is |
| 9 | PATCH, every recompute (`recomputedRecipe`, `recomputedProduct`, `recomputedOwn`, `editedFree`) | `patched` `:155-168` | stored kept (never re-derived from the product) unless the body has `nova` |
| 10 | PATCH with `nova` | `patched` | `{group}` → `Nova(group, USER)`; `{group: null}` → null; GARMIN: ignored |
| 11 | coach edit card preview | `previewUpdate` `:143-152` (`existing.copy`) | as PATCH (kept) |
| 12 | copy "Ook vandaag" (F20) | `FoodCopy.copyOf` `:40`; QUICK fallback `quick()` `:58` | kept in both |
| 13 | recent list | `FoodService.recent` `:184-220` | newest entry's |
| 14 | coach `log_food` → FOOD_LOG card → apply | `ChatTools.foodItem` `:608`, `CoachActions` `:308,:447`, `CoachActionService.logFood` `:181` | model, ESTIMATE, passed to POST ESTIMATE |
| 15 | coach `set_fixed_meal` → FIXED_MEAL card → apply | `ChatTools` `:584`, `CoachActionService.saveFixedMeal` `:213` | model, ESTIMATE (a USER choice on a replaced item is lost; the rewrite is the coach's, confirmed by the person's tap) |
| 16 | coach `edit_food_entry` | `HubTools.kt:203`, `editFood` `:301` | unchanged |
| 17 | `PUT /api/coach/profile` fixed meals | `CoachProfileController.kt:271`, `JdbcCoachProfileRepository.kt:155,179` | items' `nova` cleaned (§1; never 400, not in `isValid()`); GET returns it |
| 18 | `estimate-macros` (F32/F34) bodies | web `lib/api.ts:3590`, app `SettingsForms.kt:815` | body sends `nova: null`; the client keeps the item's |
| 19 | client estimate confirm: Aanpassen (amount, kcal, count, unit, name) | web `EstimateConfirm.tsx`, app `FoodForms.kt:506,602` | kept; POST carries it |
| 20 | client recent re-add | web `lib/food.ts:258`, app `FoodStores.kt:1161` | ESTIMATE/QUICK send the item's; OFF server; others none |
| 21 | client "Maak dit je vaste" (entries → items) | web `lib/fixedMeals.ts:43`, app `text/FixedMealItems.kt` | each entry's kept |
| 22 | client fixed meal editor | web `lib/fixedMeals.ts:70`, app `FixedMealItems.kt:35` | amount/unit edit keeps; a pick sets USER; a hand-typed item has none until picked |
| 23 | GARMIN sync rows | `GarminClientDataSource` | null, not settable |

- `EntryCommand` gains `nova: Nova?` (POST) and `novaEdit: NovaEdit?` (PATCH; `data class NovaEdit(val group: Int?)`,
  null = unchanged, `group` null = clear). `FoodEntry`, `NewFoodEntry`, `EstimatedItem`, `RecentItem`, `IntakeEntry`
  gain `nova` (`IntakeEntry`: group only).

### 6. REST contract (additive, nullable; examples in `docs/adr/0042-fixtures/`)
- Estimate item: `nova: {group: 1..4, source: "OFF"|"ESTIMATE"} | null` (`estimate-photo.json`).
- Entry (day, POST 201, PATCH 200, copy, every response with an entry): `nova: {group, source: "OFF"|"ESTIMATE"|"USER"} | null`
  (`entry.json`). Recent item: `nova` likewise.
- `POST /api/food/entries`: `nova: {group, source}` read for ESTIMATE and QUICK only (`entry-post-estimate.json`), cleaned;
  an unreadable value → stored null, never 400. OFF: server. Other sources: ignored.
- `PATCH /api/food/entries/{id}`: `nova: {group: 1..4}` sets it with source USER (`entry-patch-nova.json`);
  `nova: {group: null}` clears it (`entry-patch-nova-clear.json`); absent or `nova: null` = unchanged; a group that
  is not an integer 1..4 → `400 INVALID_PARAMETER` (a client bug: the UI offers only valid options). Any `source` in a
  PATCH body is ignored. GARMIN entries: ignored (only `hidden`, as before).
- `PUT/GET /api/coach/profile`: `fixedMeals[].items[].nova: {group, source} | null`.
- Day (`GET /api/food`): new `nova` (`food-day-partial.json`, `food-day-full.json`, `food-day-none-known.json`):
  `{state: "NONE"|"PARTIAL"|"FULL", counted, kcal, knownKcal, upfKcal, percent|null, knownPercent}`; **null** when the
  intake source is not GARMINCOACH (GARMIN, NONE; a day of only 0 kcal is NONE already, `DayIntake.kt:71`).
- Product responses (`/api/food/products`, barcode) are unchanged in v1 (the label shows after saving).
- `totals`, `remaining`, the target, the week balance and `micros` never change.

### 7. The day number (owner answer 1, ruling N8)
- Counted entries = as ADR 0041: intake GARMINCOACH, not hidden, not invalid. `kcal` = their kcal sum (= `totals.kcal`);
  `knownKcal` = the sum over those with a known group; `upfKcal` = the sum over group 4. Sums 1 decimal on the wire.
- `percent` = round-half-up(100 x upfKcal / kcal), whole; null when `knownKcal` = 0. `knownPercent` = round-half-up(100 x
  knownKcal / kcal). Both are clamped to **1..99 while strictly between 0 and the whole** (a little UPF never reads 0 %,
  a not-quite-complete day never reads 100 %).
- `state`: NONE when `knownKcal` = 0; FULL when every counted entry with kcal > 0 knows its group; else PARTIAL
  (server-decided: clients never compare kcal sums).
- Unknown ≠ 0 (as ADR 0041 §7): in PARTIAL, `percent` is a LOWER bound (unknown kcal may be UPF), shown with "minstens".
  The upper bound is not shown in v1.
- A 0-kcal entry (water, black coffee, cola zero) moves nothing, whatever its group: the owner chose a kcal share.
- Reference values (both clients' tests pin them, tolerance 0): partial fixture 13900/571 = 24.34 → 24, 49100/571 = 85.99 → 86;
  full 13900/399 = 34.84 → 35, 100; half-way upf 1 / kcal 8 = 12.5 → 13; clamp low upf 2 / kcal 483 = 0.41 → 1; clamp
  high upf 481 / kcal 483 = 99.59 → 99; none: percent null, knownPercent 0. (Only the server computes; clients pin
  that they show the server's number.)

### 8. Clients (app first, the web follows, ADR 0028; layout is the designer's)
- **Item label (chip)**: `food.nova.chip` ("NOVA 4") for OFF and USER, `food.nova.chipEstimate` ("± NOVA 4") for
  ESTIMATE; no chip when null. Spoken: `food.nova.spoken` / `food.nova.spokenEstimate` with the group name. Neutral tone
  for every group: group 4 never red or a warning colour, no moral words (ruling N11, as ADR 0041 V13).
- **Day list row**: the chip in the row's note line (next to "schatting" etc.), part of the row's accessible name; not on
  GARMIN rows.
- **Estimate confirm list** (Beschrijven, photo): the chip per item, read-only; Aanpassen keeps it (§5 row 19).
- **Entry editor**: a field `food.nova.field` with a single-choice control of five options: 1-4 (each `food.nova.option`
  "4 · Ultrabewerkt") and `food.nova.unknown`; under it `food.nova.from.<source>` for the stored value; saving sends
  `nova` in the PATCH only when the choice differs from the stored group. Then the disclosure `food.nova.explainToggle`
  with `food.nova.explainIntro` and `food.nova.explain.1..4`. Placed after the nutrition fields, before the micros block.
  Not for GARMIN entries.
- **Fixed meal editor**: the same control per item (row 22); "Maak dit je vaste" keeps each entry's.
- **Day view (Eten)**: a section `food.nova.title` AFTER the meal list (and the Garmin groups and "Niet alles
  ingevuld"), directly BEFORE the "Vitamines en mineralen" section; open, no disclosure. Content by state:
  FULL: `food.nova.share` (or `food.nova.zeroFull` when `percent` = 0) + `food.nova.coverageAll`; PARTIAL:
  `food.nova.atLeast` (or `food.nova.zeroPartial` when `upfKcal` = 0) + `food.nova.coverage`; NONE: only
  `food.nova.none`. One bar (micros look: 4 dp / 4 px, track surface2) filled to `percent`, hidden from screen readers
  (the line says it); not drawn in NONE or when `percent` = 0. Foot: the explain disclosure and `food.nova.source`. No
  section when `nova` is null. Not on Vandaag, Week, Dagdoel or coach cards.
- **Accessibility**: chip text ≥ 4.5:1, never colour alone (the estimate differs by "±" text); the editor control is a
  labelled radio group (one stop, arrows move; app: selected state announced), each target ≥ 44 pt/px; the explain
  toggle has expanded/collapsed state and a chevron icon (never a typed character). Focus: a pick keeps focus on the
  picked option; the explain toggle keeps focus on itself; save and errors follow the editor's existing focus table.
- Number format: whole %, " %" as ADR 0041.
- Words (both clients; NL / EN; verbatim; parity tests parse this table, from the line starting `- Words (both clients`;
  the foundation commit runs `node tools/words.mjs docs/adr/0042-nova-processing.md --section 8 --web frontend/lib/i18n
  --web-file nova --app mobile/shared/src/commonMain/kotlin/dev/opencoach/mobile/i18n/NovaDict.kt` after adding the
  markers by hand, retro 039 item 5):

| key | NL | EN |
|---|---|---|
| food.nova.title | Ultrabewerkt eten | Ultra-processed food |
| food.nova.share | {pct} % van je kcal kwam uit ultrabewerkt eten | {pct} % of your kcal came from ultra-processed food |
| food.nova.atLeast | Minstens {pct} % van je kcal kwam uit ultrabewerkt eten | At least {pct} % of your kcal came from ultra-processed food |
| food.nova.zeroFull | Geen ultrabewerkt eten op deze dag | No ultra-processed food on this day |
| food.nova.zeroPartial | Geen ultrabewerkt eten bij wat bekend is | No ultra-processed food in what is known |
| food.nova.coverage | NOVA-groep bekend voor {pct} % van je kcal | NOVA group known for {pct} % of your kcal |
| food.nova.coverageAll | NOVA-groep bekend voor al je kcal | NOVA group known for all your kcal |
| food.nova.none | Nog geen NOVA-groep bekend voor deze dag. Die komt mee met eten dat je met een foto of beschrijving logt of scant; je kunt hem ook zelf kiezen bij een item. | No NOVA group known for this day yet. It comes with food you log from a photo or a description, or scan; you can also choose it yourself on an item. |
| food.nova.source | NOVA-indeling volgens Monteiro e.a., van Open Food Facts of geschat. | NOVA classification after Monteiro et al., from Open Food Facts or estimated. |
| food.nova.chip | NOVA {group} | NOVA {group} |
| food.nova.chipEstimate | ± NOVA {group} | ± NOVA {group} |
| food.nova.spoken | NOVA-groep {group}, {name} | NOVA group {group}, {name} |
| food.nova.spokenEstimate | NOVA-groep {group}, {name}, geschat | NOVA group {group}, {name}, estimated |
| food.nova.field | NOVA-groep | NOVA group |
| food.nova.option | {group} · {name} | {group} · {name} |
| food.nova.unknown | Onbekend | Unknown |
| food.nova.from.OFF | Van Open Food Facts | From Open Food Facts |
| food.nova.from.ESTIMATE | Geschat | Estimated |
| food.nova.from.USER | Door jou gekozen | Chosen by you |
| food.nova.group.1 | Onbewerkt | Unprocessed |
| food.nova.group.2 | Keukeningrediënt | Culinary ingredient |
| food.nova.group.3 | Bewerkt | Processed |
| food.nova.group.4 | Ultrabewerkt | Ultra-processed |
| food.nova.explainToggle | Wat zijn de NOVA-groepen? | What are the NOVA groups? |
| food.nova.explainIntro | NOVA deelt eten in vier groepen in, naar hoe sterk het bewerkt is. | NOVA sorts food into four groups by how much it is processed. |
| food.nova.explain.1 | 1 Onbewerkt of weinig bewerkt: groente, fruit, vlees, vis, eieren, melk, rijst en wat je daar zelf van kookt. | 1 Unprocessed or minimally processed: vegetables, fruit, meat, fish, eggs, milk, rice and what you cook from them yourself. |
| food.nova.explain.2 | 2 Keukeningrediënten: olie, boter, suiker en zout. | 2 Culinary ingredients: oil, butter, sugar and salt. |
| food.nova.explain.3 | 3 Bewerkt: met zout, suiker of olie gemaakt of bewaard, zoals kaas, vers brood en groente in blik. | 3 Processed: made or preserved with salt, sugar or oil, such as cheese, fresh bread and canned vegetables. |
| food.nova.explain.4 | 4 Ultrabewerkt: in de fabriek gemaakt met stoffen die je thuis niet gebruikt, zoals frisdrank, chips, koek, snoep en kant-en-klaarmaaltijden. | 4 Ultra-processed: made in a factory with ingredients you would not use at home, such as soft drinks, crisps, biscuits, sweets and ready meals. |

- Placeholders: `{pct}` whole number (each client's percent formatter of ADR 0041, e.g. NL "24", EN "24"); `{group}` the
  digit 1-4; `{name}` the `food.nova.group.<n>` text in the shown language ("4 · Ultrabewerkt", "NOVA group 4,
  Ultra-processed, estimated").

### 9. Coach (ruling N10)
v1: NOVA never enters coach input (`CoachContext`, `get_food_day` `CoachReads.kt:102-119`, the daily note, the planner).
The coach only WRITES it (`log_food`, `set_fixed_meal`). Why: no coach behaviour is designed for it (when to mention it,
which words, how not to moralise), ADR 0041 V11 kept the sibling field out for data minimisation, and a UPF remark is a
nutrition-advice surface that needs its own design. Open question O1.

## Out of scope (v1)
NOVA on own products (the OWN form); for Mealie recipes; an upper bound
of the share; week/trend views, push and coach advice; per-group kcal breakdown; NOVA in `estimate-macros`; a Functies
switch (it is part of Eten, ADR 0033).

## Consequences
- Every estimate and scanned product now carries a NOVA group where known; the day shows an honest lower-bound UPF share.
- OFF requests ask one more field; cached products without it are refetched once, on use.
- The share ignores 0-kcal drinks by definition (owner's kcal choice); Garmin days show no section.
- Model NOVA on borderline foods (bread, ham, yoghurt) is noisy; the ± chip and the override handle that.

## Rulings
- **N1:** `nova` = `{group 1..4, source OFF|ESTIMATE|USER}` or null (unknown); one cleaner `Nova.of`; never a reason to refuse.
- **N2:** OFF wins over the model for a product-resolved estimate item and for OFF entries (owner answer 2).
- **N3:** `food_entry.nova_group smallint` + `nova_source text`, CHECKs for range, set and pair; V57.
- **N4:** V57 marks cached products without `nova_group` stale; no backfill of entries.
- **N5:** the backend verifies OFF's field on the product and search APIs first; the upsert merge applies if search lacks it.
- **N6:** the model returns `nova` as a nullable integer per item; bounds in the parser.
- **N7:** the invariant of §5: never scaled, never re-derived, changed only by the person (or a coach fixed-meal rewrite).
- **N8:** the day share of §7 (kcal of group 4 / counted kcal, round-half-up, clamp 1..99 between the ends, lower bound
  when partial, state server-side).
- **N9:** `log_food` and `set_fixed_meal` accept an optional `nova` (ESTIMATE); `edit_food_entry` never touches it.
  An item the chat gives without a group gets it from the separate facts call of ADR 0041 V19 (ESTIMATE as well).
- **N10:** no NOVA in any coach input in v1.
- **N11:** neutral look for every group; no warning colour or deficit/moral words.
- **N12:** PATCH `nova: {group}` sets USER, `{group: null}` clears, absent = unchanged, invalid = 400 INVALID_PARAMETER.

## Verification
- Backend (`./gradlew build test --rerun`): `NovaTest` (`Nova.of`: 1..4 ints and strings, 0, 5, 2.5, "x", null → unknown);
  `FoodEstimateServiceTest` (parse, bad nova keeps the item, schemas/shapes contain `nova`, all four prompts contain the
  sentence, OFF product wins, model fills when OFF has none); `DayIntakeRuleTest` (the §7 reference values, hidden/invalid
  excluded, 0-kcal entry, GARMIN/NONE → null, state FULL with a 0-kcal unknown entry); `FoodServiceTest` and
  `FoodCopyTest` (every row of §5 1-13: kept on amount/count/unit/kcal/name edits for each source, OFF PATCH not
  re-derived, PATCH set/clear/absent, QUICK fallback keeps, fixed meal log copies); `CoachHubToolsTest` (log_food and
  set_fixed_meal nova optional, never refused, cards carry it); `OpenFoodFactsClientTest` (`nova_group` in the fields,
  int/string/absent/out of range, cached-row path); `NovaMigrationTest` (V57 columns, CHECKs reject 0, 5, a group without
  source; stale UPDATE only on rows without the key); `FoodEndToEndTest` (POST ESTIMATE/QUICK round trip, OFF
  server-computed, PATCH 400, day block equals the three fixtures' shapes); `CoachReadsTest` (`get_food_day` keys
  unchanged); `DataMinimisationEndToEndTest` gains forbidden `"nova_group"`, `"nova_source"`, `"novaSource"`,
  `"upfKcal"` with a stored NOVA entry in the scenario; `CrossUserIsolationTest` unchanged and green.
- Fixture readers (P3; `grep -rl '"offAttribution"'` and `'"editable": '` over `tools/fixtures backend/*/src/test
  docs/adr mobile/shared/src/commonTest frontend/tests`, 2026-12-13): day files `tools/fixtures/*/GET_food.json` (12),
  `docs/adr/0033-fixtures/food-*.json` (3, read strictly by `OnboardingWebTestBase`), `docs/adr/0041-fixtures/food-day-*.json`
  (2, read by `FoodEndToEndTest` and the clients), 43 app fixtures under `mobile/shared/src/commonTest/fixtures`, web
  `frontend/tests/food/fixtures.ts`; readers `FoodEndToEndTest`, `OwnProductEndToEndTest`, `FoodServiceTest`,
  `OnboardingWebTestBase`, `FoodDecodeTest`, `FoodDay.test.tsx`, the micros tests listed by `grep -rln '0041-fixtures\|adr41-'`.
  The backend shape test regenerates the 0033 and 0041 day fixtures and the `_base` ones with `nova` in ONE round before
  the clients start (retro 039 item 4).
- Clients: words parity tests for §8; strict decode of every `0042-fixtures` file; snapshots of NONE/PARTIAL/FULL, a day
  row with OFF, ESTIMATE and USER chips, the editor control, the estimate confirm chips; a real run on the owner's iPhone
  (photo of a plate with a can of cola).

## Tasks (one heavy job at a time; builders run only their test classes, the lead the full verification)
**F0 foundation** (lead): words markers + `tools/words.mjs` for both clients; `tools/fixtures/food-nova/GET_food.json`
byte-copy of `food-day-partial.json` after B1's shape test.
**B1 backend** (`backend-implementer`; core then app, B1a/B1b as retro 039): §1-§7 and §9. First step N5, reported. Files:
`core/food/Nova.kt` (new), `FoodEstimateService.kt`, `FoodEntries.kt`, `FoodProduct.kt`, `DayIntake.kt`, `FoodService.kt`,
`FoodCopy.kt`, `FoodPortions.kt`, `core/planner/ChatTools.kt`, `FixedMeals.kt`, `core/coach/CoachActions.kt`,
`CoachActionService.kt`; app `V57__nova_group.sql`, `JdbcFoodRepository.kt`, `OpenFoodFactsClient.kt` (+ `OffNova`),
`JdbcCoachProfileRepository.kt`, `web/FoodResponse.kt`, `web/FoodController.kt`, `web/CoachProfileController.kt`;
`garmin-stub/.../OpenFoodFacts.kt` (`nova_group` on the stub products, one without); both `FakeLanguageModel`s.
**A1 app** (`mobile-implementer`, after B1 review; one screen group per brief, retro 039 E3): A1a day section + row chip
(`FoodDto.kt` first, `FoodDay.kt`, a new `NovaParts.kt`), A1b estimate confirm + entry editor + fixed meal editor
(`FoodAdd.kt`, `EntryEditor.kt`, `FixedMealPages.kt`, `FoodForms.kt`, `FoodStores.kt`, `FixedMealItems.kt`, `SettingsForms.kt`).
**W1 web** (`frontend-implementer`, after A1's design review; the same two groups): `lib/api.ts`, `lib/food.ts`,
`lib/fixedMeals.ts`, `lib/i18n/{nl,en}/nova.ts`, `components/food/{Entries,EstimateConfirm,FoodView}.tsx`, a new
`components/food/Nova.tsx`, `components/settings/FixedMealsGroup.tsx`; a `novaWordsParity.test.ts` and a decode test over
`docs/adr/0042-fixtures/*.json`. A guard a fix round adds in one client becomes a ruling line here before the other's brief (P2).

## Lead amendments after B1 (2026-12-13)
- N5 result: OFF v3 product (5449000000996 → 4, 8710400058519 → 1) and search-a-licious hits return `nova_group` as a
  JSON integer, absent when unknown. The upsert merge is not needed and not built.
- N13: a day whose counted entries all have 0 kcal is GARMINCOACH, so `nova` is a block with state NONE, `kcal` 0,
  `percent` null (not null). Clients show `food.nova.none` for it, as for any NONE block.
- N14: `nova.counted` = the number of counted entries (Int).
- N15: PATCH: `nova` not an object → 400 INVALID_PARAMETER; `{}` or an object without `group` = unchanged; `group`
  present and not an integer 1..4 → 400. The 400 is decided in the controller.
- N16: POST ESTIMATE/QUICK `nova` is `{group, source}` as the client sent it (a recent re-add keeps OFF or USER); a
  missing or unknown source stores null. `Nova.of` accepts the digit strings "1".."4" for every source.
- N17 (after A1a review): clients draw NO day section for a block whose `state` they do not know (a future code), as for
  a missing block; FULL/PARTIAL without `percent` (malformed) reads as NONE. An unknown entry `source` shows no chip and
  is never sent back (POST sends `nova: null`). The bar keeps the micros sliver floor (1 % draws 2 %).
- N18 (after A1b code review; corrected after the A1 fix round): §5 row 20 reads: a recent re-add of an ESTIMATE or
  QUICK item sends the item's `{group, source}`; OFF never; OWN and recipe items none. A recipe-less PLANNED/MEALIE
  recent is not offered for a quick re-add at all (the server maps it to MEALIE; `canQuickAdd` false), so it sends nothing. In the fixed meal editor, picking the group the item opened with restores the item's
  original `{group, source}` (no change, no USER).
- N19 (after the A1 design review; both clients): day section order = share line, bar, coverage line, explain, source
  (the bar sits under the number it draws). The estimate-confirm chip sits inline at the end of the item's note line,
  as on the day row. The selected option of the NOVA control uses the app's selection accent (the same for every group;
  N11 holds: no colour per group). Long option labels break only at curated points (soft hyphens: on·be·werkt,
  ultra·bewerkt, keuken·ingrediënt(en)). Explain rows weight the part up to the colon.
- N20 (design review S3): the fixed meal editor shows each item's NOVA as one disclosure row ("NOVA-groep" + the
  chosen option, chevron) that opens the same radio group; the explain disclosure appears once per page, after the
  item list. The entry editor keeps the open radio group with its explain disclosure, indented with the field.
- N21 (after the W1 reviews; both clients): in the entry editor the NOVA field sits AFTER the meal (slot) picker and
  before the micros block (the slot is edited often, NOVA rarely). The day bar fill is neutral (ink3), never the food
  colour. The share number is weighted (640, ink) as in micros; the NONE sentence uses the foot style. The radios are
  disabled while a save is in flight. A recent item opened in the quick form (prefill, not the "+") sends no `nova`.
  The web control shows real radio marks (ring ink3, selected: accent ring + dot, 640), not a segmented slab.
- N22 (final review): a PARTIAL block without a finite `knownPercent` (malformed; the server always sends it) reads as
  NONE in both clients. The web does this (770a59fb); the app follows (`knownPercent: Int?`), recorded in
  next-levels.md. Soft hyphen points: the app uses onbe·werkt, the web on·be·werkt; both break only inside the word.
- N23 (cleanup 1, 2026-12-14): disabled radios (a save in flight) draw at 0.6 opacity in both clients. Web
  forced-colors: the checked mark keeps ring and dot in `Highlight`.

## Amendment 2026-12-26 (issue #238): the group before you add a product
`FoodProductResponse` gains `nova: {group, source: "OFF"} | null`: the `novaGroup` of an Open Food Facts product; an own
product is always null. An older server sends no field: no chip. Contract example: `0042-fixtures/product.json`. Both
clients show the chip of section 8 on product search rows and on the rows of "Eerder toegevoegd", at the end of the
second line and part of the row's one accessible name, and in a product's amount step on a line of its own under name and
brand, so a scanned product shows it too. Same words, same neutral tone (N11). Not on Mealie recipes, saved meals or own
products, also not on a recent row of one whose group a person set; week views and the coach stay out (N10 stands).

## Owner answers (2026-12-13)
- O1 (coach names the UPF share): not in v1 (N10 stands).
- O2 (0-kcal drinks outside the share): fine as ruled; the item still shows its chip. No separate line.
