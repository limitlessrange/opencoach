import { scrollDelta } from "@/lib/allSpotsRow";

/** The page keeps this much between what just opened and the phone dock (v5 §13.5 "When it opens"). */
const SCROLL_MARGIN = 8;

/**
 * The room the phone dock takes at the bottom of the viewport (it floats over the page), 0 where there is none (wide: the bar is a sidebar).
 * Measured from the bar itself, never assumed.
 */
function dockClearance(): number {
  const nav = document.querySelector(".ui-nav")?.getBoundingClientRect();
  return nav && nav.top > window.innerHeight / 2 ? Math.max(0, window.innerHeight - nav.top) : 0;
}

/**
 * Something opened on Vandaag (the spots of the check-in, "Training, herstel en slaap"): the page moves up just enough that `top`..`bottom`
 * stands at least 8 above the dock, never so far that `top` leaves the page; at large text `top` comes to the top. Reduce motion: without
 * movement. Measured in the viewport the page scrolls in; the focus has not moved the page, so this is the only movement.
 */
export function scrollClearOfDock(top: Element, bottom: Element): void {
  if (typeof window.scrollBy !== "function") return;
  const a = top.getBoundingClientRect();
  const b = bottom.getBoundingClientRect();
  const large = document.documentElement.dataset.display === "large";
  const delta = scrollDelta(a.top, b.bottom, window.innerHeight, dockClearance(), SCROLL_MARGIN, large);
  if (delta === 0) return;
  const calm = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
  window.scrollBy({ top: delta, behavior: calm ? "auto" : "smooth" });
}
