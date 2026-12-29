# v5 colour round: three sporty, bright directions (mock-up only)

- Status: **decided: A "Floodlight"** (owner, 2026-12-07). The binding rules are in `system.md` (dark default, Volt
  default, Flare and Pulse optional, IC added). This file is the record of the choice. A's values below are the
  proposal; `system.md` §2 supersedes them (Rustdag and Rustige dag signal colours and the dark `rhr` tint changed).
  B and C are not taken forward.
- Trigger: owner, 2026-12-07: looks fine but far from finished, colour is missing. Mood: **sporty and bright**.
  Themes: may be taken into account. Research: `../research/colour-and-finish-2026-12.md`.
- Scope: colour, surfaces and energy only. Structure, IA, type (Archivo), copy and the content of the current app stay
  (tabs Vandaag · Coach · Eten · Week · Verloop; Today as in `../v4/app-shots/today-393-long-*.png`, Herstel as in
  `herstel-393-long-light.png`).
- Files: `tokens.py` (the only source of every colour; contrast + deuteranopia check, `python3 -I tokens.py`),
  `build.py` (writes `tokens.css` and the pages), `v5.css` (roles only, no hex), `charts.js`, pages
  `<a|b|c>-today.html`, `<a|b|c>-herstel.html`, `<a|b|c>-dagen.html` (all four day states), `a-today-flare.html`,
  `a-today-pulse.html`, `index.html`. Light or dark follows the system setting. Synthetic data only (zondag 22
  november 2026).
- Shots (`shots/`, all read, no horizontal overflow at any width shot):

| Direction | Today 393 dark | Today 393 light | Herstel 393 (default mode) | Day states (default mode) | Extra |
|---|---|---|---|---|---|
| A Floodlight | `a-today-393-dark.png` | `a-today-393-light.png` | `a-herstel-393-dark.png` | `a-dagen-393-dark.png` | `a-today-flare-393-dark.png`, `a-today-pulse-393-dark.png`, `a-today-1180-dark.png` |
| B Track | `b-today-393-dark.png` | `b-today-393-light.png` | `b-herstel-393-dark.png` | `b-dagen-393-dark.png` | |
| C Heat | `c-today-393-dark.png` | `c-today-393-light.png` | `c-herstel-393-light.png` | `c-dagen-393-light.png` | |

## 1. Critique of v4 Today first (Impeccable `critique`)

`⚠️ DEGRADED: single-context (delegated read-only run).` The Impeccable launcher is not vendored (`.claude/skills/
VENDORED.md`), so there was no `impeccable context` or `detect` (deterministic scan unavailable, nothing scanned). I ran
Assessment A by hand on `../v4/app-shots/today-393-{light,long-light,long-dark}.png` and `herstel-393-long-light.png`
with the rubric (`critique-rubric.md`). No snapshot is stored and no questions were asked.

**Design specificity:** the type and the copy belong to this product. The rest could belong to any calm notes or
finance app. Stone canvas, white panels, black pills: nothing says sport, and nothing says "today is different from
yesterday".

| # | Heuristic | Score | Key issue (next point) |
|---|---|---|---|
| 1 | Visibility of system status | 3 | Freshness is clear; the day state is only a 36 px grey stair (F1 → 4) |
| 2 | Match with the real world | 4 | Plain Dutch, the user's own words |
| 3 | User control | 3 | Fine; not a colour question |
| 4 | Consistency and standards | 2 | Primary, link, selected tab and text are all the same ink, so nothing marks "you can act here" (F2 → 3) |
| 5 | Error prevention | 3 | n/a for colour; check-in starts unanswered |
| 6 | Recognition over recall | 2 | Domains are 8 px dots, and Eten/Gewicht have no domain mark at all (F3 → 3) |
| 7 | Flexibility | 3 | Coach and Zelf invullen both offered |
| 8 | Aesthetic and minimalist | 2 | Tidy but flat: every tier has the same weight below the hero (F4, F5 → 3) |
| 9 | Error recovery | 3 | Not in view |
| 10 | Help | 3 | Inline jargon help ("hoe soepel je hart varieert") is good |
| **Total** | | **28/40** | Good structure, no energy |

**Top 5 findings (v4 Today):**
1. **F1 (P1) The most important fact has the weakest signal.** "Rustige dag" is the morning's answer. It is drawn in
   the same ink as the date line, and its only marker is a small grey stair. A Rustdag and a "Goed om te gaan" day look
   the same at a glance.
