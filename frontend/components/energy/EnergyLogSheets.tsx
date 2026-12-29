"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import {
  ApiError,
  CATEGORY_EXISTS,
  CATEGORY_INVALID,
  CATEGORY_LIMIT,
  ENERGY_CATEGORIES,
  ENERGY_ICONS,
  MOMENT_INVALID,
  type EnergyCategories,
  type EnergyCategory,
  type EnergyIcon as IconName,
  type EnergyMoment,
  type EnergyMomentEffect,
  type EnergyOwnCategory,
  type EnergyQuestion,
} from "@/lib/api";
import { composeAt, DURATIONS, durationText, hhmm, questionSentence, questionWhen, type Words } from "@/lib/energy";
import { fill } from "@/lib/planWords";
import { EnergyIcon } from "./EnergyIcons";
import { Sheet } from "./EnergySheet";
import { EffectSection } from "./Insights";
import { onRadioKeys } from "./radio";
import "./day.css";

/** What one tap in the grid logs: a fixed category or one of the person's own. */
export type LogTarget = { category: EnergyCategory; ownCategory: null; own?: undefined } | { category: null; ownCategory: number; own: EnergyOwnCategory };

/** "Wat deed je?" (design section 4.1): six fixed tiles, the own ones (oldest first), then the add tile; one tap logs. */
export function LogGridSheet({
  cats,
  yesterday,
  onPick,
  onAdd,
  onClose,
}: {
  cats: EnergyCategories | null;
  yesterday: boolean;
  onPick: (target: LogTarget) => void;
  onAdd: () => void;
  onClose: () => void;
}) {
  const { energy } = useT();
  const e = energy.words as Words;
  return (
    <Sheet
      title={e[yesterday ? "energy.log.askYesterday" : "energy.log.ask"]}
      labelId="ed-grid-title"
      onEscape={onClose}
      bar={
        <button type="button" className="en-textbtn" onClick={onClose}>
          {e["energy.close"]}
        </button>
      }
    >
      <Tiles cats={cats} onPick={onPick} onAdd={onAdd} />
      <p className="en-p2">{e["energy.log.hint"]}</p>
    </Sheet>
  );
}

/** The grid of "Wat deed je?": six fixed tiles, the own ones (oldest first), then the add tile or, at the limit, the line that says so. */
function Tiles({ cats, onPick, onAdd, quiet = false }: { cats: EnergyCategories | null; onPick: (target: LogTarget) => void; onAdd: () => void; quiet?: boolean }) {
  const { energy } = useT();
  const e = energy.words as Words;
  const own = cats?.own ?? [];
  const full = cats !== null && own.length >= cats.ownMax;
  return (
    <div className="ed-grid">
      {ENERGY_CATEGORIES.map((c) => (
        <button key={c} type="button" className="ed-tile" onClick={() => onPick({ category: c, ownCategory: null })}>
          <EnergyIcon name={c} />
          <b>{e[`energy.cat.${c}`]}</b>
        </button>
      ))}
      {own.map((c) => (
        <button key={c.id} type="button" className="ed-tile" lang="nl" onClick={() => onPick({ category: null, ownCategory: c.id, own: c })}>
          <EnergyIcon name={c.icon} />
          <b>{c.name}</b>
        </button>
      ))}
      {full ? (
        // the question's sheet leaves the line out: it does not help to answer, and the way out below it would cut it
        !quiet && (
          <p className="en-p2 ed-limit-line">
            <Link className="ed-link" href="/settings/energie#eigen">
              {e["energy.log.limit"]}
            </Link>
          </p>
        )
      ) : (
        <button type="button" className={`ed-tile ed-add${(ENERGY_CATEGORIES.length + own.length) % 2 === 0 ? " ed-span" : ""}`} onClick={onAdd}>
          <EnergyIcon name="plus" />
          <b>{e["energy.cat.add"]}</b>
        </button>
      )}
    </div>
  );
}

