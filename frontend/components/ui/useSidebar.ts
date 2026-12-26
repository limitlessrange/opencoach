"use client";

import { useSyncExternalStore } from "react";

/** The step from the tab bar to the sidebar, as in app/ui.css: 700 px at the usual text size, further on when the browser's text is bigger (#314). */
export const SIDEBAR_QUERY = "(min-width: 43.75rem)";

const query = () => (typeof window !== "undefined" && typeof window.matchMedia === "function" ? window.matchMedia(SIDEBAR_QUERY) : null);

function subscribe(onChange: () => void): () => void {
  const q = query();
  q?.addEventListener?.("change", onChange);
  return () => q?.removeEventListener?.("change", onChange);
}

/**
 * Whether the page stands beside the sidebar. Above the tab bar a page keeps its phone layout, however wide it is: at the usual text size that is
 * always so, and with a much bigger text the wide layouts of Week and Eten leave their words too little room. True without matchMedia (jsdom, SSR):
 * there the page's own width decides alone.
 */
export const useSidebar = (): boolean => useSyncExternalStore(subscribe, () => query()?.matches ?? true, () => true);
