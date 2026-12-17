# GarminCoach design system v3 "Het oordeel en drie antwoorden" (binding)

- Status: **binding** for the app (KMP/Compose, ADR 0012) and the web from Level 11 (2026-11-23). It **builds on v2**
  (`../v2/system.md`): everything in v2 that this file does not replace still holds (tokens, Archivo, metric marks,
  band grammar, Compose theme mapping, IC rules). Where they differ, v3 wins.
- Source: concept A + grafts 1–7 + must-fixes 1–10 of `critique.md` (ledger §15).
- Mock (synthetic data only): `final/*.html` from `final/build.py`, styles `final/v3.css`, mark `final/cairn.svg` +
  `final/cairn-icon.svg`. Shots `final/shots/<page>-{393-light,393-dark,1180-light,1440-dark}.png`, fold check
  `today-fold-393-light.png`, mark sheet `cairn-700-*.png`. No page overflows (tool exit 0).
- Mock story: **zondag 22 november 2026**. Basketbal za 21 nov (1:32, zwaar). HRV 46 (normaal 52–71), rusthartslag 55
  (49–54), Body Battery bij wakker 61 (58–84). Gereedheid 66 → base Gewone dag, capped to **Rustige dag** by 2 signals.
  Rechterkuit stijf matig since do 19 nov (dag 4, 3 earlier episodes 5/6/5 days). Linkerknie spierpijn licht dag 2.

## 1. Principles (v2 §1 holds; these are added or sharpened)

1. **The first sentence is the answer.** Today opens with a verdict about the body (time anchor) and a verb. No card,
   no ring, no score as the headline. The number is one tap away, never gone.
2. **Three answers in the user's words**: **Presteren · Herstel · Slaap & stress**. Always this order, on every tab.
3. **One word per state.** Every state has exactly one word (§9). The verdict reuses the leading domain's word; it
   never invents a second word for the same state.
4. **Fixed positions; only words change** (time of day, missing data, learning). Nothing reshuffles.
5. **Two disclosure levels.** Today (glance + why) → a domain page, a spot, or Alle cijfers. Siblings, never nested.
6. **Jargon carries its meaning inline** the first times it appears (§9.3). Numbers stay bold; ranges live one level down on phone.
7. **No grade words, no praise for volume, no medical claims.** Associations say "een verband, geen bewijs".
8. **Identity without encoding.** The cairn is a static mark (app icon, Vandaag tab, sidebar brand). It never shows state.

## 2. Navigation

- **Tabs (iPhone, web < 700 px):** **Vandaag · Verloop · Trainingen · Wat werkt · Dagboek** (EN Today · Over time ·
  Workouts · What works · Journal). **Dagen is renamed Verloop** (graft 4): it is "how am I doing over time", not a
  calendar. Dagboek keeps `Dagboek | Lichaam` (v2). Settings stays the round button on tab roots (v2).
- **Vandaag tab icon = the cairn mark** (outline when not selected, filled when selected); other icons unchanged.
- **iPad / web ≥ 700 px:** 260 pt sidebar with the cairn + "GarminCoach", same five items. Verloop day detail and
  Trainingen keep v2's rail 76 + list 320 + detail. Content caps at **1240 px**, left-aligned beside the sidebar
  (ultrawide: same cap, no stretched lines).
- **Columns:** answers become **3 columns from 900 px**; Verloop, a healing spot and Alle cijfers go **2 columns from 900**.
- **Drill-down targets from Today:** answer row → domain page (Presteren / Herstel / Slaap & stress; sheet on
  iPhone, pushed page on web/iPad); healing line → spot page (`heal`); "Gereedheid 66 ›" and the door → Alle cijfers.
  Every domain page ends with the door to Alle cijfers.

## 3. Screen order

| Screen | Order (phone) | ≥ 900 px | Mock |
|---|---|---|---|
| **Vandaag** | 0 top line → 1 verdict → 2 three answers (+ healing line in Herstel) → 2b Past / Liever niet → 3 vragen-strip → 4 Bij jou gezien (0–1) → 5 door | verdict full width with Past/Liever niet right (ink rule); answers 3 cols; then left: strip + door, right: Bij jou gezien | `today` |
| Verloop | lede → Jij nu vs 4 weken → Per week (3 answers per week) → Per dag (sport + readiness; no past call) → day detail (v2 `day`) | left: lede + slope; right: weeks + days | `verloop` |
| Spot (healing detail) | eyebrow (part · kind · since · healing word) → "Dag N. Bij jou meestal …" → curve + Wat zie je? → today's question → Wat bij jou samenvalt + physio line → Wat je meldde → Eerdere keren (dates + days only; no notes) | left: curve + question; right: the rest | `heal` |
| Alle cijfers | receipt → Herstel rows → Slaap & stress rows → Presteren (load 7 d vs 28 d, VO2 max) → Methode | left: receipt, Herstel, Slaap; right: Presteren, Methode | `cijfers` |
| Domain pages | lede (same words as Today) → explained charts (v2 grammar) → door | 2 cols | A's `presteren` |
| Trainingen | week lede + week strip → list (row: load bar + training-effect word) → v2 workout detail | v2 | — |
| Wat werkt / Dagboek | v2, plus a lede sentence at the root; effect cards end "Vandaag? …" | v2 | — |

### 3.1 Vandaag in detail (fixed positions; states in §10)

