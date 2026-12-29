# Concept "Clarity": GarminCoach v2 for iPhone and iPad

- Status: **proposal** (design team v2, 2026-11-22). One of several concepts; the architect or user picks. Nothing in
  code changes because of this file.
- Inputs: `research-apple.md`, `research-garmin-fitbit.md`, `research-whoop-oura-charts.md` (this folder), ADR 0012
  (Compose Multiplatform client), REST contracts in ADR 0004 / 0007 / 0008 / 0009 / 0010 / 0011, glossary
  `docs/design/glossary-nl.md`.
- Mockups: `mock-clarity/{today,day,workout,what-works}.html` (shared `clarity.css` + `clarity.js`), screenshots in
  `mock-clarity/shots/` at 393 x 852 (iPhone) and 1180 x 820 (iPad landscape), light and dark. All numbers are invented.

## 1. The idea in one line

**One answer per screen, in a sentence, before any number. Every number is compared with *your* normal, and every
chart says in words what it shows.** Calm, neutral, native-feeling; colour appears only where it means something.

What the user sees first on each screen:

| Screen | The one answer (first read) |
|---|---|
| Today | "Beweeg vandaag, maar hou het rustig." + up to 3 reasons |
| Day details | Readiness 70 "Matig" + one sentence why, then the five parts that add up to 70 |
| Workout detail | "Een zware intervaltraining. Je lichaam heeft er langer van nodig dan meestal." |
| What works | "Na yoga is je HRV de ochtend erna hoger. Na alcohol lager." |
| Journal | "Wat deed je gisteren?" one tap per item |
| Body | "3 plekken. Ergste: linkerkuit, matig, 4 dagen" |

## 2. Principles

1. **Sentence first, number second, chart third.** A screen, a chart and a card each open with a plain-language
   takeaway (Apple chart guidance; Kim et al. CHI 2021: a caption only helps when it names what the chart makes stand
   out). The number follows, big and bold. The chart proves the sentence.
