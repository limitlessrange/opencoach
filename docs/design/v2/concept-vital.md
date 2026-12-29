# Concept "Vital": GarminCoach v2 (iPhone, iPad, web)

- Status: **design concept, one of the v2 options, not binding** until the design team and the architect pick one.
  Written 2026-11-22 by the v2 product designer (UI + UX). No code was changed and nothing was committed.
- Inputs: `research-apple.md`, `research-garmin-fitbit.md`, `research-whoop-oura-charts.md` (same folder),
  `docs/design/system.md` (current Level 6 web look), ADR 0012 (Compose Multiplatform client), REST ADRs 0004,
  0007-0011, glossary `docs/design/glossary-nl.md`.
- Mockups: `mock-vital/{today,day,workout,what-works}.html` + `mock-vital/vital.css`; screenshots in `mock-vital/shots/`
  (393 = iPhone portrait, 1180 = iPad landscape; light + dark). All values are invented; Dutch (the default language).

## 0. The idea in one paragraph

Vital is the **warm, motivating** option. It feels alive because of colour and shape, not because of decoration: four
domain colours (sleep, recovery, load, body) that never change meaning, big bold numbers, soft expressive shapes
(a scalloped badge for the readiness score, a "blob" for the chosen energy level, pill controls), and a friendly
drawn body. It stays **honest and non-judgemental**: every number sits against *your* normal band, every chart starts
with a sentence that says what it shows, every effect shows its N, and colour is never the only signal.

What it deliberately is **not** (user rule "Claude UIs should not be used"): no cream or beige paper, no serif
headings, no terracotta/orange accent, no purple-to-blue gradients (there are no gradients at all), no emoji, no
generic same-size card grid, no shadcn defaults. The canvas is a **cool neutral grey** (light) or **near-black**
(dark); headings are a **grotesque sans** (Bricolage Grotesque), body text a humanist sans (Figtree). It also moves
away from our own Level 6 web look (Newsreader serif on paper), as asked.

## 1. Principles

1. **Sentence first, then picture, then detail.** Every screen, card and chart opens with one plain sentence (the
   "takeaway"). The chart proves the sentence. Detail is one tap deeper. (Apple HIG charts; Kim et al. CHI 2021.)
2. **You against you.** Values are always placed in your own 28-day band ("je normaal"), never against population
   norms or grades. Words are neutral: *lager dan normaal / binnen je normaal / hoger dan normaal*.
3. **Why before what.** A score never appears without its parts. Readiness 72 is shown as the sum of five
   contributors (the main complaint about Apple's Sleep Score and Garmin's AI text is the missing "why").
4. **One colour = one meaning, everywhere.** Domain colours mark *what kind of thing* (sleep, recovery, load, body),
   never *good or bad*. Direction is carried by words and arrows; "better/worse" only appears as a word.
5. **Warm, not pushy.** Motivating tone ("Beweeg vandaag, maar hou het rustig"), rest is a valid outcome, no streaks,
   no badges, no notifications nobody asked for (Gentler Streak "guide, don't push").
6. **Fixed order.** The page order never shuffles from day to day (Oura's adaptive order and Google Health's
   reshuffles were criticised). The four vital tiles are always Slaap, HRV, Rusthartslag, Body Battery.
7. **Honest numbers.** N and size word on every effect ("duidelijk"/"klein"), "nog niet genoeg data" as one
   progress line, "verbanden, geen bewijs" stated once per page. Our readiness is labelled as *ours*, never Garmin's.
8. **Thumb-sized.** Every target >= 44 pt; the morning check-in uses 56 pt energy buttons (watchOS 26 complaint about
   small targets).

## 2. Navigation

### iPhone (compact width)
- **Floating tab bar, bottom**, 5 tabs, one-word or two-word labels, always visible:
  **Vandaag · Dagen · Trainingen · Wat werkt · Dagboek** (EN: Today · Days · Workouts · What works · Journal).
  It is a *solid* surface pill (68 pt high, 12 pt side inset, 1 px hairline + soft shadow), not translucent glass:
  Apple itself is moving to more opaque bars (iOS 26.1/27) and Compose cannot draw real Liquid Glass (research-apple §5).
  If the architect chooses the native SwiftUI `TabView` shell, the same five tabs map 1:1 and the system glass bar
  replaces ours; nothing in the screens depends on which.
