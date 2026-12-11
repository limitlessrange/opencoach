// ADR 0022 ruling F15 (fixed meals) and its review rulings F15.9: Gegeten posts the id, "Maak dit je vaste ontbijt" builds and PUTs,
// Settings lists/edits/removes with the overlap rule, the general profile form never sends fixedMeals.
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { WeekView } from "@/components/week/WeekView";
import { ApiError, type FixedMeal, type FixedMealItem, type WeekDay } from "@/lib/api";
import { fixedMealFromEntries, itemFillFailure, itemMacrosEstimable, outgoing, withFixedMeal, withItemFill } from "@/lib/fixedMeals";
import { setActiveLang } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { connection, day as weekDay, integrations, nextWeek, profile, TODAY as WEEK_TODAY, weekResponse, weight } from "../week/fixtures";
import { day, entry, json, plain, planned, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));
vi.mock("@/components/chat/CoachChat", () => ({ CoachChat: () => <div data-testid="dock-chat" /> }));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const sent = (fetch: ReturnType<typeof serve>, method: string) => JSON.parse(String((fetch.mock.calls.find((c) => (c[1] as RequestInit | undefined)?.method === method)?.[1] as RequestInit).body));

const fixedPlanned = planned({ plannedMealId: null, fixedMealId: "fm-1", slot: "BREAKFAST", recipeName: "Havermout + melk", kcalPerServing: 317, proteinPerServingG: 8 });
const ALL: FixedMeal["weekdays"] = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
const lunch: FixedMeal = { id: "fm-2", slot: "LUNCH", name: "Broodjes", weekdays: ["MONDAY", "FRIDAY"], items: [{ name: "Brood", amount: 2, unit: "serving", kcal: 300, proteinG: null, carbsG: null, fatG: null }], since: "2026-11-30", madeFrom: null };
const breakfast: FixedMeal = {
  id: "fm-1",
  slot: "BREAKFAST",
  name: "Havermout + melk",
  weekdays: ALL,
  items: [{ name: "Havermout", amount: 60, unit: "g", kcal: 225, proteinG: 8, carbsG: 38, fatG: 4 }, { name: "Melk", amount: 200, unit: "ml", kcal: 92, proteinG: null, carbsG: null, fatG: null }],
  since: "2026-11-30",
  madeFrom: "2026-11-30",
};

describe("Eten: a fixed meal is a planned meal (F15.4, F15.6)", () => {
  it("'Gegeten' on a fixed meal posts {date, slot, source PLANNED, fixedMealId} and nothing else about the nutrition", async () => {
    const fetch = serve({
      "GET /api/food": json(day({ entries: [], plannedMeals: [fixedPlanned] })),
      "POST /api/food/entries": json(entry({ id: 60, slot: "BREAKFAST", name: "Havermout + melk", fixedMealId: "fm-1" }), 201),
    });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(plain(screen.getByText(/Gepland/).closest("li")?.textContent)).toContain("317 kcal");
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Havermout + melk" }));
    await waitFor(() => expect(fetch.calls()).toContain("POST /api/food/entries"));
    expect(sent(fetch, "POST")).toEqual({ date: "2026-12-01", slot: "BREAKFAST", source: "PLANNED", fixedMealId: "fm-1" });
  });

  it("an unlogged fixed meal row is the first row of its slot, above the logged entries (F31.3)", async () => {
    serve({ "GET /api/food": json(day({ entries: [entry({ id: 70, slot: "BREAKFAST", source: "QUICK", name: "Koffie met melk", productCode: null, per100: null }), entry({ id: 71, slot: "BREAKFAST", name: "Sinaasappelsap" })], plannedMeals: [fixedPlanned] })) });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    const slot = screen.getByRole("heading", { name: /^Ontbijt/ }).closest("section")!;
    const rows = Array.from(slot.querySelectorAll(".fd-entries > li")).map((li) => plain(li.textContent));
    expect(rows).toHaveLength(3);
    expect(rows[0]).toContain("Havermout + melk");
    expect(rows[1]).toContain("Koffie met melk");
    expect(rows[2]).toContain("Sinaasappelsap");
  });

  it("the result line names the fixed meal, not the first item line the server answers with (F21)", async () => {
    serve({
      "GET /api/food": json(day({ entries: [], plannedMeals: [fixedPlanned] })),
      // F21: the server writes one line per item and answers the first one.
      "POST /api/food/entries": json(entry({ id: 61, slot: "BREAKFAST", name: "Havermout", fixedMealId: "fm-1" }), 201),
    });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("button", { name: "Gegeten: Havermout + melk" }));
    expect(await screen.findByText(/Havermout \+ melk toegevoegd/)).toBeTruthy();
    expect(screen.queryByText(/^Havermout toegevoegd/)).toBeNull();
  });

  it("an entry logged from a fixed meal carries the note 'vaste maaltijd'", async () => {
    serve({ "GET /api/food": json(day({ entries: [entry({ id: 61, slot: "BREAKFAST", source: "PLANNED", name: "Havermout + melk", brand: null, amount: 1, unit: "serving", kcal: 317, fixedMealId: "fm-1" })], plannedMeals: [{ ...fixedPlanned, logged: true }] })) });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    const row = screen.getByRole("button", { name: /Havermout \+ melk/ });
    expect(row.querySelector(".fd-eline")).toHaveTextContent("vaste maaltijd");
    expect(plain(row.getAttribute("aria-label"))).toContain("vaste maaltijd");
  });
});

