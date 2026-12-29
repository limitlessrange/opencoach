// ADR 0022 F40.3 (#237): a day of "Gegeten en verbrand" that says "niet volledig" or "niets opgeschreven" ends with the door to its day in
// Eten; Back comes back with that day open.
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { BurnedEaten } from "@/components/weight/BurnedEaten";
import { WeightView } from "@/components/weight/WeightView";
import type { TargetHistory } from "@/lib/api";
import { setActiveLang } from "@/lib/i18n";
import { day, json, pageWidth, serve } from "../food/fixtures";
import { profile, weight } from "../week/fixtures";
import { aDay } from "./burnedFixtures";

const nav = vi.hoisted(() => ({ params: new URLSearchParams() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn() }), usePathname: () => "/gewicht", useSearchParams: () => nav.params }));
vi.mock("next/link", () => ({
  default: ({ href, children, onClick, ...rest }: { href: string; children: React.ReactNode; onClick?: () => void }) => (
    <a
      href={href}
      {...rest}
      onClick={(e) => {
        e.preventDefault();
        onClick?.();
      }}
    >
      {children}
    </a>
  ),
}));

beforeEach(() => {
  setActiveLang("nl");
  nav.params = new URLSearchParams();
  pageWidth(390);
  window.history.replaceState(null, "", "/gewicht");
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

// today is Wednesday 2026-12-09. The 7th: not complete without a Garmin value; the 8th: nothing logged; 30 nov: not complete (previous week)
const history = (): TargetHistory => ({
  days: [
    aDay("2026-11-30", { complete: false, balanceKcal: null }),
    aDay("2026-12-07", { complete: false, balanceKcal: null, burnedKcal: null }),
    aDay("2026-12-08", { intakeKcal: null, complete: false, balanceKcal: null }),
    aDay("2026-12-09", { intakeKcal: null, complete: false, balanceKcal: null }),
  ],
  weeks: [
    { from: "2026-11-30", countedDays: 0, meanBalanceKcal: null },
    { from: "2026-12-07", countedDays: 0, meanBalanceKcal: null },
  ],
});
const log = { saving: null, busy: false, press: vi.fn(), clearFailure: vi.fn() };
const row = (date: string) => document.querySelector<HTMLButtonElement>(`button[data-date="${date}"]`);
const door = () => screen.queryByRole("link", { name: "Naar deze dag in Eten" });

describe("the door to the day in Eten", () => {
  it("'niet volledig' and 'niets opgeschreven' open and end with it, to that date", async () => {
    render(<BurnedEaten history={history()} toHeading={() => undefined} log={log} foodOn />);
    for (const date of ["2026-12-07", "2026-12-08"]) {
      await userEvent.click(row(date)!);
      const open = document.getElementById(row(date)!.getAttribute("aria-controls")!)!;
      expect(open.lastElementChild).toHaveAttribute("href", `/food?date=${date}`);
      await userEvent.click(row(date)!);
    }
  });

  it("never on today, and not while Eten is off", async () => {
    const view = render(<BurnedEaten history={history()} toHeading={() => undefined} log={log} foodOn />);
    await userEvent.click(row("2026-12-09")!);
    expect(door()).toBeNull();
    view.unmount();
    render(<BurnedEaten history={history()} toHeading={() => undefined} log={log} foodOn={false} />);
    // without the door the day without a Garmin value has nothing to open
    expect(row("2026-12-07")).toBeNull();
    await userEvent.click(row("2026-12-08")!);
    expect(door()).toBeNull();
  });

  const serveAll = () =>
    serve({ "GET /api/weight": json(weight()), "GET /api/coach/profile": json(profile()), "GET /api/food": json(day()), "GET /api/food/target/history?weeks=8": json(history()) });

  it("leaves the day on this history entry, and coming back shows its week with the day open", async () => {
    serveAll();
    render(<WeightView />);
    await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" });
    await userEvent.click(screen.getByRole("button", { name: "Een week terug" }));
    await userEvent.click(row("2026-11-30")!);
    await userEvent.click(door()!);
    expect(window.location.search).toBe("?day=2026-11-30");
    cleanup();

    // the browser's Back: the page comes again with that entry's address
    nav.params = new URLSearchParams(window.location.search);
    serveAll();
    render(<WeightView />);
    await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" });
    expect(row("2026-11-30")).toHaveAttribute("aria-expanded", "true");
    expect(window.location.search).toBe("");
  });

  it("a plain visit starts on the running week with every day closed", async () => {
    serveAll();
    render(<WeightView />);
    await screen.findByRole("heading", { level: 2, name: "Gegeten en verbrand" });
    expect(row("2026-11-30")).toBeNull();
    expect(row("2026-12-08")).toHaveAttribute("aria-expanded", "false");
  });
});
