# Research v3: one app for the beginner and the athlete (layers, words, motivation)

Level 11, phase 1b (2026-11-23). Question: how does one home serve the beginner ("am I OK, am I improving, am I
healing, what do I do?") and the advanced athlete (HRV trend, load, training effect, zones, VO2 max, the method)?
Builds on v2 (`../v2/research-*.md`), which already established: personal baseline bands, scores that list their
contributors, minimum N before an insight, plain-sentence chart headlines, "a link, not proof". Not repeated here.
Sources were read 2026-11-23. "(secondary)" = only abstracts or third-party summaries were available.

## 1. Findings

### 1.1 Progressive disclosure: two levels, not three, per path
- NN/g: put on the first view "everything users frequently need"; the secondary level is for rare or advanced
  features. **Designs that go beyond 2 disclosure levels typically have low usability**: users get lost between
  levels. The trigger must be visible and its label must say what you will find
  ([NN/g, Progressive disclosure](https://www.nngroup.com/articles/progressive-disclosure/)).
- Implication for "glance → why → data": the glance and the why must sit on the **same screen** (one scroll, no tap),
  and the data is the **one** disclosure step. A tap to see why, then another tap for the numbers, is three levels.
- What appears on the first view signals importance (same source). If HRV ms sits on the top card, a beginner reads
  "this number matters and I don't get it".

### 1.2 Mode toggles ("simple / expert") are the weak option
- NN/g's flexibility heuristic: serve novices and experts in one system with **accelerators** that novices never
  notice; customisation helps experts but **most users never customise**
  ([NN/g, Flexibility and efficiency](https://www.nngroup.com/articles/flexibility-efficiency-heuristic/)).
- A global toggle makes the beginner choose an identity before they know the app, hides the answers they will grow
  into, and doubles every screen to design and test. One design that scales (same answer on top, more depth below) is
  the pattern WHOOP, Oura, Garmin and Apple all ship: none has a beginner mode (see v2 research).
- Allowed accelerator: remember which detail sections the user last opened (per section, not a global mode).

### 1.3 Onboarding: no tutorial decks, no forms; learn in place
- NN/g tested deck-of-cards tutorials (70 users, 4 apps): **no gain** in success or time, users rated tasks harder,
  and most skip them. Recommendation: avoid onboarding where possible, use contextual help
  ([NN/g, Mobile app onboarding](https://www.nngroup.com/articles/mobile-app-onboarding/),
  [NN/g, Mobile tutorials](https://www.nngroup.com/articles/mobile-tutorials/)).
- Contextual help: make its existence visible, but no detail until asked (same source).
- Every platform makes the learning period a visible **state**, not a form: Oura "up to two weeks" to learn your
  averages ([Oura, Readiness contributors](https://support.ouraring.com/hc/en-us/articles/360057791533)); WHOOP
  greys the score for the first four days ([WHOOP 101](https://developer.whoop.com/docs/whoop-101)); Garmin needs
  about three weeks for HRV status ([Garmin manual, HRV status](https://www8.garmin.com/manuals/webhelp/GUID-607F08F6-33FC-40BF-9727-84E54043D82D/EN-US/GUID-9282196F-D969-404D-B678-F48A13D8D0CB.html)).

### 1.4 Tooltips are not where meaning lives
- NN/g: tooltips are for supplemental info only; if a user must remember one to complete a task, the design failed;
  they don't work on touch ([NN/g, Tooltip guidelines](https://www.nngroup.com/articles/tooltip-guidelines/)).
- So: the one-line meaning of HRV / Body Battery / belasting goes **inline** next to the value the first times (and
  in the detail header always), not behind an (i). A glossary is a reference, never the primary explanation.

### 1.5 Numbers for lay people: verbal gist + reference + a picture
- Fuzzy-trace theory: people act on the **gist** (bottom line) of a number, not the number; good quantitative
  reasoning rests on a qualitative gist ([Reyna et al., PMC2617718](https://pmc.ncbi.nlm.nih.gov/articles/PMC2617718/)).
- **Evaluative categories** (boundary lines + labels like "goed / matig / slecht" on a graph) robustly changed
  judgements across adult populations and help the less numerate use the numbers
  ([Peters, Dieckmann, Västfjäll 2009, abstract](https://www.aminer.org/pub/53e9b62db7602d9704184e24/bringing-meaning-to-numbers-the-impact-of-evaluative-categories-on-decisions); secondary).
  Caveat: salient labels can be over-weighted ([Dieckmann 2012](https://ideas.repec.org/a/taf/jriskr/v15y2012i7p717-735.html)).
- **Harm anchors**: adding a line "many doctors are not concerned until here" beyond the normal range cut alarm about
  near-normal results (urgent-contact wish 56% → 35%) without changing reactions to truly extreme values
  ([Zikmund-Fisher et al., JMIR 2018](https://www.jmir.org/2018/3/e98/)). Directly relevant: a value just outside
  "your normal" is not a problem; the display must say how far is far.
- Systematic reviews: visual aids (icon arrays, bars) improve understanding
  ([Zipkin et al. 2014, Annals](https://pubmed.ncbi.nlm.nih.gov/25133362/)); Making Numbers Meaningful (2025)
  supports part-to-whole graphics and consistent denominators, cautions against **verbal probability words** alone
  ("unlikely", "low risk": lay people read them very differently), and finds evaluative labels' evidence weaker
  ([MNM vs IPDAS, 2025](https://vivo.weill.cornell.edu/display/pubid40621897); secondary). Some low-numeracy, low
  graph-literacy older adults are confused by graphs ([Garcia-Retamero & Cokely 2013](https://journals.sagepub.com/doi/10.1177/0963721413491570)).
- Take: **word + number + reference, always together** ("Rustig hart: 52, normaal voor jou"). The word carries the
  gist, the number lets the athlete check it, the band says how far is far. Never a word alone ("goed") and never a
  number alone ("HRV 38").

### 1.6 Explainable scores: how the leaders explain contributors
- **Oura**: nine contributors, each one sentence ("compares last night's lowest heart rate with your long-term
  average") plus a word band (Optimal / Good / Fair / Pay attention) and **one behavioural tip per contributor**
  ([Oura](https://support.ouraring.com/hc/en-us/articles/360057791533)).
- **WHOOP**: green/yellow/red with **what to do** per band, and explicitly: "a run of green days can mean your
  stimulus is too low"; don't chase green every day ([WHOOP, Recovery 101](https://whoop.com/thelocker/how-does-whoop-recovery-work-101)).
- **Garmin**: Training Readiness = band + a short message ("Let your body recover") over six named factors
  ([Garmin manual](https://www8.garmin.com/manuals/webhelp/GUID-31D23DBB-57C2-4DF7-A0C9-8D1A00AB4BE7/EN-US/GUID-C21BE0C8-A08E-4DA1-B6C6-2E0E2DDDB372.html));
  HRV status as words (Balanced / Unbalanced / Low) against your own range, with "above baseline can also mean your
  body is working to recover" ([Garmin blog](https://www.garmin.com/en-SG/blog/fitness/understanding-the-hrv-status-on-your-garmin-smartwatch/)).
- Pattern: **state word → action → the 1-2 factors that moved it** → full contributor list. Nobody leads with the
  formula; everyone makes it reachable.

### 1.7 Scores have emotional weight and get over-trusted
- 17 WHOOP/Oura users: scores sometimes disagree with how they feel; users change sleep and food to "manage the
  score" ([Ibrahim et al. 2024, Appl Psychophysiol Biofeedback](https://read.qxmd.com/read/38668986/exploring-regular-exercisers-experiences-with-readiness-recovery-scores-produced-by-wearable-devices-a-descriptive-qualitative-study));
  follow-up: responses are **more emotional than rational**, scores shape self-perception
  ([2025, doi 10.1007/s10484-025-09762-6](https://sciety.org/articles/activity/10.1007/s10484-025-09762-6); secondary).
- Take: the morning check-in ("hoe voel je je?") is not decoration; it must visibly **count** and the app must say
  so when body and data disagree ("Je data zegt rustig, jij voelt je fit: luister naar allebei, hou het gematigd").

### 1.8 Motivation without dark patterns
- Broken streaks lower the next action (≈66% → 58% chose another workout) and people pay to repair them; authors
  advise **not alerting broken streaks** ([INSEAD, Silverman & Barasch](https://knowledge.insead.edu/marketing/consumer-streaks-are-motivating-key-keeping-them-alive)).
  Breaks are normal: >80% of 41k app users took more than one break
  ([Frontiers 2022](https://frontiersin.org/journals/public-health/articles/10.3389/fpubh.2022.914433/text)).
- SDT: exercise apps should support **competence** (progress feedback) and autonomy; achievement/progression features
  fed competence and autonomy in 276 Fitbit users ([Bitrián, Buil, Catalán](https://zaguan.unizar.es/record/121354/files/texto_completo.pdf));
  competition-based gamification raised stress, self-exploration did not
  ([Lancaster preprint](https://eprints.lancs.ac.uk/236648/1/manuscript.pdf)).
- Gentler Streak (Apple Design Award 2024): "guided but it didn't push", "let me know when it was enough", rest is
  part of the path, monthly summary "less on comparison and more on progress", "Statistics are just numbers. Without
  knowing how to interpret them, they are meaningless" ([Apple, Behind the Design](https://developer.apple.com/news/?id=3m0ht22s)).
- Take: the pull to return is **curiosity + visible progress**, not loss aversion. A rest day the app advised is a
  success, shown as such.

### 1.9 Progress over weeks, so a beginner sees it
- Apple Trends: one arrow per metric, **last 90 days vs last 365**, "up = maintaining or improving", and when down a
  concrete small goal to turn it ([Apple support, Trends](https://apple.co/36ggRsf)). Inactive trend = explains how
  to get one.
- Gentler Streak: monthly summary framed as progress, not comparison (above).
- Take: one sentence per domain over a **fixed, named window** ("De laatste 4 weken: je hart is rustiger
  geworden"), compared with your own earlier self, with a small slope chart. Beginners read the sentence; athletes
  read the axis.

### 1.10 Be honest about methods the athlete layer shows
- ACWR (acute:chronic load ratio) predicts injury no better than a ratio with a **random** denominator; critics ask
  guidelines to drop it ([Impellizzeri et al. 2020, Sports Med](https://pmc.ncbi.nlm.nih.gov/articles/PMC7534938/);
  [Bayesian re-test 2022](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC9572878/)).
- Take: show acute vs chronic load as **two lines** (as Apple does, 7 vs 28 days), not as a ratio with a "danger
  zone"; never say "injury risk". The method section names what it is and isn't.

### 1.11 Dutch plain language
- About **3 million** Dutch adults (16-75) struggle with reading, writing and/or numeracy
  ([Stichting Lezen en Schrijven, jaarverslag 2024](https://www.lezenenschrijven.nl/sites/default/files/2025-05/L%26S%20jaarverslag%202024_def.pdf));
  B1 is the common target for public texts, and still hard for this group (same source).
- Take: layer 1 and 2 copy at **B1 or simpler**: short words, one idea per sentence, verbs over nouns
  ("je slaapt korter" not "slaapduurreductie"). Jargon stays (HRV, Body Battery) but always with its one-liner.

## 2. Principles (do / don't)

| # | Principle | Do | Don't |
|---|---|---|---|
| P1 | One first read | State word + action as the first thing on screen ("Rustige dag · beweeg, maar hou het licht") | A grid of equal tiles; a score ring with no verb |
| P2 | Two disclosure levels | Glance and why on one screen (scroll); data = one tap, labelled with what's there ("Alle cijfers en de methode") | Tap for why, tap again for numbers; unlabeled chevrons |
| P3 | Word + number + reference | "Rusthartslag 52 · normaal voor jou (49-55)" | "HRV 38" alone, or "goed" alone |
| P4 | Say how far is far | Band = your normal; a second, quieter mark for "duidelijk anders" (harm anchor) | Alarm colour the moment a value leaves the band |
| P5 | Meaning inline | One-line meaning under a jargon word on first sight and in every detail header | Meaning only in a tooltip, (i) or glossary |
| P6 | Name the movers, not the formula | "Vooral: korte nacht en zware training gisteren" (max 2) on top; full receipt below | Five equal contributor bars on the home |
| P7 | No modes | One layout; depth below; remember opened sections | "Beginner / Expert" switch, onboarding quiz on level |
| P8 | Learn in place | Learning period as a visible state with a count ("Nog 9 nachten, dan kennen we je normaal") | Tutorial carousel, profile forms up front |
| P9 | Body counts | Check-in visibly changes or qualifies the advice; disagreement is said out loud | Check-in that silently disappears into a score |
| P10 | Progress = you vs earlier you | One sentence per domain over a named window + slope; small next step when it's flat | Leaderboards, "beat yesterday", percentile vs others |
| P11 | Rest is success | Following a rest advice counts on the week line; no streak counters | Broken-streak messages, red empty days, guilt copy |
| P12 | Honest method | Data layer names window, N, source ("Garmin" vs "onze berekening"), what it can't tell | Ratios with danger zones; "injury risk"; medical claims |

## 3. Proposed information architecture for Vandaag

Layer 1 and 2 are one scrolling screen; layer 3 opens per domain (sheet on iPhone, right column on iPad/desktop).

### Layer 1: the 3-second answer (above the fold, iPhone 393 pt)
1. **State + action**: the call on the 4-word scale (Goed om te gaan / Gewone dag / Rustige dag / Rustdag) as the
   biggest type, with one action sentence. Source: readiness + today's call (+ check-in if done).
2. **One "because" line**, max two movers in plain words: "Je sliep korter dan normaal en gisteren was zwaar."
3. **Four domain chips, each a word, no numbers required**: *Herstel* (HRV status + rusthartslag vs normal:
   "op peil / nog bezig / achter"), *Slaap* ("goed / kort / onrustig"), *Belasting* (7 vs 28 days: "rustig / zoals
   normaal / meer dan normaal"), *Lichaam* (body log: "niets gemeld / knie: beter / kuit: nieuw"). Each chip carries
   its metric shape from v2, the word in ink, never a red/green verdict.
4. **Check-in prompt** if not done today (one tap, 4 faces/words); after: "Meegenomen in je advies".
5. Learning state replaces 1-3 where the baseline is not ready (P8).

### Layer 2: why + what to do (same screen, scroll)
- **Wat je vandaag kunt doen**: 1-3 concrete items from the call + body log follow-ups ("Basketbal kan, sla
  sprongen over zolang je knie 'pijn bij springen' meldt"; "Yoga: rustig, focus op heupen"). Associations, not
  medical claims.
- **Hoe gaat het** (progress over weeks, P10), three short rows, each one sentence + a mini slope (4 weeks vs the 4
  before): *Presteren* (VO2 max / fitness age trend, training volume and aerobic training effect: "je conditie is
  gelijk gebleven"), *Herstellen* (resting HR + HRV trend, body-log spots healing: "je knie: 3 van de laatste 5
  check-ins zonder pijn"), *Slaap en stress* (sleep duration/score trend, stress average, Body Battery morning
  high: "je laadt 's nachts minder op dan vorige maand").
- **Readiness receipt** (v2 slot bar, "Samen 66 van 100") collapsed to its sentence; one tap opens the five slots.
  This is the bridge to layer 3 and stays within P2.
- **What works** teaser: one confirmed effect, if any ("Na een late training slaap je meestal korter, 8 van 9").
- **Dagboek / Body Battery events** only as a single line when something today explains the state ("Gisteren: 2
  biertjes, 22:40 gegeten").

### Layer 3: data for athletes (one tap per domain, "Alle cijfers")
- *Herstel*: nightly HRV + 7-day average in the Garmin baseline band, HRV status words, resting HR band chart,
  Body Battery curve with charge/drain events, stress timeline, respiration if available.
- *Belasting*: acute (7 d) vs chronic (28 d) load as two lines (no ratio, P12), training effect aerobic/anaerobic
  per session, HR-zone time per week (stacked bars in zone order), load-focus split.
- *Presteren*: VO2 max series, fitness age, per-sport volume (basketball vs yoga) over 12 weeks.
- *Gereedheid*: full receipt, each factor's points, inputs, the formula in words, "onze score, niet die van
  Garmin", Garmin Training Readiness alongside if delivered.
- *Lichaam*: body map, pain patterns, follow-up answers over time.
- Every layer-3 view ends with **Methode**: window, N, source, what it cannot tell.

## 4. Language rules (NL first)

1. **B1**, je-form, one idea per sentence, verb first where possible. Max ~12 words for a layer-1 sentence.
2. **State words** (layer 1), fixed and few. Day: Goed om te gaan / Gewone dag / Rustige dag / Rustdag (existing).
   Domain: *op peil · nog bezig · achter* (herstel), *goed · kort · onrustig* (slaap), *rustig · zoals normaal ·
   meer dan normaal* (belasting), *beter · gelijk · minder* (trend). No grades ("slecht", "matig", "pay attention").
3. **Reference word**, always relative to the user: "normaal voor jou", "hoger dan je normaal", "duidelijk lager"
   (only beyond the second mark, P4). Avoid probability words ("kans op blessure", "risico").
4. **Direction words** that don't moralise: "hoger / lager", then the meaning: "lager dan normaal, je lijf is nog
   bezig". Remember HRV above baseline isn't automatically good (Garmin): say "anders dan normaal" when unsure.
5. **One-liners** for jargon (shown inline on first sight, and in detail headers):
   - **HRV**: "Hoe soepel je hartslag varieert in je slaap. Hoger dan je normaal = meestal goed hersteld."
   - **Rusthartslag**: "Je hartslag in rust. Lager dan normaal = meestal goed hersteld."
   - **Body Battery**: "Je energie van 0 tot 100: slaap laadt op, inspanning en stress lopen leeg."
   - **Belasting**: "Hoeveel je de laatste 7 dagen trainde, vergeleken met de 4 weken ervoor."
   - **Trainingseffect**: "Hoeveel een training je conditie prikkelde, van 0 tot 5."
   - **VO2 max**: "Hoe goed je lijf zuurstof gebruikt. Stijgt die, dan wordt je conditie beter."
   - **Gereedheid**: "Onze inschatting van hoe klaar je bent voor inspanning, uit 5 onderdelen."
6. **Action sentences** start with a verb and name the sport: "Speel, maar hou de sprongen beperkt."
7. **Rest is positive**: "Rustdag gedaan" with the same weight as a training; never "gemist".
8. **Disagreement**: "Je data en jouw gevoel zeggen iets anders. ..." never "je check-in klopt niet".
9. **Uncertainty is stated, not hidden**: "Nog 9 nachten tot we je normaal kennen", "een verband, geen bewijs".
10. **EN** mirrors the same structure (Good to go / Normal day / Easy day / Rest day; "normal for you").

## 5. Open questions for the concept phase
- Domain words per chip need real-data thresholds (ADR): which HRV-status + RHR combination is "nog bezig"?
- Performing trend: VO2 max moves slowly for basketball/yoga; may need volume + training effect as the main signal.
- Healing progress needs a body-log metric (pain-free check-ins per spot over time); may need backend support.
- Test the one-liners with a non-athlete reader before freezing them (MNM: evaluative labels' evidence is mixed).
