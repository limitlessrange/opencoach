// ADR 0022 F20 (D75): "Gisteren ... Ook vandaag" in an empty slot of today, its undo, and the round "+" of "Eerder toegevoegd".
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { clearDraft } from "@/components/food/addDraft";
import { FoodView } from "@/components/food/FoodView";
import { SameRowView } from "@/components/food/SameRow";
import type { FoodRecentItem } from "@/lib/api";
import { recentInput } from "@/lib/food";
import { setActiveLang } from "@/lib/i18n";
import { announceRefresh } from "@/lib/refresh";
import { day, emptyDay, entry, json, onZoeken, pageWidth, planned, plain, problem, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));

const clockAt = (hhmm: string) => vi.useFakeTimers({ toFake: ["Date"], now: new Date(`2026-12-01T${hhmm}:00`) });
beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  clockAt("07:40");
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const YESTERDAY = "2026-11-30";
const yoghurt = (over = {}) => entry({ id: 101, date: YESTERDAY, name: "Griekse yoghurt 10%", amount: 150, kcal: 180, ...over });
const granola = (over = {}) => entry({ id: 102, date: YESTERDAY, source: "ESTIMATE", name: "Granola", brand: null, amount: 40, kcal: 140, productCode: null, per100: null, ...over });
const yesterdayWith = (entries: ReturnType<typeof entry>[]) => day({ date: YESTERDAY, entries });
const copied = [
  entry({ id: 911, name: "Griekse yoghurt 10%", kcal: 180 }),
  entry({ id: 912, source: "ESTIMATE", name: "Granola", brand: null, kcal: 140, productCode: null, per100: null }),
];
const copyRoute = (status = 201) => (status === 201 ? json({ entries: copied }, 201) : problem(status, status === 409 ? "COPY_STALE" : "X"));
const sameButton = (name = /^Ook vandaag/) => screen.queryByRole("button", { name });
const ready = () => screen.findByRole("heading", { level: 1 });
const posts = (fetch: ReturnType<typeof serve>, prefix: string) =>
  fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "POST" && String(c[0]).startsWith(prefix)).map((c) => JSON.parse(String((c[1] as RequestInit).body)));

function page(today = emptyDay(), yesterday = yesterdayWith([yoghurt(), granola()]), extra: Routes = {}): Routes {
  return { "GET /api/food": json(today), [`GET /api/food?date=${YESTERDAY}`]: json(yesterday), ...extra };
}

