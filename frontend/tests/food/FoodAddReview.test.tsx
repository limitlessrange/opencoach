// F5 fix round: reopening an OFF item (F12.2), attribution under recent (F12.4), recipes beside an OFF error (S6), focus (S7).
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { setActiveLang } from "@/lib/i18n";
import { entry, json, onZoeken, problem, product, serve } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T08:00:00") });
});
afterEach(() => vi.useRealTimers());

const panel = () => onZoeken(render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />));
const calls = (fetch: ReturnType<typeof serve>, prefix: string) => fetch.calls().filter((c) => c.startsWith(prefix));
const method = (name: string) => screen.getByRole("radio", { name });
const item = (over = {}) => ({
  name: "Havermout",
  brand: "Huismerk",
  source: "OFF",
  productCode: "8710400000001",
  recipeId: null,
  amount: 60,
  unit: "g",
  kcal: 225,
  proteinG: 8,
  carbsG: 38,
  fatG: 4,
  per100: { kcal: 375, proteinG: 13.3, carbsG: 63.3, fatG: 6.7 },
  ...over,
});
const search = async (q: string) => {
  await userEvent.type(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" }), q);
  await userEvent.click(screen.getByRole("button", { name: "Zoek" }));
};

describe("F12.2: the unit of a reopened OFF item", () => {
  it("last used in g or ml: it reopens in THAT unit with its amount, no lookup", async () => {
    const fetch = serve({ "GET /api/food/recent?limit=20": json({ items: [item({ name: "Cola", unit: "ml", amount: 330, kcal: 139, per100: { kcal: 42, proteinG: 0, carbsG: 10.6, fatG: 0 } })] }) });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /^Cola(?!.*toevoegen)/ }));
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("330");
    expect(document.querySelector(".fa-unitstatic")).toHaveTextContent("ml");
    expect(calls(fetch, "GET /api/food/products/barcode")).toEqual([]);
  });

  it("last used in servings: the product comes from GET products/barcode/{code} first, then the step opens in servings", async () => {
    const fetch = serve({
      "GET /api/food/recent?limit=20": json({ items: [item({ name: "Griekse yoghurt 10%", unit: "serving", amount: 2, kcal: 360 })] }),
      "GET /api/food/products/barcode/8710400000001": json(product({ unit: "g", servingG: 150, servingLabel: "1 bakje (150 g)" })),
    });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /^Griekse yoghurt(?!.*toevoegen)/ }));
    await waitFor(() => expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("2"));
    expect(fetch.calls()).toContain("GET /api/food/products/barcode/8710400000001");
    expect(screen.getByRole("radio", { name: "portie" })).toBeChecked();
    expect(screen.getByText(/^1 portie = /)).toBeInTheDocument();
  });

  it.each([
    ["404 PRODUCT_NOT_FOUND", problem(404, "PRODUCT_NOT_FOUND"), /^Deze barcode staat niet in Open Food Facts\./],
    ["429 FOOD_RATE_LIMIT", problem(429, "FOOD_RATE_LIMIT"), /^Open Food Facts krijgt even te veel vragen/],
    ["502 FOOD_SOURCE_UNAVAILABLE", problem(502, "FOOD_SOURCE_UNAVAILABLE"), /^Open Food Facts is nu niet bereikbaar\./],
  ])("a failed product read for a serving item shows that error's line and guesses no unit (%s)", async (_n, answer, words) => {
    serve({ "GET /api/food/recent?limit=20": json({ items: [item({ unit: "serving", amount: 2 })] }), "GET /api/food/products/barcode/8710400000001": answer });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /^Havermout(?!.*toevoegen)/ }));
    expect(await screen.findByText(words)).toBeInTheDocument();
    expect(screen.queryByLabelText("Hoeveelheid")).toBeNull();
  });
});

describe("F12.4 and S6", () => {
  it("the OFF attribution also shows under the recent list when it holds an OFF item, and not when it holds none", async () => {
    serve({ "GET /api/food/recent?limit=20": json({ items: [item()] }) });
    const { unmount } = panel();
    await screen.findByRole("heading", { name: "Eerder toegevoegd" });
    expect(screen.getByRole("link", { name: "Open Food Facts" })).toBeInTheDocument();
    unmount();
    serve({ "GET /api/food/recent?limit=20": json({ items: [item({ source: "QUICK", productCode: null, per100: null, brand: null })] }) });
    panel();
    await screen.findByRole("heading", { name: "Eerder toegevoegd" });
    expect(screen.queryByRole("link", { name: "Open Food Facts" })).toBeNull();
  });

  it("when OFF answers 429 the Mealie recipes (local) still show between the error line and 'Eerder toegevoegd'", async () => {
    serve({
      "GET /api/food/recent?limit=20": json({ items: [item()] }),
      "GET /api/food/products?q=pasta": problem(429, "FOOD_RATE_LIMIT"),
      "GET /api/food/recipes?q=pasta": json({ recipes: [{ recipeId: "r1", name: "Pasta pesto", kcalPerServing: 600, proteinPerServingG: null, carbsPerServingG: null, fatPerServingG: null }] }),
    });
    panel();
    await screen.findByRole("heading", { name: "Eerder toegevoegd" });
    await search("pasta");
    const error = await screen.findByText(/^Open Food Facts krijgt even te veel vragen/);
    const recipes = screen.getByRole("heading", { name: "Recepten uit Mealie" });
    const recent = screen.getByRole("heading", { name: "Eerder toegevoegd" });
    expect(error.compareDocumentPosition(recipes) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(recipes.compareDocumentPosition(recent) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getByRole("button", { name: /^Pasta pesto/ })).toBeInTheDocument();
  });

  it("'Niets gevonden' only when OFF AND the recipes are empty; recipes alone are a result", async () => {
    serve({
      "GET /api/food/products?q=soep": json({ products: [] }),
      "GET /api/food/recipes?q=soep": json({ recipes: [{ recipeId: "r2", name: "Tomatensoep", kcalPerServing: 120, proteinPerServingG: null, carbsPerServingG: null, fatPerServingG: null }] }),
    });
    panel();
    await search("soep");
    expect(await screen.findByRole("button", { name: /^Tomatensoep/ })).toBeInTheDocument();
    expect(screen.queryByText(/Niets gevonden/)).toBeNull();
  });
});

describe("the clock slot", () => {
  it("is read when a pane opens, not once when the panel mounted: a panel opened at 08:00 suggests Lunch for a pane opened at 12:00", async () => {
    serve({});
    panel();
    vi.setSystemTime(new Date("2026-12-01T12:00:00"));
    await userEvent.click(method("Snel"));
    expect(screen.getByLabelText("Maaltijd")).toHaveValue("LUNCH");
  });
});

describe("S7: focus", () => {
  it("after an add the focus moves to the result line (tabindex -1)", async () => {
    serve({ "POST /api/food/entries": json(entry({ slot: "BREAKFAST", name: "Koek" }), 201) });
    panel();
    await userEvent.click(method("Snel"));
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "100");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    const line = await screen.findByRole("status");
    await waitFor(() => expect(line).toHaveFocus());
    expect(line).toHaveAttribute("tabindex", "-1");
  });
});
