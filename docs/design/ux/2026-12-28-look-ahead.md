# Energie looks ahead: when will I be under my limit

Issue #340, 2026-12-28. **Approved by the owner 2026-12-28, after the count of section 8, and built the same day.** Only the hours that were counted: from 08:00 to 22:00. The rules and words as built: ADR 0034 §22 and §12.15. All people and data in the pictures are made up.

Pictures: [the three moments](shots/2026-12-28-look-ahead-verhaal-light.png), [without the sentence, and "Wat is dit?"](shots/2026-12-28-look-ahead-stil-light.png),
[behind "Vanochtend"](shots/2026-12-28-look-ahead-vanochtend-light.png), [large text](shots/2026-12-28-look-ahead-large-390-light.png),
[wide](shots/2026-12-28-look-ahead-1440-dark.png). One HTML [mock](mocks/2026-12-28-look-ahead.html) with the web's own styles; why it looks like this: section 7.

## 1. What it is
One sentence with the number on Energie, today only: "Als je dag gaat zoals gewoonlijk, kom je rond 16:30 onder jouw grens."
It says what to expect from the person's own days. It never says what to do, and there is no push.

**Task and person.** "Tell me in time that my energy runs out." Somebody with little energy who opens Energie a few times a day.

## 2. How the time is found
1. Take the last reading, for example 41 at 13:10, and the 28 days before today.
2. For each of those days: how did the energy go on from 13:10? Lay that change on the 41. That gives, per day, the time at which 41 would have
   reached the limit, or never.
3. The time in the middle of those is the one that is said, rounded to half an hour.

It is said only when all of this holds, and otherwise **nothing** is shown, not even that nothing is known:
- the reading is at most 60 minutes old and above the limit;
- at least 14 of the 28 days can be used (a reading near that time, and at least one every 2 hours until 20:00);
- the middle half of the times lies within 2 hours. A day that never gets there counts as "never", so at least 3 in 4 days have to get there;
- the time is at most 4 hours away and not after 22:00.

Less than an hour away it says "binnen een uur" and no time. Under the limit the sentence that exists takes over: "Onder jouw grens van 25."

"Less than an hour" and "at most 4 hours" count from now, not from the reading. When the time found has just passed and the last reading is still above the
limit, it says "binnen een uur" until a newer reading decides.

## 3. How often it is right, with made-up people
Four kinds of life, 1,500 people each, limit 20, 25 or 30, 14 days each, looked at every quarter hour until the limit was reached. Right = within an hour of the time that was
said; for "binnen een uur" within an hour and a half. The reading is up to 45 minutes old, as in real use.

| Kind of days | Days with the sentence | Right | Sooner than said | Later | Not that day | Days under the limit with ≥ 1 hour notice |
|---|---|---|---|---|---|---|
| Very regular | 62% | 76% | 9% | 13% | 1% | 71% |
| In between | 62% | 75% | 9% | 16% | 0% | 56% |
| Weekend differs | 66% | 76% | 9% | 15% | 1% | 63% |
| Irregular | 53% | 73% | 9% | 17% | 0% | 43% |

**The first sentence of a day is right less often: 62 to 66%.** On 16 to 40% of the days that go under the limit there is no notice at all.

The runs below had a fresh reading every time, so they come out a little higher than the table above (right: 78 to 80%). It gets better as the time comes
closer (the person "in between", looked at every hour):

| How far ahead | Right |
|---|---|
| less than 1 hour | 96% |
| 1 to 2 hours | 89% |
| 2 to 4 hours | 64% |
| more than 4 hours (so not shown) | 40% |

What was tried and left out:
- **The usual time of the other days, whatever today does:** right in 3 of 10 cases.
- **Going on at today's own pace:** speaks more often (86 to 90% of days), right in half of the cases.
- **A middle half of 3 hours instead of 2:** more notice (62 becomes 75%), but the first sentence is right in only half of the cases.
- **Looking further than 4 hours:** mostly a guess, see the table.

The made-up days follow my own assumptions about how energy falls. Only a count on real days says whether this holds (section 6).

