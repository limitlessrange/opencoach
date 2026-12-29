# "Mijn maaltijden": save a meal once, log it on any day (GitHub issue 10; D97; binding for web and app)

- Status: **binding** from 2026-12-16 (designer). Rules and REST contract: ADR 0022 F36 (fixed). Builds on `food.md` §4
  (add flow), `food-same.md` (D75: "+", undo, result line), D91 (narrow methods), D95 (order of the methods).
- No new colour, token, icon or type size. Every contrast pair used here already exists on Eten, in both themes.
- "Container" below: **app, content < 940** = a sheet or a pushed page with the native bar; **web and wide app** = in place.

## 1. The decision in one screen

| Need | Where | Taps |
|---|---|---|
| Save | the verb "Bewaar maaltijd" under the slot, on one line with "Maak dit je vaste …" (§2) | 2 + the name |
| Find | a door "Mijn maaltijden  4 ›" at the top of the add flow, above the methods (§3) | 2 (Eten toevoegen, Mijn maaltijden) |
| Log as saved | the round "+" on its row (§3) | 3 |
| Other portions or meal of the day | the row itself: the log step (§4) | 4 |
| Change or delete | "Maaltijd aanpassen" in the log step (§5) | from the log step |

**Rejected.** *A fifth method in the segmented control:* four labels already fill the 280 px track (D91); five wrap 3 + 2
at 360 and take five rows at AX5. *Only a group on top of Zoeken:* the flow opens on Beschrijven or Gepland (D95), so
after "Eten toevoegen" nothing on screen says her meals exist. *The door below the methods:* it would read as part of the
selected method, and at AX5 (four method rows) it falls off the first screen. *A third button on the day page:* one ink
button per page (D6). *A name filled in for her:* F36.6.

## 2. Save (day page)

```
Havermout                     60 g   225 kcal
Banaan                     1 stuk    105 kcal
Maak dit je vaste ontbijt    Bewaar maaltijd        <- one row, gap 20, both the existing quiet verb, 44 high
```
- **Shows** when the slot has at least one saveable entry (source not GARMIN, not hidden, not invalid, kcal known; F36.2) and
  `GET /api/food/meals` did not answer 404. Any date. It stays when "Maak dit je vaste …" hides (F33.4), then alone on the
  row. While the first GET runs it is absent; joining an existing row, a late answer moves nothing when both fit.
- **Not noise:** the two verbs share ONE row that wraps (web `flex-wrap`, app `FlowRow`), so a full day grows 0 pt where
  both fit. The longest pair (tussendoor) may wrap at 360; that is fine. The fixed verb stays first (its place today).
- **Container:** app < 940 a sheet with the entry editor's chrome (Annuleren · `food.meals.save` · Opslaan, `foodEditSheet`,
  `OpenCoachApp.swift:975`). Web and wide app: in place of the verb row. One open form per page: opening this one closes
  an open entry editor and the other way round.

```
Bewaar maaltijd                                     <- 17 680 (the bar title in the sheet)
Naam  [ Bijvoorbeeld: havermout met banaan ]        <- food.quick.name; hint in ink3; empty at first; focus starts here
Onderdelen                                          <- food.fixedItems.title, section label
[x] Havermout              60 g    225 kcal         <- native checkbox 22, the whole row is its label, 44 min, all ticked
[x] Banaan               1 stuk    105 kcal
[ ] Koffie met melk     200 ml     40 kcal          <- unticked: name ink2, no strike, no opacity
Samen: 330 kcal · eiwit 10 g · …                    <- food.fixedItems.total, follows the ticks
Zonder calorieën, dus niet mee te bewaren: Soep     <- food.meals.leftOut, only when such an entry is in the slot
( Annuleren )                       ( Opslaan )     <- web and wide; the sheet has them in its bar
```
- **Opslaan** is always enabled. It checks first: name empty → `food.meals.nameMissing` under the name, focus there; 0 or
  more than 30 ticks → `food.meals.itemCount` under the list, focus on the first checkbox. The name is capped at 120 code
  points while typing. Sent: the trimmed name, the ticked ids in row order, `replace: false`.
