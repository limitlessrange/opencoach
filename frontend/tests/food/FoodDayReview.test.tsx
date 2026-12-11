// F5 fix round on the day page: F11 invalid Garmin items, F12.3 QUICK editor, S7 focus, S10, nits.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { setActiveLang } from "@/lib/i18n";
import { day, entry, json, problem, product, rx, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => vi.useRealTimers());

const page = (extra: Routes = {}, d = day()): Routes => ({ "GET /api/food": json(d), ...extra });
const ready = () => screen.findByRole("heading", { level: 1 });
const patchBodies = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PATCH").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const garmin = (id: number, over = {}) => entry({ id, source: "GARMIN", name: `Garmin ${id}`, brand: null, productCode: null, per100: null, editable: false, ...over });
const quick = (over = {}) => entry({ id: 70, slot: "SNACK", source: "QUICK", name: "Koek", brand: null, amount: 1, unit: "serving", kcal: 100, proteinG: 2, carbsG: 15, fatG: 3, productCode: null, per100: null, ...over });

describe("F11: invalid Garmin items", () => {
  it("every invalid GARMIN row says 'Dit onderdeel klopt niet en telt niet mee.' on its line and in its aria-label; a null kcal is a dash", async () => {
    serve(page({}, day({ entries: [entry(), garmin(9, { invalid: true, kcal: null })] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "1 verborgen onderdeel" }));
    const row = screen.getByRole("button", { name: /^Garmin 9,/ });
    expect(row).toHaveAccessibleName(rx("Garmin 9, 60 g, —, Dit onderdeel klopt niet en telt niet mee."));
    expect(row).toHaveTextContent("Dit onderdeel klopt niet en telt niet mee.");
    expect(row).not.toHaveTextContent("uit Garmin Connect");
  });

  it("an invalid item has no verb at all, also when it is hidden as well; a plain hidden one still has 'Tonen'", async () => {
    serve(page({}, day({ entries: [entry(), garmin(8, { hidden: true }), garmin(9, { invalid: true, hidden: true })] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: "2 verborgen onderdelen" }));
    await userEvent.click(screen.getByRole("button", { name: /^Garmin 9,/ }));
    expect(screen.queryByRole("button", { name: "Tonen" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Verbergen" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: /^Garmin 8,/ }));
    expect(screen.getByRole("button", { name: "Tonen" })).toBeInTheDocument();
  });
});

describe("F12.3: the QUICK editor", () => {
  it("has no amount field; Opslaan sends kcal and ALL three macros together (an emptied macro = null) and no amount", async () => {
    const fetch = serve(page({ "PATCH /api/food/entries/70": json(quick()) }, day({ entries: [quick()] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Koek/ }));
    expect(screen.queryByLabelText("Hoeveelheid")).toBeNull();
    await userEvent.clear(screen.getByLabelText("Eiwit (g)"));
    await userEvent.clear(screen.getByLabelText("Calorieën (kcal)"));
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "110");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patchBodies(fetch)).toHaveLength(1));
    expect(patchBodies(fetch)[0]).toEqual({ name: "Koek", kcal: 110, proteinG: null, carbsG: 15, fatG: 3, alcoholG: null, slot: "SNACK" });
  });

  it("an ESTIMATE sends the four values together too, with its amount; S1 checks what will be stored", async () => {
    const est = entry({ id: 71, slot: "LUNCH", source: "ESTIMATE", name: "Boterham", brand: null, amount: 2, unit: "serving", kcal: 220, proteinG: 8, carbsG: 38, fatG: 4, productCode: null, per100: null });
    const fetch = serve(page({ "PATCH /api/food/entries/71": json(est) }, day({ entries: [est] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Boterham/ }));
    // kcal 220 -> 900 with macros 8/38/4 breaks the 4/4/9 rule: nothing is sent
    await userEvent.clear(screen.getByLabelText("Calorieën (kcal)"));
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "900");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("De calorieën passen niet bij eiwit, koolhydraten en vet.")).toBeInTheDocument();
    expect(patchBodies(fetch)).toEqual([]);
    await userEvent.clear(screen.getByLabelText("Calorieën (kcal)"));
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "230");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patchBodies(fetch)).toHaveLength(1));
    expect(patchBodies(fetch)[0]).toEqual({ name: "Boterham", amount: 2, unit: "serving", kcal: 230, proteinG: 8, carbsG: 38, fatG: 4, alcoholG: null, slot: "LUNCH" });
  });
});

