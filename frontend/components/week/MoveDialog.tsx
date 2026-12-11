"use client";

import { useEffect, useRef, type KeyboardEvent, type RefObject } from "react";
import { createPortal } from "react-dom";
import "./week.css";

export interface MoveRow {
  date: string;
  /** "Vandaag", "Morgen" or "do 3 dec". */
  label: string;
  /** The date behind a relative word ("di 1 dec"); null when the label already is the date. */
  sub: string | null;
}

/**
 * ADR 0021 R44.7 / D85: "Naar welke dag?" as a dialog with one 56 px row per target day. A modal group: Esc and the scrim
 * close it, Tab stays inside it, focus starts on the first day and goes back to the opener (or the row's own button when
 * the opener is gone) when it closes. A refusal is a line under the list; the list stays so another day can be tried.
 */
export function MoveDialog({
  title,
  rows,
  error,
  busy,
  cancelLabel,
  onPick,
  onClose,
  openerRef,
  afterClose,
}: {
  title: string;
  rows: MoveRow[];
  error: string | null;
  busy: boolean;
  cancelLabel: string;
  onPick: (date: string) => void;
  onClose: () => void;
  openerRef: RefObject<HTMLElement | null>;
  /** Where focus goes when the opener is gone (after a 200): the row's new card, else its own button. Read after the row re-rendered. */
  afterClose: () => HTMLElement | null;
}) {
  const panel = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const opener = openerRef.current;
    panel.current?.querySelector<HTMLElement>("[data-move-day]")?.focus();
    const overflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.body.style.overflow = overflow;
      // after the row re-rendered: the opener when it is still there (Esc, cancel), else (after a 200 the move action is gone) the new card or the row's own button
      const target = opener?.isConnected ? opener : afterClose();
      target?.focus();
    };
    // afterClose is read when the dialog closes, not when it opens
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [openerRef]);

  function onKeyDown(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key === "Escape") {
      e.stopPropagation();
      onClose();
      return;
    }
    if (e.key !== "Tab") return;
    const items = Array.from(panel.current?.querySelectorAll<HTMLElement>("button:not(:disabled)") ?? []);
    if (items.length === 0) return;
    const first = items[0];
    const last = items[items.length - 1];
    const active = document.activeElement;
    // focus on the panel itself (a click on its padding) counts as "before the first control"
    if (e.shiftKey && (active === first || active === panel.current)) {
      e.preventDefault();
      last.focus();
    } else if (!e.shiftKey && active === last) {
      e.preventDefault();
      first.focus();
    }
  }

  return createPortal(
    <div className="wk-scrim" onClick={onClose} role="presentation">
      <div ref={panel} className="wk-sheet" role="dialog" aria-modal="true" aria-labelledby="wk-move-h" tabIndex={-1} onKeyDown={onKeyDown} onClick={(e) => e.stopPropagation()}>
        <h2 id="wk-move-h" className="wk-sheet-title">
          {title}
        </h2>
        <ul className="wk-sheet-days">
          {rows.map((r) => (
            <li key={r.date}>
              <button type="button" data-move-day={r.date} className="wk-sheet-day" aria-disabled={busy || undefined} onClick={() => !busy && onPick(r.date)}>
                <b>{r.label}</b>
                {r.sub && <span>{r.sub}</span>}
              </button>
            </li>
          ))}
        </ul>
        {error && (
          <p className="wk-fail" role="alert">
            {error}
          </p>
        )}
        <button type="button" className="wk-textbtn wk-sheet-cancel" onClick={onClose}>
          {cancelLabel}
        </button>
      </div>
    </div>,
    document.body,
  );
}
