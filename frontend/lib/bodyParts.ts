// Thin id -> name + region lookup for the ADR 0009 section 1 catalogue (70 ids, head-to-toe order). A copy of
// docs/adr/0009-body-parts.json (the Docker build context is frontend/ only); tests/bodyParts.test.ts asserts it
// equals the JSON. components/body/ owns the drawing; BODY_PARTS is the id source (English default labels), the labels
// shown in either language come from the dictionary via components/body/body-parts.ts.
import { partInfo, partName } from "@/components/body/body-parts";
import { T } from "@/lib/i18n";

export interface BodyPartInfo {
  id: string;
  region: string;
  side: "left" | "right" | null;
  /** Default English label, e.g. "Lower back", "Left front shoulder (front deltoid)". */
  name: string;
}

export const BODY_PARTS: readonly BodyPartInfo[] = [
  { id: "neck-front", region: "neck", side: null, name: "Front of neck" },
  { id: "neck-back", region: "neck", side: null, name: "Back of neck" },
  { id: "upper-trapezius-left", region: "neck", side: "left", name: "Left upper trapezius" },
  { id: "upper-trapezius-right", region: "neck", side: "right", name: "Right upper trapezius" },
  { id: "front-deltoid-left", region: "shoulders", side: "left", name: "Left front shoulder (front deltoid)" },
  { id: "front-deltoid-right", region: "shoulders", side: "right", name: "Right front shoulder (front deltoid)" },
  { id: "side-deltoid-left", region: "shoulders", side: "left", name: "Left side shoulder (side deltoid)" },
  { id: "side-deltoid-right", region: "shoulders", side: "right", name: "Right side shoulder (side deltoid)" },
  { id: "rear-deltoid-left", region: "shoulders", side: "left", name: "Left rear shoulder (rear deltoid)" },
  { id: "rear-deltoid-right", region: "shoulders", side: "right", name: "Right rear shoulder (rear deltoid)" },
  { id: "rotator-cuff-left", region: "shoulders", side: "left", name: "Left rotator cuff" },
  { id: "rotator-cuff-right", region: "shoulders", side: "right", name: "Right rotator cuff" },
  { id: "biceps-left", region: "arms", side: "left", name: "Left biceps" },
  { id: "biceps-right", region: "arms", side: "right", name: "Right biceps" },
  { id: "triceps-left", region: "arms", side: "left", name: "Left triceps" },
  { id: "triceps-right", region: "arms", side: "right", name: "Right triceps" },
  { id: "forearm-flexors-left", region: "arms", side: "left", name: "Left inner forearm" },
  { id: "forearm-flexors-right", region: "arms", side: "right", name: "Right inner forearm" },
  { id: "forearm-extensors-left", region: "arms", side: "left", name: "Left outer forearm" },
  { id: "forearm-extensors-right", region: "arms", side: "right", name: "Right outer forearm" },
  { id: "wrist-left", region: "arms", side: "left", name: "Left wrist" },
  { id: "wrist-right", region: "arms", side: "right", name: "Right wrist" },
  { id: "hand-left", region: "arms", side: "left", name: "Left hand" },
  { id: "hand-right", region: "arms", side: "right", name: "Right hand" },
  { id: "pec-left", region: "chest-core", side: "left", name: "Left chest (pec)" },
  { id: "pec-right", region: "chest-core", side: "right", name: "Right chest (pec)" },
  { id: "abs", region: "chest-core", side: null, name: "Abs" },
  { id: "obliques-left", region: "chest-core", side: "left", name: "Left side of the belly (obliques)" },
  { id: "obliques-right", region: "chest-core", side: "right", name: "Right side of the belly (obliques)" },
  { id: "middle-trapezius-left", region: "back", side: "left", name: "Left upper back (between the shoulder blades)" },
  { id: "middle-trapezius-right", region: "back", side: "right", name: "Right upper back (between the shoulder blades)" },
  { id: "lats-left", region: "back", side: "left", name: "Left side of the back (lats)" },
  { id: "lats-right", region: "back", side: "right", name: "Right side of the back (lats)" },
  { id: "lower-back", region: "back", side: null, name: "Lower back" },
  { id: "hip-flexor-left", region: "hips", side: "left", name: "Left hip flexor" },
  { id: "hip-flexor-right", region: "hips", side: "right", name: "Right hip flexor" },
  { id: "adductors-left", region: "hips", side: "left", name: "Left groin (adductors)" },
  { id: "adductors-right", region: "hips", side: "right", name: "Right groin (adductors)" },
  { id: "glute-max-left", region: "hips", side: "left", name: "Left glute" },
  { id: "glute-max-right", region: "hips", side: "right", name: "Right glute" },
  { id: "glute-medius-left", region: "hips", side: "left", name: "Left side of the hip (glute medius)" },
  { id: "glute-medius-right", region: "hips", side: "right", name: "Right side of the hip (glute medius)" },
  { id: "quad-outer-left", region: "thighs", side: "left", name: "Left outer quad" },
  { id: "quad-outer-right", region: "thighs", side: "right", name: "Right outer quad" },
  { id: "quad-middle-left", region: "thighs", side: "left", name: "Left middle quad" },
  { id: "quad-middle-right", region: "thighs", side: "right", name: "Right middle quad" },
  { id: "quad-inner-left", region: "thighs", side: "left", name: "Left inner quad (above the knee)" },
  { id: "quad-inner-right", region: "thighs", side: "right", name: "Right inner quad (above the knee)" },
  { id: "it-band-left", region: "thighs", side: "left", name: "Left IT band (outer thigh)" },
  { id: "it-band-right", region: "thighs", side: "right", name: "Right IT band (outer thigh)" },
  { id: "hamstring-outer-left", region: "thighs", side: "left", name: "Left outer hamstring" },
  { id: "hamstring-outer-right", region: "thighs", side: "right", name: "Right outer hamstring" },
  { id: "hamstring-inner-left", region: "thighs", side: "left", name: "Left inner hamstring" },
  { id: "hamstring-inner-right", region: "thighs", side: "right", name: "Right inner hamstring" },
  { id: "knee-left", region: "knees", side: "left", name: "Left knee" },
  { id: "knee-right", region: "knees", side: "right", name: "Right knee" },
  { id: "back-of-knee-left", region: "knees", side: "left", name: "Left back of the knee" },
  { id: "back-of-knee-right", region: "knees", side: "right", name: "Right back of the knee" },
  { id: "shin-left", region: "lower-legs", side: "left", name: "Left shin" },
  { id: "shin-right", region: "lower-legs", side: "right", name: "Right shin" },
  { id: "gastrocnemius-left", region: "lower-legs", side: "left", name: "Left upper calf (gastrocnemius)" },
  { id: "gastrocnemius-right", region: "lower-legs", side: "right", name: "Right upper calf (gastrocnemius)" },
  { id: "soleus-left", region: "lower-legs", side: "left", name: "Left lower calf (soleus)" },
  { id: "soleus-right", region: "lower-legs", side: "right", name: "Right lower calf (soleus)" },
  { id: "achilles-left", region: "lower-legs", side: "left", name: "Left Achilles" },
  { id: "achilles-right", region: "lower-legs", side: "right", name: "Right Achilles" },
  { id: "ankle-left", region: "feet", side: "left", name: "Left ankle" },
  { id: "ankle-right", region: "feet", side: "right", name: "Right ankle" },
  { id: "foot-sole-left", region: "feet", side: "left", name: "Left sole of the foot" },
  { id: "foot-sole-right", region: "feet", side: "right", name: "Right sole of the foot" },
];

const BY_ID: ReadonlyMap<string, BodyPartInfo> = new Map(BODY_PARTS.map((p) => [p.id, p]));

export const bodyPart = (id: string): BodyPartInfo | undefined => BY_ID.get(id);

/** The part as a lower-case phrase for a sentence ("lower back", "left calf" / "onderrug", "linkerkuit"); an unknown id is shown as its words. */
export function partPhrase(id: string): string {
  const t = T().home.parts;
  // The anatomical alias ("upper calf (gastrocnemius)") is dropped in running text: partName has no alias.
  return partInfo(id) ? t.phrase(partName(id)) : t.unknown(id);
}

/** The part as a sentence start ("Lower back", "Left calf"). */
export function partLabel(id: string): string {
  return T().home.parts.label(partPhrase(id));
}

/** The full label of a catalogue id with its alias ("Left upper calf (gastrocnemius)"); an unknown id falls back to the id. */
export function bodyPartName(id: string): string {
  const p = partInfo(id);
  return p ? (p.plain ? `${p.name} (${p.plain})` : p.name) : id;
}
