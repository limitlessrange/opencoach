/*
 * Level 5 body map: the catalogue (ids, names, zoom windows) and our own drawing of it. Nothing here is traced from
 * anatomy art: every muscle is two hand-placed edges (origin -> insertion) joined into one smooth outline, and its
 * fibre hints are drawn between those edges. Areas (knee, wrist, hand, ankle, heel) are a smooth outline only.
 *
 * Coordinates: one figure is 200 x 440 units, centre line x = 100. Shapes are written for the viewer's left half and
 * mirrored. Front view: the athlete's right is on the viewer's left. Back view: the athlete's left is.
 *
 * Ids are what the body log stores, exactly the ADR 0009 catalogue (docs/adr/0009-body-parts.json): `<muscle>` for
 * the four midline parts, `<muscle>-left|right` for the rest. A rename is a `key` edit here (plus the ADR's migration).
 */

import { T } from "@/lib/i18n";
import { bbox, closedPath, closedPolygon, fibres as fibreLines, union, type Box, type Pt } from "./body-geometry";

export type View = "front" | "back";
export type Side = "left" | "right";

/* ------------------------------------------------------------------------------------------------ catalogue -- */

/** ADR 0009 §1 zoom regions (body areas; each spans both views). */
export type BodyRegion =
  | "neck"
  | "shoulders"
  | "arms"
  | "chest-core"
  | "back"
  | "hips"
  | "thighs"
  | "knees"
  | "lower-legs"
  | "feet";

interface MuscleBase {
  /** Catalogue key: the id itself for a midline part, else the id without `-left|right`. */
  key: string;
  /** Midline part (one id for both halves of the drawing). */
  single?: boolean;
  /** The view it is listed and keyboard-reached in. */
  view: View;
  region: BodyRegion;
  /** The zoom window (a view- and side-specific crop of the drawing) it is tapped in. */
  window: string;
}

export interface MuscleDef extends MuscleBase {
  /** Name without the side, sentence case ("Front shoulder"), in the active language (read on access). */
  readonly name: string;
  /** The anatomy word or everyday hint, shown under the name, in the active language. */
  readonly plain?: string;
}

const TEXT = () => T().home.parts;
type MuscleText = { name: string; plain?: string };
const muscleText = (key: string): MuscleText => (TEXT().muscles as Record<string, MuscleText>)[key] ?? { name: key };

/** ADR 0009 catalogue, in its head-to-toe order (ids and structure only; the words come from the dictionary). */
const MUSCLE_BASES: MuscleBase[] = [
  { key: "neck-front", single: true, view: "front", region: "neck", window: "front-neck" },
  { key: "neck-back", single: true, view: "back", region: "neck", window: "back-neck" },
  { key: "upper-trapezius", view: "back", region: "neck", window: "back-shoulder" },
  { key: "front-deltoid", view: "front", region: "shoulders", window: "front-shoulder" },
  { key: "side-deltoid", view: "front", region: "shoulders", window: "front-shoulder" },
  { key: "rear-deltoid", view: "back", region: "shoulders", window: "back-shoulder" },
  { key: "rotator-cuff", view: "back", region: "shoulders", window: "back-shoulder" },
  { key: "biceps", view: "front", region: "arms", window: "front-arm" },
  { key: "triceps", view: "back", region: "arms", window: "back-arm" },
  { key: "forearm-flexors", view: "front", region: "arms", window: "front-arm" },
  { key: "forearm-extensors", view: "back", region: "arms", window: "back-arm" },
  { key: "wrist", view: "front", region: "arms", window: "front-hand" },
  { key: "hand", view: "front", region: "arms", window: "front-hand" },
  { key: "pec", view: "front", region: "chest-core", window: "front-chest" },
  { key: "abs", single: true, view: "front", region: "chest-core", window: "front-core" },
  { key: "obliques", view: "front", region: "chest-core", window: "front-core" },
  { key: "middle-trapezius", view: "back", region: "back", window: "back-torso" },
  { key: "lats", view: "back", region: "back", window: "back-torso" },
  { key: "lower-back", single: true, view: "back", region: "back", window: "back-torso" },
  { key: "hip-flexor", view: "front", region: "hips", window: "front-core" },
  { key: "adductors", view: "front", region: "hips", window: "front-thigh" },
  { key: "glute-max", view: "back", region: "hips", window: "back-hip" },
  { key: "glute-medius", view: "back", region: "hips", window: "back-hip" },
  { key: "quad-outer", view: "front", region: "thighs", window: "front-thigh" },
  { key: "quad-middle", view: "front", region: "thighs", window: "front-thigh" },
  { key: "quad-inner", view: "front", region: "thighs", window: "front-thigh" },
  { key: "it-band", view: "front", region: "thighs", window: "front-thigh" },
  { key: "hamstring-outer", view: "back", region: "thighs", window: "back-thigh" },
  { key: "hamstring-inner", view: "back", region: "thighs", window: "back-thigh" },
  { key: "knee", view: "front", region: "knees", window: "front-leg" },
  { key: "back-of-knee", view: "back", region: "knees", window: "back-calf" },
  { key: "shin", view: "front", region: "lower-legs", window: "front-leg" },
  { key: "gastrocnemius", view: "back", region: "lower-legs", window: "back-calf" },
  { key: "soleus", view: "back", region: "lower-legs", window: "back-calf" },
  { key: "achilles", view: "back", region: "lower-legs", window: "back-foot" },
  { key: "ankle", view: "front", region: "feet", window: "front-leg" },
  { key: "foot-sole", view: "back", region: "feet", window: "back-foot" },
];

