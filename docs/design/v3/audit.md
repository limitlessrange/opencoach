# Level 11 audit: the current app + web as a whole (design v2 "Instrument")

_UX audit, 2026-11-23. Input: the user's feedback in `agent-os/specs/2026-11-23-0930-how-am-i-doing/plan.md`, the v2
shots (`docs/design/v2/final/shots/`, `docs/design/v2/web-shots/`), one real iPad Today screenshot from the user (only
its structure is described here, no values), `docs/design/v2/system.md`, ADRs 0004/0007-0011/0013, `frontend/lib/api.ts`,
the Flyway schema and `agent-os/product/garmin-api-research.md`. No stub stack was run; the shots were enough._

**Short version.** v2 is well made at the level of each block, but Today is a **list of blocks with equal weight**.
The answer to "how am I doing" is split across four places (call tabs, readiness behind "Waarom", four readouts,
the check-in), and there is **no "doing" at all**: nothing on any screen says whether you are getting fitter or whether a
sore spot is healing. Those are the user's own words ("performing, healing"), and both are missing.

---

## 1. The first 10 seconds on Today

### iPhone (393, `today-393-*`)
1. **First:** the large title "Vandaag" and date. It is the biggest text on the screen, and it says nothing.
2. **Second:** the 4-step level strip (Rustdag / Rustige dag / Gewone dag / Goed om te gaan). It is set in small grey
   text with an underline, so it reads like **tabs** you can switch, not like a verdict. On the real iPad the user's
   eye lands on it first, because it is at the top of the card.
3. **Third:** the headline ("Beweeg vandaag, maar hou het rustig."). This is the actual answer, but it sits under a
   label ("Advies voor vandaag") and the tab strip, so it comes third.
4. Then three reason lines, each using a different glyph (dot, bar, body icon). These are three visual languages in
   three lines.
5. The readiness **number**, the one thing an advanced athlete looks for, is hidden in the "Waarom: gereedheid 66 …"
   row at the bottom of the card, in body text.
6. Below the fold: 2x2 readouts, the check-in, the last training, Lichaam and a journal moment. That makes **seven
   sections with the same card style and the same heading size**. No section is "the summary" and none is "the
   details".

**Where "how am I doing" gets lost:** the call answers "what should I do today", not "how am I doing". "Doing" means
the state (recovered or not), the direction (fitter, flat, overreaching), healing (spots getting better or worse) and
the day so far (stress, Body Battery now). The state is scattered across the call, the readouts and "Waarom". Direction,
healing and the day so far do not appear on Today at all ("Vandaag tot nu toe" lives on Dagen).

### iPad (1180, stub + user's real screen)
- Two columns, 1.15 : 1. The left column (call + check-in) and the right column (four readouts) **compete**. The
  readouts have the biggest numerals on the screen (48 pt) and four colours, so they win over the call headline.
- **Real data, morning sync not complete:** in the user's screenshot, three of the four readouts show an em dash with
  a sparkline and a grey band. The biggest and most colourful block on the screen is mostly empty. "Nog niet binnen"
  is in the code, but at a glance it reads as "the app is broken". The call still shows a level, and a reader cannot
  tell which parts it is based on.
- **The same sore spots appear three times** on one screen: as a reason in the call, as check-in questions in
  "Jouw ochtend" and as the Lichaam card (it ran below the fold in the real screenshot). They use three styles and three
  wordings ("heeft nog spierpijn (sinds za)", "· spierpijn sinds za", "2 plekken gemarkeerd").
- The check-in takes up most of the left column. It is an *input* task, and it sits where the *answer* should continue.
- The real screen shows the call driven mainly by load. The load ratio is explained in a reason line with a ratio and a
  safe limit ("keer je normale, veilig tot …"). That is jargon for a beginner and too little for an advanced athlete
  (it gives no trend and no 7/28-day numbers).

