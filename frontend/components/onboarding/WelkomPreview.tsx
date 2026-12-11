"use client";

import { useEffect, useState } from "react";
import { TodayView } from "@/components/status/TodayView";
import { pushFunctionsView, type SyncStatus } from "@/lib/api";
import { PreviewSyncContext } from "./WeekStrip";
import "./onboarding.css";

/** The messages between the flow and its preview frame (same origin only). */
export const PREVIEW_PUSH = "gc-preview-push";
export const PREVIEW_READY = "gc-preview-ready";

/**
 * The person's real Vandaag, without chrome (the shell draws none on this path), as a picture of the flow (E63): it reads
 * no functions and no sync status of its own and runs no poll; the flow pushes both in. Vandaag's own ink capsule is not
 * drawn (one ink per screen, D6).
 */
export function WelkomPreview() {
  const [sync, setSync] = useState<SyncStatus | null>(null);
  const [fed, setFed] = useState(false); // Vandaag draws only once the flow's view is in: nothing is read here
  useEffect(() => {
    const on = (e: MessageEvent) => {
      if (e.origin !== window.location.origin) return;
      const d = e.data as { type?: unknown; functions?: unknown; sync?: unknown } | null;
      if (d?.type !== PREVIEW_PUSH) return;
      if (d.functions && pushFunctionsView(d.functions)) setFed(true);
      setSync((d.sync as SyncStatus | null | undefined) ?? null);
    };
    window.addEventListener("message", on);
    window.parent?.postMessage({ type: PREVIEW_READY }, window.location.origin); // ask for the current state
    return () => window.removeEventListener("message", on);
  }, []);
  return (
    <PreviewSyncContext.Provider value={{ status: sync }}>
      <div data-ob-preview="">
        {fed && <TodayView />}
      </div>
    </PreviewSyncContext.Provider>
  );
}
