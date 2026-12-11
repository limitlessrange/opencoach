# Concept C: "Het steenmannetje" (one state you can see)

Level 11 design v3, designer C, 2026-11-23. Mock: `mock-c/` (`today.html`, `states.html`, `tabs.html`, `athlete.html`,
shared `cairn.js` + `c.css`), shots in `mock-c/shots/`. All numbers are synthetic. Mock date: **maandag 23 november
2026**. Last heavy session: Basketbal **za 21 nov**, 1:32. Readiness **66** (Rustige dag). Right calf (rechterkuit) logged since **vr 20 nov**.

## 1. The idea

The user's complaint is "I'm not attracted, and I can't find out how I'm doing". v2 answers with text and four equal
readouts. Concept C gives Today **one object you recognise from across the room**: a **cairn** (*steenmannetje*) of three
stones, one per domain the user named. You can read it in a second:

- **Bottom stone: Slaap & stress.** This is your base.
- **Middle stone: Herstel.** Includes healing, from the body log.
- **Top stone: Presteren.** Fitness and training trend.

A cairn only stands if the base carries what sits above it. That is the coaching message: fitness is built on
recovery, and recovery is built on sleep. On a good day the stack is wide and solid. On a day like today the top stone
is **wider than the stone under it and hangs skew**, so the beginner sees "careful today" before reading a word. The
call ("Rustige dag") is the sentence beside it. Nothing about the object is borrowed: it is not a ring, a dial, a gauge,
a battery or a blob. Its stones are slightly irregular, so it looks hand-made, not like a template.

It becomes the app's identity. It is the Vandaag tab icon and appears at L / M / S / XS size on every tab (§4), so the
five tabs read as one product.

## 2. The object's grammar (binding if C wins)

| Channel | Meaning | Values |
|---|---|---|
| **Position** (fixed) | which domain | bottom Slaap & stress · middle Herstel · top Presteren. Never reorders |
| **Hue** (identity only, v2 §4) | which domain | sleep `--sleep` blue · herstel `--hrv` teal · presteren `--load` ochre. Never good/bad |
| **Width** (3 steps, no false precision) | state today vs your normal | full 100 % · mid 70 % · low 46 % of the tier width (150/128/106) |
| **Fill** (redundant with width) | same | solid = op peil / goed · 32 % tint + edge = nog bezig / kort · outline only = achter / onrustig / veel meer dan normaal |
| **Overhang + 4° tilt** | the day's overall call | a stone wider than its base (+6) shifts sideways and tilts: "your base is too small for this". Derived, never set by hand |
| **Chip** (V-notch cut from the top edge) | a body-log spot is open (healing) | on the Herstel stone. Severity shows as the v2 SeverityMark in the label, never on the stone |
| **Dashed outline** (mid width, `ink3`) | not in yet | that stone is unknown. No tilt is computed from an unknown stone |
| **Dotted outline, fills from the left** | warming up | fill = nights collected / nights needed (14 sleep, 21 HRV, 28 load) |
| **Ground line** (`edge`) | "you stand here" | L and M only |

Colour-blind check: `states-*` card 6 renders the object in grayscale. State is still carried by width, fill and tilt,
and position carries identity (v2 §4 rule: rhr/bb/load collapse is irrelevant here, because no two stones need hue to
be told apart). Every instance has an `aria-label` that says it in words: "Rustige dag. Presteren: bouwt op. Herstel:
nog bezig, rechterkuit. Slaap en stress: kort." Motion: when the morning sync lands, the stones settle once (≤ 200 ms
crossfade + width). The object never animates idly. Under Reduce Motion it does a crossfade only.

**Stone states map onto words** (research-layers §4):
- Slaap & stress: Goed / Kort / Onrustig, from sleep vs sleep need, plus yesterday's stress against your normal.
- Herstel: Op peil / Nog bezig / Achter. The rule is in the Methode box: HRV, RHR and Body Battery against the
  28-night band (ADR 0011).
- Presteren: Bouwt op / Houdt vast (both full), Zakt terug (mid), Veel meer dan normaal (low). From 7-day vs 28-day
  load, with the VO2 max direction as a ▲/▼ next to the word.
- The **call** (ADR 0009, unchanged levels) stays the first text. The object shows *why* that call came out.

## 3. Vandaag, screen by screen (`today-393-*`, `today-1180-*`)

Order, the same on iPhone, iPad and web:
1. **Date line** "maandag 23 november · bijgewerkt 07:12" plus settings. The big "Vandaag" title is gone (audit §1:
   it says nothing).
