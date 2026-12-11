"use client";

import { useEffect, useEffectEvent, useState } from "react";
import { useKeyedRead, type Failed } from "@/components/useKeyedRead";
import { onRefresh } from "@/lib/refresh";

export type Quiet<T> = { state: "loading" } | { state: "failed" } | { state: "ready"; data: T };

/**
 * One read for a secondary row (weight, integrations, profile): its failure is the page's business, not an error screen.
 * `refreshOn` (ADR 0025): when the coach chat announces that name (e.g. `profile`), the row reads again quietly: what is
 * shown stays until the new answer lands, a failed re-read changes nothing.
 */
export function useQuiet<T>(scope: string, read: () => Promise<T>, refreshOn?: string): Quiet<T> & { retry: () => void } {
  const { outcome, retry } = useKeyedRead<T>(scope, read);
  const [fresh, setFresh] = useState<{ data: T } | null>(null);
  const again = useEffectEvent(() => {
    read().then(
      (data) => setFresh({ data }),
      () => undefined,
    );
  });
  useEffect(() => (refreshOn ? onRefresh(refreshOn, () => again()) : undefined), [refreshOn]);
  if (fresh) return { state: "ready", data: fresh.data, retry };
  if (outcome === null) return { state: "loading", retry };
  if (typeof outcome === "object" && outcome !== null && "ok" in outcome && (outcome as Failed).ok === false) return { state: "failed", retry };
  return { state: "ready", data: outcome as T, retry };
}
