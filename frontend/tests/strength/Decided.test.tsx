// ADR 0015 (2026-12-26): put a suggestion back that was marked done or dismissed.
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StrengthView } from "@/components/strength/StrengthView";
import type { Strength, StrengthAdvice, StrengthDecidedAdvice } from "@/lib/api";
import { fixtures, json, problem, stubFetch, writes } from "./helpers";

vi.mock("next/navigation", () => ({ usePathname: () => "/workouts/strength", useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }));

const [bench, goblet] = fixtures.overview.advice as [StrengthAdvice, StrengthAdvice];
const done: StrengthDecidedAdvice = { decision: "DONE", advice: bench };
const dismissed: StrengthDecidedAdvice = { decision: "DISMISSED", advice: goblet };
const body = (advice: StrengthAdvice[], decided?: StrengthDecidedAdvice[]): Strength => ({ advice, exercises: fixtures.overview.exercises, decided });

const show = async (s: Strength, onDelete: () => Response = () => json(body([bench, goblet], []))) => {
  const fn = stubFetch((method, path) => (method === "DELETE" ? onDelete() : path === "/api/strength" ? json(s) : undefined));
  render(<StrengthView />);
  await screen.findByRole("heading", { level: 2, name: "Suggestions" });
  return fn;
};
const toggle = () => screen.queryByRole("button", { name: /^Done or dismissed/ });
const open = () => fireEvent.click(toggle() as HTMLElement);
const blocks = () => Array.from(document.querySelectorAll<HTMLElement>(".kr-decided-list > li"));

