# Backlog batch 1 polish: sleep words, goal words, the spot flow, AX5 breaks, the Dagen grid (D81)

- Status: **design ruling for both clients** (designer, 2026-12-02). Words plus three small screen changes (§3–§5); no
  REST or data change. The lead amends the tables in §6. **Accepted by the lead 2026-12-02** with the rulings in §8;
  the §6 tables are amended (architect, same day); dictionary-only words are listed in §7.
- Input: backlog plan batch 1 (Q1 = a), persona decisions C8, C19, C23, B17, B21, the Marieke and Ahmed reports, and
  both clients' dictionaries, `SpotPage.kt`/`SpotView.tsx`, `FoodTarget.kt`/`HistoryChart.tsx`,
  `FixedMealPages.kt`/`FixedMealsGroup.tsx`, `GcDayToggles`, `TodayFoldTest`.

## 1. Sleep words (Q1 = a)

The day stays the calendar day (ADR 0022). Four rules:

1. **The sleep itself** → *slaap*: "je slaap", "je laatste slaap", "korte slaap".
2. **When the newest reading was taken** → *vandaag*, an earlier one *die dag*. Garmin files a sleep and its HRV
   under the wake-up date, so "vandaag 48 ms" is true after a night and after a day sleep. "Vannacht" is true only
   after a night.
3. **Counting** → *dagen* ("14 dagen", "per dag"): one value per calendar day, as "28 dagen" already is.
4. **The coming sleep** (evening Past row) → label *Slaap*, line "Je horloge zegt: 7 u 50 nodig".

**"Nacht" stays for clock time only.** The UI has none today: quiet hours, "'s ochtends" and "vanavond" name clock
time without "nacht". The coach prompt's "last night" (to the model, not shown) stays. Morning words ("Jouw ochtend",
"Vanochtend: HRV …") are outside Q1 = a. The exception is What works' trio (S23), whose middle line says "nachten".
Code names (`nightPending`, `shortNights`, `AvailabilityUnit.NIGHTS`) stay. "Korte slaap" has as many characters
as "Korte nacht", so the ADR 0020 fold holds. Bug fixed on the way: `DetailV4.kt:168` passes the Dutch literal
"nachten" into `v4.yourNormalFor` in English too. The argument goes (S15).

Tags: **v3** `v3/system.md`; **0024** ADR 0024 §6; **v2** `v2/system.md` prose; **dict** dictionaries only.

