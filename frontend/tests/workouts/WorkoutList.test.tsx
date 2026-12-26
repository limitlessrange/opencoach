import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { WorkoutList } from "@/components/workouts/WorkoutList";
import overview from "../fixtures/adr0015/strength-overview.json";
import { summary,workoutListEmpty, workoutListPage1, workoutListPage2 } from "../fixtures/workouts";

/** The workout rows: the list links, not the door to Kracht above the filters. */
// workout rows only: not the Kracht door and not the Verloop segments (ADR 0028 section 2)
const rows = () => screen.getAllByRole("link").filter((l) => /^\/workouts\/\d+$/.test(l.getAttribute("href") ?? ""));

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
/**
 * `fetch` for the list: the Kracht door reads /api/strength on its own (answered "nothing yet" here), so `fn` and its
 * call order stay the list's.
 */
const route = (fn: (path: string, init?: RequestInit) => unknown) =>
  vi.stubGlobal("fetch", (path: string, init?: RequestInit) =>
    path === "/api/strength"
      ? Promise.resolve(json({ advice: [], exercises: [] }))
      : path === "/api/functions"
        ? Promise.resolve(json({}, 404)) // an older server: CONNECTED (ADR 0033 section 9)
        : path === "/api/workouts/manual"
          ? Promise.resolve(json({ workouts: [] })) // the group "Zelf ingevoerd" is its own read
          : fn(path, init),
  );
const stub = (...r: (Response | Error)[]) => {
  const fn = vi.fn();
  for (const x of r) {
    if (x instanceof Error) fn.mockRejectedValueOnce(x);
    else fn.mockResolvedValueOnce(x);
  }
  route(fn);
  return fn;
};

