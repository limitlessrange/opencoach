# GarminCoach design system v5 "Floodlight" (delta on v4)

- **V5-3 (2026-12-08/09): colour VALUES are superseded** by `v5-3-floodlight-cobalt.md` §4 (neutrals, accent, the day
  ramp, the data tones, Flare/Pulse; source `tools/palette/check.py` + `v5-3-tokens.json`). The hex tables below (§2.3,
  §2.4, §2.6, §11) and `tokens.py` / `tokens.css` are the V5-2 record. The rules and roles in this file still hold,
  except where V5-3 §2 says otherwise (volt "Goed om te gaan", §2.1).
- **V5-3 §2.5 "Ink & volt" (owner, 2026-12-09) replaces the light Primary of §2.2, §2.7 and §12:** in light and light
  IC the Primary and the selected tab / sidebar item are an `ink` fill with the theme's hue as the label; no control
  draws the 1.5 pt `ink` edge any more. Pressed and disabled: V5-3 §2.5.

- **V5-2 delta (2026-12-08): §§11–17** turn the owner's decisions O1–O4 and the accepted audit findings 1–9
  (`audit-2026-12-08.md`) into rules. Where they change older text, that text is edited in place and marked "V5-2".
  §13 (Today order) supersedes v4 `today-goal.md` §1 "goal order" and the phone part of §4 sketches there.
- Status: **binding** (adopted by the lead 2026-12-07; standard changes §9 applied the same day). Delivery in batches:
  V5-1 colours on web + app with mode following the system and Volt only; V5-2 the Weergave/Kleur settings (backend
  `user_display`, web, app; needs an ADR delta). Lead rulings on §10: Q2 ship Flare and Pulse (owner welcomed themes);
  Q3 accept the system-tinted tab under P1. Q1 is the owner's (asked 2026-12-07).
  Owner chose direction A on 2026-12-07; the choice and the alternatives are
  in `directions.md`). It is a **delta on `../v4/system.md`**: IA, type, space, placement, motion, accessibility and
  the shell (v4 §§3–5, 7–9) still hold, except where this document names a change. Where the two differ, v5 wins.
- Decisions (lead, 2026-12-07):
  - **dark is the designed-first look**, and light has full parity. The *setting* defaults to following the phone
    (owner, 2026-12-07: follow the phone setting; §3, §10 Q1);
  - accent theme **Volt is the default**; **Flare** and **Pulse** are optional;
  - a theme swaps **only the 4 accent tokens** per mode;
  - the **four day states** use the ordered ramp, and colour **only the Today hero**.
- Source of every colour: `tokens.py` (run `python3 -I tokens.py` after any colour change, and `--pivot` for §2.6).
  The mock is `build.py` → `tokens.css`, `v5.css`, `a-*.html`, synthetic data (zondag 22 november 2026). The shots are
  in `shots/a-*.png`, and no page overflows (tool exit 0).
- Not measured on a device yet: the fold (§7) is measured on the mock only. `TodayFoldTest` decides.

## 1. What changes, in one screen

- **Canvas:** warm stone becomes green-black (`#0A0B0A`) by default. Light is a cool off-white.
- **Brand accent:** volt (`#CBFF33`), on the one primary, the selected tab/sidebar item, links and focus. In light mode
  it is the same volt fill with an ink label and a 1.5 pt ink edge (V5-2, owner O4; §12; *replaced by V5-3 §2.5: in
  light an ink fill with the hue as label, no edge*). Volt is for controls only:
  no data or state colour is volt (V5-2, O1).
- **Day colour:** the readiness call colours the Today hero. A tinted panel, with the day word and a bigger stair in
  the day's signal colour.
- **Domain colour:** each domain colours its own territory: Eten and Gewicht tiles, header words, icon chips, the
  domain page's header band, and "je normaal" in the metric's own tint.
- **Food and weight** become domains with a hue and a shape (⬣, ▼).
- **IC sets** are rebuilt: text 7:1, graphics 4.5:1.
- **Themes:** an appearance setting (mode + accent).
- **Unchanged:** everything else in v4.

## 2. Tokens

v4 §2 is replaced. **42 colour tokens per mode, 4 modes** (dark, light, dark IC, light IC), plus the accent themes
(4 tokens × 4 modes, per extra theme).
- **Removed:** `band`, `band-bg`, `edge-bg`. "Je normaal" is now the metric's tint (§5). Neutral bands (gap boxes, day
  rail, skeleton, the "geen verschil" zone) use `surface2` + `edge`. `edge` now passes 3:1 on `bg` in every mode, so
  the `-bg` twins have no job left.

### 2.1 Neutrals (hue ≈ 135, chroma ≤ 0.01: a cool, faintly green grey)

| Token | Dark (default) | Light | Dark IC | Light IC | Use |
|---|---|---|---|---|---|
| `bg` | `#0A0B0A` | `#F1F2EE` | `#000000` | `#ECEEE9` | canvas; `theme-color` |
| `surface` | `#161816` | `#FFFFFF` | `#111311` | `#FFFFFF` | the one panel per tier; sidebar; tab capsule |
| `surface2` | `#212421` | `#E8EAE4` | `#1C1F1C` | `#E3E6DF` | pressed/hover on `surface`, segmented track, neutral bands |
| `hair` | `#2C302C` | `#D9DCD5` | `#6B716A` | `#8E948C` | hairlines (decorative) |
| `edge` | `#7F857F` | `#7A8078` | `#C4CAC3` | `#4A4F48` | control outlines, neutral band edges, dashed goal line |
| `ink` | `#F4F6F2` | `#0D0F0D` | `#FFFFFF` | `#000000` | text, "now" in charts, SeverityMarks |
| `ink2` · `ink3` | `#BCC2BB` · `#9AA099` | `#4A4F49` · `#5E635D` | `#DDE2DC` · `#C9CEC8` | `#2C302B` · `#3E433D` | secondary · tertiary, chevrons, axes |

### 2.2 Accent (the only tokens a theme swaps)

| Token | Dark | Light | Dark IC | Light IC |
|---|---|---|---|---|
| `accent` (fill) | `#CBFF33` | `#CBFF33` | `#CBFF33` | `#CBFF33` |
| `on-accent` (label on the fill) | `#0A0B0A` | `#0D0F0D` | `#000000` | `#000000` |
| `accent-text` (links, focus ring, selected-segment ring) | `#CBFF33` | `#476400` | `#D6FF5C` | `#344A00` |
| `accent-tint` (pressed wash on accent things, `::selection`) | `#262E0E` | `#EEF8D2` | `#2B350C` | `#E6F3C2` |

V5-2: light and light IC were an ink fill with a volt label. In light modes every accent fill also draws a 1.5 pt
`ink` edge (§12); that edge is a rule, not a token, so the count stays 42.

Themes (the same four tokens; dark / light / dark IC / light IC; V5-2: light follows O4 as Volt does):
- **Flare:**
  - `accent` `#FF7A1A` / `#FF7A1A` / `#FF8C3A` / `#FF8C3A`;
  - `on-accent` `#0A0B0A` / `#0D0F0D` / `#000000` / `#000000`;
  - `accent-text` `#FF8C3A` / `#B04A00` / `#FFAA70` / `#833700`;
  - `accent-tint` `#33200F` / `#FDE9D9` / `#3A240F` / `#FCE3CF`.
- **Pulse:**
  - `accent` `#FF4FA3` / `#FF4FA3` / `#FF6FB3` / `#FF6FB3`;
  - `on-accent` `#0A0B0A` / `#0D0F0D` / `#000000` / `#000000`;
  - `accent-text` `#FF6FB3` / `#C2185F` / `#FF9ACB` / `#921046`;
  - `accent-tint` `#36142A` / `#FCE4EF` / `#3D1630` / `#FADCE9`.

### 2.3 Day ramp (Today hero only; order = OKLab lightness of the signal in dark)

| State (stair) | Token | Dark | Light | Dark IC | Light IC |
|---|---|---|---|---|---|
| Rustdag (1) | `day-rust-fill` · `-ink` · `-ink2` · `-sig` | `#1E1838` · `#F4F2FF` · `#CFC8F2` · `#A96BFF` | `#ECE7FF` · `#160F33` · `#463E66` · `#8E1F9E` | `#160F2E` · `#FFFFFF` · `#E2DCFF` · `#B98CFF` | `#ECE7FF` · `#000000` · `#2E2650` · `#6A0F78` |
| Rustige dag (2) | `day-rustig-*` | `#111D3B` · `#F1F5FF` · `#C3D0F0` · `#6FB5FF` | `#E3ECFF` · `#0B1733` · `#3B4766` · `#2A5FD6` | `#0A1530` · `#FFFFFF` · `#D8E3FF` · `#9CCBFF` | `#E3ECFF` · `#000000` · `#253250` · `#1A3FA0` |
| Gewone dag (3) | `day-gewoon-*` | `#082B2F` · `#EFFCFD` · `#B9E0E3` · `#5DE5F2` | `#D9F5F7` · `#04262A` · `#33585C` · `#006B77` | `#032226` · `#FFFFFF` · `#D2F1F3` · `#7BEDFB` | `#D9F5F7` · `#000000` · `#1E4044` · `#00505A` |
| Goed om te gaan (4) | `day-goed-*` | `#09291B` · `#EAFFF4` · `#B5E0CA` · `#7CFE9E` | `#DFFAE9` · `#062114` · `#2B543E` · `#0D6332` | `#05200F` · `#FFFFFF` · `#D2F2E0` · `#B5FEC4` | `#DFFAE9` · `#000000` · `#1C3B2A` · `#074A24` |

V5-2 (2026-12-08): Goed om te gaan is **emerald** (O1; it was the volt accent in dark); Gewone dag's dark and dark IC
`sig` moved a little lighter and bluer (`#4FE3EF` → `#5DE5F2`, `#7DEEF6` → `#7BEDFB`) to get away from HRV and to
keep the ladder's steps even. Light and light IC Gewone dag are unchanged. Derivation and numbers: §11.

Roles:
- `fill`: the hero panel;
- `ink`: the verdict sentences;
- `ink2`: "Gereedheid", its chevron and the stair outline;
- `sig`: the day word and the stair fill.

### 2.4 Domain hues and tints (identity; the shape always goes with the hue)

| Domain · shape | Dark `<m>` · `<m>-tint` | Light | Dark IC | Light IC |
|---|---|---|---|---|
| `sleep` ■ Slaap | `#AEB0FF` · `#23255A` | `#4145C4` · `#ECEBFF` | `#CFD0FF` · `#1C1E48` | `#2B2F9A` · `#ECEBFF` |
| `hrv` ● Herstel | `#45DEC4` · `#0D3B34` | `#00715F` · `#D9F3EC` | `#8AF2DE` · `#0A2F2A` | `#00513F` · `#D9F3EC` |
| `rhr` ◆ | `#F2708A` · `#3D1C23` | `#AE2545` · `#FCE5EA` | `#FFAABB` · `#33171D` | `#82132D` · `#FCE5EA` |
| `bb` ▲ Body Battery (V5-2: gold) | `#FCCC4C` · `#342E08` | `#8D630A` · `#FAF4C2` | `#FED33F` · `#272201` | `#6A4C06` · `#FAF4C2` |
| `load` ▮ Presteren (V5-2 r2: light, light IC deeper) | `#FF9F45` · `#46290A` | `#8F3B06` · `#FDEAD6` | `#FFC88A` · `#382108` | `#6A2903` · `#FDEAD6` |
| `food` ⬣ Eten (new) | `#F79BE2` · `#45193B` | `#9A2A80` · `#F9E5F4` | `#FCC2EE` · `#37142F` | `#741A60` · `#F9E5F4` |
| `weight` ▼ Gewicht (new) | `#82CBF4` · `#0F3349` | `#1C6590` · `#DFEFF8` | `#7FD8F5` · `#0C2A3C` | `#0F4868` · `#DFEFF8` |

Changed after `directions.md`:
- Rustdag and Rustige dag `sig` (deuteranopia, §4);
- the dark `rhr-tint` `#4A1823` → `#3D1C23`: less chroma, so the Rusthartslag band no longer reads as a red block;
- `weight` dark IC (it collided with `sleep`);
- V5-2: `bb` green → gold in all 4 modes (O1: green now means "Goed om te gaan", volt means "control"). In
  `tokens.py` this is `BB_GOLD` / `DOMAIN_A`; the archived directions B and C keep the green;
- V5-2 round 2: light and light IC `load` deeper and redder (`#A84E00` → `#8F3B06`, `#753500` → `#6A2903`), so the
  light golds can be bright (`LOAD_A`; §11.2).

### 2.5 Colour-blindness check (deuteranopia; OKLab ΔE ×100, Machado 2009 severity 1; v4 accepted ≥ 4 with shapes)

| Mode | Closest domain pairs (none of these share a chart) | Day `sig` neighbours rust–rustig · rustig–gewoon · gewoon–goed | `sig` lightness rust → goed |
|---|---|---|---|
| Dark | food–weight 3.3, sleep–weight 3.8, hrv–food 4.2 | 11.6 · 12.4 · 14.5 | 0.663 → 0.757 → 0.853 → 0.900 |
| Light | food–weight 4.4, hrv–food 4.9, rhr–load 5.8 | 9.0 · 15.5 · 9.8 | (dark text on pale fills; not ordered) |
| Dark IC | hrv–food 2.6, sleep–food 3.4, sleep–weight 3.8 | 11.5 · 6.8 · 11.6 | 0.730 → 0.828 → 0.884 → 0.934 |
| Light IC | food–weight 3.7, rhr–load 4.1, hrv–rhr 4.8 | 6.8 · 12.5 · 8.1 | (as light) |

(V5-2 values; `python3 -I tokens.py`. The changed tones against what they meet: §11.3, `--v52`.)