| # | App key · web key | Table | NL old → new | EN old → new |
|---|---|---|---|---|
| S1 | `V3Dict` sleep word SHORT · `status.sleep.SHORT` | v3 §9.1 | Korte nacht → Korte slaap | Short night → Short sleep |
| S2 | `notInYet` · `status.notInYet` | v3 §9.1, §9.3, §10 | Komt met je nacht → Komt met je slaap | Comes with your night → Comes with your sleep |
| S3 | `noNight` · `status.noNight` | v3 §9.1, §9.3, §10 | Geen nacht ontvangen → Geen slaap ontvangen | No night received → No sleep received |
| S4 | lead sentence SHORT · `status.lead.short` | v3 §9.2 | Je had een korte nacht. → Je sliep kort. | You had a short night. → Your sleep was short. |
| S5 | `nightPendingLead` · `status.lead.nightPending` | v3 §9.2 | Je nacht is nog niet binnen. → Je slaap is nog niet binnen. | Your night isn't in yet. → Your sleep isn't in yet. |
| S6 | `moverShortNight` · `status.because.sleepShort` | v3 §9.2 movers | korte nacht → korte slaap | a short night → a short sleep |
| S7 | `nightUsuallyAround` · `status.because.pendingBasis` | v3 §9.3 | Je nacht komt hier meestal binnen rond → Je slaap komt hier meestal binnen rond | Your night usually arrives here around → Your sleep usually arrives here around |
| S8 | `today.nightNoTime` (RedesignDict) · `status.because.pendingNoTime` | 0024 §6 | Je nacht komt hier binnen zodra … → Je slaap komt hier binnen zodra je horloge hem naar Garmin Connect stuurt. | Your night arrives here once … → Your sleep arrives here once your watch sends it to Garmin Connect. |
| S9 | `tonight` · `status.fits.tonight` | v3 §3.2 | Vannacht → Slaap | Tonight → Sleep |
| S10 | `tonightNeed` · `status.fits.tonightNeed` | v3 §3.2 | Je horloge zegt: {hm} slaap nodig → Je horloge zegt: {hm} nodig | Your watch says: {hm} of sleep needed → Your watch says: {hm} needed |
| S11 | `tomorrowAround` · `status.fits.tomorrowAt`, `tomorrowNoTime` | v3 §5 | Je advies komt met je nacht(, meestal rond {t}) → Je advies komt met je slaap(, meestal rond {t}) | … with your night … → … with your sleep … |
| S12 | `nightPendingRecovery` · `status.rec.pending` | v3 §9.3 | HRV en rusthartslag van vannacht staan nog op je horloge. → HRV en rusthartslag van je laatste slaap staan nog op je horloge. | Last night's HRV and resting heart rate … → The HRV and resting heart rate of your last sleep are still on your watch. |
| S13 | `nightPendingSleep` · `status.sl.pending`; web only `status.sl.missing` | v3 §9.3 | Je slaap van vannacht staat nog op je horloge. → Je laatste slaap staat nog op je horloge. · Je horloge stuurde vannacht niets door. → Je horloge stuurde geen slaap door. | Last night's sleep is still on your watch. → Your last sleep is still on your watch. · Your watch sent nothing for last night. → Your watch sent no sleep. |
| S14 | `learningRecovery` · `status.rec.learning`; `haveOf` (NIGHTS) · `status.learnRows.nights`; `Nl/En` `warmingLine`, `warming` · `day.bands.warmingLine`, `warming`; `V2Dict` `warming`, `warmingCount` · `v2.warming`, `warmingCount` | v3 §9.3, §7 LearningRows | … nog {n} nacht/nachten … → … nog {n} dag/dagen …; {h} van {n} nachten → {h} van {n} dagen | … {n} more night(s) … → … {n} more day(s) …; {h} of {n} nights → {h} of {n} days |
| S15 | `nights7`, `nightsN`, `sleepNeedLine` (· 7 nachten −{d}), `v4.yourNormalFor` · `status.rec.caption`, `ledger.nights`, `cijfers.debt`, `detail.normalNights` | dict | 7 nachten / {n} nachten / Je normaal (28 nachten) → 7 dagen / {n} dagen / Je normaal (28 dagen) | 7 nights / {n} nights / Your normal (28 nights) → 7 days / {n} days / Your normal (28 days) |
| S16 | `sleepDebt`, `needTonight` · `status.sl.wide` | dict | Laatste 7 nachten samen {d} korter dan nodig. Vannacht nodig: {n}. → Laatste 7 dagen samen {d} korter geslapen dan nodig. Volgende slaap: {n} nodig. | Last 7 nights together {d} short of need. Needed tonight: {n}. → Last 7 days together {d} less sleep than needed. Next sleep: {n} needed. |
| S17 | `tonightFollows` · `status.rec.captionPending`, `sl.captionPending` | v3 §7 AnswerRow | vannacht volgt → vandaag volgt | tonight follows → today follows |
| S18 | `cijfersSub` · `status.cijfers.sub` | dict | {Date}, vannacht. Elk getal … → {Date}, na je laatste slaap. Elk getal … | {Date}, last night. … → {Date}, after your last sleep. … |
| S19 | method "Jouw normaal" · `status.detail.methodItems[0]` | dict | Herstel vanaf 14 nachten … Slaap vanaf de eerste nacht … → Herstel vanaf 14 dagen … Slaap vanaf de eerste dag … | from 14 nights … from the first night → from 14 days … from the first day |
| S20 | `recoveryWhat`, `sleepWhat` · `status.domainPage.recSee`, `sleepSee`, `nightsTake` | dict | Elke stip is een nacht → Elke stip is een dag; je HRV per nacht → per dag; Elke staaf is een nacht → Elke staaf is je slaap van één dag; Je laatste 7 nachten. → Je laatste 7 dagen. | a night → a day; per night → per day; Each bar is a night → Each bar is one day's sleep; Your last 7 nights. → Your last 7 days. |
| S21 | `verloopLede`, `shortNights` · `status.verloop.ledeSoft`, `shortNights`, `noNights` | v3 §7 WeekRow | geen korte nacht / 1 korte nacht / {n} korte nachten / geen nachten → nooit kort geslapen / 1 keer kort geslapen / {n} keer kort geslapen / geen slaap gemeten | no short night / 1 short night / {n} short nights / no nights → no short sleep / 1 short sleep / {n} short sleeps / no sleep recorded |
| S22 | slope unit SLEEP_DURATION · `status.verloop.unit.SLEEP_DURATION` | dict | per nacht → per dag | per night → per day |
| S23 | `Nl/En` `recovery1`, `recovery2` · `insights.recovery1`, `recovery2`; `WhatWorksDict.recovered` | dict | de ochtend erna / na 2 nachten / Twee ochtenden later → de dag erna / na 2 dagen / Twee dagen later | the morning after / after 2 nights / two mornings later → the day after / after 2 days / two days later |
| S24 | `V2Dict.why` · `v2.why`, `home.why` | v2 CallPanel | Waarom: gereedheid ({n}) en afgelopen nacht → Waarom: gereedheid ({n}) en je laatste slaap | Why: readiness and last night → Why: readiness and your last sleep |
| S25 | `V2Dict.lastNight` · `v2.lastNight`; `DaysDict.detailSubtitle`; web `day.groups.lastNight` (+ the quote in `day.bands.about`); `settings` `colHrv` | dict | Afgelopen nacht · tegen je normaal → Je laatste slaap · tegen je normaal; Gereedheid en afgelopen nacht → Gereedheid en je laatste slaap; Afgelopen nacht → Je laatste slaap; HRV (afgelopen nacht) → HRV (laatste slaap) | Last night … → Your last sleep …; Readiness and last night → Readiness and your last sleep; HRV (last night) → HRV (last sleep) |
| S26 | `V2Dict` readouts explanation · `v2.readoutsExplain` | dict | Elke lijn is 7 nachten, de stip is vannacht. … van vannacht … / Vannacht liggen … / ligt vannacht … → 7 dagen, de stip is vandaag. … van vandaag … / Vandaag liggen … / ligt vandaag … | 7 nights, the dot is last night … → 7 days, the dot is today …; Last night → Today |
| S27 | `V2Dict.tonight` (pill), `v4.tonight`, `v4.thisMorning` · `v2.tonight`, `todayMark`, `nightMarks`, `status.detail.lastNight` | v2 chart pill | vannacht {v} / vannacht / vanochtend / een nacht → vandaag {v} / vandaag / vandaag / een dag | last night {v} / last night / this morning / one night → today {v} / today / today / one day |
| S28 | web `v2.hrvChart` takeaways ×5, `takeawayNone`, `see`, `a11y`, `empty`; `v2.multiples.title`, `takeaway` | dict | Vannacht {v} ms … → Vandaag {v} ms …; voor vannacht → voor vandaag; Elke stip is een nacht, … 7 nachten. {n} nachten → een dag, … 7 dagen. {n} dagen; dat is vannacht → dat is vandaag; Nog geen nachten → Nog geen metingen; 14 nachten · → 14 dagen ·; … vannacht → … vandaag | Last night → Today; a night / nights → a day / days; No nights → No measurements |
| S29 | `DaysDict` chart: `chartHeader`, takeaway, `chartNoValue`, `chartWatZieJe1`, `chartAllIn`, `chartSomeIn`, `keyNight`, `pill`, `axisToday`, `chartA11y`, `nightsHeader`, `nightsTakeaway` | dict | nachten → dagen; vannacht / die nacht → vandaag / die dag; de nacht ervoor → de dag ervoor; losse nachten → losse dagen; per nacht → per dag; Afgelopen 14 nachten → Afgelopen 14 dagen | nights → days; last night / that night → today / that day; per night → per day |
| S30 | `DaysDict` sleep length · `day.sleepFeedback.sentence` | dict | Lange nacht, … / Korte nacht, … / Je nacht: … → Lange slaap, … / Korte slaap, … / Je slaap: … | Long night / Short night / Your night → Long sleep / Short sleep / Your sleep |
| S31 | web `day.loading.reading`; app `v4.fetchNote` | dict | Je nacht wordt gelezen… → Je slaap wordt gelezen…; Je nacht komt meestal binnen in de ochtend. → Je slaap komt meestal binnen kort na het wakker worden. | Reading last night… → Reading your sleep…; Your night usually arrives in the morning. → Your sleep usually arrives soon after you wake. |

