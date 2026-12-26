# Week and coach: screens (ADR 0021, design v4; binding for web AND app)

- Status: **binding** from 2026-11-29 (designer sign-off before Phase B). Why each rule exists: `decisions.md` D33–D48; web review amendments D49 (marked "Amended 2026-11-29"); round-2 web + first app review D50 (marked "Amended 2026-11-29, round 2"); round-2 app re-check D51 (marked "Amended 2026-11-29, round 3"); calendars from the phone (ADR 0023) D67–D70 in §11.3.
  Words: ADR 0021 §10 as amended by the designer's hand-back (keys below in `code`; clients copy them verbatim and
  run their parity test). Glossary: `../glossary-nl.md` "Week en coach".
- Data: ADR 0021 §9 only. Where a screen needs something the contract does not give, it says so under **Gap** and
  the screen has a defined fallback; nothing here invents a field.
- Mock used to decide (synthetic, scratch only, not in the repo): Week at 393, 1440 and 3440, light and dark, draft
  bar, docked chat. No overflow at any width. Implementers shoot the real build (360/1440/3440 web, 393/1180 app).
- Tokens, type and affordance rules are system.md §2–§4. **No new colour**: every surface below uses the ink ramp,
  `surface`/`surface2`/`bg`, `hair`, and `band-bg`/`edge-bg` for the one chart drawn on `bg`. No metric hue appears
  on Week, the chat, the proposal card, Koppelingen or Coach. Weight has no hue (D46).

