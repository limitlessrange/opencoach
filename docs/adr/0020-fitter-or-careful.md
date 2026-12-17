# ADR 0020: Fitter or careful, with evidence (one weekly verdict, linked to today's call and the strength coach)

- Status: accepted (2026-11-24)
- Number: drafted as ADR 0017, then 0018; renumbered to 0020 at merge because origin/main took 0017 (deploy pipeline),
  0018 (login) and 0019 (multi-user data) first.
- Roadmap: "Later" 2 (approved 2026-11-24, "I like it. Go"); feeds "Later" 3 (today's call) and ADR 0015 K3 (recovery-aware hold).
- Spec: `agent-os/specs/2026-11-24-0812-fitter-or-careful/` (shape.md has the spike counts and the four user decisions).

## Context
The user wants one weekly sentence, *getting fitter*, *stable* or *watch yourself*, shown with its evidence. Every
input is already stored (spike 2026-11-24, live DB, counts only):
- VO2 max GENERIC: 35 rows over 21 ISO weeks (CYCLING: none).
- HRV and resting HR: 185 days.
- Activities: 91 of 93 have a Garmin `training_load`, including **all 28 strength sessions**.
- Fitness age: 5 rows, from 2026-11-19 only. `FITNESS_AGE` is a SNAPSHOT stream and is never backfilled.

Consequences:
- Load (ADR 0004 acute7d / chronic28dWeekly) already includes strength, so no load is derived from sets.
- No new Garmin endpoint and no migration: the verdict is computed on read, like ADR 0014.
- Fitness age is context until a snapshot exists about 12 weeks back. The rule ships now and switches itself on.

User decisions (2026-11-24):
1. **Settled week plus early warning.** The last full Mon–Sun week is judged, so the verdict changes on Monday.
   WATCH may show midweek when the rolling 7 days already meet the WATCH rule. FITTER never shows early.
2. **Presteren plus its own page.** One sentence leads the Presteren answer on Today, with › to the page
   "Fitter of voorzichtig". Verloop week rows show the week's word.
3. **Strength.** While the effective verdict is WATCH, every weight increase becomes HOLD (`WEEK_CAREFUL`).
4. **Today's call.** WATCH adds `WEEK_CAREFUL` (LIMITS, cap NORMAL). A settled FITTER adds `WEEK_FITTER` (SUPPORTS).

These are associations in your own data, never medical claims (mission). There is no LLM: fixed templates only.

## 1. Weeks and dates
- `today` is the local date of the single `now` of the request (ADR 0014; `garmincoach.sync.zone`).
- The **judged week** is the last complete ISO week: `S` = the Sunday before today's ISO week (on a Monday,
  `S = today − 1`). Its range is `[S−6, S]`.
- An **evaluation at E** applies §2 with end date `E`. The settled verdict is evaluated at `S`. The early warning is
  evaluated at `E = today` (rolling: today so far).
- History (Verloop): the evaluation at each past ISO week's Sunday.
- First stored day = ADR 0004 R6. The evaluation at `E` has enough history when `E − first ≥ 55` (56 days, so both
  4-week windows fit). Otherwise `verdict: null` with availability `LEARNING` (`have` = `E − first + 1`, capped at 55;
  `need` = 56; `unit` = `DAYS`).

