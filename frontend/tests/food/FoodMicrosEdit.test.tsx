// ADR 0041 section 8 and V15: the micros of an estimate item follow the kcal and go with the POST; a fixed meal item keeps, scales and shows
// them (PUT round trip), "Maak dit je vaste ..." keeps each logged entry's, and estimate-macros never carries them.
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { MakeFixed } from "@/components/food/MakeFixed";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { estimateItemMacros, type FixedMeal, type FixedMealItem, type FoodEstimate } from "@/lib/api";
import { fixedMealFromEntries, itemsOf, roundItem, scaleItem } from "@/lib/fixedMeals";
import { setActiveLang } from "@/lib/i18n";
import { connection, integrations, profile, weight } from "../week/fixtures";
import { entry, json, plain, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

const estimateFixture = (): FoodEstimate => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0041-fixtures/estimate-photo.json"), "utf8")) as FoodEstimate;
const ZALM = { vitaminB12: 3.5, vitaminD: 11.0, phosphorus: 300, potassium: 450, selenium: 30, salt: 0.2 };

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-13T18:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

// ---- the estimate confirm list ----

const base = (extra: Routes = {}): Routes => ({
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
  "POST /api/food/estimate": json(estimateFixture()),
  "POST /api/food/entries": (body) => json({ ...(body as object), id: 1 }),
  ...extra,
});
const openList = async (extra: Routes = {}) => {
  const fetch = serve(base(extra));
  render(<AddPanel date="2026-12-13" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
  await userEvent.click(screen.getByRole("radio", { name: "Beschrijven" }));
  await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "zalm met broccoli en aardappelen");
  await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
  await screen.findByRole("heading", { name: "Schatting van de coach" });
  return fetch;
};
const items = () => within(document.querySelector(".fa-items") as HTMLElement).getAllByRole("listitem", {});
const itemLi = (name: string) => items().find((li) => li.querySelector(".fa-itemname span")?.textContent === name) as HTMLElement;
const entryPosts = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => c[0] === "/api/food/entries").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const commit = async (fetch: ReturnType<typeof serve>, n = 3) => {
  await userEvent.click(screen.getByRole("button", { name: `${n} toevoegen` }));
  await waitFor(() => expect(entryPosts(fetch)).toHaveLength(n));
};
const edit = (name: string) => userEvent.click(within(itemLi(name)).getByRole("button", { name: `Aanpassen: ${name}` }));

describe("the estimate confirm list shows an item's micros", () => {
  it("a collapsed row per item that has micros, none for an item without; opened it lists the known nutrients", async () => {
    await openList();
    const zalm = within(itemLi("Zalm")).getByRole("button", { name: "Vitamines en mineralen · 6 bekend" });
    expect(zalm).toHaveAttribute("aria-expanded", "false");
    expect(zalm.querySelector("svg")).not.toBeNull();
    expect(within(itemLi("Broccoli")).getByRole("button", { name: "Vitamines en mineralen · 6 bekend" })).toBeInTheDocument();
    expect(within(itemLi("Aardappelen")).queryByRole("button", { name: /Vitamines en mineralen/ })).toBeNull();
    await userEvent.click(zalm);
    expect(zalm).toHaveAttribute("aria-expanded", "true");
    expect(plain(within(itemLi("Zalm")).getByTestId("micro-item-vitaminD").textContent)).toContain("11 µg");
    expect(within(itemLi("Broccoli")).queryByTestId("micro-item-vitaminD")).toBeNull(); // another item stays collapsed
  });

  it("while an item is open for editing the block sits after its fields", async () => {
    await openList();
    await edit("Zalm");
    const li = itemLi("Zalm");
    const fields = li.querySelector(".fa-itemfields") as HTMLElement;
    const block = within(li).getByTestId("micros-item");
    expect(fields.compareDocumentPosition(block) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});

describe("Aanpassen: the micros follow the kcal (V8 amendment)", () => {
  it("untouched items go in with their micros; an item without micros sends no micros key", async () => {
    const fetch = await openList();
    await commit(fetch);
    const [zalm, broccoli, aardappel] = entryPosts(fetch);
    expect(zalm.micros).toEqual(ZALM);
    expect(broccoli.micros).toEqual({ fibre: 4.5, vitaminB9: 90, vitaminC: 120, vitaminK: 150, calcium: 70, potassium: 450 });
    expect(aardappel).not.toHaveProperty("micros");
    expect(zalm.source).toBe("ESTIMATE");
  });

  it("a new kcal scales them by new / opened kcal (260 to 273 is x 1.05; S1 keeps the macros in balance), shown in the block too", async () => {
    const fetch = await openList();
    await edit("Zalm");
    const kcal = within(itemLi("Zalm")).getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "273");
    await userEvent.click(within(itemLi("Zalm")).getByRole("button", { name: "Vitamines en mineralen · 6 bekend" }));
    expect(plain(within(itemLi("Zalm")).getByTestId("micro-item-phosphorus").textContent)).toContain("315 mg");
    await commit(fetch);
    expect(entryPosts(fetch)[0].kcal).toBe(273);
    expect(entryPosts(fetch)[0].micros).toEqual({ vitaminB12: 3.675, vitaminD: 11.55, phosphorus: 315, potassium: 472.5, selenium: 31.5, salt: 0.21 });
  });

  it("an amount edit scales the kcal and the macros (issue 26), and the micros follow the kcal", async () => {
    const fetch = await openList();
    await edit("Zalm");
    const amount = within(itemLi("Zalm")).getByLabelText("Hoeveelheid", { selector: "input" });
    await userEvent.clear(amount);
    await userEvent.type(amount, "250");
    await commit(fetch);
    const doubled = Object.fromEntries(Object.entries(ZALM).map(([id, v]) => [id, v * 2]));
    expect(entryPosts(fetch)[0]).toMatchObject({ amount: 250, kcal: 520, proteinG: 50, fatG: 35, micros: doubled });
  });

  it("an amount edit whose kcal is typed back to the opened value leaves the micros alone", async () => {
    const fetch = await openList();
    await edit("Zalm");
    const amount = within(itemLi("Zalm")).getByLabelText("Hoeveelheid", { selector: "input" });
    await userEvent.clear(amount);
    await userEvent.type(amount, "130");
    const kcal = within(itemLi("Zalm")).getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "260");
    await commit(fetch);
    expect(entryPosts(fetch)[0]).toMatchObject({ amount: 130, kcal: 260, micros: ZALM });
  });

  it("a unit change drops them: no block, no micros in the POST", async () => {
    const fetch = await openList();
    await edit("Zalm");
    await userEvent.selectOptions(within(itemLi("Zalm")).getByRole("combobox", { name: "Hoeveelheid" }), "ml");
    expect(within(itemLi("Zalm")).queryByTestId("micros-item")).toBeNull();
    await commit(fetch);
    expect(entryPosts(fetch)[0]).not.toHaveProperty("micros");
  });

  it("typing the kcal back to the opened value restores the micros (they scale from the opened item, never compounding)", async () => {
    const fetch = await openList();
    await edit("Zalm");
    const kcal = within(itemLi("Zalm")).getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "273");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "260");
    await commit(fetch);
    expect(entryPosts(fetch)[0].micros).toEqual(ZALM);
  });
});

