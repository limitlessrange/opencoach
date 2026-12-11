// ADR 0033 section 3.3 and 10 (design D93, O4): the shell reads GET /api/functions once, hides the tabs, the header + and the
// routes of an off function, re-reads on focus, draws the last known set while it loads and shows everything for any non-200.
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "@/components/ui/AppShell";
import { GlobalActions } from "@/components/ui/GlobalActions";
import { dictionaries } from "@/lib/i18n";
import { json, problem, serve } from "../week/fixtures";
import { functionsAllOn, functionsOff, withOff } from "./fixtures";

const nav = vi.hoisted(() => ({ pathname: "/" }));
vi.mock("next/navigation", () => ({ usePathname: () => nav.pathname }));

const O = () => dictionaries.en.onboarding.words;
const tabs = () => Array.from(document.querySelectorAll("nav ul a")).map((a) => a.textContent);
const hrefs = () => Array.from(document.querySelectorAll("nav ul a")).map((a) => a.getAttribute("href"));
const current = () => screen.queryAllByRole("link").filter((l) => l.getAttribute("aria-current") === "page").map((l) => l.textContent);
const shell = () =>
  render(
    <AppShell>
      <main>page content</main>
    </AppShell>,
  );
const ready = async (fetch: ReturnType<typeof serve>) => waitFor(() => expect(fetch.calls()).toContain("GET /api/functions"));

beforeEach(() => {
  nav.pathname = "/";
});

describe("the tabs follow the switches (Vandaag · Coach · [Eten] · [Week] · Verloop)", () => {
  it("all on: five tabs in the fixed order", async () => {
    const fetch = serve({ "GET /api/functions": json(functionsAllOn()) });
    shell();
    await ready(fetch);
    expect(hrefs()).toEqual(["/", "/coach", "/food", "/week", "/verloop"]);
  });

  it("Eten off: four tabs without Eten, the phone bar divides by four", async () => {
    const fetch = serve({ "GET /api/functions": json(withOff("food")) });
    shell();
    await waitFor(() => expect(hrefs()).toEqual(["/", "/coach", "/week", "/verloop"]));
    expect(fetch.calls()).toContain("GET /api/functions");
    expect(document.querySelectorAll(".ui-tabs li")).toHaveLength(4); // .ui-tabs li { flex: 1 }: the width divides by the visible count
  });

  it("Weekplan off: four tabs without Week", async () => {
    serve({ "GET /api/functions": json(withOff("week")) });
    shell();
    await waitFor(() => expect(hrefs()).toEqual(["/", "/coach", "/food", "/verloop"]));
  });

  it("Weekplan and Eten off: three tabs, Coach still second, no placeholder", async () => {
    serve({ "GET /api/functions": json(functionsOff()) });
    shell();
    await waitFor(() => expect(hrefs()).toEqual(["/", "/coach", "/verloop"]));
    expect(tabs()).toEqual(["Today", "Coach", "Over time"]);
    expect(document.querySelectorAll(".ui-tabs li:empty")).toHaveLength(0);
    expect(screen.getByRole("link", { name: "Settings" })).toBeInTheDocument(); // Instellingen stays
  });

  it("Gewicht off hides no tab", async () => {
    const fetch = serve({ "GET /api/functions": json(withOff("weight")) });
    shell();
    await ready(fetch);
    expect(hrefs()).toEqual(["/", "/coach", "/food", "/week", "/verloop"]);
  });
});

describe("anything but a 200 hides nothing (section 9, compatibility)", () => {
  it.each([
    ["404 NOT_MOCKED / an older server", () => problem(404, "NOT_MOCKED")],
    ["500", () => problem(500, "X")],
    ["a network failure", () => new Error("offline")],
    ["a 200 that is not the contract", () => json({ garmin: "NONE" })],
  ])("%s: five tabs", async (_name, answer) => {
    const fetch = serve({ "GET /api/functions": answer() });
    shell();
    await ready(fetch);
    await act(async () => undefined);
    expect(hrefs()).toEqual(["/", "/coach", "/food", "/week", "/verloop"]);
  });

  it("a failed read after a good one shows everything again", async () => {
    let answer: Response | Error = json(functionsOff());
    serve({ "GET /api/functions": () => (answer instanceof Response ? answer.clone() : answer) });
    shell();
    await waitFor(() => expect(hrefs()).toEqual(["/", "/coach", "/verloop"]));
    answer = problem(500, "X");
    await act(async () => void window.dispatchEvent(new Event("focus")));
    await waitFor(() => expect(hrefs()).toEqual(["/", "/coach", "/food", "/week", "/verloop"]));
  });
});

