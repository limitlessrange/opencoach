# Energie asks about moments that stand out (T8): UX brief and design

Issue #339, 2026-12-27. The owner approved it the same day (§9). Nobody has used it. No evaluators ran: this is a design, not an audit.
The pictures are one HTML mock with the web's own styles (`mocks/2026-12-27-energie-events.html`), all data invented.

Start with the story: [dot, question, answered](shots/2026-12-27-energie-events-verhaal-light.png).

## 1. The brief

**Task and person.** "Help me see what my day did to my energy, without having to remember to write it down." Somebody with little
energy, who opens Energie a few times a day, sometimes at large text.

**The one first read stays the number.** A dot is never the first thing on the screen and never asks to be handled.

**What weighs most, and what it costs**
1. *Recognise, don't recall.* The app points at the moment, the person only says what it was. Cost: the app decides which moments
   get attention, and it will sometimes point at nothing.
2. *One tap, with a way back.* The answer takes the time and length of the event. Cost: that length is a guess, so it is on the
   screen at once and can be changed.
3. *Quiet.* No push, badge or card. Cost: dots will be missed (section 8).

**Acceptance**
1. With one open dot, a person gives an answer in two taps, and the activity with its time stands in "Vandaag gedaan".
2. After "Niets bijzonders, of weet ik niet" that moment is never asked about again, on any device, in Energie or in the diary.
3. Somebody who cannot see or hit the dot (VoiceOver, keyboard, large text) reaches the same question from the list under the chart.

## 2. The dot

[Picture, with every sign of the chart side by side](shots/2026-12-27-energie-events-keuze-1-light.png).

**Look.** A circle of 24 with a broken ring (2, eight dashes) and a drawn question mark, both `ink` on `surface`. The broken ring is the
sign the app already uses for "not filled in yet" (the tile "Eigen activiteit toevoegen"). It keeps 24 at large text, as markers keep 36.
- Told apart without colour: smaller than the logged marker and "+2" (36), larger than the "now" dot (14) and a lone reading (8), and the
  only one with a broken edge and a question mark.
- 3 of `surface` around it is **required**: ink against the blue line is only 2.70 (light) and 2.50 (dark). With that edge the ring stands
  on `surface`: 19.32 light, 16.27 dark (calculated from the tokens).
- Doubt: a question mark in a circle often means "help". The broken ring and the row with the same sign should prevent that; only a test tells.

**Where it stands**
- On the line, at the **start** of the event. The icon marker stands at the start too, so after an answer it stays where it was. For that, a
  marker that came from a dot is placed after the other markers; today's rule goes by time only and could push an older marker aside.
- No measurement there: on the base line, as markers do now.
- Logged markers are placed first and never move for a dot. Then the first free place: on the line, 56 up with a stem, 56 down with a stem.
  Free means 56 from every marker and dot, and 28 from the "now" dot. No place free: no dot, only the row. Never "+2" for a question.
- Tap area 56. On a phone that is more than four hours wide, so on a busy day the dot alone is not a reliable target. The row below is.

**When it comes and goes**
- It comes when the screen is opened or returned to, together with its row. Not while somebody is looking: a new row would push the
  button away under a finger. (Small change to the brief, which let it come with a poll.)
- A dot that has been shown stays, until it is answered or the next day ends. A stronger moment later that day does not replace it.
  So the server has to remember which moments it showed.
- It goes by itself when the person logs something for that time with "Wat deed je?".
- Two events within half an hour of each other are one dot. The sentence is then about energy first (it is what the chart shows), then
  the watch's own word, then heart rate.
- Not during the night's sleep: energy rises 4 in an hour every night.

## 3. The row under the chart

Each dot also has a row in "Vandaag gedaan", in time order: the dot's own look, "Wat deed je hier?", what stood out, the time.
[Picture](shots/2026-12-27-energie-events-keuze-2-large-light.png).

- It solves four things at once: missed dots, large text, keyboard and VoiceOver, and "what is that dot?", because the row shows the same
  sign next to the question.
- It is not a new block and not a button in the primary colour. The page keeps its six blocks and its one primary, "Wat deed je?".
- Nothing logged and one dot: the row stands there instead of "Nog niets vastgelegd."
- More than 8 rows: a question row is never hidden behind "Nog {n}".

