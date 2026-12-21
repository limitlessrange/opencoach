"use client";

import { useEffect, useId, useRef, useState } from "react";
import { ApiError, NO_MOMENT, dismissMoment, labelMoment } from "@/lib/api";
import type { Journal, JournalItem, Moment } from "@/lib/api";
import { itemInfo, itemName } from "@/lib/journal";
import { momentDetail, momentQuestion, momentTitleParts } from "@/lib/journalText";
import { useT } from "@/components/i18n/LangProvider";
import { plainError } from "@/lib/errors";
import "./journal.css";
import "@/components/home/home.css";
import "@/components/home/page-state.css";

interface Props {
  moments: Moment[];
  /** A write returned the full Journal (take it at once, re-read quietly), or null: the moment was already handled, just re-read. */
  onJournal: (journal: Journal | null) => Promise<boolean>;
  /** Today's date (ISO): a moment of an earlier day is worded "Yesterday: ...". */
  today?: string;
}

/**
 * The journal part of the check-in (ADR 0010 section 8): ONE open moment as a one-tap question in a ruled list (newest first;
 * the next one takes its place once it is answered), and the status line of the answer. With no open moment and nothing to say
 * it renders nothing. The journal row into the sheet is the check-in card's own (CheckInPanel, evening).
 */
export function JournalPrompts({ moments, onJournal, today }: Props) {
  const { journal: tj } = useT();
  const p = tj.prompts;
  const uid = useId();
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState("");
  const [problem, setProblem] = useState("");
  const [openId, setOpenId] = useState<string | null>(null);
  const statusRef = useRef<HTMLParagraphElement>(null);
  const rows = useRef<Record<string, HTMLButtonElement | null>>({});
  const focusIn = useRef(false);

  useEffect(() => {
    if (!focusIn.current) return;
    focusIn.current = false;
    document.getElementById(`${uid}-opts`)?.querySelector<HTMLElement>("button")?.focus();
  });

  function toggle(id: string) {
    if (openId === id) {
      setOpenId(null);
      rows.current[id]?.focus();
    } else {
      setOpenId(id);
      focusIn.current = true;
    }
  }

  async function act(run: () => Promise<Journal>, done: string) {
    if (busy) return;
    setBusy(true);
    setProblem("");
    try {
      const journal = await run();
      setStatus(done);
      setOpenId(null);
      setBusy(false);
      void onJournal(journal);
      // The answered question leaves the page: keyboard focus goes to the status line, not to the top of the page.
      requestAnimationFrame(() => statusRef.current?.focus());
    } catch (e) {
      if (e instanceof ApiError && e.status === 404 && e.code === NO_MOMENT) {
        // Already handled elsewhere (another tab, another device): drop it quietly and read again.
        setStatus("");
        setOpenId(null);
        setBusy(false);
        void onJournal(null);
        requestAnimationFrame(() => statusRef.current?.focus());
        return;
      }
      setBusy(false);
      setProblem(p.notSaved(plainError(e, p.couldNotSave)));
    }
  }

  const label = (m: Moment, item: JournalItem) => act(() => labelMoment(m.id, item), p.logged(itemName(item), itemInfo(item).bodyParts));
  const dismiss = (m: Moment, reason: "NAP" | "OTHER") => act(() => dismissMoment(m.id, reason), reason === "NAP" ? p.nappedNoted : p.otherNoted);

  const shown = moments.slice(0, 1);
  if (moments.length === 0 && !status && !problem) return null;

  return (
    <div className="jr-prompts">
      {shown.length > 0 && (
        <ul className="ui-spots jr-moments">
          {shown.map((m) => {
            const isOpen = openId === m.id;
            return (
              <li key={m.id} onKeyDown={(e) => e.key === "Escape" && isOpen && toggle(m.id)}>
                <button
                  type="button"
                  className="ui-spot"
                  aria-expanded={isOpen}
                  aria-controls={isOpen ? `${uid}-opts` : undefined}
                  ref={(el) => {
                    rows.current[m.id] = el;
                  }}
                  onClick={() => toggle(m.id)}
                >
                  <span className="ui-spot-name">
                    <span>
                      {momentTitleParts(m, today)[0]} <span className="jr-nowrap">{momentTitleParts(m, today)[1]}</span>
                    </span>
                    <span className="ui-sub">{momentDetail(m)}</span>
                  </span>
                  <span className="ui-spot-val">{p.whatWasIt}</span>
                </button>
                {isOpen && (
                  <div className="ui-why jr-moment" id={`${uid}-opts`} role="group" aria-label={momentQuestion(m, today)}>
                    <div className="jr-answers ui-chips">
                      {m.labelOptions.map((item) => (
                        <button key={item} type="button" className="ui-chip" aria-disabled={busy || undefined} onClick={() => void label(m, item)}>
                          {itemName(item)}
                        </button>
                      ))}
                      {m.kind === "RELAXED" && (
                        <button type="button" className="ui-chip ui-chip-dash" aria-disabled={busy || undefined} onClick={() => void dismiss(m, "NAP")}>
                          {p.nap}
                        </button>
                      )}
                      <button type="button" className="ui-chip ui-chip-dash" aria-disabled={busy || undefined} onClick={() => void dismiss(m, "OTHER")}>
                        {p.other}
                      </button>
                    </div>
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
      <p ref={statusRef} tabIndex={-1} role="status" className="ui-sub jr-status">
        {status}
      </p>
      {problem && (
        <p className="hm-problem" role="alert">
          {problem}
        </p>
      )}
    </div>
  );
}