- **Name taken (409):** a question block appears under the name field, in place, and takes focus:
  `food.meals.replaceAsk` + the outline button `food.meals.replace`. "Vervangen" sends the same body with `replace: true`.
  The question holds for exactly the name and the ticked ids it was asked for: a changed name, a changed tick, an entry
  that came or went, or any other answer removes the block, and the next Opslaan sends `replace: false` again (a replaced
  meal has no undo). Opslaan stays and simply asks again. No red, no dialog. While the form is open in place, Opslaan is
  filled; the page's or the panel's Primary stays filled too on the web and is an outline in the app (food.md §6), as with
  each client's entry editor.
- **Saved:** the form closes; the result line `food.meals.saved` stands under the slot head (where `food.added` stands) and
  takes focus. It names the place to find it again. No undo: a wrong save is changed or deleted in §5. The list is read again.
- **Cancel:** web: Annuleren drops it, as every food form there. App: with a typed name or a changed tick, Annuleren asks
  `form.discardTitle` (Weggooien) and the sheet cannot be swiped away.

### State table: save form

| State | Shows | On |
|---|---|---|
| CLOSED | the verb | tap → EDITING |
| EDITING | form, all ticked | Opslaan valid → SAVING; invalid → field line; Annuleren → CLOSED (focus on the verb) |
| SAVING | spinner in Opslaan; fields read-only; a second tap does nothing (`aria-disabled`, focus kept) | 201 → SAVED; 409 NAME_TAKEN → ASK; 409 MEAL_STALE → STALE; else → EDITING + line |
| ASK | question + "Vervangen" | Vervangen → SAVING (replace, spinner in Vervangen); another name or other ticks → EDITING |
| STALE | `error.MEAL_STALE` above the buttons, focus on it; day re-read | name and ticks kept by entry id, gone entries drop out, new ones come in ticked; nothing left to save → CLOSED, the line moves to the slot head |
| SAVED | result line at the slot head | = CLOSED |

## 3. The door, the list, and Zoeken (add flow)

```
Toevoegen                                   Klaar
Mijn maaltijden                        4  ›         <- the .fd-door row: label 600 ink · count ink2 · chevron, 44 min
[ Beschrijven | Zoeken | Snel ]        [▥]
```
- **Door:** shows on the root of the add flow when the list has at least one meal. No meals: no door (the save verb on the
  day is the introduction; an empty page would only say "nothing here"). It hides while a kept estimate waits behind Snel
  (F17.6). Spoken "Mijn maaltijden, 4", button.
- **It never jumps in:** the list is read with the day page, so it is known when the flow opens. A later answer adds or
  removes the door only before the first interaction (F31.2b); after that it waits for the next return to the root.
  Tapping the door counts as interaction; it does not change the method.

```
‹ Toevoegen                                         <- food.add.title; app: pushed page, bar title food.meals.title, no commit
Mijn maaltijden
[ Zoek in je maaltijden ]                           <- only with more than 8 meals
Maaltijd  [ Ontbijt ⌄ ]                             <- the recent list's picker and value (D75 §4), same default
Havermout met banaan                        ( + )
412 kcal · Havermout, Banaan, Melk en 1 andere      <- food.meals.rowLine; names as D75 §2; one item named as the meal: kcal only
Linzensoep van mama                         ( + )
420 kcal · Linzensoep
```
- **Row** = the recent row (`.fa-recentrow`, `RecentRow`): the body opens the log step, the "+" is the D75 circle. kcal comes
  first so the numbers start on one edge and long item names cannot push them away. Names wrap, never "…".
- **How many:** all of them (max 100), server order (last used first). This page has one job, so no cap and no "toon alle".
- **Filter:** as you type, on the device, accents and case ignored (the `ownMatches` fold), on the meal's and its items'
  names. No match: `food.search.none`, polite. No request.
