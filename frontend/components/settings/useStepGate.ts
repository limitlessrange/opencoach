"use client";

import { useKeyedRead } from "@/components/useKeyedRead";
import { getSession } from "@/lib/auth";

export type StepGate = { state: "loading" } | { state: "hidden" } | { state: "ready" } | { state: "failed"; error: unknown; retry: () => void };

/**
 * The gate of "Tweede stap" and "Apparaten" (ADR 0049 section 3.6): they exist only with login on, a session, and no pending password change
 * (while `mustChangePassword` holds there is no row and no page). A failed read is its own state, never "hidden".
 */
export function useStepGate(): StepGate {
  const { outcome, retry } = useKeyedRead<boolean>("step-gate", () =>
    getSession().then((s) => s.authEnabled && s.authenticated && s.user !== null && !s.user.mustChangePassword),
  );
  if (outcome === null) return { state: "loading" };
  if (typeof outcome === "object") return { state: "failed", error: outcome.error, retry };
  return { state: outcome ? "ready" : "hidden" };
}
