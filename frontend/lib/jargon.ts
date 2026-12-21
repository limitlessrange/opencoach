// §9.3 jargon rule: a term's one-liner shows on Today for the first 14 days it is shown (a device counter per term),
// and always while learning; then the line drops it. It stays on domain pages and in Alle cijfers. No settings toggle.

export type JargonTerm = "hrv" | "bb" | "load";
const KEY = "gc-jargon-first";
export const JARGON_DAYS = 14;

function read(): Partial<Record<JargonTerm, string>> {
  try {
    const raw = globalThis.localStorage?.getItem(KEY);
    const v: unknown = raw ? JSON.parse(raw) : {};
    return v !== null && typeof v === "object" ? (v as Partial<Record<JargonTerm, string>>) : {};
  } catch {
    return {};
  }
}

const daysBetween = (a: string, b: string) => Math.round((Date.parse(`${b}T00:00:00Z`) - Date.parse(`${a}T00:00:00Z`)) / 86400000);

/** Whether the term's one-liner shows today; records today as its first day when it is new. */
export function showJargon(term: JargonTerm, today: string, learning: boolean): boolean {
  if (learning) return true;
  const seen = read();
  const first = seen[term];
  if (!first) {
    try {
      globalThis.localStorage?.setItem(KEY, JSON.stringify({ ...seen, [term]: today }));
    } catch {
      // private mode: show it, no counter
    }
    return true;
  }
  const d = daysBetween(first, today);
  return !Number.isFinite(d) || d < JARGON_DAYS;
}
