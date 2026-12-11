// N6 (notifications.md section 3.1, D82): the due spots under the feel block of a workout of today or yesterday.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { FeelBlock } from "@/components/workouts/FeelBlock";
import { SpotRows } from "@/components/status/Answers";
import { dueSpots } from "@/lib/dueSpots";
import type { Feel, Spot, Status } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { json, serve } from "../week/fixtures";
import { calf, knee, morning } from "../fixtures/status";

vi.mock("next/navigation", () => ({ useSearchParams: () => new URLSearchParams("") }));

const S = () => dictionaries.en.status;
const N = () => dictionaries.en.notify;
const TODAY = new Date(2026, 11, 2, 10, 0, 0);
const DATE = "2026-12-02";
const stored: Feel = { feel: "GOOD", note: null, updatedAt: "2026-12-02T10:00:00Z" };
const spot = (over: Partial<Spot>): Spot => ({ ...knee, since: "2026-12-01", answeredToday: false, ...over });
const status = (spots: Spot[]): Status => ({ ...morning, date: DATE, recovery: { ...morning.recovery, spots } });

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(TODAY);
});
afterEach(() => vi.useRealTimers());

const block = (props: { localDate?: string; initial?: Feel | null } = {}) =>
  render(<FeelBlock activityId={7} localDate={props.localDate ?? DATE} initial={props.initial ?? null} focus={false} />);
const spotLinks = () => screen.queryAllByRole("link").filter((a) => a.getAttribute("href")?.startsWith("/body/"));

describe("dueSpots (rules 1 and 2)", () => {
  it("a spot answered today or started today is not due", () => {
    const s = status([spot({ part: "a", answeredToday: true }), spot({ part: "b", since: DATE }), spot({ part: "c" })]);
    expect(dueSpots(s, DATE).map((x) => x.part)).toEqual(["c"]);
  });
  it("only a workout of today or yesterday carries the rows; the served order is kept", () => {
    const s = status([calf, knee].map((x) => ({ ...x, since: "2026-11-30" })));
    expect(dueSpots(s, "2026-12-01").map((x) => x.part)).toEqual([calf.part, knee.part]);
    expect(dueSpots(s, "2026-11-30")).toEqual([]);
    expect(dueSpots(s, "2026-12-03")).toEqual([]);
  });
});

describe("the due spot under the feel block", () => {
  it("shows in A and in B, linking to the spot page", async () => {
    serve({ "GET /api/status": json(status([spot({})])) });
    const { unmount } = block();
    await waitFor(() => expect(spotLinks()).toHaveLength(1));
    expect(spotLinks()[0]).toHaveAttribute("href", `/body/${knee.part}`);
    unmount();
    block({ initial: stored });
    await waitFor(() => expect(spotLinks()).toHaveLength(1));
    expect(spotLinks()[0]).toHaveAttribute("href", `/body/${knee.part}`);
  });

  it("no spot row while the feel is edited (C)", async () => {
    serve({ "GET /api/status": json(status([spot({})])) });
    block({ initial: stored });
    await waitFor(() => expect(spotLinks()).toHaveLength(1));
    await userEvent.setup().click(screen.getByRole("button", { name: new RegExp(N()["feel.title"]) }));
    expect(document.querySelector("[data-state='edit']")).not.toBeNull();
    expect(spotLinks()).toHaveLength(0);
  });

  it("no spot row on a workout older than yesterday, and no status read", async () => {
    const f = serve({ "GET /api/status": json(status([spot({})])) });
    block({ localDate: "2026-11-30", initial: stored });
    await new Promise((r) => setTimeout(r, 0));
    expect(spotLinks()).toHaveLength(0);
    expect(f.calls()).not.toContain("GET /api/status");
  });

  it("at most two spot rows and the en N andere row", async () => {
    serve({ "GET /api/status": json(status([spot({ part: "knee-left" }), spot({ part: "knee-right" }), spot({ part: "front-deltoid-right" })])) });
    block();
    await waitFor(() => expect(spotLinks()).toHaveLength(3)); // two rows + the "and 1 other" row
    expect(screen.getByText(/^and 1 other:/)).toBeInTheDocument();
  });

  it("the feel block never shows Er doet iets pijn", async () => {
    serve({ "GET /api/status": json(status([spot({})])) });
    block();
    await waitFor(() => expect(spotLinks()).toHaveLength(1));
    expect(screen.queryByText(S().spot.new)).toBeNull();
  });

  it("a failed status read shows no spot row and no error", async () => {
    const f = serve({ "GET /api/status": json({ code: "X" }, 500) });
    block();
    await waitFor(() => expect(f.calls()).toContain("GET /api/status"));
    expect(spotLinks()).toHaveLength(0);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("a failed read after a good one clears the rows instead of keeping a stale one", async () => {
    let reads = 0;
    serve({ "GET /api/status": () => (++reads === 1 ? json(status([spot({})])) : json({ code: "X" }, 500)) });
    block();
    await waitFor(() => expect(spotLinks()).toHaveLength(1));
    window.dispatchEvent(new Event("focus"));
    await waitFor(() => expect(spotLinks()).toHaveLength(0));
    expect(reads).toBe(2);
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("reads the status again on window focus", async () => {
    const f = serve({ "GET /api/status": json(status([])) });
    block();
    await waitFor(() => expect(f.calls()).toHaveLength(1));
    window.dispatchEvent(new Event("focus"));
    await waitFor(() => expect(f.calls().filter((c) => c === "GET /api/status")).toHaveLength(2));
  });
});

describe("Vandaag keeps its new-spot row", () => {
  it("SpotRows shows Er doet iets pijn by default and not with withNew false", () => {
    const { unmount } = render(<SpotRows spots={[knee]} />);
    expect(screen.getByText(S().spot.new)).toBeInTheDocument();
    unmount();
    render(<SpotRows spots={[knee]} withNew={false} />);
    expect(screen.queryByText(S().spot.new)).toBeNull();
    expect(within(screen.getByLabelText(S().strip.label)).getAllByRole("link")).toHaveLength(1);
  });
});