### Web phone (390, `web-shots/today-390-*`)
- It is the same as iPhone, plus a "Bijgewerkt" stamp in the header. But the web Today has **extra and different
  blocks**: "Gisteren: heel ontspannen … Wat was het?" as a collapsed row (iPhone shows the full chip moment),
  a separate "Dagboek" row, and a "Wat je lichaamslog laat zien" card (on the iPhone this lives on Lichaam). App and web
  have the same order on paper but are **not the same Today**.
- The empty states are weak: "Geen plekken om te checken" is the first line of the check-in, a disabled grey
  "Energie opslaan" button, and "Patronen verschijnen hier zodra …". On a quiet day, a third of the page tells you what
  is *not* there.
- The stub names leak through ("Stub basketball", and every workout has the same amber bar), which makes it hard to
  judge the real look. Use realistic stub names.

### What feels fragmented between tabs
- **One concept with several names.** Lichaam is a tab segment inside Dagboek, the Today card "Lichaam" links to "Dagboek ›",
  and the journal page has a "Lichaam" row at the bottom. Readiness is called "gereedheid" (Dagen), "Waarom" (Today)
  and is the number in the Dagen list.
- **One concept with several visuals.** The morning after a session appears as a sentence (Today), a slope chart and
  a table (Workout), a dot strip (Wat werkt) and the "Vanochtend: HRV 12 ms lager" line. The trend appears as a
  sparkline (Today), an explained chart (Dagen HRV), small multiples (Dagen 14 nights) and "Trends in woorden" (text). The
  frequency appears as square strips in two variants (Dagboek "Hoe vaak", Lichaam day squares).
- **Jouw ochtend exists twice.** It is an input block on Today and a read-only summary on Dagen with a different layout.
- **Dagen is the real "how am I doing" page,** with the receipt, HRV trend, 14 nights, so far today and trends in words. But
  it is named and framed as a calendar ("zondag 22 nov" + arrows), and it is the second tab. Users will not look there
  for "how am I doing".
- **Dead ends.** Trainingen is a flat list with a type filter, no week or load summary, and every row looks the same.
  Wat werkt has no route back to "so what for today". "Trends in woorden" are not tappable. No screen has a week
  level.
- **Inconsistent hierarchy.** Each tab opens differently: Today with a call card, Dagen with a date stepper and a receipt,
  Trainingen with a table, Wat werkt with filter chips and a legend, Dagboek with a segmented control and a date toggle.
  There is no shared "headline sentence first" on the tab roots, although principle 1 asks for exactly that.

---

## 2. Questions athletes ask, and can we answer them now?

B = beginner, A = advanced. Taps are counted from opening the app.

| # | Question | Who | Answer now? | Where, taps | Clarity |
|---|---|---|---|---|---|
| 1 | How am I doing today? | B+A | Partly | Today call, 0 | Answers "what to do", not "how I am". No single state word |
| 2 | Am I recovered? | B+A | Partly | Readouts 0 (scroll); receipt on Dagen, 1 | Four "onder/boven normaal" words; the summary is the readiness number, which is hidden |
| 3 | Why is today a rest/easy day? | B | Yes | Call reasons 0, "Waarom" 1 | Good, but mixed glyphs and load jargon |
| 4 | What's my readiness number and what makes it up? | A | Yes | Dagen receipt, 1 | Clear and honest; not on Today |
| 5 | Am I getting fitter? | B+A | **No** | n/a | VO2max and fitness age are synced and stored but not in any endpoint or screen |
| 6 | What's my VO2max trend? | A | **No** | n/a | Same as 5 |
| 7 | Was this week too much? | B+A | Weak | Load ratio as a number in the receipt (Dagen, 1) and in the call | No week view, no 7-day vs 28-day load picture, no weekly total |
| 8 | How did my week go? (sessions, sleep, load) | B+A | **No** | n/a | No week summary anywhere |
| 9 | Is my sore hip/calf healing? | B+A | Partly | Lichaam: day squares + "beter/hetzelfde", 2 taps (Dagboek → Lichaam) | Ten tiny squares; no "getting better since X, about N days usually" |
| 10 | How long does a sore spot usually last for me? | A | **No** | n/a | `body_log` has the history; nothing aggregates the duration per part |
| 11 | How did I sleep, and was it enough? | B | Partly | Readout 0; stages, sleep need and feedback on Dagen | Sleep need (stored, V4) is not compared on Today |
| 12 | How stressed am I today / through the day? | B | Weak | Dagen "Vandaag tot nu toe": a single stress number, 1 | No curve; Body Battery samples exist but no stress curve on any screen |
| 13 | How hard was yesterday's session, and has my body absorbed it? | A | Yes | Workout page, 1-2 | Very good (sentence, zones, morning-after slope) |
| 14 | What helps me recover? | B+A | Yes | Wat werkt, 1 | Strong USP; the legend card is needed because the chart is novel |
| 15 | Am I doing enough (intensity minutes, steps)? | B | Weak | Steps on Dagen, 1; intensity minutes are in the contract but I did not find them on any screen | No weekly 150-minute progress |
| 16 | Does how I feel match what Garmin says? | B+A | Partly | Dagen "Jouw ochtend" (you vs measurements), 1 | One line per day; no trend of agreement |
| 17 | Is my resting HR / HRV trending the right way? | A | Partly | Dagen HRV chart 1 + range chips; "Trends in woorden" | HRV only; other metrics only in 14-night multiples or as text |

