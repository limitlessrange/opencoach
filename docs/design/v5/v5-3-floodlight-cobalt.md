# V5-3 "Floodlight & Cobalt": the colour delta on system.md (binding for batch V5-3)

- **Status: binding spec for V5-3** (designer, 2026-12-08). The owner picked **Floodlight & Cobalt, Goed a (volt)**
  from the palette round-2 preview ("Go!", 2026-12-08). This file is a **delta on `system.md`**. It replaces the
  colour values of system.md §2.1–§2.6 and §11.1, plus the metric → hue identity of §2.4. Everything else in system.md
  still holds: roles (§2.7), mechanism (§3), the day rule (§4), the domain rule (§5), charts (§6), §12 Primary/Secondary,
  and §§13–15. Do not edit system.md for V5-3. The lead folds this file in at the end of the batch.
- **Single source:** `v5-3-tokens.json` (next to this file). All tables below are output of
  `python3 -I tools/palette/check.py` (`--tokens`, `--tables`). Change a value in the JSON, run the checker, and paste.
  `--css` prints the 42 declarations per mode for `globals.css`. `--kotlin` prints the `GcColors` bodies and the theme
  maps for `Colors.kt`. Implementers copy from that output, not by hand.
- **Checker result on this file** (with §2.5, 2026-12-09): contrast 252 checks, 0 FAIL. Distance 186 checks, 0 FAIL,
  2 ACCEPTED (Goed = volt, dark and dark IC; ruling §2.1). Primary 51 checks, 0 FAIL. Ladder 12 checks, 0 FAIL.
  Screens 25 checks, 0 FAIL. Exit 0. (Before §2.5: contrast 222, distance 168, no Primary section.)
- **Amendment 2026-12-09:** §2.5 "Light Primary: Ink & volt" (owner choice). In light and light IC the Primary and the
  selected tab are an ink fill with a volt label, without an edge. It replaces every place below that said the light
  Primary is volt; each such place says so in one line.
- **Modes:** dark, light, dark IC, light IC. "Grote letters" (`data-display="large"`, app `withLargeText()`) uses the
  IC palette, as it does today. `data-mode` blocks copy the mode values. There is no other palette block in `globals.css`.
- **Preview** (not binding, may be wiped): scratchpad `palette2/` (`c2a.css`, `row-*.png`). §6 lists every value that
  differs from what the owner saw, and why.

## 1. What changes, in one screen

- **Canvas:** green-black/stone becomes a **cool slate** ramp (hue about 255–265). Dark `#0B0E14`, light `#F2F5F8`.
- **Accent:** still volt `#CBFF33` on the one Primary and the selected tab. Light `accent-text` gets deeper
  (`#476400` → `#3D5C00`) so the lime data stays ΔE ≥ 10 away from links. *§2.5 replaces this for light and light IC:
  there the Primary and the selected tab are an ink fill with a volt label (the floodlight on black).*
- **Day ladder:** Rustdag slate → Rustige dag sky → Gewone dag ice cyan → **Goed om te gaan volt**. One cool family
  that ends in the brand colour. The violet and emerald of V5-1/V5-2 are gone.
- **Data:** seven metric hues become **three tones**: **lime** (Eten, Presteren/load, Rusthartslag), **cyan** (HRV /
  Herstel), **cobalt** (Slaap, Body Battery, Gewicht). Every metric keeps its shape (■ ● ◆ ▲ ▮ ⬣ ▼) and its word.
  Two metrics share a tone only where shape, word and place keep them apart (§3).
- **Themes:** Flare and Pulse stay. Nine of their 32 values are retuned to pass against the new data tones (§2.3).
- **Unchanged:** token names and count (42 per mode), roles, the mechanism, all layouts.

## 2. Rulings (decided)

### 2.1 Goed om te gaan = the volt hero (lead ruling, owner choice "Goed a")

The Goed hero is the floodlight switching on. In dark and dark IC, `day-goed-sig` **is** `accent` (`#CBFF33`) on a deep
olive fill (`#1D2E08` / `#182806`). In light it is a pale-volt panel (`#E4FAAD`) with a deep-olive day word (`#355202`;
light IC `#273D03`), which is the readable form of volt, as `accent-text` is.

This is an **accepted collision** with the accent. The standard's rule "no day-state hue within deuteranopia ΔE 10 of
the accent in dark" is waived for Goed only. The checker prints it as ACCEPTED, and the standard needs the amendment
in §8. All other day states still clear it: ≥ 20.9 deutan under Volt, ≥ 18.4 under Flare and ≥ 12.3 under Pulse (§5.2).

**How the hero's own controls stay readable** (both clients):
1. **No accent fill inside any day panel.** The hero holds the day word, the stair, the verdict, "Gereedheid N ›" and, since
   2026-12-16, one reason line in the panel's own ink (system.md §4; its focus follows rule 2, its " ›" and quiet words rule 3).
   The only Primary that ever sits in the hero ("Nu ophalen") belongs to the pending hero, which is neutral `surface`
   (system.md §4). That stays as it is. So a volt pill never sits on a volt-lit panel.
2. **Focus inside the hero is `day-<s>-ink`, not `accent-text`.** Web: the hero element that carries `data-day` also
   sets `--focus: var(--day-ink)`. App: the hero's focus/pressed indication (Gereedheid row, the verdict link) uses
   `dayTone.ink`. The reason: a volt ring around "Gereedheid" beside a volt day word reads as decoration, not as focus.
   Day ink on its fill is ≥ 13.28:1 (graphics need 3, IC 4.5). Without this rule the ring would still pass
   (`accent-text` on the Goed fill: 12.37 / 6.81 / 13.62 / 10.98), so this is a clarity rule, not a contrast fix.
   It applies to all four days, so one rule covers the hero.
   App, as built (step 2, lead ruling): the hero's controls draw no focus or pressed state at all (`gcClickable` has
   `indication = null`, `Basics.kt:56–59`; the Gereedheid row is `TodayScreen.kt:671–675`), so nothing there can turn
   volt. If the app ever draws one, it uses `dayTone.ink`. No new indication is added in V5-3.
3. **"Gereedheid N ›" and the stair outline stay `day-<s>-ink2`** (Goed: 7.20 / 8.66 / 9.96 / 16.33 on the fill).
   Never volt.
4. **Light mode** (*§2.5 replaces the V5-3 text of 2026-12-08: volt Primary with an ink edge, pressed `accent-tint`
   close to the Goed fill*): the Primary below the hero is an **ink** pill with a volt label, inside the white Even
   checken card. Ink on the pale-volt Goed fill is 17.1:1 and on white 19.3:1, so the button and the panel can never be
   mistaken for each other, and its pressed fill (`#2A303C`; light IC keeps its black fill, R1) is nowhere near
   the Goed fill. The only volt on a light Today is then the Goed panel and the Primary's label: one is a surface, the
   other a word on black. The pending hero's "Nu ophalen" (rule 1) is the same ink Primary on the neutral `surface`.
   *(2026-12-16: the check-in card has no Primary any more, system.md §13.5; the rule holds for the next-step cards.)*

### 2.2 The logo mark keeps `--accent-text`

It needs no code change. It follows the new values automatically: dark `#CBFF33`, light `#3D5C00` (7.69:1 on white,
7.03 on `bg`), dark IC `#D6FF5C`, light IC `#273A00`, and the theme `accent-text` under Flare/Pulse (V5-2 behaviour).
`docs/design/brand/README.md` line 29 names `#476400`. The lead updates that line to `#3D5C00`. The static brand files
(`opencoach-*.svg`, `frontend/app/icon.svg`, `apple-icon.tsx`) use the old canvas `#0A0B0A` / `#F1F2EE`; see §7 step 1.

### 2.3 Flare and Pulse: they stay (designer decision), retuned

**Why they stay.**
- The old worry is gone. In V5-2 Flare sat near `load` orange and Pulse near `food` pink (system.md §10 Q2). The data
  is now lime, cyan and cobalt, so an orange or pink control is **further** from every data hue than before.
- Swapping four tokens still cannot recolour meaning.
- The setting shipped today, and the owner welcomed themes.
- Against the cool slate neutrals, both still read as "fel" sports accents. Orange on slate is the classic blue/orange
  sports complement.