- Active tab: label in `ink`, icon in `accent`, a `raised` capsule behind it (shape + colour, not colour only).
- **Lichaam (Body)** is reached from the body card on Vandaag and from body-part fields in Dagboek; it is not a tab
  (Apple: five or fewer). **Instellingen** is the round button top-right of Vandaag (gear icon), never a tab.
- Sub-pages (workout detail, body editor, a past day) push onto the stack with "‹ Trainingen"-style back label;
  swipe-back works.
- Large title (34 pt) at the top of each tab root, collapsing to an inline title on scroll.

### iPad (regular width, landscape 1180 x 820 and up)
- **Sidebar** (250 pt) with the same five places, then a "Meer" group with **Lichaam**, and **Instellingen** pinned at
  the bottom with the last sync time. Selected row = `raised` capsule + accent icon.
- Content in **two columns** (≈ 1.15 : 1). Left = the "read" column (call, readiness, workout summary), right = the
  "answer/explain" column (check-in, explained chart, mornings after).
- Resizing (iPadOS 26 windows) is non-destructive: below ~900 pt the sidebar becomes the bottom tab bar and the two
  columns stack in the iPhone order (left column first). Nothing is hidden, only reflowed.
- Portrait iPad (820 wide) uses the iPhone stack with a wider measure (max 760 pt content, centred).

### Web
The same tokens and structure apply to the Next.js frontend at `< 48rem` (tab bar) and `>= 56rem` (sidebar + columns).

## 3. Screen structure

Order inside each screen is fixed. "→" = one tap deeper.

### Vandaag (Today)
1. Header: date eyebrow ("Zondag 22 november"), large title, settings button.
2. **The call card** (largest element): domain chip with call short ("Rustige dag"), the call sentence in 30-34 pt
   display, the **readiness badge** (scalloped shape, 72 + band word "Matig") on the right, then up to 3 reasons, each
   with its domain icon tile (sleep, HRV, body…). Last row: "Waarom: gereedheid en afgelopen nacht ›" → Dagdetails.
3. **Afgelopen nacht**: four fixed vital tiles in a 2 x 2 grid (Slaap, HRV, Rusthartslag, Body Battery). Each tile:
   name + domain icon, big value + small unit, arrow + word vs your normal, 7-night mini chart with the band and a
   today dot. Whole tile is one link → Dagdetails (scrolled to that metric).
