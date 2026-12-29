# Backlog batch 4 brief: food (draft kept on the device, alcohol, own products and the fixed-meal items)

- Status: **binding brief** (architect, 2026-12-03). Backlog plan §4 batch 4: B9, B15, B8 (B8 last, largest).
- Rulings (the source; this file only lists who does what and where):
  - **B9** the unsent describe text survives a process kill: ADR 0022 **F26** (amends F17.3), ADR 0029 **P3** (the photo
    is never written to the device).
  - **B15** alcohol as its own nutrient: ADR 0022 **F27** (S1 energy balance 4/4/9/7, OFF `alcohol_100g` is % vol).
  - **B8** own products per 100 g/ml and the fixed-meal items: ADR 0022 **F28** (+ the `OWN` row in §1), ADR 0030
    **PO3** (portions of OWN entries).
- **Schema:** `V40__alcohol.sql` (F27.1), `V41__own_products.sql` (F28.1). Batch 5 starts at V42.
- **REST:** additive only. New: `GET/POST /api/food/own-products`, `PUT/DELETE /api/food/own-products/{id}`, source
  `OWN` on `POST /api/food/entries`. New nullable fields: `alcoholG` (entries, totals, per100, estimate items, recent
  items, fixed-meal items), `ownProductId` (entries, recent items, products), `source` on products. Changed meaning:
  the barcode lookup answers the user's own product first (F28.3); a PATCH with `kcal` replaces five values (F27.5).
  **Backend and both clients ship together** (as F23.5): an old client cannot log an own product a scan returns, and
  an old client's kcal edit of a beer with carbs would clear its alcohol and fail the balance.
- **Words:** all in ADR 0022 **§10** (both clients: the food dictionaries; the app's fixed-meal editor reads them from
  `lang.food`). Changed rows: `food.macros.line`, `food.amount.preview` (optional `{alcohol}` part). New rows (24):
  `food.part.alcohol`, `food.quick.alcohol`, `error.INVALID_NUTRITION.alcohol` (B15); `food.entry.note.OWN`,
  `food.own.title`, `food.own.new`, `food.own.formTitle`, `food.own.brand`, `food.own.barcode`, `food.own.unit`,
  `food.own.per100`, `food.own.labelHint`, `food.own.saved`, `food.own.edit`, `food.own.deleteNote`,
  `error.INVALID_NUTRITION.kcalPer100`, `error.INVALID_NUTRITION.macroPer100`, `error.INVALID_NUTRITION.barcode`,
  `error.BARCODE_TAKEN`, `error.OWN_PRODUCT_LIMIT`, `error.OWN_PRODUCT_NOT_FOUND`, `food.fixedItems.title`,
  `food.fixedItems.total`, `food.fixedItems.remove` (B8). B9 has no words. The F15.8 fixed-meal table is NOT touched
  (both parity tests count exactly 12 rows there), and no 3-cell table may be added anywhere after F15.8: the web test
  `foodWordsParity.test.tsx` reads every such row from F15.8 to the end of the file. Until a client copies the rows,
  its `FoodWordsParityTest` (app) / `foodWordsParity.test.tsx` (web) fails on this branch; its words commit turns it
  green.

## Order and parallelism

Three builders in parallel, each in its own worktree; the clients build against the fixture server (REST is fixed by
the rulings), so they do not wait for the backend.
- Backend: B15 (V40) → B8 (V41), each its own commit. B9 has no backend part.
- Web and app: B9 → B15 → B8, each its own commit (words with the item that uses them).
- Fixtures (`tools/fixtures/`): the **web builder** adds them (one owner, no conflicts); the app builder uses them.
- Merge order at integration: backend, web, app, then one full verification on the merged tree (ship together).

## Backend (`backend/`, backend-implementer)

Read first: `agent-os/standards/` (persistence, testing, multi-user), ADR 0019 (RLS, no `user_id` default), ADR 0022
F27/F28, ADR 0030 PO3.

