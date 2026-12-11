import { render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FoodView } from "@/components/food/FoodView";
import { setActiveLang } from "@/lib/i18n";
import { weekLine } from "@/lib/food";
import { makeF } from "@/lib/foodWords";
import { dictionaries } from "@/lib/i18n";
import { day, json, plain, serve } from "./fixtures";

vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), usePathname: () => "/food", useSearchParams: () => new URLSearchParams() }));

beforeEach(() => {
  setActiveLang("nl");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-01T12:00:00") });
});
afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const OVER = { totals: { kcal: 2440, proteinG: 96, carbsG: 260, fatG: 90 }, remaining: { kcal: -190, proteinG: 48 } };
const line = async (weekBalance: object | null | undefined) => {
  serve({ "GET /api/food": json(day({ ...OVER, ...(weekBalance === undefined ? {} : { weekBalance: weekBalance as never }) })) });
  render(<FoodView />);
  await screen.findByRole("heading", { level: 1 });
  return screen.queryByTestId("week-balance");
};

describe("Eten: the 7-day line (ADR 0022 F23, D77 section 4)", () => {
  it("under: 'De laatste 7 dagen at je 1.060 kcal minder dan je dagdoelen samen.' with all 7 days there is no tail", async () => {
    const p = await line({ kcal: -1060, countedDays: 7, through: "2026-12-01" });
    expect(plain(p?.textContent)).toBe("De laatste 7 dagen at je 1.060 kcal minder dan je dagdoelen samen.");
  });

  it("over, with fewer than 7 counted days the tail follows before the full stop", async () => {
    const p = await line({ kcal: 380, countedDays: 6, through: "2026-12-01" });
    expect(plain(p?.textContent)).toBe("De laatste 7 dagen at je 380 kcal meer dan je dagdoelen samen (6 van de 7 dagen volledig ingevuld).");
  });

  it("|kcal| < 100 is 'ongeveer wat je dagdoelen samen waren', the boundary 100 is already over", async () => {
    expect(plain((await line({ kcal: -90, countedDays: 4, through: "2026-12-01" }))?.textContent)).toBe("De laatste 7 dagen at je ongeveer wat je dagdoelen samen waren (4 van de 7 dagen volledig ingevuld).");
  });

  it("it stands under the meter and before the macro line, as one plain sentence: no live region, no colour class", async () => {
    const p = await line({ kcal: -1060, countedDays: 7, through: "2026-12-01" });
    const meter = document.querySelector(".fd-meter") as HTMLElement;
    expect(meter.compareDocumentPosition(p as HTMLElement) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect((p as HTMLElement).nextElementSibling?.className).toContain("fd-macros");
    expect(p?.closest("[aria-live], [role=status], [role=alert]")).toBeNull();
    expect(p?.querySelector("b")?.textContent).toBe("7"); // numbers in ink, measured
  });

  it("weekBalance null or absent (an older server): no line", async () => {
    expect(await line(null)).toBeNull();
    document.body.innerHTML = "";
    expect(await line(undefined)).toBeNull();
  });

  it("weekLine in English, and the words never suggest eating less or making up for the day", () => {
    const f = makeF(dictionaries.en);
    expect(plain(weekLine(f, { kcal: -1060, countedDays: 5, through: "2026-12-01" }))).toBe("Over the last 7 days you ate 1.060 kcal less than your targets added up (5 of the 7 days fully logged).");
    expect(plain(weekLine(f, { kcal: 10, countedDays: 7, through: "2026-12-01" }))).toBe("Over the last 7 days you ate about what your targets added up to.");
    const all = Object.entries(dictionaries.nl.food.words).filter(([k]) => k.startsWith("food.week.")).map(([, v]) => v).join(" ");
    expect(all).not.toMatch(/inhalen|compenseer|goedmaken|op schema|goed bezig|minder eten/i);
  });
});