## 2. B21: averages on the Dagdoel chart, one goal vocabulary

**"gem."** Two chart figures are averages: the expenditure end label (each day's stored `E`, a 7-day mean or the
learned estimate) and the weight end label (`weightAvg7Kg`). "gem." goes in chart labels only, before the name and
number. Prose says "gemiddeld". Intake dots and target dashes are day values and get no prefix.

**The rest of C19.** The chart ends yesterday (`FoodText.chartDays`), so "gem. verbrand 2.560" still differs from the
ledger's 2.600. **Proposal (rendering only):** draw the expenditure line through today (`TargetService.history`
computes today's row). The end label then equals the ledger. Intake stays unplotted today. **Lead 2026-12-02: not
done now**; the chart keeps ending yesterday.

**Vocabulary.** *dagdoel* = kcal per day, *streefgewicht* = target weight. A bare *doel* only in the same phrase as
a kcal number ("Doel 2.250 kcal", "190 kcal boven je doel") and on the Gewicht chart's line ("doel 80"). Kept:
Eiwitdoel, koolhydratendoel, Garmin's step goals, the strength "Doel", "je doelen". English already splits *target*
(kcal) from *goal* (weight).

| # | Key (app = web, parity-tested) | Table | NL old → new | EN old → new |
|---|---|---|---|---|
| G1 | `target.history.expenditure` | ADR 0022 | verbrand {kcal} → gem. verbrand {kcal} | burned {kcal} → avg. burned {kcal} |
| G2 | `target.history.keyExpenditure` | ADR 0022 | verbrand → verbrand (gemiddelde) | burned → burned (average) |
| G3 | `target.history.weightEnd` | ADR 0022 | {kg} kg → gem. {kg} kg | {kg} kg → avg. {kg} kg |
| G4 | `target.history.keyTarget` | ADR 0022 | doel → dagdoel | target → daily target |
| G5 | `target.history.weekSpoken` | ADR 0022 | …, doel gemiddeld {target} kcal. → …, dagdoel gemiddeld {target} kcal. | …, target on average … → …, daily target on average … |
| G6 | `target.history.target` | ADR 0022 | retire (unused since the F5 review, `food.md` §9) | retire |
| G7 | `food.row.atTarget`, `food.lede.atTarget` | ADR 0022 | Op je doel(.) → Op je dagdoel(.) | unchanged (On target) |
| G8 | `target.floorRowNote` | ADR 0022 | je doel is opgehoogd tot je ondergrens → je dagdoel is opgehoogd tot je ondergrens | unchanged |
| G9 | `target.floorNote` | ADR 0022 | Lager dan je ondergrens gaat je doel nooit: … → Lager dan je ondergrens gaat je dagdoel nooit: … | Your target never … → Your daily target never … |
| G10 | `weight.atGoal` | ADR 0021 | Je zit op je doel van {goal} kg. → Je zit op je streefgewicht van {goal} kg. | You're at your goal of {goal} kg. → You're at your goal weight of {goal} kg. |
| G11 | `profile.weightGoalGarmin` | ADR 0021 | Je doel in Garmin ({kg} kg) gaat voor; dit telt als Garmin geen doel heeft. → Je streefgewicht in Garmin ({kg} kg) gaat voor; dit telt als Garmin er geen heeft. | Your Garmin goal ({kg} kg) comes first; … → Your goal weight in Garmin ({kg} kg) comes first; this counts when Garmin has none. |
| G12 | `profile.goal` (free text, same form as Streefgewicht) | ADR 0021 | Doel → Wat je wilt bereiken | Goal → What you want to achieve |

