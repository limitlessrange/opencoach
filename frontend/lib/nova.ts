// ADR 0042 (NOVA processing): every decision the screens make about the NOVA group and the day's ultra-processed share, as pure functions
// (no React, no fetch): the item chip and its spoken text (section 8), what the day block says in each state (sections 7 and 8, N13, N17),
// the bar fill, the explain rows and the curated soft hyphens (N19). The server counts the day (section 7): nothing here sums or compares
// kcal. Mirrors the app's text layer (ADR 0028: the app first, the web follows).
import type { Dict } from "@/lib/i18n";
import type { FoodDay, Nova, NovaDay } from "@/lib/api";
import { fill, type Vars } from "@/lib/planWords";

export type NovaKey = keyof Dict["nova"]["words"];
/** The ADR 0042 words resolved with the same `fill` as the week, food and micros words. */
export type NovaWords = (key: NovaKey, vars?: Vars) => string;

export const makeNovaWords =
  (dict: Dict): NovaWords =>
  (key, vars) =>
    fill(dict.nova.words[key], vars);

/** U+00A0 and U+00AD as codes, never typed (CLAUDE.md). */
const NBSP = String.fromCharCode(0xa0);
const SHY = String.fromCharCode(0xad);
/** A number never parts from its percent sign. */
const nb = (text: string): string => text.replace(/(\d) %/g, `$1${NBSP}%`);
/** The spoken text has plain spaces and no soft hyphens. */
export const plainNova = (text: string): string => text.split(NBSP).join(" ").split(SHY).join("");

/**
 * N19: long words break only at the curated points (on·be·werkt, ultra·bewerkt, keuken·ingrediënt(en)); the stylesheet says `hyphens: manual`.
 * Applied to what is drawn, never to a spoken text or a stored word.
 */
export function softBreaks(text: string): string {
  return text
    .replace(/(on)(be)(werkt)/gi, `$1${SHY}$2${SHY}$3`)
    .replace(/(ultra)(bewerkt)/gi, `$1${SHY}$2`)
    .replace(/(keuken)(ingredi[eë]nt)/gi, `$1${SHY}$2`);
}

const isGroup = (g: unknown): g is 1 | 2 | 3 | 4 => g === 1 || g === 2 || g === 3 || g === 4;
const groupKey = (g: 1 | 2 | 3 | 4): NovaKey => `food.nova.group.${g}` as NovaKey;

// ---- the chip of an item (section 8) ----

export interface NovaChip {
  /** "NOVA 4" (OFF, USER) or "± NOVA 4" (ESTIMATE): never colour alone. */
  text: string;
  /** "NOVA-groep 4, Ultrabewerkt[, geschat]", part of the row's accessible name. */
  spoken: string;
}

/**
 * The chip of an entry or item; null (no chip) for no group, a group outside 1..4 and a `source` this client does not know (N17: a future
 * code shows nothing and is never sent back).
 */
export function chipOf(nova: Nova | null | undefined, N: NovaWords): NovaChip | null {
  if (!nova || !isGroup(nova.group)) return null;
  const estimate = nova.source === "ESTIMATE";
  if (!estimate && nova.source !== "OFF" && nova.source !== "USER") return null;
  const vars = { group: nova.group, name: N(groupKey(nova.group)) };
  return {
    text: N(estimate ? "food.nova.chipEstimate" : "food.nova.chip", vars),
    spoken: plainNova(N(estimate ? "food.nova.spokenEstimate" : "food.nova.spoken", vars)),
  };
}

// ---- what a client sends (section 5 rows 10 and 18-22, section 6) ----

const KNOWN_SOURCES: readonly string[] = ["OFF", "ESTIMATE", "USER"];

/** The group as the editors show it: 1..4, or null for none, a group outside 1..4 and a source this client does not know (as the chip). */
export function novaSelected(nova: Nova | null | undefined): number | null {
  if (!nova || !isGroup(nova.group) || !KNOWN_SOURCES.includes(nova.source)) return null;
  return nova.group;
}

/** An item's nova as a POST or a PUT carries it: `{group, source}` as it was read (N16); a group without a known source, or outside 1..4, is null (N17). */
export function novaSent(nova: Nova | null | undefined): Nova | null {
  const group = novaSelected(nova);
  return group === null || !nova ? null : { group, source: nova.source };
}

/** The `nova` key of a PATCH: null = leave the key out (the choice is the stored group); `{group: n}` sets it, `{group: null}` clears it ("Onbekend"). Never a source. */
export function novaPatch(stored: Nova | null | undefined, choice: number | null): { group: number | null } | null {
  const now = isGroup(choice) ? choice : null;
  return now === novaSelected(stored) ? null : { group: now };
}

/** A pick in the fixed meal editor: `{group, USER}`; "Onbekend" (null) sets no group. */
export const novaPicked = (choice: number | null): Nova | null => (isGroup(choice) ? { group: choice, source: "USER" } : null);

/** The editors have the control for every entry but a GARMIN one (the server ignores a group on it). */
export const novaEditable = (source: string): boolean => source !== "GARMIN";

// ---- the editor control (section 8) ----

