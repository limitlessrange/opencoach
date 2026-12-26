# Food log and daily target: screens (ADR 0022, design v4; binding for web AND app)

- Status: **binding** from 2026-11-29 (designer sign-off before F5/F6). Why each rule exists: `decisions.md` D53–D65.
  Words: ADR 0022 §10 as frozen from the designer's hand-back (keys below in `code`; clients copy them verbatim and run
  their parity test, `tools/words.mjs`). Glossary: `../glossary-nl.md` "Eten en dagdoel".
- Data: ADR 0022 §7 only. Where a screen needs something the contract does not give, it says so under **Gap** and the
  screen has a defined fallback; nothing here invents a field.
- Mock used to decide (synthetic, scratch only, not in the repo): the day page at 393 / 1440 / 3440, the target page at
  393 / 1440, the add sheet panes at 393, the Vandaag row variants at 393; light and dark; no overflow (tool exit 0).
  What it changed: the history chart went from bars to dots (D62), the target lede lost its second sentence, the
  amount step's bar title became a fixed word (the product name collided with the bar buttons).
- **Amended 2026-11-29 after the F5 web review** (designer; both clients follow): §3.3 another day's eyebrow; §4.3/§4.4
  where Mealie recipes live (ADR F1.1); §4.8 which estimate states hide "Schat in"; §9 expenditure line style, no
  "doel" end label, no plot 1 without a reference series, key lists only drawn series; §15 `not-configured` and the
  unlinked-model scenario. Each change says "(F5 review)" where it applies. Architect ruling F12 (ADR 0022): §4.5
  kcal-less OFF product → Snel; §6 QUICK editor without amount; unit on reopen and recent-list attribution per F12.
  Words kept for parity but unused: `food.amount.kcalMissing`, `food.eyebrow.day`, `target.history.target`.
- **F5 re-check (designer, 2026-11-29):** §1/§3 and §15 example numbers follow the reconciled fixtures (totals equal
  their entries); §5 bottom row label `estimate.addShort`; §7 invalid GARMIN items. No new words.
- **F6 review (designer, 2026-11-29, simulator pass):** §4.2 slot picker selected state; §4.4 the app's search field
  with the scan button; §4.5 unit switch converts the amount; §6 one ink button while an inline editor is open
  beside the dock; §8.3 when `target.floorNote` shows. Each says "(F6 review)". No new words.
- **Amended 2026-12-02 by `food-macros.md` (D74, persona backlog B4):** §3.1 slot heads get a macro line, entry line 2
  names missing macros, `food.macros.unknown` becomes the named `food.macros.unknownNamed.*`; §6 the recipe editor
  shows the preview line; §11/§12 the AX and spoken rules for these lines. That file wins where the two differ.
- **Amended 2026-12-02 by `food-same.md` (D75, persona backlog B1):** §3.1 an empty slot of today can show the
  "Gisteren … Ook vandaag" row; §4 "Eerder toegevoegd" rows get a one-tap "+" with undo. That file wins where the two
  differ.
- Tokens, type and affordance are system.md §2–§4. **No new colour, no metric hue**: food is not one of the five
  metrics (as weight, D46). Everything is the ink ramp, `surface`/`surface2`/`bg`, `hair`, `band`, `edge`, and
  `band-bg`/`edge-bg` for charts drawn on `bg`.

Contents: 1 Navigation and entry points · 2 Vandaag "Eten" row · 3 Day page (Eten) · 4 Add flow · 5 Estimate confirm ·
6 Entry editor · 7 Garmin items and the day-intake rule · 8 Target page (Dagdoel) · 9 History chart · 10 Settings ›
Coach: pace · 11 Formatting rules · 12 Spoken order · 13 States summary · 14 Shots · 15 Fixture scenarios.

## 1. Navigation and entry points (D53)

```
Tabs (unchanged, D33)   [ Vandaag | Week | Verloop | Trainingen | Dagboek ]      <- still five; no "Meer"
Vandaag › Eten row ─push─> Eten (day page) ─push─> Dagdoel (target page)
                                   └─ add: sheet (phone, iPad < 940) / docked column (≥ 940) / web page < 940
Dagdoel › Tempo aanpassen ─> Settings › Coach (web page / app settings sheet at the Coach page)
```
- **Eten is a pushed page in the Vandaag stack**, never a tab, never inside Dagboek or Week. Web: `/food`
  (`?date=2026-11-30` for another day, written by the day stepper so a reload keeps it), `/food/target`, and below a
  content width of 940 `/food/add?date=…` (a page, as web forms are). Nav highlight: Vandaag (`also`: `/food*`).
  App: pushed routes `food` (arg: date), `food-target`; the add flow is a sheet (`.large`) or the docked column.
- Document titles: `food.title` "Eten", `target.title` "Dagdoel", add page `food.add.title` "Toevoegen".
- No door on Week, Verloop or Dagboek in this slice (D53 says why).

## 2. Vandaag "Eten" row (D54)

```
Past          Yoga, een wandeling
Liever niet   Basketbal, zolang je rechter bovenste kuit stijf is
Gepland       19:30 Basketbal · Zwaar                       ›
Eten          Nog 820 kcal · nog 90 g eiwit                 ›     <- NEW: 4th label/value row, navigating
┌ Even checken ┐ …                                                   (unchanged)
```
- Place: the Fits list (Past / Liever niet / Gepland), **last row**, after Gepland. Phone: under the answers panel;
  wide: the hero's right column under Gepland. Nothing is added above the answers: the measured fold (D15, D27) holds.
- Always present (it is the only door to logging). Label `food.title` "Eten"; value = kcal part + `·` + protein part;
  › in the fixed column; whole row one target, 44 pt hit, pressed `surface` on `bg`; value `sub` 15/21 ink, wraps
  (never truncates).
- **Value per state** (from `GET /api/food` for today; separator " · "; part 2 starts lower case):

| Data | Kcal part | Protein part | Example (393, one line unless noted) |
|---|---|---|---|
| target, nothing logged (`intakeSource` NONE) | `food.row.target` | `food.row.protein` with `target.proteinG` | Doel 2.250 kcal · 144 g eiwit |
| target, `remaining.kcal` > 0 | `food.row.left` | `food.row.proteinLeft` (remaining > 0) / `food.row.proteinDone` (≤ 0) | Nog 820 kcal · nog 90 g eiwit |
| target, `remaining.kcal` = 0 | `food.row.atTarget` | same | Op je dagdoel · genoeg eiwit (D81) |
| target, `remaining.kcal` < 0 | `food.row.over` (n = −remaining) | same | 190 kcal boven je doel · genoeg eiwit (2 lines) |
| no target, intake | `food.row.eaten` | `food.row.protein` with `totals.proteinG` (omit when null) | 1.430 kcal gegeten · 102 g eiwit |
| no target, nothing | `food.row.nothing` | — | Nog niets vandaag |
| loading | static `band` block 15 × 160 in the value cell | | |
| error / 502 | "—" (ink3); spoken `food.row.unavailable` | | |

- No colour, no mark, no valence word in any state (D63). Re-read: on appear, on pull/↻, and when returning from Eten.
- Spoken: "Eten: {value}" (one link).

## 3. Day page "Eten" (D55)

### 3.1 Phone (iPhone 393; web and iPad below a content width of 940)

