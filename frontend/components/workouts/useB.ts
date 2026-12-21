"use client";

import { useMemo } from "react";
import { useW } from "@/components/week/useW";
import { makeB } from "@/lib/builder";

/** The ADR 0026 client words (`b`), the ADR 0021 words (`w`), the whole dictionary (`t`) and the language. */
export function useB() {
  const { w, x, t, lang } = useW();
  const b = useMemo(() => makeB(t), [t]);
  return { b, w, x, t, lang };
}