2. **F2 (P1) Nothing marks an action.** The primary ("Vertel het de coach") is a black pill, the selected tab is a
   grey pill, and links ("Je week", "Zelf invullen") are bold black text. It reads as a wireframe, which is the owner's
   "niet af".
3. **F3 (P2) The domain hues exist, but only below glance size.** Five tuned hues show up as 8 px dots and 2 pt lines.
   Eten and Gewicht are plain stone tiles, and the Herstel cards are three identical white boxes told apart by a 9 px
   mark.
4. **F4 (P2) Below the hero, every tier has the same weight.** The plan card, the check-in, the coach field and the
   answers panel are all white rounded boxes on stone. The "Vooral door …" line that explains the verdict sits under the
   coach field, far from the verdict.
5. **F5 (P2) The mood is the opposite of the brief.** Warm grey plus ink reads as a calm wellness journal. There is no
   peak moment, and the grey "je normaal" bands look like disabled areas.

Persona red flags: *Casey, distracted mobile user:* a three-second glance at 07:15 shows no state. *Sam, accessibility
user:* contrast is excellent, and colour is (correctly) never the only carrier. Nothing to lose here; v5 keeps both.

## 2. What every direction shares (so the owner compares colour only)

- **Same roles, same names** (`tokens.py` docstring): neutrals `bg surface surface2 hair edge ink ink2 ink3`; accent
  `accent on-accent accent-text accent-tint`; day `fill ink ink2 sig` per state; domain `<m>` + `<m>-tint` for `sleep hrv
  rhr bb load food weight`. `v5.css` has no hex value, only roles.
- **Four day states, not three.** The app has four calls (glossary: Rustdag · Rustige dag · Gewone dag · Goed om te
  gaan; stair 1–4). The brief's rustig/normaal/fit are the top three; Rustdag gets the calmest colour. Each direction
  has an **ordered ramp**: OKLab lightness rises with the step, so the order survives greyscale and colour blindness.
  The word and the stair shape are always there too. **No red in any ramp, and no "alarm" colour at the bottom.**
- **Domain colour beyond the chart (all directions):**
  - the Eten and Gewicht tiles are filled with `food-tint` / `weight-tint`; their header word, chevron and shape mark use
    the domain hue;
  - the answer rows' labels are in the domain hue;
  - **"je normaal" is the metric's own tint with dashed edges in the hue**, not grey;
  - the Herstel page header band is `hrv-tint`, and each card has a hue chip (tint square + shape);
  - the planned training has a `load-tint` chip, and "Zwaar" is in `load`.
  
  Two new shapes: Eten ⬣ (hexagon), Gewicht ▼.
- **Domain hues are shared by all three directions** (identity must not change with a theme). Light: `sleep #4145C4 ·
  hrv #00715F · rhr #AE2545 · bb #236018 · load #A84E00 · food #9A2A80 · weight #1C6590`; tints `#ECEBFF · #D9F3EC ·
  #FCE5EA · #E4F3D8 · #FDEAD6 · #F9E5F4 · #DFEFF8`. Dark: `#AEB0FF · #45DEC4 · #F2708A · #B5F08A · #FF9F45 · #F79BE2 ·
  #82CBF4`; tints `#23255A · #0D3B34 · #4A1823 · #1F3D12 · #46290A · #45193B · #0F3349`. On B's navy the dark values
  are lifted slightly (`DOMAIN_DARK_NAVY` in `tokens.py`). Versus v4: `bb` is darker in light mode and `load` is more
  orange, so the deuteranopia distance between them goes from 4.0 to 11.3 (light) and 10.6 (dark).
- **One accent-filled control per view** (the primary), plus the selected tab or sidebar item. Selected segments use a
  1.5 pt `accent-text` ring on `surface`, not a fill. The focus ring is `accent-text`. Note:
  `tools/screenshot.mjs` reports `d6Primary=0` because its D71 selectors don't know the mock's `.primary` class; I
  counted by eye (one per view).
- **Still banned:** gradients, glow and glass on content, emoji, green/red per metric, accent in plots, pill badges for
  state.

## 3. Direction A: Floodlight (recommended). Dark first.

**Mood:** a floodlit court at night. Near-black, one volt light, and the day's colour as a lit panel.

