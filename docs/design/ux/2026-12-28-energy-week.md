# Energie: looking back, seven days and twelve weeks, also to print

Issue #241 (step 4 of the owner's plan). **Approved by the owner 2026-12-28 (one large chart for the seven days, small pictures for the twelve weeks) and built the same day.** The rules of the numbers
and the read: ADR 0034 §23. All people and data here are made up.

Pictures: phone [light](shots/2026-12-28-energy-week-390-light.png) and [dark](shots/2026-12-28-energy-week-390-dark.png), [360 with "Grote letters"](shots/2026-12-28-energy-week-360-grote-letters-light.png),
[the largest text of the app](shots/2026-12-28-energy-week-393-ax5-light.png), [wide](shots/2026-12-28-energy-week-1440-light.png), [no watch](shots/2026-12-28-energy-week-zonder-horloge-light.png),
[three days in all](shots/2026-12-28-energy-week-nieuw-light.png), [paper](shots/2026-12-28-energy-week-papier-light.png). One HTML [mock](mocks/2026-12-28-energy-week.html) with the web's own
styles draws these and every state of section 8. Where a picture and this text differ, the text wins.

## 1. What it is
One page behind Energie with two parts: **the last seven days** as one large chart, and **the last twelve weeks** as small pictures, so that somebody can see whether it has been lower for
a long time. On the web the same page prints on paper, to take to a therapist.

**Task and person.** "Show me how my week went, so that I do not have to remember it, and so that I can show it to somebody." Somebody with little energy, who tires fast; and on
paper somebody who has never seen the app and has two minutes for it.

**First read:** the line of the week and the lowest points on it.

**Ruled by the owner (2026-12-28):** it may be plain to see that it has been lower for a long time, but the app does not push anybody to act. So no verdict, no alarm, no advice, no
"best" or "worst" day, no colour for good or bad, and nobody is sent anywhere. **Not in this step:** a family view and a share link; they change who sees health data.

## 2. The seven days
1. **Seven whole days, up to and including yesterday,** with a step back per seven days, at most twelve times. Not Monday to Sunday: on a Tuesday such a week is nearly empty, and an appointment can be on any
   day. Today is not in it: it is not finished and has its own page.
2. **From the watch: one line through the week,** on a scale of 0 to 100, with the limit as the dashed line and one dot a day at its lowest point. The number stands under the dot and the time under the day.
3. **The lowest point** is that of 08:00 to midnight (ADR 0034 §23.2). At night the line can go under it; "Wat is dit?" says so.
4. **Three kinds of day** (`measured`): `FULL` has line, dot, number and time. `PART` has its line and the words "deels gemeten", no dot. `NONE` has an empty column and the words "niet gemeten".
5. **Filled in by the person,** under the chart: what they did with the time and how long, the scores of Lichaam, Gevoel and Hoofd, and "Over je grens". Only what is there: no empty boxes, no "0 van 7", no reproach.
   It must also be right for a week with only one or two days filled in.
6. **"Over je grens" is not "energie onder je grens".** The first is an own answer, the second the watch. They stand in different halves, and no day says "onder jouw grens".
7. **Nothing on it can be changed or tapped open,** except "Wat is dit?". It is a page to read.

## 3. The twelve weeks
1. **Four small pictures,** each with its own name: Lichaam, Gevoel, Hoofd, and the lowest energy of the day. Never drawn through each other: three are answers, one is a measurement (ADR 0035 §3.2).
2. **A dot for every day,** and a thick short line at the average of each four weeks that has at least 5 days, with the number under it. So there are at most three lines, and whoever looks sees whether they go down.
3. **No sentence that says "lower" or "higher".** Averages move a lot by themselves. Made-up people without any real change (4,000 per line, three questions a day of which two change, as they are now):

| Filled in | Four weeks against the four before: half of the differences is under | 1 in 10 is above |
|---|---|---|
| 2 days a week | 7 to 12 | 19 to 29 |
| 4 days a week | 6 to 12 | 14 to 28 |
| 6 days a week | 5 to 11 | 12 to 27 |

   (the range is little to very much coherence between days.) A real fall of one spread shows as 10 or more in 68 to 89% of the cases. So the picture does show a real fall, but a difference of 10 or 15 alone says little. One plain line
   says that, with the three answers only: for the lowest energy this was not counted.