## 4. What a tap opens

The sheet the person knows, with another title. Dot and row open the same one.

1. "Wat deed je hier?" and "Sluiten".
2. The time and one sentence about what stood out.
3. **The same grid in the same order** as "Wat deed je?", with the own activities. Not fewer and nothing chosen beforehand: a shorter list
   per kind of moment would be the app guessing the answer, and tiles that change place cost more than they save.
4. "Niets bijzonders, of weet ik niet", full width. It rests under the grid, and stays at the bottom of the screen while the grid is longer
   than the screen, so the way out is always visible (checked at 390 x 844 with five own activities and large text). With five own
   activities the line "Je hebt 5 eigen activiteiten…" is left out here: it does not help to answer, and it would be cut by this button.
5. "Je antwoord blijft in Energie. De coach ziet het niet. Tijd en duur pas je daarna aan."

**An activity:** the sheet closes, the dot is the icon marker, the row is a normal row with its length ("45 min"). Directly under that
row: "Vastgelegd: Bezoek om 14:15." with "Ongedaan maken" for 10 seconds. There, and not under the button as now, which is lower still.
On a phone of 844 even this line falls behind the tab bar. So the page then scrolls just far enough to show row and line above the bar,
without animation: an undo nobody sees is no undo.

**"Niets bijzonders":** dot and row go. In that place: "Goed, deze vraag is weg." with "Ongedaan maken" for 10 seconds, same scroll rule.
(Not "we vragen dit niet meer": that reads as if we never ask anything again.)

**"Sluiten":** nothing happens, the dot stays until the end of the next day and then goes for good.

**"Ongedaan maken" brings the dot back.** Deleting the moment later does not: then the question was answered.

## 5. Words

No cause, no medical word, no colour of alarm. "Dan je gewoon hebt" is only used for heart rate, the only one compared with a usual. No
heart-rate number: people cannot judge "18 hoger", and it sounds like a finding.

| Key | NL | EN |
|---|---|---|
| energy.event.ask | Wat deed je hier? | What did you do here? |
| energy.event.when | Van ongeveer {from} tot {to}. | From about {from} to {to}. |
| energy.event.whenYesterday | Gisteren, van ongeveer {from} tot {to}. | Yesterday, from about {from} to {to}. |
| energy.event.down | Je energie zakte van {before} naar {after}. | Your energy dropped from {before} to {after}. |
| energy.event.up | Je energie steeg van {before} naar {after}. | Your energy rose from {before} to {after}. |
| energy.event.heart | Je hartslag was hoger dan je gewoon hebt rond die tijd. | Your heart rate was higher than you usually have around that time. |
| energy.event.heart.steps (sheet only, after the row above) | Je liep toen weinig. | You walked little then. |
| energy.event.nap | Je horloge zag dit als een dutje. | Your watch saw this as a nap. |
| energy.event.rest | Je horloge zag dit als rust. | Your watch saw this as rest. |
| energy.event.stress | Je horloge zag dit als stress. | Your watch saw this as stress. |
| energy.event.nothing | Niets bijzonders, of weet ik niet | Nothing special, or not sure |
| energy.event.private | Je antwoord blijft in Energie. De coach ziet het niet. | Your answer stays in Energy. The coach doesn't see it. |
| energy.event.after | Tijd en duur pas je daarna aan. | You can change time and duration afterwards. |
| energy.event.dismissed | Goed, deze vraag is weg. | Okay, this question is gone. |
| energy.event.marker (read aloud) | Wat deed je hier? Rond {time}. {what} | What did you do here? Around {time}. {what} |
| energy.chart.alt.events (read aloud) | Vraag over: {list}. | Question about: {list}. |
| energy.explain.4 | Een stipje met een vraagteken is een moment dat opviel. Je kunt zeggen wat je deed. | A small dot with a question mark is a moment that stood out. You can say what you did. |
| energy.events.switch | Vragen bij opvallende momenten | Questions about moments that stand out |
| energy.events.on | Een stipje in je grafiek met één vraag. Hooguit twee per dag. | A small dot in your chart with one question. At most two a day. |
| energy.events.off | Uit: geen stipjes en geen vragen in je grafiek. | Off: no dots and no questions in your chart. |

