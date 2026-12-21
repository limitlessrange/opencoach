// The words of ADR 0021 section 10 (lib/i18n/{nl,en}/week.ts, keys exactly as in the ADR table) and the one function
// that resolves their templates: {name} placeholders and [optional parts] that drop out when a placeholder is empty.
import type { Dict } from "@/lib/i18n";

export type WordKey = keyof Dict["week"]["words"];
export type Vars = Record<string, string | number | null | undefined>;
export type W = (key: WordKey, vars?: Vars) => string;

const PLACEHOLDER = /\{([\w.]+)\}/g;
const empty = (v: string | number | null | undefined) => v === null || v === undefined || v === "";

/** `fill("[{day} ]{start} {name}", {start: "07:00", name: "Kracht"})` -> "07:00 Kracht". */
export function fill(template: string, vars: Vars = {}): string {
  const withOptional = template.replace(/\[([^\]]*)\]/g, (_, inner: string) => {
    const names = [...inner.matchAll(PLACEHOLDER)].map((m) => m[1]);
    return names.every((n) => !empty(vars[n])) ? inner : "";
  });
  return withOptional.replace(PLACEHOLDER, (_, name: string) => (empty(vars[name]) ? "" : String(vars[name])));
}

export const makeW =
  (dict: Dict): W =>
  (key, vars) =>
    fill(dict.week.words[key], vars);

const NBSP = " ";
/** "84,2 kg" -> "84,2<nbsp>kg": a number and its unit never break apart (ADR 0021 section 10 notes). */
export const joinUnit = (text: string): string => text.replace(/(\d) kg\b/g, `$1${NBSP}kg`);
