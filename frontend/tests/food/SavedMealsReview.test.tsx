// ADR 0022 F36 / D97, fix round 3 (rulings after the reviews): the list and pages follow the store (M1), an untouched size is kept (M2, S4),
// the replace question belongs to the form it was asked for (M3), busy steps hold their ground (S1), late answers (S2, S3, S5-S8).
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodAddView } from "@/components/food/FoodAddView";
import { FoodView } from "@/components/food/FoodView";
import { clearDraft } from "@/components/food/addDraft";
import { resetPortionsCache } from "@/components/food/usePortions";
import { setActiveLang } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { day, empty, entry, json, onZoeken, pageWidth, plain, problem, rx, savedItem, savedMeal, serve, type Routes } from "./fixtures";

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
  resetPortionsCache();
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
const pending = () => {
  let release: (r: Response) => void = () => undefined;
  const promise = new Promise<Response>((r) => (release = r)) as never;
  return { promise, release: (r: Response) => release(r) };
};

const MEALS = "GET /api/food/meals";
const form = () => screen.getByRole("form", { name: "Bewaar maaltijd" });
const boxes = () => within(form()).getAllByRole("checkbox");
const preview = () => plain(document.querySelector(".fa-preview")?.textContent ?? "");
const list = (...meals: ReturnType<typeof savedMeal>[]) => json({ meals });
const logged = () => json({ entries: [entry({ id: 71, slot: "LUNCH", name: "Havermout" })] }, 201);
const addRoutes = (extra: Routes = {}, meals: Routes[string] = list(savedMeal())): Routes => ({ "GET /api/food": json(day()), [MEALS]: meals, ...extra });
const openList = async (door = "Mijn maaltijden, 1") => {
  await userEvent.click(await screen.findByRole("button", { name: door }));
  return screen.findByRole("heading", { level: 3, name: "Mijn maaltijden" });
};
const refreshStore = () => act(async () => announceRefresh(["food"]));
const stale = () => screen.findByRole("alert");
const STALE = "Deze maaltijd is intussen veranderd; er is niets opgeslagen. Kijk de onderdelen na.";
const row = (name: string, rest = "") => screen.getByRole("button", { name: new RegExp(`^${name}, ${rest}`) });
const back = () => document.querySelector(".fa-back") as HTMLElement;

/** Reads of the meal list in turn: the nth answer is `answers[n]` (the last one repeats). */
const reads = (...answers: Array<ReturnType<typeof list> | Response | "never">) => {
  let n = 0;
  return (() => {
    const a = answers[Math.min(n++, answers.length - 1)];
    return a === "never" ? new Promise<Response>(() => undefined) : a;
  }) as never;
};

const soep = (over = {}) => savedMeal({ id: 4, name: "Soep", kcal: 150, items: [savedItem({ id: 40, name: "Soep", brand: null, kcal: 150 })], ...over });