2. **State panel** (first read):
   - the call word **"Rustige dag"** at 34 pt (44 on iPad), then the action "Beweeg, maar hou het licht. Yoga past
     goed; basketbal vanavond liever rustig."
   - one "because" line naming at most two movers.
   - the **cairn with direct labels**. Each stone has a dotted leader to its domain name, word and one reference
     ("6 u 10 · normaal 7 u 20").
   - a bottom row "Gereedheid **66** van 100 · onze score — Alle cijfers ›".
   This is levels 1 + 2 of research-layers P2: the glance and the why on one screen.
3. **"2 vragen voor je"**: the check-in collapsed into one strip with one button. Once answered it reads "Meegenomen in
   je advies". This fixes chores in the reading flow (audit #6).
4. **Afgelopen 7 dagen**: seven S-cairns with day and workout ("rust" counts, P11). The sentence below: "4 trainingen
   en 2 rustdagen. Rust telt mee." This answers "was the week too much?" with the same object, not with a new chart.
5. **Hoe gaat het · 4 weken**: one row per stone, with a sentence and a small honest chart:
   - "Je wordt fitter." (VO2 max dots)
   - "Je kuit heelt zoals meestal." (severity marks per day, today pending)
   - "Deze week korter geslapen." (bars in the band)
   This answers "fitter?" and "healing?" (audit Q5, Q9, Q10).
6. **Wat werkt voor jou**: at most one personal effect, with N and the guardrail.

