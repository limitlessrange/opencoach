"use client";

import { kcalOrDash, lowerFirst, mealNames, type SameRow } from "@/lib/food";
import { Spinner } from "./FoodBits";
import { useF } from "./useF";

/**
 * "Gisteren  Griekse yoghurt en granola  ( Ook vandaag )" (D75 section 2): the Gepland row's grammar in an empty slot of today.
 * The capsule is a Secondary (outline), never the page's Primary. Its id is `fd-same-<SLOT>` (focus returns there after an undo).
 */
export function SameRowView({ row, busy, error, onCopy }: { row: SameRow; busy: boolean; error: boolean; onCopy: () => void }) {
  const { f, w } = useF();
  return (
    <li className="fd-samebox">
      <div className="fd-planned fd-same">
      <div className="fd-planned-text">
        <p className="fd-planned-name">
          <span className="fd-planned-label">{f("food.same.label")}</span> {mealNames(f, row.entries)}
        </p>
        <p className="fd-planned-line">{kcalOrDash(f, row.kcal)}</p>
        {error && (
          <p className="fa-err" role="alert">
            {f("food.saveFailed")} ·{" "}
            <button type="button" className="wk-textbtn fa-verb" onClick={onCopy}>
              {f("food.saveRetry")}
            </button>
          </p>
        )}
      </div>
      <button
        type="button"
        className="wk-outline fd-eat"
        id={`fd-same-${row.slot}`}
        disabled={busy}
        aria-label={f("food.same.spoken", { slot: lowerFirst(w(`meal.${row.slot}`)) })}
        onClick={onCopy}
      >
        {busy ? <Spinner /> : f("food.same.eat")}
      </button>
      </div>
    </li>
  );
}
