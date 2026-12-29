"use client";

import { useId, useLayoutEffect, useRef, useState } from "react";
import { dismissAdvice, getStrength, markAdviceDone, undoAdvice,type Strength, type StrengthAdvice, type StrengthDecidedAdvice } from "@/lib/api";
import { nb } from "@/lib/food";
import { shortDate } from "@/lib/status";
import { adviceChange, adviceHead, adviceReason, exerciseInSentence, exerciseLabel } from "@/lib/strength";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";

type Action = "done" | "dismiss";
/** `hidden`: the tap was taken (row gone at once); `failed`: the write did not land, the row is back with its retry. */
type Mark = { kind: "hidden"; action: Action } | { kind: "failed"; action: Action };

/** The three lines of a suggestion, open or decided. `headRef`: the first line takes the focus of a suggestion that is put back. */
function AdviceLines({ a, headRef }: { a: StrengthAdvice; headRef?: (el: HTMLSpanElement | null) => void }) {
  const { strength: t } = useT();
  return (
    <>
      <span ref={headRef} tabIndex={headRef ? -1 : undefined} className="kr-advice-head">
        {adviceHead(t, a)}
      </span>
      <b className="kr-advice-change">{adviceChange(t, a)}</b>
      <span className="kr-advice-why">{nb(`${adviceReason(t, a)} · ${shortDate(a.sessionDate).replaceAll(" ", String.fromCharCode(0xa0))}`)}</span>
    </>
  );
}

/**
 * ADR 0015 section 6: advice rows with Gedaan (outline) and Negeren (text). Three lines, as in the app: what to do
 * (ink2, names the Garmin workout), the change itself (the read), and why (sets × reps reached, date). A tap IS the save (D2/D3): the row goes at
 * once and the PUT follows; a failure brings the row back with "Niet opgeslagen · Opnieuw" (no toast). Under them (amendment
 * 2026-12-26) a closed disclosure with the decided suggestions, each with "Terugzetten" (DELETE; the row moves when the answer is
 * there, and takes the focus in the open list). `onSaved` gets the GET /api/strength body of each successful write, newest request only.
 */