**Layout.** At accessibility sizes the key row (`FoodTarget.KeyRow`, now a single row) puts one key per line. End
labels are never truncated: if one does not fit the gutter, it wraps as name over number ("gem. verbrand" / "2.560").

## 3. B17: the spot flow

**Checked in code.** Both clients disable the spot page's Opslaan until an answer is picked (app `SpotPage.Question`
`enabled = answer != null`; web `disabled={!answer || saving}`). The state is correct, but greyed breaks D11
(disabled = hidden). The button itself breaks D2 (spot follow-ups save on tap) and D6 (the spot page's primary is its
track). After an answer the app hides the question (`answeredToday`) and the web shows "Vandaag gemeld: …", so the
answer cannot be changed there, though Vandaag allows it (D3).

**Ruling.**
- **The question is the Vandaag track:** a tap saves through the same PUT. Tap another to change. On failure the
  segment reverts and "Niet opgeslagen · Opnieuw" shows (D3). No Opslaan. The track stays after an answer, with
  today's answer selected (the web has `todays.answer`; the app's page text needs it). "Vandaag gemeld" retires.
- **One sentence under the track (P3)** says what the old one hinted at: the answer is shared, and you can change it.
- **One entry for a new spot**, "Er doet iets pijn", a row of the **check-in card** on every width (2026-12-17, BL-265: place, look and the
  line under it (P2) are in `docs/design/v5/system.md` §13.2 and §13.5; before that the last row of `SpotRows`). A list
  row (17/600 ink, sub 13 ink2, › ink3, ≥ 44 pt), never an ink button (D6). It opens the body editor (app Lichaam
  sheet, web add form) over Vandaag at the region picker, dated today, and its Opslaan returns to Vandaag. It replaces
  `noSpotsHint` / `strip.noSpots`, which pointed at another tab and showed only without spots. "Vertel het de coach"
  (ADR 0025 A10) stays: it answers questions, it does not start a spot.

| # | Key (app · web) | Table | NL | EN |
|---|---|---|---|---|
| P1 | `spot.new` (new) | this file | Er doet iets pijn | Something hurts |
| P2 | `spot.newSub` (new) | this file; 2026-12-17 (BL-265) | Een nieuwe plek, ook stijf of met spierpijn | A new spot, also when stiff or sore |
| P3 | `V3Dict.sameQuestion` · `status.spotPage.sameRecord` | v3 heal mock | Dezelfde vraag als op Vandaag; één antwoord telt. → Dit antwoord geldt ook op Vandaag. Tik een ander om het te wijzigen. | The same question as on Today; one answer counts. → This answer counts on Today too. Tap another to change it. |
| P4 | `V3Dict.noSpotsHint` · `status.strip.noSpots`; `status.spotPage.answered` | v3 mocks | retire | retire |
| P5 | `spot.newToday` (new) | this file; 2026-12-17 (BL-265) | Vandaag gemeld: {spots}. Morgen vragen we hoe het gaat. | Reported today: {spots}. Tomorrow we ask how it is. |

*(2026-12-17, BL-263: P3 is split in two sentences, `checkin.alsoToday` and `checkin.tapOther`, ADR 0024 §4.3; the second one shows only
when an answer is selected.)*

Spoken: "Er doet iets pijn. Een nieuwe plek, …, knop"; the track as on Vandaag. Tests per client: a tap saves with no button,
a failure reverts, today's answer is selected, and the entry opens the editor at the region picker.

## 4. AX5 word breaks (N4, N18)