**B15 alcohol (F27).**
1. `V40__alcohol.sql`: `ALTER TABLE food_entry ADD COLUMN alcohol_g numeric NULL CHECK (alcohol_g IS NULL OR alcohol_g >=
   0)`; `ALTER TABLE food_product ADD COLUMN alcohol_per_100 numeric NULL`; the backfill
   `UPDATE food_product SET alcohol_per_100 = round((raw->'nutriments'->>'alcohol_100g')::numeric * 0.789, 1) WHERE
   jsonb_typeof(raw->'nutriments'->'alcohol_100g') = 'number' AND (raw->'nutriments'->>'alcohol_100g')::numeric > 0 AND
   (raw->'nutriments'->>'alcohol_100g')::numeric <= 100`. Comment header in the V33 style.
2. S1: `core/.../food/NutritionValidator.kt:9` `NutritionCandidate` + `alcoholG: Double? = null`; `NutritionField` +
   `ALCOHOL("alcohol")`; `check` (`:80-114`): the alcohol checks after fat, the 7·alcohol term in the balance, and on a
   `macrosUnknown` verdict the callers null alcohol too. Callers that build candidates: `FoodService.validated`
   (`FoodService.kt:406-412`), `FoodEstimateService.kt:229, :279-285, :296-303`, `ChatTools.kt:600-614`,
   `FixedMeals.kt:46`.
3. Model: `Per100` (`FoodProduct.kt:7`) + `alcoholG`; `FoodEntry`/`NewFoodEntry`/`RecentItem` (`FoodEntries.kt:27, :74,
   :145`) + `alcoholG`; `EntryCommand` (`:96`) + `alcoholG`; `PortionNutrition` (`:10`) + `alcoholG` (times/scaled/of);
   `IntakeEntry`/`DayIntake` (`DayIntake.kt:4, :23`) + `alcoholG`, summed like a macro in `sum` (`:64`), null for the
   GARMIN branches; `EstimatedItem` (`FoodEstimateService.kt:39`) + `alcoholG` (fixed-meal items reuse it).
4. Sources: `OpenFoodFactsClient.kt:102-107` reads `alcohol_100g` (% vol × 0.789, 0 < v ≤ 100, else null);
   `FoodService.fromProduct` (`:387-403`) scales it; QUICK/ESTIMATE take the command's value (`:249-268`), `editedFree`
   (`:328-360`) replaces five values when `kcal` is in the body (F12.3 as amended); `fixedEntries` (`:207-217`) copies the
   item's; `FoodCopy.copyOf` (`FoodCopy.kt:40-57`) keeps it; the JDBC adapter (`JdbcFoodRepository.kt:87-200`) reads and
   writes `alcohol_g` and `alcohol_per_100`; `portion_nutrition` jsonb carries `alcoholG` (absent = null).
5. Estimate: `EstimatePrompts` (`FoodEstimateService.kt:380-473`): `alcohol` in `SCHEMA`, `PHOTO_SCHEMA`, `SHAPE`,
   `PHOTO_SHAPE`, and the F27.4 sentence (verbatim) in `NL`, `EN`, `PHOTO_NL`, `PHOTO_EN`; the parser reads it.
   `app/.../coach/model/FakeLanguageModel.kt:36`: every ESTIMATE_FOOD item carries `"alcohol": null`; a text containing
   "bier" or "beer" answers one item `{"name": "Pils", "amount": 500, "unit": "ml", "kcal": 215, "protein": 2.5, "carbs":
   18, "fat": 0, "alcohol": 19.7, …}`.
6. Coach tools: `ChatTools.kt:782-805` (`log_food`) and `:827-840` (`set_fixed_meal`) item schemas + optional `alcoholG`
   with the F27.4 description; `HubTools.kt:160-175, :287-294` (`edit_food_entry`) + `alcoholG`, a new kcal replaces
   five values. Fixed-meal JSON: `CoachProfileController.kt:50-71, :162-165, :253-283` and
   `JdbcCoachProfileRepository.kt:147-170` carry `alcoholG` (absent = null). `CoachReads.foodDay` (`CoachReads.kt:88-101`)
   and `CoachContext` stay WITHOUT alcohol (F27.7).
7. REST: `FoodResponse.kt` `Per100Response` (`:23`), `FoodTotalsResponse` (`:84`), `FoodEntryResponse` (`:90`),
   `RecentItemResponse` (`:159`), `FoodEstimateItemResponse` (`:277`) + `alcoholG`; `FoodController.kt:36` `FoodEntryBody`
   + `alcoholG`.
