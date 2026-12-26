// O5 web round 2 (docs/design/onboarding/o5-fixes.md V1-V12): Vandaag during the first sync (no fetch control, the ask keeps the
// ink, no "connect Garmin" note, NOT_IN_YET rows, date-only top line), the flow's preview (outline ask, no strip, no entrance),
// the failed strip's words, the order of Terug and the strip, the tick floor and the consent geometry.
import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { WeekStrip } from "@/components/onboarding/WeekStrip";
import { WelkomPreview, PREVIEW_PUSH } from "@/components/onboarding/WelkomPreview";
import { Welkom } from "@/components/onboarding/Welkom";
import { TodayView } from "@/components/status/TodayView";
import type { Backfill, FunctionsView, Status, SyncStatus } from "@/lib/api";
import { forgetGarminMode } from "@/lib/api";
import { resetFunctions } from "@/lib/functions";
import { dictionaries } from "@/lib/i18n";
import { stripState } from "@/lib/onboarding";
import { openToday } from "../ui/openToday";
import * as f from "../fixtures/status";
import { functionsAllOn, functionsPending } from "../functions/fixtures";
import { connection, json as wjson, profile, serve as wserve } from "../week/fixtures";
import { stubWidth } from "./ro";

const nav = vi.hoisted(() => ({ pathname: "/", replace: vi.fn(), push: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: nav.replace, push: nav.push }),
  usePathname: () => nav.pathname,
  useSearchParams: () => new URLSearchParams(),
}));

const O = dictionaries.en.onboarding.words;
const S = dictionaries.en.status;
const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
const bf = (over: Partial<Backfill> = {}): Backfill => ({ daysPlanned: 180, daysIn: 30, daysWithData: 3, normalNeeds: 14, complete: false, active: true, ...over });
const sync = (backfill: Backfill | null, over: Partial<SyncStatus> = {}): SyncStatus => ({ enabled: true, disabledReason: null, running: !!backfill?.active, lastRun: null, streams: [], backfill, ...over });
/** the contract's status-first-sync: night PENDING, never synced, nothing in yet */
const firstSyncStatus: Status = { ...f.nightPending, lastSyncedAt: null, learning: { active: true, day: 0, fullAt: 28 } };

beforeEach(() => {
  openToday();
  forgetGarminMode();
  resetFunctions();
  localStorage.clear();
});
afterEach(() => vi.unstubAllGlobals());

function serveToday(s: Status, fns: FunctionsView, backfill: Backfill | null) {
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string) =>
      Promise.resolve(
        path === "/api/status" ? json(s)
        : path === "/api/home" ? json(f.homeFor(s))
        : path === "/api/functions" ? json(fns)
        : path === "/api/sync/status" ? json(sync(backfill))
        : json({ code: "NOT_MOCKED" }, 404),
      ),
    ),
  );
}
const renderToday = async (s: Status, fns: FunctionsView, backfill: Backfill | null) => {
  serveToday(s, fns, backfill);
  const { refreshFunctions } = await import("@/lib/functions");
  await act(async () => void (await refreshFunctions()));
  const view = render(<TodayView />);
  await screen.findByRole("heading", { level: 1 });
  return view;
};

describe("V1 Vandaag during the first sync", () => {
  it("draws no fetch control or its hint, and the check-in ask keeps the ink", async () => {
    const { container } = await renderToday(firstSyncStatus, functionsAllOn(), bf());
    await waitFor(() => expect(container.querySelector(".ob-strip")).not.toBeNull());
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(O["today.first"]);
    expect(container.querySelector(".v3-fetch")).toBeNull();
    expect(screen.queryByText(S.fetch.hint)).toBeNull();
    // §13.5: the check-in card has no Primary in any state: the five words stand open
    expect(container.querySelector(".v4-check .ui-btn, .v4-check .ui-btn2")).toBeNull();
    expect(container.querySelectorAll(".v4-check [role=radio]")).toHaveLength(5);
  });

  it("without a first sync the strip holds the fetch control (the verdict draws none, #54 R22); the check-in card still has no button of its own", async () => {
    const { container } = await renderToday(firstSyncStatus, functionsAllOn(), null);
    await waitFor(() => expect(container.querySelector(".ob-strip")).not.toBeNull());
    expect(container.querySelector(".v3-fetch")).toBeNull();
    expect(container.querySelector(".v4-check .ui-btn, .v4-check .ui-btn2")).toBeNull();
    expect(container.querySelectorAll(".v4-check [role=radio]")).toHaveLength(5);
  });
});

