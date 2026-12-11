# Shape: three batteries in Energie (Lichaam, Gevoel, Hoofd)

Status: shaping. The owner reviews the questions with an Energie tester before an ADR (0035) and batches are written.

## Wish (owner, 2026-12-07)
The owner asked to add the "three batteries" idea from the book Mindboxing, which people who use Energie may already
work with. The book's own app asks daily questions and gives a score per battery; the owner asked for better questions.

## Owner decisions (2026-12-07)
- Names: **Lichaam, Gevoel, Hoofd** (EN Body, Feeling, Mind).
- The daily "Hoe moe voel je je?" 1-5 check (ADR 0034 §5) is replaced by better questions: 2 own statements per
  battery, 5-point answer, a score 0-100 per battery.
- The owner sees the exact questions first and walks them through with an Energie tester; only then ADR + build.

## Research (lead, 2026-12-07; mindboxing.nl pages read by a web agent)
- Mindboxing (Jan Sleijfer) names the batteries Lichaamskracht, Gevoelskracht, Denkkracht. Only a Denkkracht web test is
  public (9 "Vandaag…" statements, 5-point agree scale); the scoring and the other questionnaires are in the paid
  programme. The method is a registered trademark and its items are proprietary: we write our own items, never copy or
  closely paraphrase theirs, and the UI never names Mindboxing.

## Owner update (2026-12-07): more questions, rotating
The owner prefers too many questions over too few, as a mix, so a person does not get the same ones every day. Lead
proposal v2: per battery 1 fixed anchor item + 2 of 6 rotating items a day (9 a day + the over-limit question). The
rotation is fixed by date (re-opening the card shows the same items; all 6 come by in 3 days). Score = mean of the
answered items × 25 (0-100, rounded); at least 2 of the 3 answered, else no score that day. The anchor keeps days
comparable; insights may also read the anchor alone (ADR decides). Stored per item (item key + answer), so a reworded or
retired item never changes old scores.

| Battery | Fixed | Rotating pool (2 a day) |
|---|---|---|
| Lichaam | Mijn lichaam had vandaag genoeg kracht voor wat ik deed. | Na een pauze voelde mijn lichaam weer uitgerust. · Ik werd vanochtend uitgerust wakker. · Ik kon bewegen zonder snel moe te worden. · Mijn lichaam voelde vandaag licht, niet zwaar. · Ik had vandaag weinig last van pijn of spanning in mijn lijf. · Een stukje lopen of traplopen ging vandaag goed. |
| Gevoel | Ik voelde me vandaag rustig vanbinnen. | Contact met anderen gaf me vandaag energie. · Ik kon goed omgaan met wat er vandaag gebeurde. · Ik had vandaag ergens plezier in. · Ik bleef vandaag geduldig, ook als iets tegenzat. · Ik kon vandaag zeggen wat ik nodig had. · Ik keek vandaag met een goed gevoel naar morgen. |
| Hoofd | Mijn hoofd voelde vandaag helder. | Geluid, licht en drukte waren vandaag goed te doen. · Ik kon me goed bij één ding houden. · Ik kon dingen onthouden en plannen. · Een gesprek volgen ging vandaag goed. · Ik kon schakelen tussen dingen zonder dat het te veel werd. · Lezen of tv kijken ging zonder dat mijn hoofd vol raakte. |

## Lead proposal v1 (superseded by v2 above)
Answer scale (same for all six, every item worded so "klopt" = fuller battery): Klopt niet · Klopt een beetje ·
Klopt half · Klopt grotendeels · Klopt helemaal (0-4). Battery score = (a + b) / 8 × 100, rounded; one item skipped =
no score for that battery that day. It is a self-rating, not a measurement.

| Battery | Item 1 | Item 2 | Alternatives |
|---|---|---|---|
| Lichaam | Mijn lichaam had vandaag genoeg kracht voor wat ik deed. | Na een pauze voelde mijn lichaam weer uitgerust. | Ik werd uitgerust wakker. · Ik kon bewegen zonder snel moe te worden. |
| Gevoel | Ik voelde me vandaag rustig vanbinnen. | Contact met anderen gaf me vandaag energie. | Ik kon goed omgaan met wat er vandaag gebeurde. · Ik had vandaag ergens plezier in. |
| Hoofd | Mijn hoofd voelde vandaag helder. | Geluid, licht en drukte waren vandaag goed te doen. | Ik kon me goed bij één ding houden. · Ik kon dingen onthouden en plannen. |

Kept: "Ging je vandaag over je grens?" Ja / Nee (ADR 0034 §5.2, the wish's success measure).

## Scope (after the owner's go)
ADR 0035: new table (new Flyway migration after V52), REST for the three answers, day view with three bars next to the
Garmin line (Garmin Body Battery stays separate: it is not the felt "Lichaam"), insights per battery (ADR 0034 §10 metrics
`FATIGUE_*` become per battery), `fatigue_check` history kept read-only, wipe and privacy never-list extended, web + app.

## Out of scope (later)
A moment saying which battery it charges or drains; importing old Mindboxing scores.