- **"+" logs one portion at once. Ruled: yes.** The POST needs only the meal of the day, which the picker above shows. No
  meal picked (another day): nothing is sent, `food.slot.missing` under the picker, focus there. Spoken
  `food.recent.add` with {amount} = `meal.servings.one`: "Havermout met banaan toevoegen, 1 portie".
- **After "+" the flow returns to its root** (unlike D75, where the list stays: a breakfast of loose items takes several
  taps, a saved meal is the whole meal). There stand `food.added` {meal name} and `food.undo`, focus on the line. So the
  answer is on screen however far she had scrolled. The kept text, photo or method is untouched, as with a recent "+".
- **Undo** deletes the returned ids (F20.3); after it `food.deleted` {meal name}, at the root.
- **In Zoeken:** typing 2 characters or more also shows matching saved meals above "Eigen producten": heading
  `food.meals.title`, at most 5 rows (the own products' limits), row with › to the log step, no "+" (no picker in sight).
  It is a net for who searches first; back returns to Zoeken with the text.

### State table: add-flow store

| `savedMeals` | Door | List page | Save verb |
|---|---|---|---|
| UNKNOWN (first GET runs) | none | — | none |
| UNSUPPORTED (404 on the list) | none | — | none; also no group in Zoeken |
| LIST, 0 meals | none | after deleting the last one: back to the root with `food.deleted` | shows |
| LIST, 1 or more | label + count | rows | shows |
| FAILED, an earlier list known | label + count | the earlier rows; a write that fails says so itself | shows |
| FAILED, nothing known | label + `food.row.unavailable` | `food.meals.loadError` + `food.retry` (spinner in it, focus stays; on success focus to the heading) | shows |

| `step` | Back goes to | Leaves by |
|---|---|---|
| ROOT | closes the flow | door → LIST; a meal in Zoeken → MEAL |
| LIST | ROOT | "+" 201 → ROOT; row → MEAL |
| MEAL(id) | where it was opened: LIST or Zoeken | Toevoegen 201 → ROOT; Maaltijd aanpassen → CHANGE |
| CHANGE(id) | MEAL (app: Annuleren, asks when changed; no edge swipe) | Opslaan 200 → MEAL; deleted → LIST, or ROOT when none is left |

Re-read the list: with the day page (visit, pull, ↻), and after every 2xx on these routes and after an undo. Never reorder
rows while the list page is on screen. The app's shell today replaces a food step in place (`OpenCoachApp.swift:429`):
LIST, MEAL and CHANGE must be three pages on the stack, or back from a meal skips the list.

**Rulings after the reviews (lead, 2026-12-16; both clients):**
- **An open page follows the store.** When the list lands (a save beside the panel, another device), an open LIST updates its
  rows in place, by id and in the order on screen, with new meals at the end; an open MEAL shows the new name, items and
  numbers. An open CHANGE whose item ids are no longer those of the meal is not sent: it
  fills in the meal as it is now, keeps a typed name, and says `food.meals.stale` above the buttons, focus on that line. A 400
  `INVALID_PARAMETER` on the PUT re-reads the list and does the same. A meal that is gone: §6, as a 404.
- **After "+" or Toevoegen the chosen meal of the day is cleared** (F17.6), so the next add starts from the default again.
- **Nothing leaves a page while its write runs:** back, edge swipe, Annuleren, Maaltijd aanpassen and a row ignore taps.
- **A delete or a "gone" answer acts at once:** the meal leaves the store and the page closes without waiting for the list GET;
  a late answer never moves her to another page. A late estimate waits in the draft while LIST, MEAL or CHANGE is open.
- **An untouched size is the stored one**, in the preview, the client checks and what is sent; its text shows at most 2
  decimals. This also holds for the entry editor on the day (count and servings): moving an entry never changes its size.
- **A retry that finds no meals** goes to the root, focus on its heading. Only 404 `SAVED_MEAL_NOT_FOUND` means a gone meal; a
  404 on the list means an older server only when no list was read before, else it is FAILED.
- **App, large text (design review):** at an accessibility size every nutrition line is drawn one value per line (a joined
  line broke inside "65 g" and read as 6), still spoken as one; the name field shows up to 4 lines; a stepper's field is
  wide enough to show "12,25" whole.

## 4. The log step

```
‹ Mijn maaltijden                                   <- or "‹ Zoeken"
Havermout met banaan                                <- 17 680; app: bar title food.amount.title (as the recipe step), commit food.amount.add in the bar
Porties     (−) [ 1 ] (+)                           <- food.edit.servings; the typed stepper (CountStepper)
Maaltijd    [ Ontbijt ⌄ ]                           <- starts on the list's picker value, else the food.md §4.2 default
412 kcal · eiwit 14 g · koolhydraten 62 g · vet 9 g <- live, polite; an unknown macro drops out
( Annuleren )                       ( Toevoegen )   <- the one Primary
Onderdelen                    Maaltijd aanpassen    <- section label · quiet verb at the trailing edge
Havermout                     60 g   225 kcal       <- read-only, times the portions: what will land; QUICK: no amount
Banaan                     1 stuk    105 kcal
```
- **The choice comes before the contents:** she knows her meal by its name; with up to 30 items the button must not move
  below the fold. The items are there to check, so they are plain rows, not buttons.
- **Portions:** ± goes to the next half (0,5 · 1 · 1,5 · 2 …), from 0,5 to 20; − at 0,5 and + at 20 do nothing. Typing takes
  anything above 0 up to 20, rounded to 2 decimals before sending. Bad text: `error.INVALID_NUTRITION.amountServing` under the
  field on Toevoegen, focus in it; the preview then keeps its last good value. Spoken value "1,5 porties" (`meal.servings.*`).
  The shared `stepCount` goes by whole ones above 1: give this step its own half rule, do not change the shared one.
- **Toevoegen:** no meal of the day → `food.slot.missing`, focus on the picker. 201 → §3 "After +".
- **No answer from the server** (here and at "+"): `food.saveFailed` + `food.saveRetry`, and the day is read again behind it,
  so a meal that did land is visible before a second try.

## 5. Change and delete

```
‹ Havermout met banaan                              <- app: Annuleren · food.meals.edit · Opslaan in the bar
Maaltijd aanpassen
Naam   [ Havermout met banaan ]
Onderdelen
Havermout                                           <- item name 400 ink
[ 60 ] g     225 kcal · eiwit 8 g · …               <- live from the stored values; number field + its unit
Havermout weghalen                                  <- food.fixedItems.remove, quiet verb; not on the last item left
Banaan
(−) [ 1 ] (+) stuk     105 kcal · …                 <- an item with a portion: its count (CountStepper, shared steps)
Samen: 412 kcal · …                                 <- polite
Iets erbij? Voeg 1 portie toe aan je dag, zet het eten erbij en bewaar de maaltijd onder dezelfde naam.
( Annuleren )                         ( Opslaan )
─────────
Verwijderen                                         <- food.edit.delete, last, after a hairline (D12)
```
- A QUICK item shows its kcal line only: no field and no word about it. No slot, NOVA, vitamins or kcal fields here.
- Sent: the full list in order; a size only for an item whose text changed, so an untouched item keeps its exact values.
- Client checks: amount above 0 up to 3.000 g/ml (`….amount`), 20 servings (`….amountServing`), a count up to the
  portion's own maximum; the line sits under that item and focus goes to the first wrong field.
- **Remove** takes the item out at once; nothing is stored before Opslaan and Annuleren brings it back. Focus: the next
  item's first control (field or verb), else the previous item's.
- **Saved:** back to the log step with the new values, the polite line `food.meals.changed` under its title, focus on it;
  portions and meal of the day keep what she had chosen.
- **Delete:** the existing confirm (web: the well; app: the native sheet): `food.edit.deleteConfirm` +
  `food.own.deleteNote`. 204, or 404 (already gone) → the list with `food.deleted` at its top, focus on that line.
- **Unsaved changes:** web Annuleren and ‹ drop them (as the own-product form); the app asks (`form.discardTitle`).

## 6. Every error, its place and its focus

| Code | Where it can come | Shows | Focus |
|---|---|---|---|
| 400 `INVALID_NUTRITION` field `name` | save, change | under the name: `food.meals.nameMissing` when empty, else `error.INVALID_NUTRITION.name` | name |
| 400 `INVALID_NUTRITION` | log | `food.meals.tooMuch` under Porties; after a "+": `food.saveFailed` under the row | Porties / stays |
| 400 `INVALID_NUTRITION` | change | `error.INVALID_NUTRITION` above the buttons | the line |
| 400 `INVALID_PARAMETER`, `INVALID_DATE` | any (a client bug) | `food.saveFailed` above the buttons; after a "+" under the row | stays |
| 404 `SAVED_MEAL_NOT_FOUND` | log, change | the list, read again, with `error.SAVED_MEAL_NOT_FOUND` at its top; no meals left: the same line at the root | the line |
| 409 `MEAL_STALE` | save | §2 STALE | the line |
| 409 `SAVED_MEAL_NAME_TAKEN` | save | the replace question | the question |
| 409 `SAVED_MEAL_NAME_TAKEN` | change | `error.SAVED_MEAL_NAME_TAKEN` under the name; no replace here | name |
| 409 `SAVED_MEAL_LIMIT` | save | `error.SAVED_MEAL_LIMIT` above the buttons; the form stays | the line |
| offline, timeout, 5xx | all writes | `food.saveFailed`: above the buttons in forms (the button is the retry), with `food.saveRetry` under a "+" row | stays |
| demo server refusal | all writes | as every food write | stays |

"Above the buttons" is the last line of the form where the buttons are in the native bar. Error lines: web `role="alert"`, app
polite (the existing `fa-err` / `Polite`). Result lines: polite.

## 7. Focus, speech, sizes

- **Opening a page** (LIST, MEAL, CHANGE) puts focus on its heading (web `tabindex="-1"`; app: the native bar does it on a
  phone, the docked panel sets it). **Back** returns to what opened it: the door, the row, the Zoeken row, the verb. The
  save form starts in the name field and returns to its verb. No step may drop focus to the top of the page.
- Busy controls keep focus and ignore taps; only the control that was tapped shows the spinner.
- **Spoken:** verb `food.meals.save.spoken` "Bewaar maaltijd: ontbijt". List row "Havermout met banaan, 412 kcal, Havermout,
  Banaan, Melk en 1 andere", button. Checkbox "Havermout, 60 g, 225 kcal, aangevinkt". An item in the log step is one stop.
  Change: a field is "Havermout, Hoeveelheid (g)", as in the fixed-meal editor. Headings: page title, Onderdelen.
- **360 px / 200 % web (320 CSS px):** no horizontal scroll. Verbs, stepper row and "Onderdelen · Maaltijd aanpassen" wrap; the
  checkbox row drops amount and kcal under the name below 20rem of its own width (container query). The change page puts an
  item's line under its field, as the fixed-meal editor does.
- **1440 / 3440:** the save form stays in the left column at 36rem; LIST, MEAL and CHANGE live in the docked panel, which
  keeps its own scroll. Buttons hug their label. The page cap does not change.
- **AX5:** the two verbs stack; the "+" stays top-aligned and round; in item and checkbox rows amount and kcal go under the
  name; labels stand above stepper and picker; the question and its button stack. Nothing is cut, no word per letter.
- **Dark:** same tokens. The question block has no fill and no border, only its place under the field.

## 8. Words (the lead copies these rows to ADR 0022 §10)

| key | NL | EN |
|---|---|---|
| food.meals.title | Mijn maaltijden | My meals |
| food.meals.save | Bewaar maaltijd | Save meal |
| food.meals.save.spoken | Bewaar maaltijd: {slot} | Save meal: {slot} |
| food.meals.nameHint | Bijvoorbeeld: havermout met banaan | For example: oatmeal with banana |
| food.meals.nameMissing | Geef de maaltijd een naam. | Give the meal a name. |
| food.meals.itemCount | Kies 1 tot 30 onderdelen. | Choose 1 to 30 items. |
| food.meals.leftOut | Zonder calorieën, dus niet mee te bewaren: {names} | Without calories, so can't be saved: {names} |
| food.meals.replaceAsk | Je hebt al een maaltijd met deze naam. Wil je die vervangen door deze? | You already have a meal with this name. Replace it with this one? |
| food.meals.replace | Vervangen | Replace |
| food.meals.saved | {name} staat nu in Mijn maaltijden, bij Toevoegen. | {name} is now in My meals, under Add. |
| food.meals.rowLine | {kcal}[ · {names}] | {kcal}[ · {names}] |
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

Every other word is an existing row, named where it is used above (`food.*`, `meal.*`, `form.discard*`, `error.INVALID_NUTRITION*`).
A nameless item is `food.entry.unnamed`. `{slot}` in lower case; `{names}` as D75 §2; `{name}` as stored.

"Bewaar" starts it and "Opslaan" commits it, on purpose: under a logged breakfast a bare "Opslaan" would say that the
breakfast itself is not saved yet.

## 9. What each builder shows

Fixture `saved-meals` (both clients): a breakfast with OFF in grams, an item with a portion, a QUICK and one entry without
kcal; a lunch that shows both verbs; 10 saved meals, among them one of 1 item, one of 9 items and one with a 60-character name.

- **Web:** 360 and 1440, light and dark, exit 0: day with both verbs; save form open; the replace question; root with the
  door; list; list filtered to nothing; log step at 1,5 portions; change page; delete confirm. Plus 320 (200 %) of the save
  form, the list and the change page, and 3440 of the save form beside the docked list.
- **App snapshots:** the same set on iPhone light and dark; AX5 of the day row, save form, list, log step and change page; iPad
  landscape of the save form beside the list. On a simulator: back from a meal lands on the list; Annuleren asks after a change.
- **Cases (both):** older server (404): no door, no verb, no group; GET fails: the door says "niet geladen" and retry works;
  "+" on another day asks for the meal; one tap on "+" sends one POST; the undo deletes all returned ids; the replace
  question sends `replace: true` only from "Vervangen"; a stale save keeps the name; an untouched item is sent without a
  size; removing down to one item hides "weghalen"; deleting the last meal ends at the root; focus after each row of §6 and §7.

**Avoid** (`design-anti-patterns.md`): the list as cards; a bookmark or heart icon on the verb; a count in a pill; a greyed
door at 0 meals; red on delete or on the question; unticked rows dimmed with `opacity`; a toast; "Opslaan" disabled without
saying why; the item list with the same look as the list of meals in one view.

## 10. Asks, ruled by the lead (2026-12-16)

1. The count is `count` everywhere, in answers and in the PUT (F36.5 amended), as the F5.1 entry.
2. The size error of the PUT names no item: accepted, the clients check first.
3. A second try after a lost answer can log the meal twice: accepted, §4 reads the day again first.
4. Shots come from the fixture stack of each client (`tools/fixtures`, the app's snapshot fixtures), not the stub stack.

Sources: MyFitnessPal support, "How do I create and log remembered meals" (360032272432) and "Meal Creation FAQ"
(360032625331): save from the meal in the diary, replace an existing meal; Cronometer forum 6891, users want a saved meal to
log its items separately; W3C, WCAG 2.2 SC 2.5.3 Label in Name, SC 2.4.3 Focus Order, SC 4.1.3 Status Messages.