4. **Too little to show:** a part with 1 to 4 days in the twelve weeks has no picture, and the names of those parts stand in one line. A part that was never filled in is not named.

## 4. On paper (web)
- **A4 upright, black on white,** whatever theme or text size the person reads the screen in. "Grote letters" steps aside while the browser makes the sheet: the mock does that with `beforeprint` and `afterprint`.
- **Always the wide form** (section 6c): the table under the chart, the pictures two by two. Chart 168 px, small pictures 58 px, text 10 pt and 9 pt, the names of activities narrower (width 76).
- **On top:** "Energie", the period with the year, and one or two lines for somebody who does not know the app. **No name:** a sheet left lying about then says less.
- **Not on it:** the menu, "Eerder" and "Later", an error line, "Wat is dit?", the button and its note.
- **One sheet for an ordinary week,** up to about five activities on its busiest day. Fuller than that, the twelve weeks go to a second sheet as a whole (`break-inside: avoid`); a picture is never cut.
  Printed from Chrome: the example is one full sheet, also from dark with "Grote letters", without a line to spare; eight activities on every day are two.
- **The browser must not print its own edge.** By default it prints the title and the address of the page there, and that is the address of the person's own server. The sheet therefore has a page margin of 0 and its
  own white edge (11, 14 and 10 mm). Tried in Chrome with its edge on: it stays away. Safari and Firefox are for the builder to try.
- **"Afdrukken" is the last thing on the page,** an outlined button with one line under it: somebody has then seen what comes out. It is not there in the app, in the web app opened from the home screen
  (`readEnv().standalone`, `frontend/lib/notify.ts`), and when the page has nothing to show.

## 5. Building it
- **Server:** one new read, `GET /api/energy/week?end=<date>` (ADR 0034 §23.5). No table, no migration, no Garmin call, nothing written.
- **Consent `energie-2` stays:** nothing new is stored and nothing leaves the server. Nothing to the coach, a model, a log or a push.
- **Web and app** beside each other after the server; the printing only on the web. The clients keep no arithmetic: they draw what is served.
- **The door** is the first row at the bottom of Energie, only where the door to "Wat je ziet in je gegevens" is (so not under an error). Web page `/energie/terugkijken`; in the app a pushed page as `EnergyPatternsScreen`.

## 6. The look
**a. Why one large chart.** The owner chose it from [two ways for the seven days](shots/2026-12-28-energy-week-keuze-light.png) and kept the small pictures from
[two ways for the twelve weeks](shots/2026-12-28-energy-week-keuze-12-light.png). In one line you see the week without reading, the night and the day after a busy day included; with a line per day you had to read seven
sentences. Those two pictures show the question, not the building: the words, the place of "Eerder" and the days with a gap changed afterwards.

**b. The chart.** The line is as jagged as the watch gives it. With such a line the chart is a little higher and the line a little thinner than in the picture of the question, so that the shape of a day still reads first.

| | Phone (inner width under 40rem) | Wide (from 40rem) | Paper |
|---|---|---|---|
| Height of 0 to 100 | 220; 240 with "Grote letters" or an accessibility text size | 240 | 168 |
| "100" and "0" | small, above the top line and under the base line, on the left | in the space left of the chart | as wide |
| Under a day | weekday, time | weekday with the day number, time or "niet gemeten" / "deels gemeten" | as wide |
| Dot | 11 | 11 | 9 |

