# Vandaag by the person's goal, the science behind one disclosure, one goal line (persona backlog B6; D78)

- Status: **design ruling, binding for both clients** (designer, 2026-12-02; app first, web follows per ADR 0028).
  Needs the architect's ruling R-5 recorded in ADR 0024 (proposed §4.5) because it changes the Vandaag order of ADR
  0024 §1.5 / `docs/redesign.md` §8.1 (R12) and the place of the three answers. ADR 0009's verdict, reasons and
  answers are unchanged in content; only where they sit changes. ADR 0027 (note on top) is kept as it is.
- Input: `docs/user-tests/2026-12-02-persona-test-decisions.md` C25, B6, R-5; reports Sanne ("I came for food and
  weight and it shows me training science"), Fatima ("about 4 screens; I stop after the first"), Marieke ("the scariest
  is Bij jou gezien"), Lars ("2.5 screens to reach Kracht"), Pieter ("under a minute I only need the top third"; he
  values the numbers with their normal band); web shot `root-390-light` (answers before Eten/Gewicht on the web).
- Code read: app `TodayScreen.kt` (`TodayRoot`, fit ladder, `AnswersPhone`, `Ledger`, `SpotRows`, `SeenForYou`, doors),
  `TodayParts.kt` (`Readouts`, `WeightReadout`), `PlanText.weight`, `FoodText.profileDirection`, `TodayFoldTest`;
  web `components/status/TodayView.tsx` (`Answers`, `Fits`, `SeenCard`, `Doors`).
- **Data: no REST change.** The order reads the profile's `weightDirection` (D77; app `coach.profile`, already read on
  Vandaag; web one read of the existing `GET /api/coach/profile`); the goal line reads `GET /api/weight` (`avg7Kg`,
  `latestKg`, `goalKg`, `changePerWeekKg`), already read for the Gewicht readout.

## 1. The ordering rule: one rule, from the weight direction

