# Concept A: "Het oordeel en drie antwoorden" (the verdict and three answers)

_Designer A, 2026-11-23. Mock `mock-a/` (`python3 build.py`), shots `mock-a/shots/`. SYNTHETIC data, v2 story (zo 22 nov, HRV 46, 66)._

## 1. The idea

Today reads like a short letter, not like a dashboard. The **first sentence is the answer** and it is the page
header, with no card around it: a state word, then a verb, then the one or two things that moved it. Under it come
**three answers** with the user's own words: **Presteren · Herstel · Slaap & stress**. Each answer is a word, one
line and a tiny trend. One clearly labelled door opens the depth: **"Alle cijfers en de methode"**.

- **Beginner:** reads two sentences and three words, and is done in 3 seconds. Every word sits next to its number
  and "your normal" (research-layers P3).
- **Athlete:** the readiness number sits in the first line ("Gereedheid 66 ›"). Every answer opens its own domain
  page, and "Alle cijfers" holds every value, source and method. Nothing is hidden, and there is no mode switch (P7).
- **Why text-led:** the market converges on "state + verb + because" (research-glance §2.1) and on three domains
  (§2.2). The user said they "can't find out how I'm doing". A sentence answers that literally. A dial makes you
  decode it first.

## 2. Today, screen by screen (iPhone 393; web 390 is identical)