- **The scale is always 0 to 100,** never fitted to the week: so two weeks can be compared, and a flat week looks flat.
- **Seven columns of the same width.** The place of a point is `(at − start) / (end − start)` of its day, both from the server (ADR 0034 §23.2). `linePoints` in `frontend/lib/energy.ts` cannot be used for this: it drops the 25th hour.
- **The line:** `--bb`, 2 px, round joins. It breaks where Energie breaks (`lineRuns`: over 60 minutes, `firstOwnAt` per day) and goes on over midnight when the two points are at most 60 minutes apart. A run of one point is a stroke of 4 px, not a dot: a dot is a lowest point.
- **Borders:** a line of 1 px at every midnight between two days (six) and on top, in `--hair`; the base line in `--edge`; the limit dashed, `--ink2`, 1.5 px, 6 on and 5 off, through all seven days.
- **The dot** has no ring round it. A ring cuts the line, and a cut line means "not measured".
- **The number** stands 8 px under its dot (paper 5), in the middle, weight 680, width 84, tabular. Size: the ordinary text size, but at most 8.2% of the width of the chart; in the app also at most 24. Weekdays the same limit.
- **Numbers and lines.** Behind a number lies a plate in the colour of the panel, 6 px wider than the digits on both sides and 5 px lower: a dash against "34" reads as a minus, and one just under "36" as an underline. Above the base line
  the plate ends 1 px before it, unless the digits themselves go over it. Order from back to front: borders, base line and limit; plates; the line; dots; numbers. So a number interrupts the dashes, never the measurement.
- **Two numbers that would touch** (22 at 23:45 beside 24 at 08:00) move apart sideways until 4 px are between them. None leaves the chart: at the edges it moves inward.
- **A lowest point near 0:** the number goes over the base line. Under that line there is always room for a number (1.35 times its size), in every week, so the page does not jump on a step. A "0" of the scale that a number would touch is left out.
- Not animated, also not on a step.

**c. Around the chart, from top to bottom.** "7 dagen", "Van je horloge", the key (dot, dashed line), the chart, "Zelf ingevuld", "Wat is dit?".
- **Phone:** under the chart "Niet gemeten: vrijdag." and "Deels gemeten: zondag.", small. From four unmeasured days on that first sentence stays away: the empty columns say it, and a row of names is a reproach. Then the days with something
  filled in, oldest first, divided by a line: activities (time, icon, name, how long), the three scores on one line, "Over je grens: ja" or "nee". A score that is not there leaves no hole: the next one moves up, its name stands beside it. The place of Lichaam is 1.15 times the other two and nothing breaks inside a score, so "Lichaam 100" fits at 360.
- **Wide and paper:** the same days as a table that hangs under the chart, each day under its own piece of the line. Rows: Wat je deed, Lichaam, Gevoel, Hoofd, Over je grens. No icons. An empty cell stays empty, no dash. All five rows are always there.
  From four unmeasured days on "niet gemeten" stays away here too.
- **"Grote letters" and larger text on a phone.** A time no longer fits under its day. So the times and the two small sentences go, and seven sentences of ordinary size stand under the weekdays:
  "Woensdag: laagste punt 31, rond 17:30." The same list is what a screen reader hears everywhere. The three scores stand under each other.
  Web: when "Grote letters" is on and the inner width is under 40rem, or when the inner width is 17.5rem or less (a phone of 320, or browser text at 200%). App: when `Gc.a11y.accessibilitySize`, or when "00:00" in small text plus 4 is wider than a column.
- **"Grote letters" on a wide page:** the times stand under the weekdays again, and what was filled in keeps the list of the phone. Never the table.
- **AX5:** the time and the icon on one row, the name and how long under it over the whole width.

**d. The page by width.**

| | |
|---|---|
| 360, 390 | One column. Period, under it a row with two fixed places: "Eerder" left, "Later" right. So "Eerder" never moves away under a finger when "Later" comes. Pictures under each other, 84 px high. The dates once per half, under its last picture |
| 1100 | The table fits. Small pictures two by two, the measured one on its own row. Dates under each |
| 1440 and wider | Page at most 75rem, as Energie. The four pictures beside each other; the measured one stands apart by its own heading and line. From 700 px the steps stand right of the period, in two places of the same width: when "Eerder" goes, "Later" does not move into its place |
| iPad | As the web by inner width (inside the panel): from 640 pt the table and two by two, under that the phone. Page at most 1100, the parts under each other, never beside each other. With an accessibility text size the phone form. Two by two, the measured picture takes the next free place, so no place stays empty beside Hoofd: the heading of a half stands inside the cell of its first picture, and the cells of a row line up at the bottom |
| App, all | The day in "Zelf ingevuld" is the weekday with its number ("Woensdag 9"): the month stands in the period, and it stays one line at the largest text. "Wat is dit?" folds open as on Energie |
| 320 | As "Grote letters": sentences instead of times |

