# Macros per meal and the named "kan meer zijn" (persona backlog B4; D74; binding for app first, web follows)

- Status: **binding** from 2026-12-02 (designer). Amends `food.md` §3.1 (slot head, entry line 2, the unknown-macros
  foot line), §6 (recipe editor), §11 and §12. Input: `docs/user-tests/2026-12-02-persona-test-decisions.md` C9, C10,
  B4; the persona reports (Ahmed, Lars, Pieter, Sanne, Fatima); app snapshots `food/day`, `food-fix/ax-day`,
  `food-portions/edit-off-count`; web shots `food-390/1440-light`.
- Data: ADR 0022 §7 as it is. Every entry already carries `proteinG`, `carbsG`, `fatG` (null = unknown). **No contract
  change, no new field, no setting.** Carb targets and long-run fuelling stay B5 (ADR 0022 target extension).

## 1. The decision in one screen

| Need | Where it is served | Cost for Sanne / Fatima |
|---|---|---|
| Ahmed: carbs per meal | one quiet macro line under each slot head (§2) | ≈ 18 pt per slot, below the first read |
| Lars: protein, carbs, fat per meal | the same line (all three, the day line's order) | same line |
| Ahmed, Lars: per item | the entry editor, one tap (§4); already there for OFF, ESTIMATE, QUICK; new for recipes | none (behind the row) |
| Ahmed, Lars (C10): which items lack macros | the item's own line 2 says it (§3), the day's foot line names them (§3) | one short ink3 note on rows that lack data |
| Pieter: carbs on long-run days | the day line already shows carbs; a target is B5 | none |
| Day total | unchanged content: "Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g" (§5) | none |
| Vandaag row | unchanged: kcal + protein (§5) | none |

**Rejected.**
- *A per-person setting ("toon voedingsstoffen per maaltijd").* Two layouts to build, test and snapshot, a setting
  the people who need it must first find, and the quiet line it would hide costs ≈ 80 pt on the `food-day` fixture
  without touching the first read (lede, meter). A setting is only worth it when the simple layout fails one group;
  it does not here.
- *A disclosure ("Per maaltijd ⌄").* The meal is the unit of carb counting (ADA, CDC: grams per meal); a tap on every
  visit taxes exactly the person who reads it every meal, and a remembered open state is a hidden setting.
- *Macro columns on every entry row.* A fourth and fifth number column breaks the shared row grid at 393 (name |
  amount | kcal) and triples the numbers on the page: that is the burden Sanne and Fatima named.
- *A dot or symbol on rows without macros* (Ahmed's suggestion). A mark that needs a legend; words say it in place.

## 2. Slot head: the macro line

```
iPhone 393, default text                               (light and dark: same roles, no new colour)
Ontbijt                                         422 kcal   <- unchanged: title 17 680 ink | total 640 ink2
Eiwit 18 g · koolhydraten 62 g · vet 9 g                   <- NEW: footnote 13/18, 400, ink2, tabular figures
Havermout                                60 g   225 kcal
Huismerk
…
Tussendoor                                      488 kcal
Eiwit 24 g · koolhydraten 41 g · vet 22 g
Griekse yoghurt 10%                     150 g   180 kcal
Huismerk
Snel ingevoerd                                  100 kcal
alleen calorieën                                           <- §3 marker, footnote ink3
```

- **Content:** `food.macros.line` with `food.part.protein` / `.carbs` / `.fat` (existing words; the app's
  `FoodText.entryMacros` already builds this string for Garmin items). First letter upper case (line start, §11).
- **Values:** per macro, the sum of the slot's **counted** entries that know it (`FoodText.countedEntries`: the
  GarminCoach entries, or the visible Garmin items on a GARMIN day). A part is omitted when no entry in the slot knows
  that macro; the line is omitted when none is known, and when the slot holds only a planned meal (no entries, no
  total). A known zero shows "0 g" (null ≠ 0). Round the raw sum to whole grams (Intl, half away from zero), never sum
  the rounded rows. The slot figures may then differ from the day line by 1 g; the kcal slot totals already do.
- **No per-slot caveat.** A slot that holds an item without carbs does not get its own "kan meer zijn": the item's
  marker sits in the same slot, a few rows away (§3), and the day's foot line says it for the totals.
- **Style:** footnote 13/18 regular, ink2 (ink2 on `bg` ≥ 7.20 : 1 in light, dark and increased contrast, system.md
  §2.3), numbers tabular like the slot total, **not** bold: the slot total (640) stays the slot's one number, the
  lede the page's. 2 pt under the head row, 4 pt above the first entry. Left aligned under the title.
- **Web:** the line is a `<p>` after the `<h2>` inside `.fd-slothead`, **not** inside the heading (heading lists stay
  "Ontbijt 422 kcal"). Wide (≥ 940, docked panel) is the same in the left column; 1440 and 3440 keep the page cap,
  nothing new stretches.
- **Height:** +4 lines on the `food-day` fixture ≈ +80 pt → ≈ 1470 pt of the 1600 pt budget (food.md §3.1).

## 3. Items without macros (C10)

**3a. The row says it.** Line 2 of an entry (food.md §3.1: brand / schatting / uit je weekplan / recept uit Mealie /
vaste maaltijd / uit Garmin Connect) gains a marker for a counted entry with a null macro, joined with " · ":

| Entry | Line 2 |
|---|---|
| all three null (a Snel entry with kcal only, a recipe without macros) | `food.entry.note.kcalOnly` "alleen calorieën" |
| one or two null | `food.entry.note.unknown` with {macros} = the missing ones in the order eiwit, koolhydraten, vet, joined with ", " and `estimate.namesAnd` before the last: "vet onbekend", "koolhydraten en vet onbekend" |
| all known | unchanged |

Examples: "Huismerk · vet onbekend", "schatting · koolhydraten en vet onbekend", "vaste maaltijd · alleen calorieën",
"alleen calorieën" (QUICK: it has no other note). Footnote 13 ink3, like the rest of line 2; no colour, no icon.
Hidden, invalid and not-counted Garmin items get no marker (they do not count). The row stays one button; the tap
opens the editor where the empty fields are (QUICK, ESTIMATE: "mogen leeg blijven") or the recipe's numbers (§4).

**3b. The day's foot line names them.** `food.macros.unknown` (anonymous) is replaced by
`food.macros.unknownNamed.one` / `.other`, same place (directly under the day macro line, footnote 13 ink2, 4 pt),
same condition (a counted entry has a null macro and the day has a macro line).

- `.one` / `.other` by the number of UNIQUE names among the counted entries with a null macro (lead ruling, ADR 0022
  F19.3: two entries "Kaas" give the `.one` form); `food.macros.namesMore` {n} counts the remaining unique names.
- {name} / {names}: the entries' names as their rows show them (`food.entry.unnamed` for a nameless QUICK), in page
  order (slot order, then row order), a repeated name once. Up to 3 names: joined with ", " and `estimate.namesAnd`
  before the last. More than 3: the first 3 joined with ", " inside `food.macros.namesMore` with {n} = the number of
  further entries.
- {macros}: the union of the missing macros, order eiwit, koolhydraten, vet. `.one` joins with `estimate.namesAnd`
  (the set is exact for one item); `.other` joins with `food.macros.or` (the items can miss different ones; each row
  says exactly which).
- Never truncated; at most 3 names keep it to 2 lines at 393 default text.

```
Eiwit 96 van 144 g · koolhydraten 150 g · vet 48 g
Van Snel ingevoerd en Energiebol kennen we eiwit, koolhydraten of vet niet,
dus je totalen kunnen hoger zijn.
```

## 4. Per item: the entry editor (food.md §6)

Every editor shows the entry's macros: as **fields** where they are editable (ESTIMATE, QUICK: existing), as the
**preview line** where they are computed (OFF: existing, `food.amount.preview`). **New:** the recipe editor
(PLANNED, MEALIE) shows the same preview line under the servings stepper, above `food.edit.recipeNote`, scaled
linearly by the stepper (entry value × new servings ÷ saved servings; the server stays authoritative and the row
shows its numbers after Opslaan). Unknown parts are omitted (§11); a recipe without macros shows kcal only.

```
Annuleren            Aanpassen            Opslaan
Pompoensoep
Porties     ( − )  [ 1 ]  ( + )
205 kcal · eiwit 8 g · koolhydraten 24 g · vet 9 g    <- NEW for recipes: the OFF editor's line, same style
De calorieën komen uit het recept in Mealie.
Maaltijd  [ Ontbijt | Lunch | Avondeten | Tussendoor ]
```

## 5. Day total and Vandaag

- **Eten day line:** content unchanged (protein first because it has a target; carbs and fat as totals). The app
  follows food.md §3.1 as written and the web already does: numbers 640 ink, words ink2 (the app draws the whole line
  ink2 400 today, so carbs read as part of a sentence instead of a figure).
- **Vandaag row:** unchanged, kcal + protein. A carb figure joins the glance row only with a carb target (B5): a
  number with nothing to compare against is not a glance answer, and the row is Sanne's 5-second read.

## 6. Large text (Dynamic Type AX1–AX5; web text zoom to 200 %)

```
AX3, iPhone 393                         AX5, iPhone 393
Ontbijt                                 Ontbijt
422 kcal                                422 kcal
Eiwit 18 g                              Eiwit 18 g
Koolhydraten 62 g                       Koolhydraten
Vet 9 g                                 62 g
Havermout                               Vet 9 g
Huismerk                                Havermout
60 g  225 kcal                          …
…                                       Snel ingevoerd
Snel ingevoerd                          alleen
alleen calorieën                        calorieën
100 kcal                                100 kcal
```
- **App, accessibility sizes:** the slot head stacks (as today: title, total), and the macro line becomes **one part
  per line**, no " · ", each part capitalised (a line start). Same for the day macro line (the AX3 shot today ends lines
  on a dangling " ·"). A part breaks only between its word and its number, never inside "62 g" (NBSP).
- **Web:** each part is an inline-block with its separator kept at the end of the preceding part, so a part never
  breaks inside and no line starts with " · ". At 200 % zoom the line wraps by part.
- Line 2 markers and the named foot line wrap; nothing truncates.
- **Dark / increased contrast:** no new colour or token; ink2 and ink3 on `bg` as system.md §2.3 (≥ 7.20 and ≥ 5.07 :
  1 in every theme). Light and dark share the roles; the snapshots `food/day` dark and light show the new lines.

## 7. Spoken forms (VoiceOver, TalkBack, screen readers)

| Element | Spoken (NL example) |
|---|---|
| Slot head (heading, unchanged) | "Ontbijt, 422 kcal" |
| Slot macro line (own text, after the heading) | "Eiwit 18 g, koolhydraten 62 g, vet 9 g" (" · " read as ", ", NBSP as space; app `contentDescription`, web a visually hidden comma with the dot `aria-hidden`, the day line's pattern) |
| Entry row (one button, note included as today) | "Snel ingevoerd, 100 kcal, alleen calorieën. Aanpassen" · "Banaan, 1 portie, 105 kcal, schatting, vet onbekend. Aanpassen" |
| Day foot line | its text |
| Recipe editor preview | its text, after the stepper, before the recipe note |

Reading order on Eten (food.md §12) changes only inside a slot: heading → macro line → entries.

## 8. Words (paste into ADR 0022 §10; clients copy verbatim, `tools/words.mjs` parity)

| key | NL | EN |
|---|---|---|
| food.macro.protein | eiwit | protein |
| food.macro.carbs | koolhydraten | carbs |
| food.macro.fat | vet | fat |
| food.macros.or | of | or |
| food.entry.note.kcalOnly | alleen calorieën | calories only |
| food.entry.note.unknown | {macros} onbekend | {macros} unknown |
| food.macros.unknownNamed.one | Van {name} kennen we {macros} niet, dus je totalen kunnen hoger zijn. | We don't know the {macros} of {name}, so your totals may be higher. |
| food.macros.unknownNamed.other | Van {names} kennen we {macros} niet, dus je totalen kunnen hoger zijn. | We don't know the {macros} of {names}, so your totals may be higher. |
| food.macros.namesMore | {names} en {n} andere | {names} and {n} more |

- Reused: `food.macros.line`, `food.part.*`, `food.amount.preview`, `estimate.namesAnd` ("en" / "and").
- Kept for parity, unused: `food.macros.unknown`.
- Formats (food.md §11): grams whole numbers, NBSP between number and "g"; " · " between parts; {macros} and {names}
  lower case inside the sentence for macros, names as shown on their rows; `.one` / `.other` by item count.

## 9. Shots the builders deliver

App (`mobile/ui` snapshots): `food/day` iPhone light + dark, iPad light; `food-fix/ax-day` AX3 and a new AX5;
a recipe editor (`food-edit` PLANNED); a day with one item missing only fat (`.one`) and one with 4+ items (`namesMore`).
Web: `/food` at 360 and 1440, light and dark (3440 unchanged layout, not needed), exit 0 (no overflow).

Sources: ADA, "Carb counting and diabetes" (diabetes.org/food-nutrition/understanding-carbs/carb-counting-and-diabetes);
CDC, "Carb counting" (cdc.gov/diabetes/healthy-eating/carb-counting-manage-blood-sugar.html): carbs are counted in
grams per meal.
