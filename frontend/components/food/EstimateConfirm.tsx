"use client";

import { useEffect, useState } from "react";
import { postFoodEntry, type FoodEstimate, type FoodSlot, type FoodUnit, type Nova } from "@/lib/api";
import { chipOf, novaSent } from "@/lib/nova";
import { cleanMicros, followKcal } from "@/lib/micros";
import { alcoholN, amountText, gramsN, kcalN, nb, numField, parseDecimal, validateNutrition, validationLines, writeError, type FoodField } from "@/lib/food";
import { countBad, maxCount, maxSize, portionSize, sizeBad } from "@/lib/portions";
import { StepBar } from "./AmountStep";
import { CountStepper } from "./CountStepper";
import { SlotPicker, Spinner } from "./FoodBits";
import { MicrosItemBlock } from "./Micros";
import { NovaChip, useNovaWords } from "./Nova";
import { formOf, hasAlcohol, inputOf, NutritionFields, type NutritionForm } from "./NutritionFields";
import { PortionFields } from "./PortionFields";
import { countOf, formWithCount, nutritionEdited, perForSize, perOf, steppedText, type Per } from "./portionForm";
import { usePortions } from "./usePortions";
import type { AddContext } from "./addContext";
import { useF } from "./useF";

/** ADR 0030: an item that counts a natural portion; `form.amount` is count x size, `per` the nutrition of ONE portion. */
interface PortionState {
  name: string;
  unit: "g" | "ml";
  sizeText: string;
  countText: string;
  /** Nutrition of ONE portion of `perSize` g/ml (what the fields last said); another size scales it, never compounding. */
  per: Per;
  perSize: number;
}

export interface ConfirmItem {
  id: number;
  form: NutritionForm;
  open: boolean;
  errors: Partial<Record<FoodField, string>>;
  general: string | null;
  /** ADR 0029: the item came from Open Food Facts (a photo of a packaged product). */
  fromProduct: boolean;
  portion: PortionState | null;
  /** PO2: the size field's own line ("Een portie is meer dan 0 en hoogstens 500 g.") and whether the person edited it. */
  sizeError: string | null;
  sizeEdited: boolean;
  /** ADR 0022 F27.6: the estimate stated alcohol above 0 for this item, so "Aanpassen" shows the alcohol field. */
  alcoholField?: boolean;
  /** ADR 0041: the micros the estimate stated for the item as it opened (wire ids); absent or null = none known. Never typed by hand. */
  micros?: Record<string, number> | null;
  /** ADR 0041 section 8: the kcal, amount and unit those micros describe; the item's micros follow the kcal from here (no compounding). */
  base?: { kcal: number | null; amount: number; unit: FoodUnit; kcalText?: string; amountText?: string };
  /** ADR 0042 row 19 (N7): the NOVA group the estimate gave the item; read-only here, "Aanpassen" never changes it, the POST carries it. */
  nova?: Nova | null;
}

type Item = ConfirmItem;

const sizeOf = (p: PortionState): number | null => {
  const n = parseDecimal(p.sizeText);
  return n !== null && !Number.isNaN(n) && n > 0 ? n : null;
};

/** The item with another count typed or stepped: amount, kcal and macros follow proportionally (the server recomputes on save). */
function withCountText(it: Item, text: string): Item {
  const p = it.portion;
  if (!p) return it;
  return rendered(it, { ...p, countText: text });
}

/** The form of an item for its portion state: amount = count x size, nutrition = per portion (at this size) x count. */
function rendered(it: Item, p: PortionState): Item {
  const count = countOf(p.countText);
  const size = sizeOf(p);
  const form = count !== null && size !== null ? formWithCount(it.form, perForSize(p.per, p.perSize, size), size, count) : { ...it.form, amount: "" };
  return { ...it, form, portion: p };
}