// ---- the fixed meal editor ----

const ALL: FixedMeal["weekdays"] = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
const oats: FixedMealItem = { name: "Havermout", amount: 60, unit: "g", kcal: 225, proteinG: 8, carbsG: 38, fatG: 4, micros: { fibre: 6.2, iron: 2.4, salt: 0.1 } };
const plainMilk: FixedMealItem = { name: "Melk", amount: 200, unit: "ml", kcal: 92, proteinG: null, carbsG: null, fatG: null };
const meal = (its: FixedMealItem[]): FixedMeal => ({ id: "fm-1", slot: "BREAKFAST", name: "Havermout + melk", weekdays: ALL, items: its, since: "2026-11-30", madeFrom: null });
const settings = (meals: FixedMeal[]): Routes => ({
  "GET /api/integrations": json(integrations()),
  "GET /api/coach/profile": json(profile({ fixedMeals: meals })),
  "GET /api/weight": json(weight()),
  "GET /api/coach/connection": json(connection()),
  "PUT /api/coach/profile": (body) => json(body),
  "POST /api/food/estimate-macros": json({ proteinG: 3, carbsG: 4, fatG: 3.5, alcoholG: null, filled: ["proteinG", "carbsG", "fatG"] }),
});
const put = (fetch: ReturnType<typeof serve>) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === "PUT")?.[1] as RequestInit).body));
const openMeal = async (m: FixedMeal) => {
  const fetch = serve(settings([m]));
  render(<CoachSettings />);
  await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: / }));
  return { fetch, form: screen.getByRole("form", { name: "Vaste maaltijd" }) };
};
const save = async (fetch: ReturnType<typeof serve>, form: HTMLElement) => {
  await userEvent.click(within(form).getByRole("button", { name: "Opslaan" }));
  await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
};

