import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { FoodView } from "@/components/food/FoodView";
import { resetPortionsCache } from "@/components/food/usePortions";
import { setActiveLang } from "@/lib/i18n";
import { maxCount, stepCount } from "@/lib/portions";
import { day, entry, json, onZoeken, plain, product, rx, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  resetPortionsCache();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const PLAKJE = { name: "plakje", grams: 10, ml: null };
const turkey = (over = {}) => ({ name: "Kalkoenfilet", amount: 40, unit: "g", kcal: 44, proteinG: 9, carbsG: 0.4, fatG: 0.8, product: null, portion: PLAKJE, count: 4, ...over });
const estimate = (items: unknown[] = [turkey()]) => ({ items, dropped: 0, assumption: null });
const base = (extra: Routes = {}): Routes => ({
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
  ...extra,
});
const confirm = async () => {
  render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
  await userEvent.click(screen.getByRole("radio", { name: "Beschrijven" }));
  await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "4 plakjes kalkoenfilet");
  await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
  await screen.findByRole("heading", { name: "Schatting van de coach" });
};
const row = () => screen.getByRole("listitem");
const count = () => within(row()).getByRole("spinbutton", { name: /Kalkoenfilet$/ }) as HTMLInputElement;
const posted = (fetch: ReturnType<typeof serve>, method: string, prefix = "/api/food/entries") => {
  const call = fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === method && String(c[0]).startsWith(prefix));
  return call ? JSON.parse(String((call[1] as RequestInit).body)) : undefined;
};

describe("stepCount (ADR 0030)", () => {
  it("steps of 0.5 up to 1, steps of 1 above it, never below 0.5", () => {
    expect([0.5, 1, 1.5, 2, 4].map((c) => stepCount(c, 1))).toEqual([1, 2, 2, 3, 5]);
    expect([4, 2, 1, 0.5].map((c) => stepCount(c, -1))).toEqual([3, 1, 0.5, 0.5]);
    expect([stepCount(2.5, -1), stepCount(2.5, 1), stepCount(0.7, 1), stepCount(0.7, -1)]).toEqual([2, 3, 1, 0.5]);
  });
  it("PO2: the count stops at 100, or where the amount would pass the 3000 g limit", () => {
    expect(maxCount(10)).toBe(100);
    expect(maxCount(40)).toBe(75);
    expect(maxCount(2000)).toBe(1);
  });
});