function initialItem(it: FoodEstimate["items"][number], i: number): Item {
  const form = formOf({ name: it.name, amount: it.amount, unit: it.unit, kcal: it.kcal, proteinG: it.proteinG, carbsG: it.carbsG, fatG: it.fatG, alcoholG: it.alcoholG });
  const size = it.portion ? portionSize(it.portion) : null;
  const count = it.count ?? null;
  const portion: PortionState | null = it.portion && size && count !== null && count > 0 ? { name: it.portion.name, unit: size.unit, sizeText: numField(size.size), countText: numField(count), per: perOf(form, count), perSize: size.size } : null;
  return { id: i, form, open: false, errors: {}, general: null, fromProduct: !!it.product, portion, sizeError: null, sizeEdited: false, alcoholField: hasAlcohol(it), micros: cleanMicros(it.micros), nova: it.nova ?? null, base: { kcal: it.kcal, amount: it.amount, unit: it.unit, kcalText: form.kcal, amountText: form.amount } };
}

/** ADR 0041 section 8: the item's micros as its fields say now: they follow the kcal (an amount edit that leaves the kcal alone leaves them alone). */
function microsOf(it: Item): Record<string, number> | null {
  if (!it.micros || !it.base) return null;
  const v = inputOf(it.form);
  // a field text left as it opened is the opening NUMBER (the text is rounded to one decimal: 273,45 reads 273,5 and must not scale the item)
  const kcal = it.base.kcalText !== undefined && it.form.kcal === it.base.kcalText ? it.base.kcal : v.kcal;
  const amount = it.base.amountText !== undefined && it.form.amount === it.base.amountText ? it.base.amount : v.amount;
  return followKcal(it.micros, it.base.kcal, kcal, it.base.amount, it.base.unit, amount, v.unit);
}

/**
 * food.md 5 (D57): every estimated item is visible and editable, nothing is pre-saved; the commit is ONE POST per item, in
 * order. A failed item stays (open, with its error), saved items leave the list, estimate.partial says how many went in.
 */