describe("Eten: 'Maak dit je vaste ontbijt' (F15.7b, F15.9)", () => {
  const routes = (extra: Routes = {}): Routes => ({
    "GET /api/food": json(day()),
    "GET /api/coach/profile": json(profile({ fixedMeals: [lunch, { ...breakfast, id: "old", name: "Oud ontbijt", weekdays: ["MONDAY", "SUNDAY"] }] })),
    "PUT /api/coach/profile": (body) => json(body),
    ...extra,
  });

  it("builds one fixed meal from the slot's entries and PUTs it with the rest of the profile and the other fixed meals; the old same-slot meal loses its overlapping days", async () => {
    const fetch = serve(routes());
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("button", { name: "Maak dit je vaste ontbijt" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    const put = sent(fetch, "PUT");
    expect(put.goalText).toBe("Fitter worden");
    expect(put.fixedSessions).toHaveLength(1);
    expect(put.fixedMeals).toHaveLength(2); // "Oud ontbijt" had only overlapping days left: gone
    expect(put.fixedMeals[0]).toEqual(outgoing([lunch])[0]);
    expect(put.fixedMeals[1]).toMatchObject({ slot: "BREAKFAST", name: "Havermout + Halfvolle melk", weekdays: ALL });
    expect(put.fixedMeals[1]).not.toHaveProperty("since");
    expect(put.fixedMeals[1]).not.toHaveProperty("madeFrom");
    expect(put.fixedMeals[1].items).toEqual([
      { name: "Havermout", amount: 60, unit: "g", kcal: 225, proteinG: 8, carbsG: 38, fatG: 4 },
      { name: "Halfvolle melk", amount: 200, unit: "ml", kcal: 92, proteinG: 8, carbsG: 38, fatG: 4 },
    ]);
    expect(await screen.findByText("Ontbijt staat nu als vaste maaltijd in je plan.")).toBeInTheDocument();
  });

  it("reads the profile fresh at click time: a fixed meal added elsewhere after the page loaded is kept", async () => {
    const fetch = serve(routes({ "GET /api/coach/profile": json(profile({ fixedMeals: [lunch] })) }));
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    // the page reads the profile once for the Foto button (coach on?); the fixed meal needs its own read at click time
    const before = fetch.calls().filter((c) => c === "GET /api/coach/profile").length;
    await userEvent.click(screen.getByRole("button", { name: "Maak dit je vaste ontbijt" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    expect(fetch.calls().filter((c) => c === "GET /api/coach/profile").length).toBe(before + 1);
    expect(sent(fetch, "PUT").fixedMeals.map((m: FixedMeal) => m.id)).toEqual(["fm-2", undefined]);
  });

  it("is hidden under a slot that holds an entry logged from a fixed meal, and still there under the other slots", async () => {
    serve(routes({ "GET /api/food": json(day({ entries: [entry({ id: 70, slot: "BREAKFAST", source: "PLANNED", name: "Havermout + melk", brand: null, amount: 1, unit: "serving", kcal: 317, fixedMealId: "fm-1" }), entry({ id: 33, slot: "LUNCH", name: "Boterham", kcal: 200 })] })) }));
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.queryByRole("button", { name: "Maak dit je vaste ontbijt" })).toBeNull();
    expect(screen.getByRole("button", { name: "Maak dit je vaste lunch" })).toBeInTheDocument();
  });

  it("is hidden while the slot shows an unlogged fixed meal (F33.4, the usage-eten shape: a logged coffee next to the fixed breakfast)", async () => {
    serve(routes({ "GET /api/food": json(day({ entries: [entry({ id: 70, slot: "BREAKFAST", source: "QUICK", name: "Koffie met melk", productCode: null, per100: null })], plannedMeals: [fixedPlanned] })) }));
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.getByRole("button", { name: "Gegeten: Havermout + melk" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Maak dit je vaste ontbijt" })).toBeNull();
  });

  it("shows again for a slot with entries and no fixed meal (F33.4)", async () => {
    serve(routes({ "GET /api/food": json(day({ entries: [entry({ id: 70, slot: "BREAKFAST", source: "QUICK", name: "Koffie met melk", productCode: null, per100: null })], plannedMeals: [] })) }));
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(screen.getByRole("button", { name: "Maak dit je vaste ontbijt" })).toBeInTheDocument();
  });

  it("a failed save says so and nothing is announced as made", async () => {
    serve(routes({ "PUT /api/coach/profile": json({ code: "X" }, 500) }));
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    await userEvent.click(screen.getByRole("button", { name: "Maak dit je vaste ontbijt" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Niet opgeslagen");
    expect(screen.queryByText(/staat nu als vaste maaltijd/)).toBeNull();
  });

  it("the name joins the entries with ' + ' and stops at 120 characters; weekdays are all seven", () => {
    const long = Array.from({ length: 4 }, (_, i) => entry({ id: i + 1, name: "x".repeat(40), kcal: 10 }));
    const meal = fixedMealFromEntries("BREAKFAST", long);
    expect(meal?.name.length).toBeLessThanOrEqual(120);
    expect(meal?.weekdays).toHaveLength(7);
    expect(fixedMealFromEntries("BREAKFAST", [entry({ source: "GARMIN" }), entry({ kcal: null })])).toBeNull();
  });

  it("withFixedMeal takes only the overlapping days from another meal of the slot, removes it when none are left and never touches other slots", () => {
    const sat: FixedMeal = { ...breakfast, id: "a", weekdays: ["FRIDAY", "SATURDAY", "SUNDAY"] };
    const only: FixedMeal = { ...breakfast, id: "b", weekdays: ["SATURDAY"] };
    const next = withFixedMeal([lunch, sat, only], { ...breakfast, id: undefined, weekdays: ["SATURDAY", "SUNDAY"] });
    expect(next.map((m) => [m.id, m.weekdays])).toEqual([
      ["fm-2", ["MONDAY", "FRIDAY"]],
      ["a", ["FRIDAY"]],
      [undefined, ["SATURDAY", "SUNDAY"]],
    ]);
  });
});

describe("Settings > Coach: Vaste maaltijden (F15.7c, F15.9)", () => {
  const settings = (meals: FixedMeal[], extra: Routes = {}): Routes => ({
    "GET /api/integrations": json(integrations()),
    "GET /api/coach/profile": json(profile({ fixedMeals: meals })),
    "GET /api/weight": json(weight()),
    "GET /api/coach/connection": json(connection()),
    "PUT /api/coach/profile": (body) => json(body),
    ...extra,
  });

  it("lists each meal as slot · name · kcal · days ('elke dag' for all seven, else lower-case ma, vr), or the empty sentence", async () => {
    serve(settings([breakfast, lunch]));
    const { unmount } = render(<CoachSettings />);
    const group = (await screen.findByRole("heading", { name: "Vaste maaltijden" })).closest("section") as HTMLElement;
    expect(within(group).getByRole("button", { name: /Ontbijt/ })).toHaveTextContent("Ontbijt · Havermout + melk · 317 kcal · elke dag");
    expect(within(group).getByRole("button", { name: /Lunch/ })).toHaveTextContent("Lunch · Broodjes · 300 kcal · ma, vr");
    unmount();
    serve(settings([]));
    render(<CoachSettings />);
    expect(await screen.findByText("Eet je iets elke dag hetzelfde? Maak het vast vanuit Eten, of vraag het de coach.")).toBeInTheDocument();
  });

  it("changing name and days PUTs the list read fresh, that meal changed, items untouched, no since/madeFrom", async () => {
    let reads = 0;
    const fetch = serve(settings([breakfast, lunch], { "GET /api/coach/profile": () => json(profile({ fixedMeals: reads++ === 0 ? [breakfast, lunch] : [breakfast, lunch, { ...lunch, id: "fm-3", slot: "DINNER", name: "Avond", weekdays: ["SUNDAY"] }] })) }));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: Lunch/ }));
    const name = screen.getByLabelText("Naam");
    await userEvent.clear(name);
    await userEvent.type(name, "Boterhammen");
    await userEvent.click(screen.getByRole("checkbox", { name: "Vrijdag" }));
    await userEvent.click(within(screen.getByRole("form", { name: "Vaste maaltijd" })).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    const put = sent(fetch, "PUT");
    expect(put.goalText).toBe("Fitter worden");
    expect(put.fixedMeals.map((m: FixedMeal) => m.id)).toEqual(["fm-1", "fm-3", "fm-2"]); // fm-3 only exists in the fresh read
    expect(put.fixedMeals.find((m: FixedMeal) => m.id === "fm-2")).toEqual({ id: "fm-2", slot: "LUNCH", name: "Boterhammen", weekdays: ["MONDAY"], items: lunch.items });
    expect(put.fixedMeals.find((m: FixedMeal) => m.id === "fm-1")).toEqual(outgoing([breakfast])[0]);
  });

  // D81 N8: the Dagen picker is the D80 grid shared with Weegdagen: seven equal cells, Monday first, the answer look when on
  it("the Dagen picker is the shared day grid: seven cells in week order, the chosen ones marked with a check, a tap toggles in place", async () => {
    serve(settings([breakfast, lunch]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: Lunch/ }));
    const form = screen.getByRole("form", { name: "Vaste maaltijd" });
    const fieldset = within(form).getByRole("group", { name: "Dagen" });
    expect(fieldset.querySelectorAll(".cs-days > .cs-day")).toHaveLength(7);
    expect(fieldset.querySelector(".cs-check")).toBeNull(); // no flowing checkbox list any more
    expect(within(fieldset).getAllByRole("checkbox").map((c) => c.getAttribute("aria-label"))).toEqual(["Maandag", "Dinsdag", "Woensdag", "Donderdag", "Vrijdag", "Zaterdag", "Zondag"]);
    const cell = (name: string) => within(fieldset).getByRole("checkbox", { name }).closest(".cs-day") as HTMLElement;
    expect(cell("Maandag").hasAttribute("data-on")).toBe(true); // lunch is on Monday
    expect(cell("Maandag").querySelector(".cs-day-tick")?.textContent).toBe("✓");
    expect(cell("Dinsdag").hasAttribute("data-on")).toBe(false);
    expect(cell("Dinsdag").querySelector(".cs-day-tick")?.textContent).toBe("");
    await userEvent.click(within(fieldset).getByRole("checkbox", { name: "Dinsdag" }));
    expect(cell("Dinsdag").hasAttribute("data-on")).toBe(true);
    expect(cell("Dinsdag").querySelector(".cs-day-tick")?.textContent).toBe("✓");
    await userEvent.click(within(fieldset).getByRole("checkbox", { name: "Vrijdag" })); // Friday was on: a tap turns it off
    expect(cell("Vrijdag").hasAttribute("data-on")).toBe(false);
    expect(fieldset.querySelectorAll(".cs-days > .cs-day")).toHaveLength(7); // nothing moved
  });

  it("shows 'Op ma, vr vervangt dit Yoghurt.' under the days before saving and takes only those days from the other meal", async () => {
    const other: FixedMeal = { ...breakfast, id: "fm-9", name: "Yoghurt", weekdays: ["MONDAY", "FRIDAY", "SUNDAY"] };
    const mine: FixedMeal = { ...breakfast, id: "fm-1", name: "Havermout", weekdays: ["TUESDAY"] };
    const fetch = serve(settings([mine, other]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: Ontbijt · Havermout/ }));
    expect(screen.queryByText(/vervangt dit/)).toBeNull();
    await userEvent.click(screen.getByRole("checkbox", { name: "Maandag" }));
    await userEvent.click(screen.getByRole("checkbox", { name: "Vrijdag" }));
    expect(screen.getByText("Op ma, vr vervangt dit Yoghurt.")).toBeInTheDocument();
    await userEvent.click(within(screen.getByRole("form", { name: "Vaste maaltijd" })).getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    const put = sent(fetch, "PUT");
    expect(put.fixedMeals.find((m: FixedMeal) => m.id === "fm-9").weekdays).toEqual(["SUNDAY"]);
    expect(put.fixedMeals.find((m: FixedMeal) => m.id === "fm-1").weekdays).toEqual(["MONDAY", "TUESDAY", "FRIDAY"]);
  });

  it("'Vaste maaltijd verwijderen' PUTs the list without it", async () => {
    const fetch = serve(settings([breakfast, lunch]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: /Vaste maaltijd: Ontbijt/ }));
    await userEvent.click(screen.getByRole("button", { name: "Vaste maaltijd verwijderen" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    expect(sent(fetch, "PUT").fixedMeals).toEqual(outgoing([lunch]));
    await waitFor(() => expect(screen.queryByRole("button", { name: /Ontbijt · Havermout/ })).toBeNull());
  });

  it("the general profile form leaves fixedMeals out of its PUT (absent keeps the stored list)", async () => {
    const fetch = serve(settings([breakfast]));
    render(<CoachSettings />);
    await userEvent.click(await screen.findByRole("button", { name: "Aanpassen" }));
    await userEvent.click(screen.getByRole("button", { name: "Opslaan" }));
    await waitFor(() => expect(fetch.calls()).toContain("PUT /api/coach/profile"));
    const put = sent(fetch, "PUT");
    expect(put).not.toHaveProperty("fixedMeals");
    expect(put.goalText).toBe("Fitter worden");
  });
});

describe("Week: fixed meals per day (F15.5, F15.9)", () => {
  const withMeals = (meals: WeekDay["meals"]) =>
    weekResponse({ days: weekResponse().days.map((d) => (d.date === WEEK_TODAY ? weekDay(d.date, { ...d, meals }) : d)) });
  const rest: Routes = {
    "GET /api/week?week=2026-W50": json(nextWeek()),
    "GET /api/integrations": json(integrations()),
    "GET /api/coach/profile": json(profile()),
    "GET /api/weight": json(weight()),
  };
  const fixedMeal = { id: null, fixed: true, fixedMealId: "fm-1", slot: "BREAKFAST", recipeId: null, recipeName: "Havermout + melk", kcal: 317 } as const;

  it("shows a fixed meal in the meal row style with the small 'vaste maaltijd' note", async () => {
    serve({ ...rest, "GET /api/week": json(withMeals([fixedMeal])) });
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    const meal = container.querySelector(".wk-meal") as HTMLElement;
    expect(plain(meal.textContent)).toBe("Ontbijt · Havermout + melk · 317 kcal · vaste maaltijd");
    expect(meal.querySelector(".wk-meal-fixed")).not.toBeNull();
  });

  it("re-reads the week when a coach action says `week` changed (the FIXED_MEAL card)", async () => {
    let reads = 0;
    const fetch = serve({ ...rest, "GET /api/week": () => json(withMeals(reads++ === 0 ? [] : [fixedMeal])) });
    const { container } = render(<WeekView />);
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelector(".wk-meal")).toBeNull();
    const before = fetch.calls().filter((c) => c === "GET /api/week").length;
    act(() => announceRefresh(["profile", "food", "week"]));
    await waitFor(() => expect(container.querySelector(".wk-meal")).not.toBeNull());
    expect(fetch.calls().filter((c) => c === "GET /api/week").length).toBeGreaterThan(before);
  });
});

// ADR 0022 F34: the pure helpers of the item fill
describe("the item fill helpers (F34)", () => {
  const item: FixedMealItem = { name: "Banaan", amount: 1, unit: "serving", kcal: 105, proteinG: null, carbsG: null, fatG: null };
  it("itemMacrosEstimable: a name, a kcal and an unknown protein, carbs or fat; alcohol alone never", () => {
    expect([item, { ...item, proteinG: 1, carbsG: 2 }, { ...item, proteinG: 1, carbsG: 2, fatG: 3 }, { ...item, name: "  " }, { ...item, proteinG: 1, carbsG: 2, fatG: 3, alcoholG: null }].map(itemMacrosEstimable)).toEqual([true, true, false, false, false]);
  });
  it("withItemFill sets only the filled fields of the item as it was sent", () => {
    expect(withItemFill({ ...item, proteinG: 1.3 }, { proteinG: 99, carbsG: 24.3, fatG: 0.4, alcoholG: 5, filled: ["carbsG", "fatG"] })).toEqual({ ...item, proteinG: 1.3, carbsG: 24.3, fatG: 0.4 });
  });
  it("itemFillFailure names the words and whether the link stays, per group", () => {
    const fail = (status: number, code: string | null) => itemFillFailure(new ApiError("x", status, code));
    expect(fail(502, "ESTIMATE_FAILED")).toEqual({ key: "food.entry.estimateFailed", keep: true });
    expect(fail(503, "MODEL_BUSY")).toEqual({ key: "error.MODEL_BUSY", keep: true });
    expect(fail(409, "MACROS_KNOWN")).toEqual({ key: "error.MACROS_KNOWN", keep: false });
    expect(fail(422, "MACROS_NOT_ESTIMATED")).toEqual({ key: "food.fixedItems.notEstimated", keep: false });
    expect(fail(400, "INVALID_NUTRITION")).toEqual({ key: "error.INVALID_NUTRITION", keep: false });
    expect(fail(404, null)).toBeNull();
    expect(itemFillFailure(new Error("network"))).toEqual({ key: "food.entry.estimateFailed", keep: true });
  });
});
