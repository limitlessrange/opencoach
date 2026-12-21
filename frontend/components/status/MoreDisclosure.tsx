"use client";

import { useId, useState, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { MORE_KEY, readStored, writeStored } from "@/lib/todayGoal";

export type More = { open: boolean; toggle: () => void; id: string };

/**
 * ADR 0024 4.5 (D78 section 2) + V5-2 §13.1: "Training, herstel en slaap", the one disclosure on Vandaag. Closed by default
 * for everyone; the choice is remembered on this device (localStorage, never on the server). The row is the LAST row of the
 * doors card ([MoreRow]); the content ([MoreBody]) opens below the doors card, never inside it. Collapsed content is not
 * rendered.
 */
export function useMore(): More {
  const id = useId();
  const [open, setOpen] = useState(() => readStored(MORE_KEY) === "1");
  const toggle = () => {
    const next = !open;
    setOpen(next);
    writeStored(MORE_KEY, next ? "1" : "0");
  };
  return { open, toggle, id };
}

/** A button with aria-expanded over a region; one row of the doors card (the door-row look, its chevron turned). */
export function MoreRow({ more }: { more: More }) {
  const { status: t } = useT();
  return (
    <button type="button" className="v4-door v4-more-btn" aria-expanded={more.open} aria-controls={more.open ? more.id : undefined} onClick={more.toggle}>
      <span>
        <b>{t.todayGoal.more}</b>
        <small>{t.todayGoal.moreSub}</small>
      </span>
      <Chevron />
    </button>
  );
}

export function MoreBody({ more, children }: { more: More; children: ReactNode }) {
  if (!more.open) return null;
  return (
    <div id={more.id} className="v4-more-body">
      {children}
    </div>
  );
}