8. Stub: `garmin-stub/.../OpenFoodFacts.kt:71-84` writes `alcohol_100g` when set; add one beer product (unit ml,
   `serving_size` "1 flesje (300 ml)", kcal 43, protein 0.5, carbs 3.6, fat 0, alcohol 5.0) so `backend-stub` shows it.
9. Tests (F27.8), at least: `NutritionValidatorTest` (`a pils with its alcohol balances`, `a pils without alcohol is
   rejected when entered and kept kcal-only when estimated`, `negative alcohol is refused`, `more alcohol energy than
   kcal is refused`) and the S1 property test's oracle with the 7·alcohol term; `OpenFoodFactsClientTest` (`alcohol in
   percent by volume becomes grams per 100`, `an unusable alcohol value is unknown`); a V40 migration test (number
   converted, string stays null); `FoodEstimateServiceTest` (`every schema and shape names alcohol`, `every prompt asks
   for alcohol grams`); `FoodEstimateEndToEndTest` (`a beer keeps its carbs and alcohol`); `DayIntakeRuleTest` (`alcohol
   is summed and stays null without any`); `FoodServiceTest` (`a kcal edit without alcohol clears it`, `a count edit
   scales alcohol`); `FoodCopyTest` (`a copy keeps alcohol`); fixed-meal round trip with `alcoholG`;
   `DataMinimisationEndToEndTest` (`no coach request carries the alcohol grams of a stored beer`).

**B8 own products (F28).**
1. `V41__own_products.sql`: `food_own_product` exactly as F28.1 (copy the V33 RLS/grant block; `CHECK` constraints
   for barcode `~ '^[0-9]{6,14}$'`, unit, kcal 0..900, the four macros null or 0..100); `CREATE UNIQUE INDEX
   food_own_product_barcode_idx ON food_own_product (user_id, barcode) WHERE barcode IS NOT NULL`; on `food_entry`:
   drop the V21 inline source CHECK (confirm its catalog name, expected `food_entry_source_check`) and add it back with
   `'OWN'`; `own_product_id bigint NULL`, `CONSTRAINT food_entry_own_product_fk FOREIGN KEY (user_id, own_product_id)
   REFERENCES food_own_product (user_id, id) ON DELETE SET NULL (own_product_id)`; `own_snapshot jsonb NULL`;
   `CONSTRAINT food_entry_own_snapshot CHECK (source <> 'OWN' OR own_snapshot IS NOT NULL)`.
2. Core: `FoodSource` (`FoodModels.kt:10`) + `OWN`; `OwnProduct` (id, name, brand, barcode, unit, per100 with non-null
   kcal); port `OwnProductRepository` in `core/.../port/FoodPorts.kt` (list, find, byBarcode, count, insert, update,
   delete; every call names the user); `OwnProductService` (`core/.../food/`, the F28.2 validation as one function, the
   200 limit, `BARCODE_TAKEN`; exceptions `OwnProductNotFoundException`, `BarcodeTakenException`,
   `OwnProductLimitException`, field errors as `InvalidNutritionException` with the new `NutritionField` values `BRAND`,
   `BARCODE`).
3. `FoodProductService.barcode` (`FoodProductService.kt:15-29`) takes the user: own product first, then cache and OFF
   (the controller passes the user). The product type the API returns needs `source` and `ownProductId`: a small
   sealed/wrapper type in core or two mappings in the web adapter; `food_product` is never written for an own product.
4. `FoodService` (`FoodService.kt`): `addAll` (`:93-107`) handles `OWN` (`ownEntry`: per100 × amount, CONVERTED,
   snapshot, portion like `productEntry` `:241-247`); `patched` (`:151-163`) recomputes OWN from the snapshot;
   `recent` (`:175-190`) keys `OWN|<id>`, skips entries whose product is gone, reads the live product;
   `NO_PORTIONS` (`:443-444`) unchanged (OWN may count portions); `withProducts` (`:418-423`) must not attach an OFF
   product to OWN entries (they have no `productCode`). `FoodCopy.copyOf` (`FoodCopy.kt:40-57`): OWN like OFF.
   `FoodPortions` (`FoodPortions.kt:19-20, :74`): key `own:<id>` for OWN entries and own products.
5. App adapters: `JdbcOwnProductRepository` (plain SQL, `user_id` in every statement: `SqlUserIdHygieneTest`);
   `JdbcFoodRepository` reads/writes `own_product_id` and `own_snapshot`; `FoodController.kt` (`:112-170`): the four
   `/own-products` routes, `ownProductId` in `FoodEntryBody`; `FoodResponse.kt`: product `source` + `ownProductId`,
   entry and recent `ownProductId`; `ApiExceptionHandler`: 409 `BARCODE_TAKEN`, 409 `OWN_PRODUCT_LIMIT`, 404
   `OWN_PRODUCT_NOT_FOUND`. Test registry: `app/src/test/.../support/DataTables.kt:27-60` gains `food_own_product`.
6. Tests (F28.8), at least: `OwnProductsMigrationTest` (`an own product of a deleted user is gone`, `deleting an own
   product keeps its entries and clears their link`, `an OWN entry needs a snapshot`, `the source check accepts OWN`);
   `OwnProductServiceTest` (each field, `the label balance includes alcohol`, `the 201st product is refused`, `a taken
   barcode is refused on create and on change`); `FoodServiceTest`/`OwnProductEntriesTest` (`an OWN entry is computed
   from the product and ignores client nutrition`, `changing the product leaves earlier entries as they were`, `an entry
   whose product was deleted still edits its amount from its snapshot`, `recent lists a live own product and skips a
   deleted one`, `an OWN entry counts portions under own:<id>`); `FoodCopyTest` (`an OWN entry is copied with its
   snapshot`); `FoodProductServiceTest` (`the own product wins the barcode lookup without asking Open Food Facts`);
   `FoodLogTablesTest` (`food_product never holds an own product`); `CrossUserIsolationTest` (the four routes, and
   `another user's own barcode is looked up in Open Food Facts`); a WireMock end-to-end
   (`OwnProductEndToEndTest`: create, scan its barcode, log 2 plakjes, change the product, the entry unchanged).