## 2. Evidence rows (core `fitness/WeekVerdictRules`, pure; always 6 rows, in this order)
| # | signal | now | then | direction / valence | push |
|---|---|---|---|---|---|
| 1 | `VO2_MAX` | latest value on/before E (ADR 0014 S22 sport rule: GENERIC, else CYCLING; precise_value, else value; 1 dec.) | newest value within 28 days around `E−84` (S16b) | UP/DOWN at `|Δ| ≥ 1.0`, else STABLE; UP = BETTER | UP → `FITTER`, else `NONE` |
| 2 | `FITNESS_AGE` | latest snapshot on/before E (1 dec.) | latest snapshot on/before `E−84` (null until it exists) | DOWN/UP at `|Δ| ≥ 1.0` year; DOWN = BETTER | DOWN → `FITTER`, else `NONE` |
| 3 | `RESTING_HR` | mean of `[E−27, E]` (1 dec.) | mean of `[E−55, E−28]` | UP/DOWN at `|Δ| ≥ 0.5 × margin` (margin = `baseline28d.sd` of E's dashboard when > 0, else the ADR 0004 fixed margin, as in ADR 0014 S16); DOWN = BETTER | DOWN → `FITTER`, UP → `CAREFUL` |
| 4 | `HRV` | mean last-night HRV `[E−27, E]` (ms, 1 dec.) | `[E−55, E−28]` | as row 3; UP = BETTER | UP → `FITTER`, DOWN → `CAREFUL` |
| 5 | `LOAD` | ADR 0004 `ratio` (acute7d / chronic28dWeekly) of E's dashboard (2 dec.) | null | direction null; valence WORSE when `> 1.3` | `> 1.3` → `CAREFUL`, else `NONE` |
| 6 | `RECOVERY` | recovered mornings in `[E−6, E]` (ADR 0014 S4 state RECOVERED) | null; `of` = judged mornings (non-null S4 state) | direction null; valence WORSE when CAREFUL | `of ≥ 4` and `2·now < of` → `CAREFUL`, else `NONE` |

- Rows 3 and 4: a side needs **≥ 14 values**. Otherwise that side is null, and so are direction, valence and push
  `NONE`.
- A row is **judged** when its push can be decided:
  - rows 1–4: `direction` is non-null;
  - row 5: `ratio` is non-null;
  - row 6: `of ≥ 4`.
- Row 2 with `then = null` is **context**. `now` is shown as it is; it is not judged.
- Row 5 also carries `acute7d` and `chronic28dWeekly` (ADR 0004 R7 rounding) and `strong` (`ratio ≥ 1.5`). Every
  other row has `strong: false`, `acute7d: null` and `chronic28dWeekly: null`.
- RECOVERY on the early evaluation (`E = today`) uses today's served recovery state for today, exactly as
  `VerloopWeeks` does.

## 3. Verdict (first match)
1. Not enough history (§1) → `null`, `LEARNING`.
2. Fewer than 3 of rows 3–6 judged → `null`, availability `NO_DATA`.
3. **`WATCH`** when at least 2 rows push `CAREFUL` and at least 1 of them is a body row (RESTING_HR, HRV, RECOVERY) (W15). LOAD alone, even strong, never makes WATCH.
4. **`FITTER`** when at least 2 rows push `FITTER`, 0 rows push `CAREFUL`, and no VO2_MAX or FITNESS_AGE row has
   valence WORSE.
5. Otherwise **`STABLE`**.

**Early warning.** The rolling evaluation at `today` is `WATCH` and the settled verdict is not `WATCH` → `early` is
served. Otherwise `early` is null. On a Monday the rolling evaluation is still computed and is usually close to the
settled week.

**Effective verdict.** `WATCH` when the settled verdict is WATCH or `early` is non-null. Otherwise it is the settled
verdict. The settled verdict holds for the whole ISO week, so a settled WATCH keeps the cap and the holds until
Monday (W5).

**`signals`.** The rows that push the verdict's way, in row order, at most 2. For WATCH with LOAD strong, LOAD comes
first.

## 4. Today's call (amends ADR 0009 §5.3/5.4/§7 and ADR 0014 S26)
- `CallInput` gains `week: WeekCall?`, which is `{ effective, settled, early: Boolean, careful: List<Signal>,
  fitter: List<Signal> }`. `CallAssembler` is still the single builder for `/api/home` and `/api/status`.
- New `WEEK_CAREFUL` reason. When the effective verdict is WATCH:
  - effect LIMITS, cap **NORMAL**;
  - fields `{ early: Boolean, signals: [≤ 2 signal codes] }`;
  - cap priority after `LOAD_HIGH`: COMPLAINT, SIGN_WORSE, LOAD_HIGH, WEEK_CAREFUL, ENERGY_LOW, HARD_YESTERDAY.
- New `WEEK_FITTER` reason. When the settled verdict is FITTER and there is no early warning:
  - effect SUPPORTS, cap null, fields `{ signals: [≤ 2] }`;
  - served only when the final level is NORMAL or GO (never next to EASY or REST);
  - order among SUPPORTS: REST_PAID_OFF, ALL_IN_LINE, WEEK_FITTER, READINESS.
- Never raises a level (B6). `select` is unchanged otherwise (first 2 + READINESS).
- ADR 0014 S8 lead table: `WEEK_CAREFUL` and `WEEK_FITTER` → null (walk on). The week sentence lives in Presteren.
  `because` (S9) can carry WEEK_CAREFUL like any LIMITS reason.

## 5. Strength coach (amends ADR 0015 §5/K3 and ADR 0016 §2/§6)
- `StrengthCoach` gets the effective verdict. While it is `WATCH`, every `ADD_WEIGHT` / `UPDATE_WORKOUT` candidate
  becomes `HOLD`:
  - `reason` `WEEK_CAREFUL`, `part` null, `nextKg = topKg` (as in ADR 0016 §2);
  - its own id `HOLD_WEEK:<exerciseKey>:<activityId>` (W13), so its Done/Dismiss state never carries over to a PART_* hold.
- A pain/sore hold (PART_PAIN / PART_SORE) wins over WEEK_CAREFUL. It keeps its reason and part (precedence:
  PART_* first).
- Done/Dismiss on a WEEK_CAREFUL hold works as for other HOLD advice. Once the week is no longer WATCH, the original
  advice returns with its own id.
- `/api/strength*` advice `reason` adds `WEEK_CAREFUL`. Clients treat unknown reasons leniently (existing rule).

## 6. REST contract (fixed; additive on `GET /api/status`)
`performing.week` is always present:
```jsonc
"week": {
  "verdict": "WATCH",                 // FITTER | STABLE | WATCH | null (settled week, §3)
  "availability": { "status": "OK", "have": null, "need": null, "unit": null },   // ADR 0014 Availability; LEARNING / NO_DATA when verdict null
  "from": "2026-11-17", "to": "2026-11-23",    // the judged week [S−6, S]
  "signals": ["RESTING_HR", "LOAD"],  // §3, ≤ 2, empty for STABLE / null
  "evidence": [                       // always 6, §2 order
    { "signal": "VO2_MAX", "unit": "ml/kg/min", "now": 47.2, "then": 46.1, "of": null,
      "direction": "UP", "valence": "BETTER", "push": "FITTER", "judged": true,
      "strong": false, "acute7d": null, "chronic28dWeekly": null },
    { "signal": "FITNESS_AGE", "unit": "years", "now": 38.5, "then": null, "of": null,
      "direction": null, "valence": null, "push": "NONE", "judged": false, "strong": false, "acute7d": null, "chronic28dWeekly": null },
    { "signal": "RESTING_HR", "unit": "bpm", "now": 51.4, "then": 49.6, "of": null,
      "direction": "UP", "valence": "WORSE", "push": "CAREFUL", "judged": true, "strong": false, "acute7d": null, "chronic28dWeekly": null },
    { "signal": "HRV", "unit": "ms", "now": 55.0, "then": 57.2, "of": null,
      "direction": "STABLE", "valence": null, "push": "NONE", "judged": true, "strong": false, "acute7d": null, "chronic28dWeekly": null },
    { "signal": "LOAD", "unit": "ratio", "now": 1.42, "then": null, "of": null,
      "direction": null, "valence": "WORSE", "push": "CAREFUL", "judged": true, "strong": false, "acute7d": 640.0, "chronic28dWeekly": 450.7 },
    { "signal": "RECOVERY", "unit": "mornings", "now": 3, "then": null, "of": 7,
      "direction": null, "valence": "WORSE", "push": "CAREFUL", "judged": true, "strong": false, "acute7d": null, "chronic28dWeekly": null }
  ],
  "early": null                        // or { "verdict": "WATCH", "asOf": "2026-11-25", "signals": [...], "evidence": [6 rows as above] }
}
```
- With `verdict: null`, `evidence` is still the 6 rows (whatever could be computed), and `signals` is `[]`.
- `weeks[]` (ADR 0014 S16a, Verloop) gains `"fitness": "FITTER" | "STABLE" | "WATCH" | null`:
  - past weeks: the evaluation at that week's Sunday;
  - the current partial week: `"WATCH"` when `early` is non-null, else null.
- Call reasons (`/api/home` `call.reasons`, `/api/status` `verdict.call.reasons` and `because`):
  `{ "code": "WEEK_CAREFUL", "effect": "LIMITS", "cap": "NORMAL", "early": false, "signals": ["RESTING_HR","LOAD"] }`
  and `{ "code": "WEEK_FITTER", "effect": "SUPPORTS", "cap": null, "signals": ["VO2_MAX","HRV"] }`.
- Strength advice: `"reason": "WEEK_CAREFUL"`, `"part": null`, `"kind": "HOLD"`.
- Fixtures in `docs/adr/0020-fixtures/` are written by the backend (`StatusScenariosTest` with
  `GARMINCOACH_WRITE_FIXTURES=1`) and pinned by a STRICT shape test. Clients copy them in ONE batched round after that
  test is green (delegation.md).

## 7. Words (X2: clients copy these verbatim; signed off in design review c3673f3, `docs/design/v4/decisions.md` D27–D32, glossary "Fitter of voorzichtig")
`{signals}` = the signal phrases below, joined "a en b" / "a and b": `signal.fitter.*` for FITTER / WEEK_FITTER,
`signal.careful.*` for WATCH / WEEK_CAREFUL. Numbers and dates come from `Intl`. Reason lines follow the existing
`reasonLine` form (lead + " (rest)"), with no full stop. "stabiel" and "rust" are not used for this feature (D31: WATCH
caps at Gewone dag, and "rust" means Rustdag).

| key | NL | EN |
|---|---|---|
| verdict.FITTER | Je wordt fitter. | You're getting fitter. |
| verdict.STABLE | Je conditie blijft op peil. | Your fitness is holding steady. |
| verdict.WATCH | Pas deze week op jezelf. | Take it easier this week. |
| early | Je laatste 7 dagen: pas op jezelf. | Your last 7 days: take it easier. |
| verdict.LEARNING | Weekoordeel: {have} van {need} dagen. | Weekly verdict: {have} of {need} days. |
| verdict.NO_DATA | Weekoordeel: te weinig metingen. | Weekly verdict: too few readings. |
| tail.signals | Vooral door {signals}. | Mostly because of {signals}. |
| tail.STABLE | Je cijfers wijzen niet duidelijk één kant op. | Your numbers don't clearly point one way. |
| tail.LEARNING | Het vergelijkt 4 weken met de 4 weken ervoor, dus het heeft 8 weken nodig. | It compares 4 weeks with the 4 weeks before, so it needs 8 weeks. |
| tail.NO_DATA | Het oordeelt pas als minstens 3 van rusthartslag, HRV, belasting en herstelde ochtenden genoeg metingen hebben. | It only judges once at least 3 of resting heart rate, HRV, load and recovered mornings have enough readings. |
| week.range | Vorige week · {range} | Last week · {range} |
| week.early | Laatste 7 dagen · {range} | Last 7 days · {range} |
| page.title | Fitter of voorzichtig | Fitter or careful |
| page.lede | Je laatste weken naast de weken ervoor, alleen uit je eigen cijfers: een richting, geen verklaring. | Your recent weeks next to the weeks before, from your own numbers only: a direction, not an explanation. |
| page.cadence | Elke maandag komt het oordeel over de week ervoor. Is voorzichtigheid nodig, dan zie je dat ook midden in de week. | Every Monday brings the verdict on the week before. If you need to be careful, you see it midweek too. |
| section.evidence | Wat meetelt | What counts |
| section.evidenceSub | jij tegenover jezelf | you against yourself |
| section.weeks | De laatste 8 weken | The last 8 weeks |
| key | + in je voordeel · − in je nadeel | + in your favour · − against you |
| error | Je weekoordeel kon niet geladen worden. | Your weekly verdict could not be loaded. |
| signal.VO2_MAX | VO2 max | VO2 max |
| signal.FITNESS_AGE | Fitnessleeftijd | Fitness age |
| signal.RESTING_HR | Rusthartslag | Resting heart rate |
| signal.HRV | HRV | HRV |
| signal.LOAD | Belasting | Load |
| signal.RECOVERY | Herstelde ochtenden | Recovered mornings |
| signal.fitter.VO2_MAX | hogere VO2 max | higher VO2 max |
| signal.fitter.FITNESS_AGE | lagere fitnessleeftijd | lower fitness age |
| signal.fitter.RESTING_HR | lagere rusthartslag | lower resting heart rate |
| signal.fitter.HRV | hogere HRV | higher HRV |
| signal.careful.RESTING_HR | hogere rusthartslag | higher resting heart rate |
| signal.careful.HRV | lagere HRV | lower HRV |
| signal.careful.LOAD | veel belasting | a lot of load |
| signal.careful.RECOVERY | weinig herstelde ochtenden | few recovered mornings |
| row.VO2_MAX | van {then} naar {now} in 12 weken | from {then} to {now} in 12 weeks |
| row.FITNESS_AGE | van {then} naar {now} jaar in 12 weken | from {then} to {now} years in 12 weeks |
| row.FITNESS_AGE.context | {now} jaar · vergelijken kan na 12 weken meten | {now} years · comparison after 12 weeks of data |
| row.RESTING_HR | gemiddeld {now} bpm over 4 weken, de 4 weken ervoor {then} | {now} bpm on average over 4 weeks, {then} the 4 weeks before |
| row.HRV | gemiddeld {now} ms over 4 weken, de 4 weken ervoor {then} | {now} ms on average over 4 weeks, {then} the 4 weeks before |
| row.LOAD | {now}× je gemiddelde week, telt boven 1,3× | {now}× your average week, counts above 1.3× |
| row.LOAD.detail | {acute} in 7 dagen, {chronic} in een gemiddelde week | {acute} in 7 days, {chronic} in an average week |
| row.RECOVERY | {now} van {of} ochtenden hersteld | {now} of {of} mornings recovered |
| row.RECOVERY.few | {now} van {of} ochtenden hersteld · te weinig om te tellen | {now} of {of} mornings recovered · too few to count |
| row.nowOnly | {value} · nog te weinig om te vergelijken | {value} · too little to compare yet |
| row.value.FITNESS_AGE / RESTING_HR / HRV (VO2: bare number) | {now} jaar / {now} bpm / {now} ms | {now} years / {now} bpm / {now} ms |
| row.missing | nog niet genoeg metingen | not enough readings yet |
| row.notCounted (spoken) | telt niet mee | not counted |
| push.FITTER | richting fitter | toward fitter |
| push.CAREFUL | richting voorzichtig | toward careful |
| push.NONE | neutraal | neutral |
| push.BLOCKS (push NONE + valence WORSE) | houdt fitter tegen | holds back fitter |
| verloop.FITTER / STABLE / WATCH | fitter / op peil / voorzichtig | fitter / steady / careful |
| verloop.current (current week, null) | loopt nog | in progress |
| verloop.none (spoken; past null shown as —) | geen weekoordeel | no weekly verdict |
| verloop.wordA11y | weekoordeel: {word} | weekly verdict: {word} |
| verloop.weeksSub | dezelfde drie antwoorden en je weekoordeel | the same three answers and your weekly verdict |
| reason.WEEK_CAREFUL | Pas deze week op jezelf ({signals}) | Take it easier this week ({signals}) |
| reason.WEEK_CAREFUL.early | Je laatste 7 dagen: pas op jezelf ({signals}) | Your last 7 days: take it easier ({signals}) |
| reason.WEEK_FITTER | Je wordt fitter ({signals}) | You're getting fitter ({signals}) |
| because.WEEK_CAREFUL (mover) | je laatste weken | your recent weeks |
| because.WEEK_CAREFUL.early | je laatste dagen | your last few days |
| hold.WEEK_CAREFUL | Blijf op {kg} kg: pas deze week op jezelf | Stay at {kg} kg: take it easier this week |
| a11y.todayRow | Fitter of voorzichtig: {sentence} | Fitter or careful: {sentence} |
| door (Presteren page lead door) | Fitter of voorzichtig | Fitter or careful |
| cijfers.fitnessAge (rename, both clients) | Fitnessleeftijd | Fitness age |
| cijfers.capWeek (W17) | {score} geeft {base}. Je weekoordeel maakt het {final}. | {score} gives {base}. Your weekly verdict makes it {final}. |

## 8. Clients (both, design v4 "Steen en inkt", D27–D32 are binding)
- **Today (D27):** a week row under the Presteren answer (dashed hair rule, own ›, like the spot rows under Herstel).
  It shows the **effective** verdict as ONE line: the early sentence when `early` is non-null, else the settled
  sentence. The two are never stacked. The row is hidden while `learning.active`. On Today the Presteren line drops its
  VO2 tail (fold: "Korte nacht" ≈ 753 pt ≤ 780). Every Today row string is ≤ 35 characters.
- **Page "Fitter of voorzichtig" (D28)** (web route `/presteren/week`, app pushed screen):
  - the effective sentence plus its tail, the range line (`week.early` with `early`, else `week.range`), and the
    cadence line;
  - "Wat meetelt": the 6 evidence rows of `early.evidence` when `early` is non-null, else `evidence`. Each row has a
    + / − mark by valence (ink, no colour), a direction word, and muted (ink3) context/unjudged rows;
  - "De laatste 8 weken": the `weeks[]` words (the settled week is the "Vorige week" row);
  - the lede.
  The Presteren domain page gets a lead door "Fitter of voorzichtig ›".
- **Verloop (D29):** each week row shows its `fitness` word at the right end of the week line. The current week with
  null shows "loopt nog"; a past week with null shows "—".
- **Call / because / Kracht (D30):** the reason templates and the HOLD row above.

## 9. Stub (ADR 0006) and fixtures
| id | how | expect |
|---|---|---|
| F1 `fitter` | new `STUB_SCENARIO=fitter`: VO2 +1.5 over 12 weeks, RHR −2 bpm and HRV +4 ms (4 w vs 4 w), load steady | settled `FITTER`, `WEEK_FITTER` in the call when the level is ≥ NORMAL |
| F2 `default` | the existing default stub | `STABLE` (document the actual rows; if the default lands elsewhere, record it) |
| F3 `watch` | new `STUB_SCENARIO=watch`: the last full week's load ratio 1.4, RHR up 3 bpm over 4 weeks, ≤ 3 of 7 recovered mornings | settled `WATCH`, `WEEK_CAREFUL` cap NORMAL, a strength HOLD with `WEEK_CAREFUL` |
| F4 `early-watch` | new `STUB_SCENARIO=early-watch`: the settled week is normal, the current week's load ratio is ≥ 1.5 | `verdict` STABLE, `early.verdict` WATCH, `weeks[last].fitness` WATCH |
| F5 `new` | existing T3 | `verdict: null`, LEARNING `have/56` DAYS |

Fixtures (backend-written): `docs/adr/0020-fixtures/status-{fitter,stable,watch,early-watch,new}.json`
(`/api/status`) and `strength-week-hold.json` (`/api/strength`).

## 10. Test plan
- **core:** `WeekVerdictRules` table-driven tests at, below and above every threshold:
  - 1.0 VO2 and 1.0 fitness-age changes; the 0.5 × margin; 14 values per side;
  - ratio 1.3 / 1.5; `of` 4 with `2·now < of`; the 55-day history edge;
  - fewer than 3 judged rows; the WATCH / FITTER precedence; VO2 WORSE blocking FITTER; the order of `signals`;
  - ISO-week edges (Monday, Sunday, the year boundary).
- **core, call:** TodayCall with WEEK_CAREFUL (cap, priority, `because`) and WEEK_FITTER (never at EASY/REST, never
  raises).
- **core, strength:** StrengthCoach WEEK_CAREFUL hold, PART_* precedence, Done/Dismiss state, the return of the
  original advice.
- **app:**
  - STRICT shape test against the 0020 fixtures;
  - StatusScenariosTest for F1–F5;
  - `/api/home` and `/api/status` decide the same call (S26);
  - a strength e2e for the hold.
- **stub:** each new scenario syncs and gives its verdict through the services.
- **web/app:** fixture tests for all states, NL/EN copy, the page, the Verloop words, call reasons and the HOLD text.

## Rulings
| # | Ruling |
|---|---|
| W1 | Strength load = Garmin `training_load` (all 28 strength sessions have one, spike 2026-11-24). Sessions without a load (2 yoga) are not imputed. |
| W2 | Fitness age is context until a snapshot exists ≤ E−84. No history backfill: it would rest on an unverified API assumption (ADR 0003). |
| W3 | WATCH outranks FITTER. A single CAREFUL signal gives STABLE (W15: also a strong LOAD). |
| W4 | WEEK_CAREFUL and WEEK_FITTER never lead the verdict (S8 walk on). The week sentence belongs to Presteren. |
| W5 | The settled verdict holds for the whole ISO week (cap and holds included). The early warning can only add WATCH, never remove it. |
| W6 | Thresholds are calibrated by the real-data check on a DB copy (result: W15). Any change is recorded here. |
| W7 | LEARNING `have` is counted at the judged Sunday S, so clients show it as progress ("{have} van {need} dagen"), never as a countdown (design review). |
| W8 | Clients show the effective verdict as one sentence (early wins). The settled week stays visible in the 8-week list. The words in §7 are frozen after design review c3673f3. |
| W9 | `signals` follow row order; LOAD moves first only when strong (§3). The §6 example was corrected to row order (backend review 2026-11-24). |
| W10 | A WEEK_CAREFUL cap never turns an INSUFFICIENT_DATA call into a call (no level is invented from the week alone). |
| W11 | Row 5 `acute7d` / `chronic28dWeekly` are null when `ratio` is null. LEARNING `have` is clamped at 0 when S lies before the first stored day. The strength summary `nextKg` stays at `topKg` for week-held exercises. |
| W12 | Stub: the default stub's verdict depends on the weekday (its yoga week falls inside the judged week on weekdays → FITTER; Sunday → STABLE). The 0020 fixtures are generated for Sunday 2026-11-29 10:00 with seed `good-day` for F1/F3/F4, so the week reasons are not crowded out of the 3 shown reasons. `WeekVerdictService` takes `today` from the caller's single clock read (ADR 0009 B19), not its own Clock. |
| W13 | (backend review) A WEEK_CAREFUL hold has its own advice id `HOLD_WEEK:<exerciseKey>:<activityId>`. Done/Dismiss state never carries over between a week hold and a PART_* hold (`HOLD:<key>:<act>`) or the original advice. Ids stay opaque to clients. |
| W14 | (backend review) VO2_MAX / FITNESS_AGE `then` must be a different reading with a date strictly before `now`'s date; otherwise `then` is null (row not judged; VO2 shows `row.nowOnly`). The same applies to the ADR 0014 S16b VO2 `change12w` on the status card. |
| W15 | (user, 2026-11-24, after the real-data check) WATCH = ≥ 2 CAREFUL rows with ≥ 1 body row (RESTING_HR, HRV, RECOVERY); a strong LOAD (≥ 1.5) no longer makes WATCH alone (today's call already caps a high-load day via LOAD_HIGH). `strong` stays in the contract and still orders LOAD first in `signals`; the word `row.LOAD.strong` is removed (clients use `row.LOAD`). FITTER unchanged (user: keep 2 signs). Real-data check on a DB copy (27 settled weeks, 19 judgeable, counts only): current rule FITTER 2 / STABLE 7 / WATCH 10 / LEARNING 8, early 10 days in 5 weeks; W15 rule FITTER 2 / STABLE 11 / WATCH 6 / LEARNING 8, early 14 days in 5 weeks; strength sessions on effective-WATCH days 13 of 28 under both; fitness age judged in 0 weeks (W2); FITTER never blocked by VO2. |
| W16 | (web review) Unknown codes: an unknown `verdict` hides the Today week row; the page then shows no sentence or tail, only the range, the evidence and the weeks. An unknown `push` renders as NONE (neutral, not emphasised); an unknown `signal` row is skipped. The page's back link is a plain link to Vandaag, as on Alle cijfers (no history.back). |
| W17 | (app review, both clients) Alle cijfers receipt: `n` counts only the LIMITS reasons that bind the final level (`cap == level`), without READINESS and without WEEK_CAREFUL (a weekly verdict is not a reading "buiten je normaal"). When n = 0 and WEEK_CAREFUL binds, the receipt uses `cijfers.capWeek`; with n ≥ 1 the existing capLowered sentence stays. Example (early-watch fixture: base GO, LOAD_HIGH cap EASY, WEEK_CAREFUL cap NORMAL, final EASY) → "Eén signaal maakt het Rustige dag." (2026-12-16, ADR 0014 S32: the words "buiten je normaal" left this sentence, because a signal can be worse than the last 7 days and still inside the normal; EN "One signal makes it" / "{n} signals make it".) |
| W18 | (design review) Kracht lede when every open advice is a HOLD (common in WATCH weeks): both clients use "Voor nu geen zwaarder gewicht." / "No heavier weights for now." (the app's existing `ledeHold`), never "Je gewichten kloppen met je laatste trainingen.". Spoken push words and "Telt niet mee." start with a capital; the LOAD detail joins with ", " (web form). |
| W19 | (lead, 2026-12-02, user test: the English "Watch yourself" read as a warning) English only: "watch yourself" becomes "take it easier" in `verdict.WATCH`, `early`, `reason.WEEK_CAREFUL`, `reason.WEEK_CAREFUL.early` and `hold.WEEK_CAREFUL` (section 7). The Dutch words and the title "Fitter or careful" stay. |

## Amendment 2026-12-05 (ADR 0033 §3.3, §5.2)
- The week verdict is not used by a check-in-only call (a user without a Garmin key: no WEEK_CAREFUL, no WEEK_FITTER),
  and leaves the coach context (`body.weekVerdict`) for such a user. Manual workouts never feed the evidence rows.
