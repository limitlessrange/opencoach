import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useFoodDay } from "@/components/food/useFoodDay";
import { useWeekPair, useWeekToday } from "@/components/week/useWeek";
import { announceRefresh, refreshRead } from "@/lib/refresh";
import { json, serve, weekResponse } from "./week/fixtures";

afterEach(() => vi.unstubAllGlobals());

function Probes() {
  const pair = useWeekPair();
  const today = useWeekToday();
  return (
    <>
      <p data-testid="pair">{pair.state.kind}</p>
      <p data-testid="today">{today.week ? "week" : "none"}</p>
    </>
  );
}

function FoodProbe() {
  const { state, refreshFailed } = useFoodDay(null);
  return (
    <>
      <p data-testid="food">{state.kind}</p>
      {refreshFailed && <p role="status">refresh failed</p>}
    </>
  );
}

describe("refresh layer", () => {
  it("one coach action re-reads each week once, however many hooks listen", async () => {
    const fetch = serve({ "GET /api/week": json(weekResponse()) });
    fetch.mockImplementation(async (path: string) => (path.startsWith("/api/week") ? json(weekResponse()) : json({}, 404)));
    render(<Probes />);
    await waitFor(() => expect(screen.getByTestId("pair")).toHaveTextContent("ready"));
    await waitFor(() => expect(screen.getByTestId("today")).toHaveTextContent("week"));
    fetch.mockClear();

    await act(async () => announceRefresh(["week"]));
    await waitFor(() => expect(fetch.mock.calls.length).toBeGreaterThan(0));
    await act(async () => {
      await new Promise((r) => setTimeout(r, 20));
    });

    const weekCalls = fetch.mock.calls.map((c) => c[0] as string).filter((p) => p.startsWith("/api/week"));
    expect(weekCalls.length).toBe(new Set(weekCalls).size);
    expect(weekCalls.filter((p) => p === "/api/week")).toHaveLength(1);
  });

  it("a failed refresh says so and keeps what is shown; the next good one clears it", async () => {
    let ok = true;
    const fetch = serve({});
    fetch.mockImplementation(async () => (ok ? json({ date: "2026-05-01" }) : new Response("{}", { status: 500 })));
    render(<FoodProbe />);
    await waitFor(() => expect(screen.getByTestId("food")).toHaveTextContent("ready"));
    expect(screen.queryByRole("status")).toBeNull();

    ok = false;
    await act(async () => announceRefresh(["food"]));
    expect(await screen.findByRole("status")).toHaveTextContent("refresh failed");
    expect(screen.getByTestId("food")).toHaveTextContent("ready");

    ok = true;
    await act(async () => announceRefresh(["food"]));
    await waitFor(() => expect(screen.queryByRole("status")).toBeNull());
  });

  it("a failed refresh on one day is not shown on another day, and a retry clears it", async () => {
    let ok = true;
    const fetch = serve({});
    fetch.mockImplementation(async () => (ok ? json({ date: "2026-05-01" }) : new Response("{}", { status: 500 })));
    function Days() {
      const [date, setDate] = useState<string | null>("2026-05-01");
      const { state, refreshFailed, retry } = useFoodDay(date);
      return (
        <>
          <p data-testid="food">{state.kind}</p>
          {refreshFailed && <p role="status">refresh failed</p>}
          <button onClick={() => setDate("2026-05-02")}>next day</button>
          <button onClick={retry}>retry</button>
        </>
      );
    }
    render(<Days />);
    await waitFor(() => expect(screen.getByTestId("food")).toHaveTextContent("ready"));
    ok = false;
    await act(async () => announceRefresh(["food"]));
    expect(await screen.findByRole("status")).toBeInTheDocument();

    // a retry that fails too keeps the day that is on screen and still says so (#280); one that lands clears it
    await userEvent.click(screen.getByRole("button", { name: "retry" }));
    expect(await screen.findByRole("status")).toBeInTheDocument();
    expect(screen.getByTestId("food")).toHaveTextContent("ready");
    ok = true;
    await userEvent.click(screen.getByRole("button", { name: "retry" }));
    await waitFor(() => expect(screen.queryByRole("status")).toBeNull());

    ok = false;
    await act(async () => announceRefresh(["food"]));
    ok = true;
    await userEvent.click(screen.getByRole("button", { name: "next day" }));
    await waitFor(() => expect(screen.getByTestId("food")).toHaveTextContent("ready"));
    expect(screen.queryByRole("status")).toBeNull();
  });

  it("refreshRead: the listeners of one announcement share one read; a later announcement starts a new one", async () => {
    const read = vi.fn(() => new Promise<number>((resolve) => setTimeout(() => resolve(1), 50)));
    const [a, b] = [refreshRead("k", read), refreshRead("k", read)];
    expect(a).toBe(b);
    await new Promise((r) => setTimeout(r, 5)); // the first read is still in flight, but its announcement is over
    const c = refreshRead("k", read);
    expect(c).not.toBe(a);
    expect(read).toHaveBeenCalledTimes(2);
    await Promise.all([a, c]);
  });
});
