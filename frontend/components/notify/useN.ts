"use client";

import { useCallback } from "react";
import { useLang, useT } from "@/components/i18n/LangProvider";
import { activeLocale, type Dict } from "@/lib/i18n";
import { fill, type Vars } from "@/lib/planWords";

export type NotifyKey = keyof Dict["notify"];

/** The D79 words (`n("notify.title")`, `n("feel.saved", {feel})`) resolved in the active language, plus the language. */
export function useN() {
  const t = useT();
  const { lang } = useLang();
  const n = useCallback((key: NotifyKey, vars?: Vars) => fill(t.notify[key], vars), [t]);
  return { n, lang, locale: activeLocale() };
}