/** The catalogue with names that follow the active language (getters, so a language switch needs no rebuild). */
export const MUSCLES: MuscleDef[] = MUSCLE_BASES.map((m) =>
  Object.defineProperties({ ...m }, {
    name: { get: () => muscleText(m.key).name, enumerable: true },
    plain: { get: () => muscleText(m.key).plain, enumerable: true },
  }),
) as MuscleDef[];

/** A zoom window: one view, one side (or centred), cropped to its parts. */
interface WindowBase {
  key: string;
  view: View;
  /** Centred windows hold both sides; the others exist once per side. */
  centred: boolean;
  /** Keys drawn in this view whose own window is elsewhere but that are worth tapping here too. */
  also?: string[];
}

export interface WindowDef extends WindowBase {
  /** Name for one side ("shoulder, front") or the whole window when centred ("Chest"), in the active language. */
  readonly name: string;
}

const WINDOW_BASES: WindowBase[] = [
  { key: "front-neck", view: "front", centred: true },
  { key: "front-shoulder", view: "front", centred: false },
  { key: "front-chest", view: "front", centred: true },
  { key: "front-arm", view: "front", centred: false },
  { key: "front-hand", view: "front", centred: false },
  { key: "front-core", view: "front", centred: true },
  { key: "front-thigh", view: "front", centred: false },
  { key: "front-leg", view: "front", centred: false },
  { key: "back-neck", view: "back", centred: true },
  { key: "back-shoulder", view: "back", centred: false },
  { key: "back-torso", view: "back", centred: true },
  { key: "back-arm", view: "back", centred: false },
  { key: "back-hand", view: "back", centred: false, also: ["wrist", "hand"] },
  { key: "back-hip", view: "back", centred: false },
  { key: "back-thigh", view: "back", centred: false },
  { key: "back-calf", view: "back", centred: false },
  { key: "back-foot", view: "back", centred: false },
];

export const WINDOWS: WindowDef[] = WINDOW_BASES.map((w) =>
  Object.defineProperty({ ...w }, "name", { get: () => (TEXT().windows as Record<string, string>)[w.key] ?? w.key, enumerable: true }),
) as WindowDef[];

/* ------------------------------------------------------------------------------------------------- drawing --- */

interface MuscleShape {
  key: string;
  view: View;
  /** Two edges, origin to insertion, same number of points. */
  a: Pt[];
  b: Pt[];
  fibres?: number;
  across?: boolean;
  /** Extra lines inside the shape (tendinous lines of the abs, the split between two heads). */
  marks?: Pt[][];
}
interface AreaShape {
  key: string;
  view: View;
  pts: Pt[];
}
type ShapeDef = MuscleShape | AreaShape;

/*
 * Paint order matters where shapes overlap (a deltoid over the top of the biceps): later shapes are on top.
 * All shapes are on the viewer's left; `mirrored()` makes the other half.
 */
