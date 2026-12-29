// ADR 0049 section 1.3 "A refused download in a browser": only GET /api/account/export/{ticket}, only when Accept names text/html.
import { NextRequest } from "next/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GET } from "@/app/api/[...path]/route";

const HTML = "text/html,application/xhtml+xml,*/*;q=0.8";
const problem = (status: number, code?: string) =>
  new Response(JSON.stringify(code ? { status, code } : { status }), { status, headers: { "content-type": "application/problem+json" } });
const req = (path: string, accept?: string) =>
  new NextRequest(`http://localhost:3000${path}`, { method: "GET", headers: { host: "localhost:3000", ...(accept ? { accept } : {}) } });

beforeEach(() => {
  process.env.BACKEND_URL = "http://backend:8080";
});
afterEach(() => vi.restoreAllMocks());

describe("a refused download in a browser", () => {
  for (const [status, code] of [
    [401, "UNAUTHENTICATED"],
    [404, "EXPORT_TICKET_GONE"],
    [409, "EXPORT_BUSY"],
    [500, undefined],
  ] as const) {
    it(`${status} ${code ?? "(no code)"} -> 303 back to the page with the code`, async () => {
      vi.stubGlobal("fetch", vi.fn().mockResolvedValue(problem(status, code)));
      const res = await GET(req("/api/account/export/tkt-1", HTML));
      expect(res.status).toBe(303);
      expect(res.headers.get("location")).toBe(`/settings/downloaden?failed=${code ?? "FAILED"}`);
    });
  }

  it("passes each Set-Cookie of a refusal on with the redirect, without logging, and leaves Allow out", async () => {
    const spies = (["log", "info", "warn", "error", "debug"] as const).map((m) => vi.spyOn(console, m).mockImplementation(() => {}));
    const headers = new Headers({ "content-type": "application/problem+json", allow: "POST" });
    const cookies = ["gc_session=; Max-Age=0; Path=/; HttpOnly", "other=1; Path=/; Expires=Wed, 21 Oct 2026 07:28:00 GMT"];
    for (const c of cookies) headers.append("set-cookie", c);
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: "UNAUTHENTICATED" }), { status: 401, headers })));
    const res = await GET(req("/api/account/export/tkt-1", HTML));
    expect(res.status).toBe(303);
    expect(res.headers.getSetCookie()).toEqual(cookies);
    expect(res.headers.get("allow")).toBeNull();
    for (const spy of spies) expect(spy).not.toHaveBeenCalled();
  });

  it("no backend -> 303 too", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("down")));
    const res = await GET(req("/api/account/export/tkt-1", HTML));
    expect(res.status).toBe(303);
    expect(res.headers.get("location")).toBe("/settings/downloaden?failed=FAILED");
  });

  it("a code that is not a plain code never reaches the address", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(problem(409, "x&evil=1")));
    const res = await GET(req("/api/account/export/tkt-1", HTML));
    expect(res.headers.get("location")).toBe("/settings/downloaden?failed=FAILED");
  });

  it("another client (no text/html in Accept) gets the refusal as it is", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(problem(409, "EXPORT_BUSY")));
    const res = await GET(req("/api/account/export/tkt-1", "application/json"));
    expect(res.status).toBe(409);
    expect((await res.json()).code).toBe("EXPORT_BUSY");
  });

  it("another path is not touched: a refusal elsewhere stays a refusal, also for a browser", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(problem(409, "EXPORT_BUSY")));
    expect((await GET(req("/api/account", HTML))).status).toBe(409);
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(problem(409, "EXPORT_BUSY")));
    expect((await GET(req("/api/account/export/tkt-1/extra", HTML))).status).toBe(409);
  });

  it("a good answer streams as it is with its headers, never read first", async () => {
    let pulled = 0;
    const body = new ReadableStream(
      {
        pull(c) {
          pulled++;
          c.enqueue(new TextEncoder().encode("PK"));
          c.close();
        },
      },
      { highWaterMark: 0 },
    );
    const upstream = new Response(body, {
      status: 200,
      headers: { "content-type": "application/zip", "content-disposition": 'attachment; filename="x.zip"', "cache-control": "private, no-store" },
    });
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(upstream));
    const res = await GET(req("/api/account/export/tkt-1", HTML));
    expect(res.status).toBe(200);
    expect(res.headers.get("content-disposition")).toBe('attachment; filename="x.zip"');
    expect(res.headers.get("content-type")).toBe("application/zip");
    expect(pulled).toBe(0); // the proxy did not read it
    expect(await res.text()).toBe("PK");
  });
});
