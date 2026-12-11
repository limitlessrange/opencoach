import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { BodyView } from "@/components/home/BodyView";
import { CheckInView } from "@/components/home/CheckInView";
import type { Body, FollowUp, Home } from "@/lib/api";
import { painFooter } from "@/lib/painCopy";
import { body, bodyEmpty, home, homeEmpty, openEdge } from "../fixtures/home";

const nav = vi.hoisted(() => ({ search: "", push: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: nav.push }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(nav.search),
}));

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
afterEach(() => {
  vi.unstubAllGlobals();
  nav.search = "";
  nav.push.mockClear();
});

const PARTS = ["lower-back", "gastrocnemius-left", "abs", "neck-back", "hip-flexor-left"];
const due: FollowUp[] = PARTS.map((part) => ({ ...body.followUps[0], part }));
const many: Home = { ...home, body: { ...body, followUps: due } };

function stub(handler: (method: string, path: string) => Response | Error) {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    const r = handler(init?.method ?? "GET", path);
    return r instanceof Error ? Promise.reject(r) : Promise.resolve(r);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}

describe("Check-in page (/check-in)", () => {
  it("is a sub-page of Today: '‹ Today' back link, the one h1, every due spot, no 'Show all'", async () => {
    stub(() => json(many));
    const { container } = render(<CheckInView />);
    expect(screen.getByRole("heading", { level: 1, name: "Check-in" })).toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("Reading your check-in");
    expect(await screen.findByText("5 spots to check")).toBeInTheDocument();
    const back = screen.getByRole("link", { name: /Today/ });
    expect(back).toHaveAttribute("href", "/");
    expect(back).toHaveTextContent("‹");
    expect(container.querySelectorAll(".ui-spots > li")).toHaveLength(6); // 5 spots + the "Yesterday: anything to add?" row
    expect(container.querySelectorAll(".ui-wide-only")).toHaveLength(0);
    expect(screen.queryByRole("button", { name: /Show all/ })).toBeNull();
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  });

  it("saves with the same one Save and re-reads once", async () => {
    const fn = stub((method) => (method === "PUT" ? json({ ...body, followUps: [] }) : json(many)));
    render(<CheckInView />);
    await screen.findByText("5 spots to check");
    fireEvent.click(within(screen.getByRole("group", { name: "All spots since yesterday" })).getByRole("radio", { name: "Same" }));
    fireEvent.click(screen.getByRole("button", { name: "Save check-in (5 answers)" }));
    expect(await screen.findByText("Saved. Today’s call is updated.")).toBeInTheDocument();
    expect(fn.mock.calls.filter(([, i]) => i?.method === "PUT")).toHaveLength(5);
    expect(fn.mock.calls.filter(([p, i]) => p === "/api/home" && !i?.method)).toHaveLength(2);
  });

  it.each([
    ["the backend is unreachable", new TypeError("down"), /Cannot reach the backend/],
    ["the server fails", json({ code: "X" }, 500), /Could not load your check-in/],
  ])("says so with Retry when %s", async (_n, failure, text) => {
    let fail = true;
    stub(() => (fail ? (failure as Response | Error) : json(homeEmpty)));
    render(<CheckInView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(text);
    fail = false;
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByText("No spots to check")).toBeInTheDocument();
  });
});