const FRONT: ShapeDef[] = [
  // Neck: sternocleidomastoid, from behind the ear to the top of the breastbone.
  { key: "neck-front", view: "front", a: [[88, 52.5], [89.5, 64], [96.5, 78]], b: [[92.5, 51.5], [96.5, 63], [99.4, 77]], fibres: 1 },
  { key: "upper-trapezius", view: "front", a: [[86.5, 64], [79, 71], [66, 79]], b: [[91, 76], [82, 79], [69, 84]], fibres: 1 },
  // Chest: fan from the collarbone and breastbone into the upper arm.
  {
    key: "pec",
    view: "front",
    a: [[99, 83], [90, 82], [80, 84], [70, 92], [64, 104]],
    b: [[99, 124], [92, 128], [82, 126], [72, 118], [67, 110]],
    fibres: 3,
  },
  // Arm: biceps, then the forearm (palm side), then wrist and hand.
  { key: "biceps", view: "front", a: [[55, 112], [45.5, 130], [42.5, 149], [48, 168]], b: [[66.5, 114], [63.5, 132], [59.5, 150], [51.5, 169]], fibres: 2 },
  { key: "forearm-flexors", view: "front", a: [[39.5, 171], [35, 188], [30.5, 210], [30, 230]], b: [[55.5, 172], [53.5, 188], [47, 210], [38.5, 230]], fibres: 2 },
  { key: "wrist", view: "front", pts: [[27.5, 231], [34, 230], [41, 231.5], [41.5, 238], [40.5, 245], [34, 246], [26.5, 245], [26, 238]] },
  { key: "hand", view: "front", pts: [[26.5, 247], [34, 246.5], [41, 247], [44, 258], [42.5, 272], [37.5, 283], [31, 285], [26, 278], [24, 268], [19, 263], [18, 255], [22, 251]] },
  // Shoulder cap, drawn over the top of the biceps and pec.
  { key: "front-deltoid", view: "front", a: [[76, 83], [71.5, 96], [64, 110], [57.5, 125]], b: [[63, 80.5], [60, 93], [57, 106], [55.5, 124]], fibres: 2 },
  { key: "side-deltoid", view: "front", a: [[62, 80.5], [59, 93], [56, 106], [55, 125]], b: [[55.5, 80], [46.5, 90.5], [43.5, 105], [51.5, 124]], fibres: 2 },
  // Belly.
  {
    key: "abs",
    view: "front",
    a: [[99.4, 130], [99.4, 152], [99.4, 176], [99.4, 200]],
    b: [[87, 132], [86, 152], [87.5, 176], [94, 200]],
    fibres: 0,
    marks: [[[87, 147], [99.4, 145]], [[86.5, 163], [99.4, 161.5]], [[88, 180], [99.4, 179]]],
  },
  { key: "obliques", view: "front", a: [[72, 124], [73, 148], [74, 172], [78, 193]], b: [[85, 133], [84, 157], [86, 181], [91, 203]], fibres: 4, across: true },
  { key: "hip-flexor", view: "front", a: [[75, 196], [76, 210], [81, 221]], b: [[89, 204], [93, 217], [97.5, 231]], fibres: 2 },
  // Thigh, outside to inside.
  { key: "it-band", view: "front", a: [[66.5, 212], [62.5, 240], [62.5, 264], [65.5, 286], [71.5, 303]], b: [[73.5, 218], [70, 242], [70, 266], [72.5, 287], [74.5, 302]], fibres: 1 },
  { key: "quad-outer", view: "front", a: [[75.5, 224], [70.5, 248], [70.5, 272], [74, 292], [78.5, 302]], b: [[78.5, 224], [80, 248], [81.5, 271], [81.5, 290], [80.5, 302]], fibres: 1 },
  { key: "quad-middle", view: "front", a: [[83, 216], [80.5, 244], [82, 268], [82, 290], [82, 301]], b: [[86, 216], [90.5, 244], [89.5, 268], [86.5, 290], [84, 301]], fibres: 1 },
  { key: "adductors", view: "front", a: [[98.5, 236], [97.5, 254], [95.5, 272], [93.5, 287]], b: [[90.5, 228], [91, 248], [90, 266], [88.5, 280]], fibres: 1 },
  { key: "quad-inner", view: "front", a: [[89, 262], [85, 282], [84, 299]], b: [[95.5, 274], [95, 292], [89.5, 306]], fibres: 1 },
  // Knee, shin, ankle.
  { key: "knee", view: "front", pts: [[76, 306], [82.5, 303], [89.5, 306], [92, 316], [89, 326.5], [82.5, 329.5], [76, 326.5], [73, 316]] },
  { key: "gastrocnemius", view: "front", a: [[90.5, 331], [91.5, 347], [91, 368]], b: [[93.5, 326], [97, 343], [94.5, 366]], fibres: 0 },
  { key: "shin", view: "front", a: [[73, 331], [69.5, 348], [73.5, 372], [80.5, 395]], b: [[88, 331], [90, 348], [89, 372], [85, 395]], fibres: 1 },
  { key: "ankle", view: "front", pts: [[78, 398], [86, 397], [94.5, 398.5], [95.5, 404.5], [94.5, 410], [86, 411.5], [78.5, 410], [77, 404]] },
];

