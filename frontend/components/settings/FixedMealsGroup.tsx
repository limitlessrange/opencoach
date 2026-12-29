"use client";

import { useEffect, useRef, useState } from "react";
import { useDescribeAvailable } from "@/components/food/DescribePane";
import { MicrosItemBlock } from "@/components/food/Micros";
import { NovaExplain, NovaItemRow } from "@/components/food/Nova";
import { novaSelected } from "@/lib/nova";
import { useF } from "@/components/food/useF";
import { useW } from "@/components/week/useW";
import { estimateItemMacros, WEEKDAYS, type CoachProfile, type FixedMeal, type FixedMealItem, type MealSlot, type Weekday } from "@/lib/api";
import { itemMacroNote, nb, numField, parseDecimal, previewText } from "@/lib/food";
import { daysText, FIXED_NAME_MAX, fixedMealLine, itemAmountOk, itemFillFailure, itemMacrosEstimable, itemsTotal, overlapsOf, roundItem, saveFixedMeals, scaleItem, withFixedMeal, withItemFill, withNovaPick, withSentNova } from "@/lib/fixedMeals";
import { DayGrid } from "./DayGrid";

const SLOTS: MealSlot[] = ["BREAKFAST", "LUNCH", "DINNER", "SNACK"];

/**
 * One item of the editor: the amount as typed, and the values the item had when the editor opened (the scaling's base, F28.7b).
 * F34: `filled` = the coach's answer became the base (the item counts as changed); `link` "gone" = no more link for this item in this
 * editor session; `estimated` = the "De coach vulde aan" line; `problem` = the words of the last refused fill.
 */
interface ItemRow {
  key: number;
  opened: FixedMealItem;
  text: string;
  filled: boolean;
  link: "idle" | "gone";
  estimated: boolean;
  problem: string | null;
}

/**
 * One fixed meal opened for change (ADR 0022 F15.7(c), F28.7): name, slot and days, the items with an editable amount
 * (kcal, macros and alcohol scale with it, the total follows) and remove for an item (not the last one), or remove the meal.
 * Adding an item stays outside the editor.
 */
