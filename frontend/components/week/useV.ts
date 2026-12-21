"use client";

import { useMemo } from "react";
import { useF } from "@/components/food/useF";
import { makeV } from "@/lib/weigh";

/** The D80 weigh-day words (`v(key, vars)`), the food words (`f`, for `fixedMeal.everyDay`) and the language. */
export function useV() {
  const { f, t, lang } = useF();
  const v = useMemo(() => makeV(t), [t]);
  return { v, f, t, lang };
}
