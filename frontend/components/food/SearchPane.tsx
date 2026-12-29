"use client";

import { useEffect, useRef, useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import {
  ApiError,
  FOOD_RATE_LIMIT,
  getFoodBarcode,
  getFoodRecent,
  getFoodRecipes,
  getOwnProducts,
  postFoodEntry,
  PRODUCT_NOT_FOUND,
  QUERY_TOO_SHORT,
  searchFoodProducts,
  type FoodEntry,
  type FoodProduct,
  type FoodSlot,
  type FoodRecentItem,
  type FoodRecipe,
  type FoodUnit,
  type SavedMeal,
} from "@/lib/api";
import { rowLine, searchMeals } from "@/lib/savedMeals";
import { amountText, capCodePoints, codePoints, defaultAmount, isBarcodeQuery, kcalN, nb, mealFirst, type MealRow, numField, recentInput, MAX_QUERY, MIN_QUERY } from "@/lib/food";
import { spokenRange } from "@/lib/rangeText";
import { ownMatches } from "@/lib/ownProducts";
import { productLine } from "./AmountStep";
import { usePortions } from "./usePortions";
import { Attribution, SlotPicker, Spinner } from "./FoodBits";
import { RowNova } from "./Nova";
import type { AddContext } from "./addContext";
import type { NutritionForm } from "./NutritionFields";
import { useF } from "./useF";

/** What a tap in the search pane opens next. */
export type SearchPick =
  | { kind: "product"; product: FoodProduct; initial: { amount: number; unit: FoodUnit } }
  | { kind: "recipe"; recipe: FoodRecipe; servings: number }
  | { kind: "quick"; prefill: Partial<NutritionForm> }
  /** F28.6b: the own-product form; `barcode` = a typed barcode nothing knew, `name` = the person's own search words. */
  | { kind: "own"; prefill: { name?: string; barcode?: string } };

type Status = "idle" | "results" | "none" | "notFound" | "rateLimit" | "unavailable" | "tooShort";

/** A recent item as a product: OFF items carry per100 and productCode (F1.2); the product's unit is the entry's own g or ml. */
function recentProduct(r: FoodRecentItem, unit: "g" | "ml"): FoodProduct | null {
  if (r.productCode === null || r.per100 === null) return null;
  // only Open Food Facts' own group: a re-add posts source OFF and the server takes the product's, not one the person or the coach set
  const nova = r.nova?.source === "OFF" ? r.nova : null;
  return { code: r.productCode, name: r.name, brand: r.brand, per100: r.per100, servingG: null, servingLabel: null, unit, portion: r.portion ?? null, count: r.count ?? null, nova };
}

/**
 * An OWN recent item as a product (F28.3: listed only while the product exists, with the live name, brand and per100).
 * The live product from the own list wins: a recent item carries no barcode, and "Product aanpassen" from a product
 * built only from the recent item would save the product without its barcode (batch 4 review).
 */
function recentOwnProduct(r: FoodRecentItem, unit: "g" | "ml", own: readonly FoodProduct[]): FoodProduct | null {
  if (r.ownProductId == null || r.per100 === null) return null;
  const live = own.find((p) => p.ownProductId === r.ownProductId);
  if (live) return { ...live, portion: r.portion ?? live.portion, count: r.count ?? live.count };
  return { code: `own:${r.ownProductId}`, name: r.name, brand: r.brand, per100: r.per100, servingG: null, servingLabel: null, unit, portion: r.portion ?? null, count: r.count ?? null, source: "OWN", ownProductId: r.ownProductId };
}

/** Snel name for a product OFF knows no calories for (F12.1): the name, and the brand when there is one. */
const quickName = (p: { name: string; brand: string | null }): string => capCodePoints(p.brand ? `${p.name} (${p.brand})` : p.name, 120);

/** food.md 4.4: search on submit only, a typed 8-14 digit query is a barcode, recent items before any search. */
export function SearchPane({
  onPick,
  onEstimate,
  initialQuery = "",
  ctx,
  onPlusAdded,
  ownRev = 0,
  savedMeals = null,
  onPickMeal,
}: {
  /** D97 3: the saved meals when the server has them (null = an older server or none known): matching ones show above "Eigen producten". */
  savedMeals?: SavedMeal[] | null;
  onPickMeal?: (meal: SavedMeal) => void;
  /** F28.6d: bumped after an own product was saved, deleted or found gone, so the list is read again. */
  ownRev?: number;
  onPick: (pick: SearchPick) => void;
  /** F18: opens Beschrijven with the search words; absent = describing is unavailable. */
  onEstimate?: (text: string) => void;
  initialQuery?: string;
  /** F20: the panel's date and meal (the picker above "Eerder toegevoegd" keeps its value in it). */
  ctx: AddContext;
  /** F20: a round "+" saved this entry (the panel says so with the undo and the day re-reads). */
  onPlusAdded: (entry: FoodEntry, slot: FoodSlot) => void;
}) {
  const { f, w } = useF();
  const [plusBusy, setPlusBusy] = useState<number | null>(null);
  const [plusMissing, setPlusMissing] = useState(false);
  const [plusError, setPlusError] = useState<number | null>(null);
  const plusSlot = ctx.chosenSlot ?? ctx.defaultSlot;
  const [showUnknown, setShowUnknown] = useState(false);
  const portions = usePortions();
  const [q, setQ] = useState(initialQuery);
  const [status, setStatus] = useState<Status>("idle");
  const [loading, setLoading] = useState<"search" | "lookup" | null>(null);
  const [products, setProducts] = useState<FoodProduct[]>([]);
  const [recipes, setRecipes] = useState<FoodRecipe[]>([]);
  const [recent, setRecent] = useState<FoodRecentItem[]>([]);
  const [own, setOwn] = useState<FoodProduct[]>([]);
  const [asked, setAsked] = useState("");
  const input = useRef<HTMLInputElement>(null);
  const seq = useRef(0);

  // F28.6a: the own products are read once per open (and again after a change); a failure shows no section. Typing only
  // filters this list, it never asks the server.
  useEffect(() => {
    let live = true;
    getOwnProducts().then(
      (r) => live && setOwn(r.products),
      () => live && setOwn([]),
    );
    return () => {
      live = false;
    };
  }, [ownRev]);
  const ownRows = ownMatches(own, q);
  const mealRows = savedMeals && onPickMeal ? searchMeals(savedMeals, q) : [];

  useEffect(() => {
    let live = true;
    getFoodRecent().then(
      (r) => live && setRecent(r.items),
      () => {}, // silent: nothing to say
    );
    return () => {
      live = false;
    };
  }, []);

  function failure(e: unknown): Status {
    if (e instanceof ApiError && e.code === PRODUCT_NOT_FOUND) return "notFound";
    if (e instanceof ApiError && (e.code === FOOD_RATE_LIMIT || e.status === 429)) return "rateLimit";
    if (e instanceof ApiError && e.code === QUERY_TOO_SHORT) return "tooShort";
    return "unavailable";
  }

  /** A product to the amount step; one OFF has no calories for cannot be POSTed as OFF, so it opens Snel (F12.1). */
  function pickProduct(product: FoodProduct, initial: { amount: number; unit: FoodUnit }) {
    if (product.per100.kcal === null) return onPick({ kind: "quick", prefill: { name: quickName(product) } });
    onPick({ kind: "product", product, initial });
  }

  async function lookup(code: string, initial: (p: FoodProduct) => { amount: number; unit: FoodUnit }) {
    const mine = ++seq.current;
    setRecipes([]);
    setLoading("lookup");
    setStatus("idle");
    try {
      const product = await getFoodBarcode(code);
      if (mine !== seq.current) return;
      setLoading(null);
      pickProduct(product, initial(product));
    } catch (e) {
      if (mine !== seq.current) return;
      setLoading(null);
      setStatus(failure(e));
    }
  }

  async function submit() {
    const query = capCodePoints(q.trim(), MAX_QUERY);
    setAsked(query);
    if (isBarcodeQuery(query)) return lookup(query.trim(), defaultAmount);
    if (codePoints(query) < MIN_QUERY) {
      seq.current++;
      return setStatus("tooShort");
    }
    const mine = ++seq.current;
    setLoading("search");
    setStatus("idle");
    setProducts([]);
    setRecipes([]);
    setShowUnknown(false);
    // OFF and the Mealie cache settle separately: a rate-limited OFF still shows the local recipes (food.md 4.4)
    let off: Status = "results";
    let found: FoodProduct[] = [];
    let mealie: FoodRecipe[] = [];
    await Promise.all([
      searchFoodProducts(query).then(
        (r) => void (found = r.products),
        (e: unknown) => void (off = failure(e)),
      ),
      getFoodRecipes(query).then(
        (r) => void (mealie = r.recipes),
        () => {},
      ),
    ]);
    if (mine !== seq.current) return;
    setLoading(null);
    setProducts(found);
    setRecipes(mealie);
    setStatus(off !== "results" ? off : found.length === 0 && mealie.length === 0 ? "none" : "results");
  }

  function pickRecent(r: FoodRecentItem) {
    if (r.source === "OWN" && (r.unit === "g" || r.unit === "ml")) {
      const product = recentOwnProduct(r, r.unit, own);
      if (product) return pickProduct(product, { amount: r.amount, unit: r.unit });
    }
    if (r.productCode !== null && r.per100 !== null) {
      if (r.unit === "g" || r.unit === "ml") {
        const product = recentProduct(r, r.unit);
        if (product) return pickProduct(product, { amount: r.amount, unit: r.unit });
      }
      // last used in servings: the product (unit, servingG, servingLabel) comes from the cache, never a guessed unit (F12.2)
      return void lookup(r.productCode, (p) => (p.servingG !== null ? { amount: r.amount, unit: "serving" } : { amount: 100, unit: p.unit }));
    }
    if (r.recipeId !== null) {
      const kcalPerServing = r.kcal !== null && r.amount > 0 ? r.kcal / r.amount : null;
      if (kcalPerServing === null) return onPick({ kind: "quick", prefill: { name: r.name } });
      return onPick({ kind: "recipe", recipe: { recipeId: r.recipeId, name: r.name, kcalPerServing, proteinPerServingG: null, carbsPerServingG: null, fatPerServingG: null }, servings: r.amount });
    }
    onPick({
      kind: "quick",
      prefill: { name: r.name, kcal: r.kcal === null ? "" : String(r.kcal), protein: r.proteinG === null ? "" : String(r.proteinG), carbs: r.carbsG === null ? "" : String(r.carbsG), fat: r.fatG === null ? "" : String(r.fatG) },
    });
  }

  /** D75 section 4: the round "+" adds the item with its last amount to the picked meal; no meal yet posts nothing. */
  async function plus(r: FoodRecentItem, i: number) {
    if (plusSlot === null) {
      setPlusMissing(true);
      document.getElementById("fa-recent-slot")?.focus();
      return;
    }
    const input = recentInput(r, ctx.date, plusSlot);
    if (input === null) return;
    setPlusMissing(false);
    setPlusError(null);
    setPlusBusy(i);
    try {
      onPlusAdded(await postFoodEntry(input), plusSlot);
    } catch {
      setPlusError(i);
    } finally {
      setPlusBusy(null);
    }
  }

  function pickRecipe(recipe: FoodRecipe) {
    if (recipe.kcalPerServing === null) return onPick({ kind: "quick", prefill: { name: recipe.name } });
    onPick({ kind: "recipe", recipe, servings: 1 });
  }

  // F18: results without kcal go below the others, in a group closed by default; with none known they show open
  const known = products.filter((p) => p.per100.kcal !== null);
  const unknown = products.filter((p) => p.per100.kcal === null);
  const productRow = (p: FoodProduct) => (
    <li key={p.code}>
      <button type="button" className="fa-row" onClick={() => pickProduct(p, defaultAmount(p))}>
        <span className="fa-rowtext">
          <span className="fa-rowname">{p.name}</span>
          <span className="fa-rowline">
            {productLine(f, p)}
            <RowNova nova={p.nova} />
          </span>
        </span>
        <Chevron />
      </button>
    </li>
  );
  const resultsShown = status === "results" || status === "none";
  const showRecent = recent.length > 0 && !resultsShown;
  const groups = mealFirst(recent, plusSlot);
  const recentRow = ({ item: r, index: i }: MealRow) => {
    const amount = r.portion && r.count ? portions.countText(r.portion.name, r.count, numField(r.count)) : amountText(f, w, r.amount, r.unit);
    const plain = recentInput(r, ctx.date, plusSlot ?? "BREAKFAST") !== null;
    return (
      <li key={`${r.source}-${r.productCode ?? r.recipeId ?? r.name}-${i}`}>
        <div className="fa-recentrow">
          <button type="button" className="fa-row" onClick={() => pickRecent(r)}>
            <span className="fa-rowtext">
              <span className="fa-rowname">{r.name}</span>
              <span className="fa-rowline">
                {nb(f("food.search.recentLine", { brand: r.brand, amount, kcal: r.kcal === null ? f("food.search.noKcal") : f("food.kcal", { n: kcalN(r.kcal) }) }))}
                {/* ADR 0042: no chip on an own product or a recipe, also when a person set the group of that entry */}
                <RowNova nova={r.source === "OWN" || r.source === "MEALIE" ? null : r.nova} />
              </span>
            </span>
            <Chevron />
          </button>
          {plain && (
            <button type="button" className="fa-plus" disabled={plusBusy !== null} aria-label={spokenRange(nb(f("food.recent.add", { name: r.name, amount })))} onClick={() => void plus(r, i)}>
              {plusBusy === i ? <Spinner /> : <span aria-hidden="true">+</span>}
            </button>
          )}
        </div>
        {plusError === i && (
          <p className="fa-err" role="alert">
            {f("food.saveFailed")}
          </p>
        )}
      </li>
    );
  };
  const offLine = status === "rateLimit" ? f("error.FOOD_RATE_LIMIT") : status === "unavailable" ? f("error.FOOD_SOURCE_UNAVAILABLE") : null;
  const recipeList = recipes.length > 0 && (status === "results" || status === "rateLimit" || status === "unavailable");

  return (
    <div className="fa-search">
      <form
        className="fa-searchform"
        role="search"
        onSubmit={(e) => {
          e.preventDefault();
          void submit();
        }}
      >
        <div className="fa-searchbox">
          <input
            ref={input}
            type="text"
            enterKeyHint="search"
            autoComplete="off"
            aria-label={f("food.search.placeholder")}
            placeholder={f("food.search.placeholder")}
            value={q}
            aria-invalid={status === "tooShort" || undefined}
            aria-describedby={status === "tooShort" ? "fa-search-err" : undefined}
            onChange={(e) => setQ(capCodePoints(e.target.value, MAX_QUERY))}
          />
          <button type="submit" className="fa-searchgo" disabled={loading !== null}>
            {loading === "search" && <Spinner />}
            {f("food.search.submit")}
          </button>
        </div>
        {status === "tooShort" && (
          <p className="fa-err" id="fa-search-err">
            {f("error.QUERY_TOO_SHORT")}
          </p>
        )}
      </form>

      {loading === "lookup" && (
        <p className="fa-working" role="status">
          <Spinner />
          {f("food.barcode.looking")}
        </p>
      )}

      {mealRows.length > 0 && onPickMeal && (
        <section aria-labelledby="fa-zmeals-h">
          <h3 id="fa-zmeals-h" className="fa-sechead">
            {f("food.meals.title")}
          </h3>
          <ul className="fa-rows">
            {mealRows.map((m) => (
              <li key={m.id}>
                <button type="button" className="fa-row" id={`fa-zmeal-${m.id}`} onClick={() => onPickMeal(m)}>
                  <span className="fa-rowtext">
                    <span className="fa-rowname">{m.name}</span>
                    <span className="fa-rowline">{nb(rowLine(f, m))}</span>
                  </span>
                  <Chevron />
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}

      {ownRows.length > 0 && (
        <section aria-labelledby="fa-ownlist-h">
          <h3 id="fa-ownlist-h" className="fa-sechead">
            {f("food.own.title")}
          </h3>
          <ul className="fa-rows">{ownRows.map(productRow)}</ul>
        </section>
      )}

      {status === "none" && (
        <p className="fa-state">
          {f("food.search.none", { q: asked })}
          <span className="fa-verbs">
            <button type="button" className="wk-textbtn fa-verb" onClick={() => onPick({ kind: "own", prefill: { name: asked } })}>
              {f("food.own.new")}
            </button>
            <button type="button" className="wk-textbtn fa-verb" onClick={() => onPick({ kind: "quick", prefill: { name: asked } })}>
              {f("food.search.toQuick")}
            </button>
          </span>
        </p>
      )}

      {status === "notFound" && (
        <p className="fa-state">
          {f("error.PRODUCT_NOT_FOUND")}
          <span className="fa-verbs">
            <button type="button" className="wk-textbtn fa-verb" onClick={() => onPick({ kind: "own", prefill: { barcode: asked } })}>
              {f("food.own.new")}
            </button>
            <button
              type="button"
              className="wk-textbtn fa-verb"
              onClick={() => {
                setQ("");
                setStatus("idle");
                input.current?.focus();
              }}
            >
              {f("food.notFound.byName")}
            </button>
            <button type="button" className="wk-textbtn fa-verb" onClick={() => onPick({ kind: "quick", prefill: {} })}>
              {f("food.search.toQuick")}
            </button>
          </span>
        </p>
      )}

      {offLine && (
        <div className="fa-state">
          <p>{offLine}</p>
          <p className="fa-foot2">{f("food.offDown.recent")}</p>
        </div>
      )}

      {status === "results" && products.length > 0 && (
        <div className={ownRows.length > 0 || mealRows.length > 0 ? "fa-results fa-afterown" : "fa-results"}>
          {known.length === 0 && <p className="fa-state">{f("food.search.allUnknown")}</p>}
          {known.length > 0 && <ul className="fa-rows" aria-label={f("food.method.SEARCH")}>{known.map(productRow)}</ul>}
          {unknown.length > 0 && known.length === 0 && <ul className="fa-rows" aria-label={f("food.method.SEARCH")}>{unknown.map(productRow)}</ul>}
          {unknown.length > 0 && known.length > 0 && (
            <div className="fa-nokcal">
              <button type="button" className="wk-textbtn fa-verb" aria-expanded={showUnknown} aria-controls="fa-nokcal-list" onClick={() => setShowUnknown((v) => !v)}>
                {f("food.search.noKcalGroup", { n: unknown.length })}
              </button>
              {showUnknown && (
                <ul className="fa-rows" id="fa-nokcal-list">
                  {unknown.map(productRow)}
                </ul>
              )}
            </div>
          )}
          {unknown.length > 0 && onEstimate && (
            <span className="fa-verbs">
              <button type="button" className="wk-textbtn fa-verb" onClick={() => onEstimate(asked)}>
                {f("food.search.estimate")}
              </button>
            </span>
          )}
        </div>
      )}
      {status === "results" && products.length > 0 && <Attribution />}
      {recipeList && (
        <section aria-labelledby="fa-recipes-h">
          <h3 id="fa-recipes-h" className="fa-sechead">
            {f("food.search.recipes")}
          </h3>
          <ul className="fa-rows">
            {recipes.map((r) => (
              <li key={r.recipeId}>
                <button type="button" className="fa-row" onClick={() => pickRecipe(r)}>
                  <span className="fa-rowtext">
                    <span className="fa-rowname">{r.name}</span>
                    <span className="fa-rowline">
                      {nb(f("food.planned.line", { servings: w("meal.servings.one"), kcal: r.kcalPerServing === null ? f("food.planned.noKcal") : f("food.kcal", { n: kcalN(r.kcalPerServing) }) }))}
                    </span>
                  </span>
                  <Chevron />
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
      {status === "results" && (
        <span className="fa-verbs">
          <button type="button" className="wk-textbtn fa-verb" onClick={() => onPick({ kind: "own", prefill: { name: asked } })}>
            {f("food.own.new")}
          </button>
        </span>
      )}

      {showRecent && (
        <section aria-labelledby="fa-recent-h">
          <h3 id="fa-recent-h" className="fa-sechead">
            {f("food.search.recent")}
          </h3>
          <SlotPicker id="fa-recent-slot" value={plusSlot} onChange={(s) => { setPlusMissing(false); ctx.onSlot(s); }} missing={plusMissing && plusSlot === null} />
          {groups.mine.length > 0 && <ul className="fa-rows">{groups.mine.map(recentRow)}</ul>}
          {groups.label && (
            <>
              <p className="fa-restlabel">{f("food.search.recentRest")}</p>
              <ul className={groups.mine.length > 0 ? "fa-rows fa-rows-after" : "fa-rows"}>{groups.rest.map(recentRow)}</ul>
            </>
          )}
          {recent.some((r) => r.source === "OFF") && <Attribution />}
        </section>
      )}
      <p className="fa-foot3">{f("off.privacy")}</p>
    </div>
  );
}