describe("M1: what is on screen follows the store", () => {
  it("the log step shows the meal as the store has it now, after a re-read replaced it", async () => {
    const replaced = savedMeal({ kcal: 300, items: [savedItem({ id: 20, name: "Rijst", brand: null, kcal: 300, amount: 100 })] });
    serve(addRoutes({}, reads(list(savedMeal()), list(replaced))));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(row("Havermout met banaan", "412\\skcal"));
    await screen.findByRole("heading", { level: 3, name: "Havermout met banaan" });
    expect(preview()).toMatch(/^412 kcal/);
    await refreshStore();
    await waitFor(() => expect(preview()).toMatch(/^300 kcal/));
    const items = within(screen.getByRole("list", { name: "Onderdelen" })).getAllByRole("listitem");
    expect(items).toHaveLength(1);
    expect(items[0].textContent).toContain("Rijst");
  });

  it("the list keeps its order when it is read again; rows update by id, a vanished meal goes, a new one comes last", async () => {
    const a = savedMeal({ id: 1, name: "Soep", kcal: 150, items: [savedItem({ id: 41, name: "Soep" })] });
    const b = savedMeal({ id: 2, name: "Brood", kcal: 200, items: [savedItem({ id: 42, name: "Brood" })] });
    const c = savedMeal({ id: 5, name: "Taart", kcal: 500, items: [savedItem({ id: 43, name: "Taart" })] });
    const n = savedMeal({ id: 6, name: "Nieuw", kcal: 90, items: [savedItem({ id: 44, name: "Nieuw" })] });
    serve(addRoutes({}, reads(list(a, b, c), list(n, { ...b, kcal: 222 }, { ...a, kcal: 111 }))));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 3");
    const names = () => Array.from(document.querySelectorAll(".fa-meals .fa-rowname")).map((e) => e.textContent);
    expect(names()).toEqual(["Soep", "Brood", "Taart"]);
    await refreshStore();
    await waitFor(() => expect(names()).toEqual(["Soep", "Brood", "Nieuw"]));
    expect(screen.getByRole("button", { name: /^Soep, 111\skcal/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Brood, 222\skcal/ })).toBeInTheDocument();
  });

  const change = async (routes: Routes, meals: Routes[string]) => {
    const fetch = serve(addRoutes(routes, meals));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await screen.findByRole("heading", { level: 3, name: "Maaltijd aanpassen" });
    return fetch;
  };
  const other = savedMeal({ items: [savedItem(), savedItem({ id: 12, name: "Appel", brand: null, source: "ESTIMATE", amount: 150, unit: "g", kcal: 80 })] });

  it("the change page of a meal whose items changed meanwhile keeps the typed name, rebuilds the rows, says so and sends only the new ids", async () => {
    const fetch = await change({ "PUT /api/food/meals/3": json(other) }, reads(list(savedMeal()), list(other)));
    const name = screen.getByLabelText("Naam");
    await userEvent.clear(name);
    await userEvent.type(name, "Mijn eigen naam");
    await refreshStore();
    const line = await stale();
    expect(line).toHaveTextContent(STALE);
    expect(line).toHaveFocus();
    expect(screen.getByLabelText("Naam")).toHaveValue("Mijn eigen naam");
    expect(document.getElementById("fa-medit-12")).toBeInTheDocument();
    expect(document.getElementById("fa-medit-10")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, "PUT /api/food/meals/3")).toBe(1));
    expect(sent(fetch, "PUT /api/food/meals/3")).toEqual([{ name: "Mijn eigen naam", items: [{ id: 9 }, { id: 12 }] }]);
  });

  it("a PUT that the server refuses as INVALID_PARAMETER (an item id is gone) says the meal changed and reads the list again", async () => {
    // the re-read answers the same items (a meal that did not change): only the 400 itself can say the page is stale
    const fetch = await change({ "PUT /api/food/meals/3": problem(400, "INVALID_PARAMETER") }, reads(list(savedMeal())));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    const line = await stale();
    expect(line).toHaveTextContent(STALE);
    expect(line).toHaveFocus();
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
  });
});

describe("M2: an untouched size is sent as it was stored", () => {
  const edit = async (e: ReturnType<typeof entry>, open: RegExp, extra: Routes = {}) => {
    const fetch = serve({ "GET /api/food": json(day({ entries: [e] })), [`PATCH /api/food/entries/${e.id}`]: json(e), ...extra });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: open }));
    return fetch;
  };
  const patch = (fetch: Fetch, id: number) => sent(fetch, `PATCH /api/food/entries/${id}`);
  const moveToDinner = async () => {
    await userEvent.selectOptions(document.getElementById("fe-slot") as HTMLSelectElement, "DINNER");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
  };

  it.each([0.75, 0.125])("a portion entry of %s moved to another meal keeps its count", async (n) => {
    const e = entry({ id: 42, source: "OFF", name: "Kaas", amount: 20 * n, unit: "g", kcal: 160 * n, portion: { name: "plakje", grams: 20, ml: null }, count: n });
    const fetch = await edit(e, /^Kaas/);
    await moveToDinner();
    await waitFor(() => expect(patch(fetch, 42)).toHaveLength(1));
    expect(patch(fetch, 42)).toEqual([{ count: n, slot: "DINNER" }]);
  });

  it("the count text opens with at most 2 decimals", async () => {
    const e = entry({ id: 42, source: "OFF", name: "Kaas", amount: 2.5, unit: "g", kcal: 20, portion: { name: "plakje", grams: 20, ml: null }, count: 0.125 });
    await edit(e, /^Kaas/);
    expect(screen.getByRole("spinbutton", { name: /Kaas$/ })).toHaveValue("0,13");
  });

  it.each([0.75, 0.125])("a product amount of %s g keeps its amount when only the meal changes", async (n) => {
    const e = entry({ id: 43, source: "OFF", name: "Kaas", amount: n, unit: "g", kcal: 2, slot: "LUNCH" });
    const fetch = await edit(e, /^Kaas/);
    await moveToDinner();
    await waitFor(() => expect(patch(fetch, 43)).toHaveLength(1));
    expect(patch(fetch, 43)).toEqual([{ amount: n, unit: "g", slot: "DINNER" }]);
  });

  it.each([0.75, 0.125])("a recipe of %s servings (below 0,5 too) keeps its servings when only the meal changes", async (n) => {
    const e = entry({ id: 44, source: "MEALIE", name: "Pasta", brand: null, amount: n, unit: "serving", kcal: 100, productCode: null, per100: null, recipeId: "r1", slot: "LUNCH" });
    const fetch = await edit(e, /^Pasta/);
    await moveToDinner();
    await waitFor(() => expect(patch(fetch, 44)).toHaveLength(1));
    expect(patch(fetch, 44)).toEqual([{ servings: n, slot: "DINNER" }]);
  });
});