7. **Acceptance (backend).** `cd backend && ./gradlew build test --rerun --console=plain` green, counts from
   `*/build/test-results/{test,scenarioTest}/*.xml`; every named test exists and ran; no OFF or Garmin call from tests
   (WireMock only); no user text, barcode or product name in a new log line; `allWarningsAsErrors` untouched.

## Web (`frontend/`, frontend-implementer)

**B9 (F26).**
1. `components/food/addDraft.ts:1-53`: a storage layer for the text only (`gc.food.draft`, the five keys of F26.1),
   try/catch like `lib/todayGoal.ts:35-46`. `setDraftOwner(owner: string | null)`: called by `components/auth/AuthGate.tsx`
   once the session is read (`authEnabled ? user?.username ?? null : ""`); with no owner nothing is read or written.
   `draftFor(date)` hydrates once when `current === null` (F26.5); `updateDraft` writes when the text is non-blank and
   removes when blank; `clearInput` and another date remove; `clearDraft` (logout, `AccountCard.tsx:92`, also for
   "Overal uitloggen") removes. The header comment says what is stored and what is not.
2. `components/food/AddPanel.tsx:77, :104, :154, :226`: the restored text opens Beschrijven (method follows text).
3. Tests (`tests/addDraftStorage.test.ts`): the F26.8 list, with an in-memory `localStorage` and one that throws.

**B15 (F27).**
1. `lib/api.ts`: `alcoholG` on `FoodTotals` (`:2300`), `FoodEntry` (`:2337`), `FoodProduct.per100` (`:2400`),
   `FoodRecentItem` (`:2424`), `FoodEstimateItem` (`:2441`), `FixedMealItem` (`:1868`), and the entry write body.
2. Lines: `lib/food.ts:281` (slot footnote) and `:331-338` (day line), `:497-505` (`food.amount.preview`) and
   `components/food/Entries.tsx:436, :465` get the `food.part.alcohol` part only when > 0.
3. `components/food/NutritionFields.tsx:93`: the `food.quick.alcohol` field only when the edited item has alcohol > 0;
   editors send the five values together (`EstimateConfirm.tsx`, the entry editor); field error mapping `alcohol`.
4. Words: `lib/i18n/{nl,en}/food.ts` copy the §10 rows; `tests/foodWordsParity.test.tsx` green.
5. Tests: preview, footnote and day line show alcohol only above 0; the alcohol field only above 0; a kcal edit sends
   `alcoholG`.

