# v4 proposal: visual & brand ("stone and ink")

- Author: visual & brand designer, Level 12 step 1. Scope: colour, type, surfaces, identity, motion. IA (v3 §3), words
  (v3 §9) and the ADR 0014 contract are unchanged. Delta on `../v3/system.md`; anything not named here stays v3.
- Mock (synthetic v3 story, zondag 22 november): `mock-visual/today.html` + `v4-visual.css`; shots
  `mock-visual/shots/today-{393,1180}-{light,dark}.png` (tool exit 0, no overflow). Today only.
- Contrast: WCAG 2.x relative luminance, script run 2026-11-23 on every pair below (values rounded down).

## 1. What is not beautiful today (v3 as built)

| # | Problem | Where |
|---|---|---|
| 1 | **Generic SaaS neutrals.** Cool blue-grey canvas `#ECEEF1` + white boxes + blue-black ink = an admin dashboard. Nothing says "this product"; it could be any 2022 settings screen. | every shot |
| 2 | **Bold soup.** Six weights 600–750 on one screen: the full Herstel line is bold ("HRV 41 ms, rusthartslag 56 en Body Battery 36"), healing part *and* word bold, labels 600, links bold. When everything is bold, nothing is first. | `app-shots/today-iphone-light.png` |
| 3 | **The verdict reads like a landing-page hero**: black sentence + grey sentence, same size, same weight band. That is the stock 2024 SaaS headline ("Ship faster. **Grey tail.**"). On iPad it also orphans ("…normaal / deze week."). | user iPad shot, `today-ipad-long-dark.png` |
| 4 | **Colour mass, not colour meaning.** Slaap's seven saturated `#2D5BD2` bars are the loudest object on Today, louder than the verdict. Presteren is **brown** in light (`#875F00`) and **lemon** in dark (`#F2C84B`): two identities for one domain. The five hues differ ~25 % in OKLCH lightness, so blue and red always shout and ochre always mutters. | `today-iphone-light` vs `today-iphone-long-dark`, user iPad |
| 5 | **The ragged box on wide.** One white panel, three columns of unequal height: Presteren and Slaap end in a half-empty white field, charts/captions/extras sit at three different heights (subgrid anti-pattern), and the panel runs into the screen edge. The single ugliest thing on the user's iPad. | user iPad, `today-ipad-long-dark.png` |
| 6 | **Four rounded boxes on phone Today** (answers, strip, Bij jou gezien, door): the uniform-card grid again, just taller. | `today-iphone-long-dark.png` |
| 7 | **Rules that look like UI glitches**: the 2 pt black rule left of Past/Liever niet reads as a text caret/blockquote; HealMini on iPad is a lone dotted circle with "ma" under it, floating; the stair glyph sits flush against "Rustige dag" (0 gap) and reads as a signal/battery icon at 34 pt. | user iPad shot |
| 8 | **Identity is duplicated, not built.** Sidebar shows the cairn twice (brand row and Vandaag row, 80 px apart). Otherwise no recognisable move: take the words away and it is any health dashboard. | user iPad, `today-ipad-long-dark.png` |
| 9 | **Dark = near-black `#0B0D10` + saturated yellow load**: drifts toward the banned "slate + warm accent" look. | `today-iphone-long-dark.png` |

## 2. Colour