describe("M3: the replace question belongs to the form it was asked for", () => {
  const open = async (post: Routes[string], routes: Routes = {}) => {
    const fetch = serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": post, ...routes });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByRole("group", { name: /al een maaltijd met deze naam/ });
    return fetch;
  };

  it("unticking a box takes the question away; the next Opslaan sends replace false", async () => {
    const fetch = await open(problem(409, "SAVED_MEAL_NAME_TAKEN"));
    await userEvent.click(boxes()[1]);
    expect(screen.queryByRole("group", { name: /al een maaltijd met deze naam/ })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, "POST /api/food/meals")).toBe(2));
    expect(sent(fetch, "POST /api/food/meals")).toEqual([
      { name: "Ontbijt", entryIds: [31, 32], replace: false },
      { name: "Ontbijt", entryIds: [31], replace: false },
    ]);
  });

  it("a Vervangen that the server answers with MEAL_STALE takes the question away; the next Opslaan sends replace false", async () => {
    let n = 0;
    const fetch = await open((() => (n++ === 0 ? problem(409, "SAVED_MEAL_NAME_TAKEN") : n === 2 ? problem(409, "MEAL_STALE") : json(savedMeal(), 201))) as never);
    await userEvent.click(screen.getByRole("button", { name: "Vervangen" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Je dag is intussen veranderd");
    expect(screen.queryByRole("group", { name: /al een maaltijd met deze naam/ })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, "POST /api/food/meals")).toBe(3));
    expect((sent(fetch, "POST /api/food/meals")[2] as { replace: boolean }).replace).toBe(false);
  });
});

describe("S1: a busy step holds its ground", () => {
  it("log step: ‹ and Maaltijd aanpassen ignore taps while the add is on its way", async () => {
    const p = pending();
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": p.promise }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(row("Havermout met banaan", "412\\skcal"));
    await screen.findByRole("heading", { level: 3, name: "Havermout met banaan" });
    await userEvent.click(screen.getByRole("button", { name: "Toevoegen" }));
    await userEvent.click(back());
    await userEvent.click(screen.getByRole("button", { name: "Maaltijd aanpassen" }));
    expect(screen.getByRole("heading", { level: 3, name: "Havermout met banaan" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { level: 3, name: "Maaltijd aanpassen" })).toBeNull();
    p.release(logged());
    expect(await screen.findByRole("status")).toHaveTextContent("toegevoegd bij lunch.");
  });

  it("list: ‹ and a row ignore taps while a + is on its way", async () => {
    const p = pending();
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": p.promise }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    await userEvent.click(back());
    await userEvent.click(row("Havermout met banaan", "412\\skcal"));
    expect(screen.getByRole("heading", { level: 3, name: "Mijn maaltijden" })).toBeInTheDocument();
    p.release(logged());
    expect(await screen.findByRole("status")).toHaveTextContent("toegevoegd bij lunch.");
  });

  it("an add answered after the step was left (unmounted) re-reads the day and the list and shows no line", async () => {
    const p = pending();
    const fetch = serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": p.promise }));
    const { unmount } = render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    const day0 = count(fetch, "GET /api/food");
    unmount();
    p.release(logged());
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
    await waitFor(() => expect(count(fetch, "GET /api/food")).toBeGreaterThan(day0)); // the day is read again too
  });
});

describe("S2: a meal that is gone does not wait for the re-read", () => {
  it("a + answered 404 shows the notice and the rest of the list while the re-read is still on its way", async () => {
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": problem(404, "SAVED_MEAL_NOT_FOUND") }, reads(list(savedMeal(), soep()), "never")));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Deze maaltijd staat niet meer in Mijn maaltijden.");
    expect(screen.getByRole("button", { name: /^Soep, / })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Havermout met banaan, / })).toBeNull();
  });

  it("a delete shows the verwijderd line and the rest of the list while the re-read is still on its way, and does one read, not two", async () => {
    const fetch = serve(addRoutes({ "DELETE /api/food/meals/3": empty(204) }, reads(list(savedMeal(), soep()), list(soep()))));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    expect(await screen.findByText("Havermout met banaan verwijderd.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Soep, / })).toBeInTheDocument();
    await new Promise((r) => setTimeout(r, 30));
    expect(count(fetch, MEALS)).toBe(2);
  });

  it("a second 'gone' in a row puts the focus on the notice again", async () => {
    const a = savedMeal({ id: 1, name: "Een", items: [savedItem({ id: 51, name: "Een" })] });
    const b = savedMeal({ id: 2, name: "Twee", items: [savedItem({ id: 52, name: "Twee" })] });
    const c = savedMeal({ id: 5, name: "Drie", items: [savedItem({ id: 53, name: "Drie" })] });
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": problem(404, "SAVED_MEAL_NOT_FOUND") }, reads(list(a, b, c), "never")));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 3");
    await userEvent.click(screen.getByRole("button", { name: /^Een toevoegen, / }));
    const first = await screen.findByRole("alert");
    expect(first).toHaveFocus();
    await userEvent.click(screen.getByRole("button", { name: /^Twee toevoegen, / }));
    await waitFor(() => expect(screen.getByRole("alert")).toHaveFocus());
    expect(screen.queryByRole("button", { name: /^Twee, / })).toBeNull();
  });
});

