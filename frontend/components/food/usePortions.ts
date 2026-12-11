"use client";

import { useEffect, useState } from "react";
import { getFoodPortions, type FoodPortionWords } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import { fill, type Vars } from "@/lib/planWords";
import { FALLBACK_PORTIONS, portionWord } from "@/lib/portions";
import { useF } from "./useF";

let loaded: readonly FoodPortionWords[] | null = null;
let inflight: Promise<readonly FoodPortionWords[] | null> | null = null;

/** Test hook: forget the list read earlier, so each test starts from the fallback. */
export function resetPortionsCache(): void {
  loaded = null;
  inflight = null;
}

function load(): Promise<readonly FoodPortionWords[] | null> {
  if (loaded) return Promise.resolve(loaded);
  inflight ??= getFoodPortions().then(
    (r) => (loaded = r.portions.length > 0 ? r.portions : null),
    () => {
      inflight = null; // not cached: the next screen tries again
      return null;
    },
  );
  return inflight;
}

type PortionKey = keyof Dict["portion"]["words"];

/** The sentences of ADR 0030 section 6 ("{count} {portion}", "{grams} g per {portion}", labels). */
export function useP() {
  const { t } = useF();
  return (key: PortionKey, vars?: Vars) => fill(t.portion.words[key], vars);
}

/** ADR 0030 section 6: the portion words from `GET /api/food/portions`; the local fixed list until it answers (or when it fails). */
export function usePortions() {
  const { lang } = useF();
  const p = useP();
  const [list, setList] = useState<readonly FoodPortionWords[]>(loaded ?? FALLBACK_PORTIONS);
  useEffect(() => {
    let live = true;
    void load().then((l) => live && l && setList(l));
    return () => {
      live = false;
    };
  }, []);
  /** "4 plakjes": the count and the portion word (singular for exactly 1). */
  const countText = (name: string, count: number, countLabel: string) => p("portion.count", { count: countLabel, portion: portionWord(list, name, count, lang) });
  return { list, p, word: (name: string, count: number) => portionWord(list, name, count, lang), countText };
}