```
‹ Vandaag                                                  <- back (native / web back link)
Eten · vandaag                          ‹  di 1 dec  ›     <- eyebrow sub 560 ink2 | day stepper (44 pt buttons)
Nog 820 kcal voor vandaag.                                 <- h1 lede 28/32: head 760 wdth 86, tail 440, one ink
▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇░░░░░░░░░░░░░░│                   <- meter 8 pt: ink = eaten, band = rest, ink tick = doel
1.430 gegeten                                  doel 2.250  <- caption 12 ink3, both ends of the meter
Eiwit 55 van 144 g · koolhydraten 150 g · vet 60 g         <- sub 15 ink2, numbers 640 ink
────────────────────────────────────────────────────────
Je dagdoel          op basis van je verbruik in Garmin  ›  <- door row to the target page, 44 pt
────────────────────────────────────────────────────────
(        Eten toevoegen        )                           <- the page's one ink capsule, full width
Ontbijt                                         422 kcal   <- slot head: title 17 680 | slot total 640 ink2
Havermout                                60 g   225 kcal   <- entry: name sub ink | amount ink2 | kcal 400 ink, tabular
Huismerk                                                   <- line 2 foot 13 ink3 only when there is one
Halfvolle melk                          200 ml   92 kcal
Banaan                                1 portie  105 kcal
schatting
Lunch                                           520 kcal
…
Avondeten
Gepland  Linzensoep                         ( Gegeten )   <- planned meal: label 560 ink2 · name | outline capsule
1 portie · 420 kcal
Tussendoor                                      488 kcal
…
Ook in Garmin Connect · 2, telt niet mee               ⌄   <- §7, only when such items exist
1 verborgen onderdeel                                   ⌄
☐ Niet alles bijgehouden                                    <- checkbox row, saves on tap (§3.4)
  Dan telt deze dag niet mee bij het leren van je verbruik.
Productgegevens: Open Food Facts (ODbL)                    <- only with offAttribution (§4.6); foot 13 ink3, links
```
- **Order:** eyebrow + stepper → lede → meter + caption → macro line → Je dagdoel row → Eten toevoegen → slots in
  fixed order Ontbijt, Lunch, Avondeten, Tussendoor (`meal.*`, ADR 0021 words) → Garmin groups → incomplete toggle →
  attribution. Mock height on `food-day` at 393: ≈ 1390 pt. **Budget ≤ 1600 pt** on that fixture; a regression past
  it is a design bug.
- **Slots** appear only when they hold an entry or an unlogged planned meal (an empty slot head is a row that cannot
  say anything). A slot with only a planned meal has no total.
- **Entry row** = one button (opens the entry editor, §6). One shared column set for all rows of the page
  (`minmax(0,1fr) auto auto`, CSS subgrid / one Compose row template), so amounts and kcal line up down the page
  (anti-pattern: rows sizing their own `auto` columns). Name wraps; amount and kcal never wrap. Entry kcal is **400**
  ink tabular; slot totals 640 ink2; the lede is the only large number (one first read). Line 2: OFF → `brand` when
  present; ESTIMATE `food.entry.note.ESTIMATE`; PLANNED `food.entry.note.PLANNED`; MEALIE `food.entry.note.MEALIE`;
  QUICK nothing (a nameless QUICK shows `food.entry.unnamed` as its name and no amount). Rows square, `hair` below.