describe("S3: an estimate that lands while the list is open waits for the root", () => {
  it("the list stays; the estimate shows after ‹ back to the root", async () => {
    const p = pending();
    const result = { items: [{ name: "Kalkoenfilet", amount: 40, unit: "g", kcal: 44, proteinG: 9, carbsG: 0.4, fatG: 0.8, product: null, portion: null, count: null }], dropped: 0, assumption: null };
    serve(addRoutes({
      "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
      "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
      "POST /api/food/estimate": p.promise,
    }));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("radio", { name: "Beschrijven" }));
    await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "kalkoenfilet");
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, 1" }));
    await screen.findByRole("heading", { level: 3, name: "Mijn maaltijden" });
    p.release(json(result));
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.getByRole("heading", { level: 3, name: "Mijn maaltijden" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Schatting van de coach" })).toBeNull();
    await userEvent.click(back());
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
  });
});

describe("S4: an untouched item is shown and sent as stored", () => {
  const big = savedItem({ id: 10, name: "Fles", brand: null, source: "ESTIMATE", amount: 2940, portion: { name: "fles", grams: 700, ml: null }, count: 4.2, kcal: 90, proteinG: 1, carbsG: 20, fatG: 0 });
  const small = savedItem({ id: 10, name: "Banaan", brand: null, source: "ESTIMATE", amount: 15, portion: { name: "stuk", grams: 120, ml: null }, count: 0.125, kcal: 13, proteinG: 0, carbsG: 3, fatG: 0 });
  const change = async (meal: ReturnType<typeof savedMeal>) => {
    const fetch = serve(addRoutes({ "PUT /api/food/meals/3": json(meal) }, list(meal)));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(screen.getByRole("button", { name: new RegExp(`^${meal.name}, `) }));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await screen.findByRole("heading", { level: 3, name: "Maaltijd aanpassen" });
    return fetch;
  };

  it("a stored count of 0,125 shows as 0,13 but the total and the line use the stored kcal", async () => {
    await change(savedMeal({ items: [savedItem(), small, savedItem({ id: 11, name: "Koffie met melk", brand: null, source: "QUICK", amount: 1, unit: "serving", kcal: 82 })] }));
    expect(document.getElementById("fa-medit-10")).toHaveValue("0,13");
    expect(plain(screen.getByText(/^Samen:/).textContent)).toMatch(/^Samen: 320 kcal/);
  });

  it("an item above the largest count the client allows can be renamed: the PUT carries only ids", async () => {
    const fetch = await change(savedMeal({ items: [savedItem(), big] }));
    const name = screen.getByLabelText("Naam");
    await userEvent.clear(name);
    await userEvent.type(name, "Anders");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, "PUT /api/food/meals/3")).toBe(1));
    expect(sent(fetch, "PUT /api/food/meals/3")).toEqual([{ name: "Anders", items: [{ id: 9 }, { id: 10 }] }]);
  });

  it("the count stepper is read-only while the PUT is on its way", async () => {
    const p = pending();
    serve(addRoutes({ "PUT /api/food/meals/3": p.promise }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(document.getElementById("fa-medit-10")).toHaveAttribute("readonly");
    p.release(json(savedMeal()));
    await screen.findByText("Havermout met banaan is aangepast.");
  });
});

describe("S5: a retry that finds no meals leaves the list", () => {
  it("goes to the root with the focus on the page title and shows no list page", async () => {
    serve(addRoutes({}, reads(problem(500, "X"), json({ meals: [] }))));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, niet geladen" }));
    await userEvent.click(screen.getByRole("button", { name: "Probeer opnieuw" }));
    await screen.findByRole("radio", { name: "Zoeken" });
    expect(screen.queryByRole("heading", { level: 3, name: "Mijn maaltijden" })).toBeNull();
    expect(screen.getByRole("heading", { level: 1 })).toHaveFocus();
  });
});

