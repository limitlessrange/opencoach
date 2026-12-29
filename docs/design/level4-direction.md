# Level 4 design direction: check-in, you vs Garmin, what works for you

> **Superseded (2026-11-21, Level 6) by [`docs/design/system.md`](system.md).** Kept as history; where it disagrees with the system, the system wins.

- Status: **direction (spec), not built.** Extends "Morning edition" (`direction.md` §2). §1 of that document
  (hierarchy, type, colour, data-viz, copy, states, motion, a11y) and the §7.1 rulings stay binding; this document only
  adds what Level 4 needs.
- Date: 2026-11-20. Owner: `ui-ux-designer` (for frontend-lead).
- Inputs: `agent-os/specs/2026-11-20-1300-what-works-for-you/{shape,plan}.md`; `agent-os/standards/frontend/*`;
  the dashboard and workout components and `globals.css` at `lead/frontend-lead`. The REST contract (ADR 0008) is
  not written yet: this designs against the assumed shapes in §7 and flags what it needs. No data was inspected
  (the stub at :13001 was not running).
- Copy: every visible string below is a **proposal**. Templates for insight and you-vs-Garmin sentences are the
  architect's (ADR 0008, deterministic); §8 lists the ruling requests.

---

## 1. Principles for Level 4

1. **The answer stays first.** Nothing new goes above the readiness answer or is set larger than `--fs-h2`. The
   check-in is the second thing on today's page, not the first; it is "prompted" by position and by being an open
   form, never by colour, a banner, a badge or a box.
2. **No new look.** Same paper, ink, Newsreader + Plex, ruled rows, section rules. No new colours; three alias tokens
   (§6). No icons, illustrations, emoji, faces or stars.
3. **Associations, not verdicts.** Insight effects and you-vs-Garmin carry **no direction colour** (no `--c-better`
   / `--c-worse`): the direction is in words ("higher", "lower"), the size in SD and N. A higher next-morning HRV
   after yoga is a pattern in the data, not a "good" result; colouring it would be a claim (§1.5.6 extended).
4. **N is always on screen**, on every card and in every state, in the same place (the meta line).
5. **Never guess.** Below minimum N: no number, no SD mark, only progress ("3 of 5 sessions so far").

---

## 2. Dashboard placement (reading order = DOM order at every width)

DOM order: date row, **answer**, **your morning** (check-in + you vs Garmin; today only), workouts, last night,
today so far, **what works for you** (top 3). The answer keeps its `min-height: 14rem` slot and CLS 0.