describe("the fixed meal editor keeps, shows and scales item micros (V15)", () => {
  it("an item with micros has the read-only block; an item without has none", async () => {
    const { form } = await openMeal(meal([oats, plainMilk]));
    const li = within(form).getAllByRole("listitem");
    expect(within(li[0]).getByRole("button", { name: "Vitamines en mineralen · 3 bekend" })).toHaveAttribute("aria-expanded", "false");
    expect(within(li[1]).queryByTestId("micros-item")).toBeNull();
    // nothing to type: no field for micros anywhere in the item
    expect(within(li[0]).getAllByRole("textbox")).toHaveLength(1);
  });

  it("Opslaan with the amounts untouched sends the item's micros exactly as stored (PUT round trip)", async () => {
    const { fetch, form } = await openMeal(meal([oats, plainMilk]));
    await save(fetch, form);
    const sent = put(fetch).fixedMeals[0].items;
    expect(sent[0]).toEqual(oats);
    expect(sent[1]).toEqual(plainMilk);
    expect(sent[1]).not.toHaveProperty("micros");
  });

  it("an amount edit scales the micros with it (60 to 90 g is x 1.5), in the block and in the PUT", async () => {
    const { fetch, form } = await openMeal(meal([oats]));
    const box = within(form).getByRole("textbox", { name: "Havermout, Hoeveelheid (g)" });
    await userEvent.clear(box);
    await userEvent.type(box, "90");
    await userEvent.click(within(form).getByRole("button", { name: "Vitamines en mineralen · 3 bekend" }));
    expect(plain(within(form).getByTestId("micro-item-iron").textContent)).toContain("3,6 mg");
    await save(fetch, form);
    expect(put(fetch).fixedMeals[0].items[0].micros).toEqual({ fibre: 9.3, iron: 3.6, salt: 0.15 });
  });

  it("an invalid typed amount shows the micros as opened", async () => {
    const { form } = await openMeal(meal([oats]));
    const box = within(form).getByRole("textbox", { name: "Havermout, Hoeveelheid (g)" });
    await userEvent.clear(box);
    await userEvent.click(within(form).getByRole("button", { name: "Vitamines en mineralen · 3 bekend" }));
    expect(plain(within(form).getByTestId("micro-item-iron").textContent)).toContain("2,4 mg");
  });

  it("scaleItem scales the micros, leaves an item without the key alone and roundItem keeps them", () => {
    expect(scaleItem(oats, 120).micros).toEqual({ fibre: 12.4, iron: 4.8, salt: 0.2 });
    expect("micros" in scaleItem(plainMilk, 400)).toBe(false);
    expect(roundItem(scaleItem(oats, 90)).micros).toEqual({ fibre: 9.3, iron: 3.6, salt: 0.15 });
  });

  it("the coach's macro fill sends the item with micros null and the saved item keeps its micros", async () => {
    const { fetch, form } = await openMeal(meal([{ ...plainMilk, micros: { calcium: 240 } }, { ...oats, proteinG: null }]));
    await userEvent.click(await within(form).findByRole("button", { name: "Melk, Laat de coach schatten" }));
    await waitFor(() => expect(fetch.mock.calls.some((c) => c[0] === "/api/food/estimate-macros")).toBe(true));
    const body = JSON.parse(String((fetch.mock.calls.find((c) => c[0] === "/api/food/estimate-macros")?.[1] as RequestInit).body));
    expect(body.item.micros).toBeNull();
    expect(body.item).toMatchObject({ name: "Melk", amount: 200 });
    await within(form).findByText(/^De coach vulde aan/);
    await save(fetch, form);
    expect(put(fetch).fixedMeals[0].items[0]).toMatchObject({ name: "Melk", proteinG: 3, micros: { calcium: 240 } });
  });

  it("estimateItemMacros itself never puts micros in the body, whatever the item holds", async () => {
    const fetch = serve({ "POST /api/food/estimate-macros": json({ proteinG: null, carbsG: null, fatG: null, alcoholG: null, filled: [] }) });
    await estimateItemMacros({ ...plainMilk, micros: { calcium: 240 } }, "nl");
    const sent = JSON.parse(String((fetch.mock.calls[0][1] as RequestInit).body));
    expect(sent.item.micros).toBeNull();
    expect(JSON.stringify(sent)).not.toContain("calcium");
  });
});

describe("Maak dit je vaste ... keeps each logged entry's micros", () => {
  const logged = [
    entry({ id: 52, slot: "DINNER", source: "ESTIMATE", name: "Zalm", brand: null, amount: 125, unit: "g", kcal: 260, proteinG: 25, carbsG: 0, fatG: 17.5, productCode: null, per100: null, micros: ZALM }),
    entry({ id: 54, slot: "DINNER", source: "QUICK", name: "Koekje", brand: null, amount: 1, unit: "serving", kcal: 80, proteinG: null, carbsG: null, fatG: null, productCode: null, per100: null, micros: null }),
    entry({ id: 55, slot: "DINNER", source: "ESTIMATE", name: "Rijst", brand: null, amount: 100, unit: "g", kcal: 130, proteinG: 2.7, carbsG: 28, fatG: 0.3, productCode: null, per100: null, micros: {} }),
  ];
  it("itemsOf carries the micros of an entry that has some, and no key for none known or an empty object", () => {
    const its = itemsOf(logged);
    expect(its[0].micros).toEqual(ZALM);
    expect(its[1]).not.toHaveProperty("micros");
    expect(its[2]).not.toHaveProperty("micros");
    expect(fixedMealFromEntries("DINNER", logged)?.items[0].micros).toEqual(ZALM);
  });
  it("the PUT of the tap carries the items' micros", async () => {
    const fetch = serve({ "GET /api/coach/profile": json(profile({ fixedMeals: [] })), "PUT /api/coach/profile": (body) => json(body) });
    render(<MakeFixed slot="DINNER" entries={logged} onMade={() => undefined} />);
    await userEvent.click(screen.getByRole("button", { name: /Maak dit je vaste/ }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    const items = put(fetch).fixedMeals[0].items;
    expect(items[0].micros).toEqual(ZALM);
    expect(items[1]).not.toHaveProperty("micros");
    cleanup();
  });
});
