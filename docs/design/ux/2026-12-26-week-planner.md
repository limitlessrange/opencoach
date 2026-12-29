# Week planner that comes to you (T4): UX brief

**For building:** the look in [week-planner-look](2026-12-26-week-planner-look.md) and the rules and words in ADR 0051 replace what differs below.

Issue #246, design only, 2026-12-26. Nothing is built. This is a design, not an audit: no evaluators ran and nobody has used it.
The pictures are one HTML mock with the web's own styles at phone width (`mocks/2026-12-26-week-planner.html`), all data
invented. The app is not pictured; it follows the same order and words with its own sheets. The person in the pictures has
Eten and Gewicht off, so with those on the coach note sits lower than shown.

Start with the whole story: [Sunday to Thursday](shots/2026-12-26-week-planner-verhaal-860-light.png).

## 1. The brief

**Direction (owner, 2026-12-17).** Some people want a push, others have a goal and need no written plan. So we ask, it stays off
until a yes, and after a yes the coach brings the plan instead of waiting in a tab.

**Task and person.** "Help me get through my week without having to think about planning." Somebody with a job and one or two
fixed sports nights, who opens the app in the morning for ten seconds and never goes looking for a draft.

**The one first read.** Sunday: what my week looks like, and one button that says yes. Weekdays stay as they are: the day's
verdict comes first, the plan never pushes it down.

**What weighs most, and what it costs**
1. *Come to the person, with a limit.* Every message that comes by itself has a maximum and a way to stop it. Cost: somebody who
   wants to be chased harder does not get that.