describe("V2 the key note is for a missing key only", () => {
  it("a connected person in the first sync (lastSyncedAt null) sees no 'connect Garmin' banner", async () => {
    const { container } = await renderToday(firstSyncStatus, functionsAllOn(), bf());
    await waitFor(() => expect(container.querySelector(".ob-strip")).not.toBeNull());
    expect(container.querySelector(".v3-notes")).toBeNull();
    expect(container.querySelector(".ui-banner")).toBeNull();
  });

  it("a person without a key (PENDING) still gets it", async () => {
    const pendingStatus: Status = { ...firstSyncStatus, verdict: { ...firstSyncStatus.verdict, call: { ...firstSyncStatus.verdict.call, basis: "CHECKIN" } } };
    await renderToday(pendingStatus, functionsPending(), null);
    await waitFor(() => expect(document.querySelector(".v3-notes a")).toHaveAttribute("href", "/settings#garmin"));
  });
});

describe("V3 'what we already know' for a stream that has not arrived", () => {
  // ADR 0048 R36: before the first fetch it says "Not in yet"; after one "Comes with your sleep"
  it.each([
    ["before the first fetch", null, S.firstNight],
    ["after a fetch", "2026-11-22T06:12:00Z", S.notInYet],
  ])("NOT_IN_YET %s shows an empty bar and never 'works already'", async (_, lastSyncedAt, word) => {
    const { container } = await renderToday({ ...firstSyncStatus, lastSyncedAt }, functionsAllOn(), bf());
    const rows = Array.from(container.querySelectorAll(".v3-learn li"));
    const sleep = rows[0] as HTMLElement;
    expect(sleep).toHaveTextContent(word);
    expect((sleep.querySelector(".v3-bar i") as HTMLElement).style.width).toBe("0%");
    expect(rows[1]).toHaveTextContent(word);
    expect(rows[0]).not.toHaveTextContent(S.learnRows.sleepWorks);
  });
});

describe("V7 the top line while the first sync runs", () => {
  it("is the date only: no 'not fetched yet', no refresh", async () => {
    const { container } = await renderToday(firstSyncStatus, functionsAllOn(), bf());
    await waitFor(() => expect(container.querySelector(".ob-strip")).not.toBeNull());
    expect(container.querySelector(".v3-date .v4-date")).not.toBeNull();
    expect(container.querySelector(".v3-date")).not.toHaveTextContent(/Not fetched yet/);
    expect(container.querySelector(".v3-date button")).toBeNull();
  });
});

describe("V8 V9 V1 the flow's preview", () => {
  const push = (view: FunctionsView, s: SyncStatus | null) =>
    act(() => void window.dispatchEvent(new MessageEvent("message", { origin: window.location.origin, data: { type: PREVIEW_PUSH, functions: view, sync: s } })));
  const open = async () => {
    wserve({ "GET /api/status": wjson(firstSyncStatus), "GET /api/home": wjson(f.homeFor(firstSyncStatus)) });
    const view = render(<WelkomPreview />);
    push(functionsAllOn(), sync(bf()));
    await screen.findByRole("heading", { level: 1 });
    return view;
  };

  it("V8 draws no strip of its own (the column has the one)", async () => {
    const { container } = await open();
    expect(container.querySelector(".ob-strip")).toBeNull();
  });

  it("V9 neither writes nor consumes the entrance day, and plays no entrance", async () => {
    const { container } = await open();
    expect(localStorage.getItem("gc-verdict-day")).toBeNull();
    expect(container.querySelector(".v3-verdict")).not.toHaveAttribute("data-enter");
  });

  it("V1 the preview draws the same check-in card (the five words, no outline capsule any more) and no ink button", async () => {
    const { container } = await open();
    expect(container.querySelector(".v4-check .ui-btn, .v4-check .ui-btn2")).toBeNull();
    expect(container.querySelectorAll(".v4-check [role=radio]")).toHaveLength(5);
    expect(container.querySelector(".v3-btn")).toBeNull();
    expect(container.querySelector(".v3-fetch")).toBeNull();
  });
});

