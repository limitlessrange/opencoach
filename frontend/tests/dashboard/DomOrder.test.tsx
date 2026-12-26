// #73 (WCAG 2.4.3): the Dagen page's DOM order is its drawn order at each width. Below 1100 px the drawn order is the phone order
// (readiness, charts, 14-night multiples, Jouw ochtend, metrics, trends, that day); from 1100 px two columns, each in that order.
// jsdom does no layout, so the order is read from the `day-oN` classes of the blocks: N is the phone position.
import { render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { DailyDashboard } from "@/components/dashboard/DailyDashboard";
import { COLS_QUERY } from "@/components/dashboard/OrderedCols";
import { dashboardOk } from "../fixtures/dashboard";
import { history, historyDays, isHistory } from "../fixtures/history";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => "/",
}));
vi.mock("next/headers", () => ({ cookies: async () => ({ get: () => ({ value: "en" }) }) }));

const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
afterEach(() => vi.unstubAllGlobals());

const media = (two: boolean) =>
  vi.stubGlobal("matchMedia", (q: string) => ({ matches: two && q === COLS_QUERY, media: q, addEventListener: () => {}, removeEventListener: () => {} }));
function serve() {
  vi.stubGlobal("fetch", vi.fn((path: string) => Promise.resolve(isHistory(path) ? json(history(historyDays(path))) : json({ ...dashboardOk, lastSyncedAt: "2026-11-19T07:31:02" }))));
}
const positions = (root: Element) => Array.from(root.querySelectorAll("[class*='day-o']")).map((el) => Number(/day-o(\d)/.exec(el.className)?.[1]));
const ascending = (xs: number[]) => xs.every((x, i) => i === 0 || xs[i - 1] <= x);

describe("Dagen: the DOM order is the drawn order", () => {
  it("below 1100 px: one column, the blocks in phone order 1 to 7", async () => {
    media(false);
    serve();
    const { container } = render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    await waitFor(() => expect(container.querySelector(".day-o3")).not.toBeNull()); // the history answer draws the multiples
    const cols = container.querySelector(".ui-cols") as HTMLElement;
    expect(cols).toHaveAttribute("data-cols", "1");
    expect(cols.querySelector(".ui-col")).toBeNull();
    const p = positions(cols);
    expect(p.length).toBeGreaterThanOrEqual(5);
    expect(ascending(p), p.join(",")).toBe(true);
  });

  it("from 1100 px: two columns, left = 1, 4, 7 and right = 2, 3, 5, 6, each in order", async () => {
    media(true);
    serve();
    const { container } = render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    await waitFor(() => expect(container.querySelector(".day-o3")).not.toBeNull());
    const cols = container.querySelector(".ui-cols") as HTMLElement;
    expect(cols).toHaveAttribute("data-cols", "2");
    const [left, right] = Array.from(cols.querySelectorAll(":scope > .ui-col"));
    const l = Array.from(new Set(positions(left)));
    const r = Array.from(new Set(positions(right)));
    // The fixture has no trends block (6) and no unsynced panel; whatever is drawn sits in its column, ascending.
    expect(l).toEqual([1, 4, 7]);
    expect(r.every((n) => [2, 3, 5, 6].includes(n)) && r.length >= 3 && ascending(r), r.join(",")).toBe(true);
  });
});