**B8 (F28).**
1. `lib/api.ts`: `FoodSource` (`:2241`) + `"OWN"`; `ownProductId` on entries, recent items and products, `source` on
   products; calls `getOwnProducts`, `createOwnProduct`, `updateOwnProduct`, `deleteOwnProduct` next to `getFoodBarcode`
   (`:2538`); the entry POST with `ownProductId`.
2. `components/food/SearchPane.tsx`: read own products once per open (failure = no section); the local filter (≥ 2
   code points, name or brand, case- and diacritics-insensitive, max 5) above everything under `food.own.title`; the
   `food.own.new` verb under the results (`:358` area), with `food.search.none` (`:266`) and with `PRODUCT_NOT_FOUND`
   (`:275-288`), prefilled per F28.6b.
3. A new `components/food/OwnProductForm.tsx` (F28.6c/d; `NutritionFields` for the per-100 values with the alcohol
   field always shown here), opened from those verbs and from `food.own.edit` in `ProductStep`
   (`components/food/AmountStep.tsx:70`) for an OWN product; save → `ProductStep` with `food.own.saved`.
4. `ProductStep` posts `source: "OWN"` + `ownProductId` for an own product; the entry editor treats OWN like OFF; the
   entry note `food.entry.note.OWN`; recent "+" for OWN items.
5. Fixed-meal items: `components/settings/FixedMealsGroup.tsx:13` `FixedMealEditor` gains the F28.7 section (the
   amount input per item, scaling from the opened values, the total line, remove); the scaling is a pure helper in
   `lib/fixedMeals.ts` with unit tests.
6. Fixtures (`tools/fixtures/`, the web builder owns them this batch):
   - `_base/GET_food_own-products.json` = `{ "products": [] }` (every scenario answers the new read).
   - New scenario `food-own`: `GET_food_own-products.json` (three products: "Speltbrood van de bakker" g with macros;
     "Granola van mijn zus" g with barcode `8712345678906`; "Kombucha" ml with alcohol 0.4), `GET_food.json` (today with
     one OWN entry and one ESTIMATE "Pils" 500 ml with protein 2.5, carbs 18, fat 0, alcohol 19.7, so the day line and
     the dinner footnote show alcohol), `GET_food_products_barcode_N.json` (the granola as `source: "OWN"`),
     `POST_food_own-products.json` (the created product). Paths follow the stem rule of `tools/fixture-server.mjs:90`
     (`/api/food/own-products` → `GET_food_own-products`).
   - `food-not-found` keeps its files (the new verb shows on its not-found state).
   - `fixed-meal` already carries items with amounts and macros (no change; an absent `alcoholG` reads as null).
7. Tests: own rows filter without a request per keystroke; the not-found verb opens the form with the barcode; field
   errors map per F28.6c; save opens the amount step; edit, delete and a 404; fixed-meal scaling, total and remove
   (remove hidden at one item); 200 % at 320 CSS px without horizontal scroll for the form and the editor.
8. **Acceptance (web).** `cd frontend && npm run lint && npm run typecheck && npm test && npm run build` green.

## App (`mobile/`, mobile-implementer)

**B9 (F26).**
1. `shared/.../state/FoodStores.kt`: `FoodAddStore` (`:528`) gets the `KeyValueStore` and an owner function (wired in
   `state/Stores.kt:413` from `prefs` and `deviceScope`, `:401-403`; `ui/.../AppHost.kt:74` already passes both). Write in
   `setEstimateText` (`:1118`) and wherever the kept text changes; remove in `clearDraft` (`:722-729`), in `open` when the
   date differs (`:652-686`), and when the text becomes blank; hydrate in `open` when `draftAt == null` and the memory is
   empty (F26.5: Beschrijven, `userChose = true`, `draftAt` = the stored `at`). A small `FoodDraftStore` class in
   `shared/.../settings/` (like `TodayPrefs`) holds the JSON and the rules.
2. Logout: `state/AuthStore.kt:299` (`logout`) and `:103` (`logoutAll`) clear `food.draft` (a callback from `AppHost`, or
   `AuthStore` gets the `KeyValueStore`).
3. Tests (`commonTest/.../FoodDraftStorageTest.kt`): the F26.8 list with `InMemoryStore`.

