"use client";

import { useEffect, useEffectEvent } from "react";

/** ADR 0051 H8: a part has to stand completely in the visible part of the page for this long, without a break. */
export const SEEN_MS = 1000;

/** The height the phone's floating tab bar covers at the bottom of the window (0 where there is none: the sidebar, a test). */
function coveredBottom(): number {
  const nav = document.querySelector<HTMLElement>(".ui-nav");
  if (!nav) return 0;
  const top = nav.getBoundingClientRect().top;
  return top > window.innerHeight / 2 ? Math.max(0, Math.round(window.innerHeight - top)) : 0;
}

/**
 * ADR 0051 H8, "really on the screen": every one of `parts` has been completely inside the visible part of the page for one second
 * without a break, not necessarily at the same moment (at the largest text the card is taller than the screen), with the tab visible.
 * Then `onSeen` runs once. A part that leaves the view or a tab that goes hidden restarts that part's second; a part already
 * seen stays seen. Without IntersectionObserver nothing is ever reported.
 */
export function useSeenOneSecond(parts: readonly [HTMLElement | null, HTMLElement | null, HTMLElement | null], enabled: boolean, onSeen: () => void): void {
  const seen = useEffectEvent(onSeen);
  const [p0, p1, p2] = parts; // the real elements: a layout change that puts the card in another wrapper gives new ones, and the watch moves with them
  useEffect(() => {
    if (!enabled || typeof IntersectionObserver === "undefined") return;
    const els = [p0, p1, p2];
    if (els.some((e) => e === null)) return;
    const inside = els.map(() => false);
    const done = els.map(() => false);
    const timers: (ReturnType<typeof setTimeout> | null)[] = els.map(() => null);
    let fired = false;

    const refresh = (i: number) => {
      if (done[i] || fired) return;
      const run = inside[i] && document.visibilityState !== "hidden";
      if (run && timers[i] === null) {
        timers[i] = setTimeout(() => {
          timers[i] = null;
          done[i] = true;
          if (!fired && done.every(Boolean)) {
            fired = true;
            seen();
          }
        }, SEEN_MS);
      } else if (!run && timers[i] !== null) {
        clearTimeout(timers[i] as ReturnType<typeof setTimeout>);
        timers[i] = null;
      }
    };

    const bottom = coveredBottom();
    const io = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          const i = els.indexOf(entry.target as HTMLElement);
          if (i < 0) continue;
          inside[i] = entry.intersectionRatio >= 0.99;
          refresh(i);
        }
      },
      { threshold: [0, 0.5, 0.99, 1], rootMargin: bottom > 0 ? `0px 0px -${bottom}px 0px` : "0px" },
    );
    els.forEach((e) => io.observe(e as HTMLElement));
    const onVisibility = () => els.forEach((_, i) => refresh(i));
    document.addEventListener("visibilitychange", onVisibility);
    return () => {
      document.removeEventListener("visibilitychange", onVisibility);
      io.disconnect();
      timers.forEach((t) => t !== null && clearTimeout(t));
    };
  }, [enabled, p0, p1, p2]);
}
