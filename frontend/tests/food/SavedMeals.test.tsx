// ADR 0022 F36 / D97: "Mijn maaltijden" on the web: the save form on the day page, the door, the list, the log step and the change page.
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodAddView } from "@/components/food/FoodAddView";
import { FoodView } from "@/components/food/FoodView";
import { clearDraft } from "@/components/food/addDraft";
import { setActiveLang } from "@/lib/i18n";
import { day, empty, emptyDay, entry, json, onZoeken, pageWidth, plain, problem, product, savedItem, savedMeal, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  nav.push.mockClear();
  clearDraft();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

type Fetch = ReturnType<typeof serve>;
const sent = (fetch: Fetch, key: string): unknown[] =>
  fetch.mock.calls.filter((c) => `${(c[1] as RequestInit | undefined)?.method ?? "GET"} ${c[0]}` === key).map((c) => ((c[1] as RequestInit | undefined)?.body ? JSON.parse(String((c[1] as RequestInit).body)) : null));
const count = (fetch: Fetch, key: string) => sent(fetch, key).length;

const MEALS = "GET /api/food/meals";
const form = () => screen.getByRole("form", { name: "Bewaar maaltijd" });
const boxes = () => within(form()).getAllByRole("checkbox");
const preview = () => plain(document.querySelector(".fa-preview")?.textContent ?? "");
const portions = () => document.getElementById("fa-meal-portions") as HTMLInputElement;
const searchBox =() => screen.getByPlaceholderText("Zoek een product of typ een barcode");
const list = (...meals: ReturnType<typeof savedMeal>[]) => json({ meals });
const logged = () => json({ entries: [entry({ id: 71, slot: "LUNCH", name: "Havermout" }), entry({ id: 72, slot: "LUNCH", name: "Banaan" })] }, 201);
const addRoutes = (extra: Routes = {}, meals: Routes[string] = list(savedMeal())): Routes => ({ "GET /api/food": json(day()), [MEALS]: meals, ...extra });
const openList = async () => {
  await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, 1" }));
  return screen.findByRole("heading", { level: 3, name: "Mijn maaltijden" });
};

describe("the save form on the day page (D97 2)", () => {
  it("a slot with something to save offers Bewaar maaltijd, and a slot without entries does not", async () => {
    serve({ "GET /api/food": json(day()), [MEALS]: list() });
    render(<FoodView />);
    expect(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Bewaar maaltijd: lunch" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Bewaar maaltijd: avondeten/ })).toBeNull();
  });

  it("an older server (404 on the list): no verb, no door", async () => {
    serve({ "GET /api/food": json(day()) });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await waitFor(() => expect(screen.queryByRole("button", { name: /Bewaar maaltijd/ })).toBeNull());
    expect(screen.queryByRole("button", { name: /Bewaar maaltijd/ })).toBeNull();
  });

  it("while the list is still unknown the verb is not there yet", async () => {
    let release: (r: Response) => void = () => undefined;
    serve({ "GET /api/food": json(day()), [MEALS]: (() => new Promise<Response>((r) => (release = r))) as never });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.queryByRole("button", { name: /Bewaar maaltijd/ })).toBeNull();
    release(json({ meals: [] }));
    expect(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" })).toBeInTheDocument();
  });

  it("opening the form puts the focus in the name field; every entry of the slot is ticked, with a total", async () => {
    serve({ "GET /api/food": json(day()), [MEALS]: list() });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    expect(screen.getByLabelText("Naam")).toHaveFocus();
    const all = boxes();
    expect(all).toHaveLength(2);
    expect(all.every((b) => (b as HTMLInputElement).checked)).toBe(true);
    expect(plain(screen.getByText(/^Samen:/).textContent)).toMatch(/^Samen: 317 kcal · eiwit 16 g/);
  });

  it("an empty name asks for one with the focus on the field, and sends nothing", async () => {
    const fetch = serve({ "GET /api/food": json(day()), [MEALS]: list() });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(screen.getByText("Geef de maaltijd een naam.")).toBeInTheDocument();
    expect(screen.getByLabelText("Naam")).toHaveFocus();
    expect(count(fetch, "POST /api/food/meals")).toBe(0);
  });

  it("no tick left asks for 1 to 30 items with the focus on the first box, and sends nothing", async () => {
    const fetch = serve({ "GET /api/food": json(day()), [MEALS]: list() });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    for (const b of boxes()) await userEvent.click(b);
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(within(form()).getByRole("alert")).toHaveTextContent("Kies 1 tot 30 onderdelen.");
    expect(boxes()[0]).toHaveFocus();
    expect(count(fetch, "POST /api/food/meals")).toBe(0);
  });

  it("Opslaan sends the trimmed name, the ticked ids in row order and replace false; then the saved line shows and the list is read again", async () => {
    const fetch = serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": json(savedMeal({ name: "Mijn ontbijt" }), 201) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "  Mijn ontbijt ");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Mijn ontbijt staat nu in Mijn maaltijden, bij Toevoegen.")).toBeInTheDocument();
    expect(sent(fetch, "POST /api/food/meals")).toEqual([{ name: "Mijn ontbijt", entryIds: [31, 32], replace: false }]);
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
  });

  it("an entry without kcal is named as left out and is not sent", async () => {
    const fetch = serve({
      "GET /api/food": json(day({ entries: [entry(), entry({ id: 32, name: "Soep", kcal: null })] })),
      [MEALS]: list(),
      "POST /api/food/meals": json(savedMeal(), 201),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    expect(screen.getByText(/Zonder calorieën, dus niet mee te bewaren: Soep/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, "POST /api/food/meals")).toBe(1));
    expect(sent(fetch, "POST /api/food/meals")).toEqual([{ name: "Ontbijt", entryIds: [31], replace: false }]);
  });

  it("a taken name asks to replace with the focus on the question; Vervangen is the only thing that sends replace true", async () => {
    let n = 0;
    const fetch = serve({
      "GET /api/food": json(day()),
      [MEALS]: list(),
      "POST /api/food/meals": () => (n++ === 0 ? problem(409, "SAVED_MEAL_NAME_TAKEN") : json(savedMeal({ name: "Ontbijt" }), 200)),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const ask = await screen.findByRole("group", { name: /al een maaltijd met deze naam/ });
    expect(ask).toHaveFocus();
    expect(sent(fetch, "POST /api/food/meals")).toEqual([{ name: "Ontbijt", entryIds: [31, 32], replace: false }]);
    await userEvent.click(within(ask).getByRole("button", { name: "Vervangen" }));
    await waitFor(() => expect(count(fetch, "POST /api/food/meals")).toBe(2));
    expect((sent(fetch, "POST /api/food/meals")[1] as { replace: boolean }).replace).toBe(true);
  });

  it("typing in the name takes the replace question away", async () => {
    serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": problem(409, "SAVED_MEAL_NAME_TAKEN") });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByRole("group", { name: /al een maaltijd met deze naam/ });
    await userEvent.type(screen.getByLabelText("Naam"), "2");
    expect(screen.queryByRole("group", { name: /al een maaltijd met deze naam/ })).toBeNull();
  });

  it("a stale save keeps the name and the ticks, re-reads the day and drops the entry that is gone", async () => {
    let reads = 0;
    const fetch = serve({
      "GET /api/food": () => json(reads++ === 0 ? day() : day({ entries: [entry({ id: 32, name: "Halfvolle melk", brand: null, kcal: 92 }), entry({ id: 33, slot: "LUNCH", name: "Boterham" })] })),
      [MEALS]: list(),
      "POST /api/food/meals": problem(409, "MEAL_STALE"),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(boxes()[1]);
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Je dag is intussen veranderd; er is niets bewaard.");
    expect(alert).toHaveFocus();
    await waitFor(() => expect(boxes()).toHaveLength(1));
    expect(boxes()[0]).not.toBeChecked();
    expect(screen.getByLabelText("Naam")).toHaveValue("Ontbijt");
    expect(count(fetch, "GET /api/food")).toBeGreaterThanOrEqual(2);
  });

  it("a stale save with nothing left closes the form and says so at the slot", async () => {
    let reads = 0;
    serve({
      "GET /api/food": () => json(reads++ === 0 ? day() : day({ entries: [entry({ id: 33, slot: "LUNCH", name: "Boterham" })] })),
      [MEALS]: list(),
      "POST /api/food/meals": problem(409, "MEAL_STALE"),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(screen.queryByLabelText("Naam")).toBeNull());
    expect(screen.getByText(/Je dag is intussen veranderd/)).toBeInTheDocument();
  });

  it("Annuleren closes the form and returns the focus to the verb", async () => {
    serve({ "GET /api/food": json(day()), [MEALS]: list() });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(screen.getByRole("button", { name: "Bewaar maaltijd: ontbijt" })).toHaveFocus();
  });

  it("one form is open at a time: opening another slot's closes the first", async () => {
    serve({ "GET /api/food": json(day()), [MEALS]: list() });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.click(screen.getByRole("button", { name: "Bewaar maaltijd: lunch" }));
    expect(screen.getAllByLabelText("Naam")).toHaveLength(1);
    expect(screen.getByRole("button", { name: "Bewaar maaltijd: ontbijt" })).toBeInTheDocument();
  });

  it("a second tap on Opslaan while the first is on its way sends one POST", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": (() => new Promise<Response>((r) => (release = r))) as never });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(count(fetch, "POST /api/food/meals")).toBe(1);
    release(json(savedMeal(), 201));
    await screen.findByText(/staat nu in Mijn maaltijden/);
  });

  it("Annuleren does nothing while the save is on its way: the form stays and one POST is sent", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": (() => new Promise<Response>((r) => (release = r))) as never });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(screen.getByLabelText("Naam")).toBeInTheDocument();
    expect(count(fetch, "POST /api/food/meals")).toBe(1);
    release(json(savedMeal(), 201));
    await screen.findByText(/staat nu in Mijn maaltijden/);
  });

  it("an answer that arrives after the page was left changes nothing on screen, and the list is read again", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": (() => new Promise<Response>((r) => (release = r))) as never });
    const { unmount } = render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    unmount();
    release(json(savedMeal(), 201));
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
    expect(screen.queryByText(/staat nu in Mijn maaltijden/)).toBeNull();
  });

  it("a save on the day page puts the door in the docked panel that was used before (the freeze ends)", async () => {
    pageWidth(1200);
    let reads = 0;
    serve({
      "GET /api/food": json(day()),
      [MEALS]: (() => json({ meals: reads++ === 0 ? [] : [savedMeal()] })) as never,
      "POST /api/food/meals": json(savedMeal({ name: "Ontbijt" }), 201),
    });
    render(<FoodView />);
    await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" });
    onZoeken({}); // the first interaction in the panel freezes the door: there was none
    await userEvent.click(screen.getByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("button", { name: "Mijn maaltijden, 1" })).toBeInTheDocument();
  });

  it("a door that shows always shows the live count, also after the first interaction", async () => {
    pageWidth(1200);
    let reads = 0;
    serve({
      "GET /api/food": json(day()),
      [MEALS]: (() => json({ meals: reads++ === 0 ? [savedMeal()] : [savedMeal(), savedMeal({ id: 4, name: "Soep" })] })) as never,
      "POST /api/food/meals": json(savedMeal({ id: 4, name: "Soep" }), 201),
    });
    render(<FoodView />);
    await screen.findByRole("button", { name: "Mijn maaltijden, 1" });
    onZoeken({});
    await userEvent.click(screen.getByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Soep");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("button", { name: "Mijn maaltijden, 2" })).toBeInTheDocument();
  });

  it("the limit of 100 meals says so with the focus on the line; any other failure says Niet opgeslagen", async () => {
    serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": problem(409, "SAVED_MEAL_LIMIT") });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Je hebt al 100 maaltijden bewaard.");
    expect(alert).toHaveFocus();
    cleanup();
    serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": problem(500, "X") });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
  });
});

describe("the door and the list in the add flow (D97 3)", () => {
  it("the root shows the door with the number of meals; with none there is no door", async () => {
    serve(addRoutes());
    render(<FoodAddView />);
    expect(await screen.findByRole("button", { name: "Mijn maaltijden, 1" })).toBeInTheDocument();
    cleanup();
    serve(addRoutes({}, list()));
    render(<FoodAddView />);
    await screen.findByRole("radio", { name: "Zoeken" });
    expect(screen.queryByRole("button", { name: /^Mijn maaltijden/ })).toBeNull();
  });

  it("an older server (404): no door and no group in Zoeken", async () => {
    serve({ "GET /api/food": json(day()) });
    render(<FoodAddView />);
    await screen.findByRole("radio", { name: "Zoeken" });
    onZoeken({});
    await userEvent.type(searchBox(), "haver");
    expect(screen.queryByRole("button", { name: /^Mijn maaltijden/ })).toBeNull();
    expect(screen.queryByRole("heading", { name: "Mijn maaltijden" })).toBeNull();
  });

  it("when the list fails the door says niet geladen, and Probeer opnieuw reads it again and works", async () => {
    let n = 0;
    const fetch = serve(addRoutes({}, (() => (n++ === 0 ? problem(500, "X") : json({ meals: [savedMeal()] }))) as never));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, niet geladen" }));
    expect(screen.getByText("Je maaltijden konden niet geladen worden.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    expect(await screen.findByText("Havermout met banaan")).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 3, name: "Mijn maaltijden" })).toHaveFocus();
    expect(count(fetch, MEALS)).toBe(2);
  });

  it("a late answer adds the door while nothing was touched", async () => {
    let release: (r: Response) => void = () => undefined;
    serve(addRoutes({}, (() => new Promise<Response>((r) => (release = r))) as never));
    render(<FoodAddView />);
    await screen.findByRole("radio", { name: "Snel" });
    release(json({ meals: [savedMeal()] }));
    expect(await screen.findByRole("button", { name: "Mijn maaltijden, 1" })).toBeInTheDocument();
  });

  it("the door never jumps in after the first interaction", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve(addRoutes({}, (() => new Promise<Response>((r) => (release = r))) as never));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("radio", { name: "Snel" }));
    release(json({ meals: [savedMeal()] }));
    await waitFor(() => expect(count(fetch, MEALS)).toBe(1));
    await new Promise((r) => setTimeout(r, 30)); // the answer has landed in the store
    expect(screen.queryByRole("button", { name: /^Mijn maaltijden/ })).toBeNull();
  });

  it("the page reads the list once", async () => {
    const fetch = serve(addRoutes());
    render(<FoodAddView />);
    await screen.findByRole("button", { name: "Mijn maaltijden, 1" });
    expect(count(fetch, MEALS)).toBe(1);
  });

  it("opening the list puts the focus on its title; the back link returns to the root with the focus on the door", async () => {
    serve(addRoutes());
    render(<FoodAddView />);
    const h = await openList();
    expect(h).toHaveFocus();
    expect(screen.getByRole("button", { name: /Havermout met banaan, 412\skcal/ })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /Toevoegen$/ }));
    expect(await screen.findByRole("button", { name: "Mijn maaltijden, 1" })).toHaveFocus();
  });

  it("the filter shows only above 8 meals, ignores accents and case, and a miss says Niets gevonden without a request", async () => {
    const many = Array.from({ length: 9 }, (_, i) => savedMeal({ id: i + 1, name: i === 0 ? "Crème brûlée" : `Soep ${i}`, items: [savedItem({ id: 100 + i, name: i === 0 ? "Crème brûlée" : `Soep ${i}` })] }));
    const fetch = serve(addRoutes({}, list(...many)));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, 9" }));
    const filter = await screen.findByRole("searchbox", { name: "Zoek in je maaltijden" });
    await userEvent.type(filter, "CREME");
    expect(screen.getAllByRole("listitem")).toHaveLength(1);
    await userEvent.clear(filter);
    await userEvent.type(filter, "xyz");
    expect(screen.getByText("Niets gevonden voor ‘xyz’.")).toBeInTheDocument();
    expect(count(fetch, MEALS)).toBe(1);
  });

  it("no filter with 8 meals or fewer", async () => {
    serve(addRoutes());
    render(<FoodAddView />);
    await openList();
    expect(screen.queryByRole("searchbox")).toBeNull();
  });

  it("one tap on + logs 1 portion with one POST, returns to the root with the added line and focus on it, and reads the list again", async () => {
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": logged() }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    const status = await screen.findByRole("status");
    expect(status).toHaveTextContent("Havermout met banaan toegevoegd bij lunch.");
    expect(sent(fetch, "POST /api/food/days/2026-12-01/meals")).toEqual([{ mealId: 3, slot: "LUNCH", portions: 1 }]);
    expect(screen.getByRole("button", { name: "Mijn maaltijden, 1" })).toBeInTheDocument();
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
  });

  it("undo deletes every id the log returned", async () => {
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": logged(), "DELETE /api/food/entries/71": empty(204), "DELETE /api/food/entries/72": empty(204) }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    await userEvent.click(await screen.findByRole("button", { name: /Ongedaan maken/ }));
    await waitFor(() => expect(count(fetch, "DELETE /api/food/entries/71") + count(fetch, "DELETE /api/food/entries/72")).toBe(2));
  });

  it("+ on another day without a meal picked asks for the meal and sends nothing, the focus on the picker", async () => {
    nav.params = new URLSearchParams("date=2026-11-30");
    const fetch = serve({ "GET /api/food?date=2026-11-30": json(emptyDay({ date: "2026-11-30" })), [MEALS]: list(savedMeal()) });
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    expect(screen.getByText("Kies bij welke maaltijd dit hoort.")).toBeInTheDocument();
    expect(document.getElementById("fa-meals-slot")).toHaveFocus();
    expect(count(fetch, "POST /api/food/days/2026-11-30/meals")).toBe(0);
  });

  it("a + that fails says Niet opgeslagen with Opnieuw; a second tap while busy sends nothing more", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": (() => new Promise<Response>((r) => (release = r))) as never }));
    render(<FoodAddView />);
    await openList();
    const plus = screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / });
    await userEvent.click(plus);
    await userEvent.click(plus);
    expect(count(fetch, "POST /api/food/days/2026-12-01/meals")).toBe(1);
    release(problem(500, "X"));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(screen.getByRole("button", { name: "Opnieuw" })).toBeInTheDocument();
  });

  it("Opnieuw under a + moves the focus to that row's + (the verb goes away under her focus)", async () => {
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": problem(500, "X") }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    await userEvent.click(await screen.findByRole("button", { name: "Opnieuw" }));
    expect(document.getElementById("fa-mealplus-3")).toHaveFocus();
  });

  it("an answer to a + that arrives after the list was left re-reads the list", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": (() => new Promise<Response>((r) => (release = r))) as never }));
    const { unmount } = render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    unmount();
    release(logged());
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
  });

  it("a meal that is gone with none left says so at the root as a failure: an alert, no check mark", async () => {
    let reads = 0;
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": problem(404, "SAVED_MEAL_NOT_FOUND") }, (() => json({ meals: reads++ === 0 ? [savedMeal()] : [] })) as never));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    const line = await screen.findByRole("alert");
    expect(line).toHaveTextContent("Deze maaltijd staat niet meer in Mijn maaltijden.");
    expect(line.textContent).not.toContain("✓");
    expect(screen.queryByRole("status")).toBeNull();
  });

  it("a meal that is gone (404) re-reads the list and shows the line at its top; with none left it ends at the root", async () => {
    let reads = 0;
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": problem(404, "SAVED_MEAL_NOT_FOUND") }, (() => json({ meals: reads++ === 0 ? [savedMeal(), savedMeal({ id: 4, name: "Soep" })] : [savedMeal({ id: 4, name: "Soep" })] })) as never));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, 2" }));
    await userEvent.click(await screen.findByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Deze maaltijd staat niet meer in Mijn maaltijden.");
    expect(alert).toHaveFocus();
    expect(screen.queryByText("Havermout met banaan")).toBeNull();
  });
});