The order depends on one thing only: **the weight direction the person chose** (`FoodText.profileDirection`, so an
old server's pace > 0 counts as LOSE).

| direction | name | order below the date line |
|---|---|---|
| LOSE or GAIN | **goal order** | note · **Eten │ Gewicht (with the goal line)** · verdict · plan · prompt slot · coach line · rest |
| HOLD or not chosen | **day order** (today's app order) | note · verdict · plan · Eten │ Gewicht · prompt slot · coach line · rest |

"Rest" is the same in both (§2): because-line, Past / Liever niet, open spots, doors, the disclosure.

- **Fixed on top for everyone: the date line and the coach note.** The note is the coach's view of the whole day, food
  and training (ADR 0027), so it is the right first read for both Sanne and Pieter. The **verdict stays first for day
  order** and moves directly under the readouts in goal order: for a person losing or gaining weight, today's call on
  training is the second question, not the first. It stays on the first screen in both orders (§4).
- **Only the readouts move.** The plan stays under the verdict: its first row is the session whose weight the verdict
  decides, and splitting "call → plan" costs more than the planned meal gains (it is one tap into Eten anyway).
- **Why the direction and not training load or a setting.** The direction is a deliberate choice the person made in
  the intake, the setup step GOAL or Settings › Coach (D77), so the order changes only when they change it, never by
  the day's data. Training load would reshuffle the page from day to day (a person learns where things are). A layout
  setting (Lars asked for one) is a second place to find and test; the direction already says what the setting would
  say. **Sanne** (LOSE) gets food and weight under the note; **Lars** (GAIN, bulk) the same; **Pieter** and the owner
  (HOLD / not chosen, athletes) keep the training call first; **Marieke** and **Fatima** (not chosen) keep day order,
  and §2 removes what they named as too much.
- **No jump.** The direction arrives with `coach.profile`, possibly after the status. Until it is known the client
  uses the direction it last saw (kept on the device next to §2's state; first run: day order). A changed order is
  applied only at the top of the page (scroll 0), the ADR 0027 §6 rule; a scrolled page keeps its order until the next
  arrival at the top.
- **Wide** (app ≥ 820 window, web wide grid): the right column reads readouts, then plan, in goal order (plan, then
  readouts in day order); the reading order follows §4.

## 2. The science behind one disclosure, for everyone

One disclosure row at the **end** of Vandaag holds the evidence behind the verdict. **Collapsed by default for every
direction**; the person's choice is **remembered on the device** (app `AppSettings`, web `localStorage`), across visits
and launches. Never on the server, never on the Settings page.

| Behind the disclosure | Stays visible (both orders) |
|---|---|
| The three answers: Presteren (with its week row "Je wordt fitter ›"), Herstel, Slaap & stress, their minis and lines (phone panel; wide ledger) | the verdict with "Gereedheid N ›" (still opens Alle cijfers), the deck, the because-line, `known`, learning rows, the verdict note |
| Bij jou gezien (the effect card) | Past / Liever niet (the advice in words) |
| The door "Alle cijfers en de methode" (web also "Wat werkt") | **open spots** ("Linkerknie · dag 2 · Bijna weg ›"): the same `SpotRows`, under Past, without the Herstel pointer line |
| | doors: Kracht (first, ADR 0015), Je week, Dagboek; web DraftDoor + StrengthLine |

- **Why collapsed for everyone and not by direction.** The people who did not want the science are not one direction:
  Sanne loses, but Marieke and Fatima chose nothing. The people who want it (Pieter, the owner) lose one tap **once**:
  they open it and it stays open. Open-by-default for HOLD would leave Marieke's "scariest" card and Fatima's "4
  screens" in place. The verdict and its because-line already carry the call; the answers are its evidence.
- **Why remembered, unlike D74.** D74 rejected a remembered disclosure for the meal macro line (≈ 18 pt that its
  readers need at every meal). Here the hidden part is ≈ 900 pt that one group reads daily and another never: a
  per-visit disclosure would tax Pieter every morning, a fixed open state fails three personas. A remembered
  disclosure is found where it is used, needs no settings page, and is undone with the same tap.
- **Why open spots stay out.** A knee is about the body, not science (Marieke wanted it first), and D7 gives each spot
  its own row; hiding it would hide a follow-up the check-in asks about.
- **The row:** `GcListItem(today.more, supporting = today.more.sub, disclosure = open)` on phone (⌄ collapsed, ⌃ open;
  › stays for doors that push). The content appears **below** the row, so nothing above moves; focus stays on the
  row. App: expand 200 ms ease-out height; none under Reduce Motion. Web: `<button aria-expanded aria-controls>` over a
  region, no animation under `prefers-reduced-motion`; server render collapsed, the stored state applied after
  hydration (the row is last, so this moves nothing above the fold).

## 3. The goal line (goal order only)

The Gewicht readout's first line becomes the goal line; the trend sentence moves to its second line (`line2`, the
D76 grammar the Eten readout uses). Same readout, same height grammar, no new block. Reference weight = `latestKg`,
the number shown (owner 2026-12-12; as `weight.toGoal`, ADR 0021 §10); kg one decimal, the goal as the Gewicht page formats it.

| case | line (goal) | line2 |
|---|---|---|
| LOSE/GAIN, goal set, not reached, ≥ 3 weigh-ins | `today.goal.toGo` "nog 4,5 kg tot 80,0 kg" | trend, existing: `weight.down` / `weight.up` / `weight.steady` |
| same, no trend (`changePerWeekKg` null) | `today.goal.toGo` | `weight.noTrend`, or the sentence of its reason (ADR 0022 F24.10) |
| reached (LOSE: ref ≤ goal; GAIN: ref ≥ goal; or \|diff\| < 0,1; a goal on the far side counts as reached, D77) | `today.goal.reached` "streefgewicht bereikt" | trend |
| LOSE/GAIN, no goal weight | trend (as today) | — |
| no weigh-in at all | readout "—" + `weight.none` (as today) | — |
| HOLD / not chosen (day order) | trend (as today); **no goal line** (a HOLD goal feeds protein only, D77) | — |

GAIN reads the same: "nog 2,0 kg tot 82,0 kg" / "Je gewicht stijgt: 0,3 kg per week."

- **Never judges.** No comparison with the chosen pace (Sanne: "0,5 a week while I lose 0,4: do I fail?"), no "op
  schema", "achter", "goed bezig" (the D77 tone list), no deadline or "nog N weken" projection, no colour, icon or
  tinted arrow; up and down use the same plain grammar. The suggested "Je zit op schema" is **not** used: it is a
  verdict on the person, and its other side ("niet op schema") is the telling-off Sanne fears.
- **Spoken** = what is shown, in shown order: "Gewicht 84,2 kg, gewogen 28 november. Nog 4,5 kg tot 80,0 kg. Je gewicht
  daalt: 0,4 kg per week." (the spoken goal part reuses `weight.toGoal` / `weight.atGoal`); in day order the goal
  sentence leaves the spoken label too (spoken = shown).
- **Web:** the Gewicht row's value joins the goal part with " · " like the Eten row: "84,2 kg · nog 4,5 kg tot 80,0
  kg". The trend stays off the web row (as today); it is on `/gewicht`.

## 4. Sketches, fold, spoken order

Goal order, Sanne (LOSE, goal 80), iPhone 17, default type:

```
│ Vandaag                              [⚙] [+] │
Dinsdag 1 december · Bijgewerkt 07:12 ↻
┌ Van je coach ───────────────────────────────┐   note (ADR 0027), 3 lines
│ Je herstel is goed en vanavond …   Reageer  │
└─────────────────────────────────────────────┘
Eten                  › │ Gewicht              ›    readouts first
Nog 820 kcal            │ 84,2 kg   ◦◦•─•─◦ doel
▬▬▬▬▬▬▬▬▭▭▭|            │ nog 4,5 kg tot 80,0 kg     <- goal line
nog 90 g eiwit          │ Je gewicht daalt: 0,4 kg   <- line2 (trend, wraps)
                        │ per week.
▁▃▅ Goed om te gaan             Gereedheid 82 ›
Je lijf is hersteld.  Train vandaag gerust hard.
┌ Gepland                          Je week › ┐
│ 19:30  Basketbal · Zwaar · 90 min        ⌄ │
└────────────────────────────────────────────┘
┌ Even checken     1 vraag · telt mee ┐
│ ( Vertel het de coach )  Zelf invullen │      prompt Primary ≥ 8 pt above the tab bar
── fold ───────────────────────────────────
Vraag je coach
Past  Yoga, een wandeling · Liever niet  Basketbal
◐ Linkerknie · dag 2 · Bijna weg             ›    open spots, outside the disclosure
Kracht: 2 voorstellen                         ›
Je week ›  ·  Dagboek ›
Training, herstel en slaap                    ⌄    the disclosure, collapsed (default)
De cijfers achter je advies
```

Day order, Pieter (HOLD), disclosure opened once and remembered:

```
Dinsdag 1 december · Bijgewerkt 06:30 ↻
[ note ]
▁▃▅ Goed om te gaan             Gereedheid 82 ›    verdict first
Je lijf is hersteld. Train vandaag gerust hard.
[ Gepland: 19:30 Basketbal ⌄ ]
Eten › Nog 820 kcal       │ Gewicht › 84,2 kg       (trend line, no goal line)
[ prompt slot ]
── fold ──
Vraag je coach · because-line · Past · spots · Kracht · Je week · Dagboek
Training, herstel en slaap                    ⌃
De cijfers achter je advies
▮ Presteren  Je houdt vast   ▂▃▅█ ›  / Je conditie blijft op peil ›
● Herstel    Hersteld        ─╲●  ›
■ Slaap & stress  Goed geslapen ╥╨ ›
Bij jou gezien ── effect strip ──             ›
Alle cijfers en de methode                    ›
```

- **Fold (`TodayFoldTest`, 402 × 874 measured: content from 116, tab bar top 791; the 393 × 852 estimate of
  §8.1 is ~the same budget).** Both orders put the **same** items above the fold, with the 3-line note: date + stair
  word, both readout values, plan row, prompt header/Primary; goal order adds the **goal line**. The goal line costs
  ≈ 20 pt over day order (one line more in the Gewicht readout when the Eten readout has no carb line). The existing
  fit ladder absorbs it, in its order: deck sentence below the slot (fit 1), readout charts (fit 2), compact (fit 3);
  **in goal order fit 3 drops `line2` (trend) but keeps the goal line.** iPhone SE: ruling N2 stands (note, date,
  stair word above; the rest may go below). The disclosure row is never required above the fold.
- **AX sizes:** only the order is pinned, per case: goal order note → Eten → Gewicht (goal line) → stair word → plan →
  prompt; day order unchanged. Readouts stack (as today); the goal line wraps, a number never leaves its unit (NBSP).
- **Spoken order = visual order** for each case: title → toolbar → date → note → [goal: readouts → verdict → plan |
  day: verdict → plan → readouts] → prompt → coach line → because → Past → spots → doors → disclosure → (open) answers
  → Bij jou gezien → Alle cijfers. The disclosure is a Button with a state: web `aria-expanded`; app
  `stateDescription` `disclosure.expanded` / `disclosure.collapsed` (new, app-only: Compose on iOS does not speak an
  expanded state on its own). Wide: the traversal follows the per-case order (readouts column before the verdict in
  goal order), not the visual left-to-right.
- **Web parity (ADR 0028).** The web takes the app's order (today the web shows the answers right under the verdict,
  `root-390`): in goal order the Eten and Gewicht rows form their own two-row list above `VerdictHeader`; in day order
  they stay in the Fits list after Gepland. `<Answers>`, `<SeenCard>`, "Wat werkt" and "Alle cijfers" go behind the
  same disclosure; open spots leave the Herstel card and sit under Past. Same words, same rule, same default.

## 5. Tests the implementers add or change (never delete)

- `TodayFoldTest`: a goal-order case (profile LOSE, weight with goal) asserting the four answers + the goal line on
  iPhone 17 with the 3-line note, and the goal order at AX5; the day-order cases unchanged.
- New (app + web): collapsed by default; the opened state survives a new visit and a relaunch / reload; open spots
  visible while collapsed; the goal line per §3 table row (incl. GAIN, reached, far-side goal, no goal, no trend);
  HOLD/not chosen shows no goal line; the order switches only at scroll 0.
- Word parity against the ADR table (§6).

## 6. Words

**Both clients** (proposed ADR 0024 **§4.5**, the §4.3 pattern: verbatim + parity; the app's Vandaag words in `mobile/shared`
i18n, the web's status dictionaries):

| key | NL | EN |
|---|---|---|
| today.goal.toGo | nog {kg} kg tot {goal} kg | {kg} kg to go to {goal} kg |
| today.goal.reached | streefgewicht bereikt | goal weight reached |
| today.more | Training, herstel en slaap | Training, recovery and sleep |
| today.more.sub | De cijfers achter je advies | The numbers behind your advice |

**App only** (ADR 0024 **§6** table, its parity test):

| key | NL | EN |
|---|---|---|
| disclosure.expanded | uitgeklapt | expanded |
| disclosure.collapsed | ingeklapt | collapsed |

Reused unchanged: `weight.down`, `weight.up`, `weight.steady`, `weight.noTrend`, `weight.none`, `weight.toGoal`,
`weight.atGoal` (ADR 0021 §10).

## 7. Not in B6

A goal-date projection or "nog N weken" (judges, and noisy at weekly rates); a "Vandaag sla ik over" quick reply
(Fatima, coach work); one voice between verdict and proposal (B12); the long coach note at AX5 (Marieke; ADR 0027);
a layout setting; the same spoken state on the other `GcListItem` disclosures (D37 rows, "Ook in Garmin Connect"),
which should adopt `disclosure.*` in a follow-up.
