import { NextRequest } from "next/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { POST, PUT } from "@/app/api/[...path]/route";

const SECRET = "FAKE-KEY-proxy-unique-93b1c7";

let consoleSpies: ReturnType<typeof vi.spyOn>[];

beforeEach(() => {
  process.env.BACKEND_URL = "http://backend:8080";
  consoleSpies = (["log", "info", "warn", "error", "debug"] as const).map((m) =>
    vi.spyOn(console, m).mockImplementation(() => {}),
  );
});
afterEach(() => vi.restoreAllMocks());

describe("proxy", () => {
  it("forwards Origin, sets X-Forwarded-Host to the browser host, and logs nothing", async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ state: "CONNECTED" }), {
        status: 200,
        headers: { "content-type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    const req = new NextRequest("http://localhost:3000/api/garmin/key", {
      method: "PUT",
      headers: {
        host: "localhost:3000",
        origin: "http://localhost:3000",
        "x-forwarded-host": "evil.example",
        "content-type": "application/json",
      },
      body: JSON.stringify({ apiKey: SECRET }),
    });
    const res = await PUT(req);

    expect(res.status).toBe(200);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [target, init] = fetchMock.mock.calls[0];
    expect(String(target)).toBe("http://backend:8080/api/garmin/key");
    const headers = init.headers as Headers;
    expect(headers.get("origin")).toBe("http://localhost:3000");
    expect(headers.get("x-forwarded-host")).toBe("localhost:3000");
    expect(headers.get("host")).toBeNull();
    expect(headers.get("content-type")).toBe("application/json");

    for (const spy of consoleSpies) {
      expect(spy).not.toHaveBeenCalled();
    }
  });

  it("passes every Set-Cookie of the backend through unchanged, still forwarding Origin and the host, without logging", async () => {
    const upstream = new Headers({ "content-type": "application/json" });
    upstream.append("set-cookie", "gc_session=tok-123; Max-Age=2592000; Path=/; HttpOnly; SameSite=Strict; Secure");
    upstream.append("set-cookie", "other=1; Path=/; Expires=Wed, 21 Oct 2026 07:28:00 GMT");
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204, headers: upstream }));
    vi.stubGlobal("fetch", fetchMock);
    const req = new NextRequest("http://localhost:3000/api/auth/login", {
      method: "POST",
      headers: { host: "app.example", origin: "https://app.example", "content-type": "application/json" },
      body: JSON.stringify({ username: "u", password: SECRET, client: "WEB" }),
    });
    const res = await POST(req);
    expect(res.status).toBe(204);
    expect(res.headers.getSetCookie()).toEqual([
      "gc_session=tok-123; Max-Age=2592000; Path=/; HttpOnly; SameSite=Strict; Secure",
      "other=1; Path=/; Expires=Wed, 21 Oct 2026 07:28:00 GMT",
    ]);
    const headers = fetchMock.mock.calls[0][1].headers as Headers;
    expect(headers.get("origin")).toBe("https://app.example");
    expect(headers.get("x-forwarded-host")).toBe("app.example");
    for (const spy of consoleSpies) expect(spy).not.toHaveBeenCalled();
  });

  it("passes Retry-After of a throttled login back to the client", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ code: "TOO_MANY_ATTEMPTS" }), {
          status: 429,
          headers: { "content-type": "application/problem+json", "retry-after": "540" },
        }),
      ),
    );
    const req = new NextRequest("http://localhost:3000/api/auth/login", {
      method: "POST",
      headers: { host: "localhost:3000", origin: "http://localhost:3000", "content-type": "application/json" },
      body: "{}",
    });
    const res = await POST(req);
    expect(res.status).toBe(429);
    expect(res.headers.get("retry-after")).toBe("540");
  });

  it("passes cache-control, nosniff and content-disposition of the admin screenshot through, and nothing else new", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response("jpeg", {
          status: 200,
          headers: {
            "content-type": "image/jpeg",
            "cache-control": "private, no-store",
            "x-content-type-options": "nosniff",
            "content-disposition": "inline",
            "x-internal": "secret",
          },
        }),
      ),
    );
    const { GET } = await import("@/app/api/[...path]/route");
    const req = new NextRequest("http://localhost:3000/api/admin/feedback/7/0b9e2f4c-1111-4222-8333-444455556666/screenshot", {
      headers: { host: "localhost:3000" },
    });
    const res = await GET(req);
    expect(res.headers.get("cache-control")).toBe("private, no-store");
    expect(res.headers.get("x-content-type-options")).toBe("nosniff");
    expect(res.headers.get("content-disposition")).toBe("inline");
    expect(res.headers.get("x-internal")).toBeNull();
  });

  it("does not log the body or headers when the backend is unreachable", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError(`boom ${SECRET}`)));
    const req = new NextRequest("http://localhost:3000/api/garmin/key", {
      method: "PUT",
      headers: { host: "localhost:3000", origin: "http://localhost:3000", "content-type": "application/json" },
      body: JSON.stringify({ apiKey: SECRET }),
    });
    const res = await PUT(req);
    expect(res.status).toBe(502);
    expect(await res.text()).not.toContain(SECRET);
    for (const spy of consoleSpies) {
      expect(JSON.stringify(spy.mock.calls)).not.toContain(SECRET);
      expect(spy).not.toHaveBeenCalled();
    }
  });
});