const BACK: ShapeDef[] = [
  { key: "neck-back", view: "back", a: [[91.5, 50], [90.5, 60], [92.5, 70]], b: [[99.4, 50], [99.4, 60], [99.4, 70]], fibres: 1 },
  // Lats first: the trapezius and the shoulder blade sit over their top.
  { key: "lats", view: "back", a: [[77, 177], [74, 156], [72, 136], [69.5, 120]], b: [[88, 171], [87.5, 156], [86, 142], [80, 127]], fibres: 2 },
  { key: "upper-trapezius", view: "back", a: [[92, 62], [85.5, 70], [73, 77], [60.5, 82.5]], b: [[99.4, 72], [90, 80.5], [76, 85.5], [63, 89]], fibres: 2 },
  { key: "middle-trapezius", view: "back", a: [[99.4, 74], [90, 81.5], [77, 87], [66, 91.5]], b: [[99.4, 158], [91, 128], [81, 104], [69, 96]], fibres: 3 },
  { key: "rotator-cuff", view: "back", a: [[83, 101], [83.5, 113], [80, 126]], b: [[63.5, 95], [65, 104], [69, 116]], fibres: 3, across: true },
  { key: "lower-back", view: "back", a: [[99.4, 162], [99.4, 180], [99.4, 198]], b: [[88, 162], [86.5, 180], [90, 198]], fibres: 1 },
  // Arm.
  {
    key: "triceps",
    view: "back",
    a: [[53, 112], [44.5, 132], [42, 150], [47.5, 168]],
    b: [[66.5, 114], [63.5, 132], [59.5, 150], [52, 169]],
    fibres: 0,
    marks: [[[57, 122], [53, 142], [50, 160]]],
  },
  { key: "forearm-extensors", view: "back", a: [[39.5, 171], [35, 188], [30.5, 210], [30, 230]], b: [[55.5, 172], [53.5, 188], [47, 210], [38.5, 230]], fibres: 2 },
  { key: "wrist", view: "back", pts: [[27.5, 231], [34, 230], [41, 231.5], [41.5, 238], [40.5, 245], [34, 246], [26.5, 245], [26, 238]] },
  { key: "hand", view: "back", pts: [[26.5, 247], [34, 246.5], [41, 247], [44, 258], [42.5, 272], [37.5, 283], [31, 285], [26, 278], [24, 268], [19, 263], [18, 255], [22, 251]] },
  { key: "rear-deltoid", view: "back", a: [[68, 92], [64, 104], [59, 115], [55, 126]], b: [[58, 83], [48, 91.5], [43.5, 106], [51.5, 125]], fibres: 2 },
  // Hip.
  { key: "glute-medius", view: "back", a: [[74.5, 181], [70, 195], [67, 210]], b: [[92, 188], [82, 199], [74, 212]], fibres: 2 },
  { key: "glute-max", view: "back", a: [[99.4, 196], [87, 197], [75, 206], [67, 222]], b: [[99.4, 236], [90, 243], [78, 242], [69, 232]], fibres: 3 },
  // Thigh.
  { key: "it-band", view: "back", a: [[66, 232], [62.5, 252], [64, 278], [70, 302]], b: [[70, 240], [68.5, 260], [69.5, 282], [73.5, 302]], fibres: 0 },
  { key: "hamstring-outer", view: "back", a: [[71, 240], [69, 264], [71, 286], [75.5, 305]], b: [[83.5, 242], [83.5, 266], [81.5, 288], [77.5, 305]], fibres: 1 },
  { key: "hamstring-inner", view: "back", a: [[84.5, 242], [84, 266], [83, 288], [87, 306]], b: [[98, 243], [96, 264], [93.5, 286], [89.5, 306]], fibres: 1 },
  // Knee, calf, heel.
  { key: "back-of-knee", view: "back", pts: [[74, 309], [82.5, 307], [91.5, 309], [93, 316], [91, 322], [82.5, 323.5], [74, 322], [72.5, 316]] },
  { key: "soleus", view: "back", a: [[70, 352], [72.5, 374], [80, 391]], b: [[96.5, 352], [94.5, 374], [88, 391]], fibres: 0 },
  {
    key: "gastrocnemius",
    view: "back",
    a: [[74, 325], [68.5, 342], [71.5, 358], [80, 369]],
    b: [[91, 325], [96.5, 343], [94.5, 358], [87, 369]],
    fibres: 0,
    marks: [[[83, 328], [83.5, 360]]],
  },
  { key: "achilles", view: "back", a: [[79.5, 388], [81, 400], [80.5, 412]], b: [[89, 388], [88, 400], [88.5, 412]], fibres: 1 },
  { key: "foot-sole", view: "back", pts: [[76.5, 414], [84.5, 412], [93, 414], [95.5, 422], [93, 431], [84.5, 433], [76, 431], [73.5, 422]] },
];

