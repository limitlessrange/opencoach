"use client";

import { useMemo } from "react";
import { useW } from "@/components/week/useW";
import { makeF } from "@/lib/foodWords";

/** The ADR 0022 words (`f`), the ADR 0021 words the food screens reuse (`w`: meal.*, today.planned, optin.title, ...), the language. */
export function useF() {
  const { w, t, lang } = useW();
  const f = useMemo(() => makeF(t), [t]);
  return { f, w, t, lang };
}