**What was measured and fixed.** With the V5-2 values, the checker found 12 failures, all in deuteranopia:
- Flare's links against the lime data: light 1.70, light IC 2.29, dark 5.76. In deutan vision, burnt orange and olive
  lime are one colour.
- Pulse against the cyan data: dark 5.56, dark IC 2.30. Pulse against the Rustdag word: 6.83 (needs 10 in dark).

The fix keeps each theme's hue family. It moves lightness, so the theme separates by L where deutan vision loses hue:

| Theme · token | dark | light | dark IC | light IC |
|---|---|---|---|---|
| Flare `accent` | `#FF7A1A` (same) | `#FF7A1A` (same) | `#FF8C3A` → **`#F08944`** | `#FF8C3A` → **`#F08944`** |
| Flare `accent-text` | `#FF8C3A` → **`#F08944`** | `#B04A00` → **`#91380E`** | `#FFAA70` → **`#F2AF90`** | `#833700` → **`#5F2D16`** |
| Pulse `accent` | `#FF4FA3` → **`#FD70A7`** | `#FF4FA3` → **`#FD70A7`** | `#FF6FB3` → **`#FF5C89`** | `#FF6FB3` → **`#FF5C89`** |
| Pulse `accent-text` | `#FF6FB3` → **`#FD70A7`** | `#C2185F` (same) | `#FF9ACB` (same) | `#921046` → **`#76183C`** |
| both `on-accent` | new `ink` `#0B0E14` | `#0B0E14` | `#000000` | `#000000` |

*§2.5 replaces the light and light IC columns of `accent` and `on-accent` (2026-12-09):* there the theme's hue moves
from the fill to the label. Flare light `accent` `#0B0E14` / `on-accent` `#FF7A1A`, light IC `#000000` / `#F08944`;
Pulse light `#0B0E14` / `#FD70A7`, light IC `#000000` / `#FF5C89`. `accent-text` and `accent-tint` are as above.

`accent-tint` is unchanged for both themes.

The theme hues stay mode-independent, so the Kleur swatches (`--sw-*`) keep one value per contrast level (§2.5: the
hue is the dark `accent` and the light `on-accent`; the checker asserts they are equal):
- Volt `#CBFF33`;
- Flare `#FF7A1A`, IC `#F08944`;
- Pulse `#FD70A7`, IC `#FF5C89`.

Visible cost:
- Pulse becomes a little lighter and less blue: a hot pink, not magenta.
- Flare links in light are brick (`#91380E`), and in light IC deep brown.
- Under Flare/Pulse, the Goed hero is still volt while the controls are orange/pink. That is the V5-2 situation
  (Goed ≠ accent), which is fine. The "hero = brand colour" moment belongs to Volt, the default.

*Not an owner question.* Retiring the themes would be one, and I do not propose it.

### 2.4 Metric → tone: one change from the brief's mapping

| Tone | Metrics | Shapes |
|---|---|---|
| **lime** | Eten (`food`), Presteren / load (`load`), Rusthartslag (`rhr`) | ⬣ ▮ ◆ |
| **cyan** | HRV / Herstel (`hrv`) | ● |
| **cobalt** | Slaap & stress (`sleep`), Body Battery (`bb`), Gewicht (`weight`) | ■ ▲ ▼ |

The brief suggested `bb` lime and `rhr` cobalt. That puts Body Battery and Belasting, both lime, **side by side**:
- in the readiness slot bar on Cijfers/Dag (order SLEEP, HRV, RESTING_HR, BODY_BATTERY, LOAD; `lib/api.ts:378`);
- in the Verloop small multiples.

In a part-to-whole bar, two touching segments of one colour read as one segment. Swapping `bb` ↔ `rhr` makes every
neighbour in those orders differ (cobalt · cyan · lime · cobalt · lime) and keeps Herstel (hrv, rhr, bb) three
different tones. The price is Workout detail, where heart rate (`rhr`) and the load marker are both lime. Those are a
line plus zone bars against a single bar glyph in the header, never one plot. Today is identical under both mappings.

**Rule (binding):** the metrics on one screen get different tones. Where that cannot hold (7 metrics, 3 tones), two
same-tone metrics must:
- never touch (adjacent segments, rows or tiles);
- never share a plot;
- each carry their own shape and word.

`check.py` asserts both: adjacent pairs must differ, and every same-tone pair needs a written reason in
`v5-3-tokens.json` → `screens`.

### 2.5 Light Primary: Ink & volt (owner, 2026-12-09)

**The finding.** On the iPhone in light mode the owner found the green very extreme on white. Volt on white is 1.17:1 and on `bg` 1.04:1. Only the 1.5 pt ink edge of system.md §12 gave the button a
boundary, so a glaring block sat on a white page. Of three options (A ink & volt, B olive, C cobalt) he chose **A**.

**The ruling.** In **light and light IC**, the one Primary and the selected tab / sidebar item are an **ink fill with
the theme's hue as the label and icon**. The volt stays the brand: on white it becomes a light on black, not a block.
- **No edge in any mode.** The ink fill is 19.32:1 on `surface` and 17.65 on `bg` (light IC 21.00 / 18.19), so it
  carries its own boundary (WCAG 2.2 SC 1.4.11). `--accent-edge` and the app's `primaryEdge` / `selectedEdge` go.
- **Dark and dark IC: unchanged** (volt fill, ink label, no edge, press = the 0.97 scale only).
- **Links, the focus ring, the selected-segment ring and the logo mark stay `accent-text`:** olive `#3D5C00` in light
  (7.69 on `surface`, 7.03 on `bg`) and `#273A00` in light IC.
- The token model holds: still the four `accent*` tokens per (mode × contrast × theme), still 42 per mode. Only the
  light values change, and in light the hue moves from `accent` to `on-accent`.

**Values** (from `check.py --tokens`; theme × contrast in light; dark columns as in §4.2 and §2.3):

| Light | `accent` (fill) | `on-accent` (label, icon) | `accent-text` | `accent-tint` | label / fill |
|---|---|---|---|---|---|
| Volt | `#0B0E14` | `#CBFF33` | `#3D5C00` | `#EEF8D2` | 16.46 |
| Volt, light IC | `#000000` | `#CBFF33` | `#273A00` | `#E6F3C2` | 17.89 (need 7) |
| Flare | `#0B0E14` | `#FF7A1A` | `#91380E` | `#FDE9D9` | 7.41 |
| Flare, light IC | `#000000` | `#F08944` | `#5F2D16` | `#FCE3CF` | 8.37 (need 7) |
| Pulse | `#0B0E14` | `#FD70A7` | `#C2185F` | `#FCE4EF` | 7.41 |
| Pulse, light IC | `#000000` | `#FF5C89` | `#76183C` | `#FADCE9` | 7.14 (need 7) |

Two invariants, both asserted by the checker (section "primary"):
- the light fill **is** the mode's `ink` (`#0B0E14`, light IC `#000000`);
- the light label **is** the theme's hue, which is its dark `accent` and its Kleur swatch (`--sw-*`).

**Light IC label.** It stays `#CBFF33`, not the dark IC link colour `#D6FF5C`: 17.89:1 is already far above 7, and the
label then equals the swatch and the brand file. `#D6FF5C` would give 18.32.

**Flare and Pulse follow the same pattern (designer decision, measured).**
- As fills on white, `#FF7A1A` and `#FD70A7` are 2.61:1 on `surface` and 2.38 on `bg`. That is below 3:1, so they
  would still need the ink edge. They would also stay a saturated block on a white page: the same complaint in another
  hue.
- As labels on ink they read 7.41 / 7.41, and in light IC 8.37 / 7.14: every one passes the IC text bar of 7.
- One build rule for every theme keeps system.md §12 "a theme changes only the hue, never how a Primary is made"
  true, and it removes the edge everywhere.
- Orange on black and pink on black are classic sports pairings, so the themes keep their "fel".

**Pressed** (not a token, a rule like the old edge; `v5-3-tokens.json` → `primary`; web `--accent-press` /
`--on-accent-press`, app `primaryFill(pressed)`):