- **Planned meal row** (`plannedMeals[]` with `logged: false`, in its slot, after the entries): label
  `today.planned` "Gepland" (560 ink2) + recipe name; line 2 `food.planned.line`; trailing **outline** capsule
  `food.planned.eat` "Gegeten" (36 high, 44 hit; outline because "Eten toevoegen" is the page's one ink button, D6).
  Tap = `POST {source: PLANNED, plannedMealId, servings: 1, slot, date}`; while it runs the capsule shows the 15 pt
  spinner in place; after 201 the row becomes the entry (re-read) and a polite line `food.added` appears under the
  slot head for this visit. `kcalPerServing` null: line 2 `food.planned.noKcal`, and "Gegeten" opens the Snel pane
  with the recipe name filled in (a planned meal without calories cannot be logged as one tap without inventing a
  number). `logged: true` planned meals are not shown (their entry is).
- **Day stepper:** ‹ = previous day, › = next day; › is hidden on today (its width reserved, so ‹ does not move);
  no future days. Spoken `food.prevDay` / `food.nextDay`, the date in between is text. Web writes `?date=`.
- **Meter** (§9 grammar): scale 0 … max(target, eaten) — the target tick sits at the right end until you are over,
  then moves left; fill ink, rest `band`, tick 1.5 pt ink 18 high. Caption `food.meter.eaten` left, `food.meter.target`
  right. No meter without a target (the lede says the number). `role="img"` / Compose `contentDescription`
  `food.meter.spoken`.
- **Macro line:** `food.macros.line`, first letter upper case; protein `food.macros.proteinOfTarget` (target) or
  `food.part.protein`; carbs/fat parts omitted when null. When any counted entry has a null macro, a foot line
  `food.macros.unknown` follows (the grams are a minimum).
- **Je dagdoel row:** label `food.targetRow` (600 ink), value `food.targetRow.{source}` (ink2), ›. Shown for every
  source, NONE included (the target page explains why there is none).

### 3.2 Wide (web and iPad, content width ≥ 940; container query / `BoxWithConstraints`)

```
‹ Vandaag
Eten · vandaag                  ‹ di 1 dec  │ ┌ Eten toevoegen ──────────────────────┐   <- right: sticky panel,
Nog 820 kcal voor vandaag.                  │ │ [ Gepland | Zoeken | Beschrijven | Snel ]│      surface, radius 20,
▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇▇░░░░░░░░░░│         │ │ [Zoek een product of typ een barcode Zoek]   top 24, own scroll
1.430 gegeten               doel 2.250      │ │ Eerder toegevoegd                       │
Eiwit 96 van 144 g · koolhydraten …         │ │ Havermout  Huismerk · 60 g · 225 kcal › │
Je dagdoel   op basis van je verbruik …  ›  │ │ …                                       │
Ontbijt                         422 kcal    │ │ Je zoekwoorden en barcodes gaan naar …  │
…                                           │ └─────────────────────────────────────────┘
```
- Two columns 7 : 4, gap 40, page cap 1240 like every page (3440 keeps the cap; nothing stretches). Left = §3.1 minus
  the "Eten toevoegen" button; right = **the add flow docked** as the page's one box (D56). At 1440 web (sidebar 268)
  the content is 1172: docked. iPad landscape (≈ 960): docked; iPad portrait / split view: phone layout + sheet.
- The panel's commit buttons (Toevoegen, Schat in, n toevoegen) are the page's ink button while it is docked.
- The meter, the macro line, the door row and the log share one width: the column (F5 review: a 40rem cap on the
  meter alone left the target tick 55 px short of the kcal column at 1440, and a single-column page between 640 and
  940 would stretch the log under a short meter). No element of the left column has its own cap except the lede
  measure (22em).

### 3.3 States (frontend/ui-states.md)

| State | What shows |
|---|---|
| Loading (> 250 ms) | eyebrow + stepper, then static `band` blocks at final positions: lede 1 line, meter 8, caption, macro line, door row 44, button 44, 6 rows × 44. No shimmer. |
| Error | eyebrow as h1, `food.loadError` (`role="alert"` web; polite on the app), web "Probeer opnieuw" (the app has pull to refresh). Stepper stays (another day may load). |
| 502 | the app's shared unreachable state. |
| Today, nothing logged, target | lede `food.lede.start` + `food.lede.startTail`; meter empty with tick; macro line `food.macros.proteinTarget`; planned meals shown in their slots; no slot heads otherwise; no Garmin groups; toggle hidden. |
| Today, nothing logged, no target | lede `food.lede.nothing`; no meter; no macro line; planned meals; Je dagdoel row (NONE). |
| Today, logged, target | `food.lede.left` + `food.lede.leftTail` / `food.lede.over` + `food.lede.eatenTail` / `food.lede.atTarget` + `food.lede.eatenTail`. |
| Today, logged, no target | `food.lede.eaten`, no tail, no meter. |
| Another day | logged: `food.lede.eaten` + `food.lede.pastTail` (target) / no tail; nothing: `food.lede.nothingPast` [+ `food.lede.pastTail`]. Eyebrow `food.title` alone: the stepper beside it already names the date ("Eten · ma 30 nov" next to "‹ ma 30 nov ›" said the date twice in one line; F5 review). `food.eyebrow.day` is then unused. |
| `intakeSource: GARMIN` | lede and totals as above (the totals are Garmin's); under the macro line `food.garmin.source` (sub 15 ink2); Garmin items read-only in their slots (§7). |
| `incomplete: true` | the checkbox is checked; nothing else changes (no dimming, no badge). |

### 3.4 Incomplete toggle (D59)

- Checkbox row (✓ in ink, `accent-color: ink` on the web, `.tint(ink)` on iOS), label `food.incomplete`, note
  `food.incompleteNote` under it (foot 13 ink2). **Saves on tap** (`PUT /api/food/days/{date} {incomplete}`, D2); no
  Opslaan. Failure: the box reverts, inline "Niet opgeslagen · Opnieuw" (D3's existing words) under the note.
- Shown when `intakeSource` ≠ NONE (a day with nothing logged is incomplete by ADR §3 anyway, so the switch would say
  nothing). Never a pre-ticked box.

## 4. Add flow (D56)

### 4.1 Container per platform

| Where | Container | Bar |
|---|---|---|
| iPhone; iPad content < 940 | sheet `.large` (iPad form sheet 580) | title `food.add.title` (today) / `food.add.titleDay` (other day) centre; **Klaar** top-trailing (each add commits on its own, like Settings, D21); no Annuleren at the root |
| iPad / web content ≥ 940 | docked right column of the day page (§3.2) | panel title `food.add.title` 17 680, no Klaar |
| web < 940 | page `/food/add?date=…` | back link "‹ Eten"; bottom row of each form: Annuleren left, commit right (D21 web) |

*(2026-12-24, #192: opened on a wider screen, by a link or a bookmark, the page keeps its form at 36rem, the width of its steps.)*

- The sheet / page **stays open after an add** (breakfast is three items): a polite result line `food.added` appears
  under the method switch ("✓ Havermout toegevoegd bij ontbijt."), the day page behind it re-reads. Klaar / back
  closes. Docked: the panel resets to its method pane and shows the same line.
- Pushed steps inside the container (amount step, estimate confirm): app = pushed in the sheet's own stack with
  native back = cancel and the commit as the bar's `.confirmationAction`; bar title is the **fixed word**
  (`food.amount.title` "Hoeveelheid", `estimate.confirmTitle` "Schatting"), never the product name (it collided with
  the bar buttons in the mock). Docked/web: the step replaces the pane, "‹ {pane}" text back at its top, commit at the
  bottom (ink capsule).

### 4.2 Method switch

```
[ Gepland | Zoeken | Beschrijven | Snel ]        <- small segmented 32 pt (D24 form), full width of the container
```
- Four segments on **both** clients. Barcode is not a segment: the app puts a scan button beside the search field
  (§4.4); the web accepts a typed barcode in the same field. Same words, same order everywhere.
- **Gepland** is hidden when the day has no unlogged planned meal (disabled = hidden). Default segment: Gepland when
  it is shown, else Zoeken. The choice is not remembered between openings.
- The slot (`meal.*`) is **not** chosen at the root (two stacked segmented controls is an anti-pattern): it is a
  "Maaltijd" picker in each commit step (amount step, Snel form, estimate confirm). Default for **today**: by the
  clock (before 10:30 Ontbijt, 10:30–15:00 Lunch, 15:00–17:00 Tussendoor, 17:00–21:00 Avondeten, after 21:00
  Tussendoor). **Other days:** no default; the picker shows `food.slot.pick` and commit without a slot shows
  `food.slot.missing` under it. A guessed slot for yesterday would be fake data (D56).
- *(F6 review)* The picker may be a native menu (preferred on iOS) or four chips. Chips: the selected chip is
  `surface` with a 1.5 pt ink outline and 600 label (the segmented control's selected state), **never ink-filled**: an
  ink-filled chip next to the ink commit capsule made two black fills per pane (D6), and on the 393 phone it read as
  a second button. Chips that wrap to a second line leave one chip alone on it; a menu avoids that.

### 4.3 Gepland pane

```
Gepland  Linzensoep                         ( Gegeten )
         Avondeten · 1 portie · 420 kcal
Uit je weekplan. Eén tik voegt 1 portie toe; je kunt het daarna aanpassen.    <- food.planned.paneNote, foot ink2
```
- The day's unlogged planned meals; same row and behaviour as on the page (§3.1), line 2 adds the slot. Servings ≠ 1:
  log, then change the entry (§6).
- Recipes (ADR ruling F1.1, `GET /api/food/recipes?q=`) do **not** live here but in the Zoeken pane (§4.4): this pane
  is hidden on days without an unlogged planned meal, so recipes here would be unreachable on most days, and one
  search field for everything you can add is simpler (F5 review; replaces the earlier "Andere recepten" proposal).

### 4.4 Zoeken pane (Open Food Facts + recent)

```
[ Zoek een product of typ een barcode          Zoek ] [▥]   <- outlined field 44, text button "Zoek" inside;
                                                              app: scan button 44 × 44 outline, SF barcode.viewfinder
✓ Havermout toegevoegd bij ontbijt.                         <- result line after an add (polite)
Eerder toegevoegd                                           <- before a search: GET /api/food/recent (no OFF call)
Havermout                                              ›
Huismerk · 60 g · 225 kcal
…
— after submit —
Griekse yoghurt 10%                                    ›    <- results, max 20, no paging
Huismerk · 120 kcal per 100 g
Yoghurt Grieks met honing                              ›
calorieën onbekend
Productgegevens: Open Food Facts (ODbL)                     <- off.attribution, under the OFF results
Recepten uit Mealie                                         <- food.search.recipes (F1.1), same submit, only when matches
Energiebol                                             ›    <- line 2 "1 portie · 108 kcal" / food.planned.noKcal
Je zoekwoorden en barcodes gaan naar Open Food Facts, verder niets.   <- off.privacy, foot ink3, always in this pane
```
- **Search on submit only** (Enter / keyboard search key / "Zoek"), never as you type (OFF terms, ADR §4). 3–80
  characters; under 3 the client shows `error.QUERY_TOO_SHORT` under the field and does not call (the server's 400
  maps to the same words).
- **Recipes (F5 review):** the same submit also asks `GET /api/food/recipes?q=` (the user's Mealie cache, no external
  call); matches follow the OFF block under `food.search.recipes` (section label 15 600 ink2, like "Eerder
  toegevoegd"), rows as results: tap → servings step (MEALIE), or Snel with the name when `kcalPerServing` is null
  (F1.6). No matches: no section. A typed barcode skips the recipe call. When OFF answers 429/502 the recipe matches
  still show (they are local) between the error line and "Eerder toegevoegd"; `food.search.none` only when both are
  empty.
- **Typed barcode (both clients):** a query of 6–14 digits (6–7 since batch 4: own barcodes, ADR 0022 F28.2; an own barcode never reaches Open Food Facts) goes to `GET /api/food/products/barcode/{code}` instead of
  the search; found → amount step directly. This is the web's barcode path (the web has no camera flow) and costs the
  app nothing.
- **Scan (app only):** the button opens VisionKit `DataScannerViewController` full screen through the Swift shell
  (hint `food.scan.hint`, Annuleren top-leading); first recognised EAN/UPC → lookup → amount step; while looking up,
  `food.barcode.looking` with the 15 pt spinner in the pane. `isSupported == false` (simulator, old devices): the
  button is hidden. Camera denied: the pane shows `food.scan.noCamera` + `food.scan.allow` (ink 600 text, opens the
  system settings for the app).
- *(F6 review)* **App field with the scan button:** the field, the in-field "Zoek" and the 44 pt scan button do not
  fit at 393: the placeholder `food.search.placeholder` was cut to "Zoek een product of typ een", losing "barcode",
  which is the hint for the typed-barcode path. When the scan button shows, the app drops the in-field "Zoek"; the
  keyboard's search key (return key type `.search`) submits, as iOS search fields do. When the scan button is hidden
  (simulator, unsupported devices) "Zoek" stays. Either way a submit dismisses the keyboard, so the results are not
  half under it.
- Result row = one button → amount step. Line 2: `food.search.resultLine` (`[{brand} · ]{per100}`), or
  `food.search.noKcal` when `per100.kcal` is null. Recent row line 2: `[{brand} · ]{amount} · {kcal} kcal` of the last
  use; tap → amount step prefilled with that amount. **Gap:** §7 does not give the shape of `GET /api/food/recent`; the
  design needs name, brand, source, productCode, last amount + unit, kcal (hand-back).
- **States** (inline in the pane, one sentence, never a toast, never a tinted box):

| Response | Shows | Then |
|---|---|---|
| loading | 15 pt spinner left of "Zoek"; results area keeps the recent list until the answer | |
| 200, `products: []` | `food.search.none` | text verb `food.search.toQuick` "Snel invoeren" (switches to Snel with the query as name) |
| 404 `PRODUCT_NOT_FOUND` (barcode) | `error.PRODUCT_NOT_FOUND` | verbs `food.notFound.byName` "Zoek op naam" (clears the field, focus in it) · `food.search.toQuick` |
| 429 `FOOD_RATE_LIMIT` | `error.FOOD_RATE_LIMIT` + `food.offDown.recent` (foot ink2) | recent list stays below; no auto-retry, no countdown |
| 502 `FOOD_SOURCE_UNAVAILABLE` | `error.FOOD_SOURCE_UNAVAILABLE` + `food.offDown.recent` | same |
| recent fails / empty | no "Eerder toegevoegd" section (silent; nothing to say) | |

### 4.5 Amount step (OFF product)

```
‹ Zoeken            Hoeveelheid            Toevoegen     <- app bar; docked/web: "‹ Zoeken" + bottom commit
Griekse yoghurt 10%                                      <- title 17 680 (the product name lives here)
Huismerk · 120 kcal per 100 g                            <- foot ink2
Hoeveelheid  [ 150 ]   [ g | portie ]                    <- number field (Intl decimal) + unit track (only with servingG)
1 portie = 1 bakje (150 g)                               <- food.amount.serving with servingLabel, foot ink3
Maaltijd     [ Tussendoor ⌄ ]                            <- slot picker (§4.2 default rule)
180 kcal · eiwit 9 g · koolhydraten 6 g · vet 15 g       <- live preview, numbers 640 ink, recomputed per keystroke
Ingevoerd door de Open Food Facts-gemeenschap. Een indicatie: kijk op het etiket als het precies moet.   <- off.note
Productgegevens: Open Food Facts (ODbL)                  <- link = this product's page
```
- Default amount: `servingG` when present (unit "portie", 1), else 100 g/ml. Preview = `per100 × amount / 100`
  (servings × `servingG`), kcal rounded to whole, grams to whole. `per100.kcal` null: *(ADR 0022 F12.1, replaces the
  kcal field)* the product opens Snel (§4.9) with its name (and brand) prefilled, as F1.6 does for a kcal-less recipe;
  `food.amount.kcalMissing` is unused. The amount step validates name, amount and kcal only: converted OFF macros that
  fail the 4/4/9 rule are stored as unknown by the server (F6.2), never rejected in the client.
- *(F6 review)* Switching the unit track converts the amount so the food stays the same: portie → g/ml =
  amount × `servingG`, g/ml → portie = amount ÷ `servingG` (one decimal). Keeping the number ("1 portie" → "1 g")
  silently turned a 180 kcal yoghurt into 1 kcal in the preview.
- Commit `food.amount.add` → `POST {source: OFF, productCode, name, amount, unit, kcal, proteinG, carbsG, fatG, slot,
  date}`. 400 `INVALID_NUTRITION` → the field's line (§11 error table) under the field named by `field`.

### 4.6 Open Food Facts attribution (ODbL; D60)

- Words `off.attribution` = "Productgegevens: {source} ({license})": `{source}` = `off.source` "Open Food Facts" as a
  link (to the product page `https://world.openfoodfacts.org/product/{code}` when one product is shown, else
  `https://world.openfoodfacts.org`), `{license}` = `off.licenseName` "ODbL" as a link to
  `https://opendatacommons.org/licenses/odbl/1-0/`. Foot 13 ink3, links ink2 underlined (600 not needed in a foot).
- **Where:** under search results; in the amount step; in the entry editor of an OFF entry (product link); at the end
  of the day page when `offAttribution` is true; on the docked panel under results. Never inside an entry row (one
  line per screen is enough; the rows are OFF data, the page foot names it).
- OFF data stays OFF data: no merged "verified" claims, no mixing of OFF values with other sources in one row.

### 4.7 Snel pane

```
Naam             [                         ]   Mag leeg blijven      <- food.quick.name + food.quick.nameHint
Calorieën (kcal) [      ]                                            <- required
Eiwit (g) [   ]  Koolhydraten (g) [   ]  Vet (g) [   ]               <- optional, one row of three (phone: 3 × ⅓)
Eiwit, koolhydraten en vet mogen leeg blijven.                       <- foot ink3
Maaltijd         [ Lunch ⌄ ]
                                              ( Toevoegen )          <- the pane's ink capsule (app: in the pane, the bar has Klaar)
```
- `POST {source: QUICK, name (may be empty), kcal, macros|null, slot, date}`. **Gap:** §7 lists `amount`/`unit` for
  every POST; for QUICK the client sends `amount: 1, unit: "serving"` unless the architect rules otherwise. Errors
  inline per field (§11).

### 4.8 Beschrijven pane (estimate request)

```
Wat heb je gegeten?                                          <- label 15 560 ink2
┌──────────────────────────────────────────────┐
│ Bijvoorbeeld: twee boterhammen met kaas en    │            <- multi-line, 3–500, grows to 6 lines
│ een appel                                     │
└──────────────────────────────────────────────┘
                                   412 van 500              <- estimate.count from 450 on
Je beschrijving gaat naar Google Gemini om te schatten. Noem je een merk, dan zoeken we dat product op bij Open
Food Facts. Er gaat verder niets mee.                        <- estimate.privacy, foot ink2
( Schat in )                                                 <- the pane's ink capsule
```
- `POST /api/food/estimate {text, language}` (language = the app's switch). While it runs (up to 30 s):
  `estimate.working` with the 15 pt spinner where the button was; the field stays readable; leaving the pane cancels
  nothing on the server (nothing is stored anyway). 200 → the confirm step (§5).
- `{provider}` = `providerName` from `GET /api/coach/connection` (ADR 0021 R4) or `provider.unknown`.
- **States:** 409 `COACH_DISABLED` → `error.COACH_DISABLED` + "Coach aanzetten" (`optin.title`, the pane's ink
  capsule: in this state the field and "Schat in" are not shown, so it is still one ink button per pane) → the opt-in
  (week-coach §9). Known before the call (coach off in `GET /api/coach/profile`): the pane opens in this state, no
  field. 503 `COACH_UNAVAILABLE` / no model linked → `error.COACH_UNAVAILABLE` + `chat.connect` "Taalmodel koppelen ›"
  (web: `/settings/coach`; app: the settings sheet at the Coach page's Taalmodel form, a native page per D52 / R32,
  never the browser). 429 `ESTIMATE_DAILY_LIMIT` →
  `error.ESTIMATE_DAILY_LIMIT` + `food.search.toQuick`. 502 `ESTIMATE_FAILED` → `error.ESTIMATE_FAILED` + "Probeer
  opnieuw" (resends the same text). Text kept in every error state.
- **Which states keep "Schat in" (F5 review; disabled = hidden, system §4).** A button that can only fail again is a
  doomed tap, and two controls for one action is one too many:
  - Known unlinked before the call (`GET /api/coach/connection` `provider: "none"`, coach on): like COACH_DISABLED, the
    pane opens without field and "Schat in": `error.COACH_UNAVAILABLE` + "Taalmodel koppelen ›" only. A 503 after a
    call: the field stays (text kept), "Schat in" hidden.
  - `ESTIMATE_DAILY_LIMIT`: field stays readable, "Schat in" hidden for this visit; the verb `food.search.toQuick`
    is the way on.
  - `ESTIMATE_FAILED`: field and "Schat in" stay; **no separate "Probeer opnieuw" verb** — "Schat in" resends the field
    (unchanged or rewritten, as the error words suggest). The error line sits between the privacy foot and the button,
    one sentence, no inline verb (an inline 44 pt verb inside a wrapped sentence doubled its line height in the shots).

## 5. Estimate confirm (D57; S1: never stored without an explicit POST)

```
‹ Beschrijven           Schatting           3 toevoegen    <- app bar: commit = estimate.addShort (bar room)
Schatting van de coach                                     <- title 17 680 (docked/web: + "‹ Beschrijven" above)
Kijk elk onderdeel na en pas aan wat niet klopt. Pas na Toevoegen staat het in je dag.
Maaltijd   [ Lunch ⌄ ]                                     <- one slot for the whole estimate
Volkoren boterham                              220 kcal    <- item read mode: name | kcal 400 ink tabular
2 porties · eiwit 9 g                                      <- amount · protein, foot ink2
Aanpassen   Weglaten                                       <- ink 600 text verbs, ≥ 20 pt apart
Jonge kaas                                     145 kcal
  Naam [Jonge kaas]                                        <- "Aanpassen" opens the fields in place
  Hoeveelheid [40] [g ⌄]   Calorieën (kcal) [145]
  Eiwit (g) [10]  Koolhydraten (g) [0]  Vet (g) [11]
Weglaten
Appel …
1 onderdeel kon de coach niet goed schatten; dat is weggelaten.   <- only when dropped > 0, foot ink2
( Annuleren )                                ( 3 toevoegen )   <- docked/web bottom row: ui-btn2 | ink capsule
```
- Bottom row (F5 re-check): with Annuleren beside it, `estimate.add.{one|other}` ("3 onderdelen toevoegen") wraps
  to two lines inside the capsule at 360 and in the 7:4 dock. The visible label is `estimate.addShort` ("3 toevoegen",
  as the app bar), and it is also the accessible name: no aria-label override, since "3 onderdelen toevoegen" does not
  contain "3 toevoegen" (WCAG 2.5.3 Label in Name). One line per capsule, always (D65).
- Every item is shown; nothing is pre-selected or pre-saved; the count in the commit is the items still in the list.
  "Weglaten" removes an item from the list (no confirm; "Opnieuw beschrijven" or the pane's back restores the request
  text). All items removed or `items: []` → `estimate.empty` + verbs `estimate.again` · `food.search.toQuick`.
- Fields validate before POST with the S1 limits (§11); the server's 400 lands under the field it names.
- Commit = one `POST /api/food/entries {source: ESTIMATE, …}` per item, in order. All 201 → back to the method pane
  with `estimate.saved.{one|other}`. A failure mid-way: the saved items leave the list, the failed one stays open
  with its error, and `estimate.partial` shows above the list (no silent loss, no double save on retry).
- Spoken: list labelled by the title; each item "{name}, {amount}, {kcal} kcal, schatting"; verbs carry the name
  ("Weglaten: Appel").
- **Which product (2026-12-16, ADR 0029 P6).** An item with products in Open Food Facts has one row between its note
  line and its verbs: the product line, then the verb with a disclosure chevron.

```
Kipfilet Jumbo                                 165 kcal
150 g · eiwit 37 g
Jumbo · 110 kcal per 100 g   Ander product ⌄               <- clear: foot ink2 | ink 600 verb
AH kipfilet                                     44 kcal
Meerdere producten gevonden   Kies product ⌃               <- doubt: foot 600 ink, until the person answers
    Welk product is het?                                   <- the list: indented 16; names on the web one step smaller than an item, in the app the same 15
    AH bio Kipfilet
    Albert Heijn · 126 kcal per 100 g
    Schatting van de coach                            ✓    <- always last; current = 600 + check
    110 kcal per 100 g
    Productgegevens: Open Food Facts (ODbL)
Aanpassen   Weglaten
```
  - A doubt never blocks "toevoegen": the coach's estimate stands. Any tap in the list answers it, also "Schatting van
    de coach": the line then reads "Schatting van de coach · 110 kcal per 100 g", the verb "Ander product".
  - A tap closes the list and gives the focus back to the verb. With "Aanpassen" open the list still stands above the
    fields. At an accessibility size the verb drops under the line and the check stands above the name.

## 6. Entry editor (D58)

- Opens from an entry row. App: sheet, **Annuleren top-leading · Opslaan top-trailing** (D21), title `food.edit.title`
  "Aanpassen". Web: the row expands in place into the form (bottom row Annuleren | Opslaan), one open at a time
  (D50 rule: one form, one ink button); docked layouts do the same. *(F6 review)* While an inline editor is open
  beside the docked panel, the editor's Opslaan is the page's ink button and the panel's commit (Toevoegen, Schat in,
  n toevoegen) drops to the outline style until the editor closes (the iPad shot had Opslaan and Schat in both ink).
- Fields by source: OFF → Hoeveelheid + unit (recomputes from the cached per-100 values the entry was made with:
  **Gap**, §7 entries carry no per-100; until the architect adds it, OFF entries edit as QUICK-like fields with kcal and
  macros editable, the amount as a plain field), slot, plus the OFF attribution line with the product link. ESTIMATE /
  QUICK → name, amount + unit, kcal, protein, carbs, fat, slot (*F12.3:* QUICK has no amount field; the PATCH sends kcal
  and all three macros together, an emptied macro = unknown). PLANNED / MEALIE → servings stepper (0,5 steps, 0,5–20)
  + slot, note `food.edit.recipeNote` (the server computes nutrition, client values ignored).
- **Verwijderen** last (ink 600, ≥ 24 pt gap + hair, D12): iOS native action sheet title `food.edit.deleteConfirm`,
  message `food.edit.deleteNote`; web inline row Annuleren first, outline "Verwijderen". After 204: back, re-read,
  polite `food.deleted` under the slot head.
- 404 `ENTRY_NOT_FOUND` → `error.ENTRY_NOT_FOUND`, close, re-read.

## 7. Garmin items and the day-intake rule (D58)

ADR §1: a day counts GarminCoach entries when there is at least one; otherwise Garmin's totals. Never both. The page
says which applies, in words, where it changes the numbers.

| `intakeSource` | Garmin items (`source: GARMIN`, `hidden: false`) | Hidden ones |
|---|---|---|
| GARMIN | in their slots like entries, line 2 `food.entry.note.GARMIN`, **not** buttons to the editor: each is a disclosure that shows macros + "Verbergen" (`food.garmin.hide`, ink 600). Under the macro line: `food.garmin.source` ("…once you add something here, only what you log here counts") | group at the end |
| GARMINCOACH | **not** in the slots: one collapsed group at the end, head `food.garmin.notCounted` + " · " + `food.garmin.notCountedCount`, ⌄; expanded: note `food.garmin.notCountedNote`, then the rows (same disclosure, "Verbergen") | group at the end |
| NONE | (none exist) | group at the end if any |

- Hidden group: head `food.garmin.hidden.{one|other}` ⌄; expanded: note `food.garmin.hideNote`, rows with "Tonen"
  (`food.garmin.show`). Hide/show = `PATCH {hidden}`, saves on tap, no confirm (reversible); failure reverts with
  "Niet opgeslagen · Opnieuw".
- Invalid GARMIN items (ADR 0022 F11; F5 re-check): they sit in the hidden group, line 2 is `food.garmin.invalidNote`
  **instead of** `food.entry.note.GARMIN` (the group is Garmin-only, so "uit Garmin Connect" adds nothing; the note says
  why the row has no kcal and does not count), kcal "—", no verb, not a disclosure; spoken: name, amount, the note.
- Never an "Importeren" verb, never a sync control here (the import is the regular Garmin sync).

## 8. Target page "Dagdoel" (D61)

### 8.1 Phone

```
‹ Eten
Dagdoel                                                    <- eyebrow sub 560 ink2 (h1 is the lede)
2.250 kcal is je doel voor vandaag.                        <- lede: head 760 + tail 440 (target.lede + target.ledeTail)
Je verbruik, min wat je wilt afvallen, plus je training.   <- target.how, sub 15 ink2
┌ panel (surface, radius 20) ─────────────────────────────┐
│ Je verbruik                                 2.600 kcal  │ <- label sub ink | value num 640 tabular, right
│ geschat uit wat je at en hoe je gewicht veranderde      │ <- target.expenditure.{source}, foot ink3
├─────────────────────────────────────────────────────────┤
│ Afvallen, 0,5 kg per week                  − 550 kcal   │ <- target.deficit (pace from the coach profile)
├─────────────────────────────────────────────────────────┤
│ Je training vandaag                        + 200 kcal   │ <- target.training; note target.training.note / .none
│ uit je weekplan                                         │
├─────────────────────────────────────────────────────────┤
│ (Ondergrens                                + 130 kcal)  │ <- only with floorApplied (§8.3)
╞═════════════════════════════════════════════════════════╡ <- 1.5 pt ink rule
│ Dagdoel                                     2.250 kcal  │ <- 680 | 640
│ afgerond op 10 kcal                                     │
├─────────────────────────────────────────────────────────┤
│ Eiwit                                           144 g   │
│ 1,8 g per kilo van je streefgewicht                     │
└─────────────────────────────────────────────────────────┘
De laatste 8 weken                                         <- section title 17 680
(history chart, §9)
Zo leert het                                               <- section title
Geleerd uit 22 volledig bijgehouden dagen in de laatste 4 weken. Het past zich elke dag een beetje aan.
(the line `target.learn.complete`, ADR 0022 §10; new words since F38)
Lager dan je ondergrens gaat je dagdoel nooit: niet onder je rustverbruik in Garmin en nooit onder 1.200 kcal.
──────────────────────────────
Tempo aanpassen                         0,5 kg per week ›   <- door row → Settings › Coach
──────────────────────────────
Je dagdoel is een schatting om op te sturen, geen voorschrift.   <- target.disclaimer, foot ink3, last
```
- The ledger is the one panel (a detail page may have cards, system §4). Numbers right, tabular, signs U+2212 / "+"
  with a no-break space. Rows always in this order; the deficit row uses `target.deficit.hold` (pace 0) or
  `target.deficit.atGoal` (pace > 0, `deficitKcal` 0) as its label, value "0 kcal".
- The page always shows **today's** target (`GET /api/food` without a date). Opened from another day, it still
  explains today (the past day's lede already names that day's target).
- `{pace}` comes from `GET /api/coach/profile` `weightPaceKgPerWeek`; while it loads the deficit row label is
  `target.deficitPlain` "Afvallen" (no number).
- Protein note: `target.proteinNote.goal` when a goal weight exists (profile or Garmin goal), else
  `target.proteinNote.weight`.

### 8.2 Wide (content width ≥ 940)

7 : 4 like D28: left = eyebrow, lede, how-line, ledger, De laatste 8 weken (chart at column width); right = Zo leert
het, Tempo aanpassen, disclaimer. Cap 1240.

### 8.3 Source and safety states

| Case | Lede | Ledger | Zo leert het |
|---|---|---|---|
| GARMIN | `target.lede` + `target.ledeTail` | expenditure note `target.expenditure.GARMIN` | `target.learn.GARMIN` with {n} = complete days in the last 28 of history (counted by the client from `days[].complete`) |
| ADAPTIVE | same | note `target.expenditure.ADAPTIVE` | `target.learn.ADAPTIVE` with {n} |
| NONE (`target` null) | `target.ledeNone` (head only) + `target.noneBody` (sub ink2) | **no ledger** (nothing to add up; no invented numbers) | `target.learn.GARMIN` progress line + `target.learn.complete` |
| `floorApplied` | same | extra row `target.floor` with value `target.kcal − (expenditure − deficit + training)` before the rule, note `target.floorRowNote` | `target.floorNote` (see below) |

- *(F6 review)* `target.floorNote` is the last line of Zo leert het **whenever a target exists** (GARMIN and ADAPTIVE,
  floor applied or not, as in the §8.1 mock); not in the NONE state (there is no target to bound yet, and that page
  already has four paragraphs). The web did this; the app showed it only with `floorApplied` or NONE.
| `weightGrip.state` SPARSE or NOISY (ADR 0022 F24.8.5; replaces the old "weight missing at either end of the window" trigger) | | | + `target.learn.weight` |
| `weightGrip.state` SPARSE or NOISY (ADR 0022 F24), any source | | | + `target.grip.SPARSE` / `target.grip.NOISY`, one line under `target.learn.weight` |
| source ADAPTIVE and `weightGrip.state` SPARSE or NOISY (F24.8.2) | | | `target.learn.KEPT` instead of `target.learn.ADAPTIVE` |

- Loading: static `band` blocks (lede 1 line, ledger 5 rows × 52, chart 132 + 72). Error: `target.loadError` (as the
  day page). History error: the chart area shows `target.historyError` only; the ledger stays.

## 9. History chart "De laatste 8 weken" (D62; system §6 grammar)

D81 amendment (2026-12-02, `polish-b1.md` §2 G1–G4): the two end labels are averages and say so ("gem. verbrand
2.560", "gem. 84,2 kg"); the key says "dagdoel" and "verbrand (gemiddelde)"; `target.history.target` is retired; at
accessibility sizes the key puts one entry per line and an end label that does not fit the gutter wraps as name over
number, never truncated. The expenditure line still ends yesterday (the through-today proposal is not taken now).

```
                                                  gem. verbrand 2.560   <- end label in the right gutter (96 phone /
 ───────────────────┐________________________________                      120 wide), ink, 12/14 560, at the last value
   •   ▬•  ▬   •▬  ▬ •     ▬• ▬  ▬•   ▬   ▬•  ▬ ▬•                          (expenditure only; F5 review)
 ▬•  ▬   ▬•  ▬   •▬   ▬ ▬•   ▬  •  ▬• ▬   •▬ ▬  ▬•
 ────────────────────────────────────────────────────── (baseline edge-bg)
 ○    ○       ○  ○○                ○         ○           niet volledig  <- lane 14 pt: hollow ink3 r 2.5
 5 okt                 2 nov                   vandaag                    <- axis HTML 12 ink3, 3 labels
 • gegeten, volledige dag   ▬ dagdoel   — verbrand (gemiddelde)            <- key line 12 ink2, drawn series only
 ╲___________________________________________○     gem. 84,2 kg          <- weight small multiple, 72 high
 — gewicht (7-daggemiddelde)
```
- **Plot 1 (intake vs target), 56 days, height 118 + 14 lane (phone), 160 + 14 (wide):** complete days = ink dot r
  2.5 at `intakeKcal`; each day's `targetKcal` = a 2 pt ink dash (80 % of the day's width); `expenditureKcal` =
  a **solid 1 pt `ink2` step line** (F5 review: drawn dashed, it was indistinguishable from the target, because on a
  phone 56 per-day dashes at one value read as a dashed line too; the key's "▬ doel" then pointed at nothing solid.
  Broken + heavy + ink = target, continuous + thin + ink2 = expenditure). Key glyphs match: "▬" 10 × 2 ink, "—" 14 × 1
  ink2. **One end label only, `target.history.expenditure`** (F5 review): the last plotted target is yesterday's
  training-adjusted value, and "doel 2.150" under the lede "2.310 kcal is je doel" contradicted it; today's target is
  the lede and the ledger, and a dot on its dash needs no number. `target.history.target` is then unused (retired by
  D81). The end label reads "gem. verbrand {kcal}": each day's stored expenditure is a 7-day mean or the learned
  estimate (D81). y-domain = union(complete intakes, targets, expenditure) ± 12 % (rule 5): dots and
  dashes do not need a zero baseline, bars would, and 56 bars from zero hid the differences under a wall of ink (mock).
  **Incomplete days** (`complete: false`, intake non-null) are hollow `ink3` dots in the **lane under the baseline**,
  not at their value: a partial day's number is not that day's intake, and plotting it would look like a collapse
  (anti-pattern "partial running total as the last point"). Days without intake: nothing. Today is not plotted (it is
  still running).
- Why dashes per day and not a target line: the target moves daily with training (+0/+100/+200/+300); a connected
  step line became a comb that drowned the dots. A dot sitting on its dash reads "on target" without a scale.
- **Plot 2 (weight)**: `weightAvg7Kg` as the weight mini's grammar (D46): 2 pt ink line, the standard now mark, end
  label "gem. {kg} kg" (`target.history.weightEnd`, D81); shares plot 1's x positions (same left edge and gutter, so weeks line up). < 3 weight points: no
  plot 2. Together they tell the adaptive story: eating under the expenditure line, the weight line going down.
  *Amended 2026-12-24 (ADR 0048 R40):* here the now mark stays on the end of the average line, the value of its label
  "gem. {kg} kg".
- < 3 complete days in 56: no plot 1, the text `target.history.few` instead (rule 11).
- **No reference series in the 56 days** (every `targetKcal` and `expenditureKcal` null, e.g. source NONE): no plot 1
  and no key (F5 review: five dots with no dash, line or number had nothing to be read against, and union ± 12 %
  stretched a 400 kcal spread to the full height). Plot 2 still draws when it has ≥ 3 points; the learn section
  carries the progress. Both plots missing: the section shows `target.history.few`.
- The key lists only the series that are drawn (a key entry for an absent series is the "key points at something
  invisible" anti-pattern). Entries: `target.history.keyIntake`, `keyTarget` ("dagdoel"), `keyExpenditure`
  ("verbrand (gemiddelde)"). At accessibility sizes the app's key row (`FoodTarget.KeyRow`) puts one entry per line (D81).
- End labels are never truncated: one that does not fit the gutter wraps as name over number ("gem. verbrand" /
  "2.560") (D81).
- No hue (food and weight are not metrics), no green/red for over/under (D63).
- Spoken: both plots `aria-hidden`; a visually hidden list "per week" follows: `target.history.weekSpoken` for each of
  the 8 ISO weeks (mean intake over complete days, mean target, complete days of 7).

## 10. Settings › Coach: pace (ADR 0022 §5; D61)

- "Wat de coach van je weet" (week-coach §10) gains a row after Streefgewicht: `profile.pace` "Afvaltempo", read value
  `profile.pace.value` "{kg} kg per week" or `profile.pace.hold` "Gewicht vasthouden".
- Form control: the 4-segment settings segmented control (D51 single-choice style) `[ Vasthouden | 0,25 | 0,5 | 0,75 ]`
  with the unit caption `profile.pace.unit` "kg per week" after it and the note `profile.paceNote` under it. Default
  0,5 is shown as selected only because it is the stored value (ADR §5 default), never a client pre-pick.
- Entry from the target page's "Tempo aanpassen ›": web `/settings/coach` with the form open at Afvaltempo; app opens
  the settings sheet at the Coach page with the profile form pushed (D52: native pages in the sheet, Annuleren /
  Opslaan in the bar).

## 11. Formatting rules (both clients)

- Numbers via `Intl` only: kcal whole numbers with grouping ("2.250" / "2,250"); grams whole numbers in rows, totals
  and previews; one decimal only inside editor fields; kg one decimal ("0,5 kg"); pace "0,25".
- **No-break space** (U+00A0) between a number and its unit ("820 kcal", "48 g", "0,5 kg", "200 ml", "1 portie") and
  after a sign ("− 550 kcal"). Minus is U+2212, never a hyphen.
- Separator " · " (space, U+00B7, space). Curly quotes ‘ ’ around a query. Ellipsis U+2026.
- Composed values start with a capital only at the start of a line or value cell; parts after " · " are lower case.
  `{slot}` inside a sentence is lower case ("toegevoegd bij ontbijt"); as a label it is capitalised ("Ontbijt").
- Plurals: `.one` / `.other` keys (ADR 0021 convention); `meal.servings.*` for portions.
- Ledes = head (760) + " " + tail (440). A head without a full stop continues into its tail ("Nog 820 kcal" + "voor
  vandaag."); a head with a full stop is a sentence of its own and may stand alone ("190 kcal boven je doel." + "Je
  at 2.440 kcal.").
- Optional parts are written `[ · {x}]` in the words table: the separator and the part appear together or not at all.
- Units shown: "g", "ml", portions as `meal.servings.*`. `unit: "serving"` with an OFF `servingLabel`: the label is
  shown only in the amount step (`food.amount.serving`), in OFF's own language, as sent.
- `null` macros: the part is omitted (never "0 g", never "—" inside a sentence). A null entry name (QUICK) =
  `food.entry.unnamed`.

### Error lines (§7 codes; inline under the field or in the pane, never a toast)

| Code (+ `field`) | Words | Where |
|---|---|---|
| `INVALID_NUTRITION` `kcal` | `error.INVALID_NUTRITION.kcal` | under Calorieën |
| `INVALID_NUTRITION` `proteinG` / `carbsG` / `fatG` | `error.INVALID_NUTRITION.macro` | under that field |
| `INVALID_NUTRITION` `macros` (consistency rule) | `error.INVALID_NUTRITION.macros` | under the macro row (**Gap:** the ADR does not name the `field` for the 4·p + 4·c + 9·f rule; proposal `macros`) |
| `INVALID_NUTRITION` `amount` | `error.INVALID_NUTRITION.amount` (g/ml) / `.amountServing` | under Hoeveelheid |
| `INVALID_NUTRITION` `name` | `error.INVALID_NUTRITION.name` | under Naam |
| `INVALID_NUTRITION` other / none | `error.INVALID_NUTRITION` | above the commit |
| `INVALID_SOURCE` | `error.INVALID_SOURCE` | above the commit |
| `ENTRY_NOT_FOUND` | `error.ENTRY_NOT_FOUND` | the editor, then re-read |
| `PRODUCT_NOT_FOUND`, `FOOD_RATE_LIMIT`, `FOOD_SOURCE_UNAVAILABLE`, `QUERY_TOO_SHORT` | `error.*` | Zoeken pane (§4.4) |
| `COACH_DISABLED`, `COACH_UNAVAILABLE`, `ESTIMATE_DAILY_LIMIT`, `ESTIMATE_FAILED` | `error.*` | Beschrijven pane (§4.8) |

## 12. Spoken order (VoiceOver / TalkBack / screen readers; keyboard order = reading order)

- **Vandaag:** unchanged, with "Eten: {value}" after Gepland.
- **Eten:** back → eyebrow → previous day → date → next day → h1 lede → meter ("1.430 van 2.250 kcal gegeten") →
  macro line → Je dagdoel → Eten toevoegen → slots (`section` per slot, heading = slot name + total; entries a list;
  each entry one button "{name}, {amount}, {kcal} kcal[, {note}]. Aanpassen") → planned row ("Gepland: Linzensoep,
  1 portie, 420 kcal" + button "Gegeten: Linzensoep") → Garmin groups (disclosure buttons with count) → incomplete
  checkbox (label + note as its description) → attribution links. Docked: the add panel is its own landmark
  (`complementary`, labelled "Eten toevoegen") after the main column.
- **Add flow:** bar (Klaar) → method switch (radio group) → pane content → result line (polite live region).
- **Dagdoel:** back → eyebrow → h1 → how-line → ledger (a list; each row "Je verbruik: 2.600 kcal, geschat uit …")
  → chart section heading → hidden weekly list → Zo leert het → Tempo aanpassen → disclaimer.
- Dynamic Type to AX5: entry rows stack amount under the name, kcal stays right; the Vandaag value wraps; the method
  switch labels wrap to two lines inside 32+ pt segments (they grow); nothing truncates.

## 13. States summary per screen

| Screen | Loading | Empty | Error | 502 |
|---|---|---|---|---|
| Vandaag row | band block in value cell | `food.row.nothing` / `food.row.target` | "—", spoken `food.row.unavailable` | "—" |
| Eten | band blocks (§3.3) | §3.3 nothing-logged rows | `food.loadError` + web retry | shared |
| Add: recent | keep pane, no section | no section | silent | silent |
| Add: search/barcode | spinner by Zoek | `food.search.none` / `error.PRODUCT_NOT_FOUND` | 429/502 lines | `error.FOOD_SOURCE_UNAVAILABLE` |
| Add: estimate | `estimate.working` | `estimate.empty` | §4.8 | §4.8 (`ESTIMATE_FAILED` words for a 502 from the proxy too) |
| Dagdoel | band blocks | NONE row of §8.3 | `target.loadError` | shared |
| History | band block 132 + 72 | `target.history.few` | `target.historyError` | same line |

## 14. Shots the implementers deliver (review round; after the last build)

Web 360 / 1440 light + dark, plus 3440 light for `/food` and `/food/target` (layout pages): `/food` on `food-day`,
`food-empty`, `food-garmin`, `food-over`, `food-past`, `food-target-none` (row and page), error; `/food` 1440 with the
docked panel on each pane (Gepland, Zoeken recent, Zoeken results, amount step, Beschrijven idle / working / confirm
with one item open, Snel) and on `food-rate-limit`, `food-not-found`, `food-source-down`, `food-estimate-off`,
`food-estimate-limit`, `food-estimate-failed`; `/food/add` at 360 for the same panes; `/food/target` on `food-day`
(GARMIN), `food-target-adaptive`, `food-target-none`, `food-floor`; Vandaag 390 long + 1440 on `food-day`,
`food-empty`, `food-over`, `food-target-none` (row variants); `/settings/coach` read + form with Afvaltempo.
App 393 + 1180 light + dark: the same set (1180 = docked panel), plus the scan button, camera-denied state, the
entry editor sheet with the delete action sheet, and one simulator pass (Vandaag → Eten → Toevoegen sheet → amount
step → back; Dagdoel). Run `tools/screenshot.mjs` (exit 0 = no overflow) and the JVM snapshots.

## 15. Fixture scenarios for `tools/fixture-server.mjs`

The server reads `tools/fixtures/<scenario>/<METHOD>_<path>.json` (numeric segments as `N`, only `?week=` is part of
the lookup), shifts every date by the pinned "now", and wraps errors as `{"$status": 429, "$body": {"code": "…"}}`.
Fixture today is **Tuesday 2026-12-01**. Routes the food screens call: `GET_food.json`, `GET_food_target_history.json`,
`GET_food_recent.json`, `GET_food_products.json`, `GET_food_products_barcode_N.json`, `POST_food_estimate.json`;
writes (`POST_food_entries`, `PATCH_food_entries_N`, `DELETE_…`, `PUT_food_days_<date>`) can use the echo default.

- **`_base` additions** (so every existing scenario still draws Vandaag): `GET_food.json` = the `food-day` content;
  `GET_food_target_history.json` (GARMIN, 56 days, 9 complete in the last 28, weight from 86,1 to 84,2 with 3
  missing days, 6 incomplete days); `GET_food_recent.json` (6 items: OFF ×4 with brand, MEALIE, QUICK);
  `GET_food_products.json` (8 products, one with `per100.kcal: null`, one with `servingG`/`servingLabel`, one `ml`);
  `GET_food_products_barcode_N.json` (found, with serving); `POST_food_estimate.json` (3 valid items, `dropped: 1`);
  `GET_coach_profile.json` gains `weightPaceKgPerWeek: 0.5`.

| Scenario | What differs from `_base` | Shows |
|---|---|---|
| `food-day` | (= base) target GARMIN 2250/144, expenditure 2600, deficit 550, training +200; 10 entries over Ontbijt/Lunch/Tussendoor (OFF ×5 with brands, ESTIMATE ×2, QUICK unnamed ×1, PLANNED ×1, MEALIE ×1; one with null macros); unlogged planned DINNER (Linzensoep 420) and planned SNACK with `kcalPerServing: null`; 2 GARMIN visible (not counted) + 1 hidden + 1 invalid (`kcal: null`, F11); `offAttribution: true`; totals equal the entries (1430 kcal / 54,5 / 149,7 / 60,4 g; F5 fix round), remaining 820/89,5 | day page, row "Nog 820 kcal · nog 90 g eiwit", Garmin not-counted group, hidden group with the invalid item, null-macro foot |
| `food-empty` | no entries, `intakeSource: NONE`, totals 0, remaining = target, one planned DINNER | row "Doel 2.250 kcal · 144 g eiwit", start lede, no toggle |
| `food-garmin` | `intakeSource: GARMIN`, only GARMIN items (4), totals from Garmin | Garmin note, read-only rows |
| `food-over` | own entries summing 2440 (food-day + a 1010 kcal dinner estimate); remaining −190 / −30,5 | over lede, "genoeg eiwit" |
| `food-past` | `date: 2026-11-30`, `incomplete: true` (server ignores `?date=`; this scenario is "yesterday") | past lede, checked toggle, stepper with › |
| `food-target-adaptive` | target source ADAPTIVE (2560 → 2250 with HARD +300 → 2310); history with 22 complete days in the last 28, dropping weight | ADAPTIVE ledger + learn line, full chart |
| `food-target-none` | `target: null` (source NONE), 3 entries; history 5 complete days, `weightAvg7Kg` null at the window start | row "1.430 kcal gegeten · 102 g eiwit", NONE page (no ledger), weight line; no plot 1 (no reference series, §9; F5 review), weight mini only |
| `food-floor` | GARMIN expenditure 1700, deficit 550, training 0, `floorApplied: true`, target 1450 | floor row + note |
| `food-rate-limit` | products and barcode → 429 `FOOD_RATE_LIMIT` | rate-limit line + recent |
| `food-not-found` | barcode → 404 `PRODUCT_NOT_FOUND`; products → `{ "products": [] }` | not-found and no-results states |
| `food-source-down` | products and barcode → 502 `FOOD_SOURCE_UNAVAILABLE` | unavailable line |
| `food-estimate-off` | estimate → 409 `COACH_DISABLED`; coach profile `enabled: false` | Beschrijven off state |
| `food-estimate-limit` | estimate → 429 `ESTIMATE_DAILY_LIMIT` | limit line |
| `food-estimate-failed` | estimate → 502 `ESTIMATE_FAILED` | retry |
| `food-error` | `GET_food` → 500 | load error (page) and "—" (Vandaag row) |
| (existing) `not-configured` | add `POST_food_estimate.json` → 503 `COACH_UNAVAILABLE` | coach is off there too, and off wins: shows the COACH_DISABLED state (F5 review) |
| `food-estimate-unlinked` (proposed, F5 review) | coach profile `enabled: true`; `GET_coach_connection.json` `provider: "none"`; estimate → 503 `COACH_UNAVAILABLE` | Taalmodel koppelen (§4.8 known-unlinked state) |

Use `--write-delay 1500` (default) to see the "Gegeten" spinner and `estimate.working`.
