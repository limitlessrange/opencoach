// ADR 0022 F28 (B8): own products per 100 g or ml in the add flow: rows above the results, the "Eigen product toevoegen" verb, the
// form, the amount step that logs source OWN, change, delete and a 404.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { EntryEditor, sourceLine } from "@/components/food/Entries";
import type { FoodProduct } from "@/lib/api";
import { makeF } from "@/lib/foodWords";
import { dictionaries, setActiveLang } from "@/lib/i18n";
import { entry, json, onZoeken, plain, problem, product, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T19:00:00") }); // 19:00: Avondeten
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const own = (over: Partial<FoodProduct> = {}): FoodProduct => ({
  code: "own:7",
  name: "Speltbrood van de bakker",
  brand: null,
  per100: { kcal: 250, proteinG: 9, carbsG: 45, fatG: 3, alcoholG: null },
  servingG: null,
  servingLabel: null,
  unit: "g",
  portion: null,
  count: null,
  source: "OWN",
  ownProductId: 7,
  ...over,
});
const granola = own({ code: "8712345678906", name: "Granola van mijn zus", brand: "Zus", ownProductId: 8, per100: { kcal: 450, proteinG: 10, carbsG: 60, fatG: 15, alcoholG: null } });
const kombucha = own({ code: "own:9", name: "Kombucha", unit: "ml", ownProductId: 9, per100: { kcal: 12, proteinG: 0, carbsG: 2.5, fatG: 0, alcoholG: 0.4 } });
const OWN_LIST = { products: [own(), granola, kombucha] };

const onChanged = vi.fn();
const panel = () => onZoeken(render(<AddPanel date="2026-12-01" isToday planned={[]} docked={false} onChanged={onChanged} onCancel={() => undefined} />));
const bodies = (fetch: ReturnType<typeof serve>, method: string, prefix: string) =>
  fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === method && String(c[0]).startsWith(prefix)).map((c) => JSON.parse(String((c[1] as RequestInit).body)));
const calls = (fetch: ReturnType<typeof serve>, prefix: string) => fetch.calls().filter((c) => c.startsWith(prefix));
const box = () => screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" });
const submit = () => userEvent.click(screen.getByRole("button", { name: "Zoek" }));
const base = (extra: Routes = {}): Routes => ({ "GET /api/food/own-products": json(OWN_LIST), ...extra });