describe("S6: only the right 404 means gone", () => {
  it("a DELETE 404 without the meal code keeps the well open and says the failure", async () => {
    serve(addRoutes({ "DELETE /api/food/meals/3": problem(404, "X") }));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).toBeInTheDocument();
  });

  it("a 404 on a re-read after a good list keeps the door and the meals", async () => {
    serve(addRoutes({}, reads(list(savedMeal()), problem(404, "NOT_FOUND"))));
    render(<FoodAddView />);
    await screen.findByRole("button", { name: "Mijn maaltijden, 1" });
    await refreshStore();
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.getByRole("button", { name: "Mijn maaltijden, 1" })).toBeInTheDocument();
  });

  it("a failed re-read after a good list keeps the door count", async () => {
    serve(addRoutes({}, reads(list(savedMeal()), problem(500, "X"))));
    render(<FoodAddView />);
    await screen.findByRole("button", { name: "Mijn maaltijden, 1" });
    await refreshStore();
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.getByRole("button", { name: "Mijn maaltijden, 1" })).toBeInTheDocument();
  });
});

describe("S7: a door that appears after a save, also when she clicked meanwhile", () => {
  it("0 meals, saved on the left, Zoeken clicked before the list answers: the door shows when it does", async () => {
    pageWidth(1200);
    const p = pending();
    const fetch = serve({
      "GET /api/food": json(day()),
      [MEALS]: reads(list(), p.promise as never),
      "POST /api/food/meals": json(savedMeal({ name: "Ontbijt" }), 201),
    });
    render(<FoodView />);
    await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" });
    onZoeken({});
    await userEvent.click(screen.getByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
    await userEvent.click(screen.getByRole("radio", { name: "Snel" }));
    p.release(list(savedMeal({ name: "Ontbijt" })) as Response);
    expect(await screen.findByRole("button", { name: "Mijn maaltijden, 1" })).toBeInTheDocument();
  });
});

describe("S8: the meal picked in the list is not kept for the next add", () => {
  it("Avondeten picked in the list and + : the next add starts from the default again", async () => {
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": logged() }));
    render(<FoodAddView />);
    await openList();
    await userEvent.selectOptions(document.getElementById("fa-meals-slot") as HTMLSelectElement, "DINNER");
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    expect(await screen.findByRole("status")).toHaveTextContent("toegevoegd bij avondeten.");
    await userEvent.click(screen.getByRole("radio", { name: "Snel" }));
    expect(screen.getByLabelText("Maaltijd")).toHaveValue("LUNCH");
  });
});

describe("filter text and the stale close", () => {
  it("the filter text is kept after opening a meal and going back", async () => {
    const many = Array.from({ length: 9 }, (_, i) => savedMeal({ id: i + 1, name: `Soep ${i}`, items: [savedItem({ id: 100 + i, name: `Soep ${i}` })] }));
    serve(addRoutes({}, list(...many)));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 9");
    await userEvent.type(screen.getByRole("searchbox", { name: "Zoek in je maaltijden" }), "soep 3");
    await userEvent.click(screen.getByRole("button", { name: rx("Soep 3, ", "start") }));
    await screen.findByRole("heading", { level: 3, name: "Soep 3" });
    await userEvent.click(back());
    expect(screen.getByRole("searchbox", { name: "Zoek in je maaltijden" })).toHaveValue("soep 3");
  });

  it("a stale save closed by another read of the day keeps the stale line at the slot", async () => {
    let n = 0;
    serve({
      // read 0: the day; read 1: the stale save's own re-read (nothing changed yet: the form stays); read 2: another read, the breakfast is gone
      "GET /api/food": () => json(n++ < 2 ? day() : day({ entries: [entry({ id: 33, slot: "LUNCH", name: "Boterham" })] })),
      [MEALS]: list(),
      "POST /api/food/meals": problem(409, "MEAL_STALE"),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Je dag is intussen veranderd");
    await waitFor(() => expect(n).toBe(2));
    expect(screen.getByLabelText("Naam")).toBeInTheDocument();
    await act(async () => announceRefresh(["food"]));
    await waitFor(() => expect(screen.queryByLabelText("Naam")).toBeNull());
    expect(screen.getByText(/Je dag is intussen veranderd/)).toBeInTheDocument();
  });
});

// ---- round 4 (re-check) ------------------------------------------------------------------------------------------------------------

describe("R4 must 1: the PUT answer is the meal at once", () => {
  const saved = savedMeal({
    kcal: 500,
    items: [savedItem({ amount: 120, kcal: 450 }), savedItem({ id: 10, name: "Banaan", brand: null, source: "ESTIMATE", amount: 120, portion: { name: "stuk", grams: 120, ml: null }, count: 1, kcal: 105 }), savedItem({ id: 11, name: "Koffie met melk", brand: null, source: "QUICK", amount: 1, unit: "serving", kcal: 82 })],
  });

  it.each([
    ["is still on its way", "never" as const],
    ["failed", problem(500, "X")],
  ])("after Opslaan the log step and a reopened change page show the saved values while the list read %s", async (_n, second) => {
    serve(addRoutes({ "PUT /api/food/meals/3": json(saved) }, reads(list(savedMeal()), second)));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    const grams = screen.getByRole("textbox", { name: /^Havermout, Hoeveelheid/ });
    await userEvent.clear(grams);
    await userEvent.type(grams, "120");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Havermout met banaan is aangepast.");
    await new Promise((r) => setTimeout(r, 30));
    expect(preview()).toMatch(/^500 kcal/);
    await userEvent.click(screen.getByRole("button", { name: "Maaltijd aanpassen" }));
    expect(screen.getByRole("textbox", { name: /^Havermout, Hoeveelheid/ })).toHaveValue("120");
  });
});

describe("R4 must 2: an ESTIMATE entry keeps its exact amount when only the slot or name changes", () => {
  const edit = async (e: ReturnType<typeof entry>) => {
    const fetch = serve({ "GET /api/food": json(day({ entries: [e] })), [`PATCH /api/food/entries/${e.id}`]: json(e) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Linzensoep/ }));
    return fetch;
  };
  const make = (amount: number, unit: "serving" | "g") => entry({ id: 51, source: "ESTIMATE", name: "Linzensoep", brand: null, amount, unit, kcal: 225, productCode: null, per100: null, slot: "LUNCH" });
  const patches = (fetch: Fetch) => sent(fetch, "PATCH /api/food/entries/51") as Array<Record<string, unknown>>;

  it.each([
    [0.25, "serving"],
    [3.75, "g"],
    [0.04, "serving"],
  ] as const)("%s %s: moving to another meal sends the stored amount", async (n, unit) => {
    const fetch = await edit(make(n, unit));
    await userEvent.selectOptions(document.getElementById("fe-slot") as HTMLSelectElement, "DINNER");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patches(fetch)).toHaveLength(1));
    expect(patches(fetch)[0]).toMatchObject({ amount: n, unit, slot: "DINNER" });
  });

  it("a rename alone keeps the amount, and an amount she changes is sent as typed", async () => {
    const fetch = await edit(make(0.25, "serving"));
    const name = screen.getByLabelText(/^Naam/);
    await userEvent.clear(name);
    await userEvent.type(name, "Soep");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patches(fetch)).toHaveLength(1));
    expect(patches(fetch)[0]).toMatchObject({ name: "Soep", amount: 0.25 });
    cleanup();
    const fetch2 = await edit(make(0.25, "serving"));
    const amount = screen.getByRole("textbox", { name: "Hoeveelheid" });
    await userEvent.clear(amount);
    await userEvent.type(amount, "2");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(patches(fetch2)).toHaveLength(1));
    expect(patches(fetch2)[0]).toMatchObject({ amount: 2, unit: "serving" });
  });
});

