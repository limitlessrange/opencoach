"use client";

import { useMemo } from "react";
import { useLang, useT } from "@/components/i18n/LangProvider";
import { makeW } from "@/lib/planWords";

/** The ADR 0021 words (`w(key, vars)`), the client-only extras (`x`), the whole dictionary (`t`) and the language. */
export function useW() {
  const t = useT();
  const { lang } = useLang();
  const w = useMemo(() => makeW(t), [t]);
  return { w, x: t.week.extra, t, lang };
}