describe("own rows in Zoeken (F28.6a)", () => {
  it("typing filters the own list on name or brand, accent- and case-insensitively, without a request per keystroke", async () => {
    const fetch = serve(base());
    panel();
    await waitFor(() => expect(calls(fetch, "GET /api/food/own-products")).toHaveLength(1));
    await userEvent.type(box(), "G");
    expect(screen.queryByRole("heading", { name: "Eigen producten" })).toBeNull(); // one character: no rows yet
    await userEvent.type(box(), "RAN");
    const section = await screen.findByRole("region", { name: "Eigen producten" });
    expect(within(section).getAllByRole("button")).toHaveLength(1);
    expect(within(section).getByRole("button", { name: /Granola van mijn zus/ })).toBeInTheDocument();
    await userEvent.clear(box());
    await userEvent.type(box(), "zus"); // the brand
    expect(within(await screen.findByRole("region", { name: "Eigen producten" })).getByRole("button", { name: /Granola/ })).toBeInTheDocument();
    await userEvent.clear(box());
    await userEvent.type(box(), "KOMBÚCHA");
    expect(within(await screen.findByRole("region", { name: "Eigen producten" })).getByRole("button", { name: /Kombucha/ })).toBeInTheDocument();
    expect(calls(fetch, "GET /api/food/own-products")).toHaveLength(1);
    expect(calls(fetch, "GET /api/food/products?q")).toHaveLength(0); // nothing is searched before a submit
  });

  it("shows at most five rows and none for an unreadable list", async () => {
    const many = Array.from({ length: 8 }, (_, i) => own({ code: `own:${i + 20}`, name: `Brood ${i}`, ownProductId: i + 20 }));
    serve(base({ "GET /api/food/own-products": json({ products: many }) }));
    const { unmount } = panel();
    await userEvent.type(box(), "brood");
    expect(within(await screen.findByRole("region", { name: "Eigen producten" })).getAllByRole("button")).toHaveLength(5);
    unmount();
    serve({ "GET /api/food/own-products": problem(500, "INTERNAL") });
    panel();
    await userEvent.type(box(), "brood");
    expect(screen.queryByRole("region", { name: "Eigen producten" })).toBeNull();
  });

  it("the rows stay above the results after a submit, and a tap opens the amount step that posts source OWN with the product id", async () => {
    const fetch = serve(
      base({
        "GET /api/food/products?q=granola": json({ products: [product({ code: "1", name: "Granola Huismerk" })] }),
        "POST /api/food/entries": json(entry({ id: 90, source: "OWN", name: "Granola van mijn zus", slot: "DINNER" }), 201),
      }),
    );
    panel();
    await userEvent.type(box(), "granola");
    await submit();
    expect(await screen.findByText("Granola Huismerk")).toBeInTheDocument();
    const rows = screen.getByRole("region", { name: "Eigen producten" });
    expect(rows.compareDocumentPosition(screen.getByText("Granola Huismerk")) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(rows).queryByText(/Open Food Facts/)).toBeNull();
    await userEvent.click(within(rows).getByRole("button", { name: /Granola van mijn zus/ }));
    expect(screen.getByRole("heading", { name: "Granola van mijn zus" })).toBeInTheDocument();
    const step = document.querySelector(".fa-step") as HTMLElement; // the search pane stays mounted (hidden) under the step
    expect(within(step).queryByText(/Productgegevens/)).toBeNull(); // no OFF attribution for an own product
    expect(within(step).queryByText(/Open Food Facts/)).toBeNull();
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("100");
    await userEvent.clear(screen.getByLabelText("Hoeveelheid"));
    await userEvent.type(screen.getByLabelText("Hoeveelheid"), "40");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(bodies(fetch, "POST", "/api/food/entries")).toHaveLength(1));
    expect(bodies(fetch, "POST", "/api/food/entries")[0]).toMatchObject({ source: "OWN", ownProductId: 8, amount: 40, unit: "g", slot: "DINNER" });
    expect(bodies(fetch, "POST", "/api/food/entries")[0]).not.toHaveProperty("productCode");
  });

  it("a barcode lookup that answers an own product opens its amount step", async () => {
    serve(base({ "GET /api/food/products/barcode/8712345678906": json(granola) }));
    panel();
    await userEvent.type(box(), "8712345678906");
    await submit();
    expect(await screen.findByRole("heading", { name: "Granola van mijn zus" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Product aanpassen" })).toBeInTheDocument();
  });
});

describe("Eigen product toevoegen (F28.6b, c)", () => {
  it("a typed 7-digit own barcode calls the barcode lookup and never the Open Food Facts text search (F28.3)", async () => {
    const fetch = serve(base({ "GET /api/food/products/barcode/1234567": json(own({ code: "1234567", name: "Zeven", ownProductId: 11 })) }));
    panel();
    await userEvent.type(box(), "1234567");
    await submit();
    expect(await screen.findByRole("heading", { name: "Zeven" })).toBeInTheDocument();
    expect(calls(fetch, "GET /api/food/products/barcode/1234567")).toHaveLength(1);
    expect(calls(fetch, "GET /api/food/products?q=")).toEqual([]);
  });

  it("a typed barcode that is not found opens the form with that barcode and no name", async () => {
    serve(base({ "GET /api/food/products/barcode/8712345678999": problem(404, "PRODUCT_NOT_FOUND") }));
    panel();
    await userEvent.type(box(), "8712345678999");
    await submit();
    await userEvent.click(await screen.findByRole("button", { name: "Eigen product toevoegen" }));
    expect(screen.getByRole("heading", { name: "Eigen product" })).toBeInTheDocument();
    expect(screen.getByLabelText(/^Barcode/)).toHaveValue("8712345678999");
    expect(screen.getByLabelText("Naam")).toHaveValue("");
    expect(screen.getByLabelText("Alcohol (g)")).toBeInTheDocument(); // always shown in this form
    // S4: the four macro fields share one 2 x 2 grid, in the reading order Eiwit, Koolhydraten, Vet, Alcohol
    const grid = screen.getByLabelText("Alcohol (g)").closest(".fa-macros4") as HTMLElement;
    expect(within(grid).getAllByRole("textbox").map((e) => e.id)).toEqual(["fa-own-protein", "fa-own-carbs", "fa-own-fat", "fa-own-alcohol"]);
  });

  it("'niets gevonden' offers it with the search words as the name; the form is never filled from an OFF product", async () => {
    serve(base({ "GET /api/food/products?q=pindakaas": json({ products: [] }) }));
    panel();
    await userEvent.type(box(), "pindakaas");
    await submit();
    await userEvent.click(await screen.findByRole("button", { name: "Eigen product toevoegen" }));
    expect(screen.getByLabelText("Naam")).toHaveValue("pindakaas");
    expect(screen.getByLabelText(/^Barcode/)).toHaveValue("");
    expect(screen.getByLabelText("Calorieën (kcal)")).toHaveValue("");
  });

  it("under search results the verb opens the form with the words; with results of Open Food Facts nothing of them is copied", async () => {
    serve(base({ "GET /api/food/products?q=yoghurt": json({ products: [product({ name: "Griekse yoghurt 10%", brand: "Huismerk" })] }) }));
    panel();
    await userEvent.type(box(), "yoghurt");
    await submit();
    await screen.findByText("Griekse yoghurt 10%");
    await userEvent.click(screen.getByRole("button", { name: "Eigen product toevoegen" }));
    expect(screen.getByLabelText("Naam")).toHaveValue("yoghurt");
    expect(screen.getByLabelText(/^Merk/)).toHaveValue("");
    expect(screen.getByLabelText("Calorieën (kcal)")).toHaveValue("");
  });

  it("S3: 'Eigen product toevoegen' is the first verb of the not-found and the none groups, and comes after the Mealie recipes under results", async () => {
    const follows = (a: Node, b: Node) => Boolean(a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING);
    serve(base({ "GET /api/food/products/barcode/8712345678999": problem(404, "PRODUCT_NOT_FOUND") }));
    const view = panel();
    await userEvent.type(box(), "8712345678999");
    await submit();
    const notFound = (await screen.findByRole("button", { name: "Eigen product toevoegen" })).parentElement as HTMLElement;
    expect(within(notFound).getAllByRole("button")[0]).toHaveTextContent("Eigen product toevoegen");
    view.unmount();

    serve(base({ "GET /api/food/products?q=zzzz": json({ products: [] }), "GET /api/food/recipes?q=zzzz": json({ recipes: [] }) }));
    const none = panel();
    await userEvent.type(box(), "zzzz");
    await submit();
    const noneGroup = (await screen.findByRole("button", { name: "Eigen product toevoegen" })).parentElement as HTMLElement;
    expect(within(noneGroup).getAllByRole("button")[0]).toHaveTextContent("Eigen product toevoegen");
    none.unmount();

    serve(base({ "GET /api/food/products?q=pasta": json({ products: [product({ name: "Pasta droog" })] }), "GET /api/food/recipes?q=pasta": json({ recipes: [{ recipeId: "r1", name: "Pasta pesto", kcalPerServing: 600, proteinPerServingG: 20, carbsPerServingG: 70, fatPerServingG: 25 }] }) }));
    panel();
    await userEvent.type(box(), "pasta");
    await submit();
    const recipe = await screen.findByText("Pasta pesto");
    expect(follows(recipe, screen.getByRole("button", { name: "Eigen product toevoegen" }))).toBe(true);
  });

  const open = async (extra: Routes = {}) => {
    const fetch = serve(base({ "GET /api/food/products?q=brood": json({ products: [] }), ...extra }));
    panel();
    await userEvent.type(box(), "brood");
    await submit();
    await userEvent.click(await screen.findByRole("button", { name: "Eigen product toevoegen" }));
    return fetch;
  };

  it("local checks mirror F28.2: nothing is sent and each field says why", async () => {
    const fetch = await open();
    await userEvent.type(screen.getByLabelText(/^Barcode/), "12ab");
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "950");
    await userEvent.type(screen.getByLabelText("Eiwit (g)"), "120");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("Een barcode heeft 6 tot 14 cijfers.")).toBeInTheDocument();
    expect(screen.getByText("Tussen 0 en 900 kcal per 100 g of ml.")).toBeInTheDocument();
    expect(screen.getByText("Tussen 0 en 100 g per 100 g of ml.")).toBeInTheDocument();
    expect(bodies(fetch, "POST", "/api/food/own-products")).toEqual([]);
  });

  it("kcal alone is enough; save posts the body and opens the amount step with the saved line, the meal kept", async () => {
    const created = own({ code: "own:11", name: "brood", ownProductId: 11, per100: { kcal: 250, proteinG: null, carbsG: null, fatG: null, alcoholG: null } });
    const fetch = await open({ "POST /api/food/own-products": json(created, 201), "POST /api/food/entries": json(entry({ id: 91, source: "OWN" }), 201) });
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "250");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(bodies(fetch, "POST", "/api/food/own-products")).toHaveLength(1));
    expect(bodies(fetch, "POST", "/api/food/own-products")[0]).toEqual({ name: "brood", brand: null, barcode: null, unit: "g", per100: { kcal: 250, proteinG: null, carbsG: null, fatG: null, alcoholG: null } });
    expect(await screen.findByRole("heading", { name: "brood" })).toBeInTheDocument();
    expect(plain(document.querySelector(".fa-result")?.textContent ?? "")).toContain("brood staat nu bij je eigen producten.");
    expect(screen.getByLabelText("Maaltijd")).toHaveValue("DINNER");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await waitFor(() => expect(bodies(fetch, "POST", "/api/food/entries")).toHaveLength(1));
    expect(bodies(fetch, "POST", "/api/food/entries")[0]).toMatchObject({ source: "OWN", ownProductId: 11 });
  });

  it("the unit switch changes the per-100 heading", async () => {
    await open();
    expect(screen.getByRole("heading", { name: "Per 100 g" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("radio", { name: "ml" }));
    expect(screen.getByRole("heading", { name: "Per 100 ml" })).toBeInTheDocument();
  });

  it.each([
    ["kcal", "error.kcal", "Tussen 0 en 900 kcal per 100 g of ml."],
    ["protein", "x", "Tussen 0 en 100 g per 100 g of ml."],
    ["carbs", "x", "Tussen 0 en 100 g per 100 g of ml."],
    ["fat", "x", "Tussen 0 en 100 g per 100 g of ml."],
    ["alcohol", "x", "Tussen 0 en 100 g per 100 g of ml."],
    ["macros", "x", "De calorieën passen niet bij eiwit, koolhydraten en vet."],
    ["name", "x", "Hoogstens 120 tekens."],
    ["brand", "x", "Hoogstens 120 tekens."],
    ["barcode", "x", "Een barcode heeft 6 tot 14 cijfers."],
  ])("a server 400 on field %s shows its own words (%s)", async (field, _n, text) => {
    await open({ "POST /api/food/own-products": json({ code: "INVALID_NUTRITION", field }, 400) });
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "250");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText(text)).toBeInTheDocument();
  });

  it("409 BARCODE_TAKEN is a line under the barcode, 409 OWN_PRODUCT_LIMIT a line above the buttons", async () => {
    await open({ "POST /api/food/own-products": json({ code: "BARCODE_TAKEN" }, 409) });
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "250");
    await userEvent.type(screen.getByLabelText(/^Barcode/), "8712345678906");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Je hebt al een eigen product met deze barcode.")).toBeInTheDocument();
    serve(base({ "POST /api/food/own-products": json({ code: "OWN_PRODUCT_LIMIT" }, 409) }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Je hebt al 200 eigen producten. Verwijder er eerst een.");
  });
});

