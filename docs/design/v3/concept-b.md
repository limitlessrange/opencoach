# Concept B: "Het verhaal van je lijf" (your body's story today)

Level 11 concept phase, designer B, 2026-11-23. Mock: `mock-b/*.html` (built by `mock-b/build.py`, styles
`mock-b/b.css`). Shots: `mock-b/shots/`. Data is synthetic and matches the v2 mock: zondag 22 nov 2026, basketball
za 21 nov, HRV 46, readiness 66, right calf stiff since do 19 nov, left knee nearly gone.

## 1. The idea

Every leading app opens with a number about **last night**. GarminCoach's edge is what nobody else has: the body log,
healing over days, the journal and "what works for you". So Today is not a dashboard. It is a **short story of where your
body is**, told in one headline and four chapters that **zoom out in time**:

| Chapter | Time scale | Domain (answers the audit question) | State words (fixed set) |
|---|---|---|---|
| 1 | **Vannacht** (evening: **Vandaag**) | Slaap en herstel / Energie en stress | Op peil · Nog bezig · Achter |
| 2 | **Sinds <onset>** | Lichaam: healing | Nieuw · Op schema · Herstelt · Trager dan normaal · Bijna weg |
| 3 | **Afgelopen 7 dagen** | Belasting: "was this week too much?" | Rustig · Zoals normaal · Meer dan normaal |
| 4 | **Afgelopen 4 weken** | Conditie: "am I getting fitter?" | Fitter · Gelijk · Minder fit |

The time rail is the one visual idea that makes the five tabs one whole: each chapter is the doorway to the tab that
owns that time scale (night → **Verloop**, onset → **Lichaam**, week → **Trainingen**, month → **Verloop**), and "what
moves the story" → **Wat werkt**. Same chapter names, same words, same mini visual on every tab.