0. **Top line**: "Zondag 22 november · bijgewerkt 07:12" (15/600 `ink2`) + settings. No large title.
1. **Verdict** (no card): eyebrow = **stair glyph + call word** (left, always both) and "Gereedheid **66** ›" (right).
   `verdict` h1: sentence 1 = body + time anchor; `verdict-act` = the verb sentence. **Because** (17, `ink2`): max 2 movers,
   each with its metric mark and bold words. ≥ 900 px: "Past / Liever niet" right of the h1 with a 2 pt ink left rule.
2. **Three answers**, one panel with hairlines. Row = domain label with mark, **word** (`answer-word`), one or two
   lines with the key number bold, a mini trend (phone 96 × 40 right; wide full column × 64), chevron; the whole row
   is the target. **Herstel** holds the **healing line** (§7). On wide each column may add one `wide-extra` line
   (Presteren: sessions and rest days this week; Slaap: 7-night debt + need tonight); phone never shows them.
2b. **Past / Liever niet** (phone: directly under the answers, on the canvas; layer 1b, it is how, not what).
3. **"N vragen voor je"** strip (§7). 4. **Bij jou gezien**: one v2 EffectCard that fits today's call, else absent.
5. **Alle cijfers en de methode ›**: labelled door with a preview of its contents.

**Fold rule (must-fix 1).** iPhone 393 × 852, default text size, inline jargon on, 2 open spots: all three answer words
are above the tab bar (mock: the Slaap word ends at ≈ 725 of the 762 pt visible; `today-fold-393-light.png`). Budget that
makes it fit: answers heading is visually hidden (kept for AT); spots are one line each on phone (part · dag N ·
healing word), detail sentence on wide only; Past/Liever niet below the answers; row padding 12/14. A change that
pushes the third word below the fold is a regression; test it in the snapshot suite.

### 3.2 Time of day (graft 3; same positions)

| Phase (backend `phase`) | Verdict | Because / Past | Presteren | Slaap & stress | Strip |
|---|---|---|---|---|---|
| MORNING (until the first session today syncs, before 18:00) | body + anchor / verb (§9.2) | movers / Past, Liever niet | week | last night vs need | questions |
| AFTER_SESSION (a session synced today, before 18:00) | same sentence 1 / "Je bewoog licht, zoals gevraagd. Rust nu verder." or `… Genoeg voor vandaag.` | today's session | "Vandaag: ▮ yoga 0:45, licht." | unchanged | Meegenomen |
| EVENING (≥ 18:00 or < 04:00) | "Je hield het licht, zoals je lijf vroeg." / "Ga rond 22:45 slapen." | ▲ Body Battery now / Slaap ("Je horloge zegt: 7 u 50 nodig"), Morgen ("Je advies komt met je slaap, meestal rond 07:30.") | today's session | word **Druk geweest** (BUSY) when stress was above your usual for the time of day; otherwise the morning word stays; content: Body Battery through the day + bedtime | Meegenomen + journal moment row |

