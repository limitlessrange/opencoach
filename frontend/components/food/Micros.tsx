"use client";

import { Fragment, useId, useMemo, useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { useT } from "@/components/i18n/LangProvider";
import type { FoodDay } from "@/lib/api";
import { dayViewOf, itemRows, itemToggle, makeMicrosWords, weightedParts, type MicroDayGroup, type MicroDayRow } from "@/lib/micros";

/** The ADR 0041 words (`M(key, vars)`) of the active language. */
export function useMicrosWords() {
  const t = useT();
  return useMemo(() => makeMicrosWords(t), [t]);
}

/** `text` with only the numbers (`strong`) in the numbers' weight: "minstens" and "van max." stay regular (review A1 S3). */
export function Weighted({ text, strong }: { text: string; strong: string[] }) {
  return (
    <>
      {weightedParts(text, strong).map((p, i) => (p.strong ? <b key={i} className="num">{p.text}</b> : <Fragment key={i}>{p.text}</Fragment>))}
    </>
  );
}

function DayRow({ row }: { row: MicroDayRow }) {
  return (
    <li className="fd-micro" data-testid={`micro-${row.id}`} data-max={row.max || undefined} data-lower={row.lowerBound || undefined}>
      <span className="ui-sr">{row.spoken}</span>
      <div className="fd-micro-line" aria-hidden="true">
        <span className="fd-micro-name">{row.name}</span>
        <span className="fd-micro-value">
          <Weighted text={row.value} strong={row.strong} />
        </span>
      </div>
      <div className="fd-micro-barrow" aria-hidden="true">
        <span className="fd-micro-bar">
          <span className="fd-micro-fill" style={{ width: `${row.fraction > 0 ? Math.max(2, Math.round(row.fraction * 100)) : 0}%` }} />
        </span>
        {row.pct && <span className="fd-micro-pct num">{row.pct}</span>}
      </div>
      {row.detail && (
        <p className="fa-foot2 fd-micro-detail" aria-hidden="true">
          {row.detail}
        </p>
      )}
    </li>
  );
}

function Group({ g, headId }: { g: MicroDayGroup; headId: string }) {
  return (
    <div className="fd-micro-group" data-group={g.group}>
      {g.heading && (
        <h3 id={headId} className="fd-micro-head">
          {g.heading}
        </h3>
      )}
      <ul className="fd-micro-list" aria-labelledby={g.heading ? headId : undefined}>
        {g.rows.map((r) => (
          <DayRow key={r.id} row={r} />
        ))}
      </ul>
    </div>
  );
}

/**
 * ADR 0041 section 8: the day's vitamins and minerals, AFTER the meal list (the kcal meter, "Je dagdoel" and the add row stay together as the
 * first read), open, no disclosure. Nothing (no section) for a Garmin or empty intake, or when nothing of the person's own counts. `wide` (the
 * two-column Eten layout) puts Vitamines and Mineralen side by side. The server counted everything (V12): nothing is summed here.
 */
export function MicrosDay({ day, wide = false }: { day: Pick<FoodDay, "intakeSource" | "micros">; wide?: boolean }) {
  const M = useMicrosWords();
  const id = useId();
  const view = dayViewOf(day, M);
  if (!view) return null;
  const fibre = view.groups.find((g) => g.group === "FIBRE");
  const vitamins = view.groups.find((g) => g.group === "VITAMINS");
  const minerals = view.groups.find((g) => g.group === "MINERALS");
  return (
    <section className="fd-micros" data-testid="micros-day" data-state={view.state} aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`} className="fd-micros-title">
        {view.title}
      </h2>
      {view.none && (
        <p className="fa-foot2" data-testid="micros-none">
          {view.none}
        </p>
      )}
      {view.coverage && (
        <p className="fa-foot2" data-testid="micros-coverage">
          {view.coverage}
        </p>
      )}
      {fibre && <Group g={fibre} headId={`${id}-fibre`} />}
      {(vitamins || minerals) && (
        <div className="fd-micro-cols" data-columns={wide || undefined}>
          {vitamins && <Group g={vitamins} headId={`${id}-vitamins`} />}
          {minerals && <Group g={minerals} headId={`${id}-minerals`} />}
        </div>
      )}
      {view.unknownList && (
        <p className="fa-foot2 fd-micro-unknown" data-testid="micros-unknown">
          {view.unknownList}
        </p>
      )}
      {view.source && (
        <p className="fa-foot2 fd-micro-source" data-testid="micros-source">
          {view.source}
        </p>
      )}
    </section>
  );
}

/**
 * The collapsed block of an estimate item, a logged entry or a fixed meal item (read-only: micros are never typed): one row
 * `food.micros.itemToggle` ("Vitamines en mineralen · 6 bekend", regular weight) with the chevron icon and `aria-expanded`; opened it lists the
 * known nutrients with their amount and percent of the reference (a maximum reads "van max."). No row at all when the item knows none.
 */
export function MicrosItemBlock({ micros }: { micros: Record<string, number> | null | undefined }) {
  const M = useMicrosWords();
  const [open, setOpen] = useState(false);
  const id = useId();
  const label = itemToggle(micros, M);
  if (!label) return null;
  return (
    <div className="fd-micro-item" data-testid="micros-item">
      <button type="button" className="fd-micro-toggle" aria-expanded={open} aria-controls={open ? `${id}-rows` : undefined} onClick={() => setOpen((o) => !o)}>
        <span>{label}</span>
        <span className="fd-chev" aria-hidden="true">
          <Chevron />
        </span>
      </button>
      {open && (
        <ul id={`${id}-rows`} className="fd-micro-rows">
          {itemRows(micros, M).map((r) => (
            <li key={r.id} data-testid={`micro-item-${r.id}`}>
              <span className="ui-sr">{r.spoken}</span>
              <span className="fd-micro-irow" aria-hidden="true">
                <span>{r.name}</span>
                <span className="fd-micro-value">
                  <Weighted text={r.amount} strong={r.strong} />
                </span>
              </span>
              {r.percent && (
                <span className="fa-foot2 fd-micro-ipct" aria-hidden="true">
                  {r.percent}
                </span>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
