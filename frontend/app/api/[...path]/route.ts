import type { NextRequest } from "next/server";

// Proxy /api/* to the backend. Done as a Route Handler (not next.config
// rewrites) because rewrites are evaluated at build time, while BACKEND_URL
// must be configurable when the container starts.
export const dynamic = "force-dynamic";

const DROPPED_REQUEST_HEADERS = ["host", "connection", "content-length", "transfer-encoding"];

const DOWNLOAD_PATH = /^\/api\/account\/export\/[^/]+$/;

/** The `code` of a refused download, only when it is a plain code (it ends up in an address); a body that is no JSON gives none. */
async function refusalCode(upstream: Response): Promise<string | null> {
  try {
    const code = ((await upstream.json()) as { code?: unknown }).code;
    return typeof code === "string" && /^[A-Z_]{1,40}$/.test(code) ? code : null;
  } catch {
    return null;
  }
}

const backToPage = (code: string | null, cookies: string[] = []): Response => {
  const headers = new Headers({ location: `/settings/downloaden?failed=${code ?? "FAILED"}`, "cache-control": "no-store" });
  // A session that ended must end in the browser too. `Allow` is left out on purpose: it speaks of the refused method, not of the page.
  for (const cookie of cookies) headers.append("set-cookie", cookie);
  return new Response(null, { status: 303, headers });
};

async function proxy(req: NextRequest): Promise<Response> {
  const backend = process.env.BACKEND_URL ?? "http://localhost:8080";
  const target = new URL(req.nextUrl.pathname + req.nextUrl.search, backend);

  const headers = new Headers(req.headers);
  for (const name of DROPPED_REQUEST_HEADERS) headers.delete(name);

  // ADR 0002 section 6: the backend checks Origin (mutations) and the forwarded host (DNS rebinding).
  // Never log request bodies or headers in this file: PUT /api/garmin/key carries the secret key.
  const origin = req.headers.get("origin");
  if (origin) headers.set("origin", origin);
  const host = req.headers.get("host");
  if (host) headers.set("x-forwarded-host", host);
  else headers.delete("x-forwarded-host");

  const hasBody = req.method !== "GET" && req.method !== "HEAD";
  const init: RequestInit & { duplex?: "half" } = {
    method: req.method,
    headers,
    body: hasBody ? req.body : undefined,
    duplex: "half",
    cache: "no-store",
    redirect: "manual",
  };

  // ADR 0049 section 1.3: the download is a plain link, so a browser shows whatever answers it. Only this one path: a refusal (any
  // non-2xx, or no backend) sends a browser (Accept names text/html) back to the page with the code; every other client gets the answer as it is.
  const browserDownload = req.method === "GET" && DOWNLOAD_PATH.test(req.nextUrl.pathname) && (req.headers.get("accept") ?? "").includes("text/html");

  try {
    const upstream = await fetch(target, init);
    if (browserDownload && !upstream.ok) return backToPage(await refusalCode(upstream), upstream.headers.getSetCookie());
    const out = new Headers();
    const type = upstream.headers.get("content-type");
    if (type) out.set("content-type", type);
    // ADR 0032 section 11.2: the admin screenshot's `private, no-store`, `nosniff` and disposition must reach the browser.
    for (const name of ["cache-control", "x-content-type-options", "content-disposition"]) {
      const value = upstream.headers.get(name);
      if (value) out.set(name, value);
    }
    // ADR 0018 section 6: a throttled login (429) tells the client how long to wait.
    const retryAfter = upstream.headers.get("retry-after");
    if (retryAfter) out.set("retry-after", retryAfter);
    // ADR 0018 section 6: the login cookie must reach the browser as the backend set it. Each Set-Cookie stays its own
    // header (they cannot be merged with a comma). Never log them: they carry the session token.
    for (const cookie of upstream.headers.getSetCookie()) out.append("set-cookie", cookie);
    return new Response(upstream.body, { status: upstream.status, headers: out });
  } catch {
    if (browserDownload) return backToPage(null);
    return Response.json(
      {
        type: "about:blank",
        title: "Backend unreachable",
        status: 502,
        detail: "Could not reach the backend.",
      },
      { status: 502, headers: { "content-type": "application/problem+json" } },
    );
  }
}

export { proxy as GET, proxy as POST, proxy as PUT, proxy as DELETE, proxy as PATCH };