| Mode | Pressed fill | Pressed label | Label / fill (Volt · Flare · Pulse) | Fill vs resting fill |
|---|---|---|---|---|
| light | `#2A303C` (slate) | `on-accent` (unchanged) | 11.28 · 5.07 · 5.08 (need 4.5) | ΔE 14.5 (need 10) |
| light IC (R1) | `accent` (unchanged, `#000000`) | `on-accent` (unchanged) | as resting: 17.89 · 8.37 · 7.14 | scale only |
| dark, dark IC | `accent` (unchanged) | `on-accent` | as resting | scale only (V5-2) |

- **Light:** `#2A303C` is the value of the owner's preview. It is a lighter ink, so the press reads as "the light
  dims".
- **Light IC: the scale only, like dark** (lead ruling R1, 2026-12-09). Fill and label stay as they are, and the 0.97
  scale is the cue (none under Reduce Motion, as in V5-2). *R1 replaces the IC swap* (hue fill, black label while
  pressed): a volt or pink fill on white, even for a moment, is what the owner objected to. A slate press is not
  possible here either, because no fill between black and the IC labels keeps Pulse at 7:1 (`#0B0E14` gives 6.57,
  `#2A303C` 4.50). The checker's `press_vs_fill` (ΔE ≥ 10) applies to light only.
- The pressed label is `on-accent` in every mode. The web keeps `--on-accent-press` (always `var(--on-accent)`) as the
  one hook for it; the app needs no `primaryLabel`.
- `#2A303C` lives on the web in the light `--accent-press` declarations, and in the app as one constant in `Colors.kt`.
  It never lives in a component (the FloodlightColorsTest hex rule).

**Disabled:** unchanged. The fill is `surface2`, the label is `ink2` on the web and `ink3` in the app, and there is no
edge. The step from an ink Primary to a pale disabled one is larger than it was from volt.

**`accent-tint` in light: own value, not `#E6EBF1`.** With an ink Primary, the tint has one job left: the selection wash
(web `::selection`, app `TextSelectionColors`).
- The preview's `#E6EBF1` **is** `surface2`. Selected text on a segmented track, a disabled Primary or any `surface2`
  row would show no wash (ΔE 0), and on `bg` the wash would be ΔE 3.1.
- So the V5-3 pale volt stays: `#EEF8D2`, light IC `#E6F3C2`. It is ΔE 6.35 / 6.26 / 5.46 from `surface` / `surface2`
  / `bg` (light IC 8.74 / 7.75 / 7.17), with ink on it at 17.47 (17.96).
- It is also the one volt trace on light text surfaces, so a selection says "OpenCoach" and does not look grey.
- The checker now requires every theme's tint to sit ΔE ≥ 3 from `surface`, `surface2` and `bg`. The lowest is Pulse
  light on `surface2`, 3.24.
- Inside the Goed hero the volt wash is faint (ΔE 5.2 from the Goed fill). That is acceptable: a wash has no contrast
  requirement, and the selected text stays ink.

**Focus ring around an ink Primary:** `accent-text` (2 pt, offset 2), drawn on the card around the button. It measures
7.69 on `surface` (light IC 12.42). Ring against the fill is 2.51 (info only: the 2 px gap of `surface` separates
them). The ring therefore reads as an olive outline around a black pill, not as part of it.

**Every consumer of the accent fill, and what it becomes in light** (dark: unchanged in every row):

| # | Consumer | Web | App | Light and light IC |
|---|---|---|---|---|
| 1 | Primary button | `app/ui.css:175–177` (`.ui-btn`, `.wk-primary`, `.v3-btn`, `.bm-primary`) | `components/GcButtons.kt:190–199` (`ActionKind.Primary`); `screens/food/FoodParts.kt:342–362` (`CommitCapsule`) | ink fill, hue label, **no edge** |
| 2 | Pressed Primary | `app/ui.css:178` (+ scale `:189`) | `theme/PrimaryLook.kt:35–36` `primaryFill`; `GcButtons.kt:196`; `FoodParts.kt:357, 361` | table above: light `#2A303C`, the label stays; light IC and dark: the scale only. *R1 replaces the IC swap* |
| 3 | Disabled Primary | `app/ui.css:184` | `GcButtons.kt:196` (`disabled*`); `FoodParts.kt:357, 361` | unchanged |
| 4 | Busy spinner | (none) | `GcButtons.kt:185` | `onAccent`: a volt spinner on ink, no code change |
| 5 | Selected dock tab ("Vandaag") | `app/ui.css:35` | `components/Navigation.kt:103–111` (`TabBar`) | **yes, an ink pill with a volt icon and label**; the dock capsule stays `surface` |
| 6 | Selected sidebar item (wide) | `app/ui.css:402` (`.ui-tabs a[aria-current]`, `.ui-nav-settings[aria-current]`) | `Navigation.kt:118–131` (`SidebarItem`) | as 5 |
| 7 | iOS native tab bar (P1) | – | `iosApp/GarminCoach/GarminCoachApp.swift:45–48, 371–382`; `AccentColor.colorset`; `theme/ThemeChoice.kt:25–28` | unchanged: the system tints the selected item with `accent-text` (olive in light), no pill |
| 8 | The light edge | `app/globals.css` `--accent-edge` in 12 blocks (L96, 117, 134, 151, 198, 216, 239, 253, 268, 282, 296, 309); `ui.css:35, 177, 402` `box-shadow` | `PrimaryLook.kt:14–33`; `GcButtons.kt:193, 197`; `FoodParts.kt:358`; `Navigation.kt:104, 122` | **removed in every mode** |
| 9 | Switch "on" | `components/notify/notify.css:21–24` (`.nf-switch`) | `components/GcChoices.kt:385–396` (`ToggleSwitch`) | unchanged: ink track, `surface` knob. A switch is not the Primary, so it never gets the volt label |
| 10 | Segmented knob, swatch ring, day toggles | `ui.css:203, 211, 434, 447`; `status.css:478`; `energy.css:102`; `coach-settings.css:149`; `appearance.css:8`; `body-map.css:88, 473` | `components/Basics.kt:184`; `GcChoices.kt:99–115` | unchanged: `surface` knob + 1.5 pt `accent-text` ring |
| 11 | Checkbox, native inputs | `ui.css:267, 288`; `coach-settings.css:68` (`accent-color: var(--ink)`) | `GcChoices.kt:349–352` | unchanged (ink) |
| 12 | Selected filter chip | `ui.css:264` (ink fill, `surface` label) | `theme/MaterialMapping.kt:29–30` (`secondaryContainer = ink`) | unchanged. **New rule: the volt (hue) label on ink belongs to the Primary and the selected tab alone.** Any other ink-filled control keeps a `surface` label, so a selected chip never reads as a Primary |
| 13 | Links, Plain buttons, back, focus ring | `ui.css:67, 68, 88, 139, 182`; `status.css:152`; `coach-note.css:11`; `globals.css:97, 426–429` | `GcButtons.kt` Plain (`accentText`) | unchanged `accent-text` |
| 14 | Selection wash | `globals.css:405–407` | `theme/GcTheme.kt:114` | `accent-tint`, pale volt (above). No longer the press |
| 15 | Kleur swatches | `globals.css:345–351` (values unchanged, fix the comment "each theme's `accent` for the current mode"); `components/settings/appearance.css:1–5, 10` (comment) | `screens/settings/AppearanceRows.kt:67–68` | **the app must change:** `accentsFor(theme).accent` is ink in light, so all three swatches would turn black. The swatch is the hue: `accentsFor(theme).let { if (isDark) it.accent else it.onAccent }` (= `--sw-*`) |
| 16 | Logo mark | `ui.css:393`; `components/auth/auth.css:15`; comment `components/ui/Icons.tsx:46` | – | unchanged `accent-text`. Fix the Icons.tsx comment: it says `--accent`, the CSS reads `--accent-text` |
| 17 | Material `primary` | – | `MaterialMapping.kt:27` (`primary = ink`) | unchanged |
| 18 | Progress bars, chips with data, plots | none: a grep for `--accent` / `.accent` finds no reader outside rows 1–16 | none | – |

On the web, `--accent` and `--on-accent` are read in exactly two rules (`ui.css:35/402` tabs and `:177` Primary). So in
light the web change is values only, plus removing the edge and adding the press label. In the app, the change is
`Colors.kt` plus `PrimaryLook.kt`, the four edge call sites, and the swatch.

## 3. Screens where two same-tone metrics meet (and what keeps them apart)

