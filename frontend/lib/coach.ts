import type { Dict } from "@/lib/i18n";
import { humanise } from "@/lib/strength";

type T = Dict["coach"];

const has = (map: Record<string, string>, key: string) => Object.prototype.hasOwnProperty.call(map, key);

/** A word from a table; a code without an entry is shown as it came (lower case from the library). */
export const word = (map: Record<string, string>, key: string) => (has(map, key) ? map[key] : key);

export const roleWord = (t: T, role: string) => word(t.role, role);
export const muscleWord = (t: T, muscle: string) => word(t.muscle, muscle);
export const musclesWords = (t: T, muscles: string[]) => muscles.map((m) => muscleWord(t, m)).join(", ");

const capital = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** "Hamstrings · ook kuiten": the body map's words, primary first (same line as the app). */
export const muscleLine = (t: T, primary: string[], secondary: string[]) => capital(t.page.muscleLine(musclesWords(t, primary), musclesWords(t, secondary)));

/**
 * The equipment word, or null to hide the line. Upstream `null` means "not stated", not "nothing needed" (Hamstring
 * Stretch needs a strap), so it is never shown as "Zonder materiaal" (design review 2026-11-23, amends ADR 0016 P6).
 */
export const equipmentWord = (t: T, equipment: string | null) => (equipment === null ? null : word(t.equipmentWord, equipment));

/** `WARM_UP.STRETCH_HAMSTRING` -> "Stretch hamstring": the Garmin exercise name, humanised. */
export const garminName = (key: string) => humanise(key.includes(".") ? key.slice(key.indexOf(".") + 1) : key);

/** The exercise page; `part` (an ADR 0009 id) is what Gedaan is written for. */
export const exercisePageHref = (id: string, part?: string | null) =>
  `/exercises/${encodeURIComponent(id)}${part ? `?part=${encodeURIComponent(part)}` : ""}`;

export const spotHref = (part: string) => `/body/${encodeURIComponent(part)}`;
