// The food batch, web half: the day's log state on Eten's own page (ADR 0022 F40), "could not look" (ADR 0029 P7), the portion that stays
// (#229) and the estimate that waits behind Snel (#232).
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { FoodView } from "@/components/food/FoodView";
import { clearDraft } from "@/components/food/addDraft";
import { resetPortionsCache } from "@/components/food/usePortions";
import type { FoodDay, FoodEstimate } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { day, empty, json, pageWidth, plain, planned, serve, type Routes } from "./fixtures";

const nav = vi.hoisted(() => ({ push: vi.fn(), params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: nav.push, replace: nav.push }),
  usePathname: () => "/food",
  useSearchParams: () => nav.params,
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  clearDraft();
  resetPortionsCache();
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-16T12:00:00") });
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const fixture = <T,>(name: string): T => JSON.parse(readFileSync(resolve(__dirname, `../../../docs/adr/0029-fixtures/${name}`), "utf8")) as T;
const wait = () => act(async () => void (await new Promise((r) => setTimeout(r, 30))));
const pending = () => {
  let release: (r: Response) => void = () => undefined;
  const promise = new Promise<Response>((r) => (release = r)) as never;
  return { promise, release: (r: Response) => release(r) };
};
const COACH: Routes = {
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
};
/** The nth answer of a route that is read again and again (the last one repeats). */
const inTurn = (...answers: Array<Response | (() => Response)>) => {
  let n = 0;
  return (() => {
    const a = answers[Math.min(n++, answers.length - 1)];
    return typeof a === "function" ? a() : a.clone();
  }) as never;
};

describe("Eten: the day's log state on its own page (ADR 0022 F40)", () => {
  const PAST = "2026-12-14";
  const past = (over: Partial<FoodDay> = {}) => day({ date: PAST, totals: { kcal: 900, proteinG: 40, carbsG: 80, fatG: 30 }, ...over });
  const URL_PAST = `GET /api/food?date=${PAST}`;
  const PUT_PAST = `PUT /api/food/days/${PAST}`;
  const show = async (routes: Routes) => {
    nav.params = new URLSearchParams(`date=${PAST}`);
    const fetch = serve(routes);
    const view = render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    return { fetch, ...view };
  };
  const puts = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => (c[1] as RequestInit | undefined)?.method === "PUT").map((c) => JSON.parse(String((c[1] as RequestInit).body)));
  const block = () => document.querySelector(".be-log");
  const tick = () => screen.getByRole("checkbox", { name: "Niet alles ingevuld" });

  it("LOW: the line and 'Ik heb alles ingevuld' right above the tick; the tap sends complete, reads the day again and says the new state", async () => {
    const { fetch } = await show({ [URL_PAST]: inTurn(json(past({ logStatus: "LOW" })), json(past({ logStatus: "CONFIRMED" }))), [PUT_PAST]: empty(204) });
    expect(plain(block()?.querySelector(".be-logline")?.textContent)).toBe("Je schreef 900 kcal op. Dat lijkt weinig voor een hele dag, dus deze dag telt niet mee.");
    expect(block()?.nextElementSibling).toBe(tick().closest(".fd-incomplete"));
    await userEvent.click(screen.getByRole("button", { name: "Ik heb alles ingevuld" }));
    expect(await screen.findByText("Je gaf aan dat alles erin staat.")).toBeInTheDocument();
    expect(puts(fetch)).toEqual([{ complete: true }]);
    expect(screen.getByRole("button", { name: "Er ontbreekt nog iets" })).toHaveFocus();
  });

  it("CONFIRMED: 'Er ontbreekt nog iets' sends incomplete; the line goes, the focus goes to the tick, which is on", async () => {
    const { fetch } = await show({
      [URL_PAST]: inTurn(json(past({ logStatus: "CONFIRMED" })), json(past({ logStatus: "MARKED", incomplete: true }))),
      [PUT_PAST]: empty(204),
    });
    await userEvent.click(screen.getByRole("button", { name: "Er ontbreekt nog iets" }));
    await waitFor(() => expect(block()).toBeNull());
    expect(puts(fetch)).toEqual([{ incomplete: true }]);
    expect(tick()).toBeChecked();
    expect(tick()).toHaveFocus();
  });

  it("MARKED, ENOUGH, null and an older server without the key: no line", async () => {
    for (const logStatus of ["MARKED", "ENOUGH", null, undefined] as const) {
      await show({ [URL_PAST]: json(past({ logStatus })) });
      expect(block()).toBeNull();
      cleanup();
    }
  });

  it("today never has the line, whatever the answer says", async () => {
    serve({ "GET /api/food": json(day({ logStatus: "LOW" })) });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    expect(block()).toBeNull();
  });

  it("a tap on the tick reads the day again, so the line follows", async () => {
    await show({ [URL_PAST]: inTurn(json(past({ logStatus: "LOW" })), json(past({ logStatus: "MARKED", incomplete: true }))), [PUT_PAST]: empty(204) });
    expect(block()).not.toBeNull();
    await userEvent.click(tick());
    await waitFor(() => expect(block()).toBeNull());
    expect(tick()).toBeChecked();
  });

  it("a failed save says so with 'Opnieuw', which sends the same again", async () => {
    let n = 0;
    const { fetch } = await show({ [URL_PAST]: json(past({ logStatus: "LOW" })), [PUT_PAST]: (() => (n++ === 0 ? json({}, 500) : empty(204))) as never });
    await userEvent.click(screen.getByRole("button", { name: "Ik heb alles ingevuld" }));
    expect(await screen.findByText("Niet opgeslagen.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    expect(puts(fetch)).toEqual([{ complete: true }, { complete: true }]);
  });

  it("a failed read after a stored answer says so, never 'Niet opgeslagen'; 'Opnieuw' only reads", async () => {
    const { fetch } = await show({
      [URL_PAST]: inTurn(json(past({ logStatus: "LOW" })), () => json({}, 500), json(past({ logStatus: "CONFIRMED" }))),
      [PUT_PAST]: empty(204),
    });
    await userEvent.click(screen.getByRole("button", { name: "Ik heb alles ingevuld" }));
    expect(await screen.findByText("Opgeslagen, maar de cijfers zijn nog niet bijgewerkt.")).toBeInTheDocument();
    expect(screen.queryByText("Niet opgeslagen.")).toBeNull();
    expect(screen.queryByText("Bijwerken lukte niet; je ziet de laatste stand.")).toBeNull(); // said once, at the button
    await userEvent.click(screen.getByRole("button", { name: "Opnieuw" }));
    expect(await screen.findByText("Je gaf aan dat alles erin staat.")).toBeInTheDocument();
    expect(puts(fetch)).toHaveLength(1);
  });

  it("a read that a newer one takes over waits for it: no false 'niet bijgewerkt'", async () => {
    const first = pending();
    let n = 0;
    await show({
      [URL_PAST]: (() => {
        n++;
        if (n === 2) return first.promise; // the read after the 204 hangs
        return json(past({ logStatus: n === 1 ? "LOW" : "CONFIRMED" }));
      }) as never,
      [PUT_PAST]: empty(204),
    });
    await userEvent.click(screen.getByRole("button", { name: "Ik heb alles ingevuld" }));
    await waitFor(() => expect(n).toBe(2));
    await userEvent.click(tick()); // its own read is newer
    first.release(json(past({ logStatus: "CONFIRMED" })));
    await wait();
    expect(screen.queryByText("Opgeslagen, maar de cijfers zijn nog niet bijgewerkt.")).toBeNull();
    expect(screen.getByText("Je gaf aan dat alles erin staat.")).toBeInTheDocument();
  });
});

async function estimate(result: FoodEstimate) {
  serve({ ...COACH, "POST /api/food/estimate": json(result), "POST /api/food/entries": (body) => json({ ...(body as object), id: 1 }) });
  render(<AddPanel date="2026-12-16" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
  await userEvent.click(screen.getByRole("radio", { name: "Beschrijven" }));
  await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "kipfilet");
  await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
  await screen.findByRole("heading", { name: "Schatting van de coach" });
}
const items = () => Array.from(document.querySelectorAll<HTMLElement>(".fa-item"));

describe("an estimate that could not look a product up (ADR 0029 P7)", () => {
  it("says so in the place and style of the doubt, without a verb; an item without the key says nothing", async () => {
    await estimate(fixture<FoodEstimate>("estimate-lookup-failed.json"));
    const [peanut, bread] = items();
    const line = peanut.querySelector(".fa-productline");
    expect(line).toHaveTextContent("Open Food Facts gaf geen antwoord. Dit is de schatting van de coach.");
    expect(line).toHaveAttribute("data-unsure");
    expect(within(peanut).queryByRole("button", { name: /product/ })).toBeNull();
    expect(bread.querySelector(".fa-productline")).toBeNull();
    expect(peanut.querySelector(".ui-sr")?.textContent).toContain("Open Food Facts gaf geen antwoord.");
  });
});

describe("the portion the person chose stays through a pick (#229)", () => {
  it("changing the kind and back keeps the size of one; another product does not bring its own", async () => {
    const result = fixture<FoodEstimate>("estimate-options.json");
    // the second product weighs another gram per slice than the item
    const other = result.items[1].options!.find((o) => o.product && o.portion)!;
    other.portion = { name: "plakje", grams: 25, ml: null };
    const before = result.items[1].portion!.grams;
    expect(before).not.toBe(25);
    await estimate(result);
    await userEvent.click(within(items()[1]).getByRole("button", { name: /^Aanpassen/ }));
    const kind = within(items()[1]).getByRole("combobox", { name: /portie/i });
    await userEvent.selectOptions(kind, "stuk");
    await userEvent.selectOptions(kind, "plakje");
    await userEvent.click(within(items()[1]).getByRole("button", { name: /^(Ander|Kies) product/ }));
    const list = within(items()[1]).getByRole("group", { name: "Welk product is het?" });
    await userEvent.click(within(list).getAllByRole("button")[result.items[1].options!.indexOf(other)]);
    expect(within(items()[1]).getByLabelText("Gewicht of inhoud per portie", { selector: "input" })).toHaveValue(String(before));
  });
});

describe("#232: an estimate that waits when a planned meal without calories opens Snel", () => {
  const PLANNED = day({ date: "2026-12-16", plannedMeals: [planned({ kcalPerServing: null, proteinPerServingG: null })] });
  const RESULT: FoodEstimate = { items: [{ name: "Kalkoenfilet", amount: 40, unit: "g", kcal: 44, proteinG: 9, carbsG: 0.4, fatG: 0.8, product: null, portion: null, count: null }], dropped: 0, assumption: null, droppedNames: [] };
  const meals = json({ meals: [{ id: 3, name: "Havermout", kcal: 300, proteinG: 10, carbsG: 40, fatG: 8, items: [], lastUsedAt: null }] });

  async function run(openMeals: boolean) {
    pageWidth(1200);
    const est = pending();
    serve({
      ...COACH,
      "GET /api/food": json(PLANNED),
      "GET /api/food/meals": meals,
      "POST /api/food/estimate": est.promise,
      "POST /api/food/entries": (body) => json({ ...(body as object), id: 9 }, 201),
    });
    render(<FoodView />);
    await screen.findByRole("heading", { level: 1 });
    const dock = () => within(screen.getByRole("complementary", { name: "Eten toevoegen" }));
    await userEvent.click(dock().getByRole("radio", { name: "Beschrijven" }));
    await userEvent.type(await dock().findByLabelText("Wat heb je gegeten?"), "kalkoenfilet");
    await userEvent.click(dock().getByRole("button", { name: "Schat in" }));
    if (openMeals) {
      await userEvent.click(await dock().findByRole("button", { name: /^Mijn maaltijden/ }));
      await dock().findByRole("heading", { level: 3, name: "Mijn maaltijden" });
    }
    est.release(json(RESULT));
    await wait();
    await userEvent.click(screen.getAllByRole("button", { name: "Gegeten: Linzensoep" })[0]);
    expect(dock().getByRole("radio", { name: "Snel" })).toBeChecked();
    await userEvent.type(dock().getByLabelText("Calorieën (kcal)"), "400");
    await userEvent.click(dock().getByRole("button", { name: "Toevoegen" }));
    expect(await dock().findByRole("heading", { name: "Schatting van de coach" })).toBeInTheDocument();
  }

  it("landed behind Mijn maaltijden: it comes back after the add", () => run(true));
  it("on screen: it comes back after the add", () => run(false));
});