describe("change and remove (F28.6d)", () => {
  const openEdit = async (extra: Routes = {}) => {
    const fetch = serve(base({ "GET /api/food/products/barcode/8712345678906": json(granola), ...extra }));
    panel();
    await userEvent.type(box(), "8712345678906");
    await submit();
    await userEvent.click(await screen.findByRole("button", { name: "Product aanpassen" }));
    return fetch;
  };

  it("the form is filled in; Opslaan PUTs the changed product and opens its amount step again", async () => {
    const changed = { ...granola, per100: { ...granola.per100, kcal: 460, fatG: 15.5 } };
    const fetch = await openEdit({ "PUT /api/food/own-products/8": json(changed) });
    expect(screen.getByLabelText("Naam")).toHaveValue("Granola van mijn zus");
    expect(screen.getByLabelText(/^Merk/)).toHaveValue("Zus");
    expect(screen.getByLabelText(/^Barcode/)).toHaveValue("8712345678906");
    expect(screen.getByLabelText("Calorieën (kcal)")).toHaveValue("450");
    await userEvent.clear(screen.getByLabelText("Calorieën (kcal)"));
    await userEvent.type(screen.getByLabelText("Calorieën (kcal)"), "460");
    await userEvent.clear(screen.getByLabelText("Vet (g)"));
    await userEvent.type(screen.getByLabelText("Vet (g)"), "15,5");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(bodies(fetch, "PUT", "/api/food/own-products/8")).toHaveLength(1));
    expect(bodies(fetch, "PUT", "/api/food/own-products/8")[0]).toMatchObject({ name: "Granola van mijn zus", brand: "Zus", barcode: "8712345678906", per100: { kcal: 460, fatG: 15.5 } });
    expect(await screen.findByRole("heading", { name: "Granola van mijn zus" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Product aanpassen" })).toBeInTheDocument();
  });

  it("delete asks first (with the note that logged food stays), DELETEs and returns to Zoeken with the list read again", async () => {
    const fetch = await openEdit({ "DELETE /api/food/own-products/8": new Response(null, { status: 204 }) });
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    expect(screen.getByText("Granola van mijn zus verwijderen?", { selector: "p" })).toBeInTheDocument();
    expect(screen.getByText("Wat je er al mee hebt bijgehouden, blijft staan.")).toBeInTheDocument();
    expect(calls(fetch, "DELETE")).toEqual([]);
    const before = calls(fetch, "GET /api/food/own-products").length;
    await userEvent.click(within(screen.getByRole("group", { name: /verwijderen\?$/ })).getByRole("button", { name: "Verwijderen" }));
    await waitFor(() => expect(calls(fetch, "DELETE /api/food/own-products/8")).toHaveLength(1));
    await waitFor(() => expect(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" })).toBeVisible());
    await waitFor(() => expect(calls(fetch, "GET /api/food/own-products").length).toBeGreaterThan(before));
  });

  it("a 404 says the product is gone and reads the list again", async () => {
    const fetch = await openEdit({ "PUT /api/food/own-products/8": problem(404, "OWN_PRODUCT_NOT_FOUND") });
    const before = calls(fetch, "GET /api/food/own-products").length;
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(calls(fetch, "GET /api/food/own-products").length).toBeGreaterThan(before));
    expect(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" })).toBeVisible();
    expect(screen.getByText("Dit product staat niet meer bij je eigen producten.")).toBeInTheDocument();
  });

  it("a 404 on delete shows the same words and reads the list again", async () => {
    const fetch = await openEdit({ "DELETE /api/food/own-products/8": problem(404, "OWN_PRODUCT_NOT_FOUND") });
    const before = calls(fetch, "GET /api/food/own-products").length;
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: /verwijderen\?$/ })).getByRole("button", { name: "Verwijderen" }));
    await waitFor(() => expect(calls(fetch, "GET /api/food/own-products").length).toBeGreaterThan(before));
    expect(screen.getByRole("textbox", { name: "Zoek een product of typ een barcode" })).toBeVisible();
    expect(screen.getByText("Dit product staat niet meer bij je eigen producten.")).toBeInTheDocument();
  });
});

