# The short check of Lichaam, Gevoel and Hoofd, and an evening reminder (issue #245)

- **The short check was taken back on 2026-12-28 (owner), the reminder stays.** The nine sentences and their weekly turns follow a method, and this page never said
  that three sentences leave it. So do not use this page as a reason to shorten the list. Everything below about three sentences, and the pictures of it, is
  history; what holds is ADR 0035 §1 to §6 and §11.17.
- Status: **approved by the owner 2026-12-27 (20:51), short check and reminder both; built the same night**. The rules, the REST and the words as built
  stand in ADR 0035 §11 and §7.10 (there the time in the words is `{time}`) and ADR 0031 §14; this page keeps the why, the look and the pictures.
- Design started 2026-12-27 20:13, shown 20:35. Order: this first, then #353 (`2026-12-27-scores-and-watch.md`, approved 2026-12-27).
- Pictures: `mocks/2026-12-27-short-check.html`, `shots/2026-12-27-short-check-*.png`. Made-up person and data.
- Out of scope: the other half of #245 ("a moment that names the part it charges"). It stays in the issue.

## 1. What we know

**A count** (2026-12-27 20:22, one read-only query, the owner's yes to exactly this count; the numbers are not in this repo). Every answer is stored at its tap, so a
check that was left halfway would show. **The hard part is starting, not finishing.** The count cannot say why: forgetting it, or knowing that ten questions
follow.

**Nothing brings anybody to the check.** The home screen does not name it, there is no reminder, and the card stands on Energie only (it
moves up from 16:00).

**What one sentence per part costs** (simulation, made-up data; a strong link, 26 weeks, the test of #353; share of runs that find it):

| Days filled in per week | Three sentences per part (now) | One sentence per part |
|---|---|---|
| 3 | 13% | 6% |
| 4 | 36% | 21% |
| 5 | 52% | 33% |
| 6 | 61% | 44% |

- With sentences that follow the real state less well (0.65 instead of 0.8) it is 49% against 24% at 6 days.
- So one sentence on 6 days finds about as much as three on 4 to 5 days. **Shorter pays only when it brings one and a half to two extra days a week.**
- Pages with a false link do not grow: 0.7 to 1.4% with one sentence, 1.0 to 2.2% with three (the four values of #353 alone).
- These figures replace the 74% at 6 days in the #353 design: that run took the score as an exact picture of the real state.

## 2. The choices

| # | Choice | Recommendation | Why, and what else was weighed |
|---|---|---|---|
| 1 | How many | **Three sentences and the over-limit question, every day.** The three fixed ones: BODY_STRENGTH, FEELING_CALM, MIND_CLEAR | They are answered every day already, so old and new days can be compared. *Not:* short on heavy days only (heavy days would then be measured in another way than good ones, which makes false links); *not:* three with "more questions" behind it (days with one and with three answers mixed, the same fault) |
| 2 | The number | **One answer gives the number:** 0, 25, 50, 75 or 100 | The rows, the bars and the words of the links page stay. A part without an answer says "Niet ingevuld" |
| 3 | Old days | **Links read the fixed sentence on all days,** also on days with nine answers | One measure, no jump in the middle of the 26 weeks. No answer is deleted; the 18 other sentences stay in the code as "not asked any more" |
| 4 | Begin | **"Beginnen" stays a button** | *Not:* the first sentence with its five answers in the card. It saves one tap, and makes the card about 300 points higher on a page that has the energy line under it |
| 5 | Starting | **An evening reminder, only for who says yes** | This is what the count points at. Around 20:00, only when nothing is filled in that day, never in quiet hours, inside the most pushes a day that somebody set. The card asks once |
| 6 | Words of the reminder | **"Hoe was je dag?" · "Drie korte zinnen staan klaar."** | No part, no answer, no number on a lock screen |

The reminder is a separate choice for the owner: on 2026-12-07 he put "a push for the check" off ("later, not now").

## 3. What a person sees

1. **Not started.** The card as it is, with the new first line and "Beginnen".
2. **The check.** The screens as they are: "Vraag 1 van 4", squares 3 · 1, one sentence, five answers, one tap saves and moves on. Question 4
   is "Ging je vandaag over je grens?".
3. **Done.** Three rows with bar and number, "Over je grens", "Aanpassen".
4. **The question about the reminder** stands under the rows (or under "Beginnen" when nothing is filled in), after a hairline, until it is
   answered: "Ja, graag" / "Nee". After "Ja" the same place says what happens; after "Nee" it is gone. Both can be changed at Meldingen.
   When this device gets no notifications yet, "Ja, graag" opens Meldingen, where that switch stands first. Not shown on Gisteren.
   It is the last thing in the card, under "Wat is dit?": plain text and two text verbs, no box (designer), so nothing above it moves when it
   goes. The line after "Ja" is a link to Meldingen and stays until the page is left. A failed save: "Niet opgeslagen." and "Opnieuw". Focus
   goes to that line after "Ja", to the card's heading after "Nee". In the app "Beginnen" gets the web's heavy outline in the same change.
5. **The reminder** opens Energie with the check open at the first sentence. Filled in meanwhile: it opens the day.
6. **Halfway, a failed save, midnight passed, Gisteren, an old day with "Moeheid"**: unchanged, with "van 4" where "van 10" stood.
7. **An app that is not updated** gets three sentences and "van 4" from the server; only the line "Negen korte zinnen" is wrong until the update.

## 4. Words (clients copy verbatim)

| key | NL | EN |
|---|---|---|
| battery.card.intro | Drie korte zinnen en één vraag. Kies bij elke zin hoe goed hij klopt. | Three short sentences and one question. For each sentence, choose how well it fits. |
| battery.card.introYesterday | Drie korte zinnen over gisteren en één vraag. | Three short sentences about yesterday and one question. |
| battery.explain.3 | Je krijgt elke dag dezelfde drie zinnen. Zo kun je je dagen vergelijken. | You get the same three sentences every day. That way you can compare your days. |
| battery.score.none | Niet ingevuld | Not filled in |
| battery.score.noneAlt | {part}: niet ingevuld | {part}: not filled in |
| battery.remind.ask | Wil je 's avonds een herinnering? | Would you like a reminder in the evening? |
| battery.remind.sub | Rond 20:00, alleen als je die dag nog niets hebt ingevuld. | Around 20:00, only when you have not filled in anything that day. |
| battery.remind.yes | Ja, graag | Yes, please |
| battery.remind.no | Nee | No |
| battery.remind.on | Heb je om 20:00 nog niets ingevuld, dan krijg je een herinnering. Uitzetten kan bij Meldingen. | If you have not filled in anything by 20:00, you get a reminder. You can turn it off under Notifications. |
| push.dayCheck.title | Hoe was je dag? | How was your day? |
| push.dayCheck.body | Drie korte zinnen staan klaar. | Three short sentences are ready. |
| notify.type.dayCheck | Vragen over je dag | Questions about your day |
| notify.type.dayCheck.sub | Rond 20:00, als je die dag nog niets hebt ingevuld. | Around 20:00, when you have not filled in anything that day. |

## 5. What gets built

- **Short check, server:** rule version 2 of `BatteryRotation.itemsFor` with an effective date (rule 1 stays for the days before it), the total
  from the list, `BatteryScore` for one answer, the links on the fixed sentence for all dates. No migration, no change of the REST shape.
- **Short check, web and app:** words, and the tests and pictures that name nine or ten. The screens follow the server's list already.
- **Reminder, server:** push type T7, last in line; one new nullable column (not asked / yes / no) in a new migration; the switch in
  `/api/notifications/settings`; nothing about an answer in the push, the ledger or a log line. Quiet hours that start before 21:00: one hour
  before they start.
- **Reminder, web and app:** the question in the card, the switch at Meldingen, the way from the push into the check.

| | Estimate, yes to main | Tokens | Cost to run |
|---|---|---|---|
| Short check alone | about 2 hours | 40 to 60 $eq | none |
| Short check and reminder | about 4.5 hours (270 minutes, the target of retro 079) | 100 to 140 $eq | none: the push route is there |
| Reminder alone, ten questions stay | about 3.5 hours | 80 to 110 $eq | none |

Estimates by comparison, not measured: #336 took 71 minutes and 35 $eq before its full check, #339 412 minutes and about 172 $eq.

## 6. How we know it works

The same two counts again, four weeks after it is on the server and only after the owner's yes: days filled in per person per week.
#353 can say something from 4 days a week. Below that the length was not the hurdle, and neither was forgetting.