describe("Estimate confirm with portions (ADR 0030)", () => {
  it("shows the count on the row: '[4] plakjes · 40 g · 44 kcal'", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate()) }));
    await confirm();
    expect(count().value).toBe("4");
    expect(within(row()).getByText("plakjes")).toBeInTheDocument();
    expect(plain(row().textContent ?? "")).toContain("40 g");
    expect(plain(row().textContent ?? "")).toContain("44 kcal");
  });

  it("+ and - recompute amount, kcal and macros proportionally; exactly 1 reads in the singular; 0.5 is the floor", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate()) }));
    await confirm();
    await userEvent.click(within(row()).getByRole("button", { name: "plakjes Kalkoenfilet: Meer" }));
    expect(count().value).toBe("5");
    expect(plain(row().textContent ?? "")).toContain("50 g");
    expect(plain(row().textContent ?? "")).toContain("55 kcal");
    const minus = within(row()).getByRole("button", { name: "plakjes Kalkoenfilet: Minder" });
    for (let i = 0; i < 4; i++) await userEvent.click(minus);
    expect(count().value).toBe("1");
    expect(within(row()).getByText("plakje")).toBeInTheDocument(); // singular for exactly 1
    expect(plain(row().textContent ?? "")).toContain("11 kcal");
    await userEvent.click(minus);
    await userEvent.click(minus);
    expect(count().value).toBe("0,5");
    expect(within(row()).getByText("plakjes")).toBeInTheDocument();
    expect(plain(row().textContent ?? "")).toContain("5 g");
    expect(plain(row().textContent ?? "")).toContain("6 kcal");
  });

  it("saving sends portion + count (what ONE weighs), the computed amount and the recomputed nutrition", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate()), "POST /api/food/entries": json(entry({ id: 90 }), 201) }));
    await confirm();
    await userEvent.click(within(row()).getByRole("button", { name: "plakjes Kalkoenfilet: Meer" })); // 5
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    await waitFor(() => expect(posted(fetch, "POST")).toBeDefined());
    expect(posted(fetch, "POST")).toMatchObject({ source: "ESTIMATE", name: "Kalkoenfilet", amount: 50, unit: "g", kcal: 55, portion: { name: "plakje", grams: 10, ml: null }, count: 5 });
  });

  it("an item without a portion keeps the plain row and a body without portion keys", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate([turkey({ name: "Appel", portion: null, count: null, amount: 1, unit: "serving", kcal: 78, proteinG: 3, carbsG: 12, fatG: 2 })])), "POST /api/food/entries": json(entry({ id: 91 }), 201) }));
    await confirm();
    expect(within(row()).queryByRole("spinbutton")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    await waitFor(() => expect(posted(fetch, "POST")).toBeDefined());
    expect(posted(fetch, "POST")).not.toHaveProperty("portion");
    expect(posted(fetch, "POST")).not.toHaveProperty("count");
  });

  it("Aanpassen gains the portion select (list from /api/food/portions) and 'g per portion'; a new portion and grams are saved", async () => {
    const fetch = serve(
      base({
        "POST /api/food/estimate": json(estimate()),
        "GET /api/food/portions": json({ portions: [{ name: "plakje", singular: { nl: "plakje", en: "slice" }, plural: { nl: "plakjes", en: "slices" } }, { name: "stuk", singular: { nl: "stuk", en: "piece" }, plural: { nl: "stuks", en: "pieces" } }] }),
        "POST /api/food/entries": json(entry({ id: 92 }), 201),
      }),
    );
    await confirm();
    await userEvent.click(screen.getByRole("button", { name: "Aanpassen: Kalkoenfilet" }));
    const select = screen.getByLabelText("Soort portie") as HTMLSelectElement;
    await waitFor(() => expect(within(select).getAllByRole("option").map((o) => o.textContent)).toEqual(["plakje", "stuk"]));
    expect(screen.getByText(rx("10 g per plakje"))).toBeInTheDocument();
    await userEvent.selectOptions(select, "stuk");
    const size = screen.getByLabelText("Gewicht of inhoud per portie");
    await userEvent.clear(size);
    await userEvent.type(size, "15");
    expect(screen.getByText(rx("15 g per stuk"))).toBeInTheDocument();
    expect(count().value).toBe("4"); // the count stays
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    await waitFor(() => expect(posted(fetch, "POST")).toBeDefined());
    // 4 x 15 g, the nutrition follows the weight of one portion (44 kcal at 40 g -> 66 kcal at 60 g)
    expect(posted(fetch, "POST")).toMatchObject({ amount: 60, unit: "g", kcal: 66, portion: { name: "stuk", grams: 15, ml: null }, count: 4 });
  });

  it("PO2: the count is one spinbutton that speaks its value; the buttons carry the stepper words", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate()) }));
    await confirm();
    const spin = count();
    expect(spin).toHaveAttribute("aria-valuenow", "4");
    expect(spin).toHaveAttribute("aria-valuemin", "0.5");
    expect(spin).toHaveAttribute("aria-valuemax", "100");
    expect(spin).toHaveAttribute("aria-valuetext", "4 plakjes");
    expect(within(row()).getByRole("button", { name: "plakjes Kalkoenfilet: Minder" })).toBeInTheDocument();
    await userEvent.click(within(row()).getByRole("button", { name: "plakjes Kalkoenfilet: Meer" }));
    expect(count()).toHaveAttribute("aria-valuetext", "5 plakjes");
  });

  it("PO2: a typed count above 100 gets the local check and nothing is sent", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate()), "POST /api/food/entries": json(entry({ id: 93 }), 201) }));
    await confirm();
    await userEvent.clear(count());
    await userEvent.type(count(), "101");
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(posted(fetch, "POST")).toBeUndefined();
  });

  it("PO2: a typed portion size above its bound says 'Een portie is meer dan 0 en hoogstens 500 g.' (1000 for bord) and sends nothing", async () => {
    const fetch = serve(base({ "POST /api/food/estimate": json(estimate()), "POST /api/food/entries": json(entry({ id: 94 }), 201) }));
    await confirm();
    await userEvent.click(screen.getByRole("button", { name: "Aanpassen: Kalkoenfilet" }));
    const size = screen.getByLabelText("Gewicht of inhoud per portie");
    await userEvent.clear(size);
    await userEvent.type(size, "600");
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    expect(await screen.findByText("Een portie is meer dan 0 en hoogstens 500 g.")).toBeInTheDocument();
    expect(posted(fetch, "POST")).toBeUndefined();
    await userEvent.selectOptions(screen.getByLabelText("Soort portie"), "bord");
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    await waitFor(() => expect(posted(fetch, "POST")).toBeDefined());
    expect(posted(fetch, "POST").portion).toEqual({ name: "bord", grams: 600, ml: null });
  });

  it("PO2: a server 400 amount while the size field was edited shows the size word", async () => {
    serve(base({ "POST /api/food/estimate": json(estimate()), "POST /api/food/entries": json({ code: "INVALID_NUTRITION", field: "amount" }, 400) }));
    await confirm();
    await userEvent.click(screen.getByRole("button", { name: "Aanpassen: Kalkoenfilet" }));
    const size = screen.getByLabelText("Gewicht of inhoud per portie");
    await userEvent.clear(size);
    await userEvent.type(size, "12");
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    expect(await screen.findByText("Een portie is meer dan 0 en hoogstens 500 g.")).toBeInTheDocument();
  });

  it("the portion words come from the endpoint once it answers (local copy until then)", async () => {
    serve(
      base({
        "POST /api/food/estimate": json(estimate()),
        "GET /api/food/portions": json({ portions: [{ name: "plakje", singular: { nl: "sneetje", en: "slice" }, plural: { nl: "sneetjes", en: "slices" } }] }),
      }),
    );
    await confirm();
    expect(await within(row()).findByText("sneetjes")).toBeInTheDocument();
  });
});