export function EstimateConfirm({
  ctx,
  result,
  initialItems = null,
  onItems,
  onBack,
  onSaved,
  onQuick,
}: {
  ctx: AddContext;
  result: FoodEstimate;
  /** ADR 0022 F17.3: the items as the person left them (edits included) when the panel was closed and opened again. */
  initialItems?: ConfirmItem[] | null;
  onItems?: (items: ConfirmItem[]) => void;
  onBack: () => void;
  onSaved: (count: number, slot: FoodSlot) => void;
  /** Snel; with a name: "{name} zelf invullen" (F17.1). */
  onQuick: (name?: string) => void;
}) {
  const { f, w, t } = useF();
  const portions = usePortions();
  const N = useNovaWords();
  const [items, setItems] = useState<Item[]>(() => initialItems ?? result.items.map(initialItem));
  const [total] = useState(result.items.length);
  const [slot, setSlotRaw] = useState<FoodSlot | null>(ctx.chosenSlot ?? ctx.defaultSlot);
  const setSlot = (s: FoodSlot) => {
    setSlotRaw(s);
    ctx.onSlot(s);
  };
  const names = result.droppedNames ?? [];
  const joinedNames = names.length < 2 ? names.join("") : `${names.slice(0, -1).join(", ")} ${f("estimate.namesAnd")} ${names[names.length - 1]}`;
  // F17.6: dropped beyond the named ones keeps the plain count line (without names it is all of them)
  const rest = result.dropped - names.length;
  // F17.1: "{name} zelf invullen" opens Snel with the name and keeps the chosen meal
  const addOwn = (name?: string) => {
    if (slot !== null) ctx.onSlot(slot);
    onQuick(name);
  };
  useEffect(() => onItems?.(items), [items, onItems]);
  const [slotMissing, setSlotMissing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [partial, setPartial] = useState<{ saved: number } | null>(null);
  const [savedBefore, setSavedBefore] = useState(0); // saved by earlier tries of this same confirm (S4)
  const patch = (id: number, over: Partial<Item>) => setItems((cur) => cur.map((i) => (i.id === id ? { ...i, ...over } : i)));
  const update = (id: number, fn: (it: Item) => Item) => setItems((cur) => cur.map((i) => (i.id === id ? fn(i) : i)));

  const setCount = (id: number, text: string) => update(id, (it) => withCountText(it, text));
  const step = (id: number, dir: 1 | -1) =>
    update(id, (it) => (it.portion ? withCountText(it, steppedText(it.portion.countText, dir, maxCount(sizeOf(it.portion) ?? 1))) : it));
  /** The nutrition fields in Aanpassen: a typed kcal or macro is the new nutrition per portion at the current count. */
  const setForm = (id: number, next: NutritionForm) =>
    update(id, (it) => {
      const p = it.portion;
      const count = p ? countOf(p.countText) : null;
      const size = p ? sizeOf(p) : null;
      if (!p || count === null || size === null || !nutritionEdited(it.form, next)) return { ...it, form: next };
      return { ...it, form: next, portion: { ...p, per: perOf(next, count), perSize: size } };
    });
  /** Grams (or ml) per portion: the nutrition follows the weight of one portion (from what the fields last said, no compounding). */
  const setSize = (id: number, text: string) => update(id, (it) => (it.portion ? { ...rendered(it, { ...it.portion, sizeText: text }), sizeEdited: true, sizeError: null } : it));
  const sizeRangeText = (p: PortionState) => portions.p("portion.sizeRange", { max: maxSize(p.name), unit: p.unit });

  async function commit() {
    if (slot === null) return setSlotMissing(true);
    // S1 before any POST: an item that fails opens with its lines and nothing is sent
    // PO2: a portion item also checks its count (cap 100) and its size (500, 1000 for bord/portie) locally
    const checks = items.map((it) => {
      const bad = validateNutrition(inputOf(it.form));
      const pp = it.portion;
      const size = pp ? sizeOf(pp) : null;
      const sizeWrong = !!pp && sizeBad(pp.name, size);
      if (pp && !sizeWrong && size !== null && countBad(countOf(pp.countText), size)) bad.amount = true;
      if (sizeWrong) delete bad.amount;
      return { it, bad, sizeWrong };
    });
    if (checks.some((c) => Object.keys(c.bad).length > 0 || c.sizeWrong)) {
      setItems((cur) =>
        cur.map((it) => {
          const c = checks.find((x) => x.it.id === it.id);
          const bad = c?.bad ?? {};
          const sizeError = c?.sizeWrong && it.portion ? sizeRangeText(it.portion) : null;
          return Object.keys(bad).length > 0 || sizeError ? { ...it, open: true, errors: validationLines(bad, f, it.form.unit), sizeError, general: null } : it;
        }),
      );
      return;
    }
    setBusy(true);
    setPartial(null);
    let saved = 0;
    const done = new Set<number>();
    for (const { it } of checks) {
      const v = inputOf(it.form);
      const p = it.portion;
      const size = p ? sizeOf(p) : null;
      const count = p ? countOf(p.countText) : null;
      const micros = microsOf(it);
      try {
        await postFoodEntry({
          date: ctx.date,
          slot,
          source: "ESTIMATE",
          name: v.name,
          amount: v.amount as number,
          unit: v.unit,
          kcal: v.kcal,
          proteinG: v.protein,
          carbsG: v.carbs,
          fatG: v.fat,
          alcoholG: v.alcohol ?? null, // F27.5: the five values go together
          ...(micros ? { micros } : {}), // ADR 0041: the item's micros following the kcal it shows
          ...(it.nova ? { nova: novaSent(it.nova) } : {}), // ADR 0042 row 19: `{group, source}` as the estimate gave it; a source not read goes as null (N17)
          ...(p && size !== null && count !== null ? { portion: { name: p.name, grams: p.unit === "g" ? size : null, ml: p.unit === "ml" ? size : null }, count } : {}),
        });
        saved++;
        done.add(it.id);
      } catch (e) {
        const err = writeError(e, f, v.unit);
        // PO2: a server 400 `amount` while the size field is the one being edited reads as the size word
        if (err.fields.amount && it.portion && it.sizeEdited) {
          const { amount: _amount, ...rest } = err.fields;
          void _amount;
          patch(it.id, { open: true, errors: rest, sizeError: sizeRangeText(it.portion), general: err.general });
        } else patch(it.id, { open: true, errors: err.fields, general: err.general });
      }
    }
    setBusy(false);
    setItems((cur) => cur.filter((i) => !done.has(i.id)));
    if (saved > 0) ctx.onChanged();
    const cumulative = savedBefore + saved;
    setSavedBefore(cumulative);
    if (done.size === checks.length) return onSaved(cumulative, slot);
    setPartial({ saved: cumulative });
  }

  // food.md §5 (F5 re-check): the short label beside Annuleren, so the capsule stays on one line (D65).
  const label = f("estimate.addShort", { n: items.length });

  return (
    <div className="fa-step fa-estimate" role="group" aria-labelledby="fa-est-h">
      <StepBar back={onBack} backLabel={f("food.method.DESCRIBE")} />
      <h3 id="fa-est-h" className="fa-steptitle">
        {f("estimate.confirmHeading")}
      </h3>
      <p className="fa-foot2">{f("estimate.confirmLead")}</p>
      {result.assumption && <p className="fa-foot2 fa-assume">{result.assumption}</p>}
      {result.dropped > 0 && (
        <div className="fa-dropped">
          <p className="fa-foot2">
            {names.length > 0
              ? names.length === 1
                ? f("estimate.droppedNamed.one", { name: joinedNames })
                : f("estimate.droppedNamed.other", { names: joinedNames })
              : rest === 1
                ? f("estimate.dropped.one")
                : f("estimate.dropped.other", { n: rest })}
          </p>
          {names.length > 0 && rest > 0 && <p className="fa-foot2">{rest === 1 ? f("estimate.dropped.one") : f("estimate.dropped.other", { n: rest })}</p>}
          <span className="fa-verbs">
            {names.length > 0 ? (
              names.slice(0, 3).map((name, i) => (
                <button key={i} type="button" className="wk-textbtn fa-verb" onClick={() => addOwn(name)}>
                  {f("estimate.addOwn", { name })}
                </button>
              ))
            ) : (
              <button type="button" className="wk-textbtn fa-verb" onClick={() => addOwn()}>
                {f("estimate.addOwnPlain")}
              </button>
            )}
          </span>
        </div>
      )}
      {partial && (
        <p className="fa-state" role="status">
          {f("estimate.partial", { saved: partial.saved, total })}
        </p>
      )}
      <SlotPicker id="fa-est-slot" value={slot} onChange={setSlot} missing={slotMissing && slot === null} />
      {items.length === 0 ? (
        <p className="fa-state">
          {f("estimate.empty")}
          <span className="fa-verbs">
            <button type="button" className="wk-textbtn fa-verb" onClick={onBack}>
              {f("estimate.again")}
            </button>
            <button type="button" className="wk-textbtn fa-verb" onClick={() => onQuick()}>
              {f("food.search.toQuick")}
            </button>
          </span>
        </p>
      ) : (
        <>
          <ul className="fa-items" aria-labelledby="fa-est-h">
            {items.map((it) => {
              const v = inputOf(it.form);
              const name = it.form.name.trim() || f("food.entry.unnamed");
              const amount = v.amount !== null && !Number.isNaN(v.amount) ? amountText(f, w, v.amount, it.form.unit) : "";
              const p = it.portion;
              const count = p ? countOf(p.countText) : null;
              const word = p ? portions.word(p.name, count ?? 2) : "";
              const spokenCount = p && count !== null ? `${portions.countText(p.name, count, numField(count))}, ` : "";
              const kcal = v.kcal !== null && !Number.isNaN(v.kcal) ? nb(f("food.kcal", { n: kcalN(v.kcal) })) : "";
              const protein = v.protein !== null && !Number.isNaN(v.protein) ? f("food.part.protein", { g: gramsN(v.protein) }) : null;
              const alcohol = v.alcohol != null && v.alcohol > 0 ? f("food.part.alcohol", { g: alcoholN(v.alcohol) }) : null; // F27.6: only above 0
              const chip = chipOf(it.nova, N); // ADR 0042 N19: read-only, inline at the end of the note line, part of the spoken line
              const noteLine = nb([amount, protein, alcohol, it.fromProduct ? t.photo.words["estimate.fromProduct"] : null].filter(Boolean).join(" · "));
              const note = (
                <>
                  {noteLine}
                  {noteLine && chip && " "}
                  {chip && <NovaChip chip={chip} />}
                </>
              );
              return (
                <li key={it.id} className="fa-item" data-open={it.open || undefined}>
                  <div className="fa-itemhead">
                    <span className="ui-sr">{`${name}, ${spokenCount}${amount}, ${kcal}, ${f("food.entry.note.ESTIMATE")}${it.fromProduct ? `, ${t.photo.words["estimate.fromProduct"]}` : ""}${chip ? `, ${chip.spoken}` : ""}`}</span>
                    <p className="fa-itemname" aria-hidden="true">
                      <span>{name}</span>
                      <span className="fa-itemkcal num">{kcal}</span>
                    </p>
                    {p ? (
                      <div className="fa-itemcount">
                        <CountStepper id={`fa-it${it.id}-count`} label={`${word} ${name}`} value={p.countText} count={count} max={maxCount(sizeOf(p) ?? 1)} valueText={portions.countText(p.name, count ?? 2, p.countText)} word={word} onText={(text) => setCount(it.id, text)} onStep={(dir) => step(it.id, dir)} />
                        <p className="fa-itemline" aria-hidden="true">
                          {note}
                        </p>
                      </div>
                    ) : (
                      <p className="fa-itemline" aria-hidden="true">
                        {note}
                      </p>
                    )}
                  </div>
                  {it.open && (
                    <div className="fa-itemfields">
                      <NutritionFields idp={`fa-it${it.id}`} form={it.form} onChange={(form) => setForm(it.id, form)} errors={it.errors} amount={!p} alcohol={it.alcoholField} />
                      {p && (
                        <PortionFields
                          idp={`fa-it${it.id}`}
                          list={portions.list}
                          name={p.name}
                          unit={p.unit}
                          sizeText={p.sizeText}
                          error={it.sizeError}
                          onName={(n) => update(it.id, (cur) => (cur.portion ? { ...cur, portion: { ...cur.portion, name: n } } : cur))}
                          onUnit={(u) => update(it.id, (cur) => (cur.portion ? { ...cur, portion: { ...cur.portion, unit: u }, form: { ...cur.form, unit: u } } : cur))}
                          onSize={(text) => setSize(it.id, text)}
                        />
                      )}
                    </div>
                  )}
                  {/* ADR 0041 section 8: collapsed block; while editing it follows the fields (after them), else right under the item */}
                  <MicrosItemBlock micros={microsOf(it)} />
                  {p && it.errors.amount && (
                    <p className="fa-err" role="alert">
                      {it.errors.amount}
                    </p>
                  )}
                  {it.general && (
                    <p className="fa-err" role="alert">
                      {it.general}
                    </p>
                  )}
                  <div className="fa-itemverbs">
                    {!it.open && (
                      <button type="button" className="wk-textbtn fa-verb" aria-label={`${f("estimate.edit")}: ${name}`} onClick={() => patch(it.id, { open: true })}>
                        {f("estimate.edit")}
                      </button>
                    )}
                    <button type="button" className="wk-textbtn fa-verb" aria-label={`${f("estimate.remove")}: ${name}`} onClick={() => setItems((cur) => cur.filter((x) => x.id !== it.id))}>
                      {f("estimate.remove")}
                    </button>
                  </div>
                </li>
              );
            })}
          </ul>
          <div className="fa-commit">
            <button type="button" className="ui-btn2" disabled={busy} onClick={onBack}>
              {f("food.cancel")}
            </button>
            <button type="button" className="wk-primary" disabled={busy} onClick={() => void commit()}>
              {busy && <Spinner />}
              {label}
            </button>
          </div>
        </>
      )}
    </div>
  );
}
