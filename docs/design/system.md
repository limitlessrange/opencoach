# GarminCoach design system

> **Superseded (Level 10, 2026-11-23).** The web app follows design v2 "Instrument" (`v2/system.md`), like the iOS
> app. This file stays as history of the v1 "Morning edition" web; `anti-patterns` (`agent-os/standards/frontend/
> design-anti-patterns.md`) still apply. Web screenshots of v2: `v2/web-shots/`.

- Status (v1, historical): **binding, single source** for every screen (Level 6, 2026-11-21). It replaces `direction.md`,
  `level4-direction.md` and `level5/*`; those stay as history only (marked superseded). Where they disagree, this file wins.
- Owner: design lead of the current level. Changes go through a design review (`ui-ux-designer`) and the user for
  anything that moves content between screens.
- Reference build: `frontend/app/look/*` (round 2, user-approved) and the low-fi IA in `frontend/app/wire/*` (round 1).
  Both are design artefacts with mock data; the real pages copy their structure and classes, then the artefacts are
  deleted in the Level 6 build. Review history: `docs/design/level6/round{1,2}.md`.
- Anti-patterns: `agent-os/standards/frontend/design-anti-patterns.md` (binding, checked on every UI change).

## 1. Principles

1. **One first read per screen.** Home answers "what do I do today?" (the call); Day details answers "how ready am I?";
   a workout page answers "what was it and how did it land?". Everything else is secondary or one tap deeper.
2. **Phone first.** The user mostly reads on a phone. Design at 390 x 844, then 768, 1440, 3440.
3. **Meaning first, detail one tap deeper** (the USP "so what" rule, `agent-os/product/mission.md`). Nothing is deleted
   to save space: it moves behind a tile, a disclosure, "Show all" or its own page.
4. **Every screen has a page-length budget** (section 5) and every list that grows has a cap (section 4.6).
5. **Calm.** Paper and ink, one accent (links), no colour as verdict unless the data is a verdict (readiness band, call).

## 2. Navigation

- Five places, same names everywhere: **Today · Days · Workouts · What works · Settings** (user, round 1).
  Page titles may be longer ("Day details", "What works for you").
- **< 48rem:** bottom tab bar, `<nav aria-label="Main">` last in the DOM, 56 px + `env(safe-area-inset-bottom)`,
  hairline top, labels 12-13 px (no truncation at 320), inactive `--c-ink-2`, active `--c-ink` + weight 600 + 2 px
  ink indicator on top, `aria-current="page"`. The page has bottom padding >= the bar.
- **>= 48rem:** one top bar (wordmark left, the five links right, aligned to the content column's edge). Never both bars.
- Sub-pages (body editor, check-in "Show all", workout detail) show "‹ <parent>" at the left of the title, >= 44 px target;
  they are routes, so the phone back gesture works.

## 3. Type, colour, space (tokens in `frontend/app/globals.css`)

- Faces: Newsreader (display: the call, page titles, section titles, big numbers), IBM Plex Sans (text, labels).
  Numbers tabular. No letter-spacing, no uppercase labels.
- Roles: call `clamp(2rem, 1.4rem + 2.6vw, 3.25rem)` Newsreader 500, balance-wrapped; page title 1.5 rem Newsreader;
  section title 1.375 rem Newsreader; tile title body size Plex 600; meta/sub `--fs-small`/`--fs-meta` in `--c-ink-2`;
  stat values Newsreader 1.375-1.75 rem with a one-line caption under them. Base text >= 15 px at every width.
- Colour: existing `--c-*` tokens only (no new tokens in Level 6). Text >= 4.5:1, graphics >= 3:1 in light AND dark,
  computed, not assumed (round 2: tally squares 9.0-10.5:1, route zone ramp >= 4.0:1 on `--c-surface`).
  `--c-accent` only for links. Severity = the ochre body ramp (`--c-body-1..3`), never good/bad colours.
- Level 8 adds exactly one colour token, `--c-band-usual` (light `#d3dbcc`, dark `#34403a`): a muted botanical
  green-grey used ONLY as the fill of a "your usual" band (4.10). The fill is deliberately low-contrast (1.29:1 on
  `--c-bg`, 1.40:1 on `--c-surface`; dark 1.67:1 / 1.53:1); what must be seen is drawn in existing ink: band edges
  `--c-ink-3` (light 5.75:1 on bg and 4.31:1 on the fill; dark 6.90:1 / 4.15:1), today's dot `--c-ink` (12.1:1 /
  8.96:1 on the fill). It is not a verdict colour: never for text, never for "good", never outside a band.
- Space: `--sp-1..8` only. Radius: `--radius-control` (2 px) for tiles and controls, 0 for panels and sections.
- Motion <= 120 ms, none under `prefers-reduced-motion`.

## 4. Components (classes in `app/look/look.css`, prefix to be renamed in the build)