describe("Strength: decided suggestions", () => {
  it("has no row without decided suggestions, and none when an older server leaves the field out", async () => {
    await show(body([bench], []));
    expect(toggle()).not.toBeInTheDocument();
  });

  it("an older server without the field: no row", async () => {
    await show(body([bench]));
    expect(toggle()).not.toBeInTheDocument();
  });

  it("is closed with the count, and opens to the three lines, what was tapped and only Put back", async () => {
    await show(body([], [done, dismissed]));
    expect(toggle()).toHaveTextContent("Done or dismissed (2)");
    expect(toggle()).toHaveAttribute("aria-expanded", "false");
    expect(blocks()).toHaveLength(0);

    open();

    expect(toggle()).toHaveAttribute("aria-expanded", "true");
    const [first, second] = blocks();
    expect(first).toHaveTextContent("Update ‘Kracht Blok 1 - Dag B’");
    expect(first).toHaveTextContent("Dumbbell bench press 18 → 20 kg");
    expect(first).toHaveTextContent("You tapped Updated"); // an UPDATE_WORKOUT button reads "Updated"
    expect(second).toHaveTextContent("You tapped Dismiss");
    expect(within(first).getAllByRole("button")).toHaveLength(1);
    expect(within(second).getByRole("button", { name: "Put back: goblet squat" })).toHaveTextContent("Put back");
  });

  it("a Done on another kind reads 'You tapped Done'", async () => {
    await show(body([], [{ decision: "DONE", advice: goblet }]));
    open();
    expect(blocks()[0]).toHaveTextContent("You tapped Done");
  });

  it("Put back sends DELETE, the suggestion is open again and its first line has the focus; the empty list is gone", async () => {
    const fn = await show(body([goblet], [done]));
    open();

    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));

    await waitFor(() => expect(toggle()).not.toBeInTheDocument());
    expect(writes(fn)).toEqual([["DELETE", `/api/strength/advice/${encodeURIComponent(bench.id)}`, undefined]]);
    expect(document.activeElement).toHaveTextContent("Update ‘Kracht Blok 1 - Dag B’");
    expect(document.activeElement).toHaveClass("kr-advice-head");
  });

  it("a suggestion dismissed on this page and put back shows in the open list again", async () => {
    const fn = stubFetch((method, path) => {
      if (method === "PUT") return json(body([goblet], [{ decision: "DISMISSED", advice: bench }]));
      if (method === "DELETE") return json(body([bench, goblet], []));
      return path === "/api/strength" ? json(body([bench, goblet], [])) : undefined;
    });
    render(<StrengthView />);
    fireEvent.click(await screen.findByRole("button", { name: "Dismiss: dumbbell bench press" }));
    await waitFor(() => expect(toggle()).toBeInTheDocument());
    open();

    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));

    expect(await screen.findByRole("button", { name: "Dismiss: dumbbell bench press" })).toBeInTheDocument();
    expect(writes(fn).map((w) => w[0])).toEqual(["PUT", "DELETE"]);
  });

  it("the list is closed again when it fills after it was emptied", async () => {
    stubFetch((method, path) => {
      if (method === "PUT") return json(body([goblet], [{ decision: "DISMISSED", advice: bench }]));
      if (method === "DELETE") return json(body([bench, goblet], []));
      return path === "/api/strength" ? json(body([goblet], [done])) : undefined;
    });
    render(<StrengthView />);
    await waitFor(() => expect(toggle()).toBeInTheDocument());
    open();
    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));
    await waitFor(() => expect(toggle()).not.toBeInTheDocument());

    fireEvent.click(screen.getByRole("button", { name: "Dismiss: dumbbell bench press" }));

    await waitFor(() => expect(toggle()).toBeInTheDocument());
    expect(toggle()).toHaveAttribute("aria-expanded", "false");
  });

  it("an answer without the suggestion in the open list leaves the focus on the disclosure", async () => {
    await show(body([], [done, dismissed]), () => json(body([], [dismissed])));
    open();

    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));

    await waitFor(() => expect(blocks()).toHaveLength(1));
    expect(document.activeElement).toBe(toggle());
  });

  it("an answer with neither list leaves the focus on the line that says there is no suggestion", async () => {
    await show(body([], [done]), () => json(body([], [])));
    open();

    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));

    await waitFor(() => expect(toggle()).not.toBeInTheDocument());
    expect(document.activeElement).toHaveClass("kr-none");
  });

  it("a second tap while the first is on its way sends nothing more", async () => {
    let answer: (r: Response) => void = () => undefined;
    const fn = vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === "DELETE") return new Promise<Response>((r) => (answer = r));
      return Promise.resolve(path === "/api/strength" ? json(body([goblet], [done])) : json({}, 404));
    });
    vi.stubGlobal("fetch", fn);
    render(<StrengthView />);
    await waitFor(() => expect(toggle()).toBeInTheDocument());
    open();
    const button = screen.getByRole("button", { name: "Put back: dumbbell bench press" });

    fireEvent.click(button);
    fireEvent.click(button);

    expect(writes(fn)).toHaveLength(1);
    answer(json(body([bench, goblet], [])));
    await waitFor(() => expect(toggle()).not.toBeInTheDocument());
  });

  it("an answer with other suggestions open, but not this one, leaves the focus on the first of them", async () => {
    await show(body([goblet], [done]), () => json(body([goblet], [])));
    open();

    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));

    await waitFor(() => expect(toggle()).not.toBeInTheDocument());
    expect(document.activeElement).toHaveClass("kr-advice-head");
  });

  it("a put back whose answer comes after that of a later tap reads the page again, so the suggestion is open", async () => {
    let answer: (r: Response) => void = () => {};
    let gets = 0;
    const fn = vi.fn((path: string, init?: RequestInit) => {
      if (init?.method === "DELETE") return new Promise<Response>((resolve) => (answer = resolve));
      if (init?.method === "PUT") return Promise.resolve(json(body([], [done, dismissed]))); // the server had this one first
      if (path === "/api/strength") return Promise.resolve(json(gets++ === 0 ? body([goblet], [done]) : body([bench], [dismissed])));
      return Promise.resolve(json({ code: "NOT_MOCKED" }, 404));
    });
    vi.stubGlobal("fetch", fn);
    render(<StrengthView />);
    await waitFor(() => expect(toggle()).toBeInTheDocument());
    open();

    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));
    fireEvent.click(screen.getByRole("button", { name: "Dismiss: goblet squat" }));
    await waitFor(() => expect(toggle()).toHaveTextContent("Done or dismissed (2)"));
    answer(json(body([bench, goblet], [])));

    expect(await screen.findByRole("button", { name: "Dismiss: dumbbell bench press" })).toBeInTheDocument();
    expect(toggle()).toHaveTextContent("Done or dismissed (1)");
  });

  it("a failed call keeps the block with 'Not saved · Retry', says it, and the retry sends it again", async () => {
    let n = 0;
    const fn = await show(body([goblet], [done]), () => (n++ === 0 ? problem(500, "BOOM") : json(body([bench, goblet], []))));
    open();

    fireEvent.click(screen.getByRole("button", { name: "Put back: dumbbell bench press" }));

    await waitFor(() => expect(blocks()[0]).toHaveTextContent("Not saved · Retry"));
    expect(screen.getAllByRole("status").map((s) => s.textContent)).toContain("Suggestion not saved. You can try again.");

    fireEvent.click(within(blocks()[0]).getByRole("button", { name: "Retry" }));

    await waitFor(() => expect(toggle()).not.toBeInTheDocument());
    expect(writes(fn)).toHaveLength(2);
  });
});
