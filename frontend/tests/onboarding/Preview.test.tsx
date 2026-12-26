// ADR 0033 E63 (O5 fix round): the step-2 preview is a picture mounted only when the flow is two columns wide and fed by the
// flow; onboarding reads and writes share one counter; a write's 200 with show false closes the flow; one GET /api/functions
// on /welkom; Welkom ends with replace.
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { Welkom } from "@/components/onboarding/Welkom";
import { WelkomPreview, PREVIEW_PUSH } from "@/components/onboarding/WelkomPreview";
import { AppShell } from "@/components/ui/AppShell";
import type { FunctionsView } from "@/lib/api";
import { dictionaries } from "@/lib/i18n";
import { functionsEvidence } from "../functions/fixtures";
import { connection, json, profile, serve, weekResponse, workout } from "../week/fixtures";
import * as f from "../fixtures/status";
import { stubWidth } from "./ro";

const nav = vi.hoisted(() => {
  const replace = vi.fn();
  const push = vi.fn();
  return { pathname: "/welkom", replace, push, router: { replace, push } }; // a stable router, like Next's
});
vi.mock("next/navigation", () => ({
  useRouter: () => nav.router,
  usePathname: () => nav.pathname,
  useSearchParams: () => new URLSearchParams(),
}));

const O = dictionaries.en.onboarding.words;
const connected = (): FunctionsView => ({ ...functionsEvidence(), garminAnswer: "YES" });
const view = (step: string, show = true) => json({ show, step, completedAt: null, completedVia: null });
const base = (extra: Parameters<typeof serve>[0] = {}) => ({
  "GET /api/onboarding": view("FUNCTIONS"),
  "PUT /api/onboarding": view("COACH"),
  "POST /api/onboarding/finish": view("COACH", false),
  "GET /api/functions": json(connected()),
  "GET /api/coach/profile": json(profile({ weightDirection: null })),
  "GET /api/coach/connection": json(connection()),
  "GET /api/sync/status": json({ enabled: true, disabledReason: null, running: false, lastRun: null, streams: [], backfill: null }),
  ...extra,
});

describe("W2 the preview iframe is mounted only when two columns fit", () => {
  it.each([360, 899])("no iframe at a content width of %i px", async (w) => {
    stubWidth(w);
    nav.pathname = "/welkom";
    serve(base());
    const { container } = render(<Welkom />);
    await screen.findByRole("switch", { name: O["fn.food"] });
    expect(container.querySelector("iframe")).toBeNull();
    expect(document.querySelector(".ob-preview")).toBeNull();
  });

  it("an iframe of the preview at 900 px and wider", async () => {
    stubWidth(900);
    serve(base());
    render(<Welkom />);
    await screen.findByRole("switch", { name: O["fn.food"] });
    await waitFor(() => expect(document.querySelector("iframe")).toHaveAttribute("src", "/welkom/preview"));
  });

  it("with a browser text twice as big no iframe at 1100 px: the columns would not fit (#314)", async () => {
    document.documentElement.style.fontSize = "32px";
    try {
      stubWidth(1100);
      serve(base());
      render(<Welkom />);
      await screen.findByRole("switch", { name: O["fn.food"] });
      expect(document.querySelector("iframe")).toBeNull();
    } finally {
      document.documentElement.style.fontSize = "";
    }
  });

  it("a switch tap sends no GET /api/functions (the frame is fed, not re-read)", async () => {
    stubWidth(1200);
    const off = { ...connected(), food: { on: false, why: null } };
    const fetch = serve(base({ "PUT /api/functions/food": json(off) }));
    render(<Welkom />);
    const sw = await screen.findByRole("switch", { name: O["fn.food"] });
    const gets = () => fetch.calls().filter((c) => c === "GET /api/functions").length;
    const before = gets();
    await userEvent.click(sw);
    await screen.findByText(O["fn.done.food.off"]);
    expect(gets(), fetch.calls().join(", ")).toBe(before);
  });
});

describe("W2 the preview page reads nothing and polls nothing", () => {
  it("draws Vandaag only after the flow pushed its view, then no GET /api/functions or /api/sync/status", async () => {
    const fetch = serve({ "GET /api/status": json({}, 500), "GET /api/home": json({}, 500) });
    const { container } = render(<WelkomPreview />);
    expect(container.querySelector("[data-state]")).toBeNull();
    act(() => void window.dispatchEvent(new MessageEvent("message", { origin: window.location.origin, data: { type: PREVIEW_PUSH, functions: connected(), sync: null } })));
    await waitFor(() => expect(fetch.calls()).toContain("GET /api/status")); // TodayView mounted
    await new Promise((r) => setTimeout(r, 30));
    expect(fetch.calls()).not.toContain("GET /api/functions");
    expect(fetch.calls()).not.toContain("GET /api/sync/status");
  });

  it("ignores a message from another origin", async () => {
    serve({});
    const { container } = render(<WelkomPreview />);
    act(() => void window.dispatchEvent(new MessageEvent("message", { origin: "https://evil.example", data: { type: PREVIEW_PUSH, functions: connected(), sync: null } })));
    await new Promise((r) => setTimeout(r, 20));
    expect(container.querySelector("[data-state]")).toBeNull();
  });
});