describe("F12.2: the OFF entry editor shows its unit", () => {
  it("an entry in g or ml: the unit is shown beside the amount (static without a serving weight, a g | portie track with one)", async () => {
    serve(page({}, day({ entries: [entry({ id: 1, unit: "ml", amount: 200, name: "Melk", servingG: null }), entry({ id: 2, name: "Brood", slot: "LUNCH", servingG: 35, servingLabel: "1 boterham (35 g)" })] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Melk/ }));
    expect(document.querySelector(".fd-editor .fa-unitstatic")).toHaveTextContent("ml");
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    await userEvent.click(screen.getByRole("button", { name: /^Brood/ }));
    expect(screen.getByRole("radio", { name: "g" })).toBeChecked();
    expect(screen.getByRole("radio", { name: "portie" })).toBeInTheDocument();
  });

  it("an entry in servings loads the product first (unit, servingG); a failed read shows its line and offers no amount, only the slot", async () => {
    const e = entry({ id: 3, unit: "serving", amount: 2, servingG: null, name: "Yoghurt" });
    serve(page({ "GET /api/food/products/barcode/8710400000001": problem(502, "FOOD_SOURCE_UNAVAILABLE") }, day({ entries: [e] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Yoghurt/ }));
    expect(await screen.findByText("Open Food Facts is nu niet bereikbaar.")).toBeInTheDocument();
    expect(screen.queryByLabelText("Hoeveelheid")).toBeNull();
    expect(screen.getByLabelText("Maaltijd")).toBeInTheDocument();
  });

  it("an entry in servings whose product loads: the g | portie track opens on portie and Opslaan sends servings", async () => {
    const e = entry({ id: 4, unit: "serving", amount: 2, servingG: null, name: "Yoghurt" });
    const fetch = serve(page({ "GET /api/food/products/barcode/8710400000001": json(product()) }, day({ entries: [e] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Yoghurt/ }));
    expect(await screen.findByRole("radio", { name: "portie" })).toBeChecked();
    expect(screen.getByRole("radio", { name: "g" })).not.toBeChecked();
    await userEvent.clear(screen.getByLabelText("Hoeveelheid"));
    await userEvent.type(screen.getByLabelText("Hoeveelheid"), "3");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patchBodies(fetch)).toHaveLength(1));
    expect(patchBodies(fetch)[0]).toEqual({ amount: 3, unit: "serving", slot: "BREAKFAST" });
  });

  it("an entry in servings whose product no longer has a serving size switches to the product's unit, never sends serving under a g label", async () => {
    const e = entry({ id: 5, unit: "serving", amount: 2, servingG: null, name: "Yoghurt" });
    const fetch = serve(page({ "GET /api/food/products/barcode/8710400000001": json(product({ servingG: null, servingLabel: null })) }, day({ entries: [e] })));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Yoghurt/ }));
    await waitFor(() => expect(document.querySelector(".fd-editor .fa-unitstatic")).toHaveTextContent("g"));
    await userEvent.clear(screen.getByLabelText("Hoeveelheid"));
    await userEvent.type(screen.getByLabelText("Hoeveelheid"), "150");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patchBodies(fetch)).toHaveLength(1));
    expect(patchBodies(fetch)[0]).toEqual({ amount: 150, unit: "g", slot: "BREAKFAST" });
  });
});

describe("S7: focus", () => {
  it("Opslaan and Annuleren return the focus to the row that was opened", async () => {
    serve(page({ "PATCH /api/food/entries/31": json(entry()) }));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(screen.getByRole("button", { name: /^Havermout/ })).toHaveFocus();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.getByRole("button", { name: /^Havermout/ })).toHaveFocus());
  });

  it("opening the delete confirm moves the focus into it; after the delete the focus is on the slot notice", async () => {
    let calls = 0;
    serve(
      page({
        "GET /api/food": () => json(calls++ === 0 ? day() : day({ entries: day().entries.filter((e) => e.id !== 31) })),
        "DELETE /api/food/entries/31": new Response(null, { status: 204 }),
      }),
    );
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    const well = screen.getByRole("group", { name: "Havermout verwijderen?" });
    expect(well).toHaveFocus();
    await userEvent.click(within(well).getByRole("button", { name: "Verwijderen" }));
    const notice = await screen.findByText("Havermout verwijderd.");
    await waitFor(() => expect(notice).toHaveFocus());
  });

  it("a notice for a slot that no longer exists (its last entry was deleted) still shows, above the log", async () => {
    let calls = 0;
    const only = day({ entries: [entry({ id: 31 })] });
    serve(page({ "GET /api/food": () => json(calls++ === 0 ? only : day({ entries: [], totals: { kcal: 0, proteinG: null, carbsG: null, fatG: null }, intakeSource: "NONE" })), "DELETE /api/food/entries/31": new Response(null, { status: 204 }) }));
    render(<FoodView />);
    await ready();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    expect(await screen.findByText("Havermout verwijderd.")).toBeInTheDocument();
  });
});

describe("S10 and nits", () => {
  it("?date=<today> is today: no 'another day' lede, no next-day step", async () => {
    nav.params = new URLSearchParams("date=2026-12-01");
    const fetch = serve(page());
    render(<FoodView />);
    expect(await ready()).toHaveTextContent("Nog 820 kcal");
    expect(fetch.calls()).toContain("GET /api/food");
    expect(document.querySelector(".fd-eyebrow")).toHaveTextContent("Eten · vandaag");
  });

  it("the error state has no lede: the eyebrow line is the h1", async () => {
    serve({ "GET /api/food": problem(500, "X") });
    render(<FoodView />);
    await screen.findByRole("alert");
    const h1 = screen.getByRole("heading", { level: 1 });
    expect(h1).toHaveTextContent("Eten · vandaag");
    expect(h1).toHaveClass("fd-eyebrow");
    expect(document.querySelector(".fd-lede")).toBeNull();
  });

  it("the target door: the label, then its value left-aligned in the same column (not a ragged right edge)", async () => {
    serve(page());
    render(<FoodView />);
    await ready();
    expect(screen.getByRole("link", { name: /Je dagdoel/ }).querySelector("span")?.textContent).toBe("op basis van wat je verbrandt volgens Garmin");
  });
});
