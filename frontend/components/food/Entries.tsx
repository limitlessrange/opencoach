"use client";

import { useEffect, useRef, useState } from "react";
import { Segmented } from "@/components/ui/Segmented";
import { ApiError, deleteFoodEntry, estimateMacros, getFoodBarcode, patchFoodEntry, type FoodEntry, type FoodEntryPatch, type FoodSlot, type FoodUnit, type MacroEstimate } from "@/lib/api";
import type { FoodKey } from "@/lib/foodWords";
import {
  amountText,
  alcoholN,
  countField,
  entryMacroNote,
  gramsN,
  kcalOrDash,
  numField,
  offErrorKey,
  parseDecimal,
  previewText,
  productNutrition,
  upperFirst,
  validateNutrition,
  validationLines,
  writeError,
  nb,
  type FoodField,
} from "@/lib/food";
import { countBad, maxCount, portionSize } from "@/lib/portions";
import { CountStepper } from "./CountStepper";
import { useDescribeAvailable } from "./DescribePane";
import { Attribution, Field, Nums, SlotPicker, Spinner } from "./FoodBits";
import { MicrosItemBlock } from "./Micros";
import { NovaChip, NovaField, useNovaChip } from "./Nova";
import { novaEditable, novaPatch, novaSelected } from "@/lib/nova";
import { formOf, hasAlcohol, inputOf, NutritionFields, type NutritionForm } from "./NutritionFields";
import { amountBaseOf, countOf, followAmount, formWithCount, nutritionEdited, perOf, steppedText, type AmountBase, type Per } from "./portionForm";
import { useF } from "./useF";
import { usePortions } from "./usePortions";

/** Name of an entry: a nameless QUICK says food.entry.unnamed. */
export const entryName = (f: ReturnType<typeof useF>["f"], e: FoodEntry): string => e.name.trim() || f("food.entry.unnamed");

type Note = "ESTIMATE" | "PLANNED" | "MEALIE" | "GARMIN" | "OWN";
const NOTED: readonly string[] = ["ESTIMATE", "PLANNED", "MEALIE", "GARMIN", "OWN"];

/** Line 2 of a row: OFF brand, the source note of ESTIMATE / PLANNED / MEALIE / GARMIN / OWN (F28.6e), nothing for QUICK. */
export function sourceLine(f: ReturnType<typeof useF>["f"], e: FoodEntry): string | null {
  if (e.source === "OFF") return e.brand;
  if (e.fixedMealId) return f("food.entry.note.FIXED"); // F15.6
  return NOTED.includes(e.source) ? f(`food.entry.note.${e.source as Note}`) : null;
}

/** Line 2 with the F19.2 marker (alleen calorieën / vet onbekend) joined by " · "; `marked` false for entries that do not count. */
export function entryLine(f: ReturnType<typeof useF>["f"], e: FoodEntry, marked = true): string | null {
  const joined = [sourceLine(f, e), marked ? entryMacroNote(f, e) : null].filter(Boolean).join(" · ");
  return joined || null;
}

/** A QUICK entry's amount is the client's placeholder (1 serving, F1.4): it is never shown as if it were real. */
function amountOf(f: ReturnType<typeof useF>["f"], w: ReturnType<typeof useF>["w"], e: FoodEntry): string {
  return e.source === "QUICK" ? "" : amountText(f, w, e.amount, e.unit);
}

