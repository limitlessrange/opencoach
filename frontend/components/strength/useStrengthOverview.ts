"use client";

import { useEffect, useState } from "react";
import { getStrength, type Strength } from "@/lib/api";

export type StrengthRead = { state: "loading" } | { state: "failed" } | { state: "ready"; data: Strength };

/**
 * A quiet read of GET /api/strength for the doors outside Kracht (Vandaag, Trainingen), with its state: those pages never
 * wait for it or show its errors; Vandaag's Kracht row uses the state to reserve its height while it loads.
 */
export function useStrengthRead(): StrengthRead {
  const [read, setRead] = useState<StrengthRead>({ state: "loading" });
  useEffect(() => {
    let live = true;
    getStrength().then(
      (data) => live && setRead({ state: "ready", data }),
      () => live && setRead({ state: "failed" }),
    );
    return () => {
      live = false;
    };
  }, []);
  return read;
}

/** The data alone: null while loading and on any failure. */
export function useStrengthOverview(): Strength | null {
  const read = useStrengthRead();
  return read.state === "ready" ? read.data : null;
}
