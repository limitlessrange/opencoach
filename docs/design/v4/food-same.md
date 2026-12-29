# "Zelfde als gisteren" and one-tap "Eerder toegevoegd" (persona backlog B1; D75; binding for app first, web follows)

- Status: **binding** from 2026-12-02 (designer). Amends `food.md` §3.1 (an empty slot may show), §4.4 (recent rows),
  §12 (spoken order). Input: `docs/user-tests/2026-12-02-persona-test-decisions.md` C7, B1; Fatima's report (G2: a
  yoghurt-and-granola breakfast costs ≈ 14 taps); app snapshot `food-macros/day` (iPhone, light and dark); web shots
  `food-390`, `food-add-390` (light).
- Fixed meals (ADR 0022 F15: "Maak dit je vaste ontbijt" + one-tap "Gegeten") stay the answer for a **set routine**.
  B1 is for **"the usual" without setup**: no naming, no weekdays, nothing to maintain.
- Data: one **new endpoint** for the copy (§6, proposal for the architect). The one-tap recent add uses the existing
  `POST /api/food/entries`. No new colour, token or setting.

## 1. The decision in one screen

| Need | Where | Taps (Fatima, breakfast of 2 items) |
|---|---|---|
| Same meal as yesterday | a "Gisteren" row in today's **empty** slot on Eten, trailing outline capsule "Ook vandaag" (§2) | 2 (Eten tab, Ook vandaag) |
| One item again, same amount | a round "+" on each "Eerder toegevoegd" row, into the meal picked above the list (§4) | 5 (Eten, Eten toevoegen, +, +, Klaar) |
| One item again, other amount | the row itself, as today: amount step with the last amount (§4) | unchanged |
| Every day the same | the fixed meal (F15); after a copy, "Maak dit je vaste {slot}" already shows under the slot | unchanged |