2. **Your normal is the yardstick.** Every metric is shown against a quiet "je normaal" band (28 days; ADR 0011 ranges).
   Never against population norms, never as a grade ("uitstekend", "slecht"). Words are neutral: "lager dan normaal",
   "binnen je normaal", "hoger dan normaal" (Apple's 2026 Sleep Score rename and the Garmin/WHOOP backlash both point here).
3. **Always the why.** No score without its parts. Readiness is shown as five rows that add up to the score, with the
   points each part gives (ADR 0004 `contribution`). Effects show N, "x van y" and a size word (ADR 0008).
4. **Colour only for meaning.** Neutral greys and black/white carry the layout. Each metric owns one colour + one shape
   (section 4.3), the same in every chart. Direction is a glyph + a word, never red/green. One action colour (tint)
   for links and the single primary button.
5. **Fixed, calm order.** The same blocks in the same place every day (research: Garmin and Google Health users hated
   re-ordered and buried numbers). Nothing reorders itself. Long-term customisation (hide/reorder tiles) is a later,
   explicit setting.
6. **Honest about data.** "Nog niet genoeg gegevens" collapses to one progress line ("3 andere verbanden hebben meer
   gegevens nodig. Dichtstbij: koude douche, 4 van 5"). "Een verband, geen bewijs" is said once per screen.
7. **Native, not branded.** Neutral grouped greys, large bold titles, a translucent-but-solid bar only at screen edges,
   44 pt targets. No glass in content, no rings, no gauges, no gradients.
8. **The user's hard rule.** It must not look like Claude/Anthropic or generic AI UI: **no cream/beige paper, no serif
   headings, no orange/terracotta accent, no purple-blue gradients, no emoji, no shadowed rounded-card soup, no default
   shadcn look.** Clarity uses cool neutral grey / true black, one sans family, a blue tint used sparingly, flat
   grouped panels without shadows, and lists inside panels instead of a grid of cards.

## 3. Navigation

### iPhone (compact width): tab bar

Five one-word tabs, fixed order, always visible, never disabled (HIG: <= 5, no "More"):

**Vandaag · Dagen · Trainingen · Wat werkt · Dagboek** (EN: Today · Days · Workouts · What works · Journal)

- Settings ("Instellingen") moves out of the tab bar to a 44 pt round button top-right on the root screens (Apple
  pattern: Settings is not a destination you visit daily). It holds language, server, sync and the link to the web
  page for the Garmin key (ADR 0012 section 3: the key is never entered in the app).
- **Dagboek** becomes a tab: it holds the journal (13 items, today / yesterday) *and* the body log ("Lichaam": the
  70-part map and follow-ups), because both are "things you log". Today keeps a compact body row and one journal
  moment inside the check-in; both link here.
- Tab bar: system material, close to opaque (`--bar`, 84-86 % surface + blur) with a hairline, because iOS 26.1/27 move
  toward legibility. Icons are our own 1.7 px line drawings (no SF Symbols: licence unclear outside Apple frameworks,
  `research-apple.md` 13). Active = ink + bold label; inactive = `--ink-3` (contrast 4.73:1 on bg).
- Sub-screens (workout detail, a single day, body editor) push onto the tab's stack with "‹ <parent>" top-left and the
  iOS back swipe.

### iPad (regular width): sidebar + split view

- **Sidebar** (248 pt) with the same five items in the same order, the sync time and Settings pinned at the bottom
  (`today-1180-*.png`, `what-works-1180-*.png`). The iPadOS 26 tab-bar-to-sidebar pattern: the same destinations,
  only re-laid out.
- **Split view** for list-plus-detail places: Dagen (day list | day detail) and Trainingen (workout list | workout
  detail). On these screens the sidebar collapses to a 76 pt **icon rail** so list (300 pt) and detail both have room
  (`day-1180-*.png`, `workout-1180-*.png`). Non-destructive: same items, same order, labels as tooltips/accessibility
  names.
- Single screens (Vandaag, Wat werkt) use two columns: left = the answer and its evidence, right = what you do
  (check-in) or the second group.
- Resizing (iPadOS 26 free windows) is a width change only: < 700 pt behaves as iPhone (tab bar), >= 700 pt as iPad.
  Content never reorders, it only reflows from two columns to one.

## 4. Tokens

### 4.1 Colour: light and dark (contrast computed, WCAG 2.x relative luminance)

| Token | Light | Dark | Role |
|---|---|---|---|
| `bg` | `#F2F2F5` | `#000000` | grouped background (cool grey, never cream) |
| `surface` | `#FFFFFF` | `#16171A` | grouped panel |
| `fill` | `#E9EAEE` | `#24262B` | control track, segmented, chip, bar track |
| `band` | `#E6E9F0` | `#252A33` | "je normaal" fill: graphic only, never text, never a verdict |
| `line` | `#D5D8DE` | `#30333A` | hairline separators (decorative) |
| `ink` | `#101216` | `#F3F4F6` | text, today's dot, the score |
| `ink-2` | `#474D58` | `#B3B8C1` | secondary text, daily line edges |
| `ink-3` | `#666C77` | `#8E949E` | captions, units, band edges, inactive tabs |
| `tint` | `#0A58CA` | `#5C9DFF` | links + ONE primary button per panel |
| `on-tint` | `#FFFFFF` | `#000000` | label on the primary button |
| `sleep` | `#5A43D0` | `#A497FF` | metric: Slaap (square) |
| `hrv` | `#00796A` | `#3CCBAE` | metric: HRV (diamond) |
| `rhr` | `#C42651` | `#FF6F8E` | metric: rusthartslag + workout heart rate (circle) |
| `bb` | `#8A6300` | `#E5B23A` | metric: Body Battery (triangle) |
| `load` | = `ink-2` | = `ink-2` | metric: belasting (bar); neutral on purpose, it is a modifier |

Computed contrast (text needs >= 4.5:1, graphics >= 3:1):

| Pair | Light | Dark | Use |
|---|---|---|---|
| ink on bg / surface | 16.78 / 18.75 | 19.08 / 16.29 | text |
| ink-2 on bg / surface | 7.61 / 8.50 | 10.54 / 9.00 | text |
| ink-3 on bg / surface | **4.73 / 5.28** | 6.88 / 5.87 | captions (smallest text pair, passes) |
| ink-3 on band | 4.35 | 4.72 | band edges and labels next to the band are graphics (>= 3) |
| ink (today dot) on band | 15.43 | 13.09 | the one mark that must be seen |
| tint on bg / surface | 5.76 / 6.44 | 7.72 / 6.59 | links |
| on-tint on tint | 6.44 | 7.72 | primary button label |
| sleep on surface / band | 6.67 / 5.49 | 7.21 / 5.80 | metric text + lines |
| hrv on surface / band | 5.33 / 4.38 | 8.83 / 7.10 | metric text + lines |
| rhr on surface / band / fill | 5.61 / 4.62 / 4.67 | 6.76 / 5.43 / 5.71 | metric text, HR line, zone bars |
| bb on surface / band | 5.43 / 4.47 | 9.18 / 7.38 | metric text + lines |
| ink on fill (selected segment text) | 15.59 | 13.76 | controls |
| band on surface | 1.22 | 1.24 | deliberately quiet: the band is context, its EDGES (ink-3) carry it |

Every metric colour passes as text on `surface` and as a graphic on `band`, so a metric label may be set in its
colour and its line stays visible inside the band. Increased-contrast variants (HIG): `ink-3` -> `ink-2`, `band` edges
2 px, `line` -> `ink-3`; to be defined in the build with the same computation (`dataviz` validator or the script in
the design review).

Rules: colour never carries meaning alone (the shape of the metric mark and the direction glyph + word do);
one colour never has two meanings (metric colours are not used for status; status has no colour); the tint appears
on one action per panel.

### 4.2 Type (one family, Dynamic Type)

Family: **Inter** (SIL OFL, bundled in the app; `tnum` for all numbers, `cv11` single-storey a off). It is the
closest open-licence match to the iOS system face; the distinct look comes from weight and layout, not the font.
Fallback in the web/mocks: `-apple-system, system-ui`. No serif anywhere. No light weights; minimum 12 pt (captions),
body 17 pt.

| Role | Size / line | Weight | iOS text style it scales with |
|---|---|---|---|
| Large title (screen) | 34 / 41 | 700, -2 % | `.largeTitle` |
| The answer (Today's call, What works lead) | 32 / 38 (iPad 40 / 46) | 750, -2.5 % | `.title1` x 1.14 |
| Score number | 64 / 64 | 750, -4 % | `.largeTitle` x 1.9, capped at 96 |
| Metric value | 28 / 34 | 700 | `.title1` |
| Section title | 22 / 28 | 700 | `.title2` |
| Takeaway (chart / card headline) | 20 / 26 | 700 | `.title3` |
| Body, row title | 17 / 23 | 400 / 600 | `.body` / `.headline` |
| Secondary, units | 15 / 20 | 400-600 | `.subheadline` |
| Caption, chart key | 13 / 18 | 400 | `.footnote` |
| Axis labels | 12 / 14 | 400-600 | `.caption1` |

Dynamic Type: all sizes are `sp` relative to the user's content size. At accessibility sizes (AX1+) rows stack
(label over value over word; chart below text), tables become one card per row, and nothing truncates: text wraps.
Compose Multiplatform's mapping of iOS content size is undocumented (`research-apple.md` 12): **spike required** in the
build (read `UIApplication.preferredContentSizeCategory` and scale our `sp` if Compose does not).

### 4.3 Metric identity (colour + shape, same everywhere)

| Metric | Mark | Colour |
|---|---|---|
| Slaap | square | `sleep` |
| HRV | diamond | `hrv` |
| Rusthartslag / hartslag | circle | `rhr` |
| Body Battery | triangle | `bb` |
| Belasting | short bar | `ink-2` |

The mark sits before every label, reason and chart title of that metric, so the reader learns it once.

Direction glyphs (shape + word, never colour): ▼ "lager dan normaal", ▲ "hoger dan normaal", ≡ "binnen je normaal".
Direction is not a verdict (ADR 0011 U6): "hoger" HRV is not called "beter".

### 4.4 Spacing, shape, elevation

- Spacing scale (pt): 4, 8, 12, 16, 20, 24, 32, 44. Screen gutter 16 (iPhone), 32 (iPad). Sections 32 apart, panel
  padding 16, row height >= 52 (target >= 44).
- Shapes: panel radius 16, control radius 12 (buttons), segmented 10/8, chip 8, metric marks 2. Radii are concentric
  (inner = outer - padding).
- Elevation: **none**. Panels are flat on the grouped background; separation = background contrast + hairlines. No
  shadows, no glass in content. The only material is the tab bar / sidebar edge.
- Grouping: a panel holds a **list** (rows with hairlines), not a grid of independent cards. A screen has at most
  4 panels in its first screenful.

### 4.5 Motion

- 200-250 ms ease-out for push/pop (system), 150 ms for segmented and disclosure changes, chart range change
  cross-fades marks only (axes and labels stay put so the eye keeps its place).
- No count-up numbers, no animated rings, no parallax. Pull-to-refresh uses the system control; a fresh sync updates
  values in place with no flash.
- Reduce Motion: all transitions become cross-fades or instant. Reduce Transparency: bars become solid `bg`. (Both
  need the Compose spike above.)

## 5. Chart grammar ("explainable graphs")

Every chart in the app follows the same seven rules. The mock `day.html` (HRV, 28 nights) and `workout.html` (heart
rate) show them.

1. **Takeaway first.** A one-sentence headline above the chart that names what the chart makes stand out: "Je HRV
   zakt al 3 nachten en ligt nu onder je normaal." The chart is evidence, not the message. Generated from data by
   fixed templates (no free AI text).
2. **Your-normal band.** A quiet `band` fill between dashed `ink-3` edges = your 28-day normal (ADR 0011 range).
   The band edges are labelled with their numbers on the right axis (63, 49) and once in words at the top-left
   ("je normaal 49-63"). No other grid lines.
3. **Labelled today.** Today is an `ink` dot with a 3 pt knockout ring and a direct label ("vandaag 44"). Today is
   the only black mark in the chart.
4. **Two weights, one colour.** Each night: a thin `ink-3` line. The 7-day mean: a thick line in the metric colour.
   Named in a short key directly under the chart, in words, with the mean's current value ("7-daggemiddelde: 53").
   No legend box, never more than three key items.
5. **Annotate the notable point.** At most one extra label on an event that explains a shape ("62, na yoga",
   "max 185", "rustpauze").
6. **Fixed views, honest axes.** Range picker 7 d / 4 w / 3 m / 1 j (segmented). Bars and counts start at zero;
   heart rate, HRV and sleep score do not (their band is the reference). Never two y-axes: stack small charts instead.
7. **Same grammar small and large.** The Today mini chart (7 nights, 128 x 44 pt) uses the same band, metric-colour
   line and today dot, without labels; tapping opens the full chart. Nothing important is only visible on touch;
   scrubbing (drag to read a night) is an extra, with a VoiceOver summary sentence and an audio graph later.

Chart types and where they live:

| Chart | Where | Encoding |
|---|---|---|
| Band line | Day details, metric pages | rules 1-7 |
| Mini band line | Today "Je ochtend" rows | rule 7 |
| Band row (contributor) | Day details readiness | scale = band +/- 0.75 band width each side (as web Level 8), today dot, a points bar "18,6 van 30 punten" |
| Heart-rate trace | Workout detail | `rhr` line over alternating zone strips labelled Z1-Z5 on the right; dashed average with label; max labelled |
| Zone bars | Workout detail | horizontal bars, zero-based, minutes as text at the end |
| Effect strip | What works | each session = an open circle at its next-morning difference; 0 = your usual (vertical `ink-3` line); band = your normal day-to-day margin; filled diamond in the metric colour = mean, labelled "gem. +5,1" |
| Morning-after table | Workout detail | metric rows x morning columns, value + direction glyph + word |

Accessibility: every chart has an accessibility label made of the takeaway + "Je normaal: 49 tot 63. Vandaag 44."
The visual marks are hidden from VoiceOver.

## 6. Screen structures

Content per screen follows the REST contracts; nothing is invented that the API cannot give.

### 6.1 Vandaag (Today) — mock `today.html`

1. Top: date + Settings button; large title "Vandaag".
2. **The answer**: chip with `callShort` ("Rustige dag") + "Gereedheid 70 · Matig"; the call sentence (32 pt);
   up to 3 reasons, each with its metric mark, the number in ink and the comparison in `ink-2`; link
   "Waarom: gereedheid en afgelopen nacht ›" to Day details.
3. **Je ochtend**: one panel with 4 fixed rows (Slaapscore, HRV, Rusthartslag, Body Battery bij opstaan): label with
   mark, big value + unit, direction word, 7-night mini chart with band. Each row opens that metric. One footnote
   explains band and dot. (Garmin's 2026 "Essentials" and Oura/WHOOP converge on exactly these four, big and fixed.)
4. **Hoe voel je je?** (check-in, ADR 0008/0009/0010): energy (5-step segmented), one row per open spot (Beter /
   Hetzelfde / Slechter / Weg), one journal moment (yes/no); ONE primary button whose label says what it saves
   ("Check-in opslaan (3 antwoorden)").
5. **Laatste training**: one row: name, "Vrijdag 19:30 · 1 u 32 m · gem. 148 bpm", and its one-line takeaway about
   recovery. Opens the workout.
6. **Lichaam**: small figure with dots (severity = ink density + size, not colour), "3 plekken gemarkeerd",
   "Ergste: linkerkuit, matig, 4 dagen". Opens Dagboek > Lichaam.

iPad: left column 1-3, right column 4-6. Fits one screen at 1180 x 820 except the last row.

### 6.2 Dagen / Day details — mock `day.html`

1. Date title with previous/next day buttons (44 pt); iPad: day list on the left (date, score, one-word reason).
2. **Readiness panel**: score 64 pt + band word ("Matig") + "van 100"; a three-segment band scale (Rustig aan 0-49 /
   Matig 50-74 / Gereed 75-100) with the current one in ink; one sentence why.
3. **Hoe de 70 ontstaat**: five band rows (Slaap, HRV, Rusthartslag, Body Battery, Belasting) each with value, scale
   with band + today dot, direction word, and points ("18,6 van 30 punten"); a sum row "Samen 70 van 100". Explainer
   "Wat is gereedheid?" (max three sentences, opens in place).
4. **One explained chart**: the metric that moved most (here HRV, 28 nights) with takeaway, range picker, band line,
   key, and one context sentence.
5. **Verder vandaag**: rows to Slaap, Stress, Stappen, Trends in woorden (ADR 0011 trends).
6. Missing factor: the row shows "Nog geen gegevens" or "Je normaal wordt nog bepaald (12 van 28 dagen)", no scale.

### 6.3 Trainingen / Workout detail — mock `workout.html`

1. "‹ Trainingen", date and time, name as large title, **one takeaway sentence** (intensity + how recovery went).
2. Stats panel: Duur, Gem. hartslag, Max. hartslag, Trainingseffect (2 x 2 on iPhone, 1 x 4 on iPad). Route map (for
   outdoor sessions) goes here as a flat panel with the zone-coloured trace; not in the mock (basketball).
3. **Heart rate** panel: takeaway ("9 korte pieken boven 170, met één rustpauze halverwege."), trace over zone strips,
   average and max labelled; "Tijd per zone" bars with minutes.
4. **De ochtenden erna** (ADR 0007): takeaway ("Twee ochtenden later is je HRV nog niet terug."), the personal base
   rate ("meestal na één ochtend terug, 7 van 9 keer"), table HRV / Rust-HS / Body Battery / Slaap x morning 1 / 2.
5. **Vergeleken met eerder**: one sentence ("de zwaarste van je laatste vijf"), compact table (date, duur, gem. HS,
   Z4-5 minutes, HRV erna), this session bold, "Alle 9".

### 6.4 Wat werkt (What works) — mock `what-works.html`

1. Large title + one line of what this is; **the lead**: the clearest finding(s) in one sentence.
2. Group **Trainingen** and group **Dagboek** (ADR 0008 / 0010). Each CLEAR finding is one effect card: who → metric
   ("Yoga → HRV de ochtend erna"), the effect as a headline ("5,1 ms hoger dan normaal"), the effect strip, then facts:
   size word with a two-step size glyph ("duidelijk" / "klein"), N ("11 sessies"), consistency ("9 van 11 hoger").
3. SMALL findings are one row each (no strip): "Hardlopen 's avonds vs. 's ochtends · Slaapscore 4 lager · klein".
4. One progress line for everything below the minimum ("3 andere verbanden hebben meer gegevens nodig ...").
5. "Zo lees je een kaart" (circle / diamond / band in words) + the guardrail "Een verband, geen bewijs. Vergeleken met
   ochtenden zonder. We tonen een verband pas vanaf 5 keer." Shown open the first time, collapsible after.

iPad: Trainingen left, Dagboek + how-to-read right.

### 6.5 Dagboek (Journal + Body) — no mock yet

1. Segmented **Vandaag / Gisteren** at the top (ADR 0010: only these two days are editable).
2. Three groups as inset lists (Herstelzorg, Leefstijl, Stress en stemming), 13 items; each row is one tap (toggle,
   44 pt, checkmark + "gelogd" text, not colour). Items with body parts (massage, fysio, foam rollen) open a sheet with
   the body map to pick parts. Saves on tap (no Save button), with a quiet "Opgeslagen" line.
3. Below: **Lichaam**: the compact figure (front/back toggle), the marked spots list (cap 5 + "Toon alle 11"), each
   spot with severity word and days; "Plek toevoegen" opens the 70-part map full screen (zoomable; parts are 44 pt
   targets at 2x zoom; a searchable list as the accessible alternative).
4. Follow-ups due ("Hoe is je linkerkuit vandaag?") appear here and in Today's check-in, never as notifications.
5. iPad: journal left, body right.

### 6.6 Body editor (from Dagboek or Today)

Full-screen figure, front/back segmented, tap a part -> a bottom sheet with Soort (pijn / spierpijn / stijf),
Ernst (Licht / Matig / Ernstig) as segmented controls and one "Opslaan". Severity is drawn with ink density + dot size,
so it never competes with metric colours.

### 6.7 Instellingen

Inset grouped list: Taal (Nederlands / English), Server (address + connection state), Synchronisatie (last sync,
"Nu synchroniseren"), Garmin-sleutel (state only + "Open op de webpagina" link; ADR 0002/0012), Over.

## 7. What we took from the research, and what we refused

Taken: sentence above every chart and personal band (Apple, Oura, CHI 2021); four fixed big morning numbers
(Garmin Essentials 2026, Oura, WHOOP); readiness as named contributors that add up (Apple Sleep Score split, WHOOP Age,
Oura); minimum sample + "a link, not proof" (WHOOP Behavior Insights); next-morning recap per workout (Strava, WHOOP);
tab bar -> sidebar, 5 tabs, settings as a corner button (HIG iOS/iPadOS 26); one colour per metric, shape as second
signal (Apple charts).

Refused: glass in content; rings and gauges (Apple / WHOOP signatures and not goals here); grade words; swipe carousels
and "see all" pages (Garmin 5.0 backlash); chat bubbles, floating "ask" buttons and long AI paragraphs (Google Health
backlash); Material 3 Expressive shapes; Garmin's own metric names for our score (ours is "Gereedheid", not Training
Readiness); any brand's colours, icons or logos; and everything on the user's ban list (section 2.8).

## 8. Build notes for Compose Multiplatform (ADR 0012)

- Tokens as one `ClarityTheme` (colors light/dark/increased-contrast, type, spacing, shapes) in `ui`; no Material
  defaults leak (override every `MaterialTheme` slot or skip Material).
- Charts are our own `Canvas` composables (band line, band row, HR trace, effect strip): labels are `Text` composables
  positioned in layout, never drawn into a scaled canvas, so Dynamic Type works.
- Tab bar / sidebar: drawn in Compose with the near-opaque bar. A native SwiftUI shell for real Liquid Glass is the
  architect's call (`research-apple.md` 11); this concept does not need glass.
- Spikes before building screens: Dynamic Type scaling, Reduce Motion / Transparency, VoiceOver order with the
  chart accessibility sentence.

## 9. Open points

- Whether Dagboek replaces the web's tab set (web: Today · Days · Workouts · What works · Settings) needs the
  architect/user: the web could follow later for one model across platforms.
- Hide/reorder of the four morning rows: later setting, not in v1.
- Widgets (Lock Screen: the call + readiness) need a Swift extension: later level.
- Increased-contrast palette values to compute in the build.
