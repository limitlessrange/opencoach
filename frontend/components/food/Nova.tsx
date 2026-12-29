"use client";

import { useId, useMemo, useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { useT } from "@/components/i18n/LangProvider";
import type { FoodDay, Nova } from "@/lib/api";
import { chipOf, makeNovaWords, novaChosen, novaDayViewOf, novaExplainOf, novaFromLine, novaOptions, softBreaks } from "@/lib/nova";
import { Weighted } from "./Micros";
import "./food.css";

/** The ADR 0042 words (`N(key, vars)`) of the active language. */
export function useNovaWords() {
  const t = useT();
  return useMemo(() => makeNovaWords(t), [t]);
}

/** The chip of a day row (section 8): `text` is the visible label, drawn inline at the end of the note line; null when the entry has none. */
export function useNovaChip(nova: Nova | null | undefined) {
  const N = useNovaWords();
  return chipOf(nova, N);
}

/**
 * ADR 0042 sections 7 and 8: the day's ultra-processed share, AFTER the meal list, the Garmin groups and "Niet alles ingevuld", directly BEFORE
 * "Vitamines en mineralen"; open. Order inside: the share line, the bar under the number it draws, the coverage line, the explain disclosure and
 * the source. No section when the server sent no block or a state this client does not know (N17). Neutral look for every state (N11). The
 * server counted everything: nothing is summed here.
 */
export function NovaDay({ day }: { day: Pick<FoodDay, "nova"> }) {
  const N = useNovaWords();
  const id = useId();
  const view = novaDayViewOf(day, N);
  if (!view) return null;
  return (
    <section className="fd-nova" data-testid="nova-day" data-state={view.state} aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`} className="fd-nova-title">
        {softBreaks(view.title)}
      </h2>
      <p className={view.state === "NONE" ? "fa-foot2" : "fd-nova-main"} data-testid="nova-main">
        <Weighted text={softBreaks(view.main)} strong={view.strong} />
      </p>
      {view.bar !== null && (
        <div className="fd-nova-bar" data-testid="nova-bar" aria-hidden="true">
          <span className="fd-nova-fill" style={{ width: `${view.bar}%` }} />
        </div>
      )}
      {view.coverage && (
        <p className="fa-foot2" data-testid="nova-coverage">
          {view.coverage}
        </p>
      )}
      <NovaExplain />
      <p className="fa-foot2 fd-nova-source" data-testid="nova-source">
        {view.source}
      </p>
    </section>
  );
}

/**
 * The explain disclosure (section 8): a toggle with its expanded state and a chevron, closed by default; the day's foot, the entry editor's field
 * and the fixed meal page (once, after the item list) all show this one. The toggle keeps the focus on itself; the lead of each row is bold (N19).
 */
export function NovaExplain() {
  const N = useNovaWords();
  const id = useId();
  const [open, setOpen] = useState(false);
  const e = novaExplainOf(N);
  return (
    <div className="fd-nova-explain">
      <button type="button" className="fd-nova-toggle" aria-expanded={open} aria-controls={open ? `${id}-explain` : undefined} onClick={() => setOpen((o) => !o)}>
        <span>{e.toggle}</span>
        <span className="fd-chev" aria-hidden="true">
          <Chevron />
        </span>
      </button>
      {open && (
        <div id={`${id}-explain`} className="fd-nova-explaintext" data-testid="nova-explain">
          <p className="fa-foot2">{e.intro}</p>
          <ul className="fd-nova-rows">
            {e.rows.map((r, i) => (
              <li key={i}>
                {r.lead && <b>{softBreaks(r.lead)}</b>}
                {softBreaks(r.rest)}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}

/**
 * The single-choice control (section 8): a labelled radio group of five native radios (one tab stop, arrows move and pick), 1-4 then "Onbekend",
 * each at least 44 px. A pick keeps the focus on the picked option (the radio is never remounted). `value` null = Onbekend. The selected option
 * uses the one selection accent for every group (N19, N11).
 */
export function NovaChoice({ name, value, onPick, labelledBy, label, disabled }: { name: string; value: number | null; onPick: (group: number | null) => void; labelledBy?: string; label?: string; disabled?: boolean }) {
  const N = useNovaWords();
  return (
    <div role="radiogroup" className="fd-novaopts" data-testid="nova-options" aria-labelledby={labelledBy} aria-label={label}>
      {novaOptions(N).map((o) => {
        const id = `${name}-${o.group ?? "unknown"}`;
        return (
          <span key={id} className="fd-novaopt">
            <input type="radio" id={id} name={name} value={o.group ?? ""} checked={value === o.group} disabled={disabled} aria-label={o.spoken} onChange={() => onPick(o.group)} />
            <label htmlFor={id}>{o.text}</label>
          </span>
        );
      })}
    </div>
  );
}

/**
 * The entry editor's field (section 8): the labelled radio group open, `food.nova.from.<source>` under it for the STORED value, then the explain
 * disclosure, all inside one block (the explain is indented with the field). The editor leaves it out for a GARMIN entry.
 */
export function NovaField({ id, stored, value, onPick, busy }: { id: string; stored: Nova | null | undefined; value: number | null; onPick: (group: number | null) => void; busy?: boolean }) {
  const N = useNovaWords();
  const from = novaFromLine(stored, N);
  return (
    <div className="fd-novafield" data-testid="nova-field">
      <p className="fd-novalabel" id={`${id}-label`}>
        {N("food.nova.field")}
      </p>
      <NovaChoice name={`${id}-group`} value={value} onPick={onPick} labelledBy={`${id}-label`} disabled={busy} />
      {from && (
        <p className="fa-foot2" data-testid="nova-from">
          {from}
        </p>
      )}
      <NovaExplain />
    </div>
  );
}

/**
 * The fixed meal editor's per-item row (N20): one disclosure row "NOVA-groep" + the chosen option (or "Onbekend") + a chevron, `aria-expanded`, that
 * opens the same radio group. The toggle keeps the focus on itself; the explain disclosure is not here (once per page, after the item list).
 */
export function NovaItemRow({ id, itemName, value, onPick, busy }: { id: string; itemName: string; value: number | null; onPick: (group: number | null) => void; busy?: boolean }) {
  const N = useNovaWords();
  const [open, setOpen] = useState(false);
  const field = N("food.nova.field");
  const chosen = novaChosen(value, N);
  return (
    <div className="fd-novaitem" data-testid="nova-item">
      <button type="button" className="fd-nova-toggle fd-novarow" aria-expanded={open} disabled={busy} aria-controls={open ? `${id}-group` : undefined} aria-label={`${field}, ${chosen.spoken}, ${itemName}`} onClick={() => setOpen((o) => !o)}>
        <span>{field}</span>
        <span className="fd-novaval" data-testid="nova-value">
          {chosen.text}
        </span>
        <span className="fd-chev" aria-hidden="true">
          <Chevron />
        </span>
      </button>
      {open && (
        <div id={`${id}-group`}>
          <NovaChoice name={`${id}-radio`} value={value} onPick={onPick} label={`${field}, ${itemName}`} disabled={busy} />
        </div>
      )}
    </div>
  );
}

/**
 * ADR 0042 (2026-12-26): the chip on a product before it is added: at the end of a search or recent row's second line (the spoken text is
 * part of the button's name) and, with `alone`, on a line of its own in the product's amount step. Nothing without a group.
 */
export function RowNova({ nova, alone = false }: { nova: Nova | null | undefined; alone?: boolean }) {
  const chip = useNovaChip(nova);
  if (!chip) return null;
  const drawn = (
    <>
      <span aria-hidden="true">
        {!alone && " "}
        <NovaChip chip={chip} />
      </span>
      <span className="ui-sr">
        {alone ? "" : ", "}
        {chip.spoken}
      </span>
    </>
  );
  return alone ? <p className="fa-foot2">{drawn}</p> : drawn;
}

/** The chip at the end of a row's note line: inline, never wrapping inside, "± " in front of an estimate (never colour alone). */
export function NovaChip({ chip }: { chip: { text: string } }) {
  return (
    <span className="fd-nova-chip" data-testid="nova-chip">
      {chip.text}
    </span>
  );
}