describe("while the first read is open", () => {
  it("draws the last known set, never a missing Coach tab", async () => {
    document.cookie = "gc-fn=001"; // E57: week off, food off, weight on
    serve({ "GET /api/functions": () => new Promise<Response>(() => undefined) as unknown as Response });
    shell();
    expect(hrefs()).toEqual(["/", "/coach", "/verloop"]);
  });

  it("with nothing known draws all five tabs", () => {
    serve({ "GET /api/functions": () => new Promise<Response>(() => undefined) as unknown as Response });
    shell();
    expect(hrefs()).toEqual(["/", "/coach", "/food", "/week", "/verloop"]);
  });

  it("a cookie that is not three 0/1 characters counts as nothing known", () => {
    document.cookie = "gc-fn=1x1";
    serve({ "GET /api/functions": () => new Promise<Response>(() => undefined) as unknown as Response });
    shell();
    expect(hrefs()).toHaveLength(5);
  });

  it("remembers the answer for the next load in the gc-fn cookie (E57), not in localStorage", async () => {
    serve({ "GET /api/functions": json(functionsOff()) });
    shell();
    await waitFor(() => expect(hrefs()).toHaveLength(3));
    expect(document.cookie).toContain("gc-fn=001");
    expect(localStorage.getItem("garmincoach.functions")).toBeNull();
  });
});

describe("re-reads", () => {
  it("on window focus, and a switch made elsewhere shows at once", async () => {
    let view = functionsAllOn();
    const fetch = serve({ "GET /api/functions": () => json(view) });
    shell();
    await waitFor(() => expect(hrefs()).toHaveLength(5));
    view = withOff("food");
    fireEvent(window, new Event("focus"));
    await waitFor(() => expect(hrefs()).toEqual(["/", "/coach", "/week", "/verloop"]));
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(2);
  });

  it("the login page reads nothing", () => {
    nav.pathname = "/login";
    const fetch = serve({});
    shell();
    expect(fetch).not.toHaveBeenCalled();
  });
});

describe("the header +", () => {
  it("goes with Eten", async () => {
    serve({ "GET /api/functions": json(withOff("food")) });
    shell();
    render(<GlobalActions />);
    await waitFor(() => expect(hrefs()).not.toContain("/food"));
    expect(document.querySelector('a[href="/food/add"]')).toBeNull();
    expect(document.querySelector('a[href="/settings"].ui-setbtn')).not.toBeNull(); // Instellingen stays
  });

  it("is there with Eten on", async () => {
    const fetch = serve({ "GET /api/functions": json(functionsAllOn()) });
    shell();
    render(<GlobalActions />);
    await ready(fetch);
    expect(document.querySelector('a[href="/food/add"]')).not.toBeNull();
  });
});

describe("hidden routes (D93)", () => {
  it.each([
    ["/food", "food", "food"],
    ["/food/add", "food", "food"],
    ["/food/target", "food", "food"],
    ["/week", "week", "week"],
    ["/gewicht", "weight", "weight"],
  ] as const)("%s with %s off: the function's name, one line, the link to Functies, nothing of the page", async (path, off, fn) => {
    nav.pathname = path;
    serve({ "GET /api/functions": json(withOff(off)) });
    shell();
    expect(await screen.findByText(O()[`fn.hidden.${fn}`])).toBeInTheDocument();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(O()[`fn.${fn}`]);
    expect(screen.getByRole("link", { name: O()["fn.hidden.link"] })).toHaveAttribute("href", "/settings/functies");
    expect(document.querySelector(".ui-back")).toHaveAttribute("href", "/"); // back to Vandaag
    expect(screen.queryByText("page content")).not.toBeInTheDocument();
    expect(current()).toEqual([]); // no sidebar item is current
  });

  it("the same routes show their page with the function on", async () => {
    nav.pathname = "/food/add";
    const fetch = serve({ "GET /api/functions": json(functionsAllOn()) });
    shell();
    await ready(fetch);
    expect(screen.getByText("page content")).toBeInTheDocument();
    expect(screen.queryByText(O()["fn.hidden.food"])).not.toBeInTheDocument();
    expect(current()).toEqual(["Food"]);
  });

  it("another function's route is untouched (Eten off does not hide /week or /gewicht)", async () => {
    nav.pathname = "/gewicht";
    const fetch = serve({ "GET /api/functions": json(withOff("food")) });
    shell();
    await ready(fetch);
    expect(screen.getByText("page content")).toBeInTheDocument();
  });

  it("is never drawn on a non-200 (everything shows its page)", async () => {
    nav.pathname = "/week";
    const fetch = serve({ "GET /api/functions": problem(404, "NOT_MOCKED") });
    shell();
    await ready(fetch);
    expect(screen.getByText("page content")).toBeInTheDocument();
  });

  it("turning the function back on restores the page", async () => {
    nav.pathname = "/week";
    let view = withOff("week");
    serve({ "GET /api/functions": () => json(view) });
    shell();
    expect(await screen.findByText(O()["fn.hidden.week"])).toBeInTheDocument();
    view = functionsAllOn();
    fireEvent(window, new Event("focus"));
    expect(await screen.findByText("page content")).toBeInTheDocument();
  });
});