Pairs that do share a chart (Herstel: hrv, rhr, bb; Today minis: load, hrv, sleep): ≥ 6.0 light, ≥ 10.7 dark, ≥ 6.0
dark IC, ≥ 4.8 light IC. The low pairs are food/weight against the metrics: they never share a plot, and each always has its own
shape and word. In dark mode the day ramp's signal rises in lightness with the step, so the order survives greyscale.
V5-2 makes that a checked rule: in dark and dark IC each step rises by **≥ 0.04 OKLab L** (`LADDER_STEP`), and
`tokens.py` counts a smaller step as a FAIL.

### 2.6 Measured contrast (WCAG 2.x, `python3 -I tokens.py --pivot`, V5-2 2026-12-08; 0 fails of 276 required pairs, 0 ladder fails)

Need: text 4.5 (IC 7), graphics 3 (IC 4.5). "info" rows are not a WCAG requirement.

| Pair | Dark | Light | Dark IC | Light IC | Need (normal · IC) |
|---|---|---|---|---|---|
| ink / surface | 16.42 | 19.24 | 18.67 | 21.00 | 4.5 · 7 |
| ink / bg | 18.13 | 17.11 | 21.00 | 17.97 | 4.5 · 7 |
| ink2 / surface | 9.84 | 8.38 | 14.21 | 13.42 | 4.5 · 7 |
| ink2 / bg | 10.86 | 7.45 | 15.99 | 11.49 | 4.5 · 7 |
| ink3 / surface | 6.68 | 6.14 | 11.68 | 10.12 | 4.5 · 7 |
| ink3 / bg | 7.38 | 5.46 | 13.15 | 8.66 | 4.5 · 7 |
| ink3 / surface2 | 5.87 | 5.07 | 10.42 | 8.02 | 4.5 · 7 |
| edge / surface | 4.73 | 4.05 | 11.18 | 8.39 | 3 · 4.5 |
| edge / bg | 5.22 | 3.60 | 12.58 | 7.18 | 3 · 4.5 |
| on-accent / accent (button label) | 16.80 | 16.39 | 17.89 | 17.89 | 4.5 · 7 |
| Primary edge (`ink`, 1.5 pt) / accent fill · bg (light only, V5-2) | – | 16.39 · 17.11 | – | 17.89 · 17.97 | 3 · 4.5 |
| accent-text / surface (links, focus) | 15.21 | 6.79 | 16.28 | 9.88 | 4.5 · 7 |
| accent-text / bg | 16.80 | 6.04 | 18.32 | 8.46 | 4.5 · 7 |
| accent / bg (tab pill vs canvas; info) | 16.80 | 1.04 | 17.89 | 1.00 | – (light: the edge carries it) |
| ink / accent-tint | 13.05 | 17.40 | 12.98 | 17.96 | 4.5 · 7 |
| [flare] on-accent / accent | 7.56 | 7.38 | 9.06 | 9.06 | 4.5 · 7 |
| [flare] accent-text / surface · bg | 7.71 · 8.51 | 5.49 · 4.88 | 9.99 · 11.24 | 8.36 · 7.16 | 4.5 · 7 |
| [flare] ink / accent-tint | 14.26 | 16.34 | 14.59 | 17.03 | 4.5 · 7 |
| [pulse] on-accent / accent | 6.48 | 6.32 | 8.18 | 8.18 | 4.5 · 7 |
| [pulse] accent-text / surface · bg | 6.95 · 7.68 | 5.85 · 5.20 | 9.54 · 10.74 | 8.81 · 7.54 | 4.5 · 7 |
| [pulse] ink / accent-tint | 14.97 | 16.02 | 15.49 | 16.48 | 4.5 · 7 |
| day rust: ink · ink2 · sig / fill | 15.28 · 10.62 · 5.02 | 15.16 · 8.14 · 6.14 | 18.39 · 13.94 · 7.23 | 17.44 · 11.56 · 8.93 | 4.5 · 7 |
| day rustig: ink · ink2 · sig / fill | 15.24 · 10.77 · 7.71 | 14.95 · 7.77 · 4.78 | 18.06 · 14.06 · 10.66 | 17.71 · 10.73 · 7.83 | 4.5 · 7 |
| day gewoon: ink · ink2 · sig / fill | 14.33 · 10.62 · 9.99 | 13.95 · 6.82 · 5.45 | 16.66 · 13.97 · 12.18 | 18.35 · 9.80 · 8.00 | 4.5 · 7 |
| day goed: ink · ink2 · sig / fill | 14.96 · 10.77 · 12.29 | 15.37 · 7.78 · 6.67 | 17.21 · 14.36 · 14.70 | 18.99 · 11.11 · 9.43 | 4.5 · 7 |
| sleep / surface · tint · bg | 8.89 · 7.05 · 9.81 | 7.31 · 6.23 · 6.50 | 12.55 · 10.63 · 14.12 | 10.63 · 9.06 · 9.10 | 4.5 (bg 3) · 7 (bg 4.5) |
| hrv / surface · tint · bg | 10.62 · 7.39 · 11.73 | 5.95 · 5.10 · 5.29 | 14.08 · 10.90 · 15.84 | 9.34 · 8.00 · 7.99 | same |
| rhr / surface · tint · bg | 6.34 · 5.37 · 7.00 | 6.67 · 5.57 · 5.93 | 10.42 · 9.15 · 11.72 | 10.10 · 8.43 · 8.64 | same |
| bb / surface · tint · bg (V5-2 gold) | 11.80 · 9.01 · 13.03 | 5.35 · 4.79 · 4.76 | 12.98 · 11.10 · 14.60 | 7.93 · 7.09 · 6.78 | same |
| load / surface · tint · bg (V5-2 r2) | 8.75 · 6.51 · 9.67 | 7.51 · 6.41 · 6.68 | 12.34 · 9.99 · 13.88 | 10.87 · 9.28 · 9.31 | same |
| food / surface · tint · bg | 9.13 · 7.38 · 10.08 | 6.96 · 5.81 · 6.19 | 12.52 · 10.81 · 14.09 | 10.20 · 8.52 · 8.73 | same |
| weight / surface · tint · bg | 10.03 · 7.42 · 11.08 | 6.34 · 5.38 · 5.64 | 11.59 · 9.24 · 13.04 | 9.78 · 8.31 · 8.37 | same |
| ink / `<m>`-tint (lowest of 7) | 11.41 (hrv) | 16.07 (rhr) | 14.45 (hrv) | 17.53 (rhr) | 4.5 · 7 |
| ink2 / `<m>`-tint (lowest of 7) | 6.84 (hrv) | 7.00 (rhr, food) | 11.00 (hrv) | 11.21 (rhr, food) | 4.5 · 7 |

Lowest required pairs (V5-2 r2): text, Rustige dag `sig` on its fill light 4.78 and `bb` on `bb-tint` light 4.79;
graphics, `edge` on `bg` light 3.60. `surface` vs
`bg` and `hair` carry nothing on their own (as in v4).

### 2.7 Colour roles: where each colour goes (replaces v4 §2.4; "do" rules)

| Colour | Do | Never |
|---|---|---|
| `bg` · `surface` · `surface2` · `hair` · `edge` | Canvas; one `surface` panel per tier; `surface2` for pressed, track and neutral bands; `edge` for every outline that matters | gradients, glass in content, alpha overlays |
| `ink` · `ink2` · `ink3` | All text not named below; "now" in charts; SeverityMarks; destructive verbs | opacity as "muted" |
| `accent` + `on-accent` | Fill **the one primary per view** and **the selected tab / sidebar item**; in light modes both draw a 1.5 pt `ink` edge (§12) | a second accent fill in the same viewport; plots, tiles, bands, state; a volt data or day colour (V5-2) |
| `accent-text` | Links and text buttons ("Je week ›", "Zelf invullen"); the focus ring (2 pt, offset 2); the selected-segment ring (1.5 pt on `surface`); the back chevron | body text, data, headings |
| `accent-tint` | Pressed/hover wash on accent things; `::selection` | panels |
| `day-*` | The Today hero only: panel `fill`, verdict `ink`, Gereedheid and outline `ink2`, day word and stair `sig` | anything outside the hero; charts; the tab bar; a pill badge |
| `<m>` | Its own marks, lines and bars; its label word ("Presteren", "Eten") and chevron in its tile; its end label; its icon chip glyph; the bold number in its take line | another domain's surface; buttons, links, focus, selection |
| `<m>-tint` | Its own tile fill (Eten, Gewicht), its chip, its domain page's header band, its "je normaal" band | another domain; generic boxes; routine status |
| system red | Inside native iOS confirmation sheets only | our own UI (it reads as `rhr`) |

The tab bar capsule stays `surface` with a `hair` ring. Only the selected item is filled.

## 3. Themes and modes: the mechanism

**Two independent axes plus the system's contrast setting:**
- **Mode** (setting "Weergave"): `Zoals het systeem` (default, owner 2026-12-07), `Donker`, `Licht`.
- **Accent** (setting "Kleur"): `Volt` (default), `Flare`, `Pulse`. It is shown as three swatch radios with their names.
- **Increase Contrast:** follows the system (iOS Accessibility, web `prefers-contrast: more`). It is never a separate
  in-app choice.
- Both settings live in Instellingen → Weergave, in the app and on the web (settings parity). They are per user.

A theme is the 4 accent tokens for the current (mode × contrast). Nothing else may differ between themes. That keeps
the meaning colours (day, domain, ink) the same for every user, so the screenshots, the explanations and the coach
copy stay valid.

**Web** (`frontend/app/globals.css`; describe-only, the implementer builds it):
- Tokens as custom properties with the names above (`--bg`, `--accent`, `--on-accent`, `--accent-text`,
  `--accent-tint`, `--day-rust-fill` …, `--sleep`, `--sleep-tint` …).
- Mode: `html[data-mode="dark"|"light"]`. When the setting is "Zoals het systeem", the attribute is absent and
  `@media (prefers-color-scheme)` picks the mode.
- IC: `@media (prefers-contrast: more)` inside each mode block.
- Theme: `html[data-theme="flare"|"pulse"]` blocks that set only the 4 accent properties, per mode and per IC (Volt =
  no attribute).
- Day: the hero element carries `data-day="rust|rustig|gewoon|goed"` and maps
  `--day-fill: var(--day-<s>-fill)` and so on locally, so the day never leaks out of the hero.
- `<meta name="theme-color">` = `bg` of the effective mode.
- Server-render both attributes from the user's setting (no flash). The mock's `tokens.css` is the shape to copy (it
  uses `data-dir`, which does not ship).

**Compose** (`mobile/ui/.../theme/Colors.kt`, `GcTheme.kt`):
- `GcColors` keeps one immutable data class per (mode × contrast): `Dark`, `Light`, `DarkIC`, `LightIC`.
  - fields: the 8 neutrals; `accent`, `onAccent`, `accentText`, `accentTint`; `day: DayColors(rust, rustig, gewoon,
    goed)`, each a `DayTone(fill, ink, ink2, sig)`; `sleep … weight` plus `sleepTint … weightTint`; `isDark`,
    `highContrast`;
  - drops `band`, `bandBg`, `edgeBg`.
- `enum class AccentTheme { Volt, Flare, Pulse }` with an `AccentColors(accent, onAccent, accentText, accentTint)`
  table per (theme × mode × contrast).
- `GcTheme(mode, accent, highContrast)` returns `base.copy(accent = …, onAccent = …, …)`. Only those four fields may
  differ.
- `dayTone(call)` maps the readiness call to a `DayTone`, used by `VerdictHeader` only.
- The settings are stored where the language setting is. The day colour needs no setting.

**iOS shell:**
- `AccentColor` (asset catalog) becomes `accent-text` for Volt per appearance (dark, light, dark IC, light IC).
- Flare and Pulse apply at runtime with `.tint(accentText)` on the `TabView` from the shared setting. The asset cannot
  switch per user.
- Selected tab: the system tints the selected item. Under P1 we accept the system look (tinted icon and label, no
  pill). Under P1b the capsule draws the `accent` pill.

## 4. Day-colour rule