4. **Hoe voel je je?** (check-in panel): energy 1-5 as big shape buttons, per-spot follow-up as a 4-way segmented
   control (Beter / Hetzelfde / Slechter / Weg), ONE primary button whose label says what it saves ("Check-in opslaan
   (2 antwoorden)"). Then the one open journal moment ("Gisteravond: alcohol?" Ja/Nee, saves on tap) and the
   "Dagboek ›" row.
5. **Lichaam** card: friendly figure with marked spots (rings = severity), list of up to 3 spots, → Lichaam.
6. **Laatste training** card: name, date/time, 4 stats, route thumbnail when there is GPS or the HR trace when indoor,
   one line about the morning after. → Workout detail.

### Dagdetails (Day details)
1. Header with date + day picker button (calendar).
2. **Readiness card**: eyebrow "Gereedheid · onze score, niet die van Garmin", takeaway sentence, badge, then the
   **contribution bar** (five segments sized by points earned, grey = points missed, equal total 100) and the written
   sum ("72 = slaap 18,6 + HRV 20 + …"). Below: five **band rows** (value, band scale with today dot, word, "18,6 van 30").
3. **Explained chart** (one per metric, HRV shown): chip, takeaway, range switch (7 d / 4 w / 3 m / 1 j), chart,
   direct key line, and "Wat zie je?" explanation box (3 sentences max).
4. **Slaap** card: takeaway ("6 u 12: ruim een uur korter dan je normaal") + phases list.
5. **Trends in woorden**: 4 rows (week vs previous), arrow + word.
6. Stress, steps, Body Battery day curve and the raw tables live behind disclosures under these (not in the mock).

### Workout detail
1. Back to Trainingen. Summary card: activity chip, takeaway ("Een stevige training die je lichaam in 2 ochtenden
   verwerkte."), date/time/training effect, 4 stats, route map.
2. **Hartslag** card: takeaway, HR chart with zone stripes (Z1-Z5 labelled on the trailing edge, y-axis does NOT start at
   0), annotated intervals and max, then time-per-zone bars with minutes as text.
3. **De ochtenden erna**: takeaway, key (shape coded: hollow circle = before, square = morning 1, filled circle =
   morning 2), four band rows (HRV, Rusthartslag, Body Battery, Slaap), each with "54 → 45 → 58" as text.
4. **Vergeleken met eerder**: same-type sessions, 3 rows in words.

### Wat werkt (What works)
1. Header with period and N ("Laatste 90 dagen · 64 trainingen").
2. Summary card: "3 dingen hebben een duidelijk effect op je volgende ochtend." + how to read the strips.
3. **Effect cards** (CLEAR effects only, ranked as the API ranks them): domain chip (workout type or journal item),
   size word pill ("duidelijk"), the effect as a sentence with the real unit, the **effect strip** (dot on an SD axis,
   dashed "je normale schommeling" zone = ±0.5 SD, "geen verschil" centre line), a valence line with arrow + word
   ("gunstig voor je herstel"), and "6 van de 7 keer dezelfde kant op · n = 7 · vergeleken met …".
4. **Kleine effecten**: one compact list with value and n; then ONE progress line for patterns without enough data.
5. Footnote: "Dit zijn verbanden in jouw gegevens, geen bewijs."

### Dagboek (Journal) (no mock; structure)
Two segmented days (Vandaag / Gisteren), the 13 items in their 3 groups as large toggle pills (56 pt, two per row on
iPhone, four on iPad), an item with body parts opens a sheet with the compact figure. Each toggle saves on tap with a
quiet "Opgeslagen" confirmation; no Save button (as today).

### Lichaam (Body) (no mock; structure)
Full figure front/back (swipe or segmented), tap a region to zoom, 70 parts reachable, marked list underneath,
follow-ups history per spot as a small dot timeline. Severity = rings (1/2/3) + word, never only colour.

### Settings
Grouped list: Taal (Nederlands/English), Server (address, connection state), Synchronisatie (last sync, "Nu
synchroniseren"), "Garmin-sleutel beheren" opens the web Settings page (ADR 0012 §3: the key is never entered in the app).

## 4. Colour tokens

Light canvas is a cool grey, never cream; dark is near-black with slightly lifted surfaces. All colours are solid (no
gradients, no translucency in content). Contrast computed with the WCAG 2.x formula (script output, 2026-11-22).

### Light
| Token | Hex | Use | on bg `#F1F3F6` | on surface `#FFFFFF` | on raised `#E7EBF0` | on own tint |
|---|---|---|---|---|---|---|
| `bg` | `#F1F3F6` | page canvas | | | | |
| `surface` | `#FFFFFF` | panels, tiles, tab bar | | | | |
| `raised` | `#E7EBF0` | inset controls, selected tab capsule, empty bar track | | | | |
| `line` | `#D5DBE3` | hairlines (decorative only, 1.39:1) | | | | |
| `ink` | `#0D1420` | text, today dot | 16.60 | 18.45 | 15.41 | ≥ 15.30 |
| `ink-2` | `#475263` | secondary text, axis labels | 7.12 | 7.91 | 6.61 | ≥ 6.56 |
| `ink-3` | `#5F6B7C` | band edges, nightly dots | 4.87 | 5.41 | 4.52 | ≥ 4.49 |
| `accent` | `#1D5BD0` | links, primary button, active tab icon | 5.46 | 6.07 | 5.07 | |
| `on-accent` | `#FFFFFF` | text on primary button | | | | 6.07 on accent |
| `sleep` | `#6440D4` | sleep domain | 5.86 | 6.51 | 5.44 | 5.40 on `#ECE7FD` |
| `recovery` | `#077066` | HRV, resting HR, Body Battery, readiness | 5.37 | 5.97 | 4.98 | 5.11 on `#DCF2EE` |
| `load` | `#C0185A` | workouts, HR, zones, load | 5.37 | 5.97 | 4.98 | 4.96 on `#FCE4ED` |
| `body` | `#885C00` | body map, spots (stroke/text) | 5.28 | 5.87 | 4.90 | 5.14 on `#FBEFD2` |
| `body-fill` | `#F0B323` | spot fill, always with a `body` stroke (fill 1.88 on surface; the stroke carries 5.87) | | | | |
| tints `sleep-t / recovery-t / load-t / body-t` | `#ECE7FD / #DCF2EE / #FCE4ED / #FBEFD2` | band fills, chips, icon tiles; `ink` on them ≥ 15.3, `ink-2` ≥ 6.56 | | | | |

### Dark
| Token | Hex | on bg `#0A0D12` | on surface `#151A21` | on raised `#202731` | on own tint |
|---|---|---|---|---|---|
| `bg` / `surface` / `raised` / `line` | `#0A0D12` / `#151A21` / `#202731` / `#2B333E` | | | | |
| `ink` | `#F2F5F9` | 17.79 | 15.98 | 13.76 | ≥ 12.97 |
| `ink-2` | `#AAB4C2` | 9.28 | 8.34 | 7.18 | ≥ 6.76 |
| `ink-3` | `#8C97A7` | 6.58 | 5.91 | 5.09 | ≥ 4.79 |
| `accent` | `#7FB1FF` (button text `#0A0D12`: 8.93) | 8.93 | 8.02 | 6.90 | |
| `sleep` | `#AE9BFF` | 8.28 | 7.43 | 6.40 | 6.73 on `#241E3D` |
| `recovery` | `#3FD1BE` | 10.26 | 9.22 | 7.93 | 7.48 on `#10302C` |
| `load` | `#FF6FA1` | 7.45 | 6.69 | 5.76 | 6.08 on `#3A1626` |
| `body` (= `body-fill`) | `#F4B73A` | 10.82 | 9.72 | 8.37 | 8.13 on `#33270E` |

Result: every text pair ≥ 4.5:1 and every graphic pair ≥ 3:1 in both schemes. Exceptions by design and never
carrying information alone: `line` hairlines, tint fills of bands (the band is read by its dashed `ink-3` edges,
≥ 4.49:1 on the tint), the light `body-fill` (always outlined in `body`).

**Increase Contrast** variants (iOS "Darker system colours"): `ink-2` → `ink`, `ink-3` → `ink-2`, domain colours
darkened ~15 % in light (e.g. `recovery` `#055C54`) and lightened in dark; band edges become solid. To verify in the
Compose spike.

**Rules.** Domain colours mean *kind*, never *verdict*. The readiness band word (Gereed / Matig / Rustig aan) is text,
the badge stays `recovery` for every band. Two adjacent contributors of the same domain in the contribution bar are
separated by opacity steps (100/72/50 %) and gaps, and named in the sum sentence. Charts with two series use shape
(dots vs thick line; hollow vs square vs filled markers) as well as colour. The accent is reserved for links,
the one primary button per panel and the active tab icon.

## 5. Typography (Dynamic Type)

Fonts: **Bricolage Grotesque** (display: titles, takeaways, numbers; OFL, variable `opsz` + `wght`) and **Figtree**
(text; OFL). Both bundle into Compose resources, avoiding SF licensing doubt (research-apple §5). Numbers use
tabular figures. No weights below 400, no letter-spaced uppercase labels.

| Role | iOS text style it scales with | Default size / line | Font, weight |
|---|---|---|---|
| Large title | `.largeTitle` | 34 / 40 | Bricolage 800 |
| Call (Vandaag) | `.largeTitle` -4 | 30 / 34 (iPad 34 / 38) | Bricolage 800 |
| Takeaway | `.title3` | 20 / 26 (24 / 30 on page tops) | Bricolage 700 |
| Section title | `.title2` | 22 / 28 | Bricolage 700 |
| Tile value | `.largeTitle` | 34 / 38 | Bricolage 800 |
| Stat value | `.title3` | 20 / 24 | Bricolage 700 |
| Body | `.body` | 17 / 22 | Figtree 400-500 |
| Row label | `.callout` | 16 / 21 | Figtree 600 |
| Secondary | `.subheadline` | 15 / 20 | Figtree 400 |
| Footnote | `.footnote` | 13 / 18 | Figtree 400 |
| Chart labels | `.caption1` | 12 / 16 | Figtree 400-700 |
| Tab label | `.caption2` | 11 / 13 | Figtree 600 (tab labels do not grow past AX1) |

Dynamic Type behaviour: sizes scale with the text style (Compose: `fontScale` from `UIContentSizeCategory`, spike
needed). From **AX1** up: tiles go from 2 x 2 to one column, stat rows from 4 to 2 columns, band rows put the word
under the scale, chart labels stay inside the plot (charts grow taller, not narrower). Never truncate a takeaway.

## 6. Space, shape, elevation

- **Spacing** on a 4 pt grid: 4, 8, 12, 16, 20, 24, 32, 40. Phone side gutter 16; panel padding 20; gap between
  panels 14 (iPhone) / 16-20 (iPad).
- **Shapes** (concentric radii: inner = outer − padding):
  panel 28, tile 22, inner box/explain 16, control 14, chips/buttons/tab bar **pill** (999).
- **Expressive shapes**, used sparingly, each with one job:
  - *Scalloped badge* (9 soft lobes) = "this is a score we computed" (readiness only). Not a gauge or ring: the
    shape is a container, the number and word carry the value.
  - *Blob* = the selected energy level in the check-in (a softened, slightly egg-shaped circle).
  - *Rings around a spot* = severity on the body map (1, 2, 3 rings) plus the word.
  - Everything else is a rounded rectangle or a pill.
- **Elevation**: light mode uses one soft shadow for panels (`0 1px 2px`, `0 6px 24px` at 6 % ink) and a stronger
  one for the floating tab bar; dark mode uses no shadows, only surface steps (`bg` → `surface` → `raised`).

## 7. Motion

Purpose-only, short, and off under Reduce Motion (then everything cross-fades in 100 ms or appears instantly).

| Moment | Motion | Duration / curve |
|---|---|---|
| Open Vandaag (first time a day) | badge scales 0.9 → 1 with a slight spring; reasons fade-up 8 pt, 40 ms stagger | 320 ms spring (damping 0.8) |
| Contribution bar | segments grow left to right in their order; sum sentence appears after | 450 ms ease-out |
| Chart today marker | dot draws last and pulses once (scale 1 → 1.25 → 1) | 600 ms |
| Range switch 7 d / 4 w / 3 m / 1 j | line morphs between ranges, band cross-fades | 250 ms ease-in-out |
| Energy pick | the chosen button morphs from rounded square to blob | 220 ms spring |
| Save check-in | button shows a check, then label "Opgeslagen" | 180 ms |
| Tab change | no slide, content cross-fade | 120 ms |
| First visit of the body map / effect cards | one-time teach: spots appear one by one; the effect dot slides from "geen verschil" to its place | 700 ms, once |

No looping animation, no confetti, no motion carrying information that is not also static.

## 8. Chart grammar ("explainable graphs")

Every chart in the app follows the same seven rules, at mini and full size alike (Apple: the small and expanded chart
look the same).

1. **Takeaway sentence above** the chart, in display type, saying what the chart makes stand out
   ("Je HRV zakt al 4 nachten en ligt vannacht net onder je normaal."). Generated from the data with templates, not AI
   text; when there is nothing notable it says so ("Binnen je normaal, zoals de hele week.").
2. **Your-normal band** behind the data: domain tint fill with dashed `ink-3` edges and a direct label inside or under
   it ("je normaal 52–71 ms"). Source per metric as in ADR 0011 (`range`), Garmin's balanced band for HRV.
3. **Labelled today marker**: thin vertical rule, a filled dot with a surface outline, and an `ink` pill label with the
   value and unit ("Vannacht 49 ms"). Today is never only a colour change.
4. **No legend hunting**: series are labelled at the line or in one key line directly under the chart, using the same
   marks (dot = per night, thick line = 7-day average, dashed box = je normaal).
5. **Honest axes**: bars from zero; HR, HRV and resting HR do not start at zero; few grid lines (3), y labels on the
   trailing edge; x labels only start, middle, today. Units spelled out in accessibility labels.
6. **Shape + colour**: max two data series per chart; the second differs by shape (dots vs line, hollow vs square vs
   filled marker). Stacked small charts instead of dual axes.
7. **Detail on demand, nothing hidden**: scrubbing anywhere on the plot shows the value for that day/minute in the
   pill; "Wat zie je?" explains the chart type in at most 3 sentences; every chart has an accessibility summary that
   repeats the takeaway plus band and today value.

Chart types used, and only these:

| Data | Chart |
|---|---|
| Nightly metric over time | dots per night + thick 7-day average + band (Dagdetails, tiles as 7-night minis) |
| A value vs your normal today | band row (scale = band ± 0.75 band widths, same for all rows so rows compare) |
| Readiness composition | contribution bar (points earned per contributor, grey = missed) + written sum |
| HR during a workout | line over zone stripes Z1-Z5 + annotations (max, intervals) + time-in-zone bars |
| Before / morning 1 / morning 2 | band row with three shape-coded markers |
| Effect of a habit or workout | effect strip on an SD axis with "je normale schommeling" zone, N and consistency in text |
| Body | the figure with ring-coded spots |

## 9. What we took from which platform (patterns only, no assets)

| Pattern | From | How Vital uses it |
|---|---|---|
| One clear call first, then 2-3 reasons | Oura "One Big Thing", Garmin Essentials, WHOOP home | The call card |
| Personal typical range, alert only when it matters | Apple Vitals, Oura | Band everywhere, neutral words |
| A few big fixed tiles instead of a card grid | Garmin 5.27 Essentials row, user complaints about equal-card grids | 2 x 2 vital tiles, fixed order |
| Score explained by contributors with visible points | Apple Sleep Score point budgets, WHOOP Age contributors | Contribution bar + written sum |
| Habit insight only after a minimum N, "link not proof" | WHOOP Behavior Insights | Effect cards + progress line + note |
| Headline above chart, same style mini and full | Apple HIG charting data | Chart grammar rule 1 and mini tiles |
| Colour per domain | Fitbit 2025 areas, Oura colour status | Four domain colours, never verdict |
| Expressive shapes, springy motion | Material 3 Expressive (idea only) | Badge, blob, rings, pill controls |
| Glass only at the edges | iOS 26 Liquid Glass rule | Solid floating tab bar; native glass optional via SwiftUI shell |
| Guide, don't push | Gentler Streak | Tone of calls, rest as a valid outcome |

Avoided on purpose: Apple's rings, Garmin's gauge dials, WHOOP's single verdict colour per score, long AI text,
chat bubbles and floating "ask" buttons, swipe carousels, see-all pages, reorder-by-algorithm.

## 10. Compose Multiplatform notes (for the mobile lead)

- Tokens map to a `VitalTheme` (`ColorScheme` light/dark/high-contrast, `Typography` with the roles above, `Shapes`
  with 28/22/16/14/pill). The scalloped badge is a custom `Shape` (polar path, 9 lobes, 7 % amplitude); the blob is a
  `RoundedCornerShape(50%, 50%, 50%, 50%)` with unequal vertical radii (or `androidx.graphics.shapes` morph).
- Charts are custom `Canvas` composables (no Swift Charts); each sets `semantics { contentDescription = takeaway +
  band + today }` and exposes scrub values as a custom accessibility action.
- Bundle Bricolage Grotesque and Figtree in `composeResources/font`; no SF fonts or SF Symbols; the icon set in the
  mocks is our own simple geometric 24 pt stroke set (2 pt stroke, round caps).
- Spike before building: Dynamic Type mapping, Reduce Motion, Increase Contrast (research-apple §5).

## 11. Open questions for the design review

1. Native SwiftUI tab shell (real glass) vs Compose-drawn solid tab bar: architect's call (ADR 0012 "thin shell").
2. Should Lichaam be a sixth sidebar item on iPad only (as mocked under "Meer"), or also a tab instead of Dagboek?
3. Dark mode as default on iPhone (sports apps lean dark) or follow system (mock assumes system).
4. The contribution bar needs the per-factor sub-scores and weights from `/api/dashboard` (ADR 0004 already returns
   them); confirm the web uses the same component so both platforms explain the score identically.