Fixed order. It never reshuffles. Only the words change with the data (P7, glance #7).

**0. Top line.** "Zondag 22 november · bijgewerkt 07:12" (15, `ink2`) + the settings button. The 32 pt "Vandaag"
large title is **removed**: it was the biggest text on the screen and said nothing (audit §1.1). The tab bar
already says where you are.

**1. Het oordeel (verdict), no card, on the canvas.**
- Eyebrow: **stair glyph** (4 ascending steps, filled up to today's step, like signal bars) + the call word
  "**Rustige dag**". On the right: "Gereedheid **66** ›". This replaces the v2 word scale, which read as tabs
  (audit #3). Only the current word is written, and the glyph shows the position. VoiceOver reads "Advies: Rustige dag, stap 2 van 4".
- Headline (31/750; 42 on iPad/web): "**Nog aan het herstellen.**" plus, in `ink2` 650, "**Beweeg vandaag licht.**"
  This is state + verb. Two weights give one first read.
- Because (17, `ink2`, max 2 movers, each with its v2 metric mark): "Vooral door ● **HRV onder je normaal** en het
  ▮ **zware basketbal** van zaterdag."
- "Past / Liever niet" (2 rows, 15): "Yoga, een wandeling, rustig fietsen" / "Springen, zolang je rechterkuit stijf
  is". These name the user's real sports, and the body log feeds the second row (glance #4, #5; never "moet").

**2. Hoe het met je gaat: three answers, one panel, hairlines.** Each row: domain label with its mark, the **word**
(23/720), a 104 × 44 trend on the right, one line with the key number in bold, and a chevron. The whole row is the target.

| Domain | Word (fixed set, rules in the ADR) | Line | Trend (one visual per concept) |
|---|---|---|---|
| ▮ **Presteren** | Je bouwt op · Je houdt vast · Rustiger dan normaal · Veel meer dan normaal | "**4 trainingen** deze week, iets meer dan je normale week. Je conditie blijft gelijk." | 6 weekly load bars on the "normal week" band |
| ● **Herstel** | Hersteld · Nog bezig · Achter | "**HRV 46 ms**, onder je normaal (52–71). Je rusthartslag ligt iets hoger." + healing line ◐ "**Rechterkuit** dag 4, gisteren iets beter. Bij jou meestal na 5–6 dagen weg." | 7-night HRV band line (v2 mini) |
| ■ **Slaap & stress** | Goed geslapen · Korte nacht · Onrustig · (evening) Druk geweest | "**6 u 12**, 1 u 18 minder dan je nodig had. Stress tot nu toe laag." | 7 sleep bars + dashed "nodig" rule |

**Healing lives inside Herstel**, not in its own card. That way a sore spot appears **once** on Today, not three times
(audit #5). The day count, the direction and "bij jou meestal" (your own median) make it a story, not a score (glance #5).

**3. Twee vragen voor je ("telt mee").** These are the chores, now after the answers (audit #6): energy (5 words,
52 pt) + one row per open spot (Beter · Zelfde · Slechter · Weg) + "Opslaan". The journal moment shrinks to one row,
"Nog 1 vraag over gisteren ›". After saving, the block collapses to one line: "Meegenomen: je voelt je oké. Je advies
blijft Rustige dag." This is P9: the body visibly counts, and disagreement is said out loud ("Je data zegt rustig, jij voelt je fris:
hou het gematigd").

**4. Bij jou gezien (conditional, at most 1 a day).** One "Wat werkt" effect that fits today's verdict, in the
v2 EffectStrip grammar: "Na yoga in de avond is je ● HRV de ochtend erna meestal hoger", with "9 keer, 8 van 9
hoger · een verband, geen bewijs". This is the personal pull no other app has (glance #6). When nothing qualifies,
the block is absent, never an empty state.

**5. Alle cijfers en de methode ›** is one labelled door with a preview of its contents (NN/g: the trigger says what
you will find). This makes two disclosure levels: Today (glance + why), then the numbers (research-layers P2).

**iPad 1180 / web ≥ 1100:** the sidebar stays. The verdict spans the width, and "Past / Liever niet" moves to the right
with an ink left rule, so the because line and the advice sit side by side. The **three answers become three
columns** (word 26, trend full column width), the natural reading on wide screens. Below them: questions (left 1.25)
and "Bij jou gezien" + the door (right 1). The columns no longer compete: the verdict sits above both, and the 48 pt
readout numerals are gone (audit #4). At 1440 the content caps at 1240 px. Ultrawide: same cap, left-aligned
beside the sidebar.

**Time of day** (same positions, other words). Morning: as above. After a session syncs: Presteren reads "Vandaag: basketbal 1:24, zwaar" and the verdict gets
"Je ruimte voor vandaag is op." Evening (after 19:00): Slaap & stress moves into the because line ("Druk geweest:
Body Battery 21. Ga op tijd slapen.").

## 3. States (never a broken-looking screen)

**Nacht nog niet binnen** (`today-wait`, 06:48). The stair glyph is empty and reads "**Advies volgt**", with "Gereedheid nog
niet". Headline: "**Je nacht is nog niet binnen.** Begin rustig: zaterdag was zwaar." Because: "Je horloge synct
meestal rond **07:10**. Open Garmin Connect op je telefoon, dan komt hij nu." "Al bekend:" ▮ zwaar basketbal, ◐
rechterkuit dag 4. Presteren still answers (activities are in). Herstel and Slaap & stress read "**Komt met je nacht**"
in `ink3`, with the 6 known nights and a **hollow dashed mark** for tonight (the v2 pending glyph). The healing line and
yesterday's stress stay. The questions say "geeft een voorlopig advies": the check-in is the one input we have now.
**No dashes, no empty tiles** (audit §1.2).

**We leren je kennen** (`today-new`, night 5 of 28). Eyebrow "We leren je kennen · nacht 5 van 28". Headline: "**Je
normaal is nog niet bekend.** Doe vandaag wat goed voelt." Because: "Over 9 nachten kennen we je HRV, over 23
nachten alles. Tot dan zie je je cijfers, nog zonder oordeel." A 5/28 progress bar follows. The answers show **raw values as the
word** ("HRV 49 ms", "2 trainingen"), each with its one-line meaning inline (P5), and trends **without a band**.
Slaap works from night 1 because Garmin's sleep need is there: "Bijna genoeg, 7 u 05, Garmin zegt 7 u 30".
Learning is a visible state with a count, not a tutorial (P8).

## 4. Layer model (two levels, then the method)

| Layer | Where | What | Who |
|---|---|---|---|
| 1. Glance | Today top | stair + call word, verdict sentence, because, three words | everyone, 3 s |
| 1b. Why | Today, same scroll | each answer's line + trend, Past/Liever niet, healing line, the one effect | beginner reads on |
| 2. Domain | tap an answer → Presteren / Herstel / Slaap & stress page (sheet on iPhone, right pane on iPad) | the same headline as a lede, then the explained charts (v2 grammar: takeaway, chart, Wat zie je?) | curious |
| 2. Cijfers | "Alle cijfers en de methode" | every value: word + number + band + source pill ("Garmin" / "onze berekening" / "jouw log"), the readiness receipt, Methode | athlete |

Domain pages and Cijfers are **siblings at level 2** (both one tap from Today), never nested. Each domain page ends
with the same door to Cijfers, so an athlete can go straight there in one tap. "Gereedheid 66 ›" in the eyebrow is the
accelerator to the receipt.

**Presteren page** (`presteren`, mocked): lede "**Je bouwt op.** Deze week trainde je iets meer dan normaal, en je
conditie blijft gelijk." → **Deze week** strip ma–zo (load bars with values, **rest = an ink ring "rust"**, today =
dashed outline) + "Rustdagen tellen mee: daar word je sterker van. Geen reeks om vol te houden." + intensity minutes
95 / 150 (G8) → **Belasting 8 weken** as ONE unit (per week): weekly bars, the rolling 7-day sum (ink) and the 28-day
average week (dashed), labelled in place, **no ratio and no danger zone** (research-layers §1.10) → **Conditie**: VO2 max
12 weeks (ink, slow context) + fitness age → **Soort training** (training-effect labels, G10).
**Herstel page** (one sentence): HRV band chart, resting HR, Body Battery curve, and **per sore spot a severity line since
onset with "bij jou meestal N dagen"** (G5).
**Slaap & stress page** (one sentence): last night vs need, the 7-night debt, stages, then today's stress/Body Battery curve
with relax moments marked (G6, G7).

## 5. The five tabs become one whole

Every tab root opens with **the same shape**: a lede sentence (20/600, key word bold), then answer rows (word + line
+ trend), then depth. Same names, same marks, same trend visual for one concept everywhere.

- **Vandaag:** the verdict and three answers (this concept).
- **Verloop** (was Dagen): the same three answers per **week**, then per day. "Deze week: je bouwt op, herstel op
  peil, 2 korte nachten." The receipt, HRV trend and 14 nights move here under their domain. It is no longer framed as a calendar (audit #7).
- **Trainingen:** opens with a week lede ("2 × basketbal, 2 × yoga, iets meer dan normaal") and the same week strip as
  Presteren. Then the list, and each row gets a load bar ▮ sized to its load and a training-effect word.
- **Wat werkt:** the lede names the strongest effect, and each card ends "**Vandaag?** Je advies is Rustige dag: avondyoga past." (a route back to today).
- **Dagboek** (with Lichaam): the lede "2 plekken: rechterkuit dag 4, beter; linkerknie dag 2". Lichaam uses the same healing line and severity mark as Herstel.

**One name per concept:** Gereedheid (never "Waarom"), Belasting (7 vs 28 dagen, never "ratio"), Herstel (body
signals + sore spots), Lichaam (only the body map/log), "jouw normaal" (the band). **One visual per concept:** day
call = stair glyph; your normal = grey band with dashed edges; nightly metric = band line; load = ▮ zero-based bars;
sleep = ■ bars + "nodig" rule; sore spot = severity mark + "dag N"; effect = EffectStrip; pending = hollow dashed mark.

## 6. How this fixes the audit's top 10

1 one state: the verdict line + the call word · 2 performing/healing: the Presteren answer + page, the healing line +
G5 · 3 tabs look: the stair glyph · 4 readouts outshout: they are gone from Today, the numbers sit in Cijfers, the trends are small ·
5 repetition: a sore spot appears once (Herstel); the morning after appears only in Trainingen and Wat werkt · 6 chores:
after the answers, compact, collapsing · 7 Dagen: becomes Verloop with the same three answers · 8 names: the table above ·
9 app ≠ web: one block list, only the column count changes · 10 tab roots: the shared lede + answer-row shape.

Audit §2 questions: Q1 verdict, Q2 Herstel word, Q4 eyebrow, Q5–8 Presteren, Q9–10 healing, Q11–12 Slaap & stress, Q15 minutes.

## 7. Visual language (v2 evolved, justified)

- **Tokens unchanged** (v2 §4, verified both themes + IC); no ambient tint, no green = good. Pending words `ink3` (6.0 / 5.9:1).
- **New type roles:** `verdict` 31/34 750 (iPad/web 42/46), `verdict-act` the same size at 650 in `ink2`, `answer-word`
  23/26 720 (26 in columns), `lede` 20/26 600. The `call` and `readout` roles retire from Today.
- **Removed from Today:** the large title, the card around the verdict, the 2×2 readout quadrants with 34–48 pt numerals,
  the Laatste training card, the Lichaam figure card. Today goes from 7 sections to 5.
- **Not AI-looking:** no hero card, gradient, score ring or emoji; the weight is **type and a written sentence**, like a coach's note. Warmth comes from personal facts ("bij jou meestal", "8 van 9", "dag 4",
  "basketbal"), not from illustration (glance §5).

## 8. Data and backend needed (mapped to audit gaps)

One new read endpoint keeps Today a single request. The templated copy stays in the client (i18n NL/EN). The backend
returns **codes + numbers**, never sentences (no LLM, deterministic rules in core, an ADR for the thresholds).

```
GET /api/status?date=2026-11-22                      (new; G1 + parts of G2-G8)
{ "date": "2026-11-22", "syncedAt": "2026-11-22T07:12:00+01:00", "nightStatus": "IN" | "PENDING",
  "expectedSyncAround": "07:10",                     // median of the last 14 sync times
  "learning": { "nights": 5, "needed": 28, "hrvNeeded": 14 } | null,
  "call": { "level": "EASY", "step": 2, "readiness": 66 | null },          // existing ADR 0009/0004
  "movers": [ { "factor": "HRV", "direction": "BELOW" }, { "factor": "LOAD", "detail": "HARD_SESSION", "date": "2026-11-21" } ],  // max 2
  "fits":  { "ok": ["YOGA","WALK","CYCLE_EASY"], "avoid": [ { "what": "JUMPING", "becauseBodyPart": "RIGHT_CALF" } ] },
  "performing": { "state": "BUILDING" | "HOLDING" | "LOWER" | "MUCH_MORE" | "LEARNING",
                  "sessions7d": 4, "load7d": 540, "loadWeekAvg28d": 492, "normalWeek": { "lo": 400, "hi": 560 },
                  "weeks": [430,470,510,455,488,540], "vo2max": { "value": 47, "change12w": 1 }, "intensityMinutes7d": 95 },
  "recovery":   { "state": "RECOVERED" | "IN_PROGRESS" | "BEHIND" | "PENDING" | "LEARNING",
                  "hrv": { "value": 46, "range": { "lo": 52, "hi": 71 }, "last7": [...] }, "rhrDirection": "ABOVE",
                  "spots": [ { "part": "RIGHT_CALF", "kind": "STIFF", "severity": "MODERATE", "day": 4,
                               "trend": "BETTER", "typicalDays": { "lo": 5, "hi": 6, "n": 3 } | null } ] },
  "sleepStress":{ "state": "GOOD" | "SHORT" | "RESTLESS" | "BUSY" | "PENDING",
                  "sleepMinutes": 372, "needMinutes": 450, "last7": [...], "debt7dMinutes": 220,
                  "stressSoFar": { "avg": 24, "word": "LOW" } },
  "effectOfTheDay": { "effectId": "..." } | null }   // existing Wat werkt effect, chosen by a rule
```

| Need | Gap | Backend |
|---|---|---|
| Domain states + movers + fits | **G1** | core rules over the existing readiness, ranges, load and body log; ADR for thresholds |
| Presteren word, weekly loads, 7 d / 28 d | **G4**, **G3** | daily load series + aggregates in core (the acute/chronic already exist in ADR 0004) |
| VO2 max change, fitness age | **G2** | expose the stored `vo2_max`, `fitness_age`; `/api/history` series `vo2max` |
| Healing line: day N, trend, typical days | **G5** | body_log aggregation per part+kind; `typicalDays` only from n ≥ 3 earlier episodes |
| Sleep vs need, 7-night debt | **G7** | stored `sleep_need_minutes` |
| Stress so far / evening state, Slaap & stress page curve | **G6** | Body Battery samples (stored); stress samples maybe from `stress.raw` |
| Intensity minutes week | **G8** | 7-day sum of `daily_summary` |
| Soort training | **G10** | parse `trainingEffectLabel` into a column (new migration) |
| "Nacht nog niet binnen", expected sync time | new | `nightStatus` from the sleep row presence; the median of past sync times |

## 9. Risks and open points

- **Domain words need real thresholds** (which HRV + RHR combination is "Nog bezig"?). They must be tested on the user's
  real history before freezing. The ADR names them.
- **"Je bouwt op" can sound like praise for more.** It is paired with "Veel meer dan normaal" and with the readiness
  in the verdict. It never says "beter".
- **Text-led means copy quality matters most.** Every template needs a B1 read-through, the EN mirror and a length test
  at AX sizes (the verdict wraps to 4 lines at AX3, which is accepted; the answers stack).