Four beside each other from an inner width of 60rem, two by two from 40rem.

**e. The twelve weeks.** Under "12 weken": the dates, one or two sentences, then the two halves "Zelf ingevuld" and "Van je horloge", each with its pictures.
- Grey dots (`--edge`, 5 px, paper 4) behind, the thick lines (4 px, paper 3) in front: `--ink` for answers, `--bb` for the measured one. "100" and "0" left of every picture. Two thin lines divide the three blocks.
- The number stands at the left under its own line, the date of the first day of the block under it. A block without an average keeps its date and has an empty place for the number, no dash: the dots above it already say why.
- The limit is not in the fourth picture: the question here is whether it goes down, not how often it was under.

**f. The name** is "Terugkijken": "Week" is the training plan, "Verloop" is a tab, and a name with "week" does not fit twelve weeks.

**Tokens and contrast.** Text roles of Energie (`--en-text`, `--en-small`, `--en-head`; app `ET`). The headings "Van je horloge" and "Zelf ingevuld" are `--en-small`, 600, `--ink2`; `.ui-main h3` in `ui.css` is stronger than one class, so the rule needs two.
No new colour. On the panel, light and dark: the line 7.1 and 6.5 to 1, grey dots 4.0 and 4.1, small text 8.6 and 9.8; with "Grote letters" all higher.

## 7. Words
No cause, no advice, no medical word, no "lower" or "higher". `{from}` and `{to}` are dates; the month is said once when both have the same one. `{day}` is the weekday alone, with a capital at the start of a sentence.
In both clients:

| key | NL | EN |
|---|---|---|
| energy.week.door | Terugkijken: 7 dagen en 12 weken | Looking back: 7 days and 12 weeks |
| energy.week.title | Terugkijken | Looking back |
| energy.week.period | {from} t/m {to} | {from} to {to} |
| energy.week.earlier | Eerder | Earlier |
| energy.week.later | Later | Later |
| energy.week.days | 7 dagen | 7 days |
| energy.week.weeks | 12 weken | 12 weeks |
| energy.week.measured | Van je horloge | From your watch |
| energy.week.own | Zelf ingevuld | Filled in yourself |
| energy.week.key | Laagste punt vanaf 8 uur ’s ochtends, met de tijd eronder | Lowest point from 8 in the morning, with the time below it |
| energy.week.limit | Jouw grens voor energie: {n} | Your limit for energy: {n} |
| energy.week.did | Wat je deed | What you did |
| energy.week.over | Over je grens | Over your limit |
| energy.week.yes | ja | yes |
| energy.week.no | nee | no |
| energy.week.none | niet gemeten | not measured |
| energy.week.part | deels gemeten | partly measured |
| energy.week.none.list | Niet gemeten: {days}. | Not measured: {days}. |
| energy.week.part.list | Deels gemeten: {days}. | Partly measured: {days}. |
| energy.week.day.full | {day}: laagste punt {n}, rond {time}. | {day}: lowest point {n}, around {time}. |
| energy.week.day.part | {day}: deels gemeten. | {day}: partly measured. |
| energy.week.day.none | {day}: niet gemeten. | {day}: not measured. |
| energy.week.nothing | Van deze 7 dagen is er niets om te laten zien. | There is nothing to show for these 7 days. |
| energy.week.explain.energy | Energie is je Body Battery, die je Garmin-horloge meet. 100 is vol, 0 is leeg. | Energy is your Body Battery, which your Garmin watch measures. 100 is full, 0 is empty. |
| energy.week.explain.lowest | Het laagste punt is dat van 8 uur ’s ochtends tot middernacht. In de nacht kan de lijn eronder komen. | The lowest point is the one from 8 in the morning to midnight. At night the line can go below it. |
| energy.week.explain.part | Een dag die deels gemeten is, heeft geen laagste punt. | A day that is partly measured has no lowest point. |
| energy.week.explain.limit | De stippellijn is jouw grens van nu, ook bij oudere dagen. | The dashed line is your limit as it is now, also on older days. |
| energy.week.explain.scores | Lichaam, Gevoel en Hoofd vulde je zelf in. Ook daar is 100 vol en 0 leeg. | You filled in Body, Feeling and Mind yourself. There too, 100 is full and 0 is empty. |
| energy.week.explain.over | ‘Over je grens’ is jouw antwoord op de vraag van die dag. Het staat los van je grens voor energie. | ‘Over your limit’ is your answer to the question of that day. It is separate from your limit for energy. |
| energy.week.how | Elk puntje is een dag. | Each dot is a day. |
| energy.week.how.mean | De streep is het gemiddelde van 4 weken, met het getal eronder. | The line is the average of 4 weeks, with the number below it. |
| energy.week.small | Bij je antwoorden zegt een verschil van 10 of 15 weinig. Dat kan toeval zijn. | In your answers, a difference of 10 or 15 says little. It can be chance. |
| energy.week.few | Te weinig dagen om te laten zien: {names}. | Too few days to show: {names}. |
| energy.week.alt | Gemiddelde van 4 weken. {list} | Average of 4 weeks. {list} |
| energy.week.alt.part | Vanaf {from}: {n}. | From {from}: {n}. |
| energy.week.alt.none | Vanaf {from}: te weinig dagen. | From {from}: too few days. |
| energy.week.old | Terugkijken werkt op deze server pas na een update. | Looking back works on this server only after an update. |