/* -------------------------------------------------------------------------------------------- silhouette ---- */

/** Half outline of neck, torso, arm and leg (viewer's left), from the side of the neck down to the crotch. */
const HALF_BODY: Pt[] = [
  [88.5, 54], [88, 65], [80, 72], [67, 77], [56, 81], [47, 90], [43, 105], [41, 122], [38.5, 145], [37, 166],
  [32, 190], [27.5, 213], [25.5, 232], [25.5, 247], [41.5, 247], [40.5, 234], [45, 214], [51.5, 192], [56.5, 172],
  [59.5, 152], [64, 132], [69, 114], [71.5, 132], [73, 152], [74, 170], [73, 185], [68.5, 200], [64.5, 216],
  [62, 240], [61.5, 262], [64.5, 286], [70.5, 304], [71.5, 320], [68, 340], [69.5, 362], [74.5, 384], [78.5, 401],
  [76, 411], [73, 423], [77, 432], [91, 434], [96.5, 428], [96, 413], [94, 401], [94.5, 384], [97.5, 362],
  [97, 340], [94, 322], [93, 304], [95, 282], [97.5, 258], [99.5, 238],
];

const mirrorPt = ([x, y]: Pt): Pt => [200 - x, y];

export const SILHOUETTE = closedPath([...HALF_BODY, ...HALF_BODY.map(mirrorPt).reverse()]);
export const HEAD = closedPath([
  [100, 10], [111, 13], [117, 25], [116.5, 38], [111, 50], [100, 56], [89, 50], [83.5, 38], [83, 25], [89, 13],
]);
/** Hands are separate pieces of the silhouette (the arm outline stops at the wrist). */
const HAND_PTS: Pt[] = [[26.5, 247], [34, 246.5], [41, 247], [44, 258], [42.5, 272], [37.5, 283], [31, 285], [26, 278], [24, 268], [19, 263], [18, 255], [22, 251]];
export const HANDS = [closedPath(HAND_PTS), closedPath(HAND_PTS.map(mirrorPt))];

/* ------------------------------------------------------------------------------------- derived, exported ---- */

/** Viewer-left is the athlete's right on the front view and the athlete's left on the back view. */
function sideOnViewerLeft(view: View): Side {
  return view === "front" ? "right" : "left";
}
const other = (s: Side): Side => (s === "left" ? "right" : "left");

const SINGLES = new Set(MUSCLES.filter((m) => m.single).map((m) => m.key));
/** Id of a key on one side: midline parts keep one id for both halves of the drawing. */
const idOf = (key: string, side: Side) => (SINGLES.has(key) ? key : `${key}-${side}`);

export interface Shape {
  id: string;
  key: string;
  view: View;
  d: string;
  fibres: string[];
  /** Dense polygon of the outline, for hit-size checks. */
  poly: Pt[];
  box: Box;
}