/**
 * "Wat deed je hier?" (ADR 0034 section 20; design section 4): the sheet a dot or a question row opens. The time and one sentence
 * about what stood out, the same grid as "Wat deed je?" in the same order, "Niets bijzonders, of weet ik niet" full width under it
 * (it stays at the bottom of the screen while the grid is longer than the screen), and where the answer goes. `question` is the
 * sheet's own copy: a read that drops the question leaves it open.
 */
export function QuestionSheet({
  question,
  yesterday,
  cats,
  onPick,
  onNothing,
  onAdd,
  onClose,
}: {
  question: EnergyQuestion;
  yesterday: boolean;
  cats: EnergyCategories | null;
  onPick: (target: LogTarget) => void;
  onNothing: () => void;
  onAdd: () => void;
  onClose: () => void;
}) {
  const { energy } = useT();
  const e = energy.words as Words;
  return (
    <Sheet
      title={e["energy.question.ask"]}
      labelId="ed-question-title"
      onEscape={onClose}
      bar={
        <button type="button" className="en-textbtn" onClick={onClose}>
          {e["energy.close"]}
        </button>
      }
    >
      <div className="ed-qtext">
        <p className="en-p2">{questionWhen(e, question, yesterday)}</p>
        <p className="en-p ed-strong">{questionSentence(e, question)}</p>
      </div>
      <Tiles cats={cats} onPick={onPick} onAdd={onAdd} quiet />
      <div className="ed-nothing">
        <button type="button" className="en-secondary" onClick={onNothing}>
          {e["energy.question.nothing"]}
        </button>
      </div>
      <p className="en-p2">
        {e["energy.question.private"]} {e["energy.question.after"]}
      </p>
    </Sheet>
  );
}

/**
 * Eigen activiteit (design section 4.3): a name (up to 24 characters) and one of twelve pictures. "Opslaan en vastleggen" creates the
 * category and logs it; the words of a refusal sit under the field it is about. A missing name or picture is said, never a
 * disabled button.
 */