describe("R4 should 1 and 3: an estimate that lands during a write is shown at the return, with the focus on its heading", () => {
  const estimateResult = { items: [{ name: "Kalkoenfilet", amount: 40, unit: "g", kcal: 44, proteinG: 9, carbsG: 0.4, fatG: 0.8, product: null, portion: null, count: null }], dropped: 0, assumption: null };
  const waiting = async (extra: Routes) => {
    const est = pending();
    serve(addRoutes({
      "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
      "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
      "POST /api/food/estimate": est.promise,
      ...extra,
    }));
    render(<FoodAddView />);
    await userEvent.click(await screen.findByRole("radio", { name: "Beschrijven" }));
    await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "kalkoenfilet");
    await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
    await userEvent.click(await screen.findByRole("button", { name: "Mijn maaltijden, 1" }));
    await screen.findByRole("heading", { level: 3, name: "Mijn maaltijden" });
    return est;
  };

  it("a + whose POST answers after the estimate landed ends at the estimate", async () => {
    const post = pending();
    const est = await waiting({ "POST /api/food/days/2026-12-01/meals": post.promise });
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    est.release(json(estimateResult));
    await new Promise((r) => setTimeout(r, 30));
    post.release(logged());
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
  });

  it("Toevoegen in the log step does the same", async () => {
    const post = pending();
    const est = await waiting({ "POST /api/food/days/2026-12-01/meals": post.promise });
    await userEvent.click(row("Havermout met banaan", "412\\skcal"));
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    est.release(json(estimateResult));
    await new Promise((r) => setTimeout(r, 30));
    post.release(logged());
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
  });

  it("deleting the last meal does the same", async () => {
    const del = pending();
    const est = await waiting({ "DELETE /api/food/meals/3": del.promise });
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    est.release(json(estimateResult));
    await new Promise((r) => setTimeout(r, 30));
    del.release(empty(204));
    expect(await screen.findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
  });

  it("‹ from the list with an estimate waiting puts the focus on the estimate's heading", async () => {
    const est = await waiting({});
    est.release(json(estimateResult));
    await new Promise((r) => setTimeout(r, 30));
    await userEvent.click(back());
    const heading = await screen.findByRole("heading", { name: "Schatting van de coach" });
    await waitFor(() => expect(heading).toHaveFocus());
  });
});