1. **The call** (`.lk-call`): not boxed. 2 px ink rule above, the headline, up to 3 reasons as a plain list (ink-2,
   small, no numerals: they are not ranked), one action "Why: readiness and last night ›" to Day details.
2. **Summary tile** (`.lk-tile`): flat `--c-surface`, no border/shadow, radius 2 px, the WHOLE tile is one link with one
   accessible name (no nested links), "›" top-right, hover `--c-band`, visible focus ring. Used for: body (compact
   figure + "11 spots marked" + "Worst: …"), last workout (title on one line, 4 stats, 88-144 px route thumbnail, one
   footnote). Max two tiles per screen row.
3. **The form panel** (`.lk-ci`): the one place you answer. Surface, 2 px ink top rule, radius 0, ONE primary button
   (ink fill) at the end, whose label says what it writes ("Save energy" / "Save check-in (N answers)", live, polite).
   Level 7: what saves on its own tap (journal) follows the Save as ONE ruled list in the same panel: on Today one open
   moment (the next takes its place once answered) + the "Journal" row (names only, "›" to `/journal`); on the check-in
   page every moment + "Yesterday: anything to add?". Wide: that list sits under the spots in the right column. No
   own section for one line.
4. **Section** (`.lk-sec`): content on the page background with a 2 px ink rule and a Newsreader title; rows are a
   ruled list (`.lk-list`, hairlines, rows >= 48 px). Patterns, Day details groups, What works, Settings use this.
5. **Segmented control** (`.lk-seg`): native radios, >= 44 px, max 28 rem wide, 2 px radius, selected = ink fill
   (inverted in dark). Per-item answers in a list: a native `<select>` or a row button with `aria-expanded`
   (one open at a time, focus moves in and back).
6. **Lists that grow** (spots, follow-ups, patterns, workouts, sessions): one compact list with a cap and a
   "Show all N" / "Show 20 older" — never one block per item. Phone home shows at most 3 check-in rows.
7. **"Not enough data"** collapses to ONE progress line per list: "4 more patterns need data. Closest: left calf after
   running, 2 of 5." Items without data are never rendered one by one.
