# Level 5 body map: detail pass

> **Superseded (2026-11-21, Level 6) by [`docs/design/system.md`](../system.md).** Kept as history; where it disagrees with the system, the system wins.

- Status: **design ready for the build.** It uses the ADR 0009 catalogue (`docs/adr/0009-body-parts.json`, commit
  5146622, not yet on `lead/frontend-lead`): 70 ids, four of them midline singles. Owner: `ui-ux-designer` for
  frontend-lead.
- Input: the user's feedback on prototype A ("ok, but can be prettier... very limited. More details") and
  `agent-os/specs/2026-11-20-1440-experience-home/choice.md`, section "Body map feedback".
- Code: `frontend/app/prototype/body-parts.ts` (catalogue + drawing, the one file to edit when an id is renamed),
  `body-geometry.ts` (smooth outlines, fibres, target measure), `BodyMap.tsx`, `body-map.css`. Tests:
  `frontend/tests/prototype/bodyCatalogue.test.tsx`.
- Look at it: `cd frontend && npx next dev -p 3105`, then **http://localhost:3105/prototype/a** (use `localhost`:
  Next 16 dev blocks its client scripts for the `127.0.0.1` origin, so the page does not hydrate there).
  `?zoom=<region id>` opens a zoomed region, e.g. `/prototype/a?zoom=back-shoulder-right`.

## What changed and why

1. **70 parts instead of 35**, exactly the ADR 0009 ids and order. Midline parts (`neck-front`, `neck-back`, `abs`,
   `lower-back`) are one id drawn as two halves; the rest are `<muscle>-left|right`. Names are design's wording of
   the ADR labels ("Front shoulder" with "front deltoid" under it). The mock now logs `lower-back` as one part.
2. **Two levels.** The overview is the whole body. A tap zooms into a **zoom window**: a crop of one view and one side, inside one or two ADR regions (17 window types, 29 windows). ADR regions span both views, so one ADR region such as `thighs` becomes a front window and a back window per side;
   in the zoom every muscle is at least **45 px** across at 360 px width (table below). A tap there opens the
   picker. From 64rem, a click on a muscle zooms and opens the picker at once (with a mouse you can hit it directly).
   A region with one part opens the picker directly.
3. **Our own drawing, refined.** Each muscle is two hand-placed edges (origin to insertion) joined into one smooth
   Catmull-Rom outline, so muscles taper into their tendons instead of ending as rounded pills. Fibre hints run
   between the two edges (fan for chest, trapezius and glutes; across for obliques and rotator cuff), plus the abs'
   tendinous lines and the split between the calf and triceps heads. The figure is flat line art on a toned body:
   no shading, no gradients, no anatomy poster.
4. **Kind and severity without colour alone.** Severity = an ordered ochre ramp (fill) **and** outline weight
   (1.5 / 2.25 / 3 px). Kind = texture: lines = stiff, dots = pain, plain = sore. The Marked list and the zoom's muscle
   list repeat both in words, with a swatch drawn the same way as the figure. No legend box: one key sentence.
5. **Keyboard and screen readers.** One tab stop per zoom window on the overview (29, not 70). Its name says what is
   marked in it ("Right shoulder, back: Right rotator cuff pain, mild"). Enter zooms; focus goes to the region
   title. The region's muscles are then HTML buttons under the zoomed drawing: they label it and are its keyboard
   targets. Escape or "Whole body" goes back, and focus returns to the region. The full list ("All 70 body parts")
   is one row per muscle with Left and Right buttons, or one "Mark" button for a midline part.

## Catalogue (ADR 0009) as drawn

"Also drawn" parts can be tapped in the other view too: the front of the upper trapezius, the back of the wrist and
hand, the inner calf seen from the front, and the IT band seen from behind. "Min px" is the smallest finger target in
the zoom at 360 px: the diameter of the largest circle that fits in the part of the muscle left visible by the shapes
drawn over it. The test computes this, and the browser's own measurement matches it (thigh zoom 5.31 px/unit, belly
4.76, heel 9.91).

