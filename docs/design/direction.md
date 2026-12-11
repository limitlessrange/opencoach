# GarminCoach design direction

> **Superseded (2026-11-21, Level 6) by [`docs/design/system.md`](system.md).** Kept as history; where it disagrees with the system, the system wins.

- Status: **A chosen and implemented.** The user chose candidate A, "Morning edition", with no extra tweaks. It is
  the only look; B, C and the prototype switch are removed (§8.8, "Cleanup after the choice"). §3 and §4 stay as the
  record of the alternatives that were considered. The shared principles (§1) are binding.
- Date: 2026-11-19
- Owner: `ui-ux-designer` (for frontend-lead)
- Inputs: ADR 0004 §2, §4, §5; ADR 0005; ADR 0006 §2, §5; `agent-os/standards/frontend/*`; the current UI code at
  `21916ee`. No real data was used. All example values come from `frontend/tests/fixtures/dashboard.ts`, which is
  synthetic and follows the ADR example (readiness 78 = 24.6 + 25.0 + 8.8 + 9.6 + 10.0).

---

## 0. The problem in one paragraph

The athlete opens GarminCoach on a phone every morning, and the first read must answer **"can I train hard today?"
within about 2 seconds**. Today the page opens with a widget title ("Daily dashboard"), then a full-width date stepper,
a sync line, and a card. The answer is a coloured number with a pill badge, and it competes with five identical cards
of equal weight. The current UI matches the anti-pattern standard almost point by point: a slate and orange palette,
a uniform card grid, UPPERCASE micro-labels, system type, the same weight for everything, accent-coloured sparklines
without a reference, a widget-style title, pill badges, and green/red on metrics where direction doesn't matter.
This document sets the rules for replacing all of that, and offers three distinct ways to look.

---

## 1. Shared principles (binding for A, B and C)

### 1.1 Hierarchy: the morning answer first

The page has three reads, in this order, and every layout keeps that order at every width.

1. **The answer** (about 2 s). The readiness band as a word, the score, and one sentence telling you what to do. At
   360 px it sits completely inside the first 400 px of the viewport, above everything except a compact header and
   date row.
2. **The why** (about 10 s). How much each factor contributed, shown as "points of the possible", so the user sees
   what cost points (for example "Resting HR 8.8 of 20").
3. **The detail** (on demand). Last night's metrics (complete, judged) and today's running totals (incomplete,
   neutral), each with a 7-day trend. The scoring arithmetic (sub-score, weight, effective weight) sits behind a
   disclosure.

The data splits into two groups, and the page shows them as two groups, because ADR 0004 §5 treats them differently:

| Group | Contents | Judged? |
|---|---|---|
| **Last night** | sleep (score, duration, stages, need), HRV (+ Garmin band, status, weekly avg), resting HR, Body Battery at wake (+ highest/lowest) | Yes: complete by morning |
| **Today so far** | steps (+ goal), intensity minutes (+ breakdown, weekly goal), average stress (+ max, time in levels), Body Battery charged/drained | No verdict on the server's today (ADR 0004 §5); judged normally on past days |

"Today so far" is also where ADR 0005 phase 2 adds "vs your usual by this time of day". Every candidate reserves a
slot for that line (see 1.5.4).

### 1.2 Type

- **Families:** each candidate uses at most 2 open-licence families (SIL OFL 1.1), self-hosted at build time with
  `next/font/google`, which downloads the files at build time and sends no browser requests to Google [R1]. There is
  no runtime CDN. Licences and OpenType features were checked against the font files in the `google/fonts`
  repository (see §5).
- **Numbers are always tabular** (`font-variant-numeric: tabular-nums lining-nums`, or a font whose digits are
  tabular by default, as verified in §5), so values don't jitter when you change the date.
- **Type scale:** each candidate has one scale (tokens `--fs-*`), and every size on the page comes from it. There are
  five roles: `meta` (13–14 px), `body` (15–16 px), `label` (body size, weight 600, sentence case), `value` (metric
  values, 24–40 px), and `display` (the answer, 48–128 px). The minimum text size is 13 px.
- **No UPPERCASE letter-spaced micro-labels.** Labels are sentence case at body size, set apart by weight or colour
  (`--c-ink-2`), not by small caps.
- **Measure:** running text is at most 36 rem wide.

### 1.3 Spacing and layout

- **Spacing scale (shared):** `--sp-1: 4px; --sp-2: 8px; --sp-3: 12px; --sp-4: 16px; --sp-5: 24px; --sp-6: 32px;
  --sp-7: 48px; --sp-8: 64px`. There are no other values.