**B15 (F27).**
1. `shared/.../api/FoodDto.kt`: `alcoholG` on `FoodTotals` (`:111`), `FoodEntry` (`:144`), `FoodProduct.per100`
   (`:220`), `FoodRecentItem` (`:252`), `EstimateItem` (`:328`); `api/PlanDto.kt:220` `FixedMealItem`; the entry write body.
2. `shared/.../text/FoodText.kt:259, :300, :432` (macro lines) and `:531` (`preview`) take an optional alcohol part,
   shown only above 0; the nutrition field set (`state/FoodForms.kt`) shows alcohol only when the edited item has it;
   editors send the five values together.
3. Words: `shared/.../i18n/FoodDict.kt` NL (`:58, :64, :144, :152` area) and EN (`:366, :372, :452, :460` area);
   `FoodWordsParityTest` green.
4. Tests (commonTest, JVM snapshots): the same three as the web, plus a snapshot of the `food-own` day (dinner footnote
   with alcohol) at default size and AX5.

**B8 (F28).**
1. `api/FoodDto.kt:28` `FoodSource` + `OWN`; `ownProductId`/`source` fields; `api/GarminCoachApi.kt:460-469`: the four
   own-product calls and the entry POST with `ownProductId`.
2. `state/FoodStores.kt`: a `Loader` of own products read in `open`; the local filter (`text/FoodText.kt`, pure, with
   unit tests); the own-product form state (`state/FoodForms.kt`, like `QuickForm`); after save, `openProduct` with the
   new product and the `food.own.saved` line.
3. `ui/.../screens/food/FoodAdd.kt`: own rows above results in the search pane (`:225-250`); the `food.own.new` verb in
   the `PRODUCT_NOT_FOUND` row (`:238-243`), with `food.search.none` (`:245-250`), under the results, and in
   `LookupState.NotFound` (`:753-758`); a new own-product form page; `food.own.edit` on the amount step of an own product;
   `EntryEditor.kt` treats OWN like OFF; `FoodDay.kt` entry note `food.entry.note.OWN`.
4. Fixed-meal items: `ui/.../screens/settings/FixedMealPages.kt:76-117` gains the F28.7 section under the day toggles;
   `state/SettingsForms.kt:681` `FixedMealForm` holds the items, the amounts and the scaling (pure helper with tests),
   and sends them in its PUT.
5. Tests: the web's list (store and UI jvmTest), JVM snapshots of the own-product form, the search pane with own rows,
   and the fixed-meal editor with items, each at default size and AX5.
6. **Acceptance (app).** `cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g`
   green (iOS targets included). (Do not start it while another iOS build runs on the machine.)

## Design review

B8 and B15 change what the clients show (the own-product form, own rows in Zoeken, the not-found verb, the fixed-meal
items, the alcohol part). `ui-ux-designer` reviews the screenshots from the `food-own`, `food-not-found` and
`fixed-meal` scenarios (web 390 px and 200 %, app default and AX5) before the leads merge. Placement within F28.6/F28.7
is the designer's to adjust; a word change goes back to the architect (§10 is frozen per round).

## Architect at integration

- `docs/user-tests/2026-12-02-backlog-plan.md` §5 status; `docs/next-levels.md` (B8, B9, B15 leave the open list); the
  README food section gains one line on own products; the retro.

## Acceptance per item

- **B9:** type "twee boterhammen met kaas" in Beschrijven, kill the process (app) or reload the page (web), open the add
  flow on the same day within 3 hours: the text is there on Beschrijven; with a photo attached, the photo is gone and the
  stored record has no photo; after 3 hours, on another day, after an add or after logout the field is empty.
- **B15:** "een halve liter bier" estimates an item with carbs and alcohol; after adding, the dinner footnote and the day
  line show "alcohol 19,7 g"; a scanned beer with `alcohol_100g` logs carbs and alcohol; Vandaag and the coach show no
  alcohol.
- **B8:** an unknown barcode offers "Eigen product toevoegen", the form opens with the barcode, after save the amount
  step logs it; scanning the same barcode again finds the own product without asking Open Food Facts; typing its name in
  Zoeken shows it first; changing its kcal leaves yesterday's entry as it was; the fixed-meal editor shows each item's
  grams and macros, a changed amount scales its line and the total, and Opslaan stores it.