function build(def: ShapeDef, side: Side, flip: boolean): Shape {
  const m = (p: Pt): Pt => (flip ? mirrorPt(p) : p);
  const id = idOf(def.key, side);
  if ("pts" in def) {
    const pts = def.pts.map(m);
    const poly = closedPolygon(pts);
    return { id, key: def.key, view: def.view, d: closedPath(pts), fibres: [], poly, box: bbox(poly) };
  }
  const a = def.a.map(m);
  const b = def.b.map(m);
  const outline = [...a, ...[...b].reverse()];
  const lines = [
    ...fibreLines(a, b, def.fibres ?? 2, def.across ? "across" : "along"),
    ...(def.marks ?? []).map((line) => line.map(m).map((p, i) => `${i ? "L" : "M"}${p[0]},${p[1]}`).join(" ")),
  ];
  const poly = closedPolygon(outline);
  return { id, key: def.key, view: def.view, d: closedPath(outline), fibres: lines, poly, box: bbox(poly) };
}

/** Every drawn shape, both halves, in paint order per view (viewer-left half first, then its mirror). */
export const SHAPES: Shape[] = [...FRONT, ...BACK].flatMap((def) => {
  const l = sideOnViewerLeft(def.view);
  return [build(def, l, false), build(def, other(l), true)];
});

export interface PartInfo {
  id: string;
  key: string;
  /** null = midline part (abs, lower back, neck). */
  side: Side | null;
  /** Spoken and shown name, "Right front shoulder" / "Linker voorste schouder" (active language, read on access). */
  readonly name: string;
  readonly plain?: string;
  view: View;
  /** ADR 0009 region. */
  region: BodyRegion;
  /** The zoom window it is tapped in (`front-shoulder-right`, `back-torso`). */
  window: string;
}

const windowId = (key: string, side: Side | null) => (side && !WINDOWS.find((w) => w.key === key)?.centred ? `${key}-${side}` : key);

/** Every id in catalogue order (a midline part once, the others left then right). */
export const PARTS: PartInfo[] = MUSCLES.flatMap((m) =>
  (m.single ? [null] : (["left", "right"] as Side[])).map(
    (side) =>
      ({
        id: side ? `${m.key}-${side}` : m.key,
        key: m.key,
        side,
        get name() {
          return side ? TEXT().sideName(side, m.name) : m.name;
        },
        get plain() {
          return m.plain;
        },
        view: m.view,
        region: m.region,
        window: windowId(m.window, side),
      }) satisfies PartInfo,
  ),
);

const PART_BY_ID = new Map(PARTS.map((p) => [p.id, p]));
export const partInfo = (id: string): PartInfo | undefined => PART_BY_ID.get(id);
export const partName = (id: string): string => PART_BY_ID.get(id)?.name ?? id;

export interface Region {
  id: string;
  key: string;
  view: View;
  readonly name: string;
  /** Parts reachable in this zoom window, in catalogue order. */
  parts: string[];
  /** Crop in drawing units (the window's shapes plus a margin). */
  box: Box;
}

const ZOOM_PAD = 5;

/** The zoom windows, one per centred window and two (right, left) per sided one. */
export const ZOOM_REGIONS: Region[] = WINDOWS.flatMap((w) => {
  const sides: (Side | null)[] = w.centred ? [null] : ["right", "left"];
  return sides.map((side) => {
    const id = side ? `${w.key}-${side}` : w.key;
    const extra = (w.also ?? []).flatMap((k) => (side ? [idOf(k, side)] : [idOf(k, "left"), idOf(k, "right")]));
    const parts = PARTS.filter((p) => p.window === id || extra.includes(p.id)).map((p) => p.id);
    const shapes = SHAPES.filter((s) => s.view === w.view && parts.includes(s.id));
    return {
      id,
      key: w.key,
      view: w.view,
      get name() {
        return side ? TEXT().sideWindow(side, w.name) : w.name;
      },
      parts,
      box: union(shapes.map((s) => s.box), ZOOM_PAD),
    };
  });
});

export const regionById = (id: string): Region | undefined => ZOOM_REGIONS.find((r) => r.id === id);

/** The window to zoom to for a part, preferring one in the given view (a tap on the inner calf from the front). */
export function regionFor(id: string, view?: View): Region | undefined {
  if (view) {
    const inView = ZOOM_REGIONS.find((r) => r.view === view && r.parts.includes(id));
    if (inView) return inView;
  }
  const p = partInfo(id);
  return p ? regionById(p.window) : undefined;
}
