// ADR 0034 section 1.5 (E8a), ui-states.md "Reads, writes and polls": the display store with deferred answers out of order,
// a GET during a PUT, a failed PUT that sends one GET, a failed background GET that keeps the view; plus the shell's Energie
// tab and the six-tabs rule.
import { act, render, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell, sixTabs } from "@/components/ui/AppShell";
import { lastDisplayView, refreshDisplay, saveDisplay } from "@/lib/display";
import { json, problem, serve } from "../week/fixtures";
import { functionsAllOn } from "../functions/fixtures";
import type { FunctionsView } from "@/lib/api";

const nav = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({ usePathname: () => nav.pathname }));
beforeEach(() => {
  nav.pathname = "/";
});

const view = (largeText: boolean, start: "TODAY" | "ENERGY" = "TODAY") => ({ largeText, startScreen: start, storedStartScreen: start });

/** A fetch whose answers the test releases by hand, in any order. */
function deferred() {
  const pending: { method: string; path: string; body: unknown; release: (r: Response | Error) => void }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string, init?: RequestInit) =>
      new Promise<Response>((resolve, reject) => {
        pending.push({
          method: init?.method ?? "GET",
          path,
          body: init?.body ? JSON.parse(String(init.body)) : undefined,
          release: (r) => (r instanceof Error ? reject(r) : resolve(r.clone())),
        });
      }),
    ),
  );
  return pending;
}

describe("the display store", () => {
  it("answers out of order: an older GET never replaces a newer one", async () => {
    const pending = deferred();
    const first = refreshDisplay();
    // a second, separate read after the first finished would be newer; simulate with a PUT then a GET
    const put = saveDisplay({ largeText: true });
    await vi.waitFor(() => expect(pending).toHaveLength(2));
    pending[1].release(json(view(true))); // the PUT answers first
    await put;
    pending[0].release(json(view(false))); // the GET that was sent before the PUT answers last: old
    await first;
    expect(lastDisplayView()?.largeText).toBe(true);
    expect(document.documentElement.dataset.display).toBe("large");
  });

  it("a GET during a PUT: the answer of a read sent before the write never applies after it", async () => {
    const pending = deferred();
    const put = saveDisplay({ largeText: true });
    const read = refreshDisplay(); // sent while the PUT is in flight
    await vi.waitFor(() => expect(pending).toHaveLength(2));
    pending[1].release(json(view(false))); // the read (older state) answers first
    await read;
    pending[0].release(json(view(true)));
    await put;
    expect(lastDisplayView()?.largeText).toBe(true);
  });

  it("a caller that comes while a read is in flight joins it (one request)", async () => {
    const pending = deferred();
    const a = refreshDisplay();
    const b = refreshDisplay();
    expect(pending).toHaveLength(1);
    pending[0].release(json(view(false)));
    await Promise.all([a, b]);
  });

  it("a failed PUT changes nothing, sends one GET and rejects", async () => {
    const fetch = serve({ "PUT /api/display": problem(409, "ENERGY_OFF"), "GET /api/display": json(view(false)) });
    await expect(saveDisplay({ startScreen: "ENERGY" })).rejects.toMatchObject({ code: "ENERGY_OFF" });
    await waitFor(() => expect(fetch.calls()).toEqual(["PUT /api/display", "GET /api/display"]));
    expect(lastDisplayView()?.startScreen).toBe("TODAY");
  });

  it("a failed background GET keeps the last view", async () => {
    let answer: Response | Error = json(view(true));
    serve({ "GET /api/display": () => (answer instanceof Response ? answer.clone() : answer) });
    await refreshDisplay();
    expect(lastDisplayView()?.largeText).toBe(true);
    answer = new Error("offline");
    await refreshDisplay();
    expect(lastDisplayView()?.largeText).toBe(true);
    expect(document.documentElement.dataset.display).toBe("large");
  });

  it("a body that is not the contract is not applied", async () => {
    serve({ "GET /api/display": json({ largeText: "yes" }) });
    await refreshDisplay();
    expect(lastDisplayView()).toBeNull();
  });
});

const tabs = () => Array.from(document.querySelectorAll("nav ul li")).map((li) => [li.querySelector("a")?.getAttribute("href"), li.getAttribute("data-compact")]);
const shell = () =>
  render(
    <AppShell>
      <main>page content</main>
    </AppShell>,
  );
const energyOn = (over: Partial<FunctionsView> = {}) => functionsAllOn({ energy: { on: true, why: null, consent: "CURRENT" }, onCountAll: 5, ...over });

describe("the tabs", () => {
  it("the Energie tab shows only when the function is on", async () => {
    serve({ "GET /api/functions": json(functionsAllOn()), "GET /api/display": json(view(false)) });
    shell();
    await waitFor(() => expect(tabs().map((t) => t[0])).toEqual(["/", "/coach", "/food", "/week", "/verloop"]));
    expect(tabs().map((t) => t[0])).not.toContain("/energie");
    // switched on elsewhere: the shell re-reads on focus
    serve({ "GET /api/functions": json(energyOn({ food: { on: false, why: null }, onCount: 3 })), "GET /api/display": json(view(false)) });
    await act(async () => void window.dispatchEvent(new Event("focus")));
    await waitFor(() => expect(tabs().map((t) => t[0])).toContain("/energie"));
    expect(tabs().map((t) => t[0])).toEqual(["/", "/energie", "/coach", "/week", "/verloop"]);
  });

  it("six tabs on a narrow screen move Week to Vandaag's Gepland row: the Week tab is marked compact-off, Vandaag links to /week", async () => {
    serve({ "GET /api/functions": json(energyOn()), "GET /api/display": json(view(false)) });
    shell();
    await waitFor(() => expect(tabs()).toHaveLength(6));
    expect(tabs()).toEqual([
      ["/", null],
      ["/energie", null],
      ["/coach", null],
      ["/food", null],
      ["/week", "off"], // CSS hides it below 700 px; the Gepland row of Vandaag is its door there
      ["/verloop", null],
    ]);
  });

  it("with fewer than six tabs nothing is compact-off", () => {
    expect(sixTabs({ week: true, food: true, weight: true, energy: false })).toBe(false);
    expect(sixTabs({ week: true, food: false, weight: true, energy: true })).toBe(false);
    expect(sixTabs({ week: true, food: true, weight: false, energy: true })).toBe(true);
  });

  it("the start screen Energie puts the Energie tab first; Vandaag stays a tab", async () => {
    serve({ "GET /api/functions": json(energyOn()), "GET /api/display": json(view(false, "ENERGY")) });
    shell();
    await waitFor(() => expect(tabs()[0][0]).toBe("/energie"));
    expect(tabs().map((t) => t[0])).toContain("/");
  });
});