function FixedMealEditor({ meal, others, busy, failed, onSave, onRemove, onCancel }: { meal: FixedMeal; others: FixedMeal[]; busy: boolean; failed: boolean; onSave: (m: FixedMeal) => void; onRemove: () => void; onCancel: () => void }) {
  const { f, w, lang } = useF();
  const { x } = useW();
  const [name, setName] = useState(meal.name);
  const [slot, setSlot] = useState<MealSlot>(meal.slot);
  const [days, setDays] = useState<Weekday[]>(meal.weekdays);
  const [rows, setRows] = useState<ItemRow[]>(() => meal.items.map((opened, key) => ({ key, opened, text: numField(opened.amount), filled: false, link: "idle", estimated: false, problem: null })));
  // F34: one fill request per editor; an answer after Opslaan, Annuleren or the editor's close is dropped
  const canDescribe = useDescribeAvailable();
  const [pending, setPending] = useState<number | null>(null);
  // bumped by Opslaan, Annuleren and the editor's close: a request sent before the bump drops its answer
  const closed = useRef(0);
  useEffect(() => {
    const own = closed;
    return () => {
      own.current += 1;
    };
  }, []);
  // F34.6e: where the focus goes after an answer, applied once the editor has re-rendered (the link may unmount)
  const [focusAfter, setFocusAfter] = useState<{ n: number; id: string } | null>(null);
  useEffect(() => {
    if (focusAfter) document.getElementById(focusAfter.id)?.focus();
  }, [focusAfter]);
  const amounts = rows.map((r) => {
    const n = parseDecimal(r.text);
    return n !== null && !Number.isNaN(n) ? n : null;
  });
  const amountsOk = rows.every((r, i) => itemAmountOk(r.opened.unit, amounts[i]));
  // the item as it reads now: scaled from its opened values while the amount is usable, else as it was opened
  const live = rows.map((r, i) => (itemAmountOk(r.opened.unit, amounts[i]) ? scaleItem(r.opened, amounts[i]) : r.opened));
  const total = itemsTotal(live);
  const valid = name.trim().length > 0 && days.length > 0 && amountsOk;
  // F15.9: saving takes the overlapping days from another meal of the slot; say so before it happens
  const taken = overlapsOf(others, { slot, weekdays: days }, meal.id);
  /** An untouched item is sent exactly as it was; a changed or filled one is scaled and rounded to 0.1 (F28.7b, F34.6d). */
  const asSent = (r: ItemRow, amount: number): FixedMealItem => (!r.filled && r.text === numField(r.opened.amount) ? r.opened : roundItem(scaleItem(r.opened, amount)));
  const items = (): FixedMealItem[] => rows.map((r, i) => withSentNova(asSent(r, amounts[i] as number)));
  /** ADR 0042 row 22 (N7, N18): a pick sets `{group, USER}` on the base of the scaling (an amount edit keeps it); the group the item opened with restores it. */
  const pickNova = (key: number, choice: number | null) =>
    setRows((cur) => cur.map((c) => (c.key === key ? { ...c, opened: withNovaPick(c.opened, meal.items[key]?.nova, choice) } : c)));

  /** F34.6c: one POST with the item as it reads now; the answer lands on the row by its key (a removed row drops it). */
  async function fillItem(r: ItemRow, amount: number) {
    if (pending !== null || busy) return; // aria-disabled, not disabled: the link keeps its focus (F33.1a)
    const sent = asSent(r, amount);
    setPending(r.key);
    setRows((cur) => cur.map((c) => (c.key === r.key ? { ...c, problem: null } : c)));
    const epoch = closed.current;
    try {
      const answer = await estimateItemMacros(sent, lang);
      if (closed.current !== epoch) return;
      if (answer.filled.length === 0) {
        // a 200 that filled nothing: the link goes silently, no "vulde aan" line; the focus goes to the amount field (F34.6e)
        setRows((cur) => cur.map((c) => (c.key === r.key ? { ...c, link: "gone", problem: null } : c)));
        setFocusAfter((cur) => ({ n: (cur?.n ?? 0) + 1, id: `fm-item-${r.key}` }));
        return;
      }
      setRows((cur) => cur.map((c) => (c.key === r.key ? { ...c, opened: withItemFill(sent, answer), filled: true, link: "gone", estimated: true, problem: null } : c)));
      setFocusAfter((cur) => ({ n: (cur?.n ?? 0) + 1, id: `fm-item-${r.key}-est` }));
    } catch (e) {
      if (closed.current !== epoch) return;
      const fail = itemFillFailure(e);
      const text = fail === null ? null : fail.key === "error.MODEL_BUSY" ? w(fail.key) : f(fail.key);
      const keep = fail?.keep ?? false;
      setRows((cur) => cur.map((c) => (c.key === r.key ? { ...c, link: keep ? c.link : "gone", problem: text } : c)));
      // F34.6e: a removed link with an error line takes the focus to it; a kept link keeps it
      // a silent removal (older server) takes it to the amount field, so it never drops to the page
      if (!keep) setFocusAfter((cur) => ({ n: (cur?.n ?? 0) + 1, id: text !== null ? `fm-item-${r.key}-fail` : `fm-item-${r.key}` }));
    } finally {
      setPending(null);
    }
  }
  return (
    <form
      className="cs-sub"
      aria-label={f("fixedMeal.edit")}
      onSubmit={(e) => {
        e.preventDefault();
        if (valid) {
          closed.current += 1;
          onSave({ ...meal, name: name.trim(), slot, weekdays: WEEKDAYS.filter((d) => days.includes(d)), items: items() });
        }
      }}
    >
      <div className="cs-field">
        <label htmlFor="fm-name">{f("fixedMeal.name")}</label>
        <input id="fm-name" value={name} maxLength={FIXED_NAME_MAX} onChange={(e) => setName(e.target.value)} />
      </div>
      <div className="cs-field">
        <label htmlFor="fm-slot">{w("profile.mealSlots")}</label>
        <select id="fm-slot" value={slot} onChange={(e) => setSlot(e.target.value as MealSlot)}>
          {SLOTS.map((s) => (
            <option key={s} value={s}>
              {w(`meal.${s}`)}
            </option>
          ))}
        </select>
      </div>
      <fieldset className="cs-field">
        <legend>{f("fixedMeal.days")}</legend>
        {/* D81 N8: the D80 grid (4 + 3, 7 in a row from 38rem, checkbox rows at 200 %), shared with the Weegdagen picker */}
        <DayGrid
          selected={days.map((d) => WEEKDAYS.indexOf(d) + 1)}
          onToggle={(iso) => {
            const d = WEEKDAYS[iso - 1];
            setDays(days.includes(d) ? days.filter((x2) => x2 !== d) : [...days, d]);
          }}
          name="fixedMealDays"
        />
      </fieldset>
      {rows.length > 0 && (
        <section className="cs-fitems" aria-labelledby="fm-items-h">
          <h3 id="fm-items-h" className="cs-lab">
            {f("food.fixedItems.title")}
          </h3>
          <ul className="cs-fitemlist">
            {rows.map((r, i) => {
              const it = live[i];
              const bad = !itemAmountOk(r.opened.unit, amounts[i]);
              // F34.6b: eligible, describing known to be available, a usable amount, the meal not being saved
              const showLink = r.link !== "gone" && canDescribe && !bad && !busy && itemMacrosEstimable(r.opened);
              // F28.7a: the count word of the meal.servings.* words ("portie" / "porties") without its number
              const unitWord =
                r.opened.unit === "serving"
                  ? (amounts[i] === 1 ? w("meal.servings.one") : w("meal.servings.other", { n: "" })).replace(/^1\s*/, "").trim()
                  : f(`food.unit.${r.opened.unit}`);
              return (
                <li key={r.key} className="cs-fitem">
                  <p className="cs-fitemname">{r.opened.name}</p>
                  <div className="cs-fitemamt">
                    <span className="cs-fitemfield">
                      <input
                        id={`fm-item-${r.key}`}
                        inputMode="decimal"
                        aria-label={`${r.opened.name}, ${f("food.amount.title")} (${unitWord})`}
                        aria-invalid={bad || undefined}
                        aria-describedby={bad ? `fm-item-${r.key}-err` : undefined}
                        value={r.text}
                        onChange={(e) => setRows((cur) => cur.map((c) => (c.key === r.key ? { ...c, text: e.target.value } : c)))}
                      />
                      <span aria-hidden="true">{unitWord}</span>
                    </span>
                    <span className="cs-fitemline">
                      {/* F34.6a: the marker joins the line (" · ", the dot stays with the part before it), whatever the coach's state */}
                      {nb([previewText(f, { kcal: it.kcal, protein: it.proteinG, carbs: it.carbsG, fat: it.fatG, alcohol: it.alcoholG }), itemMacroNote(f, it)].filter(Boolean).join(" · "))}
                    </span>
                  </div>
                  {bad && (
                    <p className="cs-err" id={`fm-item-${r.key}-err`}>
                      {f(r.opened.unit === "serving" ? "error.INVALID_NUTRITION.amountServing" : "error.INVALID_NUTRITION.amount")}
                    </p>
                  )}
                  {/* ADR 0042 N20: one disclosure row per item that opens the radio group; the explain is once, after the list */}
                  <NovaItemRow id={`fm-nova-${r.key}`} itemName={r.opened.name} value={novaSelected(r.opened.nova)} onPick={(g) => pickNova(r.key, g)} busy={busy} />
                  {/* ADR 0041 V15: the item's vitamins and minerals, read-only, at the typed amount (never typed by hand; saved with the item) */}
                  <MicrosItemBlock micros={it.micros} />
                  {showLink && (
                    <button
                      type="button"
                      className="wk-textbtn cs-fitemlink"
                      aria-label={`${r.opened.name}, ${pending === r.key ? f("estimate.working") : f("food.search.estimate")}`}
                      aria-disabled={pending !== null || undefined}
                      onClick={() => void fillItem(r, amounts[i] as number)}
                    >
                      <span aria-live="polite">{pending === r.key ? f("estimate.working") : f("food.search.estimate")}</span>
                    </button>
                  )}
                  {r.estimated ? (
                    <p className="cs-fitemnote" id={`fm-item-${r.key}-est`} tabIndex={-1}>
                      {f("food.entry.estimated")}
                    </p>
                  ) : (
                    (showLink || r.problem !== null) && (
                      // While the link stays, the line is the polite place of its answer (there before it has words, or it is not announced).
                      // An answer that removes the link takes the focus to the line and is read by that: no live region then, or it is read twice (#191).
                      <p className="cs-fitemnote" id={`fm-item-${r.key}-fail`} role={r.link === "gone" ? undefined : "status"} tabIndex={-1}>
                        {r.problem ?? ""}
                      </p>
                    )
                  )}
                  {rows.length > 1 && (
                    <button type="button" className="wk-textbtn wk-del wk-flush cs-fitemremove" disabled={busy} onClick={() => setRows((cur) => cur.filter((c) => c.key !== r.key))}>
                      {f("food.fixedItems.remove", { name: r.opened.name })}
                    </button>
                  )}
                </li>
              );
            })}
          </ul>
          <NovaExplain />
          <p className="cs-hint cs-fitemtotal">
            {f("food.fixedItems.total", { preview: previewText(f, total) })}
          </p>
        </section>
      )}
      {taken.map((o) => (
        <p key={o.name} className="cs-hint" role="status">
          {f("fixedMeal.overlap", { days: daysText(f, o.days), name: o.name })}
        </p>
      ))}
      {failed && (
        <p className="cs-err" role="alert">
          {w("action.notSaved")}
        </p>
      )}
      <div className="cs-row">
        <button
          type="button"
          className="ui-btn2"
          disabled={busy}
          onClick={() => {
            closed.current += 1;
            onCancel();
          }}
        >
          {x.cancel}
        </button>
        <button type="submit" className="wk-primary" disabled={busy || !valid}>
          {x.save}
        </button>
      </div>
      <button type="button" className="wk-textbtn wk-del wk-flush" disabled={busy} onClick={onRemove}>
        {f("fixedMeal.remove")}
      </button>
    </form>
  );
}

