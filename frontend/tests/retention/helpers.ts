// Shared by the #46 tests: the ADR 0049 fixture (docs/adr/0049-fixtures/retention.json) and a fetch stub that answers by "METHOD path".
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import type { Preview, Retention } from "@/lib/retention";

export const fixture = JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0049-fixtures/retention.json"), "utf8")) as {
  everything: Retention;
  chosen: Retention;
  preview: Preview;
  previewHistoryOnly: Preview;
  previewNothing: Preview;
  put: { history?: number | null; chats?: number | null; confirmed: boolean };
  putOneGroup: { stored: Retention; put: { history?: number | null; chats?: number | null; confirmed: boolean }; after: Retention }[];
  needsConfirmation: { stored: Retention; put: Retention; needed: boolean }[];
  keepFrom: { today: string; months: number; keepFrom: string }[];
};

/** A deferred answer: the test decides when and how a request ends. */
export function deferred<T>() {
  let resolve: (v: T) => void = () => undefined;
  const promise = new Promise<T>((r) => (resolve = r));
  return { promise, resolve };
}

export const confirmRequired = () =>
  new Response(JSON.stringify({ type: "about:blank", status: 409, code: "RETENTION_CONFIRM_REQUIRED" }), {
    status: 409,
    headers: { "content-type": "application/problem+json" },
  });
export const failed500 = () => new Response(JSON.stringify({ status: 500 }), { status: 500, headers: { "content-type": "application/problem+json" } });
export const noCode404 = () => new Response(JSON.stringify({ status: 404 }), { status: 404, headers: { "content-type": "application/problem+json" } });
