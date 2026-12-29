# Energie links your answers to what the watch measured: design

Issue #353, 2026-12-27. **Approved by the owner 2026-12-27, built 2026-12-28 after #245 (`2026-12-27-short-check.md`), the owner's order. The rules and words as built: ADR 0034 §21 and §12.14.** Nobody has used it. The pictures are one HTML mock with the
web's own styles ([mock](mocks/2026-12-27-scores-and-watch.html)); the app is a drawing. All data is invented.

Pictures: [the three states](shots/2026-12-27-scores-and-watch-verhaal-light.png), [the app](shots/2026-12-27-scores-and-watch-app-light.png),
[seen less often](shots/2026-12-27-scores-and-watch-anders-light.png), [wide](shots/2026-12-27-scores-and-watch-1440-dark.png),
[large text](shots/2026-12-27-scores-and-watch-large-390-light.png).

## 1. What it is
A new part on "Wat je ziet in je gegevens": **"Je horloge en wat jij invulde"**, directly under "Wat vaak samen voorkomt". One plain sentence per
link: "Na een korte nacht vulde je bij Hoofd meestal lager in." The other parts keep their order and words.

## 2. Choices, with the recommendation
1. **Four measured values, twelve pairs.** Length of the night, energy at waking, average stress of the day, lowest energy of the day; each against
   Lichaam, Gevoel and Hoofd. **HRV and resting heart rate are left out:** Garmin's energy at waking already leans on the night, their sentence would
   be jargon, and they raise the false pages (section 4). Sleep is its length, not Garmin's sleep score, which is a judgement of Garmin's own.
2. **The same day only.** The night before and the day itself, against the answers of that day. The day after as well doubles the pairs.
3. **Low days against high days.** A value is low or high at half a spread (0.5 SD) from the person's own mean of the 14 days before and after
   it; the days in between do not count. The answer is compared with the same weeks. This finds a link sooner than "low against all the rest" and still
   gives one plain sentence.
4. **A day is compared with the same weekday.** From every answer the average of that weekday is taken off. Without this a normal weekend makes links.
   It is the same trap as #343, and probably the way to solve that one.
5. **At most one card per value,** with the part where the difference is largest.
6. **From 30 days** with both an answer and a measurement. Until then the page counts.
7. **Medicine that changes the heart rate:** stress is left out too, because the watch derives it from the heartbeat (as ADR 0034 §20.2 does). The
   two energy values stay, as everywhere in Energie.
8. **Consent `energie-2` stays.** Nothing new is stored and nothing leaves the server: the comparison is made when the page is opened. The page already
   compares answers with naps, stress and workouts from the watch, and the Energie screen already shows sleep and stress. A new version would stop
   Energie for everybody until they agree again.

## 3. What the page says
| State | What a person sees |
|---|---|
| Never filled in | What this will show, and how it starts. No "0 van 30" |
| 1 to 29 days | "12 van 30", one small square per day, "Vanaf 30 dagen kunnen we vergelijken. Een dag overslaan mag." |
| 30 days, no link | One line with what was compared, and "Dat kan maanden duren, en soms is er geen." |
| A link | A card per link; the other values in one line; what short, long, little and much mean |
| The unexpected way | The same sentence with "hoger" |
| Medicine | "Stress telt hier niet mee. Je gebruikt een middel dat je hartslag verandert." |
| No Garmin | The part is not there |

The count is that of the value with the most days. "Nog geen duidelijke samenhang" names only values that have 30 days themselves.

## 4. Chance, run again with made-up data
Bar: §19.1 unchanged (stretches of days are the proofs), but at 0.1% for these pairs instead of 0.2%. 6,000 pages per line, 26 weeks, filled in on
6 of 7 days, a third each with little, much and very much coherence between days (lag-1 0.2, 0.7, 0.95).

| No link at all | Pages with at least one false link |
|---|---|
| Activities only (12 items) | 5% |
| **With the four values** | **9%** (4% in the new part alone) |
| With six values (HRV and resting heart rate too) | 11% |
| Four values, weekend differs, **not** corrected for the weekday | 60% (new part alone) |
| Four values, weekend differs, corrected | 1% (new part alone) |

