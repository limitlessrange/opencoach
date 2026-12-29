# Design Anti-Patterns ("looks AI-generated")

Avoid at all costs. `ui-ux-designer` proposes entries (verbatim text, plus why it reads as generic) in its hand-back; the architect adds them at the retro.
The Level 1-2 UI shows most of these (screenshot 2026-11-19), so the first design deliverable removes them.

- An accent used as decoration: the brand colour on headings, chart lines, tiles or "state", or more than one
  accent-filled control in a view. Generated palettes spray the accent everywhere. Fill only the one primary and the
  selected tab/sidebar item with `accent` (in light modes an `ink` fill with the theme's hue as its label:
  `docs/design/v5/v5-3-floodlight-cobalt.md` §2.5); links, focus and the selected-segment ring use `accent-text`; the accent
  never enters a plot. A theme swaps only the four `accent*` tokens (`docs/design/v5/system.md` §2.2, §3).
- A uniform grid of identical rounded cards with thin borders; every section boxed the same way.
- Small UPPERCASE letter-spaced labels everywhere.
- Default system/Inter type with no typographic voice; no type scale.
- Every number the same size and weight; no clear first read.
- Generic sparklines in the accent colour, no reference line or labels.
- Page titles like "Daily dashboard" that describe the widget instead of speaking to the user.
- Emoji, decorative gradients, glow, glassmorphism. Colour surfaces are flat fills (the day panel, domain tints),
  never a gradient or a glow, and the volt accent never gets a halo. No `gradient(` in any stylesheet, a radio dot
  or ring included (`frontend/tests/look.test.ts:420` fails; a dot is `background-clip: content-box`; retro 040: a
  design review's radial-gradient reached a brief).
- Pill badges for everything.
- Centred empty states with generic copy ("No data yet").
- Equal visual weight for everything; the morning question ("can I train hard today?") isn't answered first.
- Green/red "better/worse" colouring on every metric regardless of whether direction matters. Colour exactly one
  verdict per screen, the day's call, with the ordered day ramp (fill + word + stair step); metrics keep their
  identity colour whatever their value.

Added 2026-12-07 (v5 colour round "Floodlight", `docs/design/v5/`; the owner found the grey v4 "not finished"):
- Colour present only as 8 px dots and 1–2 pt chart lines, while every surface, button and selection is neutral. It
  reads as grey: the palette exists below glance size. It is what a rule set made only of bans produces. Give each
  colour a job at glance size: the accent on the primary and selected tab, the day colour on the hero, each domain's
  tint on its own tiles and bands.
- A day/readiness state shown as a coloured pill badge ("Rustig" chip) next to a neutral hero. The kit's status-chip
  default. Colour the surface the verdict sits on, and keep the word and the stair with it.
- An accent theme that also recolours meaning (day states, domain hues, chart lines). The theme-picker default; the
  user picks a colour they like and the charts change their meaning. A theme swaps only the four `accent*` tokens.
- A brand accent equal to a data hue on the same screen (an orange primary beside orange load bars) with nothing else
  telling them apart. Controls and data must differ by role, shape and position: the accent only fills controls,
  data hues only draw data.

Added 2026-12-08 (V5-2, after an external audit; `docs/design/v5/system.md` §§11–16, `audit-2026-12-08.md`):
- A state colour equal to the brand accent, such as a volt "Goed om te gaan" next to the volt Primary. The call reads
  as a button, and the button as a verdict. The accent is for controls only.
  - In dark mode, no day-state hue may sit within deuteranopia ΔE 10 of the accent, except "Goed om te gaan", which
    *is* the volt floodlight by owner choice (V5-3, `docs/design/v5/v5-3-floodlight-cobalt.md` §2.1): then no accent
    fill may sit inside a day panel, and focus inside the hero is the day's ink. `tools/palette/check.py` reports it.
  - No data hue may sit within deuteranopia ΔE 6 of the accent.
  - `python3 -I tools/palette/check.py` reports both (V5-3 on).
- A pale accent fill on a pale canvas, such as a volt button on white (1.17:1). It has no boundary of its own, and it
  glares: the owner found the green far too extreme on white on the iPhone. An edge around the pale fill gives a boundary
  but not calm. In the light modes the accent fill is `ink`, and the brand hue is its label: a light on black
  (V5-3 §2.5 "Ink & volt", 2026-12-09). `tools/palette/check.py` checks that the fill carries its own boundary
  (≥ 3:1, IC 4.5) in every mode.
- The brand hue on every dark-filled control: a volt label on a selected chip, a switch or a badge, as well as on
  the Primary. Then the Primary's signature is everywhere, and the one action is no longer findable at a glance. The
  hue-on-ink label belongs to the one Primary and the selected tab / sidebar item. Every other ink-filled control (a
  selected chip, a switch track, a checkbox) keeps a `surface` label or knob.
- A data row whose sentence does not name its metric ("Na hardlopen: geen duidelijke verandering de volgende
  ochtend" with only a small coloured mark). Since metrics share three tones (V5-3 §2.4), the mark alone cannot tell
  sleep from Body Battery. Every row names its metric in words; same-tone rows may touch only then (V5-3 §3).
- A tone-coloured data word next to an `accent-text` link of a near hue ("Zwaar" in lime beside "Je week"): data and
  affordance merge. Data words are `ink`; the tone sits on the glyph, mark or bar.
- Every block its own floating card, or loose rows with no grouping (the because-line, Past, spots and doors each on
  their own). Group by job: one card per question (why, your body, where next), and never a card inside a card.
- A phone-width Primary stretched across a desktop column. A Primary hugs its label at every width.
- Equal-width segments that force a long label onto two lines while the short ones float ("Slaap & stress").
  Segments take their label's width, and labels never wrap inside the control at default sizes.
- The same values shown three ways on one page: a take line, key-value rows and a range-bar card. It is the dashboard
  kit's "show everything" default. Show each value once per page, in its best form.
- Legend swatches with numbers only, and the names in a sentence elsewhere. The name and the value go next to the
  swatch.

Added 2026-11-19 (design direction phase 1, `docs/design/direction.md`):
- Semantic colours (good/warn/bad/accent) reused as series colours, e.g. factor segments or sleep stages painted
  green/amber/orange. Generic because it is what a kit's palette offers. It also makes a series look like a verdict
  (HRV "green", REM "warning"). Use one ordered ramp and direct labels.
- A rainbow composite bar with a colour legend to explain a score. It is the default "breakdown" widget, and it
  forces legend lookups. Position, labels and "points of the possible" explain more.
- Today's partial running total plotted as the last point of a full-day trend line. Every morning it looks like a
  collapse. Charts that ignore what the data means are a sign of a template, not of a designed product.
- Rendering every field the API returns with the same prominence (value, delta, 7-day, 28-day, sub-score, weight,
  effective weight). Dumping the contract onto the page is the typical generated-UI move. Choose a first read and
  put the arithmetic behind disclosure.
- The same templated phrase on every metric ("· better than usual", "· worse than usual"). Repeated boilerplate reads
  as machine-made. Say the specific fact ("5.6 bpm above your 7-day average").
- A two-tone wordmark with the second half in the accent colour ("Garmin**Coach**"). It is the stock logo of
  generated landing pages.
- Tinted boxes that mean nothing: a coloured "OK", "last synced" or "tip" box. Generic component-library output, and
  it dilutes the surfaces that do mean something. Tint a surface only with a meaning token: the Today hero with
  `day-<state>-fill`; a domain's own tile, chip, page header band or "je normaal" band with `<domain>-tint`.
  Routine status stays untinted text; errors keep their own treatment.
- Loading shown as a lone "Loading…" line, or as the app-wide skeleton on a page with its own layout, that is then replaced by a page of a different height. It looks
  unconsidered and shifts the first read. Reserve the answer area at its final size.

Added 2026-11-19 (design phase 2, stub screenshots):
- Raw API enum codes shown as text ("STARTUP", "SUCCEEDED", "DAILY_SUMMARY", "strength_training"). They are
  UPPERCASE labels by the back door and read as a dumped contract. Map them to words.
- A rounded colour block with a heavy border on one edge only (e.g. a 3 px bottom line under 12 px corners). The
  curved edge reads as a drop shadow. Keep a single-edge rule straight: square that edge's corners.

Rule: every visual change names which of these it removes and must not introduce one. Check with
`tools/screenshot.mjs` at 360/1440 in light and dark.

Added 2026-11-20 (retro 007, Level 3 workout views):
- Chart labels as SVG `<text>` inside a viewBox that scales with its container: 7 px on a phone, poster-size at 3440.
  It is the chart-kit default and shows nobody looked at the chart at real widths. Put labels in HTML at a fixed
  type size.
- Side-by-side panels (A/B, before/after, morning 1/2) whose rows don't line up, so the comparison can't be read
  across. Stacked independent cards are the template layout. Share rows (subgrid).
- List-row stats as a wrapping, right-aligned run, or rows that each size their own `auto` columns, so numbers and
  words never line up down the list. Use one shared column set (subgrid) with tabular numerals.
- Every bar of an ordered breakdown (HR zones) in the same mid accent: the kit default, as generic as semantic
  colours reused as series colours, and the order becomes invisible. Use the ordered ramp.

Added 2026-11-20 (retro 008, Level 4 insights + check-in):
- Insufficient or disabled items dimmed with `opacity`: the kit default for "muted"; it fails text contrast and reads
  as broken. Use the ink ramp.
- Mood scales drawn as faces, stars or emoji: the stock wellness-app check-in; it hides that the scale is ordinal and
  equal-step.
- "AI insight" framing (sparkle glyphs, "We noticed…", confidence badges): generated-product boilerplate that
  overstates an association; state the pattern, the size and N.

Added 2026-11-21 (Level 6 UI/UX overhaul, `docs/design/system.md`):
- One block per item for a list that grows (a follow-up card with its own Save per sore spot, a row per "not enough
  data" pattern, a card per workout). It is what each level's component does in isolation, and on real data it made
  the home 5,734 px tall. Use one compact list with a cap, "Show all N" and one action for the group.
- No page-length budget. Every screen has a height budget at 390 px on worst-case data, plus a first-screen rule for
  home (system.md section 5). A page that only grows was never designed as a whole.
- A row per item that cannot say anything yet ("not enough data yet (1 of 5)" x 30). Collapse into one progress line
  that names the closest item.
- Pre-picked answers in a check-in ("Same" selected for every spot). It saves a tap and silently writes fake data into
  the patterns. Start unanswered; offer "All spots since yesterday" as one deliberate tap.
- Every summary in the same rounded, bordered box (call, body, workout, form). The uniform-card grid again, just
  larger. Give tiers different forms: headline on the page, flat tiles for links, one ruled panel for the form.
- Numbered reasons under a verdict ("1. 2. 3.") when they are not ranked. Numerals claim an order nobody computed.
- Two navigation systems at once (a bottom tab bar AND a header nav at the same width). Pick one per breakpoint.

Added 2026-11-23 (strength coach, retro 017; web and app):
- A dashed reference line drawn exactly under the data line, with a key for it. Chart-kit output nobody looked at: the
  key points at something invisible. When plan and data coincide, say so in the key ("gelijk aan wat je tilde").
- A domain glossary only half applied: exercise names partly translated ("Dumbbell zijwaarts heffen"), the plan and
  the record called by the same word. Reads as machine-translated. Follow `docs/design/glossary-nl.md`.
- End labels vertically centred in the chart box instead of on the last value. The layout default (`CenterEnd`), not
  a designed label.

Added 2026-11-24 (retro 020, ADR 0020):
- Copy that contradicts the call it sits under: a status and a warning stacked as two sentences ("Je conditie is
  stabiel." / "Deze week vraagt nu al om rust."), or a severity word beyond the action ("vraagt om rust" on a day
  capped at Gewone dag). Generated UIs render every state the API returns, written per feature. Show the effective
  state in one sentence; history carries the other.
- A page with columns, a block in a column, or a block's loading stand-in switched on the viewport width: beside a
  sidebar it is wrong at some windows (retros 020, 071, 072). Switch on its own width (container query;
  `BoxWithConstraints` in the app), same numbers on web (px) and app (pt); a stand-in takes the step of what it
  replaces. Shoot both sides of that step, not the usual widths.

Added 2026-12-03 (backlog batch 4 design review):
- A unit word split from its number by the list separator ("g · 338 kcal · eiwit 12 g"): what concatenating the API's
  fields gives when nobody reads the line. The unit belongs to its number (after the input, or "60 g" as one part).
- A list separator starting a wrapped line ("· vet 9 g") or a part split from its value ("koolhydraten / 9 g"): a
  template join with plain spaces. Keep the dot with the part before it (no-break space before " ·") and a no-break
  space inside a part; at accessibility sizes put one part per line. The same for a gap typed as spaces: use a spacer,
  or the first line indents alone.

Added 2026-12-03 (backlog batch 5 design review):
- Two clock-shaped values with different meanings side by side in one meta line ("08:00 · 1:11": a start time and a
  duration), which reads as a time range. Keep one of the two, or give the duration a unit.
- A bold text role that stops growing before the plain one beside or under it: at AX5 the name or the value that counts
  is the smaller one ("Hardlopen 3 keer" beside "21,4 km"; today's "52" beside the old "54"). Weight was styled at the
  usual size and never looked at at the largest. Use the plain role in a bolder weight (retro 074).
- Choices drawn as plain text lines with no separators and no open state on the button that showed them: they read
  as static text and nobody can tell how to close the list. Separate the rows, show the open state, offer a way out.

Added 2026-12-05 (onboarding, `docs/design/onboarding/proposal.md` §13 and the three proposals before it; ADR 0033,
decisions D92-D94):
- A feature picker whose preview is a picture of a phone, or a second, fake tab bar inside the screen. It is the stock
  onboarding illustration, and screen readers read it as navigation. Let the real chrome (tab bar, sidebar) be the
  preview where it will be, hide it from assistive tech, and announce the change in words.
- A default that silently decides for the person. Generated set-ups pre-set everything and say nothing, so a choice
  cannot be told from a guess. Every default that comes from their data says why, on the row ("Aan, want …").
- An onboarding that ends on a "You're all set" page (with confetti) instead of the first real screen. Generic
  product-tour output; the first real answer is the reward.
- A greyed-out score or an empty tile for a user without the device that feeds it. The template draws every widget
  whatever the data. Say once what needs the device, hide what cannot be filled, and name the one place to connect it
  later.
- A personalisation question whose answer changes nothing visible. It is the survey template, and people learn to
  ignore questions. Show the effect on the same screen.
- A switch that hides something with no way back from where it was (Monzo's hidden pots). Every hide has one obvious
  place to undo it, named in the "off" line, and a stale link to the hidden page says where that place is.
- A score shown on day 2 with the same confidence as on day 200 (population averages passed off as yours). It is the
  wearable default and hides that the number is a guess. Show the basis and the count next to it, or no score yet.
- A chat-style onboarding that asks known fields one message at a time, with typing dots between them. It is slower
  than the form it replaces and it is the stock "AI onboarding" look. Ask known fields in a form in the app's voice; the
  coach speaks only once a model is on, in its own place.
- An error or hint reused from another flow or client that tells the person to do something this screen cannot do
  ("beschrijf het anders" in an editor that sends the stored name; "Scan deze code" above a button, retro 063). Every
  reused line must fit the place it is shown in (retro 024).
- A busy or used-once action that disables or removes the focused button, so focus falls to the page top, or that
  shows its progress on another button (one shared busy flag). Busy and its spoken state belong to the button that
  started it, kept with `aria-disabled`; the other only ignores taps; move focus to what the person must look at next
  (retros 024, 044).
- A "make this the default" shortcut that silently overwrites an existing default it sits next to. Check what it
  replaces; hide it or confirm the overlap (retro 024: the owner's fixed breakfast).
- Content that moves when a state changes at accessibility sizes: a reserve in fixed points under text that grows with
  Dynamic Type, a selected label made bold that wraps in a fixed-width row, a failure line with its retry verb on one
  row that outgrows the hint it replaces ("Niet opge / slagen."). Kit defaults copied from the web and never tried at
  AX5; he loses his place just as he taps again. Reserve in lines (`minLines`) or measure at the current size, keep a
  label's line count the same in every state, stack the verb under the line, and let a swapped slot take its tallest
  state (retro 028).

Added 2026-12-12 (retro 038, Perplexity preset design review):
- A link in hint or helper text that a reset styles as the text around it (colour inherit, no underline): it reads
  as plain text (WCAG 1.4.1), and the one action on the screen disappears into the sentence. Links in running text
  keep an underline or weight as well as colour, in both themes (`.cs-hint a`; the web Garmin hint `.settingsHint a`
  still lacks the underline: next Garmin-card round).

Added 2026-12-13 (retro 042, coach cost design reviews, web and app):
- A group legend styled exactly like its field labels (same colour, weight, inset): "Prijs van het model" over
  "Invoer, …" reads as one two-line label. Give a legend the group-title style and space the group's fields like the
  form's fields.
- A live result line (an estimate, a total) under a hint with no name and at another inset ("≈ € 0,94 per maand" flush
  left under an inset hint). Name it with the word of its summary row and align it with the column it answers.
- A group's fields wrapped in their own container inside a page that spaces its children (Compose `spacedBy`, CSS
  `gap`): the wrapper drops the parent's rhythm and the second label sits on the first box. The group sets the form's
  field gap itself.

Added 2026-12-15 (retro 044, demo login design reviews):
- A placeholder in the label's colour (ink2): it reads as an entered value. Placeholders are ink3, one line, and
  silent for screen readers when a label names the field.

Added 2026-12-16 (estimate products, design review of issue 9):
- A choice list opened inside a list item with the same left edge, type size and full-width hairlines as the items
  around it: the choices read as more items. Indent the nested list and give it a heading; set its
  names one step smaller where the scale has a step.

Added 2026-12-17 (retro 053, D98):
- A scale that moves between pages of one chart: a label column sized to its text (`auto`, `fit-content`) changes the
  bars' width, so one length means two numbers. Label columns have one width on all pages; acceptance measures two pages.

Added 2026-12-17 (ADR 0022 F38, design review of issue 11):
- A button whose words are a statement ("Er ontbreekt nog iets", "I logged everything") drawn as bold text in the
  colour of the text above it: it reads as the next sentence, not as a control. A text button that is not a command
  always carries the text-button colour (`accent-text`).

Added 2026-12-22 (retro 063, second step and own data):
- Good news drawn as an error: a success line in the ruled error style, or where errors stand ("Je account is verwijderd."
  under the password field). One alert box serves every message. Success is plain ink without a rule, away from errors.
- A row that unfolds in place but looks like a door: a › on it, or its form opening under the whole list. Use ⌄ and ⌃,
  and open the form directly under its own row.
