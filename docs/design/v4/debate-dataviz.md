# v4 debate: data-viz on visual, interaction and platform

- Author: data-viz designer, Level 12 step 2. Read: `proposal-{visual,interaction,platform}.md`, `mock-visual/shots/
  today-{393,1180}-{light,dark}.png`. `walkthrough/` was empty and `walkthrough.md` absent when written and at the
  final check, so no walkthrough evidence is used.
- Numbers: WCAG 2.x contrast; deuteranopia ΔE = OKLab × 100 after Machado 2009 sev. 1 (visual's method), script run
  2026-11-23. Candidate hex values are proposals for the design lead to re-verify, not final tokens.

## (a) Equal-lightness OKLCH hues; bronze/apricot Presteren

**AGREE.** Equal lightness for the Today triad (sleep, hrv, load) is half of my D1 fix; the other half is mass (bar
width/area, my rule 2). Bronze `#905100` / apricot `#F2B366` = one Presteren identity in both themes: accepted;
vs `band` 5.02 / 7.68, so solid marks pass.

**OBJECT 1: equal lightness removes the last colour-blind cue for rhr, bb, load.** Measured deuteranopia ΔE:

| Pair | v2 light | v4 light | v2 dark | v4 dark |
|---|---|---|---|---|
| sleep–hrv (Today triad) | 18.1 | 12.5 | 14.6 | **7.3** |
| rhr–bb | 4.0 | 2.8 | 11.6 | **3.8** |
| rhr–load | 3.6 | 4.6 | 12.8 | 7.5 |
| bb–load | 1.8 | 1.9 | 1.6 | 3.8 |

Dark v4 halves v2's separation for sleep–hrv and rhr–bb. Today is safe (label + shape + position per answer). At
risk: places where hues sit next to each other: the readiness slot bar, the "because" line (● HRV next to ◆
rusthartslag), Cijfers.

**COUNTER 1: "equal voice for the triad, offset for the pair".** sleep / hrv / load stay equal (visual). **rhr ~0.06 L
darker, bb ~0.06 L lighter**; they only appear as marks and in Cijfers. Light candidates `rhr #8A2F33` (8.28 on
surface), `bb #4C8320` (4.59 on surface, 3.38 vs band): rhr–bb 2.8 → **11.3**, rhr–load 7.7. Dark: same move, lead to
measure. bb–load stays < 5 in every option, so v2's rule holds: rhr, bb, load never touch without their shape; slot
bar keeps 2 pt gaps + shape labels.

**OBJECT 2: equal lightness alone doesn't quiet the minis.** In `today-1180-light.png` bronze and blue bars are ~40 pt
slabs, still the heaviest marks under the verdict. Lightness and mass are separate controls; we need both.

## (b) Colour vs ink/grey (warm-stone neutrals)

**AGREE.** Visual's roles (§2.3) and mine (§4) match one for one: hue = data only; ink = interaction and "now"; body
marks ink; no state tint, no accent. Ink as both "button" and "today in a chart" is fine: a plot is not a control.
"No accent, every spare hue is data" also protects charts. Stone neutrals are fine for data.

**OBJECT: the ledger puts minis on the canvas, where `band` disappears.** `band #E9E6E1` on `bg #EEECE9` = **1.06:1**;
in `today-1180-light.png` Presteren's normal-week band is invisible, only dashed edges remain. The band is Today's key
reference ("your normal"); with no fill it reads as two stray dashed lines.

**COUNTER: two chart tokens for content on the canvas** (the panel keeps the current ones):

| Token | Light | Dark | Check |
|---|---|---|---|
| `band-on-bg` | `#DFDBD5` | `#34312C` | vs `bg` 1.17 / 1.49 (decorative fill, like v2) |
| `edge-on-bg` | `#726E68` | `#898680` | vs that band 3.67 / 3.57, vs `bg` 4.30 / 5.32 (≥ 3:1 vs both neighbours) |

Rejected alternative: a `surface` plot well under each mini; it brings back the boxes the ledger removes.

## (c) Chart placement: ledger vs equal columns vs spots in row 3; iPhone

**AGREE: ledger + subgrid (visual) with equal columns (interaction)** = my rule 1 made structural. Subgrid rows:
label · word · line · **trend** · extra. Minis share one baseline and height (72 pt), captions on one line across.
Plot = `min(column, 360)`; bars ≤ 14 pt, gaps grow, so extra width shows **9 weeks** of Presteren, not fatter bars.
Visual's mock already aligns; it still needs the width cap and the 9 weeks.

**AGREE: spots move to row 3 on wide** (interaction §3.2, platform G10 option b); Herstel stops growing, columns end
together. Herstel's pointer "2 plekken ◐ ○" is fine if its marks are the **same ink SeverityMarks in the same order**
as row 3, so the eye can match them.

**iPhone:** mini right of word + line, 120 × 44 + 14 pt caption (visual's 393 mock and interaction's wireframe agree).
Interaction's mini on the word's line with the text below also works if the caption sits under the mini, not the
text. Fold rule unaffected.

## (d) Healing mini + chips by the check-in (interaction) vs my rail under the spot text

**I CONCEDE the placement.** The rail shows how it went per day, the chips ask "and today?"; side by side the question
gets its own history. That pairing beats mine, and it removes the floating strip from Herstel. Kept wherever it sits:
1. Only when `usual != null` **and** `days.length ≥ 2`; otherwise the slot is empty and the sentence stays. "De 1e
   keer" never gets a chart.
2. **Between name and chips**: ≤ 8 cells of 14 pt (day 1 … max(day, usual.high + 1)), "meestal weg" band with a
   dashed `edge` start, only "dag N" under today. No weekday letters.
3. **Tap = saved meets the rail**: on a chip tap, today's dashed hollow ring becomes the answered SeverityMark in the
   same frame, no motion (interaction's rule 8 feedback). "Weg" ends the rail with the `weg` mark; the band stays.
4. Width: name ~180 · rail ≤ 112 · chips 4 × 48 + 3 × 8 = 216 fits the 2-column check-in at 1180. Below ~1000 pt the
   rail drops; the chips win. iPhone: no rail on Today; the spot page keeps the full curve.

## (e) Controls next to charts

- **Today minis: no controls.** A mini is part of its answer's one target (interaction rule 4): no range, scrub or
  own "›". Way in = the row's chevron; on the ledger, label row › only.
- **Range control (detail pages):** one segmented control per page (7 d · 4 w · 3 m · 1 j, v2 §8.9) **under the
  lede, above the first chart, left-aligned**, driving every chart on the page. Not one per chart: five pickers on
  Cijfers = five controls for one question. Range change rewrites takeaways; scrubbing doesn't (v2).
- **Scrub:** whole plot is the target, dashed ink rule + that day's value + word; platform's selection haptic per day
  crossed: AGREE. Reduce Motion: unchanged (no motion).
- **"Alle cijfers ›" + "In Verloop ›"** grouped as the door at the page end (interaction §3.4): AGREE. Never inside a
  chart card or next to the range control. On Today the door sits in row 3, right column, under Bij jou gezien.
- **Domain switcher** (interaction) above the lede, never adjacent to the range control: two stacked segmented
  controls read as one two-level filter. Keep ≥ 24 pt with the lede between.

## Other points

- **Motion: I CONCEDE to visual §6.** Charts animate only in the morning reveal (first open of a new verdict day, 320
  ms, after the answers), not per session; never on sync. Interaction's verdict underline flash: fine; charts never
  flash. Skeletons (platform P6) = empty band + baseline, never grey bar shapes. Effect strip on canvas: use
  `band-on-bg`; visual's ▲ shapes beat my r 4 dots: taken.

## Revised position (8 bullets)

1. Minis share one frame: phone 120 × 44, wide column × 72 (plot ≤ 360), aligned by the ledger subgrid. Wide shows
   more history (9 weeks), not fatter bars (≤ 14 pt).
2. Equal-lightness OKLCH for sleep/hrv/load + bronze/apricot Presteren; rhr darker and bb lighter by ~0.06 L for
   colour-blind separation. Shape on every mark stays mandatory.
3. New `band-on-bg` / `edge-on-bg` tokens for charts on the canvas (ledger, effect strip): `band` on stone is 1.06.
4. Sleep mini = bars diverging from each night's need (ink "nodig" rule). Slaap page: absolute bars + need tick + gap
   box.
5. Healing day rail moves to interaction's check-in row on wide (name · rail · chips): only with a usual duration and
   ≥ 2 days, today's cell fills on tap, never on iPhone Today.
6. No dual axis (LoadTwoLines → two small multiples on the normal-week band), no lying slopes (Verloop on per-metric
   band tracks; VO2 "gelijk" band ±1).
7. Controls: none on Today minis; one range control per detail page under the lede; scrub with a selection haptic;
   doors (Alle cijfers · In Verloop) grouped at the page end, away from range control and domain switcher.
8. Chart motion only in the morning reveal; skeletons = empty band + baseline; no accent or state colour in any plot.