export function OwnCategorySheet({
  initial,
  inSettings = initial !== undefined,
  onSave,
  onDelete,
  onCancel,
}: {
  /** Edit (Instellingen > Energie, design 6.3): the form comes prefilled and a delete verb follows. */
  initial?: EnergyOwnCategory;
  /** Opened from Instellingen > Energie, also for a new one: the button says "Opslaan", for nothing is logged there. */
  inSettings?: boolean;
  onSave: (name: string, icon: IconName) => Promise<void>;
  onDelete?: () => Promise<void>;
  onCancel: () => void;
}) {
  const { energy } = useT();
  const e = energy.words as Words;
  const [name, setName] = useState(initial?.name ?? "");
  const [icon, setIcon] = useState<IconName | null>(initial?.icon ?? null);
  const [problem, setProblem] = useState<"name" | "icon" | "both" | "exists" | "limit" | "failed" | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const cancelDelete = useRef<HTMLButtonElement>(null);
  const deleteVerb = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (confirming) cancelDelete.current?.focus();
  }, [confirming]);
  const trimmed = name.trim();

  async function remove() {
    if (busy || !onDelete) return;
    setProblem(null);
    setBusy(true);
    try {
      await onDelete();
    } catch {
      setBusy(false);
      setProblem("failed");
    }
  }

  async function save() {
    if (busy) return;
    // one tap says everything that is missing, as in the app
    if (trimmed === "") return setProblem(icon === null ? "both" : "name");
    if (icon === null) return setProblem("icon");
    setProblem(null);
    setBusy(true);
    try {
      await onSave(trimmed, icon);
    } catch (err) {
      setBusy(false);
      if (err instanceof ApiError && err.code === CATEGORY_INVALID && err.field === "name") setProblem("name");
      else if (err instanceof ApiError && err.code === CATEGORY_INVALID && err.field === "icon") setProblem("icon");
      else if (err instanceof ApiError && err.code === CATEGORY_EXISTS) setProblem("exists");
      else if (err instanceof ApiError && err.code === CATEGORY_LIMIT) setProblem("limit");
      else setProblem("failed");
    }
  }
  const nameWord = problem === "name" || problem === "both" ? e["energy.own.error.name"] : problem === "exists" ? e["energy.own.error.exists"] : null;
  return (
    <Sheet
      title={e["energy.own.title"]}
      labelId="ed-own-title"
      onEscape={onCancel}
      bar={
        <button type="button" className="en-textbtn" onClick={onCancel}>
          {e["energy.cancel"]}
        </button>
      }
    >
      <div className="ed-field">
        <label htmlFor="ed-own-name">{e["energy.own.name"]}</label>
        <input
          id="ed-own-name"
          className="ed-input"
          value={name}
          maxLength={24}
          autoComplete="off"
          aria-invalid={nameWord ? true : undefined}
          aria-describedby={nameWord ? "ed-own-hint ed-own-name-error" : "ed-own-hint"}
          onChange={(ev) => setName(ev.target.value)}
        />
        <p id="ed-own-hint" className="ed-hint">
          {e["energy.own.nameHint"]}
        </p>
        {nameWord && (
          <p id="ed-own-name-error" className="ed-fielderror" role="alert">
            {nameWord}
          </p>
        )}
      </div>
      <fieldset className="ed-field">
        <legend id="ed-own-icon">{e["energy.own.icon"]}</legend>
        <div className="ed-pick" role="radiogroup" aria-labelledby="ed-own-icon" onKeyDown={onRadioKeys}>
          {ENERGY_ICONS.map((k) => (
            <button key={k} type="button" role="radio" aria-checked={icon === k} aria-label={e[`energy.own.icon.${k}`]} onClick={() => setIcon(k)}>
              <EnergyIcon name={k} />
            </button>
          ))}
        </div>
        {(problem === "icon" || problem === "both") && (
          <p className="ed-fielderror" role="alert">
            {e["energy.own.error.icon"]}
          </p>
        )}
      </fieldset>
      <button type="button" className="en-primary" aria-disabled={busy || undefined} onClick={() => void save()}>
        {e[inSettings ? "energy.save" : "energy.own.saveLog"]}
      </button>
      {!inSettings && <p className="en-p2">{fill(e["energy.own.after"], { name: trimmed || "…" })}</p>}
      {problem === "limit" && (
        <p className="ed-fielderror" role="alert">
          {e[inSettings ? "energy.own.limitHere" : "energy.log.limit"]}
        </p>
      )}
      {problem === "failed" && (
        <p className="en-result" role="alert">
          {e["energy.saveFailed"]}
        </p>
      )}
      {initial && onDelete && (
        <div className="ed-danger">
          {confirming ? (
            <div className="es-confirm" role="group" aria-labelledby="ed-own-del-h">
              <b id="ed-own-del-h" className="en-p">
                {e["energy.delete"]} · {initial.name}
              </b>
              <p className="en-p">{e["energy.own.delete.note"]}</p>
              <div className="en-actions en-two">
                <button
                  ref={cancelDelete}
                  type="button"
                  className="en-primary"
                  aria-disabled={busy || undefined}
                  onClick={() => {
                    if (busy) return;
                    setConfirming(false);
                    setTimeout(() => deleteVerb.current?.focus(), 0);
                  }}
                >
                  {e["energy.cancel"]}
                </button>
                <button type="button" className="en-secondary en-heavy" aria-disabled={busy || undefined} onClick={() => void remove()}>
                  {e["energy.delete"]}
                </button>
              </div>
            </div>
          ) : (
            <button ref={deleteVerb} type="button" className="ed-verb" onClick={() => setConfirming(true)}>
              {e["energy.delete"]}
            </button>
          )}
        </div>
      )}
    </Sheet>
  );
}

