import { getLang, type Lang } from "./lang";
import type { Dict } from "./nl";

export type { Dict } from "./nl";
export * from "./lang";

/**
 * The dictionaries that are loaded so far. Only the ACTIVE language is shipped to the browser (the other one is a
 * separate chunk, fetched by `loadDictionary` on a language switch). Tests register both in `tests/setup.ts`.
 */
export const dictionaries = {} as Record<Lang, Dict>;

const pending: Partial<Record<Lang, Promise<Dict>>> = {};

export function registerDictionary(lang: Lang, dict: Dict): void {
  dictionaries[lang] = dict;
}

/** Loads a language's dictionary once (dynamic import = its own chunk) and registers it. */
export function loadDictionary(lang: Lang): Promise<Dict> {
  const loaded = dictionaries[lang];
  if (loaded) return Promise.resolve(loaded);
  pending[lang] ??= (lang === "en" ? import("./en").then((m) => m.en) : import("./nl").then((m) => m.nl)).then((dict) => {
    registerDictionary(lang, dict);
    return dict;
  });
  return pending[lang];
}

export function dictionaryFor(lang: Lang): Dict {
  const dict = dictionaries[lang];
  if (!dict) throw new Error(`Dictionary "${lang}" is not loaded yet (await loadDictionary first)`);
  return dict;
}

/** The dictionary of the active language (pure code, no React). Components use `useT()` so they re-render on a switch. */
export const T = (): Dict => dictionaryFor(getLang());
