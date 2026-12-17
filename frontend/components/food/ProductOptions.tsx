"use client";

import type { FoodEstimateItem } from "@/lib/api";
import { kcalN, nb } from "@/lib/food";
import { Attribution } from "./FoodBits";
import { useF } from "./useF";

/** "Calvé · 669 kcal per 100 g" (ADR 0029 P6): the brand and the kcal per 100 g or ml of an estimated item; an item in servings says its own kcal. */
export function perHundredLine(f: ReturnType<typeof useF>["f"], it: Pick<FoodEstimateItem, "kcal" | "amount" | "unit" | "product">): string {
  const per100 = it.unit === "serving" || !(it.amount > 0) ? f("food.kcal", { n: kcalN(it.kcal) }) : f("food.search.per100", { kcal: kcalN((it.kcal * 100) / it.amount), unit: it.unit });
  return nb(f("food.search.resultLine", { brand: it.product?.brand || null, per100 }));
}

/** The same product, or both the coach's own estimate. */
export const sameOption = (a: FoodEstimateItem, b: FoodEstimateItem): boolean => (a.product?.code ?? null) === (b.product?.code ?? null);

/**
 * ADR 0029 P6: the products of one estimated item to choose from and, last, the coach's own estimate; the current one is marked.
 * Buttons, not radios: a pick replaces the item and closes the list, so an arrow key must never pick. [busy]: the items are being saved, a row does
 * nothing (aria-disabled, so the focus stays).
 */
export function ProductOptions({ id, options, picked, busy, onPick }: { id: string; options: FoodEstimateItem[]; picked: FoodEstimateItem; busy: boolean; onPick: (option: FoodEstimateItem) => void }) {
  const { f, t } = useF();
  return (
    <div id={id} className="fa-options" role="group" aria-labelledby={`${id}-h`}>
      <p id={`${id}-h`} className="fa-restlabel">
        {t.photo.words["estimate.options"]}
      </p>
      <ul className="fa-rows">
        {options.map((o) => {
          const current = sameOption(o, picked);
          return (
            <li key={o.product?.code ?? "coach"}>
              <button type="button" className="fa-row" aria-current={current ? "true" : undefined} aria-disabled={busy || undefined} onClick={() => !busy && onPick(o)}>
                <span className="fa-rowtext">
                  <span className="fa-rowname">{o.product ? o.name : f("estimate.confirmHeading")}</span>
                  <span className="fa-rowline">{perHundredLine(f, o)}</span>
                </span>
                {current && (
                  <svg className="fa-optmark" viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" focusable="false" fill="none" stroke="currentColor" strokeWidth="2.25" strokeLinecap="round" strokeLinejoin="round">
                    <path d="M5 12.5l4.5 4.5L19 7.5" />
                  </svg>
                )}
              </button>
            </li>
          );
        })}
      </ul>
      <Attribution />
    </div>
  );
}
