import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import StatusPanel from "@/components/StatusPanel";

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
const connection = { state: "CONNECTED", source: "KEY_FILE", managedByEnvironment: false, keySetAt: "2026-11-01T10:00:00Z", expiresOn: "2027-02-01", daysUntilExpiry: 75, rejectedAt: null, rejectedReason: null };
const sync = { enabled: true, disabledReason: null, running: false, lastRun: null, streams: [{ stream: "SLEEP", oldestSyncedDate: "2026-05-01", newestSyncedDate: "2026-11-19", backfillComplete: true, lastAttemptAt: null, lastSuccessAt: null, lastError: null }] };

function stub(routes: Record<string, Response | Error>) {
  vi.stubGlobal("fetch", vi.fn(async (url: string) => {
    const r = routes[url];
    if (r === undefined) throw new Error(`unexpected fetch ${url}`);
    if (r instanceof Error) throw r;
    return r.clone();
  }));
}
afterEach(() => vi.restoreAllMocks());

describe("StatusPanel (Settings)", () => {
  it("v4 order: sync, the tables in ONE closed disclosure, the Garmin key, the destructive group last; no ink button", async () => {
    stub({ "/api/garmin/connection": json(connection), "/api/sync/status": json(sync), "/api/days?limit=14": json([]), "/api/activities?limit=20": json([]) });
    const { container } = render(<StatusPanel />);
    await screen.findByText(/^Garmin: connected/);
    await screen.findByText("Sync: enabled · idle");
    const headings = screen.getAllByRole("heading", { level: 2 }).map((h) => h.textContent);
    expect(headings).toEqual(["Sync", "Data", "Garmin connection"]);
    const danger = screen.getByRole("region", { name: "Remove the key" });
    expect(container.lastElementChild).toBe(danger);
    expect(within(danger).getByRole("button", { name: "Remove key" })).toBeInTheDocument();
    expect(container.querySelectorAll(".ui-btn")).toHaveLength(0);
    const details = container.querySelectorAll("details");
    expect(details).toHaveLength(1);
    expect(details[0]).not.toHaveAttribute("open");
    expect(within(details[0] as HTMLElement).getByText("Streams")).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "Sync now" })).toHaveLength(1);
  });

  it("unreachable backend: each section says so, with Retry", async () => {
    const down = new TypeError("fetch failed");
    stub({ "/api/garmin/connection": down, "/api/sync/status": down, "/api/days?limit=14": down, "/api/activities?limit=20": down });
    render(<StatusPanel />);
    const alerts = await screen.findAllByRole("alert");
    expect(alerts.length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByRole("button", { name: "Retry" }).length).toBeGreaterThanOrEqual(2);
  });

  it("Retry on the sync section refetches the sync status", async () => {
    let calls = 0;
    vi.stubGlobal("fetch", vi.fn(async (url: string) => {
      if (url === "/api/sync/status") {
        calls += 1;
        return calls === 1 ? json({ code: "X" }, 500) : json(sync);
      }
      return url === "/api/garmin/connection" ? json(connection) : json([]);
    }));
    render(<StatusPanel />);
    const retry = await screen.findByRole("button", { name: "Retry" });
    fireEvent.click(retry);
    await waitFor(() => expect(screen.getByText("Sync: enabled · idle")).toBeInTheDocument());
    expect(calls).toBe(2);
  });
});