/**
 * One moment (design section 4.4): when and how long, "Opslaan", and "Verwijderen" last (undoable for 10 seconds on the day).
 * A new moment of yesterday has no time yet: the field is empty and required. `at` is composed on `date` (the day shown).
 */
export function MomentSheet({
  title,
  moment,
  effect,
  date,
  onSave,
  onDelete,
  onCancel,
}: {
  title: string;
  moment: EnergyMoment | null;
  /** The moment's effect on the curve (design 9.2): null = too few readings; undefined = not known, nothing is drawn. */
  effect?: EnergyMomentEffect | null;
  date: string;
  onSave: (at: string, minutes: number | null) => Promise<void>;
  onDelete: (() => void) | null;
  onCancel: () => void;
}) {
  const { energy } = useT();
  const e = energy.words as Words;
  const [time, setTime] = useState(moment ? hhmm(moment.at) : "");
  const [minutes, setMinutes] = useState<number | null>(moment?.minutes ?? null);
  const [problem, setProblem] = useState<"time" | "failed" | null>(null);
  const [busy, setBusy] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  // a stored value outside the nine shows as a tenth option, selected (design section 4.4)
  const stored = moment?.minutes ?? null;
  const options = stored !== null && !DURATIONS.includes(stored) ? [...DURATIONS, stored] : DURATIONS;

  async function save() {
    if (busy) return;
    const at = composeAt(date, time);
    if (at === null) {
      setProblem("time");
      input.current?.focus();
      return;
    }
    setProblem(null);
    setBusy(true);
    try {
      await onSave(at, minutes);
    } catch (err) {
      setBusy(false);
      if (err instanceof ApiError && err.code === MOMENT_INVALID && err.field === "at") {
        setProblem("time");
        input.current?.focus();
      } else setProblem("failed");
    }
  }
  return (
    <Sheet
      title={title}
      labelId="ed-moment-title"
      onEscape={onCancel}
      bar={
        <button type="button" className="en-textbtn" onClick={onCancel}>
          {e["energy.cancel"]}
        </button>
      }
    >
      {moment && <EffectSection effect={effect} />}
      <div className="ed-field">
        <label htmlFor="ed-moment-time">{e["energy.moment.time"]}</label>
        <input
          ref={input}
          id="ed-moment-time"
          className="ed-input ed-time"
          type="time"
          value={time}
          required
          aria-invalid={problem === "time" ? true : undefined}
          aria-describedby={problem === "time" ? "ed-moment-time-error" : undefined}
          onChange={(ev) => setTime(ev.target.value)}
        />
        {problem === "time" && (
          <p id="ed-moment-time-error" className="ed-fielderror" role="alert">
            {e["energy.moment.error.time"]}
          </p>
        )}
      </div>
      <fieldset className="ed-field">
        <legend id="ed-moment-dur">{e["energy.moment.duration"]}</legend>
        <div className="ed-chips" role="radiogroup" aria-labelledby="ed-moment-dur" onKeyDown={onRadioKeys}>
          {options.map((m) => (
            <button key={m ?? "none"} type="button" role="radio" className="ed-opt" aria-checked={minutes === m} onClick={() => setMinutes(m)}>
              {m === null ? e["energy.moment.duration.none"] : durationText(e, m)}
            </button>
          ))}
        </div>
      </fieldset>
      <button type="button" className="en-primary" aria-disabled={busy || undefined} onClick={() => void save()}>
        {e["energy.save"]}
      </button>
      {problem === "failed" && (
        <p className="en-result" role="alert">
          {e["energy.saveFailed"]}
        </p>
      )}
      {onDelete && (
        <div className="ed-danger">
          <button type="button" className="ed-verb" onClick={onDelete}>
            {e["energy.delete"]}
          </button>
          <p className="en-p2">{e["energy.moment.delete.note"]}</p>
        </div>
      )}
    </Sheet>
  );
}