| Screen (web + app) | Metrics | Same tone | Kept apart by |
|---|---|---|---|
| Today (phone, wide) | food, weight, load, hrv, sleep | food + load (lime) | Eten tile (tint panel, ⬣, "Eten", kcal bar) vs the 36 px plan badge (sport glyph, under "Gepland"): a tile vs a chip, different shape and word |
| Today | | weight + sleep (cobalt) | Gewicht tile (▼, "Gewicht") vs the Slaap mini inside the disclosure (■, "Slaap & stress"): far apart |
| Cijfers / Dag slot bar + legend | sleep, hrv, rhr, bb, load | sleep + bb (cobalt); rhr + load (lime) | slots 1 & 4 and 3 & 5, never touching; legend = shape + name + value (system.md §15.4) |
| Verloop small multiples | same five | same pairs | rows 1 & 4, 3 & 5; each row has its own plot and its shape + word |
| Wat werkt effect strips | sleep, hrv, rhr, bb | sleep + bb | separate strips with their own titles; in "Per sessietype" a sleep row can sit between two bb rows, so every row's sentence names its metric, also the "unclear" one ("Na hardlopen: slaap niet duidelijk anders …"; Step 3 review) |
| Dag / Cijfers band list (web) | sleep, hrv, rhr, bb, load | rhr + load (lime) | when bb is missing, the rhr and load rows touch: allowed under the list-row rule below (diamond vs bar, own name, own track) |
| Workout detail | rhr, load | rhr + load (lime) | HR line and zones 4–5 vs the header load marker; never one plot |
| Herstel | hrv, rhr, bb | none (cyan, lime, cobalt) | – |
| Week / Plan | load, weight | none | – |
| Energie | bb | – | – |

**List-row rule (lead, Step 3 review, 2026-12-09):** in a list of rows (not a bar, not a plot), two same-tone rows may
touch when each row carries its own shape AND names its metric in words. A row whose only metric cue is the coloured
mark breaks §2.4. Plan intensity words ("Zwaar", …) are `ink`; the `load` tone stays on the stair glyph only, so a
data word never reads as an `accent-text` link.

Tints: each tone has **one** tint per mode, and every metric of the tone uses it. Eten (lime tint) and Gewicht (cobalt
tint) stay side by side as two different tiles, as the owner saw. The Body Battery training blocks (system.md §4) are
now cobalt tint.

## 4. Tokens (all values; from `check.py --tokens`)

### 4.1 Neutrals

| Token | dark | light | darkIC | lightIC |
|---|---|---|---|---|
| `bg` | `#0B0E14` | `#F2F5F8` | `#000000` | `#EBEFF4` |
| `surface` | `#131822` | `#FFFFFF` | `#0E1219` | `#FFFFFF` |
| `surface2` | `#1C2230` | `#E6EBF1` | `#181E29` | `#E0E6EE` |
| `hair` | `#252C3B` | `#D5DCE5` | `#66718A` | `#8A94A3` |
| `edge` | `#6E7A90` | `#74808F` | `#BFC8D6` | `#454E5D` |
| `ink` | `#F2F5FA` | `#0B0E14` | `#FFFFFF` | `#000000` |
| `ink2` | `#B8C1D1` | `#444C5C` | `#DCE2EC` | `#2A303C` |
| `ink3` | `#929CAE` | `#5A6374` | `#C5CCD8` | `#3A4250` |

Secondary buttons (system.md §12, both clients): the 1 pt `edge` outline is ≥ 3:1 on **both** `bg` and `surface` in
every mode:
- dark 4.46 / 4.10;
- light 3.67 / 4.02;
- dark IC 12.45 / 11.12;
- light IC 7.27 / 8.40.

The disabled Secondary uses `hair`, which is decorative (no requirement): 1.27 / 1.38 / 3.84 / 3.07 on `surface`.

### 4.2 Accent (Volt)

| Token | dark | light | darkIC | lightIC |
|---|---|---|---|---|
| `accent` | `#CBFF33` | `#0B0E14` | `#CBFF33` | `#000000` |
| `on-accent` | `#0B0E14` | `#CBFF33` | `#000000` | `#CBFF33` |
| `accent-text` | `#CBFF33` | `#3D5C00` | `#D6FF5C` | `#273A00` |
| `accent-tint` | `#262E0E` | `#EEF8D2` | `#2B350C` | `#E6F3C2` |

*§2.5 (2026-12-09) replaces the light and light IC `accent` / `on-accent`, which were `#CBFF33` / `#0B0E14` (IC
`#000000`): Ink & volt. Pressed Primary (rule, not a token): light `#2A303C` + `on-accent`; light IC and the dark modes
keep the fill (scale only; R1 replaces the IC swap).*

### 4.3 Day ramp (`fill` · `ink` · `ink2` · `sig`; the Today hero only)

| Token | dark | light | darkIC | lightIC |
|---|---|---|---|---|
| `day-rust-*` | `#161B26` · `#F2F5FA` · `#ADB1B9` · `#7E8BAE` | `#E6EAF2` · `#0B0E14` · `#3F424A` · `#4C6294` | `#10151F` · `#FFFFFF` · `#C9CACD` · `#AFBEDF` | `#E6EAF2` · `#000000` · `#131314` · `#384A75` |
| `day-rustig-*` | `#112238` · `#F2F5FA` · `#ACB4C0` · `#5CB8FF` | `#DCEBFA` · `#0B0E14` · `#3D434B` · `#175D9B` | `#0B1B2F` · `#FFFFFF` · `#C8CCD2` · `#9CD4FC` | `#DCEBFA` · `#000000` · `#111315` · `#07447C` |
| `day-gewoon-*` | `#0E2930` · `#F2F5FA` · `#ACB7BC` · `#A6E6EE` | `#D6F3F5` · `#0B0E14` · `#3B444A` · `#0E5C63` | `#07222A` · `#FFFFFF` · `#C8CED0` · `#ABE6ED` | `#D6F3F5` · `#000000` · `#101415` · `#16434B` |
| `day-goed-*` | `#1D2E08` · `#F2F5FA` · `#B0B9B0` · `#CBFF33` | `#E4FAAD` · `#0B0E14` · `#3E463B` · `#355202` | `#182806` · `#FFFFFF` · `#CBD0C8` · `#CBFF33` | `#E4FAAD` · `#000000` · `#12150B` · `#273D03` |

`ink` = the mode's `ink` on every day. `ink2` = `ink` mixed into the fill in OKLab:
- 72 % in normal modes;
- 80 % in IC (so ≥ 7:1).

The preview's `color-mix()` is replaced by these literal hexes, because Compose has no `color-mix`.

### 4.4 Data tones (`line` · `tint`) and which metric tokens take them

| Tone | dark | light | darkIC | lightIC |
|---|---|---|---|---|
| lime → `rhr`, `load`, `food` | `#96DC2C` · `#223121` | `#4C7C00` · `#F2F6EF` | `#96DC2C` · `#1E2A22` | `#2C5C0A` · `#F6F8F5` |
| cyan → `hrv` | `#23D4D4` · `#172F35` | `#077A87` · `#F0F5F6` | `#2AC3BB` · `#16272C` | `#005E66` · `#F5F8F8` |
| cobalt → `sleep`, `bb`, `weight` | `#7099FF` · `#1D263B` | `#194BCE` · `#EEF3FD` | `#87B1FD` · `#1C2533` | `#0D37AB` · `#F4F7FC` |

So `--sleep`, `--bb` and `--weight` carry the same values, and so do `--rhr`, `--load` and `--food`. The 14 domain
token **names** stay. No caller changes; only values. How the tints are made:
- light: 7 % line on white;
- light IC: 4 %, needed for line-on-tint ≥ 7;
- dark: 20 % line into `bg`;
- dark IC: 14 % into `surface`.

Light IC tints are very pale. That is the price of 7:1 text on them.

### 4.5 Themes: the table in §2.3, as JSON `themes`.

## 5. Checks (from `check.py --tables`)

