// ADR 0041 review W1: an untouched estimate field never scales micros, a recent ESTIMATE re-add carries its micros, a known 0 draws no sliver,
// the spoken sentence has plain spaces.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddPanel } from "@/components/food/AddPanel";
import { MicrosDay } from "@/components/food/Micros";
import type { FoodDay, FoodEstimate, FoodRecentItem } from "@/lib/api";
import { recentInput } from "@/lib/food";
import { setActiveLang } from "@/lib/i18n";
import { dictionaries } from "@/lib/i18n";
import { itemRows, makeMicrosWords } from "@/lib/micros";
import { json, plain, serve, type Routes } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

const DIR = resolve(__dirname, "../../../docs/adr/0041-fixtures");
const ZALM = { vitaminB12: 3.5, vitaminD: 11.0, phosphorus: 300, potassium: 450, selenium: 30, salt: 0.2 };
const NBSP = String.fromCharCode(0xa0);

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-13T18:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const odd = (): FoodEstimate => ({
  items: [{ name: "Zalm", amount: 125.55, unit: "g", kcal: 273.45, proteinG: 25, carbsG: 0, fatG: 17.5, product: null, portion: null, count: null, alcoholG: null, micros: ZALM }],
  dropped: 0,
  droppedNames: [],
  assumption: null,
});
const base = (extra: Routes = {}): Routes => ({
  "GET /api/coach/profile": json({ enabled: true, intakeDone: true }),
  "GET /api/coach/connection": json({ provider: "openai-compatible", providerName: "Google Gemini" }),
  "POST /api/food/estimate": json(odd()),
  "POST /api/food/entries": (body) => json({ ...(body as object), id: 1 }),
  ...extra,
});
const openList = async () => {
  const fetch = serve(base());
  render(<AddPanel date="2026-12-13" isToday planned={[]} docked={false} onChanged={() => undefined} onCancel={() => undefined} />);
  await userEvent.click(screen.getByRole("radio", { name: "Beschrijven" }));
  await userEvent.type(await screen.findByLabelText("Wat heb je gegeten?"), "zalm");
  await userEvent.click(screen.getByRole("button", { name: "Schat in" }));
  await screen.findByRole("heading", { name: "Schatting van de coach" });
  return fetch;
};
const posts = (fetch: ReturnType<typeof serve>) => fetch.mock.calls.filter((c) => c[0] === "/api/food/entries").map((c) => JSON.parse(String((c[1] as RequestInit).body)));

describe("untouched estimate fields never scale micros", () => {
  it("kcal 273.45 and amount 125.55 (shown rounded to one decimal) left alone: the block and the POST carry the micros exactly as received", async () => {
    const fetch = await openList();
    const li = document.querySelector(".fa-item") as HTMLElement;
    await userEvent.click(within(li).getByRole("button", { name: "Vitamines en mineralen · 6 bekend" }));
    expect(plain(within(li).getByTestId("micro-item-vitaminB12").textContent)).toContain("3,5 µg");
    expect(plain(within(li).getByTestId("micro-item-phosphorus").textContent)).toContain("300 mg");
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0].micros).toEqual(ZALM);
  });

  it("editing the kcal scales them; typing the opened text back restores them exactly", async () => {
    const fetch = await openList();
    await userEvent.click(screen.getByRole("button", { name: /^Aanpassen: Zalm/ }));
    const kcal = screen.getByLabelText("Calorieën (kcal)");
    const opened = (kcal as HTMLInputElement).value;
    await userEvent.clear(kcal);
    await userEvent.type(kcal, "290");
    await userEvent.click(screen.getByRole("button", { name: "Vitamines en mineralen · 6 bekend" }));
    expect(plain(screen.getByTestId("micro-item-phosphorus").textContent)).not.toContain("300 mg");
    await userEvent.clear(kcal);
    await userEvent.type(kcal, opened);
    expect(plain(screen.getByTestId("micro-item-phosphorus").textContent)).toContain("300 mg");
    await userEvent.click(screen.getByRole("button", { name: "1 toevoegen" }));
    await waitFor(() => expect(posts(fetch)).toHaveLength(1));
    expect(posts(fetch)[0].micros).toEqual(ZALM);
  });
});

describe("re-adding a recent item (Zoeken, nog eens)", () => {
  const recent = (over: Partial<FoodRecentItem> = {}): FoodRecentItem => ({ name: "Zalm", brand: null, source: "ESTIMATE", productCode: null, recipeId: null, amount: 125, unit: "g", kcal: 260, proteinG: 25, carbsG: 0, fatG: 17.5, per100: null, micros: ZALM, ...over });
  it("an ESTIMATE item sends its cleaned micros; none known or an empty object sends no key", () => {
    expect(recentInput(recent({ micros: { ...ZALM, nonsense: 5, iron: -1 } }), "2026-12-13", "DINNER")).toMatchObject({ source: "ESTIMATE", micros: ZALM });
    expect(recentInput(recent({ micros: null }), "2026-12-13", "DINNER")).not.toHaveProperty("micros");
    expect(recentInput(recent({ micros: {} }), "2026-12-13", "DINNER")).not.toHaveProperty("micros");
  });
  it("OFF is server-computed and every other source sends none", () => {
    expect(recentInput(recent({ source: "OFF", productCode: "871", micros: ZALM }), "2026-12-13", "DINNER")).not.toHaveProperty("micros");
    expect(recentInput(recent({ source: "QUICK", micros: ZALM }), "2026-12-13", "DINNER")).not.toHaveProperty("micros");
    expect(recentInput(recent({ source: "OWN", ownProductId: 3, micros: ZALM }), "2026-12-13", "DINNER")).not.toHaveProperty("micros");
  });
});

describe("a known 0 and the spoken sentence", () => {
  const day = (): FoodDay => JSON.parse(readFileSync(resolve(DIR, "food-day-partial.json"), "utf8")) as FoodDay;
  it("a known 0 draws an empty track (width 0, no sliver); a small value keeps its minimum", () => {
    const d = day();
    const nutrients = d.micros!.nutrients.map((n) => (n.id === "calcium" ? { ...n, amount: 0, percent: 0 } : n.id === "iron" ? { ...n, amount: 0.01, known: 1, percent: 0 } : n));
    render(<MicrosDay day={{ ...d, micros: { ...d.micros!, nutrients } }} />);
    expect(screen.getByTestId("micro-calcium").querySelector<HTMLElement>(".fd-micro-fill")?.style.width).toBe("0%");
    expect(screen.getByTestId("micro-iron").querySelector<HTMLElement>(".fd-micro-fill")?.style.width).toBe("2%");
  });
  it("the spoken sentences have no no-break space", () => {
    render(<MicrosDay day={day()} />);
    const spoken = Array.from(document.querySelectorAll(".ui-sr")).map((e) => e.textContent ?? "");
    expect(spoken.length).toBeGreaterThan(5);
    for (const s of spoken) expect(s).not.toContain(NBSP);
    const M = makeMicrosWords(dictionaries.nl);
    for (const r of itemRows({ vitaminD: 11, salt: 0.2 }, M)) expect(r.spoken).not.toContain(NBSP);
  });
});