| Ids | Name (anatomy word) | ADR region | View | Zoom window | Min px |
|---|---|---|---|---|---|
| `neck-front` (midline) | Front of neck | neck | front | `front-neck` | 72 |
| `neck-back` (midline) | Back of neck | neck | back | `back-neck` | 106 |
| `upper-trapezius-left`, `-right` | Upper trapezius (top of the shoulder) | neck | back (also drawn in the other view) | `back-shoulder` | 58 |
| `front-deltoid-left`, `-right` | Front shoulder (front deltoid) | shoulders | front | `front-shoulder` | 111 |
| `side-deltoid-left`, `-right` | Side shoulder (side deltoid) | shoulders | front | `front-shoulder` | 107 |
| `rear-deltoid-left`, `-right` | Rear shoulder (rear deltoid) | shoulders | back | `back-shoulder` | 107 |
| `rotator-cuff-left`, `-right` | Rotator cuff (on the shoulder blade) | shoulders | back | `back-shoulder` | 94 |
| `biceps-left`, `-right` | Biceps | arms | front | `front-arm` | 82 |
| `triceps-left`, `-right` | Triceps | arms | back | `back-arm` | 83 |
| `forearm-flexors-left`, `-right` | Inner forearm (palm side) | arms | front | `front-arm` | 83 |
| `forearm-extensors-left`, `-right` | Outer forearm (back of the forearm) | arms | back | `back-arm` | 83 |
| `wrist-left`, `-right` | Wrist | arms | front (also drawn in the other view) | `front-hand` | 133 |
| `hand-left`, `-right` | Hand | arms | front (also drawn in the other view) | `front-hand` | 206 |
| `pec-left`, `-right` | Chest (pec) | chest-core | front | `front-chest` | 131 |
| `abs` (midline) | Abs | chest-core | front | `front-core` | 69 |
| `obliques-left`, `-right` | Side of the belly (obliques) | chest-core | front | `front-core` | 67 |
| `middle-trapezius-left`, `-right` | Upper back (between the shoulder blades) | back | back | `back-torso` | 84 |
| `lats-left`, `-right` | Side of the back (lats) | back | back | `back-torso` | 56 |
| `lower-back` (midline) | Lower back | back | back | `back-torso` | 56 |
| `hip-flexor-left`, `-right` | Hip flexor (front of the hip) | hips | front | `front-core` | 64 |
| `adductors-left`, `-right` | Groin (adductors) | hips | front | `front-thigh` | 45 |
| `glute-max-left`, `-right` | Glute | hips | back | `back-hip` | 245 |
| `glute-medius-left`, `-right` | Side of the hip (glute medius) | hips | back | `back-hip` | 126 |
| `quad-outer-left`, `-right` | Outer quad | thighs | front | `front-thigh` | 61 |
| `quad-middle-left`, `-right` | Middle quad | thighs | front | `front-thigh` | 54 |
| `quad-inner-left`, `-right` | Inner quad (above the knee) | thighs | front | `front-thigh` | 61 |
| `it-band-left`, `-right` | IT band (outer thigh) | thighs | front (also drawn in the other view) | `front-thigh` | 48 |
| `hamstring-outer-left`, `-right` | Outer hamstring | thighs | back | `back-thigh` | 104 |
| `hamstring-inner-left`, `-right` | Inner hamstring | thighs | back | `back-thigh` | 104 |
| `knee-left`, `-right` | Knee | knees | front | `front-leg` | 90 |
| `back-of-knee-left`, `-right` | Back of the knee | knees | back | `back-calf` | 93 |
| `shin-left`, `-right` | Shin | lower-legs | front | `front-leg` | 97 |
| `gastrocnemius-left`, `-right` | Upper calf (gastrocnemius) | lower-legs | back (also drawn in the other view) | `back-calf` | 163 |
| `soleus-left`, `-right` | Lower calf (soleus) | lower-legs | back | `back-calf` | 96 |
| `achilles-left`, `-right` | Achilles | lower-legs | back | `back-foot` | 99 |
| `ankle-left`, `-right` | Ankle | feet | front | `front-leg` | 69 |
| `foot-sole-left`, `-right` | Sole of the foot | feet | back | `back-foot` | 208 |

