import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { BodyView } from "@/components/home/BodyView";
import type { Body } from "@/lib/api";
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


function stub(handler: (method: string, path: string) => Response | Error) {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    const r = handler(init?.method ?? "GET", path);
    return r instanceof Error ? Promise.reject(r) : Promise.resolve(r);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}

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
    fireEvent.click(screen.getByRole("radio", { name: "Mild" }));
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
      fireEvent.click(screen.getByRole("radio", { name: "Mild" }));
      fireEvent.click(screen.getByRole("button", { name: "Save" }));
      await waitFor(() => expect(fn).toHaveBeenCalledWith("/api/body/today/abs", expect.objectContaining({ method: "PUT" })));
      await waitFor(() => expect(container.querySelector('[data-marked-part="abs"]')).not.toBeNull());
      expect(nav.push.mock.calls.map((c) => c[0])).toEqual(expected);
      unmount();
    }
  });

  // #210: one task with its own title and a way back, as the app's page; also while it loads and when it fails
  it("from Vandaag it is the page 'Something hurts' with a way back and no other tabs, a plain visit keeps Dagboek's bar", async () => {
    nav.search = "from=today";
    stub(() => json(homeEmpty));
    const { unmount } = render(<BodyView />);
    const check = () => {
      expect(screen.getByRole("heading", { level: 1, name: "Something hurts" })).toBeInTheDocument();
      expect(screen.getByRole("link", { name: /Today/ })).toHaveAttribute("href", "/");
      expect(document.querySelector(".ui-switch, .ui-switch4, .ui-seg")).toBeNull();
    };
    check();
    await screen.findByText("Nothing marked. Feeling fine is worth knowing too.");
    check();
    unmount();
    stub(() => new Error("down"));
    const failed = render(<BodyView />);
    await screen.findByRole("alert");
    check();
    failed.unmount();
    nav.search = "";
    stub(() => json(homeEmpty));
    render(<BodyView />);
    await screen.findByText("Nothing marked. Feeling fine is worth knowing too.");
    expect(screen.queryByRole("heading", { level: 1, name: "Something hurts" })).toBeNull();
    expect(document.querySelector(".ui-switch, .ui-switch4, .ui-seg")).not.toBeNull();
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
    expect(await screen.findByRole("alert")).toHaveTextContent(/Can't reach the server/);
    fail = false;
    fireEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("heading", { level: 2, name: "Mark a spot" })).toBeInTheDocument();
  });
});