**Principle:** neutrals carry the brand (the cairn's material: stone and ink); five metric hues carry data at **equal
perceived lightness**; **ink is the only interaction colour**. No new hue, no state tint, no green = good (v3 holds).

### 2.1 Neutrals "stone & ink" (OKLCH hue 80, chroma ≤ 0.012: warm-neutral grey, *not* cream, which is chroma 0.03+)

| Token | Light | Dark | Light IC | Dark IC | Use |
|---|---|---|---|---|---|
| `bg` | `#EEECE9` | `#0F0E0C` | `#EAE7E4` | `#030303` | canvas (stone) |
| `surface` | `#FFFFFF` | `#1B1917` | `#FFFFFF` | `#151412` | the one panel per tier, sidebar selection |
| `surface2` | `#F5F3F0` | `#262421` | `#F5F3F0` | `#201F1D` | pressed row, tab selection, segmented track |
| `hair` | `#DDDAD6` | `#32302C` | `#95928B` | `#6C6863` | hairlines (IC 3.11 / 3.33) |
| `band` | `#E9E6E1` | `#2D2B27` | `#E5E2DE` | `#2A2926` | "jouw normaal" |
| `edge` | `#83807A` | `#898680` | `#4B4742` | `#C1BDB7` | band edges, stair outline |
| `ink` | `#161310` | `#F3F1EE` | `#030303` | `#FFFFFF` | text, primary button, selection, "now" caps |
| `ink2` | `#514C46` | `#BEBAB3` | `#302D28` | `#DAD7D2` | secondary text |
| `ink3` | `#67635C` | `#9F9B94` | `#45423C` | `#C7C3BD` | tertiary, chevrons, axes |

| Pair | Light | Dark | Light IC | Dark IC |
|---|---|---|---|---|
| `ink` / `surface` | 18.51 | 15.55 | 20.62 | 18.41 |
| `ink2` / `surface` · / `bg` (verdict deck, because) | 8.49 · 7.20 | 9.07 · 9.98 | 13.71 · 11.13 | 12.83 · 14.37 |
| `ink3` / `surface` · `bg` · `band` | 5.97 · 5.07 · 4.80 | 6.34 · 6.97 · 5.11 | 10.01 · 8.13 · 7.75 | 10.49 · 11.76 · 8.29 |
| `edge` / `surface` · `band` (graphic) | 3.94 · 3.16 | 4.83 · 3.89 | 9.21 · 7.14 | 9.85 · 7.78 |
| `surface` / `bg` (panel visible without border) | 1.18 | 1.10 | 1.23 | 1.12 |

### 2.2 Metric hues: equal lightness (light OKLCH L 0.50 C 0.13; dark L 0.81 C 0.12; IC L 0.41 / 0.88)

| Token · shape | Light | Dark | Light IC | Dark IC | Light on surface · band | Dark on surface · band |
|---|---|---|---|---|---|---|
| `sleep` ■ (Slaap) | `#445DAD` | `#A8BFFC` | `#2F448B` | `#C8D7FD` | 6.15 · 4.94 | 9.62 · 7.75 |
| `hrv` ● (Herstel) | `#0D736A` | `#50DACB` | `#07564F` | `#85EDE0` | 5.71 · 4.59 | 10.21 · 8.23 |
| `rhr` ◆ | `#A03F40` | `#FDA5A7` | `#7F282B` | `#FDC8C9` | 6.40 · 5.14 | 9.28 · 7.48 |
| `bb` ▲ | `#40731A` | `#9FD283` | `#2A5800` | `#BBE7A4` | 5.70 · 4.58 | 10.03 · 8.09 |
| `load` ▮ (Presteren) | `#905100` | `#F2B366` | `#6E3C00` | `#FECE96` | 6.24 · 5.02 | 9.53 · 7.68 |

- **Every hue passes 4.5:1 as text and 3:1 vs `band`**, so marks never need opacity (v3 rule kept) and labels may take
  the hue where useful. IC all ≥ 6.5.
- **Equal lightness = equal voice.** No domain is louder by accident; the verdict (ink) is always the strongest mass.
  The old sleep blue was L 0.53 C 0.18 (loudest), old load L 0.50 C 0.11 but hue 85 (olive-brown).
- **Presteren: keep the amber family, fix it.** Amber = effort/heat is right and is the only warm hue among cool
  data; the fault was hue 85 (olive → mud) in light and lemon in dark. Move to **bronze `#905100` (h 62) / apricot
  `#F2B366` (h 70)**: one recognisable "warm effort" in both themes. Guard (anti-pattern "slate + orange"): amber is
  **only** a data colour, never a button, link, focus or selection; on dark it is pastel (L 0.81), never neon.
- **Colour-blind (deuteranopia, Machado 2009, ΔE OKLab×100).** The Today triad separates: sleep–hrv 12.5,
  hrv–load 12.0, sleep–load 24.0 (light; dark 7.3 / 13.6 / 20.9). rhr/bb/load collapse at equal lightness (1.9–4.6),
  as in v2: those only ever appear with their shape and a word (v2 rule, unchanged). Data-viz: confirm.

### 2.3 Roles (where each colour may appear)

| Role | Colour | Never |
|---|---|---|
| Canvas, structure | `bg`, `surface`, `hair` | gradients, glass in content, tints per state |
| Text hierarchy | `ink` → `ink2` → `ink3` | opacity for "muted" |
| Interaction (primary button, selected tab/sidebar, focus ring 2 pt + 2 pt `bg` gap, links) | **ink** | any metric hue |
| Data | the five metric hues, one per metric, with its shape | in text runs except the mark; in UI chrome |
| State/healing | ink SeverityMarks + words | colour |

**No accent hue for interaction**: every spare hue is taken by data (blue = sleep, so a blue link would read as a
sleep value). An ink capsule is unambiguous, passes 18:1, and keeps colour = data. Tappables are told by **form**
(capsule, chevron column, pressed `surface2`), see the interaction proposal.

## 3. Typography (Archivo variable: wght 100–900, **wdth 62–125**; we use the width axis on purpose)

| Role | Phone size/line | Wide ≥ 900 | Weight · width | Where |
|---|---|---|---|---|
| `verdict` (s1, headline) | 34 / 36 | 48 / 50 | 760 · **wdth 86** · −1.2 % track | Today h1 sentence 1 |
| `verdict-deck` (s2) | 34 / 36 | 48 / 50 | **440 · wdth 100 · ink** (not ink2) | "Beweeg vandaag licht." |
| `lede` | 28 / 32 | 36 / 40 | 760 · wdth 86 (+ 440 deck) | tab roots, spot, Cijfers |
| `answer-word` | 25 / 29 | 30 / 34 | 720 · wdth 90 | three words |
| `title` | 17 / 23 | 17 / 23 | 680 | strip head, card titles |
| `body` | 17 / 24 | 18 / 26 | 400 (bold 640) | because, sentences |
| `sub` | 15 / 21 | 15 / 21 | 400 / label 560 | answer lines, labels, Past |
| `foot` | 13 / 18 | 13 / 18 | 400 / 560 | door preview, meta |
| `caption` | 12 / 16 | 12 / 16 | 560 | chart labels (HTML/native text, never scaled SVG) |
| `num` | as context | | 640 · wdth 84 · tabular lining | every number |

- **Headline + deck** instead of black + grey: s1 condensed heavy, s2 book weight in full width and the **same ink**.
  Contrast comes from weight *and* width, not from greying the instruction (the instruction is the answer to "can I
  train?"; it must not look de-emphasised). Condensing s1 buys the 3 pt larger size at the same line length.
- **Weight budget: 400 · 560 · 640 · 720/760.** Bold (640) is for **one number or phrase per line**; healing parts 600,
  healing word 600; labels 560 in `ink2`; links 600. Kill 650/700/750 drift.
- **Balanced wraps**: web `text-wrap: balance` on verdict/lede/answer-word; Compose `LineBreak.Heading`. No orphans.
- **Fold**: mock 393 × 852 shows the Slaap word ending ≈ 757 pt (59 pt status bar) vs tab bar top ≈ 766: holds, 9 pt
  slack (v3 had 37). Budget: eyebrow margin 12 (was 18), verdict margin 6. If platform's bar is taller, cut s1 to 33.

## 4. Space, surfaces, shape

- **Grid** 4 pt; rhythm tokens **4 · 8 · 12 · 16 · 20 · 24 · 32 · 48 · 64**. Phone gutter **20** (iOS 26 margin), panel
  inset 16, answer rows 14/15. Above the fold gaps stay 12–20 (fold); **below the fold sections 32**.
  Wide: gutter 40, hero columns 7 : 4 with 48 gap, answers 3 equal columns with 28 inner padding, lower zone 2 × 56 gap.
- **One box per tier, no more.** Phone Today: **two** surfaces only: the answers panel and the question strip (a form).
  Bij jou gezien and the door become **flat on the canvas** between hairlines (`mock-visual/shots/today-393-light.png`).
- **Wide: the ledger, no box.** The three answers sit on the canvas under a **1.5 pt ink rule**, separated by 0.5 pt
  `hair` column rules, rows locked with **subgrid** (label · word · line · trend · extra · healing). Uneven content is
  now just canvas, not dead white; every chart, caption and extra lines up across (`today-1180-light.png`).
- **Radius**: panel **20** (phone; concentric with the 34 tab capsule at 16 inset), control 12, capsule buttons,
  marks 1.5. Wide ledger has no radius. **Elevation**: none in content; floating bars only (platform's material).
- **Past / Liever niet**: on wide a 0.5 pt `hair` left rule + 20 inset (not the 2 pt ink caret); labels 560 `ink2`.
- **Stair**: 10 pt gap to the word; wide 40 × 21.

## 5. Identity: signature moves (what makes it recognisable with the words removed)

1. **Stone & ink.** Warm-neutral greys from the cairn's material + an ink that is warm black (`#161310`), never
   blue-black. Icon: ink ground, `#F3F1EE` stones. No cream, no serif, no gradient.
2. **The headline-deck verdict.** Condensed heavy body sentence over a book-weight instruction, same ink, balanced.
   It is the app's voice: a newspaper front page about your body, not a score.
3. **The ledger on wide.** Three ruled columns under one ink rule, subgrid-aligned, like a well-set almanac page.
   Phone keeps one panel (iOS grouped idiom), wide drops it.
4. **Equal-voice data colour.** Five hues at one lightness; amber = effort is the only warm one.
5. **The cairn stacks, once.** The cairn is the **sync/refresh indicator**: three stones land bottom-up (3 × 120 ms,
   spring, light haptic on the top stone). It is a loading state, not a body state, so v3 "never encodes state"
   holds; it amends v3 §6 "no animation" only for this. Sidebar: cairn **only** on Vandaag; brand row on iPad dropped
   (the app is the brand), web keeps the wordmark "GarminCoach" in 720 wdth 90, one colour.

## 6. Motion and delight (restrained; all off or crossfade under Reduce Motion)

| Moment | Spec |
|---|---|
| Morning reveal (first open of a new `verdict` day only) | s1 then s2 rise 6 pt + fade, 320 ms `cubic-bezier(.2,.7,.2,1)`, s2 +60 ms; answers fade 200 ms after. Never on re-open. |
| Stair fill (same moment) | steps fill bottom-up to today's level, 80 ms per step. |
| Sync | cairn stacks (§5.5); verdict text crossfades 200 ms if it changed; no layout jump (reserved height). |
| Strip "Meegenomen" | check draws 240 ms + success haptic; height 200 ms ease-out (v3). |
| Press | row → `surface2` in 100 ms; capsule scales 0.97 (iOS spring response 0.3, damping 0.8). |

No loops, no confetti, no streak flames, no parallax, no glass in content (Apple: Liquid Glass is the control layer;
content is where the brand lives).

## 7. Anti-patterns this removes / guards (and proposed new entries)

Removes: uniform rounded boxes (§4), equal weight everywhere (§3 budget), single-edge heavy rule (Past caret),
unaligned side-by-side panels (ledger subgrid). Guards: slate + orange (amber data-only, pastel on dark).
**Proposed new entries:**
- "A two-sentence headline with the second sentence in grey at the same size (bold claim + grey tail)." The default
  hero of generated landing pages; it also de-emphasises the actionable half. Use weight/width contrast in one ink.
- "Data hues at unequal lightness, so one series (often a saturated blue) is the loudest thing on the screen." The
  kit palette default; colour mass outranks the headline. Balance hues in OKLCH lightness.
- "One container around columns of unequal height, leaving a half-empty white field." Drop the box or align rows.

## 8. For the debate (where I expect disagreement)

- **vs interaction**: I hold *ink-only* interaction; if they want an accent, it must not be a data hue (there is none left).
- **vs data-viz**: equal-lightness values are proposed for marks; bar width/mass is theirs. The `band` got warmer and
  lighter-contrast (`edge` vs `band` 3.16 light): check the IC band edge rule (v2 2 pt solid) still reads.
- **vs platform**: phone panel radius 20 and the cairn-as-refresh need native checks (Compose pull-to-refresh slot);
  the 9 pt fold slack depends on the real status/tab bar.

Sources: [Oura app redesign 2025](https://9to5google.com/2025/10/20/oura-app-redesign/) (biometric colour shifts:
we reject state tint), [Apple, Behind the Design: Gentler Streak](https://developer.apple.com/news/?id=3m0ht22s)
(familiar UX + own language), [Apple, Adopting Liquid Glass](https://developer.apple.com/tutorials/data/documentation/technologyoverviews/adopting-liquid-glass.md)
and [WWDC25 session 323](https://developer.apple.com/videos/play/wwdc2025/323/) (glass = control layer; brand lives in content).