describe("V4 the failed strip says why, never the backend's text", () => {
  const failedStatus = sync(bf({ daysIn: 40 }), { running: false, lastRun: { id: 1, trigger: "MANUAL", status: "FAILED", startedAt: "2026-12-06T10:00:00Z", finishedAt: null, error: "Aborted at SLEEP: HTTP 500" } });
  const withKey = (state: string) =>
    wserve({ "GET /api/garmin/connection": wjson({ state, source: "KEY_FILE", managedByEnvironment: false, keySetAt: null, expiresOn: null, daysUntilExpiry: null, rejectedAt: null, rejectedReason: null }) });

  it("key INVALID: the key words and Connect (no retry); Connect goes to the key form in the flow", async () => {
    withKey("INVALID");
    let go = 0;
    render(<WeekStrip mode="CONNECTED" where="flow" status={failedStatus} onConnect={() => go++} />);
    expect(await screen.findByText(dictionaries.en.settings.connection.invalidKey)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: O["strip.retry"] })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: O["strip.connect"] }));
    expect(go).toBe(1);
  });

  it("key EXPIRED: the expired words; on Vandaag Connect is a link to /settings#garmin", async () => {
    withKey("EXPIRED");
    render(<WeekStrip mode="CONNECTED" where="today" status={failedStatus} />);
    expect(await screen.findByText(dictionaries.en.settings.connection.expiredKey)).toBeInTheDocument();
    expect(screen.getByRole("link", { name: O["strip.connect"] })).toHaveAttribute("href", "/settings#garmin");
  });

  it("any other failure: Vandaag's fetch-failed words and the retry, nothing from the backend", async () => {
    withKey("CONNECTED");
    const { container } = render(<WeekStrip mode="CONNECTED" where="flow" status={failedStatus} />);
    expect(await screen.findByText(S.fetch.failed)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: O["strip.retry"] })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: O["strip.connect"] })).toBeNull();
    expect(container.textContent).not.toContain("Aborted at SLEEP");
  });
});

describe("R3 NIT 3 the failed strip while the connection is unread or unreadable", () => {
  const failedStatus = sync(bf({ daysIn: 40 }), { running: false, lastRun: { id: 1, trigger: "MANUAL", status: "FAILED", startedAt: "2026-12-06T10:00:00Z", finishedAt: null, error: null } });

  it("offers no action while the read is still out", async () => {
    vi.stubGlobal("fetch", vi.fn(() => new Promise<Response>(() => undefined)));
    const { container } = render(<WeekStrip mode="CONNECTED" where="flow" status={failedStatus} onConnect={() => undefined} />);
    await new Promise((r) => setTimeout(r, 20));
    expect(container).toHaveTextContent(O["strip.failed"]);
    expect(container.querySelector("button, a")).toBeNull();
  });

  it("a failed read falls back to the general words and the retry", async () => {
    wserve({ "GET /api/garmin/connection": wjson({}, 500) });
    render(<WeekStrip mode="CONNECTED" where="flow" status={failedStatus} />);
    expect(await screen.findByRole("button", { name: O["strip.retry"] })).toBeInTheDocument();
    expect(screen.getByText(S.fetch.failed)).toBeInTheDocument();
  });
});

describe("R3 SHOULD 1 the PENDING preview points nowhere", () => {
  it("draws no 'connect Garmin' banner and no sync control, only the date", async () => {
    const pendingStatus: Status = { ...firstSyncStatus, verdict: { ...firstSyncStatus.verdict, call: { ...firstSyncStatus.verdict.call, basis: "CHECKIN" } } };
    wserve({ "GET /api/status": wjson(pendingStatus), "GET /api/home": wjson(f.homeFor(pendingStatus)) });
    const { container } = render(<WelkomPreview />);
    act(() => void window.dispatchEvent(new MessageEvent("message", { origin: window.location.origin, data: { type: PREVIEW_PUSH, functions: functionsPending(), sync: null } })));
    await screen.findByRole("heading", { level: 1 });
    expect(container.querySelector(".ui-banner")).toBeNull();
    expect(container.querySelector(".v3-date .v4-date")).not.toBeNull();
    expect(container.querySelector(".v3-date button")).toBeNull();
    expect(container.querySelector(".v3-date")).not.toHaveTextContent(/Not fetched yet/);
  });
});