Contents: 1 Navigation · 2 Week · 3 Day strip · 4 Workout row · 5 Draft states · 6 Proposal card · 7 Vandaag entries ·
8 Coach chat · 9 Opt-in · 10 Settings › Coach · 11 Settings › Koppelingen (11.3 Agenda's op deze iPhone) · 12 Weight row · 13 Spoken order ·
14 Shots the implementers deliver · 15 Aan de slag (first-time setup).

## 1. Navigation (D33, D34)

```
iPhone / web < 700        [ ⛰ Vandaag | ▦ Week | ⟋ Verloop | ∿ Trainingen | ▤ Dagboek ]
iPad sidebar / web ≥ 700   Vandaag · Week · Verloop · Trainingen · Dagboek … ⚙ Instellingen
```
- Five tabs, so the iPhone `TabView` never shows "Meer". **Wat werkt leaves the tab bar** and becomes a pushed page
  (web `/insights` unchanged; nav highlight = Vandaag). Its doors: Vandaag's door list "Wat werkt ›" (exists), the
  Bij jou gezien card (exists), and a new door at the end of Verloop.
- Week icon: SF Symbol `calendar` (web: the same outline drawn in `ui/Icons.tsx`, filled when current, as the
  others). Keyboard (iPad, D19): ⌘1 Vandaag · ⌘2 Week · ⌘3 Verloop · ⌘4 Trainingen · ⌘5 Dagboek.
- Routes. Web: `/week` (`?week=2026-W49` written by the week switch so a reload keeps it), `/coach`,
  `/settings/koppelingen`, `/settings/coach`. Nav `also`: Week ← `/coach`; Vandaag ← `/insights`. App: tab `week`;
  pushed `coach` (in whichever tab's stack it was opened from); inside the settings sheet's stack: `links`, `coach`,
  `coach-edit`, `coach-fixed`.
- **Coach chat is never a tab and never a sheet.** It is a pushed screen; at a Week content width ≥ 1560 it is docked
  beside the plan instead (§2.3).

## 2. Week (tab root)

### 2.1 Phone (iPhone 393; web < 860 content width)

```
                                                       (⚙)     <- tab-root settings circle (phone only), as Vandaag
Je plan voor 30 nov – 6 dec                        Coach ›     <- eyebrow: sub 15 560 ink2 | link 600 ink + › ink3, 44 hit
Twee keer kracht, basketbal op dinsdag,                        <- h1 lede 28/32, 760 wdth 86 (focus sentence)
vrijdag rustig.                                                   + tail 440 when there is one (draft, fallback)
[ Deze week | Volgende week ]                                  <- small segmented 32 pt, left (D24 form), selects ?week
┄ Je voorstel voor volgende week staat klaar            ›      <- only on "Deze week" while next week has a DRAFT
Eerder deze week                                               <- section label; only from Tuesday on
  Ma 30 nov   Kracht bovenlichaam           ✓ gedaan  ›        <- one 44 pt row per past day; tap = expand that day
06        12        18        22                               <- axis caption once, 12 ink3, above the first strip
Vandaag · di 1 dec                         ▁▃ Rustige dag      <- day head: 640 (today 720) | today: call stair + callShort
▕░░░░░░▓▓▓▓▓▓▓▓▓▓▓▓░░░░░░░░██░▏                                 <- day strip (§3); dashed ink "now" tick on today
19:30  Basketbal                                         ⌃     <- workout row (§4), expanded on today
       ▁▃▅█ Zwaar · 90 min · vaste training
       Je vaste training. Je herstel was gisteren goed …        <- why
       [ Gepland | Gedaan | Overgeslagen ]                      <- status track (date ≤ today, accepted plan only)
┌ De coach stelt voor ─────────────────────────────┐            <- proposal card (§6) under its workout
│ 19:30 Basketbal · Gewoon · 60 min                │
│ in plaats van Zwaar · 90 min                     │
│ Je gaf vandaag aan weinig energie te hebben. …   │
│ ( Pas het plan aan )    Hou het plan             │
│ Bespreek het met de coach ›                      │
└──────────────────────────────────────────────────┘
       Avondeten · Pasta met spinazie · 2 porties              <- meal line(s), label 560 ink2 · name ink
──────────
Wo 2 dec
▕░▓▓▓▓▓░▓▓▓▓▓▓▓▓▓▓▓░░░▏
07:00  Kracht onderlichaam                               ⌄
       ▁▃▅ Gewoon · 45 min
       Rustiger gemaakt voor je herstel                        <- adjusted line, foot 13 ink3 (only with adjustedBy)
       Avondeten · Kip uit de oven
──────────
Vr 4 dec
▕░░░▓▓▓▓▓▓░░░░░░░░░░▏
       ▁ Rust                                                  <- plan day without a workout
… Za, Zo
━━━━━━━━━━ (1.5 pt ink)
Gewicht                                       ╲___○  mini     <- weight row (§12)
84,2 kg
Je gewicht daalt: 0,4 kg per week. Nog 4,5 kg tot 80 kg.
Wat de coach van je weet                                  ›    <- door list, flat on bg between hairlines (D23)
  4 trainingen per week · basketbal di 19:30
Koppelingen                                               ›
  2 agenda's · Mealie: 124 recepten
Maak een nieuw voorstel                                        <- ink 600 text button (accepted plan only)
[ ⛰ Vandaag | ▦ Week | … ]
```
- **Order:** eyebrow + Coach › → lede → week switch → next-week row → Eerder deze week → today → later days →
  weight → doors → re-plan verb. On a DRAFT the sticky action bar (§5.2) sits above the tab bar.
- **Eerder deze week** (phone only): each past day of the selected week is one row: short date (560 ink2) · its
  workout titles joined ", " (or "Rust") · its status in words (`status.inline.*`: "✓ gedaan", "overgeslagen",
  nothing for planned) · ›-free disclosure chevron ⌄. Tap expands the full day in place (`aria-expanded`). Hidden on
  Monday and on "Volgende week". Why: keeps today within the first screen; the week still reads in order.
  *Amended 2026-11-29 (web review, D49):* "Rust" only when a plan exists; without a plan (NONE, GENERATING, FAILED)
  the middle cell is `day.energy` or empty, never "Rust" (that would claim a plan). Titles at `sub` 15 so a row stays
  one line at 360; rows are square (no radius) with one `hair` rule below, like every list row.
  *Amended 2026-11-29, round 2 (D50):* "one line at 360" does not hold for long titles beside "✓ gedaan" ("Kracht
  bovenlichaam" wraps). A wrap is allowed; then date, titles and status share the **first baseline** (top-aligned
  cells), never centred against a two-line title.
- **Height budget** (393, default text, stub week: 1 workout most days, 2 on Sunday, dinner daily, one proposal):
  ≤ 2400 pt including weight and doors (mock: 2329). A regression past it is a design bug.
- **Scroll:** none programmatic. Today is high because the past collapses.

### 2.2 Wide ledger (web and iPad, Week content width ≥ 860; container query / `BoxWithConstraints`)

```
Je plan voor 30 nov – 6 dec                                                              Coach ›
Twee keer kracht, basketbal op dinsdag,           <- lede 36/40
vrijdag rustig.
[ Deze week | Volgende week ]
             06      09      12      15      18      21                          <- axis once, 12 ink3
Ma 30 nov  │ ▕░█░▓▓▓▓▓▓▓▓▓▓▓░░░░░░▏ │ 07:00  Kracht bovenlichaam                     ⌄
energie oké│                         │        ▁▃▅ Gewoon · 45 min · ✓ gedaan
           │                         │        Avondeten · Linzensoep
Di 1 dec   │ ▕░┊░▓▓▓▓▓▓▓▓▓▓▓░░░██░░▏ │ 19:30  Basketbal                               ⌃
Vandaag    │                         │        ▁▃▅█ Zwaar · 90 min · vaste training
▁▃ Rustige │                         │        why · [ Gepland | Gedaan | Overgeslagen ]
dag        │                         │        ┌ proposal card ┐
…  (7 rows, all expanded-able, no "Eerder deze week" group)
━━━━ Gewicht (cols 7 of 11) ━━━━━━━━━━━━━━━━━━━   Doors + Maak een nieuw voorstel (cols 4 of 11)
```
- Columns (one shared set, CSS subgrid / one Compose `Row` template): `day 128 | strip minmax(240, 400) | plan 1fr`,
  gap 28. The day cell is two lines: short date (640) over the annotation (today: "Vandaag" 720 + call stair and
  word on line 3; past: `day.energy`; all-day: `busy.allDay`). The plan cell holds workouts then meals, the phone
  order. Rows separated by `hair`; padding 12/12.
- Why one row per day and not 7 columns: the strips stack with a shared time axis, so "work 9–17:30 Monday to
  Thursday" and "every workout sits in a gap" read down one column; seven narrow columns cannot hold a why or a meal
  name at 1240 and become a generic calendar grid of equal cards.
- Below 860: the phone layout (iPad portrait, split view, narrow windows). Page cap 1240 like every page.

### 2.3 Docked coach (Week content width ≥ 1560: web on ≥ 1800 px windows, iPad on external displays only)

```
┌ Week (as 2.2, max 1240) ───────────────────────────┐ ┆ Coach                         <- title 17 680
│ …                                                  │ ┆ Gisteren                      <- day separator 12 ink3
│                                                    │ ┆ coach text, flat on bg …
│                                                    │ ┆            ┌ your message ┐   <- surface, right
│                                                    │ ┆ ┌ proposal card ┐
│                                                    │ ┆ [ Vraag of vertel iets …  (Stuur) ]
└────────────────────────────────────────────────────┘ ┆
```
- Grid `minmax(0, 1240) | minmax(400, 560)`, gap 24, the chat column sticky at full viewport height with its own
  scroll and the composer at its foot, 1 pt `hair` left rule (no box). "Coach ›" in the eyebrow is hidden (the chat
  is on screen). The draft action bar spans the Week column only.
- It is the same chat (§8), same states. A proposal accepted in the chat updates the Week column (re-read the week
  response the accept returns) and vice versa.
- *Amended 2026-11-29 (web review, D49):* **one card per proposal on screen.** When the Week column shows the
  proposal's workout, the docked chat does not draw a second card under the coach message; it shows one line
  `chat.proposalInPlan` ("Dit voorstel staat hiernaast in je plan.", foot 13 ink2) instead. A proposal for a week the
  Week column does not show keeps its card in the chat. The **composer sits at the foot of the dock** (sticky bottom of
  the 100vh column, full column width); the transcript scrolls above it. The dock is its own landmark with its own
  heading, so its "Stuur" and the Week column's one ink button (e.g. "Neem dit plan") may share the viewport: D6
  counts per screen, and the dock is a second screen beside the first.

### 2.4 States (frontend/ui-states.md)

| State | What shows |
|---|---|
| Loading (> 250 ms) | eyebrow line, then static `band` blocks at final positions: lede 2 lines, segment 32, 7 day blocks (phone 96 each, wide 64 rows). No shimmer. |
| Error | eyebrow `week.title` "Je week" as h1, line `week.loadError` (`role="alert"`), web: "Probeer opnieuw" text button (the app has pull to refresh on Week). Nothing else invented. |
| Backend unreachable (502) | the app's shared unreachable state. |
| `view: NONE` | eyebrow `week.eyebrow.none` "Week 49 · 30 nov – 6 dec"; lede `week.none` / `week.noneNext`; tail `week.noneBody.coach` (coach on and available) or `week.noneBody.rules`; **"Maak een weekplan"** = the one ink capsule, under the lede. Days still render: strips (busy) + today's call + past energies, no plan cells. |
| No calendar linked (`integrations.calendar.feeds` empty) | strips and axis are not drawn (an empty strip is a row that cannot say anything); one line under the segment: `week.noCalendar` + "Koppelingen ›". *Amended 2026-11-29 (D49):* with **no plan and no calendar** (NONE, GENERATING, FAILED) the day list is not drawn at all: seven rows with only a date are rows that cannot say anything (shot `week-none-nocal`); the page is eyebrow, lede, verb, week switch, the no-calendar line, then weight and doors. |
| No meals (Mealie not configured) | no meal lines; the Koppelingen door preview says `week.noMealie`. |
| GENERATING | §5.3 |
| FAILED | §5.4 |
| DRAFT | §5.2 |
| ACCEPTED | as drawn in 2.1 |

`null` handling: `kcalPerServing` null → no kcal part (it is an optional annotation, not a cell); a day without a
check-in shows no energy; an em dash appears only in label/value pairs (weight latest, settings values).

## 3. Day strip (D36)

- One per day, same time domain for all seven days of the shown week: 06:00–22:00, widened to whole hours to include
  `profile.earliest`, `profile.latestEnd` and every workout of that week.
- Height 14, baseline 1 pt `edge-bg`. Busy interval = `band-bg` fill with a 1 pt `edge-bg` outline on top and sides
  (radius 2 on the top corners only, square on the baseline). Workout = `ink` fill, full height, same corners. Today:
  1.5 pt dashed `ink` vertical "now" tick, extending 4 pt above and below. `allDayBusy` = one `band-bg` block across
  the whole strip, and the day head says `busy.allDay` "Hele dag bezet".
- Never a title, never a label inside a block (there are none, and "Bezet" ×20 is noise). The axis caption is printed
  once (phone: above the first full day; wide: above the strip column), HTML text at 12 pt, hours from `Intl`.
  *Amended 2026-11-29 (D49):* the first hour label is left-aligned to its tick and the last right-aligned (centred end
  labels hang into the gutter at 360).
- *Amended 2026-11-29 (D49), phone only:* a day with a linked calendar but **no busy block and no workout** draws no
  strip (a bare baseline between two row rules reads as a third divider); its day head gets `busy.none` "Geen
  afspraken" in the annotation slot (sub 15 ink2, right). The wide ledger keeps the bare baseline: there the strips
  form one column and a gap would break the read down the column.
- Contrast: `edge-bg` on `bg` 4.49 / 5.68 (L/D) and on `band-bg` 3.84 / 3.81, so the block boundary meets 1.4.11;
  the `band-bg` fill itself is decorative. Ink blocks 15.7 / 17.1. Grayscale-safe: there is no hue.
- Spoken: the strip is `aria-hidden`; the day's group label carries `busy.spoken` per interval ("Bezet 09:00 tot
  17:30"), or `busy.allDay`, or `busy.none` ("Geen afspraken") when a calendar is linked.

## 4. Workout row (D37)

```
19:30  Basketbal                                    ⌄      <- line 1: time (num 640, 52 col) · title 600 ink · disclosure
       ▁▃▅█ Zwaar · 90 min · vaste training                <- line 2: stair + intensity word 600 ink · minutes · fixed · status
  (expanded)
       Je vaste training. Je herstel was gisteren goed …   <- why, sub 15 ink2 (FALLBACK: see §6.3 language rule)
       Rustiger gemaakt voor je herstel                    <- adjusted line, foot 13 ink3
       Je gewichten staan in Kracht ›                      <- STRENGTH only (G4), link 600
       Bekijk de training ›                                <- DONE with activityId only
       [ Gepland | Gedaan | Overgeslagen ]                 <- accepted plan, date ≤ today, activityId null
```
- **Line 1 + 2 is one button** (the disclosure; `aria-expanded`); the expanded block is its sibling, so the links and
  the track are never nested in a target. Today's workouts start expanded; others collapsed; a workout with an OPEN
  proposal starts expanded.
- **Intensity is always a word** (`intensity.*`: Rust / Rustig / Gewoon / Zwaar) preceded by the **existing stair
  glyph** at text size (cap height ≈ 11 pt, ink, filled to the level: REST 1 … HARD 4, `aria-hidden`). The stair is
  the call's own glyph (Intensity maps 1:1 to CallLevel, ADR §3.1), so "today allows ▁▃ Rustig, the plan says ▁▃▅
  Gewoon" is visible without colour. No colour, no pill.
- Line 2 template: `{intensity} · {n} min[ · vaste training][ · {status.inline}]`, separator " · " (space, U+00B7,
  space). `status.inline`: DONE "✓ gedaan", SKIPPED "overgeslagen", MOVED "verplaatst", PLANNED nothing.
- Title: the plan's `title`; if empty, `kind.*`. The kind word is not repeated when the title already names it.
- **Adjusted line** (only when `adjustedBy` is non-empty; one line, first match wins): G3 → `adjusted.spot`; G2 →
  `adjusted.week`; G1 or G5 → `adjusted.recovery`; G7 → `adjusted.calendar`. Other ids show nothing.
- **Status track** (radio group, 44 pt, max 360 wide; D1 form, D2 save-on-tap, D3 no deselect): shown for items of an
  ACCEPTED plan whose date ≤ today and `activityId` null. The current status is the selected segment (it is the
  real state, not a pre-picked answer). Tap = `PATCH {status}`; failure reverts with "Niet opgeslagen · Opnieuw"
  under the track (D3). MOVED items show the track with "Gepland" selected. Auto-DONE items (`activityId` set) show
  "✓ gedaan" and "Bekijk de training ›" (to `/workouts/{activityId}` / the app's workout page), no track.
- Meals: `meal.{slot} · {recipeName}[ · {n} porties][ · {kcal} kcal]`, label 560 ink2, rest ink 400; per-meal
  `mealieStatus: FAILED` adds " · niet in Mealie" (ink3). Not tappable (no Mealie deep link in the contract).
- Plan day without workouts (plan exists): "▁ Rust" (stair level 1 + `intensity.REST`, 600).
- *Amended 2026-11-29, round 2 (D50):* **no disclosure without content.** When the expanded block would be empty
  (FALLBACK plan: `why` hidden; DRAFT: no status track; not STRENGTH; no `activityId`), line 1 + 2 is plain text: no
  chevron, not a button, no empty gap above the meals. A chevron that opens nothing is a broken promise (shots
  `week-draft-fallback`, web and app: Basketbal "⌃" over an empty block).

## 5. Draft lifecycle (D38)

### 5.1 Eyebrow and lede per state

| `view` / `draft.status` | Eyebrow (left) | Lede head | Lede tail (440) |
|---|---|---|---|
| NONE | `week.eyebrow.none` | `week.none` / `week.noneNext` | `week.noneBody.*` |
| DRAFT · GENERATING | `week.eyebrow.none` | `week.generating` (coach on) / `week.generatingRules` | `week.generatingNote` |
| DRAFT · DRAFT · MODEL | `draft.banner` "Voorstel voor {range}" (`draft.bannerNew` when an accepted plan exists) | `focus` | — |
| DRAFT · DRAFT · FALLBACK | same | `fallback.focus` | `draft.fallback.off` / `.notConfigured` / `.failed` (D38) |
| DRAFT · FAILED | `week.eyebrow.none` | `week.failed` | — |
| ACCEPTED | `week.eyebrow.accepted` "Je plan voor {range}" | `focus` (FALLBACK: `fallback.focus`) | — |

`{range}`: `Intl` day-month range, as Verloop ("30 nov – 6 dec", "7 – 13 dec"). `{n}` week number: ISO week from
`week` ("2026-W49" → 49).

### 5.2 DRAFT: the action bar

```
… days (plan cells, no status tracks, no proposals) …
┌──────────────────────────────────────────────────────┐   <- sticky bottom bar, surface, 1 pt hair top,
│ Gooi weg                              ( Neem dit plan ) │      no shadow (ADR 0021 R19); above the tab bar
└──────────────────────────────────────────────────────┘
```
- "Neem dit plan" (`draft.accept`) = the screen's one ink capsule, trailing; "Gooi weg" (`draft.discard`) = ink 600
  text, leading, the bar's full width apart. Last in the DOM (review, then decide); content gets bottom padding so
  Sunday scrolls clear of the bar.
- Accept → the 200 week response replaces the page; eyebrow becomes "Je plan voor …"; polite live line
  `draft.accepted` "Je plan staat." under the lede for this visit; plan-level Mealie line appears if
  `mealieSync` is PENDING (`week.mealie.PENDING`) or FAILED (`week.mealie.FAILED` + "Koppelingen ›"). DONE says
  nothing. 409 `NOT_A_DRAFT` → re-read.
- Discard → confirm (D12): iOS native action sheet, web inline row in the bar (Annuleren first, then an outline
  "Gooi weg"). Title `draft.discardConfirm`; consequence `draft.discardNote.keep` (an accepted plan exists) or
  `draft.discardNote.none`. After 204: re-read.
- *Amended 2026-11-29, round 3 (D51):* **app: the bar's surface reaches the screen's bottom edge.** iOS 26's tab bar
  floats with a margin above the home indicator, so a bar laid out on the bottom safe-area edge leaves a ~15 pt band
  between it and the tab bar where the scrolling days (or, at the end, bare canvas) show through (simulator, iPhone 17,
  both schemes). Draw the bar's `surface` from its hair rule down to the screen edge, under the glass tab bar; only
  the bar's content (Gooi weg, Neem dit plan) stays above the tab bar. Content padding unchanged. The confirm is the
  native `confirmationDialog` as built; on iOS 26 it shows as a centred popover with no Annuleren (tap outside
  cancels), which is the system's own behaviour and accepted.

### 5.3 GENERATING

- After "Maak een weekplan" / "Maak een nieuw voorstel" (202) and whenever `draft.status=GENERATING`: lede
  `week.generating` with the 15 pt 8-spoke ink spinner before it (static glyph under Reduce Motion), tail
  `week.generatingNote` ("you can leave"). Days show strips only. Poll `GET /api/week` every 3 s while the screen is
  visible (contract); stop when it is not; resume on return. No progress bar, no fake percentage, no shimmer.
- 409 `DRAFT_EXISTS` → re-read (the other one is shown).

### 5.4 FAILED

- Lede `week.failed` "Het weekplan lukte niet."; one ink capsule "Probeer opnieuw" (glossary) = `POST /api/week/draft`.
  Strips stay.

### 5.5 Next week

- Week loads both weeks (two GETs) so the switch is instant. Default selection: "Deze week". On "Deze week", while next
  week's `draft.status` is DRAFT: the row `week.nextReady` › under the segment (dashed `hair` above, like D27 rows);
  tap = select "Volgende week".
- "Maak een nieuw voorstel" (accepted plan, below the doors): ink 600 text button; on an ACCEPTED current week it
  re-plans the rest of the week (G9 keeps the past out).

## 6. Proposal card (D39)

```
┌───────────────────────────────────────────────────┐   surface, radius 20, padding 16; the only box in its tier
│ De coach stelt voor                               │   title 17/23 680 (FALLBACK: proposal.titleFallback)
│ 19:30 Basketbal · Gewoon · 60 min                 │   the new item, 600 ink (template below)
│ in plaats van Zwaar · 90 min                      │   only the old values that changed, sub 15 ink2
│ Je gaf vandaag aan weinig energie te hebben. …    │   why, body ink2
│ ( Pas het plan aan )    Hou het plan              │   outline capsule (1.5 pt ink, ink 640) | ink 600 text
│ Bespreek het met de coach ›                       │   link 600, only when the coach is on and available
└───────────────────────────────────────────────────┘
```
- **New item** template: `[{day} ]{start} {name} · {intensity} · {n} min`, built from the old workout with the
  change applied; `{name}` = old title unless `kind` changed (then `kind.*`); `{day}` = `day.today` "Vandaag" /
  `day.tomorrow` "Morgen" / short date, **only** outside Week (Vandaag, chat). `rest: true` → the new line is
  `intensity.REST` "Rust" and the instead line is the whole old item.
- **Instead** line: `proposal.instead` "in plaats van {old}" with the old values of the changed fields in item order
  (start, name, intensity, minutes): "in plaats van 07:00", "in plaats van Zwaar · 90 min".
- **Verbs:** "Pas het plan aan" ("Doe maar" until 2026-12-24: it did not say what happens; owner, #223) is an
  **outline** capsule, never ink-filled: a proposal can appear in the same viewport as
  the screen's primary (Neem dit plan, Stuur, Nu ophalen) or as a second proposal, and D6 allows one ink button.
  "Hou het plan" = dismiss. ≥ 20 pt between them.
- **After a decision:** the card is replaced in place by one line for the rest of the visit (no height jump for the
  rows above): accept → `proposal.accepted` "Je plan is aangepast." (the week response re-renders the item, MOVED
  when time changed); keep → `proposal.kept`. 409 `PROPOSAL_CLOSED` → `proposal.closed`, then re-read.
- **Placement:** Week: directly under its workout (the workout is expanded). Vandaag: §7. Chat: under the coach message
  whose `proposalIds` name it, only while it is OPEN (closed ones leave no card; the coach's text stays). Never on a
  DRAFT view (proposals belong to the accepted plan).
- **Language rule (§6.3):** `source: FALLBACK` → the client shows `proposal.fallback.{trigger}` and ignores `why`;
  the title is `proposal.titleFallback` (a fallback is never shown as the coach's words, ADR §3.3). MODEL → `why` as
  sent, title `proposal.title`.
- **Gap:** the card needs the old workout. It is found in `days[].workouts` by `workoutId`; when the shown plan is a
  DRAFT for the same week (accepted plan not in `days`), or in the chat for a week not loaded, the card shows only
  the new line (without "in plaats van") and the why. See hand-back (proposal snapshot).
- Spoken: one group, label = title; reads new line, instead line, why, then the two buttons ("Pas het plan
  aan: {new item}", "Hou het plan"). Result lines are polite live regions.

## 7. Vandaag entries (D40)

```
… answers panel (unchanged; fold unchanged) …
Past          Yoga, een wandeling                          <- Fits list (exists)
Liever niet   Basketbal, zolang …
Gepland       19:30 Basketbal · Zwaar                  ›   <- NEW: today.planned row, navigating, › fixed column
┌ Even checken ───────────────┐                            <- unchanged
└─────────────────────────────┘
┌ De coach stelt voor ────────┐                            <- NEW: proposal card(s) for today/tomorrow, max 2,
└─────────────────────────────┘                               then "Nog 1 voorstel in je week ›"
Bij jou gezien …
Je weekvoorstel staat klaar · 7 – 13 dec               ›   <- NEW lead door (first in the door list) while a DRAFT waits
Kracht: 2 voorstellen ›  ·  Wat werkt ›  ·  Alle cijfers ›
```
- **Gepland row** (accepted plan of the current week only): value = today's workouts as `{start} {name} ·
  {intensity}` joined ", " (two workouts: `{start} {kind}` each, to stay on one line), plus `status.inline`; no
  workout → `today.plannedNone` "Geen training". Absent without an accepted plan. Tap → Week tab. Phone: in the Fits
  list under the answers; wide: in the hero's right column under Liever niet. 44 pt hit, pressed `surface`/`surface2`.
- **Proposal cards go under the check-in panel**, phone and wide (wide: columns 1–2 of row 3, under Even checken).
  Never above it: a T3 proposal is caused by the energy answer and lands seconds later; above the panel it would push
  the track the thumb is on (D5). After a check-in save Vandaag re-reads `GET /api/week` at +3 s and +15 s, then
  stops; it also reads on appear and on pull/↻.
- **Fold:** nothing is added above the answers, so D15/D27's measured fold holds; Wide Today box count: the check-in
  panel plus a proposal card while one is open (D25 amended in D39).
- *Amended 2026-11-29 (ADR 0022, D54):* the Fits list gets a fourth row **Eten** after Gepland (always present,
  navigating to the food page); spec in `food.md` §2. Still below the answers, so the fold is unchanged.

## 8. Coach chat (D41)

### 8.1 Layout (pushed; phone and wide; docked variant §2.3)

```
‹ Week                     Coach                              <- nav bar: back + title (chat.title)
Eerdere berichten                                             <- text button at the top while hasMore
Gisteren                                                      <- day separator 12 ink3, left (never centred)
Ik heb vrijdag rustig gehouden: je hebt donderdag             <- coach: body 17/24 ink, flat on bg, max 60ch, left
basketbal en je laatste weken waren zwaar.
                    ┌ Kan kracht van woensdag naar de avond? ┐  <- you: surface, radius 16, max 85 %, right
Woensdagavond ben je tot 20:00 bezet. Ik kan het naar
20:30 zetten. Zal ik dat voorstellen?
┌ De coach stelt voor  Wo 20:30 Kracht onderlichaam … ┐       <- proposal card while OPEN (§6)
⟳ De coach denkt na…                                          <- typing line, ink3 + 15 pt spinner (static: Reduce Motion)
┌────────────────────────────────────────────┐
│ Vraag of vertel iets aan je coach   ( Stuur ) │             <- composer: 1 pt edge outline, surface, grows 1–6 lines
└────────────────────────────────────────────┘
```
- Max transcript width 720 on wide (left-aligned with the page gutter). Scroll anchored to the newest message;
  opening lands at the bottom.
- **No** avatar, no sparkle or robot glyph, no "AI" label, no suggestion pills, no animated typing dots, no streaming
  typewriter, no bubble for the coach. The coach's words are set as text, yours sit in a quiet panel: who speaks is
  carried by position and form, and spoken as a prefix.
- Text rendering: paragraphs on blank lines and "- " lines as a list; nothing else (no headings, tables, links,
  markdown emphasis characters shown raw: strip `**`).
- **Composer:** placeholder `chat.placeholder`; "Stuur" (`chat.send`) = the chat's one ink capsule, shown only while
  the field has non-blank text (disabled = hidden; its width is reserved so the field does not jump). Web: Enter
  sends, Shift+Enter is a new line on a fine pointer; on touch Enter is a new line. iPad keyboard: ⌘Return sends.
  1–2000 characters; from 1800 a counter `chat.count` "{n} van 2000" (foot ink3) appears under the field.
- **Send:** your message appears at once; the typing line `chat.typing` replaces where the reply will be; the field
  stays editable but "Stuur" is hidden until the turn ends (one turn at a time). Request timeout 120 s.
- *Amended 2026-11-29 (web review, D49):* the composer is **one outlined box** (1 pt `edge`, radius 16, `surface`)
  holding the field and the reserved "Stuur" slot, so the hidden button leaves no hole beside a short field. On the
  pushed page it is sticky at the bottom of the viewport (phone: above the tab bar, `bg` behind it, 12 pt padding),
  max width = transcript width (720). Your message's "Jij:" prefix is visually hidden like the coach's (position and
  the panel say who speaks; the prefix is for screen readers). Never render an empty day heading.

### 8.2 States

| State | What shows |
|---|---|
| Loading (> 250 ms) | 3 static `band` blocks shaped as messages (left, right, left). |
| Load error | `chat.loadError` (`role="alert"`) + web "Probeer opnieuw". |
| 502 | shared unreachable state. |
| Empty, intake not done (`profile.intakeDone=false`) | left-aligned block at the top: `chat.intro.title` (title 17 680) + `chat.intro.body` (body ink2). Composer live. It is UI text, not a coach message. |
| Empty, intake done | `chat.empty` (body ink2), composer live. *2026-12-24 (#188):* with a part off, this sentence and `chat.intro.body` are the ADR 0033 §12.5 rows that name only what is on. |
| Coach off (`available`, not `enabled`) | history (if any) stays readable; the composer is replaced by `chat.off` (600 ink) + `chat.offBody` (ink2) + **"Coach aanzetten"** (`optin.title`, ink capsule) → the opt-in (§9). 409 `COACH_DISABLED` on send → this state. |
| Not configured (`available=false`) / 503 `COACH_UNAVAILABLE` | history readable; composer replaced by `chat.notConfigured`; ~~no button~~ *amended 2026-11-29 (ADR 0021 R16, D49):* plus the link **"Taalmodel koppelen ›"** (`chat.connect`, link 600) to Settings › Coach (web) / "Taalmodel koppelen ↗" to the web page (app, D44). Each user links their own model now, so the state has an action. |
| 429 `COACH_DAILY_LIMIT` | your message stays; ~~under it `chat.limit`;~~ the composer is replaced by `chat.limit` until the next local day. *Amended 2026-11-29 (D49):* the line appears **once**, in the composer's place (the shot showed it twice, under the message and below it). |
| 502 `COACH_FAILED` / timeout | under your message: `chat.failed` + "Opnieuw" (`chat.retry`, ink 600 text) which resends the same text. Error haptic (app). *Amended 2026-11-29 (D49):* the line sits **below** your panel, right-aligned to it, outside the panel (inside, it reads as part of what you wrote). |
| Tool limit | arrives as a coach reply; rendered as any reply (see hand-back: language). |

### 8.3 Spoken

- The transcript is a `log` (web `role="log"`, polite; Compose live region on the newest reply). Each message is one
  element prefixed "Jij:" / "Coach:" (`chat.you` / `chat.title`, visually hidden for the coach's prefix, the panel
  carries yours). Day separators are headings level 2. Focus stays in the field after send; the reply is announced
  once. The typing line is a polite status. "Eerdere berichten" keeps focus on the first newly loaded message.

## 9. Opt-in (D42)

```
iOS sheet (.medium, .large at AX sizes)                 Web: inline panel under the Coach row / in the chat
Annuleren        Coach aanzetten        Zet aan          Coach aanzetten                       <- title 17 680
De coach gebruikt Google Gemini. Om je week te plannen   De coach gebruikt … (optin.lead)
en je vragen te beantwoorden, krijgt hij een             Gaat mee   je herstel, hoe je je voelde, …
samenvatting van je gegevens.                            Nooit      je Garmin-gegevens zelf, …
Gaat mee   je herstel, hoe je je voelde, je trainingen,  Je kunt hem altijd uitzetten. …   (optin.off, ink2)
           je gewicht, plekken die je meldde, je vrije   Annuleren                    ( Zet aan )
           tijden (zonder agendatitels), je recepten
           en wat je de coach vertelt
Nooit      je Garmin-gegevens zelf, je naam of
           e-mailadres, sleutels, wachtwoorden en agendalinks
Je kunt hem altijd uitzetten. …
```
- The label/value pair is the Past / Liever niet form (labels 560 ink2, values ink), so "what goes / what never
  goes" reads as two answers, not as fine print. iOS: Annuleren top-leading, **Zet aan** top-trailing (ink 640, D21).
  Web: bottom row, Annuleren left, "Zet aan" right = the page's one ink capsule (it is not destructive).
- "Zet aan" = `PUT /api/coach/profile` with the saved profile and `enabled: true`; result line in the Coach group:
  "De coach staat aan." (polite). Failure: "Niet opgeslagen · Opnieuw".
- **Turning off** needs no confirmation (it only reduces what leaves the server): tap "Uit", saved, result line
  `coach.offDone`.
- `{provider}` is a display name. **Gap:** the contract has `provider` = adapter id ("openai-compatible"), which names
  nobody. Until a display name exists the client uses `provider.unknown` ("het taalmodel dat je beheerder heeft
  ingesteld"); never the adapter id. *Amended 2026-11-29:* R4 added `providerName`; R16 makes the model the user's
  own, so `provider.unknown` becomes "je taalmodel" / "your language model" (words proposal in the review hand-back).

## 10. Settings › Coach (D43, D45)

Entry: Instellingen gets one group **"Week en coach"** with two navigating rows (web: after Taal; app sheet: after
Gegevens):
```
Week en coach
  Coach                                   Aan  ›        <- value: coach.on / coach.off / coach.unavailable
  Koppelingen          2 agenda's · Mealie       ›      <- value: settings.linksValue
```
Web: `/settings/coach` (pushed page, back to Instellingen). App: pushed inside the settings sheet's stack.

```
‹ Instellingen            Coach
Coach            [ Uit | ✓Aan ]                          <- 2-segment track (as Taal); off→on opens the opt-in
De coach gebruikt Google Gemini.                         <- settings.coachNote.on / .off, foot ink2
Wat de coach van je weet                    Aanpassen    <- group head + ink 600 text verb (profile.edit)
  Doel                Fitter worden en 4 kilo kwijt
  Streefgewicht       80,0 kg vóór 1 mei                  <- "—" when empty; GARMIN goal: note below
  Trainingen per week 4
  Vaste trainingen    Di 19:30 · Basketbal · Zwaar · 90 min
                      Do 07:00 · Kracht · Gewoon · 45 min
  Tijden              06:30 – 21:30 · 30 min ruimte rond afspraken
  Maaltijden          Avondeten
  Liever niet eten    Champignons
  Verder nog          —
De coach vult dit in tijdens jullie eerste gesprek. Je kunt alles aanpassen.   (profile.intakeNote, until intake done)
```
- Read mode first (what the coach knows reads as a summary, D45). Not configured: the track is hidden (disabled =
  hidden), the row reads `coach.unavailable` and the note is `chat.notConfigured`; the profile stays editable (it
  drives the fallback plan: fixed sessions, times, meal slots).
- **Aanpassen** → the form. Web: the group becomes the form in place, bottom row Annuleren (left) | Opslaan (right,
  ink capsule). App: pushes "Wat de coach van je weet" with **Annuleren top-leading, Opslaan top-trailing** (D21).
  Fields and controls:

| Field (`profile.*`) | Control | Rule |
|---|---|---|
| Wat je wilt bereiken (D81 G12; was "Doel") | multi-line text | ≤ 500 |
| Streefgewicht · Wanneer | number (kg, one decimal, `Intl` input) · date | both optional; with `goalSource: GARMIN` the note `profile.weightGoalGarmin` under it |
| Trainingen per week | stepper 1–14 (web: number input with − / +) | optional |
| Vaste trainingen | list rows `{weekday} {start} · {kind} · {intensity} · {n} min` + "Verwijderen" per row (no confirm: the form's Annuleren is the undo); "Vaste training toevoegen" (web: inline sub-form; app: pushed page, Annuleren/Opslaan) with Dag (Ma–Zo picker), Begint om (time), Minuten (10–120), Soort (`kind.*` picker), Zwaarte (3-segment track Rustig / Gewoon / Zwaar), Naam (optional) | max 10 |
| Vroegst om · Uiterlijk klaar om | time · time | earliest < latest end |
| Ruimte rond afspraken | stepper in 15 min steps 0–120 | |
| Maaltijden in je plan | 4 checkbox rows with ✓ (Ontbijt, Lunch, Avondeten, Tussendoor) | none = no meals planned |
| Liever niet eten · Verder nog | multi-line text | ≤ 500 each |

- Validation is inline under the field (one line, ink, 560), checked before PUT; a 400 `INVALID_PROFILE` shows
  `profile.invalid` above the buttons. Save → back to read mode with "Opgeslagen." (polite). The coach toggle is never
  inside the form (it commits on its own; the PUT sends the saved profile, not the unsaved form).
- *Amended 2026-11-29 (D49):* checkboxes and every other native control use `accent-color: var(--ink)` (the browser's
  blue is a hue the system does not have); "Streefgewicht" shows its unit ("kg") after the field; the GARMIN goal note
  sits under the Streefgewicht field in the form and under its value in read mode (not at the end of the list); the
  fixed-session sub-form's commit is an **outline** capsule `profile.fixedAddShort` "Toevoegen" (it does not save the
  profile; "Opslaan" stays the page's one ink button). Loading = static `band` blocks at the final positions (track
  44, group head, 9 label/value rows), never a lone "Bezig…" line.
- *Amended 2026-11-29, round 3 (D51), app controls:*
  - **Times are 15-minute steppers** (Begint om, Vroegst om, Uiterlijk klaar om): "−  06:30  +", tabular value,
    the same stepper row as Trainingen per week. Accepted instead of a time picker: the values sit in a narrow day
    window, change rarely, and Compose Multiplatform has no native time picker in common code. The − / + buttons
    stop at the bounds (earliest < latest end still holds). Spoken: one merged label "Vroegst om, 06:30" with the adjustable trait (swipe up/down steps), not "−, −" / "+, +".
  - **Wanneer is not a text field.** A row "Wanneer" with the value as the app formats dates ("1 mei 2027") or "—";
    the row opens the native `UIDatePicker` (compact/inline, via UIKit interop in `iosMain`; the JVM snapshots keep a
    static row), and "Verwijderen" (existing word) clears it, since the date is optional. No ISO "yyyy-mm-dd" entry.
  - **Dag, Zwaarte and the Coach track use one single-choice style**: the small settings segmented control of Taal.
    Soort (9 options) wraps as chips because it cannot fit a track, but its selected chip uses the same selected
    treatment as the track (surface + ink border + 600), not an ink fill. No "✓ + ink fill" track anywhere in the
    app's forms (that was the old status-track look).
  - **The fixed-session page commits in the bar**: native back = cancel; `profile.fixedAddShort` "Toevoegen" is the
    bar's `.confirmationAction` (semibold), not an outline capsule in the page (the D49 outline capsule is web-only,
    where the sub-form is inline).
  - The form's bar title "Wat de coach van je weet" may truncate on iPhone ("Wat de coach v…"); accepted, the Annuleren /
    Opslaan pair is what matters. Do not shorten the word for the app only.

### 10.1 Taalmodel (ADR 0021 R16; added 2026-11-29, D49; app form since R32, D52)

Each user links their own model. The group sits between the Coach track and "Wat de coach van je weet": the track can
only be on when a model is linked, so the order reads cause → switch → what it knows.
```
Coach            [ Uit | ✓Aan ]                 <- hidden while no model is linked (disabled = hidden)
De coach gebruikt Google Gemini.
Taalmodel                                         <- group head, as the other settings group heads
  Model          Google Gemini · gemini-2.5-flash  <- label/value (cs-dl); providerName ?? provider.unknown · model
  Status         ■ werkt · gecontroleerd 10:30      <- StateSquare + words from lastCheck (□ + error word when !ok)
  Taalmodel koppelen / Koppeling wijzigen       ⌄  <- the Koppelingen "Token vervangen ⌄" row pattern
     form: Soort [ Google Gemini | Lokaal (Ollama) | Anders ]   <- 3-segment track; only fills the fields (R15.5)
           Adres      [https://generativelanguage.googleapis.com/v1beta/openai/]
           Model      [gemini-2.5-flash]
           Naam       [Google Gemini]          <- shown for Anders only (it is the providerName the user reads)
           API-sleutel [••••]                  <- password, never prefilled; with apiKeySet the hint
                                                  "Er staat een sleutel. Leeg laten = houden." (null = keep, R16.3)
           Annuleren                         ( Opslaan )   <- Opslaan validates (GET models) before it stores
  ─────────── (≥ 24 pt + hair)
  Taalmodel ontkoppelen                          <- ink 600 verb, last; inline confirm (Annuleren first, outline verb)
  Daarna plant de coach niet meer; je weekplan komt uit je vaste trainingen en je gewone ritme.
```
- Errors inline under the field they concern: `INVALID_URL` → Adres; `COACH_KEY_REJECTED` → API-sleutel;
  `COACH_UNREACHABLE` → Adres ("niet bereikbaar op dit adres"); `SECRETS_KEY_MISSING` → one line above the buttons
  (the server-level sentence, as Koppelingen). Result "Gekoppeld." (polite), then read mode.
- `managedBy: ENV` (owner only, R16.2): Model and Status rows read-only, the koppelen row and the verb are hidden, one
  foot line "Ingesteld in de serverconfiguratie." No greyed form.
- Not linked: the Coach track is hidden; row "Coach" in Instellingen reads `coach.unavailable`; this group opens with
  "Taalmodel koppelen ⌄" (the form opens on tap, never by itself). "Claude" appears as a fourth, unselectable option
  only once its adapter exists; until then it is absent (disabled = hidden), not "later".
- *Amended 2026-11-29, round 2 (D50):* **"Taalmodel ontkoppelen" + its note move to the end of the page**, after "Wat
  de coach van je weet" (≥ 24 pt gap + hair, system §5 "destructive = last group"). The sketch above put it inside the
  group, which left a destructive verb in the middle of the page between two groups (shot `settings-coach-linked`).
  **One form open at a time** on this page: opening the Taalmodel form collapses the profile form back to read mode
  and vice versa (both have an ink "Opslaan"; two open forms = two ink buttons, D6). Every group head on the page
  (Coach, Taalmodel, Wat de coach van je weet) uses the one settings group-head style (13/18, 600, `ink2`); the
  Coach head is not a larger ink line.
- ~~App (D44): Model + Status rows, then "Taalmodel koppelen ↗" / "Koppeling wijzigen ↗" to this web page.~~
  Replaced by the app part below (R32).
- Words: new keys in the review hand-back (`model.*`); the architect adds them to ADR §10.
- *Amended 2026-11-29 (R32, D52), app:* the group keeps its rows; the koppelen row **pushes a form page** in the
  sheet's stack. Shared form rules: §16.1.
  ```
  Coach page (settings-coach), phone 393
  Coach                       [ Uit | Aan ]           <- unchanged (D51 segmented); hidden while not linked
  De coach gebruikt Google Gemini.
  Taalmodel                                           <- group head
  ╭────────────────────────────────────────────╮
  │ Model        Google Gemini · gemini-2.5-flash │   <- LabelValue; value wraps under the label at AX sizes
  │ Status       ■ werkt · gecontroleerd 10:30    │
  ├────────────────────────────────────────────┤
  │ Koppeling wijzigen                          › │   <- not linked: "Taalmodel koppelen ›" is the card's only row
  ╰────────────────────────────────────────────╯
  Gekoppeld.                                          <- model.saved, footnote, polite; only after a save this visit
  Wat de coach van je weet                Aanpassen   <- unchanged
  …
  ─────────── (≥ 24 pt + hair)
  Taalmodel ontkoppelen                               <- ink 600 verb row, last (D50); native confirm (D52)
  Daarna plant de coach niet meer; je weekplan komt uit je vaste trainingen en je gewone ritme.

  Form page (settings-coach-model), title model.connect / model.change
  Annuleren          Taalmodel koppelen          Opslaan     <- native bar; Opslaan semibold, never disabled for
                                                                empty fields (it checks on tap, as the web)
  [one line for non-field errors: secretsMissing sentence / action.notSaved]
  Soort
  [ Google Gemini | Lokaal (Ollama) | Anders ]          <- Taal's segmented (D51); at AX sizes one option per row;
                                                           a tap only fills Adres and Naam (R15.5), never the key
  Adres
  ╭──────────────────────────────────────────╮
  │ https://generativelanguage.googleapis.com/…│        <- Uri keyboard; the value scrolls inside the field
  ╰──────────────────────────────────────────╯
  Dit is geen geldig adres, bijvoorbeeld http://localhost:11434/v1/.   <- error slot (footnote ink), only on error
  Model
  [ gemini-2.5-flash                          ]         <- Ascii; empty on tap → model.required
  Naam                                                  <- Anders only (the providerName the user reads)
  [                                           ]
  API-sleutel
  [ ••••••••                                  ]         <- secure (§16.1), never prefilled
  Er staat een sleutel. Leeg laten = houden.            <- model.keySet: only with apiKeySet AND scheme/host/port of
                                                           Adres unchanged (R29.3); otherwise hidden
  ```
  - Opening values: linked → the preset that matches `baseUrl`, its Adres/Model/Naam; not linked → Google Gemini with
    its address, Model empty. First focus: Model when not linked, nothing when linked (the user came to change one
    thing; a keyboard over the Soort track hides the choice).
  - Errors: `INVALID_URL` and `COACH_UNREACHABLE` → under Adres; `COACH_KEY_REJECTED` → under API-sleutel;
    `SECRETS_KEY_MISSING` → top line (the §11.1 sentence for the reason); `ENV_MANAGED` → pop and re-read (the page
    then shows the read-only rows + `model.env`); `INVALID_FORMAT` after an address change without a key (R29.3) →
    under API-sleutel (word gap, hand-back; until it exists the client blocks the save with that line itself).
  - Success → pop to the Coach page with "Gekoppeld."; the Coach track appears (still Uit until the opt-in).
  - "Taalmodel ontkoppelen" → `confirmationDialog`: title `model.removeNote`, destructive `model.remove`, Annuleren.
  - `managedBy: ENV`: Model + Status rows, no koppelen row, no verb, footnote `model.env` (unchanged).
  - **Chat entry** (D41/D49 not-configured state): "Taalmodel koppelen" ends in **›** (ink3), not the external mark,
    and opens the settings sheet with the stack `[settings-coach, settings-coach-model]`; Annuleren lands on the
    Coach page, Klaar closes the sheet, and the chat re-reads the coach state when the sheet closes.
- *Amended 2026-11-29 (R34, D66), web and app: the model picker.* Field order on both platforms: **Soort → Adres →
  Naam (Anders only) → API-sleutel → Model**. The sketches above show Model as a text box; it is now a picker that
  keeps the **field** grammar (label above, box `surface2` + 1 pt `edge`; it is not a list row or an inset card):
  ```
  Model
  ╭──────────────────────────────────────────╮
  │ gemini-2.5-flash                        › │   <- value (ink) or model.pick (ink2); › ink3 (web: the ⌄ chevron)
  ╰──────────────────────────────────────────╯      the value wraps; the label never shrinks
  Vul eerst je API-sleutel in om de modellen te zien.   <- help slot under the box (footnote ink2), as model.keySet
  ```
  | State | Box | Under the box | Tap |
  |---|---|---|---|
  | ready | value / `model.pick`, › | (error slot) | loads, then opens the list |
  | key first (Gemini, no key typed, no usable stored key) | value in ink2, no › | `model.keyFirst` | nothing (web `disabled`; app no button role) |
  | loading | D16 spinner + `model.loadingModels`, in place | | ignored; **nothing is pushed or opened yet** |
  | list | app: pushed native page; web: inline listbox | | pick → value, form dirty |
  | load failed / empty | **the box becomes the text input** (one control labelled Model) | error under its own field (§16 mapping) + `model.noModels` as Model's help line | |
  | `model.other` chosen | **the box becomes the text input**, focused, prefilled with the search text if any, else the current value | | |
  The list opens only after a 200 with at least one id; a failure never pushes and pops a page. Changing Soort, Adres
  or the key drops a loaded or failed list (the next tap loads again: that is the retry).
  - App list page: the app's `bg` behind it, rows on `surface` with `hair` separators, check in ink, title "Model",
    back only (no Annuleren / Opslaan: the list is a step of the form), `.searchable`. `model.other` is the last row.
  - Web listbox: `model.other` sits **below** the scrolling box, always visible (a 14rem box hides it behind 40
    Gemini ids); the active option starts on the current value, scrolled into view.

## 11. Settings › Koppelingen (D43; D44 replaced by D52)

### 11.1 Web (`/settings/koppelingen`, one 38rem column like Instellingen)

```
‹ Instellingen            Koppelingen
Je agenda en Mealie helpen bij het plannen. We bewaren alleen bezette tijden en recepten,
nooit wat er in je agenda staat.                                   (settings.linksIntro, ink2)
Agenda's
┌───────────────────────────────────────────────────┐
│ Werk          ■ bijgewerkt 10:30       Verwijderen │   label 600 · status (square + words) · ink 600 verb
│ Privé         □ niet bereikbaar · we gebruiken de  │   FAILED: hollow square, error word + feed.FAILED tail
│                 laatst opgehaalde tijden   Verwijderen
│ Agenda toevoegen                                ⌄ │   opens the form in place (hidden at 5 feeds)
└───────────────────────────────────────────────────┘
Plak de geheime iCal-link van je agenda (hij eindigt meestal op .ics). We bewaren alleen wanneer je bezet bent.
   form: Naam [Werk]  Link [https://…]   Annuleren | ( Opslaan )
Mealie
┌───────────────────────────────────────────────────┐
│ Adres     http://mealie:9000                       │
│ Status    ■ 124 recepten · bijgewerkt 06:00        │
│ Token vervangen                                 ⌄ │   not configured: "Mealie koppelen ⌄"
└───────────────────────────────────────────────────┘
Maak een token in Mealie bij je profiel › API-tokens. We tonen hem nooit.
   form: Adres [prefilled baseUrl]  API-token [••••]   Annuleren | ( Opslaan )
──────────── (≥ 24 pt gap + hairline)
Mealie ontkoppelen                                       <- ink 600 verb, last (D12); only when configured
Daarna plant de coach geen maaltijden meer. Je recepten in Mealie blijven staan.
```
- *Amended 2026-11-29, round 2 (D50):* the ┌ ┐ boxes in the sketch above are groups, not panels. **Web sub-pages of
  Instellingen (Koppelingen, Coach, Aan de slag) draw their groups flat on `bg` between hairlines** in the 38rem column
  (as built), with the settings group head over each; only the Instellingen root keeps its cards. The app keeps the
  sheet's inset-grouped cards on every page. Text verbs that end a row ("Verwijderen") or start a line ("Mealie
  ontkoppelen") sit on the column edges: their padding is cancelled by a negative inline margin (hit area kept).
- Status square = the existing settings `StateSquare` (filled ■ = OK, hollow □ = not OK, ink), never colour.
  PENDING: hollow + `feed.PENDING`. Times from `Intl` (today: "10:30"; earlier: "28 nov, 10:30").
- Feed "Verwijderen": inline confirm in the row (Annuleren first, outline "Verwijderen"), consequence
  `feed.removeNote`. Mealie ontkoppelen: the same pattern below its note.
- Form errors inline under the field: `error.INVALID_URL.feed` / `.mealie`, `error.MEALIE_TOKEN_REJECTED`,
  `error.MEALIE_UNREACHABLE`; 409 `TOO_MANY_FEEDS` → `settings.calendarMax` (and the add row hides). The secret field
  is a password field, never prefilled, never echoed; after save it clears.
- `secretsReady=false`: the intro is replaced by `settings.secretsMissing` (admin) / `settings.secretsMissingUser`;
  no add/replace rows (hidden, not greyed); existing status rows still show.

### 11.2 App (inside the settings sheet): every form, pushed (Amended 2026-11-29 (R32), D52)

Replaces the status-only page with "Agenda's en Mealie beheren ↗" and `settings.linksInWeb` (both gone). The web's
rows and rules of §11.1 hold; the in-place `⌄` forms become pushed form pages (§16.1), and the page keeps the
sheet's inset cards (D50).
```
Koppelingen (settings-links), phone 393
Instellingen ‹              Koppelingen
Je agenda en Mealie helpen bij het plannen. We bewaren alleen bezette tijden en recepten,
nooit wat er in je agenda staat.                       <- settings.linksIntro, sub ink2 (secrets missing: §11.1)
Agenda's
╭──────────────────────────────────────────────╮
│ Werk                              Verwijderen │   <- label body 600 ink; verb subhead 600 ink, 44 pt target
│ ■ bijgewerkt 10:30                            │   <- StateSquare + feed.* words, footnote ink2
├──────────────────────────────────────────────┤
│ Privé                             Verwijderen │
│ □ niet bereikbaar · we gebruiken de laatst    │   <- wraps; nothing truncates
│   opgehaalde tijden                           │
├──────────────────────────────────────────────┤
│ Agenda toevoegen                            › │   <- ink 600; hidden at 5 feeds → settings.calendarMax footnote
╰──────────────────────────────────────────────╯
Plak de geheime iCal-link van je agenda (hij eindigt meestal op .ics). We bewaren alleen wanneer je bezet bent.
Mealie
╭──────────────────────────────────────────────╮
│ Adres                      http://mealie:9000 │   <- LabelValue rows only when configured
│ Status     ■ 124 recepten · bijgewerkt 06:00  │
├──────────────────────────────────────────────┤
│ Token vervangen                             › │   <- not configured: "Mealie koppelen ›" (then the first row)
├──────────────────────────────────────────────┤
│ Mealie-adres voor deze server               › │   <- ADMIN only; value line under the label:
│ http://mealie:9000                            │      footnote ink2, "—" when unset; ENV: no ›, footnote model.env
╰──────────────────────────────────────────────╯
Maak een token in Mealie bij je profiel › API-tokens. We tonen hem nooit.
─────────── (≥ 24 pt + hair)
Mealie ontkoppelen                                     <- ink 600 verb row, last (D12); only when configured
Daarna plant de coach geen maaltijden meer. Je recepten in Mealie blijven staan.
```
- A feed row is one element for VoiceOver ("Werk, bijgewerkt 10:30") with a custom action "Verwijderen"; the verb is
  also its own button (label "Verwijderen: Werk", the web's aria pattern). No feeds → the card holds only the add row.
- Feed "Verwijderen" → `confirmationDialog` presented from the verb: title `feed.removeNote`, destructive
  `feed.remove`, Annuleren. "Mealie ontkoppelen" → title `settings.mealieRemoveNote`, destructive
  `settings.mealieRemove`.
- PENDING after a save shows `feed.PENDING` / `mealie.status.PENDING` (as the web); the page re-reads when it appears
  again and on pull-to-refresh, no polling.

```
Agenda toevoegen (settings-links-feed), title settings.calendarAdd
Annuleren           Agenda toevoegen           Opslaan     <- Opslaan disabled until Naam and Link are both filled
[top line: action.notSaved / network sentence]
Naam
[ Werk                                     ]   <- placeholder settings.calendarNamePlaceholder (ink3); text keyboard;
                                                  focused on push
Link
[ ••••••••••••••                           ]   <- secure (§16.1): pasted, never shown, cleared after every attempt
Dit is geen geldige link. Een agendalink begint met https://.   <- error.INVALID_URL.feed under Link
Plak de geheime iCal-link van je agenda (hij eindigt meestal op .ics). We bewaren alleen wanneer je bezet bent.
```
- `TOO_MANY_FEEDS` → pop; Koppelingen shows `settings.calendarMax`. `SECRETS_KEY_MISSING` → pop and re-read (the page
  shows the secrets sentence). Success → pop; the new row reads "□ wordt opgehaald…" and takes VoiceOver focus.

```
Mealie koppelen / Token vervangen (settings-links-mealie), title settings.mealieConnect / settings.mealieReplace
Annuleren            Mealie koppelen            Opslaan    <- disabled until API-token is filled
[top line]
Adres
[ http://mealie:9000                       ]   <- Uri keyboard; prefilled with baseUrl (env default or the user's);
                                                  empty = the server default (null)
Mealie is niet bereikbaar op dit adres.        <- error.INVALID_URL.mealie / error.MEALIE_UNREACHABLE under Adres
API-token
[ ••••••••                                 ]   <- secure; focused on push when Adres is prefilled
Mealie kent deze token niet.                   <- error.MEALIE_TOKEN_REJECTED under API-token
Maak een token in Mealie bij je profiel › API-tokens. We tonen hem nooit.
```
- `SECRETS_KEY_MISSING` → pop and re-read. Success → pop; the Status row shows the new state.

```
Mealie-adres voor deze server (settings-mealie-server, ADMIN), title setup.step.MEALIE_SERVER
Annuleren      Mealie-adres voor deze ser…      Opslaan    <- title may truncate (accepted, §10 precedent);
                                                              Opslaan enabled once the value changed
Adres
[ http://mealie:9000                       ]   <- Uri keyboard; empty = no default (PUT defaultUrl null)
Dit is geen geldig adres, bijvoorbeeld http://mealie:9000.   <- error.INVALID_URL.mealie
```
- `PUT /api/admin/mealie`. `ENV_MANAGED` → pop and re-read (the row becomes read-only with `model.env`). No help
  line (the web has none). Success → pop; the row's value line shows the new address.

### 11.3 Agenda's op deze iPhone (ADR 0023; added 2026-11-29, D67–D70)

Where: ADR 0023 §7 says "Settings › Coach › Agenda's"; that is **Instellingen › Week en coach › Koppelingen**, the
calendar part of this page (route `settings-links`). No new page in Instellingen, no new row at the root. Words: ADR
0023 §8 (keys below as `calendar.device.*`). Data: `GET /api/integrations` `calendar.feeds[]` with `kind`, `stale`,
`installId`; `PUT .../devices/{installId}`; `DELETE .../feeds/{id}`. No new colour, no new component: StateSquare,
LabelValue, ink 600 text rows, the profile's ✓ checkbox rows, D52's form page.

**One list, two places (D67).** A device source is a calendar like a feed: it sits in the same list, with the same
row grammar (label 600 · StateSquare + `feed.*` words · "Verwijderen"). Order inside the list: device sources first
(by label, then oldest first), then ICS feeds in server order, then "Agenda toevoegen". The app lifts **its own**
source (the feed whose `installId` is this install's) out of the list into a section above it, because that is the
only source this screen can switch, pick and repair; every other source stays in the list.

#### 11.3.1 App: Koppelingen, the calendar part (phone 393; iPad: the same in the 580 form sheet)

```
Instellingen ‹              Koppelingen
Je agenda en Mealie helpen bij het plannen. We bewaren alleen ...   <- settings.linksIntro (unchanged)
Agenda's op deze iPhone                         <- group head calendar.device.title (iPad: .titleIpad)
╭──────────────────────────────────────────────╮
│ (state rows, see the states below)            │
╰──────────────────────────────────────────────╯
Alleen je bezette tijden gaan naar de server, nooit wat er in je agenda staat. De app werkt ze bij als je hem opent.
                                                <- calendar.device.intro, footnote ink2, in every state
Andere agenda's                                 <- group head calendar.device.others (app only; the web says "Agenda's")
╭──────────────────────────────────────────────╮
│ Agenda's op je iPad               Verwijderen │   <- calendar.device.rowLabel(label); verb feed.remove
│ □ bijgewerkt 25 nov, 08:10 · open de app op   │   <- stale: hollow square, feed.OK + " · " + calendar.device.stale
│   je iPad                                     │      fresh: "■ bijgewerkt 07:12"
├──────────────────────────────────────────────┤
│ Werk                              Verwijderen │   <- ICS feeds exactly as §11.2
│ ■ bijgewerkt 10:30                            │
├──────────────────────────────────────────────┤
│ Agenda toevoegen                            › │   <- unchanged; hides at 5 ICS feeds (device sources do not count)
╰──────────────────────────────────────────────╯
Plak de geheime iCal-link van je agenda (hij eindigt meestal op .ics). We bewaren alleen wanneer je bezet bent.
Mealie ...                                      <- unchanged
```

The section's card, per state (`authorizationStatus(for: .event)` + whether this install has a source):

```
OFF (no own source; status notDetermined or fullAccess)
│ Agenda's gebruiken                            │   <- calendar.device.turnOn, ink 600 text row, no ›
                                                      (it may show the iOS alert first; it is not a plain push)

OFF, three device sources already (no own source)
  the card is not drawn; the footnote is err.TOO_MANY_DEVICES, then the intro (disabled = hidden; no iOS alert
  is asked for a feature that cannot be turned on)

DENIED (denied, restricted or writeOnly)
│ GarminCoach mag je agenda's niet lezen. Kies  │   <- calendar.device.denied, body ink, wraps; not a target
│ bij Agenda's voor ‘Volledige toegang’.        │
├──────────────────────────────────────────────┤
│ Toegang geven                               ⧉ │   <- calendar.device.allow, ink 600 + the drawn external mark;
                                                      opens UIApplication.openSettingsURLString (the app's page
                                                      in iOS Settings)

ON (own source exists, fullAccess)
│ Status                    ■ bijgewerkt 10:30  │   <- LabelValue (model.status), as Mealie's Status row
├──────────────────────────────────────────────┤
│ Welke agenda's tellen mee?       7 agenda's › │   <- calendar.device.pick; value = ticked count with the
├──────────────────────────────────────────────┤      existing linksValue plural ("1 agenda" / "{n} agenda's")
│ Niet meer gebruiken                           │   <- calendar.device.turnOff, ink 600 text row, last in the card
```
- **ON, stale** (own source `stale`, permission fine: pushes are failing): Status reads "□ bijgewerkt 25 nov, 08:10 ·
  bijwerken lukt nu niet" (`calendar.device.staleHere`). Never `calendar.device.stale` here: telling someone to open
  the app they are holding is wrong.
- **ON, access withdrawn** (own source, status no longer fullAccess): rows Status (■ or □ as `stale` says), the
  denied line, "Toegang geven ⧉", "Niet meer gebruiken". The pick row is hidden (the calendars cannot be listed).
  Pushes stop until access returns; the selection is kept.
- Spoken: the card is the section labelled by its head; Status is one element "Status, bijgewerkt 10:30"; the pick row
  "Welke agenda's tellen mee?, 7 agenda's, knop"; "Toegang geven" has the link trait like Garmin's token link (§16.3;
  the drawn mark is decorative, no extra word). The denied line is read before it. Dynamic Type to AX5: rows wrap, the value drops under the label, nothing
  truncates.

**Turning on (permission flow, D68).**
1. "Agenda's gebruiken" with status `notDetermined` → `requestFullAccessToEvents()`: the iOS alert with
   `calendar.device.usage`. There is **no screen of our own before it**: the section head and the intro are the
   context, and the row's word is the feature ("gebruiken"), not "Toestaan" (Apple HIG, privacy: one button that
   opens the alert, never an "Allow"-like title).
2. Granted (or already `fullAccess`) → push the checklist page with the defaults ticked. Nothing has left the phone yet.
3. Declined in the alert → stay; the card becomes DENIED; VoiceOver focus on the denied line. No second ask.
4. Status already denied/restricted/writeOnly → the card is DENIED before any tap (iOS shows no alert again).
5. "Toegang geven ⧉" → iOS Settings. On return (foreground) the app re-reads the status: fullAccess and no own source →
   push the checklist (the flow continues where it stopped); fullAccess and an own source → back to ON, pushes resume.

**Checklist page (`settings-links-device`; D52 form; first use and every later edit).**
```
Annuleren       Welke agenda's tellen mee?       Opslaan   <- title calendar.device.pick (shrinks, then may truncate:
                                                              §16.1 precedent); Opslaan .confirmationAction semibold
[top line: calendar.device.none / err.TOO_MANY_DEVICES / action.notSaved]
iCloud                                         <- group head = the account (EKSource.title) as iOS shows it
╭──────────────────────────────────────────────╮
│ Thuis                                       ✓ │   <- the profile's meal checkbox rows (§10): label body ink,
├──────────────────────────────────────────────┤      ✓ in ink when ticked, 44 pt min, the whole row toggles
│ Werk                                        ✓ │
╰──────────────────────────────────────────────╯
Gmail                                          <- long account names wrap, never truncate
╭──────────────────────────────────────────────╮
│ sam@example.com                             ✓ │
╰──────────────────────────────────────────────╯
Andere
╭──────────────────────────────────────────────╮
│ Feestdagen in Nederland                       │   <- subscriptions start unticked
╰──────────────────────────────────────────────╯
Een afspraak van een hele dag telt alleen mee als hij op ‘Bezet’ staat.   <- calendar.device.allDayNote, footnote ink2
```
- Groups in iOS Calendar's own order (EKSource order; "Andere"/subscribed last), calendars by title inside. **No
  calendar colour dots**: the user's calendar colours are arbitrary hues on a page the system keeps hue-free, and they
  could read as metric colours; names alone identify a calendar within its account. The Birthdays calendar
  (`.birthday`) is never listed.
- Defaults: every calendar ticked except subscriptions (`EKCalendarType.subscription`: the iOS holiday calendar,
  sports fixtures, school terms; see the open point in D68). A calendar that appears later counts unless it is a
  subscription (the app stores the unticked set, not the ticked one).
- **None ticked:** Opslaan stays enabled (D52: only empty secrets disable it); on tap the top line says
  `calendar.device.none` (polite) and nothing is sent. The line clears when a row is ticked.
- Opslaan = `PUT /api/integrations/calendar/devices/{installId}` with the new selection's window (ADR §5); the
  ProgressView takes Opslaan's slot (D52). Success → pop to Koppelingen; ON; VoiceOver focus on the Status row.
  409 `TOO_MANY_DEVICES` (first use only) → top line `err.TOO_MANY_DEVICES`, stays open. Network / 5xx / 400 → top line
  `action.notSaved`, stays open, selection unchanged. The silent background pushes (ADR §4) never use this page.
- Annuleren: untouched → pop (first use: the section stays OFF, nothing was sent); changed → D52's discard question.
  The sheet cannot be dragged away while dirty.

**Turning off.** "Niet meer gebruiken" → `confirmationDialog` from the row (iPad: pointing at it, §16.1): title
`calendar.device.removeTitle(label)` ("Agenda's op je iPhone niet meer gebruiken?"), message
`calendar.device.removeNote`, destructive `calendar.device.turnOff`, Annuleren. Confirmed → `DELETE` the own feed; on
success the app forgets the selection, stops pushing and the card is OFF (focus on "Agenda's gebruiken"); on failure
the card stays ON with `action.notSaved` as the section footnote (above the intro) and the error haptic. The iOS
permission is not touched (it is the user's, in iOS Settings).

**Another device's row.** "Verwijderen" (row verb, as feeds) → `confirmationDialog`: title
`calendar.device.removeTitle(label)`, message `calendar.device.removeNoteOther(label)`, destructive
`calendar.device.turnOff`, Annuleren. Why not "{name} verwijderen?": "iPad verwijderen?" reads as deleting the iPad or
its calendars; the title says what stops, the message says nothing is deleted.

#### 11.3.2 Web: Koppelingen (`/settings/koppelingen`, §11.1)

```
Agenda's                                                         <- settings.calendar (unchanged)
Agenda's op je iPhone   ■ bijgewerkt 10:30                       Verwijderen
Agenda's op je iPad     □ bijgewerkt 25 nov, 08:10 · open de app op je iPad              Verwijderen
Werk                    ■ bijgewerkt 10:30                       Verwijderen
Agenda toevoegen ⌄
Plak de geheime iCal-link van je agenda (hij eindigt meestal op .ics). We bewaren alleen wanneer je bezet bent.
Gebruik je Apple Agenda of andere agenda's op je iPhone of iPad? Zet ze aan in de app.   <- calendar.device.webNote
```
- The web cannot add or pick device calendars; it shows, and removes, them. `calendar.device.webNote` is the last line
  of the calendar group's help, always shown (also with device sources present: it is how a second device is added),
  sub ink2. One plain line: no link, no QR code, no illustration of a phone.
- Device row "Verwijderen" → the §11.1 inline confirm: line 1 `calendar.device.removeTitle(label)`, line 2
  `calendar.device.removeNoteOther(label)`, Annuleren first, outline `calendar.device.turnOff`.
- `secretsReady=false` hides the ICS add row only; device rows and the web note stay (a device source has no secret).
- The status words wrap under the label at 360 (as FAILED feeds do); nothing truncates.

#### 11.3.3 Elsewhere (no new words)
- Instellingen root `settings.linksValue` counts every source ("3 agenda's" = iPhone + 2 feeds).
- Week `week.noCalendar` shows only when there are no sources of either kind (unchanged rule: `feeds` empty).
- *Amends §15 (app):* the CALENDAR step pushes **Koppelingen** (`settings-links`), not `settings-links-feed`: on a phone
  the phone's own calendars are the one-tap path, and the link form is one row further down the same page. Web
  unchanged (it already goes to Koppelingen).
- Shots (implementers): app 393 light + dark: OFF, DENIED, ON, ON stale, checklist (first use, none-ticked error),
  turn-off dialog; 1180 iPad: ON + checklist in the form sheet; web 360 / 1440 light + dark: list with a fresh and a
  stale device row and the web note. Stub data: a stale DEVICE feed (`last_fetched_at` 80 h ago) and a fresh one.

## 12. Weight row (D46)

```
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━ (Week: 1.5 pt ink top rule; Presteren: a card like its siblings)
Gewicht                                     ╲__            <- label sub 560 ink2 | mini 120 × 36 (wide col × 72)
84,2 kg                                         ○  doel 80 <- num 25/29 640 wdth 84 | end label on the goal line
Je gewicht daalt: 0,4 kg per week. Nog 4,5 kg tot 80 kg.   <- sub 15, numbers 640 ink
gewogen 28 nov · laatste 90 dagen                          <- foot 13 ink3
```
- Words: trend `weight.down` / `weight.up` / `weight.steady` (|change| < 0.1) / `weight.noTrend` (change null;
  per reason: ADR 0022 F24.10);
  goal `weight.toGoal` from `avg7Kg` (fallback `latestKg`), `weight.atGoal` when |diff| < 0.1, nothing without a goal.
  Numbers one decimal via `Intl`, kg as `{kg} kg` with a no-break space.
- Mini (chart grammar §6 + D46): `avg7Kg` as a 2 pt **ink** line; daily `kg` as hollow `ink3` dots r 2; now = the
  standard now mark (r 5, ring, 1.5 pt ink outline); goal = 1.5 pt dashed ink rule labelled at its right end "doel 80"
  (`weight.goalRef`, 12 ink3; never a caption key). y-domain = union(goal, data) ± 12 %. < 3 points: no mini (rule 11).
  No metric hue (weight is not one of the five metrics).
  *Amended 2026-11-29 (web review, D49):* weigh-in dots are drawn only where neighbouring points are ≥ 6 px apart on
  the plot (90 days in 120 px puts 40 hollow dots on top of each other and the line reads as a fuzzy rope); otherwise
  the avg7 line and the now mark carry it. Wide (≥ 860 content width, and the Presteren card): the mini moves **under**
  the sentence at column width (plot ≤ 360) × 72, like the sibling cards' charts, not 200 × 60 beside the number. The
  numbers in the trend and goal sentence are 640 ink (as specified above: sentence 400, numbers 640).
  *Amended 2026-11-29, round 2 (D50):* the goal label lives **inside the mini's frame**: phone frame = 120 × 36 plot +
  14 caption row (system §6 rule 1), "doel 80" right-aligned in that caption row, so the frame's height includes it
  and nothing below can collide (web 360 drew it at `bottom: -16px` over the sentence; the app drew it beside the now
  mark, where it reads as the current value). The label never sits next to the now mark.
  *Amended 2026-12-24 (ADR 0048 R40, #296):* the now mark stands on the **latest weigh-in** (`latestKg`), not on the end of
  the avg7 line, which ends without a mark: the mark, the number and the goal sentence are one value. The goal label stands at
  the **left** end of its caption row, away from the mark.
- States: `latestKg` null → only `weight.none` (one line, no number, no mini). Loading: static band block 96 pt.
  Error: the row is silent (it is a secondary row on both pages; the page's own error rules apply).
- **Placement:** Week (phone after the days; wide left 7 of the 7 : 4 foot) and Presteren (the last card before the
  doors; wide one cell of the 2-column card grid). Not tappable (no weight page in this slice).
- Spoken: "Gewicht 84,2 kg, gewogen 28 november. {trend sentence} {goal sentence}"; the mini is `aria-hidden`.
- D24 exception: the Presteren range control does **not** drive this row; its window is the contract's 90 days and
  the foot line says so.

## 13. Spoken order (VoiceOver / TalkBack / screen readers; keyboard order = reading order)

- **Week:** eyebrow → "Coach" link (`chat.openLabel` "Gesprek met je coach") → h1 lede → week switch (radio group) →
  next-week row → Eerder deze week (list, each row a button "Maandag 30 november: Kracht bovenlichaam, gedaan.
  Uitklappen") → days (`ol`, each `li` = group labelled "Dinsdag 1 december, vandaag. Advies: Rustige dag. Bezet
  09:00 tot 17:30."; then workout buttons "19:30 Basketbal, Zwaar, 90 minuten, vaste training", expanded content,
  proposal card, meals) → weight → doors → re-plan verb → action bar (Gooi weg, Neem dit plan).
- **Chat:** back → title → Eerdere berichten → log → typing status → composer → Stuur.
- **Vandaag:** unchanged order with Gepland after Liever niet, proposal cards after Even checken, the week door first
  in the door list.
- **Settings › Coach:** track → note → profile group (label/value pairs as one element each) → Aanpassen.
- Dynamic Type to AX5: workout line 2 wraps (the stair stays with its word, no break between them). The ledger
  threshold is content width only, so at AX sizes in the ledger the plan cell wraps, and the day cell's date may take
  two lines. Status track labels wrap to two lines (D1). Nothing truncates.

## 14. Shots the implementers deliver (review round)

Web 360/1440/3440 light+dark (3440 = dock): `/week` accepted with a proposal; draft (bar) MODEL and FALLBACK;
GENERATING; NONE with and without calendar; `/coach` empty-intake, conversation with a proposal, off, not configured,
limit, failed; `/settings/coach` read + edit; `/settings/koppelingen` OK, FAILED feed, secrets missing; Vandaag with
Gepland + a proposal (390 long + 1440); Presteren with the weight row. App 393 + 1180 light+dark: the same set, plus
the opt-in sheet and the settings sheet group. Run `tools/screenshot.mjs` (exit 0 = no overflow) and JVM snapshots.
*Amended 2026-11-29, round 2 (D50):* add `/settings/coach` with the Taalmodel form open (linked and not linked),
`/setup` as ADMIN and as USER (all done, and from Settings with `show=false`), and shoot **after the last build**
(round 2's shots predated the final build by a minute and showed a header bug that was already fixed). App: one
simulator pass of the Swift shell (tabs, pushed Coach, settings sheet pages) besides the JVM snapshots.
*Amended 2026-11-29 (R32, D52):* app 393 + iPad 1180 portrait (form sheet), light + dark: every §16 form page empty,
with an inline field error, and while saving (ProgressView in the bar); Koppelingen OK / FAILED feed / not configured
/ secrets missing / ADMIN with the server-address row; the Coach page linked and not linked; Instellingen root with
no key, a key, an ENV key; Aan de slag as ADMIN with open steps; one native confirm dialog. Simulator checks, each
with its a11y node in the hand-back: a secret field shows bullets, the QuickType bar offers **no** saved passwords,
paste works, no "Save password?" sheet after Opslaan, Annuleren on a dirty form asks, the sheet cannot be dragged
away while dirty, `grep -rn "openUri" mobile/ui/src` finds only the Garmin token link.

## 15. Aan de slag: first-time setup (ADR 0021 R15.4, R16.6; added 2026-11-29, round 2, D50)

Web `/setup`; app: a page inside the settings sheet (app rows amended for R32 below). Not a wizard: a checklist that
says what is done and where the rest is done. No progress bar, no step numbers, no confetti or "Welkom!" hero, no illustration: the page is a
settings page, so it uses the settings column and its rules.

```
‹ Instellingen                                            <- back (web phone; the app's native back)
Aan de slag                                               <- page title (PageHeader), as Koppelingen
Een paar stappen, dan kan de coach je week plannen. Je kunt alles overslaan en later doen in Instellingen.
──────────────────────────────────────────────            <- setup.lede: sub 15 ink2, max 38rem (the column, not wider)
Garmin-sleutel                               ■ klaar      <- done: StateSquare + setup.done, ink2 sub, right column
Mealie-adres voor deze server                             <- ADMIN only: the address form embedded (outline Opslaan)
  Adres [http://mealie:9000             ]  ( Opslaan )
Je agenda's                                  Instellen ›  <- not done: the WHOLE ROW is the link (44 pt, pressed
Je taalmodel                                 Instellen ›     surface), "Instellen" ink2 sub + › ink3 in the fixed column
Coach aanzetten                              Instellen ›
──────────────────────────────────────────────
Niet meer tonen                          ( Naar je week )  <- web: dismiss = ink 600 text, left; the one ink capsule right
```
- Steps in server order (the sketch omits MEALIE_TOKEN for space). Rows: one flat ruled list (web, §11.1 amended) /
  one inset card (app). Title body 17 560 ink. The right column is
  shared: "■ klaar" and "Instellen ›" end on the same edge (the › column), so state reads down one column.
- Not-done rows navigate: GARMIN_KEY → Instellingen (Garmin card); MEALIE_TOKEN, CALENDAR → Koppelingen; COACH_MODEL,
  COACH_ON → Settings › Coach. ~~App: secret steps (GARMIN_KEY, MEALIE_*, CALENDAR, COACH_MODEL) are "Instellen ↗"
  (the drawn icon) with `setup.inWeb` under the title; COACH_ON is "Instellen ›" to the Coach page in the sheet.~~
  Replaced for the app by the R32 amendment below.
- *Amended 2026-11-29 (R32, D52), app:* every not-done row is "Instellen ›" (ink2 word + › ink3; no external mark,
  no `setup.inWeb` line) and **pushes the form that does the step** in the sheet's stack, so a step is two taps and
  one Opslaan away: GARMIN_KEY → `settings-garmin-key` (§16.3); MEALIE_SERVER (ADMIN) → `settings-mealie-server`;
  MEALIE_TOKEN → `settings-links-mealie`; CALENDAR → `settings-links-feed` (*amended 2026-11-29, D67:* `settings-links`,
  §11.3.3); COACH_MODEL → `settings-coach-model`;
  COACH_ON → `settings-coach` (the track; off → on opens the opt-in sheet there). Opslaan pops back to Aan de slag,
  which re-reads `GET /api/setup` whenever it appears, so the row turns "■ klaar" without a manual refresh. The web's
  embedded MEALIE_SERVER form is not copied: in the app a form is a page with its commit in the bar (D51), and the
  address keeps a permanent home in Koppelingen (§11.2) once the step is done. Done rows stay non-targets.
  ```
  Aan de slag (settings-setup), phone 393
  Instellingen ‹              Aan de slag
  Een paar stappen, dan kan de coach je week plannen. Je kunt alles overslaan en later doen in Instellingen.
  ╭──────────────────────────────────────────────╮
  │ Garmin-sleutel                      ■ klaar   │   <- done: not a target; the gap keeps the › column
  ├──────────────────────────────────────────────┤
  │ Mealie-adres voor deze server   Instellen ›   │   <- ADMIN only; a long title wraps, the right column stays
  ├──────────────────────────────────────────────┤
  │ Je Mealie-token                 Instellen ›   │
  │ Je agenda's                     Instellen ›   │
  │ Je taalmodel                    Instellen ›   │
  │ Coach aanzetten                 Instellen ›   │
  ╰──────────────────────────────────────────────╯
  Niet meer tonen                                    <- ink 600 text, only while show (unchanged)
  ```
  Spoken per row: "Je agenda's, niet klaar, Instellen" (button) / "Garmin-sleutel, klaar" (text).
- Done rows are not targets. State is never colour, never a leading glyph as well as the word (the app's leading
  ■/□ + trailing "klaar" says it twice: keep only the trailing StateSquare + word).
- "Niet meer tonen" (`setup.dismiss`) shows only while `show` is true (after login, or opened from Settings before
  dismissing). Opened from Settings with nothing left to dismiss: the foot is only "Naar je week" (web) / nothing
  (app). Disabled = hidden.
- Offer (web): once after login, only when `GET /api/setup` says `show` (as built). The back link stays "‹
  Instellingen": it is where the page lives.
- Instellingen row `setup.settingsRow` "Aan de slag": **last** row of the "Week en coach" group in both clients (Coach
  and Koppelingen are the everyday rows; the checklist is a one-time door). Value while steps are open: "{done} van
  {total}" (word `setup.progress` "{done} van {total}" · "{done} of {total}", new, for the architect's §10); when all
  are done, no value. Not "3/5" (a fraction reads as a score).
- States: loading = band blocks (title, lede 2 lines, 5 rows of 48); error = `settings.loadError` + "Probeer opnieuw";
  an unknown step id is not drawn (as built).
- Spoken: the list is an `ol` labelled by the title; each row "Je agenda's, niet klaar, Instellen" / "Garmin-sleutel,
  klaar"; the embedded form keeps its own labels.

## 16. App settings forms (ADR 0021 R32, D52; added 2026-11-29)

Every setting the web has is a native page in the settings sheet. §10.1, §11.2 and §15 carry their pages; this
section holds the shared rules and the pages outside Week and coach (Garmin key, Account, Gebruikers).

### 16.1 Shared rules (D52)

- Pushed in the sheet's `NavigationStack`; back hidden; **Annuleren** `.cancellationAction` (Esc), **Opslaan**
  `.confirmationAction` semibold (⌘S). Fields = `FormField` (label above, 13/18 ink2; box `surface2`, 1 pt `edge`,
  min 48). Field stack in the 580 column, 16 pt between fields, help text last as a footnote (ink2).
- Dirty guard, saving state, result lines, destructive confirms and ENV rows: D52. Opslaan disabled only for an empty
  required secret (Garmin key, feed Naam + Link, Mealie token, start password) and while saving.
- Field kinds:

| Field | Keyboard | Secure | Content type | Notes |
|---|---|---|---|---|
| Garmin key, calendar Link, Mealie API-token, model API-sleutel, Beginwachtwoord (another user) | `Password` | yes | none | paste allowed; never prefilled; `remember` only; "" after every attempt |
| Huidig / Nieuw / Herhalen wachtwoord (your own) | `Password` | yes | `Password` / `NewPassword` | AutoFill welcome: these are real passwords |
| Mealie Adres, server Mealie address, model Adres | `Uri` | no | none | autocorrect off, no caps |
| Model, Gebruikersnaam | `Ascii` | no | none | autocorrect off, no caps; Gebruikersnaam is **someone else's** login, so no `Username` type (amended 2026-11-29 after the device pass: it would offer the admin's own saved logins, the same reason Beginwachtwoord has none) |
| Naam (feed, model) | `Text` | no | none | sentence caps |

- *Device note (2026-11-29, iOS 26.3 simulator):* iOS shows the bare key-icon "Passwords" button in the QuickType bar on
  **every** secure field, with or without a content type, as long as the app has no associated domain. That key is
  accepted; what the "no content type on API keys" rule prevents is iOS suggesting a saved login or offering "Save
  password?" for a key. Do not work around the key with a fake content type (`oneTimeCode` and friends lie to AutoFill).

- Code → place (same as the web): `INVALID_URL` → the address/link field; `MEALIE_UNREACHABLE`, `COACH_UNREACHABLE`
  → Adres; `MEALIE_TOKEN_REJECTED` → API-token; `COACH_KEY_REJECTED` → API-sleutel; Garmin `INVALID_FORMAT`,
  `KEY_REJECTED`, `GARMIN_UNREACHABLE` → the key field; `SECRETS_KEY_MISSING` → top line (model) or pop + re-read
  (Koppelingen forms); `TOO_MANY_FEEDS`, `ENV_MANAGED` / `MANAGED_BY_ENVIRONMENT` → pop + re-read; network, 5xx,
  unknown → top line `action.notSaved` (Garmin and account forms: the existing network sentence).
- Spoken: each field's label is its accessibility label (never a placeholder); an error is attached to its field and
  announced politely; the bar's ProgressView says "Opslaan…". Dynamic Type to AX5: labels and help wrap, the title
  may truncate (§10 precedent), the bar items never do.
- *Bar title (amended 2026-11-29 after the device pass):* with iOS 26's glass capsules around Annuleren and Opslaan,
  a 17 pt title truncates at the **default** text size on a 402 pt iPhone for almost every form ("Agenda toevoe…",
  "Wachtwoord wi…", "Kies een nieuw…"). The title shrinks first (principal `Text`, `lineLimit(1)`,
  `minimumScaleFactor(0.8)`), then truncates. At default size only "Mealie-adres voor deze server" may still truncate.
  The text verbs stay (no ✕/✓ glyph buttons): the verb says what happens ("Aanmaken", "Opslaan").
- *Confirmation dialogs, where they point (amended 2026-11-29):* a dialog started from a bar item (the discard question
  behind Annuleren) is attached to that bar item, so on iPad its popover points at Annuleren and not at the bottom edge
  of the sheet. A dialog started from a Compose row (feed Verwijderen, Sleutel verwijderen, ontkoppelen, user actions)
  may show centred on iPhone (iOS 26). On iPad it points at the row, using the row's window rect as `sourceRect`.
  A centred dialog cannot point at anything, so its title must name the thing it removes when the page has more than
  one ("Privé verwijderen?" and then the consequence), never only "deze agenda".
- Entry points that used to open the browser and now push (all of them): Instellingen "Sleutel vervangen ↗" and
  "Sleutel verwijderen"; Koppelingen "Agenda's en Mealie beheren ↗"; Coach › Taalmodel "↗"; Aan de slag "Instellen
  ↗" rows; the chat's "Taalmodel koppelen ↗". `AppSettings.web*Url` then has no caller. The only `openUri` left is
  Garmin's token page (§16.3).

### 16.2 Instellingen root (app sheet), the groups R32 changes

```
Instellingen                                   Klaar
Taal · Gegevens · Week en coach · Server               <- unchanged (D21, D43, §10, §15)
Account                                                 <- only on a server with logins (as now)
╭──────────────────────────────────────────────╮
│ Ingelogd als                              sam │
├──────────────────────────────────────────────┤
│ Wachtwoord wijzigen                         › │   <- pushes settings-password (§16.4)
│ Gebruikers                                  › │   <- ADMIN only, pushes settings-users (§16.5)
├──────────────────────────────────────────────┤
│ Uitloggen                                     │   <- ink 600 text row (as now)
│ Overal uitloggen                              │   <- ink 600 text row; native confirm (title logoutAllNote)
╰──────────────────────────────────────────────╯
Daarna log je hier opnieuw in. Je andere apparaten blijven ingelogd.   <- logOutNote (as now); after a password
                                                                          change: auth.account.changed instead
Garmin-sleutel
╭──────────────────────────────────────────────╮
│ Sleutel        ■ ingesteld, verloopt over 12 d│   <- LabelValue + StateSquare (as now)
├──────────────────────────────────────────────┤
│ Sleutel vervangen                           › │   <- › replaces the external mark; pushes settings-garmin-key
╰──────────────────────────────────────────────╯
De sleutel blijft op je eigen server. We tonen hem nooit.   <- v4.keyNote without its "web-app" clause
Over                                                    <- unchanged
─────────── (≥ 24 pt + hair)
Sleutel verwijderen                                     <- ink 600 verb, last (D12); native confirm, no browser
Daarna halen we niets meer op tot je een nieuwe sleutel invult. Je bevestigt eerst.   <- the web's removeNote
```
- No key: the group is one row "Sleutel   niet ingesteld ›" (the state row itself pushes the form; no second row)
  and the verb at the end is absent. INVALID / EXPIRED: the state row says so, "Sleutel vervangen ›" as above.
  `managedByEnvironment`: the state row only, footnote = the web's `managed` sentence, no › and no verb.
- After a save in this sheet visit the group's footnote is "Sleutel opgeslagen." and a row "Eerste synchronisatie
  starten" (ink 600 text row, like "Nu ophalen") appears under "Sleutel vervangen"; its result replaces the footnote
  (`syncStarted` / `alreadyRunning` / `syncDisabled`, the app's existing sync words). After a removal: "Sleutel
  verwijderd."
- "Sleutel verwijderen" → `confirmationDialog`: title `settings.connection.confirmText` ("Garmin-sleutel verwijderen?
  Synchroniseren stopt tot je een nieuwe toevoegt."), destructive `v4.keyRemove`, Annuleren.

### 16.3 Garmin key form (`settings-garmin-key`; `PUT /api/garmin/key`, the one writer of ADR 0002)

```
Annuleren             Garmin-sleutel             Opslaan    <- title v4.keyGroup; Opslaan disabled while the key is empty
Garmin heeft de sleutel geweigerd. Vervang hem door een nieuwe.   <- INVALID / EXPIRED only: invalidKey / expiredKey
                                                                     (+ rejectedReason), footnote ink2, top
Garmin Personal API-sleutel
[ ••••••••••••••••••                       ]   <- secure (§16.1); focused on push
Garmin heeft deze sleutel geweigerd            <- error slot: invalidFormat / keyRejected / garminUnreachable
Verloopdatum (optioneel)
╭──────────────────────────────────────────────╮
│ Verloopdatum                               —  │   <- the D51 "Wanneer" row: opens the native UIDatePicker;
╰──────────────────────────────────────────────╯      with a date: "12 feb 2027" + "Verwijderen" clears it
Maak een sleutel aan in de Garmin Connect-instellingen ⧉. Garmin toont de sleutel maar één keer; kies hoe lang hij
geldig blijft (30/90 dagen, 6 maanden, 1 jaar).        <- hintBefore + hintLink + hintAfter; the link (ink 600,
                                                          underlined, drawn external mark) opens Garmin's page in
                                                          SFSafariViewController over the sheet; its close control
                                                          (iOS 26: the ✕ capsule, earlier "Gereed") returns here
```
- Body `{apiKey, expiresOn?}` (ISO date from the picker; none = omitted). Success → pop to where the form came from
  (Instellingen root or Aan de slag). `MANAGED_BY_ENVIRONMENT` → pop + re-read (the root shows the ENV state).
- The key field keeps its value while the Safari view is open (it is in memory, not saved); it is cleared after the
  request, success or failure.

### 16.4 Account (`settings-password`; `PUT /api/auth/password`, `POST /api/auth/logout-all`)

```
Annuleren           Wachtwoord wijzigen           Opslaan   <- auth.account.changeTitle; checks on tap
[top line: tooMany / refused / network sentence]
Huidig wachtwoord
[ ••••••••                                 ]   <- ContentType.Password; error: wrongCurrent
Nieuw wachtwoord
[ ••••••••                                 ]   <- ContentType.NewPassword; error: tooShort / tooLong
Minstens 12 tekens.                            <- auth.account.hint(min), footnote ink2
Nieuw wachtwoord herhalen
[ ••••••••                                 ]   <- ContentType.NewPassword; error: mismatch (checked before the PUT)
```
- Success → pop; the Account footnote reads `auth.account.changed`. All three fields are cleared after every attempt.
- "Overal uitloggen" (root) → `confirmationDialog`: title `auth.account.logoutAllNote`, destructive
  `auth.account.logoutAll`, Annuleren; then the app shows its login screen (as "Uitloggen" does).
- Adjacent escape, same grammar: the first-login "choose your own password" state (`mustChangeText`, "…in de web-app
  van je server") becomes this form with the `admin.password.*` words (title, intro, Beginwachtwoord / Nieuw /
  Herhalen, `wrongInitial`, `PASSWORD_UNCHANGED`) and "Uitloggen" as the bar's cancel. Architect to confirm (D52
  scope note).

### 16.5 Gebruikers (ADMIN; `settings-users`, ADR 0019 `/api/admin/users*`)

```
Instellingen ‹              Gebruikers
╭──────────────────────────────────────────────╮
│ sam · jij                                   › │   <- username body 600 (+ extra.you, ink2)
│ Beheerder · Actief · Garmin-sleutel gekoppeld │   <- footnote ink2, wraps; "laatst opgehaald {time}" after it
├──────────────────────────────────────────────┤
│ kim                                         › │
│ Gebruiker · Actief · Niet gekoppeld           │
│ Heeft het beginwachtwoord nog niet gewijzigd  │   <- mustChangeBadge as a plain line, no pill
├──────────────────────────────────────────────┤
│ Gebruiker toevoegen                         › │   <- ink 600, pushes settings-users-add
╰──────────────────────────────────────────────╯
Geef kim het beginwachtwoord. Bij de eerste keer inloggen kiest kim een eigen wachtwoord.   <- add.done, after a create

User page (settings-user, arg = id), title = the username
╭──────────────────────────────────────────────╮
│ Rol · Status · Garmin-sleutel · Laatst opgehaald · Aangemaakt   (LabelValue rows, col.* words)
╰──────────────────────────────────────────────╯
╭──────────────────────────────────────────────╮
│ Nieuw beginwachtwoord                       › │   <- form: one secure field Beginwachtwoord; success footnote
├──────────────────────────────────────────────┤      resetPasswordDone(name)
│ Uitschakelen                                  │   <- ink 600 text row; confirm title disableConfirm(name);
╰──────────────────────────────────────────────╯      "Inschakelen" commits at once (it gives access back)
─────────── (≥ 24 pt + hair)
Verwijderen                                            <- ink 600 verb, last; confirm title deleteConfirm(name)
```
- Your own row opens the page read-only (no actions: CANNOT_CHANGE_SELF); server refusals (`LAST_ADMIN`,
  `OWNER_PROTECTED`, `USER_NOT_FOUND`) are the footnote under the actions card in `admin.err.*` words.
- Gebruiker toevoegen (`settings-users-add`): bar Annuleren | **Aanmaken** (`add.submit`, the D51 "Toevoegen"
  precedent: the verb of the action). Fields: Gebruikersnaam (`Ascii`, hint `add.usernameHint`; errors
  `INVALID_USERNAME`, `USERNAME_TAKEN`), Beginwachtwoord (secure, **no** content type: it is someone else's password and
  must not land in the admin's own keychain; hint `auth.account.hint(min)`; errors `PASSWORD_TOO_SHORT` / `_LONG`),
  Rol (Taal's segmented: Gebruiker | Beheerder, default Gebruiker). Aanmaken is disabled while Beginwachtwoord is
  empty (the §16.1 rule); Gebruikersnaam is checked on tap.