describe("F20: the Gisteren row (D75 section 2)", () => {
  it("shows in an empty Ontbijt of today at 07:40: label, the names joined, the kcal sum, a Secondary capsule, a slot head without total", async () => {
    serve(page());
    const { container } = render(<FoodView />);
    await ready();
    const capsule = await screen.findByRole("button", { name: "Ook vandaag: ontbijt zoals gisteren" });
    expect(capsule).toHaveTextContent("Ook vandaag");
    expect(capsule.className).toContain("wk-outline");
    expect(capsule.className).not.toContain("wk-primary");
    const row = capsule.closest("li") as HTMLElement;
    expect(plain(row.textContent)).toContain("Gisteren Griekse yoghurt 10% en Granola");
    expect(plain(row.textContent)).toContain("320 kcal");
    const section = capsule.closest("section") as HTMLElement;
    expect(within(section).getByRole("heading", { level: 2 })).toHaveTextContent(/^Ontbijt$/);
    expect(container.querySelector(".fd-slottotal")).toBeNull();
    // D71: the one Primary stays "Eten toevoegen"
    expect(container.querySelectorAll(".wk-primary")).toHaveLength(1);
    expect(container.querySelector(".wk-primary")).toHaveTextContent("Eten toevoegen");
  });

  it("names: a repeated name once, more than 3 as 'a, b, c en 2 andere'", async () => {
    serve(page(emptyDay(), yesterdayWith([yoghurt(), yoghurt({ id: 103 }), granola(), entry({ id: 104, date: YESTERDAY, name: "Appel" }), entry({ id: 105, date: YESTERDAY, name: "Noten" }), entry({ id: 106, date: YESTERDAY, name: "Thee" })])));
    render(<FoodView />);
    const row = (await screen.findByRole("button", { name: /Ook vandaag/ })).closest("li") as HTMLElement;
    expect(plain(row.textContent)).toContain("Gisteren Griekse yoghurt 10%, Granola, Appel en 2 andere");
  });

  it.each([
    ["Lunch", "LUNCH", "10:29", false],
    ["Lunch", "LUNCH", "10:30", true],
    ["Tussendoor", "SNACK", "14:59", false],
    ["Tussendoor", "SNACK", "15:00", true],
    ["Avondeten", "DINNER", "16:59", false],
    ["Avondeten", "DINNER", "17:00", true],
  ] as const)("%s shows from its start time by the page clock (%s at %s: %s)", async (_name, slot, time, shown) => {
    vi.useRealTimers();
    clockAt(time);
    serve(page(emptyDay(), yesterdayWith([yoghurt({ slot })])));
    render(<FoodView />);
    await ready();
    if (shown) expect(await screen.findByRole("button", { name: /^Ook vandaag/ })).toBeInTheDocument();
    else await waitFor(() => expect(screen.queryByRole("button", { name: /^Ook vandaag/ })).toBeNull());
  });

  it("a slot that holds an entry today gets no row (and no read of yesterday when no slot can offer one)", async () => {
    clockAt("23:00");
    const all = (["BREAKFAST", "LUNCH", "DINNER", "SNACK"] as const).map((slot, i) => entry({ id: 20 + i, slot }));
    const fetch = serve(page(day({ entries: all }), yesterdayWith([yoghurt()])));
    render(<FoodView />);
    await ready();
    expect(sameButton()).toBeNull();
    expect(fetch.calls()).not.toContain(`GET /api/food?date=${YESTERDAY}`);
  });

  it.each([
    ["a planned meal", planned({ slot: "BREAKFAST" })],
    ["a fixed meal", planned({ slot: "BREAKFAST", plannedMealId: null, fixedMealId: "fm-1" })],
  ])("%s that is not logged wins: its Gegeten row stays, no copy row in that slot", async (_n, meal) => {
    // 12:00: Lunch can offer a copy, so yesterday IS read; the Lunch row proves that read landed before we assert on Ontbijt
    vi.useRealTimers();
    clockAt("12:00");
    const fetch = serve(page(emptyDay({ plannedMeals: [meal] }), yesterdayWith([yoghurt(), granola({ slot: "LUNCH" })])));
    render(<FoodView />);
    await ready();
    expect(await screen.findByRole("button", { name: /^Gegeten/ })).toBeInTheDocument();
    expect(await screen.findByRole("button", { name: "Ook vandaag: lunch zoals gisteren" })).toBeInTheDocument();
    expect(fetch.calls()).toContain(`GET /api/food?date=${YESTERDAY}`);
    expect(sameButton(/ontbijt/)).toBeNull();
  });

  it("a skipped planned meal is not pending: the slot keeps its Niet gegeten line and offers the copy row", async () => {
    vi.useRealTimers();
    clockAt("12:00");
    serve(page(emptyDay({ plannedMeals: [planned({ slot: "BREAKFAST", skipped: true })] }), yesterdayWith([yoghurt()])));
    render(<FoodView />);
    await ready();
    expect(await screen.findByRole("button", { name: "Terugzetten: Linzensoep" })).toBeInTheDocument();
    const copy = await screen.findByRole("button", { name: "Ook vandaag: ontbijt zoals gisteren" });
    expect(copy).toBeInTheDocument();
    // ADR 0022 F35.5b: the skipped line is the first row of its slot, the copy row stands under it
    const back = screen.getByRole("button", { name: "Terugzetten: Linzensoep" });
    expect(back.compareDocumentPosition(copy) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.queryByRole("button", { name: /^Gegeten/ })).toBeNull();
  });

  it("a yesterday with only GARMIN items (or hidden ones) in the slot offers nothing", async () => {
    serve(page(emptyDay(), yesterdayWith([entry({ id: 110, date: YESTERDAY, source: "GARMIN", name: "Ontbijt van Garmin", editable: false }), yoghurt({ id: 111, hidden: true })])));
    const fetch = serve(page(emptyDay(), yesterdayWith([entry({ id: 110, date: YESTERDAY, source: "GARMIN", name: "Ontbijt van Garmin", editable: false }), yoghurt({ id: 111, hidden: true })])));
    render(<FoodView />);
    await ready();
    await waitFor(() => expect(fetch.calls()).toContain(`GET /api/food?date=${YESTERDAY}`));
    expect(sameButton()).toBeNull();
  });

  it("an unreadable yesterday is silent: no row, no error", async () => {
    const fetch = serve(page(emptyDay(), yesterdayWith([yoghurt()]), { [`GET /api/food?date=${YESTERDAY}`]: problem(500, "X") }));
    render(<FoodView />);
    await ready();
    await waitFor(() => expect(fetch.calls()).toContain(`GET /api/food?date=${YESTERDAY}`));
    await new Promise((r) => setTimeout(r, 20)); // let the failed read settle
    expect(sameButton()).toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("another day never offers it and never reads yesterday of that day", async () => {
    nav.params = new URLSearchParams("date=2026-11-29");
    const fetch = serve({ "GET /api/food?date=2026-11-29": json(emptyDay({ date: "2026-11-29" })) });
    render(<FoodView />);
    await ready();
    expect(sameButton()).toBeNull();
    expect(fetch.calls().filter((c) => c.startsWith("GET /api/food?date="))).toEqual(["GET /api/food?date=2026-11-29"]);
  });
});

describe("F20: copy and undo (D75 section 3)", () => {
  /** After the copy the day holds the copied entries. */
  const withCopy = (extra: Routes = {}) => {
    let done = false;
    return serve({
      ...page(),
      "GET /api/food": () => json(done ? day({ entries: copied, plannedMeals: [] }) : emptyDay()),
      "POST /api/food/days/2026-12-01/copy": () => {
        done = true;
        return copyRoute();
      },
      ...extra,
    });
  };

  it("one tap posts {from: yesterday, slot}, re-reads, and says what was added with the names and the undo", async () => {
    const fetch = withCopy();
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Ook vandaag/ }));
    const status = await screen.findByText("Griekse yoghurt 10% en Granola toegevoegd bij ontbijt.");
    expect(status).toHaveAttribute("role", "status");
    await waitFor(() => expect(status).toHaveFocus());
    expect(posts(fetch, "/api/food/days/")).toEqual([{ from: YESTERDAY, slot: "BREAKFAST" }]);
    expect(await screen.findByText("Griekse yoghurt 10%")).toBeInTheDocument(); // the day behind was re-read
    expect(fetch.calls().filter((c) => c === "GET /api/food")).toHaveLength(2);
    expect(screen.getByRole("button", { name: "Ongedaan maken: Griekse yoghurt 10% en Granola" })).toHaveTextContent("Ongedaan maken");
    expect(sameButton()).toBeNull();
  });

  it("Ongedaan maken deletes every id the copy returned, re-reads, says it is deleted and focuses 'Ook vandaag'", async () => {
    let gone = false;
    const fetch = withCopy({
      "GET /api/food": () => json(gone || !fetch.calls().includes("POST /api/food/days/2026-12-01/copy") ? emptyDay() : day({ entries: copied, plannedMeals: [] })),
      "DELETE /api/food/entries/911": () => new Response(null, { status: 204 }),
      "DELETE /api/food/entries/912": () => {
        gone = true;
        return new Response(null, { status: 204 });
      },
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Ook vandaag/ }));
    await userEvent.click(await screen.findByRole("button", { name: /^Ongedaan maken/ }));
    expect(await screen.findByText("Griekse yoghurt 10% en Granola verwijderd.")).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c.startsWith("DELETE"))).toEqual(["DELETE /api/food/entries/911", "DELETE /api/food/entries/912"]);
    const again = await screen.findByRole("button", { name: /^Ook vandaag/ });
    await waitFor(() => expect(again).toHaveFocus());
    expect(screen.queryByRole("button", { name: /^Ongedaan maken/ })).toBeNull();
  });

  it("a 404 on an undo delete counts as done", async () => {
    const fetch = withCopy({
      "DELETE /api/food/entries/911": () => problem(404, "ENTRY_NOT_FOUND"),
      "DELETE /api/food/entries/912": () => new Response(null, { status: 204 }),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Ook vandaag/ }));
    await userEvent.click(await screen.findByRole("button", { name: /^Ongedaan maken/ }));
    expect(await screen.findByText("Griekse yoghurt 10% en Granola verwijderd.")).toBeInTheDocument();
    expect(screen.queryByText("Niet opgeslagen")).toBeNull();
    expect(fetch.calls().filter((c) => c.startsWith("DELETE"))).toHaveLength(2);
  });

  it("a failing undo keeps what is left and 'Opnieuw' retries only those ids", async () => {
    let fail = true;
    const fetch = withCopy({
      "DELETE /api/food/entries/911": () => new Response(null, { status: 204 }),
      "DELETE /api/food/entries/912": () => (fail ? problem(500, "X") : new Response(null, { status: 204 })),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Ook vandaag/ }));
    await userEvent.click(await screen.findByRole("button", { name: /^Ongedaan maken/ }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Niet opgeslagen");
    fail = false;
    await userEvent.click(within(alert).getByRole("button", { name: "Opnieuw" }));
    expect(await screen.findByText("Griekse yoghurt 10% en Granola verwijderd.")).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c.startsWith("DELETE"))).toEqual(["DELETE /api/food/entries/911", "DELETE /api/food/entries/912", "DELETE /api/food/entries/912"]);
  });

  it("409 COPY_STALE: the changed-meanwhile line under the slot head, and the day is re-read", async () => {
    let stale = false;
    const fetch = withCopy({
      "POST /api/food/days/2026-12-01/copy": () => {
        stale = true; // another device logged breakfast meanwhile
        return copyRoute(409);
      },
      "GET /api/food": () => json(stale ? day({ entries: [entry({ id: 5 })], plannedMeals: [] }) : emptyDay()),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Ook vandaag/ }));
    expect(await screen.findByText("Dit is intussen veranderd; er is niets gekopieerd.")).toHaveAttribute("role", "status");
    expect(fetch.calls().filter((c) => c === "GET /api/food")).toHaveLength(2);
    expect(screen.queryByRole("button", { name: /^Ongedaan maken/ })).toBeNull();
    expect(sameButton()).toBeNull();
  });

  it("another failure: 'Niet opgeslagen · Opnieuw' under the row, nothing else changes, and Opnieuw copies again", async () => {
    let fail = true;
    const fetch = withCopy({ "POST /api/food/days/2026-12-01/copy": () => (fail ? problem(500, "X") : copyRoute()) });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("button", { name: /^Ook vandaag/ }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Niet opgeslagen");
    fail = false;
    await userEvent.click(within(alert).getByRole("button", { name: "Opnieuw" }));
    expect(await screen.findByText("Griekse yoghurt 10% en Granola toegevoegd bij ontbijt.")).toBeInTheDocument();
    expect(posts(fetch, "/api/food/days/")).toHaveLength(2);
  });
});