describe("Zoeken: the Mijn maaltijden group (D97 3)", () => {
  it("shows matching meals above Eigen producten from 2 characters, a row opens the log step and back returns to Zoeken with the text", async () => {
    serve(addRoutes({ "GET /api/food/products/own": json({ products: [] }) }));
    render(<FoodAddView />);
    await screen.findByRole("radio", { name: "Zoeken" });
    onZoeken({});
    const box = searchBox();
    await userEvent.type(box, "h");
    expect(screen.queryByRole("heading", { name: "Mijn maaltijden" })).toBeNull();
    await userEvent.type(box, "a");
    expect(await screen.findByRole("heading", { level: 3, name: "Mijn maaltijden" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan/ }));
    expect(await screen.findByRole("heading", { level: 3, name: "Havermout met banaan" })).toHaveFocus();
    await userEvent.click(screen.getByRole("button", { name: /Zoeken$/ }));
    expect(searchBox()).toHaveValue("ha");
    expect(document.getElementById("fa-zmeal-3")).toHaveFocus();
  });
});

describe("Zoeken: the results block sits under the own-products spacing", () => {
  it("meal rows alone give the results block the after-own spacing class", async () => {
    serve(addRoutes({ "GET /api/food/products/own": json({ products: [] }), "GET /api/food/products?q=hav": json({ products: [product()] }), "GET /api/food/recipes?q=hav": json({ recipes: [] }) }));
    render(<FoodAddView />);
    await screen.findByRole("radio", { name: "Zoeken" });
    onZoeken({});
    await userEvent.type(searchBox(), "hav{Enter}");
    await screen.findByRole("heading", { level: 3, name: "Mijn maaltijden" });
    await waitFor(() => expect(document.querySelector(".fa-results")).not.toBeNull());
    expect(document.querySelector(".fa-results")).toHaveClass("fa-afterown");
  });
});