describe("WorkoutList", () => {
  it("shows loading, then rows linking to the detail page", async () => {
    stub(json(workoutListPage1));
    render(<WorkoutList />);
    expect(screen.getByRole("status")).toHaveTextContent("Loading workouts");
    const link = await screen.findByRole("link", { name: /Basketball/ });
    expect(link).toHaveAttribute("href", "/workouts/1234567890");
    expect(link).toHaveTextContent("Wed 18 Nov");
    expect(link).not.toHaveTextContent("19:05"); // the start time is on the detail page, not the row
    expect(link).toHaveTextContent("no distance"); // null distance is an em dash, announced
    expect(link).toHaveTextContent("142");
  });

  it("shows 20 older by nextBefore and hides the button on the last page", async () => {
    const fn = stub(json(workoutListPage1), json(workoutListPage2));
    render(<WorkoutList />);
    await userEvent.click(await screen.findByRole("button", { name: "Show 20 older" }));
    await waitFor(() => expect(rows()).toHaveLength(2));
    expect(fn.mock.calls[1][0]).toBe("/api/workouts?before=2026-11-18T18%3A05%3A00Z_1234567890");
    expect(screen.queryByRole("button", { name: "Show 20 older" })).not.toBeInTheDocument();
    // null typeKey = Other, null stats = em dash
    const second = rows()[1];
    expect(second).toHaveTextContent("Other");
    expect(second).toHaveTextContent("—");
  });

  it("filters by type from `types`, refetches from the first page and replaces the rows", async () => {
    const running = {
      ...workoutListPage1,
      workouts: [{ ...summary, id: 42, name: "Morning run", typeKey: "running" }],
      nextBefore: null,
    };
    const fn = stub(json(workoutListPage1), json(running));
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    expect(screen.getByRole("button", { name: "Run", pressed: false })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "All", pressed: true })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Run" }));
    expect(await screen.findByRole("link", { name: /Morning run/ })).toHaveAttribute("href", "/workouts/42");
    expect(screen.queryByRole("link", { name: /Basketball/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Show 20 older" })).not.toBeInTheDocument();
    expect(fn.mock.calls[1][0]).toBe("/api/workouts?type=running");
  });

  it("does not stay stuck on Loading when the filter changes during a pending fetch", async () => {
    let resolveMore: (r: Response) => void = () => {};
    const pending = new Promise<Response>((r) => {
      resolveMore = r;
    });
    const running = { ...workoutListPage1, workouts: [{ ...summary, id: 42, name: "Morning run", typeKey: "running" }] };
    const fn = vi.fn();
    fn.mockResolvedValueOnce(json(workoutListPage1)).mockReturnValueOnce(pending).mockResolvedValueOnce(json(running));
    route(fn);
    render(<WorkoutList />);
    await userEvent.click(await screen.findByRole("button", { name: "Show 20 older" }));
    expect(screen.getByRole("button", { name: "Loading…" })).toBeDisabled();
    await userEvent.click(screen.getByRole("button", { name: "Run" }));
    expect(await screen.findByRole("link", { name: /Morning run/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Show 20 older" })).toBeEnabled();
    // the stale page arrives late and must not be appended to the filtered list
    resolveMore(json(workoutListPage2));
    await new Promise((r) => setTimeout(r, 0));
    expect(rows()).toHaveLength(1);
  });

  it("says so when a filter has no results and offers all types", async () => {
    stub(json(workoutListPage1), json({ ...workoutListEmpty, types: workoutListPage1.types }), json(workoutListPage1));
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    await userEvent.click(screen.getByRole("button", { name: "Run" }));
    expect(await screen.findByText("No Running workouts.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Show all types" }));
    expect(await screen.findByRole("link", { name: /Basketball/ })).toBeInTheDocument();
  });

  it("shows an empty list and no filter", async () => {
    stub(json(workoutListEmpty));
    render(<WorkoutList />);
    expect(await screen.findByText(/No workouts yet/)).toBeInTheDocument();
    expect(screen.queryByRole("group", { name: "Filter by type" })).not.toBeInTheDocument();
  });

  it("shows the unreachable card and retries", async () => {
    stub(new TypeError("down"), json(workoutListPage1));
    render(<WorkoutList />);
    expect(await screen.findByRole("alert")).toHaveTextContent("Can't reach the server");
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("link", { name: /Basketball/ })).toBeInTheDocument();
  });

  it("keeps the list and says so when loading more fails", async () => {
    stub(json(workoutListPage1), new TypeError("down"));
    render(<WorkoutList />);
    await userEvent.click(await screen.findByRole("button", { name: "Show 20 older" }));
    expect(await screen.findByText("Could not load more workouts.")).toBeInTheDocument();
    expect(rows()).toHaveLength(1);
  });
});

describe("WorkoutList cap and filter", () => {
  const many = (n: number, from = 1) =>
    Array.from({ length: n }, (_, i) => ({ ...summary, id: from + i, name: `Run ${from + i}`, typeKey: "running" }));

  it("caps the list at 20 rows and reveals 20 more already loaded without fetching", async () => {
    const fn = stub(json({ ...workoutListPage1, workouts: many(30), nextBefore: null }));
    render(<WorkoutList />);
    await screen.findAllByRole("link");
    expect(rows()).toHaveLength(20);
    await userEvent.click(screen.getByRole("button", { name: "Show 20 older" }));
    expect(rows()).toHaveLength(30);
    expect(screen.queryByRole("button", { name: "Show 20 older" })).not.toBeInTheDocument();
    expect(fn).toHaveBeenCalledTimes(1);
  });

  it("puts the 3 biggest types as buttons and the rest in a native More select that filters", async () => {
    const types = ["a", "b", "c", "d", "e"].map((typeKey, i) => ({ typeKey, count: 10 - i }));
    const fn = stub(json({ ...workoutListPage1, types }), json({ ...workoutListPage1, workouts: many(1, 77) }));
    render(<WorkoutList />);
    await screen.findByRole("link", { name: /Basketball/ });
    const group = screen.getByRole("group", { name: "Filter by type" });
    expect(within(group).getAllByRole("button").map((b) => b.textContent)).toEqual(["All", "A", "B", "C"]);
    await userEvent.selectOptions(within(group).getByLabelText("More types"), "e");
    await screen.findByRole("link", { name: /Run 77/ });
    expect(fn.mock.calls[1][0]).toBe("/api/workouts?type=e");
    expect(within(group).getByRole("button", { name: "E", pressed: true })).toBeInTheDocument();
  });

  describe("R24 (#56): the Kracht door counts the advice that is not a HOLD", () => {
    const strengthWith = (kinds: string[]) => {
      const one = (overview.advice as unknown as { kind: string }[])[0];
      vi.stubGlobal("fetch", (path: string) =>
        path === "/api/strength"
          ? Promise.resolve(json({ ...overview, advice: kinds.map((kind) => ({ ...one, kind })) }))
          : path === "/api/functions"
            ? Promise.resolve(json({}, 404))
            : path === "/api/workouts/manual"
              ? Promise.resolve(json({ workouts: [] }))
              : Promise.resolve(json(workoutListPage1)),
      );
    };
    const door = () => screen.findByRole("link", { name: /Strength|Kracht/ });

    it("two holds and one change: 1 suggestion open", async () => {
      strengthWith(["HOLD", "HOLD", "ADD_WEIGHT"]);
      render(<WorkoutList />);
      expect(await door()).toHaveTextContent("1 suggestion open");
    });

    it("only holds: 'No suggestion open'", async () => {
      strengthWith(["HOLD", "HOLD"]);
      render(<WorkoutList />);
      expect(await door()).toHaveTextContent("No suggestion open");
    });
  });
});