Rules, in `v5-3-tokens.json` → `rules` / `rules_ic`:
- **Contrast:** text 4.5 (IC 7); graphics 3 (IC 4.5).
- **Data tones apart:** ΔE ≥ 12 normal / ≥ 10 deutan (IC 10 / 8).
- **Data vs `accent` and `accent-text`, every theme:** ≥ 10 normal / ≥ 6 deutan.
- **Day `sig` vs the accent, dark modes, every theme:** deutan ≥ 10. Goed under Volt is ACCEPTED.
- **Day `sig` vs data:** ≥ 8 normal / ≥ 4 deutan (IC 6 / 4).
- **Ladder neighbours:** ≥ 5 / ≥ 4.
- **Ladder L:** rises ≥ 0.04 per step in the dark modes (as V5-2), falls ≥ 0.025 per step in the light modes (new:
  V5-2 had no light order).

### 5.1 Contrast (WCAG 2.x)

| Pair | dark | light | darkIC | lightIC |
|---|---|---|---|---|
| ink / surface | 16.27 | 19.32 | 18.76 | 21.00 |
| ink / bg | 17.68 | 17.65 | 21.00 | 18.19 |
| ink2 / surface | 9.81 | 8.63 | 14.41 | 13.24 |
| ink2 / bg | 10.66 | 7.88 | 16.13 | 11.46 |
| ink2 / surface2 (segment labels on the track) | 8.77 | 7.20 | 12.84 | 10.54 |
| ink3 / surface | 6.42 | 6.05 | 11.62 | 10.12 |
| ink3 / bg | 6.98 | 5.53 | 13.00 | 8.76 |
| ink3 / surface2 | 5.75 | 5.05 | 10.35 | 8.06 |
| edge / surface | 4.10 | 4.02 | 11.12 | 8.40 |
| edge / bg | 4.46 | 3.67 | 12.45 | 7.27 |
| hair / surface (info) | 1.27 | 1.38 | 3.84 | 3.07 |
| on-accent / accent | 16.46 | 16.46 | 17.89 | 17.89 |
| accent-text / surface (links, focus, logo) | 15.14 | 7.69 | 16.37 | 12.42 |
| accent-text / bg | 16.46 | 7.03 | 18.32 | 10.75 |
| ink / accent-tint | 12.99 | 17.47 | 12.98 | 17.96 |
| accent / surface · bg (fill boundary, no edge; §2.5; graphic) | 15.14 · 16.46 | 19.32 · 17.65 | 15.99 · 17.89 | 21.00 · 18.19 |
| press-label / press (pressed Primary; §2.5) | 16.46 | 11.28 | 17.89 | 17.89 |
| accent-text / accent (focus ring beside the fill, 2 px gap; info) | 1.00 | 2.51 | 1.02 | 1.69 |
| [flare] on-accent / accent | 7.41 | 7.41 | 8.37 | 8.37 |
| [flare] accent-text / surface · bg | 7.08 · 7.70 | 7.56 · 6.91 | 10.11 · 11.31 | 11.21 · 9.71 |
| [flare] ink / accent-tint | 14.19 | 16.40 | 14.59 | 17.03 |
| [flare] accent / surface · bg (fill boundary) | 6.81 · 7.41 | 19.32 · 17.65 | 7.48 · 8.37 | 21.00 · 18.19 |
| [flare] press-label / press | 7.41 | 5.07 | 8.37 | 8.37 |
| [pulse] on-accent / accent | 7.41 | 7.41 | 7.14 | 7.14 |
| [pulse] accent-text / surface · bg | 6.82 · 7.41 | 5.85 · 5.35 | 9.59 · 10.74 | 10.68 · 9.25 |
| [pulse] ink / accent-tint | 14.89 | 16.08 | 15.49 | 16.48 |
| [pulse] accent / surface · bg (fill boundary) | 6.82 · 7.41 | 19.32 · 17.65 | 6.38 · 7.14 | 21.00 · 18.19 |
| [pulse] press-label / press | 7.41 | 5.08 | 7.14 | 7.14 |

*§2.5 replaces two V5-3 rows: "Primary 1.5 pt ink edge" (light 16.46, light IC 17.89; the edge is gone) and "accent / bg
(info)" (light 1.07, light IC 1.02; the fill is now ink). `on-accent / accent` keeps its numbers: the same two colours,
swapped. The new "primary" section of the checker (51 checks) holds the invariants of §2.5, the pressed-fill distance
and the selection-wash distances; `--tables` prints it. In light, the data tones are also measured against `on-accent`
(the hue now sits on the label): lowest Flare lime 29.3 / 21.0 and Pulse lime 35.9 / 22.4 (need 10 / 6).*
| day rust: ink · ink2 · sig / fill | 15.77 · 8.01 · 5.08 | 16.02 · 8.33 · 5.00 | 18.28 · 11.15 · 9.79 | 17.42 · 15.40 · 7.24 |
| day rustig: ink · ink2 · sig / fill | 14.67 · 7.67 · 7.45 | 15.92 · 8.23 · 5.63 | 17.33 · 10.75 · 10.92 | 17.31 · 15.35 · 8.14 |
| day gewoon: ink · ink2 · sig / fill | 13.94 · 7.44 · 11.01 | 16.56 · 8.52 · 6.59 | 16.52 · 10.38 · 12.01 | 18.00 · 15.89 · 9.28 |
| day goed: ink · ink2 · sig / fill | 13.28 · 7.20 · 12.37 | 17.09 · 8.66 · 7.87 | 15.61 · 9.96 · 13.30 | 18.58 · 16.33 · 10.58 |
| Goed hero: accent-text / goed fill (info, §2.1) | 12.37 | 6.81 | 13.62 | 10.98 |
| lime: / surface · / tint · / bg (graphic) | 10.64 · 8.22 · 11.56 | 5.01 · 4.58 · 4.58 | 11.23 · 8.92 · 12.57 | 7.95 · 7.44 · 6.88 |
| cyan: / surface · / tint · / bg | 9.68 · 7.65 · 10.52 | 5.07 · 4.61 · 4.63 | 8.60 · 7.07 · 9.62 | 7.52 · 7.04 · 6.51 |
| cobalt: / surface · / tint · / bg | 6.51 · 5.52 · 7.07 | 7.15 · 6.42 · 6.53 | 8.70 · 7.15 · 9.74 | 9.76 · 9.09 · 8.45 |
| ink · ink2 / lime-tint | 12.57 · 7.58 | 17.66 · 7.89 | 14.90 · 11.45 | 19.66 · 12.39 |
| ink · ink2 / cyan-tint | 12.86 · 7.75 | 17.57 · 7.85 | 15.43 · 11.86 | 19.66 · 12.40 |
| ink · ink2 / cobalt-tint | 13.80 · 8.32 | 17.36 · 7.75 | 15.42 · 11.85 | 19.56 · 12.33 |

Lowest required pairs:
- text: light lime on lime-tint 4.58, and light cyan on cyan-tint 4.61 (need 4.5). Dark IC cyan on its tint 7.04,
  light IC cyan on its tint 7.04 (need 7);
- graphics: light `edge` on `bg` 3.67 (need 3).

Compared with V5-2 (§2.6 there): light `edge`/`bg` 3.60 → 3.67, and light `accent-text` 6.79 → 7.69 on `surface`.

### 5.2 Distance (OKLab ΔE ×100, normal / deuteranopia)

