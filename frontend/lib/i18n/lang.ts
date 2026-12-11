// The UI language (Level 8): `gc-lang` cookie, Dutch by default. No framework: a typed dictionary per language
// (lib/i18n/nl is the source type, lib/i18n/en must satisfy it) and a module-level "active language" that the
// LangProvider sets while rendering (and serverT reads from the cookie for server components).

export type Lang = "nl" | "en";

export const LANG_COOKIE = "gc-lang";
export const DEFAULT_LANG: Lang = "nl";
export const LANGS: readonly Lang[] = ["nl", "en"];
export const LOCALE: Record<Lang, string> = { nl: "nl-NL", en: "en-GB" };

export function parseLang(value: string | null | undefined): Lang {
  return value === "en" || value === "nl" ? value : DEFAULT_LANG;
}

let active: Lang = DEFAULT_LANG;

export const getLang = (): Lang => active;
export const setActiveLang = (lang: Lang): void => {
  active = lang;
};
export const activeLocale = (): string => LOCALE[active];