/** Settings > Coach > Vaste maaltijden: the profile's fixed meals as `fixedMeal.line` rows; every change is a PUT after a fresh GET (F15.9). */
export function FixedMealsGroup({ profile, onSaved }: { profile: CoachProfile; onSaved: (p: CoachProfile) => void }) {
  const { f, w } = useF();
  const [openId, setOpenId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const list = profile.fixedMeals ?? [];

  async function put(change: (stored: FixedMeal[]) => FixedMeal[]) {
    setBusy(true);
    setFailed(false);
    try {
      onSaved(await saveFixedMeals(change));
      setOpenId(null);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="cs-group" aria-labelledby="cs-fixedmeals-h">
      <h2 id="cs-fixedmeals-h">{f("fixedMeal.title")}</h2>
      {list.length === 0 ? (
        <p className="cs-hint">{f("fixedMeal.empty")}</p>
      ) : (
        <ul className="cs-fixed">
          {list.map((m) =>
            openId === m.id ? (
              <li key={m.id}>
                <FixedMealEditor
                  meal={m}
                  others={list}
                  busy={busy}
                  failed={failed}
                  onCancel={() => setOpenId(null)}
                  onRemove={() => void put((stored) => stored.filter((o) => o.id !== m.id))}
                  onSave={(next) => void put((stored) => withFixedMeal(stored, next))}
                />
              </li>
            ) : (
              <li key={m.id}>
                <button
                  type="button"
                  className="wk-textbtn wk-flush cs-fixedrow"
                  aria-label={`${f("fixedMeal.edit")}: ${fixedMealLine(f, w, m)}`}
                  onClick={() => {
                    setFailed(false);
                    setOpenId(m.id ?? null);
                  }}
                >
                  {fixedMealLine(f, w, m)}
                </button>
              </li>
            ),
          )}
        </ul>
      )}
    </section>
  );
}