| Token | Dark (default) | Light | Use |
|---|---|---|---|
| `bg` · `surface` · `surface2` | `#0A0B0A` · `#161816` · `#212421` | `#F1F2EE` · `#FFFFFF` · `#E8EAE4` | canvas, panels, pressed/track |
| `hair` · `edge` | `#2C302C` · `#7F857F` | `#D9DCD5` · `#7A8078` | dividers · outlines |
| `ink` · `ink2` · `ink3` | `#F4F6F2` · `#BCC2BB` · `#9AA099` | `#0D0F0D` · `#4A4F49` · `#5E635D` | text |
| `accent` / `on-accent` | `#CBFF33` / `#0A0B0A` | `#0D0F0D` / `#CBFF33` | primary, selected tab |
| `accent-text` · `accent-tint` | `#CBFF33` · `#262E0E` | `#476400` · `#EEF8D2` | links, focus, selected segment ring · pressed wash |
| day `fill` / `sig` (Rustdag) | `#1E1838` / `#C59CFF` | `#ECE7FF` / `#8A2FB8` | hero panel / day word + stair |
| (Rustige dag) | `#111D3B` / `#5FA8FF` | `#E3ECFF` / `#2453C8` | |
| (Gewone dag) | `#082B2F` / `#4FE3EF` | `#D9F5F7` / `#006B77` | |
| (Goed om te gaan) | `#1F2B05` / `#CBFF33` | `#EAFDB8` / `#3D5900` | |
| day `ink` · `ink2` | per state, near white · tinted grey (dark); near black · tinted grey (light) | | headline · "Gereedheid", outline |

- **Day-colour rule:** the hero is a 26 pt rounded panel filled with `day-fill`. The day word (20 pt, 760) and a 52 × 26
  stair are in `day-sig`, and the headline is in `day-ink`. The ramp goes violet → blue → aqua → volt, so a "Goed om te
  gaan" day literally lights up in the brand colour. Only the hero carries the day colour; nothing else on the page
  changes with the day.
- **Light mode:** volt cannot be text on white (1.1:1), so the primary is **black with a volt label** (16.4:1), the
  selected tab is a black pill with a volt icon, and links use the olive `#476400`. The look stays sporty (think Nike
  volt on black) and does not need a second hue.
- **Theme story (the swap is 4 tokens per mode):** `accent`, `on-accent`, `accent-text`, `accent-tint`. Day ramp, domain
  hues and neutrals never change with a theme: meaning does not move. Light/dark is a separate axis (the whole neutral
  set). Shown themes:
  - **Volt** (default) `#CBFF33`;
  - **Flare** (dark `#FF7A1A` fill, `#FF8C3A` text; light `#B04A00` text, label `#FF8C3A` on black);
  - **Pulse** (dark `#FF4FA3` / `#FF6FB3`; light `#C2185F`, label `#FF6FB3` on black).
  
  Shots: `a-today-flare-393-dark.png`, `a-today-pulse-393-dark.png`.
- **Versus v4:** a brand accent exists; the hero carries the day; domain tiles and bands are tinted; the canvas goes
  from warm stone to green-black; the light canvas loses its warmth (`#F1F2EE`).
- **Risks:**
  - Flare's orange sits close to `load`, and Pulse's pink close to `food` and `rhr`. Acceptable only because the accent
    is never data: it appears on controls only, never in a plot, tile or band. If the owner wants zero overlap, offer
    Volt plus one theme.
  - Rustdag violet and Rustige dag blue are close for deuteranopes (ΔE 6.1 dark, 3.9 light). The word and the stair
    step carry it, and the two never appear side by side.
  - Dark-first fits a phone read at 07:15, but the web at a desk may prefer light. Both are composed.

## 4. Direction B: Track. Dark first, deep navy.

**Mood:** a running track under stadium light. Navy, electric blue for actions, coral for "now", and the day as a lane
of colour across the top of the screen.