describe("the log step (D97 4)", () => {
  const open = async (extra: Routes = {}) => {
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": logged(), ...extra }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, 412\skcal/ }));
    await screen.findByRole("heading", { level: 3, name: "Havermout met banaan" });
    return fetch;
  };

  it("opens on 1 portion with the focus on the title; the items sit below the Toevoegen button", async () => {
    await open();
    expect(screen.getByRole("heading", { level: 3, name: "Havermout met banaan" })).toHaveFocus();
    expect(portions()).toHaveValue("1");
    const items = within(screen.getByRole("list", { name: "Onderdelen" })).getAllByRole("listitem");
    expect(items).toHaveLength(3);
  });

  it("the half steps: + goes 1 to 1,5, the item amounts and the preview follow; - at 0,5 and + at 20 do nothing", async () => {
    await open();
    const field = portions();
    await userEvent.click(screen.getByRole("button", { name: "Porties: Meer" }));
    expect(field).toHaveValue("1,5");
    expect(preview()).toMatch(/^618 kcal/);
    await userEvent.clear(field);
    await userEvent.type(field, "0,5");
    await userEvent.click(screen.getByRole("button", { name: "Porties: Minder" }));
    expect(field).toHaveValue("0,5");
    await userEvent.clear(field);
    await userEvent.type(field, "20");
    await userEvent.click(screen.getByRole("button", { name: "Porties: Meer" }));
    expect(field).toHaveValue("20");
  });

  it("a bad text keeps the preview at the last good value; Toevoegen then explains with the focus on the field and sends nothing", async () => {
    const fetch = await open();
    const field = portions();
    await userEvent.clear(field);
    await userEvent.type(field, "2");
    await userEvent.type(field, "x");
    expect(preview()).toMatch(/^824 kcal/);
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Meer dan 0 en hoogstens 20 porties.")).toBeInTheDocument();
    expect(field).toHaveFocus();
    expect(count(fetch, "POST /api/food/days/2026-12-01/meals")).toBe(0);
  });

  it("Toevoegen sends the portions and the slot once, and the flow ends at the root with the added line", async () => {
    const fetch = await open();
    await userEvent.clear(portions());
    await userEvent.type(portions(), "1,5");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(await screen.findByRole("status")).toHaveTextContent("toegevoegd bij lunch.");
    expect(sent(fetch, "POST /api/food/days/2026-12-01/meals")).toEqual([{ mealId: 3, slot: "LUNCH", portions: 1.5 }]);
  });

  it("an item that would become too large says so on the portions field, with the focus there", async () => {
    await open({ "POST /api/food/days/2026-12-01/meals": problem(400, "INVALID_NUTRITION") });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(await screen.findByText("Met zoveel porties wordt een onderdeel te groot. Kies er minder.")).toBeInTheDocument();
    expect(portions()).toHaveFocus();
  });

  it("another day without a meal chosen: Toevoegen asks for the meal with the focus on the picker", async () => {
    nav.params = new URLSearchParams("date=2026-11-30");
    const fetch = serve({ "GET /api/food?date=2026-11-30": json(emptyDay({ date: "2026-11-30" })), [MEALS]: list(savedMeal()) });
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, 412\skcal/ }));
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    expect(screen.getByText("Kies bij welke maaltijd dit hoort.")).toBeInTheDocument();
    expect(document.getElementById("fa-meal-slot")).toHaveFocus();
    expect(count(fetch, "POST /api/food/days/2026-11-30/meals")).toBe(0);
  });

  it("an answer that arrives after the step was left drops its screen effect and only re-reads the day", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": (() => new Promise<Response>((r) => (release = r))) as never }));
    const { unmount } = render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, 412\skcal/ }));
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const before = count(fetch, "GET /api/food");
    unmount();
    release(logged());
    await waitFor(() => expect(count(fetch, "GET /api/food")).toBeGreaterThan(before));
    expect(screen.queryByText(/toegevoegd bij/)).toBeNull();
  });

  it("Opnieuw in the log step moves the focus to Toevoegen", async () => {
    await open({ "POST /api/food/days/2026-12-01/meals": problem(500, "X") });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await userEvent.click(await screen.findByRole("button", { name: "Opnieuw" }));
    expect(document.getElementById("fa-meal-add")).toHaveFocus();
  });

  it("Annuleren does nothing while the add is on its way", async () => {
    let release: (r: Response) => void = () => undefined;
    await open({ "POST /api/food/days/2026-12-01/meals": (() => new Promise<Response>((r) => (release = r))) as never });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(screen.getByRole("heading", { level: 3, name: "Havermout met banaan" })).toBeInTheDocument();
    release(logged());
    expect(await screen.findByRole("status")).toHaveTextContent("toegevoegd bij lunch.");
  });

  it("an add that is answered after the step was left re-reads the list", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": (() => new Promise<Response>((r) => (release = r))) as never }));
    const { unmount } = render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, 412\skcal/ }));
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    const before = count(fetch, MEALS);
    unmount();
    release(logged());
    await waitFor(() => expect(count(fetch, MEALS)).toBeGreaterThan(before));
  });

  it("the portions typed are not kept when the same meal is opened again after going back", async () => {
    await open();
    await userEvent.clear(portions());
    await userEvent.type(portions(), "1,5");
    await userEvent.click(screen.getByRole("button", { name: /Mijn maaltijden$/ }));
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, 412\skcal/ }));
    await screen.findByRole("heading", { level: 3, name: "Havermout met banaan" });
    expect(portions()).toHaveValue("1");
  });

  it("each item is read as one sentence; the visible pieces are hidden from the reader", async () => {
    await open();
    const items = within(screen.getByRole("list", { name: "Onderdelen" })).getAllByRole("listitem");
    for (const li of items) {
      expect(li.querySelectorAll(".ui-sr")).toHaveLength(1);
      expect(li.querySelectorAll("[aria-hidden='true']").length).toBeGreaterThanOrEqual(2);
    }
    expect(items[0].querySelector(".ui-sr")?.textContent).toMatch(/^Havermout, /);
  });

  it("a portions error is tied to the field", async () => {
    await open();
    await userEvent.clear(portions());
    await userEvent.type(portions(), "x");
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    expect(portions()).toHaveAttribute("aria-invalid", "true");
    expect(portions().getAttribute("aria-describedby")).toBe("fa-meal-portions-err");
    expect(document.getElementById("fa-meal-portions-err")).toBeInTheDocument();
  });

  it("back returns to the list with the focus on the row that was opened", async () => {
    await open();
    await userEvent.click(screen.getByRole("button", { name: /Mijn maaltijden$/ }));
    expect(document.getElementById("fa-mealrow-3")).toHaveFocus();
  });
});

