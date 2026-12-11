# ADR 0030: Natural portions (plakjes, stuks, boterhammen)

Status: accepted (lead/architect, 2026-12-01)

## Context
The user's first real photo estimate (2026-12-01) took a whole pack ("Verpakking van 116 gram Jumbo ovengebakken
kalkoenfilet" → 116 g) while the person ate 4 slices: "Kipfilet comes in plakjes. I don't know the grams. I know I
ate 4 plakjes. This should be known per food type." Food items today have `amount` + `unit` ∈ {g, ml, serving}
(ADR 0022); people count in plakjes, stuks, boterhammen, eetlepels.

## Decision

### 1. A portion is a name plus its grams (or ml)
A food item can carry a **portion**: `{name, grams}` (or `ml` for drinks), e.g. `{name: "plakje", grams: 10}`. The
amount the person sees and edits is a count of that portion ("4 plakjes"); the stored nutrition is computed from
`count × grams`. Portion names are a fixed list with NL/EN singular and plural words: plakje, stuk, boterham,
eetlepel, theelepel, kopje, glas, schaaltje, bord, portie (EN: slice, piece, slice of bread, tablespoon, teaspoon,
cup, glass, small bowl, plate, serving). Grams and ml stay available as plain units.

### 2. Where the grams of a portion come from (first that applies)
1. **The person's own memory** of that food: the last confirmed grams for (food, portion), learned when they confirm
   or edit an item with that portion (new table, §4). "Kalkoenfilet, plakje = 10 g" once, then always.
2. **Open Food Facts** `serving_size` when it names a known portion ("1 plakje (12 g)").
3. **The model's estimate** in the describe, photo and coach flows: every item it returns names its natural portion
   and the grams of one ("plakje, 10 g").
4. **A small built-in table** for common portions (eetlepel 15 g, theelepel 5 g, boterham 35 g, plakje kaas 20 g,
   plakje vleeswaren 10 g, glas 200 ml, kopje 150 ml). It is a fallback, not the source of truth.

### 3. Defaults and asking
- A packaged product from a photo or barcode is never logged as the whole pack by default: the default is one usual
  portion (e.g. 2 plakjes, 1 boterham, 1 eetlepel) unless the person said how much.
- The estimate result shows each item's amount as an editable count + portion right on the row ("[4] plakjes ·
  40 g · 44 kcal"), with − / + steppers; changing the count recomputes kcal and macros at once. "Aanpassen" stays for
  the rest (name, grams per portion, nutrition).
- The coach (chat) uses portions in `log_food` items (`portion {name, grams}`, `count`) and, when it cannot tell how
  much, asks once in portions ("Hoeveel plakjes?"), never in grams.

### 4. Data
- New `V33__food_portions.sql`:
  - `food_entry` gains `portion_name text NULL` and `portion_count numeric NULL` (both or neither; `amount`/`unit`
    keep the grams or ml so every existing reader keeps working).
  - `food_portion_memory (user_id, food_key text, portion_name text, grams numeric, updated_at)`, primary key (user,
    food_key, portion_name); `food_key` = the OFF product code when known, else the normalised item name (lower case,
    no accents, trimmed, singular). RLS and grants like the other food tables; in `ALL_DATA_TABLES`.
- Writing an entry with a portion upserts the memory for that (food, portion).

### 5. REST (both clients copy it)
- Estimate items (`POST /api/food/estimate`), recent items, product items and food entries gain `portion: {name,
  grams|null, ml|null}|null` and `count: number|null`; `amount`/`unit` stay the grams or ml.
- `POST/PATCH /api/food/entries` accept `portion` + `count` (then `amount` = count × grams, server-computed; a client
  `amount` that disagrees is replaced).
- `GET /api/food/portions` → `{portions: [{name, singular, plural}]}` (the fixed list, both languages).
- FOOD_LOG card items carry `portion` + `count`; the card line reads "4 plakjes kalkoenfilet · 44 kcal".

### 6. Words (NL / EN)
The fixed portion list in §1 (singular/plural) plus `portion.count` "{count} {portion}" and `portion.grams`
"{grams} g per {portion}" / "{grams} g per {portion}".

## Consequences
- "4 plakjes" becomes the normal way to log sliced, spread and counted food; the grams are learned once per food.
- Existing entries without a portion are unchanged.

## Rulings
- **PO1 (lead, 2026-12-01, backend hand-back and review):** (a) portion names on the wire are the Dutch singular; the
  server reads any NL/EN singular or plural. `GET /api/food/portions` gives `singular`/`plural` as `{nl, en}`. (b) Only
  ESTIMATE and OFF entries carry a portion (QUICK/MEALIE/PLANNED → 400 `amount`). (c) Bounds: a portion is > 0 and ≤
  500 g/ml (`bord`, `portie` ≤ 1000), `count` > 0 and ≤ 100; out of range → 400 on REST, the portion is dropped on the
  model and chat paths, and memory never stores it (DB CHECK too). (d) Count edits multiply the entry's unrounded
  per-portion nutrition (stored with the portion), so editing back and forth never drifts. (e) Memory rows carry their
  unit (g or ml) and are used only for a food of that unit. (f) A product with a remembered portion is offered as 1 of
  that portion (the label's count is used only without memory). (g) "Never the whole pack" is a prompt rule plus the
  product defaults; the server cannot tell a deliberate whole pack from a mistake.
- **PO2 (lead, 2026-12-01, client review):** both clients cap the count at 100 (PO1 c; the stepper max is
  `min(100, floor(3000 / size))`) and check a typed portion size locally against PO1 c with its own word
  `portion.sizeRange` (NL "Een portie is meer dan 0 en hoogstens {max} {unit}." / EN "A portion is more than 0 and at
  most {max} {unit}."); a server 400 `amount` on the size field shows that word too. A rename-only edit of a counted
  entry sends name + count, never the rounded nutrition (so the stored per-portion values stay unrounded). The count
  stepper is one accessible control (value spoken, increase/decrease actions with the existing stepper words).
- **PO3 (architect, 2026-12-03, backlog B8; ADR 0022 F28):** an entry of the person's own product (source `OWN`)
  counts portions exactly like an OFF entry: PO1 (b) becomes "only ESTIMATE, OFF and OWN entries carry a portion". Its
  food key (§4) is `own:<id>` of the product (an OWN entry whose product was deleted falls back to the normalised
  name); the memory is offered on the product as PO1 (f). An own product has no label serving, so without memory the
  built-in table (§2.4) or plain g/ml applies. A count edit of an OWN entry multiplies its unrounded per-portion values
  (PO1 d), which now include `alcoholG` (ADR 0022 F27).

## Verification
Backend: migration and RLS, memory upsert and lookup order, estimate/photo/coach items with portions, pack default,
recompute on count change, cross-user isolation. Clients: count stepper on estimate rows, recompute, portion picker in
Aanpassen, the card line; a real run with "4 plakjes kalkoenfilet" from a photo.
