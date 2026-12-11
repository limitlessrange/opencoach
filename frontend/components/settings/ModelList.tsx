"use client";

import { useEffect, useState } from "react";
import { useW } from "@/components/week/useW";

/**
 * The searchable list of the provider's models (ADR 0021 R34): a search field (combobox) over a listbox, keyboard
 * navigable (arrows, Enter, Escape), the current value marked, the last row "Ander model…" switches to free text.
 */
export function ModelList({
  models,
  current,
  onPick,
  onOther,
  onClose,
  noneLabel,
  label,
}: {
  models: string[];
  current: string;
  /** R39.5: a first row that picks "" (no backup model). */
  noneLabel?: string;
  /** The listbox's accessible name (default: the Model row). */
  label?: string;
  onPick: (model: string) => void;
  /** Gets the search text (trimmed, "" if none): D66 prefills the free-text box with it. */
  onOther: (searched: string) => void;
  onClose: () => void;
}) {
  const { w } = useW();
  const [query, setQuery] = useState("");
  // D66: the active option starts on the current value, not on row 0
  const offset = noneLabel === undefined ? 0 : 1;
  const [active, setActive] = useState(current === "" ? 0 : Math.max(0, models.indexOf(current) + offset));
  const q = query.trim().toLowerCase();
  const shown = models.filter((m) => m.toLowerCase().includes(q));
  const rows = [
    ...(noneLabel !== undefined && q === "" ? [{ id: "", label: noneLabel, other: false }] : []),
    ...shown.map((m) => ({ id: m, label: m, other: false })),
    { id: "\u0000other", label: w("model.other"), other: true },
  ];
  const at = Math.min(active, rows.length - 1);

  const choose = (i: number) => (rows[i]?.other ? onOther(query.trim()) : onPick(rows[i]?.id ?? ""));

  // keep the active row in view inside the scrolling box (on open: the current value)
  useEffect(() => {
    document.getElementById(`cm-opt-${at}`)?.scrollIntoView?.({ block: "nearest" });
  }, [at]);

  return (
    <div className="cm-list">
      <input
        className="cm-search"
        type="search"
        role="combobox"
        aria-label={w("model.search")}
        aria-expanded={true}
        aria-controls="cm-options"
        aria-activedescendant={`cm-opt-${at}`}
        placeholder={w("model.search")}
        spellCheck={false}
        autoComplete="off"
        autoFocus
        value={query}
        onChange={(e) => {
          setQuery(e.target.value);
          setActive(0);
        }}
        onKeyDown={(e) => {
          if (e.key === "ArrowDown") {
            e.preventDefault();
            setActive(Math.min(at + 1, rows.length - 1));
          } else if (e.key === "ArrowUp") {
            e.preventDefault();
            setActive(Math.max(at - 1, 0));
          } else if (e.key === "Enter") {
            e.preventDefault(); // never submit the form from here
            choose(at);
          } else if (e.key === "Escape") {
            e.preventDefault();
            onClose();
          }
        }}
      />
      <ul id="cm-options" role="listbox" aria-label={label ?? w("model.model")} className="cm-options">
        {rows.map((r, i) => (
          <li
            key={r.other ? "\u0000other" : r.id}
            id={`cm-opt-${i}`}
            role="option"
            aria-selected={!r.other && r.id === current}
            data-active={i === at ? "" : undefined}
            className={r.other ? "cm-opt cm-other" : "cm-opt"}
            onMouseDown={(e) => e.preventDefault()}
            onClick={() => choose(i)}
          >
            <span>{r.label}</span>
            {!r.other && r.id === current && <span aria-hidden="true">■</span>}
          </li>
        ))}
      </ul>
    </div>
  );
}