describe("the change page (D97 5)", () => {
  const change = async (extra: Routes = {}, meal = savedMeal()) => {
    const fetch = serve(addRoutes({ "PUT /api/food/meals/3": json(meal), ...extra }, list(meal)));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: new RegExp(`^${meal.name}, `) }));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await screen.findByRole("heading", { level: 3, name: "Maaltijd aanpassen" });
    return fetch;
  };

  it("an untouched item is sent without a size; a changed amount carries one; a QUICK item never does", async () => {
    const fetch = await change();
    const grams = screen.getByRole("textbox", { name: /^Havermout, Hoeveelheid/ });
    await userEvent.clear(grams);
    await userEvent.type(grams, "80");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, "PUT /api/food/meals/3")).toBe(1));
    expect(sent(fetch, "PUT /api/food/meals/3")).toEqual([{ name: "Havermout met banaan", items: [{ id: 9, amount: 80 }, { id: 10 }, { id: 11 }] }]);
  });

  it("saving with nothing touched sends only the ids", async () => {
    const fetch = await change();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, "PUT /api/food/meals/3")).toBe(1));
    expect(sent(fetch, "PUT /api/food/meals/3")).toEqual([{ name: "Havermout met banaan", items: [{ id: 9 }, { id: 10 }, { id: 11 }] }]);
  });

  it("a saved change lands on the log step with the changed line focused and the typed portions kept", async () => {
    serve(addRoutes({ "PUT /api/food/meals/3": json(savedMeal()) }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, 412\skcal/ }));
    await userEvent.clear(portions());
    await userEvent.type(portions(), "1,5");
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const line = await screen.findByText("Havermout met banaan is aangepast.");
    expect(line).toHaveFocus();
    expect(portions()).toHaveValue("1,5");
  });

  it("removing down to one item hides every weghalen, and the focus moves to the next item's field", async () => {
    await change();
    await userEvent.click(screen.getByRole("button", { name: "Havermout weghalen" }));
    expect(screen.getByRole("button", { name: "Banaan weghalen" })).toBeInTheDocument();
    expect(document.getElementById("fa-medit-10")).toHaveFocus();
    await userEvent.click(screen.getByRole("button", { name: "Koffie met melk weghalen" }));
    expect(screen.queryByRole("button", { name: /weghalen$/ })).toBeNull();
  });

  it("removing down to a last QUICK item keeps the focus on the Onderdelen heading", async () => {
    await change({}, savedMeal({ items: [savedItem(), savedItem({ id: 11, name: "Koffie met melk", brand: null, source: "QUICK", amount: 1, unit: "serving" })] }));
    await userEvent.click(screen.getByRole("button", { name: "Havermout weghalen" }));
    expect(document.getElementById("fa-medit-items-h")).toHaveFocus();
  });

  it("Annuleren in the delete well returns the focus to the Verwijderen verb", async () => {
    await change();
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Annuleren" }));
    expect(screen.queryByRole("group", { name: "Havermout met banaan verwijderen?" })).toBeNull();
    expect(document.getElementById("fa-medit-delete")).toHaveFocus();
  });

  it("a delete that fails keeps the well open with the failure said", async () => {
    await change({ "DELETE /api/food/meals/3": problem(500, "X") });
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).toBeInTheDocument();
  });

  it("‹ does nothing while the PUT is on its way", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = await change({ "PUT /api/food/meals/3": (() => new Promise<Response>((r) => (release = r))) as never });
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await userEvent.click(document.querySelector(".fa-back") as HTMLElement);
    expect(screen.getByRole("heading", { level: 3, name: "Maaltijd aanpassen" })).toBeInTheDocument();
    expect(count(fetch, "PUT /api/food/meals/3")).toBe(1);
    release(json(savedMeal()));
    await screen.findByText("Havermout met banaan is aangepast.");
  });

  it("a number error goes when the number is edited, and is tied to the field while it shows", async () => {
    await change();
    const grams = screen.getByRole("textbox", { name: /^Havermout, Hoeveelheid/ });
    await userEvent.clear(grams);
    await userEvent.type(grams, "x");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(document.getElementById("fa-medit-9-err")).toBeInTheDocument();
    expect(grams).toHaveAttribute("aria-describedby", "fa-medit-9-err");
    await userEvent.type(grams, "1");
    expect(document.getElementById("fa-medit-9-err")).toBeNull();
  });

  it("a PUT answered after the page was left re-reads the list", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve(addRoutes({ "PUT /api/food/meals/3": (() => new Promise<Response>((r) => (release = r))) as never }));
    const { unmount } = render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, / }));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    unmount();
    release(json(savedMeal()));
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
  });

  it("a DELETE answered after the page was left re-reads the list", async () => {
    let release: (r: Response) => void = () => undefined;
    const fetch = serve(addRoutes({ "DELETE /api/food/meals/3": (() => new Promise<Response>((r) => (release = r))) as never }));
    const { unmount } = render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, / }));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    unmount();
    release(empty(204));
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
  });

  it("Annuleren drops the changes: the log step shows the meal as it was", async () => {
    const fetch = await change();
    await userEvent.click(screen.getByRole("button", { name: "Havermout weghalen" }));
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    expect(await screen.findByRole("heading", { level: 3, name: "Havermout met banaan" })).toBeInTheDocument();
    expect(count(fetch, "PUT /api/food/meals/3")).toBe(0);
    expect(within(screen.getByRole("list", { name: "Onderdelen" })).getAllByRole("listitem")).toHaveLength(3);
  });

  it("a name that is taken shows under the name with the focus there, and never offers to replace", async () => {
    await change({ "PUT /api/food/meals/3": problem(409, "SAVED_MEAL_NAME_TAKEN") });
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByText("Je hebt al een maaltijd met deze naam.")).toBeInTheDocument();
    expect(screen.getByLabelText("Naam")).toHaveFocus();
    expect(screen.queryByRole("button", { name: "Vervangen" })).toBeNull();
  });

  it("a meal that is gone on Opslaan (404) returns to the list with the line", async () => {
    await change({ "PUT /api/food/meals/3": problem(404, "SAVED_MEAL_NOT_FOUND") });
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Deze maaltijd staat niet meer in Mijn maaltijden.");
  });

  it("deleting asks first; the confirm sends DELETE and returns to the list with the deleted line focused", async () => {
    let reads = 0;
    const fetch = serve(addRoutes({ "DELETE /api/food/meals/3": empty(204) }, (() => json({ meals: reads++ === 0 ? [savedMeal(), savedMeal({ id: 4, name: "Soep" })] : [savedMeal({ id: 4, name: "Soep" })] })) as never));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, 2" }));
    await userEvent.click(await screen.findByRole("button", { name: /^Havermout met banaan, / }));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    const well = screen.getByRole("group", { name: "Havermout met banaan verwijderen?" });
    expect(well).toHaveFocus();
    expect(count(fetch, "DELETE /api/food/meals/3")).toBe(0);
    await userEvent.click(within(well).getByRole("button", { name: "Verwijderen" }));
    const line = await screen.findByText("Havermout met banaan verwijderd.");
    expect(line).toHaveFocus();
    expect(count(fetch, "DELETE /api/food/meals/3")).toBe(1);
  });

  it("deleting the last meal ends at the root, and a 404 on the delete counts as deleted", async () => {
    let reads = 0;
    serve(addRoutes({ "DELETE /api/food/meals/3": problem(404, "SAVED_MEAL_NOT_FOUND") }, (() => json({ meals: reads++ === 0 ? [savedMeal()] : [] })) as never));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan, / }));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    await screen.findByRole("radio", { name: "Zoeken" });
    await waitFor(() => expect(screen.queryByRole("button", { name: /^Mijn maaltijden/ })).toBeNull());
  });
});