| Width | Placement |
|---|---|
| < 64rem (360) | One column in DOM order. At 360 the answer ends near y 520; "Your morning" (its h2 and the prompt line) starts inside the first 640 px viewport, so the prompt is seen without competing with the answer. |
| 64rem to < 120rem (1440) | Answer column (cols 1-6): answer, your morning, workouts. "Last night" (cols 7-12) spans those rows (row of workouts stays `1fr`). Then "Today so far" (full width, 4 columns, unchanged). Then "What works for you" full width, **three insight rows side by side** (3 columns, same as today's 4-column band). |
| ≥ 120rem (3440) | Col 1-4: answer, your morning, workouts. Col 5-8: last night. Col 9-12: today so far, then what works for you (stacked rows). This keeps the three columns similar in height (each ≈ 1,000-1,250 px at a 20 px root). |

Grid rows (1440): `auto` (date) `auto` (answer) `auto` (morning) `1fr` (workouts) `auto` (today) `auto` (insights).
At 3440 "Today so far" + "What works" share col 9-12 (wrap both in one grid item or give them rows 2 and 3-4).

Height risk (3440, prompt state): answer column ≈ answer 650 + prompt form ≈ 420 + workouts 150 = 1,220 px; fits in
≈ 1,300 px. Saved state is ≈ 230 px. On days with 2+ workouts and an open form the last ~60 px may need a scroll;
accepted (the form closes after saving).

Past days: "Your morning" is **not rendered** (no back-fill, and the 14-day strip is about today). The insight strip
renders on every day (it is not date-bound) unless the lead prefers today only.

---

## 3. Your morning (check-in + you vs Garmin)

One section, `h2` "Your morning", `--border-section` rule above, like every group. No fill, no border box (the "one
container per screen" rule stays unused). States: **prompt → saving → saved (editable) → editing**, plus **error**.

### 3.1 Prompt (today, `checkin == null`)

```
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━ 2px ink rule
Your morning                                   h2 Newsreader 24 (--fs-h2)
How do you feel today? Then compare with Garmin.   Plex 16 --c-ink-2 (lead line)

Energy                                         legend, label role (Plex 16/600)
[ 1 ][ 2 ][ 3 ][ 4 ][ 5 ]                      5 radios, 56 x 48 at 360
Drained                          Full of energy   meta --c-ink-3, under 1 and 5

Soreness
[ 1 ][ 2 ][ 3 ][ 4 ][ 5 ]
Not sore                              Very sore

Stiff or sore areas  (optional, meta)
[Neck][Shoulders][Upper back][Lower back]      checkboxes as square toggles, wrap
[Hips][Knees][Ankles] ...                      min 44 tall

[ Save check-in ]                              primary button, accent fill (like "Sync now")
```

- **Controls.** Native `<fieldset>` + `<legend>` + `<input type="radio" name="energy">` (and `soreness`): arrow
  keys, one tab stop per group and the group label come for free ([R2]; first rule of ARIA [R3]). Areas are native
  `<input type="checkbox">` in a `<fieldset>`: they are multi-select toggles; `aria-pressed` buttons would need
  script to report state to a form. Inputs are visually hidden (clip pattern, never `display: none`) inside a
  `<label>` whose box is drawn by a sibling `span`.
- **Accessible names.** Radio labels: "1, drained", "2", "3", "4", "5, full of energy" (anchor words only on the
  ends, as visible). Soreness: "1, not sore" … "5, very sore". The visible number is the label text.
- **Sizes.** Radios: 56 × 48 px at 360 (5 × 56 + 4 × 8 gap = 312 px of 328), `--sp-2` gap, left-aligned; from 64rem
  48 × 44; rem from 120rem (≈ 60 × 55 at 3440). Number in Plex `--fs-body`, weight 600, tabular. Chips: min-height
  44 px, padding 0 `--sp-3`, `--sp-2` gaps, Plex `--fs-small` 600, wrap. Save: min-height 44 px.
- **Shape.** `--radius-control` (2 px) on radios and chips: **square, not pills**. The five radios are separate boxes
  with gaps, not a fused segmented bar (a fused bar hides that 1-5 is a scale of equal steps).
- **Look per state** (per control):
  - unselected: `--c-surface` fill, 1 px `--c-line-strong` border, `--c-ink` text;
  - hover: `--c-band` fill (as buttons);
  - selected: `--c-ink` fill, `--c-surface` text (`--c-selected` / `--c-on-selected`, §6), plus the native
    `checked` state. Selection is a luminance change (ink fill), not a hue;
  - focus-visible: the global 2 px `--c-focus` ring, 2 px offset, drawn on the box (`input:focus-visible + span`).
- **Save rules.** Save is enabled once energy and soreness are both set; areas are optional. Before that the button
  is `aria-disabled="true"` (still focusable, normal contrast) and pressing it moves focus to the first unanswered
  legend with the meta line "Pick energy and soreness first." (do **not** use the global `button:disabled` opacity:
  0.55 drops the border below 3:1). Three taps for the common case: energy, soreness, save.
- **No soreness-dependent reveal** of the chips (layout shift, and stiffness can occur without soreness).

### 3.2 Saving

The form stays as it is (no spinner, no overlay, no dimming). Save reads "Saving…" and is `aria-disabled`; the form
has `aria-busy="true"`. Controls stay readable.

### 3.3 Saved (editable)

The form collapses to two lines plus the strip (§4). Focus moves to the result line (`tabindex="-1"`), and a
`role="status"` region says "Check-in saved." once.

```
Your morning
You 4/5, readiness 58: you feel better than Garmin thinks.   Plex 20 (--fs-lead) --c-ink
Energy 4 · soreness 2 · lower back, hips · saved 07:42 [Edit]  meta --c-ink-2; Edit = text button 44 tall
[14-day strip, §4]
```

- "4/5" and "58" are tabular. No band colour on "58" (the band word belongs to the answer above), no colour on
  "better".
- Areas list: humanised names, joined with ", "; none chosen: omit the fragment. "saved 07:42" only if the contract
  has an `updatedAt` (§7).
- **Edit** reopens the form prefilled; buttons become "Save changes" and "Cancel" (Cancel restores the saved values
  and focus returns to Edit). The page never shows a second prompt once saved.

### 3.4 Error

Under the Save button, `role="alert"`, text with the existing 3 px straight left rule in `--c-worse` (as the
dashboard error, square corners). The answers stay selected; Save becomes "Try again".

| Case | Copy |
|---|---|
| 502 / network | "Couldn't reach the backend. Your answers are still here; try again when it is running." |
| 400 / 422 (date rejected, e.g. after midnight) | "It's a new day, so this check-in can't be saved for yesterday. Reload to check in for today." |
| Other | "Couldn't save your check-in. Your answers are still here; try again." |

### 3.5 You vs Garmin line (proposed templates, ruling request K2)

| Case | Copy |
|---|---|
| You above Garmin | "You 4/5, readiness 58: you feel better than Garmin thinks." |
| You below Garmin | "You 2/5, readiness 81: you feel worse than Garmin thinks." |
| Agree | "You 3/5, readiness 62: you and Garmin agree." |
| Readiness INSUFFICIENT / null | "You 4/5. Garmin has no readiness call today to compare with." |

Which rating is "you" (energy, assumed) and how 1-5 maps to readiness (proposal: 4-5 ↔ READY, 3 ↔ MODERATE,
1-2 ↔ TAKE_IT_EASY; compare bands, not numbers) is the architect's ruling; ideally the server sends the
comparison as an enum (`ABOVE | BELOW | AGREE | NO_CALL`) so the frontend only picks the sentence.

---

## 4. The 14-day strip ("you vs Garmin")

Two rows of bars on one day axis, so each day is read **down** (you over Garmin), the pattern **across**.

```
             7 Nov                                   Today
You        ▂ ▄ ▄ · ▆ ▄ · · ▄ ▆ ▄ ▂ ▄ ▆        bars 0-5, from a zero baseline
Readiness  ▅ ▆ ▄ ▃ ▇ · ▅ ▆ ▄ ▇ ▆ ▃ ▅ ▅        bars 0-100, from a zero baseline
           (numbers under each bar from 30rem)
Gaps: no check-in, or no readiness call.      meta legend, once
```

- **Markup:** a real `<table>` (`<caption>` "Your energy and Garmin readiness, last 14 days", row headers "You" /
  "Readiness", 14 column headers with the full date). The bars are `aria-hidden` spans; each cell carries its text
  ("4", "58", "No check-in", "No call"). Visually only the first ("7 Nov") and last ("Today") headers show, as in
  the sparklines (§1.5.1); the rest are visually hidden.
- **Honest scales:** each row from its own zero to its own maximum (5 and 100), stated by the row labels; no
  normalising, no shared axis pretending the units match. Bar box 24 px tall per row, `--sp-1` between rows.
- **Ink:** both rows `--c-viz-1` (11.61 / 14.23 on bg). Rows are separated by position and label, not hue. **No
  band colours** on readiness bars (series, not verdict, §1.4).
- **Gaps:** no bar; a 1 px `--c-line-strong` tick on the baseline so the empty day keeps its column (3.71 / 3.98).
  INSUFFICIENT readiness days are gaps too.
- **Today column:** `aria-current="date"` on its header; visually the "Today" label only (no highlight box).
- **Sizes:** 360: label column 4.5rem (72 px), 14 cells of `minmax(0, 1fr)` ≈ 18 px with a 2 px gap; bar 12 px wide
  max, centred. **Numbers are hidden below 30rem** (a "100" is 22 px and does not fit 18 px) and shown from 30rem
  as meta under each bar (tabular). 1440: the strip sits in the answer column (≈ 34rem); cells ≈ 30 px. 3440: cap
  the strip at 36rem (cells ≈ 2.25rem) so 14 bars don't spread over 900 px.
- **Empty:** fewer than 2 check-ins in 14 days: no strip; meta line "The comparison builds up as you check in:
  1 of 14 days so far." Agreement statistics wait for ~20 entries (shape.md), so nothing summarises the strip yet.

---

## 5. What works for you

### 5.1 Dashboard strip (top 3)

`h2` "What works for you", section rule, then three **ruled rows** (not cards), then one link.

```
What works for you
Yoga: HRV 6 ms higher the next morning           Plex 16/600, link (--c-accent), the whole finding
0.9 SD · 14 sessions                             meta --c-ink-2, tabular
──────────────────────────────────────────── hairline
Basketball: back to normal after 2 nights
HRV · 11 sessions
────────────────────────────────────────────
Two basketball days in a row: sleep score 8 lower after the second
0.7 SD · 5 times
Patterns in your data, not causes. SD = against your usual day-to-day swing.   meta --c-ink-3, once
See all 9 patterns                                link to /insights
```

- Each finding links to its card on `/insights` (`/insights#<card-id>`), where the sessions are.
- Only sufficient cards appear here. With none sufficient: one line instead of rows, "No pattern yet. Closest:
  Yoga, 3 of 5 sessions so far." plus the link. With no cards at all (no workouts): the section is not rendered.
- 1440: the three rows as three columns (each a column of the band; no hairlines between, `--sp-6` gaps, top
  aligned). 360 / 3440: stacked rows.
- No SD mark on the dashboard (one line of meta is enough at a glance; the mark lives on `/insights`).

### 5.2 /insights page

- **Nav:** add "What works" between "Workouts" and "Settings" (C2 style: intent, not widget).
- **h1:** "What works for you" (Newsreader `--fs-h2` like the settings heading). Intro (Plex `--fs-body`
  `--c-ink-2`, ≤ `--measure`): "What tends to follow each kind of session in your own history, compared with your
  usual (your 7-day average). These are associations in your data, not causes or medical advice." Second line,
  meta: "SD: the change measured against your normal day-to-day swing over 28 days. Most days fall within 1 SD."
  (the last sentence is a fact about SD, not a judgement; drop it if the architect prefers).
- **Groups (h2, section rule, in this order):** "By session type", "How long recovery takes", "Morning or evening",
  "Back-to-back days". Within a group: sufficient cards in server rank order, then an `h3` meta-styled "Not enough
  data yet" and the insufficient ones. A kind with no cards at all: one line, e.g. "No session type has two
  groups of 5 yet." (time of day), left-aligned under its heading, never centred.

**Card = ruled row** (`<article id="<card-id>">`, `aria-labelledby` its finding):

```
Yoga: HRV 6 ms higher the next morning                 |  ─────┼──●──   0.9 SD   14 sessions
                                                        |  lower   higher           (stat cols)
▸ The 14 sessions                                      <details>: date + title links to /workouts/[id]
```

- Finding: Plex `--fs-body` 600 `--c-ink` (not a link here; the anchor target).
- **Stat columns** (fixed width, tabular, right-aligned, so they line up down the list, per anti-pattern list):
  SD mark 6rem, "0.9 SD" 5ch, "14 sessions" 11ch. Below 48rem the stats move under the finding on one line.
- **SD mark:** a 6rem × 12 px track, `--c-band` fill, a 1 px `--c-line-strong` centre tick at 0, domain fixed at
  −2 … +2 SD for every card (one honest common scale, so marks compare down the page); a 7 px `--c-ink` dot at the
  delta, clamped at ±2 with the text still exact. Meta labels "lower" / "higher" only once per group (first card).
  `aria-hidden`; the text carries it. Not "better/worse": for resting HR, lower is the direction, not a grade.
- **Sessions:** `<details>` "The 14 sessions" (closed), list of "Thu 14 Nov · Evening yoga" links to
  `/workouts/<id>`, newest first; more than 20: the first 20 and "and 6 earlier" (no paging).
- **Insufficient card:** finding becomes "Pilates: not enough sessions yet" in `--c-ink-2`; meta "3 of 5 sessions
  so far" plus the existing dot counter (filled `--c-ink-2`, empty `--c-line-strong` outline, §1.5.5). No SD, no
  mark, no delta. Muted by **ink-2/ink-3 text tokens, never by `opacity`** (opacity drops text below 4.5:1). The
  sessions disclosure stays ("The 3 sessions"). Time of day: "Morning 2 of 5, evening 7 of 5 sessions so far"
  (both groups, since both must reach N).

**Copy patterns per kind** (proposals for the architect's templates; words carry direction, no sign; R2 style):

| Kind | Sufficient | Meta |
|---|---|---|
| Session type | "Yoga: HRV 6 ms higher the next morning" | "0.9 SD · 14 sessions" |
| Recovery | "Basketball: back to normal after 2 nights" / "… after 1 night" / "Basketball: still below your usual after 2 nights" | "HRV · 11 sessions" |
| Time of day | "Basketball in the evening: sleep score 6 lower the next night than after morning games" | "0.6 SD · evening 9, morning 6 sessions" |
| Back-to-back | "Two basketball days in a row: sleep score 8 lower after the second" | "0.7 SD · 5 times" |
| Within the noise | "Yoga: HRV about the same the next morning" | "0.1 SD · 14 sessions" |

**Layout per width.** 360: one column, stats under the finding. 1440 (72rem): two columns of groups, (type |
recovery), (time of day | back-to-back), each ≈ 34rem, rows top-aligned per pair. ≥ 120rem: four columns, one per
kind, each ≈ 32rem at 20 px root (a reading measure each), so the whole page fits one screen. No subgrid needed:
groups are independent lists, not a comparison read across.

**States.** Loading: h1 and intro render; the group area reserves 20rem with "Reading your history…" in
`--c-ink-3`. Error / 502: as the dashboard error (sentence + Retry, `role="alert"`, 3 px rule). No workouts:
"No sessions synced yet. Patterns appear once a session type has about 5 sessions." under the intro, left-aligned.

---

## 6. Tokens (ideas only; no CSS change in this pass)

| Token | Value | Use |
|---|---|---|
| `--c-selected` | `var(--c-ink)` | selected radio / chip fill |
| `--c-on-selected` | `var(--c-surface)` | text on it |
| `--target-min` | `44px` (rem from 120rem) | radios, chips, Edit, Save, "See all" |

No new colour values. Pairs used, all from `direction.md` §8.8 tables or computed with the same script:

| Pair | Light | Dark | Min |
|---|---|---|---|
| `--c-on-selected` text on `--c-selected` | 16.92 | 13.74 | 4.5 |
| `--c-selected` fill vs `--c-bg` (selected state, 1.4.11) | 15.66 | 14.94 | 3.0 |
| `--c-line-strong` control border vs bg / surface | 3.71 / 4.01 | 3.98 / 3.66 | 3.0 |
| `--c-focus` ring vs bg (also around ink-filled boxes, 2 px offset) | 7.57 | 9.36 | 3.0 |
| `--c-viz-1` strip bars vs bg | 11.61 | 14.23 | 3.0 |
| `--c-ink` SD dot on `--c-band` track | 13.59 | 12.27 | 3.0 |
| `--c-line-strong` centre tick / gap tick on `--c-band` / bg | 3.22 / 3.71 | 3.27 / 3.98 | 3.0 |
| `--c-ink-2` muted finding / `--c-ink-3` meta on bg | 8.96 / 5.75 | 10.54 / 6.90 | 4.5 |

Type roles used: `--fs-h2` (section heads, /insights h1), `--fs-lead` (you-vs-Garmin line), `--fs-body` 600
(findings, legends, radio numbers), `--fs-small` 600 (chips), `--fs-meta` (N, SD, anchors, strip labels). Nothing
new at `--fs-value` or above: the answer keeps the only display sizes on the page.

---

## 7. Contract needs (for frontend-lead to raise with the architect, ADR 0008)

| # | Need | Why |
|---|---|---|
| N1 | Insight card `id` (stable string) | `/insights#id` anchors from the dashboard |
| N2 | Card `sessions: [{id, date, title, typeKey}]` (or a list endpoint) | "each card links to the sessions behind it": `/workouts` keeps its type filter in state, not the URL, and kinds 2-4 are not a type filter anyway |
| N3 | Card `metric` (HRV, sleep score…), `deltaValue` + unit, `direction` (`HIGHER/LOWER/SAME`) or the server-rendered sentence | the finding text; SD alone can't say "6 ms" |
| N4 | Time-of-day cards: N per group (`n`, `nOther`) and `minN` | "evening 9, morning 6" and "2 of 5 / 7 of 5" |
| N5 | Recovery cards: `nights` (1, 2, or null = still below after 2) | the three recovery sentences |
| N6 | `totalCount` (or the dashboard gets top 3 + the count) | "See all 9 patterns" |
| N7 | Check-in `updatedAt` (optional) | "saved 07:42" |
| N8 | `youVsGarmin` comparison enum for today (`ABOVE/BELOW/AGREE/NO_CALL`) and which rating it uses | §3.5; keeps the mapping out of the frontend |
| N9 | Whether `youVsGarmin` / `checkin` are sent for past dates | §2 hides "Your morning" on past days |
| N10 | Area enum list + display order | chip order and labels (humanised via `formatCode`, R15) |
| N11 | PUT error codes for a rejected date (400 vs 422) | §3.4 copy |

## 8. Copy ruling requests (architect)

K1 check-in labels and anchors (§3.1: "Drained" / "Full of energy", "Not sore" / "Very sore", "Stiff or sore areas
(optional)", "Save check-in"); is soreness 1 = "not sore"? K2 you-vs-Garmin sentences and mapping (§3.5).
K3 insight templates in words without sign (§5.2 table), "Within the noise" case, and "SD" explained once per
section. K4 "What works for you" as h1/section name, "What works" in the nav. K5 the guardrail line "Patterns in
your data, not causes." (dashboard) and the /insights intro.

---

## 9. Accessibility checklist

- Headings: `h2` "Your morning", `h2` "What works for you" on `/`; `/insights`: `h1`, `h2` per kind, `h3` "Not
  enough data yet", each card an `article` labelled by its finding.
- Keyboard: radios one tab stop per group, arrows change the value [R2]; checkboxes Tab + Space; Enter in the form
  saves; Edit / Cancel restore focus as in §3.3. No keyboard trap, no custom key handling.
- Focus visible on every control (global ring), including the visually hidden inputs via their box.
- Targets ≥ 44 × 44 px at 360 for radios, chips, Save, Edit, "See all"; ≥ 24 px for in-text links (WCAG 2.5.8 [R1]).
- Live: one `role="status"` "Check-in saved."; errors `role="alert"`; no live region on the strip or the cards.
- Charts: the strip is a table with text cells; the SD mark is `aria-hidden` beside its text.
- Reflow at 320 CSS px / 200 % zoom: chips wrap, radio row is ≤ 312 px, strip cells are `minmax(0, 1fr)`.
- Motion: none beyond the existing 120 ms colour/outline transitions; `<details>` opens without animation.

## 10. Anti-pattern risks (check at review)

| Risk | Rule |
|---|---|
| Rounded pill chips ("Pill badges for everything") | 2 px radius, square boxes |
| A tinted or bordered card around the check-in, or a banner above the answer | ruled section only, below the answer |
| Faces, stars, emoji or a slider for 1-5 | numbered native radios |
| Green/red on insight effects or readiness bars | ink only; words carry direction |
| A grid of identical insight "cards" with icons | ruled rows, typography only |
| "AI insights", sparkles, "We found…", "Great job!", streaks, a save toast | plain coach voice; one quiet status line |
| Muted cards via `opacity` | `--c-ink-2/3` tokens |
| Stat runs that wrap and don't line up | fixed stat columns, tabular |
| A gauge or donut for SD | one common −2…+2 track, text first |
| Hidden N ("based on your data") | N in every meta line |

Proposed **new** anti-pattern entries (for the architect's retro): (1) "Insufficient or disabled items dimmed with
`opacity`": the kit default for "muted"; it fails text contrast and reads as broken. Use the ink ramp. (2) "Mood
scales drawn as faces, stars or emoji": the stock wellness-app check-in; it hides that the scale is ordinal and
equal-step. (3) "'AI insight' framing (sparkle glyphs, 'We noticed…', confidence badges)": generated-product
boilerplate that overstates an association; state the pattern, the size and N.

## 11. References

- [R1] W3C, WCAG 2.2, SC 2.5.8 Target Size (Minimum), 1.4.11 Non-text Contrast. https://www.w3.org/TR/WCAG22/
- [R2] W3C WAI-ARIA APG, Radio Group Pattern: Tab moves into/out of the group (to the checked radio), arrows move and
  check. https://www.w3.org/WAI/ARIA/apg/patterns/radio/ (fetched 2026-11-20)
- [R3] W3C, Using ARIA, first rule: use a native HTML element when one has the semantics. https://www.w3.org/TR/using-aria/
- Contrast values: `direction.md` §8.8 tables (same WCAG 2.x formula); new pairs are combinations of those tokens.