Only on the web:

| key, web only | NL | EN |
|---|---|---|
| energy.week.print | Afdrukken | Print |
| energy.week.print.note | Op papier staat hetzelfde als hier, zonder je naam. | The paper shows the same as this page, without your name. |
| energy.week.paper.period | {from} t/m {to} {year} | {from} to {to} {year} |
| energy.week.paper.energy | Energie is de Body Battery van een Garmin-horloge. | Energy is the Body Battery of a Garmin watch. |
| energy.week.paper.scores | Lichaam, Gevoel en Hoofd zijn eigen antwoorden. | Body, Feeling and Mind are the person's own answers. |
| energy.week.paper.scale | 100 is vol, 0 is leeg. | 100 is full, 0 is empty. |
| energy.week.paper.over | ‘Over je grens’ is ook een eigen antwoord. | ‘Over your limit’ is also the person's own answer. |
| energy.week.paper.apart | Het staat los van de grens voor energie, de stippellijn. | It is separate from the limit for energy, the dashed line. |

**What each sentence hangs on.** Not in this table: always there with its part. `days` are the seven of the answer.

| Row | Only when |
|---|---|
| `measured` (7 dagen), `limit` with `threshold`, `explain.energy`, `explain.limit` | a day has `measured` FULL or PART |
| `key`, `explain.lowest` | a day has `lowest` |
| time under a day, `day.full` | that day has `lowest`; `{n}` is `level`, `{time}` is `at` in the zone of the app, as it is, not rounded |
| `part`, `part.list`, `day.part`, `explain.part` | a day is PART |
| `none`, `none.list` | 1 to 3 days are NONE, and not all seven |
| `day.none` | that day is NONE, and not all seven; also with four or more |
| `own` (7 dagen) | a day has `moments`, `scores` or `overLimit` |
| `over` with `yes` or `no`, `explain.over`, `paper.over` | `overLimit` is not null |
| `explain.scores` | a day has `scores` |
| `nothing` | none of the seven days has anything; then there is no "Wat is dit?" |
| `how`, and the half with its heading | a series of that half has 5 days or more |
| `how.mean` | a drawn picture has an average |
| `small` | one of the three answers has two or three averages |
| `few` | a series has 1 to 4 `days`; in the order of `series` |
| `alt.part`, `alt.none` | per block: `averages[i]` is a number, or null |
| `earlier`, `later` | `earlier`, `later` is not null |
| `paper.energy` | a day is FULL or PART, or the picture of `LOWEST` is there |
| `paper.scores` | a day has `scores`, or a picture of an answer is there |
| `paper.scale` | `paper.energy` or `paper.scores` is there |
| `paper.apart` | `paper.over` is there and a day is FULL or PART |
| `old` | the read answers 404 |