- **Where:** the Today hero only (web and app), on phone and wide. It covers the day word, the stair, the verdict,
  "Gereedheid N ›" and, since 2026-12-16 (owner's yes), **one reason line** under the verdict (ADR 0014 S31). V5-2: "Past / Liever niet" is **never** inside the hero, also not on wide; it lives in the why
  card (§13.2).
- **How:** a panel with radius 24, filled with `day-<s>-fill`:
  - phone: bleeds 8 pt into the gutter, padding 6 / 14 / 16 (top / sides / bottom);
  - wide: radius 26, padding 22 / 32 / 32.
  - The day word is 20 pt, 760, wdth 88, nowrap, in `sig`.
  - Between the day word and "Gereedheid N ›" at least **12** (2026-12-24, #309). Where they do not fit side by side with that gap,
    "Gereedheid N ›" goes to its own line under the day word, on the same left edge; at an accessibility size it always stands there.
  - The stair is **52 × 26** (v4: 36 × 18), filled to its step in `sig`, outline 1.2 pt `ink2`.
  - The verdict uses `day-<s>-ink`, with the same sizes as v4 §3.
  - The reason line (2026-12-16; picture `docs/design/ux/shots/2026-12-16-vandaag-keuze-1-2640-light.png`): 15 px / pt, `ink2`, the
    movers or the values that are named in `ink` 600, " ›" in `ink2`; no metric marks, so no data hue enters the day panel.
    The whole line is one target of ≥ 44, its extra height taken from the space around it (the hero grows 30 px for a one-line
    reason at 390). It wraps, never truncates. Focus ring = `day-<s>-ink`. Phone and wide alike, in the same place: right under
    the verdict.
- **Wide:** the eyebrow row (day word left, Gereedheid right) spans the **full hero width**; the verdict sits under it
  at `max-width: 16ch`. V5-2 removes the 7 : 4 grid (verdict | Past / Liever niet): the hero is the left column's
  first block (§14; `shots/a-today-1180-dark.png`).
- **Always three carriers:** colour, the word, and the stair step. No red in the ramp, and the bottom of the ramp
  (Rustdag, violet) is calm, not alarming.
- **Deuteranopia:** Rustdag and Rustige dag are now 11.6 (dark) / 9.0 (light) apart (was 6.1 / 3.9): Rustdag's signal
  moved toward magenta-violet and down in lightness, and Rustige dag's toward a lighter sky. Even where colour alone
  could not separate them, it would not need to:
  - the two states never appear side by side (one call per day);
  - the word differs in its first syllable;
  - the stair differs by a full filled step.
- **Pending day** (no call yet): the v4 pending treatment on `surface`, no day colour; the panel appears when the call
  arrives. Lead ruling 2026-12-07 (V5-1 review): on both platforms the no-call hero is a neutral `surface` panel with
  the SAME padding and radius as the day panel, so nothing shifts when the call arrives; only the fill changes.
- **Body Battery training blocks** (lead ruling 2026-12-07): `bb-tint`, as on mobile; Body Battery colours its own
  chart (§5), so the web moves from `surface2` to `bb-tint` (V5-2: the gold tint).
- **Motion:** v4 §7 unchanged; the panel does not animate its colour.

## 5. Domain-colour rule (food ⬣ and weight ▼ included)

- A domain = `sleep` (Slaap & stress), `hrv` (Herstel), `rhr`, `bb`, `load` (Presteren / training), `food` (Eten),
  `weight` (Gewicht). Each has a hue `<m>`, a tint `<m>-tint` and a shape.
  - New shapes: **⬣ hexagon** for Eten, **▼ down-triangle** for Gewicht (▲ stays Body Battery).
  - Shapes are drawn (SVG / Compose paths), never typed characters.
- **Tiles** (Eten, Gewicht on Today; any future domain tile):
  - fill `<m>-tint`; header row = shape + word + chevron in `<m>` (15 pt, 700);
  - numbers in `ink`; secondary text in `ink2`;
  - a progress bar's track is `surface` and its fill `<m>`; a trend line is `<m>`; the goal line is dashed `ink3`.
- **Answer rows** (Presteren, Herstel, Slaap & stress): the label row (shape + word) in `<m>`; the word and line in ink
  as v4. The panel stays `surface`.
- **Domain pages** (Herstel, Slaap, Presteren, Eten, Gewicht): a full-bleed header band in `<m>-tint` holds the eyebrow
  (shape + word in `<m>`) and the lede (ink). Cards stay `surface`:
  - each card title gets a 30 × 30 chip (`<m>-tint`, radius 9) with the shape in `<m>`;
  - the take line's bold number is in `<m>`.
- **Planned training:** a 44 × 44 chip in `load-tint` with the sport glyph in `load`; the intensity word and its mini
  stair in `load`.
- **Never** colour another domain's surface, and never put a domain hue on a control.

## 6. Chart grammar: changes to v4 §6

Rules 1, 3, 5, 7, 9–12 stay. Changed:
- **§6.2 ink budget:** "coloured area ≤ 30 % of the plot" counts **data marks only**. The reference band uses the
  tint, which is a surface, not data. Lines 2 pt (detail 2.25), bars ≤ 9 pt phone / ≤ 16 pt wide.
- **§6.4 reference:** "je normaal" is the metric's **`<m>-tint` with 1 pt dashed edges in `<m>`** (was `band` /
  `edge`). The key swatch is the same (tint box with a dashed hue edge). "Nodig" stays a 1.5 pt `ink` rule.
- **§6.6 now:** unchanged in principle: the current point is the metric shape in `<m>` with a 2.5 pt `surface` ring
  and a 2 pt `ink` outline; the bar cap is 2.5 pt `ink`.
- **§6.8:** "colour = identity" now reads: **metric colour = identity; the day colour never enters a plot; the
  accent never enters a plot.** Slaap: short nights are solid `sleep` bars down from the ink "nodig" rule, and longer
  nights are small hollow `sleep-tint` bars with a `sleep` outline.
- **Effect strip:** the "geen verschil" zone is `surface2` (was `band-bg`); the metric's marks and the mean line are in
  the metric hue (mean 2.5 pt), and other days are hollow `ink3`.
- **Verloop band tracks:** each metric's normal is `<m>-tint` with dashed `<m>` edges; pain days keep no band.
- **Day rail:** "meestal weg" is a bracket of 1 `edge` above the usual days, its words in `ink2` above it, no fill (app 2026-12-22, web
  2026-12-24, #282; `p1-app-rulings.md` #91). The spot page's curve keeps its `surface2` band.
- **Grayscale card:** redo it for every changed mini. In IC the band edges are solid (as v4).

## 7. Fold: re-measured with the taller hero

V5-2: the order changed (§13); the items above the Primary and their sizes did not. §13.4 has the V5-2 estimate and
trim order; the amendment below still holds.

The fold rule in force is `TodayFoldTest` (R12 / ADR 0024 §2 D40, ADR 0027 N2):
- at the default text size, the date, the stair word, the plan, Eten, Gewicht and the check-in Primary end
  **≥ 8 pt above the tab bar**;
- iPhone 17: content 116 → tab bar 791, so the limit is 783 pt and **667 pt are available**;
- iPhone SE: 74 → 584, so the limit is 576 (the note exception applies there).

Mock measurement (`a-today.html` at 393, no coach note, `--eval`), from the date line top to the Primary bottom:

| Hero | Date top → Primary bottom | vs v4-style flat hero |
|---|---|---|
| v4-style (no panel) | 639 pt | — |
| v5 first draft (padding 12 / 20) | 671 pt | +32: over the iPhone 17 budget by 4 |
| **v5 binding (padding 6 / 16)** | **661 pt** | **+22: 6 pt slack** in mock terms |

- The mock is not the app (other paddings, no note), so `TodayFoldTest` is the gate.
- If it fails, trim in this order:
  1. hero padding 6 / 16 → 4 / 12 (−6);
  2. the eyebrow row: 44 → 36 visual with the 44 hit area kept by an inset (−8);
  3. verdict 33/35 → 32/34 (−2 a line).
- Do not drop the panel.
- On the iPhone SE with a note, the existing N2 exception stands.

**Amendment (design review V5-1, 2026-12-07): the trims as built are accepted.** `TodayFoldTest` measured the app, and
in goal order (Eten and Gewicht above the hero) the steps above were not enough. Binding for the fold-tight layout
(Compose `compact` / `dense`; the roomy layout keeps 6 / 16 and 12 / 10):
1. hero padding 4 top / 14 sides / **8 bottom** (step 1 named 12; the extra 4 pt were needed, and the verdict's line
   height still leaves about 20 pt of panel under the last baseline, enough to read as a panel, not a clipped box);
2. verdict 32 / 34 (step 3, taken before step 2: it keeps the 44 pt eyebrow row whole);
3. tile padding 6 top / 4 bottom (was 12 / 10) on Eten and Gewicht;
4. a tile's value stays on one line: the numeral steps down by 8 % while it wraps, **never below 70 %** of `stat`, and
   never at an accessibility size (the tiles then stack at full width and may wrap).
- Step 2 above (eyebrow 36 visual) stays unused and is the next trim, before anything else is cut.
- Not allowed as further trims: a smaller day word or stair (they carry the call), hero side padding under 14, or a
  tile value under 70 % (then the line, not the number, gives way: drop `line2` first, as D78 does).

## 8. What the implementers change (token count per platform)

| Item | Web (`globals.css`, `layout.tsx`, settings) | Compose (`Colors.kt`, `GcTheme.kt`) + iOS shell |
|---|---|---|
| Token names per mode | **42**: 8 neutrals + 4 accent + 16 day (4 × 4) + 14 domain (7 hues + 7 tints) | **42** fields (day as 4 `DayTone` × 4) |
| Names new vs v4 | 29: 4 accent, 16 day, `food`, `weight`, 7 tints | same |
| Names removed | 3: `band`, `band-bg`, `edge-bg` (callers move to `surface2`/`edge` or `<m>-tint`) | 3: `band`, `bandBg`, `edgeBg` |
| Values changed in kept names | 13: all 8 neutrals + the 5 v4 hues | same |
| Hex values to enter | **168** (42 × 4 modes) + **32** theme overrides (2 themes × 4 tokens × 4 modes) = **200** | **200**; plus the iOS `AccentColor` asset, 4 appearances |
| Settings | Weergave (mode) + Kleur (accent), per user; `data-mode` / `data-theme` server-rendered | the same two settings; `GcTheme(mode, accent, highContrast)`; `.tint()` in the shell |
| Components that read new roles | hero (`VerdictHeader`, `Glyphs` stair 52 × 26), tiles (Eten, Gewicht), answer labels, plan chip, primary/tab/sidebar, segmented ring, domain header band + card chips, all minis and detail charts | the same in `V3.kt`, `TodayScreen.kt`, `Pages.kt`, `Charts.kt`, `Navigation.kt` (P1b) |
| Tests | screenshot 360/1440/3440 × light/dark (+ one `data-theme` shot); vitest for the settings radio groups | snapshots (dark default!), `TodayFoldTest` (§7), a test that themes differ only in the 4 accent fields |

## 9. Standard changes (exact text for `agent-os/standards/frontend/design-anti-patterns.md`; the lead applies them)

**Replace** the line "- Slate/near-black background with an orange/coral accent (our current palette)." with:

> - An accent used as decoration: the brand colour on headings, chart lines, tiles or "state", or more than one
>   accent-filled control in a view. Generated palettes spray the accent everywhere. Fill only the one primary and the
>   selected tab/sidebar item with `accent`; links, focus and the selected-segment ring use `accent-text`; the accent
>   never enters a plot. A theme swaps only the four `accent*` tokens (`docs/design/v5/system.md` §2.2, §3).

**Replace** the entry "- Tinted alert boxes for routine information (a green "OK" box, a coloured "last synced" box).
Generic component-library output, and it dilutes the boxes that matter (errors)." with:

> - Tinted boxes that mean nothing: a coloured "OK", "last synced" or "tip" box. Generic component-library output, and
>   it dilutes the surfaces that do mean something. Tint a surface only with a meaning token: the Today hero with
>   `day-<state>-fill`; a domain's own tile, chip, page header band or "je normaal" band with `<domain>-tint`.
>   Routine status stays untinted text; errors keep their own treatment.

**Replace** "- Emoji, decorative gradients, glow, glassmorphism." with:

> - Emoji, decorative gradients, glow, glassmorphism. Colour surfaces are flat fills (the day panel, domain tints),
>   never a gradient or a glow, and the volt accent never gets a halo.

**Replace** "- Green/red "better/worse" colouring on every metric regardless of whether direction matters." with:

> - Green/red "better/worse" colouring on every metric regardless of whether direction matters. Colour exactly one
>   verdict per screen, the day's call, with the ordered day ramp (fill + word + stair step); metrics keep their
>   identity colour whatever their value.

**Add** (dated 2026-12-07, v5 colour round, `docs/design/v5/`):

> - Colour present only as 8 px dots and 1–2 pt chart lines, while every surface, button and selection is neutral. It
>   reads as grey: the palette exists below glance size. It is what a rule set made only of bans produces. Give each
>   colour a job at glance size: the accent on the primary and selected tab, the day colour on the hero, each domain's
>   tint on its own tiles and bands.
> - A day/readiness state shown as a coloured pill badge ("Rustig" chip) next to a neutral hero. The kit's status-chip
>   default. Colour the surface the verdict sits on, and keep the word and the stair with it.
> - An accent theme that also recolours meaning (day states, domain hues, chart lines). The theme-picker default; the
>   user picks a colour they like and the charts change their meaning. A theme swaps only the four `accent*` tokens.
> - A brand accent equal to a data hue on the same screen (an orange primary beside orange load bars) with nothing else
>   telling them apart. Controls and data must differ by role, shape and position: the accent only fills controls,
>   data hues only draw data.

Unchanged on purpose: "Semantic colours (good/warn/bad/accent) reused as series colours" (the day ramp is one verdict,
not a series palette), "Pill badges for everything", "A rainbow composite bar". The "Tinted alert boxes" entry wraps
over two lines in the standard; replace both lines.

## 10. Open questions for the owner

1. **Answered by the owner, 2026-12-07: follow the phone's setting** (default `Zoals het systeem`). Original question:
   **Start in dark for everyone, or follow the phone's setting?** The lead's decision says dark is the default. For a
   new user, do we show "Donker" even when the phone is in light mode? My proposal: yes, with "Zoals het systeem" one
   tap away.
2. **Flare and Pulse sit close to data hues** (Flare near `load` orange, Pulse near `food` pink). The rule (§2.7) keeps
   them apart by role. Should both themes ship, or Volt plus one?
3. **Is the iOS tab bar allowed to look "system"?** Under the native shell (P1) the selected tab is the system's tinted
   icon and label (in volt), not our filled volt pill. Accept that, or keep our own capsule (P1b look)?

---

# V5-2 delta (2026-12-08)

Input: `audit-2026-12-08.md` (owner decisions O1–O4, accepted findings 1–9). Mock: `a-today.html` (a goed day, LOSE
goal), `a-today-nogoal.html`; shots `shots/a-today-393-{dark,light}.png`, `shots/a-today-1180-dark.png` (no overflow).
The mock shows the disclosure **open** (the remembered-open state) so the grouping and Body Battery gold are visible;
the default stays collapsed (v4 `today-goal.md` §2).

## 11. Colours: emerald "goed", gold Body Battery, the ladder (O1, finding 1)

### 11.1 Final values (all in §2.3 / §2.4; `tokens.py` is the source)

| Token | Dark | Light | Dark IC | Light IC | Was (dark) |
|---|---|---|---|---|---|
| `day-goed-fill` | `#09291B` | `#DFFAE9` | `#05200F` | `#DFFAE9` | `#1F2B05` |
| `day-goed-ink` | `#EAFFF4` | `#062114` | `#FFFFFF` | `#000000` | `#F7FFE6` |
| `day-goed-ink2` | `#B5E0CA` | `#2B543E` | `#D2F2E0` | `#1C3B2A` | `#D5E6B3` |
| `day-goed-sig` | `#7CFE9E` | `#0D6332` | `#B5FEC4` | `#074A24` | `#CBFF33` (= the accent) |
| `day-gewoon-sig` | `#5DE5F2` | `#006B77` (same) | `#7BEDFB` | `#00505A` (same) | `#4FE3EF` |
| `bb` | `#FCCC4C` | `#8D630A` | `#FED33F` | `#6A4C06` | `#B5F08A` |
| `bb-tint` | `#342E08` | `#FAF4C2` | `#272201` | `#FAF4C2` | `#1F3D12` |
| `load` (round 2) | unchanged | `#8F3B06` (was `#A84E00`) | unchanged | `#6A2903` (was `#753500`) | – |
| `accent` · `on-accent` | unchanged | `#CBFF33` · `#0D0F0D` | unchanged | `#CBFF33` · `#000000` | (§12) |

### 11.2 How they were derived (and where Gemini's start values were changed)

- **Goed sig, dark.** Gemini's `#34F59B` is OKLab L 0.859, only +0.016 above Gewone dag (0.843): the ladder's last step
  would vanish in greyscale. Emerald keeps its chroma up to about L 0.90, so the sig went to L 0.900, C 0.176, hue 150:
  `#7CFE9E`. It still reads as a bright green "go" (hue 150, not the yellow-green 124 of volt), 10.1 deutan ΔE from the
  accent. The fill (`#09291B`), ink and ink2 are Gemini's and pass.
- **Gewone dag, dark.** Boxed in between HRV (`#45DEC4`, L 0.815) and Gewicht (`#82CBF4`, L 0.809). A search over hue
  190–230, L 0.80–0.88 found no tone that clears both by more than ~7 without pushing Goed to L ≥ 0.92 (where emerald
  is pale mint, not "fel"). Chosen: `#5DE5F2` (L 0.853): HRV 5.6 → **6.0** deutan (6.0 → 6.7 normal), Gewicht 4.2 →
  5.1, and even ladder steps (+0.095, +0.095, +0.047). The rest of the separation is structural: from V5-2 the hero and
  the HRV mark are never adjacent (the because line moved into the why card, under Even checken, §13).
- **Goed sig, light.** Gemini's `#007A43` is 0.7 deutan ΔE from `rhr` (red and green collapse) and 5.3 from `hrv`. Going
  darker separates by lightness: `#0D6332` (L 0.44): rhr 6.9, hrv 6.6, 6.67:1 on its fill.
- **Body Battery gold.** Dark `#FCCC4C` (Gemini `#F5C84C` moved +0.014 L and a little yellower): load 6.3 → 7.9, accent
  7.6 → 6.1 (accepted: the accent never draws data). Dark IC `#FED33F` (load 6.6).
- **Light gold, round 2 (lead, 2026-12-08).** Round 1's `#614905` (L 0.42) read brown at icon and line size. Gemini's
  `#8A6200` is **1.0** deutan ΔE from the old light `load` `#A84E00`: in deuteranopia orange and gold differ only by
  lightness, so a bright gold needs a darker load. So `load` moved, not the gold:
  - light `load` `#A84E00` (L 0.529, hue 51) → **`#8F3B06`** (L 0.460, hue 45: a deeper, redder burnt orange);
  - light `bb` → **`#8D630A`** (L 0.530, hue 79: an ochre gold), 5.35:1 on white, 4.79:1 on `bb-tint`;
  - light IC `load` `#753500` → **`#6A2903`** (L 0.370), light IC `bb` `#443202` → **`#6A4C06`** (L 0.438), 7.93:1 /
    7.09:1. Load tints are unchanged (`load` on `load-tint`: light 6.41, light IC 9.28).
  - Before → after, deutan ΔE (pairs that share a chart or a screen):

| Pair | Light before → after | Light IC before → after |
|---|---|---|
| bb – load | 11.9 → **6.8** | 8.6 → **6.6** |
| bb – goed sig | 4.1 → **11.5** | 4.0 → **9.7** |
| bb – rhr | 8.9 → **6.0** | 7.6 → **5.4** |
| load – rhr | 6.6 → **5.8** | 3.9 → **4.1** |
| load – food | 16.9 → **14.8** | 13.0 → **12.1** |
| load – goed sig | 12.0 → **6.0** | 7.5 → **4.5** |
| load – hrv (Today minis) | 12.5 → **10.0** | 8.6 → **7.3** |

  Every pair stays ≥ 4. Light IC rhr–load also moves from 3.9 (below the floor in V5-1) to 4.1. The price is a less
  yellow light load (burnt orange, not tangerine); dark load is untouched.
- **Tints.** `bb-tint` leans yellow-olive (hue ~100) so it is not the peach/brown `load-tint`. Tints are surfaces and
  never stand alone (a chip or band always holds the shape in the hue), so their low ΔE is acceptable (§11.3).
- Not changed: Rustdag, Rustige dag, every other domain hue, all neutrals, dark accent.

### 11.3 Checks (pasted from `python3 -I tokens.py`, `--pivot`, `--v52`)

- Contrast: **0 fails** of 276 required pairs (incl. 4 new light Primary-edge rows); ladder: **0 fails**.
- Dark `sig` L: Rustdag 0.663 → Rustige dag 0.757 → Gewone dag 0.853 → Goed 0.900 (steps +0.095 · +0.095 · +0.047;
  rule ≥ 0.04). Dark IC: 0.730 → 0.828 → 0.884 → 0.934 (+0.098 · +0.056 · +0.050).
- Deuteranopia ΔE ×100 (normal vision in brackets), the changed tones against what they meet:

| Pair | Dark | Light | Dark IC | Light IC |
|---|---|---|---|---|
| goed – hrv | 12.4 (12.2) | 6.6 (6.9) | 7.1 (6.8) | 4.0 (4.1) |
| goed – bb | 7.8 (17.3) | 11.5 (15.8) | 12.4 (15.0) | 9.7 (12.9) |
| goed – load | 12.1 (25.9) | 6.0 (19.2) | 7.8 (15.0) | 4.5 (15.6) |
| goed – accent fill | 10.1 (10.3) | 50.8 | 12.8 (13.1) | 58.7 |
| goed – accent-text | 10.1 | 5.2 (5.6) | 10.9 | 4.1 (4.5) |
| goed – gewoon (neighbour) | 14.5 | 9.8 | 11.6 | 8.1 |
| goed – rhr | 18.9 | 6.9 (27.1) | 10.8 | 4.8 (22.2) |
| gewoon – hrv | **6.0** (6.7) | 4.6 (4.9) | 4.8 (4.7) | 4.5 (4.8) |
| gewoon – weight | 5.1 (7.4) | 4.6 | 5.0 | 3.7 |
| gewoon – rustig (neighbour) | 12.4 | 15.5 | 6.8 | 12.5 |
| bb – load | 7.9 (10.8) | 6.8 (9.9) | 6.6 (8.0) | 6.6 (9.2) |
| bb – accent fill / accent-text | 6.1 / 6.1 | 39.9 / 7.3 | 4.4 / 5.1 | 49.5 / 6.6 |
| bb – hrv · rhr (share the Herstel chart) | 17.1 · 19.4 | 11.9 · 6.0 | 17.0 · 15.5 | 10.0 · 5.4 |
| load – rhr · food | – (unchanged) | 5.8 · 14.8 | – (unchanged) | 4.1 · 12.1 |
| bb-tint – load-tint (surfaces) | 1.4 (3.9) | 3.3 (4.3) | 2.3 (3.9) | 3.3 (4.3) |

(Light and light IC columns are the round-2 values, `--v52`.)

- Every pair a person can confuse in one view is ≥ 4 (v4's bar with shapes), except light IC gewoon–weight 3.7
  (unchanged from V5-1; they never share a view: the day colour is the hero only) and the tint pair (surfaces).

### 11.4 What implementers change

Hex values: dark 7 (gewoon sig, goed × 4, bb × 2), light 9 (goed × 4, bb × 2, load, accent, on-accent), dark IC 7,
light IC 9, theme overrides 8 (Flare and Pulse `accent` + `on-accent`, light and light IC) = **40**. Web: `globals.css` (the
four mode blocks + theme blocks). Compose: `Colors.kt` (`Dark`, `Light`, `DarkIC`, `LightIC`, the `AccentColors`
table). iOS shell: nothing (`AccentColor` = `accent-text`, unchanged). Snapshots and web shots re-record; the theme test
("themes differ only in the 4 accent fields") stays green by construction.

## 12. Light-mode Primary and the selected tab (O4)

- **Primary, light and light IC:** fill `accent` (volt, or the theme hue), label `on-accent` (`#0D0F0D`; IC `#000000`),
  **1.5 pt `ink` edge drawn inside** the shape (web `box-shadow: inset 0 0 0 1.5px var(--ink)` or a border with the
  same box size; Compose `border(1.5.dp, ink, shape)`), flat: no shadow, glow or gradient. Size, radius and label type
  are unchanged. Dark and dark IC: unchanged (no edge).
- **Why the edge is required, not decoration:** volt on white is 1.17:1 and on `bg` 1.04:1, so without the edge the
  button has no visible boundary (WCAG 2.2 SC 1.4.11 needs 3:1 for the parts needed to identify a control); `ink` on
  both is ≥ 16:1.
- **Pressed (light):** the fill becomes `accent-tint` (`#EEF8D2`; ink on it 17.4:1), edge and label stay; plus the
  existing 0.97 scale (none under reduce motion), so a reduced-motion user still sees the press. Dark pressed:
  unchanged (scale only). **Disabled:** unchanged (`surface2` fill, `ink2` label, no edge).
- **Secondary stays distinct (owner 2026-12-08, Gemini round 3; replaces the 1.5 pt `ink` edge):** Secondary is a
  transparent fill with a **1 pt `edge` (grey) border** and an `ink` label (web `.ui-btn2` and its siblings, app
  Secondary/outline). The 1.5 pt `ink` edge now belongs only to the Primary (light) and the selected tab/sidebar item.
  `edge` (light `#7A8078` on `bg`/`surface`, dark `#7F857F`) keeps the boundary ≥ 3:1 (1.4.11), unlike `surface2`.
  Disabled Secondary: 1 pt `hair` border, `ink3` label. Never give a Secondary any tint.
- **Selected tab pill and selected sidebar item, light:** the same rule (volt fill, ink label and icon, 1.5 pt `ink`
  inside edge). Argument: it is the same object (the other `accent` fill, §2.7), and volt on the `surface` capsule is
  1.17:1, so without the edge the selected state would rest on the label weight alone (fails 1.4.11 for the state
  indicator). The iOS native tab bar (P1) has no pill and is untouched.
- **Theme parity:** Flare and Pulse follow the same build in light (hue fill, ink label, ink edge; §2.2; *replaced by V5-3 §2.5*), so a theme
  changes only the hue, never how a Primary is made.

## 13. Today, phone: one fixed order, verdict first (O2, O3, finding 2)

### 13.1 The order (iPhone; web phone the same)

| # | With a LOSE/GAIN goal | Without a goal (HOLD / not chosen) | Container |
|---|---|---|---|
| 1 | Date line "Zondag 22 november · Bijgewerkt 07:12 ↻"; the web on a phone (< 700 px) has the short month, "Zondag 22 nov" (owner, 2026-12-24, #175) | same | loose (44 pt row) |
| 2 | **Hero**: stair + day word · Gereedheid N › · verdict · reason line › (2026-12-16, ADR 0014 S31) | same | hero panel (`day-<s>-fill`, §4) |
| 3 | **Eten │ Gewicht** tiles, goal line in Gewicht (v4 `today-goal.md` §3) | **Gepland** header + plan | tiles: `<m>-tint` (O3), loose pair · plan: card |
| 4 | **Gepland** header + plan | **Eten │ Gewicht** tiles (trend line, no goal line) | as row 3 |
| 5 | **Check-in** card: "Hoe voel je je?" + "Vertel het de coach ›", the five words, status line, hairline, **"Er doet iets pijn ›"** (2026-12-17, BL-265; §13.5) | same | card. **At large text this card is row 3**, directly under the hero (BL-210, below) |
| 6 | **Coach note** (ADR 0027; only when READY) | same | card (`surface`) |
| 7 | (R12 fit 1 moved the deck sentence: it opens the why card) **Why card**: "Vooral door … ›" (2026-12-16: only when the hero has no reason line), `honest`, Bekend, learning rows, the verdict note; hairline; **Past / Liever niet** | same | card |
| 8 | **Je lijf** card: one row per open spot; without an open spot there is no card and no gap (2026-12-17, BL-265: "Er doet iets pijn" left it for row 5) | same | card (list) |
| 9 | **Doors** card: **"Vraag je coach" (first, 2026-12-17, BL-265)**, then web DraftDoor, Kracht (ADR 0015), app Fitter of voorzichtig, app Dagboek, last row the disclosure "Training, herstel en slaap · De cijfers achter je advies ⌄" | same | card (list) |
| 10 | Disclosure content when open: **one answers card** (Presteren, Herstel, Slaap & stress as rows with `hair` dividers; wide: three columns with vertical `hair` dividers in the same card), then **Bij jou gezien in its own `surface` card** (eyebrow, title, effect strip, foot line), then "Alle cijfers en de methode ›" (a one-row list card) | same | below the doors card, never inside it |

- The only difference between the two cases is rows 3 and 4 (which comes first). Everything else is identical.
- **At large text the check-in card comes directly under the hero** (2026-12-17, BL-210, owner; both clients): hero (or the key card in its
  place), **check-in**, then rows 3, 4, the next-step card and 6 to 10 in the order above. A normal-size page is unchanged.
  - *Large text in the app* = every accessibility text size (AX1 and up), and the switch "Grote letters en veel contrast", which gives AX1
    sizes: the same moment at which the tiles stack and the answers stand one under the other. Not at the seven normal sizes, also not the
    largest of them: there the five words are kept above the tab bar by §13.4.
  - *Large text on the web* = that same switch, and nothing else. A browser's own text size or zoom cannot be read reliably, so it does not move
    the card.
  - One order per text size, in **every** state of the card: answered, collapsed or with an open spot it stays there, so nothing on the page moves
    because somebody answered. The price: on an answered day the collapsed card still stands between the advice and the food.
  - Only this card moves. The next-step card stays after rows 3 and 4, beside the plan it is about; so food and weight go down by one card, never by two.
    Without a Garmin the order is already this one and does not change (next-step card directly under the check-in, D92).
  - The why card keeps its row, the spoken order is the visual one, and a changed text size moves the card at once.
- **Coach note at row 6, below Even checken (lead ruling, round 2, 2026-12-08).** Round 1 put it right under the hero;
  the mock then measured date → Primary **769 pt** against the 667 pt budget. Under Even checken it costs the fold
  nothing, and it still comes before the why card, so the coach's view of the day is the first thing after the
  actions. Wide keeps it at the top of the right column (§14).
- **Disclosure content grammar:** the three answers are never three separate cards; Bij jou gezien is never loose on
  the canvas (it was the only loose block in a page of cards, and its effect strip lost its edge). Its foot line says how often
  it was seen in plain words and never a statistical size such as "0,9 SD": that stands with the method (2026-12-24, #223).
- **A tap that opens the disclosure shows what it opened** (2026-12-24, #212; both clients): the page moves up until what opened stands
  8 above the tab bar, and never so far that the disclosure row itself leaves the page (at large text the row comes to the top): the
  rule of §13.5 "When it opens". With reduced motion it moves without animation. A disclosure that was left open the last time moves nothing when the page loads.
- **While the web loads the day** (2026-12-24, #223) the placeholder stays wordless for 1.5 s; then one visible line says that it is
  loading. A quick load never shows it.
- **Weight tile, no trend yet** (2026-12-24, #298): the sentence that there is no trend yet stands 4 under the goal line, because it
  is a sentence of its own. A short second line that belongs to the first ("−0,4 kg per week") keeps no gap.
- **Next-step card** (R13 proposal / draft / Aan de slag) stays in the prompt slot: directly under the Even checken
  card, before the coach note. Variants with their own ruling keep it: no Garmin (D92: the check-in card right under the
  hero, then rows 3–4), a blocked key card, the first-sync strip (under the date line), the pending hero (no why card
  until the call; the "Nu ophalen" Primary stays in the hero, D6).
- When there is no check-in on show, the Even checken card is still the home of "Er doet iets pijn" (a one-row card; 2026-12-17, BL-265).
  The answered check-in line ("Meegenomen: … · Wijzig") sits above that row inside the same card. So a new pain has one place, every day, in every state.
- **Tiles stay tinted** (O3): the hero is above them now, so a tint never touches the day panel from above; the gap
  hero → row 3 is the normal block gap.

### 13.2 Card grammar (both platforms)

- Card = `surface`, radius 22 (web `--r-panel`), padding 16; list cards padding 0 16, rows ≥ 52 pt (≥ 44 for a
  one-line row), `hair` separators between rows, inset with the padding **on both sides**, none after the last row (app, 2026-12-22, #80:
  `p1-app-rulings.md`). One job per card: never a card in a card.
- Block gap 12 pt (roomy); the fit ladder's `gap` (8 / 4) applies to rows 2–6 as today.
- **"Vraag je coach"** is the first row of the doors card and looks like the rows under it: their label style, `›` `ink3`, ≥ 52 pt (one line:
  ≥ 44), **no glyph**, so all labels start on one left edge (2026-12-17, BL-265). It opens the coach page with the message field focused. First,
  because it is always there: Kracht and the draft door arrive late and then push only what is under them. With the coach off it stays, and
  the page it opens says so and how to turn him on (§15.6).
- **"Er doet iets pijn"** is a plain row in the check-in card (2026-12-17, BL-265): label 17/600 `ink`, under it one line 13 `ink2`
  (`spot.newSub`), `›` `ink3` centred on the two lines, 10 above and below, the whole row is the target; no glyph, no hue, no button look. It
  keeps the card's 16 side padding in every state, with a `hair` line above it on the same inset; it has none as the only row.
  - It opens what it opened in the Je lijf card: the body editor at the region picker, dated today; saving returns to Vandaag.
  - **The line says what came of it.** Once a spot was reported for the first time today it reads "✓ Vandaag gemeld: linkerknie. Morgen vragen we
    hoe het gaat." (`spot.newToday`, more than one joined with a comma; it may take two lines), for the rest of the day, from the served spots (those on
    day 1). That is also the place of "we ask each day", which the short line no longer says. In the Je lijf card the new spot appeared right above the row;
    now it appears cards lower, so without this line the person comes back to a card where nothing changed.
- **A sign on a planned session** (2026-12-16, ADR 0014 S29; Vandaag only, not the Week page): a third line under the intensity line,
  same size (15), in `ink` 600, led by a mark in `ink` on the same left edge and of the same width as the stair above it: for "Zwaarder dan je advies" a small stair filled to **today's** step, for
  "Liever niet: je …" the severity mark of that spot. No hue, no tint, no icon of warning. One row per session, web too.
- "Vooral door … ›" keeps its link behaviour (ADR 0014 S9a) and its ≥ 44 pt target; Past / Liever niet keep v4
  type. No tints inside these cards.

### 13.3 Spoken order

= the visual order of the case (table above) on the phone; on wide: date, hero, coach note, then the rest of the left
column, then the rest of the right column (§14), as D78 required. The disclosure keeps
its state (`aria-expanded` / `disclosure.expanded`).
**Lead ruling (2026-12-08, V5-2 F2 build):** on wide the spoken order is date, the whole left column (hero, why, plan,
Even checken), then the right column (coach note first). Pulling the note to third place would need a flat DOM with
row-aligned columns or duplicated blocks, and the note moved below the verdict by O2 anyway.
The web switches layout with a JS breakpoint (≥1176px). Crossing it while the page is open remounts the blocks: an
open check-in falls back to its first state. That is accepted, because answers save on tap. Until the first client
render, a guard hides Today at ≥1176px only, so a desktop never sees the phone stack jump.

### 13.4 Fold (`TodayFoldTest` is the gate; the implementers measure)

- What must end ≥ 8 pt above the tab bar (unchanged): date, stair word, plan, Eten, Gewicht (goal line in goal order),
  the Even checken Primary; budget iPhone 17 = 667 pt from the date line's top.
- **The coach note now sits below the Primary** (round 2), so its 3 lines (≈ 156 pt with the card and gap in the
  mock) leave the fold budget. "Er doet iets pijn" stands in the card *below* the five words (2026-12-17, BL-265) and is **not** part of the
  gate; the note, why, body and doors cards are all below.
  - The row it replaces was 44 high (web 52), this one is 62: the first view grows by **18 pt in the app, 9 px on the web**, all of it under the five words, so no
    step of the ladder below changes. Its long line of before (two lines at every phone width) would have made that 36, hence the short `spot.newSub`.
  - Where it ends: on the careful day of the audit's app picture (goal order, two due spots, words ending at 694) its label stands at about 760 to 782, just
    above the bar's top at 783; on a fuller day, and on the iPhone SE, it takes one short swipe. Before it stood at about 930 without spots and 1400 with two
    opened. With two spots opened it now stands at about 1150: there the gain is a third of a screen, not a whole one.
- Mock (`a-today.html`, 393, roomy type, no fit ladder, `--eval`, round 2): date top → Primary bottom **601 pt**
  (goal order, 2-line verdict): **66 pt under** the 667 pt budget. A 3-line verdict (Rustige dag) adds 35 → about 636,
  still 31 pt slack. In the app the layout gets roomier than before: the fit ladder (§7) should step down less often.
- Compared with V5-1 (note above the verdict, about +156 pt above the Primary), the app's measured total drops by the
  note card plus its gap. `TodayFoldTest` decides; the §7 trims stay valid and probably go unused.
- New order assertions for the test (change, never delete): goal order "date, stair word, Eten, Gewicht, plan,
  prompt, note"; day order "date, stair word, plan, Eten, Gewicht, prompt, note"; AX1 to AX5 (2026-12-17, BL-210): "date, stair word,
  prompt, Eten, Gewicht, plan, note" and "date, stair word, prompt, plan, Eten, Gewicht, note", tiles stacked.
  The note is no longer required above the fold. iPhone SE (N2 is about the note being above the fold, which no longer
  applies): date, stair word, and in goal order the goal line, above the tab bar; the rest may scroll.
- **If it still fails, trim in this order:** 1. the eyebrow row 44 → 36 visual, hit area 44 kept by an inset (−8; the
  step §7 left unused); 2. the hero → row 3 gap to 4 (−8 in roomy); 3. the "Gepland" header row 44 → 32 visual with
  "Je week ›" keeping a 44 hit area (−12). Not allowed: a smaller day word or stair, hero side padding < 14, a tile
  value < 70 % of `stat`, a Primary under 44 pt, truncating the note.
- **Amendment 2026-12-16 (the reason line and the open check-in).** Where this section says "the Even checken Primary", read **the row of
  five words** (the energy track). The app's steps, taken one at a time while that row ends lower than 8 pt above the tab bar:

  | Step | What gives way |
  |---|---|
  | 0 | nothing |
  | 1 | the three trims above, together (−28); the reason line stays |
  | 2 | the readout charts go, gaps 8 |
  | 3 | the **reason line leaves the hero**; the why card then draws it: movers as "Vooral door …", a line without movers with its own words |
  | 4 | the deck sentence moves under the check-in card (R12; was step 1) |
  | 5 | compact (§7; was step 3) |

  **The charts go first** (lead, 2026-12-16, after the check on the fixes; first the order was reason, deck, charts): the hero answers the
  question of the page, a chart is one tap away. In the old order one open meal beside a session took the reason and the advice out of
  the hero while the charts stayed. The line goes before the deck sentence because what to do matters more than why. Measured on iPhone 17 with the
  check-in open, a heavy session and an open meal: a careful day keeps advice and reason (words end at 761 to 780 of 783), a good day
  and the fullest day keep the advice (764 to 770) and the reason stands in the why card; a headline of five lines (normal day, "Je kunt
  gewoon trainen.") still gives up both. A short screen starts at step 4, as before. As before: only up within a visit, only at the top of the page, never at an
  accessibility text size (there the line wraps and stays). When nothing is measured (check-in answered) the step stays at its start.
  Calculated, not measured (`docs/design/ux/2026-12-16-vandaag.md`): with line and sign a two-line headline needs 653 of 667, three lines
  688 → 660 at step 1, four lines 723 → 695. `TodayFoldTest` decides, in Dutch and in English: the five words are one row at
  the default text size from 375 pt. On the iPhone SE they end at 578 and 592 of 576 on that same day: accepted (lead, 2026-12-16), the words themselves stay visible.
  As built step 1 gives about 22, not 28: a target may not leave its parent's bounds in Compose, so the 44 pt rows keep their height. A
  wide window with two columns keeps the line in the hero (§14), also when it is low.
- **The web has no steps**: the line is always in the hero. In its mocks the words end at 648 on the careful day and 718 with the
  longest headline, tab bar at 776.

### 13.5 The check-in card, every state (2026-12-16; amends ADR 0024 §4.3; v4 D1, D2, D3, D5, D7 stay)

Parts, top to bottom: **title row** (title left, `checkin.askCoach` + " ›" right, look of "Je week ›") · **five words** (one track) · **status
line** (13, `ink2`) with at its right end the **spots link** when spots are due · once opened: with three or more due spots the
**all-spots row**, then the spot tracks · hairline · **"Er doet iets pijn ›"** (§13.2) · evening: hairline and the journal row. Words: ADR 0024
§4.3 and the existing check-in words. *(2026-12-17: BL-264 the all-spots row and the link's words; BL-265 "Er doet iets pijn" in the place of
"Vraag je coach", which is now the first row of the doors card, §13.1.)* The pain row is always the first thing after the questions: under the status
line while the spots are closed, under the last spot once they are open.

| State | What the card shows |
|---|---|
| First view | title "Hoe voel je je?"; nothing selected; status `checkin.counts`, or `checkin.provisional` when `verdict.provisional`; under it "Er doet iets pijn" |
| Sore spots due | plus the link `checkin.moreSpots` (`checkin.moreSpot` for one) "Nog 2 zere plekken ›", from the first view on. Tap: **all** due spots open between the status line and "Er doet iets pijn" with their own tracks, above them the all-spots row when there are three or more; the link goes, focus moves to the first thing that opened. No "+1 plek" any more |
| After a tap | the word is selected; status "✓ " + `checkin.saved` (provisional: `checkin.savedProvisional`); with the spots link beside it: "✓ " + `checkin.savedShort` |
| A spot answered | its own line under its track: "✓ " + `checkin.saved` (or the provisional form) |
| Energy known from an earlier visit, spots due | the same card, the stored word selected, status "✓ " + `checkin.savedShort` |
| Everything answered, after the re-read | the status line says "✓ Meegenomen · je advies blijft {Rustige dag}" (changed: "is nu"; existing words); the card keeps its height until the next visit |
| A save failed | the track goes back to the stored answer (D3); the line under **that** track says `checkin.failed` + " · " + **Opnieuw**, which sends the same answer again. No answer from the server (no connection, or none within 10 s): `checkin.failedOffline`, the same line with the cause (2026-12-24, #211). Energy in the status line (the spots link stays), a spot in its own line. Another tap also clears it |
| Next visit, all answered | collapsed: "Meegenomen: …" + "Wijzig" (D5, unchanged). "Wijzig" opens the words and today's answered spots, all selected, status "✓ " + `checkin.savedShort`. Collapsed and after "Wijzig" "Er doet iets pijn" is there, with a hairline above it; the app's "Dagboek ›" of the collapsed card stands under it, after a hairline |
| Night PENDING | as above with the provisional words; "Nu ophalen" in the hero is the screen's only Primary |
| Evening | the same card; the journal row is its **last** row in every state, under "Er doet iets pijn", with a hairline between them |
| Coach off or not available | no `checkin.askCoach` link; everything else the same, "Er doet iets pijn" too |
| CHECKIN call (no Garmin, key pending) | no `checkin.askCoach` link (the question is the first read, ADR 0033 D92). While the headline itself asks: title "Even checken", status line empty but present. Answered: the one door "Check-in aanpassen" (E43), no "Meegenomen", also not in the visit of the answer itself (the line stays at "✓ " + `checkin.saved`; the headline above already changed). The due spots stand open from the start, with the all-spots row above them when there are three or more. "Er doet iets pijn" is the row after them, and the row under "Check-in aanpassen" |
| Preview in the onboarding flow | the same card with "Er doet iets pijn" in it, inert; no outline button exception is needed any more |
| Nothing to ask and nothing answered | the one-row card "Er doet iets pijn", no hairline; in the evening the journal row under it |

- **No Primary** in any state, at any width; D6 says *at most* one, and calls this card the page's primary by its place and form.
- **The spots link** is 15/640 `accent-text` in both clients (2026-12-17, BL-264; the app drew it at 17) and never wraps or shortens; the status text beside
  it takes a second line inside the same 44 when it has to. Measured widths: "Nog 2 zere plekken" 132, "2 more sore spots" 124, plus 16 for the `›`. One line at 360 px for
  "Telt mee in je advies" (116) and "✓ Opgeslagen"; two lines for the provisional and the English words below 393, and for a failed save everywhere.
  A failed save that also names the cause (`checkin.failedOffline`, 2026-12-24, #211) is too long for that: in the app it takes the card's whole width, one line, with
  "Opnieuw" and the link in one row under it; on the web, where "Opnieuw" stands in the sentence, it may take a third line on a phone. The card grows then, on a failure only.
  In the app at AX1 and up the link stands on a row of its own under the status text and may take a second line, between words, with the `›` after
  its last word: cut off it is worse than wrapped (lead, 2026-12-17; at AX5 on a 375 pt iPhone it does not fit one line).
- **All sore spots in one tap** (2026-12-17, BL-264; owner; both clients).
  - *When:* the visit starts with **three or more** spots that are asked and have no answer yet. It shows as soon as the spots are open and stays for the whole
    visit, however many are answered meanwhile. With one or two spots, and under "Wijzig" on an answered day, it is not there: somebody who comes back
    to correct one answer must not be one tap away from overwriting three. A visit that starts with a **spot** save held (running, waiting
    or failed: a spot page and back while the row's saves run) counts every spot the card shows with its mark and day, also one that
    stored meanwhile, so the row is "still there" as the table says; such a visit is not "Wijzig". A held energy save alone does not
    count (lead, 2026-12-18, both clients).
  - *Place and look:* under the status line, hairlines above and below it, so nobody takes it for the first spot. A title "Alle plekken sinds
    gisteren" (17/680 `ink`, as "Hoe voel je je?") at the card's left edge, without mark, kind, day or `›`; under it one line of 13 `ink2` (`checkin.allOnce`), 8 lower the four
    answers in the order of the spots, 48 high (web "Grote letters" 56). Padding 12 above, 14 below; about 125 in all.
  - *The control is **outlined**, not filled:* no track fill, a 1 px `edge` ring (2 px at high contrast), radius and words as a spot's track; the chosen word
    has the same knob, ring and tick as everywhere. Filled it looked like the first spot's track (compared side by side, light and dark). `edge` on `surface` 4.0 : 1
    light, 4.1 dark; words 8.6 and 9.8. No tint and no box around it.
  - *"All"* = every spot in the card that has its mark and day; a row with only a name (closed by "Weg" or removed) is not one of them. **A tap answers all of
    them, also a spot that already had another answer**: the control does what its title says, and the change is visible right below it. Filling
    only the empty ones would make a second tap ("Beter" after "Zelfde") do nothing.
  - *The row has no answer of its own, it shows what the spots show:* a word is selected in it exactly when all of them have that word selected. The
    line under its title tells how it went. So it can never say something the spots do not:

  | What happens | The all-spots row | The line under its title | The spots |
  |---|---|---|---|
  | Just opened | nothing selected | "Eén tik voor alle 3" | nothing selected |
  | Tap on "Zelfde" | "Zelfde" selected at once | stays "Eén tik voor alle 3" until every answer is in | all on "Zelfde" at once, also the one that was on "Slechter" |
  | All are stored | "Zelfde" | "✓ Alle 3 opgeslagen" | each "✓ Opgeslagen · telt mee in je advies" under its own track |
  | One is not stored | nothing selected | "Bij 1 plek niet opgeslagen" | that spot: its stored word or none, "‘Zelfde’ is niet opgeslagen" + "Opnieuw"; the others keep "Zelfde" and "✓ Opgeslagen …" |
  | None is stored (no connection) | what the spots fall back to, mostly nothing | "Bij 3 plekken niet opgeslagen" | each its own line with "Opnieuw" |
  | Then a word in the row again | that word selected | "Eén tik voor alle 3" | the failed lines go; a spot that already had this word stored does not change |
  | Or "Opnieuw" under one spot | "Zelfde" as soon as that spot shows it | stays "Bij 1 plek …" until it is in, then "✓ Alle 3 opgeslagen" | only that spot changes, "Opnieuw" not usable while it sends |
  | One spot is changed by itself | nothing selected | "Eén tik voor alle 3" | only that spot changes |
  | Three spots answered one by one, the same word | that word | "✓ Alle 3 opgeslagen" | their own lines |
  | One is refused for good | nothing selected | "Bij 1 plek niet opgeslagen" | that spot: the sentence of the refusal. From the next tap in the row it is not one of "all" any more, and the number goes down |
  | To a spot page and back within the visit | still there | what fits the spots | unchanged |

  - "Opnieuw" is not repeated in the row: a tap on the word is the retry for all of them.
  - *Rulings after the reviews (lead, 2026-12-18):* a spot added to the card during the visit (held) joins "all", and the number
    goes up. The line stays "Eén tik voor alle {n}" while any of them is still under way; "Bij … niet opgeslagen" comes only when none is.
    The line's room is that of the tallest of its four lines, since the answers stand under it. The number is bound to one neighbour
    only (the word before it, or the word after it when it starts the line), never to both: no word may break. One error vibration per
    tap in the row, however many saves fail. "Stands at least 8 above the tab bar" and "comes to the top" are measured in the scrolling
    page (under the status bar, above the floating tab bar), not in the window.
  - *No jump:* the line has its one line of height from the start, whatever it says.
  - *When it opens* the page moves up just enough that the row with its four answers (with one or two spots: the first spot with its answers)
    stands at least 8 above the tab bar; at large text its title comes to the top. Otherwise the tap on the link seems to do nothing on a full day. Reduce Motion:
    without movement.
  - *360 px:* four words in one row, the tick above the chosen word, as in a spot's track. *Large text:* title and line wrap; the answers do
    what the spots' tracks under it do, in the same columns: in the app at an accessibility size one under the other in one outline with
    `hair` between them (the spots stack too), on the web at "Grote letters" in one row of 56, as the spots (lead, 2026-12-18). The height
    is always that of the spots' tracks. *Wide:* the full width of the card, as the spots' tracks; no day rail.
  - *Spoken:* one group "Alle plekken sinds gisteren", described by its line; each answer a choice, "gekozen" when selected. The link's focus goes to its first
    answer (nothing is chosen by that); after a tap it stays on the tapped word. One message per tap: after a tap in the row only the row's line speaks, once, when the
    last answer is in; the lines of the spots stay silent for it. After a tap on one spot only that spot's line speaks.
- **No jump while answering:** the status line has its full height from the first view, also when it is empty, and the height of a
  text button or of the spots link is inside it. Only opening the spots makes the card grow. At a large text size a longer line may wrap.
  A spot's own line is reserved too, from the moment its track is open (lead, 2026-12-16). At an accessibility size the reserved
  room is the height of the stored line that row shows in that state ("✓ Opgeslagen …", or "✓ Opgeslagen" where the row shows the
  short form), at the current width, never a fixed longest line. The energy row keeps the taller of that and the line it shows before
  the tap ("Telt mee …"), but only in a visit that starts with that line; where "Opgeslagen" is shorter, the room under it stays for
  the rest of that visit (nothing moves beats a gap). A failed or refused line may grow below it; the track
  above never moves (lead, 2026-12-18).
- **Saving, both clients (lead, 2026-12-16):**
  - One request per track at a time. A tap while one is under way waits; only the **last** waiting tap is sent next. So the server
    never ends on an older answer than the card shows.
  - The selected word is the one tapped last, until its save fails; then it is the last answer the server **stored**.
  - The re-read starts 1.2 s after the last tap on any track (a tap restarts the wait), and never while a save is under way.
    "Meegenomen" appears only when every question is **stored** and no save is under way or failed.
  - A tap after "Meegenomen" takes that line away at once; what follows is the normal "Opgeslagen" or failed line.
  - **The queue belongs to the day and the signed-in account, not to the card.** Leaving the card (another page, tab or spot) keeps the
    running request, the waiting tap, what was stored and the planned re-read; coming back finds the same queue. Only a new day or a
    log-out ends it, and nothing waiting is sent after that.
    "The same session" is the test for sending, never whether the user's name is known yet. A tap that is not sent is never shown as stored.
  - **The newest knowledge wins, by the moment a read started.** Every track remembers when its last answer was stored. A served status
    counts for a track only when nothing is running or waiting on it and the read of that status **started after** that moment; then the
    served answer is the stored one and is selected, whoever gave it (the coach, another device, another page). A status whose read
    started earlier changes nothing on that track. This is one rule for every visit: a new visit clears no track.
  - A failed line stays until the next tap on that track, or until such a newer status holds another answer than was stored before it
    (answered elsewhere). "Meegenomen" looks only at the questions of this visit.
  - The card stays open, with its line, while the queue has a save running, waiting or failed, also when the served status says all is
    answered. "Wijzig" opens the tracks and leaves the queue alone.
  - A re-read that comes due while no card is on screen stays due and runs when the card is back.
  - The spot page and the body page answer a spot through this same queue. The coach reaches the card through the served status.
  - No answer within 10 s is a failed save. A re-read that another read replaced counts as landed.
  - The app draws "Opnieuw" as a button of its own beside the failed text, so it has no " · " there (it has at an accessibility text size,
    where the two stand in one column).
- **A held answer is always on screen (lead, 2026-12-17, BL-233; both clients).** "Held" = its save runs, waits or failed.
  - *Who owns it:* the day's queue, as above. No screen keeps its own copy of a tap. *Which wins:* the rules above, unchanged.
  - *The card:* a visit that starts while the queue holds anything opens as "Wijzig" does: the energy word, every due spot and every spot
    answered today, with their tracks open. A spot that becomes held during the visit and is not among the questions is added at the end,
    with its track open. A held spot that is already a question opens all due spots, as the link does. Nothing is taken away within a
    visit, and "Meegenomen" waits for an added spot too.
  - *A spot the status does not list as open any more when its row is made* (answered "Weg", or its rating was removed) still gets that row
    when it is held or answered today: name, "t.o.v. gisteren", track and line; no mark, kind, day or day rail. Its name stays the link and
    starts where the other names do. So everything the queue holds can be drawn, and the card is never open for a reason it does not show.
  - *The queue lives in memory:* closing the app (web: reloading the page) ends it, a failed answer is then asked again.
  - *Which spot is asked (BL-263):* one that was open before today, or that has an answer of today (stored, "Weg" too, or held). A spot
    reported for the first time today is asked nowhere, not on the card, not counted in the link, not on the two pages: there is no
    yesterday to compare with, and the server refuses the answer.
  - *The spot page (BL-263)* keeps its question for the rest of the day, also after the page read again or is opened again: today's answer
    stands selected, "Weg" too, and another tap changes it. A spot closed by "Weg" keeps the panel with question, track and line; mark, kind,
    day and curve are gone, and the page's head says "Op dit moment niet open." (the name stays in the eyebrow, not twice), with "Eerdere
    keren zie je hieronder." only when there are earlier times on the page. A closed spot's page has no "Wat bij jou samenvalt" section
    without patterns and no advice to see a physiotherapist "als het niet weg is"; its earlier-times aside says "{n} keer" without
    "daarom 'meestal'" (lead, 2026-12-18). Nor does it show "Wat helpt" or the strength line for that spot: advice for a spot the person
    just called gone (lead, 2026-12-18, both clients). No page says what was
    *not* reported today. (Web: when `GET /api/healing/{part}` has no open spot and the queue holds no answer of it, the page reads
    `GET /api/status` for today's answer. That read fails: no question, the head stands.)
  - *The body page (app only; the web's has no questions):* its section is called "Vergeleken met gisteren". It asks the due spots and every
    held one. A spot answered in this visit stays, with its word and line, until the person leaves the page; on the next visit it is gone.
  - *The line under a track* is the card's on all three screens, with its room reserved from the start: an answer of today that is stored
    "✓ Opgeslagen · telt mee in je advies" (or the provisional form), a failed one "‘Slechter’ is niet opgeslagen" + "Opnieuw". On the card
    the stored line stands only in the visit of the tap, as ruled above. The spot page's closing sentence is "Je antwoord geldt ook op
    Vandaag."; only while an answer is selected it goes on with "Tik een ander om het te wijzigen." After a refusal the closing sentence
    is not there (lead, 2026-12-18).
  - *Refused for good* (409 `NO_FOLLOW_UP`: the spot was removed elsewhere meanwhile): "Deze plek staat niet meer open, je antwoord is niet
    opgeslagen." without "Opnieuw". It is not held: the next visit of any of the three screens is without it. A refusal plans the re-read
    as a stored answer does, so the served status stops asking the spot. A tap that waited behind the refused one is dropped without a
    line of its own: the refused sentence covers it (lead, 2026-12-18).
  - The four answers are Beter, Zelfde, Slechter, Weg on every screen and in the coach's card ("Hetzelfde" is gone).
  - The one other place that writes the same answer is the coach; it reaches the screens through the served status. (The web's own
    `/check-in` is retired, BL-266: the address leads to Vandaag.)

  | Action, for one spot | runs or waits | failed | "Opnieuw" under way | stored |
  |---|---|---|---|---|
  | Another word | that word selected, sent last | line goes, that word is sent | as "runs or waits" | that word is sent |
  | The same screen, the answer lands | that word selected, "✓ Opgeslagen …", "Weg" too | – | the same; focus as under "Spoken" | – |
  | The same screen, after the page read again | – | stored word, failed line | line with "Opnieuw" not usable | question, word and "✓ Opgeslagen …" still there, "Weg" too |
  | The same screen, it fails | back to the stored word, failed line | – | failed line stays | – |
  | The same screen, it is refused for good | back to the stored word, the refused sentence, no "Opnieuw" | – | the same | – |
  | Away (page, tab) and back, also when it fails meanwhile | track open, the tapped word selected | track open, stored word, failed line | track open, line with "Opnieuw" not usable | card: the word in "Meegenomen: …", selected after "Wijzig"; spot page: question, word, "✓ Opgeslagen …"; body page: not asked |
  | Another of the three screens | the tapped word selected | stored word, failed line | the same line | card: the word selected; spot page: the word with "✓ Opgeslagen …"; body page: not asked |
  | A status read that started later, same answer | nothing changes | line stays | nothing changes | nothing changes |
  | A status read that started later, another answer | nothing changes | line goes, that answer selected | nothing changes | that answer selected |
  | A status read that no longer lists the spot | the row stays as it was; from the next visit name only | the same, with the line | the same | within the visit the row stays as it was |
  | App closed, page reloaded | ended, the spot is asked again | the same | the same | spot page: question, word, "✓ Opgeslagen …", "Weg" too; card and body page as "Away and back" |
  | New day, log-out | ended, nothing waiting is sent | the line goes | ended | the spot is asked anew when it is still open |
- **Tick:** 12 × 12 in `ink`, directly before its word, centred on that word's first line (also when the line wraps). *(2026-12-22, #81, app: at
  an accessibility text size 0.9 × the size of the text beside it, 8 before the word; `p1-app-rulings.md`.)*
- **Spoken:** the title is the track's name, so it is not read twice; the status line is a polite live region and reads "Opgeslagen …",
  "Meegenomen …" or the failed line. Focus stays on the tapped word. "Opnieuw" stays in place, not usable, while it sends: failed again =
  focus stays on it; stored = focus goes to the selected word of that track, but only if it was still on "Opnieuw".
- Wide: the same card; the day rail beside a spot stays (D7). *(2026-12-22, #91, app; 2026-12-24, #282, web: "meestal weg" is a bracket above the days, no grey fill;
  `p1-app-rulings.md`.)*

## 14. Wide: two columns, verdict top-left (finding 3)

| Window | Layout |
|---|---|
| Content column < 860 (iPhone; iPad portrait 834 → 754; web < 1176 with the 236 sidebar) | §13 order in one column. iPad portrait and web 900–1175: max 720 (app centred, web start-aligned like every page), wide hero type (radius 26, padding 22/32/32), tiles side by side |
| Content column ≥ 860 (web ≥ 1176, so 1180 and 1440; iPad landscape 11" 1100, 13" capped) | two columns, below |

- **Grid:** `minmax(0, 7fr) minmax(0, 5fr)`, column gap 40 (web) / 32 (app); each column is its own stack (no row
  alignment). Page max width 1240 as every page (v4), so 1440 → 1124 content (≈ 640 | 445), iPad 11" landscape → 1100.
- **Left:** date line, hero (reason line inside since 2026-12-16; no Past / Liever niet inside, §4), why card, Gepland + plan,
  Even checken card (with "Er doet iets pijn"; 2026-12-17, BL-265). **At large text** (§13.1, BL-210): date line, hero, Even checken, why card, Gepland +
  plan; the next-step card stays after the plan, the right column does not change. A **Primary hugs its label** (auto width, padding 22), never full width; it is the
  same on the phone. *(2026-12-16: the check-in card has none any more, §13.5; the rule stays for the next-step cards and "Nu ophalen".)*
- **Right**, starting level with the hero's top: coach note (stays on top here: on wide it costs no fold and sits
  beside the verdict; lead ruling round 2), Eten, Gewicht (side by side when the column is ≥ 400, stacked below), Je
  lijf card (only with an open spot), doors card ("Vraag je coach" first, the disclosure row last).
- **Full width under both:** the disclosure content: one answers card (three columns, vertical `hair` dividers), then
  Bij jou gezien in its own card (7) | "Alle cijfers en de methode" (5).
- Both cases (goal or not) look the same wide; only the spoken order differs (§13.3). The note is the one block whose
  wide place (right column top) differs from its phone place (row 6); the spoken order on wide reads it right after
  the hero.
- Check: 1440 left ≈ 640 holds the 48 pt verdict at 16ch in two lines; the Primary at 1440 × 900 ends near 750 px,
  above the fold. Not gated by a test; the 1440/3440 web shots are the check.

## 15. Findings 4–9: one rule each

1. **Slaap parity (4).** The app's Slaap page gets the web's second card under the sleep card, same three rows and
   words: Slaap (duration · nodig · 7-day debt when > 0), Slaapscore (value, `sleep` band strip, range note),
   Stress tot nu toe (value, level word, measurement note), each with its source chip, in the Alle cijfers row style.
   App words exist (`V3Dict.sleepScoreName`, `stressName`, the Cijfers sleep rows). Wide: it is the second card of the
   two-column card grid.
2. **Segmented control (5), app and web, every instance:**
   - track `surface2` in **both** modes (the app used `bg` in dark), 1 pt `hair` ring; selected knob `surface` with a
     **1.5 pt `accent-text` ring** (the app had a 1 dp `edge` ring), label `ink` 640; others `ink2` 440;
   - **intrinsic width:** each segment is as wide as its one-line label + 2 × 12 padding, spare width shared equally
     (Compose: weights from each label's max intrinsic width; web: `grid-auto-columns: auto` / `flex: 1 1 auto`, not
     `1fr`). Labels are one line at default text sizes ("Slaap & stress" never wraps); when the labels do not fit, the
     existing row wrap (`wrapAt`, AX sizes) takes over; never a break inside a word, never an ellipsis.
   - **The native bar (2026-12-22, #90, app):** Apple's control gives equal widths and cuts "Slaap & stress" on an iPhone. On a compact width, or at large
     text, the domain switcher is therefore not in the navigation bar but this control at the top of the page; on an iPad it stays in the
     bar (`p1-app-rulings.md`).
   - **A bigger browser text (2026-12-24, #311, web):** an answer track (check-in, spot page, Week's status, the forms) narrower than 15 rem of
     its own text puts its options one under the other with `hair` between them, 44 (56 at "Grote letters") each, as the app does; Weergave's
     choices do the same. Week's status does it from 16 rem. At 100 % text the check-in's track is 15.1 rem on a 320 px phone, so it keeps its
     row there: side padding added to that card would stack it. Words never overlap: what does not fit goes to the next row. In the check-in
     and on the spot page the tick stands above the word up to 19 rem of track, and beside it once the words are stacked; it grows with the
     word (0.8 of it, never under 13 px). The nine kinds of "Training invoeren": three a row from 20 rem, else one a row, at "Grote letters"
     two a row from 20 to 23 rem. A stack of one-word answers is centred; the forms' lists with longer lines stay left (D92).
     **The rest of the page (#318):** the page steps at `@media (max-width: 18rem)`; a block that can stand in a column of a wide page steps on
     its own width (`@container`: the add panel, the goal's right column, the healing chart, the readiness words). 18rem is a phone whose browser text is 125 % or more (at
     100 % it is 288 px, narrower than any phone). There a row of name + value puts the value under the name, on the name's edge; a value with a
     chevron keeps it at the trailing edge. The five tab words grow up to 4.75 % of the screen's width (17 px at 360, from 10), because beside
     each other they cannot be larger. A chart's words get a gutter in rem; when the plot would keep less than 168 px, the words go into the key
     under it. A table keeps its columns and scrolls inside its card. A page never scrolls sideways.
     A word stays whole as long as it can (#321): the heading of Vandaag shrinks to 16 % of the screen's width, a verb beside words ("Wijzig") goes under
     them, two buttons of a bar stand under each other at the same width; only a word longer than its line gets the browser's hyphen, never a bare break.
     In Week the time stands above the title, as in the app, and every line of a day starts at one edge. A mark stands beside the first line of its words, a
     source pill under its note, the word of a band taller than the band above the chart as its key, and " · " never starts a line.
     **From the tab bar to the sidebar (#314):** the step is 43.75rem: 700 px at 100 % text, 1400 px at 200 %, as when the page is zoomed. Above the
     tab bar a page keeps its phone layout, however wide it is (`useSidebar`: Week's ledger and docked chat, Eten's docked add flow). The
     bar's pill is as high as the icon and the grown word need (`--tab-h`; 52 px at 100 %).
     **Signs, the training form and the pain map (owner, 2026-12-24, #320):** a drawn sign (icon, arrow, switch, tick, the mark or stair beside a
     word) grows half as fast as the text, 1.5 times at 200 %: `calc(N * var(--gl))` in the CSS, never a plain px, also where it is placed by half its
     size (`signSize.test.ts` finds most of those by their name or shape, not all). The arrow of the browser's own select stays the browser's. Plots,
     minis, scales and the markers in them keep their px: those are data. On a phone of at most 12 rem (320 to 384 px at 200 %) the word goes before
     its sign: the tile of a row, the round of a diary row, the plus of "Wat deed je?" and the arrow of "Alle 70 lichaamsdelen als lijst" stay about as
     big as at 100 %, so the word beside them stays whole. A tick inside a track's word follows the word (above). Just under the
     sidebar's step at a much bigger text the page stands in the middle, on the tab bar's line, with Instellingen's column and the bar of a draft week. "Training invoeren": a lone last kind ("Anders") is as wide as the others, never the whole row; where the kinds
     go one a row, "Hoe zwaar was het?" does too, and both stand left (web: a track of 20 rem or less; app: the rule below). Side by side, their words are centred in their
     cells. **Choices that do not fit, in the app (owner, 2026-12-24 and 2026-12-25):** "Hoe zwaar was het?", "Soort" in "Training invoeren" and the switch on Verloop
     (Overzicht, Trainingen, Dagboek): when the choices do not fit beside each other, at any text size, all of them stand under each other in one block, left; never
     two and one. There every word starts at the same edge and the tick stands at the end of its row (`RowTick`), its room kept in every row. When they fit, they stay side by side; "Soort" fits while every word has room in two a row. The pain map opened from Vandaag (`/body?from=today`) keeps Vandaag lit, as the app's sheet does. A muscle picked in the diary's "Waar?" has
     a look of its own: the accent's light tint (`accent-tint`) with a 3 px `accent-text` line, and its sample in the lists the same with a check: never the
     ink edge, the hatch or the solid, which say licht, matig and ernstig. Without colour its shape is like licht; the check in the lists tells it apart, and that
     map draws no severities. The app: the chevron in a button is `gcIconSize(18)`, as the rows around it (at an accessibility size it follows the last word,
     0.6 of it), and that of "Iets dat je dag kleurde?" too; its "Waar?" is chips with a check, so it has no such look to change.
     **A range never breaks at its dash (#319):** "16 – 22 nov", "52–71 ms" go to the next row whole (`lib/rangeText.ts`); spoken text keeps
     plain spaces. The app does it in its one text layer, at every text size (`TextFit.ranges`, #283); there an address breaks after "/" "." ":" "_" "@"
     and does not make the text around it smaller.
     **How far text grows in the app (#327; overtakes "labels keep their caps" of #82):** a role that is not smaller than a text role (`body`, `bodyStrong`,
     `takeaway`, `subhead`, `subheadRegular`, `num`, `footnote`, `footnoteStrong`, `caption`) at the default size is not smaller than it at any size. So a bold role grows as
     far as its plain twin, and a bold value beside plain text takes the bold role itself, never a copy of the plain one. In points at AX5:
     - to the end: `body`, `bodyStrong`, `takeaway` 53 (`body` and `bodyStrong` on an iPad 56), `subhead`, `subheadRegular`, `num` 49, `footnote`, `footnoteStrong` 44, `readout` 70;
     - with `body` once it passes their own AX3 size (`headCap`): every head, and `stat`, so a value is never under its label: 53 (iPad 56; `lede` 62, `verdict` 69);
     - `score` stops at 96, `caption` at 30: the largest and the smallest, nothing overtakes them.
     Four stop earlier and are the only exceptions, because each stands in a shape or a place of its own and not in running text: `button` at 40, `dayWord` at 36,
     a chart's words (next paragraph) and `tab` at 16. At the accessibility sizes any word inside a control's shape (segment, track, day cell, chip, outlined button, the
     iPad's sidebar, the verb of a form or a question) takes at most the `button` size, whatever its role; "Gereedheid 83 ›" beside the day word is never larger than that word, because the verdict under them is the first read.
     The three Energie roles stop at AX3 (37, 30, 37) and are measured against each other only; an Energie screen or sheet uses no other text role, a field in it neither. Heads are not
     measured against each other: each follows its own iOS curve. A heading over a text ("Wat zie je?") is not smaller than that text: where it is `footnoteStrong` over `subheadRegular`
     it takes `subhead` at the accessibility sizes. A heading names the sentences under it. The name of one value ("Duur"), of a control ("Ernst") or of a picture ("Route"), and the line that
     says who wrote a note and when, are labels: they stay `footnoteStrong` (44). The small line under a tile's value is 0.7 of that value while the tiles stand side by side; at the accessibility sizes, where they stand
     under each other, it is `footnote` (44).
     **Words of a chart in the app (owner, 2026-12-25):** the legend, a key of marks or a line that says what a mark or line means ("je normaal", "gelijk", "meestal weg",
     "— nodig", "19 okt", "nu", "gewicht (7-daggemiddelde)", "- - in je workout", the two line names of Belasting), grows to 24 at the accessibility sizes, its samples with it
     (`gcIconSize`). It wraps between its items; a period that shared its line stands above it. What stands in or along the plot (axis, hours, days, dates, "4 weken", "doel 80", a
     word at a line or bar) stays at 17, and a value at the end of a line stops at 33; in doubt it is plot. An end label stands level with its dot (VO2 max too) and gets the room it needs plus
     12, so it never touches the now mark. The hours above Week's first strip get their own line plus 4 as soon as the text is larger than the default, never less than 16.
     **Signs in the app (#283, #323):** every arrow, row tick, mini stair and mark beside a word is `gcIconSize(N)`; a mark inside a plot is data and keeps its size. An arrow that
     opens a block is the drawn `DisclosureArrow` (`LargeTextDetailsUiTest` reads the source for typed arrows). It stands at the first line of its row, and so does every mark before a text of more lines (the state square,
     the round of Veiligheid, a spinner); the › that leads to a page stands in the middle. The ticks of a choice and − + are drawn too, and a row of a list or an answer of a track that is not chosen keeps the tick's room, so a tap changes no size
     or place there. A line that reports something done or saved ("✓ gedaan") keeps its typed sign, a listed few (`CheckMarkLintTest`), no new ones; at the accessibility sizes the
     text layer draws it as the same tick, 0.9 of the text, bound to its first word. A sign at a text's edge is placed by its stroke, not by its box: the + of a stepper ends where the
     text ends, the arrow of "Gisteren" starts where the date starts. A back link is one text, "‹", a no-break space and its word, from one shared part with one gap everywhere. The word
     may break at a hyphen point and goes on at the left edge ("‹ Instel-" / "lingen"); it never stands under an arrow alone on its line and is never cut between other letters. A word
     without a point that does not fit gets one; without one, arrow and word shrink together. The round and the icon of a row's tile keep their size, as on the web: the word goes first.
     **Large text in the app (#283, #322, #323):** at the accessibility sizes a value, a state or a verb stands under its name, both on one left edge: no column of a fixed width and nothing
     squeezed in beside a label ("Verwijderen", "Bewerken" and "Instellen ›" of a list row, "Alle 8 ›" of a section header and a sheet's own "Annuleren" too). So does the verb of a failed save, everywhere: "Niet opgeslagen", and "Opnieuw" under it at the same left edge, 44 high, without the dot. A day row on Verloop is date, sport and readiness under each other. The parts of one row ("Vorige week", "16 – 22 nov", "voorzichtig") stand equally far
     apart, without a dot. A source pill or a mini chart stands under the words it would squeeze, a note under a list starts where the rows start (0). The names of a list have one
     size, that of its longest (`fittedTogether`): a list of choices, the last 8 weeks with their range and word. In "Wat meetelt" all names and all their words ("richting voorzichtig") have one size, that at which the
     longest piece fits: a word whole, or its longest part where it has a hyphen point. A name breaks at those points and never shrinks alone, and the sentence under it is not larger than that size. A date between two arrows breaks after its "·", never inside the day. The iPad's sidebar is as wide as its longest word needs (220 to 320), its icons `gcIconSize(22)` in the
     middle of their word. Vandaag's sport chip and arrow share a row above the title when a word of it does not fit beside them (AX5: up to 393 pt).
     At every text size: a question's link ("Vertel het de coach") goes under the question as soon as the two do not fit one line, and a link that has a line of its own ("Nog 2 zere
     plekken") stands left; Week's "Gepland, Gedaan, Overgeslagen" goes one a row wherever a word does not fit its third, and a word that fits its third but not with its check has
     the check above it, in room all three keep. A column of labels ("Past", "Liever niet") is as wide as its longest label plus 12, never under 86; a row without a mark ("en 1 andere: …") starts where the words of the marked rows start. As soon as the text is larger than the default, a number
     stays with its unit ("90 min", "(28 d)"), a day with its month ("1 mei", "3 december") and "belasting" with its number, unless a unit follows that number ("Belasting
     7 dagen" breaks before the 7), as a range does; a "·" stays with the word before it (`StatusText.dotWithPrevious`), and parts under each other have no dot.
     A line of running text may end with a "·" ("Jumbo ·"), never start with one: where a word and its dot do not fit one line, the dot goes and the line breaks there. "in" alone on a line ("naar 51,2 / in / 12 weken") is accepted.
   - **Built deviations (lead, 2026-12-08):** the app's *compact* `GcSegmented` (Eten's meal and day controls) keeps
     2 × 4 side padding, because its five options must stay on one row at 393 pt (`FoodRedesignTest`); the 44 pt hit
     cell and the ring still apply. Web wraps the domain switcher to a second row (`flex-wrap`) and drops the side
     padding to 8 under 360 px, so large text at 320 never overflows. On iPad the app's switcher fills its row with
     label-proportional widths (spare width shared), as the rule says.
3. **Web Herstel range-bar card (6): remove it.** `RecoveryRows` under the three Herstel cards repeats each value a third
   time (take line, kv "je normaal", band strip) and has no app counterpart. The spot rows in it are on Today (Je lijf
   card) and in Alle cijfers, where `RecoveryRows` stays. Herstel = header band, range control, three metric cards,
   doors (as the app).
4. **Cijfers legend (7), both platforms:** each legend item is shape + name + value, "■ Slaap 19,2", "● HRV 13,7",
   "◆ Rusthartslag 8,9", "▲ Body Battery 5,4", "▮ Belasting 10"; items in one wrapping row under the bar (gap 6 × 16),
   not pinned under their segments; values tabular. The formula line drops the names: "57 = 19,2 + 13,7 + 8,9 + 5,4 +
   10 (57,2, afgerond)". Spoken: one sentence per item, in bar order.
5. **Tap targets (8), measured in code:**
   - app range control `Segmented(minHeight = 26.dp)` + 8 dp padding = **≈ 36 pt** hit, and the domain switcher
     (`minHeight = 32.dp`) ≈ 40: both become a **44 pt hit area**; the visible knob may stay 32 tall, drawn inset in
     the 44 pt cell (D24's "≤ 248 × 32" is the look, not the target);
   - web `.ui-switch4` (min-height 44 + a −4 px `::after`) and `.ui-switch` (44): pass;
   - refresh: app `UpdatedButton` is the whole date line at `heightIn(min = 44)`, web `.v4-sync` `min-height: 44px`:
     pass; the ↻ glyph is not the target. Add a test per platform that asserts ≥ 44 for these controls.
6. **Small items (9):**
   - *Coach off:* the Coach tab shows the state line, what the coach does (three plain rows: the morning note on
     Vandaag; answering questions and taking the check-in into the advice; proposing the week), and one Primary that
     opens Instellingen › Coach in the app (settings parity, never the browser). Proposed words: "De coach staat uit." ·
     "Staat hij aan, dan:" · "schrijft hij elke ochtend een korte noot op Vandaag" · "beantwoordt hij je vragen en
     neemt hij je check-in mee in je advies" · "stelt hij je week voor" · Primary "Coach aanzetten". Words need the
     lead's word table (Q6).
   - *Presteren chart:* the 7-day-sum line and the per-day bars share **one x scale and the same plot edges**; one
     caption row under the bars ("4 weken" left, the "je normaal" key right) replaces the caption between them; the
     line ends in its value label ("748", §6 direct label); the last bar carries the `ink` now cap; 12 pt between the
     plots; "Per dag" stays as the bars' label.
   - *`tabular-nums`* on every numeral that changes in place or sits in a column: tile values, Gereedheid N, kv values,
     legend values, end labels, time in the plan row (web `.num`; app `Numeral` / `tnum`).
   - *Empty Eten / Gewicht pages (web):* the domain header band (`<m>-tint`, eyebrow + a lede that says what is missing),
     one Primary ("Iets toevoegen" / "Gewicht invullen", existing words where they exist), and the page's first card
     as an empty frame (axes, "je normaal" key, caption "Nog geen …"); no illustration, no tinted box.

## 16. Proposed changes to `agent-os/standards/frontend/design-anti-patterns.md` (the lead applies them)

**Applied by the lead on 2026-12-08, with one change:** the accent-distance rule is split into day-state hues
≥ ΔE 10 and data hues ≥ ΔE 6. As proposed, "data ≥ 10" would have failed on our own Body Battery gold (6.1 in dark).

**Add** (dated 2026-12-08, V5-2, `docs/design/v5/system.md` §§11–15):

> - A state or data colour equal to the brand accent (the volt "Goed om te gaan" next to the volt Primary). The call
>   reads as a button and the button as a verdict. The accent is for controls only; no day, state or data hue may sit
>   within deuteranopia ΔE 10 of it in dark.
> - A pale accent fill with no edge on a pale canvas (volt on white, 1.2:1). The control has no boundary and its
>   selected state rests on font weight (WCAG 1.4.11). Light modes draw a 1.5 pt `ink` edge on every accent fill.
> - Every block its own floating card, or loose rows with no grouping (the because line, Past, spots, doors each on
>   their own). Group by job: one card per question (why, your body, where next), never a card in a card.
> - A phone-width Primary stretched across a desktop column. Primaries hug their label at every width.
> - Equal-width segments that force a long label onto two lines while short ones float ("Slaap & stress"). Segments
>   take their label's width; labels never wrap inside the control at default sizes.
> - The same values shown three ways on one page (take line, key-value rows and a range-bar card). The dashboard kit's
>   "show everything" default; each value once per page, in its best form.
> - Legend swatches with numbers only and the names in a sentence elsewhere. Name and value go next to the swatch.

**Replace** in the 2026-12-07 accent entry the clause "Fill only the one primary and the selected tab/sidebar item with
`accent`;" with "Fill only the one primary and the selected tab/sidebar item with `accent` (in light modes with a
1.5 pt `ink` edge);".

## 17. Questions for the lead

1. **Coach note position (needs ADR 0027 §6 and ADR 0024 §4.5 / D78).** O2 says "verdict first, always"; the note sits
   above the verdict by ADR 0027 §6 ("opening the app shows the coach's view of the day first"). I placed it directly
   under the hero (§13.1 row 3). It costs nothing on the fold (same items above the Primary). If the lead keeps ADR
   0027 as it is, the note goes back above the hero and nothing else changes. Either way the ADRs need the new order.
   *(Superseded by lead ruling 1, round 2: below Even checken on the phone.)*
2. **Flare and Pulse in light** now follow O4 (hue fill, ink label, ink edge; §2.2, §12; *replaced by V5-3 §2.5*). O4 named the Primary
   generally; I applied it to the themes so a theme never changes how a control is built. Revert = the 8 old values.
3. **Gewone dag vs HRV stays at 6.0** (from 5.6) in dark deuteranopia. More needs moving HRV (a domain identity) or a
   paler Goed (L ≥ 0.92, mint, not "fel"). I chose vivid Goed plus structure (the HRV mark no longer touches the hero).
4. **Light Body Battery is a bronze gold** (`#614905`). A brighter light gold (L ≈ 0.49) is 4.5 deutan ΔE from load
   orange; Gemini's `#8A6200` is 1.0. If the owner finds it too brown, the trade is load distance. *(Round 2: solved
   by moving light load, §11.2: gold `#8D630A`, load `#8F3B06`.)*
5. **3440 ultrawide** keeps the 1240 page cap (verdict 16ch, lines ≤ 70ch). A third column (the disclosure ledger
   beside the two) is possible later; not proposed now.
6. **Coach-off words** (§15.6) need the word tables (app + web parity) recorded by the lead.
7. **TodayFoldTest** order tests are rewritten, not deleted (§13.4); their names say "readouts come before the
   verdict", which O2 overturns.

**Lead rulings (2026-12-08):**
1. *(Round 2, replaces round 1's "directly under the hero".)* On the phone the coach note sits **below Even checken**
   (§13.1 row 6): directly under the hero it cost 156 pt above the Primary (mock 769 pt vs the 667 budget). On wide it
   stays at the top of the right column (§14). The owner wants the verdict first, always, and that includes the note.
   The lead writes the ADR 0027 §6 (incl. the N2 iPhone SE note exception, which falls away) and ADR 0024 §4.5 / D78
   deltas in the V5-2 batch, before the implementers start.
2. Flare and Pulse follow O4 in light: accepted. A theme swaps hues, never how a control is built.
3. Gewone dag vs HRV at 6.0: accepted. It stays above the 4.0 floor, the shapes carry identity, and the HRV mark no
   longer touches the hero.
4. *(Round 2, replaces "bronze accepted".)* The bronze read brown at icon and line size; light `load` moves deeper
   and redder instead, so light gold is `#8D630A` (light IC `#6A4C06`) with load `#8F3B06` (light IC `#6A2903`).
   Numbers: §11.2.
5. The 1240 page cap on ultrawide: accepted. No third column.
6. The coach-off words: the lead adds them to the nl/en word tables in the implementation briefs (app + web parity).
7. Agreed. The order tests are rewritten to assert the §13.1 order; none is deleted or disabled.