export function AdviceList({ advice, decided = [], onSaved }: { advice: StrengthAdvice[]; decided?: StrengthDecidedAdvice[]; onSaved?: (s: Strength) => void }) {
  const { strength: t } = useT();
  const [marks, setMarks] = useState<Record<string, Mark>>({});
  const [spoken, setSpoken] = useState("");
  const [open, setOpen] = useState(false);
  const [notPutBack, setNotPutBack] = useState<Record<string, boolean>>({});
  const started = useRef(0);
  const applied = useRef(0);
  const sending = useRef(new Set<string>()); // the put backs under way: a second tap does nothing
  const takeFocus = useRef<string | null>(null);
  const heads = useRef(new Map<string, HTMLSpanElement>());
  const toggle = useRef<HTMLButtonElement>(null);
  const none = useRef<HTMLParagraphElement>(null);
  const listId = useId();

  // in the commit that shows the suggestion in the open list: its button is gone, so the focus would be nowhere
  useLayoutEffect(() => {
    const id = takeFocus.current;
    if (id === null) return;
    takeFocus.current = null;
    (heads.current.get(id) ?? toggle.current ?? none.current ?? heads.current.values().next().value)?.focus();
  });

  /** An answer that lands after that of a later tap is old in one of the two lists: then the server is asked how it stands now. */
  function apply(seq: number, body: Strength) {
    if (seq <= applied.current) return void readAgain();
    applied.current = seq;
    onSaved?.(body);
  }

  async function readAgain() {
    const seq = ++started.current;
    const body = await getStrength().catch(() => null); // both writes landed; the page shows the newest of their answers until it is opened again
    if (body === null || seq <= applied.current) return;
    applied.current = seq;
    onSaved?.(body);
  }

  async function decide(id: string, action: Action) {
    const seq = ++started.current;
    setSpoken("");
    setMarks((m) => ({ ...m, [id]: { kind: "hidden", action } }));
    try {
      apply(seq, await (action === "done" ? markAdviceDone(id) : dismissAdvice(id)));
    } catch {
      setMarks((m) => ({ ...m, [id]: { kind: "failed", action } }));
      setSpoken(t.advice.notSavedSpoken);
    }
  }

  async function putBack(id: string) {
    if (sending.current.has(id)) return;
    sending.current.add(id);
    const seq = ++started.current;
    setSpoken("");
    setNotPutBack((f) => ({ ...f, [id]: false }));
    try {
      const body = await undoAdvice(id);
      takeFocus.current = id;
      setMarks((m) => {
        const rest = { ...m };
        delete rest[id];
        return rest;
      });
      if (!body.decided?.length) setOpen(false);
      apply(seq, body);
    } catch {
      setNotPutBack((f) => ({ ...f, [id]: true }));
      setSpoken(t.advice.notSavedSpoken);
    } finally {
      sending.current.delete(id);
    }
  }

  const shown = advice.filter((a) => marks[a.id]?.kind !== "hidden");
  return (
    <>
      <p className="ui-sr" role="status">
        {spoken}
      </p>
      {shown.length === 0 ? (
        <p ref={none} tabIndex={-1} className="ui-sub kr-none">
          {t.advice.none}
        </p>
      ) : (
        <ul className="kr-advice">
          {shown.map((a) => {
            const mark = marks[a.id];
            const label = exerciseInSentence(exerciseLabel(t, a.category, a.exerciseName));
            return (
              <li key={a.id}>
                <div className="kr-advice-text">
                  <AdviceLines
                    a={a}
                    headRef={(el) => {
                      if (el) heads.current.set(a.id, el);
                      else heads.current.delete(a.id);
                    }}
                  />
                  <p className="v4-saved kr-saved" aria-live="polite">
                    {mark?.kind === "failed" && (
                      <>
                        {t.advice.notSaved} ·{" "}
                        <button type="button" className="v4-textbtn" onClick={() => void decide(a.id, mark.action)}>
                          {t.advice.retry}
                        </button>
                      </>
                    )}
                  </p>
                </div>
                <div className="kr-advice-actions">
                  <button
                    type="button"
                    className="kr-done"
                    aria-label={a.kind === "UPDATE_WORKOUT" ? t.advice.updatedFor(a.workoutName ?? label) : t.advice.doneFor(label)}
                    onClick={() => void decide(a.id, "done")}
                  >
                    {a.kind === "UPDATE_WORKOUT" ? t.advice.updated : t.advice.done}
                  </button>
                  <button type="button" className="kr-dismiss" aria-label={t.advice.dismissFor(label)} onClick={() => void decide(a.id, "dismiss")}>
                    {t.advice.dismiss}
                  </button>
                </div>
              </li>
            );
          })}
        </ul>
      )}
      {decided.length > 0 && (
        <div className="kr-decided">
          <button ref={toggle} type="button" className="kr-decided-toggle" aria-expanded={open} aria-controls={open ? listId : undefined} onClick={() => setOpen((o) => !o)}>
            <span>{t.decided.toggle(decided.length)}</span>
            <Chevron />
          </button>
          {open && (
            <ul id={listId} className="kr-advice kr-decided-list">
              {decided.map(({ advice: a, decision }) => (
                <li key={a.id}>
                  <div className="kr-advice-text">
                    <AdviceLines a={a} />
                    <span className="kr-advice-why">{decision === "DISMISSED" ? t.decided.DISMISSED : a.kind === "UPDATE_WORKOUT" ? t.decided.UPDATED : t.decided.DONE}</span>
                    <p className="v4-saved kr-saved" aria-live="polite">
                      {notPutBack[a.id] && (
                        <>
                          {t.advice.notSaved} ·{" "}
                          <button type="button" className="v4-textbtn" onClick={() => void putBack(a.id)}>
                            {t.advice.retry}
                          </button>
                        </>
                      )}
                    </p>
                  </div>
                  <button
                    type="button"
                    className="v4-textbtn kr-putback"
                    aria-label={t.decided.putBackFor(exerciseInSentence(exerciseLabel(t, a.category, a.exerciseName)))}
                    onClick={() => void putBack(a.id)}
                  >
                    {t.decided.putBack}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </>
  );
}