| Token | Dark (default) | Light | Use |
|---|---|---|---|
| `bg` · `surface` · `surface2` | `#0A1130` · `#131B42` · `#1C2552` | `#F2F4FA` · `#FFFFFF` · `#E7EBF6` | |
| `hair` · `edge` | `#2A3463` · `#7C88B8` | `#D7DCEA` · `#74809F` | |
| `ink` · `ink2` · `ink3` | `#F3F5FF` · `#BAC2E2` · `#9AA3CA` | `#0A1130` · `#424B6C` · `#576084` | |
| `accent` / `on-accent` | `#3360F0` / `#FFFFFF` | `#2350F0` / `#FFFFFF` | primary, selected tab |
| `accent-text` · `accent-tint` | `#93B0FF` · `#1E2D6E` | `#2350F0` · `#E3EAFF` | |
| `coral` | `#FF6E5E` | `#D9412F` | "now" ring and marker in every chart; the coach glyph |
| day lane `fill` (both modes) | Rustdag `#3A2F96` · Rustige dag `#0B6670` · Gewone dag `#1D56C8` · Goed om te gaan `#FF6E5E` | same | white text on the first three; navy `#0A1130` on coral |

- **Day-colour rule:** a full-bleed lane runs from the status bar down through the date line and the verdict. It has
  straight sides, a rounded foot and two thin "lane lines" in `day-ink2`. The lane uses the same saturated fill in both
  modes: the lane is the brand moment.
- **Theme story:** the brand pair (`accent` 4 tokens + `coral`, 5 per mode). The lane ramp and the domains stay.
  Possible pairs: Track (blue + coral), Pitch (green + white), Indoor (violet + amber).
- **Versus v4:** navy instead of stone; coral replaces ink as "now" in charts; the hero becomes the screen's top band.
- **Risks:**
  - A coral "Goed om te gaan" can read as red/alarm to some people, the opposite of its meaning. This is the main
    reason B is not my pick.
  - The blue accent is next to a blue Gewone dag lane (the button sits below the lane, but the same hue family weakens
    both).
  - Navy dark-mode tints need more lift than on black, so B needs its own domain set (more tokens to maintain).

## 5. Direction C: Heat. Light first, poster blocks.

**Mood:** a sports poster. Warm white paper, and the day as a solid block of heat. **The accent is the day:** primary
button, selected tab and links take the day's colour (Oura-like "the app follows your body").

| Token | Light (default) | Dark | Use |
|---|---|---|---|
| `bg` · `surface` · `surface2` | `#FBF6F1` · `#FFFFFF` · `#F3ECE5` | `#120D0B` · `#1E1714` · `#2A211D` | |
| `hair` · `edge` | `#E6DDD4` · `#857A70` | `#382D28` · `#8E827A` | |
| `ink` · `ink2` · `ink3` | `#1A1210` · `#574B45` · `#6B5F58` | `#FBF4EF` · `#CABEB6` · `#A99D95` | |
| day `fill` = `accent` | Rustdag `#4B2A7B` · Rustige dag `#B01F6C` · Gewone dag `#FF6A1A` · Goed om te gaan `#FFC21A` | `#5A3592` · `#B8226F` · `#FF6A1A` · `#FFC21A` | hero block, primary, selected tab |
| day text = `accent-text` | `#5E3AA0` · `#B01F6C` · `#A94100` · `#7E5600` | `#C9AEFF` · `#FF86BF` · `#FF9A5C` · `#FFD15C` | links, focus |
| `on-accent` | white · white · `#1A1210` · `#1A1210` | same | |

- **Day-colour rule:** the hero is a solid 30 pt block, the verdict is bigger (35/37 phone, 54/55 wide), and the stair
  and word are in the block's ink. The ramp goes plum → berry → orange → sun, so heat rises with readiness.
- **Theme story:** the theme **is the ramp** (4 states × 5 tokens = 20 per mode): "Heat" (shown) or, for example,
  "Ocean" (navy → teal → cyan → lime). That is the heaviest swap of the three.
- **Versus v4:** the biggest change: the accent moves every day, and the hero is a colour block.
- **Risks:**
  - Consistency: the primary button is plum one day and yellow the next (heuristic 4). People learn controls partly by
    colour.
  - Berry/magenta for a *Rustige* dag does not feel calm.
  - The yellow button on the warm canvas is only 1.51:1 as a shape. Its label passes (11.4:1), but the button needs a
    1 pt `ink` edge on light.
  - Plum Rustdag on the dark canvas is 2.17:1 as a shape.

## 6. Measured contrast (WCAG 2.x, `tokens.py`, 2026-12-07)

All 398 required pairs pass (0 fails). Required: text 4.5:1 (including day words, links, button labels, domain labels
on their tints); graphics 3:1 (edges, domain marks on `bg`, coral). Key values:

| Variant | Pairs | `ink3`/`bg` | `edge`/`surface` | button label | `accent-text`/`bg` | day `sig`/`fill` (rust · rustig · gewoon · goed) | day `ink2`/`fill` | `<m>`/`<m>-tint` (sleep · hrv · rhr · bb · load · food · weight) | `<m>`/`surface` |
|---|---|---|---|---|---|---|---|---|---|
| Floodlight light | 69 | 5.46 | 4.05 | 16.39 | 6.04 | 5.49 · 5.63 · 5.45 · 7.32 | 8.14 · 7.77 · 6.82 · 8.69 | 6.23 · 5.10 · 5.57 · 6.57 · 4.77 · 5.81 · 5.38 | 7.31 · 5.95 · 6.67 · 7.61 · 5.59 · 6.96 · 6.34 |
| Floodlight dark | 69 | 7.38 | 4.73 | 16.80 | 16.80 | 7.70 · 6.76 · 9.71 · 12.72 | 10.62 · 10.77 · 10.62 · 11.24 | 7.05 · 7.39 · 5.16 · 9.11 · 6.51 · 7.38 · 7.42 | 8.89 · 10.62 · 6.34 · 13.43 · 8.75 · 9.13 · 10.03 |
| Track light | 62 | 5.60 | 3.94 | 6.04 | 5.49 | 10.36 · 6.67 · 6.53 · 6.73 | 7.37 · 5.47 · 5.06 · 5.55 | as Floodlight light | as Floodlight light |
| Track dark | 62 | 7.45 | 4.81 | 5.16 | 8.71 | 10.36 · 6.67 · 6.53 · 6.73 | 7.37 · 5.47 · 5.06 · 5.55 | 6.52 · 6.97 · 5.16 · 8.58 · 6.07 · 6.97 · 6.55 | 8.77 · 10.32 · 6.48 · 12.69 · 8.34 · 8.97 · 9.84 |
| Heat light | 68 | 5.75 | 4.19 | ≥ 6.44 (per day) | ≥ 5.68 (per day) | 10.96 · 6.44 · 6.44 · 11.41 | 7.93 · 5.11 · 5.01 · 6.82 | as Floodlight light | as Floodlight light |
| Heat dark | 68 | 7.30 | 4.73 | ≥ 6.01 | ≥ 8.65 | 8.90 · 6.01 · 6.44 · 11.41 | 6.44 · 4.98 · 5.01 · 6.82 | as Floodlight dark | ~ Floodlight dark |

Floodlight themes: Flare label/accent 7.56 (dark) · 8.31 (light), `accent-text`/`bg` 8.51 · 4.88; Pulse 6.48 · 7.49,
`accent-text`/`bg` 7.68 · 5.20. Informational (not a WCAG requirement, because the label identifies the control): accent
fill vs canvas 16.8 (A dark), the C Goed button 1.51 on light (see C risks).

**Deuteranopia** (OKLab ΔE ×100, Machado 2009 severity 1; v4 accepted ≥ 4 with shapes). Domain pairs that share a
chart (Herstel: hrv/rhr/bb; Today: load/hrv/sleep): all ≥ 6.0 light / ≥ 9.7 dark (hrv–rhr is the closest). Closest overall pairs: food–weight
4.4 light / 3.3 dark (they never share a chart; the hexagon and down-triangle carry them), hrv–food 4.9 / 4.2. Day ramps:
the fills rise in OKLab L in every direction (B 0.39 → 0.71, C 0.37 → 0.85). In A the panels are tints, so A depends on
the `sig` colour: neighbouring-step ΔE 3.9 / 14.5 / 13.7 (light) and 6.1 / 15.9 / 24.9 (dark).

## 7. Anti-patterns v5 deliberately relaxes (proposed text; the architect edits the standard)