Bedtime = `sleepStress.bedtimeAround` (ADR 0014 S18: `usualWake` − `needTonightMinutes`, rounded down to 15 min); copy says "rond", never "moet".
D81 amendment (2026-12-02, `../v4/polish-b1.md` §1 S9–S11): the evening Past row names the coming sleep with the label
"Slaap" (EN "Sleep"; was "Vannacht" / "Tonight"), its line "Je horloge zegt: {hm} nodig" (EN "Your watch says: {hm}
needed"); "Morgen" says "Je advies komt met je slaap(, meestal rond {t})." (EN "… with your sleep …").
Morning-after mentions stay in Trainingen/Wat werkt.

## 4. Tokens

**All v2 colour tokens, values and IC variants are unchanged** (v2 §4). No new hue, no ambient tint, no green = good.
v3 adds rules, verified with the v2 WCAG script (2026-11-23):

| Pair (must-fix 10) | Light | Dark | Light IC | Dark IC |
|---|---|---|---|---|
| `ink2` verdict-act on `bg` (the verdict sits on the canvas) | 7.35 | 9.51 | 10.77 | 14.78 |
| `ink3` pending word on `surface` / `bg` | 6.00 / 5.16 | 5.88 / 6.49 | 10.16 / 8.34 | 10.15 / 11.56 |
| `load` bar vs `band` (Presteren trend) | 4.61 | **8.80** | 6.47 | 9.64 |
| `sleep` / `hrv` vs `band` | 4.78 / 4.37 | 5.66 / 7.37 | 6.24 / 5.76 | 7.16 / 8.53 |
| `edge` vs `band` (stair outline, band edges) | 3.06 | 3.86 | 7.26 | 6.85 |

- **Rule: data marks are never drawn with opacity.** Concept A's 50 % past bars dropped the load bar to < 2:1 on the
  band; all bars/marks are solid, "this week / tonight" gets a 2.5 pt **ink cap** instead.
- Spacing, radii, elevation, motion: v2 §6. New: phone row padding 12/14 (answers), section gap 22.

## 5. Type (Archivo, v2 §5 roles kept; changes below)

| Role | Size / line (phone) | Wide (≥ 900) | Weight | iOS style | Where |
|---|---|---|---|---|---|
| `verdict` | 31 / 34 | 42 / 46 | 750 | largeTitle | Today h1 sentence 1 |
| `verdict-act` | 31 / 34 | 42 / 46 | 650, `ink2` | largeTitle | Today h1 sentence 2 |
| `lede` | 28 / 32 | 34 / 39 | 750 (+ 650 `ink2` tail) | title1 | tab roots, spot, Cijfers |
| `answer-word` | 23 / 26 | 26 / 30 | 720 | title2 | the three words |
| `because` | 17 / 24 | 17 / 24 | 400, bold 650 | body | because, sub |
| `answer-line` | 15 / 20 | 15 / 20 | 400, bold 650 | subheadline | answer lines, spots |

- **Retired from Today:** `largeTitle` (still used on Instellingen), `call` 28, `readout` 34, `score` 64 (score lives
  in Cijfers at 48). At AX1+ answers stack, the trend drops under the line, the verdict may wrap to 4 lines (accepted).

## 6. Glyphs and the mark

- **Stair glyph (must-fix 4).** One connected staircase silhouette (4 steps, 34 × 18 pt), a **1.5 pt ink baseline**,
  outline in `edge` on `band`, filled `ink` up to today's step; level 0 = outline only ("Advies volgt"). Steps touch:
  it is a stair, not separate signal bars. **The call word is always beside it**; never alone, never in a list
  without the word. Tested at 34, 24 (XS) and 17 pt (`states`). Spoken: "Advies: Rustige dag, stap 2 van 4".
  Steps: Rustdag 1 · Rustige dag 2 · Gewone dag 3 · Goed om te gaan 4 (ADR 0009 REST/EASY/NORMAL/GO).
- **Cairn mark (graft 6).** Three flat, slightly irregular stones, balanced, bottom widest (`final/cairn.svg`,
  24 grid, `currentColor`). App icon `final/cairn-icon.svg`: ink `#0E1116` ground, `#F2F4F7` stones, `edge` ground
  line, no gradient. Tab icon: filled = selected, 1.6 pt outline = not. **Never** state: no widths, tilt, colour per
  stone, animation. Widget frame may use it at ≥ 16 pt.

## 7. Components

| Component | Spec |
|---|---|
| **VerdictHeader** | eyebrow (StairGlyph + call word · "Gereedheid N ›" ≥ 44 pt target) → h1 `verdict` + `verdict-act` → because (≤ 2 movers, mark + bold) → optional `Note` (2 pt ink left rule, for disagreement / rest) → Past/Liever niet `dl` (wide only here). One spoken sentence (§12) as `contentDescription`/`aria-describedby`. |
| **AnswerRow** | label (mark + domain) · word · line(s) · MiniTrend · chevron; whole row is one target; spoken "Domein: woord. kern". States: normal, pending (word `ink3` 650 "Komt met je slaap", trend with dashed hollow today mark, caption "vandaag volgt" / "today follows"; D81 S2, S17), learning (raw value as word, trend without band). |
| **MiniTrend** | one visual per domain: Presteren = 6 weekly load bars on "je normale week" band (zero-based, ink cap = this week); Herstel = 7-night HRV band line (today = big ● or dashed hollow pending); Slaap = 7 sleep bars + dashed ink "nodig" rule; evening Slaap = Body Battery today (0–100, yoga block in `band`, ▲ now). |
| **HealingLine** (in Herstel) | dashed `hair` rule, then ≤ **2 spots** in served order (`lastEntryDate` desc): SeverityMark · **Part** · dag N · **healing word** (§9.1). Wide adds: the sentence ("Gisteren iets beter. Bij jou meestal weg na 5–6 dagen.") + **HealMini**. 3+ spots: "en N andere: rechterschouder ›" (must-fix 6). Tap = spot page. |
| **HealMini** (wide) | one cell per day since onset with the day's SeverityMark, today = dashed hollow until answered, "meestal weg" = `band` with dashed `edge` start over the usual end days, labels do vr za zo. Only with `typicalDays`. |
| **QuestionStrip** ("N vragen voor je", graft 5) | collapsed: bold "2 vragen voor je" + the questions with the same names and marks as the healing line ("Hoe voel je je? · ◐ Je kuit: beter?") + ink "Antwoorden". Tap expands **in place** (no sheet): energy (v2 5 words, 56 pt) + one row per open spot (Beter · Zelfde · Slechter · Weg, max 2 + "+1 plek" opens the third) + "Opslaan"; button becomes ghost "Later". Saved: ✓ "**Meegenomen:** je voelt je oké, kuit zelfde. Je advies blijft Rustige dag." + "Wijzig". Evening adds the journal-moment row. Note line: "telt mee in je advies" / night pending: "je antwoord geeft een voorlopig advies". |
| **Spot page** | §3; curve = severity (weg · licht · matig · ernstig) × days since onset: this episode 3 pt ink + SeverityMarks, earlier episodes 1.25 pt `ink3`, "meestal weg" band; today dashed hollow + "vandaag?". The question is the same record as the strip's. Physio line always present. **D81 (B17):** the question is the Vandaag track: a tap saves (same PUT), tap another to change, a failure reverts with "Niet opgeslagen · Opnieuw"; no Opslaan; today's answer stays selected ("Vandaag gemeld" retires); one line under it "Dit antwoord geldt ook op Vandaag. Tik een ander om het te wijzigen." (P3). |
| **SlopeTable** ("Jij nu, en 4 weken geleden", Verloop root) | rows Rusthartslag ◆, HRV ●, VO2 max, Slaap ■, Pijndagen ◐: then (hollow) → now (metric shape), values both sides, a neutral direction word from `direction` (lager · gelijk · hoger; korter/langer; minder/meer). Takeaway names facts, never "beter/fitter". 7-day means, 28 days apart; pain days per 4 weeks. Table semantics. |
| **WeekRow** (Verloop) | "Deze week · 16 – 22 nov" + Presteren word · "N van 7 ochtenden hersteld" · "N keer kort geslapen" (0: "nooit kort geslapen", 1: "1 keer kort geslapen", no sleep: "geen slaap gemeten"; D81 S21) (counts, no new words). **D84 (B10/B20, 2026-12-03):** under the counts one line per sport from `weeks[].sports` (at most 3, served order): "Hardlopen 3 keer · 21,4 km · belasting 312" (EN "Running 3 times · 21.4 km · load 312"; the km and load parts only when served), then "+{n} andere" (EN "+{n} more") for the rest; no sport line in a week without sessions. |
| **DayRow** (Verloop) | day · sport(s) from `performing.days[].typeKeys` or "rust" · readiness (`/api/history`) · ›. **No stair or call word**: past call levels are not served (ADR 0014, ADR 0011 U8). |
| **ReadinessReceipt** (Cijfers) | v2 receipt, **without band words**: "66 van 100", threshold strip "onder 50 · Rustige dag | 50–74 · Gewone dag | 75+ · Goed om te gaan" with an ink dot, then the cap sentence "66 geeft Gewone dag. Twee signalen buiten je normaal (● HRV, ◆ rusthartslag) maken het Rustige dag.", slot bar, written sum. *(2026-12-16, ADR 0014 S32: the cap sentence drops "buiten je normaal": "Twee signalen maken het Rustige dag." · EN "2 signals make it Easy day.")* |
| **LoadTwoLines** (Cijfers, Presteren page) | daily load bars (`load`), rolling **7-day sum** (2.25 pt ink) and **28-day average week** (1.75 pt `ink2` dashed), labelled at the right end "7 dagen 540 / gem. week 492"; kv rows incl. "Je normale week (8 weken) 400–560". **No ratio, no zone.** |
| **VO2Trend** | 12 weekly points, ink line, today big; ticks at 44/47/50; takeaway "VO2 max 47: gelijk sinds augustus." + fitness age. Change only counted at ≥ 1 point in 12 weeks. |
| **AllNumbersRow** | v2 BandRow + source pill (Garmin · onze berekening · jouw log); section heads carry the domain word ("Herstel · Nog bezig"). |
| **LearningRows** | per domain: mark + name, progress bar, "werkt al" / "5 van 14 dagen" / "5 van 28 dagen" (must-fix 8; D81 S14: recovery counts "dagen" too). |

## 8. Chart grammar

v2 §8 holds. Added: (a) **solid marks only** (§4); "now" = ink cap on bars, big metric shape on lines, dashed hollow
when pending; (b) mini trends have no axes and no numbers: the line beside them carries the number; (c) healing uses
ink SeverityMarks only, never a metric colour; (d) load is shown per week in one unit (7-day sum vs average week),
never as a ratio; (e) no chart without a takeaway sentence outside Today's minis.

## 9. Copy (NL first, B1, informal "je"; EN mirrors from `lib/i18n` / Compose strings)

Rules: sentence case, no exclamation marks, ≤ 12 words per sentence on Today. No grade words (goed/slecht/matig/
uitstekend/zwak as a judgement of the user), no "moet", "gemist", "streak", "blessurerisico", "Waarom ›". Durations
and "dag 4", "46 ms" use no-break spaces. Body copy says "je lijf", "jouw normaal", "bij jou meestal". Health: only
associations; the spot page always carries the physio line. No LLM: templates + codes + numbers.

### 9.1 State words (fixed sets; the backend sends codes)

D81 amendment (2026-12-02, `../v4/polish-b1.md` §1): sleep words name the sleep, not the night (the sleep itself
"slaap", the newest reading "vandaag", counts "dagen", the coming sleep "Slaap"; "nacht" for clock time only). Codes
and code names (`NIGHT_PENDING`, `nightPending`, `shortNights`, `NIGHTS`) are unchanged. §9.1–§9.3, §10 and §11 follow
(S1–S7, S12–S14, S17, S21).

| Code | NL | EN | Rule owner (ADR 0014) |
|---|---|---|---|
| call REST / EASY / NORMAL / GO | Rustdag · Rustige dag · Gewone dag · Goed om te gaan | Rest day · Easy day · Normal day · Good to go | ADR 0009 |
| call null + night pending | Advies volgt | Advice follows | — |
| `learning.active` / lead LEARNING | We leren je kennen | Getting to know you | ADR 0011 / 0014 S24 |
| performing BUILDING / HOLDING / LOWER / MUCH_MORE / NO_TRAINING | Je bouwt op · Je houdt vast · Rustiger dan normaal · Veel meer dan normaal · Nog geen trainingen | Building up · Holding steady · Quieter than usual · Much more than usual · No workouts yet | 0014 S3 |
| recovery RECOVERED / IN_PROGRESS / BEHIND | Hersteld · Nog bezig · Achter | Recovered · Still recovering · Behind | 0014 S4 |
| sleepStress GOOD / NEARLY_ENOUGH / SHORT / RESTLESS · EVENING: BUSY | Goed geslapen · Bijna genoeg · Korte slaap · Onrustig · Druk geweest | Slept well · Nearly enough · Short sleep · Restless · Busy day | 0014 S5 (SHORT < 85 % of need, NEARLY_ENOUGH < 90 %) |
| availability NOT_IN_YET / NO_DATA / LEARNING (state null) | Komt met je slaap · Geen slaap ontvangen · raw value as the word ("HRV 49 ms") | Comes with your sleep · No sleep received · raw value | 0014 S7 |
| Spot `healingState` NEW / IMPROVING / ON_TRACK / SLOWER_THAN_USUAL / NEARLY_GONE / UNCHANGED / WORSE | Nieuw · Gaat beter · Op schema · Trager dan normaal · Bijna weg · **Nog hetzelfde** · **Slechter gemeld** | New · Getting better · On track · Slower than usual · Almost gone · **No change yet** · **Reported worse** | 0014 S15; UNCHANGED/WORSE describe what you reported, never a diagnosis |
| severity MILD / MODERATE / BAD · kind PAIN / SORE / STIFF | licht · matig · ernstig · pijn · spierpijn · stijf | mild · moderate · severe · pain · sore · stiff | ADR 0009 |
| thenVsNow direction DOWN / STABLE / UP | lager · gelijk · hoger (slaap: korter · gelijk · langer; pijndagen: minder · gelijk · meer) | lower · same · higher (shorter/longer, fewer/more) | 0014 S16 |

### 9.2 Verdict lead rule (must-fix 2) and templates

The backend serves `verdict.lead { domain, state, part }` (ADR 0014 S8: NIGHT_PENDING, then the first qualifying
LIMITS reason in ADR 0009 order → BODY / RECOVERY / SLEEP_STRESS / PERFORMING / FEEL; nothing qualifies → LEARNING,
else RECOVERY, else SLEEP_STRESS, else NONE; `lead.session` gives "{zaterdag}"). The client only picks the template; sentence 1 uses **that domain's word** (`state`).

| Lead | NL sentence 1 | EN |
|---|---|---|
| RECOVERY IN_PROGRESS (+ HARD_YESTERDAY or a hard session ≤ 2 d) | Je lijf is nog bezig met {zaterdag}. | Your body is still recovering from {Saturday}. |
| RECOVERY IN_PROGRESS (no session) | Je lijf is nog bezig met herstellen. | Your body is still recovering. |
| RECOVERY BEHIND · RECOVERED | Je herstel loopt achter. · Je lijf is hersteld. | Your recovery is behind. · Your body has recovered. |
| RECOVERY BEHIND under NORMAL / GO, first far-off metric (ADR 0014 S8c, D83; 2026-12-03; BEHIND under EASY / REST keeps the row above) | HRV: Je HRV ligt vandaag flink onder je normaal. · RESTING_HR: Je rusthartslag ligt vandaag flink boven je normaal. · BODY_BATTERY_AT_WAKE: Je Body Battery ligt vandaag flink onder je normaal. | Your HRV is well below your normal today. · Your resting heart rate is well above your normal today. · Your Body Battery is well below your normal today. |
| RECOVERY BEHIND under NORMAL / GO, no far-off metric (all three off; S8c) | HRV, rusthartslag en Body Battery zijn vandaag alle drie minder goed. (2026-12-16, ADR 0014 S32) | HRV, resting heart rate and Body Battery are all worse today. |
| SLEEP_STRESS SHORT / RESTLESS (evening BUSY) | Je sliep kort. · Je sliep onrustig. · (Je had een drukke dag.) | Your sleep was short. · You slept restlessly. · (You had a busy day.) |
| PERFORMING BUILDING / MUCH_MORE | Je bouwt op: meer dan normaal deze week. · Je trainde veel meer dan normaal. | You're building up: more than usual this week. · You trained much more than usual. |
| BODY (+ part, `healingState`) | Je {rechterkuit} is {stijf}, dag {4}: {op schema}. | Your {right calf} is {stiff}, day {4}: {on track}. |
| FEEL, state LOW (`verdict.checkin.energy` 1/2; no `feel` object) | Je voelt je {leeg / moe}. | You feel {drained / tired}. |
| NIGHT_PENDING | Je slaap is nog niet binnen. | Your sleep isn't in yet. |
| LEARNING | Je normaal is nog niet bekend. | We don't know your normal yet. |
| NONE (no recovery or sleep state; GO/NORMAL) · NONE (REST) | Je cijfers liggen binnen je normaal. · (sentence 2 alone) | Your numbers are within your normal. · (sentence 2 alone) |

| Call | NL sentence 2 (`verdict-act`) | EN |
|---|---|---|
| GO / NORMAL / EASY / REST | Train vandaag gerust hard. · Train zoals gepland. · Beweeg vandaag licht. · Rust is vandaag je training. | Train hard today if you like. · Train as planned. · Move lightly today. · Rest is your training today. |
| pending / learning | Begin rustig: {zaterdag} was zwaar. · Doe vandaag wat goed voelt. | Start easy: {Saturday} was hard. · Do what feels good today. |
| NORMAL / GO under a RECOVERY BEHIND lead (S8c, D83): planned session today · none | Train zoals gepland; houd het rustig als het zwaar voelt. · Je kunt gewoon trainen; houd het rustig als het zwaar voelt. | Train as planned; keep it easy if it feels hard. · You can train as usual; keep it easy if it feels hard. |

**Because**: "Vooral door {mark}{mover 1} en {mark}{mover 2}." (EN "Mostly because of … and …"). Movers (2026-12-16, ADR
0014 S32: a comparative, never "normaal"): "lagere HRV", "hogere rusthartslag", "lagere Body Battery", "lagere slaapscore" (EN
"lower HRV", "higher resting heart rate", "lower Body Battery", "a lower sleep score"), "weinig energie" ("low energy"), "korte slaap" (EN "a
short sleep"; D81 S6), "zwaar {sport} {dag}", "{part} {kind}".
**Reason line in the hero** (2026-12-16, ADR 0014 S31; no full stop, trailing " ›"): "Door {mover} en {mover}" · "Ook door …" · "Niet
voluit door …" (EN "Because of …" · "Also because of …" · "Not all out because of …"); without movers "{HRV} en {rusthartslag} zijn in orde"
· "{Body Battery} lager, de rest in orde" · with only two values judged "{HRV} lager, {rusthartslag} in orde" · "{HRV} lager,
{rusthartslag} hoger" · "Ook {lagere Body Battery}" (EN "… and … look good" · "… lower, the rest looks good" · "… lower, … looks good" ·
"… lower, … higher" · "Also …"). When it stands, the "Vooral door" line is absent.
**Sign on a planned session** (2026-12-16, ADR 0014 S29): "Zwaarder dan je advies" · "Liever niet: je {onderrug}" (EN "Harder than your
advice" · "Better not: your {lower back}").
**Because link** (ADR 0014 S9a, D83; 2026-12-03): the line is ONE link to the first mover's page (Herstel at that
metric, Slaap, Presteren, the spot page; ENERGY_LOW and the state sentences: no link) with a trailing " ›" in `ink3`;
spoken label = the plain line + "Opent {page title}." with the target page's own title (Herstel · Slaap en stress ·
Presteren · the spot page's part label, e.g. "Linkerknie"); EN "Opens {page title}.".
**Disagreement** (`verdict.disagreement` FEEL_HIGHER): Note "Jij voelt je {fris}, je cijfers zeggen rustig aan.
Allebei tellen: train gerust, maar niet voluit." FEEL_LOWER: the ENERGY_LOW cap lowered the call, FEEL leads (table) and because =
"Je cijfers zien er goed uit, maar je gevoel telt mee. Daarom een stap lager." **Rest day** adds the Note "Rust telt
mee: daar word je sterker van. Geen reeks om vol te houden." **Fits** (`fits.ok/avoid` are the user's own sport types, ADR 0014 S11; never movements): "Past: {yoga},
{wandelen} …" (+ client-side generic "een wandeling" when ok is short) / "Liever niet: {basketbal}, zolang je {rechterkuit}
{stijf} is" (PATTERN) · "Liever niet: zware trainingen zoals {basketbal}" (LEVEL) · REST: "Liever niet: trainen met
belasting". `ok` empty → the Past row is absent.

### 9.3 Answer lines, jargon and other templates

| Where | NL | EN |
|---|---|---|
| Presteren | **{4} trainingen**, iets meer dan je normale week. Je conditie blijft gelijk. | **{4} workouts**, a bit more than your usual week. Your fitness is steady. |
| Herstel | **HRV {46} ms** (hoe soepel je hart varieert in je slaap): onder je normaal. | **HRV {46} ms** (how smoothly your heart rate varies in your sleep): below your normal. |
| Herstel, all three off (2026-12-16, ADR 0014 S32) | **HRV {46} ms, rusthartslag {56} en Body Battery {41}**: vandaag alle drie minder goed. | … : all three worse today. |
| Herstel page, a card's sentence when the value is inside the range but worse than the last 7 days (S32) | {56} vandaag, binnen normaal ({49–56}), maar {hoger} dan de laatste 7 dagen. | {56} today, within normal ({49–56}), but {higher} than the last 7 days. |
| Slaap | **{6 u 12}**, {1 u 18} korter dan je lijf vroeg. Stress tot nu toe {laag}. | **{6 h 12}**, {1 h 18} less than your body asked for. Stress so far {low}. |
| Evening Slaap | Stress {laag}. **Body Battery** zakte van {61} naar {31}. | Stress {low}. **Body Battery** fell from {61} to {31}. |
| Jargon one-liners | HRV: hoe soepel je hart varieert in je slaap · Body Battery: je energievoorraad, 0–100 · belasting: hoe zwaar je trainingen samen waren · VO2 max: hoe goed je lijf zuurstof gebruikt | HRV: … · Body Battery: your energy reserve, 0–100 · load: how hard your workouts were together · VO2 max: how well your body uses oxygen |
| Healing (wide) | Gisteren iets beter. Bij jou meestal weg na {5–6} dagen. · (`usual` null) De {2}e keer dat we dit volgen. (`earlierEpisodes` + 1) | Slightly better yesterday. For you it usually goes after {5–6} days. · The {2}nd time we track this. |
| Pending | Komt met je slaap · Je slaap komt hier meestal binnen rond **{07:30}**. [Nu ophalen] Staat hij nog niet in Garmin Connect? Open die app even. (no time when `expectedAround` null: "Je slaap komt hier binnen zodra je horloge hem naar Garmin Connect stuurt.", ADR 0024 §6) | Comes with your sleep · Your sleep usually arrives here around **{07:30}**. [Fetch now] Not in Garmin Connect yet? Open that app. (no time: "Your sleep arrives here once your watch sends it to Garmin Connect.") |
| Pending lines (Herstel · Slaap) | HRV en rusthartslag van je laatste slaap staan nog op je horloge. · Je laatste slaap staat nog op je horloge. · (web, sleep missing) Je horloge stuurde geen slaap door. | The HRV and resting heart rate of your last sleep are still on your watch. · Your last sleep is still on your watch. · Your watch sent no sleep. |
| Night missing (≥ 12:00) | Geen slaap ontvangen. Herstel en slaap slaan we vandaag over; de rest weet je al. | No sleep received. We skip recovery and sleep today; the rest you know. |
| Load not measured | {1} training zonder belasting-cijfer (telt niet mee). | {1} workout without a load value (not counted). |
| Learning | Nog **{9} dagen** tot we weten wat normaal is voor jou. · Over {23} dagen kennen we je normale week. · Slaap werkt meteen. | **{9} more days** until we know your normal. · In {23} days we know your usual week. · Sleep works right away. |
| No workouts | In 4 weken zag je horloge geen training. Telt mee: alles wat je horloge opneemt, ook wandelen en yoga. | Your watch saw no workout in 4 weeks. Everything your watch records counts, walks and yoga too. |
| Strip | {2} vragen voor je · Meegenomen: … Je advies blijft {Rustige dag}. | {2} questions for you · Counted: … Your advice stays {Easy day}. |

Jargon rule: the one-liner shows in the answer line during learning and for the **first 14 days** a term is shown on
Today (device counter per term), then the line drops it; it stays on domain pages and in Cijfers. No settings toggle.

## 10. States (Vandaag; all mocked in `today-*` and `states`)

| State | Look | Mock |
|---|---|---|
| Morning, data in | §3.1 | `today` |
| Night not in (`night.status` PENDING) | stair outline "Advies volgt", "Gereedheid volgt"; verdict "Je slaap is nog niet binnen." + "komt hier meestal binnen rond 07:30" + ink **Nu ophalen** (POST /api/sync, spinner then re-read) + Garmin Connect hint; "Al bekend:" movers; Presteren answers; Herstel/Slaap NOT_IN_YET (word `ink3` "Komt met je slaap", dashed today mark, "vandaag volgt"); healing line stays; strip **open** with "voorlopig advies" | `today-wait` |
| Night missing (MISSING, ≥ 12:00) | same layout; Herstel/Slaap word "Geen slaap ontvangen" (`ink3`), no pending mark | copy only |
| Learning | stair outline "We leren je kennen"; LearningRows from each domain's `availability` (Slaap werkt al · Herstel 5/14 dagen · Presteren 5/28 dagen); raw values as words; trends without band; 1 vraag | `today-new` |
| After a session | §3.2 | `states` |
| Evening | §3.2, strip shows Meegenomen + journal row | `today-evening` |
| Rest day | stair 1 "Rustdag", "Je herstel loopt achter. Rust is vandaag je training." + rest Note | `states` |
| No workouts in 28 days | Presteren "Nog geen trainingen" + what counts; flat axis, no band | `states` |
| Feel vs data | Note (data higher) or feeling leads (feeling lower) | `states` |
| ≥ 3 spots | 2 + "en N andere ›"; strip "3 vragen … +1 plek" | `states` |
| Loading / error / stale / offline | v2 §10 unchanged | v2 |

## 11. Accessibility

- **One spoken sentence per Today state** (graft 7) on the verdict: "{call}, stap {n} van 4. {sentence 1}: {sentence 2}.
  Presteren: {word}. Herstel: {word}. Slaap en stress: {word}." Each AnswerRow speaks "Domein: woord. {kern}"; pending
  "Herstel: komt met je slaap"; learning "Herstel: HRV 49 milliseconden. Over 9 dagen weten we je normaal" (D81). Mock:
  `.vh #v-spoken` + `aria-describedby`; every `states` card prints its sentence. No abbreviations in speech.
- **Grayscale card** (`states`): the morning Today in grayscale still reads, because word, metric shape, position and
  the stair carry meaning; colour is the third signal. Redo it whenever a component changes.
- Dynamic Type to AX5 (v2): answers stack, trend under the line, strip buttons wrap; nothing truncates (spot lines
  wrap; the healing word is `nowrap` as a unit). Targets ≥ 44 pt; energy ≥ 56 pt.
- Reduce Motion / Transparency / IC: v2. Strip expand = height 200 ms ease-out, crossfade only under Reduce Motion;
  focus moves to the first question.
- Keyboard (web): the strip is a disclosure button (`aria-expanded`, `aria-controls`), Esc collapses; answer rows are links.

## 12. Mapping: Compose (`mobile/ui`) + web (`frontend/components`)

| v2 component (Compose · web) | v3 | Change |
|---|---|---|
| `CallPanel` + `WordScale` (`components/CallPanel.kt` · `v2/CallPanel.tsx`, `ui/Call.tsx`) | **VerdictHeader** + **StairGlyph** | changed: word scale → stair + word; headline → two-sentence verdict; reasons → because line; "Waarom ›" → "Gereedheid N ›" |
| `ReadoutPanel` 2×2 (`Panels.kt` · `v2/ReadoutPanel.tsx`) | **AnswerRow** ×3 + **MiniTrend** | removed from Today; `MiniBandChart` kept as Herstel MiniTrend; readouts' numbers go to Cijfers |
| `CheckIn` (`Panels.kt` · `home/CheckInPanel.tsx`) | **QuestionStrip** | changed: collapsed row, expands in place, "Meegenomen" state |
| `Moment` (`TodayScreen.kt` · `journal/JournalPrompts.tsx`) | strip's evening row | changed: one row, opens the v2 MomentCard |
| `LastWorkout` (`TodayScreen.kt` · `home/LastWorkoutTile.tsx`) | — | removed from Today (lives in Trainingen; after-session line in Presteren) |
| `BodyBlock` (`TodayScreen.kt` · `home/BodyTile.tsx`) | **HealingLine** in Herstel | changed; tap → new **SpotPage** (new, `screens/journal/` · `components/body/`) |
| `LargeTitle` on Today (`Basics.kt` · `ui/PageHeader.tsx`) | top line | removed on Vandaag; kept elsewhere; new `Lede` role for tab roots |
| `EffectCard` / `EffectStrip` (`EffectParts.kt` · `v2/EffectStrip.tsx`) | Bij jou gezien | kept |
| `Receipt` + `SlotBar` (`days/Receipt.kt` · `dashboard/ReadinessCard.tsx`) | **ReadinessReceipt** in Cijfers | changed: no band word, threshold strip with call words, cap sentence |
| `BandRow` (`Charts.kt` · `ui/BandRow.tsx`) | AllNumbersRow | kept + source pill |
| `ExplainedChart`, `WatZieJe` (`Charts.kt` · `v2/*`) | domain pages, Cijfers | kept |
| `DaysScreen` / `DayList` / `DayDetail` (`screens/days` · `dashboard/*`) | **Verloop** root (SlopeTable, WeekRow, DayRow without call) + day detail | changed: rename tab, new root; day detail kept |
| `Navigation` / `GcIcons` (`components/Navigation.kt`, `icons/GcIcons.kt` · `ui/AppShell.tsx`, `ui/Icons.tsx`) | tabs + cairn | changed: label Verloop, Vandaag icon = cairn, sidebar brand |
| `WarmingUp` (`Panels.kt`) | **LearningRows** | changed: per domain counts |
| `SeverityMark`, `MetricMark`, `TrendSquares` (`Marks.kt`, `Charts.kt` · `v2/Marks.tsx`) | HealMini, curve | kept; HealMini new |
| — | **LoadTwoLines**, **VO2Trend** | new (`Charts.kt` · `v2/`) |

## 13. Data needed (ADR 0014 as committed: `GET /api/status` + `GET /api/healing/{part}`)

> **The final ADR 0014 (main f5185ae) is authoritative for field names and codes.** It serves baseLevel, todaySessions (with start/end), days[].typeKeys, intensityMinutes7d, Spot.days[] and Verloop weeks[]; where a fallback below assumes one of these is missing, use the served field instead.

Today = `/api/status` + `/api/home` (chores) in parallel; after a write both are re-read. Codes + numbers only; the
lead, the words and the disagreement are computed in the backend once, the client only maps codes to templates.

| Element | ADR 0014 field(s) |
|---|---|
| Top line, phase | `lastSyncedAt`, `phase` |
| Stair, call, receipt | `verdict.call` (ADR 0009 verbatim), `step`, `baseLevel` (cap sentence), `readiness`, `provisional` |
| Verdict, because | `verdict.lead { domain, state, part, session }`, `verdict.because[≤2]` (ADR 0009 reasons) |
| Past / Liever niet | `verdict.fits.ok/avoid` { typeKey, intensity, because, part, kind } |
| Strip, disagreement | `verdict.checkin { done, energy, spotAnswers }`, `verdict.disagreement` |
| Night pending / missing | `night.status`, `expectedAround` (arrival **here**), `yesterday { stressAvg, stressLevel, bodyBatteryEnd, bodyBatteryEndAt }`; "Nu ophalen" = `POST /api/sync` |
| Learning | `learning`, per-domain `availability { status, have, need, unit }` |
| Presteren | `performing.state`, `sessions7d`, `load7d`, `normalWeek`, `weeks` (9, client shows 6), `todaySessions[]`, `days[56] { typeKeys, acute7d, chronic28dWeekly }`, `vo2max`, `fitnessAge`, `mix28d`, `intensityMinutes7d`, `sessionsWithoutLoad7d` |
| Herstel + healing line + HealMini | `recovery.state`, `keyMetric`, `metrics[3]`, `spots[] { part, kind, severity, day, healingState, usual, earlierEpisodes, answeredToday, days[] }` |
| Slaap & stress | `sleepStress.state`, `night`, `last7`, `debt7dMinutes`, `stress`, `bodyBattery { latest, today[] }`, `needTonightMinutes`, `usualWake`, `bedtimeAround`; evening yoga block = `performing.todaySessions[]` |
| Bij jou gezien | `effectOfTheDay.card` + `points[]` |
| Spot page | `/api/healing/{part}`: `open`, `reports[] { …, sessionsThatDay }`, `past[]`, `usual`, `patterns` |
| Verloop | `thenVsNow[5]`, `weeks[8] { performingState, recoveredMornings, judgedMornings, shortNights, nights }`, days from `/api/history` + `performing.days` |

**Not served, so the design does without it:**
- **Past call levels** (Verloop days): DayRow shows sport + readiness, no stair or call word.
- **Notes on past episodes** (the body log stores none): Eerdere keren shows dates and days only ("12 – 16 augustus · 5 dagen").
- **Movements** ("Springen"): Past / Liever niet name the user's own sport types; generic "een wandeling" is client copy.
- **The watch's own upload time**: pending copy names when the night usually reaches GarminCoach and offers "Nu ophalen".

## 14. Banned looks (v2 §14 holds) and new anti-patterns found this round

- A **score or number as the headline** of a "how am I doing" screen; a **signal-bar** glyph for a day call; a
  **state-encoding mascot/object** that needs a legend; **opacity-faded past data** on a band (fails 3:1).

## 15. Ledger (critique must-fixes and grafts)

| # | Fix | Where |
|---|---|---|
| 1 | Three words above the 393 fold | §3.1 fold rule; `today-fold-393-light.png` |
| 2 | One word per state + lead rule | §9.1, §9.2 |
| 3 | Jargon inline; ranges to domain pages on phone | §9.3; `today`, `today-new` |
| 4 | Stair = connected steps + baseline, word always beside, XS tested, spoken | §6; `states` |
| 5 | No grade words (receipt without "Matig"); Presteren never praises | §7 Receipt, §9; `cijfers`, `verloop` |
| 6 | ≤ 2 spots + "en N andere" in line and strip | §7; `states` |
| 7 | After-session, evening, no workouts, Rustdag, disagreement mocked | §10; `today-evening`, `states` |
| 8 | Learning per domain (1 / 14 / 28) | §7 LearningRows; `today-new` |
| 9 | Attraction: HealMini + wide extras, one dominant 42 pt verdict on iPad | §7; `today-1180-light` |
| 10 | Contrast verified, solid marks | §4 |
| G1–G7 | voice, healing page, phase, slope on Verloop, strip, cairn mark, spoken sentence + grayscale | §9.2, §7, §3.2, §3, §7, §6, §11 |