describe("W10 the Gepland example row in the preview", () => {
  const push = (functions: FunctionsView) => act(() => void window.dispatchEvent(new MessageEvent("message", { origin: window.location.origin, data: { type: PREVIEW_PUSH, functions, sync: null } })));
  const routes = () => ({ "GET /api/status": json(f.learning), "GET /api/home": json(f.homeFor(f.learning)) });

  it("shows Walk · Easy with the Example caption while Weekplan is on and there is no plan", async () => {
    serve(routes());
    const { container } = render(<WelkomPreview />);
    push(connected());
    expect((await screen.findAllByText("Walk · Easy")).length).toBeGreaterThan(0); // Vandaag draws its fits twice (phone and wide)
    expect(container.querySelector(".v3-fit-cap")).toHaveTextContent(O["fn.example"]);
  });

  it("R21 (#53) draws today's real plan row, not the example, once today has one", async () => {
    serve({ ...routes(), "GET /api/week": json(weekResponse({ acceptedToday: [workout({ id: 82, kind: "BASKETBALL", title: "Basketbal", intensity: "HARD", start: "19:30", minutes: 90 })] })) });
    const { container } = render(<WelkomPreview />);
    push(connected());
    expect((await screen.findAllByText(/19:30/)).length).toBeGreaterThan(0);
    expect(screen.queryByText("Walk · Easy")).toBeNull();
    expect(container.querySelector(".v3-fit-cap")).toBeNull();
  });

  it("is not drawn when Weekplan is off", async () => {
    serve(routes());
    const { container } = render(<WelkomPreview />);
    push({ ...connected(), week: { on: false, why: null } });
    await screen.findAllByRole("heading", { level: 1 });
    expect(screen.queryByText("Walk · Easy")).toBeNull();
    expect(container.querySelector(".v3-fit-cap")).toBeNull();
  });
});

describe("W5 onboarding reads and writes share one counter", () => {
  it("a focus read sent before a step write never moves the person back", async () => {
    let serverStep = "GARMIN";
    let release: (() => void) | null = null;
    let reads = 0;
    const fetch = vi.fn((path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      if (path === "/api/onboarding" && method === "GET") {
        reads++;
        const step = serverStep; // what the server says when the read is sent
        if (reads === 1) return Promise.resolve(view(step));
        return new Promise<Response>((res) => (release = () => res(view(step)))); // the focus read hangs
      }
      if (path === "/api/onboarding" && method === "PUT") {
        serverStep = "FUNCTIONS";
        return Promise.resolve(view("FUNCTIONS"));
      }
      if (path === "/api/functions") return Promise.resolve(json(connected()));
      return Promise.resolve(json({}, 404));
    });
    vi.stubGlobal("fetch", fetch);
    render(<Welkom />);
    await screen.findByRole("heading", { level: 1, name: /Step 1 of 3/ });
    act(() => void window.dispatchEvent(new Event("focus"))); // read sent while the server still says GARMIN
    await userEvent.click(await screen.findByRole("button", { name: O["garmin.next"] }));
    await screen.findByRole("heading", { level: 1, name: /Step 2 of 3/ });
    await act(async () => release?.()); // the old answer lands last
    expect(screen.getByRole("heading", { level: 1 })).toHaveAccessibleName(/Step 2 of 3/);
  });

  it("a PUT 200 with show false closes the flow", async () => {
    serve(base({ "GET /api/onboarding": view("GARMIN"), "PUT /api/onboarding": view("FUNCTIONS", false) }));
    render(<Welkom />);
    await userEvent.click(await screen.findByRole("button", { name: O["garmin.next"] }));
    await waitFor(() => expect(nav.replace).toHaveBeenCalledWith("/"));
  });

  it("a PUT 200 with an odd body changes nothing", async () => {
    serve(base({ "GET /api/onboarding": view("GARMIN"), "PUT /api/onboarding": json({}) }));
    render(<Welkom />);
    await userEvent.click(await screen.findByRole("button", { name: O["garmin.next"] }));
    expect(await screen.findByRole("heading", { level: 1, name: /Step 2 of 3/ })).toBeInTheDocument();
  });
});

describe("W13 one GET /api/functions on /welkom, and Welkom ends with replace", () => {
  it("the shell and the flow together send one GET /api/functions at load", async () => {
    nav.pathname = "/welkom";
    const fetch = serve(base({ "GET /api/onboarding": view("WELCOME") }));
    render(
      <AppShell>
        <Welkom />
      </AppShell>,
    );
    await screen.findByRole("heading", { level: 1, name: O["welcome.title"] });
    await new Promise((r) => setTimeout(r, 30));
    expect(fetch.calls().filter((c) => c === "GET /api/functions")).toHaveLength(1);
  });

  it("Later leaves with replace, never push", async () => {
    nav.replace.mockReset();
    nav.push.mockReset();
    serve(base({ "GET /api/onboarding": view("WELCOME") }));
    render(<Welkom />);
    await userEvent.click(await screen.findByRole("button", { name: O["welcome.later"] }));
    await waitFor(() => expect(nav.replace).toHaveBeenCalledWith("/"));
    expect(nav.push).not.toHaveBeenCalled();
  });
});
