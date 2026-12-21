import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { clearDraft } from "@/components/food/addDraft";
import { setActiveLang } from "@/lib/i18n";
import { entry, json, onZoeken, plain, planned, problem, product, rx, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  // 08:00: the clock suggests Ontbijt for today
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T08:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
});

const onChanged = vi.fn();
/** The default method is under test in "fresh"; most tests are about Zoeken and pick it (unless a planned meal waits). */
const fresh = (over: Partial<Parameters<typeof AddPanel>[0]> = {}) =>
  render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={onChanged} onCancel={() => undefined} {...over} />);
const panel = (over: Partial<Parameters<typeof AddPanel>[0]> = {}) => {
  const r = fresh(over);
  return over.planned?.length ? r : onZoeken(r);
};
const posts = (fetch: ReturnType<typeof serve>) =>
  fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST" && String(c[0]).startsWith("/api/food/entries")).map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const calls = (fetch: ReturnType<typeof serve>, prefix: string) => fetch.calls().filter((c) => c.startsWith(prefix));
const recentItem = (over = {}) => ({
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
const method = (name: string) => screen.getByRole("radio", { name });

describe("Add: the method switch (food.md 4.2)", () => {
  const labels = () => screen.getAllByRole("radio").map((r) => (r as HTMLInputElement).labels?.[0]?.textContent);
  const coachOn: Routes = {
    "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
    "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
  };

  it("the add methods read Gepland, Beschrijven, Zoeken, Snel (Gepland only while a planned meal is not logged)", () => {
    serve({});
    const { unmount } = fresh();
    expect(labels()).toEqual(["Beschrijven", "Zoeken", "Snel"]);
    unmount();
    fresh({ planned: [planned()] });
    expect(labels()).toEqual(["Gepland", "Beschrijven", "Zoeken", "Snel"]);
  });

  it("without an unlogged planned meal and with describing available the add flow opens on Beschrijven", async () => {
    serve(coachOn);
    fresh();
    await waitFor(() => expect(method("Beschrijven")).toBeChecked());
    expect(screen.getByLabelText("Wat heb je gegeten?")).toBeInTheDocument();
  });

  it("with the coach off or no model linked it opens on Zoeken", async () => {
    serve({ "GET /api/coach/profile": json({ enabled: false, intakeDone: true }), "GET /api/coach/connection": json({ provider: "none", providerName: null }) });
    const off = fresh();
    await new Promise((r) => setTimeout(r, 0));
    expect(method("Zoeken")).toBeChecked();
    off.unmount();
    serve({ "GET /api/coach/profile": json({ enabled: true, intakeDone: true }), "GET /api/coach/connection": json({ provider: "none", providerName: null }) });
    fresh();
    await new Promise((r) => setTimeout(r, 0));
    expect(method("Zoeken")).toBeChecked();
  });

  it("an unlogged planned or fixed meal still opens Gepland", async () => {
    serve(coachOn);
    fresh({ planned: [planned()] });
    await new Promise((r) => setTimeout(r, 0));
    expect(method("Gepland")).toBeChecked();
  });

  it("a picked method is never replaced when the availability arrives", async () => {
    serve(coachOn);
    fresh();
    await userEvent.click(method("Snel"));
    await new Promise((r) => setTimeout(r, 10));
    expect(method("Snel")).toBeChecked();
  });

  // the coach reads held back until `release()`: the availability is unknown until then
  const held = (profile: unknown) => {
    const base = serve({ "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }) });
    let release: () => void = () => undefined;
    const gate = new Promise<void>((r) => (release = r));
    vi.stubGlobal("fetch", async (path: string, init?: RequestInit) => {
      if (path === "/api/coach/profile") {
        await gate;
        return json(profile);
      }
      return base(path, init);
    });
    return release;
  };
  const settle = () => new Promise((r) => setTimeout(r, 20));

  it("while the coach reads are unknown the add flow opens on Beschrijven", () => {
    held({ enabled: true, intakeDone: true });
    fresh();
    expect(method("Beschrijven")).toBeChecked();
  });

  it("a late 'coach off' before any interaction moves Beschrijven to Zoeken once", async () => {
    const release = held({ enabled: false, intakeDone: true });
    fresh();
    expect(method("Beschrijven")).toBeChecked();
    release();
    await waitFor(() => expect(method("Zoeken")).toBeChecked());
  });

  it("typed text in Zoeken is kept and its pane stays when the availability resolves late", async () => {
    const release = held({ enabled: false, intakeDone: true });
    fresh();
    await userEvent.click(method("Zoeken"));
    await userEvent.type(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" }), "yog");
    release();
    await settle();
    expect(method("Zoeken")).toBeChecked();
    expect(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" })).toHaveValue("yog");
  });

  it("typing in Beschrijven ends the default: a late 'coach off' does not unmount the pane", async () => {
    const release = held({ enabled: false, intakeDone: true });
    fresh();
    await userEvent.type(screen.getByLabelText("Wat heb je gegeten?"), "twee boterhammen");
    release();
    await settle();
    expect(method("Beschrijven")).toBeChecked();
  });

  // F31.2(d): the planned meal is logged (it leaves `planned`) while Gepland is the picked method
  const loggedFrom = async (profile: unknown) => {
    serve({ "GET /api/coach/profile": json(profile), "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }) });
    const props = { date: "2026-12-01", isToday: true, docked: false, onChanged, onCancel: () => undefined };
    const r = render(<AddPanel {...props} planned={[planned()]} />);
    await userEvent.click(method("Gepland"));
    expect(method("Gepland")).toBeChecked();
    await settle();
    r.rerender(<AddPanel {...props} planned={[]} />);
  };

  it("Gepland picked and logged falls back to Beschrijven when describing is available and to Zoeken when it is known unavailable", async () => {
    await loggedFrom({ enabled: true, intakeDone: true });
    await waitFor(() => expect(method("Beschrijven")).toBeChecked());
    cleanup();
    await loggedFrom({ enabled: false, intakeDone: true });
    await waitFor(() => expect(method("Zoeken")).toBeChecked());
  });

  it("D91: the method control carries fa-method-4 with four methods (2 + 2 when narrow), not with three", () => {
    serve({});
    const { container, unmount } = panel();
    expect(container.querySelector(".fa-method")).not.toHaveClass("fa-method-4");
    unmount();
    const four = panel({ planned: [planned()] });
    expect(four.container.querySelector(".fa-method")).toHaveClass("fa-method-4");
  });

  it("Gepland: the row is '{slot} · 1 portie · {kcal}', one tap POSTs PLANNED, the panel says so and the day re-reads", async () => {
    const fetch = serve({ "POST /api/food/entries": json(entry({ id: 70, slot: "DINNER", name: "Linzensoep" }), 201) });
    panel({ planned: [planned()] });
    expect(plain(screen.getByText(/^Avondeten · /).textContent)).toBe("Avondeten · 1 portie · 420 kcal");
    expect(screen.getByText("Uit je weekplan. Eén tik voegt 1 portie toe; je kunt het daarna aanpassen.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Linzensoep" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toMatchObject({ date: "2026-12-01", slot: "DINNER", source: "PLANNED", plannedMealId: 40, servings: 1, amount: 1, unit: "serving" });
    expect(await screen.findByRole("status")).toHaveTextContent("Linzensoep toegevoegd bij avondeten.");
    expect(onChanged).toHaveBeenCalled();
  });

  it("a planned meal without kcal opens Snel with the recipe name (F1.6), no POST", async () => {
    const fetch = serve({});
    panel({ planned: [planned({ kcalPerServing: null, proteinPerServingG: null })] });
    expect(screen.getByText(/geen calorieën in Mealie/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Linzensoep" }));
    expect(method("Snel")).toBeChecked();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Linzensoep");
    expect(posts(fetch)).toEqual([]);
  });
});

describe("Add: Zoeken (food.md 4.4)", () => {
  it("shows the recent items before any search (no OFF call): '[brand · ]{amount} · {kcal}', and the OFF privacy line", async () => {
    const fetch = serve({ "GET /api/food/recent?limit=20": json({ items: [recentItem(), recentItem({ name: "Pasta", brand: null, source: "MEALIE", productCode: null, per100: null, recipeId: "r1", amount: 2, unit: "serving", kcal: 600 })] }) });
    panel();
    expect(await screen.findByRole("heading", { name: "Eerder toegevoegd" })).toBeInTheDocument();
    expect(plain(screen.getByRole("button", { name: /^Havermout(?!.*toevoegen)/ }).textContent)).toBe("HavermoutHuismerk · 60 g · 225 kcal");
    expect(plain(screen.getByRole("button", { name: /^Pasta(?!.*toevoegen)/ }).textContent)).toBe("Pasta2 porties · 600 kcal");
    expect(screen.getByText("Je zoekwoorden en barcodes gaan naar Open Food Facts, verder niets.")).toBeInTheDocument();
    expect(calls(fetch, "GET /api/food/products")).toEqual([]);
  });

  it("a failing or empty recent list leaves no section at all (silent)", async () => {
    serve({ "GET /api/food/recent?limit=20": problem(500, "X") });
    const { unmount } = panel();
    await waitFor(() => expect(screen.queryByRole("heading", { name: "Eerder toegevoegd" })).toBeNull());
    unmount();
    serve({ "GET /api/food/recent?limit=20": json({ items: [] }) });
    panel();
    await waitFor(() => expect(screen.queryByRole("heading", { name: "Eerder toegevoegd" })).toBeNull());
  });

  it("never searches while typing; one search on submit (Zoek or Enter) with the query and the recipes in parallel", async () => {
    const fetch = serve({
      "GET /api/food/products?q=yoghurt": json({ products: [product(), product({ code: "2", name: "Yoghurt met honing", brand: null, per100: { kcal: null, proteinG: null, carbsG: null, fatG: null }, servingG: null, servingLabel: null })] }),
      "GET /api/food/recipes?q=yoghurt": json({ recipes: [] }),
    });
    panel();
    const field = screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" });
    await userEvent.type(field, "yoghurt");
    expect(calls(fetch, "GET /api/food/products")).toEqual([]);
    await userEvent.type(field, "{Enter}");
    expect(await screen.findByRole("button", { name: /^Griekse yoghurt 10%/ })).toBeInTheDocument();
    expect(calls(fetch, "GET /api/food/products")).toEqual(["GET /api/food/products?q=yoghurt"]);
    expect(plain(screen.getByRole("button", { name: /^Griekse yoghurt/ }).textContent)).toBe("Griekse yoghurt 10%Huismerk · 120 kcal per 100 g");
    await userEvent.click(screen.getByRole("button", { name: "Zonder calorieën (1)" })); // F18: the unknown ones sit in a closed group
    expect(plain(screen.getByRole("button", { name: /^Yoghurt met honing/ }).textContent)).toBe("Yoghurt met honingcalorieën onbekend");
    expect(screen.getByRole("link", { name: "Open Food Facts" })).toHaveAttribute("href", "https://world.openfoodfacts.org");
  });

  it("under 3 characters: the words under the field and no call; the query is capped at 80", async () => {
    const fetch = serve({});
    panel();
    await search("ab");
    expect(screen.getByText("Typ minstens 3 tekens.")).toBeInTheDocument();
    expect(calls(fetch, "GET /api/food/products")).toEqual([]);
    const field = screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" }) as HTMLInputElement;
    await userEvent.clear(field);
    await userEvent.type(field, "x".repeat(90));
    expect(Array.from(field.value)).toHaveLength(80);
  });

  it("a typed 8-14 digit query goes to the barcode lookup, not the search, and opens the amount step", async () => {
    const fetch = serve({ "GET /api/food/products/barcode/8710400000001": json(product()) });
    panel();
    await search("8710400000001");
    expect(await screen.findByRole("heading", { name: "Griekse yoghurt 10%" })).toBeInTheDocument();
    expect(fetch.calls()).toContain("GET /api/food/products/barcode/8710400000001");
    expect(calls(fetch, "GET /api/food/products?")).toEqual([]);
  });

  it("404 PRODUCT_NOT_FOUND: its words, 'Zoek op naam' clears the field, 'Snel invoeren' opens Snel", async () => {
    serve({ "GET /api/food/products/barcode/12345678": problem(404, "PRODUCT_NOT_FOUND") });
    panel();
    await search("12345678");
    expect(await screen.findByText(/^Deze barcode staat niet in Open Food Facts\./)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Zoek op naam" }));
    const field = screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" });
    expect(field).toHaveValue("");
    expect(field).toHaveFocus();
    await search("12345678");
    await userEvent.click(await screen.findByRole("button", { name: "Snel invoeren" }));
    expect(method("Snel")).toBeChecked();
  });

  it("200 with no products and no recipes: 'Niets gevonden voor ‘q’.' and Snel invoeren with the query as the name", async () => {
    serve({ "GET /api/food/products?q=zzzz": json({ products: [] }), "GET /api/food/recipes?q=zzzz": json({ recipes: [] }) });
    panel();
    await search("zzzz");
    expect(await screen.findByText(/Niets gevonden voor ‘zzzz’\./)).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Snel invoeren" }));
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("zzzz");
  });

  it.each([
    ["429 FOOD_RATE_LIMIT", problem(429, "FOOD_RATE_LIMIT"), "Open Food Facts krijgt even te veel vragen van deze server. Probeer het over een minuut opnieuw."],
    ["a 429 without a code", problem(429, "X"), "Open Food Facts krijgt even te veel vragen van deze server. Probeer het over een minuut opnieuw."],
    ["502 FOOD_SOURCE_UNAVAILABLE", problem(502, "FOOD_SOURCE_UNAVAILABLE"), "Open Food Facts is nu niet bereikbaar."],
    ["no answer at all", new Error("down") as unknown as Response, "Open Food Facts is nu niet bereikbaar."],
  ])("%s: its words, 'Je eerder toegevoegde producten werken wel.' and the recent list stays", async (_n, answer, words) => {
    serve({ "GET /api/food/products?q=melk": answer, "GET /api/food/recent?limit=20": json({ items: [recentItem()] }) });
    panel();
    await screen.findByRole("heading", { name: "Eerder toegevoegd" });
    await search("melk");
    expect(await screen.findByText(words)).toBeInTheDocument();
    expect(screen.getByText("Je eerder toegevoegde producten werken wel.")).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Eerder toegevoegd" })).toBeInTheDocument();
  });

  it("the server's 400 QUERY_TOO_SHORT shows the same words as the client check", async () => {
    serve({ "GET /api/food/products?q=melk": problem(400, "QUERY_TOO_SHORT") });
    panel();
    await search("melk");
    expect(await screen.findByText("Typ minstens 3 tekens.")).toBeInTheDocument();
  });

  it("a recent OFF item opens the amount step with the amount of its last use", async () => {
    serve({ "GET /api/food/recent?limit=20": json({ items: [recentItem()] }) });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /^Havermout(?!.*toevoegen)/ }));
    expect(screen.getByRole("heading", { name: "Havermout" })).toBeInTheDocument();
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("60");
    expect(plain(document.querySelector(".fa-preview")?.textContent)).toBe("225 kcal · eiwit 8 g · koolhydraten 38 g · vet 4 g");
  });

  it("a recent QUICK item reopens as Snel with its values", async () => {
    serve({ "GET /api/food/recent?limit=20": json({ items: [recentItem({ name: "Koek", brand: null, source: "QUICK", productCode: null, per100: null, amount: 1, unit: "serving", kcal: 150, proteinG: null, carbsG: null, fatG: null })] }) });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /^Koek(?!.*toevoegen)/ }));
    expect(method("Snel")).toBeChecked();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Koek");
    expect(screen.getByLabelText("Calorieën (kcal)")).toHaveValue("150");
  });

  it("recipes from Mealie: listed under the products, tap opens the servings step, the POST is MEALIE with servings (the server computes)", async () => {
    const fetch = serve({
      "GET /api/food/products?q=pasta": json({ products: [] }),
      "GET /api/food/recipes?q=pasta": json({ recipes: [{ recipeId: "r1", name: "Pasta pesto", kcalPerServing: 600, proteinPerServingG: 20, carbsPerServingG: 70, fatPerServingG: 25 }] }),
      "POST /api/food/entries": json(entry({ id: 90, name: "Pasta pesto", source: "MEALIE", slot: "BREAKFAST" }), 201),
    });
    panel();
    await search("pasta");
    expect(await screen.findByRole("heading", { name: "Recepten uit Mealie" })).toBeInTheDocument();
    expect(plain(screen.getByRole("button", { name: /^Pasta pesto/ }).textContent)).toBe("Pasta pesto1 portie · 600 kcal");
    await userEvent.click(screen.getByRole("button", { name: /^Pasta pesto/ }));
    const servings = screen.getByLabelText("Porties");
    await userEvent.clear(servings);
    await userEvent.type(servings, "1,5");
    expect(plain(document.querySelector(".fa-preview")?.textContent)).toBe("900 kcal");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toMatchObject({ source: "MEALIE", recipeId: "r1", servings: 1.5, amount: 1.5, unit: "serving", slot: "BREAKFAST", date: "2026-12-01" });
  });

  it("a recipe without kcal per serving cannot be one tap: it opens Snel with its name (F1.6)", async () => {
    const fetch = serve({
      "GET /api/food/products?q=soep": json({ products: [] }),
      "GET /api/food/recipes?q=soep": json({ recipes: [{ recipeId: "r2", name: "Soep", kcalPerServing: null, proteinPerServingG: null, carbsPerServingG: null, fatPerServingG: null }] }),
    });
    panel();
    await search("soep");
    await userEvent.click(await screen.findByRole("button", { name: /^Soep/ }));
    expect(method("Snel")).toBeChecked();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Soep");
    expect(posts(fetch)).toEqual([]);
  });
});

describe("Add: the amount step (food.md 4.5)", () => {
  const open = async (p = product(), extra: Routes = {}, props: Partial<Parameters<typeof AddPanel>[0]> = {}) => {
    const fetch = serve({ "GET /api/food/products?q=yoghurt": json({ products: [p] }), "GET /api/food/recipes?q=yoghurt": json({ recipes: [] }), ...extra });
    panel(props);
    await search("yoghurt");
    await userEvent.click(await screen.findByRole("button", { name: new RegExp(`^${p.name}`) }));
    return fetch;
  };

  it("starts at one serving when the product has one (with its label), previews per100 x amount live, and switches unit", async () => {
    await open();
    expect(screen.getByRole("heading", { name: "Griekse yoghurt 10%" })).toBeInTheDocument();
    expect(plain(document.querySelector(".fa-foot2")?.textContent)).toBe("Huismerk · 120 kcal per 100 g");
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("1");
    expect(plain(screen.getByText(/^1 portie = /).textContent)).toBe("1 portie = 1 bakje (150 g)");
    expect(plain(document.querySelector(".fa-preview")?.textContent)).toBe("180 kcal · eiwit 9 g · koolhydraten 6 g · vet 15 g");
    await userEvent.click(screen.getByRole("radio", { name: "g" }));
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("100");
    expect(plain(document.querySelector(".fa-preview")?.textContent)).toBe("120 kcal · eiwit 6 g · koolhydraten 4 g · vet 10 g");
    await userEvent.clear(screen.getByLabelText("Hoeveelheid"));
    await userEvent.type(screen.getByLabelText("Hoeveelheid"), "250");
    expect(plain(document.querySelector(".fa-preview")?.textContent)).toBe("300 kcal · eiwit 15 g · koolhydraten 10 g · vet 25 g");
  });

  it("a product without a serving has no unit switch and starts at 100 g (ml for a drink)", async () => {
    await open(product({ servingG: null, servingLabel: null, unit: "ml", name: "Melk" }));
    expect(screen.queryByRole("radio", { name: "portie" })).toBeNull();
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("100");
    expect(screen.queryByRole("radio", { name: "ml" })).toBeNull();
    expect(document.querySelector(".fa-unitstatic")).toHaveTextContent("ml");
  });

  it("names the source: the community note and the attribution with a link to THIS product's page", async () => {
    await open();
    expect(screen.getByText("Ingevoerd door de Open Food Facts-gemeenschap. Een indicatie: kijk op het etiket als het precies moet.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Open Food Facts" })).toHaveAttribute("href", "https://world.openfoodfacts.org/product/8710400000001");
    expect(screen.getByRole("link", { name: "ODbL" })).toHaveAttribute("href", "https://opendatacommons.org/licenses/odbl/1-0/");
  });

  it("Toevoegen POSTs an OFF entry with the product code, the slot the clock suggests (08:00 = Ontbijt), says so, and returns to the results", async () => {
    const fetch = await open(product(), { "POST /api/food/entries": json(entry({ id: 80, name: "Griekse yoghurt 10%" }), 201) });
    expect(screen.getByLabelText("Maaltijd")).toHaveValue("BREAKFAST");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toEqual({ date: "2026-12-01", slot: "BREAKFAST", source: "OFF", name: "Griekse yoghurt 10%", amount: 1, unit: "serving", kcal: 180, proteinG: 9, carbsG: 6, fatG: 15, productCode: "8710400000001" });
    expect(await screen.findByRole("status")).toHaveTextContent("Griekse yoghurt 10% toegevoegd bij ontbijt.");
    // the panel stays open on the results (three items for breakfast is normal)
    expect(screen.getByRole("button", { name: /^Griekse yoghurt 10%/ })).toBeInTheDocument();
    expect(onChanged).toHaveBeenCalled();
  });

  it("another day has no default slot: 'Kies', and a commit without one says 'Kies bij welke maaltijd dit hoort.' and sends nothing", async () => {
    const fetch = await open(product(), { "POST /api/food/entries": json(entry(), 201) }, { date: "2026-11-30", isToday: false });
    const slot = screen.getByLabelText("Maaltijd");
    expect(slot).toHaveValue("");
    expect(within(slot).getByRole("option", { name: "Kies" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Kies bij welke maaltijd dit hoort.")).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
    await userEvent.selectOptions(slot, "DINNER");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toMatchObject({ date: "2026-11-30", slot: "DINNER" });
  });

  it("S1 before the POST: an amount of 0 or over the cap gets its line and nothing is sent (g/ml and servings have different words)", async () => {
    const fetch = await open();
    await userEvent.clear(screen.getByLabelText("Hoeveelheid"));
    await userEvent.type(screen.getByLabelText("Hoeveelheid"), "21");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Meer dan 0 en hoogstens 20 porties.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("radio", { name: "g" }));
    await userEvent.clear(screen.getByLabelText("Hoeveelheid"));
    await userEvent.type(screen.getByLabelText("Hoeveelheid"), "0");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Meer dan 0 en hoogstens 3.000 g of ml.")).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
  });

  it("the server's INVALID_NUTRITION (field amount) lands under Hoeveelheid; INVALID_SOURCE and a failure above the commit", async () => {
    let answer = json({ code: "INVALID_NUTRITION", field: "amount" }, 400);
    await open(product(), { "POST /api/food/entries": () => answer });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(await screen.findByText("Meer dan 0 en hoogstens 20 porties.")).toBeInTheDocument();
    answer = problem(400, "INVALID_SOURCE");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Dit kan hier niet worden toegevoegd.");
    answer = problem(500, "X");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("Niet opgeslagen"));
  });

  const noKcal = { kcal: null, proteinG: null, carbsG: null, fatG: null };

  it("F12.1: a product OFF knows no calories for opens Snel with its name and brand (no amount step, no kcal field, no POST)", async () => {
    const fetch = await open(product({ name: "Yoghurt honing", brand: "Boni", per100: noKcal, servingG: null, servingLabel: null }), { "POST /api/food/entries": json(entry(), 201) });
    expect(method("Snel")).toBeChecked();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Yoghurt honing (Boni)");
    expect(screen.queryByText(/kent de calorieën van dit product niet/)).toBeNull();
    expect(screen.queryByLabelText("Hoeveelheid")).toBeNull();
    expect(posts(fetch)).toEqual([]);
  });

  it("F12.1: the same through a typed barcode and through a recent item", async () => {
    serve({ "GET /api/food/products/barcode/8710400000009": json(product({ name: "Skyr", brand: null, per100: noKcal })) });
    const { unmount } = panel();
    await search("8710400000009");
    await waitFor(() => expect(method("Snel")).toBeChecked());
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Skyr");
    unmount();
    clearDraft(); // a panel that opens clean (the same date would keep the method, F17.3)
    serve({ "GET /api/food/recent?limit=20": json({ items: [recentItem({ name: "Kwark", brand: "Almarin", per100: noKcal })] }) });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /^Kwark(?!.*toevoegen)/ }));
    expect(method("Snel")).toBeChecked();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Kwark (Almarin)");
  });

  it("M2: the amount step validates name, amount and kcal only: a beer whose macros do not add up to its kcal still POSTs", async () => {
    const beer = product({ name: "Pilsener", brand: "Heineken", per100: { kcal: 43, proteinG: 0.5, carbsG: 3.6, fatG: 0 }, servingG: null, servingLabel: null, unit: "ml" });
    const fetch = await open(beer, { "POST /api/food/entries": json(entry({ name: "Pilsener" }), 201) });
    await userEvent.clear(screen.getByLabelText("Hoeveelheid"));
    await userEvent.type(screen.getByLabelText("Hoeveelheid"), "330");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    // 330 ml: 142 kcal against 4*1.7 + 4*11.9 = 54 from the macros: the 4/4/9 rule would refuse it, the server stores the macros as unknown (F6.2)
    expect(posts(fetch)[0]).toMatchObject({ source: "OFF", amount: 330, unit: "ml", kcal: 142, productCode: "8710400000001" });
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("‹ Zoeken goes back to the results without sending anything", async () => {
    const fetch = await open();
    await userEvent.click(screen.getByRole("button", { name: /Zoeken$/ }));
    expect(screen.getByRole("button", { name: /^Griekse yoghurt 10%/ })).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
  });
});

describe("Add: Snel (food.md 4.7)", () => {
  const fill = async (fields: Record<string, string>) => {
    for (const [label, value] of Object.entries(fields)) await userEvent.type(screen.getByLabelText(rx(label, "start")), value);
  };

  it("name optional, calories required, macros optional: POST QUICK with 1 serving, unknown macros null, the slot the clock suggests", async () => {
    const fetch = serve({ "POST /api/food/entries": json(entry({ id: 95, source: "QUICK", name: "" }), 201) });
    panel();
    await userEvent.click(method("Snel"));
    expect(screen.getByText("Mag leeg blijven", { exact: false })).toBeInTheDocument();
    expect(screen.getByText("Eiwit, koolhydraten en vet mogen leeg blijven.")).toBeInTheDocument();
    await fill({ "Calorieën (kcal)": "250" });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toEqual({ date: "2026-12-01", slot: "BREAKFAST", source: "QUICK", name: "", amount: 1, unit: "serving", kcal: 250, proteinG: null, carbsG: null, fatG: null });
    // a nameless entry is announced by its fallback name; the form is empty again for the next one
    expect(await screen.findByRole("status")).toHaveTextContent("Snel ingevoerd toegevoegd bij ontbijt.");
    expect(screen.getByLabelText("Calorieën (kcal)")).toHaveValue("");
  });

  it("with a name and macros; a comma decimal is understood", async () => {
    const fetch = serve({ "POST /api/food/entries": json(entry(), 201) });
    panel();
    await userEvent.click(method("Snel"));
    await fill({ Naam: "Appel", "Calorieën (kcal)": "95", "Eiwit (g)": "0,5", "Koolhydraten (g)": "21", "Vet (g)": "0,3" });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0]).toMatchObject({ name: "Appel", kcal: 95, proteinG: 0.5, carbsG: 21, fatG: 0.3 });
  });

  it("S1 before the POST: kcal outside 0..3000, a negative macro and calories that do not match the macros each get their line; nothing is sent", async () => {
    const fetch = serve({});
    panel();
    await userEvent.click(method("Snel"));
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Tussen 0 en 3.000 kcal per onderdeel.")).toBeInTheDocument();
    await fill({ "Calorieën (kcal)": "100", "Eiwit (g)": "50", "Koolhydraten (g)": "50", "Vet (g)": "50" });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("De calorieën passen niet bij eiwit, koolhydraten en vet.")).toBeInTheDocument();
    await userEvent.clear(screen.getByLabelText("Eiwit (g)"));
    await userEvent.type(screen.getByLabelText("Eiwit (g)"), "-1");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Kan niet negatief zijn.")).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
  });

  it("every INVALID_NUTRITION field the server can name has its line (kcal, macro, macros, amount, name) and an unknown one the general line", async () => {
    let field: string | null = "kcal";
    serve({ "POST /api/food/entries": () => json(field ? { code: "INVALID_NUTRITION", field } : { code: "INVALID_NUTRITION" }, 400) });
    panel();
    await userEvent.click(method("Snel"));
    await fill({ "Calorieën (kcal)": "100" });
    const lines: [string | null, string][] = [
      ["kcal", "Tussen 0 en 3.000 kcal per onderdeel."],
      ["protein", "Kan niet negatief zijn."],
      ["carbs", "Kan niet negatief zijn."],
      ["fat", "Kan niet negatief zijn."],
      ["macros", "De calorieën passen niet bij eiwit, koolhydraten en vet."],
      ["amount", "Meer dan 0 en hoogstens 20 porties."],
      ["name", "Hoogstens 120 tekens."],
      [null, "Dit klopt niet helemaal. Kijk de waarden na."],
    ];
    for (const [f, words] of lines) {
      field = f;
      await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
      expect(await screen.findByText(words)).toBeInTheDocument();
    }
  });

  it("the page variant (web below 940) has Annuleren left of the commit", async () => {
    const cancel = vi.fn();
    serve({});
    panel({ onCancel: cancel });
    await userEvent.click(method("Snel"));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(cancel).toHaveBeenCalled();
  });
});

describe("Add: Beschrijven and the estimate (food.md 4.8, 5)", () => {
  const profile = (enabled: boolean) => json({ enabled, intakeDone: true });
  const conn = (provider = "openai-compatible", providerName: string | null = "Google Gemini") => json({ provider, providerName });
  const base = (extra: Routes = {}): Routes => ({ "GET /api/coach/profile": profile(true), "GET /api/coach/connection": conn(), ...extra });
  const estimate = (over = {}) => ({
    items: [
      { name: "Volkoren boterham", amount: 2, unit: "serving", kcal: 220, proteinG: 9, carbsG: 38, fatG: 3 },
      { name: "Jonge kaas", amount: 40, unit: "g", kcal: 145, proteinG: 10, carbsG: 0, fatG: 11 },
      { name: "Appel", amount: 1, unit: "serving", kcal: 95, proteinG: 0.5, carbsG: 21, fatG: 0.3 },
    ],
    dropped: 1,
    ...over,
  });
  const describeIt = async (text = "twee boterhammen met kaas en een appel") => {
    await userEvent.click(method("Beschrijven"));
    await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), text);
  };
  const estimateRoute = (answer: Response | Error | (() => Response | Error)) => ({ "POST /api/food/estimate": typeof answer === "function" ? answer : answer });
  const start = async (extra: Routes = {}) => {
    const fetch = serve(base(extra));
    panel();
    await describeIt();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    return fetch;
  };

  it("names where the text goes (the linked model) and sends text and language; nothing is stored by the call", async () => {
    const fetch = serve(base(estimateRoute(json(estimate()))));
    panel();
    await describeIt();
    await waitFor(() => expect(screen.getByText("Je beschrijving gaat naar Google Gemini om te schatten. Noem je een merk, dan zoeken we dat product op bij Open Food Facts. Er gaat verder niets mee.")).toBeInTheDocument());
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
    const call = fetch.mock.calls.find((c) => String(c[0]) === "/api/food/estimate");
    expect(JSON.parse(String((call?.[1] as RequestInit).body))).toEqual({ text: "twee boterhammen met kaas en een appel", language: "nl" });
    expect(posts(fetch)).toEqual([]);
  });

  it("the words say 'je taalmodel' while the provider name is unknown", async () => {
    serve(base({ "GET /api/coach/connection": conn("openai-compatible", null) }));
    panel();
    await userEvent.click(method("Beschrijven"));
    await waitFor(() => expect(screen.getByText("Je beschrijving gaat naar je taalmodel om te schatten. Noem je een merk, dan zoeken we dat product op bij Open Food Facts. Er gaat verder niets mee.")).toBeInTheDocument());
  });

  it("under 3 characters: estimate.tooShort and no call; the counter starts at 450 of 500", async () => {
    const fetch = serve(base());
    panel();
    await describeIt("ab");
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(screen.getByText("Schrijf minstens 3 tekens.")).toBeInTheDocument();
    expect(calls(fetch, "POST /api/food/estimate")).toEqual([]);
    expect(screen.queryByText(/van 500$/)).toBeNull();
    await userEvent.clear(screen.getByLabelText("Wat heb je gegeten?"));
    await userEvent.click(screen.getByLabelText("Wat heb je gegeten?"));
    await userEvent.paste("x".repeat(460));
    expect(screen.getByText("460 van 500")).toBeInTheDocument();
    await userEvent.paste("y".repeat(100));
    expect(screen.getByText("500 van 500")).toBeInTheDocument();
  });

  it("while it runs: 'De coach schat in…' replaces the button, the text stays readable", async () => {
    let release: (r: Response) => void = () => undefined;
    serve(base({ "POST /api/food/estimate": (() => new Promise<Response>((res) => (release = res))) as unknown as () => Response }));
    panel();
    await describeIt();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(await screen.findByText("De coach schat in…")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Schat in" })).toBeNull();
    expect(screen.getByLabelText("Wat heb je gegeten?")).toHaveAttribute("readonly");
    release(json(estimate()));
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
  });

  it("the coach is off in the profile: the pane opens in that state with 'Coach aanzetten' and no field", async () => {
    serve(base({ "GET /api/coach/profile": profile(false) }));
    panel();
    await userEvent.click(method("Beschrijven"));
    expect(await screen.findByText("Schatten doet de coach, en die staat uit.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Coach aanzetten" })).toHaveAttribute("href", "/settings/coach");
    expect(screen.queryByLabelText("Wat heb je gegeten?")).toBeNull();
    expect(screen.queryByRole("button", { name: "Schat in" })).toBeNull();
  });

  it("a model known to be unlinked opens like the coach-off state: no field, no 'Schat in', only 'Taalmodel koppelen'", async () => {
    serve(base({ "GET /api/coach/connection": conn("none", null) }));
    panel();
    await userEvent.click(method("Beschrijven"));
    expect(await screen.findByText(/^Schatten doet de coach, en je hebt nog geen taalmodel gekoppeld\./)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Taalmodel koppelen/ })).toHaveAttribute("href", "/settings/coach");
    expect(screen.queryByLabelText("Wat heb je gegeten?")).toBeNull();
    expect(screen.queryByRole("button", { name: "Schat in" })).toBeNull();
  });

  it("with the coach off AND no model, the coach-off state wins (the opt-in comes first)", async () => {
    serve(base({ "GET /api/coach/profile": profile(false), "GET /api/coach/connection": conn("none", null) }));
    panel();
    await userEvent.click(method("Beschrijven"));
    expect(await screen.findByRole("link", { name: "Coach aanzetten" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Taalmodel koppelen/ })).toBeNull();
  });

  it("409 COACH_DISABLED answers with the off state and keeps nothing stored", async () => {
    const fetch = await start(estimateRoute(problem(409, "COACH_DISABLED")));
    expect(await screen.findByText("Schatten doet de coach, en die staat uit.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Coach aanzetten" })).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
  });

  it("503 COACH_UNAVAILABLE after a call: its words and the link; the text stays readable and 'Schat in' is gone (a doomed tap)", async () => {
    await start(estimateRoute(problem(503, "COACH_UNAVAILABLE")));
    expect(await screen.findByText(/^Schatten doet de coach, en je hebt nog geen taalmodel gekoppeld\./)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Taalmodel koppelen/ })).toBeInTheDocument();
    expect(screen.getByLabelText("Wat heb je gegeten?")).toHaveValue("twee boterhammen met kaas en een appel");
    expect(screen.queryByRole("button", { name: "Schat in" })).toBeNull();
  });

  it("429 ESTIMATE_DAILY_LIMIT: its words and 'Snel invoeren', the text stays readable, 'Schat in' is hidden for the whole visit", async () => {
    await start(estimateRoute(problem(429, "ESTIMATE_DAILY_LIMIT")));
    expect(await screen.findByText(/^Je hebt vandaag het maximum aantal schattingen gehad\./)).toBeInTheDocument();
    expect(screen.getByLabelText("Wat heb je gegeten?")).toHaveValue("twee boterhammen met kaas en een appel");
    expect(screen.queryByRole("button", { name: "Schat in" })).toBeNull();
    // leaving the pane and coming back is the same visit: still no button
    await userEvent.click(method("Snel"));
    await userEvent.click(method("Beschrijven"));
    expect(screen.queryByRole("button", { name: "Schat in" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Snel invoeren" }));
    expect(method("Snel")).toBeChecked();
  });

  it.each([
    ["502 ESTIMATE_FAILED", problem(502, "ESTIMATE_FAILED")],
    ["no answer at all", new Error("down") as unknown as Response],
  ])("%s: its words before the button, no separate retry verb: 'Schat in' sends the (possibly rewritten) text again", async (_n, answer) => {
    let n = 0;
    const fetch = await start(estimateRoute((() => (n++ === 0 ? answer : json(estimate()))) as () => Response));
    const line = await screen.findByText(/^De coach kon dit niet schatten\./);
    expect(screen.queryByRole("button", { name: "Probeer opnieuw" })).toBeNull();
    const button = screen.getByRole("button", { name: "Schat in" });
    expect(line.compareDocumentPosition(button) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    await userEvent.click(button);
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
    const bodies = fetch.mock.calls.filter((c) => String(c[0]) === "/api/food/estimate").map((c) => JSON.parse(String((c[1] as RequestInit).body)).text);
    expect(bodies).toEqual(["twee boterhammen met kaas en een appel", "twee boterhammen met kaas en een appel"]);
  });

  it("503 MODEL_BUSY shows the busy words instead of the estimate-failed ones; 'Schat in' stays for a retry (R39.4)", async () => {
    let n = 0;
    await start(estimateRoute((() => (n++ === 0 ? problem(503, "MODEL_BUSY") : json(estimate()))) as () => Response));
    expect(await screen.findByText(/^Het taalmodel is even overbelast\./)).toBeInTheDocument();
    expect(screen.queryByText(/^De coach kon dit niet schatten\./)).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
  });

  it("a server 400 for the text shows the too-short words", async () => {
    await start(estimateRoute(problem(400, "INVALID_PARAMETER")));
    expect(await screen.findByText("Schrijf minstens 3 tekens.")).toBeInTheDocument();
  });

  it("confirm: every item is listed with amount and protein, nothing is saved yet, the dropped line shows, the commit counts the items", async () => {
    const fetch = await start(estimateRoute(json(estimate())));
    expect(await screen.findByText("Kijk elk onderdeel na en pas aan wat niet klopt. Pas na Toevoegen staat het in je dag.")).toBeInTheDocument();
    const items = screen.getAllByRole("listitem");
    expect(items).toHaveLength(3);
    expect(plain(items[0].textContent)).toContain("Volkoren boterham220 kcal2 porties · eiwit 9 gAanpassenWeglaten");
    expect(plain(items[1].textContent)).toContain("Jonge kaas145 kcal40 g · eiwit 10 g");
    expect(screen.getByText("1 onderdeel kon de coach niet goed schatten; dat is weggelaten.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "3 toevoegen" })).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
  });

  it("'Weglaten' removes an item (the count follows), 'Aanpassen' opens its fields in place, the back button restores the request text", async () => {
    await start(estimateRoute(json(estimate({ dropped: 0 }))));
    await userEvent.click(await screen.findByRole("button", { name: "Weglaten: Appel" }));
    expect(screen.getByRole("button", { name: "2 toevoegen" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Aanpassen: Jonge kaas" }));
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Jonge kaas");
    // an open item shows its fields, then only 'Weglaten'
    expect(screen.queryByRole("button", { name: "Aanpassen: Jonge kaas" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Weglaten: Jonge kaas" }));
    expect(screen.getByRole("button", { name: "1 toevoegen" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /Beschrijven$/ }));
    expect(screen.getByLabelText("Wat heb je gegeten?")).toHaveValue("twee boterhammen met kaas en een appel");
  });

  it("all items removed, or an empty answer: 'Er is niets over om toe te voegen.' with 'Opnieuw beschrijven' and 'Snel invoeren'", async () => {
    await start(estimateRoute(json(estimate({ items: [], dropped: 2 }))));
    expect(await screen.findByText(/^Er is niets over om toe te voegen\./)).toBeInTheDocument();
    expect(screen.getByText("2 onderdelen kon de coach niet goed schatten; die zijn weggelaten.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Opnieuw beschrijven" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Snel invoeren" }));
    expect(method("Snel")).toBeChecked();
  });

  it("Toevoegen sends one POST per item, in order, each ESTIMATE with its edited values, then says how many were added", async () => {
    const fetch = await start({ ...estimateRoute(json(estimate({ dropped: 0 }))), "POST /api/food/entries": json(entry({ id: 99 }), 201) });
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen: Jonge kaas" }));
    const kcal = screen.getByLabelText("Calorieën (kcal)");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "150");
    await userEvent.click(screen.getByRole("button", { name: "3 toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(3));
    expect(posts(fetch).map((p) => [p.source, p.name, p.slot, p.date])).toEqual([
      ["ESTIMATE", "Volkoren boterham", "BREAKFAST", "2026-12-01"],
      ["ESTIMATE", "Jonge kaas", "BREAKFAST", "2026-12-01"],
      ["ESTIMATE", "Appel", "BREAKFAST", "2026-12-01"],
    ]);
    expect(posts(fetch)[1]).toMatchObject({ amount: 40, unit: "g", kcal: 150, proteinG: 10, carbsG: 0, fatG: 11 });
    expect(await screen.findByRole("status")).toHaveTextContent("3 onderdelen toegevoegd bij ontbijt.");
    // back on the method pane, empty
    expect(screen.getByLabelText("Wat heb je gegeten?")).toHaveValue("");
  });

  it("a failure mid-way: saved items leave the list, the failed one stays open with its error, 'n van m toegevoegd' shows, a retry sends only what is left", async () => {
    let n = 0;
    const fetch = await start({
      ...estimateRoute(json(estimate({ dropped: 0 }))),
      "POST /api/food/entries": () => (++n === 2 ? json({ code: "INVALID_NUTRITION", field: "kcal" }, 400) : json(entry({ id: 100 + n }), 201)),
    });
    await userEvent.click(await screen.findByRole("button", { name: "3 toevoegen" }));
    expect(await screen.findByText("2 van 3 toegevoegd. Bij de rest staat wat er niet klopt.")).toBeInTheDocument();
    expect(posts(fetch).map((p) => p.name)).toEqual(["Volkoren boterham", "Jonge kaas", "Appel"]);
    const items = screen.getAllByRole("listitem");
    expect(items).toHaveLength(1);
    expect(plain(items[0].textContent)).toContain("Jonge kaas");
    expect(screen.getByText("Tussen 0 en 3.000 kcal per onderdeel.")).toBeInTheDocument();
    expect(screen.getByLabelText(/^Naam/)).toHaveValue("Jonge kaas");
    // retry: only the failed item is sent again (no double save)
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(4));
    expect(posts(fetch)[3].name).toBe("Jonge kaas");
    // S4: the count is cumulative across the retry (2 + 1), not just the last try
    expect(await screen.findByRole("status")).toHaveTextContent("3 onderdelen toegevoegd bij ontbijt.");
  });

  it("the confirm has Annuleren like the amount step: back to the description, nothing sent", async () => {
    const fetch = await start({ ...estimateRoute(json(estimate({ dropped: 0 }))), "POST /api/food/entries": json(entry(), 201) });
    await userEvent.click(await screen.findByRole("button", { name: "Annuleren" }));
    expect(screen.getByLabelText("Wat heb je gegeten?")).toHaveValue("twee boterhammen met kaas en een appel");
    expect(posts(fetch)).toEqual([]);
  });

  it("the spoken form of an item is a hidden span, not an aria-label on the paragraph", async () => {
    await start(estimateRoute(json(estimate({ dropped: 0 }))));
    const item = (await screen.findAllByRole("listitem"))[0];
    expect(item.querySelector("p[aria-label]")).toBeNull();
    expect(plain(item.querySelector(".ui-sr")?.textContent)).toBe("Volkoren boterham, 2 porties, 220 kcal, schatting");
  });

  it("S1 before any POST: an item that fails opens with its lines and nothing at all is sent", async () => {
    const fetch = await start({ ...estimateRoute(json(estimate({ dropped: 0, items: [{ name: "Cake", amount: 1, unit: "serving", kcal: 5000, proteinG: null, carbsG: null, fatG: null }] }))), "POST /api/food/entries": json(entry(), 201) });
    await userEvent.click(await screen.findByRole("button", { name: "1 toevoegen" }));
    expect(await screen.findByText("Tussen 0 en 3.000 kcal per onderdeel.")).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
  });

  it("another day: no slot is guessed for the whole estimate; the commit says to choose one first", async () => {
    const fetch = serve(base({ ...estimateRoute(json(estimate({ dropped: 0 }))), "POST /api/food/entries": json(entry(), 201) }));
    panel({ date: "2026-11-30", isToday: false });
    await describeIt();
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    await userEvent.click(await screen.findByRole("button", { name: "3 toevoegen" }));
    expect(screen.getByText("Kies bij welke maaltijd dit hoort.")).toBeInTheDocument();
    expect(posts(fetch)).toEqual([]);
    await userEvent.selectOptions(screen.getByLabelText("Maaltijd"), "LUNCH");
    await userEvent.click(screen.getByRole("button", { name: "3 toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(3));
    expect(posts(fetch)[0]).toMatchObject({ date: "2026-11-30", slot: "LUNCH" });
  });
});
