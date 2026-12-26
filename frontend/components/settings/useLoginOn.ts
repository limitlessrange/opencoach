"use client";

import { useKeyedRead } from "@/components/useKeyedRead";
import { getSession } from "@/lib/auth";

export type LoginRead = { state: "loading" } | { state: "on" | "off" } | { state: "failed"; error: unknown; retry: () => void };

/**
 * Whether login is on and this browser has a session: only then the rows and pages of "Je gegevens downloaden" and "Account verwijderen" exist (ADR
 * 0049 section 1.4: with login off there is no password to ask). A failed read is NOT "off": it is its own state, so a page can say so and retry.
 */
export function useLoginRead(): LoginRead {
  const { outcome, retry } = useKeyedRead<boolean>("login-on", () => getSession().then((s) => s.authEnabled && s.authenticated));
  if (outcome === null) return { state: "loading" };
  if (typeof outcome === "object") return { state: "failed", error: outcome.error, retry };
  return { state: outcome ? "on" : "off" };
}

/** For the rows: true only when login is on; null while unknown or after a failed read (the row stays hidden); false when login is off. */
export function useLoginOn(): boolean | null {
  const read = useLoginRead();
  if (read.state === "loading" || read.state === "failed") return null;
  return read.state === "on";
}