describe("F20: the round '+' of Eerder toegevoegd (D75 section 4)", () => {
  const recent = (over = {}) => ({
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
  const quick = recent({ name: "Koek", brand: null, source: "QUICK", productCode: null, per100: null, amount: 1, unit: "serving", kcal: 150, proteinG: null, carbsG: null, fatG: null });
  const items = [recent(), recent({ name: "Pasta", brand: null, source: "MEALIE", productCode: null, per100: null, recipeId: "r1", amount: 2, unit: "serving", kcal: 600 }), quick, recent({ name: "Kwark", per100: { kcal: null, proteinG: null, carbsG: null, fatG: null }, kcal: null })];
  const panel = (isToday = true) => onZoeken(render(<AddPanel date={isToday ? "2026-12-01" : "2026-11-29"} isToday={isToday} planned={[]} docked={false} onChanged={vi.fn()} onCancel={() => undefined} />));
  const plus = (name: string) => screen.getByRole("button", { name: new RegExp(`^${name} toevoegen`) });
  beforeEach(() => {
    clockAt("08:00");
    clearDraft();
  });

  it("each addable row has a '+' that says 'Havermout toevoegen, 60 g'; a row without kcal has none", async () => {
    serve({ "GET /api/food/recent?limit=20": json({ items }) });
    panel();
    await screen.findByRole("button", { name: /^Havermout(?!.*toevoegen)/ });
    expect(plus("Havermout")).toHaveAccessibleName(/^Havermout toevoegen, 60\sg$/);
    expect(plus("Pasta")).toBeInTheDocument();
    expect(plus("Koek")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /^Kwark toevoegen/ })).toBeNull();
    expect(screen.getByRole("button", { name: /^Kwark/ })).toBeInTheDocument();
  });

  it("'+' posts the item with its last amount to the picked meal (the clock's by default), says so with an undo, and the list keeps its order", async () => {
    const fetch = serve({ "GET /api/food/recent?limit=20": json({ items }), "POST /api/food/entries": () => json(entry({ id: 777, name: "Havermout", kcal: 225 }), 201) });
    panel();
    await screen.findByRole("button", { name: /^Havermout(?!.*toevoegen)/ });
    const order = () => Array.from(document.querySelectorAll(".fa-rowname")).map((n) => n.textContent);
    const before = order();
    await userEvent.click(plus("Havermout"));
    expect(await screen.findByText("Havermout toegevoegd bij ontbijt.")).toBeInTheDocument();
    expect(posts(fetch, "/api/food/entries")).toEqual([
      { date: "2026-12-01", slot: "BREAKFAST", source: "OFF", name: "Havermout", amount: 60, unit: "g", kcal: 225, proteinG: 8, carbsG: 38, fatG: 4, productCode: "8710400000001" },
    ]);
    expect(order()).toEqual(before);
    expect(fetch.calls().filter((c) => c.startsWith("GET /api/food/recent"))).toHaveLength(1);
    // the '+' keeps the focus: the result line did not take it
    expect(document.activeElement).not.toBe(screen.getByText("Havermout toegevoegd bij ontbijt.").closest("p"));
  });

  it("a recipe, an estimate-free QUICK item: the same POST shapes (MEALIE {recipeId, servings}, QUICK {name, kcal, macros})", async () => {
    const fetch = serve({ "GET /api/food/recent?limit=20": json({ items }), "POST /api/food/entries": () => json(entry({ id: 778, name: "x" }), 201) });
    panel();
    await screen.findByRole("button", { name: /^Pasta(?!.*toevoegen)/ });
    await userEvent.click(plus("Pasta"));
    await screen.findByText(/toegevoegd bij/); // one add at a time: the next '+' waits for this answer (#214)
    await userEvent.click(plus("Koek"));
    await waitFor(() => expect(posts(fetch, "/api/food/entries")).toHaveLength(2));
    expect(posts(fetch, "/api/food/entries")[0]).toMatchObject({ source: "MEALIE", recipeId: "r1", servings: 2, unit: "serving", amount: 2 });
    expect(posts(fetch, "/api/food/entries")[1]).toMatchObject({ source: "QUICK", name: "Koek", kcal: 150, amount: 1, unit: "serving", proteinG: null });
  });

  it("the undo deletes exactly that entry; the result line then says it is deleted", async () => {
    const fetch = serve({
      "GET /api/food/recent?limit=20": json({ items }),
      "POST /api/food/entries": () => json(entry({ id: 777, name: "Havermout" }), 201),
      "DELETE /api/food/entries/777": () => new Response(null, { status: 204 }),
    });
    panel();
    await screen.findByRole("button", { name: /^Havermout(?!.*toevoegen)/ });
    await userEvent.click(plus("Havermout"));
    await userEvent.click(await screen.findByRole("button", { name: "Ongedaan maken: Havermout" }));
    expect(await screen.findByText("Havermout verwijderd.")).toBeInTheDocument();
    expect(fetch.calls().filter((c) => c.startsWith("DELETE"))).toEqual(["DELETE /api/food/entries/777"]);
    expect(screen.queryByRole("button", { name: /^Ongedaan maken/ })).toBeNull();
  });

  it("another day, no meal picked: '+' posts nothing, shows 'Kies bij welke maaltijd dit hoort.' and moves the focus to the picker", async () => {
    const fetch = serve({ "GET /api/food/recent?limit=20": json({ items }) });
    panel(false);
    await screen.findByRole("button", { name: /^Havermout(?!.*toevoegen)/ });
    await userEvent.click(plus("Havermout"));
    expect(await screen.findByText("Kies bij welke maaltijd dit hoort.")).toBeInTheDocument();
    expect(posts(fetch, "/api/food/entries")).toEqual([]);
    expect(screen.getByRole("combobox", { name: /Maaltijd/ })).toHaveFocus();
    // after picking a meal the same '+' adds there
    await userEvent.selectOptions(screen.getByRole("combobox", { name: /Maaltijd/ }), "LUNCH");
    expect(screen.queryByText("Kies bij welke maaltijd dit hoort.")).toBeNull();
  });

  it("the row body still opens the amount step", async () => {
    serve({ "GET /api/food/recent?limit=20": json({ items }) });
    panel();
    await userEvent.click(await screen.findByRole("button", { name: /^Havermout(?!.*toevoegen)/ }));
    expect(await screen.findByLabelText("Hoeveelheid")).toHaveValue("60");
  });
});