describe("Entry editor with a portion (ADR 0030)", () => {
  const logged = (over = {}) => entry({ id: 41, slot: "LUNCH", source: "ESTIMATE", name: "Kalkoenfilet", brand: null, amount: 40, unit: "g", kcal: 44, proteinG: 9, carbsG: 0.4, fatG: 0.8, productCode: null, per100: null, portion: PLAKJE, count: 4, ...over });

  it("the row says '4 plakjes'; changing the count sends a PATCH with count (and the slot) only", async () => {
    const fetch = serve({ "GET /api/food": json(day({ entries: [logged()] })), "PATCH /api/food/entries/41": json(logged({ count: 5 })) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: rx("Kalkoenfilet, 4 plakjes", "start") }));
    const input = screen.getByRole("spinbutton", { name: /plakjes Kalkoenfilet$/ });
    expect(input).toHaveValue("4");
    await userEvent.click(screen.getByRole("button", { name: /Kalkoenfilet: .*(meer|Meer)/ }));
    expect(input).toHaveValue("5");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(posted(fetch, "PATCH", "/api/food/entries/41")).toEqual({ count: 5, slot: "LUNCH" }));
  });

  it("PO2: a rename-only edit sends name + count (+ slot), never the rounded nutrition; typed nutrition sends it", async () => {
    const fetch = serve({ "GET /api/food": json(day({ entries: [logged()] })), "PATCH /api/food/entries/41": json(logged()) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: rx("Kalkoenfilet, 4 plakjes", "start") }));
    const name = screen.getByLabelText("Naam");
    await userEvent.clear(name);
    await userEvent.type(name, "Kalkoen");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(posted(fetch, "PATCH", "/api/food/entries/41")).toEqual({ name: "Kalkoen", count: 4, slot: "LUNCH" }));
  });

  it("PO2: typed nutrition on a counted ESTIMATE entry is sent with name and count", async () => {
    const fetch = serve({ "GET /api/food": json(day({ entries: [logged()] })), "PATCH /api/food/entries/41": json(logged()) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: rx("Kalkoenfilet, 4 plakjes", "start") }));
    const kcal = screen.getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "48");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(posted(fetch, "PATCH", "/api/food/entries/41")).toMatchObject({ name: "Kalkoenfilet", kcal: 48, count: 4 }));
  });

  it("an OFF entry with a portion edits the count the same way (no amount, no unit)", async () => {
    const off = entry({ id: 42, source: "OFF", name: "Kaas", amount: 40, unit: "g", kcal: 160, portion: { name: "plakje", grams: 20, ml: null }, count: 2 });
    const fetch = serve({ "GET /api/food": json(day({ entries: [off] })), "PATCH /api/food/entries/42": json(off) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: rx("Kaas, 2 plakjes", "start") }));
    await userEvent.click(screen.getByRole("button", { name: /Kaas: .*(meer|Meer)/ }));
    expect(plain(document.querySelector(".fa-preview")?.textContent ?? "")).toContain("240 kcal");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(posted(fetch, "PATCH", "/api/food/entries/42")).toEqual({ count: 3, slot: "BREAKFAST" }));
  });
});