**Rejected.**
- *"Kopieer gisteren" for the whole day.* A day is never eaten twice the same way; the meal is the unit people repeat
  (MyFitnessPal's own copy and "bring forward" work per meal). A whole-day copy logs dinner at 07:00: fake data.
- *A hidden gesture* (MyFitnessPal: swipe under the meal name brings the last foods forward). Not discoverable, not
  reachable with VoiceOver without a custom action, and Fatima searched the words for "gisteren": the word must be on
  screen.
- *A Primary button.* "Eten toevoegen" is the page's one ink button (D6, D71). Copy rows are Secondary, the same
  grammar as the planned meal's "Gegeten" next to them.
- *A 5 s "Ongedaan maken" toast.* D3: a control that disappears after a timer is a WCAG 2.2.1 timing trap. The undo
  here lives in the result line and stays until something replaces it (§3).
- *The copy row on Vandaag.* B6 (Vandaag too long) is still open; Eten is one tab away. Vandaag is unchanged.

## 2. Where "Zelfde als gisteren" lives and when it shows

```
iPhone 393, default text, 07:40, nothing logged yet, yesterday breakfast = yoghurt + granola
(        Eten toevoegen        ) ( Foto )                <- unchanged; the page's one ink button
Ontbijt                                                  <- slot head, NO total (nothing logged), no macro line
Gisteren  Griekse yoghurt en granola    ( Ook vandaag )  <- label 560 ink2 · names ink | OUTLINE capsule 36 high, 44 hit
320 kcal                                                 <- footnote 13 ink2, tabular
─────────────────────────────────────────────────────────
Avondeten
Gepland  Linzensoep                         ( Gegeten )  <- unchanged; a slot with a planned meal gets NO copy row
1 portie · 420 kcal
```

**Shows** for slot S on **today only** (the server's today, F13), when all four hold:
1. Today's S shows no entry (no counted GarminCoach entry and no visible Garmin item in S).
2. Today's S has no unlogged planned or fixed meal (one one-tap per slot; the plan and the fixed meal win).
3. Yesterday's S has at least one **copyable** entry: source ≠ GARMIN, not hidden, not invalid (§5 table).
4. S has started by the device clock, the windows of food.md §4.2: Ontbijt always, Lunch from 10:30, Tussendoor from
   15:00, Avondeten from 17:00 (the clock only chooses, as for the default slot, F13). Dinner is never offered at
   07:40: that would be logging ahead.

**Never** on another day (browsing history is reading; a suggestion under every empty slot of the past turns it into
noise; backfill keeps "Eerder toegevoegd"), never in a slot that holds anything, never on Vandaag.

- **Slot head:** an empty slot now appears when it has a copy row (food.md §3.1 "slots appear only when they hold an
  entry or an unlogged planned meal" gains "or a copy row"). No total, no macro line (nothing is logged).
- **Row = the Gepland row's grammar:** label `food.same.label` (560 ink2), then the names (sub ink, wraps), trailing
  capsule `food.same.eat` (Secondary: 1.5 pt ink outline, never ink fill). Line 2 = `food.kcal` with the sum of the
  copyable entries (footnote ink2, tabular). Hairline below.
- **Names:** yesterday's names in row order, a repeated name once, joined with ", " and `estimate.namesAnd` before the
  last; more than 3: the first 3 in `food.macros.namesMore` ("… en 2 andere"). A nameless QUICK is
  `food.entry.unnamed`. Never truncated.
- **Height:** only empty slots get a row (≈ 64 pt each); a full day (the `food-day` fixture) is unchanged.
- **Data:** after today's day loads and a slot passes conditions 1, 2 and 4, the client reads
  `GET /api/food?date=<today − 1>` once per visit (and again on pull / ↻). Error or empty: no row, silent.

## 3. One tap, the confirmation and the undo

```
Ontbijt                                         320 kcal
Eiwit 21 g · koolhydraten 44 g · vet 9 g
▌✓ Griekse yoghurt en granola toegevoegd bij ontbijt.     <- ResultLine (ink rule), polite, focus moves here
▌  Ongedaan maken                                         <- ink 600 text verb, 44 hit
Griekse yoghurt 10%                     150 g   180 kcal
Huismerk
Granola                                  40 g   140 kcal
Huismerk
Maak dit je vaste ontbijt                                 <- F15.7b, already there for a slot with entries
```
- **Tap "Ook vandaag":** the capsule shows the 15 pt spinner in place (as "Gegeten"); one
  `POST /api/food/days/{today}/copy {from: <today − 1>, slot}` (§6). 201 → re-read the day; the slot shows the copied
  entries with their normal notes; the result line `food.added` with {name} = the names as above, plus the verb
  `food.undo`. Success haptic as "Gegeten".
- **Failure:** nothing was saved (one transaction): under the row `food.saveFailed` · `food.saveRetry` (existing).
  409 `COPY_STALE` (another device logged S, or yesterday changed): re-read and show `error.COPY_STALE` as the result
  line under the slot head; the row is gone or shows the new names.
- **Undo** (`food.undo`, spoken `food.undo.spoken`): deletes exactly the entries the copy created
  (`DELETE /api/food/entries/{id}` for each; 404 counts as done). Then re-read; the slot is empty again, so the copy
  row is back, with the result line `food.deleted` ({name} = the same names) and focus on "Ook vandaag". A failure
  keeps the entries that are left and shows `food.saveFailed` · `food.saveRetry` (retries the remaining ids).
- **How long:** no timer (D3, WCAG 2.2.1). The undo belongs to its result line and goes when the line goes: a newer
  result line on the page (any add, delete, copy), editing or deleting one of the copied entries, another day, or
  leaving Eten. After that each entry is removed the normal way (editor › Verwijderen). One result line per page,
  so at most one undo exists.
- **Why an undo here when "Gegeten" has none (ADR 0024, D3 kept):** "Gegeten" adds one entry, undone with one
  delete. A copy adds several in one tap; taking back a mistaken copy would cost 3 taps per entry. The rejected D3
  undo was a timed one; this one is not.

## 4. "Eerder toegevoegd": one tap with the last amount

```
Zoeken pane, before a search (sheet / docked panel / web page)
[ Zoek een product of typ een barcode          ] [▥]
✓ Granola toegevoegd bij ontbijt.  Ongedaan maken        <- pane result line (food.added + food.undo)
Eerder toegevoegd                                        <- section label 15 600 ink2 (unchanged)
Maaltijd   [ Ontbijt ⌄ ]                                 <- the existing slot picker (food.md §4.2), native menu
Griekse yoghurt 10%                              ( + )   <- row body = button → amount step (last amount), as today
Huismerk · 150 g · 180 kcal                              <- "+" = 44 round, 1 pt edge outline, ink glyph (the steppers' look)
Granola                                          ( + )
Huismerk · 40 g · 140 kcal
Energiebol                                       ( + )
1 portie · 108 kcal
```
- **Picker above the list:** the slot picker the commit steps already use, default per food.md §4.2 (today: the
  clock; another day: `food.slot.pick`). It is a menu, not a segmented control, so the "two stacked segmented
  controls" rule (§4.2) holds. It keeps its value while the container stays open (F17's clear applies on reopen).
- **Meal first (D87, ADR 0022 F29, 2026-12-04):** the picked meal's items come first, then a group break (12 pt gap +
  the 1 pt `hair` line, not an element, not read), then the rest; both groups in the server's recency order; nothing
  is hidden. Changing the picker re-sorts at once without a request; focus stays on the picker. No picked meal (another
  day) or an empty group: no break, the server's order.
- **"+"** adds the item with its last amount to the picked meal: OFF `{productCode, name, amount, unit, portion?,
  count?}`; MEALIE `{recipeId, servings: amount}`; ESTIMATE `{name, amount, unit, kcal, macros, portion?, count?}`;
  QUICK `{name, kcal, macros}` (`POST /api/food/entries`, existing). Shown only when that POST needs no screen: kcal
  known (an OFF product without kcal or a recipe without kcal keeps only its row, F12.1 / F1.6).
- **No slot yet** (another day): "+" posts nothing, `food.slot.missing` shows under the picker and focus moves to it.
- **While it posts:** that "+" shows the 15 pt spinner; then the pane result line `food.added` + `food.undo` (undo =
  DELETE of that one entry; same lifetime rules as §3). The day behind re-reads.
- **The list does not move under the finger:** after a "+" the recent list keeps its order for this visit (no
  re-read until the pane opens again). Yoghurt jumping to the top would put the second "+" on the wrong item.
- **Another amount:** tap the row (amount step prefilled, unchanged), or change the entry afterwards on the day page.

## 5. Copy rule per source (server side; the preview uses the same rule)

| Yesterday's entry | Today's copy (same slot, same order) |
|---|---|
| OFF | OFF: productCode, name, brand, amount, unit, portion, count |
| ESTIMATE | ESTIMATE: name, amount, unit, portion, count ("schatting" stays true: it is the same estimate) |
| QUICK | QUICK: name, kcal, macros |
| MEALIE | MEALIE: recipeId, servings |
| PLANNED from the week plan | MEALIE: recipeId, servings (today's plan is not that meal, so not "uit je weekplan"); no recipeId → QUICK |
| PLANNED from a fixed meal | PLANNED + fixedMealId when that meal still exists; else QUICK |
| GARMIN, hidden, invalid | never |

**Numbers:** every copy carries yesterday's stored kcal and macros as they are (no recompute from a product or recipe
that may have changed), so the preview's kcal is exactly what lands. Later edits follow each source's usual rules.

## 6. Backend proposal (architect; ADR 0022 amendment)

`POST /api/food/days/{date}/copy {from, slot}` → 201 `{ "entries": [entry…] }` (the created entries, in order) |
409 `COPY_STALE` (the target slot already shows an entry, or `from`'s slot has nothing copyable) | 400 `INVALID_DATE`
(`from` ≥ `date`, or `date` in the future). One transaction, the §5 rule in core (one function, also usable by a
later coach tool), RLS like every food write. The 409 makes a double tap or a second device harmless.
**Undo:** the existing `DELETE /api/food/entries/{id}` per returned id (no batch endpoint needed for ≤ 10 rows).

**Why not the existing endpoints:** a client copy is n POSTs: a network drop leaves half a breakfast and a retry
doubles the rest; both clients (and a later coach tool) would each carry the §5 mapping; and OFF / recipe POSTs
recompute nutrition, so the copy could differ from the preview. The recent "+" (§4) needs nothing new.

## 7. Large text, dark mode, wide

- **AX1–AX5:** the copy row stacks like the Gepland row: label and names on top (wrapping), `food.kcal` below, then
  the capsule on its own line, left aligned, hugging its label. The names never become a letter column (the
  "Je dagdoel" break; the text column takes the width, the capsule never shares a row at AX sizes). Recent rows keep
  the 44 round "+" top-aligned at the trailing edge; the text column wraps. The result line's verb wraps under its
  sentence, never inside it.
- **Web:** 200 % zoom wraps the same way (the capsule moves under the names below 20em of row width). Wide (≥ 940): the
  copy row lives in the left column; the "+" rows and the picker are in the docked panel. 1440 / 3440 keep the cap.
- **Dark / increased contrast:** no new colour or token. Capsule outline ink (≥ 13 : 1 on `bg`, both themes); "+"
  ring `edge` on `bg` 3.34 light / 5.32 dark (WCAG 1.4.11 ≥ 3), glyph ink; label ink2 ≥ 7.20 : 1 (system.md §2.3).

## 8. Spoken forms (VoiceOver, TalkBack, screen readers)

| Element | Spoken (NL example) |
|---|---|
| Copy row text (one stop, as the Gepland row) | "Gisteren: Griekse yoghurt en granola, 320 kcal" |
| "Ook vandaag" capsule | `food.same.spoken`: "Ook vandaag: ontbijt zoals gisteren" (starts with the visible label, WCAG 2.5.3) |
| Result line (polite, focus target) | "Griekse yoghurt en granola toegevoegd bij ontbijt." |
| Undo verb | `food.undo.spoken`: "Ongedaan maken: Griekse yoghurt en granola" |
| Recent "+" | `food.recent.add`: "Griekse yoghurt 10% toevoegen, 150 g" (the meal is read by the picker just above) |

Order inside a slot (food.md §12): heading → (macro line) → result line → entries or copy row → fixed-meal action.
After undo, focus returns to "Ook vandaag"; after a "+", it stays on that "+".

## 9. Words (paste into ADR 0022 §10; clients copy verbatim, `tools/words.mjs` parity)

| key | NL | EN |
|---|---|---|
| food.same.label | Gisteren | Yesterday |
| food.same.eat | Ook vandaag | Again today |
| food.same.spoken | Ook vandaag: {slot} zoals gisteren | Again today: {slot} as yesterday |
| food.undo | Ongedaan maken | Undo |
| food.undo.spoken | Ongedaan maken: {name} | Undo: {name} |
| food.recent.add | {name} toevoegen, {amount} | Add {name}, {amount} |
| error.COPY_STALE | Dit is intussen veranderd; er is niets gekopieerd. | This changed in the meantime; nothing was copied. |

- Reused: `food.kcal`, `food.added`, `food.deleted`, `food.saveFailed`, `food.saveRetry`, `food.slot.*`,
  `food.entry.unnamed`, `estimate.namesAnd`, `food.macros.namesMore`.
- `{slot}` lower case mid-sentence (`meal.*`, as F15.8); `{name}` in `food.added` / `food.deleted` /
  `food.undo.spoken` = the joined names of §2; `{amount}` as the recent row shows it ("150 g", "2 plakjes").

## 10. Shots the builders deliver

App (`mobile/ui` snapshots): `food/day` at 07:40 with an empty Ontbijt and a copyable yesterday (iPhone light + dark,
iPad light); the same after the copy (result line + undo); AX5 of the copy row; the Zoeken pane with the picker and
"+" rows (light + dark) and on another day with no slot picked. Web: `/food` and `/food/add` at 360 and 1440, light
and dark, exit 0 (no overflow). Fixture: a `food-same` stub day pair (yesterday with OFF + ESTIMATE + a fixed-meal
entry in Ontbijt and a GARMIN item; today empty).

Sources: MyFitnessPal support, "General Questions" (support.myfitnesspal.com/hc/en-us/articles/39985611667341): copy
per meal, recent items under "Log", the swipe that brings last foods forward; W3C, Understanding WCAG 2.2 SC 2.2.1
Timing Adjustable and SC 2.5.3 Label in Name.