Per value 1.2% is false; the gate of §19.7 allows 3% of the items.

| A link that is really there | after 12 weeks | 16 weeks | 26 weeks |
|---|---|---|---|
| Strong (correlation 0.5), 6 of 7 days | 21% | 43% | 75% |
| Middle (0.4), 6 of 7 days | 9% | 22% | 51% |
| Weak (0.3), 6 of 7 days | 3% | 8% | 24% |
| Strong, 4 of 7 days | 6% | 18% | 54% |

Tried and rejected: §19's own "usual" for the answer (the 7 days before) finds a strong link in 59% instead of 75%, and nearly nothing for somebody who
fills in 4 days a week; one proof per week finds more but gives 10% to 17% false pages.

## 5. Honest: where this can mislead
- **Often there will be nothing,** also after months. The page has to be calm about that.
- **People see their numbers before they answer.** Somebody who reads "slecht geslapen" may fill in lower. No arithmetic removes that.
- One of the nine changing statements of Lichaam is "Ik werd vanochtend uitgerust wakker" (every third day). A link of sleep with Lichaam leans on it a little.
- A bad period (illness) makes both low. The words stay "samenhang".
- "Meestal" is a difference between averages, as on the cards that exist.
- Seen in the mock at 320 wide with large text: "Boodschappen" runs under the squares of the existing list. To be checked in the real page.

## 6. Words
No cause, no medical word. They go into ADR 0034 §12 with the build. `{part}` = `battery.name.*`; `{names}` = `energy.measured.name.*` with commas and
"en" / "and". **LOWER and HIGHER are about the answer on the days the sentence names:** the high days for stress, the low days for the other three.

| key | NL | EN |
|---|---|---|
| energy.measured.title | Je horloge en wat jij invulde | Your watch and what you filled in |
| energy.measured.intro | Hier zie je later of je antwoorden samenhangen met je slaap, energie en stress. | Later you will see here if your answers go together with your sleep, energy and stress. |
| energy.measured.intro.noStress | Hier zie je later of je antwoorden samenhangen met je slaap en energie. | Later you will see here if your answers go together with your sleep and energy. |
| energy.measured.zero | Dit begint als je Lichaam, Gevoel of Hoofd invult en je horloge draagt. | This starts when you fill in Body, Feeling or Mind and wear your watch. |
| energy.measured.days | Dagen met antwoord en meting | Days with answer and reading |
| energy.measured.days.count | {n} van 30 | {n} of 30 |
| energy.measured.days.spoken | Dagen met antwoord en meting: {n} van 30. | Days with answer and reading: {n} of 30. |
| energy.measured.wait | Vanaf 30 dagen kunnen we vergelijken. Een dag overslaan mag. | From 30 days on we can compare. Skipping a day is fine. |
| energy.measured.none | Nog geen duidelijke samenhang: {names}. | No clear link yet: {names}. |
| energy.measured.none.long | Dat kan maanden duren, en soms is er geen. | That can take months, and sometimes there is none. |
| energy.measured.usual | Weinig of veel, kort of lang: dat is vergeleken met je eigen weken. De dagen ertussenin tellen niet mee. | Little or much, short or long: that is compared with your own weeks. The days in between don't count. |
| energy.measured.excluded | Stress telt hier niet mee. Je gebruikt een middel dat je hartslag verandert. | Stress doesn't count here. You use something that changes your heart rate. |
| energy.measured.label.SLEEP | Slaap | Sleep |
| energy.measured.label.WAKE | Energie bij opstaan | Energy at waking |
| energy.measured.label.STRESS | Stress | Stress |
| energy.measured.label.LOWEST | Laagste energie van de dag | Lowest energy of the day |
| energy.measured.name.SLEEP | slaap | sleep |
| energy.measured.name.WAKE | energie bij opstaan | energy at waking |
| energy.measured.name.STRESS | stress | stress |
| energy.measured.name.LOWEST | laagste energie | lowest energy |
| energy.measured.SLEEP.LOWER | Na een korte nacht vulde je bij {part} meestal lager in. | After a short night you usually gave {part} a lower score. |
| energy.measured.SLEEP.HIGHER | Na een korte nacht vulde je bij {part} meestal hoger in. | After a short night you usually gave {part} a higher score. |
| energy.measured.WAKE.LOWER | Op dagen met weinig energie bij opstaan vulde je bij {part} meestal lager in. | On days with little energy at waking you usually gave {part} a lower score. |
| energy.measured.WAKE.HIGHER | Op dagen met weinig energie bij opstaan vulde je bij {part} meestal hoger in. | On days with little energy at waking you usually gave {part} a higher score. |
| energy.measured.STRESS.LOWER | Op dagen dat je horloge veel stress mat, vulde je bij {part} meestal lager in. | On days your watch measured high stress, you usually gave {part} a lower score. |
| energy.measured.STRESS.HIGHER | Op dagen dat je horloge veel stress mat, vulde je bij {part} meestal hoger in. | On days your watch measured high stress, you usually gave {part} a higher score. |
| energy.measured.LOWEST.LOWER | Op dagen dat je energie ver zakte, vulde je bij {part} meestal lager in. | On days your energy dropped far, you usually gave {part} a lower score. |
| energy.measured.LOWEST.HIGHER | Op dagen dat je energie ver zakte, vulde je bij {part} meestal hoger in. | On days your energy dropped far, you usually gave {part} a higher score. |
| energy.measured.count.SLEEP | Vergeleken: {low} korte en {high} lange nachten. | Compared: {low} short and {high} long nights. |
| energy.measured.count.WAKE | Vergeleken: {low} dagen met weinig, {high} met veel. | Compared: {low} days with little, {high} with much. |
| energy.measured.count.STRESS | Vergeleken: {high} dagen met veel, {low} met weinig. | Compared: {high} days with high stress, {low} with low. |
| energy.measured.count.LOWEST | Vergeleken: {low} dagen ver gezakt, {high} minder ver. | Compared: {low} days dropped far, {high} less far. |