## 4. Honest: where this can mislead
- **It does not know what somebody plans.** A visit at 15:00 is not in it. That is step 5 (#341).
- **Silence can be read as "I am fine today".** It only means that the days differ too much, or that it is further than 4 hours away. A sentence
  "vandaag blijf je erboven" is left out on purpose: when that is wrong, somebody does too much.
- **Somebody who takes a rest because of it makes the sentence wrong.** That is what it is for, but it means that after the start nobody can count any more how often it is right.
- It can go away and come back: on 4 in 10 days with the sentence. The time moves by an hour or more in 3% of the quarter hours.

## 5. Words
No cause, no advice, no medical word.

| key | NL | EN |
|---|---|---|
| energy.ahead.at | Als je dag gaat zoals gewoonlijk, kom je rond {time} onder jouw grens. | If your day goes as usual, you'll drop below your limit around {time}. |
| energy.ahead.soon | Als je dag gaat zoals gewoonlijk, kom je binnen een uur onder jouw grens. | If your day goes as usual, you'll drop below your limit within an hour. |
| energy.explain.ahead | Wanneer je onder jouw grens komt, is een verwachting uit je eigen laatste 4 weken. Meestal klopt het op een uur na, soms niet. De app weet niet wat je vandaag nog gaat doen. | When you'll drop below your limit is an expectation from your own last 4 weeks. It's usually right to within an hour, sometimes it isn't. The app doesn't know what you'll still do today. |

- **"Als" first, the time after it.** With the time first somebody who reads half a line reads a fact.
- **"kom je", not "zit je":** the time is the moment of passing the limit. It says nothing about how long.
- **"zoals gewoonlijk"** is what the numbers lower on the page already say.
- **The explanation names no "time under your number":** the time next to the number is that of the reading, and "binnen een uur" has no time. "Meestal" holds
  only when the count on real days (section 6) reaches its bar.

## 6. Building it
- **First a count on the owner's server,** numbers only, after a separate yes: over the past weeks, on how many days would the sentence have been there and
  how often was it right. This is the only moment that can be counted cleanly (section 4). **Bar, set before the count: at least 7 in 10 right. Below that it is not built like this.**
- **Server:** `GET /api/energy/day` gains one field, `lookAhead` (`{ "at": "16:30" }`, `{ "at": null }` for within the hour, or null). No table, no
  migration, no Garmin call, nothing written, nothing to the coach, a model or a log. The 28 days are already read for the usual band.
- **Tests to hold it:** a higher reading never gives an earlier time; nothing is said outside the rules of section 2; the made-up people of section 3 as a gate;
  the explanation line is there only with the sentence; an open "Vanochtend" sheet does not change.
- **Consent `energie-2` stays:** nothing new is stored and nothing leaves the server.
- **Web and app:** one sentence, no taps.

## 7. The look
**a. Place: the last sentence under the number, in ordinary text.** Order: the number, what is usual around this time, the new sentence, the row "Vanochtend",
"Wat is dit?".
- **Now first, then later.** The other way round "rond deze tijd" would stand right behind "rond 16:30" and seem to be about that.
- **Not bold, no colour, no icon, no box, also not the time.** Bold stays for what is so now: "Onder jouw grens van 25." A bold time would be a second
  number beside the first one.
- **Nothing on the page has to go.** The new sentence and "Onder jouw grens van 25." are never there together, so there are never more than two sentences
  and one row, as there are today. It costs one line more; with "Grote letters" on it takes three lines and the number stays the first read.
  One exception: when the row has nothing to tell yet ("Je ochtend komt zodra je slaap binnen is.", "Na 14 nachten ..."), it waits while the new sentence is there.
- A little more air above it (8 instead of 4), so now and later are two things. "rond 16:30" never breaks over two lines.
- It is not read out by itself when it appears or changes, as with the number.

**b. The chart shows nothing of it.** A line or a mark in the empty part of the day looks like a measurement, and a point at 16:30 says it more
exactly than it is known. The line of the limit already runs on to the evening: whoever looks sees how far away it is.

**c. Behind "Vanochtend" the line about the day stays away while the new sentence is on the page.** That holds for both forms: "Op zulke ochtenden zakte
je energie meestal tot rond 20, rond 16:00." gives another time, and "Nog te weinig ochtenden zoals deze om iets over de dag te zeggen." says that nothing can
be said while the page just did. The rest stays, and "Vergeleken met je eigen laatste 4 weken." then stands right under the rows it is about. When
the new sentence is not there, everything is as it is today. An open sheet does not change while somebody reads it.

**d. The explanation** (section 5) is the last piece about the number under "Wat is dit?", before the one about the dots, and only when the new sentence is
on the page.

**The app** gets the same sentence in the same place and the same rule for the sheet. Nothing that matters differs, so there is no picture of it.

## 8. The count, before any code (2026-12-28 15:50, the owner's separate yes, numbers only)
The rule of section 2 over the last 8 weeks of everybody with Energie on and a current consent, every quarter hour from 08:00 to 21:45.
Checked first on made-up data against a second calculation: every number the same. It ran in the database, read only; only counts came out, and those are not in
this repo.

**The bar of section 6 (7 in 10) is reached,** also with a reading of 30 minutes old, and the further ahead the less often right. But it was a small group with few days: this does not
show that it holds for everybody.

**The first sentence of a day is right about half of the time,** less than with the made-up people (62 to 66%). It is the one from furthest away. When it is
wrong it is mostly too early: the limit comes later than said.

Nothing in the rule was changed after the count: with so few days that would only fit the rule to those days.