- **Gutter:** 16 px at 360 px; 32 px from 768 px; the content max width is set per candidate (68–80 rem).
- **Groups are made with space and rules, not boxes.** At most one filled or bordered container per screen, and only
  when it means something (candidate C's verdict field). The per-section "card" is gone.
- **Touch targets** are at least 44 × 44 px for the date controls and at least 24 × 24 px elsewhere (WCAG 2.5.8 [R3]).
- **No horizontal page scroll** at 360 px (checked by `tools/screenshot.mjs`). Wide tables scroll inside their own
  wrapper.

### 1.4 Colour

- **Colour has three jobs and no others:** text hierarchy (ink, ink-2, ink-3), the readiness band, and the
  better/worse verdict where direction matters (1.5.6). One interactive accent per candidate (links and focus).
  Everything else is neutral.
- **The semantic colours (`ready`, `moderate`, `easy`, `better`, `worse`) are never reused as series colours.** The
  current UI paints factors and sleep stages with good/warn/bad/accent, which makes the HRV segment look "good" and
  REM look like a warning.
- **Series colours are one sequential ramp** (`--c-viz-1` to `--c-viz-4`, darkest to lightest in light mode) for
  ordered categories.
- **Both themes are designed, not inverted.** Each candidate gives explicit light and dark values, and every
  text/background pair is computed (§2–§4). Text is at least 4.5:1 (WCAG 1.4.3). Graphical objects needed to
  understand a chart, and control boundaries, are at least 3:1 against what they touch (WCAG 1.4.11 [R2]).
  Dividers and reference-band fills are decorative and labelled in text, so they carry no requirement.
- **Theme switching** stays `prefers-color-scheme` (standard `ui-states.md`); `color-scheme: light dark` stays on
  `:root`.
- **No gradients, glow, glass, or shadows used as decoration.** Shadow tokens exist only as `none` (A, B) or for the
  focus ring.

### 1.5 Data-viz rules

#### 1.5.1 Sparklines (7 points, `last7Days`)

- **Ink, not accent.** The stroke is `--c-spark` (text colour), 1.5 px. A sparkline is a word-sized graphic, after
  Tufte [R4], not decoration.
- **Reference:**
  - A dashed `--c-ref` line at `baseline7d.mean` when that baseline is valid. It is labelled once per section, in
    text: "dashed line: your 7-day average".
  - For HRV, a `--c-band` filled band from `balancedLow` to `balancedUpper` (Garmin's balanced range), Tufte's
    "normal range" band [R4]. The band is labelled in text next to it ("balanced 52–71 ms").
  - No reference when the baseline is invalid. The text says "learning your normal".
- **Honest scale:**
  - The y-domain is the extent of the 7 values plus the reference line, padded by 10 %.
  - The domain is never narrower than a **minimum span per unit**, so day-to-day noise doesn't look dramatic:
    score 10, level 10, bpm 6, ms 10, minutes 30, steps 2,000, seconds 1,800.
  - The y-axis is not drawn.
- **Labels:**
  - The current value is printed as text next to the metric, not on the line.
  - The first and last day are labelled under the line in `meta` size ("Thu" … "Wed"), so the window is explicit.
  - The full series stays in the `aria-label` (current behaviour).
- **Today's point:**
  - On a complete metric, it is a filled 3.5 px dot.
  - On a "so far today" metric, it is a **hollow** dot joined by a **dotted** segment. A partial total must not read
    as a collapse.
- **Gaps:** a null breaks the line, and an isolated point is a 2 px dot (current behaviour). An all-null week shows
  the text "Nothing recorded in the last 7 days" instead of a graphic.
- **Size:** 96–160 px × 28–40 px. It is never stretched to the full row width.

#### 1.5.2 The readiness contribution bar ("points of the possible")

- The track is 100 units wide (the 100 possible points). It is divided into **slots, one per present factor**,
  each as wide as `effectiveWeight × 100`: the most that factor can contribute. Slots are separated by a 2 px
  `--c-surface` gap.
- Each slot is filled up to that factor's `contribution`, in **one ink colour** (`--c-viz-1`). The unfilled rest of
  the slot is the `--c-band` tint with a 1 px `--c-line-strong` outline. The filled length over the whole track is
  the score.
- Slots are in contract order (SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD) and **labelled directly** with the factor
  name and "24.6 / 30". There is no colour legend, because colour does not separate the factors: position and label
  do.
  - Fixture example: Sleep 24.6/30, HRV 25.0/25, Resting HR 8.8/20, Body Battery 9.6/15, Load 10.0/10, total 78.
  - The reader sees at once that resting HR cost the most.
- **MISSING factors** have no slot (their `effectiveWeight` is 0). They are listed under the bar with their reason in
  text. When `effectiveWeight ≠ weight`, the disclosure says so ("weights re-balanced: HRV missing").
- With **INSUFFICIENT_DATA** there is no bar: the factors are a list with value or reason, and nothing suggests a score.
- The accessible name keeps the current pattern ("Contributions to the readiness score of 100: Sleep score 24.6 of
  30, …"). The visible labels carry the same text.

#### 1.5.3 Stacked bars (sleep stages, time in stress levels)

- Both are **ordered** categories:
  - sleep: deep, light, REM, awake;
  - stress: rest, low, medium, high.
  So they use the sequential ramp `--c-viz-1`…`--c-viz-4`, not semantic hues.
  - Sleep: deep = viz-1, light = viz-2, REM = viz-3, awake = viz-4.
  - Stress: rest = viz-4, low = viz-3, medium = viz-2, high = viz-1. The darker the segment, the more of it.
- There is a 2 px `--c-surface` gap between segments. Each segment is at least 3:1 against the surface (computed per
  candidate), so neighbours don't have to contrast with each other (1.4.11 [R2]).
- The bar is 8–12 px high and spans the text column. **Direct labels with h:mm** go under or beside each segment.
  When a segment is narrower than 40 px, its label moves into the line of text under the bar in the same order.
- Null segments are left out of the bar and shown as "—" in the labels (current behaviour).
- Stress "high" is **not red** and sleep "awake" is **not amber**. Time in a level is a fact; the average stress delta
  is where a verdict lives (1.5.6).

#### 1.5.4 "So far today" (neutral state)

- It applies to steps, intensity minutes, average stress, and Body Battery charged/drained on the server's today
  (ADR 0004 §5).
- The value is in `--c-ink`. The label carries the words "so far today". There is no delta sign, no verdict word,
  no glyph, and no direction colour.
- **Neutral context:**
  - one line in `--c-ink-2`: "7-day average 8,121 (full days)";
  - for steps, the goal progress line stays: "9,412 of 8,000".
- The sparkline shows the 6 full days and today's hollow, dotted point (1.5.1).
- **Reserved slot (ADR 0005 phase 2):** directly under the context line, one line of text plus an optional pace tick
  on the goal track: "Usually … by 10:00" (the number comes from the phase-2 contract). In phase 1 the slot is empty and takes no height. Each candidate shows
  where it goes. Whether phase 2 may use direction words or colour there is for that ADR amendment; until then it
  stays neutral.

#### 1.5.5 Missing data and building baselines

- `null` values are an em dash (`DASH`), never 0 (standard `ui-states.md`).
- **Invalid baseline:**
  - The delta line is replaced with a progress statement, "Learning your normal: 3 of 4 days" (ruling request C6),
    plus a small 4- or 14-dot counter. Filled dots are `--c-ink-2`, empty dots are `--c-line-strong` outlines. The
    count is also in the text.
  - No reference line is drawn.
- **INSUFFICIENT_DATA:**
  - The answer area keeps its position and size.
  - It says that there is no call today and why (the existing `insufficientReasons`).
  - It lists the factors with value or reason.
  - It never shows a number or a band colour.
- **No data for the whole day** (stub gap week): the same INSUFFICIENT treatment, plus one sentence under the
  answer (P3: "No sleep was recorded." / "No activity was recorded on this day."). The metric sections collapse to their headings and that sentence, not
  six blocks of dashes.

#### 1.5.6 When green/red (direction colour) is allowed

Allowed only where direction has a clear meaning for recovery **and** the day is complete:

| Where | Direction colour? | Why |
|---|---|---|
| Readiness band word and answer | Yes (`--c-ready` / `--c-moderate` / `--c-easy`), always with the word | It is the verdict |
| Deltas of sleep score, sleep duration, HRV last night, resting HR (lower is better), Body Battery at wake | Yes, with a sign and a word ("5.6 bpm above your average") | These are recovery readiness inputs |
| Steps, intensity minutes, average stress, Body Battery charged/drained, on **past** days | **No**: sign and word in `--c-ink-2` | More steps or minutes isn't "better" on a planned rest day; it is context, not a judgement. **Behaviour change: see U8** |
| Same metrics, on the server's today | No, and no delta at all (ADR 0004 §5) | Incomplete |
| Stacked bars, sparklines, contribution bar | Never | Series, not verdicts |

Colour is never the only carrier: the sign (+/−), the word ("above"/"below", "higher"/"lower") and the band word
carry the same information.

### 1.6 Copy tone

- Second person, plain, short, and specific. A coach who respects your time: no hype, no exclamation marks, no
  emoji, no "Great job!".
- Lead with the answer, then the number, then the reason.
- Sentence case everywhere. Units are always written (bpm, ms, h:mm).
- Describe missing data in terms of what the user can expect ("Learning your normal: 3 of 4 days"), not in terms of
  the system's state ("Baseline not ready").

| Situation | Not this | This |
|---|---|---|
| READY | "Ready" (badge) | "Ready. Go hard today." |
| MODERATE | "Moderate" (badge) | "Moderate. Train, but keep it controlled." |
| TAKE_IT_EASY | "Take it easy" (badge) | "Take it easy. Recovery, mobility or rest." |
| INSUFFICIENT | "Not enough data for a readiness score" | "No call today. Only 45 % of the inputs are in; 60 % are needed." |
| Delta | "+5.6 vs 7-day average 49.4 · worse than usual" | "55 bpm, 5.6 above your 7-day average of 49.4" |
| Building | "Building 7-day baseline: 3/4 days" | "Learning your normal: 3 of 4 days" |
| Sync | "Last synced 19 Nov, 07:31" | "Synced 07:31" (today), "Synced 19 Nov, 07:31" (when viewing another day) |
| Unreachable | (current text is fine) | "Can't reach the backend. Check that it is running, then reload." |

All copy changes are **ruling requests** (§7); none is decided here.

### 1.7 States

| State | Treatment (all candidates) |
|---|---|
| Loading | The answer area is drawn at its final size with "Reading last night…" in `--c-ink-3`. No shimmer and no skeleton boxes. No layout shift when data arrives (CLS 0 for the answer area). |
| Error / 400 / unreachable (502) | Shown in the answer position: one sentence plus the Retry button (and "Go to today" for 400), `role="alert"`. No tinted box; a 3 px `--c-easy` rule on the left edge, plus the text. |
| Never synced (`lastSyncedAt` null) | In the answer position: "No Garmin data yet. Add your key in Settings." with the link. It is the most prominent thing on the page. |
| INSUFFICIENT_DATA / building / null | 1.5.5 |
| So far today | 1.5.4 |

### 1.8 Motion

- No entrance animations, no count-up numbers, no bar-grow. The answer must be readable on the first frame.
- Only colour and outline transitions on hover and focus: 120 ms ease-out (`--motion-fast`).
- `@media (prefers-reduced-motion: reduce)` sets `--motion-fast: 0ms` and `scroll-behavior: auto`. The disclosure
  (`<details>`) opens without animation in every mode.

### 1.9 Accessibility (beyond contrast)

- **Headings:**
  - `h1`: the day (C1).
  - `h2`: "Readiness" (it may be visually merged with the answer sentence).
  - `h2`: "Last night", "Today so far".
  - `h3`: per metric where needed.
  - Landmarks: `header`, `nav`, `main`.
- **Focus:** a 2 px solid `--c-focus` outline, 2 px offset, on every focusable element. It is never removed.
- **Charts:** `role="img"` with a full-text `aria-label` (current pattern), and decorative parts `aria-hidden`. The
  goal track stays a `progressbar` with `aria-valuetext`.
- **Text:** 200 % zoom and 320 CSS px reflow (WCAG 1.4.10) without loss. Units use `rem`.
- **Live region:** the date label keeps `aria-live="polite"`. The answer sentence is not live, to avoid repeated
  announcements on every date step.
- **Colour:** never alone (1.5.6). The band is also a word, the so-far state is also a label, and stages are also
  labelled.

---

## 2. Candidate A: "Morning edition"

**Rationale.** The answer is a sentence typeset like a newspaper headline, and the rest of the page reads like a
well-set sports column. Warm paper, ink, serif display, hairline rules, and no boxes. It is calm, legible, and
plainly made by a person with typographic taste rather than a component kit.

### A.1 Type

- **Newsreader** (Production Type, SIL OFL 1.1). Variable font, `opsz` 6–72 and `wght` 200–800; digits are tabular
  by default (`tnum` also present). It is used for the answer sentence, the score, section heads and metric values.
- **IBM Plex Sans** (IBM, SIL OFL 1.1, Reserved Font Name "Plex"). Variable font, `wght` 100–700 and `wdth` 75–100;
  digits are tabular by default. It is used for labels, body text, meta, and small numbers in context lines.

### A.2 Tokens

As shipped, these tokens live unscoped in `frontend/app/globals.css` `:root` (light) and
`@media (prefers-color-scheme: dark) { :root { … } }`; the `[data-direction="a"]` scope below is the phase 2 prototype
form. One value differs from this block: `--c-worse` (R13, see §8.8).

```css
:root[data-direction="a"] {
  --font-display: var(--font-newsreader), Georgia, "Times New Roman", serif;
  --font-text: var(--font-plex), system-ui, sans-serif;
  --font-num: var(--font-plex), system-ui, sans-serif;     /* tabular by default */

  --fs-meta: 0.8125rem;   /* 13 */
  --fs-small: 0.875rem;   /* 14 */
  --fs-body: 1rem;        /* 16 */
  --fs-lead: 1.25rem;     /* 20 */
  --fs-h2: 1.5rem;        /* 24, Newsreader 500 */
  --fs-value: 2rem;       /* 32, Newsreader 400, metric values */
  --fs-display: clamp(2.5rem, 1.75rem + 3.5vw, 4rem);      /* 40-64, answer sentence */
  --fs-score: clamp(4rem, 2.75rem + 6vw, 6.5rem);          /* 64-104, score numeral */
  --fw-text: 400; --fw-label: 600; --fw-display: 500; --fw-score: 300;
  --lh-tight: 1.05; --lh-text: 1.5;

  --radius-control: 2px; --radius-section: 0;
  --border-hair: 1px solid var(--c-rule);
  --border-section: 2px solid var(--c-ink);                /* the column rule above each section */
  --shadow: none;
  --content-max: 72rem; --measure: 34rem;
  --motion-fast: 120ms;

  /* light */
  --c-bg: #f7f4ee; --c-surface: #fffdf9;
  --c-ink: #1d1b17; --c-ink-2: #47433b; --c-ink-3: #665f53;
  --c-rule: #ddd5c6; --c-line-strong: #857d6e; --c-band: #ebe4d6;
  --c-accent: #1f4e8c; --c-focus: #1f4e8c;
  --c-ready: #2b6a3e; --c-moderate: #855700; --c-easy: #a2332a;
  --c-better: #2b6a3e; --c-worse: #a2332a;
  --c-spark: #1d1b17; --c-ref: #857d6e;
  --c-viz-1: #1b3354; --c-viz-2: #2f5384; --c-viz-3: #4a6fa0; --c-viz-4: #6b7f99;
}
@media (prefers-color-scheme: dark) {
  :root[data-direction="a"] {
    --c-bg: #181613; --c-surface: #211e1a;
    --c-ink: #efe9de; --c-ink-2: #cdc5b6; --c-ink-3: #a89f90;
    --c-rule: #36312a; --c-line-strong: #7e7567; --c-band: #2b2722;
    --c-accent: #9dbcf0; --c-focus: #9dbcf0;
    --c-ready: #8ccf9c; --c-moderate: #e2b65a; --c-easy: #f39c90;
    --c-better: #8ccf9c; --c-worse: #f39c90;
    --c-spark: #efe9de; --c-ref: #8f8676;
    --c-viz-1: #dbe5f6; --c-viz-2: #a9c1e8; --c-viz-3: #7c9fd6; --c-viz-4: #6f84a3;
  }
}
```

### A.3 Contrast (computed, WCAG 2.x relative luminance)

| Token (use) | Light value | on bg | on surface | Dark value | on bg | on surface | Min |
|---|---|---|---|---|---|---|---|
| `--c-ink` (primary text) | `#1d1b17` | 15.66 | 16.92 | `#efe9de` | 14.94 | 13.74 | 4.5 |
| `--c-ink-2` (secondary text) | `#47433b` | 8.96 | 9.69 | `#cdc5b6` | 10.54 | 9.69 | 4.5 |
| `--c-ink-3` (meta text) | `#665f53` | 5.75 | 6.21 | `#a89f90` | 6.90 | 6.34 | 4.5 |
| `--c-accent` (links / interactive text) | `#1f4e8c` | 7.57 | 8.18 | `#9dbcf0` | 9.36 | 8.60 | 4.5 |
| `--c-ready` (band word "ready") | `#2b6a3e` | 5.92 | 6.39 | `#8ccf9c` | 9.91 | 9.10 | 4.5 |
| `--c-moderate` (band word "moderate") | `#855700` | 5.69 | 6.15 | `#e2b65a` | 9.52 | 8.75 | 4.5 |
| `--c-easy` (band word "easy") | `#a2332a` | 6.29 | 6.79 | `#f39c90` | 8.57 | 7.88 | 4.5 |
| `--c-better` (delta text, judged better) | `#2b6a3e` | 5.92 | 6.39 | `#8ccf9c` | 9.91 | 9.10 | 4.5 |
| `--c-worse` (delta text, judged worse) | `#a2332a` | 6.29 | 6.79 | `#f39c90` | 8.57 | 7.88 | 4.5 |
| `--c-line-strong` (control borders, track outlines) | `#857d6e` | 3.71 | 4.01 | `#7e7567` | 3.98 | 3.66 | 3.0 |
| `--c-focus` (focus ring) | `#1f4e8c` | 7.57 | 8.18 | `#9dbcf0` | 9.36 | 8.60 | 3.0 |
| `--c-spark` (sparkline stroke) | `#1d1b17` | 15.66 | 16.92 | `#efe9de` | 14.94 | 13.74 | 3.0 |
| `--c-ref` (baseline reference line) | `#857d6e` | 3.71 | 4.01 | `#8f8676` | 5.02 | 4.62 | 3.0 |
| `--c-viz-1` (stacked-bar step 1) | `#1b3354` | 11.61 | 12.54 | `#dbe5f6` | 14.23 | 13.08 | 3.0 |
| `--c-viz-2` (stacked-bar step 2) | `#2f5384` | 7.11 | 7.68 | `#a9c1e8` | 9.87 | 9.07 | 3.0 |
| `--c-viz-3` (stacked-bar step 3) | `#4a6fa0` | 4.70 | 5.08 | `#7c9fd6` | 6.70 | 6.15 | 3.0 |
| `--c-viz-4` (stacked-bar step 4) | `#6b7f99` | 3.74 | 4.04 | `#6f84a3` | 4.73 | 4.35 | 3.0 |
| `--c-rule` (hairline divider (decorative)) | `#ddd5c6` | 1.33 | 1.43 | `#36312a` | 1.40 | 1.29 | none |
| `--c-band` (reference band fill (decorative, labelled in text)) | `#ebe4d6` | 1.15 | 1.25 | `#2b2722` | 1.22 | 1.12 | none |

Adjacent ramp steps (1:2, 2:3, 3:4): light 1.63, 1.51, 1.26; dark 1.44, 1.47, 1.41. Segments are separated by a 2 px `--c-surface` gap, so each segment is judged against the surface (1.4.11), not against its neighbour.

Page pairs: `--c-surface` on `--c-bg` = light 1.08, dark 1.09 (decorative; sections are separated by space and rules, not by fill contrast).

### A.4 Layout

360 px (first viewport is about 640 px tall):

```
┌────────────────────────────────────────────┐
│ GarminCoach                       Settings │  header 48px, wordmark Newsreader 600
│ ‹  Wednesday 19 November  ›    Synced 07:31│  h1 = the day (C1); chevrons 44x44
│────────────────────────────────────────────│  2px ink rule
│ Ready.                                     │  display, Newsreader, --c-ready
│ Go hard today.                             │  display, --c-ink
│                                            │
│ 78 /100                                    │  score Newsreader 300 + Plex meta
│ ▇▇▇▇▇▇▁ ▇▇▇▇▇ ▇▇▁▁▁▁ ▇▇▇▁ ▇▇               │  slots: points of the possible
│ Sleep    HRV   Rest HR  BB   Load          │
│ 24.6/30  25/25 8.8/20 9.6/15 10/10         │  Plex 13, tabular
│ ▸ How this is scored                       │  <details>: value, ref, sub-score, weight
│════════════════════════════════════════════│  ── first viewport ends about here
│ Last night                                 │  h2 Newsreader 24, 2px rule above
│ Sleep score              82   ╱╲_╱‾╲_●     │  value Newsreader 32, spark 96x28
│ 3.6 above your average (78.4) · Good        │  delta Plex 14 --c-better
│ Duration              7h 25   ‾╲_╱‾‾●      │
│ ▇▇▇▇ ▇▇▇▇▇▇▇▇▇▇ ▇▇▇▇▇ ▇                     │  stages ramp, 2px gaps
│ Deep 1:30 · Light 4:00 · REM 1:40 · Awake 0:15
│ ── hairline ──                             │
│ HRV                    58 ms  ░░▓▓░░●      │  band = balanced 52–71
│ ...resting HR, Body Battery at wake        │
│────────────────────────────────────────────│
│ Today so far                               │  h2, neutral section
│ Steps so far today     9,412  ‾╲_╱‾·○      │  hollow, dotted today point
│ 7-day average 8,121 (full days)            │  --c-ink-2
│ [reserved: "Usually … by 10:00"]          │  phase 2 slot, 0 height now
│ ▇▇▇▇▇▇▇▇▇▇▇▇▇▇  9,412 of 8,000             │
└────────────────────────────────────────────┘
```

1440 px (content 72 rem, 12-column grid, 32 px gutters):

```
┌──────────────────────────────────────────────────────────────────────────────────────────────────┐
│ GarminCoach                                                                        Today Settings │
├──────────────────────────────────────────────────────────────────────────────────────────────────┤
│ ‹ Wednesday 19 November ›                                                         Synced 07:31   │
│══════════════════════════════════════════════════════════════════════════════════════════════════│
│ Ready.                                          │ Last night                                      │
│ Go hard today.            (display 64px)        │ Sleep score        82   3.6 above avg   ╱╲_╱‾●  │
│                                                 │ Duration        7h 25   0:13 above avg  ‾╲_╱●   │
│ 78 /100                                         │ ▇▇▇▇ ▇▇▇▇▇▇▇▇▇ ▇▇▇▇ ▇  Deep 1:30 · Light 4:00 … │
│ ▇▇▇▇▇▇▁ ▇▇▇▇▇ ▇▇▁▁▁▁▁ ▇▇▇▁ ▇▇                   │ HRV             58 ms   balanced 52–71  ░▓▓░●   │
│ Sleep 24.6/30 · HRV 25/25 · Resting HR 8.8/20 · │ Resting HR     55 bpm   5.6 above avg   _╱‾●    │
│ Body Battery 9.6/15 · Load 10/10                │ Body Battery at wake 64  6.3 below avg  ‾╲●    │
│ ▸ How this is scored                            │                                                 │
│    (cols 1-6)                                   │    (cols 7-12, Newsreader values right-aligned)  │
│──────────────────────────────────────────────────────────────────────────────────────────────────│
│ Today so far                                                                                     │
│ Steps 9,412 so far        │ Intensity minutes 50 so far │ Stress 31 so far       │ Body Battery   │
│ 7-day avg 8,121 (full)    │ 7-day avg 31 (full)         │ 7-day avg 28 (full)    │ +62 / −55 so far│
│ ▇▇▇▇▇▇▇▇ 9,412 of 8,000   │ 20 moderate, 15 vigorous    │ ▇▇▇▇ ▇▇ ▇ ▇ levels     │                │
│ [reserved phase-2 line]   │ [reserved]                  │ [reserved]             │ [reserved]     │
└──────────────────────────────────────────────────────────────────────────────────────────────────┘
```

### A.4.1 Wide screens (U9, 2026-11-19)

The user works on a 3440 × 1440 ultrawide. At 1440 rules (72 rem column, 16 px root) that screen showed a 1,150 px
column with two thirds of the width empty, desktop-size type, and "Today so far" below the fold.

**Breakpoints.** Below 64rem: one column (360). 64rem up to (not including) 120rem, `(width < 120rem)`: A.4 at 1440, unchanged. From **120rem (1920 px)**:
the wide layout below. Media queries in rem use the initial 16 px, so the root scaling never moves a breakpoint.

**Type and space scale together.** From 120rem the root size is fluid with a cap:
`html { font-size: clamp(100%, 0.684rem + 0.263vw, 125%) }` = 16 px at 1920, about 17.7 px at 2560, 20 px at 3440.
Every token is in rem (type, `--measure`, sparkline width), so the whole scale (meta 13 → 16 px, body 16 → 20,
value 32 → 40, display 64 → 80, score 104 → 130) grows in proportion and the hierarchy stays the same. The spacing
scale is restated in rem in the same block (`--sp-1: 0.25rem` … `--sp-8: 4rem`, the same eight steps), so gaps and
rules grow with the type instead of looking cramped. Below 120rem everything stays in px, so 360 and 1440 are
unchanged. A cap, not open-ended vw: the type stops at 1.25× (a 3440 × 1440 screen has the pixel density of a 27"
1440p one; it needs proportion, not poster type).

**Height (measured on the stub, 2026-11-19).** A 3440 × 1440 screen leaves about 1,300 px of viewport under the
browser chrome and the menu bar. To fit the whole day in it, the 120rem block takes one step less vertical space than
the px scale suggests: page padding `--sp-4` top / `--sp-6` bottom, dashboard row gap `--sp-4`, group gap `--sp-3`,
group and metric row padding `--sp-2`, sparkline 6.5 rem wide instead of 7.5. Metric notes and facts sit in the label
column next to the sparkline instead of under it. Stacked bars and the steps goal still run the full row. The type
scale is unchanged. Measured page heights: today 1,281 px and a past day 1,264 px at 3440 (was 1,459), so the whole
day fits, down to "28-day averages". At 2560 the page is 1,140 px. At 1920 it is 1,039 px. A 1080 screen leaves
about 950 px of viewport, so there the answer, the first four rows of "Last night" (to Resting heart rate) and all of
"Today so far" fit. Body Battery at wake is cut at the fold: its Highest/Lowest and the "28-day averages"
disclosure (the last ~90 px) need a scroll. That is accepted; 1920 is not the design target.

**Max width.** `--content-max: 136rem` from 120rem (2,720 px at 3440: 360 px of margin each side; at 2560 the column
nearly fills the screen with about 150 px of margin plus padding). Side padding is `--sp-8` (64–80 px). The header
(`.siteHeaderInner`), the dashboard (`.page`) and `/settings` (`.settingsPage`) use the same token and padding at every
width, so the wordmark always sits on the content edge. (Fix at 768–1919: `/settings` had 16 px padding against the
header's 32 px; it now uses 32 px too. Deliberate.)

**Dashboard grid** (12 columns, `--sp-7` gutters): the date row across all three; then **answer (1–4) | last night
(5–8) | today so far (9–12)**. Three equal columns in the reading order of §1.1: the answer first, then the complete,
judged night, then the neutral running totals. "Today so far" uses the same ruled rows as "Last night" (label left,
value right, spark in the margin) instead of A.4's four side-by-side columns, which only work as a band across the
page. The answer column ends after "How this is scored"; the empty space below it is the margin of the first read,
not a gap to fill.

```
3440 (content 2,720 px, root 20 px)
┌ GarminCoach  Today Settings ─────────────────────────────────────────────────────────────────────────┐
│ ‹ Thursday 19 November ›                                                              Synced 13:38   │
│═══════════════════════════════│═══════════════════════════════│═══════════════════════════════════ │
│ Ready.                        │ Last night                    │ Today so far                       │
│ A day to go hard.  (80 px)    │ Sleep score       73  ╱╲_●    │ Steps, so far today   4,487  ‾╲○   │
│ 78 /100            (130 px)   │ Sleep duration  7:02  ‾╲_●    │ ▇▇▇▇▇▇▁▁▁▁ 4,487 of 10,000          │
│ ▇▇▇▁ ▇▇▇▇ ▇▇▁ ▇▇▁ ▇▇          │ HRV            60 ms  ░▓●     │ Intensity minutes    24 min        │
│ Sleep score 21.9 / 30 …       │ Resting HR    54 bpm  _╱●     │ Average stress           26        │
│ ▸ How this is scored          │ Body Battery at wake  48      │ Body Battery  +19 / −15            │
└───────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

**/settings** from 120rem: two columns, `minmax(0, 36rem) | minmax(0, 1fr)`. Left: the title, Garmin connection and
sync status (forms and facts at a reading measure). Right: the three tables (`.settingsData`, the one markup change),
capped at 84 rem so a five-column table isn't spread over 2,000 px; they still scroll inside `.tableWrap` if needed.
Rows are `auto auto auto 1fr`, so the tall table column never stretches the gaps between the left sections. The
first table section drops its top rule, so both columns start on the same top line as the title.

**Guards:** `frontend/tests/layout.test.ts` ("wide screens"): the three grid columns, the clamp and its 125 % cap, the
rem spacing and 136rem column only inside the 120rem block, the shared padding, the settings split, and that the
120rem blocks are found at all (a regex that matches nothing would make the other guards pass vacuously).

### A.4.2 Workout views (Level 3, ADR 0007 §5; 2026-11-20)

The same paper, ink and ruled rows; no new colours. The band word ("Ready", "Moderate", "Take it easy") is the only
verdict colour on these pages, and the deltas keep the dashboard's rules (§1.5.6) because they are the dashboard's
`MetricBlock`.

**/workouts/[id], reading order** (ADR 0007 §5): title and meta, then the response (morning 1, morning 2), heart
rate, how hard it was, the comparison.
- **Title:** the session's name in Newsreader at `--fs-value` (one step above a section head: it is the subject).
- **Each morning** reads like the dashboard answer in miniature: band word in its colour and the score, both
  Newsreader at `--fs-value` (score at weight 300), "/ 100 readiness" in meta `--c-ink-3`. INSUFFICIENT: "No
  readiness call" at `--fs-lead` with the reason under it, no number. NOT_YET: one quiet sentence.
- **Overlap notes** come straight after the answer line, before the metrics, because they qualify every number under
  them. Plain links in a list with a straight 2 px `--c-line-strong` rule on the left: a caveat, not an alert box.
- **Two mornings side by side from 64rem**, on one shared set of rows (`grid-template-rows: subgrid`, rows: title,
  answer, overlaps, five metrics, no-data line). Sleep score sits level with sleep score, so the morning-1 vs
  morning-2 comparison is read across, even when only one morning has overlap notes.
- **Heart rate chart:** the SVG is the plot only (`preserveAspectRatio="none"`, `vector-effect:
  non-scaling-stroke`) and stretches to a box `clamp(10rem, 40vw, 15rem)` tall. Every label (y extent, "0:00" and
  the duration, and the zone floors "Z3 129" in the right margin) is HTML at `--fs-meta` `--c-ink-3`, so it is 13 px
  at 360 and scales with the root on wide screens. (It was SVG text at 9 viewBox units: 7 px at 360.) Ink line,
  dashed `--c-ref` floors, a `--c-line-strong` baseline.
- **Time in zones:** labelled rows (zone, floor, time, share) over an 8 px track; a fill is the zone's share of the
  session total, the same number printed as the percent (not scaled to the longest zone). Zones are ordered, so the fills
  take the ramp: zone 1 `--c-viz-4`, 2 `--c-viz-3`, 3 `--c-viz-2`, 4 `--c-viz-1`, 5 `--c-ink` (four ramp steps for
  five zones; ink is one step past viz-1 in both themes). Order, not meaning: zone 5 is not red. Fill on its track
  is at least 3.24:1 (viz-4 on `--c-band`, light; dark 3.89).
- **How hard it was:** the facts grid, values in Newsreader at `--fs-lead` (the values are the read, the labels
  are Plex meta).
- **Comparison:** three trend rows (value, "Typical …", spark with the dashed typical line and the large current
  dot), side by side from 48rem.

**Layout per width.** 360: one column in the order above. 1440 (64rem to 120rem): mornings side by side; heart rate
as chart (2fr) | time in zones (1fr); intensity full width; comparison in three columns. From 120rem (3440): three
columns, **response (two mornings, cols 1-2) | heart rate (col 3)**, then **how hard it was (col 1) | comparison
(cols 2-3)**. Measured on the stub: the whole session is 1,673 px tall at 3440 (one short scroll), 1,914-2,044 px at
1440.

**/workouts.** Ruled rows like the metric rows: title (Plex 600) and "Type · Thu 19 Nov, 19:00" left; from 48rem the
four stats (duration, "Avg 136 bpm", "TE 5.0", "Load 189") are fixed-width right-aligned columns at body size in
ink, so they line up down the list. The list keeps a 72rem reading width from 120rem (a single-column log spread
over 2,700 px can't be scanned). The type filter is a native `<select>` (44 px), bordered in `--c-line-strong`.

**Dashboard day link.** "Workouts" (h2, section rule) follows the answer in the DOM, so at 360 it comes before
"Last night". From 64rem it sits under the answer in the answer's columns (row 3; "Last night", and from 120rem
"Today so far", span rows 2-3; row 3 is `1fr` so the spanning groups don't stretch the answer's row). Rows: the
title as the link (Plex 600), "Type · 19:00 · 1:04:00" under it in `--c-ink-2`. Nothing renders on a day without
workouts. Effect at 3440: a past day with two workouts is 1,316 px tall (was 1,264), so the last ~20 px of a 1,300
px viewport need a scroll on such days.

### A.5 Rendering

- **Readiness answer:**
  - Two lines in Newsreader at display size. Line 1 is the band word with a full stop, in the band colour. Line 2 is
    the instruction, in ink.
  - Below them is the score, a light-weight (300) Newsreader numeral, with "/100" in Plex `meta` `--c-ink-3`.
  - Coverage below 100 % appears as a Plex meta line: "Based on 85 % of the inputs".
- **Tile:**
  - There are no tiles. Each metric is a ruled row: label (Plex 16/600, `--c-ink-2`) on the left, value (Newsreader
    32) right-aligned, and the sparkline in the right margin.
  - The context line (delta / learning / so far) is under the label in Plex 14.
  - Rows are separated by `--border-hair`, and sections by `--border-section`.
- **Sparkline:**
  - 96 × 28. Ink stroke 1.5 px, dashed `--c-ref` average line.
  - Day initials "T … W" in Plex 13 under the ends.
  - HRV band in `--c-band`.
- **INSUFFICIENT:**
  - Line 1 "No call today." in `--c-ink`. Line 2, the reasons, in Plex 20 `--c-ink-2`.
  - There is no numeral. The slot bar is replaced by a factor list ("HRV · learning your normal: 3 of 4 days").
- **So far today:**
  - The section heading "Today so far" is followed by the meta line "Running totals. They grow during the day and
    aren't judged until tomorrow."
  - Values are in ink, today's spark point is hollow and dotted, and there is the reserved line.

### A.6 Anti-patterns removed / introduced

- **Removes:**
  - the slate/orange palette (now paper and ink with an ink-blue accent);
  - the uniform card grid (now ruled rows, no boxes);
  - UPPERCASE labels;
  - system type (now Newsreader + Plex);
  - equal number weights (one display answer, then values, then meta);
  - accent sparklines (now ink with a reference line);
  - the widget page title (C1);
  - pill badges (the band is a word in a sentence);
  - generic empty copy;
  - equal visual weight;
  - blanket green/red (1.5.6).
- **Introduces none.** I checked the list: no gradient, glow, glass, emoji, or centred empty state. The one rule
  style is not a card.

### A.7 Risks

- Serif display plus warm paper can tip into "lifestyle blog" or "newsletter template". It must stay dense and
  numeric below the answer.
- Newsreader at 300 weight in dark mode may look thin at 64 px+. Phase 2 checks it; fallback weight 400.
- Two families means about 2 font files (about 90–140 KB woff2 for the Latin subset, to be measured in phase 2).
- The newspaper metaphor favours reading over scanning. Comparing the same metric across days is slower than in B.

---

## 3. Candidate B: "Logbook"

**Rationale.** The page is a precise training log, an instrument, not a feed. The answer is a marker on a 0–100
scale with the band zones drawn in. Every metric is a row in one aligned ledger with mono numerals, so the eye scans
straight down a column. Monochrome graphite with one ultramarine pencil colour: the look of a well-kept notebook
rather than an app template.

### B.1 Type

- **Recursive** (Arrow Type, SIL OFL 1.1). One family, variable font, with axes `MONO` 0–1, `CASL` 0–1, `wght`
  300–1000, `slnt` −15–0 and `CRSV`. Digits are tabular by default.
- Text uses "Sans Linear" (`"MONO" 0, "CASL" 0`). All numbers, scale ticks and the date use "Mono Linear"
  (`"MONO" 1, "CASL" 0`).
- That is one family with a built-in numeric voice (the "1 family + numeric feature" ideal). Load it with
  `axes: ["MONO", "CASL"]`.

### B.2 Tokens

```css
:root[data-direction="b"] {
  --font-text: var(--font-recursive), system-ui, sans-serif;
  --font-num: var(--font-recursive), ui-monospace, monospace;
  --fvs-text: "MONO" 0, "CASL" 0;
  --fvs-num: "MONO" 1, "CASL" 0;          /* applied with font-variation-settings on .num */

  --fs-meta: 0.8125rem;   /* 13 */
  --fs-small: 0.875rem;   /* 14 */
  --fs-body: 0.9375rem;   /* 15, Recursive runs wide */
  --fs-lead: 1.125rem;    /* 18 */
  --fs-h2: 1.125rem;      /* 18, weight 700: headings are short and heavy, not big */
  --fs-value: 1.5rem;     /* 24 mono, ledger values */
  --fs-display: 1.75rem;  /* 28, answer sentence */
  --fs-score: clamp(3rem, 2.25rem + 3.5vw, 4.5rem);   /* 48-72 mono */
  --fw-text: 400; --fw-label: 600; --fw-display: 700; --fw-score: 500;
  --lh-tight: 1.1; --lh-text: 1.45;

  --radius-control: 4px; --radius-section: 0;
  --border-hair: 1px solid var(--c-rule);
  --border-scale: 1px solid var(--c-line-strong);
  --row-h: 48px;                          /* ledger row rhythm, 8px baseline */
  --shadow: none;
  --content-max: 80rem;
  --motion-fast: 120ms;

  /* light */
  --c-bg: #fbfbfa; --c-surface: #f0f1ef;
  --c-ink: #111312; --c-ink-2: #3d423f; --c-ink-3: #5c635f;
  --c-rule: #dfe2df; --c-line-strong: #767e79; --c-band: #e6e8e5;
  --c-accent: #2a3db5; --c-focus: #2a3db5;
  --c-ready: #1b6847; --c-moderate: #755700; --c-easy: #a3262f;
  --c-better: #1b6847; --c-worse: #a3262f;
  --c-spark: #111312; --c-ref: #767e79;
  --c-viz-1: #1a1e1c; --c-viz-2: #3f4a45; --c-viz-3: #5f6b65; --c-viz-4: #7a8680;
}
@media (prefers-color-scheme: dark) {
  :root[data-direction="b"] {
    --c-bg: #0f1110; --c-surface: #191c1b;
    --c-ink: #eef0ee; --c-ink-2: #c3c8c4; --c-ink-3: #9aa19c;
    --c-rule: #282c2a; --c-line-strong: #6d756f; --c-band: #1f2321;
    --c-accent: #a3b2ff; --c-focus: #a3b2ff;
    --c-ready: #6fd3a0; --c-moderate: #e6c15a; --c-easy: #ff928c;
    --c-better: #6fd3a0; --c-worse: #ff928c;
    --c-spark: #eef0ee; --c-ref: #7d857f;
    --c-viz-1: #eef0ee; --c-viz-2: #c1c9c4; --c-viz-3: #94a09a; --c-viz-4: #6f7c75;
  }
}
```

### B.3 Contrast (computed)

| Token (use) | Light value | on bg | on surface | Dark value | on bg | on surface | Min |
|---|---|---|---|---|---|---|---|
| `--c-ink` (primary text) | `#111312` | 18.02 | 16.46 | `#eef0ee` | 16.55 | 14.99 | 4.5 |
| `--c-ink-2` (secondary text) | `#3d423f` | 9.90 | 9.04 | `#c3c8c4` | 11.17 | 10.12 | 4.5 |
| `--c-ink-3` (meta text) | `#5c635f` | 5.96 | 5.44 | `#9aa19c` | 7.18 | 6.50 | 4.5 |
| `--c-accent` (links / interactive text) | `#2a3db5` | 8.34 | 7.62 | `#a3b2ff` | 9.36 | 8.48 | 4.5 |
| `--c-ready` (band word "ready") | `#1b6847` | 6.51 | 5.94 | `#6fd3a0` | 10.38 | 9.40 | 4.5 |
| `--c-moderate` (band word "moderate") | `#755700` | 6.50 | 5.94 | `#e6c15a` | 10.96 | 9.92 | 4.5 |
| `--c-easy` (band word "easy") | `#a3262f` | 7.05 | 6.45 | `#ff928c` | 8.79 | 7.96 | 4.5 |
| `--c-better` (delta text, judged better) | `#1b6847` | 6.51 | 5.94 | `#6fd3a0` | 10.38 | 9.40 | 4.5 |
| `--c-worse` (delta text, judged worse) | `#a3262f` | 7.05 | 6.45 | `#ff928c` | 8.79 | 7.96 | 4.5 |
| `--c-line-strong` (control borders, track outlines) | `#767e79` | 4.03 | 3.68 | `#6d756f` | 3.99 | 3.62 | 3.0 |
| `--c-focus` (focus ring) | `#2a3db5` | 8.34 | 7.62 | `#a3b2ff` | 9.36 | 8.48 | 3.0 |
| `--c-spark` (sparkline stroke) | `#111312` | 18.02 | 16.46 | `#eef0ee` | 16.55 | 14.99 | 3.0 |
| `--c-ref` (baseline reference line) | `#767e79` | 4.03 | 3.68 | `#7d857f` | 4.99 | 4.52 | 3.0 |
| `--c-viz-1` (stacked-bar step 1) | `#1a1e1c` | 16.27 | 14.87 | `#eef0ee` | 16.55 | 14.99 | 3.0 |
| `--c-viz-2` (stacked-bar step 2) | `#3f4a45` | 8.91 | 8.14 | `#c1c9c4` | 11.21 | 10.15 | 3.0 |
| `--c-viz-3` (stacked-bar step 3) | `#5f6b65` | 5.37 | 4.91 | `#94a09a` | 7.00 | 6.34 | 3.0 |
| `--c-viz-4` (stacked-bar step 4) | `#7a8680` | 3.65 | 3.34 | `#6f7c75` | 4.35 | 3.94 | 3.0 |
| `--c-rule` (hairline divider (decorative)) | `#dfe2df` | 1.26 | 1.15 | `#282c2a` | 1.34 | 1.21 | none |
| `--c-band` (reference band fill (decorative, labelled in text)) | `#e6e8e5` | 1.19 | 1.09 | `#1f2321` | 1.19 | 1.08 | none |

Adjacent ramp steps (1:2, 2:3, 3:4): light 1.83, 1.66, 1.47; dark 1.48, 1.60, 1.61. Segments are separated by a 2 px `--c-surface` gap, so each segment is judged against the surface (1.4.11), not against its neighbour.

Page pairs: `--c-surface` on `--c-bg` = light 1.09, dark 1.10 (decorative; sections are separated by space and rules, not by fill contrast).

### B.4 Layout

360 px:

```
┌────────────────────────────────────────────┐
│ garmincoach                    Settings    │  wordmark Recursive mono 600, lowercase
│ ‹ WED 2026-11-19 ›           synced 07:31  │  h1 in mono; "WED" is a date format, not a label style
│────────────────────────────────────────────│
│ Readiness                                  │  h2 18/700
│  78                         Ready          │  score mono 56; band word 28/700 --c-ready
│ ├──────────┼─────────────┼──────────▲───┤   │  0–100 scale, zone ticks at 50 and 75
│ 0  take it easy  50  moderate  75 ready 100│  zone names in meta, ink-3, under the track
│ Go hard today.                             │  display 28
│                                            │
│ factor        value    pts     of          │  ledger header, sentence case, ink-3
│ Sleep            82   24.6     30  ▇▇▇▇▇▁  │  mini slot bars right-aligned
│ HRV           58 ms   25.0     25  ▇▇▇▇▇   │
│ Resting HR   55 bpm    8.8     20  ▇▇▁▁▁   │
│ Body Battery     64    9.6     15  ▇▇▇▁    │
│ Load           1.08   10.0     10  ▇▇      │
│ ▸ How this is scored                       │
│════════════════════════════════════════════│  ── first viewport
│ Last night                                 │
│ Sleep score     82   +3.6 vs 78.4  ╱╲_╱‾●  │  one ledger row per metric (2 lines at 360)
│ Duration      7:25   +0:13 vs 7:12  ‾╲_●   │
│ ▇▇▇▇ ▇▇▇▇▇▇▇▇▇ ▇▇▇▇ ▇ deep 1:30 light 4:00…│
│ HRV          58 ms   in band 52–71  ░▓▓●   │
│ Resting HR  55 bpm   +5.6 vs 49.4   _╱‾●   │
│────────────────────────────────────────────│
│ Today so far                    running    │
│ Steps        9,412   avg 8,121/day  ‾╲·○   │
│              ▇▇▇▇▇▇▇▇▇▇▇▇  of 8,000        │
│              [reserved: by 10:00 usually …]│
└────────────────────────────────────────────┘
```

1440 px (content 80 rem; two panes, the ledger is one continuous table):

```
┌──────────────────────────────────────────────────────────────────────────────────────────────────┐
│ garmincoach         ‹ WED 2026-11-19 ›                                 synced 07:31   Settings   │
├───────────────────────────────────────┬──────────────────────────────────────────────────────────┤
│ Readiness                             │ metric            value    vs 7-day     28-day   last 7 │
│  78                       Ready       │ Last night ─────────────────────────────────────────────│
│ ├────────┼──────────┼───────▲───┤      │ Sleep score          82    +3.6 (78.4)   76.9   ╱╲_╱‾● │
│ 0 take it easy 50 moderate 75 ready   │ Sleep duration     7:25    +0:13 (7:12)   7:15   ‾╲_╱● │
│ Go hard today.                        │   stages  ▇▇▇▇ ▇▇▇▇▇▇▇▇▇ ▇▇▇▇ ▇  1:30 4:00 1:40 0:15   │
│                                       │ HRV last night    58 ms   balanced 52–71   61 wk ░▓▓● │
│ factor       value   pts  of          │ Resting HR       55 bpm   +5.6 (49.4)    50.1   _╱‾● │
│ Sleep           82  24.6  30 ▇▇▇▇▇▁   │ Body Battery wake    64   −6.3 (70.3)    68.2   ‾╲●  │
│ HRV          58 ms  25.0  25 ▇▇▇▇▇    │ Today so far · running totals ──────────────────────────│
│ Resting HR  55 bpm   8.8  20 ▇▇▁▁▁    │ Steps             9,412   avg 8,121/day    —     ‾╲·○ │
│ Body Battery    64   9.6  15 ▇▇▇▁     │ Intensity min        50   avg 31/day       —     _╱·○ │
│ Load          1.08  10.0  10 ▇▇       │ Avg stress           31   avg 28/day       —     ‾‾·○ │
│ ▸ How this is scored                  │   levels  ▇▇▇▇▇▇ ▇▇▇ ▇▇ ▇  rest 8:20 low 3:20 …      │
│        (5 of 12 columns)              │ BB charged/drained +62/−55                       — │
│                                       │   [reserved column: "by 10:00 usually"]          (7/12) │
└───────────────────────────────────────┴──────────────────────────────────────────────────────────┘
```

### B.5 Rendering

- **Readiness answer:**
  - A horizontal 0–100 scale with ticks at 50 and 75, and the zone names in `meta` under the track.
  - A filled triangle marker (▲ drawn in SVG, `--c-ink`) at the score. The score is in mono 56–72 above the left
    end, and the band word is in 28/700 band colour at the right.
  - Then one sentence with the instruction.
  - The band is carried by the word **and** by the marker's position against labelled zones.
- **Tile:**
  - There are no tiles. Each metric is a ledger row with the columns metric / value / vs 7-day / 28-day / last 7.
  - All numbers are mono and right-aligned, and rows have a 48 px rhythm.
  - At 360 px a row wraps into 2 lines, with the trend on line 1 and the context on line 2.
- **Sparkline:** 80 × 24, in the "last 7" column with the reference line. Day labels appear once, in the column
  header ("Thu→Wed"), not under every line.
- **INSUFFICIENT:**
  - The scale is drawn with a dashed track and **no marker**. The score position shows "—" in mono, and the band
    position shows "No call".
  - The reasons appear as a sentence. The factor ledger shows the reason in the pts column ("learning 3/4").
- **So far today:**
  - The group header reads "Today so far · running totals".
  - The vs-7-day column shows "avg 8,121/day" in `--c-ink-2` instead of a delta.
  - Today's spark point is hollow. A reserved column cell takes phase 2's "by 10:00 usually …".

### B.6 Anti-patterns removed / introduced

- **Removes:**
  - the palette (now graphite with an ultramarine pencil, no orange);
  - the card grid (now one ledger);
  - UPPERCASE labels: column headers are sentence case, and the date's weekday is a date format in mono, not a label
    style;
  - system type (now Recursive);
  - flat number hierarchy (score 72 / value 24 / meta 13);
  - accent sparklines;
  - the widget title;
  - pills (the band is a word plus a scale);
  - generic empties;
  - equal weight;
  - blanket green/red.
- **Introduces none, with one watch item:** the dark theme is near-black. It is a neutral graphite (`#0f1110`), not
  slate blue, and has no orange, so it does not match anti-pattern 1. Phase 2 screenshots must confirm it doesn't
  read as a generic "dark dev tool".

### B.7 Risks

- Mono numerals and a ledger can read as a developer tool or terminal, which is a generic aesthetic of its own. The
  counterweight is the Sans Linear text, generous row height, and the scale graphic.
- It is the most information-dense candidate. At 360 px the two-line ledger rows need careful wrapping, and overflow
  is the main risk (screenshot check).
- With little colour, the band is a smaller patch of colour than in C. The word plus the scale must carry it, and the
  2-second test in phase 2 should check that.
- Recursive with its `MONO` axis is one file, but it is large (the full axis set is about 250 KB+). Load only `MONO`
  and `CASL`, and measure in phase 2.

---

## 4. Candidate C: "Scoreboard"

**Rationale.** The morning answer is a single field of colour with a huge condensed numeral, like a scoreboard you
read from across the gym. Below it, the detail is quiet, compact and black-on-white. It is sporty and decisive. The
energy goes into one block that carries information, not into decoration, and it fits an athlete who plays
basketball.

### C.1 Type

- **Archivo** (Omnibus-Type, SIL OFL 1.1). One family, variable font, `wght` 100–900 and `wdth` 62–125, with `tnum`.
  Its default digits are proportional within 2 units, so `tabular-nums` is set explicitly.
- The score and metric values use **Archivo at `font-stretch: 62%`, weight 800** (condensed numerals). Text is 100 %
  width, weights 400/600. Load it with `axes: ["wdth"]`.
- That is one family; the condensed width is the numeric voice.

### C.2 Tokens

```css
:root[data-direction="c"] {
  --font-text: var(--font-archivo), system-ui, sans-serif;
  --font-num: var(--font-archivo), system-ui, sans-serif;
  --stretch-num: 62%; --stretch-text: 100%; --stretch-head: 85%;

  --fs-meta: 0.875rem;    /* 14 */
  --fs-small: 0.875rem;   /* 14 */
  --fs-body: 1rem;        /* 16 */
  --fs-lead: 1.375rem;    /* 22 */
  --fs-h2: 1.375rem;      /* 22, stretch 85%, weight 700 */
  --fs-value: 2.5rem;     /* 40 condensed 800, "Last night" values */
  --fs-value-quiet: 1.75rem; /* 28 condensed 700, "Today so far" values */
  --fs-display: clamp(2rem, 1.5rem + 2.5vw, 3rem);       /* 32-48 band word, condensed 800 */
  --fs-score: clamp(6rem, 4rem + 9vw, 9rem);             /* 96-144 condensed 800 */
  --fw-text: 400; --fw-label: 600; --fw-display: 800; --fw-score: 800;
  --lh-tight: 0.9; --lh-text: 1.45;

  --radius-control: 6px; --radius-field: 0;              /* full-bleed at 360 */
  --radius-field-wide: 12px;                             /* from 768px */
  --border-hair: 1px solid var(--c-rule);
  --border-court: 3px solid var(--c-ink);                /* one heavy "court line" under the field */
  --shadow: none;
  --content-max: 76rem;
  --motion-fast: 120ms;

  /* light */
  --c-bg: #f6f6f1; --c-surface: #ffffff;
  --c-ink: #121411; --c-ink-2: #3a3e38; --c-ink-3: #5a5f56;
  --c-rule: #e3e4dc; --c-line-strong: #787d73; --c-band: #ecede6;
  --c-accent: #121411;  /* links are ink + underline; no accent hue */
  --c-focus: #2450a8;
  --c-ready: #1d6a42; --c-moderate: #7a5600; --c-easy: #a2392a;
  --c-better: #1d6a42; --c-worse: #a2392a;
  --c-spark: #121411; --c-ref: #787d73;
  --c-viz-1: #14301f; --c-viz-2: #2b5a3c; --c-viz-3: #4a7a5a; --c-viz-4: #6c8a76;
  --c-field-ready: #1d5c3a;    --c-on-ready: #ffffff;
  --c-field-moderate: #b07c00; --c-on-moderate: #140f00;
  --c-field-easy: #8e2f22;     --c-on-easy: #ffffff;
  --c-field-none: #e2e2da;     --c-on-none: #121411;   /* + 2px dashed --c-line-strong border */
}
@media (prefers-color-scheme: dark) {
  :root[data-direction="c"] {
    --c-bg: #101210; --c-surface: #1a1d19;
    --c-ink: #f2f3ee; --c-ink-2: #c8cbc2; --c-ink-3: #a0a498;
    --c-rule: #2a2e29; --c-line-strong: #71766c; --c-band: #222621;
    --c-accent: #f2f3ee; --c-focus: #9db8f2;
    --c-ready: #7fd3a0; --c-moderate: #efc456; --c-easy: #f59a88;
    --c-better: #7fd3a0; --c-worse: #f59a88;
    --c-spark: #f2f3ee; --c-ref: #80857a;
    --c-viz-1: #e3efe6; --c-viz-2: #a9cdb4; --c-viz-3: #76a885; --c-viz-4: #678a72;
    --c-field-ready: #2a7d50;    --c-on-ready: #ffffff;
    --c-field-moderate: #c4952c; --c-on-moderate: #1c1500;   /* phase 2: was #e8b83e (glare) */
    --c-field-easy: #b8432f;     --c-on-easy: #ffffff;
    --c-field-none: #2a2e29;     --c-on-none: #f2f3ee;
  }
}
```

### C.3 Contrast (computed)

| Token (use) | Light value | on bg | on surface | Dark value | on bg | on surface | Min |
|---|---|---|---|---|---|---|---|
| `--c-ink` (primary text) | `#121411` | 17.08 | 18.52 | `#f2f3ee` | 16.87 | 15.26 | 4.5 |
| `--c-ink-2` (secondary text) | `#3a3e38` | 10.06 | 10.90 | `#c8cbc2` | 11.45 | 10.36 | 4.5 |
| `--c-ink-3` (meta text) | `#5a5f56` | 6.04 | 6.55 | `#a0a498` | 7.40 | 6.69 | 4.5 |
| `--c-accent` (links / interactive text) | `#121411` | 17.08 | 18.52 | `#f2f3ee` | 16.87 | 15.26 | 4.5 |
| `--c-ready` (band word "ready") | `#1d6a42` | 6.07 | 6.58 | `#7fd3a0` | 10.51 | 9.51 | 4.5 |
| `--c-moderate` (band word "moderate") | `#7a5600` | 6.13 | 6.65 | `#efc456` | 11.38 | 10.29 | 4.5 |
| `--c-easy` (band word "easy") | `#a2392a` | 6.14 | 6.66 | `#f59a88` | 8.84 | 7.99 | 4.5 |
| `--c-better` (delta text, judged better) | `#1d6a42` | 6.07 | 6.58 | `#7fd3a0` | 10.51 | 9.51 | 4.5 |
| `--c-worse` (delta text, judged worse) | `#a2392a` | 6.14 | 6.66 | `#f59a88` | 8.84 | 7.99 | 4.5 |
| `--c-line-strong` (control borders, track outlines) | `#787d73` | 3.89 | 4.22 | `#71766c` | 4.04 | 3.66 | 3.0 |
| `--c-focus` (focus ring) | `#2450a8` | 6.95 | 7.53 | `#9db8f2` | 9.47 | 8.57 | 3.0 |
| `--c-spark` (sparkline stroke) | `#121411` | 17.08 | 18.52 | `#f2f3ee` | 16.87 | 15.26 | 3.0 |
| `--c-ref` (baseline reference line) | `#787d73` | 3.89 | 4.22 | `#80857a` | 4.98 | 4.50 | 3.0 |
| `--c-viz-1` (stacked-bar step 1) | `#14301f` | 13.16 | 14.26 | `#e3efe6` | 15.91 | 14.39 | 3.0 |
| `--c-viz-2` (stacked-bar step 2) | `#2b5a3c` | 7.36 | 7.98 | `#a9cdb4` | 10.82 | 9.79 | 3.0 |
| `--c-viz-3` (stacked-bar step 3) | `#4a7a5a` | 4.59 | 4.97 | `#76a885` | 6.91 | 6.25 | 3.0 |
| `--c-viz-4` (stacked-bar step 4) | `#6c8a76` | 3.50 | 3.79 | `#678a72` | 4.89 | 4.42 | 3.0 |
| `--c-rule` (hairline divider (decorative)) | `#e3e4dc` | 1.18 | 1.28 | `#2a2e29` | 1.36 | 1.23 | none |
| `--c-band` (reference band fill (decorative, labelled in text)) | `#ecede6` | 1.09 | 1.18 | `#222621` | 1.23 | 1.11 | none |

| Band field (text on fill) | Light fill / text | text:fill | fill:bg | Dark fill / text | text:fill | fill:bg | Min |
|---|---|---|---|---|---|---|---|
| `--c-field-ready` + `--c-on-ready` | `#1d5c3a` / `#ffffff` | 7.94 | 7.33 | `#2a7d50` / `#ffffff` | 5.06 | 3.72 | 4.5 / 3.0 |
| `--c-field-moderate` + `--c-on-moderate` | `#b07c00` / `#140f00` | 5.22 | 3.38 | `#c4952c` / `#1c1500` | 6.64 | 6.88 | 4.5 / 3.0 |
| `--c-field-easy` + `--c-on-easy` | `#8e2f22` / `#ffffff` | 8.14 | 7.51 | `#b8432f` / `#ffffff` | 5.41 | 3.48 | 4.5 / 3.0 |
| `--c-field-none` + `--c-on-none` | `#e2e2da` / `#121411` | 14.22 | 1.20 | `#2a2e29` / `#f2f3ee` | 12.38 | 1.36 | 4.5 / none (dashed border carries the edge) |

Adjacent ramp steps (1:2, 2:3, 3:4): light 1.79, 1.61, 1.31; dark 1.47, 1.57, 1.41. Segments are separated by a 2 px `--c-surface` gap, so each segment is judged against the surface (1.4.11), not against its neighbour.

Page pairs: `--c-surface` on `--c-bg` = light 1.08, dark 1.11 (decorative; sections are separated by space and rules, not by fill contrast).

All text inside a field uses only `--c-on-*` (score, band word, sentence, coverage). No `--c-ink-2/3` and no links
are placed on a field. The focus ring never sits on a field, because the field has no focusable content.

### C.4 Layout

360 px:

```
┌────────────────────────────────────────────┐
│ GarminCoach                       Settings │  Archivo 85% 800
│ ‹   Wed 19 Nov   ›           Synced 07:31  │  h1 = the day
│████████████████████████████████████████████│  full-bleed field, --c-field-ready
│██ 78                         Ready       ██│  score 120px condensed 800; band word 40px
│██                                        ██│  all text --c-on-ready
│██ Go hard today.                         ██│  lead 22
│████████████████████████████████████████████│
│━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━│  3px court line
│ Why 78                                     │  h2-size, 85% stretch
│ Sleep        ▇▇▇▇▇▇▇▇▁▁   24.6 / 30        │  one row per factor, slot = its share
│ HRV          ▇▇▇▇▇▇▇      25.0 / 25        │  (stacked as rows at 360, one bar ≥768)
│ Resting HR   ▇▇▇▁▁▁▁      8.8 / 20         │
│ Body Battery ▇▇▇▇▁        9.6 / 15         │
│ Load         ▇▇▇          10.0 / 10        │
│════════════════════════════════════════════│  ── first viewport
│ Last night                                 │
│ 82          7:25         58          55    │  condensed 40 values in a row of 4
│ sleep       duration     HRV ms      RHR bpm│  labels under, 14
│ +3.6        +0:13        in band     +5.6  │  deltas: sign + word on next line
│ ╱╲_╱‾●      ‾╲_╱●        ░▓▓●        _╱‾●  │  spark 72x24 each
│ (wraps to 2x2 below 400px)                 │
│ stages ▇▇▇▇ ▇▇▇▇▇▇▇▇ ▇▇▇▇ ▇                │
│────────────────────────────────────────────│
│ Today so far · running totals              │  quieter: value 28, ink-2 labels
│ 9,412 steps   50 int. min   31 stress      │
│ avg 8,121     avg 31        avg 28         │
│ [reserved phase-2 line per metric]         │
└────────────────────────────────────────────┘
```

1440 px (content 76 rem):

```
┌──────────────────────────────────────────────────────────────────────────────────────────────────┐
│ GarminCoach                                  ‹ Wed 19 Nov ›                    Synced 07:31  Settings│
│ ╭──────────────────────────────────────────────────────────────────────────────────────────────╮ │
│ │  78            Ready                     Sleep  ▇▇▇▇▇▇▇▁ HRV ▇▇▇▇▇▇ Rest HR ▇▇▁▁▁ BB ▇▇▇▁ L ▇▇│ │
│ │ (144px)        Go hard today.            24.6/30         25/25     8.8/20        9.6/15  10/10│ │
│ ╰──────────────────────────────────────────────────────────────────────────────────────────────╯ │
│ ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━ │
│ Last night                                               │ Today so far · running totals         │
│  82            7:25          58 ms        55 bpm      64 │  9,412 steps        50 intensity min  │
│  sleep score   duration      HRV          resting HR  BB │  avg 8,121/day      avg 31/day        │
│  +3.6 above    +0:13 above   in band      +5.6 above −6.3│  ▇▇▇▇▇▇▇▇ of 8,000  20 mod · 15 vig   │
│  ╱╲_╱‾●        ‾╲_╱●         ░▓▓●         _╱‾●       ‾╲● │  31 avg stress      +62 / −55 BB      │
│  stages ▇▇▇▇ ▇▇▇▇▇▇▇▇▇ ▇▇▇▇ ▇  deep 1:30 light 4:00 …     │  levels ▇▇▇▇▇ ▇▇▇ ▇▇ ▇               │
│        (8 of 12 columns)                                 │  [reserved phase-2 lines] (4/12)     │
└──────────────────────────────────────────────────────────────────────────────────────────────────┘
```

At 1440 px the slot bar sits inside the field. **Exception:** inside the field, filled slots use `--c-on-*` and
unfilled slots use the field colour with a 1 px `--c-on-*` outline. Phase 2 checks the contrast of that outline
(text-on-field ratios above, all at least 5:1, so the outline passes 3:1).

### C.5 Rendering

- **Readiness answer:**
  - The field is in the band colour, with a 96–144 px condensed score and the band word at display size, both in
    `--c-on-*`, and the instruction sentence under them.
  - The band is carried by the word as well as the colour, and the colour is reinforced by its position (always the
    top block).
- **Tile:**
  - No cards. "Last night" is a row of big condensed values, each with its label **under** it (scoreboard style),
    delta (sign + word), and spark.
  - It wraps 4 → 2 columns below 400 px.
  - Sleep stages and HRV band detail sit under the row.
  - "Today so far" uses the smaller `--fs-value-quiet`, so complete and incomplete data look different in weight as
    well as in words.
- **Sparkline:** 72 × 24 under each value, with the reference line. Day initials only at ≥768 px; at 360 px the
    aria-label and section note carry the window ("last 7 days").
- **INSUFFICIENT:**
  - `--c-field-none` with a 2 px dashed `--c-line-strong` border. The score position shows "—" at the same size, so
    the layout doesn't jump.
  - The text reads "No call today" at display size, with the reasons below.
  - "Why 78" becomes "What's missing", a list of factors with reasons.
- **So far today:**
  - The quiet size, and values in ink with no delta.
  - "avg 8,121/day" in `--c-ink-2`, a hollow spark point, and a reserved line under each value.

### C.6 Anti-patterns removed / introduced

- **Removes:**
  - the palette (off-white and ink; the only strong colour is the band field, which carries meaning);
  - the card grid (one field, then ruled rows);
  - UPPERCASE labels (labels are under the values, sentence case);
  - system type (now Archivo condensed);
  - equal number weights (score 144 / values 40 / quiet values 28 / meta 14);
  - accent sparklines;
  - the widget title;
  - pills (the field replaces the badge);
  - generic empties;
  - equal weight;
  - blanket green/red.
- **Watch item:** the field is a big block of colour. It is not a gradient, glow, or decoration, because it encodes
  the verdict. But a full-bleed "hero" block is a common template move. It stays honest only if the field is the
  **only** filled block on the page and contains only the answer.

### C.7 Risks

- **The colour field makes the verdict emotional.** A red-brown "Take it easy" block every morning after a bad night
  may feel like a scolding. Phase 2 should show the user the TAKE_IT_EASY stub day (−17..−14, load over 1.3) to judge
  this.
- Dark-mode fields are mid-tone (`#2a7d50`, `#b8432f`) to reach 3:1 against the near-black page. They are brighter
  than the light-mode fields, and phase 2 must check they don't glare.
- "Last night" in 4 columns of condensed numerals is fast to scan, but the labels sit under the values. Screen
  readers get the label first via DOM order (value is visually first via CSS `order`), so this must be tested.
- Condensed 800 numerals at 144 px can read as an "ESPN graphic" if anything else gets loud. Keep everything else
  quiet.

---

## 5. Fonts: licences and verified features

Each font was checked against its file in `github.com/google/fonts` (`ofl/<family>/`). The licence is from the
directory's `OFL.txt`; the axes and features are from the font tables, read with fontTools.

| Family | Candidate | Licence | Axes | Digits | Relevant features |
|---|---|---|---|---|---|
| Newsreader | A | SIL OFL 1.1 (The Newsreader Project Authors) | opsz 6–72, wght 200–800 | tabular by default | tnum, pnum, case |
| IBM Plex Sans | A | SIL OFL 1.1 (IBM, RFN "Plex") | wght 100–700, wdth 75–100 | tabular by default (no `tnum` needed) | lnum, onum, zero, ss01–ss06 |
| Recursive | B | SIL OFL 1.1 (The Recursive Project Authors) | MONO 0–1, CASL 0–1, wght 300–1000, slnt −15–0, CRSV | tabular by default | ss01–ss12, zero, case |
| Archivo | C | SIL OFL 1.1 (The Archivo Project Authors) | wght 100–900, wdth 62–125 | near-tabular, so set `tnum` | tnum, lnum, zero, case |

All are loaded through `next/font/google`, which self-hosts them at build time [R1]. Each is declared with
`variable: "--font-…"` and the needed `axes`. Rejected: Inter and system-ui (anti-pattern "default type"), and Public
Sans (proportional digits, no voice).

---

## 6. UX improvements (behaviour-preserving; each needs the lead's OK)

| # | Change | Justification |
|---|---|---|
| U1 | The answer (band word + instruction + score) is the first thing under a compact header and date row; the page-title row is gone (C1) | The morning question is answered in the first 400 px at 360 |
| U2 | The contribution bar becomes "points of the possible" slots per factor, labelled "24.6 / 30" | Shows what cost points; uses fields already in the contract (`effectiveWeight`, `contribution`) |
| U3 | Sub-score, weight, effective weight and reference move into a `<details>` "How this is scored", closed by default | They explain the arithmetic and are needed rarely; ADR §2 transparency is kept, one tap away |
| U4 | Metrics are grouped into "Last night" (judged) and "Today so far" (running), not six topic cards. Body Battery and stress are split across the groups | Matches ADR 0004 §5 semantics, and gives ADR 0005 phase 2 its home |
| U5 | The date stepper becomes one compact row (chevrons 44 × 44 + date as h1); "Today" appears only when not on today (current rule) | Moves the answer up by about 100 px at 360 |
| U6 | "Last synced" moves into the date row as "Synced 07:31"; the never-synced warning takes the answer position | The routine line is quiet, and the blocking problem is prominent |
| U7 | The 28-day average moves into the ledger/detail (B) or the disclosure (A, C), not a line under every metric | Fewer competing numbers per metric; it is still available |
| U8 | No better/worse colour or verdict word on steps, intensity minutes, average stress, or Body Battery charged/drained, **also on past days**: sign + neutral words only | Direction doesn't reliably mean "better" for an athlete with rest days (anti-pattern "green/red everywhere"). This changes `MetricBlock` tone for these four. **Needs the architect's OK** since it extends ADR 0004 §5 |
| U9 | Today's partial point in sparklines is hollow + dotted | A partial total otherwise looks like a crash every morning |
| U10 | A whole day without data collapses the metric sections to one sentence | Six blocks of em dashes say nothing |
| U11 | Settings: status pills become plain text lines with a leading word ("Sync: enabled · idle"); tinted notice boxes become text with a 3 px left rule | Removes pills and tinted boxes (anti-patterns); the same information |
| U12 | Loading reserves the answer area at final size | No layout shift; the 2-second read isn't disturbed by jumping content |

---

## 7. Copy ruling requests (for the architect; NOT decided)

| # | Where | Current text | Proposed text | Why |
|---|---|---|---|---|
| C1 | `app/page.tsx` h1 | "Daily dashboard" | The day as h1: "Wednesday 19 November" (A/C: "Wed 19 Nov" at 360; B: "WED 2026-11-19") | The widget-name title is an anti-pattern; the day is what you navigate |
| C2 | `SiteHeader` nav | "Dashboard" | "Today" | It speaks to the user's intent, not the widget |
| C3 | Readiness, per band | "Ready" / "Moderate" / "Take it easy" (badge only) | Keep the band words and add an instruction: READY "Go hard today."; MODERATE "Train, but keep it controlled."; TAKE_IT_EASY "Recovery, mobility or rest." | Answers "can I train hard today?" in words, not just a label |
| C4 | INSUFFICIENT heading | "Not enough data for a readiness score" | "No call today." (reasons unchanged) | Shorter, and it is the answer |
| C5 | Factor row | "sub-score 82 · weight 30% (effective 35%) · +24.6" | Visible: "24.6 / 30"; in disclosure: "score 82 × weight 30 % = 24.6" | Points of the possible are the readable unit; the arithmetic is kept |
| C6 | Baseline building | "Building 7-day baseline: 3/4 days" / "Building 28-day baseline: 9/14 days" | "Learning your normal: 3 of 4 days" / "Learning your 28-day average: 3 of 14 days" | Speaks about what the user gets. ADR 0004 §5 quotes "building baseline: n/4 days", so this needs a ruling |
| C7 | Factor MISSING reasons | "No data" / "Baseline not ready yet" / "Needs 28 days of history" | "Not recorded" / "Learning your normal" / "Needs 28 days of history" | Consistent with C6; "No data" reads as a system error |
| C8 | Metric delta | "+5.6 vs 7-day avg 49.4 · worse than usual" | "5.6 above your 7-day average (49.4)", with direction colour only where 1.5.6 allows | Factual and specific; "worse than usual" is a templated phrase repeated on every tile |
| C9 | Resting HR tile | Tile "Resting heart rate" + label "Resting HR" | One label: "Resting heart rate" (row label), "Resting HR" only in factor lists | Removes the duplicate label |
| C10 | Sync line | "Last synced 19 Nov, 07:31" | "Synced 07:31" when the sync happened on the viewer's local day (R3), whichever day is viewed; "Synced 19 Nov, 07:31" otherwise | Shorter; the date is redundant when the sync was today |
| C11 | Sleep need | "Sleep need: 8h15 actual, 8h30 baseline" | "Sleep need 8:15 (usually 8:30)" | "Baseline" is jargon here |
| C12 | Empty sparkline | "No data in the last 7 days" | "Nothing recorded in the last 7 days" | Matches C7 |
| C13 | New group headings | none | "Last night" / "Today so far" + note "Running totals. They grow during the day and aren't judged until tomorrow." | Needed for U4; explains ADR 0004 §5 to the user |
| C14 | Loading | "Loading…" | "Reading last night…" | Says what is happening, in the product's voice |
| C15 | Brand wordmark | "Garmin**Coach**" with "Coach" in the accent colour | A one-colour wordmark (B: lowercase "garmincoach") | The two-tone wordmark is a template trope (new anti-pattern) |

### 7.1 Rulings (architect, 2026-11-19; source of truth for copy, per ADR 0004 §5)

Copy is owned by this document (ADR 0004 §5); the data rules in ADR 0004 stay binding (validity thresholds, which
metrics are judged, "so far today" on today). Texts below are the architect's rulings, verbatim in substance.

**C1–C15:** all accepted as written in the table above, except C3's wording, which R17 replaces. C6/C7 replace ADR 0004's illustrative wording. C15: a one-colour
wordmark; lowercase only if direction B wins.

**U8 (also in ADR 0004 §5):** steps, intensity minutes, average stress and Body Battery charged/drained are never judged
on any day: sign and neutral words only. Green/red stays on the readiness band and the recovery metrics (sleep score,
sleep duration, HRV, resting HR, Body Battery at wake).

| # | Ruling |
|---|---|
| R1 | Today shows "Today so far" plus the running-totals note. Past days show "During the day" with no note. |
| R2 | Follow C8 exactly, with no sign: "5.6 above your 7-day average (49.4)" / "… below …". A zero delta (in its displayed precision) reads "In line with your 7-day average (49.4)". |
| R3 | The time alone ("Synced 07:31") only when the sync itself happened today (the viewer's local day); otherwise "Synced 18 Nov, 21:10". This replaces C10's "when viewing another day". |
| R4 | No year in the current year; add it otherwise ("Wednesday 19 November 2025"). |
| R5 | (a) Sparkline legend lines "Dashed line: your 7-day average." and "Hollow dot: today so far.". (b) In the scoring disclosure: "Coverage 100%." and "(30 % before re-balancing)". (c) Settings notes lead with "Problem:", "Done:", "Heads up:" or "Confirm:". (d) Status lines "Sync: enabled · idle" and "Garmin: connected · expires in N days"; the expiry is left out while the "Heads up: This key expires in N days." note shows. |
| R6 | WCAG 1.4.1: on recovery metrics the valence is in words, not only colour: "…, a good sign" / "…, a strain sign". A zero delta gets no valence word. Cumulative metrics stay neutral (U8). The designer may propose better words; the rule stays. |
| R7 | Never synced with a score: both show, the never-synced notice in the answer position. |
| R8 | A malformed `?date=` has the h1 "Unknown date". |
| R9 | Raw API enum codes are shown as words ("Startup", "Succeeded", "Daily summary", "Strength training"). As amended by R15: known and unknown codes are humanised the same way; real names keep their casing (HRV, VO2 max, Body Battery). |
| R10 | The INSUFFICIENT heading reads "No call for this day." when the day isn't today ("No call today." on today). |
| R11 | When Garmin's HRV band is null, hide the band line and show "Garmin hasn't set your range yet." |
| R12 | Only for the HRV factor with `BASELINE_NOT_READY`, the reason reads "Garmin's range not set yet" (HRV readiness depends on Garmin's band, ADR 0004 R5). Other factors keep C7. Text superseded by P4. |
| R13 | The strain colour's intensity may be tuned within the chosen direction, with no copy change. A minimum delta below which no valence word shows would change behaviour and needs a numbered ruling request (see R16). |
| R14 | Hide the HRV "Status" fact when the status is null, "" or "NONE". |
| R15 | One humaniser for enum codes, on every page (including HRV status on the dashboard): known and unknown codes are humanised the same way; real names keep their casing (HRV, VO2 max, Body Battery). Replaces R9's "pass through as text". |
| R16 | The user's choice (ADR 0004 §5). Recovery verdicts need a minimum difference: sleep score 2, sleep duration 0:20, HRV 3 ms, resting HR 2 bpm, Body Battery at wake 5. Below the margin (\|delta\| < margin) the row reads "In line with your 7-day average (…)", with no colour and no valence word; at or above it, colour plus ", a good sign" / ", a strain sign". Margins are constants in one place; `deltaVs7d` is used exactly. Cumulative metrics stay neutral (U8). |
| R17 | Band instructions on every day: READY "A day to go hard.", MODERATE "A day to train, but controlled.", TAKE_IT_EASY "A day for recovery, mobility or rest." This replaces C3's "today" wording. |
| R18 | In the INSUFFICIENT factor list the LOAD value reads "load ratio 0.63". |
| R19 | "Sleep need 8:45 (usually 8:00)"; the "(usually …)" is dropped when need equals the baseline as displayed (and, as built, when the baseline is unknown: "Sleep need 8:00"). |
| R20 | No space before % anywhere ("30%", "Coverage 100%."). |
| R21 | A whole-day gap shows the "Last night" and "During the day" (on today "Today so far") headings, each with its one sentence (§1.5.5). |
| P1 | The user's choice (ADR 0004 §5), supersedes R16 as the primary rule: a recovery row's margin is that metric's `baseline28d.sd` (sample SD over 28 days). Judge when \|deltaVs7d\| ≥ sd; when `sd` is null (fewer than 14 days) the fixed R16 margins apply. The P2 rule applies first. |
| P2 | ADR 0004 §5: when last night's HRV lies inside Garmin's balanced band, the HRV row has no colour or valence and reads "… your 7-day average (…), within your balanced range"; outside the band the margin rule applies. |
| P3 | Gap day (R21): "No sleep was recorded." under "Last night"; "No activity was recorded on this day." under "During the day" / "Today so far". |
| P4 | One phrase for the missing HRV range: "Garmin hasn't set your range yet." both in the HRV block (R11) and as the HRV factor reason (replaces R12's "Garmin's range not set yet"). |

Also accepted: `.metric[data-state="compared"]` (§8.1) and the "score 82" fragment in the INSUFFICIENT disclosure.

---

## 8. How phase 2 will prototype each direction

The goal is to screenshot A, B and C on the real app against the stub, with as little throw-away work as possible.

1. **Shared markup first (kept whatever wins).** One frontend-implementer change restructures the markup for U1–U12
   with direction-agnostic, semantic classes and state attributes:
   - `.answer` (`data-band="READY|MODERATE|TAKE_IT_EASY"`, `data-state="ok|insufficient|loading|error"`);
   - `.slots` / `.slot`;
   - `.group[data-group="night|today"]`;
   - `.metric[data-state="judged|compared|sofar|building|empty"]`: `compared` is a never-judged cumulative metric
     (steps, intensity minutes, average stress, Body Battery charged/drained) on a past day, with a delta in neutral
     words and no direction colour (U8);
   - `.spark` (ref line, band, hollow partial point);
   - `.stack`.

   The 5-hue factor classes and good/warn/bad series classes are deleted. Behaviour and tests stay, except for the
   approved U8/copy rulings. `globals.css` keeps **structure only** (grid, flow, focus, reduced motion), written
   against the token names in §2–§4.
2. **One file per direction:** `frontend/app/directions/a.css`, `b.css`, `c.css`. Each holds that direction's full
   token block (light + dark) and its layout and typography rules. Every selector is scoped under
   `:root[data-direction="x"]`. All three are imported in `layout.tsx`. There is no other per-direction code: the
   variations in §2–§4 are CSS-expressible on the shared markup (C's field is `.answer` with a background; B's scale
   is the `.slots` SVG plus a scale track that is always rendered and hidden in A/C).
3. **Switch:**
   - A small inline script in `<head>` (throw-away) reads `?direction=a|b|c`, falling back to `sessionStorage`, then
     `a`.
   - It sets `document.documentElement.dataset.direction` before first paint and stores the choice in
     `sessionStorage`, so client navigation keeps it.
   - One `next build` serves all three. There is no rebuild per direction and no env var frozen at build time.
4. **Fonts:**
   - `frontend/app/fonts.ts` declares Newsreader, IBM Plex Sans, Recursive (`axes: ["MONO","CASL"]`) and Archivo
     (`axes: ["wdth"]`), each with `variable` and `preload: false`.
   - All `.variable` classes go on `<html>`. Browsers only download a face when a rule uses it, so each direction
     fetches only its own fonts.
5. **Run:** the stack against the stub (ADR 0006 §4: `docker compose --profile stub --profile app up`, or stub +
   backend + `next start` on a free port such as 3200). There is no real data.
6. **Screenshot matrix:**
   - **Directions:** A, B, C.
   - **Stub days** (dates computed from the stub's today):
     - 0: today, so far;
     - −85: start of history, INSUFFICIENT;
     - −57: gap week, no data;
     - −42: BODY_BATTERY missing, weights re-normalised;
     - −17: basketball streak, load over 1.3, likely MODERATE/TAKE_IT_EASY;
     - −7: yoga week, READY.
   - **Widths and themes:** 360/1440 × light/dark, giving 3 × 6 × 4 = 72 PNGs from
     `node tools/screenshot.mjs "http://127.0.0.1:3200/?direction=b&date=…"` (exit 1 means overflow; fix before
     showing).
   - **For the user:** a curated contact sheet of 8 PNGs per direction (today + INSUFFICIENT + TAKE_IT_EASY at 360
     light/dark, today at 1440 light/dark).
7. **After the choice (cleanup):**
   - Delete the two losing `directions/*.css` files, the switch script and the unused font declarations.
   - Move the winner's tokens into `globals.css` `:root` (unscoped), and update this document's status.

   The throw-away is 2 CSS files, about 15 lines of script and 3 font calls.

### 8.8 Phase 2 as built (2026-11-19)

- **Files:** `frontend/app/directions/{a,b,c}.css` (every selector under `:root[data-direction="x"]`, guarded by
  `tests/directions.test.ts`), `frontend/app/fonts.ts`, the inline script and imports in `app/layout.tsx` (marked
  THROW-AWAY). `globals.css` keeps structure plus a default (A's colours with system fonts) that applies when no
  direction is set; the server renders `data-direction="a"`.
- **Shared markup added (direction-agnostic):** the readiness scale (`.scale`, `.scaleTrack`, `.scaleZone`,
  `.scaleMarker` at `--score`, `.scaleLabel[data-from][data-label]`), rendered in the OK and INSUFFICIENT answers,
  `aria-hidden`, hidden by default and shown by B; and `--slot-max` (the factor's maximum points) on each `.slot`, so
  B and C can draw one row per factor on a common points axis (2.5 % of the column per point).
- **Fonts:** `next/font/google`, `preload: false`, downloaded at `next build` (so the build needs network, as
  `npm ci` already does). Latin files: Newsreader 128 KB + IBM Plex Sans 39 KB (A, 167 KB), Recursive with MONO/CASL
  139 KB (B), Archivo with wdth 87 KB (C).
- **Contrast:** recomputed from the shipped CSS. A and B are unchanged from §2.3/§3.3 (all pass). C changed one value:
  the dark MODERATE field is `#c4952c` (was `#e8b83e`, which glared on the near-black page): text 6.64:1, field
  against the page 6.88:1. Extra pairs checked: settings primary button text (A 8.18/8.60, B 7.62/8.48, C
  18.52/15.26), slot/goal outline `--c-line-strong` on `--c-band` (A 3.22/3.27, B 3.39/3.35, C 3.58/3.30), slot fill
  `--c-viz-1` on `--c-band` (all at least 10:1). C's slots inside the field at 1440 use `--c-on-*` on the field
  colour (at least 5.06:1).
- **Not built (needs markup or copy):** A's full stop after the band word; B's "—" and "No call" in the score and
  band positions on INSUFFICIENT days, the ledger's value column in the factor rows, and the "Thu→Wed" column
  header; C's "Why 78" / "What's missing" heading, the "—" score on INSUFFICIENT days, and sleep stages / HRV band
  detail moved out of the metric cells. The stub has no TAKE_IT_EASY day, so C.7's "scolding" risk is not shown;
  day −17 is MODERATE (72).


#### Cleanup after the choice (2026-11-19): A chosen and implemented

- **Removed:** `frontend/app/directions/{a,b,c}.css`; the THROW-AWAY inline `?direction=` script, the
  `data-direction` attribute and `suppressHydrationWarning` on `<html>` (it was only there for the script); the
  Recursive and Archivo declarations in `app/fonts.ts`; the B-only readiness scale (`ReadinessScale`, `.scale*`
  markup and the hidden `.scale` rule) and `--slot-max` on `.slot` (A sizes slots with `flex-grow` only);
  `tests/directions.test.ts`.
- **Where A lives now:** tokens in `app/globals.css` `:root` (light) and `@media (prefers-color-scheme: dark)`,
  unscoped. A's layout and type rules are merged into the structural rules of the same selectors in `globals.css`
  (the 1440 grid is the one `@media (min-width: 64rem)` block), plus the wordmark in `components/SiteHeader.css` and
  the settings heading in `app/settings/settings.css`. No separate `look.css`: with one look, every A rule was an
  override of a structural rule on the same selector, so keeping two files would keep an override chain (and a
  specificity contest) with nothing left to switch. One rule per selector is easier to read and to change.
- **Fonts:** Newsreader (`opsz` axis) and IBM Plex Sans via `next/font/google`, `display: swap`, both
  `preload: true`: every route uses both above the fold (day heading, answer and settings heading in Newsreader;
  nav, labels and body in Plex). Preloaded Latin files: Newsreader 131,848 B + IBM Plex Sans 40,240 B = 172,088 B
  (168 KB). The other subset files (latin-ext, Cyrillic, Greek, Vietnamese) are built but only fetched when a
  character needs them.
- **R13 (strain colour):** `--c-worse` is quieter than the band word's `--c-easy`: light `#8f4337` (was `#a2332a`),
  dark `#d9a196` (was `#f39c90`). On a day with four strain lines the old red read as an alarm wall; the words
  (", a strain sign") carry the valence, the colour only hints. `--c-easy` (the "Take it easy" answer) is unchanged.
  Weight unchanged (400). No minimum delta, no copy change.
- **Tests:** `tests/look.test.ts` guards the final state (no `data-direction` / switch anywhere in `app/` or
  `components/`, only the two faces, every colour token in light and dark, no uppercase / gradient / box-shadow /
  letter-spacing in any stylesheet). `tests/layout.test.ts` guards A's layout (1440 grid, one column below 64rem,
  ruled rows instead of boxes).
- **Screenshots:** stub days 0, −85, −57, −42, −17, −7 and `/settings`, 360/1440 × light/dark (28 PNGs), no overflow.
- **Review fixes (2026-11-19):** `/settings` buttons and the key input are bordered in `--c-line-strong` (1.4.11;
  `look.test.ts` keeps `--c-rule` off every control); one 2 px focus ring everywhere (§1.9); the date row is A.4's
  ("‹ day ›" left, "Today" and the sync line right; "Today" is 44 px tall, and at 360 the sync line wraps under it);
  the h1 holds C1's long and short form ("Wed 19 Nov", R4 year), switched by `display` below 30rem; `--fs-display` is
  36 px below 30rem, so a past MODERATE day's score numeral sits on a 388 px baseline at 360 (§1.1); the
  building-baseline dot counter (§1.5.5); the error answer drops the reserved loading height; `text-wrap: balance` on
  the answer lines; from 40rem the factor labels run inline in slot order. R9 overrides are only the names the
  humaniser gets wrong (HRV, VO2 max, Body Battery), and the dashboard's HRV status uses the same `formatCode`.

**Contrast as shipped (WCAG 2.x relative luminance, computed from `globals.css`).** Text needs 4.5:1, non-text
(1.4.11) 3:1.

| Token (use) | Light | on bg | on surface | Dark | on bg | on surface | Min |
|---|---|---|---|---|---|---|---|
| `--c-ink` (primary text) | `#1d1b17` | 15.66 | 16.92 | `#efe9de` | 14.94 | 13.74 | 4.5 |
| `--c-ink-2` (secondary text, settings note rule) | `#47433b` | 8.96 | 9.69 | `#cdc5b6` | 10.54 | 9.69 | 4.5 |
| `--c-ink-3` (meta text) | `#665f53` | 5.75 | 6.21 | `#a89f90` | 6.90 | 6.34 | 4.5 |
| `--c-accent` (links, current-page rule, button fill) | `#1f4e8c` | 7.57 | 8.18 | `#9dbcf0` | 9.36 | 8.60 | 4.5 |
| `--c-ready` (band word Ready) | `#2b6a3e` | 5.92 | 6.39 | `#8ccf9c` | 9.91 | 9.10 | 4.5 |
| `--c-moderate` (band word Moderate) | `#855700` | 5.69 | 6.15 | `#e2b65a` | 9.52 | 8.75 | 4.5 |
| `--c-easy` (band word Take it easy) | `#a2332a` | 6.29 | 6.79 | `#f39c90` | 8.57 | 7.88 | 4.5 |
| `--c-better` (delta text "a good sign", Done rule) | `#2b6a3e` | 5.92 | 6.39 | `#8ccf9c` | 9.91 | 9.10 | 4.5 |
| `--c-worse` (delta text "a strain sign", error and Problem rules; R13) | `#8f4337` | 6.32 | 6.83 | `#d9a196` | 8.16 | 7.50 | 4.5 |
| `--c-line-strong` (control borders, slot/goal outlines) | `#857d6e` | 3.71 | 4.01 | `#7e7567` | 3.98 | 3.66 | 3.0 |
| `--c-focus` (focus ring) | `#1f4e8c` | 7.57 | 8.18 | `#9dbcf0` | 9.36 | 8.60 | 3.0 |
| `--c-spark` (sparkline stroke and dots) | `#1d1b17` | 15.66 | 16.92 | `#efe9de` | 14.94 | 13.74 | 3.0 |
| `--c-ref` (7-day reference line) | `#857d6e` | 3.71 | 4.01 | `#8f8676` | 5.02 | 4.62 | 3.0 |
| `--c-viz-1` (stack step 1, slot/goal fill) | `#1b3354` | 11.61 | 12.54 | `#dbe5f6` | 14.23 | 13.08 | 3.0 |
| `--c-viz-2` (stack step 2) | `#2f5384` | 7.11 | 7.68 | `#a9c1e8` | 9.87 | 9.07 | 3.0 |
| `--c-viz-3` (stack step 3) | `#4a6fa0` | 4.70 | 5.08 | `#7c9fd6` | 6.70 | 6.15 | 3.0 |
| `--c-viz-4` (stack step 4) | `#6b7f99` | 3.74 | 4.04 | `#6f84a3` | 4.73 | 4.35 | 3.0 |
| `--c-rule` (hairline divider, decorative) | `#ddd5c6` | 1.33 | 1.43 | `#36312a` | 1.40 | 1.29 | none |
| `--c-band` (slot/goal track, HRV band; decorative, labelled in text) | `#ebe4d6` | 1.15 | 1.25 | `#2b2722` | 1.22 | 1.12 | none |

| Other pair | Light | Dark | Min |
|---|---|---|---|
| `--c-surface` text on `--c-accent` (Sync now button) | 8.18 | 8.60 | 4.5 |
| `--c-ink` text on `--c-band` (button hover) | 13.59 | 12.27 | 4.5 |
| `--c-line-strong` on `--c-band` (slot/goal outline against its track) | 3.22 | 3.27 | 3.0 |
| `--c-viz-1` on `--c-band` (slot/goal fill against the empty track) | 10.07 | 11.69 | 3.0 |
| `--c-spark` on `--c-band` (sparkline inside the HRV band) | 13.59 | 12.27 | 3.0 |
| `--c-ref` on `--c-band` (reference line inside the HRV band) | 3.22 | 4.12 | 3.0 |
| `--c-surface` on `--c-bg` (page vs surface, decorative) | 1.08 | 1.09 | none |

Adjacent ramp steps (1:2, 2:3, 3:4): light 1.63, 1.51, 1.26; dark 1.44, 1.47, 1.41; segments are separated by a 2 px
gap, so each is judged against the surface, not its neighbour. Every required pair passes in both themes.

---

## 9. References

- [R1] Next.js docs, Font module (`next/font`): "CSS and font files are downloaded at build time and self-hosted …
  No requests are sent to Google by the browser"; options `axes`, `variable`, `preload`.
  https://nextjs.org/docs/app/api-reference/components/font (fetched 2026-11-19)
- [R2] W3C, Understanding SC 1.4.11 Non-text Contrast (WCAG 2.2): chart parts needed to understand the content need
  3:1 against adjacent colours; line-chart lines need contrast with the background, not with each other.
  https://www.w3.org/WAI/WCAG22/Understanding/non-text-contrast.html (fetched 2026-11-19)
- [R3] W3C, WCAG 2.2: SC 1.4.3 Contrast (Minimum), 1.4.10 Reflow, 2.5.8 Target Size (Minimum).
  https://www.w3.org/TR/WCAG22/
- [R4] Edward Tufte, "Sparkline theory and practice" (from *Beautiful Evidence*, pp. 46–63): the grey normal-range
  band as context for a sparkline. https://www.edwardtufte.com/notebook/sparkline-theory-and-practice-edward-tufte/
- Font files and licences: https://github.com/google/fonts (`ofl/newsreader`, `ofl/ibmplexsans`, `ofl/recursive`,
  `ofl/archivo`), inspected with fontTools on 2026-11-19.
- Contrast ratios: computed with the WCAG 2.x relative-luminance formula, with a script in the designer's scratchpad
  (not committed). The table values are its output, rounded to 2 decimals.