describe("R4 should 2: the focus follows when Vervangen fails", () => {
  it("a Vervangen that fails (500) puts the focus on the error line", async () => {
    let n = 0;
    serve({ "GET /api/food": json(day()), [MEALS]: list(), "POST /api/food/meals": (() => (n++ === 0 ? problem(409, "SAVED_MEAL_NAME_TAKEN") : problem(500, "X"))) as never });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await userEvent.click(await screen.findByRole("button", { name: "Vervangen" }));
    const line = await screen.findByRole("alert");
    expect(line).toHaveTextContent("Niet opgeslagen");
    await waitFor(() => expect(line).toHaveFocus());
  });
});

describe("R4 should 4: a meal that leaves the store while its page is open is a 404", () => {
  const gone = "Deze maaltijd staat niet meer in Mijn maaltijden.";

  it("the log step of a meal that a re-read no longer holds goes back to the list with the gone line", async () => {
    serve(addRoutes({}, reads(list(savedMeal(), soep()), list(soep()))));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(row("Havermout met banaan", "412\\skcal"));
    await screen.findByRole("heading", { level: 3, name: "Havermout met banaan" });
    await refreshStore();
    expect(await screen.findByRole("alert")).toHaveTextContent(gone);
    expect(screen.getByRole("heading", { level: 3, name: "Mijn maaltijden" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Soep, / })).toBeInTheDocument();
  });

  it("the change page does the same", async () => {
    serve(addRoutes({}, reads(list(savedMeal(), soep()), list(soep()))));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await refreshStore();
    expect(await screen.findByRole("alert")).toHaveTextContent(gone);
    expect(screen.queryByRole("heading", { level: 3, name: "Maaltijd aanpassen" })).toBeNull();
  });

  it("not while her own add is on its way", async () => {
    const post = pending();
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": post.promise }, reads(list(savedMeal(), soep()), list(soep()))));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(row("Havermout met banaan", "412\\skcal"));
    await userEvent.click(await screen.findByRole("button", { name: "Toevoegen" }));
    await refreshStore();
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.getByRole("heading", { level: 3, name: "Havermout met banaan" })).toBeInTheDocument();
    expect(screen.queryByText(gone)).toBeNull();
    post.release(logged());
    expect(await screen.findByRole("status")).toHaveTextContent("toegevoegd bij lunch.");
  });

  it("not while her own save is on its way", async () => {
    const put = pending();
    serve(addRoutes({ "PUT /api/food/meals/3": put.promise }, reads(list(savedMeal(), soep()), list(soep()))));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await refreshStore();
    await new Promise((r) => setTimeout(r, 30));
    expect(screen.getByRole("heading", { level: 3, name: "Maaltijd aanpassen" })).toBeInTheDocument();
    expect(screen.queryByText(gone)).toBeNull();
    put.release(problem(500, "X"));
    await screen.findByText("Niet opgeslagen");
  });
});