8. **Disclosure**: `<details>` with a visible caret, summary >= 44 px. Arithmetic, sparklines, raw tables live here.
9. **Tally**: squares, filled = the claimed outcome, sr-only "5 of 7 times", words carry the direction.
10. **Band row** (`components/ui/BandRow.tsx`, `.ui-band*`, Level 8): one contributor against "your usual"
    (28-day mean ± 1 SD). Label left, value with unit right (Plex 600, tabular); under it a hairline scale: the band
    as a `--c-band-usual` fill with `--c-ink-3` edges, today as a 10 px ink dot knocked out of the paper (2 px outline in
    `--c-bg`, `--c-surface` inside tiles/panels), and one plain word ("binnen je normaal", "lager dan
    normaal"). The scale is the band plus 0.75 band widths each side (mean ± 2.5 SD), the same for every row, so bands
    line up down a list and distances compare; a value beyond it is clamped and drawn as an arrowhead on that end.
    From a 34rem row (container query) it is one tide-table line: label | value | scale | word, columns aligned.
    Accessibility: the scale is `aria-hidden` (no `role="img"`); the word is text and an sr-only sentence states the
    band ("Je normaal over 28 dagen: 52 tot 71. Nu 48 ms."; `srText` overrides it for other windows). With
    `children` (the arithmetic) the whole row becomes the summary of a `tone="row"` disclosure: one tap deeper, a caret,
    no extra line; rows without arithmetic in the same list keep the caret's width so the scales still align.
    Usage: `<ul>` of `<BandRow as="li" …>` in a section (not inside `.ui-list`, which has its own row padding); props
    take already-localised strings. Do: neutral ink only, the word says the direction, value text includes the unit.
    Don't: colour the dot/band by verdict, add tick labels in the scale, use it for a value with no personal baseline
    (show the warming-up line instead), or put a band row in a tile's first screen without checking the budget.
    Budget (measured, preview at 360/1440): ~62 px per row on a phone (two lines), ~49 px on one line from a 34rem
    row (~65 px when a long label wraps); five rows ~310 px at 390. On Day details they
    replace the factor bars/arithmetic as first explanation, so they must fit in what they replace (section 5 rule).
11. **Explainer** ("Wat is dit?" / "What is this?"): `<Disclosure tone="explain" summary={common.explain}>` with at
    most three short sentences (each its own `<p>`), plain words, no numbers that are not on the screen. Closed it is
    one 28 px accent line (hit area extended to 44 px by a pseudo-element: keep 8 px clear of other targets); open it is
    a marginal note at reading measure with a straight `--c-ink-3` rule at the start (not a box). Place it as its own
    line directly under the heading or value it explains, never inside a row summary or a tile link (no nested
    interactives). Budget: +28 px closed per explainer; open state does not count (disclosures closed rule).

## 5. Screens and budgets (full page height at 390 with the worst-case mock: 11 open spots, 10 due)

| Screen | First read | 390 budget | 1440 | Layout notes |
|---|---|---|---|---|
| Today `/` | the call | first screen (call + body tile + workout tile) ends <= 640 px; page <= 1,690 | <= 1 screen | 48rem: 2 cols (call, check-in / body, workout, patterns); 64rem: 4/4/4 then check-in 8 (spots in 2 cols) / patterns 4; 100rem: 4/3/5, 7/5; content <= 120rem |
| Check-in "Show all" | the spots | <= 1,250 | <= 1 screen | sub-page of Today |
| Body editor | the figure | <= 2,100 | <= 1.2 screens | own route; Marked list + all parts here |
| Day details `/day` | readiness band + score | <= 1,690 disclosures closed | <= 1 screen | readiness, last night, today so far, your morning, that day |
| Workouts | the list | <= 1,300 per 20 rows | <= 1,350 per 20 rows | row = one 48 px link: name / "date · time" / fixed distance + bpm columns; filter fits 360 (4 + native "More") |
| Workout detail | stats + route | <= 1,900, disclosures closed | <= 1.2 screens | stats, route, mornings after, effort, comparison |
| What works | findings with data | <= 1,690 | <= 1 screen | grouped by kind, one line per finding, one progress line; body-log patterns here |
| Settings | connection state | <= 1 screen closed | <= 1 screen | connection, sync (Sync now), tables in a disclosure |

Measured round 2 (390): Today 1,580 (first screen 628), check-in 1,210, Day 1,492, body 1,884, Workouts 1,176,
Workout 1,338, What works 1,259, Settings <= 900. Measure with `tools/screenshot.mjs` + `sips -g pixelHeight`.
Build (lead/fe-l6 @ 18164a4, worst-case stub seed): Today 1,456 (first screen ~612), check-in 1,005, body 1,932,
Day 1,718 (+28, accepted), Workouts 1,272 (1440: 1,303), workout detail 1,831, What works 1,477.
Level 7 journal (lead/fe-l7, fixture mock with full journal, 390 light): Today 1,753 (journal +157 over the 1,596
no-journal baseline of that mock; 1440: 900, one screen), check-in 900, `/journal` 900 (yesterday with details 989),
What works 1,776 (accepted exception: +86 over 1,690, journal section ~185 + one journal body-log row ~65).
What works journal rows use the session-row shape ("After alcohol: HRV 7.4 ms lower the next morning"); "compared
with days without" is said once, in the section's last line.
Level 7 round 2 (lead/fe-l7-r2, architect's seeded STUB: journal + body-log seeds, nothing logged today, light):
Today 1,668 at 390 / 1,686 at 360 (was 1,777), first screen ends at 614 / 613 (was 683); What works 1,761 at 390 /
1,805 at 360 (was 1,969; accepted exception now +71 at 390 / +115 at 360 over 1,690, inside the earlier 1,776 ceiling at 390); 1440: both one screen (900).
How, nothing deleted: the call's reasons use the "small" role (14 px, section 4.1; 5 lines -> 4); the workout footnote
uses the tile's full width and shorter copy ("Recovery shows after the Mon 23 Nov sync.", one line); Today's phone gap
is 12 px; finding rows (Today patterns, What works) have 4 px row padding (rows stay >= 48 px, summaries 44 px); progress
lines follow their list without extra padding; What works sections are 16 px apart below 64rem; the method note and
the guardrail are one paragraph.

## 6. What moved where (Level 6; nothing deleted)

| Was | Now |
|---|---|
| Call below the body map and follow-ups | Today, first read |
| 10 follow-up blocks with 10 Save buttons; energy saved on tap above the call | One morning check-in: energy + "All spots since yesterday" + per-spot exceptions + optional "why", ONE save (user, round 1) |
| Big body map + 11-row Marked list + 70-part list on home | Compact body tile on Today; figure, Marked list, all parts on the body editor route |
| Large route box + morning-after table on home | Workout tile (4 stats + thumbnail); full data on the workout page |
| ~30 pattern rows, mostly "not enough data" | Patterns with data + one progress line (Today and What works) |
| "What works" strip on Day details | What works page |
| Header with 5 text links | Bottom tab bar (< 48rem) / top bar |
| Day details all open | Readiness first; trends and scoring in disclosures |
| Settings tables always open | One disclosure |

## 7. Checks for every UI change

Screenshots at 360/390 (+768, 1440, 3440 for layout changes) light + dark, exit code 0 (no overflow), heights within
section 5, first-screen rule on Today, targets >= 44 px, one primary action per card/panel, anti-pattern list, contrast
computed for any new colour pair, keyboard order = visual order, nav last.