> **Replaced in part (2026-12-22, #77, #87):** `docs/design/v5/p1-app-rulings.md` rules a drawn "-", more words in the table, every text of the
> app, and a smaller size only for a text with a word that is not in the table (free text).

**Ruling: soft hyphens inserted at render from a curated split table, at accessibility sizes only. No smaller AX5
step:** it would shrink exactly the rows Marieke enlarged, and on an SE "binnengekomen" at AX3 (40 pt) still needs
about 286 of 288 pt (estimate).

- **One helper in the app's text layer** (row titles, labels, segments, section heads). It splits words from the
  table (inflected forms listed). Data names (food, recipes) split before a listed **head**: the word has ≥ 10
  letters, the head ≥ 4, ≥ 3 letters stay before it, and the longest head wins ("Eiwit|pannenkoek").
- **Accessibility sizes only** (`Gc.a11y.accessibilitySize`): default snapshots are unchanged. U+00AD is never
  stored. No dictionary, ADR table or parity test contains it, and the N24 lint rejects it in i18n sources. The
  semantics text is the dictionary string.
- **Skia breaks at U+00AD but draws no "-"** (the Skia change was in review in March 2026 and is not in Skiko). So
  the helper measures (`TextMeasurer`, width minus one hyphen), and where a line ends at U+00AD it draws "binnen-"
  plus a line break. Drop this pass when Skiko draws the hyphen. **Lead 2026-12-02:** if drawing the visible "-"
  costs too much, a break at the curated point without a drawn hyphen is accepted for now; the builder records which
  one shipped in the hand-back and here.
- **Shipped in the app (builder, 2026-12-02): the fallback, no drawn "-".** Proven on the JVM: SkParagraph breaks at
  U+00AD ("Trainings­|cijfers") and the line's width is that of "Trainings" alone, so no hyphen is drawn. Skia
  breaks greedily at a soft hyphen, so without a drawn "-" "Training binnen / gekomen" would read as two words: the
  helper (`ui/.../components/AxBreaks.kt` `BreakText` / `rememberAxBreaks`, table in `shared/.../text/SoftHyphens.kt`)
  inserts the soft hyphens only into a word (with its punctuation) that is wider than its line on its own; a word that
  fits moves to the next line whole. The line width comes from a layout pass, so the very first frame shows the text
  unbroken. Added to the table from the 320 pt test: weeg·moment, begin·scherm, bij·gehouden, voor·zichtig,
  basket·bal, pijn·dagen.
- **Test:** `TodayFoldTest.brokenWords` also covers Meldingen, Verloop › Overzicht, Dagdoel (ledger, key, end
  labels) and the food add panes at AX5, 393 and 320. A line ends inside a word only with "-".
- **Web:** unchanged (`hyphens: auto` + `lang`, round 4).

| Word (NL) | Split | Seen |
|---|---|---|
| binnengekomen | binnen·gekomen | Meldingen T1, `ToggleRowAx5Test` |
| Meegenomen | Mee·genomen | the answered check-in card (2026-12-17, BL-210) |
| Trainingscijfers | Trainings·cijfers | Meldingen details |
| krachttraining(en) | kracht·training(en) | Verloop day rows (C8), workout types |
| Trainingseffect, Trainingsbelasting, trainingsdag | Trainings·effect, Trainings·belasting, trainings·dag | Trainingen, Dagdoel |
| Koolhydraten, koolhydratendoel | Kool·hydraten, kool·hydraten·doel | Dagdoel ledger, Eten |
| Ondergrens, Streefgewicht | Onder·grens, Streef·gewicht | Dagdoel ledger, Gewicht |
| daggemiddelde, 7-daggemiddelde | dag·gemiddelde | Dagdoel key |
| Rusthartslag, hartslagzones | Rust·hartslag, hartslag·zones | Vandaag, Verloop, Trainingen |
| slaapbehoefte | slaap·behoefte | Cijfers |
| milliseconden | milli·seconden | spoken units, HRV page |
| Intensiteitsminuten, Fitnessleeftijd, energievoorraad | Intensiteits·minuten, Fitness·leeftijd, energie·voorraad | Dagen |
| herstelsignalen, Overbelasting, voorzichtigheid | herstel·signalen, Over·belasting, voorzichtig·heid | Je week |
| Overgeslagen, ochtendsessies, avondsessies, buitentraining, wisseldiensten | Over·geslagen, ochtend·sessies, avond·sessies, buiten·training, wissel·diensten | Week, profile |
| Gebruikersnaam, Beginwachtwoord, wachtwoorden, sleutelbestand | Gebruikers·naam, Begin·wachtwoord, wacht·woorden, sleutel·bestand | Account, Beheer |
| Synchronisatie, synchroniseren, gesynchroniseerd | Synchroni·satie, synchroni·seren, gesynchroni·seerd | Gegevens |
| meldingendienst, serverconfiguratie, omgevingsvariabele, Productgegevens | meldingen·dienst, server·configuratie, omgevings·variabele, Product·gegevens | Meldingen, Over |
| fysiotherapeut, diabetesverpleegkundige | fysio·therapeut, diabetes·verpleeg·kundige | spot page, Dagdoel |
| lichaamsdeel, lichaamsdelen, schouderbladen, Achillespees, Sportmassage | lichaams·deel, lichaams·delen, schouder·bladen, Achilles·pees, Sport·massage | Lichaam, Wat werkt |
| Instellingen, Samenvatting, geschiedenis, beschrijving, hoeveelheden | Instel·lingen, Samen·vatting, geschie·denis, beschrij·ving, hoeveel·heden | headers, Eten |
| weegmomenten, weekvoorstel, morgenochtend, voorbereiden, Uitgeschakeld | weeg·momenten, week·voorstel, morgen·ochtend, voor·bereiden, Uit·geschakeld | Gewicht, Week, Meldingen |
| EN: notifications, physiotherapist, measurements, milliseconds, appointments | notifi·cations, physio·therapist, measure·ments, milli·seconds, appoint·ments | the same rows in English |

Food heads ("Ovengebakken" is in the estimate fixture): gebakken, gegrild, gekookt, gestoomd, soep, salade, brood,
broodje, filet, pannenkoek, koek, yoghurt, kwark, saus, schotel, taart, melk, kaas, worst, burger, rijst, pasta,
wafel(s), reep, drank (Oven·gebakken, Pompoen·soep, Kalkoen·filet). New breaks go into this table, never into a
dictionary.

## 5. N8: the fixed-meal Dagen picker on the weigh-day grid (D80 R-3)

- **Where:** app `FixedMealPages.kt:101`, the only picker: `GcFilterChips` becomes `GcDayToggles`. Web
  `FixedMealsGroup.tsx`: the `fieldset` gets the D80 grid, with `WeighDaysPicker`'s grid shared as one `DayGrid`.
- **What changes:** seven equal cells, 4 + 3 (7 in a row from 600 / 38rem). Selected = D72's answer look (knob,
  `edge` ring, ink ✓, 640), no ink fill. AX sizes and web 200 %: seven checkbox rows with long names. A ✓ no longer
  moves the next day under the thumb.
- **Unchanged:** legend "Dagen", the F15.9 overlap lines, the ≥ 1 day rule. No new word.

## 6. Tables the lead amends

