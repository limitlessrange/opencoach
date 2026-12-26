// #73: crossing 1100 px (resize, rotation, window snap) redraws Dagen's blocks (one column <-> two). What the blocks hold must survive:
// the typed answer of "Jouw ochtend", a save under way, the focus on the edited field, and the chart history read.
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DailyDashboard } from "@/components/dashboard/DailyDashboard";
import { COLS_QUERY } from "@/components/dashboard/OrderedCols";
import { setActiveLang } from "@/lib/i18n";
import { checkinDone } from "../fixtures/checkin";
import { dashboardOk } from "../fixtures/dashboard";
import { history, historyDays, isHistory } from "../fixtures/history";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => "/",
}));

const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });

/** A matchMedia whose width can be changed: `cross(true)` is 1100 px and wider, fired as the browser's `change` event. */
function media() {
  let matches = false;
  const listeners = new Set<() => void>();
  vi.stubGlobal("matchMedia", (q: string) => ({
    get matches() {
      return q === COLS_QUERY && matches;
    },
    media: q,
    addEventListener: (_: string, l: () => void) => listeners.add(l),
    removeEventListener: (_: string, l: () => void) => listeners.delete(l),
  }));
  const cross = (two: boolean) =>
    act(() => {
      matches = two;
      listeners.forEach((l) => l());
    });
  return Object.assign(cross, { listening: () => listeners.size });
}

const day = { ...dashboardOk, checkin: null, lastSyncedAt: "2026-11-19T07:31:02" };
let release!: (r: Response) => void;
let historyReads = 0;
function serve() {
  historyReads = 0;
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string, init?: RequestInit) => {
      if (isHistory(path)) {
        historyReads++;
        return Promise.resolve(json(history(historyDays(path))));
      }
      if (init?.method === "PUT") return new Promise<Response>((r) => (release = r));
      return Promise.resolve(json(day));
    }),
  );
}

beforeEach(() => setActiveLang("en"));
afterEach(() => vi.unstubAllGlobals());

const energy = (n: string) => screen.getByRole("radio", { name: n });

describe("Dagen across 1100 px (#73)", () => {
  it("keeps the typed answer and the focus on it, and reads the history once", async () => {
    const cross = media();
    serve();
    const user = userEvent.setup();
    const { container } = render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    await waitFor(() => expect(container.querySelector(".day-o3")).not.toBeNull());
    expect(historyReads).toBe(1);
    await user.click(energy("4"));
    expect(energy("4")).toBeChecked();
    expect(energy("4")).toHaveFocus();

    await cross(true);
    expect(container.querySelector(".ui-cols")).toHaveAttribute("data-cols", "2");
    expect(energy("4")).toBeChecked();
    expect(energy("4")).toHaveFocus();
    await cross(false);
    expect(container.querySelector(".ui-cols")).toHaveAttribute("data-cols", "1");
    expect(energy("4")).toBeChecked();
    expect(energy("4")).toHaveFocus();
    expect(historyReads).toBe(1); // no read again, no loading flash
    expect(container.querySelector(".day-o3")).not.toBeNull();
  });

  it("listens to the width change while drawn and stops on unmount", async () => {
    const cross = media();
    serve();
    const { unmount } = render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    expect(cross.listening()).toBe(1);
    unmount();
    expect(cross.listening()).toBe(0);
  });

  it("a save under way when the width changes lands in the new layout", async () => {
    const cross = media();
    serve();
    const user = userEvent.setup();
    render(<DailyDashboard />);
    await screen.findByTestId("readiness-score");
    await user.click(energy("4"));
    await user.click(screen.getByRole("button", { name: "Save check-in" }));
    expect(screen.getByRole("button", { name: "Saving…" })).toBeInTheDocument();

    await cross(true);
    expect(screen.getByRole("button", { name: "Saving…" })).toBeInTheDocument(); // still saving, not a fresh form

    await act(async () => release(json({ ...checkinDone, date: dashboardOk.date, energy: 4 })));
    expect(await screen.findByText("Check-in saved.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Edit" })).toBeInTheDocument();
    expect(screen.queryByRole("radio")).not.toBeInTheDocument();
  });
});