| Pair | dark | light | darkIC | lightIC |
|---|---|---|---|---|
| data lime – cyan | 19.4 / 19.7 | 15.3 / 15.2 | 19.4 / 19.9 | 11.7 / 11.5 (IC need 10 / 8) |
| data lime – cobalt | 35.7 / 34.0 | 33.1 / 30.9 | 30.5 / 28.0 | 28.1 / 25.8 |
| data cyan – cobalt | 19.1 / 15.8 | 18.5 / 16.3 | 14.3 / 9.5 (IC need 10 / 8) | 16.9 / 14.8 |
| [volt] data lime – accent · accent-text | 11.6 / 11.1 · same | 40.7 / 40.3 · **10.2 / 10.0** | 11.6 / 11.1 · 12.7 / 11.7 | 51.7 / 51.4 · 11.2 / 10.6 |
| [volt] data cyan – accent · accent-text (lowest) | 25.7 / 26.2 | 16.4 / 15.9 | 27.0 / 27.4 | 15.6 / 15.0 |
| [volt] data cobalt – accent · accent-text (lowest) | 42.4 / 41.5 | 30.4 / 28.8 | 34.3 / 33.5 | 26.8 / 25.6 |
| [flare] data – accent / accent-text (lowest) | lime 24.5 / 8.4 | lime 20.8 / 6.5 | lime 21.6 / 8.1 | lime 16.1 / 6.3 |
| [pulse] data – accent / accent-text (lowest) | cyan 31.2 / 7.0 | lime 31.3 / 7.2 | cyan 25.8 / 7.3 | lime 23.4 / 7.1 |
| day `sig` – accent, deutan, dark modes (lowest non-Goed; volt · flare · pulse) | 21.3 · 23.1 · 12.3 | – | 20.9 · 18.4 · 12.5 | – |
| day goed `sig` – volt accent | **0 (ACCEPTED, §2.1)** | – | **0 (ACCEPTED)** | – |
| day rust `sig` – data (lowest) | cobalt 11.8 / 11.9 | cyan 8.9 / 5.1 | cobalt 8.1 / 8.7 | cyan 8.1 / 5.0 |
| day rustig `sig` – data (lowest) | cobalt 8.2 / 7.0 | cobalt 9.6 / 8.4 | cobalt 10.0 / 10.2 | cobalt 8.6 / 7.7 |
| day gewoon `sig` – data (lowest) | cyan 11.6 / 9.7 | cyan 9.8 / 9.5 | cyan 16.0 / 14.7 | cyan 8.8 / 8.3 |
| day goed `sig` – data (lowest) | lime 11.6 / 11.1 | lime 13.7 / 13.4 | lime 11.6 / 11.1 | lime 10.2 / 9.7 |
| ladder rust – rustig | 14.6 / 13.1 | 5.4 / 5.0 | 6.1 / 4.8 | 5.1 / 5.1 |
| ladder rustig – gewoon | 15.9 / 16.8 | 9.4 / 9.2 | 6.2 / 6.3 | 8.5 / 8.8 |
| ladder gewoon – goed | 22.4 / 21.3 | 11.6 / 11.4 | 22.2 / 20.9 | 9.6 / 9.4 |

The full per-pair table (every tone × every theme × every day) is `check.py --tables`.

*§2.5: in the light columns, "accent" was volt. The volt now sits on `on-accent`, with the same numbers (lime 40.7 /
40.3, light IC 51.7 / 51.4), and `accent` (ink) is ≥ 36.4 from every tone. The lowest light rows are unchanged
(`accent-text`).*