- **Used as they are:** `energy.title`, `energy.explain` ("Wat is dit?"), `energy.cat.*` and the own names, `energy.dur.*`, `energy.check.answer.overYes` and `overNo` (the phone's line), `battery.name.*`,
  `energy.measured.label.LOWEST` (the name of the fourth picture), `energy.measured.name.LOWEST` (in `few`), `energy.error`, `energy.retry`, `energy.consentMissing`, `.read` and `.kept`, `list.and`.
- **On paper** the energy, scores and scale sentences are one line, the two about "Over je grens" the next. When the year of `{from}` is another one, it says its own year too.
- **Never broken over two lines:** "’s ochtends", "energie: 25", "punt 31,", "rond 17:30.". Per client in its own way, never with a no-break space in a source file.
- **Long words at the largest text of the app** (measured in Archivo 53 px, 640 and 750, against columns of 288 and 303): one new entry in `SoftHyphens`, **`midder·nacht`** (312 and 328). The others fit or are in the table already:
  stippellijn 246 and 259, ochtends 242 and 253, antwoord 242 and 254, difference 255 and 269, measured 247 and 259.
- **"Te weinig dagen", not "Nog te weinig":** "nog" waits for more.

## 8. States
The parts of a page: **P** period and steps, **C** chart with heading and key, **F** filled in, **W** "Wat is dit?", **12** the twelve weeks, **A** "Afdrukken" (web). The title and the way back to Energie are always there.

| State | Drawn | Words |
|---|---|---|
| First read, nothing shown yet | three grey blocks (88, 560, 520) | none; `aria-busy`, app `SkeletonPanels` with the title |
| First read fails (also no connection to the server) | error box, as "Wat je ziet in je gegevens" | `energy.error`, `energy.retry` |
| Old server, 404 | error box without a button | `energy.week.old` |
| Consent missing | consent block, as there | `energy.consentMissing`, `.read`, `.kept` |
| Energie is off | what every Energie page does then; nothing of this page | existing |
| Step sent, not landed | the old page stays whole; the tapped button is `--ink2` | none new |
| Step fails | the old page stays; one line and "Opnieuw" under the steps | `energy.error`, `energy.retry` |
| Step answers 400 | the first page is read, without `end` | none |
| Return read fails | nothing changes | none |
| Ordinary week | P C F W 12 A | all |
| No watch, or watch but nothing measured in the seven days | P F W 12 A | the chart, its heading and key are gone, and nothing says "niet gemeten". Wide and paper: the weekdays stand above the table |
| 1 to 3 days NONE | C with empty columns | `none.list`; wide `none` in the column |
| 4 to 6 days NONE | C with empty columns | nothing about it to see; the list for the screen reader has all seven |
| One day measured | C with one piece of line | as 4 to 6 |
| Only PART days | C without a dot | no `key`, no `explain.lowest`; `part.list` |
| Measured, nothing filled in | P C W 12 A | no "Zelf ingevuld" in the seven days |
| Filled in on one day | F with that one day; wide: the table with one filled column | |
| Nothing in the seven days, something in twelve weeks | P, one sentence, 12, A | `nothing` |
| Nothing at all | P, one sentence; no 12, no A | `nothing` |
| `earlier` and `later` both null | P without the row of the steps | |
| Three days in all | P C F W, 12 with one sentence, A | `few`; no `how`, no headings of halves |
| A part of the twelve weeks with 0 days | no picture, not named | |
| 1 to 4 days | no picture, named | `few` |
| 5 days or more, no block with 5 | dots, no lines, no numbers, the dates | `how` without `how.mean` |
| A block under 5 days between two full ones | its dots; no line and no number there | `alt.none` for that block |
| One half of the twelve weeks missing | the other half with its heading; the pictures keep their size | |
| All four series empty | the part "12 weken" is not there | |
| DST day | as every day: the same width, a line of 23 or 25 hours; in the autumn night the line has a gap (accepted, ADR 0034 §23.2, #372) | |
| Seven full days with eight activities | F grows; nothing is left out or folded away | |

## 9. Steps, focus and what is heard

**Reads.** One counter: an answer older than the last one that landed is dropped.

| Event | Read | Then |
|---|---|---|
| Open the page by the door | without `end` | always the newest seven days; the step is not kept and is not in the address |
| Tap "Eerder" or "Later" | `end` = the date that was offered | period, both parts and the buttons change together when it lands. A second tap while it is under way does nothing |
| Step fails | none | "Opnieuw", or the same button again, asks once more. The line goes when a read lands |
| Back on the page (web: the tab visible again; app: from the background, when the last answer is older than 30 seconds) | the same as the page that stands there | quiet. On the first page it can so move to a new yesterday; an older page stays where it is |
| Return read while a step is under way | none | the step is the newer one |
| Midnight passes | none | nothing moves under a reader |
| Consent given | without `end` | as open |
| Back (browser, swipe, "‹ Energie") | none | to Energie, never to the step before |

**Focus and screen reader.** h1 Terugkijken. h2: the period, "7 dagen", "12 weken". h3: "Van je horloge", "Zelf ingevuld", in both parts. h4: a day, a picture.

| Part | Focus | What is heard |
|---|---|---|
| Door | as the door under it: the same link of 56 px, nothing extra on the way back | "Terugkijken: 7 dagen en 12 weken" |
| Page opens | as "Wat je ziet in je gegevens" does | the title |
| "Eerder", "Later" | buttons of 56 px. Order: period, Eerder, Later, always. Focus stays on the button that was tapped. While it is under way it is `aria-disabled`, not `disabled`, so focus is not lost | when it lands, once and politely: the new period, "2 t/m 8 december" |
| The tapped button is gone after the step | the period (h2, `tabindex="-1"`) | the period by the focus, not also as a message |
| "Later" appears | focus does not move | nothing extra |
| Step fails | stays on the button | the error line, `role="alert"`, app assertive |
| "Opnieuw" after a step | when it lands: the period | as above |
| "Opnieuw" on the error page | when it lands: h1; fails again: stays on the button | the error again |
| Return read lands | does not move; if its element is gone, the period | nothing |
| Consent given | h1 | the title |
| Chart | no stop on the web: the drawing, weekdays, times and the small sentences are hidden | a list of seven: "Woensdag: laagste punt 31, rond 17:30." "Vrijdag: niet gemeten." In the app each column is one stop with that sentence, or the list itself where it is visible |
| Key and limit | none | read as text |
| Filled in | none | under each day: "10:30 Boodschappen 45 min", "Lichaam 42", "Over je grens: nee". Wide: per day too, not per row; the row names on the left are hidden, because each cell carries its name |
| Small picture | none | its name, then "Gemiddelde van 4 weken. Vanaf 23 september: 66. Vanaf 21 oktober: te weinig dagen. Vanaf 18 november: 43." The drawing, numbers and dates are hidden |
| "Wat is dit?" | the button; stays open or closed over a step | open or closed |
| "Afdrukken" | stays on the button when the print window closes | "Afdrukken" |

## 10. Left open, and by whom it is settled
**A builder may choose:** how the drawing is made (SVG, Canvas), how the plate and the pushing apart are measured, the names of classes and tags.

**Settled by the lead (2026-12-28):**
1. **Numbers with nearly the same name.** Since #371 "Laagste gisteren" on Energie looks at 08:00 to midnight, as this page does (ADR 0034 §6.1, §23.2). Since #373 its row is called "Laagste vanaf 8 uur ’s ochtends", as the key here. Only "Laagste energie van de dag" in "Wat je ziet in je gegevens" ends at 20:00; it stays.
2. **Safari and Firefox** may still print the address of the server on the edge; nobody has tried it. The button stays there too (ADR 0034 §23.7).