**VoiceOver.** A card is one stop: label, sentence, count. The squares are silent, `days.spoken` says the number. The heading is a heading.

## 7. Building it
- **Server:** one new list in `GET /api/energy/patterns`. No table, no migration, no new route, no Garmin call, nothing written. An older app ignores
  the list. The gates of §19.7 run again with the twelve pairs in them, plus one for the weekday.
- **Web and app:** the new part, beside each other. No taps, so no table of saving states.
- **Before it:** a count on the owner's server, numbers only, after a separate yes: are there enough days with an answer and a measurement.
- **Privacy:** nothing to the coach, a model, a log or a push; the new classes are redacted in `toString`.
- **Time and cost, estimated** from #336 (the same page, server, web and app: 71 minutes and 35 $eq before its full check): about 150 minutes from
  the yes to main, 210 with setbacks; 50 to 70 $eq.

Design made 2026-12-27, 18:37 to 18:52. The owner's yes on it: picked up at 19:09.

## 8. The count, before any code (2026-12-27 19:15, the owner's separate yes, numbers only)
There are not enough filled-in days to compare yet. In made-up data a strong link is found after 26 weeks in 0% (1 of 7 days) and
0.1% (2 of 7 days) of the cases, against 22% at 3, 54% at 4 and 74% at 6 of 7 days. Who fills in one or two days a week would only ever see the count. **The owner chose
to design the short check (#245) first.** Waiting loses nothing: the links are worked out from whatever was filled in.

**Correction, 20:25.** The figures above and the table of real links in section 4 are too high: that run took an answer as an exact picture of how
somebody was. With sentences that each follow it only partly (0.8) it is 13% at 3, 36% at 4 and 61% at 6 of 7 days, and lower again with one sentence
per part (`2026-12-27-short-check.md` section 1). The false pages do not grow. The gates of §19.7 run with the answers as they are then.
