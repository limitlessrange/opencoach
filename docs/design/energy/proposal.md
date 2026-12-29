# Energie: screens, states and words (design, plan E7)

- Status: **proposal for E8a, E8b and E10** (ui-ux-designer, 2026-12-06). One design for the MVP and the insights: the
  insight parts (E9/E10) slot into places the MVP already has, nothing moves when they arrive.
- Binding inputs: ADR 0034 (all of it; §11.2 is the acceptance list), `docs/design/v4/system.md` (tokens, type, chart
  grammar), `agent-os/standards/frontend/design-anti-patterns.md`, ADR 0033 (functions, flow), ADR 0031 §9 (push words).
- Mocks (static, synthetic person, Monday 7 December 2026, real tokens from `frontend/app/globals.css`): `day.html`,
  `log.html`, `consent.html`, `settings.html`, `insights.html` with `energy.css` + `mock.js` in this folder. States by
  query: `day.html?state=ok|logged|evening|answered|stale|nodata|nogarmin|med|yesterday|consent|loading`, `&insights=1`
  adds the E9 parts, `&large=1` turns on large text. Shots: `shots/` (index in §14).
- Words: every new string is a row in the dated amendment of ADR 0034 §12 (§12.7-§12.12). Keys are named below in
  `code`; the client copies the ADR text verbatim.
- No component code, no contract change. Two contract-adjacent questions are in §13.

