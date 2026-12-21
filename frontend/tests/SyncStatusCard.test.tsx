import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { SyncStatusCard } from "@/components/SyncStatusCard";
import { T } from "@/lib/i18n";
import type { SyncStatus } from "@/lib/api";

const base: SyncStatus = {
  enabled: true,
  disabledReason: null,
  running: false,
  lastRun: {
    id: 7,
    trigger: "MANUAL",
    status: "PARTIAL",
    startedAt: "2026-11-18T07:30:00Z",
    finishedAt: "2026-11-18T07:35:00Z",
    error: "rate limited",
  },
  streams: [],
};

function stubFetch(status: number, body?: unknown) {
  const fn = vi.fn().mockResolvedValue(
    new Response(body === undefined ? null : JSON.stringify(body), { status }),
  );
  vi.stubGlobal("fetch", fn);
  return fn;
}

describe("SyncStatusCard enum codes (R9)", () => {
  it("shows the last run trigger and status as words", () => {
    render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    expect(screen.getByText("Manual")).toBeInTheDocument();
    expect(screen.getByText("Partial")).toBeInTheDocument();
    expect(screen.queryByText("MANUAL")).not.toBeInTheDocument();
    expect(screen.queryByText("PARTIAL")).not.toBeInTheDocument();
  });
});

describe("SyncStatusCard states", () => {
  it("disabled: shows the reason and hint", () => {
    render(
      <SyncStatusCard
        status={{ ...base, enabled: false, disabledReason: "No API key configured" }}
        onTriggered={() => {}}
      />,
    );
    expect(screen.getByText("Sync: disabled · idle")).toBeInTheDocument();
    expect(screen.getByRole("alert")).toHaveTextContent("No API key configured");
    expect(screen.getByText(T().settings.sync.disabledHint)).toBeInTheDocument();
  });

  it("enabled and idle: shows last run and an active button", () => {
    render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    expect(screen.getByText("Sync: enabled · idle")).toBeInTheDocument();
    expect(screen.getByText("Manual")).toBeInTheDocument();
    expect(screen.getByText("Partial")).toBeInTheDocument();
    expect(screen.getByText("rate limited")).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Sync now" })).toBeEnabled();
  });

  it("running: disables the button", () => {
    render(<SyncStatusCard status={{ ...base, running: true }} onTriggered={() => {}} />);
    expect(screen.getByText("Sync: enabled · running")).toBeInTheDocument();
    expect(screen.getByRole("button")).toBeDisabled();
  });

  it("no last run: shows an empty state and dashes", () => {
    render(<SyncStatusCard status={{ ...base, lastRun: null }} onTriggered={() => {}} />);
    expect(screen.getByText("No sync has run yet.")).toBeInTheDocument();
  });
});

describe("Sync now button", () => {
  it("202: POSTs, shows a message and notifies the parent", async () => {
    const fetchMock = stubFetch(202, { result: "STARTED" });
    const onTriggered = vi.fn();
    render(<SyncStatusCard status={base} onTriggered={onTriggered} />);
    fireEvent.click(screen.getByRole("button", { name: "Sync now" }));
    expect(await screen.findByText("Sync started.")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith("/api/sync", { method: "POST" });
    expect(onTriggered).toHaveBeenCalledTimes(1);
  });

  it("disables the button while the request is in flight", async () => {
    let resolve!: (r: Response) => void;
    vi.stubGlobal(
      "fetch",
      vi.fn().mockReturnValue(new Promise<Response>((r) => (resolve = r))),
    );
    render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    fireEvent.click(screen.getByRole("button", { name: "Sync now" }));
    expect(await screen.findByRole("button")).toBeDisabled();
    resolve(new Response(null, { status: 202 }));
    await waitFor(() => expect(screen.getByRole("button")).toBeEnabled());
  });

  it("409: says a sync is already running", async () => {
    stubFetch(409, { result: "ALREADY_RUNNING" });
    render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    fireEvent.click(screen.getByRole("button", { name: "Sync now" }));
    expect(await screen.findByText("A sync is already running.")).toBeInTheDocument();
  });

  it("503: shows the disabled reason", async () => {
    stubFetch(503, { result: "DISABLED", reason: "No API key" });
    render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    fireEvent.click(screen.getByRole("button", { name: "Sync now" }));
    expect(await screen.findByText("Sync is disabled: No API key")).toBeInTheDocument();
  });

  it("network failure: shows a friendly message", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("fetch failed")));
    render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    fireEvent.click(screen.getByRole("button", { name: "Sync now" }));
    expect(await screen.findByText(/Cannot reach the backend/)).toBeInTheDocument();
  });
});

describe("no pills; leading words", () => {
  it("renders no badge/pill element", () => {
    const { container } = render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    expect(container.querySelector('[class*="badge"], [class*="pill"]')).toBeNull();
  });

  it("disabled reason line leads with the word Problem, not only a colour", () => {
    render(
      <SyncStatusCard
        status={{ ...base, enabled: false, disabledReason: "No API key configured" }}
        onTriggered={() => {}}
      />,
    );
    expect(screen.getByRole("alert")).toHaveTextContent(/^Problem: No API key configured/);
  });

  it("ok and error outcomes lead with Done: / Problem:", async () => {
    stubFetch(202, { result: "STARTED" });
    const { unmount } = render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    fireEvent.click(screen.getByRole("button", { name: "Sync now" }));
    await screen.findByText("Sync started.");
    expect(screen.getByRole("status")).toHaveTextContent(/^Done: Sync started\./);
    unmount();
    stubFetch(503, { result: "DISABLED", reason: "No API key" });
    render(<SyncStatusCard status={base} onTriggered={() => {}} />);
    fireEvent.click(screen.getByRole("button", { name: "Sync now" }));
    await screen.findByText("Sync is disabled: No API key");
    expect(screen.getByRole("status")).toHaveTextContent(/^Problem: Sync is disabled/);
  });
});