- `v3/system.md` §3.2, §7 (AnswerRow, WeekRow, LearningRows), §9.1, §9.2, §9.3, §10: S1–S17, S21.
- ADR 0024 §6 `today.nightNoTime` (S8); ADR 0014 S7 prose "met je nacht" (S2); `v2/system.md` CallPanel, pill (S24, S27).
- ADR 0022 word table G1–G9; ADR 0021 word table G10–G12; `food.md` §9 (G1–G4, AX key row).
- New rows P1, P2 live here; P3, P4 replace v3 mock words.
- `glossary-nl.md`: a Sleep row (slaap / je laatste slaap, newest reading "vandaag", counts "dagen", "nacht" for clock
  time only); Average ("gem." in chart labels only); Daily target ("doel" only with a kcal number); Weight
  ("streefgewicht"; "doel 80" on the chart line only); profile fields (Doel → Wat je wilt bereiken); Floor example;
  a row "Er doet iets pijn".
- `weigh-days.md` §8 R-3: done here.

**Applied 2026-12-02 (architect):** `v3/system.md` §3.2, §7 (AnswerRow, Spot page, WeekRow, LearningRows), §9.1–§9.3
(+ a "Pending lines" row for S12/S13), §10, §11; ADR 0024 §6; ADR 0014 S7 prose; `v2/system.md` §7 CallPanel, §8 pill,
§9, §10 warming, §12 spoken; ADR 0022 §10 (G1–G9, `target.history.target` row removed); ADR 0021 §10 (G10–G12);
`food.md` §2 example, §8 floor example, §9; `week-coach.md` profile form field (G12); `glossary-nl.md`;
`weigh-days.md` §8 R-3. The v3 mock HTML (`v3/final/heal.html`, `today-new.html`, their `build.py`) keeps the old
words: historical mocks, not regenerated.

## 7. Dictionary-only words

These rows have no owning table: the dictionaries are the source, and these §1 rows are the spec. NL and EN as in
§1; no parity test pins them, so the client tests that assert the literal strings move with them (§8).