export interface NovaOption {
  /** 1..4, or null for "Onbekend". */
  group: number | null;
  /** What is drawn: "4 · Ultrabewerkt" (the dot stays with its digit and name, soft hyphens at the curated points). */
  text: string;
  /** What is said: "4, Ultrabewerkt" (no middle dot). */
  spoken: string;
}

/** The five options in order: 1..4 as `food.nova.option`, then `food.nova.unknown`. */
export function novaOptions(N: NovaWords): NovaOption[] {
  const groups = ([1, 2, 3, 4] as const).map((g) => {
    const name = N(groupKey(g));
    return { group: g, text: softBreaks(N("food.nova.option", { group: g, name }).replace(`${g} · `, `${g}${NBSP}·${NBSP}`)), spoken: `${g}, ${plainNova(name)}` };
  });
  return [...groups, { group: null, text: N("food.nova.unknown"), spoken: N("food.nova.unknown") }];
}

/** The option the fixed meal's disclosure row shows as its value (N20): the chosen group's, "Onbekend" for none. */
export const novaChosen = (selected: number | null, N: NovaWords): NovaOption => {
  const all = novaOptions(N);
  return all.find((o) => o.group !== null && o.group === selected) ?? all[4];
};

/** `food.nova.from.<source>` for a stored value that has a group and a known source; null otherwise. */
export function novaFromLine(stored: Nova | null | undefined, N: NovaWords): string | null {
  if (novaSelected(stored) === null || !stored) return null;
  return N(`food.nova.from.${stored.source}` as NovaKey);
}

/** The explain disclosure's words (the day section's foot says the same): the bold lead is the part up to the colon (N19). */
export function novaExplainOf(N: NovaWords): { toggle: string; intro: string; rows: NovaExplainRow[] } {
  return {
    toggle: N("food.nova.explainToggle"),
    intro: N("food.nova.explainIntro"),
    rows: ([1, 2, 3, 4] as const).map((g) => explainRow(N(`food.nova.explain.${g}` as NovaKey))),
  };
}

// ---- the day (sections 7 and 8) ----

export interface NovaExplainRow {
  /** The part up to and including the colon ("4 Ultrabewerkt:"), drawn in the heavier weight. */
  lead: string;
  rest: string;
}

export interface NovaDayView {
  state: NovaDay["state"];
  title: string;
  /** The first line: the share, or `food.nova.none`. */
  main: string;
  /** The parts of `main` drawn in the heavier weight (the share's number with its percent sign; presentational only). */
  strong: string[];
  /** The bar's fill in percent (the server's `percent`, with the sliver floor); null = no bar (NONE, or 0 %). */
  bar: number | null;
  coverage: string | null;
  explainToggle: string;
  explainIntro: string;
  explain: NovaExplainRow[];
  source: string;
}

/** The bar draws the server's percent; a share that is not 0 never draws less than a sliver (as the micros bar: 1 % draws 2 %). */
export const barFill = (percent: number): number => Math.min(100, Math.max(2, Math.round(percent)));

const wholePercent = (v: number): number => Math.floor(v + 0.5);

const explainRow = (text: string): NovaExplainRow => {
  const at = text.indexOf(":");
  return at < 0 ? { lead: "", rest: text } : { lead: text.slice(0, at + 1), rest: text.slice(at + 1) };
};

/**
 * The section of the Eten day (not on Vandaag, Week, Dagdoel or the coach cards): null (no section at all) when there is no block or its
 * `state` is one this client does not know (N17). FULL or PARTIAL without a usable `percent` is malformed and reads as NONE. NONE (also the
 * N13 block of a day of 0 kcal): `food.nova.none` only, no bar.
 */
export function novaDayViewOf(day: Pick<FoodDay, "nova">, N: NovaWords): NovaDayView | null {
  const block = day.nova;
  if (!block) return null;
  if (block.state !== "NONE" && block.state !== "PARTIAL" && block.state !== "FULL") return null;
  const finite = (v: unknown): number | null => (typeof v === "number" && Number.isFinite(v) ? v : null);
  const percent = finite(block.percent);
  const known = block.state === "PARTIAL" ? finite(block.knownPercent) : null;
  const usable = percent !== null && (block.state !== "PARTIAL" || known !== null);
  const state = block.state !== "NONE" && !usable ? "NONE" : block.state;
  const e = novaExplainOf(N);
  const frame = { state, title: N("food.nova.title"), explainToggle: e.toggle, explainIntro: e.intro, explain: e.rows, source: N("food.nova.source") };
  if (state === "NONE" || percent === null) return { ...frame, main: N("food.nova.none"), strong: [], bar: null, coverage: null };
  const pct = wholePercent(percent);
  const bar = percent > 0 ? barFill(percent) : null;
  const strong = [`${pct}${NBSP}%`];
  if (state === "FULL") {
    return { ...frame, main: nb(N(percent === 0 ? "food.nova.zeroFull" : "food.nova.share", { pct })), strong, bar, coverage: N("food.nova.coverageAll") };
  }
  return {
    ...frame,
    main: nb(N(block.upfKcal <= 0 ? "food.nova.zeroPartial" : "food.nova.atLeast", { pct })),
    strong,
    bar,
    coverage: nb(N("food.nova.coverage", { pct: wholePercent(known ?? 0) })),
  };
}
