# "Gegeten en verbrand": what you ate next to what you burned, per day (GitHub issue 11; D98; binding for web and app)

- Status: **binding** from 2026-12-16 (designer), amended 2026-12-17 after the design review (marked R1 to R10). Rules and REST:
  ADR 0022 F37 (fixed). Page: Gewicht (`WeightView.tsx`, `WeightPage.kt`). Builds on `food.md` §9, D62, D63 (no judgement), D81.
  No new colour, icon or type size.
- It answers at a glance: **did I eat more or less than I burned?** The week in one sentence, each day in two words, the bars as evidence.

## 1. Where it stands

**One section, one of two contents.** On Gewicht the section that now holds "De laatste 8 weken" (after the goal rows, before
"Je dagdoel ›") shows:
- **"Gegeten en verbrand"** (this file) when the answer holds at least one `burnedKcal`, at least one `intakeKcal` and at least
  one week, and the mode is not known to be without a Garmin. Mode not known yet: the answer decides, the server knew it;
- else **the existing chart, exactly as it is now** (older server, no Garmin, nothing logged yet). It brings its own few-text.

Never both: two charts with "gegeten" in them make her compare the charts. What Gewicht loses (eaten against the target, the
average burned, the 8-week weight line) stays on **Dagdoel, unchanged**, one tap below. Rejected places and forms: D98.

## 2. The form

```
Gegeten en verbrand                                  <- h2, 17 680 ink
‹        Vorige week · 7 – 13 dec         ›          <- buttons 44 × 44, label 15 600 ink
420 kcal minder                                      <- lead 22/26 640 ink
gegeten dan verbrand, gemiddeld per dag over de 4 dagen die meetellen      <- 15/21 400 ink2, same paragraph
■ gegeten   ■ verbrand   kcal                        <- key 12/14 400 ink2, swatch 14 × 8
ma 7    ■■■■■■■■ 2.210             420 minder   ⌃    <- a row = one button, 48 high or more ("Grote letters": 56); here open
        ■■■■■■■■■■ 2.630
        420 kcal minder gegeten dan verbrand.        <- 15/21 400 ink, the exact number, also below 100
        Verbrand in rust          1.700 kcal         <- label 15/21 400 ink2 · number 640 ink, right aligned; gap 4
        Verbrand door bewegen       930 kcal         <- 12 to the next hairline
di 8    □□□ 900                 niet volledig   ⌄    <- open bar = the number is not the whole day
        ■■■■■■■■■ 2.410
wo 9    ■■■■■■■■ 2.310       niets van Garmin        <- nothing burned: no button, no chevron (its width stays)
        —
Wat je verbrandt is een schatting van Garmin. Een dag telt mee als …       <- 13/18 400 ink3
```