describe("F20: review fixes (D75)", () => {
  it("recentInput sends the stored kcal and macros exactly (210.5 stays 210.5)", () => {
    const r = { name: "Soep", brand: null, source: "ESTIMATE", productCode: null, recipeId: null, amount: 1, unit: "serving", kcal: 210.5, proteinG: 7.25, carbsG: 20.5, fatG: 3.75, per100: null, portion: null, count: null } as unknown as FoodRecentItem;
    expect(recentInput(r, "2026-12-01", "LUNCH")).toMatchObject({ source: "ESTIMATE", kcal: 210.5, proteinG: 7.25, carbsG: 20.5, fatG: 3.75 });
    expect(recentInput({ ...r, source: "QUICK" } as FoodRecentItem, "2026-12-01", "LUNCH")).toMatchObject({ source: "QUICK", kcal: 210.5 });
  });

  it("the copy row stacks by the width of a wrapper it sits in, never by itself (jsdom class check, no layout engine)", () => {
    serve(page());
    const css = readFileSync(join(process.cwd(), "components/food/food.css"), "utf8");
    expect(css).toMatch(/\.fd-samebox\s*\{[^}]*container-type:\s*inline-size/);
    expect(css).not.toMatch(/\.fd-same\s*\{[^}]*container-type/);
    expect(css).toMatch(/@container \(max-width: 20em\)\s*\{\s*\.fd-same\s*\{/);
    const { container } = render(<ul><SameRowView row={{ slot: "BREAKFAST", entries: [yoghurt()], kcal: 180 }} busy={false} error={false} onCopy={() => undefined} /></ul>);
    const row = container.querySelector(".fd-same") as HTMLElement;
    expect(row.classList.contains("fd-samebox")).toBe(false);
    expect(row.parentElement?.classList.contains("fd-samebox")).toBe(true);
  });

  it("a reload (refresh announcement of food) reads yesterday again", async () => {
    let yest = [yoghurt()];
    const fetch = serve({ ...page(), [`GET /api/food?date=${YESTERDAY}`]: () => json(yesterdayWith(yest)) });
    render(<FoodView />);
    const row = (await screen.findByRole("button", { name: /^Ook vandaag/ })).closest("li") as HTMLElement;
    expect(plain(row.textContent)).toContain("Gisteren Griekse yoghurt 10%");
    expect(plain(row.textContent)).not.toContain("Granola");
    yest = [yoghurt(), granola()];
    act(() => announceRefresh(["food"]));
    await waitFor(() => expect(plain((screen.getByRole("button", { name: /^Ook vandaag/ }).closest("li") as HTMLElement).textContent)).toContain("Griekse yoghurt 10% en Granola"));
    expect(fetch.calls().filter((c) => c === `GET /api/food?date=${YESTERDAY}`)).toHaveLength(2);
  });

  it("wide layout: a page copy clears the docked panel's '+' undo (one undo at a time)", async () => {
    pageWidth(1200);
    serve({
      ...page(),
      "GET /api/food/recent?limit=20": json({ items: [{ name: "Havermout", brand: "Huismerk", source: "OFF", productCode: "8710400000001", recipeId: null, amount: 60, unit: "g", kcal: 225, proteinG: 8, carbsG: 38, fatG: 4, per100: null }] }),
      "POST /api/food/entries": () => json(entry({ id: 777, name: "Havermout" }), 201),
      "POST /api/food/days/2026-12-01/copy": () => json({ entries: copied }, 201),
    });
    render(<FoodView />);
    await userEvent.click(await screen.findByRole("radio", { name: "Zoeken" })); // F31.2: the docked panel opens on Beschrijven
    await userEvent.click(await screen.findByRole("button", { name: /^Havermout toevoegen/ }));
    expect(await screen.findByRole("button", { name: "Ongedaan maken: Havermout" })).toBeInTheDocument();
    await userEvent.click(await screen.findByRole("button", { name: /^Ook vandaag/ }));
    expect(await screen.findByRole("button", { name: "Ongedaan maken: Griekse yoghurt 10% en Granola" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Ongedaan maken: Havermout" })).toBeNull();
    expect(screen.getAllByRole("button", { name: /^Ongedaan maken/ })).toHaveLength(1);
  });
});
