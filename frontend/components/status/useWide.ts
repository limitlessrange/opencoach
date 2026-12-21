"use client";

import { useSyncExternalStore } from "react";

/** V5-2 §14: the two-column Vandaag starts at a 860 px content column = a 1176 px window beside the 236 px sidebar. */
export const WIDE_QUERY = "(min-width: 1176px)";

const query = () => (typeof window !== "undefined" && typeof window.matchMedia === "function" ? window.matchMedia(WIDE_QUERY) : null);

function subscribe(onChange: () => void): () => void {
  const q = query();
  if (!q) return () => {};
  q.addEventListener?.("change", onChange);
  return () => q.removeEventListener?.("change", onChange);
}

/** False on the server and during hydration, true once the client has rendered (the layout is then measured). */
export function useMeasured(): boolean {
  return useSyncExternalStore(
    () => () => {},
    () => true,
    () => false,
  );
}

/**
 * Whether Vandaag is laid out in two columns. The DOM follows the layout (the reading order is the visual order, V5-2 §13.3):
 * one flat stack in phone order below the breakpoint, two column containers above it. Without matchMedia (jsdom, SSR) it is
 * the phone stack.
 */
export function useWide(): boolean {
  return useSyncExternalStore(
    subscribe,
    () => query()?.matches ?? false,
    () => false,
  );
}