Not in the catalogue (left as plain body): the top of the foot and toes, the elbow point, the serratus, the
peroneals (outside of the lower leg), and the head.

## Zoom windows

Sizes are the zoomed drawing at 360 px. It is as large as 328 px wide or 560 px tall allows, whichever limit it hits first.

| Window id | View | Name | Parts | Size (px) |
|---|---|---|---|---|
| `front-neck` | front | Neck, front | neck-front | 328 x 370 |
| `front-shoulder-left|right` | front | shoulder, front | front-deltoid, side-deltoid | 328 x 443 |
| `front-chest` | front | Chest | pec | 328 x 236 |
| `front-arm-left|right` | front | arm, front | biceps, forearm-flexors | 202 x 560 |
| `front-hand-left|right` | front | wrist and hand | wrist, hand | 310 x 560 |
| `front-core` | front | Belly and hips | abs, obliques, hip-flexor | 321 x 560 |
| `front-thigh-left|right` | front | thigh, front | adductors, quad-outer, quad-middle, quad-inner, it-band | 249 x 560 |
| `front-leg-left|right` | front | knee, shin and ankle | knee, shin, ankle | 171 x 560 |
| `back-neck` | back | Neck, back | neck-back | 328 x 364 |
| `back-shoulder-left|right` | back | shoulder, back | upper-trapezius, rear-deltoid, rotator-cuff | 328 x 375 |
| `back-torso` | back | Back | middle-trapezius, lats, lower-back | 314 x 560 |
| `back-arm-left|right` | back | arm, back | triceps, forearm-extensors | 202 x 560 |
| `back-hand-left|right` | back | back of the hand | wrist, hand | 310 x 560 |
| `back-hip-left|right` | back | glute and hip | glute-max, glute-medius | 328 x 541 |
| `back-thigh-left|right` | back | thigh, back | hamstring-outer, hamstring-inner | 276 x 560 |
| `back-calf-left|right` | back | back of knee and calf | back-of-knee, gastrocnemius, soleus | 231 x 560 |
| `back-foot-left|right` | back | heel and Achilles | achilles, foot-sole | 317 x 560 |

## Colour (computed, WCAG 2.2)

| Pair | Light | Dark |
|---|---|---|
| Muscle outline on muscle (1.4.11 boundary) | 3.9:1 | 3.25:1 |
| Muscle outline on body tone | 3.3:1 | 4.0:1 |
| Silhouette edge on page | 6.5:1 | 6.5:1 |
| Marked outline on mild fill | 10.7:1 | 6.9:1 |
| Kind marks on their fill (mild / moderate / bad) | 6.8 / 5.2 / 6.9 | 5.9 / 4.2 / 8.1 |
| Focus outline on muscle | 7.9:1 | 6.3:1 |

The mild fill alone is only 1.5:1 against an unmarked muscle. That is deliberate: a marked part is told apart by
its dark, heavier outline (at least 6.9:1) and its kind texture, not by the fill. The fill orders severity only.

## Anti-patterns

Removed: the segmented "rounded-rectangle robot" figure (35 identical capsules) and the 24 px phone targets.
Avoided: anatomy-poster shading, heat-map gradients, a colour legend, SVG `<text>` labels (all names are HTML),
red/green, and opacity-dimmed text (the zoom's context muscles are dimmed with colour tokens, not opacity).
Proposed new entries are in the hand-back.

## Open

- When `docs/adr/0009-body-parts.json` reaches this branch, the catalogue test reads it instead of its inline copy
  of the ids (the code already does this when the file exists).
- A midline part (lower back) shows a seam down the spine: both halves are one target, and both highlight together.
- The adductors (45 px) and IT band (48 px) are the tightest targets. Do not make the thigh zoom shorter than
  560 px without re-running the test.
- Behaviour change: at 360 a tap on the overview zooms instead of opening the picker. On a wide screen a click
  zooms and opens the picker. After Save the zoom stays open, so a neighbouring muscle is one tap away.
