import { vi } from "vitest";
import type { Strength, StrengthExercise } from "@/lib/api";
import empty from "../fixtures/adr0015/strength-empty.json";
import exercise from "../fixtures/adr0015/strength-exercise.json";
import overview from "../fixtures/adr0015/strength-overview.json";
import suggestionsEmpty from "../fixtures/adr0016/suggestions-empty.json";

export const fixtures = {
  overview: overview as unknown as Strength,
  empty: empty as unknown as Strength,
  exercise: exercise as unknown as StrengthExercise,
};

export const json = (b: unknown, status = 200) =>
  new Response(JSON.stringify(b), { status, headers: { "content-type": "application/json" } });
export const problem = (status: number, code: string) =>
  new Response(JSON.stringify({ status, code }), { status, headers: { "content-type": "application/problem+json" } });

type Handler = (method: string, path: string, body: unknown) => Response | Error | undefined;

/**
 * A fetch stub answering per URL, never by call order. `GET /api/body/suggestions` (Kracht's "Voor je lichaam") answers
 * `suggestions` (default: no open spot) before `handler`, so the existing handlers keep answering the strength reads.
 */
export function stubFetch(handler: Handler, { suggestions = suggestionsEmpty as unknown } = {}) {
  const fn = vi.fn((path: string, init?: RequestInit) => {
    const method = init?.method ?? "GET";
    if (method === "GET" && path === "/api/body/suggestions") return Promise.resolve(json(suggestions));
    const r = handler(method, path, init?.body ? JSON.parse(String(init.body)) : undefined) ?? json({ code: "NOT_MOCKED" }, 404);
    return r instanceof Error ? Promise.reject(r) : Promise.resolve(r);
  });
  vi.stubGlobal("fetch", fn);
  return fn;
}

export const writes = (fn: ReturnType<typeof stubFetch>) =>
  fn.mock.calls
    .filter(([, i]) => i?.method === "PUT" || i?.method === "DELETE")
    .map(([p, i]) => [i?.method, p, i?.body ? JSON.parse(i.body as string) : undefined]);
