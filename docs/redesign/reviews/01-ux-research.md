# Review 01: UX research lens on proposals 02–05

Reviewer: UX researcher, phase 4, 2026-11-29. Lens: personas (creator, invited athlete, operator mode), the day/week
journeys, the jobs ranking (J2 food > J1 today > J5 weight > J4 > J3 > J6 > J7 > J8) and S1–S16 from
`proposals/01-ux-research.md`. "Conflict" = a design that misses an S target or reorders the jobs.

## 1. Per proposal

### 02 Information architecture
- **Keep:**
  - Five tabs with Eten as a tab: the only proposal that makes *reading* the diary 1 tap with no scroll.
  - The same toolbar trio on every root (S1, S12, WCAG 3.2.6) and "push for details".
  - Stack-agnostic `settings-*` forms; Settings in five groups; Wat werkt's home in Verloop.
  - The weight row on Vandaag and the missing-key blocked state (S13).
- **Conflicts:**
  - The `+` long-press menu holds Dagboek and Plek toevoegen under a button VoiceOver announces as "Eten toevoegen".
  - The draft door switches to the Week root and loses "Volgende week".
  - Gewicht row → Presteren card buries the #1 job in a Garmin performance page (P2 again; misses S11).
  - The Vandaag root lists eight groups with no fold order.
- **Change:** `+` menu = food only (Scan + the four methods); the draft door pushes `week:next` (as 03 F4); Gewicht row
  → Gewicht page (§2d); fold order from §2c.

### 03 Interaction
- **Keep:**
  - The scan button in the method row: barcode is 2 taps from any root, which beats S2.
  - Inline "Gegeten" with Undo (S3 = 1), and the Home Screen quick actions (Swift only, cheap).
  - The save-on-tap check-in with no sheet; `workout:<id>` pushed (S7, P15).
  - The sheet coordinator instead of the 0.6 s timer, and the contextual form sheets.
  - The state matrix (stale line, blocked ≠ network). Plate rejected: correct under brief §2.
