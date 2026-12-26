"use client";

import { Fragment, useLayoutEffect, useRef, useSyncExternalStore, type ReactNode } from "react";

/** The width where `ui.css` makes `.ui-cols` two columns. */
export const COLS_QUERY = "(min-width: 1100px)";

const query = () => (typeof window !== "undefined" && typeof window.matchMedia === "function" ? window.matchMedia(COLS_QUERY) : null);

/** What had the focus inside the columns when the width crossed 1100 px: the blocks remount, and the same control gets it back. */
let heldFocus: string | null = null;
const FOCUSABLE = "input, button, select, textarea, a[href], [tabindex]";
const signature = (el: Element) =>
  [el.tagName, el.getAttribute("name"), el.getAttribute("value"), el.getAttribute("type"), el.getAttribute("aria-label") ?? el.textContent?.trim().slice(0, 40)].join("|");

function subscribe(onChange: () => void): () => void {
  const q = query();
  if (!q) return () => {};
  const changed = () => {
    // Before React redraws: the old layout still holds the focus.
    const a = typeof document !== "undefined" ? document.activeElement : null;
    heldFocus = a && a.closest(".ui-cols") ? signature(a) : null;
    onChange();
  };
  q.addEventListener?.("change", changed);
  return () => q.removeEventListener?.("change", changed);
}
/** Two columns at 1100 px and wider; one column on the server, during hydration and without matchMedia. */
export function useTwoCols(): boolean {
  return useSyncExternalStore(subscribe, () => query()?.matches ?? false, () => false);
}

export interface Block {
  key: string;
  /** The block's place in the one-column (phone) order. */
  n: number;
  /** Its column from 1100 px: 0 = left, 1 = right. Within a column the blocks keep their `n` order. */
  col: 0 | 1;
  node: ReactNode;
}

/**
 * WCAG 2.4.3: the keyboard order is the drawn order. One column (below 1100 px) holds the blocks in `n` order, with no CSS `order`
 * to reorder them; two columns hold each column's blocks in `n` order. The DOM follows the layout, as Vandaag's does.
 */
export function OrderedCols({ blocks }: { blocks: Block[] }) {
  const two = useTwoCols();
  const root = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    // The columns changed: the control that had the focus is a new element now; give it back (the typed text is kept by the page).
    const held = heldFocus;
    heldFocus = null;
    if (held === null) return;
    const el = Array.from(root.current?.querySelectorAll<HTMLElement>(FOCUSABLE) ?? []).find((e) => signature(e) === held);
    el?.focus();
  }, [two]);
  const sorted = [...blocks].sort((a, b) => a.n - b.n); // stable: equal `n` keep their given order
  const items = (list: Block[]) => list.map((b) => <Fragment key={b.key}>{b.node}</Fragment>);
  if (!two) {
    return (
      <div className="ui-cols" data-cols="1" ref={root}>
        {items(sorted)}
      </div>
    );
  }
  return (
    <div className="ui-cols" data-cols="2" ref={root}>
      <div className="ui-col">{items(sorted.filter((b) => b.col === 0))}</div>
      <div className="ui-col">{items(sorted.filter((b) => b.col === 1))}</div>
    </div>
  );
}
