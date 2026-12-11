"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { Segmented } from "@/components/ui/Segmented";
import { useN } from "@/components/notify/useN";
import { useW } from "@/components/week/useW";
import { SpotRows } from "@/components/status/Answers";
import { ApiError, deleteFeel, FEEL_CLOSED, FEEL_NOTE_MAX, getStatus, putFeel, type Feel, type FeelValue, type Spot } from "@/lib/api";
import { addDays, localToday } from "@/lib/dates";
import { dueSpots } from "@/lib/dueSpots";
import { feelWindowOpen } from "@/lib/notify";
import "@/components/status/status.css";
import "./feel.css";

const CHOICES: FeelValue[] = ["GOOD", "HARD"];

/**
 * N6 (D82): the spots due for a follow-up, read from GET /api/status on mount and on window focus, only for a workout of
 * today or yesterday. A failed read shows no rows (§3.1 rule 6), never a stale one: the feel is the page's task, no error here.
 */
function useDueSpots(localDate: string): Spot[] {
  const [spots, setSpots] = useState<Spot[]>([]);
  useEffect(() => {
    const today = localToday();
    if (localDate !== today && localDate !== addDays(today, -1)) return; // a cheap pre-check; dueSpots decides on the status date
    let live = true;
    const read = () =>
      getStatus().then(
        (s) => live && setSpots(dueSpots(s, localDate)),
        () => live && setSpots([]),
      );
    void read();
    window.addEventListener("focus", read);
    return () => {
      live = false;
      window.removeEventListener("focus", read);
    };
  }, [localDate]);
  return spots;
}

/** Vandaag's own spot rows without "Er doet iets pijn" (D81 keeps one new-spot entry); nothing at all when none is due. */
function DueSpotRows({ spots }: { spots: Spot[] }) {
  if (spots.length === 0) return null;
  return (
    <div className="fl-spots">
      <SpotRows spots={spots} withNew={false} />
    </div>
  );
}

/**
 * D79 section 3, "Hoe ging het?": A (ask: two equal capsules, one tap saves), B (saved: one row), C (change: segmented,
 * note, Annuleren / Opslaan, Verwijderen). The buttons show while today <= the workout's local date + 7 and nothing is
 * stored; a stored feel always shows, editable in the window and read-only after; nothing stored after the window: no block.
 * `focus` (the `?feel=1` link) puts focus on the heading when the page opens; `onSaved` lets the page drop that parameter.
 */
