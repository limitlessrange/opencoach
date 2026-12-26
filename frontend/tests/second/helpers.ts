// Shared by the #47 tests: the ADR 0049 fixtures (second-factor.json, sessions.json, qr.json) and small answers.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import type { DeviceSession } from "@/lib/sessions";

const read = (name: string) => JSON.parse(readFileSync(resolve(__dirname, `../../../docs/adr/0049-fixtures/${name}`), "utf8")) as unknown;

export const sessions = read("sessions.json") as { now: string; several: { sessions: DeviceSession[] }; onlyThis: { sessions: DeviceSession[] } };

export interface SecondRefusal {
  status: number;
  code: string;
  word: string | null;
  where?: string;
}
export const second = read("second-factor.json") as Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any

export { deferred } from "../retention/helpers";

/** A ProblemDetail with a code, as the backend sends it. */
export const problem = (status: number, code: string | null): Response =>
  new Response(JSON.stringify(code === null ? { status } : { type: "about:blank", status, code }), {
    status,
    headers: { "content-type": "application/problem+json" },
  });
export const noContent = (): Response => new Response(null, { status: 204 });
