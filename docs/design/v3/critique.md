# Design v3 critique: choosing the Today concept

_Critic panel, 2026-11-23. The yardstick is the user's own words in `agent-os/specs/2026-11-23-0930-how-am-i-doing/plan.md`:
"can't find out how I'm doing today", "performing, healing and other stuff", "beginner and advanced", "feel like a
whole", "attracted". Inputs: `audit.md`, `research-glance.md`, `research-layers.md`, concepts A/B/C, and every Today
shot (393 light/dark, 1180/1440, the not-in-yet and warming-up states) plus the domain/athlete/heal shots._

## Score table (1 = fails, 5 = excellent)

| Lens | A "Het oordeel en drie antwoorden" | B "Het verhaal van je lijf" | C "Het steenmannetje" |
|---|---|---|---|
| 1 Beginner | **4** | 4 | 2 |
| 2 Advanced athlete | 4 | **4** | 3 |
| 3 Attraction & wholeness | 3 | **4** | 4 |
| 4 Feasibility & honesty | **5** | 4 | 3 |
| **Total** | **16** | 16 | 12 |

A and B tie on points. A wins on the deciding argument (see Decision): it is the right skeleton, and B's strengths
graft onto it cleanly, while A's tightness cannot be grafted onto B.

## Lens 1: Beginner (never heard of HRV)

- **A (4).** The first read is the answer: "Nog aan het herstellen. Beweeg vandaag licht." Then three answers named
  with the user's own words: Presteren · Herstel · Slaap & stress. "Past / Liever niet" names real sports and the sore
  calf. This is the only concept that maps 1:1 onto "performing, healing, sleep/stress". Minus one: the answer lines
  put "HRV 46 ms" and "(52–71)" in bold on the first screen without the inline one-liner (research-layers P5), and on
  iPhone 393 the third word ("Korte nacht") falls just below the fold. Also "Nog aan het herstellen" (verdict) and "Nog
  bezig" (Herstel) are two words for one state.
- **B (4).** The most human headline: "Je lijf is nog bezig met zaterdag." Time labels (Vannacht / Sinds donderdag /
  7 dagen / 4 weken) explain themselves. Minus one: the four chapters do **not** match the user's three domains: sleep
  and recovery merge into "Vannacht", and performing splits into "7 dagen" (load) and "4 weken" (fitness). A beginner
  asking "how am I performing?" must combine two chapters. The headline "nog bezig" also repeats chapter 1's word. The
  call word is demoted to a 15 pt basis line.
- **C (2).** The words beside the cairn carry the meaning; the object itself is ambiguous. (1) "Top stone wider than
  its base = careful" is counter-intuitive: a big solid Presteren stone ("Bouwt op") looks like the *good* part.
  (2) The encoding inverts for overload: "Veel meer dan normaal" draws the top stone **small and hollow**, which reads
  as "not performing" when the athlete has trained far too much. (3) The 7-day row of S-cairns (~20 px, three hues)
  cannot be read without the legend. (4) In the 1180 dark shot the "Kort" sleep stone looks full width, so even the
  mock does not show the width grammar clearly. Metaphor literacy is a risk the designer named; the shots confirm it.

## Lens 2: Advanced athlete (one tap to load 7 d vs 28 d, HRV band, VO2 max, method)

- **A (4).** "Gereedheid 66 ›" in the first line is the accelerator to the receipt. The Presteren page shows the week
  strip with load values, 8-week bars with the 7-day line and dashed 28-day average ("no ratio, no danger zone"),
  VO2 max 12 weeks, fitness age and training-effect mix. "Alle cijfers en de methode" is one labelled door. Minus one:
  the HRV band and per-factor points are two taps away via a domain page; the Herstel page is described, not mocked.