describe("OWN entries and recent items (F28.6e)", () => {
  it("the day row's note is 'eigen product', and its editor is the product editor without an Open Food Facts credit", async () => {
    const f = makeF(dictionaries.nl);
    const e = entry({ id: 95, source: "OWN", name: "Speltbrood van de bakker", brand: null, productCode: null, ownProductId: 7, per100: { kcal: 250, proteinG: 9, carbsG: 45, fatG: 3 } });
    expect(sourceLine(f, e)).toBe("eigen product");
    serve({ "PATCH /api/food/entries/95": json(e) });
    render(<EntryEditor entry={e} onClose={() => undefined} onSaved={() => undefined} onDeleted={() => undefined} onGone={() => undefined} />);
    expect(screen.getByLabelText("Hoeveelheid")).toHaveValue("60");
    expect(screen.queryByText(/Productgegevens/)).toBeNull();
    expect(screen.queryByRole("button", { name: "Product aanpassen" })).toBeNull(); // the entry keeps its copy (F28.4)
  });

  it("an OWN recent item's '+' posts source OWN with the product id and the last amount", async () => {
    const fetch = serve({
      "GET /api/food/own-products": json(OWN_LIST),
      "GET /api/food/recent?limit=20": json({ items: [{ name: "Kombucha", brand: null, source: "OWN", productCode: null, ownProductId: 9, recipeId: null, amount: 330, unit: "ml", kcal: 40, proteinG: 0, carbsG: 8, fatG: 0, alcoholG: 1.3, per100: kombucha.per100 }] }),
      "POST /api/food/entries": json(entry({ id: 96, source: "OWN", name: "Kombucha" }), 201),
    });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /Kombucha.*toevoegen|toevoegen.*Kombucha/ }));
    await waitFor(() => expect(bodies(fetch, "POST", "/api/food/entries")).toHaveLength(1));
    expect(bodies(fetch, "POST", "/api/food/entries")[0]).toMatchObject({ source: "OWN", ownProductId: 9, amount: 330, unit: "ml", slot: "DINNER" });
  });

  it("'Product aanpassen' from an OWN recent item keeps the product's barcode (a recent item carries none)", async () => {
    const fetch = serve({
      "GET /api/food/own-products": json(OWN_LIST),
      "GET /api/food/recent?limit=20": json({ items: [{ name: "Granola van mijn zus", brand: "Zus", source: "OWN", productCode: null, ownProductId: 8, recipeId: null, amount: 60, unit: "g", kcal: 270, proteinG: 6, carbsG: 36, fatG: 9, alcoholG: null, per100: granola.per100 }] }),
      "PUT /api/food/own-products/8": json(granola),
    });
    panel();
    await waitFor(() => expect(calls(fetch, "GET /api/food/own-products")).toHaveLength(1));
    const row = (await screen.findAllByRole("button", { name: /Granola van mijn zus/ })).find((b) => !/toevoegen/.test(b.getAttribute("aria-label") ?? b.textContent ?? ""));
    expect(row).toBeDefined();
    await userEvent.click(row as HTMLElement);
    await userEvent.click(await screen.findByRole("button", { name: "Product aanpassen" }));
    expect(screen.getByLabelText(/^Barcode/)).toHaveValue("8712345678906");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(bodies(fetch, "PUT", "/api/food/own-products/8")).toHaveLength(1));
    expect(bodies(fetch, "PUT", "/api/food/own-products/8")[0]).toMatchObject({ barcode: "8712345678906", brand: "Zus" });
  });
});