2. *One tap, with a way back, instead of "are you sure?".* Cost: moving your own workout no longer passes through a proposal card
   (today's rule R44), so undo has to be reliable.
3. *Saying no costs nothing.* No means: everything stays as it is now, minus the Sunday draft. Cost: a second switch in Functies.

**Acceptance**
1. Who says yes and opens the app on Sunday evening sees next week's days, times and names on Vandaag and has a plan after one tap.
2. Who says no, or nothing, gets no proposal, no question and no notification about a plan, and still has the Week tab, the fixed
   sessions and "Maak een weekplan".
3. Nobody gets more than one question about a missed workout per day and two per week, and never two about the same workout.

## 2. Ruling: one switch or two

**Two. "Weekplan" stays what it is, "Hulp bij plannen" is new and off until a yes.** "Hulp bij plannen" stands directly under
Weekplan in Instellingen › Functies.

Why not one: Weekplan off removes the Week tab, "Gepland" on Vandaag and the fixed sessions, and also takes them away from the coach
(ADR 0033 §3.3). Somebody who only says "I plan myself" would then get a note that no longer knows about basketball tonight.
That is the opposite of what a person with a clear goal wants. See
[keuze 1](shots/2026-12-26-week-planner-keuze-1-1720-light.png).

| Weekplan | Hulp bij plannen | What you get |
|---|---|---|
| on | off (start) | As now, without the Sunday draft: Week tab, fixed sessions, "Maak een weekplan" when you ask for it |
| on | on | Sunday message, buttons under the note, one question after a missed workout, switches in Meldingen |
| off | not shown, the choice is kept | Nothing about a plan |

A yes while Weekplan is off turns Weekplan on, in the same tap and said in the result. No switch ever flips by itself (ADR 0033 I3).

**What changes for people who use it today:** the Sunday draft is now made for everyone with the coach and Weekplan on. That stops
for who has not said yes. They get the question once (b).

## 3. Per moment

### (a) The question in the setup
[Picture](shots/2026-12-26-week-planner-a-setup-860-light.png)

- **Where:** step 2 "Functies", under the switches, before the weight question. No extra step. Only while Weekplan is on there.
- **Sees:** "Kun je hulp of een duwtje gebruiken bij het plannen van je week?" with "Ja, graag" and "Nee, ik plan zelf". Nothing is
  filled in. Below it "Mag later."
- **After yes:** "Op zondag krijg je een voorstel voor je week. Jij beslist of je het neemt."
- **Replaces:** nothing. Notifications are not asked here (ADR 0031 keeps them out of the setup).
- **No answer:** "Verder" works. It counts as not chosen: help is off and (b) follows once.

### (b) The same question, once, for who never chose
[Picture](shots/2026-12-26-week-planner-b-once-1720-light.png)

- **Where:** Vandaag, in the place of the next-step card, under "Hoe voel je je?".
- **When:** the first Friday to Sunday after the update. For who skipped it in the setup: at least 7 days after the setup. Not for
  who turned Weekplan off: that is already an answer. A more urgent card in that place goes first, and then the question waits for
  the next Friday.
- **Sees:** the question, "Op zondag krijg je dan een voorstel voor je week. Jij beslist of je het neemt.", two equal buttons
  "Ja, graag" and "Nee, ik plan zelf", and "Dit vragen we maar één keer."
- **After yes:** "Op zondag rond 18:00 staat je eerste voorstel op Vandaag." with "Nu al een plan ›" and "Toch niet". No device with
  notifications on: one line more, "Meldingen staan uit. Je ziet het als je de app opent." with "Zet aan ›".
- **After no:** "Goed, je plant zelf. Bedenk je je? Het staat bij Instellingen › Functies." with "Wijzig".
- **No answer:** gone after that Sunday, for good. Help stays off. **Limit: one weekend, ever.** It counts only when the card was
  really on the screen; not opened that weekend means the next one.

### (c) Sunday: the week as a message
[Picture](shots/2026-12-26-week-planner-c-sunday-1720-light.png)

- **Where:** Vandaag, Sunday from 18:00, directly under the verdict. On Monday in the place of the next-step card. After Monday it is
  gone from Vandaag; the proposal stays in Week.
- **Sees:** "Van je coach · 18:05", "Je week, 11 – 17 januari", one or two sentences, a row per workout (day, time, name, how hard,
  minutes; fixed ones say "vaste training"), then "Neem dit plan", "Verander iets", "Niet deze week".
- **"Neem dit plan":** the plan counts at once. "Je plan staat. Morgen om 18:00 begin je met hardlopen." with "Je week ›" and
  "Toch niet". "Toch niet" makes it a proposal again.
- **"Verander iets":** opens the proposal in Week. Each workout that is not fixed has "Verplaats naar…" and "Haal weg"; the bar below
  has "Gooi weg" and "Neem dit plan". Today a proposal cannot be changed at all, so this is new.
- **"Niet deze week":** "Deze week geen plan. Volgende zondag komt er weer een voorstel." with "Toch bekijken" and "Nooit meer
  sturen". No questions that week.
- **Replaces:** that evening's coach note, the web's "Je weekvoorstel staat klaar" door and the app's proposal card. One message,
  not three.
- **No answer:** no plan, no reminder, no questions that week. **Limit: one message a week**, and see "ignored" in section 4.

### (d) Today's workout in the daily note
[Picture](shots/2026-12-26-week-planner-d-today-1720-light.png)

- **Where:** in the coach note on Vandaag, where it already stands. The note already mentions the workout; the two buttons under it
  are new: "Verplaats naar…" and "Sla over" (read aloud with the name: "Verplaats kracht naar een andere dag").
- **Why not on the "Gepland" card:** higher up, but it would push "Hoe voel je je?" off the first screen. "Gepland" still opens Week,
  where the same two actions are.
- **"Verplaats naar…":** "Naar welke dag?" with only the days that are allowed. One tap and it is done: "Kracht staat nu op vrijdag
  18:00." with "Zet terug". No day possible: the button is not there.
- **"Sla over":** "Kracht slaan we deze keer over." with "Zet terug". Nobody asks why.
- **Fixed session:** only "Sla over".
- **The coach wants to change something himself** (tired, sore spot): then his proposal card asks, as now, and these two buttons are
  not there. Never two questions about one workout.
- **Replaces:** the extra "Verplaatsen?" card for your own move. A change by the coach keeps its card: nothing the coach thinks up is
  applied without a tap.
- **No answer:** the plan stands. **Limit: none needed**, it asks nothing. The buttons go when the workout starts or is done.

### (e) One question after a missed workout
[Picture](shots/2026-12-26-week-planner-e-missed-1720-light.png)

- **Where:** in the first coach note of the next day, under a line. Fixed words from the word list, not written by the model.
- **Sees:** "Kracht van gisteren staat nog open. Wat wil je ermee?" with "Zet op vrijdag", "Sla over", "Heb ik al gedaan".
- **"Zet op vrijdag":** the first day that is allowed; the button names it. Then "Kracht staat nu op vrijdag 18:00." with "Andere
  dag" and "Zet terug". No day left this week: the button is not there.
- **"Sla over"** and **"Heb ik al gedaan":** one line with "Zet terug".
- **When not:** no successful Garmin read since the workout should have ended (maybe it was done); a fixed session; a "Rustdag"; an
  open sore spot that asks for rest; a workout already moved or skipped.
- **Replaces:** the "how did it feel" question of that note. That one comes in the next note. At most one question per note.
- **No answer:** gone in the evening. Week shows the workout as it does now, "tijd voorbij". **Limits: once per workout, one per day,
  two per week. Two without an answer in a row: no more that week.** Several missed on one day: only the last one is asked.
- **Tone:** no "gemist", no "helaas", no count of what you missed.

### (f) The switches in Meldingen
[Picture](shots/2026-12-26-week-planner-f-meldingen-860-light.png)

- **Where:** Instellingen › Meldingen, an own block "Hulp bij plannen" above "Soorten". Only while the help is on.

| Switch | Line below it | After a yes | On the lock screen |
|---|---|---|---|
| Weekvoorstel | Zondag rond 18:00, als er iets te kiezen valt. | on | "Je weekvoorstel staat klaar" / "Bekijk het en kies." |
| Training van vandaag | 's Ochtends, op dagen met een training op je plan. | off | "Training vandaag" / "Vanavond om 18:00." |
| Gemiste training | De ochtend erna, met één vraag. Hooguit twee keer per week. | off | "Eén vraag over je plan" / "Eén tik is genoeg." |

- Below: "Hooguit één melding per dag over je plan. Op Vandaag staat het altijd, ook zonder melding."
- The lock screen never names the sport, a sore spot or that something was missed. Quiet hours and the daily maximum of ADR 0031 stay.
- **"Je week" stays a separate thing.** That existing notification (Sunday 19:00, off by default) looks back on last week and says
  nothing about the proposal. With both on, one message goes out on Sunday, not two.
- **Replaces:** nothing; today nothing announces the proposal by notification. **No answer:** nothing is sent again.

### (g) Turning it off again
- **Where:** Instellingen › Functies › "Hulp bij plannen" ("Uit: geen voorstel op zondag en geen vragen over je plan."), and "Nooit
  meer sturen" right after "Niet deze week". The row is in [keuze 1](shots/2026-12-26-week-planner-keuze-1-1720-light.png), right.
- **What happens:** message, questions, buttons under the note and the block in Meldingen go. The plan you already took, the Week tab
  and the fixed sessions stay. The notification switches keep their value for when you turn it on again.
- **After "Nooit meer sturen":** "Hulp bij plannen staat uit." with "Zet terug".

## 4. States

| State | What the person gets |
|---|---|
| Coach off, no consent or no model | The proposal comes from fixed rules. Title "Weekvoorstel", not "Van je coach", and "Gemaakt zonder coach, want die staat uit." ("…want die is er nu niet." when the model fails). No note, so (d) sits in Week and (e) is a card of its own in the place of the next-step card. Depends on question 4 |
| No Garmin | Same message. Nothing ticks itself off, so "Heb ik al gedaan" matters most here; (e) then asks after every workout without a tick, within the same limits |
| Empty week (nothing to build on) | No invented plan: "Ik weet nog niet wanneer je traint. Kies je vaste dagen, dan maak ik een voorstel." with "Kies dagen ›". At most two Sundays, no notification. Without a coach: "We weten nog niet…" |
| Full week (no room left) | "Je week is al vol: vier vaste trainingen. Ik zet er niets bij." with "Je week ›". No choice, no black button, no notification |
| Only fixed sessions | Same as full, when nothing fits; else the proposal shows what is added. In the week only "Sla over", and no question after a missed one |
| Sore spot open | The existing guardrails make it easier or leave it out, and the message says "Rustiger gemaakt voor een plek in je lichaam." No question after a missed workout while the spot asks for rest |
| The proposal could not be made | Nothing on Sunday evening; the next try is Monday morning. After that the week goes by without a message |
| App not opened on Sunday | On Monday it still stands there, with only the days that are left |
| Ignored three Sundays in a row (no tap at all) | On the fourth Sunday, instead of a proposal: "Ik stuur even geen weekvoorstel meer." with "Weer sturen". That line is there one evening, without a notification. Functies shows "Op pauze: drie voorstellen niet bekeken." The switch does not flip itself. "Niet deze week" is an answer and starts the count again |

These states are words, not pictures, except coach off ([keuze 4](shots/2026-12-26-week-planner-keuze-4-1720-light.png)).

## 5. Questions for the owner

**Answered 2026-12-26, all as advised: two switches; the Sunday message on Vandaag; only the Sunday notification on after a yes; help
also without the coach.** Steps 1 and 2 of section 7 are to be built; 3 to 5 after a look at how many proposals are taken.

1. **Eén schakelaar of twee?** Advies: **twee**. [Plaatje](shots/2026-12-26-week-planner-keuze-1-1720-light.png).
   Eén kost: wie nee zegt, raakt ook de tab Week kwijt, en de coach weet niet meer dat je vanavond basketbal hebt.
2. **Bericht van zondag op Vandaag of in Coach?** Advies: **Vandaag**. [Plaatje](shots/2026-12-26-week-planner-keuze-2-1720-light.png).
   Coach kost: je moet eerst naar een andere tab, en zonder coach is er geen bericht.
3. **Meldingen na je ja: zondag of alle?** Advies: **zondag**. [Plaatje](shots/2026-12-26-week-planner-keuze-3-1720-light.png).
   Alle kost: zes meldingen in de week van het plaatje in plaats van één. Waarschijnlijk zetten mensen dan eerder alles uit.
4. **Ook hulp als de coach uit staat?** Advies: **ja**. [Plaatje](shots/2026-12-26-week-planner-keuze-4-1720-light.png).
   Nee kost: wie een duwtje wil, moet eerst gegevens naar de coach laten sturen.

## 6. What it touches (for the lead)

**ADRs**
- 0021: §3.4 the Sunday job depends on the help switch, not on the coach; §4.2 and R44 an own move applies at once with undo, a
  workout whose time has passed can still be moved, a proposal can be edited before it is taken.
- 0027: buttons under the note, the missed question and its limits, which question goes first (N6/N8), the Sunday message instead of
  the evening note.
- 0031: three new types, their priority and lock-screen words, one a day about the plan, merging with T5 on Sunday.
- 0033: §2 the question in step 2; §3 the second switch, its default, what it hides, its tie to Weekplan.
- `docs/design/v5/system.md` §13.1: the place on Vandaag on Sunday. Glossary: "Hulp bij plannen", "weekvoorstel".

**Contract**
- Functions: help on or off, chosen or not, paused; the once-question and its answer.
- Week: move or remove an item in a proposal; "not this week"; undo of taking a plan; direct move, skip and their undo.
- Today: the Sunday message, today's movable workout with its allowed days, the open missed question.
- Notifications: three types more, and hidden while the help is off.

**Schema** (new migration per step)
- Help switch, when chosen, when the once-question was shown.
- Three notification switches.
- Per workout: missed question asked and answered. Per proposal: the answer, so that "three ignored in a row" can be derived.

## 7. Build order

Each step is useful alone.
1. **The question and the switch:** (a), (b) and (g). The Sunday draft is made only after a yes and shows where it shows now. Useful:
   who wants nothing gets nothing.
2. **The Sunday message on Vandaag,** with "Neem dit plan", "Niet deze week", undo, the version without a coach and the pause after
   three. "Verander iets" waits for step 3; until then that button is "Bekijk in Week". Useful: this is the push itself.
3. **Changing things in Week:** edit a proposal, move at once with "Zet terug". Useful for everyone with a plan.
4. **The note:** the two buttons and the missed question.
5. **The three notifications** and their block. Last on purpose: a notification has to open something that works.

After step 2, look at how many proposals are taken before building 4 and 5. If few are taken, the plan itself is the
problem and more messages will not solve it.

**Not in this design:** adjusting fixed sessions on a tired day without a plan you took. That is the owner's "later, if missed".

## 8. What only people can tell

- Whether three buttons on Sunday are clear without explanation, and whether "Niet deze week" feels free of guilt. Test: five people,
  the Sunday picture on a phone, "what do you do?".
- Whether "staat nog open" the morning after reads as help or as nagging. Two weeks of use with two or three people who said yes.
- The limits (two a week, three Sundays) are a judgement, not measured.
