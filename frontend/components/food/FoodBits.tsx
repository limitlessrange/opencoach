"use client";

import { Fragment, type ReactNode } from "react";
import { LICENSE_URL, productUrl } from "@/lib/food";
import type { FoodSlot } from "@/lib/api";
import { SLOTS } from "@/lib/food";
import { useF } from "./useF";
import "./food.css";

/** Digits of a sentence stand out (640 ink), the words around them stay (D46 reading of the lede, macro line and preview). */
export function Nums({ text }: { text: string }): ReactNode {
  const out: ReactNode[] = [];
  let at = 0;
  for (const hit of text.matchAll(/\d[\d.,]*/g)) {
    out.push(text.slice(at, hit.index), <b key={hit.index}>{hit[0]}</b>);
    at = hit.index + hit[0].length;
  }
  out.push(text.slice(at));
  return (
    <>
      {out.map((o, i) => (
        <Fragment key={i}>{o}</Fragment>
      ))}
    </>
  );
}

export function Spinner() {
  return <span className="wk-spin" aria-hidden="true" />;
}

/** ODbL attribution (food.md 4.6): "Productgegevens: Open Food Facts (ODbL)", both names are links. */
export function Attribution({ code, className = "fd-attr" }: { code?: string; className?: string }) {
  const { f } = useF();
  const parts = f("off.attribution", { source: "\u0001", license: "\u0002" }).split(/([\u0001\u0002])/);
  return (
    <p className={className}>
      {parts.map((p, i) =>
        p === "\u0001" ? (
          <a key={i} href={productUrl(code)} target="_blank" rel="noopener noreferrer">
            {f("off.source")}
          </a>
        ) : p === "\u0002" ? (
          <a key={i} href={LICENSE_URL} target="_blank" rel="noopener noreferrer">
            {f("off.licenseName")}
          </a>
        ) : (
          <Fragment key={i}>{p}</Fragment>
        ),
      )}
    </p>
  );
}

/** A labelled field with an optional hint and an inline error line (never a toast). */
export function Field({ id, label, hint, error, className = "", children }: { id: string; label: string; hint?: string; error?: string | null; className?: string; children: ReactNode }) {
  return (
    <div className={`fa-field ${className}`.trim()}>
      <label htmlFor={id}>
        {label}
        {hint && <span className="fa-hintinline"> · {hint}</span>}
      </label>
      {children}
      {error && (
        <p className="fa-err" id={`${id}-err`}>
          {error}
        </p>
      )}
    </div>
  );
}

/** The "Maaltijd" picker of every commit step. `value` null = nothing chosen (other days: no default, food.md 4.2). */
export function SlotPicker({ id, value, onChange, missing }: { id: string; value: FoodSlot | null; onChange: (s: FoodSlot) => void; missing: boolean }) {
  const { f, w } = useF();
  return (
    <Field id={id} label={f("food.slot.label")} error={missing ? f("food.slot.missing") : null} className="fa-slot">
      <select id={id} value={value ?? ""} aria-invalid={missing || undefined} aria-describedby={missing ? `${id}-err` : undefined} onChange={(e) => onChange(e.target.value as FoodSlot)}>
        {value === null && <option value="">{f("food.slot.pick")}</option>}
        {SLOTS.map((s) => (
          <option key={s} value={s}>
            {w(`meal.${s}`)}
          </option>
        ))}
      </select>
    </Field>
  );
}