| # | App (`mobile/shared/.../i18n/`) | Web (`frontend/lib/i18n/{nl,en}/`) |
|---|---|---|
| S14 (part) | `Nl.kt`/`En.kt` `warmingLine`, `warming` (the `nights()` helper → days) | `day.ts` `bands.warmingLine`, `bands.warming` |
| S15 | `V3Dict` `nights7`, `nightsN`, `sleepNeedLine` (" · 7 dagen −{d}"); `V4Dict.yourNormalFor` becomes a constant "Je normaal (28 dagen)" / "Your normal (28 days)" and `DetailV4.kt:168` stops passing the Dutch literal | `status.ts` `rec.caption`, `ledger.nights`, `cijfers.debt`, `detail.normalNights` |
| S16 | `V3Dict` `sleepDebt`, `needTonight` | `status.ts` `sl.wide` |
| S18 | `V3Dict.cijfersSub` | `status.ts` `cijfers.sub` |
| S19 | `V3Dict` method item "Jouw normaal" | `status.ts` `detail.methodItems[0]` |
| S20 | `V3Dict` `recoveryWhat`, `sleepWhat` | `status.ts` `domainPage.recSee`, `sleepSee`, `nightsTake` (web only) |
| S22 | `V3Dict` slope unit `SLEEP_DURATION` | `status.ts` `verloop.unit.SLEEP_DURATION` |
| S23 | `Nl.kt`/`En.kt` `recovery1`, `recovery2`; `WhatWorksDict.recovered` (MORNING_1, MORNING_2, NOT_WITHIN_2) | `insights.ts` `recovery1`, `recovery2` |
| S23 (gap) | `Nl.kt`/`En.kt` `recovery3` "twee ochtenden later" | `insights.ts` `recovery3` |
| S25 | `V2Dict.lastNight`; `DaysDict.detailSubtitle` | `v2.ts` `lastNight`; `day.ts` `groups.lastNight` + the quote in `bands.about`; `settings.ts` `colHrv` (web only) |
| S26 | `V2Dict` readouts explanation (`readoutsExplain`, all branches incl. the "van vannacht … nog niet binnen" tail) | `v2.ts` `readoutsExplain` |
| S27 (part) | `V4Dict` `tonight`, `thisMorning` | `v2.ts` `todayMark`, `nightMarks`; `status.ts` `detail.lastNight` |
| S28 | — (the app's HRV chart words are `DaysDict`, S29) | `v2.ts` `hrvChart.*` (5 takeaways, `takeawayNone`, `see`, `a11y`, `empty`), `multiples.title`, `multiples.takeaway`, the `nights()` helper |
| S29 | `DaysDict` `chartHeader`, the takeaway, `chartNoValue`, `chartWatZieJe1`, `chartAllIn`, `chartSomeIn`, `keyNight`, `pill`, `axisToday`, `chartA11y`, `nightsHeader`, `nightsTakeaway` | the web's Dagen chart reuses `v2.ts` (S28) |
| S30 | `DaysDict` sleep length (`LONG_AND`, `LONG_BUT`, `SHORT_BUT`, `SHORT_AND`, null) | `day.ts` `sleepFeedback.sentence` |
| S31 | `V4Dict.fetchNote` (second sentence only) | `day.ts` `loading.reading` |
| P1, P2 | new, next to `V3Dict.noSpotsHint` (which retires) | new, next to `status.ts` `strip.noSpots` (which retires) |

- **S23 gap (architect reading, lead may veto):** §1 names `recovery1`, `recovery2` and `WhatWorksDict.recovered`, but
  `recovery3` is the third line of the same Wat werkt trio and says "twee ochtenden later" (EN "two mornings after").
  It follows the trio: "… twee dagen later …" / "… two days after". Every other morning word stays (`theMorningAfter`,
  `workouts.morning*`, `leftOut`, "Jouw ochtend").
- **Not words, but stale after the change:** KDoc/comments quoting the old words (`StatusText.kt` §3.2 and
  LearningRows comments, `DaysText.kt`, `WhatWorksText.kt`, `V3.kt` Past row, `DayDetail.kt` axis, web
  `VerdictHeader.tsx` LearningRows, `VerloopView.tsx` WeekRow): update them with the code. `GalleryScreen.kt` holds
  hard-coded Dutch sample strings ("HRV vannacht 46 ms", "28 nachten"): dev gallery data, not a dictionary; update
  them to the new words so the gallery does not show retired wording.

## 8. Builder checklist (backlog batch 1, D81)

**Lead rulings (2026-12-02).** (1) AX5: display-time soft hyphens from the §4 split table, accessibility sizes only,
never stored; if the drawn "-" costs too much, a break at the curated point without it is accepted for now (record
which shipped). (2) B17 as §3: save on tap, no Opslaan, today's answer selected; Vandaag gets "Er doet iets pijn".
(3) The Dagdoel expenditure line through today is **not** done now. (4) S15's Dutch literal in `DetailV4.kt` goes.
(5) Morning words are out of scope except the Wat werkt trio. No REST, schema or ADR contract change.

**Order.** Words first (both clients in one go per table, so each parity test flips red → green in one commit),
then B17, then AX5, then N8. Docs are already amended: until the dictionaries follow, these parity tests fail on
this branch: app `FoodWordsParityTest`, `PlanWordsParityTest` (`:shared:jvmTest`), `RedesignWordsParityTest`
(`:ui:jvmTest`); web `foodWordsParity.test.tsx`, `weekWordsParity.test.tsx`.

### App (`mobile/`)

- **Sleep words.** `shared/.../i18n/V3Dict.kt` NL + EN: S1 (`sleep` SHORT), S2 `notInYet`, S3 `noNight`, S4 lead
  SHORT, S5 `nightPendingLead`, S6 `moverShortNight`, S7 `nightUsuallyAround`, S9 `tonight`, S10 `tonightNeed`,
  S11 `tomorrowAround`, S12 `nightPendingRecovery`, S13 `nightPendingSleep`, S14 `learningRecovery`, `haveOf` (both
  units say days), S17 `tonightFollows`, S21 `verloopLede`, `shortNights`, plus the §7 rows. `ui/.../i18n/RedesignDict.kt`
  `today.nightNoTime` (S8, ADR 0024 §6). `V2Dict.kt` S14, S24, S25, S26, S27; `V4Dict.kt` S15, S27, S31; `DaysDict.kt`
  S25, S29, S30; `Nl.kt`/`En.kt` S14, S23; `WhatWorksDict.kt` S23. Code names stay (`nightPending`, `NIGHTS`, …).
- **S15 bug.** `ui/.../screens/today/DetailV4.kt:168`: drop the `if (… BODY_BATTERY_AT_WAKE) "dagen" else "nachten"`
  argument; `v4.yourNormalFor` takes none.
- **Goal words.** `FoodDict.kt` NL + EN: G1–G5, G7–G9 as ADR 0022 §10; **delete** `target.history.target` (G6).
  `PlanDict.kt`: `profile.goal`, `profile.weightGoalGarmin`, `weight.atGoal` (G10–G12, ADR 0021 §10).
- **Dagdoel chart layout.** `ui/.../screens/food/FoodTarget.kt`: `KeyRow` one entry per line at
  `Gc.a11y.accessibilitySize`; the end labels (expenditure, weight) wrap name over number when they do not fit the
  gutter, never truncated. Expenditure still ends yesterday.
- **B17 spot page.** `ui/.../screens/journal/SpotPage.kt`: the question becomes the Vandaag track (same component and
  PUT as Today's spot rows); a tap saves; another tap changes; failure reverts the segment and shows "Niet opgeslagen ·
  Opnieuw"; remove Opslaan and its `enabled = answer != null`; keep the track after an answer with today's answer
  selected (from `Spot.days` last entry's `answer`; `shared/.../text/StatusPagesText.kt:238` stops nulling `question`
  when `answeredToday`). The footnote is `V3Dict.sameQuestion` with P3's words.
- **B17 Vandaag row.** `ui/.../screens/today/TodayScreen.kt` `SpotRows`: last row "Er doet iets pijn" + P2 sub, list
  row (17/600 ink, sub 13 ink2, › ink3, ≥ 44 pt), in day and goal order, also when there is no spot (then the only
  row). It opens the Lichaam sheet over Vandaag at the region picker, dated today; its Opslaan returns to Vandaag.
  Remove `noSpotsHint` (`StatusText.kt:720`, `V3Dict`). "Vertel het de coach" stays.
- **AX5 breaks.** One helper in the text layer (row titles, labels, segments, section heads) that inserts U+00AD at
  render from the §4 table + food heads, only at `Gc.a11y.accessibilitySize`; it measures with `TextMeasurer` and
  draws "binnen-" + break where a line ends at U+00AD (or, per ruling 1, breaks without the drawn hyphen). The
  semantics text stays the dictionary string. Default-size snapshots must not change.
- **N8.** `ui/.../screens/settings/FixedMealPages.kt:101`: `GcFilterChips` → `GcDayToggles` (4 + 3 grid, D72 selected
  look). Legend "Dagen", the F15.9 overlap lines and the ≥ 1 day rule unchanged.
- **Tests that move.** Parity: `FoodWordsParityTest`, `PlanWordsParityTest`, `RedesignWordsParityTest` (row count
  stays 15). Literals: `ui` `TodayRedesignTest` (nightNoTime, line ~461); `shared` commonTest `StatusTextTest`,
  `TodayTextTest`, `DaysTextTest`, `TextsTest`, `WhatWorksTextTest`, `FoodTextTest`, `PlanTextTest`, `AdrFixturesTest`,
  `CarbTargetTest` (grep the old words). New: spot page tap saves without a button, failure reverts, today's answer
  selected, the Vandaag entry opens the editor at the region picker; `TodayFoldTest.brokenWords` extended to
  Meldingen, Verloop › Overzicht, Dagdoel (ledger, key, end labels) and the food add panes at AX5, 393 and 320, with
  "a line ends inside a word only with '-'" (relaxed to "only at a curated split point" if ruling 1's fallback ships);
  `ToggleRowAx5Test` ("binnengekomen"); a FixedMealPages day-grid test. Snapshots: re-render the v3/v4 Today, Verloop,
  Dagdoel, spot page and fixed-meal shots and review them.
- **Verify:** `cd mobile && ./gradlew build --rerun-tasks --console=plain -Dorg.gradle.jvmargs=-Xmx6g`.

### Web (`frontend/`)

- **Sleep words.** `lib/i18n/{nl,en}/status.ts`: `sleep.SHORT`, `notInYet`, `noNight`, `lead.short`,
  `lead.nightPending`, `because.sleepShort`, `because.pendingBasis`, `because.pendingNoTime` (= ADR 0024 §6
  `today.nightNoTime`), `fits.tonight`, `fits.tonightNeed`, `fits.tomorrowAt`, `fits.tomorrowNoTime`, `rec.pending`,
  `rec.learning`, `rec.captionPending`, `sl.pending`, `sl.missing`, `sl.captionPending`, `learnRows.nights`,
  `verloop.ledeSoft`, `verloop.shortNights`, `verloop.noNights`, plus the §7 rows. `v2.ts`, `home.ts` (`why`),
  `day.ts`, `insights.ts`, `settings.ts` (`colHrv`) per §7.
- **Goal words.** `lib/i18n/{nl,en}/food.ts`: G1–G5, G7–G9; delete `target.history.target`. `week.ts`:
  `profile.goal`, `profile.weightGoalGarmin`, `weight.atGoal`.
- **Dagdoel chart.** `components/food/HistoryChart.tsx`: end labels "gem. verbrand {kcal}" / "gem. {kg} kg", never
  truncated (wrap name over number when the gutter is too narrow); key entries from the new words.
- **B17 spot page.** `components/status/SpotView.tsx`: the question becomes the Vandaag track (same PUT); tap saves,
  failure reverts with "Niet opgeslagen · Opnieuw"; remove the Opslaan button and `disabled={!answer || saving}`;
  drop the `answeredToday` branch and `spotPage.answered` ("Vandaag gemeld"), selecting `todays.answer` instead;
  `spotPage.sameRecord` gets P3's words.
- **B17 Vandaag row.** `components/status/Answers.tsx` / `TodayView.tsx` (SpotRows, and wide Even checken's spot
  list): last row "Er doet iets pijn" + P2 sub, in both orders, also with no spot; it opens the body add form over
  Vandaag at the region picker, dated today, and returns to Vandaag on save. Remove `strip.noSpots` and its use in
  `components/status/CheckInPanel.tsx:285`.
- **AX5:** no change (`hyphens: auto` + `lang`, round 4). **N24's lint** (U+00A0) also rejects U+00AD in i18n sources.
- **N8.** `components/settings/FixedMealsGroup.tsx`: the Dagen `fieldset` uses the D80 grid; lift `WeighDaysPicker`'s
  grid out of `components/settings/CoachSettings.tsx` into one shared `DayGrid` used by both (7 cells, 4 + 3, 7 in a
  row from 38rem; checkbox rows at 200 %).
- **Tests that move.** Parity: `tests/foodWordsParity.test.tsx`, `tests/weekWordsParity.test.tsx`. Literals (grep
  the old words): `tests/status/copy.test.ts`, `TodayView.test.tsx`, `pages.test.tsx`, `backendFixtures.test.tsx`,
  `tests/food/FoodTarget.test.tsx`, `TodayRow.test.tsx`, `lib.test.ts`, `Carbs.test.tsx`, `tests/v2/charts.test.tsx`,
  `tests/dashboard/*`, `tests/insights/*`, `tests/weight/WeightView.test.tsx`, `tests/week/Settings.test.tsx`,
  `planWeek.test.tsx`, `tests/inspiration.test.tsx`, `tests/workouts/builder.test.tsx`. New: spot track saves on tap,
  reverts on failure, shows today's answer; the Vandaag entry opens the add form at the region picker; the fixed-meal
  day grid.
- **Verify:** `cd frontend && npm run lint && npm run typecheck && npm test && npm run build`.

### Backend and stub (`backend/`)

- `core/.../coach/CoachActionWords.kt` `FIELD["goalText"]`: "Doel" / "Goal" → "Wat je wilt bereiken" / "What you want
  to achieve" (the server's copy of `profile.goal`, G12); `CoachActionWordsTest` ("Doel: Afvallen" → "Wat je wilt
  bereiken: Afvallen").
- Nothing else: push words (`PushWords.kt`) have no sleep or goal word; the coach prompt's "last night" (to the model)
  stays; the stub and `tools/fixtures` carry codes, not words. No migration, no contract change.
- **Verify:** `cd backend && ./gradlew build test --rerun --console=plain`.