/** One row of the day's log: one button (opens the editor); name | amount | kcal on the page's shared column set. */
export function EntryRow({ entry, onOpen, focusOnMount = false }: { entry: FoodEntry; onOpen: () => void; focusOnMount?: boolean }) {
  const { f, w } = useF();
  const portions = usePortions();
  const button = useRef<HTMLButtonElement>(null);
  // after Opslaan or Annuleren the focus returns to the row that was opened (food.md 12)
  useEffect(() => {
    if (focusOnMount) button.current?.focus();
  }, [focusOnMount]);
  const name = entryName(f, entry);
  // ADR 0030: "4 plakjes" for an entry that counts a portion
  const amount = entry.portion && entry.count ? portions.countText(entry.portion.name, entry.count, countField(entry.count)) : amountOf(f, w, entry);
  const kcal = kcalOrDash(f, entry.kcal);
  const line = entryLine(f, entry);
  const chip = useNovaChip(entry.source === "GARMIN" ? null : entry.nova); // ADR 0042: never on a Garmin row; an unknown source draws none
  const spoken = [name, amount, kcal, entry.source !== "OFF" ? sourceLine(f, entry) : null, entryMacroNote(f, entry), chip?.spoken].filter(Boolean).join(", ");
  return (
    <li className="fd-entry">
      <button ref={button} type="button" className="fd-entrybtn" aria-label={`${spoken}. ${f("food.edit.title")}`} onClick={onOpen}>
        <span className="fd-ename" aria-hidden="true">
          {name}
        </span>
        <span className="fd-eamt" aria-hidden="true">
          {amount}
        </span>
        <span className="fd-ekcal num" aria-hidden="true">
          {kcal}
        </span>
        {(line || chip) && (
          <span className="fd-eline" aria-hidden="true">
            {line}
            {line && chip && " "}
            {chip && <NovaChip chip={chip} />}
          </span>
        )}
      </button>
    </li>
  );
}

type Errors = Partial<Record<FoodField, string>>;

/** The entry's nutrition at another count of its portion (proportional; the server recomputes on save). */
function offScaled(e: FoodEntry, count: number | null): { kcal: number | null; protein: number | null; carbs: number | null; fat: number | null; alcohol: number | null } {
  const from = e.count && e.count > 0 ? e.count : 1;
  const to = count ?? from;
  const s = (v: number | null | undefined) => (v === null || v === undefined ? null : (v * to) / from);
  return { kcal: s(e.kcal), protein: s(e.proteinG), carbs: s(e.carbsG), fat: s(e.fatG), alcohol: s(e.alcoholG) };
}

const MACRO_FIELDS = { proteinG: "protein", carbsG: "carbs", fatG: "fat", alcoholG: "alcohol" } as const;
type MacroKey = (typeof MACRO_FIELDS)[keyof typeof MACRO_FIELDS];

/** ADR 0022 F32.1: a counted QUICK or ESTIMATE entry with an unknown protein, carbs or fat (a nameless QUICK has nothing to send). */
function macrosEstimable(e: FoodEntry): boolean {
  if (e.source !== "QUICK" && e.source !== "ESTIMATE") return false;
  if (e.hidden || e.invalid || !e.name.trim()) return false;
  return e.proteinG === null || e.carbsG === null || e.fatG === null;
}

/** F32.6: the answer's `filled` fields written into the form, except the ones typed in since the editor opened. */
function withMacroFill(form: NutritionForm, answer: MacroEstimate, typed: ReadonlySet<MacroKey>): NutritionForm {
  const next = { ...form };
  for (const key of answer.filled) {
    const field = MACRO_FIELDS[key];
    if (!typed.has(field)) next[field] = numField(answer[key]);
  }
  return next;
}

/** F32.5: the words of a refused fill; the editor's own line, never `error.ESTIMATE_FAILED` ("beschrijf het anders"). */
const FILL_ERRORS: Record<string, FoodKey> = {
  ESTIMATE_FAILED: "food.entry.estimateFailed",
  COACH_DISABLED: "error.COACH_DISABLED",
  COACH_UNAVAILABLE: "error.COACH_UNAVAILABLE",
  ESTIMATE_DAILY_LIMIT: "error.ESTIMATE_DAILY_LIMIT",
  MACROS_NOT_ESTIMATED: "error.MACROS_NOT_ESTIMATED",
  MACROS_KNOWN: "error.MACROS_KNOWN",
};
/** ESTIMATE_FAILED and MODEL_BUSY keep the link for a retry; every other code removes it. */
const FILL_RETRY = ["ESTIMATE_FAILED", "MODEL_BUSY"];

/** The OFF product of an entry last used in servings: unit, servingG and label come from the cache, never guessed (F12.2). */
type Product = { state: "loading" } | { state: "ready"; unit: "g" | "ml"; servingG: number | null } | { state: "error"; text: string };

