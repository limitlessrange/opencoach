// ADR 0022 F27 (B15): alcohol is its own nutrient. It shows only above 0 (preview, slot footnote, day line), the editor
// field only for an item that has some, and a kcal edit sends the five values together.
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { macroLine, plainText, previewText, slotMacroParts, validateNutrition } from "@/lib/food";
import { makeF } from "@/lib/foodWords";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { day, entry, json, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/food",
  useSearchParams: () => new URLSearchParams(),
}));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T20:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const nl = makeF(dictionaries.nl);
const pils = (over = {}) =>
  entry({ id: 80, slot: "DINNER", source: "ESTIMATE", name: "Pils", brand: null, amount: 500, unit: "ml", kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: 19.7, productCode: null, per100: null, ...over });
const beerDay = (over = {}) => day({ totals: { kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: 19.7 }, entries: [pils()], ...over });
const page = (extra: Routes = {}, d = beerDay()): Routes => ({ "GET /api/food": json(d), ...extra });
const ready = () => screen.findByRole("heading", { level: 1 });
const patchBodies = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PATCH").map((c) => JSON.parse(String((c[1] as RequestInit).body)));

describe("alcohol shows only above 0 (F27.6)", () => {
  it("the preview names alcohol after fat, and leaves it out at 0 and at null", () => {
    expect(plainText(previewText(nl, { kcal: 215, protein: 2.5, carbs: 18, fat: 0, alcohol: 19.7 }))).toBe("215 kcal · eiwit 3 g · koolhydraten 18 g · vet 0 g · alcohol 19,7 g");
    expect(previewText(nl, { kcal: 215, protein: 2.5, carbs: 18, fat: 0, alcohol: 0 })).not.toContain("alcohol");
    expect(previewText(nl, { kcal: 215, protein: 2.5, carbs: 18, fat: 0, alcohol: null })).not.toContain("alcohol");
    expect(previewText(nl, { kcal: 215, protein: 2.5, carbs: 18, fat: 0 })).not.toContain("alcohol");
  });

  it("the slot footnote sums alcohol above 0 and leaves it out at 0", () => {
    const d = beerDay();
    expect(slotMacroParts(nl, d, d.entries).map(plainText)).toEqual(["Eiwit 3 g", "koolhydraten 18 g", "vet 0 g", "alcohol 19,7 g"]);
    const zero = beerDay({ entries: [pils({ alcoholG: 0 })] });
    expect(slotMacroParts(nl, zero, zero.entries).map(plainText)).toEqual(["Eiwit 3 g", "koolhydraten 18 g", "vet 0 g"]);
  });

  it("the day line shows alcohol when totals.alcoholG is above 0 and not at 0 or null", () => {
    expect(macroLine(nl, beerDay())).toContain("alcohol 19,7 g");
    expect(macroLine(nl, beerDay({ totals: { kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: 0 } }))).not.toContain("alcohol");
    expect(macroLine(nl, beerDay({ totals: { kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: null } }))).not.toContain("alcohol");
  });

  it("the day page shows alcohol in the footnote and the day line for a beer, and nowhere for a day without", async () => {
    serve(page());
    const { unmount } = render(<FoodView />);
    await ready();
    const text = plainText(document.body.textContent ?? "");
    expect(text.match(/alcohol 19,7 g/g)).toHaveLength(2); // the dinner footnote and the day line
    expect(plainText(document.querySelector(".fd-slotmacros")?.textContent ?? "")).toContain("alcohol 19,7 g");
    unmount();
    serve(page({}, beerDay({ totals: { kcal: 215, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: null }, entries: [pils({ alcoholG: null })] })));
    render(<FoodView />);
    await ready();
    expect(screen.queryByText(/alcohol/i)).toBeNull();
  });
});

describe("the editor field and the five values (F27.5, F27.6)", () => {
  it("an item with alcohol has the field, and a kcal edit sends alcoholG with the other four", async () => {
    const fetch = serve(page({ "PATCH /api/food/entries/80": json(pils()) }));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Pils/ }));
    expect(screen.getByLabelText("Alcohol (g)")).toHaveValue("19,7");
    await userEvent.clear(screen.getByLabelText("Calorieën (kcal)"));
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "220");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patchBodies(fetch)).toHaveLength(1));
    expect(patchBodies(fetch)[0]).toMatchObject({ kcal: 220, proteinG: 2.5, carbsG: 18, fatG: 0, alcoholG: 19.7 });
  });

  it("an item without alcohol has no alcohol field", async () => {
    serve(page({}, beerDay({ entries: [pils({ alcoholG: null })] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Pils/ }));
    expect(screen.queryByLabelText("Alcohol (g)")).toBeNull();
  });

  it("an item with alcohol 0 has no alcohol field", async () => {
    serve(page({}, beerDay({ entries: [pils({ alcoholG: 0 })] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Pils/ }));
    expect(screen.queryByLabelText("Alcohol (g)")).toBeNull();
  });

  it("an alcohol value the calories cannot hold is refused with the alcohol line and nothing is sent", async () => {
    const fetch = serve(page({ "PATCH /api/food/entries/80": json(pils()) }));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Pils/ }));
    await userEvent.clear(screen.getByLabelText("Alcohol (g)"));
    await userEvent.type(screen.getByLabelText("Alcohol (g)"), "60");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("Niet negatief, en niet meer dan de calorieën toelaten.")).toBeInTheDocument();
    expect(patchBodies(fetch)).toEqual([]);
  });
});

describe("S1 on the client with alcohol (F27.2)", () => {
  const base = { name: "Pils", amount: 500, unit: "ml" as const, kcal: 215, protein: 2.5, carbs: 18, fat: 0 };
  it("a pils with its alcohol balances; the same without is refused", () => {
    expect(validateNutrition({ ...base, alcohol: 19.7 })).toEqual({});
    expect(validateNutrition(base)).toEqual({ macros: true });
  });
  it("negative alcohol and more alcohol energy than kcal fail with alcohol", () => {
    expect(validateNutrition({ ...base, alcohol: -1 }).alcohol).toBe(true);
    expect(validateNutrition({ ...base, alcohol: 60 }).alcohol).toBe(true);
  });
});