| Today's rule (standard or v4) | Proposed replacement ("do" rule) |
|---|---|
| "Slate/near-black background with an orange/coral accent" | **Do** give the app one brand accent from `accent`, on a dark or light canvas: the primary button, the selected tab/sidebar item, links (`accent-text`) and focus, nothing else. A theme swaps only the four `accent*` tokens. **Don't** use the accent in a plot, a tile, a band or as a state. *(The old entry banned a generic palette; the new rule bans the generic use.)* |
| "Tinted alert boxes for routine information" | **Do** tint a surface only with a meaning token: the Today hero with `day-fill`, a domain tile, header band, chip or "je normaal" band with `<domain>-tint`. Routine status (synced, saved) stays untinted text; errors keep their own treatment. |
| v4 §2.4 metric hues: "never … backgrounds, state" | **Do** let a domain colour its own territory everywhere: tile fill `<m>-tint`, header word, chevron and shape `<m>`, chart line `<m>`, "je normaal" = `<m>-tint` with dashed `<m>` edges, the domain page's header band. **Don't** put a domain hue on another domain's surface, on buttons, links or focus. |
| v4 §6 "colour = identity, never verdict" | **Do** colour exactly one verdict per screen, the day call, with the ordered day ramp (fill + word + stair; the lightness rises with the step). Metrics keep identity colour only. |
| v4 §2.4 `ink` = "the one primary, selected tab, focus" | **Do** fill the one primary and the selected tab with `accent` and its label with `on-accent`; links and the selected-segment ring use `accent-text`. |
| v4 §2.4 `bg`/`surface`: "never state tints" | **Do** tint as above (the hero and domain surfaces). Still **never** gradients, glow or glass on content. |

Kept unchanged: green/red per metric; semantic colours as series colours; rainbow composite bars; pill badges;
decorative gradients and glow.

**New anti-patterns spotted (proposed `Standard entries:`):**
- "Colour present only as 8 px dots and 1–2 pt chart lines, while every surface, button and selection is neutral."
  It reads as grey: the palette exists below glance size. Generated UIs land here when every colour rule is a ban.
- "A day/readiness state shown as a coloured pill badge ('Rustig' chip) next to a neutral hero." It is the kit's
  status-chip default; colour the surface the verdict sits on.
- "An accent theme that also recolours meaning (day states, domain hues, chart lines)." It is the theme-picker
  default; meaning must not move when the user picks a colour they like.
- "A brand accent that equals a data hue on the same screen (an orange primary next to orange load bars) without
  saying which is which." Controls and data must be told apart by role, shape and position, not only by hue.

## 8. Recommendation

**A, Floodlight, dark first, with Volt as the default and Flare and Pulse as optional themes.**
- It is the most direct answer to "sportief en fel": volt on black is the sport-tech signal (WHOOP, Nike), and the
  stair motif becomes a lit sign.
- It also keeps three colour jobs apart:
  - the brand accent (controls only);
  - the day (one tinted hero);
  - the domains (their own tiles and bands).
  
  That makes a theme a clean four-token swap and leaves every contrast pair with margin (lowest required text pair
  4.77).
- B is a strong second if the owner prefers navy and a louder full-bleed day. C is the boldest, but its daily-changing
  accent costs consistency.

Before building: owner picks A/B/C and which themes; the lead writes the v5 delta to `system.md` §2 and the standard; then
web (CSS custom properties, already the shape of `tokens.css`) and app (`theme/Colors.kt`, `GcTheme` with a theme
parameter) in one batch. Increased-contrast sets (v4 had Light IC / Dark IC) are not done yet for v5.

## 9. Polish pass (Impeccable `polish`, on the mocks)

Fixed before hand-back:
- the tile number wrapped ("Nog 820 / kcal") → 24 pt, wdth 80, nowrap;
- the A/C hero verdict took four lines → hero bleeds 8 pt into the gutter, C 35/37;
- "Goed om te gaan" wrapped next to Gereedheid → 20 pt, nowrap;
- at 1180 the plan meta started a line with "· 90 min" (an existing anti-pattern) → the dot stays with "Zwaar".

Open, for the build round, not the colour choice:
- at 1180 "Gereedheid 66" sits at the end of the verdict column, not at the hero's edge;
- the dark `rhr` band is a large saturated area on Herstel (v4 §6 kept coloured area ≤ 30 % of a plot): consider 60 %
  of the tint there;
- the fold budget (v4 §4) is not re-measured: the A hero adds about 16 pt of padding.

Sources: research doc §2 (WHOOP brand guidelines, Oura 2025 redesign, Runna, Bevel, Apple Fitness), Impeccable
`colorize`/`bolder`/`polish`/`critique` (vendored, `e7a98f8`), WCAG 2.2 SC 1.4.3 / 1.4.11.