- **Conflicts:**
  - "Coach" only on the Vandaag and Week roots makes S12 2 taps elsewhere and moves the help entry (WCAG 3.2.6).
  - The `WorkoutRow` expanded by default on Vandaag: why + StatusTrack (~120 pt) push the readouts below the fold (S6).
  - "Je week ›" pushes a second copy of Week into Vandaag's stack: two homes for one page, and `WeekVisible` polling
    must follow it (C6).
  - The setup sheet on login (§2f).
  - Without a language model, three recents = 8 taps (> S4's 7) unless E1 lands.
- **Change:**
  - Coach in the toolbar on every root (IA §2.2).
  - `WorkoutRow` collapsed on Vandaag (tap expands), expanded on Week.
  - Summary rows whose subject *is* a tab (Eten, "Je week") switch to that tab's root. Only doors that carry a
    selection (next week, a workout, Dagboek) push.
  - Keep E1 as a listed shared exception: it is the only way S4 holds without an LLM.

### 04 UI
- **Keep:**
  - v4 as is: no valence, ink only, chart grammar.
  - The paired Eten | Gewicht readouts: two of the four 3-second answers in one row.
  - The plain, dense diary; capsules, one ink per screen, `edge` borders (1.4.11).
  - M3 type built from the scaled roles. This is a must, or S16 fails.
- **Conflicts:**
  - The Today wireframe puts the proposal inside the plan box and the check-in below the readouts, so the unanswered
    check-in falls below the fold on most mornings (S9 "no scroll").
  - It drops "Eten toevoegen" on the food page when `+` is in the bar, but the top-trailing `+` is the hardest thumb
    reach on a 6.3" phone.
  - There is no Coach item in the bars.
- **Change:** the order in §2c; keep the full-width "Eten toevoegen" as the Eten tab's one ink button next to the bar
  `+`; add the Coach item.

### 05 Platform and accessibility
- **Keep:**
  - `.inlineLarge` root titles and one keyboard strategy.
  - `DismissAttempt` on every form sheet; native back on the food steps.
  - EventKit calendars as a native list.
  - `TargetSizeTest` / `LabelsTest` / `Ax5OverflowTest` / `ContrastTest`: they turn S16 into a build check.
  - "Fold at default size only, order-only at AX": adopted as my S6/S16 wording.
- **Conflicts:** none with S1–S16.
- **Risk / change:** `.inlineLarge` adds bar height and shrinks the §2c budget. Measure `TAB_BAR_TOP` and the top
  inset in the simulator **before** Vandaag is frozen, and feed the measured budget to the fold test.

## 2. Positions on the open decisions

**(a) Tabs: Vandaag · Eten · Week · Trainingen · Verloop (IA).**
- Food is J2, several times a day, so its diary earns a tab.
- Trainingen is per session (3–5×/week); the 4-tab fallback makes it 2 taps and overloads Verloop, the slowest surface.
- A Coach tab fails the evidence: the chat is weekly, coach output is inline, and a toolbar item gives it a fixed place.
- Dagboek leaving the bar matches its episodic use.
- Amend S8 to "0 cross-tab jumps that carry a selection": switches to a tab root keep both stacks and are visible.

**(b) `+` on every root + long-press menu: enough, with three additions; no bottom accessory now.**
- The `+` meets S1. What decides speed is around it: inline "Gegeten" on Vandaag (S3 = 1), the scan button in the
  method row (S2 ≤ 4), and the quick actions "Eten toevoegen" / "Barcode scannen".
- The Eten tab keeps its content button as the low-reach path.
- The menu holds food only and is never the only path.
- Revisit `.tabViewBottomAccessory` only if test tasks 3/5 miss S2/S4 or the user reports reach problems.

**(c) Vandaag above the fold (393×852, default type), in this order:**
1. Date · Bijgewerkt ↻.
2. Verdict: stair word + headline + deck, the coach's one recommendation. The blocked card replaces 2–3 when there is
   no key. While setup is open, the Aan de slag card sits above 2.
3. **Today's plan:** the collapsed `WorkoutRow` (time, title, intensity, minutes ›), plus one line for the current
   slot's unlogged planned meal with "Gegeten".
4. **Readouts Eten | Gewicht**, side by side; they stack at AX.
5. **One prompt slot**, by priority: unanswered check-in (header + energy Track above the fold, follow-ups expand
   below) → one proposal ("Nog N voorstellen ›") → Sunday draft door. Proposals live here, so nothing above jumps when
   one arrives.

Below the fold: answers ledger, Fits list, Bij jou gezien, doors. If the measured budget is short, the deck moves
below first. `TodayFoldTest` pins the stair word, plan row, both readout values and the prompt header.

**(d) A composed "Gewicht" page (03), not the Presteren card.**
- S11 needs one screen: weight trend vs goal pace, and whether intake meets the target.
- Content: wide `WeightRow` → goal/pace sentence + "Tempo aanpassen" (contextual form sheet) → 8-week target history
  → "Je dagdoel ›" for the ledger (linked, not copied).
- The Presteren card stays (S15). The Vandaag readout opens the page in 1 tap.

**(e) Dagboek pushed from the check-in block, plus an iPad sidebar item. No tab, not in the `+` menu.**
- The check-in feeds it (P5), and use is episodic.
- For the evening journey, "Dagboek ›" and "Plek toevoegen ›" stay on the collapsed check-in summary.
- Logging an item goes 2 → 3 taps: accepted.

**(f) First run: the "Aan de slag" card on Vandaag (02), no auto-sheet.**
- On day one the invited athlete's Vandaag is empty, so the card *is* the guidance. Its rows push forms in Vandaag's
  stack, Garmin-sleutel first.
- A sheet on every login while steps are open would also nag the creator after each re-login.
- Dismiss = `POST /api/setup/dismiss`. Settings keeps the row, and the blocked state remains. Meets S13 without a
  modal; the web may keep its offer.

## 3. Changes to my own criteria
S6/S16: fold at default size, order-only at AX5. S8: "0 cross-tab jumps that carry a selection". S2: ≤ 4 *from
any tab root*. S4 holds without an LLM only with E1; without it: "≤ 7 with Describe; 8 with recents".