describe("Body page (/body)", () => {
  const rated: Body = { ...bodyEmpty, today: [{ part: "abs", kind: "SORE", severity: "MILD", answer: null, ratingTagActivityId: null, answerTagActivityId: null, updatedAt: "x" }] };

  it("is the Body side of the Journal tab (v2 §2) with the real BodyMap: figure, Marked list and all the parts as a list", async () => {
    stub(() => json(home));
    const { container } = render(<BodyView />);
    expect(screen.getByRole("heading", { level: 1, name: "Body" })).toBeInTheDocument();
    expect(await screen.findByRole("heading", { level: 2, name: "Mark a spot" })).toBeInTheDocument();
    const scope = screen.getByRole("group", { name: "Journal" });
    expect(within(scope).getByRole("link", { name: "Body" })).toHaveAttribute("aria-current", "page");
    expect(within(scope).getByRole("link", { name: "Journal" })).toHaveAttribute("href", "/journal");
    expect(screen.getByText("Marked")).toBeInTheDocument();
    expect(container.querySelector('[data-marked-part="lower-back"]')).not.toBeNull(); // the Marked list
    expect(screen.getByText(/All 70 body parts as a list/)).toBeInTheDocument();
    expect(container.querySelectorAll("[data-list-part]").length).toBeGreaterThanOrEqual(70);
    expect(screen.getAllByRole("heading", { level: 1 })).toHaveLength(1);
  });

  it("a rating PUTs, shows the returned body and re-reads /api/home quietly (never back to loading)", async () => {
    let put = false;
    const fn = stub((method) => {
      if (method === "PUT") {
        put = true;
        return json(rated);
      }
      return json(put ? { ...homeEmpty, body: rated } : homeEmpty);
    });
    const { container } = render(<BodyView />);
    await screen.findByText("Nothing marked. Feeling fine is worth knowing too.");
    fireEvent.click(container.querySelector('[data-list-part="abs"]')!);
    fireEvent.click(screen.getByRole("radio", { name: "Sore" }));
    fireEvent.click(screen.getByRole("button", { name: "Save" }));
    await waitFor(() => expect(fn).toHaveBeenCalledWith("/api/body/today/abs", expect.objectContaining({ method: "PUT" })));
    await waitFor(() => expect(container.querySelector('[data-marked-part="abs"]')).not.toBeNull()); // now in the Marked list
    await waitFor(() => expect(fn.mock.calls.filter(([p, i]) => p === "/api/home" && !i?.method)).toHaveLength(2));
    expect(screen.queryByText(/Reading your body/)).toBeNull();
  });

  // D81 section 3 (B17): Vandaag's "Er doet iets pijn" opens this map (?from=today); a saved rating returns to Vandaag.
  it("from Vandaag (?from=today) a saved rating returns to Vandaag; a plain visit stays on the map", async () => {
    for (const [search, expected] of [["from=today", ["/"]], ["", []]] as const) {
      nav.search = search;
      nav.push.mockClear();
      let put = false;
      const fn = stub((method) => {
        if (method === "PUT") {
          put = true;
          return json(rated);
        }
        return json(put ? { ...homeEmpty, body: rated } : homeEmpty);
      });
      const { container, unmount } = render(<BodyView />);
      await screen.findByText("Nothing marked. Feeling fine is worth knowing too.");
      fireEvent.click(container.querySelector('[data-list-part="abs"]')!);
      fireEvent.click(screen.getByRole("radio", { name: "Sore" }));
      fireEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() => expect(fn).toHaveBeenCalledWith("/api/body/today/abs", expect.objectContaining({ method: "PUT" })));
      await waitFor(() => expect(container.querySelector('[data-marked-part="abs"]')).not.toBeNull());
      expect(nav.push.mock.calls.map((c) => c[0])).toEqual(expected);
      unmount();
    }
  });

  it("Escape closes the picker without saving and gives focus back to the control that opened it", async () => {
    const fn = stub(() => json(homeEmpty));
    const { container } = render(<BodyView />);
    await screen.findByText("Nothing marked. Feeling fine is worth knowing too.");
    const trigger = container.querySelector<HTMLButtonElement>('[data-list-part="abs"]')!;
    trigger.closest("details")!.open = true;
    trigger.focus();
    fireEvent.click(trigger);
    const picker = screen.getByRole("group", { name: /Abs/ });
    fireEvent.keyDown(within(picker).getByRole("radio", { name: "Sore" }), { key: "Escape" });
    expect(screen.queryByRole("group", { name: /Abs/ })).toBeNull();
    await waitFor(() => expect(trigger).toHaveFocus());
    expect(fn.mock.calls.filter(([, i]) => i?.method === "PUT")).toHaveLength(0);
  });

  it("Escape from a Marked row returns to that row", async () => {
    stub(() => json(home));
    const { container } = render(<BodyView />);
    await screen.findByText("Marked");
    const marked = () => container.querySelector<HTMLButtonElement>('[data-marked-part="lower-back"]')!;
    marked().focus();
    fireEvent.click(marked());
    fireEvent.keyDown(screen.getByRole("radio", { name: "Sore" }), { key: "Escape" });
    await waitFor(() => expect(marked()).toHaveFocus()); // the row is a new element after the picker closed
  });

  it("shows the physio note with the footer once for a flagged part", async () => {
    stub(() => json({ ...home, body: { ...body, open: [...body.open, openEdge] } }));
    render(<BodyView />);
    expect(await screen.findByText(/Consider a physio or doctor/)).toBeInTheDocument();
    expect(screen.getAllByText(painFooter())).toHaveLength(1);
  });

  it("says so with Retry when the backend is unreachable", async () => {
    let fail = true;
    stub(() => (fail ? new TypeError("down") : json(home)));
    render(<BodyView />);
    expect(await screen.findByRole("alert")).toHaveTextContent(/Cannot reach the backend/);
    fail = false;
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("heading", { level: 2, name: "Mark a spot" })).toBeInTheDocument();
  });
});