- **On screen: one ISO week**, Monday first, at 360, 393 and wider: 7 rows, or up to today in the running week. Days still to
  come get no row. Earlier weeks: ‹ and ›, one week per tap, through `weeks` of the answer (8); no swipe (it fights the back
  gesture). At either end that button is hidden and keeps its width, as the day pager does. Cap 40rem (app: the page's column), also at 3440.
- **It opens on the week of "yesterday", the last day but one of the answer**: on Monday that is last week, so it never opens
  on a list with only an unfinished day.
- **Week label:** running week (it holds the last day of the answer) `week.this`, the one before `burned.lastWeek`, both + " · " +
  the range; older weeks the range alone (web `rangeLabel`, app `formatDayRange`). Web: centred in at most 15rem, so › stays near ‹.
- **Bars:** eaten above, burned below, always; both start at zero. 100 % = the highest eaten or burned number of the **whole
  answer**, so a length means the same in every week. 9 high in a 16 line, gap 2, radius 2. The number (12/14 560 ink, tabular)
  stands 6 after its bar; 44 is kept free for it. A null is "—" (`DASH`), never a bar of 0.
- **Columns:** date (15/21 400 ink) · bars (the rest) · word (right aligned) · chevron 18. Gap 12. A `hair` line of 1 above each row and
  after the last.
- **The date and word columns have one width in all 8 weeks, never the width of the week on screen (R1).** Else the bars' column changes
  with ‹ › and the same length is another number (measured 2026-12-17: 10 % between two weeks). Date: the widest date of the
  language (web `calc(var(--fs-sub) * 3)`, EN `* 3.6`; app measured over all `days` of the answer). Word: 96 (web
  `calc(var(--fs-sub) * 6.4)`), always, also in a week with only short words. App: or the widest single
  word of the row words in this language at this text size, when that is wider (xxL, xxxL); never the week on screen.
- **Two lines in the word column are fine on a phone (R6):** "ongeveer gelijk", "niets van Garmin", "niets opgeschreven", "vandaag loopt nog"
  break between words, the row grows with them, and a wider column would cost the bars a fifth of their length. From 30rem of own width
  (app 480 dp: iPad) the word column is 144 (web `* 9.6`) and every word stands on one line.
- **The word of a day**, first match wins; 1, 2, 5, 6, 7 are 13/18 400 ink2, 3 and 4 are 15/21 640 ink, tabular:

| # | Day | Word |
|---|---|---|
| 1 | last day of the answer (today) | `burned.row.today`; both bars open |
| 2 | nothing eaten and nothing burned | `burned.row.none`, two "—" |
| 3 | `balanceKcal` known, below 100 either way (also 0) | `burned.row.even` (100 is the line `food.week.even` already uses) |
| 4 | `balanceKcal` known | `burned.row.under` (negative) or `burned.row.over` |
| 5 | nothing eaten | `burned.row.noFood` |
| 6 | `complete` false | `target.history.lane` ("niet volledig"); the eaten bar open |
| 7 | nothing burned | `burned.row.noGarmin` |
| 8 | else (both numbers, complete, no difference: yesterday before the watch uploaded, F37.2) | `burned.row.waiting`, 13/18 400 ink2; the burned bar open |

- **A very large difference** gets no other colour, size, warning or advice: the number is the message (D63). The word may wrap
  between number and word, never inside one.
- **The week:** `meanBalanceKcal` known: lead + tail in one paragraph (`burned.mean.*`), below 100 either way `burned.mean.even`.
  **The lead has its own line at every width, the tail starts on the next one with a line height of 21, its first baseline 22 under
  the lead's (app: a gap of 4, because Compose trims the lines) (R7).** The lead is the answer; in one
  line with the tail it becomes the start of a sentence. Null (under 4 counted days): no lead, only `burned.mean.few` with
  `countedDays`, 15/21 400 ink2.
- **Space:** 24 above the heading (web too: without it the heading reads as a fourth goal row), 8 above the mean, 12 above the key, 12 from
  the key to the first line, 12 above the foot (R8). In an open day the lines stand 25 apart, baseline to baseline: web margin 4;
  app a gap of 8, because Compose trims the first and last line of a text.
- **Opening a day.** A tap on the row opens its block directly under it, from the bars' left edge; a second tap closes it. Days
  open **independently**: one never closes another, so nothing moves under the finger. 200 ms, none under Reduce Motion. A day
  without `burnedKcal` cannot open. The first line only with a difference (0: `burned.day.equal`); resting null: the two lines
  give way to `burned.day.noParts` (15/21 400 ink2).

## 3. Colour (existing tokens only)

| Element | Token | light on `bg` | dark on `bg` |
|---|---|---|---|
| eaten bar and swatch | `food` fill; open: no fill, 1.5 `food` border inside | 4.58 | 11.56 |
| burned bar and swatch | `ink3` fill; open: no fill, 1.5 `ink3` border inside | 5.53 | 6.98 |
| lead, differences, numbers, dates, week label, ‹ › | `ink` | 17.65 | 17.68 |
| tail, key, reasons, labels in an open day | `ink2` | 7.88 | 10.66 |
| foot, chevron (2 stroke) | `ink3` | 5.53 | 6.98 |
| pressed and hovered row | `surface`, 100 ms | ink 19.32 | ink 16.27 |
| focus | `accent-text` ring 2; ‹ › offset 2, row inset 2 | 7.03 | 16.46 |

**Who draws the ring in the app (R2):** the day row (inset 2), ‹ and › and "Probeer opnieuw" (offset 2, radius 8): they are the controls of this
section, and focus stays on them. It shows for keyboard focus only, never after a tap. Drawn here, not in the shared `Verb` or
`gcClickable`: other pages do not change. **The section heading draws none:** it is no control and gets focus only by program, as every
heading that takes focus in the app (`EnergyPages.kt:99`, `SavedMealsAdd.kt:212`). Web: the global `:focus-visible` rule (`globals.css:427`).

Needed: text 4.5, graphics 3. The two bars differ little in lightness (1.2 in light), so colour never carries it alone: eaten is
always on top, the key has the same order, speech and large text name both. A difference is ink whatever its sign: **no green,
red, day colour or accent**. Burned is not `load`: that has the same value as `food`.

## 4. States

- **LOADING**, nothing known: no heading yet (it could be either), a block 23 high at 45 % width, 12, a block 336 high (7 rows). Mode
  known without a Garmin: as today. **FAILED**, nothing known: `target.history`, `target.historyError`, quiet verb `food.retry` (new here).
- **CHART**: the existing section (§1). **WEEK**: §2, all days closed. **OPEN**: one or more days open.

**State table.** Kept in the page, above the app's error page (which replaces the column): `week` (its Monday) and `openDays`
(dates), never an index. `week` is set once, when the first answer lands; after that only ‹ › moves it.

**App, a new visit while the store still has the answer of the previous one (R3):** draw that answer at once with its default week, no skeleton.
The page reads when it opens; when THAT read lands, `week` is set again from the new answer, unless in this visit she tapped ‹ › or a day, or
keyboard focus is inside the section. When that read fails, the week on screen is the week of this visit. Every later read (pull,
day changed) follows the table. The kept answer can come out of the store once without `refreshing`, before the page's read starts: that is
not "landed". The web reads again on every visit and has no kept answer.

**FAILED with a read running = "verb busy" (R4):** app as `TodayScreen.kt:1414`: alpha 0.6 and `disabled()` in the semantics, the click
stays and does nothing, so focus stays; web `aria-disabled` and `aria-busy`. The error line stays above it. No spinner.

| In state | tap a day | ‹ › | Probeer opnieuw | re-read starts (pull, day changed) | re-read lands | re-read fails |
|---|---|---|---|---|---|---|
| LOADING | – | – | – | newest answer wins | CHART or WEEK | FAILED |
| FAILED | – | – | verb busy, keeps focus; a second tap does nothing | verb busy | CHART or WEEK; focus on the verb goes to the heading | stays, verb free |
| CHART | – | – | – | stays | CHART or WEEK | stays |
| WEEK | OPEN; focus stays | other week; focus stays, at an end it goes to the other button | – | stays, no spinner here | week and focus kept, numbers change in place; `week` gone from `weeks`: the default week; the answer has nothing burned or nothing eaten any more: CHART, focus that was inside goes to the section heading (R5) | stays, no line |
| OPEN | that day toggles | WEEK (all closed); focus as above | – | stays | as WEEK, open days stay open; a day that lost `burnedKcal` closes, focus on it goes to the heading | stays, no line |

| In state | language | day passes midnight | other tab and back; page left | mode becomes "no Garmin" | rotation, width, text size |
|---|---|---|---|---|---|
| LOADING | words | – | goes on; left: dropped | as today | block fills |
| FAILED, CHART | words | re-read on return | as it was; left: new visit | no change | reflow |
| WEEK | words, dates, numbers; week kept | nothing until the re-read lands ("today" is the last day of the answer, not the clock); then yesterday gets its word, the week stays | tab: kept; left: new visit, default week | CHART at once, also when the re-read fails; `week`, `openDays` cleared; focus that was inside goes to the section heading (R5) | week and focus kept; §5 may stack the rows |
| OPEN | as WEEK, days stay open | as WEEK, days stay open | tab: kept; left: closed | as WEEK | as WEEK, days stay open |

"The section heading" in CHART is "De laatste 8 weken": on Gewicht it can take focus too (app: `HistoryPart` gets an optional requester;
Dagdoel passes none). "Day changed" = the page is shown or comes to the front on a later calendar day than the last day of the answer: one re-read. App: this
page reads the history with `reload(keepOnError = true)`, else a failed pull wipes it (`State.kt:56`). Log-out drops everything. Language on the
web: it is changed in Instellingen and draws every page again, so it counts as a new visit (lead, 2026-12-17); the "language" column is the app's.

## 5. Large text, narrow, keyboard, speech

- **Stacked rows** at an accessibility text size (app), below 18rem of the section's own width (web: 320 CSS px, 200 %) and with
  "Grote letters" below 26rem. Bars and key go; the words say it all. Two wrapping lines: date + word, then `burned.eaten` +
  `burned.burned`; column gap 12, no dots. A part breaks only between word and number; at AX5 every part has its own line. Nothing is
  cut; the chevron stays top right. An open day: its number under its label. `burned.eaten` and `burned.burned` are 15/21 400
  **ink2** on both clients: the word of the day is the first read.
- **The week label in stacked rows (R9):** name and range on two lines, without " ·" on screen; spoken it stays one text with " · ".
- **What belongs together stands closest (R10).** Stacked, an open day: label and number gap 0, 12 between the pairs, 8 above the first line. At
  AX5 a part is two lines, so inside a part the line height is 1.15 × the size (also in the day's word and the open day's lines) and between two parts stands 16; else "2.150 kcal" is closer
  to "verbrand" than to "gegeten" and reads as what she burned. There too: 12 above the open day's first line, 16 between its pairs.
  App, the other accessibility sizes: 4 between wrapped parts.
- **Row, spoken** (one stop, button, collapsed or expanded): "Maandag 7 december. Gegeten 2.210 kcal, verbrand 2.630 kcal. 420 kcal
  minder gegeten dan verbrand." = weekday and date in full, `burned.eaten`, `burned.burned` (a null part left out), then the
  first line of §2 "Opening a day", without a difference the row's word. A day that cannot open is plain text, not a button.
- **Order:** heading, ‹, week label, ›, mean (one paragraph), days (a list), foot. Key and bars are hidden from speech. The week label
  is the one polite live region. Tab follows this order; Enter and Space act.

## 6. Words (the lead copies these rows, all new, to ADR 0022 §10)

| key | NL | EN |
|---|---|---|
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
| burned.resting | Verbrand in rust | Burned at rest |
| burned.active | Verbrand door bewegen | Burned by moving |
| burned.day.noParts | Hoeveel daarvan in rust was, is voor deze dag niet bekend. | How much of that was at rest isn't known for this day. |
| burned.foot | Wat je verbrandt is een schatting van Garmin. Een dag telt mee als hij voorbij is, je eten volledig is en Garmin een waarde heeft. | What you burn is Garmin's estimate. A day counts when it's over, your food is complete and Garmin has a value. |

Existing, unchanged: `week.this`, `target.history`, `target.historyError`, `target.history.lane`, `food.retry`, `food.kcal`, app
`disclosure.collapsed` / `.expanded`. NBSP between a number and "kcal", in "{n} dagen", at every space of "{n} van de 4" ("{n} of the 4"), before " ·". A part that
starts a spoken sentence gets a capital. A past week also says "Nog geen": its food can still be completed.

## 7. Acceptance (builder and reviewer)

1. Gewicht shows one of the two sections, never both. No `burnedKcal` in any day, no `intakeKcal` in any day, or `weeks` empty or
   absent: today's chart, unchanged. Dagdoel is the same picture as before.
2. Every difference and mean on screen is a field of the answer; no client code subtracts or averages. −99, 0 and 99 give "ongeveer
   gelijk", −100 gives "100 minder"; opened, −99 reads "99 kcal minder …" and 0 "Evenveel …".
3. An answer that ends on a Monday opens on last week; on every other day on the running week.
4. Today, incomplete, no Garmin, no food and neither: the §2 words, no difference, no bar for a null. 3 counted days: no lead; 4: the lead.
5. Two days can be open together; ‹ › closes all; at the end focus is on the other button, never on the page top.
6. A re-read that lands keeps week, open days and focus; one that fails changes nothing (app: also after a pull).
7. An answer of yesterday keeps "vandaag loopt nog" until the new one lands. Mode to no Garmin: the chart at once.
8. 320 and 360: no horizontal scroll. AX5: nothing cut, no break inside a word. Targets 44 or more. No hue in the section but `food`.
9. The bars' column is equally wide in all 8 weeks: in pictures (a), (b) and (d) bar length divided by kcal is the same, 1 px of rounding apart.

**Pictures, both clients** (fixture `burned-eaten`, its today a Wednesday; light and dark unless named):
(a) last week: less, more, about equal, incomplete, no Garmin, no food, a mean (web 360, 1440; iPhone); (b) the running week, Monday
open, few days (web 360; iPhone); (c) stacked rows, one day open (web 320; iPhone AX5; light); (d) the week of 9 November: every
counted day "meer" (846 to 992, mean 910) and a day with neither (web 360; iPhone; light); (e) (a) once more at 3440 and on iPad, light. Other states are tests, not pictures.