Colour-blind summary (deuteranopia):
- The three data tones stay ≥ 9.5 apart in every mode (V5-2's seven hues had pairs at 2.6–4.4).
- Gewone dag vs HRV goes from V5-2's 6.0 to 9.7 (dark).
- The weakest pairs a person could confuse in one view:
  - the light Rustdag word vs HRV cyan, 5.1 (light) and 5.0 (light IC). The hero only; HRV sits in the minis;
  - the IC ladder steps rust–rustig, 4.8 (dark IC). Word and stair step carry the difference, as system.md §4 says.

### 5.3 Day ladder (OKLab L of `sig`)

| Mode | rust → rustig → gewoon → goed | Steps | Need |
|---|---|---|---|
| dark | 0.639 → 0.756 → 0.885 → 0.931 | +0.117 · +0.129 · +0.047 | rise ≥ 0.04 |
| light | 0.501 → 0.470 → 0.435 → 0.400 | −0.031 · −0.035 · −0.035 | fall ≥ 0.025 |
| dark IC | 0.801 → 0.845 → 0.887 → 0.931 | +0.045 · +0.042 · +0.044 | rise ≥ 0.04 |
| light IC | 0.415 → 0.384 → 0.356 → 0.329 | −0.030 · −0.028 · −0.027 | fall ≥ 0.025 |

Intensity always reads "more" from Rustdag to Goed: brighter on dark, deeper on light. That makes the ladder
greyscale-safe in all four modes. V5-2 ordered only the dark modes.

## 6. Every value that differs from the preview the owner saw (`c2a.css`), and why

| Mode | Token | Preview → spec | Why |
|---|---|---|---|
| dark | `rhr`, `bb` (mapping) | cobalt, lime → **lime, cobalt** | §2.4: no same-tone neighbours in the slot bar or Verloop |
| dark, dark IC | lime (`food`, `load`, `rhr`) | `#A0E020` → **`#96DC2C`** | 10.02 from volt was a rounding away from failing the ≥ 10 rule; now 11.6 / 11.1 |
| dark | cyan (`hrv`) | `#47E5EB` → **`#23D4D4`** | Gewone dag had to drop below L 0.891 (ladder step ≥ 0.04 under volt 0.931). At the old HRV lightness that left Gewone vs HRV at 4.6 deutan; with HRV at L 0.79 it is 9.7 |
| dark | `day-gewoon-sig` | `#A5ECF7` → **`#A6E6EE`** | L 0.900 → 0.885: the step to Goed was 0.031 (< 0.04) |
| dark | `day-rust-sig` | `#8DA4D6` → **`#7E8BAE`** | L 0.720 → 0.639: the step to Rustige dag was 0.036; also clears Pulse (12.3) and cobalt (11.8) |
| light | `day-*-sig` | `#4B6092` · `#145FA8` · `#116266` · `#385700` → **`#4C6294` · `#175D9B` · `#0E5C63` · `#355202`** | the light ladder fell by only 0.012 at the first step; now ≥ 0.031 every step, and each word ≥ 5.0:1 |
| all | `day-*-ink2` | `color-mix(ink 72 %, fill)` → literal hexes | the same colour, usable in Compose and in tests |
| dark | `day-*-ink`, `on-accent` | (same: `#F2F5FA`, `#0B0E14`) | – |
| IC modes | everything | (not in the preview) | designed here: §4, checked in §5 |
| light | `accent-text` | `#3D5C00` (same as the preview; **shipped** `#476400`) | `#476400` is 7.4 from the lime data; `#3D5C00` 10.2 |

The preview's light lime `#4C7C00`, cyan `#077A87`, cobalt `#194BCE`, dark cobalt `#7099FF`, all four day fills and the
dark/light neutrals are unchanged.

## 7. Implementation map: three steps, **each built on web AND app together**, then one side-by-side review

(Retro 032: no web-first.) Values come from `check.py --css` / `--kotlin`. Each step changes only the token groups
named, so the review can compare like with like. Heavy jobs follow CLAUDE.md "Machine resources".

### Step 1: neutrals + accent + themes (the canvas)

**Web:**
- `frontend/app/globals.css`:
  - the 8 neutral and 4 accent declarations in all **12 palette blocks** (L83–85 `:root` light; L107–109 dark;
    L124–126 IC; L141–143 dark IC; L188–190, L206–208 large; L229–231, L243–245, L258–260, L272–274 `data-mode` ±
    IC; L286–288, L299–301 mode + large);
  - the 24 theme rules (L319–342);
  - the swatches (L349–351: Flare IC `#F08944`, Pulse `#FD70A7` / IC `#FF5C89`);
  - the header comment L2–4 ("faintly green neutral ramp" → cool slate).
- `frontend/lib/themeColor.ts` `BG` and `frontend/app/layout.tsx` L26–33: the theme-color values become
  dark `#0B0E14`, light `#F2F5F8`, dark IC `#000000`, light IC `#EBEFF4`.
- `frontend/app/manifest.ts` L10–11: `#F2F5F8`.
- `frontend/app/icon.svg` and `apple-icon.tsx`: background `#0A0B0A` → `#0B0E14`, mark `#CBFF33` unchanged.
- Tests:
  - `frontend/tests/look.test.ts`: the token table L69–80 and the theme table L190–199;
  - `frontend/tests/settings/appearance.test.tsx` L182–206;
  - `frontend/tests/energy/launch.test.tsx` L215–222.
  - `tests/largeText.test.ts` keeps the IC copies in sync by itself.

**App:**
- `mobile/ui/src/commonMain/kotlin/dev/garmincoach/mobile/ui/theme/Colors.kt`: neutrals + accent in `Dark`, `Light`,
  `DarkIc`, `LightIc`; the `ThemeTable` flare/pulse maps.
- `mobile/iosApp/GarminCoach/Assets.xcassets/LaunchBackground.colorset` (light `F2F5F8`, dark `0B0E14`).
- `AccentColor.colorset` (light `3D5C00`, dark `CBFF33`, light high-contrast `273A00`, dark high-contrast `D6FF5C`).
- `GarminCoachApp.swift` L88–90 `stoneBg` (values and comment).
- Tests:
  - `ui/src/jvmTest/.../theme/V52ColorsTest.kt`: accent/onAccent asserts, theme asserts L66–77;
  - `FloodlightColorsTest.kt` L72 (the Flare fixture);
  - `ColorSchemeContrastTest.kt`: table minimums for neutrals/accent, if they are hard-coded;
  - `TodayRedesignTest.kt` L481 measures "lime-ness" of the Primary; volt is unchanged, so it should hold. Re-run it.
    *§2.5 replaces this: the light Primary is ink, so the test changes in Step 1b.*

**Brand (lead, docs):** `docs/design/brand/README.md` L29 (`#476400` → `#3D5C00`); `opencoach-icon-light.svg`
(`#F1F2EE` → `#F2F5F8`), `opencoach-wordmark.svg` / `-mark.svg` ink `#0A0B0A` → `#0B0E14` (optional; one-RGB-step
difference).

### Step 1b: the light Primary, Ink & volt (§2.5; owner 2026-12-09)

Web and app together, one side-by-side review (393 light and light IC; Flare/Pulse light; iPhone light). Only the light
accent values and the Primary rule change. Dark output stays byte-identical. Values from `check.py --css` / `--kotlin`
(the new "rules" lines and the "§2.5 pressed Primary" comment block).

**Web:**
- `frontend/app/globals.css`:
  - the light `--accent` / `--on-accent` pair in the **6 light palette blocks**:
    - `:root` L85 → `#0B0E14` / `#CBFF33`;
    - IC L126, large L190, `data-mode="light"` IC L274, light + large L301 → `#000000` / `#CBFF33`;
    - `data-mode="light"` L260 → `#0B0E14` / `#CBFF33`.
    `--accent-text` and `--accent-tint` stay;
  - the rule lines (L93–96 comment and declaration, and L117, 134, 151, 198, 216, 239, 253, 268, 282, 296, 309):
    - delete `--accent-edge` in all 12 blocks;
    - light: `--accent-press: #2A303C; --on-accent-press: var(--on-accent);`;
    - light IC and its copies, dark and dark IC: `--accent-press: var(--accent); --on-accent-press: var(--on-accent);`
      (scale only; R1 replaces the IC swap);
  - the light theme rules L319–342: in every light and light IC selector (L319, 321, 325, 326, 327, 330, 331, 333, 337,
    338, 339, 342), `--accent` becomes `#0B0E14` (IC `#000000`) and `--on-accent` the hue. Flare: `#FF7A1A`, IC
    `#F08944`. Pulse: `#FD70A7`, IC `#FF5C89`. Watch the two OS-following blocks: L319/L331 are light,
    L321/L333 light IC;
  - L345–348 swatch comment: "each theme's hue (its dark `accent`, its light `on-accent`)". The `--sw-*` values stay.
- `frontend/app/ui.css`:
  - L35, L177, L402: drop `box-shadow: inset 0 0 0 1.5px var(--accent-edge)`;
  - L178: add `color: var(--on-accent-press);`;
  - L175–176 comment → §2.5;
  - L163–165 header comment: the 1.5 px ink edge no longer exists.
- `frontend/components/settings/appearance.css` L1–5 comment (the swatch is the theme's hue). The `.ds-dot` keeps its
  inset `ink` ring, because a volt dot on white needs it.
- `frontend/components/ui/Icons.tsx` L46 comment: `--accent-text`, not `--accent`.
- Tests:
  - `frontend/tests/look.test.ts`:
    - L78–79: the `--accent` / `--on-accent` rows;
    - L208–228: the theme table, light and light IC entries;
    - L261: the `colours()` filter, which loses `--accent-edge` and gains `--on-accent-press`;
    - L280–292: the swatch test. IC is compared with `darkIc[0]` (or `lightIc[1]`). L286–287 become
      `light[1] === dark[0]`, and L291 expects `--accent: #0B0E14;`;
    - L294–300: becomes "no `--accent-edge` anywhere; light `--accent-press: #2A303C`; light IC and dark
      `var(--accent)`; `--on-accent-press: var(--on-accent)` in every block".
  - `frontend/tests/ui/componentLook.test.ts` L51–77: the edge asserts become "no box-shadow edge on the Primary or the
    selected tab", and the pressed assert adds the label.
  - `tests/layout.test.ts` L102 stays.
  - `tests/largeText.test.ts` keeps the copies in sync by itself.

**App:**
- `mobile/ui/.../theme/Colors.kt`:
  - `Light` and `LightIc`: `accent` / `onAccent` (`hex(0x0B0E14)` / `hex(0xCBFF33)`; IC `hex(0x000000)` /
    `hex(0xCBFF33)`);
  - the `ThemeTable` flare and pulse entries for `GcColors.Light` / `GcColors.LightIc` (from `--kotlin`);
  - one constant for the light pressed fill `hex(0x2A303C)`.
- `mobile/ui/.../theme/PrimaryLook.kt`:
  - remove `PrimaryEdgeWidth`, `primaryEdge()`, `selectedEdge`, and the `primaryEdge` modifier;
  - `primaryFill(pressed)` = pressed in light (not IC) → the constant; otherwise `accent` (dark, dark IC and light IC
    keep the fill: R1). The label stays `onAccent` in every set, so no `primaryLabel` is needed;
  - the header comment → §2.5.
- Call sites:
  - `components/GcButtons.kt` L60/64 imports, L193 + L197: no border (L196 unchanged);
  - `screens/food/FoodParts.kt` L82, L358: no edge (L361 unchanged);
  - `components/Navigation.kt` L38, L104, L122: no `selectedEdge`.
- `screens/settings/AppearanceRows.kt` L67–68: the swatch is the hue (§2.5 row 15), not `accentsFor(theme).accent`.
- iOS shell: nothing (`AccentColor` = `accent-text`, unchanged).
- Tests:
  - `ui/src/jvmTest/.../theme/V53CanvasColorsTest.kt` L24 and L36: the Light / LightIc lists (accent `0x0B0E14` /
    `0x000000`, onAccent `0xCBFF33`);
  - `V52ColorsTest.kt`:
    - L28–33 and L43–48: accent / onAccent;
    - L59–63: Flare / Pulse light;
    - L120–124: "no Primary has an edge in any set" (or delete it with `primaryEdge`);
    - L128–135: the pressed fill per set as §2.5 (light `#2A303C`; Dark, DarkIc and LightIc keep `accent`);
    - L140–144: Flare / Pulse in light are ink with their hue label;
    - add: "the light label is the theme's dark accent" (the swatch invariant);
  - `AppearanceUiTest.kt` L262–305 (the Primary pixel tests): in light the edge pixel is `accent` (ink) and the body is
    `accent`; Flare light: the body is ink; the Eten capsule the same. Add a swatch test: in light the three swatches
    are `#CBFF33` / `#FF7A1A` / `#FD70A7`;
  - `TodayRedesignTest.kt` L458–460 and `meanLime` L526: the light Primary is no longer lime. It is "the darkest
    capsule": mean luminance < 0.15 for "Nu ophalen", and > 0.8 for the outlined "Instellen";
  - `ColorSchemeContrastTest.kt` L136–143: the values still pass. Add the §2.5 pairs (fill vs `surface` / `bg` ≥ 3 /
    4.5; pressed label ≥ 4.5 / 7);
  - snapshots: every light snapshot with a Primary or a selected tab re-records.

**Review checks (both clients):**
- a selected chip (`.ui-chip[aria-pressed]`, the white-label ink chip) and the ink Primary on one screen must not read
  alike (§2.5 row 12). Check it on one screen that shows both (lead, 2026-12-09);
- the focus ring is visible around the ink Primary (Tab key on web);
- a long press in light IC shows no hue fill, only the scale (R1).

### Step 2: the day ladder + the hero focus rule

- **Web:**
  - `globals.css`: the 16 `--day-*` declarations in the same 12 blocks;
  - the hero: `components/status/status.css` L59–63 maps `--day-*` on `.v3-verdict[data-day=…]`. Add
    `.v3-verdict[data-day] { --focus: var(--day-ink); }` (§2.1 rule 2). The pending hero, which has no `data-day`,
    keeps `accent-text`;
  - `look.test.ts` L81–96. The test at L126 ("focus is accent-text") must allow this one scoped override: extend it,
    do not delete it.
- **App:**
  - `Colors.kt` `day = DayColors(...)` in the 4 sets;
  - `TodayScreen.kt` `VerdictHeader`: focus/pressed indication inside the hero uses `dayTone.ink`;
  - `V52ColorsTest.kt` goed/gewoon asserts L22–54 (rename the class to the batch, or add `V53ColorsTest`);
  - `FloodlightColorsTest` "four day tones are four different panels" stays green by construction.

### Step 3: data tones + mapping + tints

- **Web:** `globals.css`, the 14 domain declarations in the 12 blocks; `look.test.ts` L97–110. No component change:
  `.m-<metric>` reads `--<metric>` (`app/ui.css` L104–107).
- **App:** `Colors.kt`, the 14 domain fields in the 4 sets. `domainHue()` stays (it maps answer → metric; the
  metric's value changes). `ColorSchemeContrastTest` "every domain hue and tint reaches its table minimums" keeps
  passing at the §5.1 values.
- **Both:** check the readiness slot bar (web `ReadinessCard.tsx` L219–231, `components/v2/v2.css` L79–81 has a 2 px
  gap; app `DayDetail`/`Receipt`) and Verloop at 360 / 1440 and on iPhone. Neighbours differ by tone (§3), so the gap
  needs no change.

## 8. Standard: proposed amendment (the lead applies it)

In `agent-os/standards/frontend/design-anti-patterns.md`, entry "A state colour equal to the brand accent …" (added
2026-12-08), **replace** the sub-bullet "In dark mode, no day-state hue may sit within deuteranopia ΔE 10 of the
accent." with:

> - In dark mode, no day-state hue may sit within deuteranopia ΔE 10 of the accent, except "Goed om te gaan", which
>   *is* the volt floodlight by owner choice (V5-3, `docs/design/v5/v5-3-floodlight-cobalt.md` §2.1): then no accent
>   fill may sit inside a day panel, and focus inside the hero is the day's ink. `tools/palette/check.py` reports it.

And replace "`tokens.py --v52` reports both." with "`python3 -I tools/palette/check.py` reports both (V5-3 on)."

### 8.1 §2.5 Ink & volt (2026-12-09): proposed text (the lead applies it)

**`design-anti-patterns.md`, entry "An accent used as decoration" (L6–9):** replace "(in light modes with a 1.5 pt `ink`
edge)" with:

> (in light modes an `ink` fill with the theme's hue as its label: `docs/design/v5/v5-3-floodlight-cobalt.md` §2.5)

**`design-anti-patterns.md`, entry "A pale accent fill with no edge on a pale canvas" (L46–48):** replace the whole
entry with:

> - A pale accent fill on a pale canvas, such as a volt button on white (1.17:1). It has no boundary of its own, and it
>   glares: the owner found the green far too extreme on white on the iPhone. An edge around the pale fill gives a boundary
>   but not calm. In the light modes the accent fill is `ink`, and the brand hue is its label: a light on black
>   (V5-3 §2.5 "Ink & volt"). `tools/palette/check.py` checks that the fill carries its own boundary (≥ 3:1, IC 4.5)
>   in every mode.

**`design-anti-patterns.md`, new entry (same section):**

> - The brand hue on every dark-filled control: a volt label on a selected chip, a switch or a badge, as well as on
>   the Primary. Then the Primary's signature is everywhere, and the one action is no longer findable at a glance. The
>   hue-on-ink label belongs to the one Primary and the selected tab / sidebar item. Every other ink-filled control (a
>   selected chip, a switch track, a checkbox) keeps a `surface` label or knob.

**`system.md` (when the lead folds V5-3 in):**
- §2.2, L73–74, replace "V5-2: light and light IC were an ink fill with a volt label. In light modes every accent fill
  also draws a 1.5 pt `ink` edge (§12); that edge is a rule, not a token, so the count stays 42." with:

  > V5-3 §2.5 (owner, 2026-12-09): in light and light IC the fill is `ink` (`#0B0E14`; IC `#000000`) and `on-accent`
  > is the theme's hue, the same value as its dark `accent` and its swatch. There is no edge in any mode. The pressed
  > Primary is a rule, not a token, so the count stays 42.

- §2.7, row `accent` + `on-accent`, "Do" cell: replace "in light modes both draw a 1.5 pt `ink` edge (§12)" with:

  > in light modes the fill is `ink` and the label is the theme's hue (§12)

- §12, the first three bullets ("Primary, light and light IC", "Why the edge is required", "Pressed (light)") and the
  "Selected tab pill" and "Theme parity" bullets: replace them with:

  > - **Primary and selected tab / sidebar item, light and light IC (V5-3 §2.5, owner 2026-12-09):** an `ink` fill
  >   (`accent` = `#0B0E14`; IC `#000000`) with the theme's hue as the label and icon (`on-accent`: Volt `#CBFF33`,
  >   Flare `#FF7A1A` / IC `#F08944`, Pulse `#FD70A7` / IC `#FF5C89`). Flat, no edge, no shadow, glow or gradient. Size,
  >   radius and label type are unchanged. Dark and dark IC: unchanged (volt or hue fill, ink label, no edge).
  > - **Why:** volt on white is 1.17:1. The V5-2 edge gave it a boundary, but the owner found the block "erg extreem".
  >   Ink on `surface` is 19.3:1, so the fill is its own boundary (SC 1.4.11), and volt on ink is 16.5:1.
  > - **Pressed:** light `#2A303C` with the same label; light IC, dark and dark IC: the fill and label stay, and the
  >   scale is the cue (no hue flash on white; lead ruling R1). The 0.97 scale stays in every mode (none under Reduce
  >   Motion).
  >   **Disabled:** unchanged (`surface2` fill, `ink2` label on the web and `ink3` in the app).
  > - **Theme parity:** Flare and Pulse are built the same way in light (ink fill, hue label), so a theme changes only
  >   the hue, never how a Primary is made.

  The "Secondary stays distinct" bullet keeps its rule. Its sentence "The 1.5 pt `ink` edge now belongs only to the
  Primary (light) and the selected tab/sidebar item." becomes "No control draws a 1.5 pt `ink` edge (V5-3 §2.5)."

## 9. Open items

- **Light IC tints are almost white** (`#F6F8F5`, `#F5F8F8`, `#F4F7FC`): Eten/Gewicht tiles in light IC lose most of
  their tint. The price of 7:1 lime text on its tint. Alternative for the lead: in light IC only, the tile label could
  use `ink` with the tone kept on the shape. Then the tint could be 7 %. Not proposed now (a role change).
- **Light IC day `ink2` is near-black** (80 % mix). It passes 15:1. "Gereedheid" then reads as ink, not secondary,
  which is acceptable in IC.
- *Closed 2026-12-09 (lead ruling R1):* the light IC press swap is gone. Light IC is pressed by the scale only (§2.5).
- *Accepted 2026-12-09 (lead):* selected chip vs Primary in light. Both are ink capsules, told apart by label colour
  (white vs the hue), height and place. The new anti-pattern entry (§8.1) guards it. The Step 1b design review checks
  one screen that shows both.
- *Accepted 2026-12-09 (lead):* `accent-tint` light `#EEF8D2` / light IC `#E6F3C2` stay (§2.5).
- **Dark Goed day has much lime** (Step 3 design review): hero `#1D2E08` and the Eten tile `#223121` are ΔE00 7.4
  apart and stacked on the phone, plus the lime plan stair, volt links, Primary and tab: about 8 lime/volt items above
  the fold. Option: the Eten tile on `surface` in dark, tone only on ⬣, label and bar. For the owner to judge on the
  phone; light does not clash (ΔE00 18.7).
- **Tritanopia:** lime vs cyan is weak (light 9.8, light IC 6.5) and equal in lightness; hrv and rhr are neighbours,
  carried by ● vs ◆ and the order. Accepted.
- Workout detail: the lime zone 4–5 bars (rhr) borrow load's bar shape; consider `ink` zones or ◆ on the HR legend.
- `tokens.py` (V5-2) stays as the record of V5-1/V5-2. From V5-3 on, `tools/palette/check.py` + `v5-3-tokens.json`
  are the source.