Existing words stay in use: `energy.log.done`, `energy.log.undo`, `energy.log.failed`, `energy.saveFailed`, `energy.close`.

## 6. Rulings

**Explained once.** No tour and no "new" label. The row shows the sign beside the question, and "Wat is dit?" under the number gets one line
(`energy.explain.4`). If the row is not chosen (question 2), the key line above the chart has to name the dot instead.

**The double question with the diary.** Verloop › Dagboek asks "Wat was het?" about the same naps, rest and stress. Those answers reach the
coach, Energie answers never do.
- **One answer closes both.** Answered or put aside in one place, the question is gone in the other.
- Nothing is copied. The diary holds no entry and no trace of an Energie answer; Energie does not show the diary's answer.
- The diary's own question leaves without a word there; the Energie sheet says that the answer stays in Energie.
- Only with Energie on and the switch on. Otherwise the diary stays as it is.
- Cost: somebody who taps "Rust" in Energie is not asked by the diary whether it was a massage. They can still log it there.
- Rejected: only Energie asks (the coach and "Wat werkt" quietly lose answers they have now), and both keep asking (the same question twice).

**It can be switched off:** Instellingen › Energie, "Vragen bij opvallende momenten", under "Jouw grens", on at the start.
"Niets bijzonders" is an answer about one moment, not about the whole idea; without a switch the only way to stop the dots is to turn Energie off. What was logged stays.

**Medicine that changes the heart rate:** dots from energy only. So no dots from the watch's nap, rest or stress either: the watch derives
those from the heartbeat. The diary keeps asking about those, as it does now.

**"A night that differs" stays out, agreed.** It has no place on a day chart and "wat deed je hier?" makes no sense for a night. The line
"Vanochtend: minder dan je gewoon hebt" with its details already says it. I would not open an issue until somebody misses it.

