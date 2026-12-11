"use client";

import { createContext, type ReactNode } from "react";
import type { FnFlags } from "@/lib/fnCookie";
import type { StartScreen } from "@/lib/displayCookie";

/** The set the root layout read from the `gc-fn` cookie (E57); lib/functions.ts reads it for the server render and hydration. */
export const FunctionsSeedContext = createContext<FnFlags | null>(null);
/** The start screen the root layout read from the `gc-display` cookie (ADR 0034 section 1.2: with Energie first, its tab leads on the first paint). */
export const StartSeedContext = createContext<StartScreen>("TODAY");

export function FunctionsSeed({ flags, start = "TODAY", children }: { flags: FnFlags | null; start?: StartScreen; children: ReactNode }) {
  return (
    <FunctionsSeedContext.Provider value={flags}>
      <StartSeedContext.Provider value={start}>{children}</StartSeedContext.Provider>
    </FunctionsSeedContext.Provider>
  );
}
