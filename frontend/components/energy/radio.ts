import type { KeyboardEvent } from "react";

/** The arrow keys of a radio group (`role="radiogroup"` with `role="radio"` buttons): they move focus, Space or Enter select (the button's own click). */
export function onRadioKeys(e: KeyboardEvent<HTMLElement>): void {
  if (e.key !== "ArrowDown" && e.key !== "ArrowRight" && e.key !== "ArrowUp" && e.key !== "ArrowLeft") return;
  const items = Array.from(e.currentTarget.querySelectorAll<HTMLElement>('[role="radio"]'));
  const at = items.indexOf(document.activeElement as HTMLElement);
  if (at < 0) return;
  e.preventDefault();
  const step = e.key === "ArrowDown" || e.key === "ArrowRight" ? 1 : -1;
  items[(at + step + items.length) % items.length].focus();
}