- **B (4).** "Jij nu, en 4 weken geleden" (slope rows: RHR, HRV, VO2 max, sleep, pain days) is the best single
  "am I improving" device in the round. The healing detail (this episode bold against thin past episodes, "meestal
  weg" band, reports per day with context, physio line) is the best drill-down in the round. Minus one: the
  readiness receipt sits behind "Alle cijfers"; the slope table is on Today, which makes the phone page long.
- **C (3).** The athlete page is strong (written sum "66 = 19,2 + 16,4 …", band rows with points, two load lines,
  Methode with the stone rules). But three-step widths hide change by design, and the receipt labels 66 as **"Matig
  (50–74)"**: a grade word, which research-layers §4 rule 2 forbids.

## Lens 3: Attraction and wholeness

- **A (3).** Calm, typographic, coherent, nothing AI-looking (no hero card, no ring, no gradient). The shared tab-root
  shape (lede sentence → answer rows → depth) makes the five tabs one product, and app = web by construction. Minus
  two: it is the least emotional of the three. On iPad it reads as a well-set document; there is no moment of delight
  and no single recognisable mark. The stair glyph risks reading as phone signal bars.
- **B (4).** The most personal: "Bij jou meestal weg na 4 tot 6 dagen", "Je knie: bijna weg", "Wat je doet, werkt".
  The time-of-day phase gives a real reason to reopen in the evening. The iPad right column with the body figure
  makes healing visible. Minus one: the iPhone page has nine sections (story, Jouw deel, slope table, Wat werkt,
  last workout) and starts to feel like v2's list again. The rail is a familiar timeline pattern.
- **C (4).** The only concept with an ownable identity (tab icon, widget, lock screen) and a "from across the room"
  read. Hand-made stone shapes avoid template look. Minus one: the ochre top stone is a heavy brown blob in light mode
  and a loud yellow in dark; the object dominates even on a calm day, and the semantics problems (lens 1) undercut
  the delight.

## Lens 4: Feasibility and honesty

- **A (5).** Fewest new concepts; codes + numbers from the backend, templates in the client (NL/EN, no LLM). Both
  robust states are mocked and good: "Je nacht is nog niet binnen … meestal rond 07:10" keeps Presteren and healing
  answered, and "Komt met je nacht" with a dashed pending mark replaces the wall of dashes; warming up shows raw
  values without a band and a count. CVD: meaning is in words + v2 metric shapes. No medical claims. Healing appears
  once on Today (audit #5).
- **B (4).** Not-in-yet and warming-up states are good ("De rest weet je al"). Adds two new rules (phase, G14; usual
  sync, G13) which are pure and testable. Risk: headline/action as `{key, args}` per phase × leading chapter is a
  template explosion that will drift toward generic copy; the iPad shows a spot twice (chapter + figure).
- **C (3).** Paths and notch are buildable in Compose and SVG; a11y labels and the grayscale card are exemplary.
  But the overhang is a derived visual verdict that can contradict the call (ADR 0009 levels) on edge cases, one chip
  cannot express "many sore spots", and the overload inversion is a semantic bug, not a styling issue.

## Decision

**Concept A wins** as the binding skeleton for `system.md`: verdict header without a card, three answers in the
user's words, chores after the answers, one labelled door to the numbers, one shape for every tab root. It is the
most direct answer to "how am I doing" and the least risky to build in KMP Compose and Next.js. Its weak lens
(attraction) is fixed by grafting B's voice and healing story, not by adding an object.

C does not win: an object that needs a legend to say "careful" fails the beginner test the user set, and its overload
encoding is wrong. Its craft (grayscale proof, aria sentences, collapsed chores strip) survives as grafts.

## Grafts (each makes the whole stronger without adding a section)

1. **B's headline voice → A's verdict line.** The first sentence is about the body with a time anchor ("Je lijf is
   nog bezig met zaterdag."), the second is A's verb ("Beweeg vandaag licht."). Same two-weight type, warmer copy.
2. **B's healing detail page → A's Herstel spot drill-down** (tap the healing line): this-episode vs past-episode
   curve, "meestal weg" band, reports with that day's session, "Wat bij jou samenvalt", the physio line. B's healing
   words (Nieuw · Op schema · Herstelt · Trager dan normaal · Bijna weg) become the fixed set for the healing line.
3. **B's time-of-day phase → A's fixed positions.** Morning / after a session / evening change only the sentences and
   Slaap & stress's content (evening: Body Battery through the day + bedtime "rond 22:45"). No reshuffling.
4. **B's "Jij nu, en 4 weken geleden" → root of Verloop** (not Today). It is the lede device of the "how am I doing
   over time" tab and keeps the phone Today at five sections.
5. **C's collapsed chores strip → A's "Twee vragen voor je".** On Today it is one row ("2 vragen voor je · Hoe voel je
   je? · Je kuit: beter?" + Antwoorden) that expands **in place** (no sheet, P2) and collapses to "Meegenomen: …".
   This is what pulls all three answer words above the iPhone fold.
6. **C's cairn as a static mark only:** app icon, Vandaag tab icon, widget frame. No state encoding, no widths, no
   tilt. It gives the product an identity without asking anyone to decode it.
7. **C's accessibility discipline:** every Today state has a single spoken sentence (aria/contentDescription) and a
   grayscale check card in the system doc.

Rejected: B's body figure on iPad Today (second appearance of a spot; it belongs on Lichaam), B's four-chapter rail,
C's 7-day cairn strip, ambient tint.

## Must-fixes for the winner (before `system.md` is frozen)

1. **All three answer words above the fold** on iPhone 393 at default Dynamic Type (graft 5 + tighter answer rows).
2. **One word per state:** the verdict may not restate a domain word differently ("Nog aan het herstellen" vs "Nog
   bezig"). A rule picks which domain leads the verdict; the verdict names it in the same word.
3. **Jargon inline:** the first time a beginner sees HRV/Body Battery/belasting on Today, the answer line carries its
   one-liner (research-layers §4.5); bold numbers stay, ranges move to the domain page on phone.
4. **Stair glyph** must not read as signal bars: steps with a baseline, label always beside it, tested at XS; spoken
   "Advies: Rustige dag, stap 2 van 4".
5. **No grade words anywhere,** including the receipt (C's "Matig" must not carry over). Presteren words never praise
   volume: "Veel meer dan normaal" is shown with the verdict, never "beter".
6. **Many sore spots:** healing line shows at most 2 spots (most recent change first) + "en 1 andere ›"; questions show
   the same names and marks.
7. **Mock the missing states** before freezing: after-session, evening, no workouts in 28 days (Presteren = "Nog
   geen trainingen" + what counts), Rustdag (verdict copy as success, P11), feel vs data disagreement line.
8. **Learning counts per domain** (sleep 1 night via Garmin need, HRV 14, load 28) consistent with ADR 0011, not one
   "5 van 28" for everything.
9. **Attraction pass:** the Herstel mini trend and healing mark get the visual care of B's heal page; check that the
   iPad Today has one dominant element (the verdict at 42 pt) and no column competes.
10. **Contrast:** verify `ink2` 650 second verdict line and `ink3` pending words ≥ 4.5:1 in both themes and IC;
    ochre load bars ≥ 3:1 against the band in dark mode.

## Open questions for the backend ADR

- **Shape:** one read endpoint (`/api/today` or `/api/status`) returning **codes + numbers**, never sentences; copy
  templates live in the client (NL/EN). Includes `phase`, `nightStatus` + `expectedSyncAround`, `learning` per
  domain, `call` (ADR 0009 unchanged), max 2 `movers`, `fits`/`avoid`, three domains, `spots`, `effectOfTheDay`.
- **Herstel word thresholds:** seed from C's Methode: Hersteld = HRV, RHR, Body Battery at wake all within or better
  than the 28-night band; Nog bezig = one or two outside; Achter = all three outside or one beyond the second ("clearly
  different") mark. Validate on the user's real history before freezing.
- **Presteren word:** 7-day load sum vs the user's normal week. Define "normal week" (proposal: P25–P75 of the
  past 8 weekly sums, min 4 weeks of data) instead of a fixed ±15 %. VO2 max change counts only at ≥ 1 point over
  12 weeks. How basketball's under-measured load is acknowledged (session effort in the check-in?).
- **Slaap & stress word:** sleep vs Garmin sleep need (proposal: ≥ 90 % = Goed, < 85 % = Korte nacht; Onrustig from
  awake time/sleep score vs band); evening "Druk geweest" from stress average vs the user's normal.
- **Healing measure:** what an episode is (opens on the first log of part+kind, closes on "Weg" or N days without a
  report); trend from the last two check-ins; `typicalDays` = median of closed past episodes for part+kind, shown
  only from **n ≥ 3** (A) — B proposed n ≥ 2; the panel picks 3, with "de 2e keer dat we dit volgen" below that.
- **Verdict lead rule:** which domain/mover leads the sentence when several are off; tie-break order.
- **Phase rule:** morning until the first session syncs or 18:00; evening after 18:00 or the last session; pure
  function of `Clock`, sleep end and activity times.
- **Expected sync time:** median of the last 14 sleep-arrival timestamps; is that stored today?
- **Fits/avoid:** deterministic mapping from call level + open spots to the user's sport list; where the sport list
  comes from (activity history, top types over 8 weeks).
- **Disagreement rule:** when the check-in contradicts readiness by ≥ 2 steps, what the verdict says.