iPad / web ≥ 1100: sidebar, and left 1.45 : right 1. Left = state panel, questions, week. Right = 4 weeks, wat werkt.
The cairn scales 1.35× and carries the most visual weight, so no other big numerals compete with it (fixes audit #4).
Below 1100 it is one column in the same order.

**No morning data yet** (`states` card 4): the stack still stands. Presteren is known from history and stays solid.
Slaap and Herstel are dashed, labelled "Nog niet binnen" with yesterday's value. The headline is "Je nacht is nog niet
binnen", plus one ink-rule line "Gegevens van gisteren 22:10. Open Garmin Connect om te syncen." No dashes and no empty
tiles. **Warming up** (card 5): the headline is "We leren je kennen". Each stone fills from the left with "5 van 14
nachten", and raw values show from day 1 (P8).

## 4. The other tabs (one sentence each)

- **Dagen** (`tabs-*`): each row is S-cairn + call word + readiness + why. A scan down the list shows your weeks as a
  landscape of stacks. A day detail opens with the M-cairn and three sections in stone order (fixes audit #7: Dagen
  becomes "how was I").
- **Trainingen** (`tabs-*`): a weekly load bar strip as the header sentence's evidence, and each workout shows **the
  morning before → the morning after** as two S-cairns ("Herstel van op peil naar nog bezig; bij jou meestal 2
  ochtenden"). This is one visual for the morning-after concept everywhere (audit #5), and the slope plot stays in the
  workout detail.
- **Wat werkt**: every effect card carries the glyph of the stone it moves ("helpt je herstel"). Filtering by stone
  replaces the abstract kind chips.
- **Dagboek / Lichaam**: an open spot = the chip on the Herstel stone. The Lichaam row on the spot shows the healing
  curve from the athlete layer, under one name, "Lichaam", everywhere (audit #8).
- **Widget / lock screen**: the XS cairn + call word. The tab icon for Vandaag is the cairn outline.

## 5. Layer model (two disclosure levels, NN/g)

| Layer | Where | What |
|---|---|---|
| 1 · glance (0 taps) | state panel | call word + action + cairn + the word per stone |
| 2 · why (scroll, same screen) | labels, because line, 4 weeks, week | one reference per stone, the 2 movers, trend sentences, healing day N of usual |
| 3 · numbers (1 tap on a stone or "Alle cijfers") | sheet on iPhone, full view on iPad/web (`athlete-*`) | M-cairn with the tapped stone highlighted (others 28 %); readiness receipt (written sum, slot bar); band rows per metric with points; **healing curve** (this episode vs your earlier episodes of that part); **7 d vs 28 d load as two lines, no ratio zone** (Impellizzeri); VO2 max 12 weeks + fitness age; **Methode** naming the stone rules, window, source |

No modes. Numbers are never removed, only placed one level lower. The readiness number stays on layer 1 in small type.

## 6. Copy samples (NL, B1, je-form)

- Call + action: "Rustige dag. Beweeg, maar hou het licht." · "Goed om te gaan. Speel gerust voluit vanavond." ·
  "Rustdag. Rust vandaag. Wandelen of rustige yoga mag."
- Because: "Je conditie staat, maar je basis is vandaag smal: een korte nacht en je kuit is nog bezig."
- Stones: "Kort · 6 u 10 · normaal 7 u 20" · "Nog bezig · HRV laag · ◐ kuit dag 4" · "Bouwt op ▲ · meer dan in oktober".
- Healing: "Je kuit heelt zoals meestal. Dag 4; bij jou duurt dit meestal 5–7 dagen."
- Week: "4 trainingen en 2 rustdagen. Rust telt mee: daar bouw je op."
- Not in yet: "Je nacht is nog niet binnen. Presteren weten we al; slaap en herstel volgen zodra je horloge synct."
- Warming up: "We leren je kennen. Je cijfers zie je al. Wat normaal is voor jou weten we over 9 nachten."
- Morning after: "Herstel van op peil naar nog bezig. Bij jou meestal 2 ochtenden."
- EN: "Easy day · Move, but keep it light." Stones: Sleep & stress / Recovery / Performing.

## 7. Audit top-10, fixed how

1. One state: the cairn plus the call. 2. Performing and healing exist: as stones, as 4-week rows, and in layer 3.
3. Level strip removed: the call is a word and the tilt shows it. 4. No readout grid: the object leads, and missing data is a
dashed stone. 5. One visual per concept: cairn = state, chip = spot, cairn pair = morning after. 6. Chores are one strip.
7. Dagen = a history of cairns. 8. One name per concept: Herstel, Presteren, Slaap & stress, Lichaam, Gereedheid.
9. App and web render the same component from the same order. 10. Every tab root opens the same way: sentence + the
object (Dagen, Trainingen, Wat werkt).

## 8. Data and backend needed (maps to audit gaps)

Proposed: one new read endpoint `GET /api/status?date=YYYY-MM-DD` (or a `status` field on `/api/home`). It is pure core
logic over existing ports, deterministic and documented in a new ADR. Shape:

```json
{ "date": "2026-11-23", "call": "EASY", "readiness": 66, "dataAsOf": "2026-11-23T07:12:00+01:00",
  "domains": [
    { "domain": "SLEEP_STRESS", "level": "MID", "word": "SHORT", "reference": { "sleepMin": 370, "needMin": 440 },
      "availability": "READY" },
    { "domain": "RECOVERY", "level": "MID", "word": "RECOVERING", "drivers": ["HRV_BELOW", "BB_BELOW"],
      "openSpots": [{ "part": "right_calf", "severity": "MODERATE", "day": 4, "typicalDays": [5, 7] }],
      "availability": "READY" },
    { "domain": "PERFORMING", "level": "FULL", "word": "BUILDING", "trend": "UP",
      "reference": { "load7d": 640, "load28dWeekly": 560, "vo2max": 48, "vo2max4wAgo": 47 }, "availability": "READY" } ],
  "movers": ["SHORT_SLEEP", "OPEN_SPOT"] }
```

`level` ∈ FULL/MID/LOW. `availability` ∈ READY / NOT_IN_YET (with `lastValue`, `expectedAround`) / WARMING_UP (with
`have`, `need`). The overhang is computed in the UI from the levels, never stored. Same shape per day for lists (G1).

| Gap | Used for | Note |
|---|---|---|
| **G1** daily status | the cairn everywhere | above. History: `GET /api/status?from&to` for Dagen and the week strip |
| **G2** VO2 max / fitness age | Presteren ▲, 4-week row, layer 3 | data already stored, unused |
| **G3/G4** week + load series | week strip sentence, 7 d vs 28 d lines, Trainingen header | `loadDay`, `acute7d`, `chronic28d` in `/api/history` |
| **G5** healing per spot | chip, "dag 4, meestal 5–7", healing curve | aggregate `body_log` episodes per part |
| **G7** sleep vs need | Slaap & stress word + reference | `sleep_need_minutes` stored (V4) |
| **G6** stress through the day | Slaap & stress stone (yesterday's stress); layer 3 curve | Body Battery samples first |
| G8, G9, G10 | layer 3 only | not needed for the object |

Thresholds (which HRV/RHR/BB mix = MID) belong in the ADR, checked against real data before freezing.

## 9. Risks and open points

- **Metaphor literacy**: "skew = careful" must be confirmed with a non-athlete reader. The words carry it anyway.
- **Ochre top stone in light mode** (`#875F00`) reads brownish. It passes contrast (5.73) but may feel heavy. Option:
  a lighter ochre fill + `load` edge.
- Three-step widths will hide small changes. That is deliberate (no false precision), and the numbers are on layer 3.
- Compose: the stone paths and the mask notch are simple `Path`s, and labels are `Text` over the canvas (v2 §11), so
  Dynamic Type works. At AX3 the labels move under the cairn as a list in stone order.
- The athlete mock at 393 shows Herstel and Presteren on one scroll for review. In the build, the segmented control
  switches between them.
