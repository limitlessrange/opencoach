// ADR 0033 section 4 / E18 on Vandaag: the first-sync strip, the headline and the coach's wait line while the first sync
// runs, and nothing of it for an existing user, PENDING or NONE. Plus the gate in the shell (an existing user never sees /welkom).
import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "@/components/ui/AppShell";
import { TodayView } from "@/components/status/TodayView";
import type { Backfill, FunctionsView, Status } from "@/lib/api";
import { forgetGarminMode } from "@/lib/api";
import { nav as authNav } from "@/lib/authRedirect";
import { resetFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { openToday } from "../ui/openToday";
import * as f from "../fixtures/status";
import { functionsAllOn, functionsNone, functionsPending } from "../functions/fixtures";

const nav = vi.hoisted(() => ({ pathname: "/", replace: vi.fn(), push: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: nav.push }),
  usePathname: () => nav.pathname,
  useSearchParams: () => new URLSearchParams(),
}));

const O = dictionaries.en.onboarding.words;
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const bf = (over: Partial<Backfill> = {}): Backfill => ({ daysPlanned: 180, daysIn: 30, daysWithData: 3, normalNeeds: 14, complete: false, active: true, ...over });
const syncStatus = (backfill: Backfill | null) => ({ enabled: true, disabledReason: null, running: !!backfill?.active, lastRun: null, streams: [], backfill });

/** The mode is only asked when the call came from the check-in alone (useToday), so PENDING / NONE need that basis. */
const checkinOnly: Status = { ...f.learning, verdict: { ...f.learning.verdict, call: { ...f.learning.verdict.call, basis: "CHECKIN" } } };
let served: Status = f.learning;

function serveToday(fns: FunctionsView, backfill: Backfill | null, onboarding: unknown = { show: false, step: "COACH", completedAt: null, completedVia: null }) {
  const fetch = vi.fn((path: string) => {
    const r =
      path === "/api/status" ? json(served)
      : path === "/api/home" ? json(f.homeFor(served))
      : path === "/api/functions" ? json(fns)
      : path === "/api/sync/status" ? json(syncStatus(backfill))
      : path === "/api/onboarding" ? json(onboarding)
      : json({ code: "NOT_MOCKED" }, 404);
    return Promise.resolve(r);
  });
  vi.stubGlobal("fetch", fetch);
  return fetch;
}

beforeEach(() => {
  openToday();
  forgetGarminMode();
  resetFunctions();
  nav.replace.mockReset();
  nav.push.mockReset();
  nav.pathname = "/";
  served = f.learning;
});
afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
});

const renderToday = async (fns: FunctionsView, backfill: Backfill | null) => {
  serveToday(fns, backfill);
  const { refreshFunctions } = await import("@/lib/functions");
  await act(async () => void (await refreshFunctions()));
  const view = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  return view;
};

describe("Vandaag during the first sync", () => {
  it("draws the strip, the first-advice headline and the coach's wait line (coach on)", async () => {
    const { container } = await renderToday(functionsAllOn(), bf());
    await waitFor(() => expect(container.querySelector(".ob-strip")).not.toBeNull());
    expect(container.querySelector(".ob-strip-line")).toHaveTextContent("Fetching · 30 of 180 days");
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(O["today.first"]);
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(O["today.firstDeck"]);
    expect(screen.getByText(O["today.coachReading"])).toBeInTheDocument();
  });

  it("the wait line is not drawn while the coach is off", async () => {
    await renderToday(functionsAllOn({ coach: { on: false } }), bf());
    await screen.findAllByText(O["today.first"], { exact: false });
    expect(screen.queryByText(O["today.coachReading"])).not.toBeInTheDocument();
  });

  it("the normal's days already known: the strip, but the usual headline", async () => {
    const { container } = await renderToday(functionsAllOn(), bf({ daysWithData: 20 }));
    await waitFor(() => expect(container.querySelector(".ob-strip")).not.toBeNull());
    expect(screen.getByRole("heading", { level: 1 })).not.toHaveTextContent(O["today.first"]);
  });

  it("an existing user (no active backfill): no strip, no first-advice headline, no wait line", async () => {
    const { container } = await renderToday(functionsAllOn(), bf({ active: false, complete: true, daysIn: 180, daysWithData: 120 }));
    await waitFor(() => expect(globalThis.fetch).toHaveBeenCalledWith("/api/sync/status", expect.anything()));
    expect(container.querySelector(".ob-strip")).toBeNull();
    expect(screen.getByRole("heading", { level: 1 })).not.toHaveTextContent(O["today.first"]);
    expect(screen.queryByText(O["today.coachReading"])).not.toBeInTheDocument();
  });

  it("an older server without backfill: nothing changes", async () => {
    const { container } = await renderToday(functionsAllOn(), null);
    expect(container.querySelector(".ob-strip")).toBeNull();
  });

  it("PENDING draws no strip on Vandaag (the no-key line is the flow's only) and NONE none at all", async () => {
    served = checkinOnly;
    const pending = await renderToday(functionsPending(), bf());
    expect(pending.container.querySelector(".ob-strip")).toBeNull();
    pending.unmount();
    forgetGarminMode();
    resetFunctions();
    const none = await renderToday(functionsNone(), bf());
    expect(none.container.querySelector(".ob-strip")).toBeNull();
  });
});

describe("the shell's gate to /welkom", () => {
  let seam: ReturnType<typeof vi.spyOn>;
  beforeEach(() => {
    seam = vi.spyOn(authNav, "to").mockImplementation(() => undefined);
  });
  afterEach(() => seam.mockRestore());

  const shell = () =>
    render(
      <AppShell>
        <main>content</main>
      </AppShell>,
    );

  it("an existing user (show false) is never sent to /welkom", async () => {
    const fetch = serveToday(functionsAllOn(), null, { show: false, step: "COACH", completedAt: "2026-12-01T09:00:00Z", completedVia: "DONE" });
    shell();
    await waitFor(() => expect(fetch.mock.calls.map((c) => c[0])).toContain("/api/onboarding"));
    await new Promise((r) => setTimeout(r, 20));
    expect(seam).not.toHaveBeenCalled();
  });

  it("a person the server says should see the flow is taken to /welkom", async () => {
    serveToday(functionsAllOn(), null, { show: true, step: "WELCOME", completedAt: null, completedVia: null });
    shell();
    await waitFor(() => expect(seam).toHaveBeenCalledWith("/welkom"));
  });

  it("a non-200 of GET /api/onboarding (an older server) is no flow", async () => {
    vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(json({ code: "NOT_FOUND" }, 404))));
    shell();
    await new Promise((r) => setTimeout(r, 20));
    expect(seam).not.toHaveBeenCalled();
  });

  it("on /welkom the shell is the flow: the inert nav without Settings, and the gate does not run again", async () => {
    nav.pathname = "/welkom";
    const fetch = serveToday(functionsAllOn(), null, { show: true, step: "WELCOME", completedAt: null, completedVia: null });
    const { container } = shell();
    expect(container.querySelector(".ob-shell")).not.toBeNull();
    expect(screen.queryByRole("navigation")).not.toBeInTheDocument();
    expect(screen.queryByText("Settings")).not.toBeInTheDocument();
    await new Promise((r) => setTimeout(r, 20));
    expect(fetch.mock.calls.map((c) => c[0])).not.toContain("/api/onboarding");
  });
});
