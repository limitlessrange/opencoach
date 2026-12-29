"use client";

import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import { createPortal } from "react-dom";
import { useT } from "@/components/i18n/LangProvider";
import { ApiError, BATTERY_INVALID, type Batteries, type BatteriesWrite } from "@/lib/api";
import { tallyOf } from "@/lib/batteries";
import type { Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import { EnergyIcon } from "./EnergyIcons";
import { onRadioKeys } from "./radio";
import "./energy.css";
import "./day.css";
import "./batteries.css";

/** The saved tally: one square per screen in groups of three (3 · 3 · 3 · 1); filled = stored, the bar under a square = the screen you are on. Decoration: the words beside it say the same. */
export function Tally({ stored, here = 0 }: { stored: boolean[]; here?: number }) {
  const groups: number[][] = [];
  for (let i = 0; i < stored.length; i += 3) groups.push(stored.slice(i, i + 3).map((_, k) => i + k));
  return (
    <div className="bt-tally" data-here={here ? "" : undefined} aria-hidden="true">
      {groups.map((g) => (
        <span key={g[0]}>
          {g.map((i) => (
            <i key={i} data-on={stored[i] ? "" : undefined} data-here={here === i + 1 ? "" : undefined} />
          ))}
        </span>
      ))}
    </div>
  );
}

/**
 * The check, one screen at a time (ADR 0035 section 2; design batteries.md section 2): the date's statements (as many as the server sends), then the over-limit question.
 * One tap saves that statement only and moves on (instantly); one request at a time (the answers, "Vorige" and "Sla over" /
 * "Volgende" are `aria-disabled` meanwhile, never `disabled`, so focus stays; "Sluiten" stays active and does not cancel the PUT: the
 * day takes the 200 body whether or not this dialog is still open). The already stored answer moves on without a request and still
 * says "Opgeslagen." (B5). A failed save keeps the screen, says "Niet opgeslagen." and offers "Opnieuw". A 400 BATTERY_INVALID on
 * `date` (midnight passed) closes the flow through `onDateError`; a 409 ENERGY_CONSENT_REQUIRED is a failed write like any other: the
 * day's one re-read answers CONSENT_MISSING and the whole screen, this dialog included, gives way to the terms. While open, everything behind it is `inert` (B4).
 */
export function BatteryFlow({
  batteries,
  yesterday,
  start,
  onSave,
  onClose,
  onDateError,
}: {
  batteries: Batteries;
  yesterday: boolean;
  /** 0-based screen to open on. */
  start: number;
  onSave: (patch: BatteriesWrite) => Promise<void>;
  onClose: () => void;
  onDateError: () => void;
}) {
  const t = useT();
  const w = t.batteries.words as Words;
  const e = t.energy.words as Words;
  const id = useId();
  const sid = `${id}-s`;
  const pid = `${id}-p`;
  const hid = `${id}-h`;
  const last = batteries.items.length; // the over-limit screen
  const total = last + 1;
  const [step, setStep] = useState(Math.min(Math.max(start, 0), last));
  const [busy, setBusy] = useState<number | null>(null);
  const [failed, setFailed] = useState<number | null>(null);
  const [saved, setSaved] = useState(false);
  const live = useRef(true);
  const scrim = useRef<HTMLDivElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const progress = useRef<HTMLParagraphElement>(null);

  useEffect(() => {
    live.current = true;
    return () => {
      live.current = false;
    };
  }, []);
  // B4: the page behind is inert (not aria-hidden on top of it), restored on close
  useEffect(() => {
    const mine = scrim.current;
    if (!mine) return;
    const set: Element[] = [];
    for (const el of Array.from(document.body.children)) {
      if (el === mine || el.hasAttribute("inert")) continue;
      el.setAttribute("inert", "");
      set.push(el);
    }
    return () => set.forEach((el) => el.removeAttribute("inert"));
  }, []);
  // every screen change (and the opening): focus on the progress line, which reads progress, part and statement
  useEffect(() => {
    progress.current?.focus({ preventScroll: true });
  }, [step]);

  const ten = step === last; // the over-limit screen, whichever number it has
  const item = ten ? null : batteries.items[step];
  const stored = ten ? (batteries.overLimit === null ? null : batteries.overLimit ? 0 : 1) : (item?.answer ?? null);
  const labels = ten ? [e["energy.check.yes"], e["energy.check.no"]] : [0, 1, 2, 3, 4].map((n) => w[`battery.answer.${n}`]);

  function go(cue: boolean) {
    if (ten) {
      onClose();
      return;
    }
    setStep(step + 1);
    setSaved(cue);
    setFailed(null);
  }

  function back() {
    setStep(step - 1);
    setSaved(false);
    setFailed(null);
  }

  async function choose(i: number) {
    if (busy !== null) return;
    if (stored === i) {
      go(true); // already stored: no request, still "Opgeslagen." (B5)
      return;
    }
    setBusy(i);
    setFailed(null);
    setSaved(false);
    try {
      await onSave(ten || !item ? { overLimit: i === 0 } : { answers: { [item.key]: i } });
      if (!live.current) return;
      setBusy(null);
      go(true);
    } catch (err) {
      if (!live.current) return;
      setBusy(null);
      if (err instanceof ApiError && err.code === BATTERY_INVALID && err.field === "date") onDateError();
      else setFailed(i);
    }
  }

  const idle = (run: () => void) => () => {
    if (busy === null) run();
  };

  function onKeyDown(ev: KeyboardEvent<HTMLDivElement>) {
    if (ev.key === "Escape") {
      ev.stopPropagation();
      onClose();
      return;
    }
    if (ev.key !== "Tab") return;
    const items = Array.from(panel.current?.querySelectorAll<HTMLElement>("button:not(:disabled), a[href], [tabindex]:not([tabindex='-1'])") ?? []);
    const first = items[0];
    const lastEl = items[items.length - 1];
    if (!first || !lastEl) return;
    if (ev.shiftKey && (document.activeElement === first || document.activeElement === progress.current)) {
      ev.preventDefault();
      lastEl.focus();
    } else if (!ev.shiftKey && document.activeElement === lastEl) {
      ev.preventDefault();
      first.focus();
    }
  }

  // an unknown key has no words: nothing is shown for it (never the raw key)
  const statement = item ? (w[yesterday ? `battery.item.${item.key}.yesterday` : `battery.item.${item.key}`] ?? "") : e[yesterday ? "energy.check.overLimitYesterday" : "energy.check.overLimit"];
  // a statement without words (an unknown key): no empty label, so no answers either; "Sla over" still moves on
  const known = statement !== "";
  const showSaved = saved && busy === null && failed === null;
  const verb = stored !== null ? "battery.step.next" : "battery.step.skip";
  const tabStop = stored ?? 0;

  return createPortal(
    <div ref={scrim} className="en-scrim">
      <div ref={panel} className="en-sheet bt-sheet" role="dialog" aria-modal="true" aria-label={w["battery.title"]} onKeyDown={onKeyDown}>
        <div className="en-sheet-in bt-in">
          <div className="bt-bar">
            {step > 0 && (
              <button type="button" className="en-textbtn bt-back" aria-disabled={busy !== null ? true : undefined} onClick={idle(back)}>
                <EnergyIcon name="chevL" />
                {w["battery.step.back"]}
              </button>
            )}
            <button type="button" className="en-textbtn bt-close" onClick={onClose}>
              {e["energy.close"]}
            </button>
          </div>
          <p ref={progress} className="bt-progress" tabIndex={-1} aria-describedby={ten ? sid : `${pid} ${sid}`}>
            {showSaved && (
              <span className="bt-saved">
                <EnergyIcon name="check" />
                {w["battery.step.saved"]}
              </span>
            )}
            <span className="bt-of">{fill(w["battery.step.progress"], { n: step + 1, total })}</span>
          </p>
          <Tally stored={tallyOf(batteries)} here={step + 1} />
          <div className={`bt-q${ten ? " bt-ten" : ""}`}>
            {ten ? (
              <h2 className="bt-statement" id={sid}>
                {statement}
              </h2>
            ) : (
              <>
                <h2 className="bt-part" id={pid}>
                  {item ? w[`battery.name.${item.battery}`] : ""}
                </h2>
                <p className="bt-statement" id={sid}>
                  {statement}
                </p>
              </>
            )}
          </div>
          {known && (!ten || failed !== null) && (
            <div className="bt-slot">
              {failed !== null ? (
                <p className="bt-fail" role="alert">
                  {e["energy.saveFailed"]}
                  <button type="button" className="en-textbtn" onClick={() => void choose(failed)}>
                    {e["energy.retry"]}
                  </button>
                </p>
              ) : (
                <p className="bt-hint" id={hid}>
                  {w[yesterday ? "battery.step.hintYesterday" : "battery.step.hint"]}
                </p>
              )}
            </div>
          )}
          {known && (
          <div className={`ed-opts bt-answers${ten ? " ed-two" : ""}`} role="radiogroup" aria-labelledby={sid} aria-describedby={ten || failed !== null ? undefined : hid} onKeyDown={onRadioKeys}>
            {labels.map((label, i) => (
              <button
                key={i}
                type="button"
                role="radio"
                className="ed-opt"
                aria-checked={stored === i}
                aria-disabled={busy !== null ? true : undefined}
                data-pending={busy === i ? "" : undefined}
                tabIndex={i === tabStop ? 0 : -1}
                onClick={() => void choose(i)}
              >
                {label}
                {stored === i && <EnergyIcon name="check" />}
              </button>
            ))}
          </div>
          )}
          <div className="bt-foot">
            <button type="button" className={`en-textbtn ${stored !== null ? "bt-next" : "bt-skip"}`} aria-disabled={busy !== null ? true : undefined} onClick={idle(() => go(false))}>
              {w[verb]}
              <EnergyIcon name="chevR" />
            </button>
          </div>
        </div>
      </div>
    </div>,
    document.body,
  );
}
