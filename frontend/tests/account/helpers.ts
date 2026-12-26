// Shared by the #45 tests: the ADR 0049 fixture (docs/adr/0049-fixtures/account.json) and a fetch stub that answers by "METHOD path".
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { vi } from "vitest";

export interface Refusal {
  status: number;
  code: string | null;
  retryAfter: number | null;
  word: string;
}
export const fixture = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0049-fixtures/account.json"), "utf8")) as {
  account: Record<string, { delete: string }>;
  exportRequest: { password: string; lang: string };
  exportTicket: { ticket: string; expiresAt: string };
  deleteRequest: { password: string };
  refusals: Refusal[];
};

export type Handler = (init?: RequestInit) => Response | Promise<Response>;

/** The ProblemDetail the backend sends: a `code` when it has one (a 404 of an older server has none), `Retry-After` for a throttle. */
export const refusal = (r: Refusal): Response =>
  new Response(JSON.stringify(r.code === null ? { status: r.status } : { type: "about:blank", status: r.status, code: r.code }), {
    status: r.status,
    headers: { "content-type": "application/problem+json", ...(r.retryAfter !== null ? { "retry-after": String(r.retryAfter) } : {}) },
  });

export const sessionOn = () => Response.json({ authEnabled: true, authenticated: true, user: { username: "anna", role: "USER", mustChangePassword: false } });
export const sessionOff = () => Response.json({ authEnabled: false, authenticated: false, user: null });

export function stubApi(routes: Record<string, Handler>) {
  const fn = vi.fn(async (url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    const h = routes[key];
    if (!h) throw new Error(`unexpected fetch ${key}`);
    return h(init);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}