/** food.md 6: the row expands in place into the form; one open at a time (the page keeps `openId`). */
export function EntryEditor({
  entry,
  onClose,
  onSaved,
  onDeleted,
  onGone,
}: {
  entry: FoodEntry;
  onClose: () => void;
  onSaved: () => void;
  onDeleted: (entry: FoodEntry) => void;
  onGone: (entry: FoodEntry) => void;
}) {
  const { f, w, t, lang } = useF();
  const recipe = entry.source === "PLANNED" || entry.source === "MEALIE";
  const quick = entry.source === "QUICK";
  // F28.6e: an OWN entry's editor is the product editor (amount, portion), computed from its snapshot like OFF from the cache
  const offRecompute = (entry.source === "OFF" || entry.source === "OWN") && entry.per100 !== null;
  const needsProduct = offRecompute && entry.unit === "serving";
  const [form, setForm] = useState<NutritionForm>(() => formOf({ ...entry, kcal: entry.kcal }));
  const [opened] = useState<NutritionForm>(() => formOf({ ...entry, kcal: entry.kcal })); // what the stored entry says (ADR 0041: the micros block hides while this differs)
  // ADR 0030: an ESTIMATE or OFF entry that counts a portion shows and edits the count; a count-only change is a PATCH with `count` alone
  const pSize = entry.portion ? portionSize(entry.portion) : null;
  const portioned = pSize !== null && !!entry.count && entry.count > 0 && (entry.source === "ESTIMATE" || entry.source === "OFF" || entry.source === "OWN");
  const portions = usePortions();
  // M2: the texts open with at most 2 decimals; an untouched text stands for the STORED value (moving an entry never changes its size)
  const openedCount = countField(entry.count ?? 1);
  const openedAmount = countField(entry.amount);
  const [countText, setCountText] = useState(openedCount);
  const [per, setPer] = useState<Per>(() => perOf(formOf({ ...entry, kcal: entry.kcal }), entry.count && entry.count > 0 ? entry.count : 1));
  const [touched, setTouched] = useState(false); // the person typed a name or nutrition of their own
  const countUntouched = countText === openedCount;
  const count = countUntouched ? (entry.count ?? 1) : countOf(countText);
  const stepTo = (text: string) => {
    setCountText(text);
    const n = countOf(text);
    if (n !== null && pSize) setForm((cur) => formWithCount(cur, per, pSize.size, n));
  };
  const editNutrition = (next: NutritionForm) => {
    if (nutritionEdited(form, next)) {
      setTouched(true); // only typed nutrition counts as "the person typed nutrition"
      if (count !== null) setPer(perOf(next, count));
    }
    setForm(next);
  };
  const [slot, setSlot] = useState<FoodSlot>(entry.slot);
  // ADR 0042 section 8: the NOVA option chosen here (1..4, null = Onbekend); it opens as the stored group and is a PATCH key only when it differs
  const [novaChoice, setNovaChoice] = useState<number | null>(() => novaSelected(entry.nova));
  const novaShown = novaEditable(entry.source);
  const [servings, setServings] = useState(openedAmount);
  const [amountTextValue, setAmountText] = useState(openedAmount);
  const [unit, setUnit] = useState<FoodUnit>(entry.unit);
  const [product, setProduct] = useState<Product | null>(needsProduct ? { state: "loading" } : null);
  const [errors, setErrors] = useState<Errors>({});
  const [general, setGeneral] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const well = useRef<HTMLDivElement>(null);

  // ADR 0022 F32 / D96: "Laat de coach schatten" fills the empty macro fields; nothing is stored until Opslaan
  const canDescribe = useDescribeAvailable();
  const [fillLink, setFillLink] = useState<"idle" | "busy" | "gone">("idle");
  const [filledLine, setFilledLine] = useState(false);
  const typed = useRef<Set<MacroKey>>(new Set()); // macro fields the person typed in since the editor opened (read in the answer's handler)
  const [alcoholFilled, setAlcoholFilled] = useState(false);
  const fillable = macrosEstimable(entry) && canDescribe;
  // Issue 26: an entry whose amount and nutrition are both typed (not QUICK, a product, a recipe or a counted portion: those have their own amount
  // rules) scales kcal and macros with a typed amount, from the stored values or the nutrition typed (or filled) last.
  const amountScales = !quick && !recipe && !offRecompute && !portioned;
  const scaleBase = useRef<AmountBase | null>(
    amountScales && entry.amount > 0 ? { amount: entry.amount, unit: entry.unit, kcal: entry.kcal, protein: entry.proteinG, carbs: entry.carbsG, fat: entry.fatG, alcohol: entry.alcoholG ?? null } : null,
  );
  const onFields = (next: NutritionForm) => {
    for (const k of Object.values(MACRO_FIELDS) as MacroKey[]) if (next[k] !== form[k]) typed.current.add(k);
    if (portioned) editNutrition(next);
    else if (amountScales && next.amount !== form.amount) setForm(followAmount(next, scaleBase.current));
    else {
      if (amountScales && nutritionEdited(form, next)) scaleBase.current = amountBaseOf(next, scaleBase.current);
      setForm(next);
    }
  };
  // F33.1: where the focus goes after an answer, applied once the editor has re-rendered (the link may unmount, a field may appear)
  const errorLine = useRef<HTMLParagraphElement>(null);
  const [focusedError, setFocusedError] = useState<string | null>(null); // the error that took the focus: read by that, so it is no alert too (#191)
  const [focusAfter, setFocusAfter] = useState<{ n: number; id: string } | null>(null);
  useEffect(() => {
    if (!focusAfter) return;
    (focusAfter.id === "error" ? errorLine.current : document.getElementById(focusAfter.id))?.focus();
  }, [focusAfter]);
  // the latest render's view of the form, for the async answer (the fields stayed editable meanwhile); set after commit, never during render
  const apply = useRef<(answer: MacroEstimate) => void>(() => undefined);
  useEffect(() => {
    apply.current = (answer) => {
      const next = withMacroFill(form, answer, typed.current);
      if (amountScales) scaleBase.current = amountBaseOf(next, scaleBase.current); // the filled values scale with a later amount too (as F28.7d)
      const first = answer.filled.map((k) => MACRO_FIELDS[k]).find((k) => !typed.current.has(k));
      if (answer.filled.includes("alcoholG") && !typed.current.has("alcohol")) setAlcoholFilled(true);
      setFilledLine(true);
      setGeneral(null);
      setFillLink("gone");
      editNutrition(next);
      if (first) setFocusAfter((cur) => ({ n: (cur?.n ?? 0) + 1, id: `fe-${first}` }));
    };
  });
  async function fillMacros() {
    if (fillLink === "busy" || busy) return; // aria-disabled, not disabled: the link keeps its focus (F33.1a)
    setFillLink("busy");
    setGeneral(null);
    try {
      const answer = await estimateMacros(entry.id, lang);
      apply.current(answer); // read after the await: the latest render's closure
    } catch (e) {
      const code = e instanceof ApiError ? e.code : null;
      if (e instanceof ApiError && code === "ENTRY_NOT_FOUND") return onGone(entry);
      // an older server has no route: 404 without a code removes the link, silently (F32.5)
      if (e instanceof ApiError && e.status === 404 && code === null) return setFillLink("gone");
      const text = code === "MODEL_BUSY" ? w("error.MODEL_BUSY") : f((code && FILL_ERRORS[code]) || "food.entry.estimateFailed");
      setGeneral(text);
      const removed = !!code && !FILL_RETRY.includes(code) && !!FILL_ERRORS[code];
      setFillLink(removed ? "gone" : "idle");
      // F33.1 (d): a removed link takes the focus to the error line; a kept link keeps it
      setFocusedError(removed ? text : null);
      if (removed) setFocusAfter((cur) => ({ n: (cur?.n ?? 0) + 1, id: "error" }));
    }
  }
  const fillAfter = fillable ? (
    <>
      {fillLink !== "gone" && (
        <span className="fa-verbs">
          <button type="button" className="wk-textbtn fa-verb" aria-disabled={fillLink === "busy" || busy || undefined} onClick={() => void fillMacros()}>
            <span aria-live="polite">{fillLink === "busy" ? f("estimate.working") : f("food.search.estimate")}</span>
          </button>
        </span>
      )}
      <p className="fa-foot2" role="status">
        {filledLine ? f("food.entry.estimated") : ""}
      </p>
    </>
  ) : undefined;

  useEffect(() => {
    if (!needsProduct || !entry.productCode) return;
    let live = true;
    getFoodBarcode(entry.productCode).then(
      (p) => {
        if (!live) return;
        setProduct({ state: "ready", unit: p.unit, servingG: p.servingG });
        // no serving size any more: the only offered unit is the product's, so the state must not stay "serving"
        if (p.servingG === null) setUnit(p.unit);
      },
      (e: unknown) => live && setProduct({ state: "error", text: f(offErrorKey(e)) }),
    );
    return () => {
      live = false;
    };
  }, [needsProduct, entry.productCode, f]);

  // opening the delete confirm moves the focus into it (food.md 12)
  useEffect(() => {
    if (confirming) well.current?.focus();
  }, [confirming]);

  // the product's own unit (g or ml) and serving weight: from the entry (unit g|ml) or from the loaded product (unit serving)
  const productUnit: "g" | "ml" | null = product?.state === "ready" ? product.unit : entry.unit === "serving" ? null : entry.unit;
  const servingG = product?.state === "ready" ? product.servingG : entry.servingG;
  const amountUntouched = amountTextValue === openedAmount && unit === entry.unit;
  const amount = amountUntouched ? entry.amount : parseDecimal(amountTextValue);
  const amountOk = amount !== null && !Number.isNaN(amount);
  const nutrition = offRecompute && amountOk && productUnit ? productNutrition(entry.per100 as NonNullable<FoodEntry["per100"]>, amount, unit, servingG) : null;
  const unitOptions: { value: string; label: string }[] = productUnit
    ? [{ value: productUnit, label: f(`food.unit.${productUnit}`) }, ...(servingG !== null ? [{ value: "serving", label: f("food.unit.serving") }] : [])]
    : [];

  // F19.2: the recipe's numbers scaled linearly by the stepper (entry value x new servings / saved servings); the server stays authoritative
  const servingsUntouched = servings === openedAmount;
  const typedServings = servingsUntouched ? entry.amount : parseDecimal(servings);
  const toServings = typedServings === null || Number.isNaN(typedServings) ? entry.amount : typedServings;
  const scaleBy = (v: number | null) => (v === null ? null : entry.amount > 0 ? (v * toServings) / entry.amount : v);
  const recipePreview = recipe ? previewText(f, { kcal: scaleBy(entry.kcal), protein: scaleBy(entry.proteinG), carbs: scaleBy(entry.carbsG), fat: scaleBy(entry.fatG), alcohol: scaleBy(entry.alcoholG ?? null) }) : "";

  const step = (d: number) => {
    const n = parseDecimal(servings);
    const cur = n === null || Number.isNaN(n) ? 1 : n;
    setServings(numField(Math.min(20, Math.max(0.5, Math.round((cur + d * 0.5) * 2) / 2))));
  };

  async function save() {
    let patch: FoodEntryPatch;
    let checkUnit: FoodUnit = unit;
    setGeneral(null);
    if (portioned && pSize) {
      if (!countUntouched && countBad(count, pSize.size)) return setErrors(validationLines({ amount: true }, f, pSize.unit));
      checkUnit = pSize.unit;
      const renamed = form.name.trim() !== entry.name.trim();
      if (entry.source === "ESTIMATE" && (touched || renamed)) {
        const v = inputOf(form);
        const bad = validateNutrition({ ...v, amount: (count as number) * pSize.size, unit: pSize.unit });
        if (Object.keys(bad).length > 0) return setErrors(validationLines(bad, f, pSize.unit));
        // PO2: nutrition goes along only when the person typed it; a rename sends name + count (the server keeps the unrounded values)
        patch = touched ? { name: v.name, kcal: v.kcal, proteinG: v.protein, carbsG: v.carbs, fatG: v.fat, alcoholG: v.alcohol ?? null, count: count as number, slot } : { name: v.name, count: count as number, slot };
      } else {
        patch = { count: count as number, slot }; // the server scales the nutrition to the new count and reuses the grams per portion
      }
    } else if (recipe) {
      const n = servingsUntouched ? entry.amount : parseDecimal(servings);
      if (n === null || Number.isNaN(n) || (!servingsUntouched && (n < 0.5 || n > 20))) return setErrors({ amount: f("error.INVALID_NUTRITION.amountServing") });
      patch = { servings: n, slot };
      checkUnit = "serving";
    } else if (offRecompute) {
      if (product?.state === "error") {
        patch = { slot }; // no unit to recompute with: only the slot can move
      } else {
        const bad = validateNutrition({ name: entry.name, amount: amountOk ? amount : null, unit, kcal: 0, protein: null, carbs: null, fat: null });
        if (bad.amount) return setErrors(validationLines({ amount: true }, f, unit));
        patch = { amount: amount as number, unit, slot };
      }
    } else {
      // QUICK / ESTIMATE: kcal and all three macros go together, an emptied macro is unknown (F12.3); QUICK has no amount (F1.4)
      // an untouched amount is the stored one: its text opens rounded to 1 decimal (0,25 -> 0,3; 0,04 -> 0), moving an entry never changes its size
      const sizeUntouched = form.amount === opened.amount && form.unit === opened.unit;
      const typed = inputOf(form);
      const v = quick ? { ...typed, amount: 1, unit: "serving" as const } : sizeUntouched ? { ...typed, amount: entry.amount } : typed;
      const bad = validateNutrition(v);
      if (Object.keys(bad).length > 0) return setErrors(validationLines(bad, f, v.unit));
      patch = { name: v.name, ...(quick ? {} : { amount: v.amount as number, unit: v.unit }), kcal: v.kcal, proteinG: v.protein, carbsG: v.carbs, fatG: v.fat, alcoholG: v.alcohol ?? null, slot };
      checkUnit = v.unit;
    }
    // ADR 0042 row 10: `nova` goes only when the choice differs from the stored group (`{group: n}`, or `{group: null}` for Onbekend); never `{}`
    const nova = novaShown ? novaPatch(entry.nova, novaChoice) : null;
    if (nova) patch = { ...patch, nova };
    setErrors({});
    setBusy(true);
    try {
      await patchFoodEntry(entry.id, patch);
      onSaved();
    } catch (e) {
      const err = writeError(e, f, checkUnit);
      if (err.gone) return onGone(entry);
      setErrors(err.fields);
      setGeneral(err.general);
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    setBusy(true);
    setGeneral(null);
    try {
      await deleteFoodEntry(entry.id);
      onDeleted(entry);
    } catch (e) {
      const err = writeError(e, f, entry.unit);
      if (err.gone) return onGone(entry);
      setGeneral(err.general);
      setConfirming(false);
    } finally {
      setBusy(false);
    }
  }

  const microsShown =
    form.amount === opened.amount &&
    form.kcal === opened.kcal &&
    form.unit === opened.unit &&
    amountTextValue === openedAmount &&
    unit === entry.unit &&
    servings === openedAmount;
  const name = entryName(f, entry);
  return (
    <li className="fd-entry fd-editing">
      <form
        className="fd-editor"
        aria-label={`${f("food.edit.title")}: ${name}`}
        noValidate
        onSubmit={(e) => {
          e.preventDefault();
          void save();
        }}
      >
        <h3 className="fa-steptitle">{f("food.edit.title")}: {name}</h3>
        {portioned && pSize && entry.portion ? (
          <>
            <Field id="fe-count" label={portions.p("portion.countLabel")} error={errors.amount ?? null}>
              <CountStepper
                id="fe-count"
                label={`${portions.word(entry.portion.name, count ?? 2)} ${name}`}
                value={countText}
                count={count}
                max={maxCount(pSize.size)}
                untouched={countUntouched}
                valueText={portions.countText(entry.portion.name, count ?? 2, countText)}
                word={portions.word(entry.portion.name, count ?? 2)}
                onText={stepTo}
                onStep={(dir) => stepTo(steppedText(countText, dir, maxCount(pSize.size)))}
              />
            </Field>
            <p className="fa-foot3">{nb(portions.p(pSize.unit === "g" ? "portion.grams" : "portion.ml", { grams: numField(pSize.size), ml: numField(pSize.size), portion: portions.word(entry.portion.name, 1) }))}</p>
            {entry.source === "ESTIMATE" ? (
              <NutritionFields idp="fe" form={form} onChange={onFields} errors={errors} alcohol={hasAlcohol(entry) || alcoholFilled} after={fillAfter} />
            ) : (
              <>
                <p className="fa-preview">
                  <Nums text={previewText(f, offScaled(entry, count))} />
                </p>
                {entry.source === "OFF" && <Attribution code={entry.productCode ?? undefined} />}
              </>
            )}
          </>
        ) : recipe ? (
          <>
            <Field id="fe-servings" label={f("food.edit.servings")} error={errors.amount ?? null}>
              <div className="cs-stepper fa-stepper">
                <button type="button" aria-label={`${f("food.edit.servings")}: ${t.week.extra.less}`} onClick={() => step(-1)}>
                  −
                </button>
                <input id="fe-servings" inputMode="decimal" value={servings} aria-invalid={errors.amount ? true : undefined} aria-describedby={errors.amount ? "fe-servings-err" : undefined} onChange={(e) => setServings(e.target.value)} />
                <button type="button" aria-label={`${f("food.edit.servings")}: ${t.week.extra.more}`} onClick={() => step(1)}>
                  +
                </button>
              </div>
            </Field>
            {recipePreview && (
              <p className="fa-preview">
                <Nums text={recipePreview} />
              </p>
            )}
            <p className="fa-foot2">{f("food.edit.recipeNote")}</p>
          </>
        ) : offRecompute ? (
          <>
            {product?.state === "loading" && (
              <p className="fa-working" role="status">
                <Spinner />
                {f("food.barcode.looking")}
              </p>
            )}
            {product?.state === "error" && <p className="fa-err">{product.text}</p>}
            {productUnit && (
              <Field id="fe-amount" label={f("food.amount.title")} error={errors.amount ?? null}>
                <div className="fa-amountrow">
                  <input id="fe-amount" inputMode="decimal" value={amountTextValue} aria-invalid={errors.amount ? true : undefined} aria-describedby={errors.amount ? "fe-amount-err" : undefined} onChange={(e) => setAmountText(e.target.value)} />
                  {unitOptions.length === 1 && <span className="fa-unitstatic">{unitOptions[0].label}</span>}
                  {unitOptions.length > 1 && (
                    <Segmented
                      legend={f("food.amount.title")}
                      hideLegend
                      name={`fe-unit-${entry.id}`}
                      className="wk-seg fa-unit"
                      value={unit}
                      onChange={(v) => {
                        const next = v as FoodUnit;
                        setUnit(next);
                        setAmountText(numField(next === "serving" ? 1 : 100));
                      }}
                      options={unitOptions}
                    />
                  )}
                </div>
              </Field>
            )}
            {nutrition && (
              <p className="fa-preview">
                <Nums text={previewText(f, nutrition)} />
              </p>
            )}
            {entry.source === "OFF" && <Attribution code={entry.productCode ?? undefined} />}
          </>
        ) : (
          <>
            <NutritionFields idp="fe" form={form} onChange={onFields} errors={errors} amount={!quick} nameHint={quick} alcohol={hasAlcohol(entry) || alcoholFilled} after={fillAfter} />
            {entry.source === "OFF" && <Attribution code={entry.productCode ?? undefined} />}
          </>
        )}
        <SlotPicker id="fe-slot" value={slot} onChange={setSlot} missing={false} />
        {/* ADR 0042 section 8: the NOVA group after the nutrition fields and the slot picker (N21), before the vitamins and minerals; none for a GARMIN entry */}
        {novaShown && <NovaField id={`fe-nova-${entry.id}`} stored={entry.nova} value={novaChoice} onPick={setNovaChoice} busy={busy} />}
        {/* ADR 0041 section 8: the entry's vitamins and minerals after every editable control, read-only (never typed by hand, never on the PATCH).
            Hidden while the amount, kcal or unit in the editor differ from the stored entry: the stored values no longer describe what is typed
            (the server scales them on save). */}
        {microsShown && <MicrosItemBlock micros={entry.micros} />}
        {general && (
          <p className="fa-err" role={general === focusedError ? undefined : "alert"} tabIndex={-1} ref={errorLine}>
            {general}
          </p>
        )}
        {/* ADR 0028 item 12 / D49: the inline editor sits on the day page under its one ink "Eten toevoegen", so its
            commit is the outline capsule and Annuleren the plain verb (no second ink button on the page). */}
        <div className="fa-commit">
          <button type="button" className="wk-textbtn wk-flush" disabled={busy} onClick={onClose}>
            {f("food.cancel")}
          </button>
          <button type="submit" className="wk-outline" disabled={busy || product?.state === "loading"}>
            {busy && !confirming && <Spinner />}
            {f("food.save")}
          </button>
        </div>
        <div className="fd-delete">
          {confirming ? (
            <div ref={well} tabIndex={-1} role="group" className="fd-deletewell" aria-label={f("food.edit.deleteConfirm", { name })}>
              <p className="fd-deleteq">{f("food.edit.deleteConfirm", { name })}</p>
              <p className="fa-foot2">{f("food.edit.deleteNote")}</p>
              <div className="fa-commit">
                <button type="button" className="ui-btn2" disabled={busy} onClick={() => setConfirming(false)}>
                  {f("food.cancel")}
                </button>
                <button type="button" className="wk-outline" disabled={busy} onClick={() => void remove()}>
                  {busy && <Spinner />}
                  {f("food.edit.delete")}
                </button>
              </div>
            </div>
          ) : (
            <button type="button" className="wk-textbtn wk-del fd-deleteverb" disabled={busy} onClick={() => setConfirming(true)}>
              {f("food.edit.delete")}
            </button>
          )}
        </div>
      </form>
    </li>
  );
}

/**
 * A Garmin Connect item (food.md 7): a disclosure that shows its macros and "Verbergen" / "Tonen". Never a button to the editor
 * (read-only). An `invalid` item (S1 refused it, F11) carries food.garmin.invalidNote and never has a verb, hidden or not.
 */
export function GarminRow({ entry, verb, onToggle, counts = false }: { entry: FoodEntry; verb: "hide" | "show" | null; onToggle: (entry: FoodEntry, hidden: boolean) => Promise<boolean>; counts?: boolean }) {
  const { f, w } = useF();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const name = entryName(f, entry);
  const amount = amountText(f, w, entry.amount, entry.unit);
  const kcal = kcalOrDash(f, entry.kcal);
  // `counts`: the item is part of the day's total (a GARMIN day), so a missing macro is said (F19.2); never for hidden or invalid items
  const macroNote = counts ? entryMacroNote(f, entry) : null;
  const note = entry.invalid ? f("food.garmin.invalidNote") : [f("food.entry.note.GARMIN"), macroNote].filter(Boolean).join(" · ");
  const shownVerb = entry.invalid ? null : verb;
  const parts = [
    entry.proteinG === null ? null : f("food.part.protein", { g: gramsN(entry.proteinG) }),
    entry.carbsG === null ? null : f("food.part.carbs", { g: gramsN(entry.carbsG) }),
    entry.fatG === null ? null : f("food.part.fat", { g: gramsN(entry.fatG) }),
    (entry.alcoholG ?? 0) > 0 ? f("food.part.alcohol", { g: alcoholN(entry.alcoholG ?? 0) }) : null,
  ].filter((p): p is string => p !== null);

  async function toggle() {
    setBusy(true);
    setFailed(false);
    const ok = await onToggle(entry, shownVerb === "hide");
    setBusy(false);
    if (!ok) setFailed(true);
  }

  return (
    <li className="fd-entry fd-garmin">
      <button type="button" className="fd-entrybtn" aria-expanded={open} aria-label={[name, amount, kcal, note].join(", ")} onClick={() => setOpen((o) => !o)}>
        <span className="fd-ename" aria-hidden="true">
          {name}
        </span>
        <span className="fd-eamt" aria-hidden="true">
          {amount}
        </span>
        <span className="fd-ekcal num" aria-hidden="true">
          {kcal}
        </span>
        <span className="fd-eline" aria-hidden="true">
          {note}
        </span>
      </button>
      {open && (
        <div className="fd-garmin-more">
          {parts.length > 0 && <p className="fa-foot2">{upperFirst(nb(f("food.macros.line", { protein: parts[0], carbs: parts[1], fat: parts[2], alcohol: parts[3] })))}</p>}
          {shownVerb && (
            <button type="button" className="wk-textbtn fa-verb" disabled={busy} onClick={() => void toggle()}>
              {shownVerb === "hide" ? f("food.garmin.hide") : f("food.garmin.show")}
            </button>
          )}
          {failed && (
            <p className="fa-err" role="alert">
              {f("food.saveFailed")} ·{" "}
              <button type="button" className="wk-textbtn fa-verb" onClick={() => void toggle()}>
                {f("food.saveRetry")}
              </button>
            </p>
          )}
        </div>
      )}
    </li>
  );
}
