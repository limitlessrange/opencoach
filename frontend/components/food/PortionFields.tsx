"use client";

import type { FoodPortionWords } from "@/lib/api";
import { nb, parseDecimal } from "@/lib/food";
import { portionWord } from "@/lib/portions";
import { Field } from "./FoodBits";
import { useF } from "./useF";
import { useP } from "./usePortions";

/** The "Aanpassen" part of a portion item (ADR 0030): the portion choice, what one weighs or holds (g or ml), "{grams} g per {portion}". */
export function PortionFields({
  idp,
  list,
  name,
  unit,
  sizeText,
  error,
  onName,
  onUnit,
  onSize,
}: {
  idp: string;
  list: readonly FoodPortionWords[];
  name: string;
  unit: "g" | "ml";
  sizeText: string;
  error?: string | null;
  onName: (name: string) => void;
  onUnit: (unit: "g" | "ml") => void;
  onSize: (text: string) => void;
}) {
  const { f, lang } = useF();
  const p = useP();
  const size = parseDecimal(sizeText);
  const hint = size !== null && !Number.isNaN(size) && size > 0 ? nb(p(unit === "g" ? "portion.grams" : "portion.ml", { grams: sizeText, ml: sizeText, portion: portionWord(list, name, 1, lang) })) : null;
  // a portion name the list does not know (an older server) stays selectable
  const options = list.some((p) => p.name === name) ? list : [...list, { name, singular: { nl: name, en: name }, plural: { nl: name, en: name } }];
  return (
    <>
      <Field id={`${idp}-kind`} label={p("portion.kindLabel")}>
        <select id={`${idp}-kind`} value={name} onChange={(e) => onName(e.target.value)}>
          {options.map((p) => (
            <option key={p.name} value={p.name}>
              {portionWord(options, p.name, 1, lang)}
            </option>
          ))}
        </select>
      </Field>
      <Field id={`${idp}-size`} label={p("portion.sizeLabel")} error={error ?? null}>
        <div className="fa-amountrow">
          <input id={`${idp}-size`} inputMode="decimal" value={sizeText} aria-invalid={error ? true : undefined} aria-describedby={error ? `${idp}-size-err` : undefined} onChange={(e) => onSize(e.target.value)} />
          <select aria-label={f("food.amount.title")} value={unit} onChange={(e) => onUnit(e.target.value as "g" | "ml")}>
            {(["g", "ml"] as const).map((u) => (
              <option key={u} value={u}>
                {f(`food.unit.${u}`)}
              </option>
            ))}
          </select>
        </div>
      </Field>
      {hint && <p className="fa-foot3">{hint}</p>}
    </>
  );
}