export function FeelBlock({ activityId, localDate, initial, focus, onSaved }: { activityId: number | string; localDate: string; initial: Feel | null; focus: boolean; onSaved?: () => void }) {
  const { n } = useN();
  const { w, t } = useW();
  const [feel, setFeel] = useState<Feel | null>(initial);
  const [editing, setEditing] = useState(false);
  const [choice, setChoice] = useState<FeelValue>(initial?.feel ?? "GOOD");
  const [note, setNote] = useState(initial?.note ?? "");
  const [busy, setBusy] = useState<FeelValue | "save" | "delete" | null>(null);
  const [failed, setFailed] = useState(false);
  const [announce, setAnnounce] = useState("");
  const [confirming, setConfirming] = useState(false);
  const [today] = useState(() => localToday());
  const [pulse, setPulse] = useState(0);
  const heading = useRef<HTMLHeadingElement>(null);
  const row = useRef<HTMLDivElement>(null);
  const noteField = useRef<HTMLTextAreaElement>(null);
  // ADR 0031 A3.6: a 409 FEEL_CLOSED means the window shut (the backend's zone decides): read-only, never a retry
  const [closed, setClosed] = useState(false);
  const open = !closed && feelWindowOpen(localDate, today);
  const shut = (e: unknown) => {
    if (!(e instanceof ApiError) || e.code !== FEEL_CLOSED) return false;
    setClosed(true);
    setEditing(false);
    setConfirming(false);
    return true;
  };

  useEffect(() => {
    if (focus) (heading.current ?? row.current)?.focus();
    // only when the page opens with ?feel=1
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  useEffect(() => {
    if (pulse > 0) (row.current ?? heading.current)?.focus();
  }, [pulse]);

  const due = useDueSpots(localDate);
  if (feel === null && !open) return null;

  /** `text` undefined = the ask buttons (no note key: a stored note stays); the form passes null to clear (A3.4). */
  async function store(value: FeelValue, text: string | null | undefined, mode: FeelValue | "save") {
    setBusy(mode);
    setFailed(false);
    try {
      const saved = await putFeel(activityId, value, text);
      setFeel(saved);
      setChoice(saved.feel);
      setNote(saved.note ?? "");
      setEditing(false);
      setAnnounce(n("feel.saved", { feel: n(`feel.${saved.feel}`) }));
      setPulse((p) => p + 1);
      onSaved?.();
    } catch (e) {
      if (!shut(e)) setFailed(true);
    } finally {
      setBusy(null);
    }
  }

  async function remove() {
    setBusy("delete");
    setFailed(false);
    try {
      await deleteFeel(activityId);
      setFeel(null);
      setEditing(false);
      setConfirming(false);
      setNote("");
      setAnnounce("");
      setPulse((p) => p + 1);
    } catch (e) {
      if (!shut(e)) setFailed(true);
    } finally {
      setBusy(null);
    }
  }

  function edit(addNote: boolean) {
    setChoice(feel?.feel ?? "GOOD");
    setNote(feel?.note ?? "");
    setFailed(false);
    setConfirming(false);
    setEditing(true);
    if (addNote) setTimeout(() => noteField.current?.focus(), 0);
  }

  const live = (
    <p role="status" aria-live="polite" className="ui-sr">
      {announce}
    </p>
  );
  const error = failed && (
    <p role="alert" className="fl-err">
      {w("action.notSaved")}
    </p>
  );

  // A: ask
  if (feel === null) {
    return (
      <section className="ui-sec fl-block" data-state="ask" aria-labelledby="fl-h">
        <div className="ui-panel fl-panel">
          <h2 id="fl-h" ref={heading} tabIndex={-1} className="fl-h">
            {n("feel.title")}
          </h2>
          <div className="fl-asks">
            {CHOICES.map((c) => (
              <button key={c} type="button" className="ui-btn2" disabled={busy !== null} aria-busy={busy === c} onClick={() => void store(c, undefined, c)}>
                {n(`feel.${c}`)}
              </button>
            ))}
          </div>
          {error}
        </div>
        {live}
        <DueSpotRows spots={due} />
      </section>
    );
  }

  // C: change
  if (editing && open) {
    const submit = (e: FormEvent) => {
      e.preventDefault();
      void store(choice, note.trim() === "" ? null : note, "save");
    };
    return (
      <section className="ui-sec fl-block" data-state="edit" aria-labelledby="fl-h">
        <form className="ui-panel fl-panel" onSubmit={submit}>
          <h2 id="fl-h" ref={heading} tabIndex={-1} className="fl-h">
            {n("feel.title")}
          </h2>
          <Segmented legend={n("feel.title")} hideLegend name="fl-choice" value={choice} onChange={(v) => setChoice(v as FeelValue)} options={CHOICES.map((c) => ({ value: c, label: n(`feel.${c}`) }))} />
          <div className="cs-field">
            <label htmlFor="fl-note">{n("feel.note")}</label>
            <textarea id="fl-note" ref={noteField} rows={3} maxLength={FEEL_NOTE_MAX} value={note} aria-describedby="fl-count" onChange={(e) => setNote(e.target.value)} />
            <p id="fl-count" className="fl-count">
              {n("feel.count", { n: note.length })}
            </p>
          </div>
          <div className="fl-actions">
            <button type="button" className="ui-btn2" onClick={() => { setEditing(false); setFailed(false); }}>
              {t.home.map.cancel}
            </button>
            <button type="submit" className="wk-primary" disabled={busy !== null} aria-busy={busy === "save"}>
              {t.home.map.save}
            </button>
          </div>
          {error}
          <div className="fl-hairline">
            {confirming ? (
              <div className="fl-confirm" role="group" aria-label={n("feel.deleteConfirm")}>
                <p>{n("feel.deleteConfirm")}</p>
                <div className="fl-actions">
                  <button type="button" className="ui-btn2" onClick={() => setConfirming(false)}>
                    {t.home.map.cancel}
                  </button>
                  <button type="button" className="ui-btn2" disabled={busy !== null} aria-busy={busy === "delete"} onClick={() => void remove()}>
                    {n("feel.delete")}
                  </button>
                </div>
              </div>
            ) : (
              <button
                type="button"
                className="wk-textbtn fl-delete"
                disabled={busy !== null}
                aria-busy={busy === "delete"}
                onClick={() => (feel.note ? setConfirming(true) : void remove())}
              >
                {n("feel.delete")}
              </button>
            )}
          </div>
        </form>
        {live}
      </section>
    );
  }

  // B: saved
  const body = (
    <>
      <span className="fl-rowtext">
        <span className="fl-rowhead">{n("feel.title")}</span>
        {feel.note && <span className="fl-note">{feel.note}</span>}
      </span>
      <span className="fl-val">
        {n(`feel.${feel.feel}`)}
        {open && <Chevron />}
      </span>
    </>
  );
  return (
    <section className="ui-sec fl-block" data-state={open ? "saved" : "readonly"} aria-label={n("feel.title")}>
      <div className="ui-panel fl-panel fl-saved" ref={row} tabIndex={-1}>
        {open ? (
          <button type="button" className="fl-row" onClick={() => edit(false)}>
            {body}
          </button>
        ) : (
          <div className="fl-row">{body}</div>
        )}
        {open && !feel.note && (
          <button type="button" className="wk-textbtn fl-addnote" onClick={() => edit(true)}>
            {n("feel.noteAdd")}
            <Chevron />
          </button>
        )}
      </div>
      {live}
      <DueSpotRows spots={due} />
    </section>
  );
}