**The strip with stress (#351)** gets the space under the time axis. Nothing here uses it.

## 7. States

| State | What the person gets |
|---|---|
| No dot | The screen as it is today. No "niets bijzonders vandaag" line |
| One dot | Dot and row |
| Two dots | Two dots, two rows. A third moment that day gets nothing |
| Answered | Icon marker and normal row, editable as any moment |
| "Niets bijzonders" | Dot and row gone, also on other devices |
| Just answered | Line with "Ongedaan maken" under the row. After 10 seconds only the verb goes, the line stays, nothing jumps |
| Save failed | Dot and row come back; there: "Niet vastgelegd. Probeer het opnieuw." ("Niet opgeslagen." after "Niets bijzonders") |
| Yesterday | Same dots and rows on "Gisteren", still answerable. The sheet says "Gisteren, van ongeveer …" |
| Older than yesterday | No dots |
| Learning (too few days for a usual) | No heart-rate dots. The other kinds work from the first day. Nothing on the screen about it |
| Medicine that changes the heart rate | Energy dots only |
| No Garmin | No chart, no dots, no rows |
| Stale | Dots that were there stay; no new ones |
| Too few points for a chart | Only the row |
| Data gap at that time | Dot on the base line |
| Something logged or a workout covers it | No dot. A moment without a length counts as one hour |
| Large text | [Picture](shots/2026-12-27-energie-events-keuze-2-large-light.png). The dot keeps its size, as markers do; the row grows |
| Dark, wide | [Picture](shots/2026-12-27-energie-events-1440-dark.png). The sheet is the centred panel |
| Switched off | No dots, no rows; the diary asks as before |

**VoiceOver and keyboard.** Chart description, then markers and dots in time order, then the rows. A dot reads its question, time and
sentence. New dots are not announced. After an answer the focus is on the new row, after "Niets bijzonders" on the list's heading.

**App.** Same order, words and rules. The sheet is the app's own bottom sheet (up to 92% of the height, "Sluiten" at the top), at the
largest text sizes the grid is one column, and time is changed with the native picker. The tab bar does not change and carries no badge.

## 8. Honest: where this can go wrong

- **It will be missed.** Heart rate is up to two hours late, so a moment after dinner often shows up after the last look of the day. It then
  waits under "‹ Gisteren", which nothing points to. I would accept that for now: a hint on today's screen would be the nagging we ruled out.
- **The row is often below the first screen.** On a phone of 844 it is half behind the tab bar with one activity above it. From 16:00 the card
  "Lichaam, gevoel en hoofd" stands above the chart until it is filled in, so then the dot is lower too. The pictures show it filled in, and
  the phones in the story and in picture 3 are drawn taller than a real one.
- **It may bore.** If most dots end in "niets bijzonders", the bars are too low. Counted (2026-12-26, #339):
  with the watch's own moments it is not too many. Not counted yet: what is left
  after the rules here (no night, nothing logged or a workout there, two within half an hour are one). The server step counts that again
  before the clients are built; more than one a day on average = raise the bars.
- **It bends the patterns.** A dot appears *because* energy dropped. A visit that is only logged after a drop then always looks like a visit
  that costs energy. So the answer has to be marked as "from a dot" and left out of "Rond je momenten" and of the lowest level of that same
  day (the diary has this rule already: ADR 0010 J5). What stays: activities on calm days are asked about less, so next-day links lean too.
- **"Stress" is a heavy word.** It is the watch's word, and the sentence says so. It is the first one to test with a person.

**After four weeks, counts only:** dots shown, answered with an activity, "niets bijzonders", left alone. Helping looks like: at least a
third get an activity, and fewer than half "niets bijzonders" (my judgement, not a norm). The owner counts for himself; for somebody else we
ask, because an administrator does not see another person's use (ADR 0034 §13). The question that matters more: "Heb je iets gezien wat je nog
niet wist?"

**Test before the look is final:** the first picture on a phone, two or three people, "what do you do?". Watch if they read the sign as
"help".

## 9. Questions for the owner

**Answered 2026-12-27: four times yes, "bouw #339 zo".** The rules, the schema and the contract stand in ADR 0034 §20, which wins over this
page. In the code and the API the word is "question" (`questions`, `energy_question`), not "event".
**Later that day: no dot for a high heart rate** ("Ja, laat het hartslagstipje weg"). In the count it did not come up, because the steps are
rarely known, and the consent text does not name it. So the heart-rate rows in §5 and §7 do not apply; the rest stands.

1. **Een stipje met een vraagteken erin?** Advies: **ja**. [Plaatje](shots/2026-12-27-energie-events-keuze-1-light.png).
   Een leeg stipje is rustiger, maar zegt niet dat er iets gevraagd wordt en lijkt op het open rondje van een oude meting.
2. **Ook een rij onder de grafiek?** Advies: **ja**. [Plaatje](shots/2026-12-27-energie-events-keuze-2-large-light.png).
   Zonder rij mis je het stipje makkelijk en is het lastig te raken. Kost: een rij per stipje die blijft staan tot je antwoordt, of tot de
   volgende dag voorbij is.
3. **Eén antwoord sluit de vraag ook in je dagboek?** Advies: **ja**. [Plaatje](shots/2026-12-27-energie-events-keuze-3-light.png).
   Kost: wat je in Energie antwoordt, weet de coach niet, en je dagboek vraagt er niet meer naar.
4. **Een schakelaar om dit uit te zetten, die aan begint?** Advies: **ja**. [Plaatje](shots/2026-12-27-energie-events-keuze-4-light.png).
   Zonder schakelaar kun je de stipjes alleen kwijt door heel Energie uit te zetten.

## 10. What it touches (for the lead)

- **ADR 0034:** a new section (rules, words, states), §3.3 of the design doc, §10.2 and §10.3 (answers from a dot left out as in section 8),
  §2.3 (the wipe removes shown, answered and put-aside moments; the switch goes back to its start).
- **ADR 0010:** §5 "open" also means not answered in Energie, derived on read, nothing written to the diary. J6 said that finding peaks in
  the curve is impossible; that was before 96 points a day.
- **Consent `energie-2`** names "je energie uit Garmin", not heart rate or stress. My advice: no new round of consent, as Energie shows both
  already and no heart-rate value is stored with an answer. That is your ruling.
- **ADR 0046:** heart rate is read at most 17 days back, so clearing raw data after 90 days is no problem.
- **Contract:** the day gets a list of open moments (id, kind, start, end, before, after); one write for "niets bijzonders" and its undo; a
  logged moment can name the moment it answers; one setting. A server without it: no dots.
- **Order:** the server, count what it finds (section 8), then web and app together.