describe("Product add and recent items with a portion (ADR 0030)", () => {
  const sliced = product({ name: "Kipfilet", servingG: null, servingLabel: null, per100: { kcal: 110, proteinG: 22, carbsG: 1, fatG: 2 }, portion: { name: "plakje", grams: 10, ml: null }, count: 2 });

  it("a barcode result with a portion asks a count, previews it, posts portion + count, and switches to grams", async () => {
    const fetch = serve({ "GET /api/food/products/barcode/8710400000001": json(sliced), "POST /api/food/entries": json(entry({ id: 80 }), 201) });
    onZoeken(render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />));
    await userEvent.type(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" }), "8710400000001");
    await userEvent.click(screen.getByRole("button", { name: "Zoek" }));
    await screen.findByRole("heading", { name: "Kipfilet" });
    const input = screen.getByRole("spinbutton", { name: /plakjes Kipfilet$/ });
    expect(input).toHaveValue("2");
    expect(plain(document.querySelector(".fa-preview")?.textContent ?? "")).toContain("22 kcal"); // 2 x 10 g of 110 kcal per 100 g
    await userEvent.click(screen.getByRole("radio", { name: "In gram" }));
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("20");
    await userEvent.click(screen.getByRole("radio", { name: "plakjes" }));
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(posted(fetch, "POST")).toBeDefined());
    expect(posted(fetch, "POST")).toMatchObject({ source: "OFF", amount: 20, unit: "g", productCode: "8710400000001", portion: { name: "plakje", grams: 10, ml: null }, count: 2 });
  });

  it("a recent item with a portion reads '2 plakjes'", async () => {
    serve({
      "GET /api/food/recent?limit=20": json({
        items: [{ name: "Kipfilet", brand: "Huismerk", source: "OFF", productCode: "8710400000001", recipeId: null, amount: 20, unit: "g", kcal: 22, proteinG: 4, carbsG: 0, fatG: 0, per100: { kcal: 110, proteinG: 22, carbsG: 1, fatG: 2 }, portion: PLAKJE, count: 2 }],
      }),
    });
    onZoeken(render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />));
    const item = await screen.findByRole("button", { name: /^Kipfilet(?!.*toevoegen)/ });
    expect(plain(item.textContent ?? "")).toContain("2 plakjes");
    expect(plain(item.textContent ?? "")).not.toContain("20 g");
  });
});