Why it is warm without guilt: the warmth comes from **personal facts** ("bij jou meestal 4 tot 6 dagen", "je knie:
bijna weg", "wat je doet, werkt"), not from illustration, mascots or streaks. Rest is a chapter outcome ("Rust past nu
goed", "Rust hoort erbij"), never a gap.

## 2. Today, screen by screen

### 2.1 Morning (`today-morning`, 393 light/dark, 1180, 1440, web 390)
1. **Context line**: sun glyph + "zondag 22 november · 07:48". Replaces the large "Vandaag" title that said nothing
   (audit §1, first read).
2. **Headline** (32 pt / 40 iPad, 750): a sentence about the body, not about the plan.
   "Je lijf is nog bezig met zaterdag."
3. **Action** (20 pt, 600): verb first, names real sports. "Beweeg vandaag rustig. Yoga of een wandeling past goed."
4. **Basis line** (15 pt): "Advies **Rustige dag** ▬▬▭▭ · gereedheid **66** · nog zonder jouw gevoel ↓". The v2 word
   scale shrinks to a word plus a 4-step tick (no longer reads as tabs, audit #3); the readiness number is visible for
   the athlete, small; the link says the check-in has not counted yet (research-layers P9).
5. **The story panel**: four chapters on a rail. Each: time label · state word (22 pt bold) · domain + › · one B1
   sentence with the fact in bold · one mini visual. The whole chapter is the tap target (one disclosure step, P2).
   - Vannacht: **sleep vs need bar** (G7), the need is a tick. HRV with its normal on wide only.
   - Sinds donderdag: **healing days strip** (one cell per day since onset, severity mark per check-in, "?" for today,
     the band "meestal weg" = your own past duration, G5) + mini front/back figure.
   - 7 dagen: **band strip** of the 7-day load against *your* normal week (no ratio, no danger zone; research 1.10).
     Day bars (yoga hollow, basketball filled) on wide.
   - 4 weken: sentence only on phone; RHR and VO2 max arrows on wide.
6. **Jouw deel**: the only input on the morning screen; two questions (energy, the open spot), one button,
   "telt mee in je advies". Collapses to one line after saving (audit #6).
7. **Jij nu, en 4 weken geleden**: slope rows (then → now) for rusthartslag, HRV, VO2 max, slaap, pijndagen, each with
   a neutral word. Takeaway: "Je bent fitter dan eind oktober: een rustiger hart en een hogere VO2 max."
8. **Wat werkt voor jou**: at most one personal association, with N and the guardrail.
9. **Last workout**: one row.

**3-second test.** iPhone fold (852 pt minus tab bar): headline, action, basis, chapters 1-2 and the word of chapter 3.
iPad/web: everything in the left column is above the fold, all four chapter words included.

**iPad 1180 / web ≥ 1100**: left = the answer (headline + story, time labels in their own column so the rail reads as a
timeline); right = **Je lijf** (large front/back figure with the marked spots, the protagonist of this concept),
Jouw deel, Jij nu vs 4 weken, Wat werkt, last workout. Web 390 = iPhone layout (same component order, audit #9).

### 2.2 Evening (`today-evening`, after ~18:00 or after the last session synced)
Positions do not move; only the sentences and chapter 1 change (research-glance #7).
- Headline "Een rustige dag, zoals je lijf vroeg." Action "Nu vooral slapen: ga rond 22:45 naar bed." Basis
  "Vannacht nodig 7 u 50 · gisteren 1 u 09 tekort" (G7 + bedtime = wake time − need).
- Chapter 1 becomes **Vandaag · Energie en stress**: Body Battery through the day with the yoga block marked (G6).
- Chapter 2 picks up the morning answer ("Je meldde vanochtend ‘beter’").
- Chapter 3 says when the week returns to normal ("zakt dinsdag terug naar je normaal").
- Jouw deel becomes the **journal moment** (chips, "Niets bijzonders", "Morgen zie je wat het met je nacht deed").

### 2.3 Data not in yet (`today-notin`, 06:52)
The story does **not** break, because three of four chapters do not depend on last night. Chapter 1 gets a dashed
hollow node and says it plainly: "Nog niet binnen. Je horloge heeft je nacht nog niet doorgestuurd. Dat gebeurt bij
jou meestal rond 07:20. Open Garmin Connect om het te versnellen." Headline: "Je nacht komt nog binnen. De rest weet je
al." Advice is labelled "voorlopig, zonder je nacht". No dashes, no empty tiles (audit #4).

### 2.4 Warming up (`today-new`, day 5)
Hollow nodes. "We leren je lijf kennen. Dag 5 van 14." Chapter 1 shows the raw value + "5 van 14 nachten";
chapter 2 invites "Voel je ergens iets? Tik het aan"; chapter 4 is **Je startpunt: VO2 max 47** ("Over 4 weken zie je
hier of je fitter wordt"). The learning period is anticipation, not an error.

## 3. Layer model (two disclosure levels, research-layers P2/P7)

| Layer | Where | Beginner reads | Athlete reads |
|---|---|---|---|
| 1 Glance | headline + action + 4 chapter words | the sentence | readiness 66 in the basis line |
| 2 Why | the same screen, scrolling: chapter sentences + minis, Jij nu vs 4 weken | "dag 4, meestal 4–6" | the slope numbers |
| 3 Data | one tap on a chapter: **Alle cijfers** (`athlete`) or a spot (`heal`) | — | receipt, bands, two load lines, VO2 max, method |

No modes. "Alle cijfers" has the **same four chapters** as a chip index (Nacht · Lichaam · Week · Conditie), so the
athlete layer is the story with numbers, not another app. It contains: readiness receipt (score, slot bar, written
sum, values vs normal table), HRV 28 nights in band, **7-day load vs average week as two lines** over daily bars
(research 1.10: no ratio zone), VO2 max 12 weeks, and a Methode note (window, source Garmin vs ours, limits).

**Healing detail** (`heal`, the USP made visible): headline "Dag 4. Bij jou meestal weg na 4 tot 6 dagen." → healing
curve (severity × days since onset, this episode bold, past episodes thin, your usual end as a band) → today's
question inline → "Wat bij jou samenvalt" (yoga → beter 4/5; basketball → stiff 3/4; guardrail + "vraag een
fysiotherapeut") → what you reported per day with context (session that day) → earlier episodes with durations.

## 4. The five tabs as one whole

New tab set: **Vandaag · Verloop · Lichaam · Trainingen · Wat werkt** (EN Today · Over time · Body · Workouts · What
works). One sentence each:
- **Vandaag**: the story (above); the only place with input prompts, and they live in "Jouw deel".
- **Verloop** (was Dagen): the same four chapters with a range control (nacht · week · 4 weken · 3 maanden); opens on
  "Jij nu vs 4 weken"; a day is a drill-down, no longer the frame (audit #7).
- **Lichaam** (promoted from a Dagboek segment): figure + every spot as a healing row (days strip), tap = healing
  detail; the journal history sits below as "Wat je bijhield", because both are what *you* told the app (audit #8).
- **Trainingen**: opens with the week chapter (band strip + day bars) and a sentence, then the list; a session row
  shows the same morning-after line as Today (one visual per concept, audit #5).
- **Wat werkt**: v2 effect cards, plus each card says which chapter it moves ("Lichaam", "Vannacht").
Names fixed everywhere: *gereedheid* (never "Waarom"), *belasting* (never ratio), *Lichaam* (never "Dagboek ›").

## 5. Audit top-10, how B answers it
1 one state → headline + 4 chapter words. 2 performing/healing → chapters 2 and 4 + Jij nu vs 4 weken + healing
detail. 3 word scale as tabs → word + tick in the basis line. 4 readouts outshout / dashes → no readout grid; missing
night = one honest chapter. 5 repetition → a spot appears once on phone (chapter 2) and twice on iPad (chapter + figure),
with the same words and the same severity mark. 6 chores → one "Jouw deel" panel, time-aware. 7 Dagen as calendar → Verloop. 8 naming →
fixed glossary above. 9 app ≠ web → one component order, web 390 = iPhone. 10 tab roots → every root opens with a
sentence + the chapter visual for its time scale.

## 6. Copy samples (NL, B1; EN mirrors)
- "Je lijf is nog bezig met zaterdag." / "Your body is still dealing with Saturday."
- "Beweeg vandaag rustig. Yoga of een wandeling past goed."
- "Je rechterkuit is dag 4 stijf. Bij jou meestal weg na 4 tot 6 dagen. Je knie: bijna weg."
- "Een kwart meer dan je normale week: 3× basketbal, 2× yoga. Rust past nu goed."
- "Je hart is rustiger en je VO2 max steeg. Wat je doet, werkt."
- "Je nacht komt nog binnen. De rest weet je al." · "Dat gebeurt bij jou meestal rond 07:20."
- "Een rustige dag, zoals je lijf vroeg." · "Nu vooral slapen: ga rond 22:45 naar bed."
- "We leren je lijf kennen. Dag 5 van 14." · "Dit is je beginpunt."
- Never: "gemist", "streak", "slecht", "blessurerisico", "Waarom ›".

## 7. Data and backend needed (mapped to audit gaps)

Proposed: one read endpoint `GET /api/today?at=<instant>` (web DTO, assembled from `OverviewQueries` + new core
services). Shape (sketch for the architect's ADR, not a contract):

```
Today {
  phase: MORNING | DAY | EVENING              // from Clock + last sleep end + last activity (new, rule in ADR)
  headline: { key, args }                     // template key + facts; text rendered by i18n, no LLM
  action:   { key, args }
  call: { level: 1..4, readiness: Int?, basedOn: [NIGHT, CHECKIN, BODY, LOAD], provisional: Boolean }
  chapters: [ Chapter ]                       // always 4, fixed order
  checkin: { done: Boolean, openSpots: [SpotRef] }
  thenVsNow: [ { metric, then: Num?, now: Num?, word } ]   // windows: 7 d now vs 7 d 4 weeks ago
  insight: Insight?                           // at most one, existing what-works effect
}
Chapter { kind: NIGHT|DAY|BODY|WEEK|FITNESS, state: WORD_ENUM | NOT_IN | WARMING_UP, sinceDate?,
          evidence: oneOf(SleepNeed, BodyBatteryDay, Healing, WeekLoad, FitnessDelta), learning: {have, need}? }
```

| Need | Gap | Source | Notes |
|---|---|---|---|
| State word per chapter + headline facts | **G1** | readiness factors/ranges (0004/0011), load, body log | Core rule table in the ADR; words fixed (§1) |
| Sleep vs need, bedtime advice | **G7** | `sleep_need_minutes`, baseline (V4) | bedtime = usual wake − need, rounded to 15 min |
| Healing per spot: days since onset, severity series, your usual duration (≥ 2 past episodes, else no band), associations | **G5** (+ what-works) | `body_log` (V7), check-ins | `GET /api/body/{part}/history`; "usual" = median of past closed episodes for part+kind |
| 7-day load vs your normal week (band), daily series, 28-day average | **G3 + G4** | `activity.training_load` | Two series in `/api/history`; band rule (here ±15 %) in ADR |
| VO2 max trend, fitness age | **G2** | `vo2_max`, `fitness_age` (stored, unused) | In thenVsNow + Alle cijfers |
| Body Battery through the day + activity blocks | **G6** | `body_battery_sample`, events (V4/V8) | Evening chapter 1 |
| Then vs now (5 rows) | G2 + G7 + G5 | 7-day means 28 days apart; pain days from body log | |
| Usual sync time ("meestal rond 07:20") | **new G13** | `sync_run` / record received-at timestamps | median of last 14 sleep arrivals; drives NOT_IN copy |
| Phase (morning/evening) | **new G14** | Clock, sleep end, last activity | Pure core function, testable with fixed Clock |
| Learning counts per chapter | existing (ADR 0011) | day counts | WARMING_UP state per chapter |

Not needed: any new composite score (research-glance "score soup"), any LLM.

## 8. Tokens and system changes vs v2 (justified)
- Kept: all v2 colour tokens, Archivo, metric shapes, severity marks, band grammar, no rings/gauges.
- **New `--rail`** (light `#C3CAD2`, dark `#3A424D`): decorative 2 px timeline; meaning is carried by the nodes
  (filled = known, dashed hollow = not in yet, ring = learning) and words, so the rail needs no 3:1.
- **Hero type** 32/40 pt 750 replaces the large title; chapter word 22 pt 700 (v2 title3 role reused).
- No new hue. Healing is ink (severity marks), so it never reads as a verdict colour.

## 9. Risks and open points
- Phone fold: chapter 4's word sits just below the fold on iPhone 393 (all four fit on iPad/web). If the panel
  insists on all four above the fold, drop the mini figure and the sleep labels on phone (≈ 70 pt).
- The headline templates need a rule table (which chapter "leads"); too many templates will feel generic.
- "Meestal weg na 4 tot 6 dagen" needs ≥ 2 closed past episodes; with fewer, say "eerste keer dat we dit volgen".
- Healing copy must stay "jij meldde"; the physio line is always present on the detail.
- Evening chapter 1 swaps the domain (night → day); test that users don't read it as a reshuffle.