**Summary:** today's *recovery state* and *session response* are answered well (with taps). *Performing* (5, 6, 7, 8,
15) and *healing over time* (9, 10) are not answered. *Stress through the day* (12) is a single number.

---

## 3. Gap list (data/functionality needed)

Effort = backend guess (S < 1 day, M = 1-3 days, L = > 3 days), including contract, stub and tests.

| # | Gap | Data source | Backend | Value |
|---|---|---|---|---|
| G1 | **Daily status summary**: one state word per domain (Herstel, Belasting, Slaap, Lichaam, Fitheid), each with a direction, for a "how am I doing" header | Existing: readiness factors + ranges (0004/0011), load (0004), body log (0009); fitness from G2 | M (pure core over existing services; new `/api/home` field or `/api/status`) | **Highest**: this is the central answer |
| G2 | **Fitness trend**: VO2max (+ precise) over 12 weeks/1 year, fitness age vs chronological age | `vo2_max`, `fitness_age` tables (synced since V1, **unused**) | S-M (extend `/api/history` with `vo2max`, add a fitness-age snapshot) | High: "am I getting fitter" |
| G3 | **Weekly summary** (this week vs your normal week): sessions per type, load total, intensity minutes vs goal, average sleep/HRV, sore spots opened/closed; plus a one-sentence verdict (fitter / steady / careful, usp #4) | `activity.training_load`, `daily_summary.intensity_minutes_*`, `sleep`, `hrv`, `body_log` | M | High: "was this week too much", a weekly return ritual |
| G4 | **Load picture**: daily load bars over 4-6 weeks with the 7-day acute and 28-day chronic lines, instead of a bare ratio | `activity.training_load` (ADR 0004 already computes acute/chronic) | S (series in `/api/history`: `loadDay`, `acute7d`, `chronic28d`) | High for A; explains "why rest" to B |
| G5 | **Healing progress per sore spot**: severity curve since the onset, days open, your typical duration for this part/kind, "usually gone after N days" | `body_log` (V7) history | M (core aggregation; new field on `Body` or `/api/body/{part}/history`) | High: the "healing" word in the feedback |
| G6 | **Stress and Body Battery through the day**: an intraday curve with relax/stress moments marked | `body_battery_sample` (V4), `journal_moment` / `body_battery_event` (V8); stress per-sample arrays: check the stored `stress.raw` (not found as a named field in the flattened spec) | S for Body Battery (samples stored), M if stress samples must be parsed | Medium-high: "sleep/stress" in the goal |
| G7 | **Sleep vs need**: last night vs Garmin's sleep need and your baseline, with a 7-night debt | `sleep_need_minutes`, `sleep_need_baseline_minutes` (V4) | S | Medium: beginner-friendly "did I sleep enough" |
| G8 | **Intensity minutes this week** vs the goal (WHO 150) | `daily_summary.intensity_minutes_*` | S (already on `/api/dashboard`; a 7-day sum) | Medium: beginner motivation without streaks |
| G9 | **Feel vs sensor agreement over time** (usp #2 after ~20 check-ins) | `morning_checkin` + readiness | M | Medium: differentiator for A |
| G10 | **Training effect labels** per session (e.g. "tempo", "base") and a weekly mix | `activity.raw` `trainingEffectLabel`, `aerobicTrainingEffectMessage` | S (parse into a column, new migration) | Medium: "what kind of training did I do" |
| G11 | **Recovery HR after sessions** as a fitness signal | `activity.raw` `recoveryHeartRate` | S-M | Low-medium (A only, sparse) |
| G12 | Respiration / SpO2 during sleep as an "illness early warning" | sleep `raw` (respiration, SpO2 if the device supports it), `spo2acclimation` endpoint (not synced) | M-L, device dependent | Low now; associations only, no medical claims |

Not available from the Personal API (confirmed): Garmin Training Status, Training Readiness, recovery time and acute
load as Garmin reports them. G1-G4 compute our own transparent versions, which fits the USP ("receipts").

---

## 4. Top 10 coherence problems, ranked

1. **No single "how am I doing" state.** Today leads with a directive (what to do), and the state is spread over the
   level strip, the readouts and a hidden readiness number. There is no glanceable answer per domain (recovery, load,
   sleep, body, fitness).
2. **"Performing" and "healing" do not exist as concepts.** No fitness trend, no week, no healing curve, although the
   data is mostly stored (VO2max, fitness age, load, body log).
3. **The level strip reads as tabs.** Four grey labels with an underline look interactive and are the first thing the
   eye hits on iPad; the verdict itself (the headline) comes third.
4. **The readouts outshout the answer.** On iPad and web the 2x2 block has the biggest numerals and four colours.
   When morning data is missing, it becomes a wall of dashes and makes the whole screen look broken.
5. **Repetition without a hierarchy.** Sore spots appear three times on Today, the morning-after response appears four
   ways across tabs, and "Jouw ochtend" exists in two different forms. Each repeat uses its own wording and glyph.
6. **Today mixes answers and chores at equal weight.** Check-in buttons, journal chips and empty-state hints take most of
   the screen, and they are input tasks placed in the reading flow. A beginner sees forms, not an answer.
7. **Dagen holds the best explanation but is framed as a calendar.** The receipt, trends and "so far today" sit
   behind a date stepper on tab 2, so "how am I doing" is split between two tabs.
8. **Naming drift between tabs.** Lichaam/Dagboek, gereedheid/Waarom/readiness, "Belasting" vs "trainingsbelasting"
   vs a load ratio with a safe limit. The links say "Dagboek ›" and open Lichaam.
9. **App and web Today differ** (moment as chips vs a collapsed row, an extra Dagboek row, the patterns card only on
   web), although v2 claims one system.
10. **Tab roots have no shared shape.** Each root opens with a different device (call card, stepper, table, chips,
    segmented control). Principle 1 ("sentence, then chart") holds inside the cards but not at the screen level, so
    the product does not feel like one thing. Trainingen in particular is a flat table with no sentence, no week and no
    load.

## 5. Implications for the v3 concepts (input, not binding)
- One **state header** on Today: a plain sentence plus 4-5 domain chips (Herstel · Belasting · Slaap · Lichaam ·
  Fitheid), each with a word and a direction. Tapping a chip opens the evidence. The readiness number becomes visible
  for A, small, next to the word.
- Move **chores** (check-in, journal moment) into one compact "2 vragen voor je" strip that collapses after answering.
- Missing morning data = one honest line ("Je horloge heeft vannacht nog niet gesynct"), not four empty tiles.
- Add a **week layer** (G3 + G4) and a **fitness layer** (G2), and give Dagen a "how am I doing" identity.
- One visual per concept across tabs (one morning-after glyph, one trend chart, one frequency strip) and one name per
  concept.