describe("R4 nits", () => {
  it("an untouched count above the largest the client allows is not marked invalid; a count she types is", async () => {
    const big = savedItem({ id: 10, name: "Fles", brand: null, source: "ESTIMATE", amount: 2940, portion: { name: "fles", grams: 700, ml: null }, count: 4.2, kcal: 90, proteinG: 1, carbsG: 20, fatG: 0 });
    serve(addRoutes({}, list(savedMeal({ items: [savedItem(), big] }))));
    render(<FoodAddView />);
    await openList();
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    const field = document.getElementById("fa-medit-10") as HTMLElement;
    expect(field).not.toHaveAttribute("aria-invalid");
    await userEvent.clear(field);
    await userEvent.type(field, "9");
    expect(field).toHaveAttribute("aria-invalid", "true");
  });

  it("a DELETE answered 404 (already gone) reads the list again", async () => {
    const fetch = serve(addRoutes({ "DELETE /api/food/meals/3": problem(404, "SAVED_MEAL_NOT_FOUND") }, reads(list(savedMeal(), soep()), list(soep()))));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(row("Havermout met banaan"));
    await userEvent.click(await screen.findByRole("button", { name: "Maaltijd aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Verwijderen" }));
    await userEvent.click(within(screen.getByRole("group", { name: "Havermout met banaan verwijderen?" })).getByRole("button", { name: "Verwijderen" }));
    await waitFor(() => expect(count(fetch, MEALS)).toBe(2));
  });

  it("the gone line is not lost when the re-read finds no meals at all", async () => {
    serve(addRoutes({ "POST /api/food/days/2026-12-01/meals": problem(404, "SAVED_MEAL_NOT_FOUND") }, reads(list(savedMeal(), soep()), list())));
    render(<FoodAddView />);
    await openList("Mijn maaltijden, 2");
    await userEvent.click(screen.getByRole("button", { name: /^Havermout met banaan toevoegen, / }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Deze maaltijd staat niet meer in Mijn maaltijden.");
    await screen.findByRole("radio", { name: "Zoeken" });
    expect(screen.queryByRole("heading", { level: 3, name: "Mijn maaltijden" })).toBeNull();
    expect(screen.getByRole("alert")).toHaveFocus(); // D97 6: the same line at the root, with the focus on it
  });

  it("an entry whose stored count is above the largest the client allows opens without an invalid mark", async () => {
    const big = entry({ id: 52, source: "ESTIMATE", name: "Fles", brand: null, amount: 2940, portion: { name: "fles", grams: 700, ml: null }, count: 4.2, kcal: 90, productCode: null, per100: null });
    serve({ "GET /api/food": json(day({ entries: [big] })) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Fles/ }));
    const field = document.getElementById("fe-count") as HTMLElement;
    expect(field).not.toHaveAttribute("aria-invalid");
    await userEvent.clear(field);
    await userEvent.type(field, "9");
    expect(field).toHaveAttribute("aria-invalid", "true");
  });

  const staleDay = () => {
    let n = 0;
    return serve({
      "GET /api/food": () => json(n++ < 2 ? day() : day({ entries: [entry({ id: 33, slot: "LUNCH", name: "Boterham" })] })),
      [MEALS]: list(),
      "POST /api/food/meals": problem(409, "MEAL_STALE"),
    });
  };
  const openSave = async () => {
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await userEvent.type(screen.getByLabelText("Naam"), "Ontbijt");
  };

  it("Annuleren after a stale answer: an old stale line does not come back when another read later empties the slot", async () => {
    staleDay();
    render(<FoodView />);
    await openSave();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByRole("alert");
    await waitFor(() => expect(screen.getByLabelText("Naam")).toBeInTheDocument());
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    await userEvent.click(screen.getByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await act(async () => announceRefresh(["food"]));
    await waitFor(() => expect(screen.queryByLabelText("Naam")).toBeNull());
    expect(screen.queryByText(/Je dag is intussen veranderd/)).toBeNull();
  });

  it("a stale form closed by opening an entry leaves no old stale line for the next form", async () => {
    staleDay();
    render(<FoodView />);
    await openSave();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText(/Je dag is intussen veranderd/);
    await userEvent.click(screen.getByRole("button", { name: /^Havermout/ }));
    await waitFor(() => expect(screen.queryByText(/Je dag is intussen veranderd/)).toBeNull());
    await userEvent.click(screen.getByRole("button", { name: "Annuleren" }));
    await userEvent.click(await screen.findByRole("button", { name: "Bewaar maaltijd: ontbijt" }));
    await act(async () => announceRefresh(["food"]));
    await waitFor(() => expect(screen.queryByLabelText("Naam")).toBeNull());
    expect(screen.queryByText(/Je dag is intussen veranderd/)).toBeNull();
  });

  it("a later save that fails otherwise takes the stale answer back too", async () => {
    let post = 0;
    let n = 0;
    serve({
      "GET /api/food": () => json(n++ < 2 ? day() : day({ entries: [entry({ id: 33, slot: "LUNCH", name: "Boterham" })] })),
      [MEALS]: list(),
      "POST /api/food/meals": (() => (post++ === 0 ? problem(409, "MEAL_STALE") : problem(500, "X"))) as never,
    });
    render(<FoodView />);
    await openSave();
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText(/Je dag is intussen veranderd/);
    await waitFor(() => expect(n).toBe(2));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await screen.findByText("Niet opgeslagen");
    await act(async () => announceRefresh(["food"]));
    await waitFor(() => expect(screen.queryByLabelText("Naam")).toBeNull());
    expect(screen.queryByText(/Je dag is intussen veranderd/)).toBeNull();
  });
});