describe("R3 css", () => {
  const read = (p: string) => readFileSync(resolve(__dirname, "../../components", p), "utf8");
  it("MUST 1: the preview page spans the shell grid and the aside keeps Vandaag's cap", () => {
    const css = read("onboarding/onboarding.css");
    expect(css).toMatch(/\[data-ob-preview\] \{ grid-column: 1 \/ -1;/);
    expect(css).toMatch(/\.ob-preview \{ max-width: 1240px; \}/);
  });
  it("SHOULD 2: the learn rows share one subgrid", () => {
    const css = read("status/status.css");
    expect(css).toMatch(/\.v3-learn \{[^}]*grid-template-columns: 112px minmax\(0, 1fr\) auto;/);
    expect(css).toMatch(/\.v3-learn li \{ grid-column: 1 \/ -1; display: grid; grid-template-columns: subgrid;/);
  });
  it("NIT 1: the coach's wait line closes the strip group", () => {
    expect(read("onboarding/strip.css")).toMatch(/\.v3-reading \{ margin: 0 0 var\(--sp-4\);/);
  });
});

describe("V12 ticks", () => {
  it("shows at least one filled tick once anything is in", () => {
    const s = stripState(O as never, { mode: "CONNECTED", backfill: bf({ daysIn: 3, daysWithData: 0 }), running: true, lastRun: null, where: "flow" });
    expect([s?.ticks, s?.filled]).toEqual([26, 1]);
    expect(stripState(O as never, { mode: "CONNECTED", backfill: bf({ daysIn: 0, daysWithData: 0 }), running: true, lastRun: null, where: "flow" })?.filled).toBe(0);
  });
});

describe("V5 Terug comes first, above the strip", () => {
  it("on step 2 the back button precedes the strip in the column", async () => {
    stubWidth(600);
    wserve({
      "GET /api/onboarding": wjson({ show: true, step: "FUNCTIONS", completedAt: null, completedVia: null }),
      "GET /api/functions": wjson(functionsAllOn()),
      "GET /api/sync/status": wjson(sync(bf())),
      "GET /api/coach/profile": wjson(profile({ weightDirection: null })),
      "GET /api/coach/connection": wjson(connection()),
    });
    const { container } = render(<Welkom />);
    await waitFor(() => expect(container.querySelector(".ob-strip")).not.toBeNull());
    const back = container.querySelector(".ob-back") as HTMLElement;
    const strip = container.querySelector(".ob-strip") as HTMLElement;
    expect(back.compareDocumentPosition(strip) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});

describe("V6 V10 V12 css", () => {
  const read = (p: string) => readFileSync(resolve(__dirname, "../../components", p), "utf8");
  it("the Vandaag strip adds no second gutter", () => {
    expect(read("onboarding/strip.css")).toMatch(/\.ob-strip\[data-where="today"\] \{ margin: 0 0 var\(--sp-4\); \}/);
  });
  it("the consent rows take the facts' geometry inside the flow", () => {
    const css = read("onboarding/onboarding.css");
    expect(css).toMatch(/\.ob-flow \.ch-optin-dl dt \{ flex: 0 0 9rem; \}/);
    expect(css).toMatch(/max-width: 480px\) \{ \.ob-flow \.ch-optin-dl dt \{ flex-basis: 100%; \}/);
  });
  it("the example caption is 12/14 ink3 and lives in status.css", () => {
    expect(read("status/status.css")).toMatch(/\.v3-fit-cap \{[^}]*font-size: var\(--fs-cap\);[^}]*line-height: 1\.2;[^}]*color: var\(--ink3\);/);
    expect(read("onboarding/onboarding.css")).not.toContain(".v3-fit-cap");
  });
});