**In one paragraph.** Energie is one calm page: a big number with "rond 14:20 · 35 min geleden", one or two plain
sentences, one simple line chart with his own markers, one black button "Wat deed je?", the tiredness question, and a
short list of today's numbers. Everything he can do is one tap from there and every tap can be undone for 10 seconds.
Colour carries no meaning: words do. Large text is a token switch that makes everything bigger and higher in contrast
without moving anything. The insights add one line under the number ("Vanochtend: …") and one door at the bottom ("Wat
je ziet in je gegevens"), and the moment sheet gains two sentences about the curve around that moment.

---

## 1. The person and what follows from it

A person with limited energy (e.g. after an illness or injury): tires and gets overstimulated fast, may have less concentration and dexterity, uses the
iPhone home-screen web app (390 pt wide). So, beyond ADR 0034 §11.2:

- **One first read**: the number and its age. Nothing above it but the page title and the date line.
- **No decisions he did not ask for**: one ink button per screen (since V5-3 §2.5 that is the Primary: ink with the
  theme's hue as label in light, the hue fill in dark; "ink button" below means this Primary); everything else is a row, a text verb or an option.
- **Large, separate targets**: 56 px minimum everywhere on Energie (both text modes), 8 px between, tiles 88 px (100
  large). No target inside another target (the chart markers sit on the line, their list rows sit under the chart).
- **Nothing moves by itself**: no animation, no countdown bar on the undo, the 5-minute poll changes numbers silently.
- **Mistakes cost one tap**: logging, deleting a moment and changing an answer are all undoable or editable in place.
  Only the wipe has a second step.
- **The same words everywhere**: "rond" for every Body Battery time, "om" for his own logged times, "je gewoon" for
  his own normal, never a population word.

### 1.1 L5 acceptance criteria (ADR 0034 §11.2) and where each is met

| Rule | How |
|---|---|
| Body ≥ 20 (24 large), number ≥ 64 (96 large), nothing < 16 | *Amended 2026-12-07 by ADR 0035 B11 (owner: the text was sized for a much older reader than the people who use Energie):* with "Grote letters" off Energie uses the app's normal sizes, `--en-text` 17, `--en-small` 15, `--en-head` 20; with "Grote letters" on the floors below hold. `--en-text` 17/24, `--en-num` = `--fs-score` 64/96, `--en-small` 15/20 is the smallest Energie size. One exception: tile labels at 390 with large text are 22 (§4.1) |
| Text ≥ 7:1, chart line and markers ≥ 3:1 | Only `ink` and `ink2` for text on Energie (§2.3: lowest 7.20:1). `ink3` (5.07:1 light) is never text here. Line `bb` ≥ 4.08:1, markers `ink` ≥ 15:1 |
| Targets ≥ 56 × 56, 8 between, tiles ≥ 72 | `--en-tap` 56; tiles `--en-tile` 88/100; markers 36 drawn + 56 hit (a 10 px pseudo-element ring) |
| ≤ 6 blocks, one primary | Day view: number · chart+moments · Wat deed je? · check · numbers · doors. The one ink button is "Wat deed je?" |
| No carousel, swipe action or long press | None. The undo is a visible text verb; edit is a tap on a marker or row |
| Chart: one line, no grid, no y numbers, 06/12/18, threshold labelled, markers 32 with icon, text alternative | §3.2. Markers are 36 (the ring makes 32 inside); the threshold label is a key line above the plot (why: §3.2) |
| B1 Dutch, ≤ 15 words a sentence, "Body Battery" once, explained | "Body Battery" appears only in the "Wat is dit?" explainer. Every new row is ≤ 15 words a sentence |
| Never colour alone | Comparisons are words; markers carry icons; the selected option has a 2.5 px ink ring and a heavier weight, not a fill colour |
| No motion beyond 100 ms press; poll never announces a number | No transitions on Energie except the existing press. Live regions only for results of his own actions (§3.6) |
| Every log undoable 10 s; wipe two steps | §4.2, §4.4, §6.4 |

---

## 2. Tokens

### 2.1 Energie tokens (new, in `globals.css`, used only by `components/energy/**` and the Energie settings pages)

| Token | Normal | Large (`html[data-display="large"]`) | Use |
|---|---|---|---|
| `--en-text` | 1.0625rem (17; was 20, ADR 0035 B11) | 1.5rem (24) | every sentence, row label and value, button label, tile label |
| `--en-lh` | 1.4 | 1.4 | line height of `--en-text` prose (unitless, so it grows) |
| `--en-small` | 0.9375rem (15; was 17, B11) | 1.25rem (20) | age, comparison word under a row, axis labels, hints, block captions |
| `--en-head` | 1.25rem (20; was 22, B11) | 1.625rem (26) | block headings ("Hoe moe voel je je vandaag?", "Cijfers van vandaag") |
| `--en-num` | `var(--fs-score)` (64) | `var(--fs-score)` (96) | the number |
| `--en-tap` | 56px | 56px | every target on Energie |
| `--en-tile` | 88px | 100px | the log grid tiles |
| `--en-chart-h` | 168px; 220 from 1100 px | 196px; 240 from 1100 px | plot height |

All in rem except the tap/tile/plot sizes, so browser zoom and the 3440 root scaling (globals.css `min-width: 120rem`)
carry them.

### 2.2 Large text (ADR 0034 §1.5), with the gaps filled

`html[data-display="large"]` sets the §1.5 tokens and the increased-contrast palette. Implement the palette as a second
selector on the existing `prefers-contrast: more` blocks (`:root[data-display="large"]` and its dark twin), not a copy
with different values. Three tokens §1.5 does not list must join, or large text misses most of the UI (§10.1):

| Token | Large | Why |
|---|---|---|
| `--fs-subhead` | 1.1875rem (19, = `--fs-sub`) | 86 rules use it: section heads, `.ui-sub`, segment labels, chips |
| `--fs-tab` (new; normal 11px) | 1rem (16) | the tab label is a fixed 11 px today (`ui.css:28`, 10 px under 380 px, `:33`) |
| `--fs-takeaway` | 1.3125rem (21, = `--fs-body`) | `.ui-takeaway`, 3 uses, same role as body |

The headline roles (`--fs-verdict`, `--fs-lede`, `--fs-word`, `--fs-large-title`, 25-48 px) stay: they are already
large, and growing them pushes the first read down. This is a token amendment to ADR 0034 §1.5 for the lead (§13 Q-D1).

### 2.3 Colour on Energie (measured, WCAG 2.x; light / dark / light IC / dark IC)

| Pair | Ratio | Rule |
|---|---|---|
| `ink` on `bg` · `surface` · `surface2` | 15.70 / 17.11 / 16.74 / 20.62 · 18.51 / 15.55 / 20.62 / 18.41 · 16.71 / 13.73 / 18.62 / 16.47 | text, ≥ 7 |
| `ink2` on `bg` · `surface` · `surface2` | 7.20 / 9.98 / 11.13 / 14.37 · 8.49 / 9.07 / 13.71 / 12.83 · 7.67 / 8.01 / 12.38 / 11.47 | text, ≥ 7 |
| `ink3` on `bg` · `surface` | **5.07** / 6.97 / 8.13 / 11.76 · **5.97** / 6.34 / 10.01 / 10.49 | not text on Energie |
| `bb` (line) on `surface` · `bg` | 4.81 / 11.88 / 6.82 / 15.45 · 4.08 / 13.08 / 5.53 / 17.31 | graphic, ≥ 3 |
| `edge` (option/tile outline) on `surface2` · `surface` | 3.55 / 4.26 / 8.32 / 8.81 · 3.94 / 4.83 / 9.21 / 9.85 | boundary, ≥ 3 |

Colour roles follow v4 §2.4: `bb` is the curve's identity (the same ▲ hue as Body Battery on Vandaag), never a verdict.
No green/red anywhere: "Onder jouw grens" is a sentence in ink, not a red number.

---

## 3. The Energie day view (`/energie`)

### 3.1 Layout

Phone (< 1100 px): one column, gutter 20, blocks 24 apart. Wide (≥ 1100 px): two columns 7 : 5, gap 48: left = blocks
1 and 2, right = blocks 3-6 (the same `display: contents` + `order` pattern as `.ui-cols`, so reading order equals
visual order at every width). Content ≤ 75rem like every tab root.

```
Energie                                   (⚙)   <- large title; the round settings button of every tab root
Maandag 7 december                ‹ Gisteren   <- en-small ink2 · text button en-text 600, 56 tall
▲ 22 van 100      rond 14:20                   <- block 1: ▲ bb mark 14, number en-num 640 wdth 84,
                  35 min geleden                  "van 100" en-small ink2; right: time en-text ink, age ink2
Onder jouw grens van 25.                       <- only when now ≤ threshold and not stale; ink 640
Lager dan je gewoon hebt rond deze tijd (35 tot 50).
Vanochtend: minder dan je gewoon hebt.     ›   <- E9: a 56 px row between hairlines (§9.1)
Wat is dit?                                     <- explainer, 56 hit
┌ panel ────────────────────────────────────┐  <- block 2 (surface, r 20, inset 16)
│ - - - Jouw grens 25                        │
│      ╱‾‾╲  (◎)                             │  plot: one bb line, dashed ink2 limit, markers, ● now
│ ────╱────╲──(◎)─●- - - - - - - - - - - - - │
│ ─────────────────────────────────────────  │  base line edge 1 px
│        06:00      12:00      18:00         │
│ ───────────────────────────────────────── │
│ Vandaag gedaan                             │  en-small 600 ink2
│ (◎) Bezoek               10:00   ›        │  rows 56+, icon ring 36
│     1 uur 30 min                           │
└────────────────────────────────────────────┘
[ +  Wat deed je? ]                              <- block 3: the one ink button, full width, 56, pill
Vastgelegd: Rust om 14:20. Ongedaan maken       <- result line (polite), only after a log
┌ panel ────────────────────────────────────┐  <- block 4 (until 16:00 here; from 16:00 under block 1)
│ Hoe moe voel je je vandaag?                │
│ [ Niet moe        ]  … five options, 56    │
└────────────────────────────────────────────┘
Cijfers van vandaag                             <- block 5: ruled rows on bg
Energie bij opstaan                      62
lager dan je gewoon
… Laagste vanaf 8 uur ’s ochtends · Slaap · Stress gemiddeld · Rustpols · HRV
Wat je ziet in je gegevens               ›     <- block 6: door rows (E9 adds the first)
Instellingen voor Energie                ›
```

Measured page height at 390 (mock, full OK day, check unanswered): 2,144 normal, 2,417 large; first screen (844) ends
inside block 2, so number, sentences and the chart top are always above the fold.

### 3.2 Block 1: the number

- **Number**: `now.level`, `--en-num`, weight 640, `font-stretch: 84%`, tabular. "van 100" (`energy.unit.of100`) beside
  it on the baseline. A 14 × 13 `bb` triangle before it ties the number to the line colour (shape + hue, as v4 §2.2).
- **When**: `energy.at` ("rond 14:20") on line 1, the age (`energy.age.min` / `.hour`) on line 2 in `ink2`. The two
  sit right of the number when they fit and wrap under it otherwise (large text at 390 wraps; both are fine).
- **Sentences** (each its own `<p>`, `--en-text`):
  1. `energy.belowLimit` "Onder jouw grens van {n}." in 640, only when `now.level ≤ threshold` and not stale. New: the
     wish's "weet ik of ik moet rusten" needs the limit in words, not only as a dashed line.
  2. The comparison: `energy.usual.{BELOW|WITHIN|ABOVE}` with low/high, or `energy.usual.learning` while
     `usual.valid` is false.
- **Outlook** (E9, §9.1). Absent in the MVP; no space reserved (it is a row that appears once, on a new day).
- **Explainer**: the existing `Disclosure tone="explain"` with `common.explain` "Wat is dit?" as the summary, at
  `--en-small` 600 and a 56 px summary (not 28). Body: `energy.explain.1-3`, `--en-small` ink, the straight `ink2` rule.
  This is the one place "Body Battery" is named.
- **Stale** (`now.stale`): the time and the age both go `ink` 640 (the age leads), sentence 1 and 2 are replaced by
  `energy.stale` with a 3 px ink rule at its start (the error-line look, not a tinted box). The number stays: it is
  true, just old.

### 3.3 Block 2: the chart and "Vandaag gedaan" (one `surface` panel)

- **Plot**: x = 00:00-24:00 local (the whole day, the future part empty: honest about "so far"), y = 0-100 fixed (Body
  Battery's own scale; never fitted to the data), height `--en-chart-h`. No grid, no y labels.
- **Line**: the display series (§3.6 of the ADR: ≤ 96 points), `bb`, 3 px, round joins, `vector-effect:
  non-scaling-stroke`. A gap of > 60 min between two points breaks the line (two paths), so a missing hour never reads
  as a straight decline. Points from own samples need no different look (the age already says "rond").
- **Now**: a 14 px `ink` dot with a 3 px `surface` ring on the last point. Not on past days.
- **Limit**: one dashed `ink2` line (1.5 px, 6 5) at `threshold`, plus a **key line above the plot**: a 30 px dash and
  `energy.threshold.label` "Jouw grens 25" (`--en-small` 600 ink2). Not an in-plot label: at 390 with large text the
  label ran into the line and the now dot in the afternoon, when he looks most. The key names the line by its own dash,
  so it is still a direct label in the sense of the chart grammar.
- **Time labels**: 06:00, 12:00, 18:00 at 25/50/75 %, HTML text `--en-small` ink2 (never SVG text in a scaling
  viewBox).
- **Markers**: one per moment at `at`, centred on the line (the line's level at that time; after the last point: the
  last level). 36 px circle, `surface` fill, 2 px `ink` ring, the category icon 22 px in `ink` (stroke 2). Hit area
  56 (pseudo-element). Two markers closer than 40 px go into lanes: the later one 46 px higher with a 1.5 px `ink2` stem
  down to the line. Tap = the moment sheet (§4.4). Accessible name `energy.marker.label` ("Bezoek om 10:00. Aanpassen").
  Moments are drawn on past days too (no now dot).
- **Questions** (2026-12-27, #339): a 24 px dashed ring with "?" at a moment that stands out, at most two, each with a row in the list
  below. Look and sheet: `docs/design/ux/2026-12-27-energie-events.md` §2-§7; placing, states and focus: ADR 0034 §20.14.
- **Garmin's events strip: dropped.** (A nap Garmin saw can now be a question, above; the strip stays out.) ADR §11.2 lets the designer drop it. A second row of shapes under the axis is
  the "complicated chart" the wish rules out, and a Garmin-detected nap without his tap would ask "did I log it?".
  `garminEvents` stays in the contract for E9's Garmin items (§9.3); the web does not draw it.
- **Text alternative**: the figure's `<figcaption class="sr">`, built from `energy.chart.alt.*` (start, wake, lowest,
  now, limit, moments). The plot is `aria-hidden`; markers are real buttons after the caption in the DOM.
- **Fewer than 3 line points** (early morning): no plot, no key; the panel holds only the list (v4 §6.11).
- **"Vandaag gedaan"** (`energy.moments.title`), under a hairline: one row per moment, newest last (time order):
  36 px icon ring · name `--en-text` 600 (own names wrap, `overflow-wrap: anywhere`) and its duration
  (`energy.dur.*`) under it in `ink2` · time "10:00" (no "om", no "rond": it is his own entry) · chevron `ink2`. Row
  = one button, 56+, opens the moment sheet. Empty: `energy.moments.none` "Nog niets vastgelegd." Cap: none needed
  (a day holds a handful); if a day passes 8 moments, show 8 and `energy.moments.more` "Nog {n} ›" opening the full list
  in the moment sheet's list mode.

### 3.4 Block 3: "Wat deed je?"

The page's one primary: full-width ink pill, 56, `+` icon and `energy.log.ask`. Opens the grid sheet (§4.1). After a
tap in the grid the sheet closes, focus returns to this button, the new marker and row appear, and the result line
under the button reads `energy.log.done` "Vastgelegd: Rust om 14:20." + text verb `energy.log.undo` "Ongedaan maken"
(`role="status"`, polite, announced once). After 10 s the verb is removed and the line stays until he leaves or logs
again (no jump). If focus was on the verb when it goes, focus moves to the button (anti-pattern 2026-12-05: never drop
focus to the page top). Undo deletes the moment and the line becomes `energy.log.undone` "Weggehaald." A failed save:
`energy.log.failed` in the same line, no marker; the retry is the grid again (same client uuid, so no double).

### 3.5 Block 4: the check

A `surface` panel, the one form on the page (v4 "form panel").

- **Unanswered**: legend `energy.check.ask` at `--en-head` 680; five options `energy.check.1-5` stacked, each a full-width
  radio (`role="radio"` in a `radiogroup`), 56 tall, 8 apart, `surface2` fill + 1 px `edge` ring, label left
  `--en-text`. Order top to bottom = the scale (1 Niet moe … 5 Uitgeput), so the direction is on screen without a
  number or colour. Selected: `surface` fill, 2.5 px ink ring, 680, a check icon right (D72: never an ink fill). Tap =
  saved (`PUT /api/energy/check/{date}`); arrow keys move, Space selects.
- **Answered** (same visit and later): one line `energy.check.answer` "Gevoel vandaag: **Erg moe**" + text verb
  `energy.check.change` "Aanpassen" (re-opens the five options in place, the current one selected). Under it, while
  `overLimit` is null: `energy.check.overLimit` with Ja / Nee side by side (`energy.check.yes/no`, two 56 px options);
  answered, it becomes a second line under it (`energy.check.answer.overYes` / `.overNo`, "Over je grens: ja"). **Deviation:** the ADR says
  the card shows "until answered"; it stays as this one compact line instead, so changing the answer is one tap where
  he gave it, and nothing jumps away under his finger. ~72 px.
- **Position**: block 4 before 16:00 local; from 16:00 while unanswered it moves directly under block 1 (phone order
  1 · 4 · 2 · 3 · 5 · 6; wide: top of the right column). Decided at render, never moved while the page is open.
- **Failed save**: the option reverts, `energy.check.failed` under the options (`role="alert"`).

### 3.6 Block 5: "Cijfers van vandaag" (`energy.rows.title`)

Ruled rows on `bg` (no panel), each 56+: label left `--en-text` ink, value right `--en-text` 640 tabular with its unit
in `--en-small` ink2, the comparison word under the label (`energy.cmp.*`, `--en-small` ink2). Order:

| Row | Value | Word |
|---|---|---|
| `energy.row.wake` Energie bij opstaan | `wake.level` | `energy.cmp.{wake.comparison}` |
| `energy.row.lowest` Laagste vanaf 8 uur ’s ochtends (also on Gisteren, #373) | `lowest.level` | `energy.at` with `lowest.at` ("rond 13:45") |
| `energy.row.sleep` Slaap | `sleepMinutes`, the app's sleep format (as Vandaag) | `energy.cmp.{sleep}` |
| `energy.row.stress` Stress gemiddeld | `stressAvg` + `energy.unit.of100` | `energy.cmp.{stress}` |
| `energy.row.restingHr` Rustpols | `restingHr` + `energy.unit.perMin` | `energy.cmp.{restingHrCmp}` |
| `energy.row.hrv` HRV | `hrv` + `ms` | `energy.cmp.{hrvCmp}` |

- A null value shows the em dash and no word (a screen reader hears `energy.row.none`, #374); a null comparison shows no word (never "zoals gewoonlijk" by default).
- **Medication** (`greyed` lists the row): label and value `ink2` at weight 400, no word, and after the HRV row the
  note `energy.med.note` (`--en-small` ink, 3 px `ink2` rule). The two heart rows are last so the note follows them.
  **Deviation:** the ADR names `--ink-3`; `ink3` is 5.07:1 on light `bg`, under §11.2's 7:1, so `ink2` + weight + the
  missing word carry "greyed".
- `energy.side` ("Gevoel: … · Energie bij opstaan … · Laagste vandaag …") is **not drawn**: at 20-24 px the joined line
  wraps with a separator at a line start (anti-pattern 2026-12-03). The same three facts are the check line and the
  first two rows, in that order. The row can stay in §12 for the app (rows are never removed by the designer).
- Polling (every 5 min while visible + on focus): values change in place, no live region, no animation.

### 3.7 Block 6: doors

Door rows between hairlines, 56, `--en-text` 600, chevron `ink2`: E9 `energy.patterns.title` "Wat je ziet in je gegevens"
first, then `energy.settingsDoor` "Instellingen voor Energie". **Deviation:** ADR §6.4 moves the settings to "a small
settings button in the header" from E9. The header already carries the global round settings button on every tab root
(ADR 0028 §7); a second gear meaning "Energie settings" next to it would be ambiguous for exactly this person. A named
door row is a 56 px target with words and costs nothing in the block count.

### 3.8 States (first match; ADR §6.3)

| State | Block 1 | Block 2 | 3 | 4 | 5 | 6 |
|---|---|---|---|---|---|---|
| loading | static `band` blocks at final sizes (date, number 96, sentences 64), no shimmer; `role="status"` "Laden" sr-only | band 300 | band pill | band 380 | — | — |
| error (nothing shown yet) | `energy.error` + `energy.retry` (outline), the existing `.answerError` rule | — | — | — | — | door to settings |
| `CONSENT_MISSING` | `energy.consentMissing` + primary `energy.consentMissing.read` (opens the consent sheet with the new version) + `energy.consentMissing.kept` | — | — | — | — | — |
| `NO_GARMIN` | date line + `energy.noGarmin` + door `energy.noGarmin.connect` › (Instellingen › Koppelingen#garmin) | list only | ✓ | ✓ | — | ✓ |
| `NO_DATA_YET` | date line + `energy.none`; E9: the outlook row if any | list only (no plot < 3 points) | ✓ | ✓ | rows that exist | ✓ |
| `OK` | §3.2 | §3.3 | ✓ | ✓ | ✓ | ✓ |
| `OK` + stale | §3.2 stale | ✓ | ✓ | ✓ | ✓ | ✓ |
| medication | unchanged | unchanged | ✓ | ✓ | §3.6 greyed + note | ✓ |

A failed background poll keeps the last view (ui-states standard).

### 3.9 Gisteren (`/energie?date=<yesterday>`)

The same view without block 1: header `‹ Vandaag` (back, 56) over the title `energy.yesterday` "Gisteren", the date
line under it; the chart without a now dot; "Gisteren gedaan" (`energy.moments.titleYesterday`); the button
`energy.log.askYesterday` "Wat deed je gisteren?"; the check with `energy.check.askYesterday` /
`energy.check.overLimitYesterday` / `energy.check.answerYesterday`; rows titled `energy.rows.titleYesterday`; doors.
Logging for yesterday cannot use "now": a tile tap opens the moment sheet with the time field required (empty) and
"Opslaan" (§4.4). Only today and yesterday are reachable here (writes allow only those, ADR §4.2); older days are not
linked (the contract reads 28 days for the insights, not for browsing).

---

## 4. Logging

### 4.1 The grid sheet ("Wat deed je?")

A modal `<dialog>`: phone = the whole screen on `bg` (opaque; v4 forbids glass and alpha overlays); ≥ 700 px = a
38rem `surface` panel (r 22, 1 px `hair` ring) centred on a `bg` backdrop. Bar: `energy.log.ask` as the title
(`--fs-lede` 760 wdth 86) and the text verb `energy.close` "Sluiten" (56). Escape closes; focus starts on the first tile
and returns to the button.

- **Grid**: 2 columns, 8 gap. Order: the six fixed (`energy.cat.*`, ADR order), own categories (oldest first), then the
  add tile. Tile = one button: icon 30 (stroke 2) over the label (`--en-text` 640, `font-stretch: 86%`), left-aligned,
  `surface` fill + 1 px `edge` ring, r 20, min height `--en-tile`. The add tile: 2 px dashed `edge`, no fill, `+` icon,
  `energy.cat.add`; it spans both columns when it would sit alone. Large text at 390: the label is
  `min(24px, 14.6cqi)` (22 px in a 171 px tile) so "Boodschappen" stays one word; the only Energie text under the 24
  floor, and only there. Own names wrap at spaces and hyphenate last (`hyphens: auto`, `lang="nl"`).
- **Hint** under the grid: `energy.log.hint` "Eén tik legt het vast, met de tijd van nu. Tijd en duur pas je daarna
  aan." (`--en-small` ink2).
- **At 5 own**: the add tile is replaced by `energy.log.limit` (text, not a disabled tile).
- One tap = `PUT /api/energy/moments/{new uuid}` with `at` = now, the sheet closes at once (optimistic), §3.4.

### 4.2 Undo

10 s, the result line's text verb (§3.4). The same pattern after deleting a moment (`energy.moment.deleted`
"Verwijderd: Bezoek." + "Ongedaan maken", which re-PUTs the same uuid and fields).

### 4.3 Own activity form (from the grid's add tile, and from Instellingen › Energie)

Sheet, bar: `energy.own.title` "Eigen activiteit" + `energy.cancel` "Annuleren". Field `energy.own.name` (48 → 56
tall, `--en-text`, `maxlength=24`, hint `energy.own.nameHint`), then `energy.own.icon` "Plaatje": 12 radio tiles, 4
columns, 56+ (aspect 1.15), icon 28, the selected one 2.5 px ink ring + a 10 px ink dot top-right (D72, no fill).
Accessible names `energy.own.icon.*`. Default selection: none; the save stays enabled and a missing picture is
`energy.own.error.icon` under the tiles (never a disabled button).

- From the grid the primary is `energy.own.saveLog` "Opslaan en vastleggen": creates the category and logs it now (he
  opened the grid because he did it), undo removes only the moment. Under it `energy.own.after` "Daarna staat {name}
  tussen je activiteiten."
- From settings the primary is `energy.save` "Opslaan"; editing an existing one adds the destructive group
  `energy.delete` "Verwijderen" + `energy.own.delete.note` "Wat je al vastlegde, blijft bewaard." (archive per §4.4),
  confirmed inline (Annuleren first, outline verb).
- Errors under the field (`aria-invalid`, words): `CATEGORY_INVALID name` → `energy.own.error.name`; `CATEGORY_EXISTS`
  → `energy.own.error.exists`; `CATEGORY_LIMIT` → `energy.log.limit`.

### 4.4 The moment sheet (from a marker or a "Vandaag gedaan" row)

Bar: the category name + "Annuleren". Then (E9) the effect (§9.2), then `energy.moment.time` "Hoe laat?" (native
`type=time`, 56, `--en-text`), `energy.moment.duration` "Hoe lang?": nine radio options in 3 columns, 56+:
`energy.moment.duration.none` "Weet ik niet", 15, 30, 45 min, 1 uur, 1 uur 30 min, 2, 3, 4 uur (labels from
`energy.dur.*`; a stored value outside the set shows as a tenth, selected option). Primary `energy.save`. Destructive
group last (hairline + 24 gap): `energy.delete` as a `surface` verb row + `energy.moment.delete.note` "Daarna kun je
het nog 10 seconden ongedaan maken." Delete closes the sheet and shows the undo line under block 3.
Errors: `MOMENT_INVALID at` → `energy.moment.error.time`. Opened from Gisteren's grid: time empty and required.

---

## 5. Consent and medication (Functies, flow step 2, the consent-missing state)

### 5.1 Consent sheet (`energie-1`)

The sheet frame of §4.1 with no close verb (the two buttons are the way out). Title `energy.consent.title`, focus on it
(`tabindex=-1`). The five §12.2 texts as a definition list, each with a short label (`energy.consent.h.*`: "Geen medisch
hulpmiddel", "Wat we bewaren", "Waar het staat", "Wie het krijgt", "Stoppen"): label 10rem column ≥ 520 px, stacked
above on a phone, `--en-small` 640 ink; text `--en-text`. The labels make the text scannable for someone who tires
reading; the coach consent (V10) uses the same geometry.

Buttons at the end of the text (never pinned), stacked full width: primary `energy.consent.agree`, then secondary
outline `energy.consent.later`. "Niet nu" closes, leaves the switch off and puts focus back on it; no result line
(nothing changed). Agree: `POST /api/energy/consent`, then the medication step in the same sheet; on
`CONSENT_VERSION_MISMATCH` re-read and show the new text (`energy.consent.changed` above it).

### 5.2 Medication step

Title = `energy.med.question` (the lede style, it is the whole screen's question), `energy.med.why` under it, then Ja /
Nee side by side (two 56 px radio options, `energy.med.yes/no`). A tap saves (`PUT /api/energy/settings
{heartRateMedication}`) and closes the sheet; then `PUT /api/functions/energy {on:true}` and Functies shows
`fn.done.energy.on`. A quiet text verb `energy.med.unsure` "Weet ik niet" saves `null`, shows
`energy.med.unsure.note` and a primary `energy.next` "Verder". "Weet ik niet" is new: a person may not know whether
their heart or blood-pressure medicine is a beta blocker; a forced yes/no would be a guess stored as fact.

---

## 6. Instellingen › Energie (`/settings/energie`)

One 38rem column, the Settings page grammar (group captions `--en-small` 600 ink2, rows 56 between hairlines), but at
Energie sizes because he will come here.

1. **Melding bij lage energie** (`energy.settings.pushGroup`): the switch row `notify.type.energyLow` + sub
   `energy.settings.push.sub` (the same stored value as Meldingen). Switch drawn 60 × 36 (the row is the target). When
   this device has no push subscription, a door `energy.push.setup` › to Meldingen under it.
   **Jouw grens** (`energy.limit.title`, sub `energy.limit.sub`): − / value / + steppers, 56 round outline buttons,
   the value `--fs-readout` 640 tabular (`<output>`, polite: his own action, announced once per tap). Each tap saves
   (debounced 600 ms, newest wins); at 5 or 60 the button stays focusable with `aria-disabled` and the sub line becomes
   `energy.limit.edge`. Steps of 5.
2. **Middel dat je hartslag verandert** (`energy.med.label`): a two-option segmented control Ja | Nee at `--en-tap`
   (null = nothing selected + `energy.med.none` under it), sub `energy.med.settingsNote`.
3. **Eigen activiteiten · {n} van 5** (`energy.own.listTitle`, `energy.own.count`): rows icon ring + name ›, then the
   add row (dashed ring). At 5: the add row becomes `energy.log.limit` without the "Instellingen › Energie" pointer:
   `energy.own.limitHere`.
4. **Afspraken** (`energy.consent.row`) › value `energy.consent.row.value` "akkoord op {date}": opens the consent text
   read-only (no buttons, "Sluiten").
5. **Destructive last** (hairline, 24 gap): `energy.wipe` as a `surface` verb row. Tap opens the inline confirm (v4 §5
   web rule): `energy.wipe.what` (ink, `--en-text`), `energy.wipe.keeps`, then **Annuleren first** (focus lands on it)
   and the outline `energy.wipe.confirm` "Ja, wis alles" (2.5 px ink outline, no ink fill: the one ink button of the
   page is not a destructive one). Done: the page becomes `energy.wipe.done` with an ink rule + door `fn.hidden.link`
   "Naar Functies" ›; failed: `energy.wipe.failed`, the confirm stays.

When Energie is off this page shows the hidden-route line `fn.hidden.energy` + "Naar Functies" (ADR 0033 D93), except
right after a wipe (above).

---

## 7. Instellingen › Weergave (`/settings/weergave`) and the settings root

- **Root**: a new group row `display.title` "Weergave" › directly under Functies, value `display.value.large` "Grote
  letters" / `display.value.normal` "Gewoon". (Functies' value becomes `settings.functions.valueAll`.)
- **Page**: the switch row `display.large` + `display.large.sub`. A tap writes `PUT /api/display {largeText}` and sets
  `data-display` at once from the 200 body (the cookie follows), so the page he is on is the preview: no picture, no
  sample text. Failed: the switch reverts, `display.failed` (alert).
- **Beginscherm** (`display.start`): segmented Vandaag | Energie (`display.start.today/energy`) + `display.start.sub`.
  Shown only while Energie is on; else one line `display.start.needsEnergy` + door "Naar Functies".
- These rows use the app's ordinary settings sizes (`--fs-body`), not `--en-*`: Weergave is for everyone.

---

## 8. Functies, the first-login flow, Meldingen, tabs

- **Functies row** (Instellingen › Functies and flow step 2, `useFunctionSwitches`): a fourth `Toggle` after Gewicht:
  label `fn.energy`, consequence `fn.energy.on` / `fn.energy.off`, no reason line (`why` is null for energy). Turning
  it on with `consent` ≠ `CURRENT` does **not** flip the switch: it opens §5.1; the switch turns on only after the
  medication step (or immediately with a current consent). `409 ENERGY_CONSENT_REQUIRED` → open the sheet again.
  Result line `fn.done.energy.on/off` as the other rows.
- **Start row**: while Energie is on, a second toggle indented under it (16 px start inset, a 2 px `hair` rule):
  `fn.energy.start` + `fn.energy.start.sub`; it writes `PUT /api/display {startScreen}`. Off → `TODAY`.
- **Flow step 2**: the same two rows in the panel; the live tab-bar preview gains the Energie tab (second, or first
  when the start row is on).
- **Welkom**: one switch row `display.large` + `display.large.sub` between the three steps and "Begin" (mock
  `settings.html?view=welkom`), so the rest of the flow is readable. It writes at once.
- **Meldingen**: the types list gains `notify.type.energyLow` + `notify.type.energyLow.sub` as its first row (T6 is
  first in priority); hidden while `energyLow` is in `hidden`.
- **Tab**: label `fn.energy`; icon = a dipping line ending in a dot (`mock.js` `energy`), 24, stroke 1.75, the Icons.tsx
  grammar (outline when not selected; selected = stroke 2.25, no fill: a line has nothing to fill). Order per ADR §1.2.
  The tab label uses `--fs-tab`.

---

## 9. Insights (E9 data, E10 web)

### 9.1 The outlook line and its detail

- **Line** in block 1, after the sentences: a 56 px row between hairlines, "**Vanochtend:** minder dan je gewoon hebt."
  (`energy.outlook.{level}`, the word "Vanochtend:" in 640) + chevron; opens the detail sheet.
  `WAITING` → `energy.outlook.waiting`, `LEARNING` → `energy.outlook.learning`: same row, `ink2`, no chevron, not a
  button. No number, no ring, no colour (ADR §10.1 Rejected).
- **Detail sheet**: title `energy.outlook.title` "Vanochtend" + Sluiten; the level sentence in 640; the four signals as
  ruled rows (`energy.outlook.sig.*` left, the word right: `energy.outlook.cmp.{BELOW|WITHIN|ABOVE}` "lager / zoals
  gewoon / hoger" in 640, `energy.outlook.cmp.none` when `cmp` is null, `energy.outlook.cmp.excluded` "telt niet mee"
  in `ink2` 400 when `excluded`); with an excluded signal the note `energy.outlook.excluded` (ink2 rule); then
  `energy.outlook.likeToday` or `energy.outlook.likeToday.none`; last `energy.outlook.basis` "Vergeleken met je eigen
  laatste 4 weken." The words are valence-free on purpose: "lager" sleep is not called "slecht".

### 9.2 The moment effect (in the moment sheet, §4.4)

A section at the top: heading `energy.effect.title` "Je energie rond dit moment" (`--en-text` 680), then:

- with `effect.usualDelta`: `energy.effect.moment` with `{usual}` = `energy.effect.usual.lower|higher|same` ("Van 48
  naar 31. Gewoonlijk rond die tijd: 8 lager."), then in 640 `energy.effect.extra.more|less|same` from `extra` ("Je
  energie zakte 9 meer dan gewoon.");
- without it: `energy.effect.moment.noUsual` "Van 48 naar 31.";
- `effect` null: `energy.effect.none`.

No mini chart: the curve is one tap back, and two numbers in a sentence are easier than a second plot.

### 9.3 "Wat je ziet in je gegevens" (`/energie/gegevens`)

Pushed page, `‹ Energie`, title `energy.patterns.title`. Phone order; wide (≥ 1100) two columns 7 : 5 (left: note,
count, cards; right: moment effects, progress).

1. **The note first, always**: `energy.patterns.note` at `--en-text` 560 with a 3 px ink rule. Never in a disclosure,
   never below the fold, also when there are no cards.
2. `energy.patterns.since` "Je legde {n} dagen iets vast, sinds {date}." (`--en-small` ink2): the wish's "logs ≥ 4 days
   a week" made visible to him only.
3. **"Wat vaak samen voorkomt"** (`energy.patterns.cards.title`): one compact ruled list, a row per OK card (anti-pattern
   2026-11-21: no box per item). Row: icon 20 + item name (`energy.cat.*`, the own name, the journal item's name, or
   `energy.item.label.GARMIN_*`) in `--en-small` 600 ink2; the sentence `energy.patterns.{metric}.{valence}` with
   `{item}` = `energy.item.*` (in-sentence form: "bezoek", "een dutje", own names as typed); the count line
   `energy.patterns.count` "8 dagen met, 23 dagen zonder." No strength badge, no effect size number, no "AI" framing
   (anti-pattern 2026-11-20); the ADR's ranking orders the rows. Empty: `energy.patterns.empty`.
4. **"Rond je momenten"** (`energy.patterns.effects.title`): one row per `momentEffects` item, `energy.effect.item.more|
   less|same`. Hidden when empty.
5. **"Nog niet genoeg dagen"** (`energy.patterns.progress.title`): ≤ 5 rows, name + a 5-square tally (filled = days
   with, ink; empty = `edge` ring) + `energy.patterns.progress.row` "{n} van 5"; the sr text of each row is the fixed
   `energy.patterns.progress` sentence (so the template is not repeated on screen). Then `energy.patterns.how`. This
   is a capped list of named items rather than the single "closest item" line of the 2026-11-21 anti-pattern because
   here the names are the point: he sees which of his activities is about to say something.

*Amended 2026-12-27 (#336, ADR 0034 §19.4-19.6):* between 4 and 5 stands "Nog geen duidelijke samenhang"
(`energy.patterns.unclear.title`): a heading and one plain line of names at body size, no icons, no box, no number.
`energy.patterns.how` stands once, under the last of that line and list 5. No cards beside that line:
`energy.patterns.none`, never the invitation to log more.

`CONSENT_MISSING` shows the §3.8 consent block.

---

## 10. Large-text pass over the existing screens

Method: read every stylesheet for sizes and line heights that do not follow the tokens (no build, no Docker in this
batch, so these are **predicted** from the code; E8a re-checks each with screenshots at 390 large, light and dark).
§1.5 changes tokens only, so anything hard-coded stays small, and anything with a fixed px line height overlaps.

### 10.1 What breaks, everywhere (fix once, in the shared files)

| # | Problem | Evidence | Smallest fix |
|---|---|---|---|
| G1 | `--fs-subhead` (86 rules) is not in §1.5: section heads, sub lines, segmented labels, chips stay 15 | `grep var(--fs-subhead)` | add `--fs-subhead` 19 to the large set (§2.2) |
| G2 | Tab labels fixed 11 px (10 under 380) | `app/ui.css:28, :33` | `--fs-tab` token, 16 large (§2.2); 5 tabs at 390 fit "Vandaag"/"Verloop" at 16 (≈ 62 px of 78) |
| G3 | **~75 fixed px line heights** next to token sizes: `--fs-cap` with `line-height: 14px` (16 px text in 14 px lines = clipped, overlapping when wrapped), `--fs-foot` with 18px, `--fs-sub` with 21px, `--fs-body` with 24px | e.g. `status.css:117, :494` (`.v4-capt`, `.v4-band-lab`), `food.css:30, :303-314`, `onboarding.css:76`, `ui.css:255-271` (text fields), `settings.css:48` (`.st-note`), `users.css`, `coach.css`, `strength.css` | replace each px value by its unitless ratio (14/12 → 1.1667, 18/13 → 1.3846, 21/15 → 1.4, 23/17 → 1.353, 24/17 → 1.4118, 20/15 → 1.3333): identical at normal size, grows with large text. Mechanical, one commit |
| G4 | Targets stay 44: `min-height: 44px` in the shared controls (buttons, `.ui-seg label`, `.ui-chip`, `.ui-link`, `.ui-back`, `.ui-row-d > summary`, `.ui-more > summary`, `.fn-hidden-link`); `.st-row` 48; `.nf-toggle` 48 | `ui.css:41-231`, `settings.css`, `notify.css` | `min-height: var(--tap-min)` in those rules (44 normal, 56 large); `.st-row`/`.nf-toggle` `max(48px, var(--tap-min))` |
| G5 | Hard-coded type in chart labels: 11-13 px (`.v4-rail-*`, `.v4-strip-lab`, `.v3-lab`, `.v3-axislabs`, `.v3-curve-x/y/tag`, `.v3-src`, `.v3-healmini-days`, `.dir`) and 0.8125-0.875rem (`.wk-sportline`, `.v4-switcher > a`, `.ui-switch4`) | `status.css:217-467`, `week.css:59`, `ui.css:408` | chart labels → a new `--fs-chart` (11 normal, 14 large: 16 collides in the 16 pt day-rail cells and the 120 × 36 minis); the rem ones → `--fs-foot` |
| G6 | `.ui-seg label { overflow-wrap: anywhere }` breaks words mid-word once labels grow ("Slech-ter") | `ui.css:176` | `overflow-wrap: break-word` (breaks only a word that cannot fit at all) |
| G7 | `.ui-switch4` is a fixed 36 px track with `white-space: nowrap` 14 px labels (range and domain switchers) | `ui.css:400-410` | `min-height` instead of `height`, label `--fs-foot`; the domain switcher may wrap to two rows under 24rem as `.vs-bar` already does |

### 10.2 Per screen (after G1-G7)

| Screen | What still breaks at 390 large | Smallest fix |
|---|---|---|
| Vandaag (verdict, answers panel, minis) | v4 §4 fold budget (answers end ≤ 741 pt) no longer holds: body 21 and the answers' sub lines grow ~25 % | Accept for large text: the fold rule is a normal-size rule. No layout change (ADR §1.5) |
| Vandaag check-in tracks (5 options) | "Leeg Moe Oké Fris Top" at 19 fit; spot tracks "Beter Zelfde Slechter Weg" at 19 fit (≈ 70 of 87 px) | G6 only |
| Detail pages (Presteren, Herstel, Slaap) | minis' captions and end labels | G5; the 46 pt end-label gutter grows to 56 for 14 px labels |
| Verloop (segments bar, band tracks) | `.vs-bar` segments at 17: "Trainingen" needs ≈ 92 px; the 24rem wrap rule already moves the round buttons above | none beyond G4 |
| Eten | stepper buttons fixed 44 (`food.css:13, :102, :245`), captions `--fs-cap` with 14 px lines | G3, G4; steppers `var(--tap-min)` |
| Week | 13 px sport line, day cells | G5 (`.wk-sportline` → `--fs-foot`); the week grid already stacks under 700 |
| Instellingen root and sub-pages | `.st-note` 18 px lines; tables in the data disclosure stay 13 (they scroll) | G3; tables accepted (diagnostic data) |
| Meldingen | quiet-hours time fields: two `minmax(10rem, 1fr)` columns hold 21 px text | none |
| Functies / flow step 2 | the live tab preview under 700 uses `.ui-tabs` (G2) and a fixed caption (`onboarding.css:76`) | G2, G3 |
| Login, password | `auth.css:13, :54` fixed lines | G3 |
| Coach chat | `coach.css:26, :40, :63` 18 px lines on `--fs-footnote` | G3 |

Nothing here needs a layout change; every fix is a token or a unit. The increased-contrast palette under large text is
already designed (v4 §2), so no new colour.

---

## 11. Accessibility notes for the builders

- Headings: `h1` Energie (or Gisteren), `h2` per block ("Hoe moe …" is a `legend`, the rows' heading is an `h2`).
  The number block is a `section` with `aria-label` `energy.now.label` "Je energie nu".
- Order in the DOM = visual order at every width; the 16:00 move is a different render order, not CSS `order` on a
  focusable sequence that differs from the DOM.
- Sheets: `<dialog>` with `showModal()`, `aria-labelledby` the title, Escape = Sluiten/Annuleren, focus returns to the
  opener.
- Live regions: the log/undo line, the check's failed line, the limit `<output>`, the wipe result. Never the number,
  the age or the chart.
- `prefers-reduced-motion`: nothing to cut (no motion on Energie); the press scale stays as elsewhere.
- Keyboard: markers come after the figure caption in tab order, then the list rows (both reach the same sheet).

---

## 12. Anti-patterns

Removed / avoided: green/red verdict colouring (words carry comparisons); a score ring or gauge for the outlook (three
words, no number); a box per finding (one ruled list); "AI insight" framing (plain sentences with N); emoji or faces
for the tiredness scale (five ordered words); tinted alert boxes (the stale and note lines are ink rules); a chart with
SVG text in a scaling viewBox (HTML labels); a lone "Loading…" (band blocks at final size); a disabled add tile at the
limit (a line that says what to do); pre-selected answers (the check starts unanswered; the medication question has no
default).

Proposed **standard entries** (for the retro; verbatim in the hand-back):
1. "A chart whose only label for a reference line sits inside the plot where the data line will cross it later in the
   day (the threshold label under the afternoon curve and the now dot). Put the label where the data can never be: a
   key line above the plot with the line's own dash."
2. "A setting for larger text that scales the type tokens but leaves fixed px line heights, fixed 44 px targets and
   hard-coded label sizes untouched: the text grows into overlapping lines inside controls that stay small. Use
   unitless line heights and a target token."
3. "Greying out a value by switching it to the tertiary ink when the screen's own contrast floor is higher than that
   ink can meet. Grey by weight, by dropping the comparison word and by a note, in an ink that passes."

---

## 13. Deviations from ADR 0034 and questions for the lead

| # | What | Why | Needs |
|---|---|---|---|
| Q-D1 | `--fs-subhead`, `--fs-tab`, `--fs-takeaway`, `--fs-chart` join the large-text token set | §10.1 G1, G2, G5: without them large text misses section heads and the tab bar | an amendment of §1.5 (tokens only, still "never layouts") |
| Q-D2 | Greyed rows use `ink2`, not `--ink-3` (§2.2 of the ADR) | `ink3` < 7:1 (§11.2) | lead's OK |
| Q-D3 | The check stays as one compact line after answering (not "until answered") | edit where answered; nothing jumps away | lead's OK |
| Q-D4 | Settings door in block 6 instead of a header gear from E9 | two gears in one header are ambiguous | lead's OK (§6.4 wording) |
| Q-D5 | Garmin's event strip under the chart is dropped | ADR allows it; calmer chart | none (designer's call per §11.2) |
| Q-D6 | `energy.side` is not drawn | separator wraps at 20-24 px | none; row stays |
| Q-D7 | Glossary says "Rusthartslag" and never "vannacht"; ADR §12.2/§12.6 rows say "rustpols". Energie uses "Rustpols" on every Energie screen so one screen never shows both words, and the rows block is "Cijfers van vandaag", not "Vannacht en vandaag" (ADR §6.4's working name) | consistency on one screen; the glossary's D81 rule | the architect: add "rustpols (Energie only)" to `glossary-nl.md`, or change the two ADR rows by amendment (then the new row `energy.row.restingHr` follows) |
| Q-D8 | "Weet ik niet" on the medication step stores `null` | an honest third answer; the contract already allows null | none (contract unchanged) |
| Q-D9 | `energy.belowLimit` sentence in block 1 | the limit in words for story 1 | none (a word row) |
| Q-D10 | Tile labels 22 px at 390 with large text | the 24 floor cannot hold "Boodschappen" in a 2-column grid | lead's OK, or one column (doubles the sheet height) |

No REST contract change is needed. One contract observation for E9: `energy.effect.moment`'s `{usual}` is formatted by
the client from `usualDelta` with the new `energy.effect.usual.*` rows (sign → word), so no server text is needed.

---

## 14. Screenshot index (`shots/`, all exit 0, no horizontal overflow)

`<name>-<width>-<scheme>.png`. 390 = iPhone; 1440 desktop; 3440 the owner's ultrawide (layout pages only).

| Screen | Files |
|---|---|
| Day OK (MVP) | `day-ok-{390,1440}-{light,dark}`, `day-ok-3440-light`, `day-ok-large-{390,1440}-{light,dark}` |
| Day OK + E9 | `day-e9-390-light`, `day-e9-large-390-light` |
| Logged + undo | `day-logged-390-light` |
| After 16:00 | `day-evening-390-light`, `day-evening-large-390-light` |
| Check answered | `day-answered-390-light` |
| Stale | `day-stale-390-light`, `day-stale-large-390-light` |
| No data yet (+E9 waiting) | `day-nodata-390-light` |
| No Garmin | `day-nogarmin-390-light`, `day-nogarmin-large-390-light` |
| Medication (+E9) | `day-med-390-{light,dark}` |
| Gisteren | `day-yesterday-{390,1440}-light` |
| Consent missing | `day-consent-390-light` |
| Loading | `day-loading-390-light` |
| Grid sheet | `log-grid-{390,1440}-{light,dark}`, `log-grid-large-390-{light,dark}`, `log-limit-390-light` |
| Own activity | `log-own-390-light`, `log-own-large-390-light` |
| Moment (+E9 effect) | `log-moment-390-light`, `log-moment-e9-390-{light,dark}`, `log-moment-e9-large-390-light` |
| Consent | `consent-{390,1440}-{light,dark}`, `consent-large-390-light` |
| Medication step | `consent-med-390-light`, `consent-med-large-390-light`, `consent-unsure-390-light` |
| Instellingen › Energie | `set-energy-{390,1440}-{light,dark}`, `set-energy-large-390-light`, `set-wipe-390-light`, `set-wiped-390-light` |
| Weergave | `set-weergave-390-light`, `set-weergave-large-390-{light,dark}` |
| Functies | `set-functies-390-light`, `set-functies-large-390-light` |
| Welkom row | `set-welkom-large-390-light` |
| Settings root | `set-root-390-light` |
| Outlook detail | `ins-outlook-390-{light,dark}`, `ins-outlook-large-390-light`, `ins-outlook-med-390-light` |
| Patterns | `ins-patterns-{390,1440,3440}-{light,dark}`, `ins-patterns-large-390-light`, `ins-patterns-early-390-light` |

Reproduce: `node tools/screenshot.mjs "file://$PWD/docs/design/energy/day.html?state=ok&large=1" --widths 390
--schemes light --out docs/design/energy/shots --name day-ok-large` (one at a time).

References:
- WCAG 2.2, https://www.w3.org/TR/WCAG22/ : SC 1.4.3 / 1.4.6 (contrast; the AAA 7:1 that §11.2 adopts), 1.4.11
  (non-text 3:1), 2.5.5 / 2.5.8 (target size), 1.4.12 (text spacing: why line heights must be unitless).
- W3C COGA, "Making Content Usable for People with Cognitive and Learning Disabilities",
  https://www.w3.org/TR/coga-usable/ : the Design Guide patterns used here: make the purpose of each page clear (one
  first read), use a consistent design (one sheet frame, one row grammar), make each step clear (consent then one
  question), help users avoid and undo mistakes (10 s undo, the wipe's second step), do not rely on memory (the
  explainer stays on the page, the limit is in words).
